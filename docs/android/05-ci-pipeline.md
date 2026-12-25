# 05 — Pipeline de CI (Android v1.1)

**Status:** Normativo · **Fonte:** convenções medidas em `.github/workflows/ios.yml`

---

## 1. Por que Linux, e não macOS

O runner iOS (`.github/workflows/ios.yml`, MEDIDO: `runs-on: macos-26`) existe porque `xcodebuild`
só roda em macOS. Android não tem essa restrição: o Gradle toolchain roda nativamente em Linux. A
esteira Android usa **`ubuntu-latest`** — runner mais barato e mais rápido que o de macOS, e sem
necessidade de fixar versão de Xcode.

## 2. Orçamento de tempo

Alvo normativo: **3 minutos** de execução ponta a ponta para o conjunto completo de jobs
(estático + gate de contrato + testes unitários), com folga até 5 minutos antes de acionar
alerta de regressão de pipeline. Build de APK/AAB debug para emulador não entra nesse orçamento —
roda como job separado, sem bloquear o merge por tempo de boot de emulador.

## 3. Estrutura de workflow

```yaml
name: Android

on:
  pull_request:
    paths:
      - "android/**"
      - ".github/workflows/android.yml"
  workflow_dispatch:

permissions:
  contents: read

concurrency:
  group: android-${{ github.event.pull_request.number || format('manual-{0}', github.run_id) }}
  cancel-in-progress: ${{ github.event_name == 'pull_request' }}

jobs:
  analise-estatica:
    name: "Análise estática: ktlint, detekt, lint"
    runs-on: ubuntu-latest
    timeout-minutes: 10
    defaults:
      run:
        shell: bash
        working-directory: android
    steps:
      - uses: actions/checkout@v4
        with:
          persist-credentials: false
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"
      - uses: gradle/actions/setup-gradle@v4
      - run: ./gradlew ktlintCheck detekt lintDebug

  gate-contrato:
    name: "Gate de contrato: openapi.yaml"
    runs-on: ubuntu-latest
    timeout-minutes: 5
    defaults:
      run:
        shell: bash
        working-directory: android
    steps:
      - uses: actions/checkout@v4
        with:
          persist-credentials: false
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"
      - uses: gradle/actions/setup-gradle@v4
      - run: ./gradlew contratoAndroidConfere

  testes-unitarios:
    name: "Testes unitários: domínio e dados"
    needs: [analise-estatica, gate-contrato]
    runs-on: ubuntu-latest
    timeout-minutes: 10
    defaults:
      run:
        shell: bash
        working-directory: android
    steps:
      - uses: actions/checkout@v4
        with:
          persist-credentials: false
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"
      - uses: gradle/actions/setup-gradle@v4
      - run: ./gradlew testDebugUnitTest

  compilacao-build:
    name: "Build: APK/AAB debug"
    needs: [testes-unitarios]
    runs-on: ubuntu-latest
    timeout-minutes: 15
    defaults:
      run:
        shell: bash
        working-directory: android
    steps:
      - uses: actions/checkout@v4
        with:
          persist-credentials: false
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"
      - uses: gradle/actions/setup-gradle@v4
      - run: ./gradlew assembleDebug bundleDebug
```

> **Nota de implementação.** O exemplo acima usa tags de versão simbólicas (`@v4`) para
> legibilidade normativa. A convenção já em vigor neste repositório (MEDIDO em
> `.github/workflows/ios.yml`) é **fixar cada action por SHA completo**, com a tag de versão como
> comentário (`uses: actions/checkout@<sha> # v4.x.y`). O workflow Android real, ao ser
> implementado no Épico E1, deve seguir essa mesma convenção de pinning, não as tags simbólicas
> deste documento.

## 4. Jobs, em ordem de dependência

| Job | Depende de | O que roda | Falha bloqueia merge? |
|---|---|---|---|
| `analise-estatica` | — | `ktlintCheck`, `detekt`, `lintDebug` | Sim |
| `gate-contrato` | — | `contratoAndroidConfere` (ver `03-contrato-e-api.md` §6) | Sim |
| `testes-unitarios` | `analise-estatica`, `gate-contrato` | `testDebugUnitTest` (`:core:dominio` + decodificadores de `:core:dados`) | Sim |
| `compilacao-build` | `testes-unitarios` | `assembleDebug`, `bundleDebug` | Sim, mas não conta no orçamento de 3 minutos (§2) |

`analise-estatica` e `gate-contrato` rodam em paralelo (sem dependência entre si), ambos sobre o
mesmo checkout — essa paralelização é o que mantém o orçamento de 3 minutos viável mesmo somando
quatro jobs distintos.

## 5. Cache de dependências Gradle

`gradle/actions/setup-gradle@v4` já provê cache de dependências e de build cache remoto por
padrão; nenhuma configuração de cache manual (`actions/cache` apontando para `~/.gradle`) deve ser
adicionada por cima — duplicar cache é a causa mais comum de builds mais lentos, não mais
rápidos, nesse tipo de setup.

## 6. O que fica fora deste documento

- Pipeline de distribuição direta (Play Console / internal testing track): publicação automática via Google Play API fica para o Épico E6.

## 7. Geração de Artefatos (APK/AAB) e Assinatura de Release (Cartão 59)

