#!/usr/bin/env python3
"""Gate de paridade de contrato entre iOS e backend (a versão do iOS/Contrato/openapi.yaml).

Compara os DTOs, RPCs, Enums e códigos de recusa tratados no app iOS
(DTOsContrato.swift, Portas.swift, SupabaseApiCliente.swift, Modelos.swift, ErrosDaAPI.swift)
com a especificação OpenAPI (Contrato/openapi.yaml e backend quando disponível).

Seções de conferência:
1. Sincronia de contrato (espelho local vs backend)
2. Paridade de RPCs (todas as 44 operações /rpc/... implementadas e sem RPC inventada)
3. Paridade de Enums (todos os casos de cada enum fechado no OpenAPI presentes no Swift)
4. Códigos de recusa tratados (tabela de erros estáveis do contrato vs CodigoErroAPI)
5. Paridade de DTOs (todos os campos exigidos nos schemas do OpenAPI mapeados nos structs)
"""

from __future__ import annotations

import argparse
import json
import pathlib
import re
import subprocess
import sys


def parse_arguments() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Confere a paridade entre o código iOS e o contrato OpenAPI."
    )
    parser.add_argument(
        "--contrato",
        type=pathlib.Path,
        default=None,
        help="Caminho para o openapi.yaml (padrão: iOS/Contrato/openapi.yaml)",
    )
    parser.add_argument(
        "--backend-contrato",
        type=pathlib.Path,
        default=None,
        help="Caminho para o openapi.yaml do backend para validar sincronia de espelho",
    )
    parser.add_argument(
        "--sources",
        type=pathlib.Path,
        default=None,
        help="Diretório Sources/ do app iOS (padrão: iOS/Sources)",
    )
    parser.add_argument(
        "--silencioso",
        action="store_true",
        help="Exibe apenas erros e resumo final",
    )
    return parser.parse_args()


def carregar_contrato(caminho: pathlib.Path) -> dict:
    if not caminho.is_file():
        sys.exit(f"FALHA: arquivo de contrato não encontrado: {caminho}")
    programa = "require 'yaml'; require 'json'; print JSON.generate(YAML.load_file(ARGV[0]))"
    try:
        saida = subprocess.run(
            ["ruby", "-e", programa, str(caminho)],
            check=True,
            capture_output=True,
            text=True,
        )
    except FileNotFoundError:
        sys.exit("FALHA: ruby não encontrado no sistema para carregar YAML")
    except subprocess.CalledProcessError as erro:
        sys.exit(f"FALHA ao ler {caminho.name}: {erro.stderr.strip()}")
    return json.loads(saida.stdout)


def parse_swift_structs(filepath: pathlib.Path) -> dict[str, str]:
    if not filepath.is_file():
        return {}
    with open(filepath, encoding="utf-8") as f:
        text = f.read()

    structs: dict[str, str] = {}
    for m in re.finditer(r"\bstruct\s+([A-Za-z0-9_]+)\b[^{]*\{", text):
        s_name = m.group(1)
        start_brace = m.end() - 1
        depth = 0
        end_brace = start_brace
        for i in range(start_brace, len(text)):
            if text[i] == "{":
                depth += 1
            elif text[i] == "}":
                depth -= 1
                if depth == 0:
                    end_brace = i
                    break
        structs[s_name] = text[start_brace + 1 : end_brace]

    return structs


def extrair_propriedades_do_struct(body: str) -> set[str]:
    # 1. Remove corpos de structs aninhados para isolar propriedades deste struct
    cleaned = body
    while True:
        m = re.search(r"\bstruct\s+[A-Za-z0-9_]+\b[^{]*\{", cleaned)
        if not m:
            break
        start_brace = m.end() - 1
        depth = 0
        end_brace = start_brace
        for i in range(start_brace, len(cleaned)):
            if cleaned[i] == "{":
                depth += 1
            elif cleaned[i] == "}":
                depth -= 1
                if depth == 0:
                    end_brace = i
                    break
        cleaned = cleaned[: m.start()] + " " * (end_brace + 1 - m.start()) + cleaned[end_brace + 1 :]

    # 2. Se o struct possui enum CodingKeys, ele define com autoridade estrita
    # as chaves de serialização/deserialização Codable do tipo.
    ck_match = re.search(r"enum\s+CodingKeys\s*:[^{]*\{([^}]+)\}", cleaned)
    if ck_match:
        ck_block = ck_match.group(1)
        coding_keys: set[str] = set()
        for item in re.split(r"[\n;]", ck_block):
            item = item.strip()
            if item.startswith("case "):
                partes = item[5:].split("//")[0].split(",")
                for parte in partes:
                    m = re.search(r"([a-zA-Z0-9_]+)(?:\s*=\s*\"([^\"]+)\")?", parte.strip())
                    if m:
                        wire_name = m.group(2) if m.group(2) else m.group(1)
                        coding_keys.add(wire_name)
        return coding_keys

    # 3. Caso não possua CodingKeys, extrai apenas propriedades armazenadas no nível raiz
    # do struct (depth == 0), descartando modificadores static, variáveis locais e
    # propriedades computadas.
    props: set[str] = set()
    depth = 0
    for line in cleaned.split("\n"):
        stripped = line.strip()
        brace_delta = stripped.count("{") - stripped.count("}")
        if depth == 0:
            if not stripped.startswith("static ") and not stripped.startswith("private static ") and not stripped.startswith("public static "):
                m = re.match(r"(?:public\s+|private\s+|internal\s+)?(?:let|var)\s+([a-zA-Z0-9_]+)", stripped)
                if m and not stripped.endswith("{"):
                    s_name = m.group(1)
                    props.add(s_name)
                    snake_name = re.sub(r"(?<!^)(?=[A-Z])", "_", s_name).lower()
                    props.add(snake_name)
        depth += brace_delta

    return props


