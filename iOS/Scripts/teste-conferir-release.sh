#!/bin/bash

# Exercita o contrato público de conferir-release.sh com bundles sintéticos.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
SCRIPT="$SCRIPT_DIR/conferir-release.sh"
TMPDIR_TESTE="$(mktemp -d "${TMPDIR:-/tmp}/frila-conformidade.XXXXXX")"

trap 'rm -rf "$TMPDIR_TESTE"' EXIT

[[ -x "$SCRIPT" ]] || {
  echo "FALHA: script de conformidade não encontrado ou não executável: $SCRIPT" >&2
  exit 1
}

entitlements() {
  printf '<plist version="1.0">\n<dict>\n\t<key>aps-environment</key>\n\t<string>%s</string>\n</dict>\n</plist>' "$1"
}

# O caso bom usa um catálogo real: um plist com nome de ícone sem imagem deve falhar.
mkdir -p "$TMPDIR_TESTE/catalogo"
xcrun actool "$SCRIPT_DIR/../Resources/App.xcassets" "$SCRIPT_DIR/../Resources/AppIcon.icon" \
  --compile "$TMPDIR_TESTE/catalogo" --platform iphonesimulator \
  --minimum-deployment-target 17.0 --target-device iphone --app-icon AppIcon \
  --output-partial-info-plist "$TMPDIR_TESTE/icone.plist" >/dev/null

# Compila um executável de verdade com os entitlements na seção em que o Xcode os põe no simulador.
compilar_com_entitlements() {
  local destino="$1"
  entitlements production > "$TMPDIR_TESTE/entitlements.plist"
  xcrun clang -x c -Wl,-sectcreate,__TEXT,__entitlements,"$TMPDIR_TESTE/entitlements.plist" -o "$destino" -
}

novo_app_bom() {
  local nome="$1"
  local app="$TMPDIR_TESTE/$nome.app"
  local plist="$app/Info.plist"

  mkdir -p "$app"
  plutil -create xml1 "$plist"
  plutil -insert CFBundleExecutable -string Frila "$plist"
  plutil -insert CFBundleIconName -string AppIcon "$plist"
  cp "$TMPDIR_TESTE/catalogo/Assets.car" "$app/Assets.car"
  plutil -insert ITSAppUsesNonExemptEncryption -bool NO "$plist"
  plutil -insert FirebaseCrashlyticsCollectionEnabled -bool NO "$plist"
  plutil -insert NSLocationWhenInUseUsageDescription -string 'localização em uso' "$plist"
  plutil -insert NSLocationTemporaryUsageDescriptionDictionary -json '{"CheckIn": "precisão no check-in"}' "$plist"
  plutil -insert UIDeviceFamily -array "$plist"
  plutil -insert UIDeviceFamily.0 -integer 1 "$plist"
  : > "$app/PrivacyInfo.xcprivacy"
  printf 'binario release limpo\n%s\n' "$(entitlements production)" > "$app/Frila"
  chmod +x "$app/Frila"
  printf '%s\n' "$app"
}

esperar_aprovacao() {
  local app="$1"
  local saida
  if ! saida="$("$SCRIPT" "$app" 2>&1)"; then
    echo "FALHA: o caso bom foi reprovado: $saida" >&2
    exit 1
  fi
  [[ "$saida" == *"OK: bundle de Release em conformidade"* ]] || {
    echo "FALHA: aprovação sem mensagem esperada: $saida" >&2
    exit 1
  }
}

esperar_reprovacao() {
  local descricao="$1"
  local motivo="$2"
  local app="$3"
  local saida

  if saida="$("$SCRIPT" "$app" 2>&1)"; then
    echo "FALHA: $descricao deveria reprovar" >&2
    exit 1
  fi
  [[ "$saida" == *"$motivo"* ]] || {
    echo "FALHA: $descricao reprovou pelo motivo errado: $saida" >&2
    exit 1
  }
}

app="$(novo_app_bom bom)"
esperar_aprovacao "$app"
"$SCRIPT" "$app"