A esteira Android (`.github/workflows/android.yml`) gera o APK de depuração (`app-debug.apk`) e o Android App Bundle de produção (`app-release.aab`), publicando ambos como artefatos da execução com retenção de 2 dias (era 7 até 08/11/2026, quando a cota de armazenamento de artefatos da organização estourou).

### Nos PRs: AAB sem assinatura
O job de testes roda código de PR e por isso **não recebe** a keystore: o `bundleRelease` dele só prova que o release compila, e o AAB não sai da CI.

### O AAB assinado: job `aab-assinado`
Roda só em **disparo manual na `main`**, depois dos testes. Tag não assina. Assina, confere com `jarsigner` e guarda o artefato `frila-android-release-aab` por 2 dias. **Não publica nada**: o envio à Play é feito à mão. O repositório é público, então o artefato é baixável por quem estiver logado no GitHub (leva o certificado e os valores de cliente do app, nunca a chave privada).

### O que protege a chave, e o que não protege
O GitHub executa o workflow do commit que disparou a execução. Quem tem acesso de escrita pode editar `android.yml` em outra branch ou tag e tirar qualquer `if` ou conferência. **Só a regra do Environment segura isso**, porque vive nas configurações do repositório: execução que não parte da branch `main` não recebe os segredos. Um Environment citado e inexistente é criado pelo GitHub **sem proteção nenhuma**.

O workflow ainda falha fechado em dois esquecimentos: Environment sem revisor obrigatório ou aceitando algo além da branch `main` (`scripts/conferir-environment-release.sh`), e `FRILA_RELEASE_*` gravado como segredo do repositório ou da organização.

### Passo 1: proteger o Environment, ANTES de gravar qualquer segredo
No GitHub, **Settings → Environments → New environment**, nome exato `android-release`:

1. **Required reviewers**: marque e inclua pelo menos um sócio. Se houver dois, marque também **Prevent self-review**.
2. **Allow administrators to bypass configured protection rules**: desmarque.
3. **Deployment branches and tags**: *Selected branches and tags*, com **uma única regra: a branch `main`**. Nenhuma tag, nenhum curinga.
4. Salve e confira a tela. Só então siga.

A `main` exige PR, mas não exige aprovação: o revisor do Environment é o segundo par de olhos sobre o que vai assinar.

### Passo 2: criar ou localizar a chave
Nenhum agente cria, lê ou manipula a chave e as senhas. No computador de quem guarda a chave:

1. **Antes de criar chave nova, veja no Play Console** (Teste e lançamento → Integridade do app → Assinatura de apps) se já existe uma **chave de upload** registrada. Se existir, use aquela; chave diferente é recusada no envio.
2. Se não existir, crie (o comando pede as senhas; não as coloque na linha de comando):
   ```bash
   keytool -genkeypair -v -keystore frila-upload.jks -alias frila-upload -keyalg RSA -keysize 4096 -validity 10000
   ```
   Guarde o arquivo e as senhas no cofre dos sócios, fora do repositório.

### Passo 3: gravar os segredos
Dentro do Environment `android-release` (**Environment secrets**, nunca **Repository secrets**):

- `FRILA_RELEASE_KEYSTORE_BASE64`: a saída de `base64 -i frila-upload.jks`
- `FRILA_RELEASE_KEYSTORE_PASSWORD`: senha do arquivo
- `FRILA_RELEASE_KEY_ALIAS`: `frila-upload` (ou o alias da chave existente)
- `FRILA_RELEASE_KEY_PASSWORD`: senha da chave

Os segredos do Supabase PROD e do `google-services.json` já estão no repositório.

**Para gerar:** Actions → Android → *Run workflow* na `main`, aprovar o Environment e baixar o artefato. Suba `versionCode` antes de cada envio à Play.

## 8. Injeção de Configuração do Firebase por Ambiente (Cartão llLCfQ7J)

Para habilitar o push FCM e serviços do Google por ambiente sem versionar arquivos de configuração no repositório (`android/app/src/debug/google-services.json` e `android/app/src/release/google-services.json` são ignorados no `.gitignore`):

1. **`GOOGLE_SERVICES_DEV`** (ou `FRILA_GOOGLE_SERVICES_DEV_BASE64`): Conteúdo do `google-services.json` do ambiente de DEV (desenvolvimento) codificado em base64 (`base64 -i ~/.config/frila/android/google-services-dev.json`).
2. **`GOOGLE_SERVICES_PROD`** (ou `FRILA_GOOGLE_SERVICES_PROD_BASE64`): Conteúdo do `google-services.json` do ambiente de PROD (produção) codificado em base64 (`base64 -i ~/.config/frila/android/google-services-prod.json`).

O script `android/scripts/injetar-google-services.sh` decodifica com permissão restrita (`0600`) para os caminhos de build respectivos durante a execução da CI. Em builds de release distribuíveis (push na branch `main` ou tags `v*`), o segredo `GOOGLE_SERVICES_PROD` é obrigatório e o job falha imediatamente caso ausente. Em pull requests ou compilações de validação sem o segredo de produção, um placeholder sintético com identificadores `.invalid` é gerado para permitir a compilação do bundle de release sem vazar ou reutilizar configurações do ambiente de desenvolvimento (DEV nunca é copiado para release).


