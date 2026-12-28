# Mapa de Paridade Android × iOS (1.3.0)

**Conferido em:** 25/12/2026, com os dois apps da `main` (`a03fd89e7`) abertos em simulador e emulador, no servidor de teste. Cada tela foi fotografada nos dois e comparada: o que a pessoa **consegue fazer** e se os textos dizem o mesmo. Diferença de aparência não conta.

A coluna **Aberta em aparelho** traz a data em que a tela foi aberta nos dois. "iPhone em demonstração" quer dizer que, no iPhone, ela veio do cenário de demonstração do próprio app, e não do servidor de teste. "Não aberta" vem com o motivo; nesse caso, o estado foi lido só no código.

- **Igual:** faz o mesmo que o iPhone.
- **Provisória:** faz o mesmo; falta o desenho final.
- **Falta:** existe algo no iPhone que a pessoa não consegue fazer no Android. Cada falta tem um código (F2 a F17), explicado na seção 3.

## 1. Resumo

| Estado | Das 46 telas e fluxos |
|---|:---:|
| Igual | 21 |
| Provisória | 4 |
| Falta | 21 |

Das 46, 45 foram abertas nos dois aparelhos e 1 não foi (46). Das 16 superfícies da segunda tabela, 15 foram abertas e 1 não (Documento pendente).

Quase toda "falta" é uma ação dentro de uma tela que já existe, não uma tela inteira.

---

## 2. Tabela Geral de Paridade (46 Telas e Fluxos)