# XCTest não pode acompanhar o app, nem como arquivo nem em uma pasta aninhada.
for caminho in 'FrilaTests.xctest' 'Extensao.appex/FrilaTests.xctest'; do
  for tipo in arquivo diretorio; do
    app="$(novo_app_bom "xctest-$tipo-$RANDOM")"
    teste="$app/PlugIns/$caminho"
    mkdir -p "$(dirname "$teste")"
    if [[ "$tipo" == diretorio ]]; then
      mkdir -p "$teste"
    else
      : > "$teste"
    fi
    esperar_reprovacao "XCTest empacotado ($tipo)" "bundle contém teste XCTest em $teste" "$app"
    echo "OK: XCTest reprovado ($tipo): PlugIns/$caminho"
  done
done

# Os valores são sintéticos e montados em partes; a saída deve conter só tipo e arquivo.
for tipo in JWT sb_secret; do
  for caminho in Frila Frameworks/Teste.framework/Teste PlugIns/Extensao.appex/Extensao; do
    app="$(novo_app_bom "segredo-$tipo-$RANDOM")"
    arquivo="$app/$caminho"
    mkdir -p "$(dirname "$arquivo")"
    if [[ "$tipo" == JWT ]]; then
      printf '\0ey%s%s.%s.%s\0' 'J' 'abcdefghijklmnopqr_-' 'conteudo' 'assinatura' >> "$arquivo"
    else
      printf '\0sb_%s_%s\0' 'secret' 'abcdefghijklmnopqr_-' >> "$arquivo"
    fi
    if saida="$("$SCRIPT" "$app" 2>&1)"; then
      echo "FALHA: $tipo em $caminho deveria reprovar" >&2
      exit 1
    fi
    [[ "$saida" == "FALHA: binário de Release contém segredo $tipo em $arquivo" ]] || {
      echo "FALHA: diagnóstico de $tipo em $caminho deve conter somente tipo e arquivo" >&2
      exit 1
    }
    echo "OK: $tipo reprovado em $caminho; diagnóstico sem valor"
  done
done

app="$(novo_app_bom prefixo-da-guarda)"
printf '\0sb_%s_\0' 'secret' >> "$app/Frila"
esperar_aprovacao "$app"
echo "OK: prefixo seco sb_secret_ da guarda aprovado"

app="$(novo_app_bom chaves-publicas)"
printf '\0sb_%s_%s\0AI%s%s\0' 'publishable' 'abcdefghijklmnopqr_-' 'za' 'abcdefghijklmnopqr_-' >> "$app/Frila"
esperar_aprovacao "$app"
echo "OK: chaves públicas sb_publishable e AIza aprovadas"

app="$(novo_app_bom icone-aninhado)"
plutil -remove CFBundleIconName "$app/Info.plist"
plutil -insert CFBundleIcons -json '{"CFBundlePrimaryIcon":{"CFBundleIconName":"AppIcon"}}' "$app/Info.plist"
esperar_aprovacao "$app"

app="$(novo_app_bom sem-icone)"
plutil -remove CFBundleIconName "$app/Info.plist"
esperar_reprovacao "ícone ausente no plist" "bundle sem ícone" "$app"

app="$(novo_app_bom sem-catalogo)"
rm "$app/Assets.car"
esperar_reprovacao "catálogo ausente" "Assets.car não encontrado" "$app"

app="$(novo_app_bom icone-inexistente)"
plutil -replace CFBundleIconName -string Inexistente "$app/Info.plist"
esperar_reprovacao "ícone sem imagem compilada" "não encontrado como imagem em Assets.car" "$app"

app="$(novo_app_bom catalogo-invalido)"
printf 'catálogo inválido' > "$app/Assets.car"
esperar_reprovacao "catálogo inválido" "não foi possível conferir o ícone" "$app"

# C1: o Crashlytics só fica desligado com a chave presente e igual ao booleano false.
app="$(novo_app_bom crashlytics-ausente)"
plutil -remove FirebaseCrashlyticsCollectionEnabled "$app/Info.plist"
esperar_reprovacao "Crashlytics sem a chave" "Info.plist não define FirebaseCrashlyticsCollectionEnabled" "$app"

