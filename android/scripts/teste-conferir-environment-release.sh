#!/usr/bin/env bash
# Teste do conferir-environment-release.sh com um `gh` falso: nenhuma chamada à rede.
set -euo pipefail

AQUI="$(cd "$(dirname "$0")" && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

cat >"$TMP/gh" <<'FALSO'
#!/usr/bin/env bash
case "$2" in
  */deployment-branch-policies) [ -n "${POLITICAS:-}" ] && echo "$POLITICAS" ;;
  *) [ -n "${DADOS:-}" ] && echo "$DADOS" ;;
esac
FALSO
chmod +x "$TMP/gh"

REVISOR='{"protection_rules":[{"type":"branch_policy"},{"type":"required_reviewers"}],"deployment_branch_policy":{"custom_branch_policies":true}}'
SEM_REVISOR='{"protection_rules":[{"type":"branch_policy"}],"deployment_branch_policy":{"custom_branch_policies":true}}'
SEM_RESTRICAO='{"protection_rules":[{"type":"required_reviewers"}],"deployment_branch_policy":null}'
SO_MAIN='{"branch_policies":[{"name":"main","type":"branch"}]}'

falhas=0
caso() { # caso <passa|falha> <descrição> <dados> <políticas>
  local saiu=passa
  PATH="$TMP:$PATH" GITHUB_REPOSITORY=dono/repo DADOS="$3" POLITICAS="$4" \
    "$AQUI/conferir-environment-release.sh" >/dev/null 2>&1 || saiu=falha
  if [ "$saiu" = "$1" ]; then echo "  ok: $2"; else echo "  FALHOU: $2 (esperava $1)"; falhas=1; fi
}

caso passa "revisor e só a main" "$REVISOR" "$SO_MAIN"
caso falha "Environment inexistente" "" "$SO_MAIN"
caso falha "sem proteção nenhuma (criado sozinho)" '{"protection_rules":[],"deployment_branch_policy":null}' "$SO_MAIN"
caso falha "sem revisor" "$SEM_REVISOR" "$SO_MAIN"
caso falha "qualquer branch" "$SEM_RESTRICAO" "$SO_MAIN"
caso falha "tag v* permitida" "$REVISOR" '{"branch_policies":[{"name":"main","type":"branch"},{"name":"v*","type":"tag"}]}'
caso falha "curinga" "$REVISOR" '{"branch_policies":[{"name":"*","type":"branch"}]}'
caso falha "lista vazia" "$REVISOR" '{"branch_policies":[]}'
caso falha "políticas ilegíveis" "$REVISOR" ""
exit "$falhas"