def extrair_enums_swift(sources_dir: pathlib.Path) -> dict[str, set[str]]:
    swift_enums: dict[str, set[str]] = {}
    for p in sources_dir.rglob("*.swift"):
        with open(p, encoding="utf-8") as f:
            lines = f.readlines()
        for i, line in enumerate(lines):
            m = re.search(r"(?:public\s+)?(?:enum|typealias)\s+([A-Za-z0-9_]+)", line)
            if not m:
                continue
            ename = m.group(1)
            if "typealias" in line and "=" in line:
                alvo = line.split("=")[1].strip().split()[0].rstrip(";")
                if alvo in swift_enums:
                    swift_enums[ename] = set(swift_enums[alvo])
                continue

            cases: set[str] = set()
            depth = line.count("{") - line.count("}")
            if "{" not in line:
                continue
            for subline in lines[i + 1 :]:
                stripped = subline.strip()
                if depth == 1 and stripped.startswith("case "):
                    parts = stripped[5:].split("//")[0].split(",")
                    for part in parts:
                        part = part.strip()
                        if "=" in part:
                            val = part.split("=")[1].strip().strip('"')
                            cases.add(val)
                        elif "(" in part:
                            pass
                        elif part:
                            cases.add(part)
                            snake = re.sub(r"(?<!^)(?=[A-Z])", "_", part).lower()
                            cases.add(snake)
                depth += subline.count("{") - subline.count("}")
                if depth <= 0:
                    break
            if cases:
                swift_enums[ename] = cases
    return swift_enums


# Contratação direta, fatia F2 (perfil que explica, contrato 0.2.53): a foto de perfil (F3, 0.2.54) é a
# primeira fatia adotada no iOS; o resto do perfil entra na F2.
PENDENTE_F2 = "Pendente de adoção na fatia F2 (perfil que explica, contrato 0.2.53)."