app="$(novo_app_bom crashlytics-ligado)"
plutil -replace FirebaseCrashlyticsCollectionEnabled -bool YES "$app/Info.plist"
esperar_reprovacao "Crashlytics ligado" "FirebaseCrashlyticsCollectionEnabled deve ser o booleano false (encontrado: bool True)" "$app"

app="$(novo_app_bom crashlytics-texto)"
plutil -replace FirebaseCrashlyticsCollectionEnabled -string NO "$app/Info.plist"
esperar_reprovacao "Crashlytics como texto" "FirebaseCrashlyticsCollectionEnabled deve ser o booleano false (encontrado: str 'NO')" "$app"

app="$(novo_app_bom sem-criptografia)"
plutil -remove ITSAppUsesNonExemptEncryption "$app/Info.plist"
esperar_reprovacao "criptografia ausente" "ITSAppUsesNonExemptEncryption" "$app"

app="$(novo_app_bom criptografia-sim)"
plutil -replace ITSAppUsesNonExemptEncryption -bool YES "$app/Info.plist"
esperar_reprovacao "criptografia verdadeira" "booleano false" "$app"

app="$(novo_app_bom criptografia-string-no)"
plutil -replace ITSAppUsesNonExemptEncryption -string NO "$app/Info.plist"
esperar_reprovacao "criptografia como string NO" "booleano false" "$app"

app="$(novo_app_bom criptografia-array)"
plutil -replace ITSAppUsesNonExemptEncryption -json '[false]' "$app/Info.plist"
esperar_reprovacao "criptografia como array com false" "booleano false" "$app"

app="$(novo_app_bom criptografia-dicionario)"
plutil -replace ITSAppUsesNonExemptEncryption -json '{"valor": false}' "$app/Info.plist"
esperar_reprovacao "criptografia como dicionário com false" "booleano false" "$app"

app="$(novo_app_bom criptografia-string-false)"
plutil -replace ITSAppUsesNonExemptEncryption -string false "$app/Info.plist"
esperar_reprovacao "criptografia como string false" "booleano false" "$app"

app="$(novo_app_bom localizacao-sempre)"
plutil -insert NSLocationAlwaysUsageDescription -string 'localização' "$app/Info.plist"
esperar_reprovacao "localização sempre" "NSLocationAlwaysUsageDescription" "$app"

app="$(novo_app_bom localizacao-sempre-e-em-uso)"
plutil -insert NSLocationAlwaysAndWhenInUseUsageDescription -string 'localização' "$app/Info.plist"
esperar_reprovacao "localização sempre e em uso" "NSLocationAlwaysAndWhenInUseUsageDescription" "$app"

app="$(novo_app_bom localizacao-sempre-futura)"
plutil -insert NSLocationAlwaysFutureUsageDescription -string 'localização' "$app/Info.plist"
esperar_reprovacao "qualquer chave de localização sempre" "NSLocationAlwaysFutureUsageDescription" "$app"

app="$(novo_app_bom rastreamento)"
plutil -insert NSUserTrackingUsageDescription -string 'rastreamento' "$app/Info.plist"
esperar_reprovacao "rastreamento" "NSUserTrackingUsageDescription" "$app"

app="$(novo_app_bom ats-com-excecao)"
plutil -insert NSAppTransportSecurity -json '{"NSAllowsArbitraryLoads": true}' "$app/Info.plist"
esperar_reprovacao "exceção no ATS" "NSAppTransportSecurity" "$app"

app="$(novo_app_bom compartilhamento-de-arquivos)"
plutil -insert UIFileSharingEnabled -bool YES "$app/Info.plist"
esperar_reprovacao "compartilhamento de arquivos" "UIFileSharingEnabled" "$app"

app="$(novo_app_bom documentos-no-lugar)"
plutil -insert LSSupportsOpeningDocumentsInPlace -bool YES "$app/Info.plist"
esperar_reprovacao "documentos abertos no lugar" "LSSupportsOpeningDocumentsInPlace" "$app"

app="$(novo_app_bom esquema-de-url)"
plutil -insert CFBundleURLTypes -json '[{"CFBundleURLSchemes": ["frila"]}]' "$app/Info.plist"
esperar_reprovacao "esquema de URL" "CFBundleURLTypes" "$app"

