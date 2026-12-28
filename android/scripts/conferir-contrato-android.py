#!/usr/bin/env python3
"""Portão de paridade de contrato entre Android e OpenAPI (android/contrato/openapi.yaml).

Compara os DTOs Kotlin de android/core/rede/src/main/kotlin/br/com/frila/core/rede/ com os schemas da especificação OpenAPI:
toda `data class` dos `Dtos*.kt` e, nos outros arquivos da pasta (`ServicoConta.kt`...), toda classe terminada em `Dto`. A mesma
classe em dois arquivos reprova, e também a classe escrita num formato que este leitor não entende (genérica, `internal constructor`).

Verificações:
1. Todos os campos required e properties de cada schema OpenAPI mapeado estão presentes no DTO correspondente.
2. Nenhum campo inventado (não presente no OpenAPI) é declarado no DTO.
3. Não existem DTOs órfãos sem correspondência no OpenAPI (exceto envelopes internos documentados, ex: ErroPostgrestDto).

Uso:
    python3 android/scripts/conferir-contrato-android.py [--contrato <caminho>] [--android-dir <caminho>] [--silencioso]
"""

from __future__ import annotations

import argparse
import hashlib
import json
import pathlib
import re
import subprocess
import sys


def parse_arguments() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Confere a paridade entre os DTOs Kotlin do Android e o contrato OpenAPI."
    )
    parser.add_argument(
        "--contrato",
        type=pathlib.Path,
        default=None,
        help="Caminho para o openapi.yaml (padrão: android/contrato/openapi.yaml a partir da raiz)",
    )
    parser.add_argument(
        "--android-dir",
        type=pathlib.Path,
        default=None,
        help="Caminho para a pasta android/ (padrão: detectado automaticamente)",
    )
    parser.add_argument(
        "--silencioso",
        action="store_true",
        help="Exibe apenas erros e resumo final",
    )
    return parser.parse_args()


def carregar_contrato(caminho: pathlib.Path) -> dict:
    if not caminho.is_file():
        sys.exit(f"FALHA: arquivo de contrato não encontrado em {caminho}")
    soma = caminho.with_name(caminho.name + ".sha256")
    if soma.is_file():
        atual = hashlib.sha256(caminho.read_bytes()).hexdigest()
        gravada = soma.read_text().strip()
        if atual != gravada:
            sys.exit(f"FALHA: {caminho.name} mudou sem atualizar a soma (gravada {gravada}, atual {atual})")
    programa = "require 'yaml'; require 'json'; print JSON.generate(YAML.load_file(ARGV[0]))"
    try:
        saida = subprocess.run(
            ["ruby", "-e", programa, str(caminho)],
            check=True,
            capture_output=True,
            text=True,
        )
    except FileNotFoundError:
        sys.exit("FALHA: interpretador ruby não encontrado no sistema para converter YAML")
    except subprocess.CalledProcessError as erro:
        sys.exit(f"FALHA ao ler {caminho.name}: {erro.stderr.strip()}")
    return json.loads(saida.stdout)


def achatar(schema: dict, schemas: dict) -> dict:
    """Junta properties e required de um schema com allOf (resolvendo $ref), para comparar com o DTO."""
    if "$ref" in schema:
        return achatar(schemas.get(schema["$ref"].rsplit("/", 1)[-1], {}), schemas)
    propriedades = dict(schema.get("properties", {}))
    obrigatorios = list(schema.get("required", []))
    for parte in schema.get("allOf", []):
        filho = achatar(parte, schemas)
        propriedades.update(filho.get("properties", {}))
        obrigatorios += filho.get("required", [])
    return {"properties": propriedades, "required": obrigatorios}


def sem_comentarios(texto: str) -> str:
    """Tira `/* */` e `//` do Kotlin, sem mexer no que está entre aspas: um "):" num comentário parecia o fim de uma classe."""
    return re.sub(
        r'"(?:\\.|[^"\\\n])*"|/\*.*?\*/|//[^\n]*',
        lambda achado: achado.group(0) if achado.group(0).startswith('"') else " ",
        texto,
        flags=re.DOTALL,
    )


def fim_do_parentese(texto: str, abre: int) -> int | None:
    """A posição do `)` que fecha o `(` em [abre], contando os de dentro e pulando o que está entre aspas. `None` se não fecha."""
    fundo = 0
    i = abre
    while i < len(texto):
        aspas = re.compile(r'"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])+\'').match(texto, i)
        if aspas:
            i = aspas.end()
            continue
        if texto[i] == "(":
            fundo += 1
        elif texto[i] == ")":
            fundo -= 1
            if fundo == 0:
                return i
        i += 1
    return None


