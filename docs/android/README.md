# Android: documentos da plataforma

O app Android do Frila fica em [`android/`](../../android) (Kotlin e Jetpack Compose). Esta pasta guarda a especificação que deu início ao projeto e as anotações feitas depois. Onde um documento daqui divergir do código, vale o código.

## Como está (conferido na `main` em 24/12/2026)

- **Fora de loja.** O app compila e roda em emulador ou aparelho, e ainda não foi publicado em nenhuma loja.
- **Versão no código:** 1.2.0 (`versionName` em `android/app/build.gradle.kts`).
- **Sistema:** Android 9 (API 28) ou mais novo (`minSdk = 28`); compila contra a plataforma 35 (`compileSdk = 35`), que também é o alvo de comportamento (`targetSdk = 35`).
- **Ferramentas:** JDK 17, Kotlin 2.0.20 e o Gradle do wrapper (`./gradlew`).
- **Módulos** (`android/settings.gradle.kts`): `app/` monta o app; `core/` tem a base comum (`designsystem`, `dominio`, `localizacao`, `notificacoes`, `preferencias`, `rede`, `seguranca`); `feature/` tem as telas (`chamadas`, `conta`, `entrada`, `equipe`, `estabelecimento`, `perfil`, `suporte`, `turnos`, `vagas`); `baselineprofile/` gera o perfil de base (Baseline Profile).
- **Contrato:** `android/contrato/openapi.yaml` é o espelho do contrato da API, com a soma em `openapi.yaml.sha256`. Não se edita à mão.

## Rodar e testar (a partir de `android/`)

Precisa do JDK 17 (indicado em `JAVA_HOME`) e do Android SDK (em `ANDROID_HOME`) com a plataforma 35.

```sh
python3 scripts/conferir-contrato-android.py   # confere os DTOs contra o contrato; não compila
./gradlew assembleDebug                        # gera app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug                         # instala no emulador ou aparelho ligado
./gradlew testDebugUnitTest                    # testes unitários de todos os módulos
./gradlew :app:testReleaseUnitTest             # testes do app na variante release (exige as duas variáveis abaixo)
```

O teste de release só roda com `FRILA_SUPABASE_PROD_URL` e `FRILA_SUPABASE_PROD_PUBLISHABLE_KEY` definidas (trava em `android/app/build.gradle.kts`). A CI passa um par de mentira, com endereço `.invalid`, e nunca o par real.

O que foi rodado e o que não foi:

| Comando | Situação |
|---|---|
| `python3 scripts/conferir-contrato-android.py` | Rodado em 24/12/2026: 127 DTOs conferidos, sem diferença |
| `./gradlew assembleDebug` e `./gradlew installDebug` | Não rodados de novo; a prova é a do PR #1491 (`BUILD SUCCESSFUL` num clone limpo; o app abre na tela de entrada) |
| `./gradlew testDebugUnitTest` e `./gradlew :app:testReleaseUnitTest` | **Não conferidos** nesta máquina. São os que a CI roda (`.github/workflows/android.yml`) em todo PR que toca `android/` |