# Exceção de CFBundleURLTypes: apenas o esquema exato do Google iOS (login com Google).
esquema_google='com.googleusercontent.apps.949809644766-vhebboq8at80j8p2eti0kgslvk2d1ikh'

# (a) Sem CFBundleURLTypes: passa.
app="$(novo_app_bom urltypes-ausente)"
esperar_aprovacao "$app"

# (b) Só o esquema do Google: passa (com ou sem metadados padrão do Xcode).
app="$(novo_app_bom urltypes-google)"
plutil -insert CFBundleURLTypes -json "[{\"CFBundleURLSchemes\": [\"$esquema_google\"]}]" "$app/Info.plist"
esperar_aprovacao "$app"

app="$(novo_app_bom urltypes-google-xcode)"
plutil -insert CFBundleURLTypes -json "[{\"CFBundleTypeRole\": \"Editor\", \"CFBundleURLName\": \"GoogleSignIn\", \"CFBundleURLSchemes\": [\"$esquema_google\"]}]" "$app/Info.plist"
esperar_aprovacao "$app"

# (d) O do Google + outro esquema (no mesmo item e em itens separados): reprova.
app="$(novo_app_bom urltypes-google-mais-outro-mesmo-item)"
plutil -insert CFBundleURLTypes -json "[{\"CFBundleURLSchemes\": [\"$esquema_google\", \"frila\"]}]" "$app/Info.plist"
esperar_reprovacao "Google + outro esquema no mesmo item" "CFBundleURLTypes" "$app"

app="$(novo_app_bom urltypes-google-mais-outro-itens-separados)"
plutil -insert CFBundleURLTypes -json "[{\"CFBundleURLSchemes\": [\"$esquema_google\"]}, {\"CFBundleURLSchemes\": [\"frila\"]}]" "$app/Info.plist"
esperar_reprovacao "Google + outro esquema em itens separados" "CFBundleURLTypes" "$app"

# (e) Parecido (sufixo, prefixo e maiúscula trocada): reprova.
app="$(novo_app_bom urltypes-parecido-sufixo)"
plutil -insert CFBundleURLTypes -json "[{\"CFBundleURLSchemes\": [\"${esquema_google}x\"]}]" "$app/Info.plist"
esperar_reprovacao "esquema parecido com caractere a mais no fim" "CFBundleURLTypes" "$app"

app="$(novo_app_bom urltypes-parecido-prefixo)"
plutil -insert CFBundleURLTypes -json "[{\"CFBundleURLSchemes\": [\"x.${esquema_google}\"]}]" "$app/Info.plist"
esperar_reprovacao "esquema parecido com prefixo" "CFBundleURLTypes" "$app"

app="$(novo_app_bom urltypes-parecido-maiuscula)"
plutil -insert CFBundleURLTypes -json "[{\"CFBundleURLSchemes\": [\"${esquema_google%ikh}IKH\"]}]" "$app/Info.plist"
esperar_reprovacao "esquema parecido com maiúscula trocada" "CFBundleURLTypes" "$app"

# (f) Item sem CFBundleURLSchemes, lista vazia de esquemas, lista vazia de URLTypes ou chave estranha: reprova.
app="$(novo_app_bom urltypes-sem-schemes)"
plutil -insert CFBundleURLTypes -json '[{"CFBundleTypeRole": "Editor"}]' "$app/Info.plist"
esperar_reprovacao "item de CFBundleURLTypes sem CFBundleURLSchemes" "CFBundleURLTypes" "$app"

app="$(novo_app_bom urltypes-schemes-vazio)"
plutil -insert CFBundleURLTypes -json '[{"CFBundleURLSchemes": []}]' "$app/Info.plist"
esperar_reprovacao "item de CFBundleURLTypes com CFBundleURLSchemes vazio" "CFBundleURLTypes" "$app"

app="$(novo_app_bom urltypes-vazio)"
plutil -insert CFBundleURLTypes -json '[]' "$app/Info.plist"
esperar_reprovacao "CFBundleURLTypes vazio" "CFBundleURLTypes" "$app"