def campos_do_construtor(corpo: str) -> set[str] | None:
    """Os nomes no JSON de cada `val`/`var` do construtor: o do `@SerialName` ou, sem ele, o do Kotlin. `None` se algum não dá para ler."""
    campos: set[str] = set()
    inicio = 0
    propriedades = list(re.finditer(r"\b(?:val|var)\s+([A-Za-z0-9_]+)\s*:", corpo))
    if not propriedades and corpo.strip():
        return None
    for propriedade in propriedades:
        # As anotações de um campo vêm entre o campo anterior e o `val` dele.
        anotacoes = corpo[inicio:propriedade.start()]
        inicio = propriedade.end()
        nomes = re.findall(r'@(?:[A-Za-z0-9_.]+\.)?SerialName\(\s*"([^"]+)"\s*\)', anotacoes)
        if len(nomes) != len(re.findall(r"\bSerialName\b", anotacoes)) or len(nomes) > 1:
            return None
        campos.add(nomes[0] if nomes else propriedade.group(1))
    return campos


def extrair_dtos_kotlin(arquivo: pathlib.Path) -> tuple[dict[str, set[str]], list[str]]:
    """Devolve (DTOs, nomes das classes que o conferidor não soube ler).

    Em `Dtos*.kt` entra toda `data class` e toda classe terminada em `Dto`; nos outros arquivos da pasta, só as terminadas em `Dto`.
    """
    texto = sem_comentarios(arquivo.read_text(encoding="utf-8"))
    arquivo_de_dtos = arquivo.name.startswith("Dtos")
    dtos: dict[str, set[str]] = {}
    ilegiveis: list[str] = []
    for m in re.finditer(r"((?:\b[a-z]+\s+)*)\bclass\s+([A-Za-z0-9_]+)[ \t]*", texto):
        modificadores, nome = m.group(1).split(), m.group(2)
        if "enum" in modificadores or not (nome.endswith("Dto") or (arquivo_de_dtos and "data" in modificadores)):
            continue
        resto = texto[m.end():]
        if re.match(r"\(", resto):
            fim = fim_do_parentese(texto, m.end())
            campos = campos_do_construtor(texto[m.end() + 1:fim]) if fim is not None else None
        elif "data" not in modificadores and re.match(r"(?:\n|$)", resto) and not re.match(r"\s*(?:\(|<|constructor\b|[a-z]+\s+constructor\b)", resto):
            campos = set()  # classe sem construtor: corpo vazio
        else:
            campos = None  # genérica, `internal constructor`, herança sem construtor: formato que este leitor não entende
        if campos is None:
            ilegiveis.append(nome)
        else:
            dtos[nome] = campos
    return dtos, ilegiveis


def extrair_dtos_de_todos(pasta: pathlib.Path) -> tuple[dict[str, set[str]], list[str], list[str]]:
    """Lê os `*.kt` da pasta. Devolve (DTOs, nomes dos arquivos com DTO, erros de classe repetida ou não lida)."""
    dtos: dict[str, set[str]] = {}
    origem: dict[str, str] = {}
    arquivos: list[str] = []
    erros: list[str] = []
    for arquivo in sorted(pasta.glob("*.kt")):
        lidos, ilegiveis = extrair_dtos_kotlin(arquivo)
        if lidos or ilegiveis or arquivo.name.startswith("Dtos"):
            arquivos.append(arquivo.name)
        # Classe declarada e não lida sairia da conferência em silêncio, com o portão verde.
        for nome in ilegiveis:
            erros.append(f"DTO '{nome}' está em {arquivo.name}, mas o conferidor não conseguiu ler a classe")
        for nome, props in lidos.items():
            if nome in dtos:
                erros.append(f"DTO '{nome}' declarado em mais de um arquivo: {origem[nome]} e {arquivo.name}")
                continue
            dtos[nome] = props
            origem[nome] = arquivo.name
    return dtos, arquivos, erros