| # | Tela / Fluxo no iOS | View / Rota no iOS | Estado Android | Arquivo no Android | O que falta ou difere | Aberta em aparelho |
|---|---|---|:---:|---|---|---|
| 1 | Entrada ("Frila") | `TelaEntrada` | **Falta** | `feature/entrada/src/main/kotlin/br/com/frila/feature/entrada/entrada/TelaEntrada.kt:52` | Sugestão de domínio no e-mail (F2) | 25/12 |
| 2 | Código de verificação ("Digite o código") | `TelaCodigo` | **Igual** | `feature/entrada/src/main/kotlin/br/com/frila/feature/entrada/codigo/TelaCodigo.kt:64` | — | 25/12, iPhone em demonstração |
| 3 | Cadastro ("Como você vai usar o Frila?") | `TelaCadastro` | **Provisória** | `feature/entrada/src/main/kotlin/br/com/frila/feature/entrada/cadastro/TelaCadastro.kt:64` | — | 25/12, iPhone em demonstração |
| 4 | Vagas no DF (Feed de vagas abertas) | `TelaVagas` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/feed/TelaFeedVagas.kt:61` | Filtro por data e filtros sobre a lista inteira (F3). Em PR aberto: "Limpar filtros" (#1225) | 25/12 |
| 5 | Detalhe da vaga | `TelaDetalheVaga` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaDetalheVaga.kt:94` | Candidatura pendente ao reabrir a vaga e retirar dali (F4). Na urgência, o botão diz "Candidatar-se", não "Aceitar turno" (F14) | 25/12 |
| 6 | Turno confirmado! (Sucesso candidatura) | `TurnoConfirmado` | **Provisória** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaTurnoConfirmado.kt:47` | — | 25/12 |
| 7 | Vaga preenchida (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaVagaIndisponivel.kt:120` | — | 25/12 |
| 8 | Vaga encerrada (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaVagaIndisponivel.kt:120` | — | 25/12 |
| 9 | Conflito de horário (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Provisória** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaConflitoHorario.kt:44` | — | 25/12 |
| 10 | Conta suspensa (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Igual** | `feature/conta/src/main/kotlin/br/com/frila/feature/conta/TelaContaSuspensa.kt:48` | — | 25/12, resultado do iPhone em demonstração |
| 11 | Candidaturas (Aba Minhas Candidaturas) | `TelaMinhasCandidaturas` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/candidaturas/TelasCandidaturas.kt:74` | — | 25/12 |
| 12 | Meus turnos (Lista de turnos aceitos) | `TelaMeusTurnos` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaMeusTurnos.kt:89` | Turno com check-out feito não aparece como "Concluído" (F15) | 25/12 |
| 13 | Meu turno (Acompanhamento individual) | `TelaMeuTurno` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaMeusTurnos.kt:368` | Dentro do cartão, sem tela cheia (parcial aceita). No turno cancelado, quem cancelou e se contou falta (F8). Etapa "Concluído" depois do check-out (F15) | 25/12 |
| 14 | Presença no turno (Check-in/Check-out) | `SecaoDePresenca` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaMeusTurnos.kt:662` | Avisar da saída sem localização e perguntar quando o GPS não responde (F5) | 25/12, iPhone em demonstração |
| 15 | Avaliação do turno (Profissional → Local) | `TelaAvaliacao` | **Igual** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaAvaliacao.kt:43` | O primeiro toque já envia; o iPhone pede "Enviar avaliação" | 25/12, iPhone em demonstração |
| 16 | Meu perfil (Visão geral da conta) | `TelaMeuPerfilProfissional` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPerfil.kt:105` | Com a chave da foto desligada, "Alterar foto de perfil" continua na tela (ver Diferenças) | 25/12 |
| 17 | Funções e horários (Disponibilidade) | `TelaPerfilProfissional` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaFuncoesEHorarios.kt:59` | Desenho provisório. Ponto base só por região; sem busca de função nem edição de horário (F10) | 25/12 |
| 18 | Exclusão de conta (Direito LGPD) | `TelaExclusaoDeConta` | **Falta** | `feature/conta/src/main/kotlin/br/com/frila/feature/conta/TelaExclusaoDeConta.kt:61` | Só o "Tentar novamente" da lista de turnos (F12) | 25/12 |
| 19 | Conta suspensa (Punição e contestação) | `TelaContaSuspensa` | **Falta** | `feature/conta/src/main/kotlin/br/com/frila/feature/conta/TelaContaSuspensa.kt:48` | Só o "Exportar meus dados" (F12) | 25/12 |
| 20 | Cadastro do estabelecimento | `TelaCadastroEstabelecimento` | **Falta** | `feature/estabelecimento/src/main/kotlin/br/com/frila/feature/estabelecimento/TelaCadastroEstabelecimento.kt:43` | Mapa para ajustar o ponto e cadastro de endereço fora do DF (F11). A busca de endereço já existe | 25/12, iPhone em demonstração |
| 21 | Publicar vaga (Contratante) | `TelaPublicarVaga` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/publicacao/TelaPublicarVaga.kt:97` | "Prévia" da vaga antes de publicar (F16) | 25/12 |
| 22 | Minhas vagas (Painel do contratante) | `TelaMinhasVagas` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelaMinhasVagas.kt:105` | Aviso fixo de notificações desligadas (F12). O pedido depois de publicar já existe | 25/12 |
| 23 | Detalhe da vaga do contratante | `TelaDetalheVagaContratante` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelaMinhasVagas.kt:359` | Dentro do cartão, sem tela cheia (parcial aceita). Perfil do confirmado (F7), abrir o turno cancelado (F8) e as saídas da vaga de chamada sem ninguém (F13) | 25/12 |
| 24 | Candidatos da vaga (Modo Seleção) | `SecaoDeCandidatos` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/candidatos/TelaCandidatosDaVaga.kt:90` | "Ver perfil" do candidato só com a chave `chamada_direta` (F7) | 25/12 |
| 25 | Republicar vaga | `TelaRepublicarVaga` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelasRepublicarVaga.kt:33` | Mostrar os dados copiados da vaga anterior (F17) | 25/12 |
| 26 | Acompanhamento do turno (Contratante) | `TelaTurnoDoContratante` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/contratante/TelaTurnoDoContratante.kt:93` | "Chamar de novo" (F6) e hora e tipo do check-in verificado (F8) | 25/12 |
| 27 | Avaliação do profissional (Contratante) | `DestinoAvaliacaoDoContratante` | **Provisória** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/contratante/TelaAvaliacaoDoContratante.kt:46` | O primeiro toque já envia; o iPhone pede "Enviar avaliação" | 25/12 |
| 28 | Perfil do estabelecimento | `TelaPerfilEstabelecimento` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPerfil.kt:105` | Tipo, acesso e reputação da casa (F12) | 25/12 |
| 29 | Perfil público (Consulta mútua segura) | `TelaPerfilPublico` | **Igual** | `feature/chamadas/src/main/kotlin/br/com/frila/feature/chamadas/casa/TelaPerfilPublico.kt:35` | — | 25/12 |
| 30 | Publicar vaga: erro ao ler casa | `TelaPublicarVaga (estado erro)` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/publicacao/TelaPublicarVaga.kt:97` | — | 25/12, iPhone em demonstração |
| 31 | Folha de cancelamento (Contratante) | `FolhaDeCancelamento` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelaCancelarVaga.kt:31` | — | 25/12 |
| 32 | Histórico de turnos e extrato | `TelaHistoricoDeTurnos` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaHistoricoDeTurnos.kt:55` | PDF do histórico da casa: o Android oferece só CSV (F12) | 25/12 |
| 33 | Confirmação de exclusão de conta | `TelaExclusaoDeConta (modal)` | **Igual** | `feature/conta/src/main/kotlin/br/com/frila/feature/conta/TelaExclusaoDeConta.kt:194` | — | 25/12 |
| 34 | Por que recebo vagas (Transparência) | `TelaPorQueReceboVagas` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPorQueReceboVagas.kt:40` | — ("Sair da equipe" implementado no candidato N9 critério 2) | 25/12 |
| 35 | Equipe de confiança (Favoritos) | `TelaEquipeDeConfianca` | **Igual** | `feature/equipe/src/main/kotlin/br/com/frila/feature/equipe/TelaEquipeDeConfianca.kt:46` | — | 25/12 |
| 36 | Folha de suporte no turno | `FolhaSuporteTurno` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaOcorrencia.kt:45` | "Copiar dados" do turno (F12) | 25/12 |
| 37 | Folha de denúncia / bloqueio | `FolhaDeDenuncia` | **Igual** | `feature/suporte/src/main/kotlin/br/com/frila/feature/suporte/TelaDenuncia.kt:51` | — | 25/12 |
| 38 | Ajuda do perfil (Canais / Termos) | `TelaAjudaPerfil` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaAjudaPerfil.kt:66` | Só copiar o endereço do suporte (F12) | 25/12 |
| 39 | Licenças de código aberto | `TelaLicencas` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaLicencas.kt:467` | — | 25/12, iPhone em demonstração |
| 40 | Detalhe da licença | `TelaDetalheLicenca` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaLicencas.kt:521` | — | 25/12, iPhone em demonstração |
| 41 | Explicação de notificações push | `TelaExplicacaoDoPush` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/DialogoPermissaoNotificacao.kt:23` | No Android, só aparece se a pessoa voltar ao detalhe depois de confirmar o turno (ver Diferenças). Para a casa, ver o item 22 | 25/12, iPhone em demonstração |
| 42 | Vaga indisponível (Aviso Push) | `TelaVagaIndisponivel` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaAberturaDeVaga.kt` | Quem já está confirmado vai para Meus turnos (#1716) | 25/12, iPhone em demonstração |
| 43 | Turno do aviso não encontrado (Push) | `TelaTurnoNaoEncontrado` | **Igual** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaTurnoNaoEncontrado.kt:36` | — | 25/12, iPhone em demonstração |
| 44 | Atualização obrigatória (Portão versão) | `TelaAtualizacaoObrigatoria` | **Igual** | `core/designsystem/src/main/kotlin/br/com/frila/core/designsystem/componentes/TelaAtualizacaoObrigatoria.kt:62` | — | 25/12, iPhone em demonstração; Android com a versão mínima alterada só no aparelho |
| 45 | Compartilhamento / exportação | `FolhaCompartilhamento` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPerfil.kt:316` | — | 25/12 |
| 46 | Compositor de e-mail nativo | `CompositorDeEmailNativo` | **Igual** | `app/src/main/kotlin/br/com/frila/app/EmailDeSuporte.kt:13` | — | não aberta: o simulador não tem app de e-mail. O Android entregou ao Gmail, sem conta no emulador |

### Superfícies que a tabela de 46 não tinha

| Superfície | Estado Android | Arquivo no Android | O que falta ou difere | Aberta em aparelho |
|---|:---:|---|---|---|
| Chamar direto, acompanhar chamadas, chamada recebida, preferências | **Falta** | `feature/chamadas` | Na vaga de chamada que ficou sem ninguém, "Chamar outra pessoa" e a confirmação de "Publicar para todos" (F13) | 25/12, iPhone em demonstração |
| Chamadas recebidas (lista na Conta) | **Igual** | `feature/chamadas/.../profissional/TelaChamadasRecebidas.kt:47` | — | 25/12 |
| Busca de profissionais e termos | **Igual** | `feature/chamadas/.../casa/TelaBuscaDeProfissionais.kt` | No Android a entrada é pela Conta; no iPhone, por Minhas vagas | 25/12 |
| Editar serviços | **Igual** | `feature/chamadas/.../profissional/TelaEditarServicos.kt` | Depende da chave `chamada_direta`; no iPhone, da `perfil_rico` | 25/12 |
| Apresentação e regiões | **Igual** | `feature/perfil/.../TelaApresentacaoERegioes.kt` | — | 25/12 |
| Foto de perfil | **Falta** | `feature/perfil/.../TelaFotoDePerfil.kt` | Câmera (F2); remover, ajustar o corte, "publicada" e "oculta" (F9) | 25/12, Android com a chave `foto_de_perfil` ligada só no aparelho: no teste ela está ligada para o iPhone e desligada para o Android |
| Equipe da casa, convite, trocar de casa | **Igual** | `feature/equipe/.../casa` | — | 25/12 |
| Escala de evento | **Igual** | `feature/vagas/.../escala/TelaEscalaDeEvento.kt` | — | 25/12 |
| Check-in por código | **Igual** | `feature/turnos/.../SecaoDeCheckout.kt` | — | 25/12, iPhone em demonstração |
| Documento pendente | **Provisória** | `feature/conta/.../TelaDocumentoPendente.kt` | — | não aberta: precisa de conta sem documento, e nenhum dos dois tem cenário de demonstração |
| Aparência | **Provisória** | `feature/perfil/.../TelaAparencia.kt` | — | 25/12 |
| Bloqueios | **Igual** | `feature/suporte/.../TelaBloqueios.kt` | — | 25/12 |
| Entrar com senha | **Falta** | `feature/entrada/.../senha/TelaEntradaComSenha.kt` | Só o texto da senha errada, que no iPhone aponta "Esqueci minha senha" (F12) | 25/12 |
| Recuperar senha | **Igual** | `feature/entrada/.../recuperacao/TelaRecuperacaoSenha.kt` | A sugestão de domínio é a F2 | 25/12 |
| Definir senha obrigatória | **Falta** | `feature/entrada/.../senha/TelaDefinirSenha.kt` | "Sair" (F12) | 25/12, iPhone em demonstração |
| Entrar com Google e Apple | **Igual** | `feature/entrada/.../senha` | Pelo navegador, atrás de chave, com os botões oficiais. O botão da Apple no Android existe só na versão de teste | 25/12 |

---

## 3. O que falta

Caminhos do Android a partir de `android/`; do iPhone, a partir de `iOS/Sources/Apresentacao/`. O código F1 não é mais usado.

**F2. Foto pela câmera e sugestão de domínio no e-mail.** A foto só vem da galeria (`TelaFotoDePerfil.kt:154`, `TelaPerfil.kt:670`; iPhone: `SeletorDeCamera.swift`). O campo de e-mail não sugere o domínio nas telas de entrada, senha e recuperação (iPhone: `CampoEmailComDominio.swift`).

**F3. Filtros da lista de vagas.** Falta filtrar por Hoje ou Amanhã. Função e distância filtram só as vagas já baixadas (`ServicoVagas.kt:33`, `FeedVagasViewModel.kt:373`); no iPhone o servidor filtra a lista inteira (`FeedVagasViewModel.swift:124`).

**F4. Candidatura já feita, ao abrir a vaga.** O iPhone reconhece a candidatura pendente e deixa retirar ali (`CandidaturaViewModel.swift:90`); o Android oferece "Candidatar-se" de novo (`DetalheVagaViewModel.kt`), e retirar só na aba Candidaturas.

**F5. Presença no turno.** O check-out sem localização é enviado sem avisar (`CheckinViewModel.kt:168`), e o check-in vira manual sozinho quando o GPS não responde (`CheckinViewModel.kt:133`). O iPhone diz o motivo e pergunta antes, nos dois casos (`SecaoDePresenca.swift:176`).

**F6. "Chamar de novo" no turno da casa.** O iPhone oferece a chamada direta ao mesmo profissional no fim do turno (`TelaTurnoDoContratante.swift:605`); o Android, só na equipe de confiança.

**F7. Perfil público.** A casa não abre o perfil do profissional confirmado (`TelaTurnoDoContratante.kt:224`; iPhone: `MinhasVagas.swift:1121`), e o do candidato só com a chave `chamada_direta` (`AppNavegacao.kt:2285`).

**F8. Turno cancelado e check-in verificado.** O profissional não vê quem cancelou nem se contou falta (iPhone: `MeuTurnoViewModel.swift:114`). A tela do turno da casa já mostra quem cancelou, a falta, o motivo e a data (`TelaTurnoDoContratante.kt:442`), mas Minhas vagas não leva ao turno cancelado (`MinhasVagasViewModel.kt:521`; iPhone: `MinhasVagas.swift`, posição cancelada). Também falta para a casa a hora e o tipo do check-in já verificado (iPhone: `TelaTurnoDoContratante.swift:456-469`).

**F9. Foto de perfil depois de enviada.** Remover, ajustar o corte e os estados "publicada" e "oculta" (`TelaFotoDePerfil.kt`; iPhone: `SecaoFotoDePerfil.swift`). A chamada que remove já existe em `ServicoMidia.kt:87`, sem tela.

**F10. Funções e horários.** Ponto base por endereço (o Android escolhe uma região do DF, `TelaFuncoesEHorarios.kt:384` e `TelaPontoBase.kt`), busca de função (iPhone: `SelecaoDeFuncoes.swift`) e edição de um horário que já existe (iPhone: `HorariosDaSemana.swift:502`; o Android só adiciona e remove).

**F11. Cadastro da casa.** Mapa com o marcador para ajustar o ponto, e o aviso de endereço fora do Distrito Federal, que no iPhone não impede o cadastro (`CadastroEstabelecimento.swift:259`) e no Android é recusado na região (`CadastroEstabelecimentoViewModel.kt:232`).

**F12. Ajustes pequenos (cada um cabe em meio dia).**

- ~~"Sair da equipe" em "Por que recebo vagas" (`TelaPorQueReceboVagas.kt`; a chamada já existe em `ServicoConfianca.kt:75`).~~ *(Implementado no candidato N9 critério 2.)*
- "Exportar meus dados" na conta suspensa (`TelaContaSuspensa.kt:115`).
- "Tentar novamente" na lista de turnos da exclusão (`TelaExclusaoDeConta.kt:297`).
- "Sair" na definição de senha obrigatória, ao reabrir o app com a senha pendente (`TelaDefinirSenha.kt`; iPhone: `FrilaApp.swift:654`).
- O texto da senha errada, que no iPhone aponta "Esqueci minha senha" (`EntradaComSenhaViewModel.kt:391`).
- Aviso fixo de notificações desligadas em Minhas vagas (`TelaMinhasVagas.kt:105`).
- Tipo, acesso e reputação da casa na Conta (`TelaPerfil.kt:105`; iPhone: `PerfisDaConta.swift`).
- PDF do histórico da casa: o Android oferece só CSV (`HistoricoDeTurnosViewModel.kt:117`).
- "Copiar dados" do turno no suporte (`TelaOcorrencia.kt:45`; iPhone: `FolhaSuporteTurno.swift:227`).
- Copiar o endereço do suporte na Ajuda: no iPhone o texto é selecionável (`PerfisDaConta.swift:939-945`); no Android o toque só abre o app de e-mail (`TelaAjudaPerfil.kt:96-100`).

**F13. Vaga de chamada direta que ficou sem ninguém.** No detalhe da vaga, o iPhone diz se quem aceitou saiu ou se ninguém confirmou, e oferece "Chamar outra pessoa" e "Publicar para todos", com confirmação (`SaidasDaVagaPorChamada.swift`). No Android, "Publicar para todos" existe só em Acompanhar chamadas, sai no primeiro toque e some quando alguém aceitou e depois saiu (`AcompanharChamadasViewModel.kt:46`); "Chamar outra pessoa" não existe.

**F14. Texto do botão na vaga de urgência.** Nessa vaga o toque já confirma o turno, e o iPhone diz "Aceitar turno" (`TelasDaCandidatura.swift:145`). O Android diz "Candidatar-se" nos dois modos (`TelaDetalheVaga.kt:229`).

**F15. "Concluído" depois do check-out.** Com a saída registrada, o iPhone mostra o turno como "Concluído" e a hora da saída (`ComponentesDoMeuTurno.swift:30`). O Android segue em "Presença marcada", etapa 3 de 4, até o servidor encerrar o turno (`ComponentesDeTurno.kt:70`).

**F16. Prévia da vaga.** Antes de publicar, o iPhone mostra a vaga como o profissional vai ver (`FrilaJobCreationStudioView.swift:786`). O Android não tem.

**F17. Dados copiados ao republicar.** O iPhone mostra o modo, a função, o valor e o endereço da vaga anterior (`RepublicarVaga.swift:412`). O Android diz que os dados foram copiados, mas mostra só as datas (`TelasRepublicarVaga.kt:33`).

### Diferenças que não são falta

- **O Android tem e o iPhone não:** busca, ordenação e filtros de valor e período na lista de vagas; "Parar de procurar"; a tabela da convenção ao publicar; denunciar e bloquear a casa no detalhe da vaga; o aviso de que a casa lê o motivo ao desistir do turno (os dois últimos em PR aberto no iPhone: #1705).
- **Avaliação (15 e 27):** no Android o primeiro toque já envia; o iPhone pede "Enviar avaliação".
- **Depois de publicar (21):** o iPhone fecha o formulário e mostra "Vaga Publicada!"; o Android deixa o formulário aberto e preenchido, com o botão ativo. Tocar de novo não publica outra vaga em nenhum dos dois.
- **Explicação das notificações (41):** o iPhone explica ao salvar "Funções e horários". O Android explica ao confirmar um turno, mas o aviso abre atrás da tela "Turno confirmado!" e só aparece para quem volta ao detalhe (`TelaDetalheVaga.kt:149`). Nos dois, a lista de vagas tem o aviso fixo com "Ativar notificações".
- **Foto na Conta (16):** com a chave da foto desligada, o iPhone esconde a foto. O Android mantém "Alterar foto de perfil", e a foto escolhida fica só no aparelho, sem envio (`PerfilViewModel.kt:193`).
- **Quem recebe, na confirmação (6):** o Android já mostra o nome; o iPhone ainda diz "Informado após a confirmação".
- **Publicar vaga (21):** o iPhone mostra "Experiência desejada", que não é enviada, e "Por hora", que é recusado ao publicar (`FormularioEstudioDeVaga.swift:142`). O Android não mostra nenhum dos dois.
- **Cancelar o acesso na Apple ao excluir a conta:** fora do Android por enquanto.
- **Nome vindo da Apple no cadastro:** o iPhone já preenche; no Android a pessoa digita.
- **Ilustrações nas telas de entrada:** em PR aberto para as três plataformas (#1339).

### A fazer depois do servidor

- **Bloqueio com turno confirmado:** o bloqueio não mexe no turno já confirmado. A tela de bloquear avisa que o turno continua e mostra como cancelar. No iPhone está no #1705, desligado na versão da loja.

### Fora dos três apps

A verificação de identidade (envio de documento e selfie, e o selo) não existe em nenhuma das três plataformas. Não é falta de paridade.

### Nome do arquivo do relatório

Pelo Histórico, o arquivo se chama `frila-turnos-<de>_<até>`, em CSV ou PDF.

### Não conferido

- O envio da avaliação no primeiro toque do Android (15 e 27): as telas foram abertas, sem responder.
- A tela 46 e "Documento pendente", pelos motivos da coluna.
- O aviso de endereço fora do Distrito Federal (F11) e o GPS que não responde no check-in (F5): lidos só no código. A saída sem localização (F5) foi vista nos dois.
- O botão "Sair" da senha obrigatória no iPhone (F12): aparece ao reabrir o app com a senha pendente; lido só no código. No Android, a tela foi aberta assim e não tem o botão.