app="$(novo_app_bom urltypes-chave-estranha)"
plutil -insert CFBundleURLTypes -json "[{\"CFBundleURLSchemes\": [\"$esquema_google\"], \"CFBundleURLIconFile\": \"icone\"}]" "$app/Info.plist"
esperar_reprovacao "item de CFBundleURLTypes com chave estranha" "CFBundleURLTypes" "$app"

app="$(novo_app_bom sem-localizacao-em-uso)"
plutil -remove NSLocationWhenInUseUsageDescription "$app/Info.plist"
esperar_reprovacao "texto de localização em uso ausente" "NSLocationWhenInUseUsageDescription" "$app"

app="$(novo_app_bom localizacao-em-uso-vazia)"
plutil -replace NSLocationWhenInUseUsageDescription -string '' "$app/Info.plist"
esperar_reprovacao "texto de localização em uso vazio" "NSLocationWhenInUseUsageDescription" "$app"

app="$(novo_app_bom sem-precisao-temporaria)"
plutil -remove NSLocationTemporaryUsageDescriptionDictionary "$app/Info.plist"
esperar_reprovacao "precisão temporária ausente" "NSLocationTemporaryUsageDescriptionDictionary" "$app"

app="$(novo_app_bom precisao-temporaria-vazia)"
plutil -replace NSLocationTemporaryUsageDescriptionDictionary -json '{}' "$app/Info.plist"
esperar_reprovacao "precisão temporária sem motivo" "NSLocationTemporaryUsageDescriptionDictionary" "$app"

app="$(novo_app_bom ipad)"
plutil -insert UIDeviceFamily.1 -integer 2 "$app/Info.plist"
esperar_reprovacao "iPad em UIDeviceFamily" "UIDeviceFamily deve conter somente [1]" "$app"

app="$(novo_app_bom sem-privacidade)"
rm "$app/PrivacyInfo.xcprivacy"
esperar_reprovacao "manifesto de privacidade ausente" "PrivacyInfo.xcprivacy" "$app"

for gancho in '-FRILA_SCENARIO' '-FRILA_ABRIR_CATALOGO' '-FRILA_ABRIR_CADASTRO_ESTABELECIMENTO' '-FRILA_ABRIR_MINHAS_VAGAS' '-FRILA_CADASTRO_UI_TEST' '-FRILA_BUSCA_PERFIL_UI_TEST' '-FRILA_CAPTURAR_URL_UI_TEST' '-FRILA_ENTRADA' '-FRILA_LOCALIZACAO' '-FRILA_VAGA_ID' '-FRILA_AVISO' '-FRILA_PUSH' '-FRILA_PERMISSAO_PUSH' '-FRILA_PAGAMENTO' 'forcar-falha-crashlytics'; do
  app="$(novo_app_bom "gancho-$RANDOM")"
  printf '\n%s\n' "$gancho" >> "$app/Frila"
  esperar_reprovacao "gancho no executável: $gancho" "$gancho" "$app"
done

# Ensaio de falha do TestFlight (#203): o botão reprova no Release comum e passa só no build de ensaio.
app="$(novo_app_bom ensaio-falha)"
printf '\n%s\n' 'ensaio-forcar-falha' >> "$app/Frila"
esperar_reprovacao "botão do ensaio de falha fora do build de ensaio" "ensaio-forcar-falha" "$app"
(export FRILA_ENSAIO_FALHA=1; esperar_aprovacao "$app")

app="$(novo_app_bom gancho-framework)"
mkdir -p "$app/Frameworks/Teste.framework"
printf 'binario com -FRILA_SCENARIO\n' > "$app/Frameworks/Teste.framework/Teste"
chmod +x "$app/Frameworks/Teste.framework/Teste"
esperar_reprovacao "gancho em framework embutido" "-FRILA_SCENARIO" "$app"

# A extensão de notificação (#253) é código do app: o gancho nela reprova, e a extensão limpa passa.
app="$(novo_app_bom gancho-extensao)"
mkdir -p "$app/PlugIns/FrilaNotificationService.appex"
printf 'binario com -FRILA_PUSH\n' > "$app/PlugIns/FrilaNotificationService.appex/FrilaNotificationService"
chmod +x "$app/PlugIns/FrilaNotificationService.appex/FrilaNotificationService"
esperar_reprovacao "gancho em extensão embutida" "-FRILA_PUSH" "$app"

