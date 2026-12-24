# Frila iOS

Fundação nativa em Swift 6 (`SWIFT_VERSION` 6.0 no `project.yml`), SwiftUI e SwiftData, com alvo mínimo iOS 17 e build pelo SDK do iOS 26. A CI fixa o Xcode 26.6.

> **Conferido em 24/12/2026:** os passos e a tabela de esquemas de "Abrir e rodar", o trecho "Buildar no simulador sem conta paga" e o que este arquivo diz sobre a entrada. Em "Testes e validação", os cinco scripts foram rodados, todos com saída 0 (o `contrato-em-dia.sh` sem acesso ao `frila-docs`, caso em que só confere a integridade do espelho); os três `xcodebuild` **não foram rodados** nesta máquina, e são os que a CI roda. Os outros comandos deste arquivo (entre eles os de segredos do Supabase, Firebase, leitura do log no simulador, validação manual do cliente da API e licenças) **não foram conferidos**. As seções de cada fluxo, mais abaixo, registram a entrega na época em que foi feita: os comandos, os números de contrato e os cartões citados nelas **não foram conferidos** de novo.

## Abrir e rodar

1. Instale o XcodeGen (`brew install xcodegen`). A CI fixa a 2.45.3; o Homebrew instala a versão mais nova, e a 2.49.1 também gera o projeto.
2. Rode `Scripts/gerar-projeto.sh` nesta pasta toda vez que clonar ou der `git pull` (ou trocar de branch): ele gera o `Frila.xcodeproj` via XcodeGen a partir de `project.yml` e restaura o `Package.resolved` versionado dentro do projeto. O `Frila.xcodeproj` não é versionado no Git para evitar conflitos constantes de merge no `project.pbxproj`.
3. Abra `Frila.xcodeproj` e use `Frila-Local` no simulador. Esse esquema usa `ApiClienteEmMemoria` de forma explícita e não precisa de backend, Supabase nem Firebase.
4. Para `Frila-Dev` e `Frila-Prod`, gere `Configurations/Secrets.xcconfig` (seção abaixo) e injete os plists do Firebase.

| Esquema | Configuração | API | Exige |
|---|---|---|---|
| `Frila-Local` | `Debug-Local` | `ApiClienteEmMemoria` | nada |
| `Frila-Dev` | `Debug-Dev` | Supabase `frila-dev` | URL e chave publicável de Dev, plist Firebase Dev |
| `Frila-Beta` | `Release-Beta` | Supabase `frila-dev`, compilado como Release | o mesmo do Dev; é o archive dos builds do TestFlight de teste. Nome "Frila Beta", selo BETA e modo de design escondido e desligado (`Docs/ModoDesign.md`). Nunca vai para a loja (`Docs/QualBuildMandarParaLoja.md`) |
| `Frila-Prod` | `Release-Prod` | Supabase `frila-prod` | URL e chave publicável de Prod, plist Firebase Prod |

`Local.xcconfig`, `Dev.xcconfig` e `Prod.xcconfig` escolhem o ambiente sem alteração de código. As chaves `FRILA_*` chegam ao app pelo `Sources/App/Info.plist` parcial, que o Xcode mescla ao Info.plist gerado.

### Buildar no simulador sem conta paga

Para compilar e rodar no simulador sem uma conta de desenvolvedor Apple paga (ou sem certificados de assinatura configurados), use como destino o Simulador (nunca 'Any iOS Device') e o esquema `Frila-Local`:

```sh
cd iOS && ./Scripts/gerar-projeto.sh && xcodebuild build -project Frila.xcodeproj -scheme Frila-Local -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO
```

O comando acima não foi rodado de novo: a prova é a do PR #1491 (`BUILD SUCCEEDED` num clone limpo, com o Xcode 27.3).

Por que o build para aparelho falha sem conta paga (`Frila` é o alvo do app, não um esquema; os esquemas são os quatro da tabela):
1. O app declara capacidades restritas em `Sources/App/Frila.entitlements`: `aps-environment`, Sign in with Apple (`com.apple.developer.applesignin`), App Group `group.com.frila.org.app` e Declared Age Range (`com.apple.developer.declared-age-range`).
2. Essas capacidades exigem que o App ID e o App Group estejam previamente registrados no Apple Developer Program.
3. Sem vínculo a uma conta paga associada ao `DEVELOPMENT_TEAM` do `project.yml`, o Xcode recusa a assinatura automática para dispositivo físico; no simulador com `Frila-Local` e `CODE_SIGNING_ALLOWED=NO`, as restrições não são validadas pelo Apple Developer Program (o App Group opera localmente no simulador e o aps-environment não bloqueia o build) e o app roda normalmente.

*Ressalva:* push remoto real via APNs exige conta paga e aparelho (não funciona no simulador sem conta paga nem perfil com Push).

### Configuração ausente é erro, nunca simulado

`ConfiguracaoAmbiente` decide o cliente a partir do Info.plist e lança `ErroDeConfiguracao` em vez de cair no dublê em memória:

- `local` só aceita `mock` ou um Supabase local por `http://127.0.0.1`.
- `frila-dev` e `frila-prod` só aceitam `supabase`, com URL `https` sem caminho e chave publicável. URL ou chave ausente, valor de exemplo, `sb_secret_` ou `service_role` são recusados.
- Com erro, o app abre na tela "Configuração incompleta", que cita o ambiente e o campo, nunca a URL nem a chave.
- No build, a fase `Validate Supabase configuration` faz a mesma checagem: na CI (`CI=true`) é erro; localmente é aviso. Chave secreta é erro sempre.
- Na abertura, o app registra para onde aponta, no subsistema `com.frila.org.app`, categoria `ambiente`: `inicio ambiente=frila-dev api=supabase url=https://… versao=1.0.0`, ou `inicio configuracao_invalida …`. A URL aparece; a chave nunca. Para conferir no simulador: `xcrun simctl spawn booted log show --last 1m --predicate 'subsystem == "com.frila.org.app" AND category == "ambiente"'`.

### Supabase: gerar `Secrets.xcconfig`

```sh
export FRILA_SUPABASE_DEV_URL=...                  # https://<ref>.supabase.co
read -rs FRILA_SUPABASE_DEV_PUBLISHABLE_KEY && export FRILA_SUPABASE_DEV_PUBLISHABLE_KEY
Scripts/generate-supabase-secrets.sh dev           # ou prod; sem argumento exige os quatro valores
```

O script valida os valores sem imprimi-los, recusa valor de exemplo, URL fora do formato e chave secreta, grava por arquivo temporário e deixa o destino com permissão 600. O destino é ignorado pelo Git; o script se recusa a gravar se não for. `Secrets.example.xcconfig` mostra só o formato.

### Firebase

```sh
export FRILA_FIREBASE_GOOGLE_SERVICE_INFO_DEV_B64=...   # base64 do plist
Scripts/inject-firebase-config.sh dev                   # ou prod, ou all
```

O script confere o plist e o bundle ID `com.frila.org.app` e grava em `Resources/Firebase/<Dev|Prod>/`, ignorado pelo Git. A fase `Select Firebase configuration` copia para o bundle só o plist do ambiente ativo. O push está em [Push](Docs/Push.md): o ciclo de vida do token já existe; o SDK do FCM entra com o #8.

## Segredos e arquivos externos

- Permitido no app: URL do projeto e chave publicável do Supabase.
- Proibido no app e no Git: `service_role`, `sb_secret_`, SMTP, conta de serviço FCM, segredo do agendador e chave APNs `.p8`.
- Nunca versionados (ver `.gitignore`): `Frila.xcodeproj/`, `Configurations/Secrets.xcconfig`, `Resources/Firebase/**/GoogleService-Info.plist`, `Secrets/`, `*.p8`, `DerivedData/`, `build/`, `.build/`, `xcuserdata/` e `.DS_Store`.
- As fases de script do app não exportam as variáveis de build para o log (`showEnvVars: false`), para a chave não aparecer em log local nem da CI.
- A sessão do Supabase usa o `KeychainLocalStorage` padrão do SDK e renovação automática. Nunca é gravada em `UserDefaults`.

## Testes e validação

```sh
python3 Scripts/validate-fixtures.py
Scripts/teste-conferir-datas-fixas.sh
Scripts/conferir-datas-fixas.sh
Scripts/gerar-projeto.sh
Scripts/contrato-em-dia.sh
xcodebuild test  -project Frila.xcodeproj -scheme Frila-Local -destination 'platform=iOS Simulator,name=<iPhone disponível>'
xcodebuild build -project Frila.xcodeproj -scheme Frila-Dev  -destination 'generic/platform=iOS Simulator'
xcodebuild build -project Frila.xcodeproj -scheme Frila-Prod -destination 'generic/platform=iOS Simulator'
```

