# Mapa de Paridade Android × iOS (1.3.0)

**Conferido em:** 25/12/2026, pelo código da `main` dos dois apps. É leitura de código, tela por tela: o que a pessoa **consegue fazer** nos dois. Diferença de aparência não conta. Não é comparação lado a lado em aparelho.

- **Igual:** faz o mesmo que o iPhone.
- **Provisória:** faz o mesmo; falta o desenho final.
- **Falta:** existe algo no iPhone que a pessoa não consegue fazer no Android. Cada falta tem um código (F2 a F13), explicado na seção 3.

## 1. Resumo

| Estado | Das 46 telas e fluxos |
|---|:---:|
| Igual | 23 |
| Provisória | 4 |
| Falta | 19 |

Quase toda "falta" é uma ação dentro de uma tela que já existe, não uma tela inteira.

---

## 2. Tabela Geral de Paridade (46 Telas e Fluxos)

| # | Tela / Fluxo no iOS | View / Rota no iOS | Estado Android | Arquivo no Android | O que falta ou difere |
|---|---|---|:---:|---|---|
| 1 | Entrada ("Frila") | `TelaEntrada` | **Falta** | `feature/entrada/src/main/kotlin/br/com/frila/feature/entrada/entrada/TelaEntrada.kt:52` | Sugestão de domínio no e-mail (F2) |
| 2 | Código de verificação ("Digite o código") | `TelaCodigo` | **Igual** | `feature/entrada/src/main/kotlin/br/com/frila/feature/entrada/codigo/TelaCodigo.kt:64` | — |
| 3 | Cadastro ("Como você vai usar o Frila?") | `TelaCadastro` | **Provisória** | `feature/entrada/src/main/kotlin/br/com/frila/feature/entrada/cadastro/TelaCadastro.kt:64` | — |
| 4 | Vagas no DF (Feed de vagas abertas) | `TelaVagas` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/feed/TelaFeedVagas.kt:61` | Filtro por data e filtros sobre a lista inteira (F3). Em PR aberto: "Limpar filtros" (#1225) e tirar da lista a vaga recusada como encerrada (#1714) |
| 5 | Detalhe da vaga | `TelaDetalheVaga` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaDetalheVaga.kt:94` | Candidatura pendente ao reabrir a vaga e retirar dali (F4) |
| 6 | Turno confirmado! (Sucesso candidatura) | `TurnoConfirmado` | **Provisória** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaTurnoConfirmado.kt:47` | — |
| 7 | Vaga preenchida (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaVagaIndisponivel.kt:120` | — |
| 8 | Vaga encerrada (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaVagaIndisponivel.kt:120` | — |
| 9 | Conflito de horário (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Provisória** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaConflitoHorario.kt:44` | — |
| 10 | Conta suspensa (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Igual** | `feature/conta/src/main/kotlin/br/com/frila/feature/conta/TelaContaSuspensa.kt:48` | — |
| 11 | Candidaturas (Aba Minhas Candidaturas) | `TelaMinhasCandidaturas` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/candidaturas/TelasCandidaturas.kt:74` | — |
| 12 | Meus turnos (Lista de turnos aceitos) | `TelaMeusTurnos` | **Igual** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaMeusTurnos.kt:89` | — |
| 13 | Meu turno (Acompanhamento individual) | `TelaMeuTurno` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaMeusTurnos.kt:368` | Dentro do cartão, sem tela cheia (parcial aceita). No turno cancelado, quem cancelou e se contou falta (F8) |
| 14 | Presença no turno (Check-in/Check-out) | `SecaoDePresenca` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaMeusTurnos.kt:662` | Avisar da saída sem localização e perguntar quando o GPS não responde (F5) |
| 15 | Avaliação do turno (Profissional → Local) | `TelaAvaliacao` | **Igual** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaAvaliacao.kt:43` | O primeiro toque já envia; o iPhone pede "Concluir" |
| 16 | Meu perfil (Visão geral da conta) | `TelaMeuPerfilProfissional` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPerfil.kt:105` | — |
| 17 | Funções e horários (Disponibilidade) | `TelaPerfilProfissional` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaFuncoesEHorarios.kt:59` | Desenho provisório. Ponto base só por região; sem busca de função nem edição de horário (F10) |
| 18 | Exclusão de conta (Direito LGPD) | `TelaExclusaoDeConta` | **Falta** | `feature/conta/src/main/kotlin/br/com/frila/feature/conta/TelaExclusaoDeConta.kt:61` | Só o "Tentar novamente" da lista de turnos (F12) |
| 19 | Conta suspensa (Punição e contestação) | `TelaContaSuspensa` | **Falta** | `feature/conta/src/main/kotlin/br/com/frila/feature/conta/TelaContaSuspensa.kt:48` | Só o "Exportar meus dados" (F12) |
| 20 | Cadastro do estabelecimento | `TelaCadastroEstabelecimento` | **Falta** | `feature/estabelecimento/src/main/kotlin/br/com/frila/feature/estabelecimento/TelaCadastroEstabelecimento.kt:43` | Mapa para ajustar o ponto e cadastro de endereço fora do DF (F11). A busca de endereço já existe |
| 21 | Publicar vaga (Contratante) | `TelaPublicarVaga` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/publicacao/TelaPublicarVaga.kt:97` | Mesmos campos |
| 22 | Minhas vagas (Painel do contratante) | `TelaMinhasVagas` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelaMinhasVagas.kt:105` | Aviso fixo de notificações desligadas (F12). O pedido depois de publicar já existe |
| 23 | Detalhe da vaga do contratante | `TelaDetalheVagaContratante` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelaMinhasVagas.kt:359` | Dentro do cartão, sem tela cheia (parcial aceita). Perfil do confirmado (F7), abrir o turno cancelado (F8) e as saídas da vaga de chamada sem ninguém (F13) |
| 24 | Candidatos da vaga (Modo Seleção) | `SecaoDeCandidatos` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/candidatos/TelaCandidatosDaVaga.kt:90` | "Ver perfil" do candidato só com a chave `chamada_direta` (F7) |
| 25 | Republicar vaga | `TelaRepublicarVaga` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelasRepublicarVaga.kt:33` | — |
| 26 | Acompanhamento do turno (Contratante) | `TelaTurnoDoContratante` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/contratante/TelaTurnoDoContratante.kt:93` | "Chamar de novo" (F6) e hora e tipo do check-in verificado (F8) |
| 27 | Avaliação do profissional (Contratante) | `DestinoAvaliacaoDoContratante` | **Provisória** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/contratante/TelaAvaliacaoDoContratante.kt:46` | O primeiro toque já envia; o iPhone pede "Concluir" |
| 28 | Perfil do estabelecimento | `TelaPerfilEstabelecimento` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPerfil.kt:105` | Tipo, acesso e reputação da casa (F12) |
| 29 | Perfil público (Consulta mútua segura) | `TelaPerfilPublico` | **Igual** | `feature/chamadas/src/main/kotlin/br/com/frila/feature/chamadas/casa/TelaPerfilPublico.kt:35` | — |
| 30 | Publicar vaga: erro ao ler casa | `TelaPublicarVaga (estado erro)` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/publicacao/TelaPublicarVaga.kt:97` | — |
| 31 | Folha de cancelamento (Contratante) | `FolhaDeCancelamento` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelaCancelarVaga.kt:31` | — |
| 32 | Histórico de turnos e extrato | `TelaHistoricoDeTurnos` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaHistoricoDeTurnos.kt:55` | PDF do histórico da casa: o Android oferece só CSV (F12) |
| 33 | Confirmação de exclusão de conta | `TelaExclusaoDeConta (modal)` | **Igual** | `feature/conta/src/main/kotlin/br/com/frila/feature/conta/TelaExclusaoDeConta.kt:194` | — |
| 34 | Por que recebo vagas (Transparência) | `TelaPorQueReceboVagas` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPorQueReceboVagas.kt:40` | "Sair da equipe" (F12) |
| 35 | Equipe de confiança (Favoritos) | `TelaEquipeDeConfianca` | **Igual** | `feature/equipe/src/main/kotlin/br/com/frila/feature/equipe/TelaEquipeDeConfianca.kt:46` | — |
| 36 | Folha de suporte no turno | `FolhaSuporteTurno` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaOcorrencia.kt:45` | "Copiar dados" do turno (F12) |
| 37 | Folha de denúncia / bloqueio | `FolhaDeDenuncia` | **Igual** | `feature/suporte/src/main/kotlin/br/com/frila/feature/suporte/TelaDenuncia.kt:51` | — |
| 38 | Ajuda do perfil (Canais / Termos) | `TelaAjudaPerfil` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaAjudaPerfil.kt:66` | Só copiar o endereço do suporte (F12) |
| 39 | Licenças de código aberto | `TelaLicencas` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaLicencas.kt:467` | — |
| 40 | Detalhe da licença | `TelaDetalheLicenca` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaLicencas.kt:521` | — |
| 41 | Explicação de notificações push | `TelaExplicacaoDoPush` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/DialogoPermissaoNotificacao.kt:23` | Vale para o profissional; para a casa, ver o item 22 |
| 42 | Vaga indisponível (Aviso Push) | `TelaVagaIndisponivel` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaAberturaDeVaga.kt` | Pelo aviso ou link, abrir o turno de quem já ficou com a vaga (F4). Em PR aberto: #1716 |
| 43 | Turno do aviso não encontrado (Push) | `TelaTurnoNaoEncontrado` | **Igual** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaTurnoNaoEncontrado.kt:36` | — |
| 44 | Atualização obrigatória (Portão versão) | `TelaAtualizacaoObrigatoria` | **Igual** | `core/designsystem/src/main/kotlin/br/com/frila/core/designsystem/componentes/TelaAtualizacaoObrigatoria.kt:62` | — |
| 45 | Compartilhamento / exportação | `FolhaCompartilhamento` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPerfil.kt:316` | — |
| 46 | Compositor de e-mail nativo | `CompositorDeEmailNativo` | **Igual** | `app/src/main/kotlin/br/com/frila/app/EmailDeSuporte.kt:13` | — |

### Superfícies que a tabela de 46 não tinha

| Superfície | Estado Android | Arquivo no Android | O que falta ou difere |
|---|:---:|---|---|
| Chamar direto, acompanhar chamadas, chamada recebida, preferências | **Falta** | `feature/chamadas` | Na vaga de chamada que ficou sem ninguém, "Chamar outra pessoa" e a confirmação de "Publicar para todos" (F13) |
| Chamadas recebidas (lista na Conta) | **Igual** | `feature/chamadas/.../profissional/TelaChamadasRecebidas.kt:47` | — |
| Busca de profissionais e termos | **Igual** | `feature/chamadas/.../casa/TelaBuscaDeProfissionais.kt` | A entrada é pela Conta |
| Editar serviços | **Igual** | `feature/chamadas/.../profissional/TelaEditarServicos.kt` | Depende da chave `chamada_direta`; no iPhone, da `perfil_rico` |
| Apresentação e regiões | **Igual** | `feature/perfil/.../TelaApresentacaoERegioes.kt` | — |
| Foto de perfil | **Falta** | `feature/perfil/.../TelaFotoDePerfil.kt` | Câmera (F2); remover, ajustar o corte, "publicada" e "oculta" (F9) |
| Equipe da casa, convite, trocar de casa | **Igual** | `feature/equipe/.../casa` | — |
| Escala de evento | **Igual** | `feature/vagas/.../escala/TelaEscalaDeEvento.kt` | — |
| Check-in por código | **Igual** | `feature/turnos/.../SecaoDeCheckout.kt` | — |
| Documento pendente | **Provisória** | `feature/conta/.../TelaDocumentoPendente.kt` | — |
| Aparência | **Provisória** | `feature/perfil/.../TelaAparencia.kt` | — |
| Bloqueios | **Igual** | `feature/suporte/.../TelaBloqueios.kt` | — |
| Entrar com senha | **Falta** | `feature/entrada/.../senha/TelaEntradaComSenha.kt` | Só o texto da senha errada, que no iPhone aponta "Esqueci minha senha" (F12) |
| Recuperar senha | **Igual** | `feature/entrada/.../recuperacao/TelaRecuperacaoSenha.kt` | A sugestão de domínio é a F2 |
| Definir senha obrigatória | **Falta** | `feature/entrada/.../senha/TelaDefinirSenha.kt` | "Sair" (F12) |
| Entrar com Google e Apple | **Igual** | `feature/entrada/.../senha` | Pelo navegador, atrás de chave, com os botões oficiais |

---

## 3. O que falta

Caminhos do Android a partir de `android/`; do iPhone, a partir de `iOS/Sources/Apresentacao/`. O código F1 não é mais usado.

**F2. Foto pela câmera e sugestão de domínio no e-mail.** A foto só vem da galeria (`TelaFotoDePerfil.kt:154`, `TelaPerfil.kt:670`; iPhone: `SeletorDeCamera.swift`). O campo de e-mail não sugere o domínio nas telas de entrada, senha e recuperação (iPhone: `CampoEmailComDominio.swift`).

**F3. Filtros da lista de vagas.** Falta filtrar por Hoje ou Amanhã. Função e distância filtram só as vagas já baixadas (`ServicoVagas.kt:33`, `FeedVagasViewModel.kt:373`); no iPhone o servidor filtra a lista inteira (`FeedVagasViewModel.swift:124`).

**F4. Candidatura já feita, ao abrir a vaga.** O iPhone reconhece a candidatura pendente e deixa retirar ali (`CandidaturaViewModel.swift:90`); o Android oferece "Candidatar-se" de novo (`DetalheVagaViewModel.kt`), e retirar só na aba Candidaturas. Quem já está confirmado vê "Ver meu turno" quando abre pela lista (`TelaDetalheVaga.kt:233`); pelo aviso ou link, ainda vê "Vaga preenchida" (em PR aberto: #1716).

**F5. Presença no turno.** O check-out sem localização é enviado sem avisar (`CheckinViewModel.kt:168`), e o check-in vira manual sozinho quando o GPS não responde (`CheckinViewModel.kt:133`). O iPhone diz o motivo e pergunta antes, nos dois casos (`SecaoDePresenca.swift:176`).

**F6. "Chamar de novo" no turno da casa.** O iPhone oferece a chamada direta ao mesmo profissional no fim do turno (`TelaTurnoDoContratante.swift:605`); o Android, só na equipe de confiança.

**F7. Perfil público.** A casa não abre o perfil do profissional confirmado (`TelaTurnoDoContratante.kt:224`; iPhone: `MinhasVagas.swift:1121`), e o do candidato só com a chave `chamada_direta` (`AppNavegacao.kt:2302`).

**F8. Turno cancelado e check-in verificado.** O profissional não vê quem cancelou nem se contou falta (iPhone: `MeuTurnoViewModel.swift:114`). A tela do turno da casa já mostra quem cancelou, a falta, o motivo e a data (`TelaTurnoDoContratante.kt:442`), mas Minhas vagas não leva ao turno cancelado (`MinhasVagasViewModel.kt:521`; iPhone: `MinhasVagas.swift`, posição cancelada). Também falta para a casa a hora e o tipo do check-in já verificado (iPhone: `TelaTurnoDoContratante.swift:456-469`).

**F9. Foto de perfil depois de enviada.** Remover, ajustar o corte e os estados "publicada" e "oculta" (`TelaFotoDePerfil.kt`; iPhone: `SecaoFotoDePerfil.swift`). A chamada que remove já existe em `ServicoMidia.kt:87`, sem tela.

**F10. Funções e horários.** Ponto base por endereço (o Android escolhe uma região do DF, `TelaFuncoesEHorarios.kt:384` e `TelaPontoBase.kt`), busca de função (iPhone: `SelecaoDeFuncoes.swift`) e edição de um horário que já existe (iPhone: `HorariosDaSemana.swift:502`; o Android só adiciona e remove).

**F11. Cadastro da casa.** Mapa com o marcador para ajustar o ponto, e o aviso de endereço fora do Distrito Federal, que no iPhone não impede o cadastro (`CadastroEstabelecimento.swift:259`) e no Android é recusado na região (`CadastroEstabelecimentoViewModel.kt:232`).

**F12. Ajustes pequenos (cada um cabe em meio dia).**

- "Sair da equipe" em "Por que recebo vagas" (`TelaPorQueReceboVagas.kt`; a chamada já existe em `ServicoConfianca.kt:75`).
- "Exportar meus dados" na conta suspensa (`TelaContaSuspensa.kt:115`).
- "Tentar novamente" na lista de turnos da exclusão (`TelaExclusaoDeConta.kt:297`).
- "Sair" na definição de senha obrigatória (`TelaDefinirSenha.kt`).
- O texto da senha errada, que no iPhone aponta "Esqueci minha senha" (`EntradaComSenhaViewModel.kt:391`).
- Aviso fixo de notificações desligadas em Minhas vagas (`TelaMinhasVagas.kt:105`).
- Tipo, acesso e reputação da casa na Conta (`TelaPerfil.kt:105`; iPhone: `PerfisDaConta.swift`).
- PDF do histórico da casa: o Android oferece só CSV (`HistoricoDeTurnosViewModel.kt:117`).
- "Copiar dados" do turno no suporte (`TelaOcorrencia.kt:45`; iPhone: `FolhaSuporteTurno.swift:227`).
- Copiar o endereço do suporte na Ajuda: no iPhone o texto é selecionável (`PerfisDaConta.swift:939-945`); no Android o toque só abre o app de e-mail (`TelaAjudaPerfil.kt:96-100`).

**F13. Vaga de chamada direta que ficou sem ninguém.** No detalhe da vaga, o iPhone diz se quem aceitou saiu ou se ninguém confirmou, e oferece "Chamar outra pessoa" e "Publicar para todos", com confirmação (`SaidasDaVagaPorChamada.swift`). No Android, "Publicar para todos" existe só em Acompanhar chamadas, sai no primeiro toque e some quando alguém aceitou e depois saiu (`AcompanharChamadasViewModel.kt:46`); "Chamar outra pessoa" não existe.

### Diferenças que não são falta

- **O Android tem e o iPhone não:** busca, ordenação e filtros de valor e período na lista de vagas; "Parar de procurar"; a tabela da convenção ao publicar; denunciar e bloquear a casa no detalhe da vaga; o aviso de que a casa lê o motivo ao desistir do turno (os dois últimos em PR aberto no iPhone: #1705).
- **Avaliação (15 e 27):** no Android o primeiro toque já envia; o iPhone pede "Concluir".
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

O valor das chaves no servidor (com elas desligadas, parte das telas não aparece em nenhum dos dois) e a comparação lado a lado em aparelho.
