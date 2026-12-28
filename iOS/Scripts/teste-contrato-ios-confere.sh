#!/bin/bash
# Exercita o contrato público de contrato-ios-confere.sh com cenários sintéticos de deriva.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
SCRIPT="$SCRIPT_DIR/contrato-ios-confere.sh"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
CONTRATO_OFICIAL="$ROOT_DIR/Contrato/openapi.yaml"
SOURCES_OFICIAL="$ROOT_DIR/Sources"

TMPDIR_TESTE="$(mktemp -d "${TMPDIR:-/tmp}/frila-contrato-confere.XXXXXX")"
trap 'rm -rf "$TMPDIR_TESTE"' EXIT

[[ -x "$SCRIPT" ]] || { echo "FALHA: verificador não executável: $SCRIPT" >&2; exit 1; }

esperar_aprovacao() {
  local saida
  if ! saida="$("$SCRIPT" "$@" 2>&1)"; then
    echo "FALHA: o caso conforme foi reprovado: $saida" >&2
    exit 1
  fi
  [[ "$saida" == *"OK: conformidade total com contrato"* ]] || {
    echo "FALHA: aprovação sem mensagem esperada: $saida" >&2
    exit 1
  }
}

esperar_reprovacao() {
  local descricao="$1" motivo="$2"
  shift 2
  local saida
  if saida="$("$SCRIPT" "$@" 2>&1)"; then
    echo "FALHA: $descricao deveria reprovar, mas passou: $saida" >&2
    exit 1
  fi
  [[ "$saida" == *"$motivo"* ]] || {
    echo "FALHA: $descricao reprovou pelo motivo errado: $saida (esperava conter: '$motivo')" >&2
    exit 1
  }
}

# 1. Caso base: repositório atual em conformidade
esperar_aprovacao --contrato "$CONTRATO_OFICIAL" --sources "$SOURCES_OFICIAL"

# Prepara ambiente temporário com cópia isolada para injeção de defeitos
mkdir -p "$TMPDIR_TESTE/Contrato"
cp "$CONTRATO_OFICIAL" "$TMPDIR_TESTE/Contrato/openapi.yaml"
cp -R "$SOURCES_OFICIAL" "$TMPDIR_TESTE/Sources"

# 2. RPC faltando no app
cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-rpc-faltando.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-rpc-faltando.yaml'
texto = open(caminho).read().replace('/rpc/abrir_suporte:', '/rpc/operacao_fantasma:\n    post:\n      summary: Fantasma\n  /rpc/abrir_suporte:')
open(caminho, 'w').write(texto)
"

esperar_reprovacao "RPC faltando no app" \
  "RPCs do contrato faltando no SupabaseApiCliente: ['operacao_fantasma']" \
  --contrato "$TMPDIR_TESTE/Contrato/openapi-rpc-faltando.yaml" \
  --sources "$TMPDIR_TESTE/Sources"

# 3. RPC extra no app inexistente no contrato
cp -R "$TMPDIR_TESTE/Sources" "$TMPDIR_TESTE/Sources-rpc-extra"
python3 -c "
caminho = '$TMPDIR_TESTE/Sources-rpc-extra/Dados/SupabaseApiCliente.swift'
texto = open(caminho).read().replace('rpc(\"minha_conta\")', 'rpc(\"minha_conta\"); _ = try await rpc(\"rota_inventada\")')
open(caminho, 'w').write(texto)
"

esperar_reprovacao "RPC extra no app" \
  "RPCs extras no SupabaseApiCliente inexistentes no contrato: ['rota_inventada']" \
  --contrato "$CONTRATO_OFICIAL" \
  --sources "$TMPDIR_TESTE/Sources-rpc-extra"

# 4. Caso de Enum faltando no Swift
cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-enum-faltando.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-enum-faltando.yaml'
texto = open(caminho).read().replace('[publicada, preenchida, encerrada, cancelada]', '[publicada, preenchida, encerrada, cancelada, congelada]')
open(caminho, 'w').write(texto)
"

esperar_reprovacao "Enum com caso faltando no Swift" \
  "casos do contrato faltando no Swift: ['congelada']" \
  --contrato "$TMPDIR_TESTE/Contrato/openapi-enum-faltando.yaml" \
  --sources "$TMPDIR_TESTE/Sources"

# 5. Código de recusa do catálogo ausente em CodigoErroAPI
cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-erro-faltando.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-erro-faltando.yaml'
texto = open(caminho).read().replace('    | 429 | \`limite_excedido\` |', '    | 422 | \`fraude_detectada\` | Fraude |\n    | 429 | \`limite_excedido\` |')
open(caminho, 'w').write(texto)
"