A CI roda a mesma sequência; ver [Integração contínua](Docs/CI.md).

Dublê de teste que conforma a `ApiCliente` herda de `ApiClienteEncaminhador` (`Tests/Unitarios/Suporte/`), que encaminha tudo para um `ApiClienteEmMemoria`, e sobrescreve só o que quer espiar ou trocar. Operação nova na porta ganha o encaminhamento lá, uma vez, e nenhum dublê quebra.

O portão `conferir-datas-fixas.sh` recusa literais ISO e componentes de data com ano 2025/2026 nos tipos de dublê de `Tests/**`, incluindo extensões. Use um `Relogio` injetável e monte instantes/prazos a partir de `relogio.agora`; para dias civis, use `DataCivil.deSaoPaulo`. Comentários e datas de formato/contrato fora desses tipos ficam fora do recorte. O autoteste e a varredura rodam na CI junto da conferência de textos.

### Validação manual do cliente da API (#53)

Em builds Debug, o catálogo traz a seção **Validação do cliente**, que entra por código de seis dígitos (`/otp` do contrato). Ela serve só para conferir o cliente da API; a entrada do app é outra:

- **E-mail e senha** (`/autenticar-senha`): é a tela em que o `FluxoDeEntrada` abre. O código de seis dígitos no e-mail continua existindo para criar a conta, para confirmar um aparelho novo (`/confirmar-dispositivo-otp`) e para recuperar a senha.
- **Apple e Google** (`/autenticar-social`): estão no código e desligados no `Frila-Prod` (`FRILA_LOGIN_SOCIAL_RELEASE = NO` em `Configurations/Prod.xcconfig`). Entre os builds de Release, só o `Frila-Beta` liga os botões; em Debug, só com a variável de ambiente `FRILA_LOGIN_SOCIAL_DEV=1`.
- **Esquema de URL:** o `Info.plist` do app não registra nenhum. O retorno do Google é capturado pelo `ASWebAuthenticationSession`.

- **Sessão.** Ao abrir, a seção diz "Sessão ativa neste aparelho." ou "Nenhuma sessão neste aparelho.", sem mostrar e-mail nem token. A sessão fica no Keychain, que é o armazenamento padrão do supabase-swift no iOS, e é renovada pelo SDK.
- **Conflito.** O botão **Simular vaga preenchida** só aparece quando a API é o dublê em memória (`ApiClienteEmMemoria`), porque ele chama `candidatar`. Contra um Supabase de verdade ele não aparece e não cria dado. Para conferir: `Frila-Local` com `-FRILA_SCENARIO vaga-preenchida`; a mensagem esperada é "Esta vaga acabou de ser preenchida. Escolha outra oportunidade.".

Roteiro do critério 1 com o Supabase local, sem o limite de e-mails do projeto hospedado:

1. No `frila-backend`, `supabase start`. O `config.toml` usa `supabase/templates/codigo-de-entrada.html`, que manda só o código: em 25/09 o e-mail local foi conferido sem link de verificação. Com o CLI 2.75, `supabase start` e `supabase db reset` param no seed `cenarios.sql`; o contorno está no `docs/ESTADO.md` do frila-backend. `supabase status` mostra a chave publicável local e a caixa de e-mail local (porta 54324).
2. Gere o projeto (`Scripts/gerar-projeto.sh`, se ainda não gerado nesta pasta/branch: ele gera o `Frila.xcodeproj` via XcodeGen e restaura o `Package.resolved` versionado) e rode o esquema `Frila-Local` apontado para o Supabase local, sem gravar nada no repositório:
   `xcodebuild build -project Frila.xcodeproj -scheme Frila-Local -destination 'platform=iOS Simulator,name=<iPhone>' FRILA_API_MODE=supabase FRILA_SUPABASE_PUBLISHABLE_KEY=<chave publicável local>`
   (dica: adicionar `-derivedDataPath build` gera o app de forma previsível em `build/Build/Products/Debug-Local-iphonesimulator/Frila.app`), instale com `xcrun simctl install booted <caminho do Frila.app>` e abra com `xcrun simctl launch booted com.frila.org.app`. O `local` só aceita `http` em `127.0.0.1`/`localhost`.
3. Na seção **Validação do cliente**, informe um e-mail de teste, toque em **Enviar código**, copie o código de seis dígitos da caixa de e-mail local e toque em **Confirmar código**. A seção passa a mostrar "Sessão ativa neste aparelho.".
4. Com a rede ligada, feche o app (`xcrun simctl terminate booted com.frila.org.app`) e abra de novo (`xcrun simctl launch booted com.frila.org.app`). Sem rede e com o token de acesso vencido, a renovação falha e a seção mostra "Nenhuma sessão" mesmo com a sessão guardada. A seção deve continuar mostrando "Sessão ativa neste aparelho.". Isso prova que a sessão sobreviveu ao fechamento.
5. Rode `Scripts/auditar-logs-sensiveis.sh`.

