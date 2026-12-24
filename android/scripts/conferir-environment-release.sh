#!/usr/bin/env bash
# Falha se o Environment que guarda a chave de upload não estiver protegido: com revisor obrigatório e aceitando só a
# branch `main`. O GitHub cria sozinho, sem proteção, um Environment citado por um job e que não existe.
# Protege contra esquecimento e configuração errada. NÃO protege contra quem edita o workflow: quem segura isso é a
# própria regra do Environment.
#
# Uso: GH_TOKEN=... GITHUB_REPOSITORY=dono/repo conferir-environment-release.sh [environment]
set -euo pipefail

AMBIENTE="${1:-android-release}"
BASE="repos/${GITHUB_REPOSITORY:?}/environments/$AMBIENTE"

falhar() {
  echo "::error::Environment '$AMBIENTE' sem proteção: $1 (docs/android/05-ci-pipeline.md, seção 7)."
  exit 1
}

dados="$(gh api "$BASE")" || falhar "não existe ou não pôde ser lido"
jq -e 'any(.protection_rules[]?; .type == "required_reviewers")' <<<"$dados" >/dev/null ||
  falhar "falta revisor obrigatório"
jq -e '.deployment_branch_policy.custom_branch_policies == true' <<<"$dados" >/dev/null ||
  falhar "falta restringir a 'Selected branches and tags'"

politicas="$(gh api "$BASE/deployment-branch-policies")" || falhar "não deu para ler as branches permitidas"
jq -e '[.branch_policies[] | "\(.type):\(.name)"] == ["branch:main"]' <<<"$politicas" >/dev/null ||
  falhar "só a branch main pode estar na lista, sem tag"
echo "Environment '$AMBIENTE' protegido: revisor obrigatório e só a branch main."