esperar_reprovacao "Código de erro ausente em CodigoErroAPI" \
  "Códigos de recusa do catálogo OpenAPI ausentes em CodigoErroAPI: ['fraude_detectada']" \
  --contrato "$TMPDIR_TESTE/Contrato/openapi-erro-faltando.yaml" \
  --sources "$TMPDIR_TESTE/Sources"

# 6. DTO faltando campo obrigatório
cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-dto-faltando.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-dto-faltando.yaml'
texto = open(caminho).read().replace('required: [turno_id, resposta, criada_em]', 'required: [turno_id, resposta, criada_em, campo_novo_obrigatorio]')
open(caminho, 'w').write(texto)
"

esperar_reprovacao "DTO com campo obrigatório faltando" \
  "DTO AvaliacaoDTO (schema Avaliacao) tem campos obrigatórios faltando: ['campo_novo_obrigatorio']" \
  --contrato "$TMPDIR_TESTE/Contrato/openapi-dto-faltando.yaml" \
  --sources "$TMPDIR_TESTE/Sources"

# 7. Arquivo ausente
esperar_reprovacao "Contrato inexistente" \
  "FALHA: arquivo de contrato não encontrado" \
  --contrato "$TMPDIR_TESTE/nao-existe.yaml" \
  --sources "$TMPDIR_TESTE/Sources"

# 8. Enum novo no contrato sem mapeamento no app
cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-enum-novo.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-enum-novo.yaml'
bloco = '\n    NovoEnumNaoMapeado:\n      type: string\n      enum: [caso_a, caso_b]\n'
texto = open(caminho).read().replace('  schemas:', '  schemas:' + bloco)
open(caminho, 'w').write(texto)
"

esperar_reprovacao "Enum novo não mapeado" \
  "Enum NovoEnumNaoMapeado do contrato OpenAPI não encontrado em nenhum arquivo Swift" \
  --contrato "$TMPDIR_TESTE/Contrato/openapi-enum-novo.yaml" \
  --sources "$TMPDIR_TESTE/Sources"

# 9. Schema de objeto novo no contrato sem mapeamento para DTO
cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-schema-novo.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-schema-novo.yaml'
bloco = '\n    NovoSchemaObjeto:\n      type: object\n      properties:\n        campo: { type: string }\n'
texto = open(caminho).read().replace('  schemas:', '  schemas:' + bloco)
open(caminho, 'w').write(texto)
"

esperar_reprovacao "Schema de objeto novo não mapeado" \
  "Schema de objeto NovoSchemaObjeto do contrato OpenAPI não possui struct/DTO correspondente no app Swift" \
  --contrato "$TMPDIR_TESTE/Contrato/openapi-schema-novo.yaml" \
  --sources "$TMPDIR_TESTE/Sources"

# 10. Enum com caso extra no Swift inexistente no contrato OpenAPI
cp -R "$TMPDIR_TESTE/Sources" "$TMPDIR_TESTE/Sources-enum-extra"
python3 -c "
caminho = '$TMPDIR_TESTE/Sources-enum-extra/Dominio/Modelos.swift'
texto = open(caminho).read().replace('case cancelada', 'case cancelada\n    case casoInexistenteNoContrato = \"caso_inexistente\"')
open(caminho, 'w').write(texto)
"

esperar_reprovacao "Enum com caso extra no Swift" \
  "casos extras no Swift inexistentes no contrato: ['caso_inexistente']" \
  --contrato "$CONTRATO_OFICIAL" \
  --sources "$TMPDIR_TESTE/Sources-enum-extra"

# 11. DTO extra no Swift inexistente no contrato OpenAPI (Item 3)
cp -R "$TMPDIR_TESTE/Sources" "$TMPDIR_TESTE/Sources-dto-extra"
python3 -c "
caminho = '$TMPDIR_TESTE/Sources-dto-extra/Dados/DTOsContrato.swift'
texto = open(caminho).read() + '\nstruct DTOInexistenteExtraDTO: Decodable { let campo: String }\n'
open(caminho, 'w').write(texto)
"

esperar_reprovacao "DTO extra no Swift inexistente no contrato" \
  "DTO DTOInexistenteExtraDTO no código Swift não possui schema ou operação correspondente no contrato OpenAPI" \
  --contrato "$CONTRATO_OFICIAL" \
  --sources "$TMPDIR_TESTE/Sources-dto-extra"