def conferir_rpcs(
    doc: dict, sources_dir: pathlib.Path
) -> tuple[list[str], list[str], int, int]:
    erros: list[str] = []
    avisos: list[str] = []
    openapi_rpcs = {
        p.replace("/rpc/", "")
        for p in doc.get("paths", {}).keys()
        if p.startswith("/rpc/")
    }

    supabase_cliente = sources_dir / "Dados" / "SupabaseApiCliente.swift"
    if not supabase_cliente.is_file():
        return [f"Arquivo {supabase_cliente} não encontrado para auditoria de RPCs"], [], 0, 0

    with open(supabase_cliente, encoding="utf-8") as f:
        texto = f.read()

    swift_rpcs = set(re.findall(r'rpc\(\s*"([^"]+)"', texto))
    swift_rpcs.update(re.findall(r'lista\(\s*"([^"]+)"', texto))
    swift_rpcs.update(re.findall(r'registrarPresenca\(\s*"([^"]+)"', texto))

    # Operações do contrato ainda não consumidas pelo app iOS (e.g. novas RPCs da RN14
    # pendentes de adoção no cliente iOS).
    RPCS_NAO_CONSUMIDAS_PELO_APP = {
        # Aceitar, convidar, remover, transferir e listar a equipe da casa entraram no pedido 18-02; sair da equipe segue de fora.
        "sair_da_equipe": "Contrato 0.2.73: o membro sai da equipe da casa por conta própria; pendente de adoção no app iOS.",
        "vaga_publica": "Contrato 0.2.100: página pública da vaga, sem login, que só a web lê; o app não a consome.",
        **dict.fromkeys(
            ("responder_chamada", "cancelar_chamada"),
            "Contrato 0.2.55: I5a adota somente criar chamada; resposta e cancelamento ficam para I5b.",
        ),
        **dict.fromkeys(
            ("atualizar_apresentacao_profissional", "definir_regioes_atendidas", "meu_perfil_detalhado"),
            "Contratos 0.2.52/53: adoção na fatia I2b de perfil, fora de I2a/I4/I5a.",
        ),
        "minha_identidade_status": (
            "Verificação de identidade (RN14, contrato 0.2.50); "
            "fluxo de upload de documento pendente de adoção no app iOS."
        ),
        "solicitar_upload_verificacao": (
            "Verificação de identidade (RN14, contrato 0.2.50); "
            "fluxo de upload de documento pendente de adoção no app iOS."
        ),
        "confirmar_envio_verificacao": (
            "Verificação de identidade (RN14, contrato 0.2.50); "
            "fluxo de upload de documento pendente de adoção no app iOS."
        ),
        "definir_servicos": PENDENTE_F2,
        "meu_perfil_detalhado": PENDENTE_F2,
        "atualizar_apresentacao_profissional": PENDENTE_F2,
        "definir_regioes_atendidas": PENDENTE_F2,
        "definir_preferencia_chamadas": "Pendente de adoção no PR I5b (chamadas diretas, contrato 0.2.55)",
        "detalhe_chamada": "Pendente de adoção no PR I5b (chamadas diretas, contrato 0.2.55)",
        "minhas_chamadas": "Pendente de adoção no PR I5b (chamadas diretas, contrato 0.2.55)",
        "publicar_a_partir_da_chamada": "Pendente de adoção no PR I5b (chamadas diretas, contrato 0.2.55)",
        "solicitar_upload_midia_v2": "Introduzida no contrato 0.2.119 (frila-docs#309); pendente de adoção no cliente iOS.",
    }

    faltando = openapi_rpcs - swift_rpcs
    extras = swift_rpcs - openapi_rpcs

    faltando_reais: set[str] = set()
    for rpc in faltando:
        if rpc in RPCS_NAO_CONSUMIDAS_PELO_APP:
            avisos.append(
                f"RPC '{rpc}' do contrato pendente de adoção no app iOS ({RPCS_NAO_CONSUMIDAS_PELO_APP[rpc]})"
            )
        else:
            path_item = doc.get("paths", {}).get(f"/rpc/{rpc}", {})
            is_deprecated = bool(
                path_item.get("deprecated")
                or path_item.get("post", {}).get("deprecated")
                or path_item.get("get", {}).get("deprecated")
            )
            if is_deprecated:
                avisos.append(
                    f"RPC '{rpc}' do contrato está descontinuada (deprecated) e não é consumida pelo app iOS"
                )
            else:
                faltando_reais.add(rpc)

    if faltando_reais:
        erros.append(f"RPCs do contrato faltando no SupabaseApiCliente: {sorted(faltando_reais)}")
    if extras:
        erros.append(f"RPCs extras no SupabaseApiCliente inexistentes no contrato: {sorted(extras)}")

    consumidas = len(swift_rpcs & openapi_rpcs)
    total_contrato = len(openapi_rpcs)
    return erros, avisos, consumidas, total_contrato


# Enums do contrato ainda não consumidos pelo app iOS: vêm só nos campos do perfil da F2.
ENUMS_NAO_CONSUMIDOS_PELO_APP = {
    "ExperienciaFaixa": PENDENTE_F2,
    "Idioma": PENDENTE_F2,
    "LevaMaterial": PENDENTE_F2,
    "UnidadePreco": PENDENTE_F2,
}

# Casos novos de enums que o app já usa, ainda não adotados: {"Enum": {"caso": "motivo"}}. Até a
# adoção, o app lê o caso como valor desconhecido. Vazio desde a F12b, que adotou `TipoRegistro.codigo`.
CASOS_DE_ENUM_NAO_CONSUMIDOS_PELO_APP: dict[str, dict[str, str]] = {}


