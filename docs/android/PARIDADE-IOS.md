# Mapa de Paridade Android × iOS (1.3.0)

**Conferido em:** 24/12/2026, pelo código da `main` do iPhone (1.3.0) contra o do Android, já com as saídas do cadastro. É leitura de código, tela por tela: o que a pessoa **consegue fazer** nos dois. Diferença de aparência não conta. Não é comparação lado a lado em aparelho.

- **Igual:** faz o mesmo que o iPhone.
- **Provisória:** faz o mesmo; o desenho é provisório e a tela final é do Fabrício.
- **Falta:** existe algo no iPhone que a pessoa não consegue fazer no Android. Cada falta tem um código (F1 a F12), explicado na seção 3.

## 1. Resumo

| Estado | Das 46 telas e fluxos |
|---|:---:|
| Igual | 22 |
| Provisória | 4 |
| Falta | 20 |

Quase toda "falta" é uma ação dentro de uma tela que já existe, não uma tela inteira. A auditoria de 19/11/2026 contava telas; esta conta ações, por isso o número de faltas subiu.

---

## 2. Tabela Geral de Paridade (46 Telas e Fluxos)

| # | Tela / Fluxo no iOS | View / Rota no iOS | Estado Android | Arquivo no Android | O que falta ou difere |
|---|---|---|:---:|---|---|
| 1 | Entrada ("Frila") | `TelaEntrada` | **Falta** | `feature/entrada/src/main/kotlin/br/com/frila/feature/entrada/entrada/TelaEntrada.kt:52` | Sugestão de domínio no e-mail (F2) |
| 2 | Código de verificação ("Digite o código") | `TelaCodigo` | **Igual** | `feature/entrada/src/main/kotlin/br/com/frila/feature/entrada/codigo/TelaCodigo.kt:64` | — |
| 3 | Cadastro ("Como você vai usar o Frila?") | `TelaCadastro` | **Provisória** | `feature/entrada/src/main/kotlin/br/com/frila/feature/entrada/cadastro/TelaCadastro.kt:64` | "Excluir conta" e "Sair" entraram com as saídas do cadastro |
| 4 | Vagas no DF (Feed de vagas abertas) | `TelaVagas` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/feed/TelaFeedVagas.kt:59` | Filtro por data e filtros sobre a lista inteira (F3). "Limpar filtros" em rascunho no #1225 |
| 5 | Detalhe da vaga | `TelaDetalheVaga` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaDetalheVaga.kt:88` | Candidatura pendente ao reabrir a vaga e retirar dali (F4) |
| 6 | Turno confirmado! (Sucesso candidatura) | `TurnoConfirmado` | **Provisória** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaTurnoConfirmado.kt:44` | — |
| 7 | Vaga preenchida (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaVagaIndisponivel.kt:110` | — |
| 8 | Vaga encerrada (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaVagaIndisponivel.kt:110` | — |
| 9 | Conflito de horário (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Provisória** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaConflitoHorario.kt:43` | — |
| 10 | Conta suspensa (Resultado candidatura) | `TelaResultadoDaCandidatura` | **Igual** | `feature/conta/src/main/kotlin/br/com/frila/feature/conta/TelaContaSuspensa.kt:48` | — |
| 11 | Candidaturas (Aba Minhas Candidaturas) | `TelaMinhasCandidaturas` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/candidaturas/TelasCandidaturas.kt` | — |
| 12 | Meus turnos (Lista de turnos aceitos) | `TelaMeusTurnos` | **Igual** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaMeusTurnos.kt:91` | — |
| 13 | Meu turno (Acompanhamento individual) | `TelaMeuTurno` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaMeusTurnos.kt:91` | Tela cheia: parcial aceita em 20/11. Quem cancelou e se contou falta (F8). Motivo ao cancelar: decisão pendente, ver abaixo |
| 14 | Presença no turno (Check-in/Check-out) | `SecaoDePresenca` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaMeusTurnos.kt:91` | Chegada longe do local, repetir o GPS, saída sem localização (F5) |
| 15 | Avaliação do turno (Profissional → Local) | `TelaAvaliacao` | **Igual** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaAvaliacao.kt:43` | O primeiro toque já envia; o iPhone pede "Enviar" |
| 16 | Meu perfil (Visão geral da conta) | `TelaMeuPerfilProfissional` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPerfil.kt:116` | Lista "Chamadas recebidas" (F1) |
| 17 | Funções e horários (Disponibilidade) | `TelaPerfilProfissional` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaFuncoesEHorarios.kt:59` | Desenho provisório. Sem perfil, cria funções, ponto base e horários de uma vez (#1434). Ponto base só por região; sem busca de função nem edição de horário (F10) |
| 18 | Exclusão de conta (Direito LGPD) | `TelaExclusaoDeConta` | **Falta** | `feature/conta/src/main/kotlin/br/com/frila/feature/conta/TelaExclusaoDeConta.kt:60` | Só o "Tentar novamente" da lista de turnos (F12) |
| 19 | Conta suspensa (Punição e contestação) | `TelaContaSuspensa` | **Falta** | `feature/conta/src/main/kotlin/br/com/frila/feature/conta/TelaContaSuspensa.kt:48` | Só o "Exportar meus dados" (F12). "Excluir conta" já existe |
| 20 | Cadastro do estabelecimento | `TelaCadastroEstabelecimento` | **Falta** | `feature/estabelecimento/src/main/kotlin/br/com/frila/feature/estabelecimento/TelaCadastroEstabelecimento.kt:42` | Mapa para ajustar o ponto e aviso de fora do DF (F11) |
| 21 | Publicar vaga (Contratante) | `TelaPublicarVaga` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/publicacao/TelaPublicarVaga.kt:94` | Formulário não conferido campo a campo |
| 22 | Minhas vagas (Painel do contratante) | `TelaMinhasVagas` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelaMinhasVagas.kt:94` | Aviso fixo de notificações desligadas para a casa (F12) |
| 23 | Detalhe da vaga do contratante | `TelaDetalheVagaContratante` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelaMinhasVagas.kt:94` | Tela cheia: parcial aceita em 20/11. Perfil do confirmado e dados da posição cancelada (F7, F8) |
| 24 | Candidatos da vaga (Modo Seleção) | `SecaoDeCandidatos` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/candidatos/TelaCandidatosDaVaga.kt:90` | "Ver perfil" do candidato só com a chave `chamada_direta` (F7) |
| 25 | Republicar vaga | `TelaRepublicarVaga` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelasRepublicarVaga.kt` | — |
| 26 | Acompanhamento do turno (Contratante) | `TelaTurnoDoContratante` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/contratante/TelaTurnoDoContratante.kt:90` | "Chamar de novo" (F6) e hora e tipo do check-in verificado (F8) |
| 27 | Avaliação do profissional (Contratante) | `DestinoAvaliacaoDoContratante` | **Provisória** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/contratante/TelaAvaliacaoDoContratante.kt:46` | O primeiro toque já envia; o iPhone pede "Enviar" |
| 28 | Perfil do estabelecimento | `TelaPerfilEstabelecimento` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPerfil.kt:116` | Tipo, acesso e reputação da casa (F12) |
| 29 | Perfil público (Consulta mútua segura) | `TelaPerfilPublico` | **Falta** | `feature/chamadas/src/main/kotlin/br/com/frila/feature/chamadas/casa/TelaPerfilPublico.kt:35` | Denunciar e bloquear a casa pelo perfil público (F7) |
| 30 | Publicar vaga: erro ao ler casa | `TelaPublicarVaga (estado erro)` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/publicacao/TelaPublicarVaga.kt:94` | — |
| 31 | Folha de cancelamento (Contratante) | `FolhaDeCancelamento` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/painel/TelaCancelarVaga.kt:30` | — |
| 32 | Histórico de turnos e extrato | `TelaHistoricoDeTurnos` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaHistoricoDeTurnos.kt:58` | PDF do histórico da casa: o Android oferece só CSV (F12) |
| 33 | Confirmação de exclusão de conta | `TelaExclusaoDeConta (modal)` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPerfil.kt:116` | — |
| 34 | Por que recebo vagas (Transparência) | `TelaPorQueReceboVagas` | **Falta** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPorQueReceboVagas.kt:40` | "Sair da equipe" (F12) |
| 35 | Equipe de confiança (Favoritos) | `TelaEquipeDeConfianca` | **Igual** | `feature/equipe/src/main/kotlin/br/com/frila/feature/equipe/TelaEquipeDeConfianca.kt:46` | — |
| 36 | Folha de suporte no turno | `FolhaSuporteTurno` | **Falta** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaOcorrencia.kt:45` | "Copiar dados" do turno (F12) |
| 37 | Folha de denúncia / bloqueio | `FolhaDeDenuncia` | **Igual** | `feature/suporte/src/main/kotlin/br/com/frila/feature/suporte/TelaDenuncia.kt:50` | — |
| 38 | Ajuda do perfil (Canais / Termos) | `TelaAjudaPerfil` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaAjudaPerfil.kt:66` | — |
| 39 | Licenças de código aberto | `TelaLicencas` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaLicencas.kt:467` | — |
| 40 | Detalhe da licença | `TelaDetalheLicenca` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaLicencas.kt:467` | — |
| 41 | Explicação de notificações push | `TelaExplicacaoDoPush` | **Igual** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/DialogoPermissaoNotificacao.kt:23` | Vale para o profissional; para a casa, ver o item 22 |
| 42 | Vaga indisponível (Aviso Push) | `TelaVagaIndisponivel` | **Falta** | `feature/vagas/src/main/kotlin/br/com/frila/feature/vagas/detalhe/TelaVagaIndisponivel.kt:110` | Abrir o turno de quem já ficou com a vaga (F4) |
| 43 | Turno do aviso não encontrado (Push) | `TelaTurnoNaoEncontrado` | **Igual** | `feature/turnos/src/main/kotlin/br/com/frila/feature/turnos/TelaTurnoNaoEncontrado.kt:36` | — |
| 44 | Atualização obrigatória (Portão versão) | `TelaAtualizacaoObrigatoria` | **Igual** | `core/designsystem/src/main/kotlin/br/com/frila/core/designsystem/componentes/TelaAtualizacaoObrigatoria.kt:62` | — |
| 45 | Compartilhamento / exportação | `FolhaCompartilhamento` | **Igual** | `feature/perfil/src/main/kotlin/br/com/frila/feature/perfil/TelaPerfil.kt:116` | — |
| 46 | Compositor de e-mail nativo | `CompositorDeEmailNativo` | **Igual** | `app/src/main/kotlin/br/com/frila/app/EmailDeSuporte.kt` | — |

### Superfícies que a tabela de 46 não tinha

| Superfície | Estado Android | Arquivo no Android | O que falta ou difere |
|---|:---:|---|---|
| Chamar direto, acompanhar chamadas, chamada recebida, preferências | **Igual** | `feature/chamadas` | A lista de recebidas é a F1 |
| Busca de profissionais e termos | **Igual** | `feature/chamadas/.../casa/TelaBuscaDeProfissionais.kt` | A entrada é pela Conta |
| Editar serviços | **Igual** | `feature/chamadas/.../profissional/TelaEditarServicos.kt` | Depende da chave `chamada_direta`; no iPhone, da `perfil_rico` |
| Apresentação e regiões | **Igual** | `feature/perfil/.../TelaApresentacaoERegioes.kt` | — |
| Foto de perfil | **Falta** | `feature/perfil/.../TelaFotoDePerfil.kt` | Câmera (F2); remover, ajustar o corte, "publicada" e "oculta" (F9) |
| Equipe da casa, convite, trocar de casa | **Igual** | `feature/equipe/.../casa` | — |
| Escala de evento | **Igual** | `feature/vagas/.../escala/TelaEscalaDeEvento.kt` | — |
| Check-in por código | **Falta** | `feature/turnos/.../SecaoDeCheckout.kt` | Renovar a chegada pelo GPS (F5) |
| Documento pendente | **Provisória** | `feature/conta/.../TelaDocumentoPendente.kt` | — |
| Aparência | **Provisória** | `feature/perfil/.../TelaAparencia.kt` | — |
| Bloqueios | **Igual** | `feature/suporte/.../TelaBloqueios.kt` | — |
| Entrar com senha | **Falta** | `feature/entrada/.../senha/TelaEntradaComSenha.kt` | Só o texto da senha errada, que no iPhone aponta "Esqueci minha senha" (F12) |
| Recuperar senha | **Igual** | `feature/entrada/.../recuperacao/TelaRecuperacaoSenha.kt` | A sugestão de domínio é a F2 |
| Definir senha obrigatória | **Falta** | `feature/entrada/.../senha/TelaDefinirSenha.kt` | "Sair" (F12) |
| Entrar com Google e Apple | **Igual** | `feature/entrada/.../senha` | Pelo navegador, atrás de chave. Botões oficiais em rascunho no #1338 |

---

## Fora do ecossistema: verificação de identidade (decisão do Cauê, 19/11/2026)

A verificação de identidade (envio de RG/CNH e selfie, o selo "Identidade Verificada" e a exigência depois de denúncia grave) está **fora do Frila nas três plataformas**: sem análise, sem verba, com jurídico trabalhoso e telas faltando. Não é falta de paridade: o iOS e a web não a terão, e o Android não a liga.

- **Android:** o código existe (`core/rede/.../ServicoVerificacaoIdentidade.kt`, `RepositorioVerificacaoIdentidade.kt`, `feature/perfil/.../TelaVerificacaoDocumento.kt` e `TelaConsentimentoSelo.kt`, `core/dominio/.../RegraSeloConfianca.kt`), mas fica atrás da chave `recursoSeloHabilitado` (`app/.../AppNavegacao.kt:297`), que é `false` por padrão e não é ligada em lugar nenhum do código. Desligada, a rota `selo_confianca` nem entra no grafo e o perfil não consulta o selo. Ela não pede permissão de câmera nem traz biblioteca de câmera; a foto da tela de perfil usa o seletor do sistema (`PickVisualMedia`), sem permissão. Por isso nada disso aparece na ficha de Segurança dos Dados da Play.
- **Não ligar a chave** (vale também o alerta do parecer P-059 da Bússola: a Política não cobre esse envio). Se a decisão mudar, o caminho é um parecer novo, a Política nova e as telas do Fabrício.
- **iOS e web:** não há código de verificação; só o espelho do contrato (`/rpc/solicitar_upload_verificacao` e `/rpc/confirmar_envio_verificacao` em `iOS/Contrato/openapi.yaml` e `Web/contrato/openapi.yaml`).

## 3. O que falta

**F1. Lista "Chamadas recebidas".** No iPhone fica na Conta (#1461), com as abertas primeiro e "Carregar mais". No Android a chamada só abre pelo aviso: quem perde o aviso não a acha. O detalhe da chamada já existe.

**F2. Foto pela câmera e sugestão de domínio no e-mail.** O Android só escolhe foto da galeria. O campo de e-mail não sugere o domínio nas telas de entrada, senha e recuperação.

**F3. Filtros da lista de vagas.** Falta filtrar por Hoje ou Amanhã. Função e distância filtram só as vagas já baixadas; no iPhone o servidor filtra a lista inteira. Toca a mesma tela do #1225.

**F4. Candidatura já feita, ao abrir a vaga.** O iPhone reconhece a candidatura pendente e deixa retirar ali; o Android oferece "Candidatar-se" de novo, e retirar só na aba Candidaturas. No aviso de vaga preenchida, quem ficou com a vaga vai para o turno no iPhone e vê "Vaga preenchida" no Android.

**F5. Presença no turno.** Longe do local, o iPhone diz a distância e oferece tentar de novo ou a chegada manual; o Android envia direto. Faltam repetir o GPS com a chegada pendente e avisar antes de registrar a saída sem localização.

**F6. "Chamar de novo" no turno da casa.** O iPhone oferece a chamada direta ao mesmo profissional no fim do turno; o Android só oferece incluir na equipe.

**F7. Perfil público.** A casa não abre o perfil do profissional confirmado, e o do candidato só com a chave `chamada_direta`. O profissional não denuncia nem bloqueia a casa pelo perfil dela (pelo turno, sim).

**F8. Dados do turno e da posição cancelada.** Quem cancelou, por quê e se contou falta; para a casa, também a hora e o tipo do check-in verificado.

**F9. Foto de perfil depois de enviada.** Remover, ajustar o corte e os estados "publicada" e "oculta por denúncias".

**F10. Funções e horários.** Ponto base por endereço (o Android escolhe uma região do DF), busca de função e edição de um horário que já existe.

**F11. Cadastro da casa.** Mapa com o marcador e o aviso de endereço fora do Distrito Federal.

**F12. Ajustes pequenos (cada um cabe em meio dia).** "Sair da equipe" em "Por que recebo vagas"; "Exportar meus dados" na conta suspensa; "Tentar novamente" na lista de turnos da exclusão; "Sair" na definição de senha obrigatória; o texto da senha errada; aviso de notificações desligadas em Minhas vagas; tipo, acesso e reputação da casa na Conta; PDF do histórico da casa; "Copiar dados" do turno no suporte.

### Diferenças que não são falta

- **Motivo ao cancelar o turno (profissional):** o iPhone pede e o Android não mostra, por decisão de produto de 02/10/2026 registrada em `TelaMeusTurnos.kt`, com a contradição ainda por decidir.
- **Cancelar o acesso na Apple ao excluir a conta:** fora do Android por enquanto.
- **Turno em tela cheia (13) e detalhe da vaga da casa (23):** parciais aceitas em 20/11/2026.

### Em revisão em 24/12/2026 (a tabela acima ainda não conta com eles)

- **#1540:** longe do local, o Android diz a distância e deixa tentar de novo ou seguir com o check-in manual; com o check-in pendente, registra a chegada de novo. Da F5 sobra avisar antes de registrar a saída sem localização, e perguntar antes do check-in manual quando o GPS não responde.
- **#1543:** o profissional denuncia e bloqueia a casa pelo detalhe da vaga e pelo perfil dela (parte da F7).
- **#1526:** check-out só depois do início do turno, com confirmação.
- **#1545:** a exclusão confere se a conta ainda existe antes de dizer que falhou.

### A fazer depois do servidor

- **Bloqueio com turno confirmado (regra de 24/12/2026):** o bloqueio não mexe no turno já confirmado. A tela de bloquear avisa que o turno continua e mostra como cancelar.

### Nome do arquivo do relatório

Pelo Histórico, o PDF se chama `frila-turnos-<de>_<até>.pdf`. O nome `relatorio_dos_turnos` só vale para o bloco de valores do perfil, que está desligado.

### Não conferido

O valor das chaves no servidor (com elas desligadas, parte das telas não aparece em nenhum dos dois), o formulário de publicar vaga campo a campo e a comparação lado a lado em aparelho.