Sem o endereço e a chave do servidor de desenvolvimento, o app compila e abre, mas não dá para entrar nem criar conta. Os passos para quem acabou de clonar estão no [README da raiz](../../README.md#android).

## Documentos

Os documentos 01 a 05 e o do dispositivo de referência nasceram como a especificação do começo do projeto, e alguns foram atualizados depois: o 02 descreve o design system que está no código. Os números de cartão, os prazos e os status que aparecem dentro deles são da época e **não foram conferidos** nesta revisão.

| Documento | Cobre |
|---|---|
| [01 — Arquitetura e Módulos](01-arquitetura-e-modulos.md) | Módulos Gradle, camadas e injeção de dependência |
| [02 — Tokens e Material 3](02-tokens-material3.md) | Cores, tipografia, espaços e raios do design system em Compose (`android/core/designsystem`) |
| [03 — Contrato e API](03-contrato-e-api.md) | Cliente HTTP, DTOs contra o `openapi.yaml` e a conferência de contrato |
| [04 — Segurança e Sessão](04-seguranca-e-sessao.md) | Onde a sessão fica guardada e o que não pode sair do aparelho |
| [05 — Pipeline de CI](05-ci-pipeline.md) | O desenho inicial da CI; a CI que vale é o `.github/workflows/android.yml` |
| [06 — Dispositivo de Referência](06-dispositivo-referencia.md) | Perfil mínimo de prova (Android 9, 2 GB de RAM, tela 720p) e como medir abertura e rolagem |
| [06 — Anotações de TalkBack](06-anotacoes-talkback-telas.md) | Leitura de tela em Entrada, Cadastro e lista de vagas |
| [Mapa de paridade com o iOS](PARIDADE-IOS.md) | Tela por tela, o que o Android tem do iPhone (auditoria de 19/11/2026) |
| [Diagnóstico do `testReleaseUnitTest`](diagnostico-test-release-unit-test.md) | Por que esse teste falhava em módulos Compose (01/11/2026) |

## Épicos da especificação inicial

Outros arquivos ainda citam estes nomes: `06-dispositivo-referencia.md` e comentários em `android/`. A lista fica só para a referência não se perder. Não é plano nem status.

| Épico | O que cobria |
|---|---|
| E1 | Base do projeto e módulos |
| E2 | Domínio, contrato e sessão |
| E3 | Entrada e cadastro |
| E4 | Lista de vagas e detalhe |
| E5 | Push (FCM) e segundo plano |
| E6 | Homologação e desempenho, com prova em aparelho real |

## Requisito não funcional de referência (RNF04)

Perfil mínimo de homologação: Android 9.0 (API 28), 2 GB de RAM, tela 720p, sem consumo excessivo de memória nem perda de quadros na rolagem. É o alvo da prova de desempenho do Épico E6. Como medir em emulador: [06 — Dispositivo de Referência](06-dispositivo-referencia.md).

## Decisões de base que valem no código

- **Sem núcleo compartilhado entre plataformas.** O domínio é reescrito em Kotlin (`:core:dominio`), contra o contrato OpenAPI que o iPhone e a web também seguem.
- **Mesmo repositório.** O Android mora na pasta `android/` deste repositório.
- **Injeção de dependência:** Koin.
- **Cliente HTTP:** Ktor Client, com Kotlinx Serialization.

## Preferências locais

`:core:preferencias` fornece `FabricaPreferencias.criar(arquivo, escopo, migracoes)` com a engine real de
Preferences DataStore e `ReplaceFileCorruptionHandler`: conteúdo corrompido é substituído por
preferências vazias, e os consumidores aplicam seus padrões na ausência de chaves. Erros de I/O
não são escondidos. Use uma instância por arquivo privado `.preferences_pb`, um escopo com o
ciclo de vida apropriado e somente dados não sensíveis; a sessão continua no armazenamento seguro.

- **Dependências:** `androidx.datastore:datastore-preferences-core:1.1.1`, a variante JVM do
  Preferences DataStore ([documentação do Android](https://developer.android.com/jetpack/androidx/releases/datastore)),
  e, no adaptador Android, `androidx.datastore:datastore-preferences:1.1.1`, para a
  [migração oficial](https://developer.android.com/reference/androidx/datastore/preferences/SharedPreferencesMigrationKt).
- **Filtros de vagas.** O app migra as chaves de `preferencias_filtros_vagas` antes da primeira leitura para
  `files/datastore/filtros.preferences_pb`. As leituras e escritas do feed são suspensas, e a restauração
  tem prazo de 2 segundos.
- **Notificações.** Continuam em `SharedPreferences` (`preferencias_notificacoes`), fora desta migração.
- **Sessão.** Continua criptografada (`EncryptedSharedPreferences`, em `ArmazenamentoDeSessaoKeystore`, no `:app`) e não faz parte desta migração.

Prova local (JDK 17), **não conferida** nesta revisão:
`cd android && ./gradlew :core:preferencias:testDebugUnitTest :feature:vagas:testDebugUnitTest :app:testDebugUnitTest`.
Os testes usam a engine DataStore com arquivos temporários reais; `MigracaoPreferenciasTest` exercita a migração
a partir do `SharedPreferences` do Robolectric. Nenhum emulador é necessário.