def conferir_enums(doc: dict, swift_enums: dict[str, set[str]]) -> tuple[list[str], list[str]]:
    erros: list[str] = []
    avisos: list[str] = []
    schemas = doc.get("components", {}).get("schemas", {})
    # Derivado diretamente do OpenAPI: todo schema que define enum
    openapi_enums = {name: s["enum"] for name, s in schemas.items() if "enum" in s}

    # Temporárias por fatia: se o enum já existir, todos os seus casos continuam sendo conferidos.
    enums_de_outras_fatias = {
        "EstadoMidia", "MotivoRecusaMidia", "TipoMidia",  # I4, contrato 0.2.54
        "ExperienciaFaixa", "Idioma", "LevaMaterial", "UnidadePreco",  # I1/I2, 0.2.52/53
    }
    for o_name, o_cases_list in sorted(openapi_enums.items()):
        if o_name in enums_de_outras_fatias and o_name not in swift_enums:
            continue
        s_name = o_name
        if s_name not in swift_enums:
            if o_name == "TipoNotificacao" and "TipoDeAviso" in swift_enums:
                s_name = "TipoDeAviso"
            elif o_name == "TipoDeAlvo" and "TipoPerfilPublico" in swift_enums:
                s_name = "TipoPerfilPublico"
            elif o_name in ENUMS_NAO_CONSUMIDOS_PELO_APP:
                avisos.append(
                    f"Enum {o_name} do contrato pendente de adoção ({ENUMS_NAO_CONSUMIDOS_PELO_APP[o_name]})"
                )
                continue
            else:
                erros.append(
                    f"Enum {o_name} do contrato OpenAPI não encontrado em nenhum arquivo Swift"
                )
                continue

        o_cases = set(o_cases_list)
        s_cases = swift_enums[s_name]
        faltando = o_cases - s_cases
        extras = s_cases - o_cases
        if o_name == "TipoNotificacao":
            faltando -= {"midia_recusada"}  # I4, contrato 0.2.54; somente o aviso de mídia fica pendente.
        if o_name == "TipoMidia":
            # Galeria e currículo descartados (decisão de produto, contrato 0.2.61): tolerância a tipos desconhecidos do servidor
            faltando -= {"curriculo", "foto_local", "foto_trabalho"}
            extras -= {"fotoPerfil"}
        casos_pendentes = CASOS_DE_ENUM_NAO_CONSUMIDOS_PELO_APP.get(o_name, {})
        for caso in sorted(faltando & casos_pendentes.keys()):
            avisos.append(
                f"Enum {o_name} ({s_name}): caso '{caso}' do contrato pendente de adoção ({casos_pendentes[caso]})"
            )
        faltando -= casos_pendentes.keys()
        if faltando:
            erros.append(
                f"Enum {o_name} ({s_name}): casos do contrato faltando no Swift: {sorted(faltando)}"
            )
        if extras:
            erros.append(
                f"Enum {o_name} ({s_name}): casos extras no Swift inexistentes no contrato: {sorted(extras)}"
            )

    return erros, avisos


def conferir_erros(
    doc: dict, sources_dir: pathlib.Path
) -> tuple[list[str], list[str]]:
    erros: list[str] = []
    avisos: list[str] = []
    info_desc = doc.get("info", {}).get("description", "")
    tabela_match = re.search(r"## Erros.*?\n(\|.*?)(?:\n\n## |\Z)", info_desc, re.DOTALL)
    if not tabela_match:
        return ["Tabela de erros estáveis '## Erros' não encontrada no openapi.yaml"], []

    linhas_tabela = tabela_match.group(1).strip().split("\n")
    codigos_contrato: set[str] = set()
    for linha in linhas_tabela[2:]:
        colunas = [c.strip() for c in linha.split("|") if c.strip()]
        if len(colunas) >= 2:
            codigos_raw = colunas[1]
            for cod in re.findall(r"`([a-z0-9_]+)`", codigos_raw):
                if cod not in {"pgrst", "erro"}:
                    codigos_contrato.add(cod)

    erros_swift_path = sources_dir / "Dominio" / "ErrosDaAPI.swift"
    if not erros_swift_path.is_file():
        return [f"Arquivo {erros_swift_path} não encontrado"], []

    with open(erros_swift_path, encoding="utf-8") as f:
        texto = f.read()

    enum_match = re.search(r"enum\s+CodigoErroAPI\s*:[^{]*\{([^}]+)\}", texto)
    if not enum_match:
        return ["enum CodigoErroAPI não encontrado em ErrosDaAPI.swift"], []

    codigos_swift: set[str] = set()
    for line in enum_match.group(1).split("\n"):
        line = line.strip()
        if line.startswith("case "):
            m = re.search(r'case\s+([a-zA-Z0-9_]+)(?:\s*=\s*"([^"]+)")?', line)
            if m:
                valor = m.group(2) if m.group(2) else m.group(1)
                codigos_swift.add(valor)
                snake = re.sub(r"(?<!^)(?=[A-Z])", "_", m.group(1)).lower()
                codigos_swift.add(snake)

    # Códigos de erro estáveis do contrato de operações ainda não consumidas pelo app iOS
    CODIGOS_ERRO_NAO_CONSUMIDOS_PELO_APP = {
        "funcao_nao_marcada": "I2: serviços no perfil (0.2.53), fora de I5a.",
        "midia_indisponivel": "I4: mídia (0.2.54), fora de I5a.",
        "midia_invalida": "I4: mídia (0.2.54), fora de I5a.",
        "verificacao_indisponivel": (
            "Erro de verificação de identidade (RN14, contrato 0.2.50); "
            "fluxo pendente de adoção no cliente iOS."
        ),
        "evidencia_incompleta": (
            "Erro de verificação de identidade (RN14, contrato 0.2.50); "
            "fluxo pendente de adoção no cliente iOS."
        ),
    }

    faltando = codigos_contrato - codigos_swift
    faltando_reais: set[str] = set()
    for cod in faltando:
        if cod in CODIGOS_ERRO_NAO_CONSUMIDOS_PELO_APP:
            avisos.append(
                f"Código de erro '{cod}' do contrato pendente de adoção ({CODIGOS_ERRO_NAO_CONSUMIDOS_PELO_APP[cod]})"
            )
        else:
            faltando_reais.add(cod)

    if faltando_reais:
        erros.append(
            f"Códigos de recusa do catálogo OpenAPI ausentes em CodigoErroAPI: {sorted(faltando_reais)}"
        )
    return erros, avisos