app="$(novo_app_bom extensao-limpa)"
mkdir -p "$app/PlugIns/FrilaNotificationService.appex"
printf 'binario release limpo\n' > "$app/PlugIns/FrilaNotificationService.appex/FrilaNotificationService"
chmod +x "$app/PlugIns/FrilaNotificationService.appex/FrilaNotificationService"
esperar_aprovacao "$app"

for simbolo in pelosArgumentos CatalogoDesignSystem AbridorDeURLParaTeste CapturaDeAberturaDeURLParaTeste; do
  app="$(novo_app_bom "simbolo-$RANDOM")"
  printf 'int %s(void) { return 0; }\nint main(void) { return %s(); }\n' "$simbolo" "$simbolo" |
    compilar_com_entitlements "$app/Frila"
  esperar_reprovacao "símbolo no executável: $simbolo" "$simbolo" "$app"
done

# A tela de licenças é de produto (#178): o símbolo dela no Release não reprova.
app="$(novo_app_bom simbolo-de-produto)"
printf 'int TelaLicencas(void) { return 0; }\nint main(void) { return TelaLicencas(); }\n' |
  compilar_com_entitlements "$app/Frila"
esperar_aprovacao "$app"

# Medição de desempenho (#73): a chave e os tipos reprovam no Release comum e passam só no build de
# medição.
for gancho in frila-medicao-de-desempenho -FRILA_MEDICAO medicoes-abrir; do
  app="$(novo_app_bom "medicao-gancho$gancho")"
  printf '\n%s\n' "$gancho" >> "$app/Frila"
  esperar_reprovacao "gancho da medição fora do build de medição: $gancho" "$gancho" "$app"
  (export FRILA_MEDICAO=1; esperar_aprovacao "$app")
done

for simbolo in RegistroDeMedicoes MedidorDeRede BotaoDeMedicoes; do
  app="$(novo_app_bom "medicao-$simbolo")"
  printf 'int %s(void) { return 0; }\nint main(void) { return %s(); }\n' "$simbolo" "$simbolo" |
    compilar_com_entitlements "$app/Frila"
  esperar_reprovacao "símbolo da medição fora do build de medição: $simbolo" "$simbolo" "$app"
  (export FRILA_MEDICAO=1; esperar_aprovacao "$app")
done

# Push (#8): o Release declara aps-environment = production.
app="$(novo_app_bom aps-de-desenvolvimento)"
printf 'binario release limpo\n%s\n' "$(entitlements development)" > "$app/Frila"
esperar_reprovacao "aps-environment de desenvolvimento" "aps-environment deve ser production" "$app"

app="$(novo_app_bom sem-aps)"
printf 'binario release limpo\n' > "$app/Frila"
esperar_reprovacao "aps-environment ausente" "não declara aps-environment" "$app"

# No build assinado vale o que está na assinatura, e não o declarado: só production passa, com ou
# sem get-task-allow (a assinatura de desenvolvimento não abranda a regra).
assinar_com() {
  local app="$1" aps="$2" get_task_allow="$3"
  printf 'int main(void) { return 0; }\n' | compilar_com_entitlements "$app/Frila"
  plutil -insert CFBundleIdentifier -string com.frila.org.app.teste "$app/Info.plist"
  printf '<?xml version="1.0" encoding="UTF-8"?>\n<plist version="1.0">\n<dict>\n\t<key>aps-environment</key>\n\t<string>%s</string>\n\t<key>get-task-allow</key>\n\t<%s/>\n</dict>\n</plist>\n' \
    "$aps" "$get_task_allow" > "$TMPDIR_TESTE/assinatura.plist"
  codesign --force --sign - --entitlements "$TMPDIR_TESTE/assinatura.plist" "$app" 2>/dev/null
}

for get_task_allow in true false; do
  app="$(novo_app_bom "assinado-production-$get_task_allow")"
  assinar_com "$app" production "$get_task_allow"
  esperar_aprovacao "$app"

  for aps in development valor-invalido; do
    app="$(novo_app_bom "assinado-$aps-$get_task_allow")"
    assinar_com "$app" "$aps" "$get_task_allow"
    esperar_reprovacao "assinatura com aps-environment $aps e get-task-allow $get_task_allow" \
      "aps-environment deve ser production no Release (encontrado: $aps" "$app"
  done