def main() -> None:
    args = parse_arguments()

    script_dir = pathlib.Path(__file__).resolve().parent
    # Se rodando a partir de android/scripts, raiz do repo é dois níveis acima
    repo_root = script_dir.parent.parent
    if not (repo_root / "android" / "contrato" / "openapi.yaml").is_file():
        # Fallback: tentar diretório de trabalho atual
        repo_root = pathlib.Path.cwd()
        if (repo_root / "android").is_dir():
            pass
        elif repo_root.name == "android":
            repo_root = repo_root.parent

    contrato_path = args.contrato or (repo_root / "android" / "contrato" / "openapi.yaml")
    android_dir = args.android_dir or (repo_root / "android")
    dtos_dir = android_dir / "core" / "rede" / "src" / "main" / "kotlin" / "br" / "com" / "frila" / "core" / "rede"

    if not args.silencioso:
        print(f"==> Carregando contrato OpenAPI de {contrato_path}")
    doc = carregar_contrato(contrato_path)
    schemas = doc.get("components", {}).get("schemas", {})

    dtos, arquivos_lidos, erros_de_leitura = extrair_dtos_de_todos(dtos_dir)
    if not args.silencioso:
        print(f"==> Extraindo DTOs Kotlin de {dtos_dir} ({len(arquivos_lidos)} arquivo(s) com DTO: {', '.join(arquivos_lidos)})")

    # DTOs com nomes alternativos em relação aos schemas OpenAPI
    ALIAS_DTO = {
        "VagaAbertaDto": "VagaNaLista",
    }

    # Request bodies declarados inline em operations RPC de paths
    RPCS_REQUEST_BODY = {
        "RegistroDeEventoDto": "/rpc/registrar_evento",
        "SolicitarUploadMidiaDto": "/rpc/solicitar_upload_midia",
        "ConfirmarUploadMidiaDto": "/rpc/confirmar_upload_midia",
        "RemoverMidiaDto": "/rpc/remover_midia",
        "PedirNovaAnaliseMidiaDto": "/rpc/pedir_nova_analise_midia",
        "AvaliarDto": "/rpc/avaliar",
        "CancelarPosicaoDto": "/rpc/cancelar_posicao",
        "AbrirSuporteDto": "/rpc/abrir_suporte",
        "CandidatarDto": "/rpc/candidatar",
        "DesbloquearDto": "/rpc/desbloquear",
        "SolicitarUploadVerificacaoDto": "/rpc/solicitar_upload_verificacao",
        "DenunciarDto": "/rpc/denunciar",
        "BloquearDto": "/rpc/bloquear",
        "SairDaEquipeDto": "/rpc/sair_da_equipe",
        "ConvidarMembroDto": "/rpc/convidar_membro",
        "AceitarConviteMembroDto": "/rpc/aceitar_convite_membro",
        "CancelarConviteDto": "/rpc/cancelar_convite_membro",
        "RemoverMembroDto": "/rpc/remover_membro",
        "TransferirAdministracaoDto": "/rpc/transferir_administracao",
        "EscolherCandidatoDto": "/rpc/escolher_candidato",
        "ConfirmarCheckinManualDto": "/rpc/confirmar_checkin_manual",
        "RemoverDispositivoDto": "/rpc/remover_dispositivo",
        "CriarContaDto": "/rpc/criar_conta",
        "InformarDocumentoDto": "/rpc/informar_documento",
        "DefinirServicosDto": "/rpc/definir_servicos",
        "DefinirPreferenciaChamadasDto": "/rpc/definir_preferencia_chamadas",
        "BuscarProfissionaisDto": "/rpc/buscar_profissionais",
        "ChamarProfissionalDto": "/rpc/chamar_profissional",
        "ResponderChamadaDto": "/rpc/responder_chamada",
        "CancelarChamadaDto": "/rpc/cancelar_chamada",
        "PublicarAPartirDaChamadaDto": "/rpc/publicar_a_partir_da_chamada",
        "AceitarTermosDto": "/rpc/aceitar_termos",
        "GerarCodigoCheckinDto": "/rpc/gerar_codigo_checkin",
        "DefinirRegioesAtendidasDto": "/rpc/definir_regioes_atendidas",
        "ValidarCodigoCheckinDto": "/rpc/validar_codigo_checkin",
        "AvisarACaminhoDto": "/rpc/avisar_a_caminho",
        "ReabrirPorAtrasoDto": "/rpc/reabrir_por_atraso",
        "ExportarTurnosRequestDto": "/exportar-turnos",
        "CancelarVagaDto": "/rpc/cancelar_vaga",
        "PararDeProcurarDto": "/rpc/parar_de_procurar",
        "RepublicarVagaDto": "/rpc/republicar_vaga",
        "RepublicarPosicoesRestantesDto": "/rpc/republicar_posicoes_restantes",
        "RetirarCandidaturaDto": "/rpc/retirar_candidatura",
        "ContestarSuspensaoDto": "/rpc/contestar_suspensao",
        "PedirRevisaoDespachoDto": "/rpc/pedir_revisao_despacho",
    }

    # Respostas 200 declaradas inline em operations RPC de paths
    RPCS_RESPONSE_BODY = {
        "EventoRegistradoDto": "/rpc/registrar_evento",
        "UploadMidiaDto": "/rpc/solicitar_upload_midia",
        "ConviteMembroDto": "/rpc/convidar_membro",
        "ConvitePendenteDto": "/rpc/convites_do_estabelecimento",
        "ConviteCanceladoDto": "/rpc/cancelar_convite_membro",
        "MembroAdicionadoDto": "/rpc/aceitar_convite_membro",
        "MembroRemovidoDto": "/rpc/remover_membro",
        "AdministracaoTransferidaDto": "/rpc/transferir_administracao",
        "PaginaDeProfissionaisDto": "/rpc/buscar_profissionais",
        "PaginaDeChamadasDto": "/rpc/minhas_chamadas",
        "AceiteDeTermosDto": "/rpc/aceitar_termos",
        "VagaCanceladaDto": "/rpc/cancelar_vaga",
        "BuscaEncerradaDto": "/rpc/parar_de_procurar",
    }

    # Leituras que o contrato descreve em GET com parâmetros de query, mas que o app envia em POST
    # (função volátil só aceita POST no PostgREST): DTO do corpo -> (rota, método do contrato)
    RPCS_PARAMETROS = {
        "EstabelecimentoParametrosDto": ("/rpc/equipe_de_confianca", "get"),
        "CandidatosDaVagaParametrosDto": ("/rpc/candidatos_da_vaga", "get"),
        "PainelParametrosDto": ("/rpc/painel_estabelecimento", "get"),
        "PerfilPublicoParametrosDto": ("/rpc/perfil_publico", "get"),
        "DetalheChamadaParametrosDto": ("/rpc/detalhe_chamada", "get"),
        "MinhasChamadasParametrosDto": ("/rpc/minhas_chamadas", "get"),
        "DetalheVagaParametrosDto": ("/rpc/detalhe_vaga", "get"),
        "MinhasCandidaturasParametrosDto": ("/rpc/minhas_candidaturas", "get"),
    }

    # Objetos declarados inline dentro de um schema: DTO -> (schema pai, propriedade). Vale para o item de uma
    # lista (`items`), para o objeto que aceita nulo (`oneOf` de objeto e `type: null`) e para o objeto simples
    # (`type: object` com `properties`, como `NovaEscala.evento`).
    ITENS_ANINHADOS = {
        "ParteUploadDto": ("UploadVerificacao", "partes"),
        "SuspensaoDaContaDto": ("SituacaoDaConta", "suspensao"),
        "EventoDaEscalaDto": ("NovaEscala", "evento"),
        "EquipeDeConfiancaCriterioDto": ("CriteriosDeNotificacao", "equipes_de_confianca"),
    }

    # Request body de Edge Function
    EDGE_FUNCTIONS_BODY = {
        "ConfirmarExclusaoDto": {"confirmar"},
    }

    # DTOs internos ou de autenticação Supabase Auth / Edge Functions 0.2.112
    DTOS_INTERNOS = {
        "ErroPostgrestDto",
        "EntrarOtpDto",
        "VerificarOtpDto",
        "EntrarDemonstracaoDto",
        "SessaoDto",
        "RenovarTokenDto",
        "RegistrarDispositivoDto",
        "AutenticarSenhaRequisicaoDto",
        "AutenticarSenhaRespostaDto",
        "ConfirmarDispositivoOtpRequisicaoDto",
        "ConfirmarDispositivoOtpRespostaDto",
        "ReenviarDispositivoOtpRequisicaoDto",
        "ReenviarDispositivoOtpRespostaDto",
        "DefinirSenhaRequisicaoDto",
        "DefinirSenhaRespostaDto",
        "RevogarDispositivosRequisicaoDto",
        "RevogarDispositivosRespostaDto",
        "AtualizarSenhaDto",
    }

    # `/autenticar-social` declara cada fluxo como uma opção de `oneOf`: DTO -> (lado, campo que só existe naquela opção)
    OPCOES_DO_LOGIN_SOCIAL = {
        "IniciarLoginSocialPkceDto": ("requestBody", "code_challenge"),
        "ConcluirLoginSocialPkceDto": ("requestBody", "code_verifier"),
        "ConcluirLoginSocialIdTokenDto": ("requestBody", "id_token"),
        "InicioLoginSocialPkceDto": ("resposta 200", "url_autorizacao"),
        "RespostaLoginSocialDto": ("resposta 200", "sessao"),
    }

    erros: list[str] = list(erros_de_leitura)
    verificados = 0
    paths = doc.get("paths", {})

    for dto_name, dto_props in sorted(dtos.items()):
        if dto_name in DTOS_INTERNOS:
            continue

        if dto_name in EDGE_FUNCTIONS_BODY:
            campos_esperados = EDGE_FUNCTIONS_BODY[dto_name]
            faltando = campos_esperados - dto_props
            if faltando:
                erros.append(f"DTO '{dto_name}' não contém campos esperados: {sorted(faltando)}")
            else:
                verificados += 1
                if not args.silencioso:
                    print(f"  [OK] {dto_name} <-> Edge Function (campos: {sorted(dto_props)})")
            continue

        if dto_name in OPCOES_DO_LOGIN_SOCIAL:
            lado, marca = OPCOES_DO_LOGIN_SOCIAL[dto_name]
            operacao = paths.get("/autenticar-social", {}).get("post", {})
            origem = operacao.get("requestBody", {}) if lado == "requestBody" else operacao.get("responses", {}).get("200", {})
            opcoes = origem.get("content", {}).get("application/json", {}).get("schema", {}).get("oneOf", [])
            opcao = next((o for o in opcoes if marca in o.get("properties", {})), None)
            if opcao is None:
                erros.append(f"DTO '{dto_name}' referencia '/autenticar-social', mas nenhuma opção de {lado} tem '{marca}' no OpenAPI")
                continue
            faltando_required = set(opcao.get("required", [])) - dto_props
            if faltando_required:
                erros.append(f"DTO '{dto_name}' não mapeia campos obrigatórios (required) de '/autenticar-social': {sorted(faltando_required)}")
            extras = dto_props - set(opcao["properties"])
            if extras:
                erros.append(f"DTO '{dto_name}' possui campos extras ausentes em '/autenticar-social': {sorted(extras)}")
            verificados += 1
            if not args.silencioso:
                print(f"  [OK] {dto_name} <-> {lado} /autenticar-social ({len(dto_props)} campos)")
            continue

        if dto_name in ITENS_ANINHADOS:
            pai, propriedade = ITENS_ANINHADOS[dto_name]
            declarado = schemas.get(pai, {}).get("properties", {}).get(propriedade, {})
            item = declarado.get("items") or next(
                (opcao for opcao in declarado.get("oneOf", []) if opcao.get("properties")),
                declarado if declarado.get("properties") else {},
            )
            item_props = set(item.get("properties", {}).keys())
            if not item_props:
                erros.append(
                    f"DTO '{dto_name}' referencia '{pai}.{propriedade}', mas o schema não declara items.properties no OpenAPI"
                )
                continue

            faltando_required = set(item.get("required", [])) - dto_props
            if faltando_required:
                erros.append(
                    f"DTO '{dto_name}' não mapeia campos obrigatórios (required) de '{pai}.{propriedade}': {sorted(faltando_required)}"
                )
            extras = dto_props - item_props
            if extras:
                erros.append(
                    f"DTO '{dto_name}' possui campos inventados ausentes em '{pai}.{propriedade}': {sorted(extras)}"
                )

            verificados += 1
            if not args.silencioso:
                print(f"  [OK] {dto_name} <-> {pai}.{propriedade} ({len(dto_props)} campos)")
            continue

        if dto_name in RPCS_PARAMETROS:
            rpc_path, metodo = RPCS_PARAMETROS[dto_name]
            parametros_doc = doc.get("components", {}).get("parameters", {})
            nomes: set[str] = set()
            obrigatorios: set[str] = set()
            for parametro in paths.get(rpc_path, {}).get(metodo, {}).get("parameters", []):
                if "$ref" in parametro:
                    parametro = parametros_doc.get(parametro["$ref"].rsplit("/", 1)[-1], {})
                if parametro.get("name"):
                    nomes.add(parametro["name"])
                    if parametro.get("required"):
                        obrigatorios.add(parametro["name"])
            if not nomes:
                erros.append(f"DTO '{dto_name}' referencia '{metodo.upper()} {rpc_path}', mas a rota não declara parameters no OpenAPI")
                continue

            faltando_required = obrigatorios - dto_props
            if faltando_required:
                erros.append(
                    f"DTO '{dto_name}' não mapeia parâmetros obrigatórios de '{rpc_path}': {sorted(faltando_required)}"
                )
            extras = dto_props - nomes
            if extras:
                erros.append(f"DTO '{dto_name}' possui parâmetros ausentes em '{rpc_path}': {sorted(extras)}")

            verificados += 1
            if not args.silencioso:
                print(f"  [OK] {dto_name} <-> parâmetros {rpc_path} ({len(dto_props)} campos)")
            continue

        if dto_name in RPCS_REQUEST_BODY or dto_name in RPCS_RESPONSE_BODY:
            if dto_name in RPCS_REQUEST_BODY:
                rpc_path = RPCS_REQUEST_BODY[dto_name]
                rotulo = "requestBody"
            else:
                rpc_path = RPCS_RESPONSE_BODY[dto_name]
                rotulo = "resposta 200"
            rota = paths.get(rpc_path, {})
            # Leituras do contrato em GET (ex.: minhas_chamadas) têm só a resposta 200 aqui; o corpo é do POST.
            rpc_op = rota.get("post") or rota.get("get") or {}
            if rotulo == "requestBody":
                conteudo = rpc_op.get("requestBody", {}).get("content", {})
            else:
                conteudo = rpc_op.get("responses", {}).get("200", {}).get("content", {})
            schema = conteudo.get("application/json", {}).get("schema", {})
            # Resposta em lista: o DTO é o item.
            schema = schema.get("items", schema)
            if not schema:
                erros.append(f"DTO '{dto_name}' referencia RPC '{rpc_path}', mas rota não possui {rotulo} schema no OpenAPI")
                continue

            schema_props = set(schema.get("properties", {}).keys())
            required_props = set(schema.get("required", []))

            faltando_required = required_props - dto_props
            if faltando_required:
                erros.append(
                    f"DTO '{dto_name}' não mapeia campos obrigatórios (required) de '{rpc_path}': {sorted(faltando_required)}"
                )

            if schema_props:
                extras = dto_props - schema_props
                if extras:
                    erros.append(
                        f"DTO '{dto_name}' possui campos extras ausentes em '{rpc_path}': {sorted(extras)}"
                    )

            verificados += 1
            if not args.silencioso:
                print(f"  [OK] {dto_name} <-> {rotulo} {rpc_path} ({len(dto_props)} campos)")
            continue

        # Nome convencional do schema: usa alias ou remove sufixo Dto
        schema_name = ALIAS_DTO.get(dto_name, dto_name[:-3] if dto_name.endswith("Dto") else dto_name)

        if schema_name not in schemas:
            erros.append(f"DTO '{dto_name}' não possui schema correspondente '{schema_name}' no OpenAPI")
            continue

        schema = achatar(schemas[schema_name], schemas)
        schema_props = set(schema.get("properties", {}).keys())
        required_props = set(schema.get("required", []))

        # 1. Campos required ausentes no DTO
        faltando_required = required_props - dto_props
        if faltando_required:
            erros.append(
                f"DTO '{dto_name}' não mapeia campos obrigatórios (required) do schema '{schema_name}': {sorted(faltando_required)}"
            )

        # 2. Campos declarados no DTO que não existem no OpenAPI
        # (se o schema OpenAPI definir properties)
        if schema_props:
            campos_extras = dto_props - schema_props
            if campos_extras:
                erros.append(
                    f"DTO '{dto_name}' possui campos inventados ausentes no schema '{schema_name}': {sorted(campos_extras)}"
                )

        verificados += 1
        if not args.silencioso:
            print(f"  [OK] {dto_name} <-> {schema_name} ({len(dto_props)} campos)")

    print()
    if erros:
        print(f"FALHA: {len(erros)} divergência(s) encontrada(s) no contrato Android x OpenAPI:")
        for e in erros:
            print(f"  - {e}")
        sys.exit(1)

    print(f"OK: conformidade total de DTOs Android com contrato OpenAPI ({verificados} DTOs verificados)")
    sys.exit(0)


if __name__ == "__main__":
    main()