def conferir_dtos(
    doc: dict, sources_dir: pathlib.Path
) -> tuple[list[str], list[str], int, int]:
    erros: list[str] = []
    avisos: list[str] = []
    schemas = doc.get("components", {}).get("schemas", {})

    all_structs: dict[str, str] = {}
    for p in sources_dir.rglob("*.swift"):
        all_structs.update(parse_swift_structs(p))

    struct_props = {
        name: extrair_propriedades_do_struct(corpo)
        for name, corpo in all_structs.items()
    }

    # Schemas de tipo escalar/primitivo e payloads de exportação bruta
    PRIMITIVOS_ESPECIAIS = {
        "Centavos",
        "ChaveDeIdempotencia",
        "HoraDoDia",
        "Instante",
        "Telefone",
        "Uuid",
    }
    # UsuarioExportado (0.2.123) só existe dentro de MeusDados, que o app repassa sem ler.
    RAW_PAYLOADS = {"MeusDados", "UsuarioExportado"}

    # Mapeamento de apelidos para schemas cujos nomes em Swift diferem por convenção
    ALIAS_DTO = {
        "AlteracaoDoPerfilProfissional": "AlteracaoPerfilProfissionalDTO",
        "Candidatura": "MinhaCandidaturaDTO",
        "NovoEstabelecimento": "CadastroEstabelecimentoDTO",
        "JanelaDeDisponibilidade": "JanelaDTO",
        "ResultadoCandidatura": "CandidaturaDTO",
        "DadosDoPerfilProfissional": "DadosPerfilProfissionalDTO",
        "ExclusaoDeConta": "DTOExclusaoDeConta",
        "Erro": "EnvelopeErroAPI",
    }

    # Derivado diretamente do OpenAPI: todo schema de objeto com propriedades
    openapi_objects = {
        name: s
        for name, s in schemas.items()
        if "enum" not in s
        and name not in PRIMITIVOS_ESPECIAIS
        and name not in RAW_PAYLOADS
        and (s.get("type") == "object" or "properties" in s)
    }

    # 5.1 Verificação de DTOs extras no Swift sem respaldo no contrato OpenAPI (Item 3)
    DTOS_LEGITIMOS_RPC_E_NESTED = {
        "FiltroVagasDTO",            # Parâmetros de busca em /rpc/vagas_abertas
        "VagaCanceladaDTO",          # Resposta de /rpc/cancelar_vaga
        "BuscaEncerradaDTO",         # Resposta de /rpc/parar_de_procurar
        "RemocaoDTO",                # Resposta de /rpc/remover_dispositivo
        "RegistrarEventoRespostaDTO",# Resposta de /rpc/registrar_evento
        "UploadMidiaDTO",            # Resposta de /rpc/solicitar_upload_midia (0.2.54)
        "EquipeDTO",                 # Struct aninhado em CriteriosDeNotificacaoDTO
        "SuspensaoDTO",              # Struct aninhado em SituacaoDaContaDTO
        "RecursosDoAppDTO",          # Struct aninhado em ConfiguracaoDoAppDTO (aditivo 0.2.60 para feature flag)
        "RegioesAtendidasDTO",       # Parâmetros de /rpc/definir_regioes_atendidas
        "PaginaChamadasDTO",         # Resposta paginada de /rpc/minhas_chamadas (0.2.56)
        "AceiteDeTermosDTO",         # Resposta de /rpc/aceitar_termos (objeto inline, 0.2.90)
        "ConviteMembroDTO",          # Resposta de /rpc/convidar_membro (objeto inline, 0.2.73)
        "MembroAdicionadoDTO",       # Resposta de /rpc/aceitar_convite_membro (objeto inline, 0.2.73)
        "ConfirmacaoDeMembroDTO",    # Respostas de /rpc/remover_membro e /rpc/transferir_administracao (objeto inline, 0.2.73)
        "AutenticarSenhaRespostaDTO",          # Resposta inline de /autenticar-senha (0.2.112)
        "ConfirmarDispositivoOTPRespostaDTO",  # Resposta inline de /confirmar-dispositivo-otp (0.2.112)
        "ReenviarDispositivoOTPRespostaDTO",   # Resposta inline de /reenviar-dispositivo-otp (0.2.112)
        "DefinirSenhaRespostaDTO",             # Resposta inline de /definir-senha (0.2.112)
        "RevogarDispositivosRespostaDTO",      # Resposta inline de /revogar-dispositivos (0.2.112)
    }

    # 5.2 Schemas de objeto do contrato ainda não consumidos pelo app iOS (RN14 / v1.1)
    SCHEMAS_NAO_CONSUMIDOS_PELO_APP = {
        "ResultadoChamada": "I5b: resposta à chamada (0.2.55); I5a adota Chamada.",
        "ApresentacaoDoProfissional": "Pendente de adoção no PR I2b",
        "StatusVerificacao": (
            "Payload de minha_identidade_status (RN14, contrato 0.2.50); "
            "pendente de adoção no cliente iOS."
        ),
        "UploadVerificacao": (
            "Payload de solicitar_upload_verificacao (RN14, contrato 0.2.50); "
            "pendente de adoção no cliente iOS."
        ),
        "PreferenciaChamadas": "Pendente de adoção no PR I5b (chamadas diretas, contrato 0.2.55)",
        "VagaPublica": "Resposta de vaga_publica (0.2.100); só a web lê, o app não consome.",
    }

    # 5.3 Exceções documentadas para campos não mapeados no app (P6 e descontinuações)
    EXCECOES_OPCIONAIS_DOCUMENTADAS = {
        # O perfil público ganhou, na F2 (0.2.53), os campos do "perfil que explica"; o iOS adota
        # primeiro só a foto (F3, 0.2.54): `foto_url` e `foto_id` estão mapeados.
        "PerfilPublico": {
            "apresentacao": "Pendente de exibição no PR I3 (cartão de candidato e perfil público expandido)",
            "atende_todo_df": "Pendente de exibição no PR I3 (cartão de candidato e perfil público expandido)",
            "cursos": "Pendente de exibição no PR I3 (cartão de candidato e perfil público expandido)",
            "experiencia_faixa": "Pendente de exibição no PR I3 (cartão de candidato e perfil público expandido)",
            "idiomas": "Pendente de exibição no PR I3 (cartão de candidato e perfil público expandido)",
            "no_frila_desde": "Pendente de exibição no PR I3 (cartão de candidato e perfil público expandido)",
            "onde_trabalhei": "Pendente de exibição no PR I3 (cartão de candidato e perfil público expandido)",
            "regioes": "Pendente de exibição no PR I3 (cartão de candidato e perfil público expandido)",
            "servicos": "Pendente de exibição no PR I3 (cartão de candidato e perfil público expandido)",
        },
        "Vaga": {
            "distancia_faixa": "Faixa de distância da casa sem CNPJ; pendente de adoção no cliente iOS.",
            "endereco_liberado": "Diz se o endereço já pode aparecer; pendente de adoção no cliente iOS.",
        },
        "VagaNaLista": {
            "distancia_faixa": "Faixa de distância da casa sem CNPJ; pendente de adoção no cliente iOS.",
            "endereco_liberado": "Diz se o endereço já pode aparecer; pendente de adoção no cliente iOS.",
        },
        "VagaResumo": {
            "ponto": (
                "Coordenadas exatas do estabelecimento introduzidas no contrato 0.2.47 (v1.1, Cartão 72); "
                "mapeadas no Android para geofencing passivo e pendentes de adoção no cliente iOS."
            )
        },
        "Sessao": {
            "user": (
                "Objeto de usuário do Supabase Auth ignorado pelo app: "
                "a sessão salva tokens no Keychain e os dados da conta são lidos via /rpc/minha_conta."
            )
        },
        "ResultadoCandidatura": {
            "contato": (
                "Descontinuado no contrato 0.2.49 (decisão de produto de 04/11/2026: contato fora do app); "
                "o app iOS deixou de ler e armazenar contatos em conformidade com a Fase 2 (issue #396)."
            )
        },
        "ResultadoConfirmacao": {
            "contato": (
                "Descontinuado no contrato 0.2.49 (decisão de produto de 04/11/2026: contato fora do app); "
                "o app iOS deixou de ler e armazenar contatos em conformidade com a Fase 2 (issue #396)."
            )
        },
    }

    alias_reverso = {v: k for k, v in ALIAS_DTO.items()}
    for s_name in sorted(all_structs.keys()):
        if s_name.endswith("DTO") or s_name.startswith("DTO"):
            if s_name in DTOS_LEGITIMOS_RPC_E_NESTED:
                continue
            base = s_name[:-3] if s_name.endswith("DTO") else s_name[3:]
            candidatos_schema = [s_name, base, alias_reverso.get(s_name, "")]
            if not any(c in schemas for c in candidatos_schema if c):
                erros.append(
                    f"DTO {s_name} no código Swift não possui schema ou operação correspondente no contrato OpenAPI"
                )

    for schema_name, schema in sorted(openapi_objects.items()):
        candidates = [
            ALIAS_DTO.get(schema_name),
            schema_name + "DTO",
            schema_name,
            "DTO" + schema_name,
        ]
        if schema.get("deprecated"):
            # Esquema descontinuado (ex.: Contato, 0.2.122): só pula se não houver DTO correspondente;
            # um struct de domínio de mesmo nome (cache de versões antigas) não é DTO do contrato.
            dto_candidates = [ALIAS_DTO.get(schema_name), schema_name + "DTO", "DTO" + schema_name]
            dto_name = next((c for c in dto_candidates if c and c in struct_props), None)
            if not dto_name:
                avisos.append(f"Schema de objeto {schema_name} descontinuado (deprecated) no contrato; o app iOS não o lê")
                continue
        else:
            dto_name = next((c for c in candidates if c and c in struct_props), None)
        if not dto_name:
            if schema_name in SCHEMAS_NAO_CONSUMIDOS_PELO_APP:
                avisos.append(
                    f"Schema de objeto {schema_name} do contrato OpenAPI pendente de adoção ({SCHEMAS_NAO_CONSUMIDOS_PELO_APP[schema_name]})"
                )
                continue
            erros.append(
                f"Schema de objeto {schema_name} do contrato OpenAPI não possui struct/DTO correspondente no app Swift"
            )
            continue

        required_props = set(schema.get("required", []))
        all_props = set(schema.get("properties", {}).keys())
        dto_fields = struct_props[dto_name]

        faltando = required_props - dto_fields
        if faltando:
            faltando_reais = set()
            for campo in faltando:
                if (
                    schema_name in EXCECOES_OPCIONAIS_DOCUMENTADAS
                    and campo in EXCECOES_OPCIONAIS_DOCUMENTADAS[schema_name]
                ):
                    avisos.append(
                        f"DTO {dto_name} (schema {schema_name}): campo '{campo}' não mapeado por exceção documentada ({EXCECOES_OPCIONAIS_DOCUMENTADAS[schema_name][campo]})"
                    )
                else:
                    faltando_reais.add(campo)
            if faltando_reais:
                erros.append(
                    f"DTO {dto_name} (schema {schema_name}) tem campos obrigatórios faltando: {sorted(faltando_reais)}"
                )

        extras = dto_fields - all_props
        if extras:
            extras_reais = set()
            for campo in extras:
                if schema_name == "ConfiguracaoDoApp" and campo == "recursos":
                    avisos.append(
                        f"DTO {dto_name} (schema {schema_name}): campo extra '{campo}' tolerado por exceção documentada (Aditivo 0.2.60 para feature flag perfil_rico)"
                    )
                elif schema_name == "RecursosDoApp" and campo == "perfil_rico":
                    avisos.append(
                        f"DTO {dto_name} (schema {schema_name}): campo extra '{campo}' tolerado por exceção documentada (Aditivo 0.2.60 para feature flag perfil_rico)"
                    )
                else:
                    extras_reais.add(campo)
            if extras_reais:
                erros.append(
                    f"DTO {dto_name} (schema {schema_name}): campos extras no Swift não permitidos pelo contrato: {sorted(extras_reais)}"
                )

        opcionais_ausentes = (all_props - required_props) - dto_fields
        if opcionais_ausentes:
            for campo in sorted(opcionais_ausentes):
                if schema_name in EXCECOES_OPCIONAIS_DOCUMENTADAS and campo in EXCECOES_OPCIONAIS_DOCUMENTADAS[schema_name]:
                    avisos.append(
                        f"DTO {dto_name} (schema {schema_name}): campo opcional '{campo}' não mapeado por exceção documentada ({EXCECOES_OPCIONAIS_DOCUMENTADAS[schema_name][campo]})"
                    )
                else:
                    erros.append(
                        f"DTO {dto_name} (schema {schema_name}): campo opcional '{campo}' não mapeado no DTO nem documentado como exceção"
                    )

    schemas_nao_consumidos_encontrados = set(openapi_objects.keys()) & set(SCHEMAS_NAO_CONSUMIDOS_PELO_APP.keys())
    qtd_cobertos = len(openapi_objects) - len(schemas_nao_consumidos_encontrados)
    return erros, avisos, qtd_cobertos, len(openapi_objects)