# 12. Campo extra em DTO no Swift não mapeado no schema do contrato
cp -R "$TMPDIR_TESTE/Sources" "$TMPDIR_TESTE/Sources-campo-extra"
python3 -c "
caminho = '$TMPDIR_TESTE/Sources-campo-extra/Dados/DTOsContrato.swift'
texto = open(caminho).read().replace('case turnoID = \"turno_id\"', 'case turnoID = \"turno_id\"; case campoFantasma = \"campo_fantasma\"')
open(caminho, 'w').write(texto)
"

esperar_reprovacao "Campo extra em DTO no Swift" \
  "DTO AvaliacaoDTO (schema Avaliacao): campos extras no Swift não permitidos pelo contrato: ['campo_fantasma']" \
  --contrato "$CONTRATO_OFICIAL" \
  --sources "$TMPDIR_TESTE/Sources-campo-extra"

# 13. Campo opcional no contrato não mapeado no Swift e não documentado como exceção (P6)
cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-opcional-sem-excecao.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-opcional-sem-excecao.yaml'
texto = open(caminho).read().replace('        criada_em:\n          \$ref: \'#/components/schemas/Instante\'', '        criada_em:\n          \$ref: \'#/components/schemas/Instante\'\n        campo_opcional_novo:\n          type: string')
open(caminho, 'w').write(texto)
"

esperar_reprovacao "Campo opcional novo no contrato sem exceção documentada" \
  "DTO AvaliacaoDTO (schema Avaliacao): campo opcional 'campo_opcional_novo' não mapeado no DTO nem documentado como exceção" \
  --contrato "$TMPDIR_TESTE/Contrato/openapi-opcional-sem-excecao.yaml" \
  --sources "$TMPDIR_TESTE/Sources"

# 14. RPC descontinuada (deprecated: true) ausente no app é tolerada sem quebrar o gate
cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-rpc-deprecated.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-rpc-deprecated.yaml'
texto = open(caminho).read().replace('/rpc/abrir_suporte:', '/rpc/operacao_legada:\n    post:\n      summary: Legada\n      deprecated: true\n  /rpc/abrir_suporte:')
open(caminho, 'w').write(texto)
"

esperar_aprovacao --contrato "$TMPDIR_TESTE/Contrato/openapi-rpc-deprecated.yaml" --sources "$TMPDIR_TESTE/Sources"

# 15. RPC nova no contrato registrada como pendente de adoção é tolerada
cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-rpc-pendente.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-rpc-pendente.yaml'
texto = open(caminho).read().replace('/rpc/abrir_suporte:', '/rpc/minha_identidade_status:\n    post:\n      summary: Status\n  /rpc/abrir_suporte:')
open(caminho, 'w').write(texto)
"

esperar_aprovacao --contrato "$TMPDIR_TESTE/Contrato/openapi-rpc-pendente.yaml" --sources "$TMPDIR_TESTE/Sources"

# 16. Schema de objeto pendente de adoção registrado no script é tolerado
cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-schema-pendente.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-schema-pendente.yaml'
bloco = '\n    StatusVerificacao:\n      type: object\n      properties:\n        status: { type: string }\n'
texto = open(caminho).read().replace('  schemas:', '  schemas:' + bloco)
open(caminho, 'w').write(texto)
"

esperar_aprovacao --contrato "$TMPDIR_TESTE/Contrato/openapi-schema-pendente.yaml" --sources "$TMPDIR_TESTE/Sources"

# 17. Código de erro estável novo registrado como pendente de adoção é tolerado. A lista de pendentes de erro está
# vazia, então os dois casos dela (17 e 21) rodam uma cópia do conferidor com uma entrada de mentira.
com_erro_pendente() {
  python3 - "$SCRIPT_DIR/conferir-contrato-ios.py" "$TMPDIR_TESTE/conferir-$1.py" "$1" <<'PY'
import sys
origem, destino, codigo = sys.argv[1:4]
texto = open(origem).read()
marca = 'CODIGOS_ERRO_NAO_CONSUMIDOS_PELO_APP: dict[str, str] = {}'
assert texto.count(marca) == 1
open(destino, 'w').write(texto.replace(marca, marca[:-2] + '{"%s": "Pendente de mentira."}' % codigo))
PY
}

cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-erro-pendente.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-erro-pendente.yaml'
texto = open(caminho).read()
marca = '    | 429 | \`limite_excedido\` |'
assert marca in texto
open(caminho, 'w').write(texto.replace(marca, '    | 409 | \`codigo_de_amanha\` | Amanha |\n' + marca, 1))
"