done

# Trava do esquema (FRILA_ESQUEMA_ESPERADO): o bundle tem de ser o do esquema pedido.
novo_app_do_esquema() {
  local nome="$1" ambiente="$2" nome_na_tela="$3" extra_no_binario="${4:-}"
  local app
  app="$(novo_app_bom "$nome")"
  plutil -insert FRILA_ENVIRONMENT -string "$ambiente" "$app/Info.plist"
  plutil -insert CFBundleDisplayName -string "$nome_na_tela" "$app/Info.plist"
  [[ -z "$extra_no_binario" ]] || printf '%s\n' "$extra_no_binario" >> "$app/Frila"
  printf '%s\n' "$app"
}

com_esquema() {
  local esquema="$1" app="$2"
  FRILA_ESQUEMA_ESPERADO="$esquema" "$SCRIPT" "$app" 2>&1
}

esperar_com_esquema() {
  local descricao="$1" esquema="$2" app="$3" motivo="${4:-}" saida
  if saida="$(com_esquema "$esquema" "$app")"; then
    [[ -z "$motivo" ]] || { echo "FALHA: $descricao deveria reprovar" >&2; exit 1; }
    [[ "$saida" == *"OK: bundle de Release em conformidade"* ]] || { echo "FALHA: $descricao sem a mensagem de aprovação: $saida" >&2; exit 1; }
  else
    [[ -n "$motivo" ]] || { echo "FALHA: $descricao foi reprovado: $saida" >&2; exit 1; }
    [[ "$saida" == *"$motivo"* ]] || { echo "FALHA: $descricao reprovou pelo motivo errado: $saida" >&2; exit 1; }
  fi
}

app="$(novo_app_do_esquema prod-bom frila-prod Frila)"
esperar_com_esquema "Prod limpo" Frila-Prod "$app"

app="$(novo_app_do_esquema prod-ambiente-dev frila-dev Frila)"
esperar_com_esquema "Prod com ambiente de teste" Frila-Prod "$app" "o app compilado não é o do esquema Frila-Prod"

app="$(novo_app_do_esquema prod-nome-beta frila-prod "Frila Beta")"
esperar_com_esquema "Prod com nome Beta" Frila-Prod "$app" "o nome do app na tela inicial deve ser 'Frila'"

for marca in 'BETA · servidor de teste' '-FRILA_MODO_DESIGN' 'frila_modo_design_ativo' 'ControleModoDesign'; do
  app="$(novo_app_do_esquema "prod-com-${marca//[^A-Za-z]/}" frila-prod Frila "$marca")"
  esperar_com_esquema "Prod com '$marca' no binário" Frila-Prod "$app" "contém o modo de design ou o selo Beta"
done

app="$(novo_app_do_esquema beta-bom frila-dev "Frila Beta" 'BETA · servidor de teste')"
esperar_com_esquema "Beta com selo" Frila-Beta "$app"

app="$(novo_app_do_esquema beta-sem-selo frila-dev "Frila Beta")"
esperar_com_esquema "Beta sem selo" Frila-Beta "$app" "não traz o selo"

app="$(novo_app_do_esquema beta-nome-prod frila-dev Frila 'BETA · servidor de teste')"
esperar_com_esquema "Beta com nome da loja" Frila-Beta "$app" "deve ser 'Frila Beta'"

app="$(novo_app_do_esquema beta-ambiente-prod frila-prod "Frila Beta" 'BETA · servidor de teste')"
esperar_com_esquema "Beta apontando para produção" Frila-Beta "$app" "o app compilado não é o do esquema Frila-Beta"

app="$(novo_app_do_esquema esquema-invalido frila-prod Frila)"
esperar_com_esquema "esquema desconhecido" Frila-Design "$app" "FRILA_ESQUEMA_ESPERADO deve ser Frila-Beta ou Frila-Prod"

echo "OK: autoteste de conferir-release.sh passou"