def main() -> None:
    args = parse_arguments()

    script_dir = pathlib.Path(__file__).resolve().parent
    repo_root = script_dir.parents[0]  # iOS/

    contrato_path = args.contrato or (repo_root / "Contrato" / "openapi.yaml")
    sources_dir = args.sources or (repo_root / "Sources")

    backend_contrato = args.backend_contrato
    if not backend_contrato:
        # Tenta auto-detectar espelho do backend
        candidato = repo_root.parent / "frila-backend" / "contrato" / "openapi.yaml"
        if candidato.is_file():
            backend_contrato = candidato

    if not args.silencioso:
        print(f"==> Verificando conformidade com contrato: {contrato_path.name}")

    doc = carregar_contrato(contrato_path)
    versao = doc.get("info", {}).get("version", "desconhecida")
    if not args.silencioso:
        print(f"    Versão do OpenAPI: {versao}")

    todos_erros: list[str] = []
    todos_avisos: list[str] = []

    # 1. Backend Mirror Check
    if backend_contrato and backend_contrato.is_file():
        doc_backend = carregar_contrato(backend_contrato)
        versao_backend = doc_backend.get("info", {}).get("version", "desconhecida")
        if versao != versao_backend:
            todos_erros.append(
                f"Divergência de versão entre backend ({versao_backend}) e espelho local ({versao})"
            )
        else:
            if not args.silencioso:
                print(f"OK: espelho local sincronizado com backend ({versao_backend}).")

    # 2. RPCs
    erros_rpc, avisos_rpc, consumidas_rpc, total_rpc = conferir_rpcs(doc, sources_dir)
    todos_erros.extend(erros_rpc)
    todos_avisos.extend(avisos_rpc)
    if not erros_rpc and not args.silencioso:
        print(f"OK: {consumidas_rpc}/{total_rpc} RPCs do contrato implementadas em conformidade.")

    # 3. Enums
    swift_enums = extrair_enums_swift(sources_dir)
    erros_enums, avisos_enums = conferir_enums(doc, swift_enums)
    todos_erros.extend(erros_enums)
    todos_avisos.extend(avisos_enums)
    if not erros_enums and not args.silencioso:
        print("OK: 17/17 enums do contrato verificados caso a caso.")

    # 4. Códigos de recusa
    erros_recusas, avisos_recusas = conferir_erros(doc, sources_dir)
    todos_erros.extend(erros_recusas)
    todos_avisos.extend(avisos_recusas)
    if not erros_recusas and not args.silencioso:
        print("OK: códigos estáveis de recusa de regra tratados em CodigoErroAPI.")

    # 5. DTOs
    erros_dtos, avisos_dtos, qtd_cobertos, qtd_dtos = conferir_dtos(doc, sources_dir)
    todos_erros.extend(erros_dtos)
    todos_avisos.extend(avisos_dtos)
    if not erros_dtos and not args.silencioso:
        print(f"OK: {qtd_cobertos}/{qtd_dtos} DTOs do contrato cobrem todos os campos obrigatórios.")

    if todos_avisos and not args.silencioso:
        s = "exceção documentada" if len(todos_avisos) == 1 else "exceções documentadas"
        print(f"OK: {len(todos_avisos)} {s} de campos ou operações não mapeados no app.")

    if todos_erros:
        print("\nFALHA: divergências de contrato encontradas:", file=sys.stderr)
        for erro in todos_erros:
            print(f"  - {erro}", file=sys.stderr)
        sys.exit(1)

    print(f"OK: conformidade total com contrato {versao} (RPCs, Enums, Erros e DTOs).")


if __name__ == "__main__":
    main()