esperar_reprovacao "código de erro novo sem adoção nem pendência" \
  "codigo_de_amanha" \
  --contrato "$TMPDIR_TESTE/Contrato/openapi-erro-pendente.yaml" \
  --sources "$TMPDIR_TESTE/Sources"

com_erro_pendente codigo_de_amanha
saida="$(python3 "$TMPDIR_TESTE/conferir-codigo_de_amanha.py" --contrato "$TMPDIR_TESTE/Contrato/openapi-erro-pendente.yaml" \
  --sources "$TMPDIR_TESTE/Sources" 2>&1)" || { echo "FALHA: erro pendente deveria ser tolerado: $saida" >&2; exit 1; }

# 18. Pendente que o app passou a usar derruba, para a lista não envelhecer
cp -R "$TMPDIR_TESTE/Sources" "$TMPDIR_TESTE/Sources-pendente-usada"
python3 -c "
caminho = '$TMPDIR_TESTE/Sources-pendente-usada/Dados/SupabaseApiCliente.swift'
texto = open(caminho).read().replace('rpc(\"minha_conta\")', 'rpc(\"minha_conta\"); _ = try await rpc(\"notificar_conteudo\")')
open(caminho, 'w').write(texto)
"

esperar_reprovacao "RPC pendente já usada" \
  "RPC 'notificar_conteudo' está na lista de pendentes e o app já a chama" \
  --contrato "$CONTRATO_OFICIAL" \
  --sources "$TMPDIR_TESTE/Sources-pendente-usada"

# 19. Caso de enum pendente já declarado no app derruba. A lista de casos pendentes está vazia: roda uma cópia
# do conferidor com uma entrada de mentira.
python3 - "$SCRIPT_DIR/conferir-contrato-ios.py" "$TMPDIR_TESTE/conferir-caso.py" <<'PY'
import sys
origem, destino = sys.argv[1:3]
texto = open(origem).read()
marca = 'CASOS_DE_ENUM_NAO_CONSUMIDOS_PELO_APP: dict[str, dict[str, str]] = {}'
assert texto.count(marca) == 1
open(destino, 'w').write(texto.replace(marca, marca[:-2] + '{"MotivoDenuncia": {"outro": "Pendente de mentira."}}'))
PY
if saida="$(python3 "$TMPDIR_TESTE/conferir-caso.py" --contrato "$CONTRATO_OFICIAL" --sources "$SOURCES_OFICIAL" 2>&1)"; then
  echo "FALHA: caso de enum pendente já adotado deveria reprovar: $saida" >&2
  exit 1
fi
[[ "$saida" == *"o caso 'outro' está na lista de pendentes e o app já o tem"* ]] || {
  echo "FALHA: caso de enum pendente já adotado reprovou pelo motivo errado: $saida" >&2
  exit 1
}

# 20. Campo novo num schema com pendentes continua derrubando: a exceção vale só para o nome declarado
cp "$TMPDIR_TESTE/Contrato/openapi.yaml" "$TMPDIR_TESTE/Contrato/openapi-campo-novo.yaml"
python3 -c "
caminho = '$TMPDIR_TESTE/Contrato/openapi-campo-novo.yaml'
texto = open(caminho).read()
marca = '        denuncia_urgente:\n'
assert texto.count(marca) == 1
open(caminho, 'w').write(texto.replace(marca, '        campo_de_amanha:\n          type: boolean\n' + marca))
"

esperar_reprovacao "campo novo em schema com pendentes" \
  "campo opcional 'campo_de_amanha' não mapeado" \
  --contrato "$TMPDIR_TESTE/Contrato/openapi-campo-novo.yaml" \
  --sources "$TMPDIR_TESTE/Sources"

# 21. Código de erro pendente que o app já declara derruba
com_erro_pendente nao_encontrado
if saida="$(python3 "$TMPDIR_TESTE/conferir-nao_encontrado.py" --contrato "$CONTRATO_OFICIAL" --sources "$SOURCES_OFICIAL" 2>&1)"; then
  echo "FALHA: código de erro pendente já adotado deveria reprovar: $saida" >&2
  exit 1
fi
[[ "$saida" == *"Código de erro 'nao_encontrado' está na lista de pendentes e o app já o tem"* ]] || {
  echo "FALHA: código de erro pendente já adotado reprovou pelo motivo errado: $saida" >&2
  exit 1
}

echo "OK: autoteste de contrato-ios-confere.sh (21 verificações completas com aprovação e reprovação controlada)."

