# Frila

Aplicativos do Frila: iPhone (Swift), Android (Kotlin) e web (TypeScript). Tem o código e os testes das três versões, para contratantes e profissionais. A do Android ainda não está em loja.

No Frila, vagas por turno ou diária ligam bares, restaurantes e eventos do Distrito Federal a profissionais autônomos.

## Pastas

| Pasta | O que tem |
|---|---|
| `iOS/` | App do iPhone (SwiftUI, iOS 17 ou mais novo): código, testes, scripts e documentos |
| `android/` | App Android (Kotlin e Jetpack Compose, Android 9 ou mais novo): `app/` monta o app, `core/` tem a base comum e `feature/` as telas |
| `Web/` | Web (React Router num Worker da Cloudflare): telas, servidor, testes e documentos |
| `docs/` | Especificação inicial e anotações do Android, origem das imagens do login social e capturas de tela usadas como prova |
| `Documentos/` | Material de loja: hoje, as capturas de tela da App Store |
| `scripts/` | Atalho para o script que confere o contrato da API no app do iPhone |
| `.github/` | Automação do GitHub (testes e builds dos três apps, envio ao TestFlight) e modelo de PR |

## Como rodar

Os passos abaixo não precisam de nenhuma chave do Frila.

### iPhone

Precisa de um Mac com Xcode 26.6 (o da CI) ou mais novo, um simulador de iPhone e o XcodeGen (`brew install xcodegen`).

```sh
cd iOS
Scripts/gerar-projeto.sh
open Frila.xcodeproj
```

No Xcode, escolha o esquema `Frila-Local` e um simulador de iPhone e aperte ⌘R. Esse esquema usa dados de mentira e não precisa de servidor. O projeto do Xcode não fica no git: rode `Scripts/gerar-projeto.sh` de novo ao atualizar ou trocar de branch.

Para só compilar pelo terminal, ainda dentro de `iOS/`:

```sh
xcodebuild build -project Frila.xcodeproj -scheme Frila-Local -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO
```

Mais detalhes em [iOS/README.md](iOS/README.md).

### Android

Precisa do JDK 17 (indicado em `JAVA_HOME`) e do Android SDK (em `ANDROID_HOME`) com a plataforma 35.

```sh
cd android
./gradlew assembleDebug   # gera app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug    # instala no emulador ou aparelho ligado
```

Sem o endereço e a chave do servidor de desenvolvimento, o app compila e abre, mas não dá para entrar nem criar conta.

### Web

Precisa do Node 24 (o da CI).

```sh
cd Web
npm ci
npm run dev
```

Abra <http://localhost:5173/app/>. Sem o arquivo `.dev.vars`, a página inicial e a tela de entrada abrem, mas o que depende do servidor, como entrar, não funciona. O terminal avisa que faltam `SUPABASE_URL` e `SUPABASE_CHAVE_PUBLICAVEL`. Mais detalhes em [Web/AGENTS.md](Web/AGENTS.md).

## Onde está o resto

- [AGENTS.md](AGENTS.md): como se trabalha neste repositório (branch, PR e testes).
- [produto/AGORA.md](https://github.com/FrilaApp/frila-docs/blob/main/produto/AGORA.md): o que o Frila é hoje (acesso só do time).
- [Quadro no Trello](https://trello.com/b/TQ5MBmop/frila): as tarefas (acesso só do time).
- [frila-backend](https://github.com/FrilaApp/frila-backend): o servidor, em Supabase.

## Licença

Todos os direitos reservados: o repositório é público só para leitura, e usar, copiar, alterar ou distribuir o conteúdo exige autorização prévia e por escrito (versões publicadas antes desse aviso continuam sob MIT, e componentes de terceiros mantêm as licenças próprias); veja [LICENSE](LICENSE).