**Não conferido em 24/12/2026** (o parágrafo é da época do roteiro e pode já não valer): no `frila-dev` hospedado o roteiro ainda não funciona. O Supabase só deixa trocar o modelo de e-mail de projeto gratuito depois de configurado um SMTP próprio (cartão #200). Até lá, o e-mail do frila-dev leva o link padrão, e não o código que o app pede. Sem SMTP, o limite também é de cerca de 2 e-mails por hora. Depois do SMTP, o modelo a aplicar é o `codigo-de-entrada.html` do frila-backend.

**Sessão encerrada por 401 (contrato 0.2.18).** Quando uma chamada volta com prova de que a sessão não vale mais, o `SupabaseApiCliente` encerra a sessão local e a tela recebe o erro original. O 401 prova autenticação inválida, não o motivo: pode ser conta encerrada (a 0.2.18), token vencido ou token recusado.
- **O que conta como prova:** o código original `nao_autenticado` ou `PGRST301` numa RPC, ou o status 401 de uma Edge Function.
- **O que não conta:** o `42501` continua aparecendo como "não autenticado" para a tela, mas sozinho não encerra a sessão, porque com sessão válida ele é falta de privilégio.
- **Guarda contra 401 antigo:** só encerra se a sessão guardada ainda for a mesma com que a chamada saiu. Um 401 atrasado não derruba uma entrada nova.
- **Serialização:** entrada, demonstração, saída e encerramento passam por uma fila FIFO, um de cada vez.
- **Conferência:** depois do `signOut` local, o cliente lê o armazenamento de novo. No supabase-swift 2.55.2 o escopo local também chama `POST /logout`, e a falha dessa chamada não desfaz a remoção local.
- **Aviso:** o `ObservadorDeSessao` repassa o `.signedOut` do SDK, e a seção de validação confere a sessão de novo.

Limites conhecidos, que este código não cobre:
- o `.signedOut` e a leitura sem sessão **não provam** remoção persistente: o SDK engole erro ao apagar do Keychain e devolve "sem sessão" quando a leitura falha;
- a renovação automática do SDK não passa pela fila. No 2.55.2, uma falha de renovação não encerra a sessão, e uma renovação em voo pode regravá-la depois do encerramento;
- um token vencido cuja renovação falhou sai como chamada anônima, e o backend responde `42501`, que não encerra a sessão.

**Auditoria de dados sensíveis.** `Scripts/auditar-logs-sensiveis.sh` examina os últimos cinco minutos do subsistema `com.frila.org.app` e falha sem imprimir o valor caso encontre e-mail, bearer token, chave Supabase ou JWT. O código é conferido a cada `xcodebuild test` pelo `SegurancaDoCodigoTests`: nenhum `print`, `NSLog` ou `debugPrint` em `Sources/`, e nenhum log interpola e-mail, token, sessão, senha, telefone ou chave.

## Fluxo do profissional (baixa fidelidade)

As telas de `Sources/Apresentacao/Fluxos/Profissional/` são **baixa fidelidade descartável**: não são design final e substituem por ora a alta fidelidade do profissional (#15) e os padrões de estado (#172). Os textos ficam todos em `TextosDoProfissional.swift`, marcados como **provisórios** até existir o guia de voz (#186).

- **Entrada.** O esquema Local (dublê) abre direto na lista "Vagas no DF". No Dev e no Prod, a lista abre só se já houver sessão guardada; sem sessão, o app abre a tela de entrada (`FluxoDeEntrada`, e-mail e senha). Quando a sessão é encerrada (401 ou saída), a entrada reavalia.
- **Limite da entrada.** `possuiSessao()` pode precisar da rede para renovar a sessão; offline, com sessão guardada, o app cai na tela de entrada. A sessão é conferida de novo quando o app volta a ficar ativo ou na próxima abertura.
- **Depois de entrar pela validação (Debug).** No Dev sem sessão, quem entra pela seção "Validação do cliente" do catálogo continua no catálogo: o observador de sessão só avisa encerramento. A entrada confere a sessão de novo quando o app volta a ficar ativo (depois de ir para segundo plano) ou na próxima abertura, e aí abre a lista. Sem teste automatizado: a transição Dev + validação + segundo plano não roda no dublê e foi conferida por leitura.
- **Catálogo.** Em Debug, o catálogo de componentes abre pelo botão "Catálogo" da barra, ou direto com `-FRILA_ABRIR_CATALOGO` (usado pelos UI tests do catálogo).
- **Lista (#104).** Pede `vagas_abertas` sem coordenada, e o servidor usa o ponto base do perfil. A ordem é a do servidor. Os filtros são função, data e distância; a data vai como o dia de São Paulo (`DataCivil.deSaoPaulo`), qualquer que seja o fuso do aparelho. A lista pagina de 30 em 30 e aceita puxar para atualizar.
- **Estados da lista.** Carregando, vazia, erro, sem conexão e "sem ponto de referência" (`422 campo_obrigatorio/latitude`). Sem conexão é o `ErroDaApi.semRede`, que cobre os códigos de rede indisponível (`timedOut`, `networkConnectionLost`, etc., em `codigosDeRedeIndisponivel`).
- **Cartão e detalhe.** Mostram o `local` do contrato como vem, sem extrair bairro. O detalhe nunca tem telefone nem documento; o aviso da RN10 aparece antes de Candidatar-me. Denunciar e Bloquear estão no rodapé do detalhe, dos perfis públicos e no rodapé das telas de turno ativo para ambas as partes (`TelaMeuTurno` e `TelaTurnoDoContratante`), com telefones de emergência (190 e 180) e protocolo (cartão #39, #116); o detalhe também abre o perfil do estabelecimento.

**Candidatura (#105).** O botão Candidatar-me fica no detalhe, depois do aviso da RN10, e se desabilita enquanto a chamada está em voo.
- **Toque duplo.** Um segundo toque durante o envio não chama `candidatar` de novo; o servidor também é idempotente.
- **Resultado tipado.** O resultado vem do código do erro e dos `details`, nunca do texto:
  - `confirmada` leva ao "Meu turno" (stub do #109, só com os dados da confirmação e o contato da RN10);
  - `409 posicao_ja_preenchida` leva à tela "Vaga preenchida" (é o C2 do #53);
  - `409 vaga_encerrada` leva a uma tela própria, nunca à de vaga preenchida;
  - `422 inelegivel/turno_sobreposto` leva a uma tela de conflito de horário, com mensagem genérica e sem link para um turno específico: o servidor não diz qual turno conflita, e `meus_turnos` também traz turnos de posições canceladas sem estado no app;
  - `perfil_suspenso` ou `403 sem_permissao/conta_suspensa` levam à tela de conta suspensa, com formulário de contestação habilitado e vinculado à conta (#105, #121);
  - `404` e falha de rede ficam no detalhe, com nova tentativa.
- **Volta à lista.** As telas de resultado voltam para a lista e a atualizam.
- **Sessão.** A candidatura não usa a fila de sessão do cliente: um 409 não encerra a sessão.
- **Contato sem rede (#73).** O contato recebido na confirmação ou por `contato_do_turno` fica no cache por turno, com o prazo `visivel_ate` do servidor. Reabrir Meu turno sem rede conserva o contato e o WhatsApp enquanto os prazos do contato e do turno forem válidos. Relê-lo em `meus_turnos`, cuja resposta não contém contato, não apaga essa reserva. Sair da conta apaga o contato junto com os demais dados locais.
- **Rota por vaga_id.** `-FRILA_VAGA_ID <uuid>` abre o detalhe, é a mesma entrada que o push do tipo vaga vai usar (S2 #8) e nunca candidata sozinha. Esse argumento e o `-FRILA_ABRIR_CATALOGO` só existem em Debug; um teste confere que ficam dentro de `#if DEBUG`, e o binário de Release não os contém.
- **Cenários do dublê.** `vaga-preenchida`, `vaga-encerrada`, `inelegivel` (turno sobreposto) e `inelegivel-suspenso`.

**Check-in e check-out (#17).** A seção "Presença" de Meu turno (`SecaoDePresenca`, `PresencaDoTurnoViewModel`) é provisória como o resto do fluxo; os textos ficam em `TextosDaPresenca.swift`, extensão de `TextosDoProfissional`.
- **Só no toque.** A localização é lida uma vez, quando a pessoa toca em Fazer check-in ou Fazer check-out, com a permissão "ao usar". O app não declara a permissão "sempre" nem modo de segundo plano, e um teste confere o Info.plist instalado e o código.
- **Explicação antes do pedido.** Com a permissão ainda não decidida, o primeiro toque mostra a explicação; o alerta do sistema só aparece em Continuar.
- **O que vai ao servidor.** A distância inteira, em metros, até o ponto da vaga (`Coordenada.distancia`), e o instante do toque. A coordenada não sai do aparelho.
- **Leitura.** Tempo-limite de 10 s; para na primeira posição com precisão de até 100 m. Precisão horizontal acima de 100 m não vale.
- **Localização não confirmada.** Sem permissão, com localização aproximada mantida (depois de pedir a precisa com a chave `CheckIn`), sem sinal, com leitura imprecisa ou, no check-in, a mais de 200 m, a tela oferece o check-in manual. Ele vai sem distância, com o instante do toque no botão do manual, e fica "aguardando confirmação" do contratante.
- **Check-out.** Mesmo fluxo, sem teto de distância: a 350 m é enviado com a distância. Sem GPS, a saída é registrada sem localização.
- **Sem rede.** `sem_rede` no envio põe a ação na fila offline (#111) com o instante do toque; ela sobe pelo `ReenvioAoReconectar`. Ao reabrir a tela, o que está na fila aparece como pendente. Sete tipos de ação entram na fila (`TipoAcaoPendente`, `Dominio/Cache.swift:31-41`: check-in, check-out, avaliação, publicação de vaga, republicação de vaga, cancelamento de posição e cancelamento de vaga).
- **Ponto da vaga.** `meus_turnos` não traz o ponto: ele vem do detalhe da vaga, que a tela já carrega. Com a tela aberta sem rede desde o início, o ponto não chega e o registro sai como manual, mesmo com GPS.
- **Reatividade da fila e recusas (#139).** A tela aberta reage à notificação `.filaDeAcoesAtualizada` (`TelaMeuTurno.swift:62`, `TelaAvaliacao.swift:50`, `PublicarVaga.swift:417`, `RepublicarVaga.swift:339`), relendo recusas e estados sem exigir reabertura manual. Uma ação da fila recusada em definitivo sai do reenvio e deixa um aviso no detalhe do turno (`AcaoRecusada`), que pode ser reconhecido individualmente sem permitir reenvio indevido. O sincronizador isola ações por autor (`contaID`, `SincronizadorAcoes.swift:31`). Falhas transitórias continuam pendentes. O `meusTurnos` do dublê não reflete o check-in, então reabrir o turno no esquema Local mostra o botão de novo, e o toque devolve o registro já gravado.
- **GPS simulado.** No esquema Local, `-FRILA_LOCALIZACAO` seguido de `perto` (150 m), `longe` (350 m), `negada`, `sem-sinal`, `imprecisa` ou `aproximada` troca o CoreLocation pelo `LeitorDeLocalizacaoSimulado`, com as distâncias medidas até a vaga das fixtures. Só vale com o dublê em memória; sem o argumento, o esquema Local usa o GPS do simulador (`xcrun simctl location <udid> set <lat>,<lon>`).
- **Cancelamento e suporte.** O profissional pode cancelar o turno confirmado em "Cancelar turno" (`FolhaDeCancelamento`), informando motivo predefinido ou livre, com aviso de falta a menos de 24 h (#20, #92, #117, #128). No rodapé, o botão "Ajuda no turno" abre e-mail pré-preenchido com dados do turno para suporte direto (#131), com reabertura nativa corrigida (#140).

## Publicar vaga em Minhas vagas

O contratante que já tem estabelecimento publica pelas Minhas vagas: o botão "Publicar vaga" fica sempre à vista, no alto da lista.

- **De onde vêm o endereço e o ponto.** `PublicacaoDaCasaViewModel` lê `meu_estabelecimento` (aprovada em 02/10/2026; depende do cartão #250 no backend) e o telefone da conta, e abre o mesmo `TelaPublicarVaga` do primeiro acesso. `meus_estabelecimentos` não traz endereço, região nem ponto, e `publicar_vaga` exige os três.
- **A publicação toma o lugar da lista**, como no primeiro acesso, em vez de abrir uma folha por cima. Publicada a vaga, a lista volta e é relida. "Cancelar" volta sem publicar.
- **Explicação da notificação (#8).** Continua aparecendo depois de publicar, para quem o sistema ainda não perguntou.
- **Sem rede.** A publicação em si segue como antes: fila, campos travados e "Tentar novamente". A leitura do cadastro da casa precisa de rede na primeira vez; depois fica guardada enquanto o app estiver aberto.
- **Sem o banco local** não há fila para a publicação, e a entrada não aparece.

## Turno do contratante (#19, visual provisório)

`AcompanhamentoViewModel` lê o `painel_estabelecimento` e cuida das decisões da casa durante o turno. As telas estão em `Sources/Apresentacao/Fluxos/Contratante/`, com componentes base, à espera do design de alta fidelidade.

- **Confirmar presença.** O check-in manual pendente aparece em "Presenças a confirmar", no topo de Minhas vagas, e na seção Chegada de "Acompanhar turno". Um toque chama `confirmar_checkin_manual`; a tela muda assim que a chamada responde, sem esperar nova leitura do painel.
- **Reabrir vaga.** O botão só existe quando o painel marca `em_atraso`. Quem decide os 15 minutos é o servidor, nunca o relógio do aparelho. O toque abre uma pergunta que avisa da falta; só a confirmação chama `reabrir_por_atraso`.
- **Avaliação do profissional (#126, #140).** Ao término do turno com presença confirmada ou posição cumprida (`AcompanhamentoViewModel.swift:405-414`), a tela oferece a avaliação do profissional com a pergunta única binária "Chamaria este profissional de novo?" (Sim ou Não), com view model de avaliação estável por turno.
- **Cancelamento (#20, #93, #117).** A casa pode cancelar uma posição específica no painel do turno ou a vaga inteira em Minhas vagas, com motivo obrigatório informado na folha de cancelamento.
- **Ações de rodapé (#116, #131).** A tela de acompanhamento traz botões dedicados de "Ajuda no turno" (e-mail com identificadores pré-preenchidos), "Denunciar" e "Bloquear".
- **Avisos da casa.** `RoteadorDoContratante.abrir(_:)` recebe um `AvisoDoContratante`, montado do `tipo` e do `payload` como o backend os envia: `vaga_vazia` abre a vaga; `checkin_manual_pendente` e `atraso_15min` abrem o turno; os outros avisos da casa abrem a vaga ou o turno de que falam. Ele nunca confirma nem reabre sozinho, e o painel é relido a cada aviso. É a entrada do push ([Push](Docs/Push.md)). Em Debug, `-FRILA_AVISO <tipo> -FRILA_AVISO_ID <uuid>` simula só a tela (o id é o `vaga_id` em `vaga_vazia` e o `turno_id` nos outros tipos), e `-FRILA_PUSH` simula o toque inteiro.
- **Leitura e ação não se atropelam.** Toda resposta do servidor a uma ação, aceita ou recusada, invalida as leituras do painel que saíram antes dela: a resposta antiga é descartada e o painel é lido de novo. Sem isso, uma releitura lenta traria de volta a pendência que a tela acabou de tirar.
- **Recusa e tela desatualizada.** Quando o servidor recusa (`checkin_ja_confirmado`, `posicao_nao_cancelavel`, `reabertura_antes_da_tolerancia`), o painel da tela estava velho e é relido. Se a releitura falhar, a tela diz que pode estar desatualizada, oferece "Tentar novamente" e não oferece a mesma ação de novo até uma leitura dar certo. Falha de leitura nunca vira "não encontramos".

Limites conhecidos:
- o painel só é relido ao abrir a tela, ao puxar para atualizar, depois de cada ação e quando um aviso do push é aberto;
- o fluxo abre o primeiro estabelecimento da conta, e o `estabelecimento_id` do aviso ainda não troca de casa;
- o painel não traz a hora do check-in nem o motivo de uma posição cancelada, então a tela não mostra nenhum dos dois;
- Minhas vagas e o acompanhamento leem o mesmo painel em duas chamadas.

## Modo seleção do contratante (#10, visual provisório)

O contrato é o 0.2.24, fechado para a v1.1 na 0.2.38 (requisitos `historico/requisitos/modo-selecao-v1.1.md` do frila-documentacao, decisões D1 a D9 de 07/10/2026). A casa publica em seleção, vê os candidatos e escolhe; o lado do profissional está na seção seguinte.

- **Publicar em seleção.** `TelaPublicarVaga` tem o seletor "Como preencher a vaga", que abre em Urgência. A opção **Seleção só aparece com o início a mais de 24 horas** (MS-RF01, `selecaoDisponivel`); com 24 horas ou menos o seletor explica que a seleção fica disponível para vagas que começam em mais de 24 horas, e se a data muda depois da escolha o modo volta a urgência (`ajustarModoAoInicio`). O relógio que vale é o do servidor, então o `422 selecao_sem_antecedencia` também aponta o início e destrava o formulário, e a validação do aparelho continua lá para o caso de corrida. Em seleção, o formulário mostra **até quando a casa escolhe** (24 h antes do início, `prazoDeEscolha`, decisão D2) e avisa quando a janela é curta (menos de 12 horas, `janelaDeEscolhaCurta`; o limite é inferência do app). O servidor que ainda recusa o modo (`422 campo_invalido`, `modo`, até o contrato 0.2.23) recebe mensagem própria no seletor.
- **Candidatos.** No detalhe da vaga em seleção, em Minhas vagas, a seção "Candidatos" (`SecaoDeCandidatos`, `CandidatosDaVagaViewModel`, em `CandidatosDaVaga.swift`) lista quem espera a escolha, por ordem de chegada, com nome, funções e a reputação com o denominador (`SeloReputacao`); "Ver perfil público" abre o mesmo perfil das posições confirmadas. Acima da lista, o prazo de escolha ("Escolha até dd/mm/aaaa às hh:mm, quando a vaga fecha", MS-RF02). Quem está na equipe de confiança da casa leva o selo **"Da sua equipe"** (`Candidato.daEquipe`, `da_equipe` da 0.2.38, decisão D7), com texto e ícone, e **sem reordenar**: ausente na resposta vale `false`, e a ordem continua a de chegada (RN06). Estados: carregando, vazia, erro e sem conexão. O cartão da vaga na lista diz "Modo seleção" e quantos candidatos esperam.
- **Escolher.** O botão pede confirmação num alerta, que avisa quando é a última posição. Depois da escolha, a tela relê os candidatos e o painel: o confirmado sai da lista de candidatos e aparece em "Posições", com o contato. `candidatos_da_vaga` só lista pendentes; quem foi confirmado vem do painel.
- **A escolha não é idempotente e não entra na fila offline.** O contrato responde `409 candidatura_indisponivel` a quem escolhe de novo a candidatura já escolhida, e não devolve o mesmo turno. Sem rede (`sem_rede`, a chamada não sai do aparelho) é só mensagem e tentar de novo. Quando a resposta não diz se a escolha valeu (queda no meio da chamada, ou o 409 da segunda tentativa), o view model relê o painel e decide pelo que o servidor mostra: profissional confirmado na vaga é escolha que valeu.
- **Recusas.** `409 posicao_ja_preenchida` (outra pessoa da casa ocupou a última posição, RN19) explica e recarrega; `409 vaga_encerrada`, `422 inelegivel` (`turno_sobreposto` e os demais motivos) e `422 vaga_oculta` têm texto próprio. A mensagem só diz "Atualizamos a lista" quando a releitura deu certo.
- **O que o painel diz da seleção** (`SituacaoDaSelecao`): aberta, oculta pela Equipe (candidatos visíveis, sem escolher), concluída, fechada sem escolha (vaga `encerrada` sem ninguém confirmado, RN24), encerrada ou **em reposição por urgência**. A posição que o fechamento cancelou aparece como "Posição fechada sem escolha", e a seleção concluída com posição fechada diz quantas ficaram sem escolha (decisão D1).
- **Reposição de posição (contrato 0.2.38, decisões D4 e D5; `RegraDaSelecao`, em `Modelos.swift`).** Quando uma posição de vaga em seleção volta a abrir (o escolhido cancela, ou a casa reabre por atraso) a **24 horas ou menos** do início, ela é reposta em urgência: o primeiro elegível que se candidata é confirmado na hora, e o agendador não a fecha. Com mais de 24 horas, volta a ser seleção. O contrato não manda um campo para isso, e a vaga de seleção ainda `publicada` com posição aberta dentro das 24 horas só pode ser uma reposição (o agendador a teria fechado): é a única leitura do app pelo relógio do aparelho, e ela só muda o que a tela explica ("Posição em reposição por urgência", sem lista de candidatos; no cartão, "reposição em urgência"). Do lado de quem trabalha, `Vaga.modoEfetivo(em:)` faz o detalhe dizer "Urgência: o primeiro que aceitar é confirmado na hora" e usar o aviso de contato da urgência. Quem decide a candidatura continua sendo o servidor.
- **Lembrete da escolha** (`selecao_lembrete`, 0.2.38, decisão D6): o toque leva a casa ao detalhe da vaga, com os candidatos; se a seleção já fechou, a seção explica em vez de abrir lista vazia. Detalhe em `Docs/Push.md`.
- **Republicar em urgência (decisão D1-C) não cabe na 0.2.38.** `republicar_vaga` copia o modo e a quantidade de posições da vaga de origem (`20260929230000_operacao_equipe_frila.sql`), e `detalhe_vaga` recusa conta de contratante: o app não tem como republicar só as posições restantes em urgência com um toque. O que existe é "Publicar de novo" na vaga fechada, em seleção e com outra data. Registrado como divergência entre requisito e contrato.
- **Limite.** A lista de candidatos é relida ao abrir o detalhe, pelo botão "Atualizar candidatos", depois de cada escolha e quando o painel relido traz outra contagem de pendentes. Não há atualização em tempo real.

## Modo seleção do profissional (#10, visual provisório)

Quem trabalha se candidata, espera a escolha da casa e pode retirar a candidatura. Tudo fica em `Fluxos/Profissional/CandidaturaEmSelecao.swift`; os textos são provisórios.

- **Candidatura enviada.** Em vaga de seleção, `candidatar` responde `pendente`, e o app abre "Candidatura enviada" (`ResultadoDaCandidatura.pendente`): sem turno nem contato, que só existem depois da escolha (RN10). O aviso do detalhe diz isso: o telefone só é mostrado ao estabelecimento se a candidatura for escolhida. Na posição reposta em urgência (24 horas ou menos para o início, decisões D4 e D5), o detalhe diz urgência e `candidatar` responde `confirmada`, com turno e contato, como em qualquer vaga de urgência.
- **Retirar candidatura** (`RetirarCandidaturaViewModel`). Pede confirmação num alerta. Retirada, a pessoa pode se candidatar de novo enquanto a vaga aceitar candidaturas, e a mesma candidatura volta a `pendente`.
- **A retirada não entra na fila offline.** O contrato a faz idempotente (retirar de novo devolve a mesma), mas a fila a enviaria depois, quando a casa já pode ter escolhido a pessoa: ela acreditaria que saiu e teria um turno. Sem rede é mensagem e tentar de novo, que é seguro justamente por ser idempotente.
- **Candidatura que já teve resposta.** O `409 candidatura_indisponivel` da retirada faz a tela reler `minhas_candidaturas` e dizer qual foi a resposta (escolhida, recusada ou seleção encerrada); o botão de retirar some. O `404` diz que a candidatura não é da conta.
- **A vaga não diz se a conta já se candidatou** (lacuna do contrato: `Vaga` e `VagaNaLista` não têm o campo). No detalhe da vaga de seleção, o `CandidaturaViewModel` cruza com `minhas_candidaturas(estado: pendente)` pelo id da vaga e, se achar, mostra a candidatura enviada no lugar de Candidatar-me. Se essa leitura falha, o botão aparece: candidatar-se de novo devolve a mesma candidatura pendente.
- **Aba Candidaturas** (`TelaMinhasCandidaturas`, `MinhasCandidaturasViewModel`). Terceira aba de quem trabalha: o que `minhas_candidaturas` devolve, com "Aguardando resposta" (pendentes) antes de "Anteriores" (confirmada, recusada, retirada ou seleção encerrada). O toque abre a vaga dentro da própria aba, pela mesma tela do aviso (`DestinoDaVagaDoAviso`), e o voltar cai na lista de candidaturas; o caminho do toque no push não muda. O toque na confirmada leva a Meus turnos, porque `Candidatura` não traz o `turno_id` (outra lacuna do contrato). Estados: carregando, vazia, erro, sem conexão e lista desatualizada. A aba é relida quando a pessoa chega nela e a cada aviso aberto. A candidatura `aceita` do modo urgência também aparece, como confirmada: `VagaResumo` não diz o modo.
- **Escolhida, recusada, seleção encerrada.** O aviso `confirmacao` abre o turno, com o contato da casa. `candidatura_recusada` e `selecao_encerrada` só trazem a vaga e abrem a tela de vaga indisponível (`DestinoDaVagaDoAviso`), que agora lê a candidatura da conta naquela vaga: a `recusada` diz que o estabelecimento escolheu outra pessoa; a `expirada`, que a seleção foi encerrada sem escolher a candidatura, ou, se a vaga está `cancelada`, que o estabelecimento a cancelou. Na aba, a `expirada` lê "encerrada ou cancelada", porque `VagaResumo` não traz o estado da vaga, e a `retirada` lê "Candidatura retirada", sem dizer quem retirou: o servidor também passa a `retirada` a candidatura da casa que foi suspensa ou excluída. Sem candidatura da conta, vale o estado da vaga; a vaga de seleção preenchida não usa o texto da urgência ("quem aceita primeiro"). A candidatura é conferida antes do turno, para um turno antigo da conta na mesma vaga não tomar o lugar da explicação.
- **Maior tamanho de texto.** Nos tamanhos de acessibilidade a área de ação do detalhe fica presa ao rodapé, sem rolagem. Os avisos dela (retirada sem conexão, candidatura retirada, candidatura que falhou) vão para dentro da rolagem do detalhe (`AvisosDoDetalhe`, em `TelaDetalheVaga.swift`), e o rodapé fica só com o título e o botão: o aviso cabe inteiro, e a vaga continua legível.
- **Leitura da aba.** `MinhasCandidaturasViewModel` faz uma leitura por vez: a primeira é da tela, e a releitura pedida com outra em voo espera e lê de novo depois. A leitura cancelada pela saída da tela volta ao estado inicial, e não fica em "carregando".
- **Turno da vaga do aviso.** A busca (`BuscaDaVagaDoAviso`) cruza `meus_turnos` pelo id da vaga e descarta `Turno.estado == .cancelada`. Assim, um turno cancelado da mesma vaga não toma o lugar de outro válido nem abre como destino. Sem estado, mantém a compatibilidade com o servidor anterior à 0.2.31.

## Histórico e exportação de turnos (#23, visual provisório)

"Histórico de turnos" fica em Meu perfil e no perfil do estabelecimento (`TelaHistoricoDeTurnos`, `HistoricoDeTurnosViewModel`), com seleção de períodos ("Este mês", "Mês passado", "Escolher datas"), seleção de formato em pílulas escaláveis para Dynamic Type AX5 (`FiltroPill`, #129) e exportação nativa via compartilhamento de CSV e PDF (#106).

- **Pedido.** `POST /exportar-turnos` com `de`, `ate` e `formato`. Quem trabalha não manda `estabelecimento_id`, e o servidor usa os turnos da conta como profissional; o perfil do estabelecimento manda o id da casa.
- **Período.** "Este mês" (do dia 1 até hoje), "Mês passado" ou "Escolher datas", com o fim nunca depois de hoje e o início nunca depois do fim. Os dias são os de São Paulo, qualquer que seja o fuso do aparelho: `de` é 00:00:00.000 do primeiro dia e `ate` é 23:59:59.999 do último, em UTC e com milissegundos (`PeriodoDeExportacao`, `ContratoAPI.textoComMilissegundos`).
- **Resposta.** O 200 vai intacto para a folha de compartilhar, como `frila-turnos-AAAA-MM-DD_AAAA-MM-DD.csv` ou `.pdf`, e o arquivo temporário é apagado quando a folha fecha. O cliente só aceita o arquivo no tipo pedido (`text/csv` ou `application/pdf`) e com conteúdo. O 204 mostra "Nenhum turno nesse período" e não abre o compartilhar. Sem rede e erro do servidor oferecem "Tentar novamente"; o 401 e o 403 não, porque repetir não muda o resultado.
- **Dublê.** Devolve o CSV e o PDF de exemplo de `Resources/Fixtures/exportar-turnos.*`, os mesmos para qualquer período, e responde `403` ao estabelecimento que não é da conta. Cenários: `exportar-turnos-sem-turnos` (204), e `exportar-sem-rede` e `exportar-erro-servidor`, que valem para as duas exportações.
- **Limites.** A tela ainda não lista os turnos do período antes de exportar (passo 2 da UC13); a lista espera o design da v1.1. As colunas e os valores do arquivo são do backend.

## Cenários simulados

**Check-in e check-out no dublê.** O `ApiClienteEmMemoria` segue o `fazer_checkin` vigente do backend (`20260925233000_notificacao_para_qualquer_conta.sql`) e o `fazer_checkout` (`20260925000000_checkin_e_checkout.sql`):
- idempotência antes de qualquer validação;
- check-out sem check-in é `409 checkin_pendente`;
- distância negativa é `422 campo_invalido`;
- os 200 m valem só para o check-in, e o manual não guarda a distância;
- o check-out não tem teto de distância.

O dublê não é equivalente ao backend:
- **Futuro.** O backend tolera até 2 minutos no futuro; o dublê recusa qualquer instante no futuro.
- **Janela do turno.** O backend recusa com `fora_da_janela` o que cair fora de início − 60 min até o fim. O dublê não confere essa janela, então aceita registros que o backend recusaria.
- **Conta de demonstração.** A exceção de janela dela não é modelada.
- **Verificação.** No check-out e nas repetições, tipo e verificação vêm do check-in gravado no dublê, que o `confirmarCheckinManual` atualiza. O painel lê a verificação desse registro; o `meusTurnos` do dublê não reflete o check-in nem a verificação.

**Vagas no dublê (contrato 0.2.19 a 0.2.25).** O `ApiClienteEmMemoria` segue as recusas de `candidatar` na ordem do backend (`20260929234100_modo_selecao.sql`):
- a vaga que já começou sai da lista, responde `409 vaga_encerrada` em `candidatar` e continua abrindo no detalhe, com `posicoes_abertas = 0`;
- a vaga ocultada sai da lista, responde `404` no detalhe e na candidatura de quem não está nela, `oculta: true` para quem está, e `422 vaga_oculta` em `republicar_vaga`;
- a vaga de seleção só é publicada com mais de 24 horas de antecedência, e a candidatura nela fica `pendente`;
- `avisar_a_caminho` vale de 3 horas antes até 15 minutos depois do início, e repetir devolve o primeiro aviso.

Também aqui o dublê não é equivalente ao backend:
- **Posição reaberta por atraso.** No backend ela aceita candidatura depois do início, até 1 hora antes do fim. No dublê, `reabrirPorAtraso` abre a posição nova e o painel a mostra, mas a vaga que começou não volta a aceitar candidatura.
- **Reenvio de `candidatar`.** O backend devolve o mesmo turno a quem já está confirmado. O dublê simula uma conta só, e cada chamada é uma candidatura nova, inclusive na vaga ocultada, que responde `404`. Na seleção, a candidatura pendente é devolvida igual, e quem a casa já escolheu recebe o próprio turno de volta.
- **Moderação.** Ocultar e reexibir são da Equipe Frila, fora da API. No dublê existe `moderar(vagaID:oculta:)`, fora da porta `ApiCliente`, para os testes.

**Modo seleção no dublê (#10, contrato 0.2.24).** O `ApiClienteEmMemoria` segue `escolher_candidato`, `candidatos_da_vaga`, `retirar_candidatura`, `minhas_candidaturas` e o fechamento automático do backend (`20260929234100_modo_selecao.sql`), na ordem das recusas deles:
- `candidatosDaVaga`: só os pendentes, por ordem de chegada, com o perfil público e a reputação; vaga que não existe é `404`. O painel os conta em `candidatos_pendentes`, menos o candidato que a casa bloqueou: como no backend, `candidatos_da_vaga` continua a listá-lo, e o contador do painel não. A posição aberta tem o mesmo id a cada leitura do painel, e a escolha confirma numa delas.
- `escolherCandidato`: candidatura que não existe é `403 sem_permissao`; a já escolhida, `409 candidatura_indisponivel`; vaga ocultada, `422 vaga_oculta`; vaga cheia, `409 posicao_ja_preenchida`; fechada pelas 24 horas, cancelada ou encerrada, `409 vaga_encerrada`; candidatura retirada, recusada ou expirada, `409 candidatura_indisponivel`. A escolha cria o turno e devolve o contato do profissional; a que ocupa a última posição enche a vaga e passa os pendentes a `recusada`.
- **Escolher não é idempotente**, como no contrato: escolher de novo a mesma candidatura é `409 candidatura_indisponivel`, e não o mesmo turno. Por isso a escolha não entra na fila offline.
- `retirarCandidatura`: a pendente passa a `retirada`; retirar de novo devolve a mesma; escolhida, recusada ou expirada é `409 candidatura_indisponivel`; a que não é da conta, `404`. Candidatar-se de novo reativa a retirada, com a hora nova.
- `minhasCandidaturas`: da mais nova para a mais antiga, com o filtro de estado; inclui a `aceita` do modo urgência.
- A 24 horas do início, `candidatar` e `escolherCandidato` respondem `409 vaga_encerrada` mesmo sem o agendador ter passado. Cancelar a vaga expira as pendentes.
- `detalheDaVaga` abre a vaga ocultada, com `oculta: true`, para quem tem candidatura nela em qualquer estado, como o backend.
- Reposição de posição (0.2.38, D4 e D5): `cancelarPosicao` e `reabrirPorAtraso` numa vaga de seleção reabrem a posição em **urgência** quando faltam 24 horas ou menos para o início (`posicoesEmUrgencia`); `fecharSelecoes()` não a cancela, e `candidatar` a confirma na hora. Com mais de 24 horas a posição reaberta volta a ser seleção. A posição reaberta por atraso aceita candidatura depois do início, até 1 hora antes do fim, nos dois modos (contrato 0.2.19). `reaberta` é verdadeiro só quando a posição voltou à fila.
- `candidatos_da_vaga` devolve `da_equipe` (0.2.38, D7) a partir da equipe de confiança da casa, sem mudar a ordem. Cenário `selecao-com-candidato-da-equipe`: como `selecao-com-candidatos`, com Bruno (o segundo) na equipe.
- Cenários de quem trabalha: `vaga-em-selecao` (a vaga da lista é de seleção), `candidatura-pendente`, `retirar-sem-rede` (a retirada não sai do aparelho), `candidatura-escolhida` (candidatura `aceita`, vaga `preenchida` e o turno `84000000-0000-0000-0000-000000000001` em Meus turnos), `candidatura-recusada` (vaga `preenchida`, sem turno) e `candidatura-expirada` (vaga `encerrada`, sem turno). Os três últimos são o que o servidor deixa depois da escolha ou do fechamento; com `-FRILA_PUSH <tipo> -FRILA_PUSH_ID <id>` eles abrem pelo toque no aviso.

Fora da porta `ApiCliente`, para os testes: `receberCandidatura(vagaID:de:)` é outro profissional se candidatando, e `fecharSelecoes()` é o job do agendador (RN24): pendentes a `expirada`, posições abertas a `cancelada`, e a vaga a `encerrada` sem escolha ou a `preenchida` com alguma.

O que o dublê não modela no modo seleção:
- **Uma conta só.** A conta do dublê se candidata, e a mesma conta escolhe: o `422 perfil_incompativel` das quatro RPCs e o `403` de quem não é da casa em `candidatos_da_vaga` não existem. A casa vê a candidatura da conta com o perfil de exemplo (Ana Cunha). O turno do candidato que a casa escolheu serve ao painel e fica fora de `meusTurnos`; o da conta, quando é ela a escolhida, entra.
- **Avisos.** `confirmacao`, `candidatura_recusada`, `selecao_encerrada` e `selecao_lembrete` são enfileirados pelo backend; o dublê não manda push.
- **Inelegível na escolha.** `422 inelegivel` (`turno_sobreposto` e `perfil_suspenso`) só sai nos cenários `inelegivel` e `inelegivel-suspenso`; o dublê não cruza horários.
- **Vitrine nas 24 horas.** A vaga de seleção só sai de `vagasAbertas` depois de `fecharSelecoes()`; no backend o job roda a cada minuto.

**RPCs da Sprint 2 no dublê (#19, #20, #39 e #41).** O `ApiClienteEmMemoria` segue as funções do backend, na ordem das recusas delas:
- `confirmarCheckinManual` (`20260926060100_exigir_conta_ativa_escrita.sql`): sem check-in é `409 checkin_pendente`; check-in geolocalizado, `409 checkin_ja_confirmado`; repetir devolve o registro confirmado. O turno sai de `checkins_pendentes` do painel, e a posição passa a `verificado`.
- `reabrirPorAtraso` (`20260928220000_alerta_de_atraso_e_reabrir_por_atraso.sql`): antes dos 15 minutos é `422 reabertura_antes_da_tolerancia`; com check-in, `409 posicao_nao_cancelavel` com `checkin_registrado`; a menos de 1 hora do fim marca a falta sem abrir posição; repetir devolve o mesmo resultado. O painel marca `em_atraso` dos 15 minutos do início até o fim, só sem check-in.
- `cancelarPosicao` e `cancelarVaga` (contrato 0.2.35): motivo com menos de 3 caracteres é `422 campo_obrigatorio`; repetir pelo mesmo autor devolve o resultado original sem repetir falta, cancelamento ou posição reaberta. Posição aberta, posição cumprida, turno com check-in registrado e cancelamento por outro autor continuam sendo `409 posicao_nao_cancelavel`; depois do início sem check-in, a posição é cancelada e o turno fica descoberto, sem reabertura; vaga iniciada, encerrada ou cancelada por outro autor, `409 vaga_encerrada`. A fila conclui o reenvio com `200` e guarda os `409` como recusas visíveis. A posição cancelada continua no painel como `cancelada`, e a reabertura cria uma posição nova.
- **O turno cancelado continua em `meusTurnos`**, como em `meus_turnos` do backend (`20260924220000_meus_turnos.sql`), que não filtra pelo estado da posição. O `Turno` do contrato não tem estado: a única marca é a verificação, que passa de `pendente` a `nao_verificado`. A decisão de contrato (estado no `Turno`, ou filtro em `meus_turnos`) está em aberto.
- `denunciar` e `bloquear` (`20260929100000_denunciar_e_bloquear.sql`): a chave da denúncia decide antes de qualquer validação; o prazo é o quinto dia útil no dia de São Paulo, sem feriados; bloquear de novo devolve o mesmo bloqueio; bloquear alvo do mesmo perfil da conta é `422 campo_invalido`, com `alvo_tipo`. Com a casa bloqueada, as vagas dela saem da lista, e detalhe, candidatura e contato respondem `404`.
- `situacaoDaConta` e `contestarSuspensao` (contrato 0.2.36): os cenários `conta-suspensa` e `contestacao-respondida` têm suspensão e permitem essas duas operações. `perfilPublico` também permite a leitura pela conta suspensa; perfil inexistente ou bloqueado continua sendo `404 nao_encontrado`. As operações que exigem conta ativa recusam com `conta_suspensa`. Uma contestação por suspensão: o protocolo permanece disponível depois da resposta, e `409 contestacao_ja_aberta` impede nova contestação nos dois casos. A tela relê a situação após o `409`. Depois do prazo de resposta, conserva o protocolo e orienta a consultar o e-mail e enviar eventual recurso por e-mail, sem presumir o resultado da análise.

O que o dublê não modela nessas operações:
- **Uma conta só.** Ele não distingue quem chama: não recusa o profissional que confirma o próprio check-in (`403`), a conta de profissional em `cancelar_vaga` e `reabrir_por_atraso` (`422 perfil_incompativel`), nem a denúncia de si mesmo. Em `cancelarPosicao`, o perfil da conta decide o lado: profissional leva falta a menos de 24 horas; contratante não gera falta.
- **Filtro de termos.** No backend, o motivo dos cancelamentos e o relato da contestação passam pelo filtro da diretriz 1.2 (`422 campo_invalido`); o relato da denúncia não passa. O dublê não tem o filtro.
- **Posições abertas de vaga cancelada.** No backend elas viram `cancelada` e continuam no painel. No dublê, `cancelarVaga` conta as abertas na resposta, mas o painel mostra só as que tinham profissional.
- **Tolerância do substituto.** O backend conta os 15 minutos do início ou da confirmação, o que for mais tarde; o dublê conta do início.
- **Alerta de vaga vazia.** A janela é a padrão, de 3 horas; o `alerta_antecedencia_min` da publicação não é guardado.

No esquema local, passe `-FRILA_SCENARIO` seguido de `success`, `primeiro-acesso`, `vaga-preenchida`, `inelegivel`, `sem-rede`, `conta-suspensa`, `contestacao-respondida`, `contratante`, `checkin-manual-pendente` ou `atraso-no-turno`. Os dois últimos entram com conta de contratante: um turno em andamento com check-in manual esperando confirmação, e um turno que começou há 20 minutos sem check-in. Para o modo seleção (#10): `selecao-com-candidatos` (contratante, vaga de uma posição com os quatro candidatos de `candidatos.json`), `selecao-com-candidato-da-equipe` (o mesmo, com Bruno na equipe de confiança da casa), `denuncia-de-foto` (o mesmo, com a foto aprovada do Bruno no perfil público, para a denúncia da foto com `midia_id`), `escolha-perde-corrida` (a mesma vaga, e a primeira escolha responde `409 posicao_ja_preenchida` porque outro membro da casa escolheu antes), `selecao-encerrada-sem-escolha` (contratante, vaga que fechou sozinha 24 horas antes), `vaga-em-selecao` (profissional, a vaga da lista é de seleção) e `candidatura-pendente` (profissional que já espera a escolha). Previews e UITests usam a mesma implementação em memória, que parte das fixtures do contrato e responde a todas as operações que o app usa até a Sprint 2.

## Fonte Bricolage Grotesque (OFL 1.1)

A Bricolage Grotesque (Regular, Medium, Bold e ExtraBold) está em `iOS/Resources/Fonts`, registrada no processo por `FontesFrila` ao primeiro uso. A licença é a SIL Open Font License 1.1 e está em `iOS/Resources/Fonts/BricolageGrotesque-OFL.txt`: pode ser embutida e distribuída com o app, não pode ser vendida sozinha, e a licença acompanha qualquer redistribuição. Inventário em [Docs/LicencasDeTerceiros.md](Docs/LicencasDeTerceiros.md), seção 4.1.

Jost 3.710, usada no valor pelo LOG-016, também está em `Resources/Fonts`, com `Jost-OFL.txt` (OFL-1.1).

## Licenças de terceiros (#178)

`TelaLicencas` lista os pacotes do build com versão, tipo e texto da licença. Ela lê `Resources/Licencas.json` do bundle do `FrilaApresentacao`. A interface é provisória e, enquanto a tela de Ajuda não existe, a entrada fica no fim do catálogo (Debug).

`Licencas.json` é gerado, não se edita à mão. Depois de acrescentar, tirar ou atualizar um pacote:

```sh
Scripts/gerar-projeto.sh  # se ainda não gerou o projeto nesta pasta/branch
xcodebuild -resolvePackageDependencies -project Frila.xcodeproj -scheme Frila-Local -derivedDataPath <pasta>
Scripts/gerar-licencas.py --checkouts <pasta>/SourcePackages/checkouts
```

- **De onde vem o texto.** Do arquivo de licença na raiz de cada checkout do SPM, copiado como está; o `NOTICE`, quando o pacote traz um, entra junto.
- **O que entra.** Todos os pacotes do `Package.resolved`, inclusive os que o Firebase declara e o app não liga, e as fontes da lista `FONTES_EMBUTIDAS` em `gerar-licencas.py` (Jost). Para fontes, o texto vem de `Resources/Fonts` e a revisão é o SHA-256 do arquivo TTF.
- **Erro, e não entrada vazia.** Pacote sem arquivo de licença, checkout em revisão diferente da do `Package.resolved` ou licença de tipo que o script não reconhece interrompem a geração.
- **Guarda.** `LicencasTests` falha se um pacote do `Package.resolved` ficar sem entrada, se a entrada for de outra revisão ou se sobrar entrada de pacote que saiu.
- **Limite.** Licenças de código de terceiros embutido dentro de um pacote (pastas `third_party`) só aparecem quando o próprio pacote as reproduz no arquivo de licença da raiz, como faz o GoogleUtilities.

### Dependências SPM e como atualizar

As versões fixadas dos pacotes SPM (Firebase, Supabase etc.) ficam versionadas na raiz do iOS em `Package.resolved`. O `Scripts/gerar-projeto.sh` restaura esse arquivo dentro de `Frila.xcodeproj` ao gerar o projeto, e a CI valida com `-onlyUsePackageVersionsFromResolvedFile` para garantir que nenhuma versão seja resolvida sem revisão prévia.

Para atualizar uma dependência:
1. Altere a restrição ou versão exata no `project.yml`.
2. Rode `Scripts/gerar-projeto.sh`.
3. Abra o `Frila.xcodeproj` no Xcode e atualize os pacotes (**File > Packages > Update to Latest Package Versions** ou **Resolve Package Versions**), ou rode:
   ```sh
   xcodebuild -resolvePackageDependencies -project Frila.xcodeproj -scheme Frila-Local
   ```
4. Copie o arquivo resolvido de volta para a raiz do iOS:
   ```sh
   cp Frila.xcodeproj/project.xcworkspace/xcshareddata/swiftpm/Package.resolved Package.resolved
   ```
5. Atualize o arquivo de licenças e execute os testes:
   ```sh
   Scripts/gerar-licencas.py
   ```
6. Faça commit de `project.yml`, `Package.resolved` e `Resources/Licencas.json`.

## Contrato

O app segue a versão do `iOS/Contrato/openapi.yaml` (espelhado byte a byte a partir de `FrilaApp/frila-documentacao` `api/openapi.yaml`, com a soma em `Contrato/openapi.yaml.sha256`, no mesmo esquema do frila-backend; histórico: sincronização inicial na 0.2.27, atualizado até 0.2.34 no PR #113; a 0.2.35 e a 0.2.36 só mudam texto e comportamento do servidor, sem mudar schema; a 0.2.37 traz `contestacao_ja_aberta` e a janela de `exportarTurnos`; a 0.2.38 traz `Candidato.da_equipe` e o aviso `selecao_lembrete`; a 0.2.39 remove o `403` de `candidatar` e `registrarDispositivo`; a 0.2.40 traz `Protocolo.tipo` `suporte` e `abrir_suporte`). O espelho não se edita à mão: o contrato muda no frila-documentacao.

- `Sources/Dados/DTOsContrato.swift` tem um tipo por schema usado pelo app; `SupabaseApiCliente` chama as operações do Sprint 1, inclusive `meus_turnos`, e mais check-in, check-out e avaliação.
- `Resources/Fixtures` guarda uma resposta ou requisição por arquivo, e `fixture-schemas.json` diz contra qual schema do contrato cada uma é validada. `ApiClienteEmMemoria` lê essas fixtures pelos mesmos DTOs do cliente real, e os testes conferem que cada requisição que o app monta é igual à fixture.
- `Scripts/validate-fixtures.py` valida tipos, formatos, enums, obrigatórios e campos fora do contrato. Palavra-chave de schema que ele não conhece é erro, não aprovação.
- `Scripts/contrato-em-dia.sh` confere a integridade do espelho e, com `FRILA_DOCS_TOKEN`, se ele ainda é igual ao do frila-documentacao.

Para trazer uma versão nova: copie `api/openapi.yaml` do frila-documentacao para `Contrato/`, regrave a soma (`shasum -a 256 Contrato/openapi.yaml | awk '{print $1}' > Contrato/openapi.yaml.sha256`), atualize `contract-version.json`, DTOs e fixtures somente quando os schemas mudarem, e rode a validação e os testes. A atualização para 0.2.11 acrescentou os códigos `checkin_pendente`, `checkin_ja_confirmado` e `posicao_nao_cancelavel`, já tipados no app. Da 0.2.12 à 0.2.17 nenhum schema, payload ou código de erro usado pelo cliente mudou; o que entrou foram regras documentadas. A que toca o app é a da 0.2.16: `configuracao_do_app` responde `404 nao_encontrado` para plataforma sem loja, e a checagem de versão mínima hoje libera o app em qualquer falha (falha aberta), o que a própria 0.2.16 aponta como problema. O comportamento não muda aqui; a decisão é do cartão #201. A 0.2.18 fixou o encerramento da sessão local ao receber `401` e a chamada a `excluir-conta` (integrados no app, #96).

**Da 0.2.19 à 0.2.27 (#242).** Foi a primeira sincronização em que mudaram schemas que o app usa. O que cada versão traz para o cliente, e o que o app faz com ela:

- **0.2.19, vaga que já começou.** Nenhum campo novo. `vagas_abertas` esconde a vaga cujo início passou, `candidatar` responde `409 vaga_encerrada` e `detalhe_vaga` continua respondendo `200`, com `posicoes_abertas = 0`. O dublê segue as três regras. O detalhe ainda mostra Candidatar-me em toda vaga: a regra de tela da 0.2.19 (botão só com `estado = publicada` e `posicoes_abertas > 0`) fica para mudança própria.
- **0.2.20, `regiao_administrativa`.** Obrigatória em `cadastrar_estabelecimento` e em `publicar_vaga`, e presente em `Estabelecimento`, `Vaga`, `VagaNaLista` e `VagaResumo`. O cadastro do estabelecimento (#99) ganhou o campo Região Administrativa, obrigatório e de texto livre. Publicar vaga (#100) manda a região do estabelecimento, sem campo próprio na tela. As telas de vaga e de turno continuam mostrando o `local`: a região está no modelo e ainda não aparece nelas.
- **0.2.21 e 0.2.22, catálogo de erros** de `denunciar`, `bloquear` e `incluir_na_equipe`, operações que o app ainda não chama. Os exemplos novos entraram em `erros.json`.
- **0.2.23, vaga ocultada pela moderação.** `oculta` em `Vaga` e em `VagaNoPainel`, e o código `vaga_oculta`. Os dois são lidos e tipados. Nenhuma tela mostra "oculta pela Equipe": o painel do contratante é de outro cartão.
- **0.2.24, modo seleção.** `publicar_vaga` aceita `modo = selecao` com mais de 24 horas de antecedência (`422 selecao_sem_antecedencia` com 24 horas ou menos), e `candidatar` numa vaga de seleção devolve `pendente`. DTO, enum e dublê aceitam o modo. Publicar vaga não o oferece, por decisão de produto em aberto, e o profissional não tem a tela de candidatura pendente: `pendente` segue tratado como falha recuperável no detalhe. Os avisos `candidatura_recusada` e `selecao_encerrada` chegam com o push (S2).
- **0.2.25, "Estou a caminho".** `avisar_a_caminho` está na porta `ApiCliente`, no cliente Supabase e no dublê, e `a_caminho_em` é lido em `Turno` e em `PosicaoNoPainel`. O botão em Meu turno entra na v1.0 por decisão de 13/10 (escopo): fica visível no turno confirmado, dentro da janela de 3 h antes até 15 min após o início, sem check-in realizado.
- **0.2.26 e 0.2.27, nada para o cliente.** O `422` de `registrar_dispositivo` é de operação que o app ainda não chama, e a 0.2.27 só alinha textos.
- **0.2.28, bloqueio esconde o perfil público.** `perfil_publico` responde `404 nao_encontrado` entre partes bloqueadas. Nenhum schema muda, e nenhuma tela foi tocada nesta sincronização.
- **0.2.29, `meu_estabelecimento` (aprovada em 02/10/2026; depende do cartão #250 no backend).** A leitura do cadastro da casa para quem é membro. Está na porta `ApiCliente`, no cliente Supabase e no dublê, e é dela que Publicar vaga em Minhas vagas tira o endereço, a região e o ponto: `meus_estabelecimentos` não os traz.

O `Codable` dos modelos de domínio é o formato do cache do aparelho, e não o da API. Um turno guardado antes da 0.2.20 não tem a região da vaga e continua legível, com a região vazia, até a próxima leitura com rede.

O estado das funções no `frila-dev` está em [Dependências externas](Docs/ExternalSetup.md).

## Decisões e operação

- [Arquitetura](Docs/Architecture.md)
- [Ambientes e segredos](Docs/Environments.md)
- [Integração contínua](Docs/CI.md)
- [Design system e tokens](Docs/DesignSystem.md)
- [Guia de implementação do design (Fabrício)](Docs/GuiaDoFabricio.md)
- [Handoff e acessibilidade](Docs/AccessibilityHandoff.md)
- [Relatório de falhas e privacidade](Docs/CrashReporting.md)
- [Cadastros externos pendentes](Docs/ExternalSetup.md)
