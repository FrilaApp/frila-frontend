import Foundation
import FrilaDominio

/// Dublê do contrato para previews, testes de UI e o esquema Frila-Local. Parte das fixtures do
/// contrato e guarda o que o app faz durante a sessão. Simula uma conta só: não cobra RN25 fora
/// dos cadastros de perfil, porque o fluxo de ponta a ponta atravessa os dois perfis.
public actor ApiClienteEmMemoria: ApiCliente {
    public enum Cenario: String, CaseIterable, Sendable {
        case chamadaDireta = "chamada-direta"
        case chamadaRecorrente = "chamada-recorrente"
        /// Como `chamadaDireta`, com duas vagas diretas já chamadas (CD-RF09): uma com a chamada
        /// aberta, que dá para cancelar, e outra com a chamada recusada, que libera "Publicar para
        /// todos" (RN35). Vitrine de Acompanhar chamadas.
        case chamadasEnviadas = "chamadas-enviadas"
        /// A vaga direta em que a pessoa aceitou e depois saiu (excluiu a conta): a posição reabriu, sem ser oferecida a
        /// ninguém (RN12), e a equipe de confiança tem outra pessoa para chamar.
        case chamadaAceitaESaiu = "chamada-aceita-e-saiu"
        /// O profissional chamado: liga a chamada direta sem os dados de casa de `deChamada`.
        var deProfissionalChamado: Bool { self == .chamadaRecebida || self == .chamadasRecebidas || self == .chamadasRecebidasVazio }
        var deChamada: Bool { self == .chamadaDireta || self == .chamadaRecorrente || self == .chamadasEnviadas || self == .chamadaAceitaESaiu || deBusca }
        /// Conta de profissional com a chamada direta ligada (Preferências de chamada, CD-RF10) e uma
        /// chamada aberta da casa de exemplo (`chamadaRecebidaID`, CD-RF08). Abre com
        /// `-FRILA_PUSH chamada_recebida -FRILA_PUSH_CHAMADA_ID <chamadaRecebidaID>`.
        case chamadaRecebida = "chamada-recebida"
        /// O profissional com chamadas em vários estados (a aberta de `chamadaRecebida`, uma aceita, uma recusada e
        /// uma expirada), para a lista "Chamadas recebidas".
        case chamadasRecebidas = "chamadas-recebidas"
        /// O profissional com a chamada direta ligada e nenhuma chamada.
        case chamadasRecebidasVazio = "chamadas-recebidas-vazio"
        /// Conta de profissional com um turno que terminou sem presença verificada: o check-in manual
        /// não foi confirmado pela casa (aviso `turno_nao_verificado`, 0.2.62). O turno é o
        /// `22000000-…-0001`, o mesmo do turno encerrado.
        case turnoNaoVerificado = "turno-nao-verificado"
        /// Conta de contratante com o turno da casa (`82000000-…-0001`) encerrado como não verificado.
        case turnoNaoVerificadoContratante = "turno-nao-verificado-contratante"
        /// Check-in por código (0.2.68), conta de profissional com um turno em andamento sem check-in e a chave
        /// `checkin_por_codigo` ligada. O turno é o `24000000-…-0001`.
        case checkinPorCodigo = "checkin-por-codigo"
        /// Check-in por código, conta de contratante: o turno da casa tem o check-in manual pendente e a chave
        /// ligada. Como `checkinManualPendente`, com o caminho do código aberto.
        case checkinPorCodigoCasa = "checkin-por-codigo-casa"
        /// Check-in por código, conta de contratante aguardando o profissional chegar (distância > 100m).
        case checkinPorCodigoCasaEspera = "checkin-por-codigo-casa-espera"
        /// Os cenários em que o check-in manual da casa espera confirmação.
        var checkinManualPendente: Bool { self == .checkinManualPendente || self == .checkinPorCodigoCasa || self == .checkinPorCodigoCasaEspera }
        /// Os cenários com a chave `checkin_por_codigo` ligada.
        var checkinPorCodigoLigado: Bool { self == .checkinPorCodigo || self == .checkinPorCodigoCasa || self == .checkinPorCodigoCasaEspera }
        case sucesso = "success"
        case perfilRicoHabilitado = "perfil-rico-habilitado"
        case servicosVazios = "servicos-vazios"
        case servicosSemRede = "servicos-sem-rede"
        case servicosInclusosRecusados = "servicos-inclusos-recusados"
        /// Antes do primeiro salvar daqui, outro aparelho passa o serviço de diária para hora.
        case servicosMudadosFora = "servicos-mudados-fora"
        case primeiroAcesso = "primeiro-acesso"
        case vagaPreenchida = "vaga-preenchida"
        case inelegivel
        case funcaoIncompativel = "funcao-incompativel"
        case semRede = "sem-rede"
        case contaSuspensa = "conta-suspensa"
        /// Contestação já respondida: conserva o protocolo original com prazo passado (0.2.36).
        case contestacaoRespondida = "contestacao-respondida"
        case despachoContestacaoJaAberta = "despacho-contestacao-ja-aberta"
        /// 0.2.62: o profissional já contestou o despacho, e `criterios_de_notificacao` traz o protocolo.
        case despachoComProtocolo = "despacho-com-protocolo"
        /// Só a lista de vagas falha, com `422 campo_invalido/limite`, um erro que `vagas_abertas` produz no
        /// backend e que não é falta de rede nem de ponto de referência (estado de erro do #104).
        case erroNaLista = "erro-na-lista"
        /// `candidatar` responde `409 vaga_encerrada` (vaga cancelada, encerrada ou já iniciada).
        case vagaEncerrada = "vaga-encerrada"
        /// A lista ainda traz a vaga, e `detalhe_vaga` já a devolve encerrada: ela fechou depois da leitura da lista.
        case vagaFechouDepoisDaLista = "vaga-fechou-depois-da-lista"
        /// `candidatar` responde `422 inelegivel/perfil_suspenso` (conta suspensa, #105).
        case inelegivelSuspenso = "inelegivel-suspenso"
        case codigoErrado = "codigo-errado"
        case codigoExpirado = "codigo-expirado"
        case senhaErrada = "senha-errada"
        case senhaFraca = "senha-fraca"
        case reautenticacaoNecessaria = "reautenticacao-necessaria"
        case identidadeInexistenteNaRecuperacao = "identidade-inexistente-na-recuperacao"
        case menorDeIdade = "menor-de-idade"
        case contaExistente = "conta-existente"
        case semPerfilProfissional = "sem-perfil-profissional"
        /// Conta sem perfil: o primeiro envio falha sem rede, e a repetição cria o perfil.
        case erroCriacaoPerfilProfissional = "erro-criacao-perfil-profissional"
        case entrada = "entrada"
        case contratante = "contratante"
        /// Conta de contratante que ainda não cadastrou o estabelecimento: o fluxo começa no cadastro.
        case contratanteSemEstabelecimento = "contratante-sem-estabelecimento"
        case perfilProfissionalComErroDeRede = "perfil-profissional-com-erro-de-rede"
        /// A vaga foi criada, mas a primeira resposta se perdeu. A repetição precisa reutilizar a chave.
        case respostaPerdidaPublicacao = "resposta-perdida-publicacao"
        /// A vaga foi criada, mas o gateway devolve uma resposta inválida na primeira tentativa.
        case respostaInvalidaPublicacao = "resposta-invalida-publicacao"
        /// Painel com uma vaga vazia dentro da janela de alerta do contratante.
        case alertaVagaVazia = "alerta-vaga-vazia"
        /// Painel com uma posição confirmada para testar o perfil público do profissional.
        case painelContratante = "painel-contratante"
        /// Como `painelContratante`, com o profissional do turno já na equipe de confiança da casa (#24).
        case equipeDeConfiancaComMembro = "equipe-de-confianca-com-membro"
        /// Painel sem vagas para conferir a orientação do primeiro acesso do contratante.
        case painelVazio = "painel-vazio"
        /// Conta de contratante com um turno em andamento cujo check-in manual espera a confirmação (#19).
        case checkinManualPendente = "checkin-manual-pendente"
        /// Conta de contratante com um turno que começou há 20 minutos e ainda não teve check-in (#19).
        case atrasoNoTurno = "atraso-no-turno"
        /// Configuração remota exige versão mínima superior à atual.
        case atualizacaoObrigatoria = "atualizacao-obrigatoria"
        /// Painel com uma vaga encerrada para testar o fluxo de republicação (#147).
        case vagaEncerradaContratante = "vaga-encerrada-contratante"
        /// Turno encerrado e verificado para avaliação de turno no fluxo natural (#22).
        case turnoEncerrado = "turno-encerrado"
        /// A lista funciona, mas avaliar falha sem rede para exercitar a fila real.
        case avaliacaoSemRede = "avaliacao-sem-rede"
        case turnoEncerradoVerificado = "turno-encerrado-verificado"
        case turnoCancelado = "turno-cancelado"
        case turnoCanceladoComFalta = "turno-cancelado-com-falta"
        case turnoCanceladoSemDetalhes = "turno-cancelado-sem-detalhes"
        case turnoCanceladoOutro = "turno-cancelado-outro"
        case turnoAvaliado = "turno-avaliado"
        /// Turno dentro da janela de Estou a caminho (1 h para o início) (US14).
        case aCaminho = "a-caminho"
        /// Conta de contratante com uma vaga de seleção de uma posição e quatro candidatos pendentes (#10).
        case selecaoComCandidatos = "selecao-com-candidatos"
        /// Como `selecaoComCandidatos`, mas outro membro da casa ocupa a última posição antes: a
        /// primeira escolha responde `409 posicao_ja_preenchida`, e a releitura mostra quem ficou (RN19).
        case escolhaPerdeCorrida = "escolha-perde-corrida"
        /// Como `selecaoComCandidatos`, com o segundo candidato (Bruno) na equipe de confiança da
        /// casa: `da_equipe` vem `true` só para ele, e a ordem continua a de chegada (0.2.38, D7).
        case selecaoComCandidatoDaEquipe = "selecao-com-candidato-da-equipe"
        /// Vaga de seleção de duas posições com um candidato só: confirmá-lo esvazia a lista com a vaga ainda aberta.
        case selecaoUltimoCandidato = "selecao-ultimo-candidato"
        /// Como `selecaoComCandidatos`, com a foto aprovada do segundo candidato (Bruno) no perfil
        /// público: `foto_id` é o que `denunciar.midia_id` recebe (0.2.54, CD-RF12).
        case denunciaDeFoto = "denuncia-de-foto"
        /// Conta de contratante com a vaga de seleção que fechou sozinha 24 h antes do início, sem
        /// escolha: vaga `encerrada`, posição `cancelada` e candidaturas `expirada` (RN24).
        case selecaoEncerradaSemEscolha = "selecao-encerrada-sem-escolha"
        /// Conta de profissional, e a vaga da lista é de seleção: candidatar-se deixa a candidatura pendente.
        case vagaEmSelecao = "vaga-em-selecao"
        /// Conta de profissional que já tem candidatura pendente na vaga de seleção da lista.
        case candidaturaPendente = "candidatura-pendente"
        /// Como `candidaturaPendente`, mas a retirada não sai do aparelho: `retirar_candidatura` é sem rede.
        case retirarSemRede = "retirar-sem-rede"
        /// Conta de profissional que a casa escolheu na vaga de seleção: candidatura `aceita`, vaga
        /// `preenchida` e o turno em Meus turnos (critério 1 do #10).
        case candidaturaEscolhida = "candidatura-escolhida"
        /// Como `candidaturaEscolhida`, numa vaga de duas posições: a outra segue aberta, e a vaga continua na lista.
        case escolhidaComVagaAberta = "escolhida-com-vaga-aberta"
        /// Conta de profissional cuja candidatura foi aceita na vaga de seleção, mas o turno foi cancelado (#10).
        case candidaturaComTurnoCancelado = "candidatura-com-turno-cancelado"
        /// Conta de profissional que não foi escolhida: a casa encheu a vaga com outra pessoa, e a
        /// candidatura ficou `recusada`, sem turno (critério 1 do #10).
        case candidaturaRecusada = "candidatura-recusada"
        /// Conta de profissional cuja candidatura esperava quando a seleção fechou sozinha, 24 h
        /// antes do início: candidatura `expirada` e vaga `encerrada` (critério 2 do #10).
        case candidaturaExpirada = "candidatura-expirada"
        /// As duas exportações, a dos dados (#219) e a dos turnos (#23), falham sem rede.
        case exportarSemRede = "exportar-sem-rede"
        /// As duas exportações falham com erro do servidor.
        case exportarErroServidor = "exportar-erro-servidor"
        /// `/exportar-turnos` responde 204: o período não tem turnos (UC13, 1a).
        case exportarTurnosSemTurnos = "exportar-turnos-sem-turnos"
        case exportarIntervaloMaximoExcedido = "exportar-intervalo-maximo-excedido"
        /// Falha ao ler meu_estabelecimento (simula 404 do backend ou erro do servidor ao buscar o cadastro da casa).
        case erroAoLerMeuEstabelecimento = "erro-ao-ler-meu-estabelecimento"
        /// Publicação de vaga falha por falta de rede (#73).
        case publicarSemRede = "publicar-sem-rede"
        /// Painel com check-in já confirmado (contrato 0.2.31).
        case checkinConfirmado = "checkin-confirmado"
        /// Painel com posição cancelada com motivo informado (contrato 0.2.31).
        case posicaoCanceladaComMotivo = "posicao-cancelada-com-motivo"
        /// Servidor anterior à 0.2.31: não manda os quatro campos opcionais do painel.
        case servidorAntigo = "servidor-antigo"
        /// Conta de profissional com um turno confirmado que começa em 10 h: cancelar conta como falta (#20, RN12).
        case turnoConfirmadoPerto = "turno-confirmado-perto"
        /// Como `turnoConfirmadoPerto`, mas o turno começa em 48 h: cancelar não afeta a taxa.
        case turnoConfirmadoLonge = "turno-confirmado-longe"
        /// Como `turnoConfirmadoLonge`, mas `cancelar_posicao` é sem rede: o cancelamento vai para a fila.
        case cancelarSemRede = "cancelar-sem-rede"
        /// Servidor de hoje no lado do profissional: turnos sem estado, avaliacao e cancelamento; candidaturas sem turno_id.
        case profissionalServidorAntigo = "profissional-servidor-antigo"
        /// Foto de perfil (0.2.54), recurso ligado e nenhuma foto enviada: o fluxo de escolha e envio.
        case fotoSemFoto = "foto-sem-foto"
        /// Foto enviada e esperando a análise automática (`em_analise`).
        case fotoEmAnalise = "foto-em-analise"
        /// Foto `aprovada`, publicada para quem tem vínculo de leitura.
        case fotoAprovada = "foto-aprovada"
        /// Foto `recusada` por texto ou dado pessoal; ainda cabe pedir nova análise.
        case fotoRecusada = "foto-recusada"
        /// A análise falhou 4 vezes (`nao_publicada`, motivo `nao_analisada`); cabe pedir nova análise.
        case fotoNaoPublicada = "foto-nao-publicada"
        /// Duas denúncias ocultaram a foto (`ocultada`): fica oculta até o envio de outra.
        case fotoOcultada = "foto-ocultada"
        /// O servidor desligou o recurso (`recursos.foto_de_perfil = false`) e há uma foto aprovada: só remover.
        case fotoRecursoDesligado = "foto-recurso-desligado"
        /// Busca de profissionais (0.2.88): como `chamadaDireta`, com a chave `busca_profissionais`
        /// ligada e profissionais simulados na busca (`profissionaisNaBuscaDeExemplo`), entre eles os
        /// que as regras tiram da lista.
        case buscaDeProfissionais = "busca-de-profissionais"
        /// Como `buscaDeProfissionais`, com a conta que ainda não aceitou os Termos 1.1 (0.2.90): `buscar_profissionais`
        /// responde `403 sem_permissao` (`termos_pendentes`) até `aceitar_termos`, e a busca passa a funcionar.
        case buscaComTermosPendentes = "busca-com-termos-pendentes"
        /// Como `buscaDeProfissionais`, com o filtro do servidor recusando o recado que traz "99999" (`campo_invalido`, `recado`).
        case buscaComRecadoRecusado = "busca-com-recado-recusado"
        /// Como `buscaComRecadoRecusado`, mas a 1ª pessoa passa: a recusa só vem nas que vão pelo `vaga_id`.
        case buscaComRecadoRecusadoNoSegundo = "busca-com-recado-recusado-no-segundo"
        /// Equipe da casa (0.2.73 e 0.2.103): conta de contratante administradora do Bistrô Ipê, que tem quatro pessoas na equipe, e
        /// operadora da Cantina da Esquina (a segunda casa, para trocar de casa). O convite `tokenDeConviteDeExemplo` vale para entrar
        /// como operadora na Padaria do Bairro.
        case equipeDaCasa = "equipe-da-casa"
        /// Como `equipeDaCasa`, mas a conta é só operadora da única casa: não vê a equipe, e o servidor recusa a lista (403).
        case equipeDaCasaOperador = "equipe-da-casa-operador"
        /// Os cenários da equipe da casa.
        var deEquipeDaCasa: Bool { self == .equipeDaCasa || self == .equipeDaCasaOperador }
        /// Os cenários com a busca de profissionais ligada.
        var deBusca: Bool { self == .buscaDeProfissionais || self == .buscaComTermosPendentes || self == .buscaComRecadoRecusado || self == .buscaComRecadoRecusadoNoSegundo }
        #if DEBUG
        /// Painel com um turno encerrado e presença verificada para o ciclo de ponta a ponta (#64).
        case cicloContratanteTurnoConcluido = "ciclo-contratante-turno-concluido"
        #endif

        /// Os cenários da foto de perfil (0.2.54).
        public var daFotoDePerfil: Bool {
            switch self {
            case .fotoSemFoto, .fotoEmAnalise, .fotoAprovada, .fotoRecusada, .fotoNaoPublicada, .fotoOcultada,
                 .fotoRecursoDesligado: true
            default: false
            }
        }

        /// No Prod o recurso nasce desligado; os cenários da foto o ligam, menos `fotoRecursoDesligado`.
        /// `denuncia-de-foto` liga o recurso: o `foto_id` só vem com ele ligado (contrato 0.2.54).
        var fotoDePerfilLigada: Bool { (daFotoDePerfil && self != .fotoRecursoDesligado) || self == .denunciaDeFoto || deBusca }

        public var isServidorAntigo: Bool {
            self == .servidorAntigo || self == .profissionalServidorAntigo
        }

        /// Os cenários do modo seleção em que a conta é de quem contrata.
        var selecaoDoContratante: Bool {
            self == .selecaoComCandidatos || self == .escolhaPerdeCorrida || self == .selecaoEncerradaSemEscolha
                || self == .selecaoComCandidatoDaEquipe || self == .denunciaDeFoto || self == .selecaoUltimoCandidato
        }

        /// Os cenários do modo seleção em que a conta é de profissional e já tem candidatura na vaga,
        /// com o estado em que ela começa.
        var candidaturaDaConta: EstadoCandidatura? {
            switch self {
            case .candidaturaPendente, .retirarSemRede: .pendente
            case .candidaturaEscolhida, .escolhidaComVagaAberta, .candidaturaComTurnoCancelado, .profissionalServidorAntigo: .aceita
            case .candidaturaRecusada: .recusada
            case .candidaturaExpirada: .expirada
            default: nil
            }
        }

        var daSelecao: Bool { selecaoDoContratante || self == .vagaEmSelecao || candidaturaDaConta != nil }

        var deTurnoCancelado: Bool {
            self == .turnoCancelado || self == .turnoCanceladoComFalta || self == .turnoCanceladoSemDetalhes || self == .turnoCanceladoOutro
        }

        /// Os cenários do profissional com um turno confirmado ainda por vir (#20).
        var deTurnoConfirmado: Bool {
            self == .turnoConfirmadoPerto || self == .turnoConfirmadoLonge || self == .cancelarSemRede
        }
    }

    /// Uma candidatura como o backend a guarda: de quem é, em que vaga e em que estado.
    private struct CandidaturaGuardada {
        let id: UUID
        let vagaID: UUID
        /// Quem se candidatou, como a casa o vê em `candidatos_da_vaga`.
        let profissional: PerfilPublico
        /// Da conta do dublê, e não de um candidato simulado: só estas saem em `minhasCandidaturas`.
        let daConta: Bool
        var estado: EstadoCandidatura
        var criadaEm: Date
        var turnoID: UUID? = nil
    }

    /// As denúncias aceitas, na ordem: os testes conferem o `midia_id` que chegou (0.2.54).
    public private(set) var denunciasRecebidas: [Denuncia] = []
    private var chamadasPorChave: [UUID: Chamada] = [:]
    private var chamadasPorID: [UUID: Chamada] = [:]
    /// O `regiao_id` com que cada vaga direta nasceu: as chamadas seguintes pelo `vaga_id` usam o dela.
    private var regiaoDaVagaDireta: [UUID: Int] = [:]
    private var preferenciasDeChamadaArmazenadas = PreferenciaChamadas()
    public private(set) var ultimaVersaoAppRegistrada: String?
    public private(set) var pedidosChamadaRecebidos: [PedidoChamada] = []
    private var avaliacoes: [UUID: Avaliacao] = [:]

    private let cenario: Cenario
    private var redeCaida = false
    /// `-FRILA_SAIDA_NA_FILA recusa|aceita|perdida`: o primeiro check-out fica sem rede; no reenvio o servidor recusa
    /// (`true`) ou aceita (`false`). Em `perdida`, o primeiro já foi aceito e a resposta se perdeu; o reenvio é recusado.
    private let saidaNaFilaRecusada: Bool?
    private let respostaDaSaidaPerdida: Bool
    /// `-FRILA_ENDERECO_ESCONDIDO`: as casas são sem CNPJ, e quem não tem o turno vê como o contrato 0.2.131 manda.
    private let enderecoEscondido: Bool
    private var saidaJaFicouSemRede = false
    /// `-FRILA_ENTRADA_NA_FILA recusa|aceita`: o mesmo, para o primeiro check-in.
    private let entradaNaFilaRecusada: Bool?
    private var entradaJaFicouSemRede = false
    private let relogio: any Relogio
    #if DEBUG
    /// Só para teste de tela (`-FRILA_CODIGO_ABRE_EM <segundos>`): até quando o código responde `fora_da_janela`.
    private var codigoAbreEm: Date?
    #endif
    private let envelopes: [String: EnvelopeErroAPI]
    private let catalogo: [Funcao]
    private let regioesAdministrativasCadastradas: [RegiaoAdministrativa]
    private let configuracao: ConfiguracaoApp
    /// As mídias da conta, como `minhas_midias` as devolve (0.2.54).
    private var midias: [Midia] = []
    /// Fotos cuja nova análise já foi pedida: uma vez só por foto.
    private var novasAnalisesPedidas: Set<UUID> = []
    /// Fotos cujo arquivo já foi expurgado: `pedir_nova_analise_midia` vira `expurgada`.
    private var midiasExpurgadas: Set<UUID> = []
    public private(set) var pedidosDeUploadDeMidia: [PedidoDeUploadDeMidia] = []
    private let perfilPublicoDeExemplo: PerfilPublico
    private var sessaoAtiva = false {
        didSet { identidade.entrada(ativa: sessaoAtiva, conta: conta?.id) }
    }
    public nonisolated let travaDeExclusao = TravaDeExclusaoDeConta()
    private var conta: Conta? {
        didSet { if oldValue?.id != conta?.id { identidade.conta(conta?.id) } }
    }
    private nonisolated let identidade = IdentidadeEmMemoria()
    public nonisolated func sessaoDaAcao() -> LeituraDaSessao { identidade.leitura }
    /// A última versão dos Termos que a conta aceitou (`Usuario.termos_versao`, 0.2.90). Os cenários começam com os
    /// Termos 1.1 aceitos, menos `buscaComTermosPendentes`.
    private var termosAceitos: String? = VersaoDosTermos.minimaParaBuscar
    /// Os aceites que `aceitar_termos` registrou, na ordem em que chegaram, para o teste conferir.
    public private(set) var aceitesDeTermosRecebidos: [String] = []
    private var perfilProfissional: PerfilProfissional?
    private var servicosDoPerfil: [ServicoNoPerfil]?
    private var apresentacaoProfissional: ApresentacaoDoProfissional?
    private var regioesAtendidasCadastradas: [Int] = []
    private var atendeTodoDFCadastrado: Bool = false
    public var cenarioApresentacaoErro: CodigoErroAPI?
    public var detalhesErroApresentacao: String?
    private var tentativasCriacaoPerfil = 0
    private var estabelecimentos: [Estabelecimento]
    private var vagas: [Vaga]
    /// Testes de tela do aviso de outra vaga (`-FRILA_REGISTRO_DE_PEDIDOS`, `-FRILA_PEDIDO_RETIDO`,
    /// `-FRILA_PEDIDO_RECUSADO`): o arquivo em que cada pedido é anotado, com o id que veio nele, o pedido cuja resposta
    /// espera o teste soltar e o que o dublê recusa.
    private var registroDePedidos: String?
    private var pedidoRetido: String?
    private var pedidoRecusado: String?
    private var turnos: [Turno] = []
    /// As candidaturas da conta e as dos candidatos simulados (contrato 0.2.24). No modo seleção,
    /// reenviar devolve a mesma pendente; no modo urgência, cada confirmação guarda uma `aceita`.
    private var candidaturas: [CandidaturaGuardada] = []
    /// Os candidatos de `candidatos.json`, que os cenários de seleção põem na vaga.
    private let candidatosDeExemplo: [Candidato]
    /// De quem é o turno que a casa confirmou por escolha, quando não é o da conta do dublê. Esses
    /// turnos servem ao painel e às operações da casa, e ficam fora de `meusTurnos`.
    private var profissionaisEscolhidos: [UUID: PerfilPublico] = [:]
    /// Posições que o fechamento das 24 h cancelou ainda abertas, por vaga (RN24).
    private var posicoesFechadas: [UUID: [UUID]] = [:]
    /// No cenário `escolhaPerdeCorrida`, a outra escolha só chega antes uma vez.
    private var corridaJaPerdida = false
    /// Quantas vezes `candidatar` foi chamado: os testes de toque duplo leem isso.
    public private(set) var chamadasACandidatar = 0
    public private(set) var chamadasAEscolherCandidato = 0
    public private(set) var chamadasARetirarCandidatura = 0
    public private(set) var chamadasAVerificarCodigo = 0
    public private(set) var chamadasASolicitarRecuperacao = 0
    public private(set) var chamadasAEntrarComSenha = 0
    public private(set) var senhasDefinidas = 0
    public private(set) var chamadasACriarConta = 0
    public private(set) var chamadasAPublicarVaga = 0
    public private(set) var chamadasAExportarMeusDados = 0
    /// O que chegou a `exportarTurnos`, na ordem: os testes conferem o período, o formato e o estabelecimento.
    public private(set) var pedidosDeExportacaoDeTurnos: [PedidoExportacaoTurnos] = []
    public private(set) var chavesPublicacaoRecebidas: [UUID] = []
    public private(set) var publicacoesRecebidas: [PublicacaoVaga] = []
    public private(set) var vagasCriadas = 0
    public private(set) var chamadasARepublicarPosicoesRestantes = 0
    public var erroSimuladoRepublicarPosicoesRestantes: ErroDaApi?
    public var simularFalhaTransitoriaRepublicar: Bool = false
    private var chavePrimeiraTentativaRepublicar: UUID?
    private var republicadasDe: [UUID: UUID] = [:]
    private var publicacoesPorChave: [UUID: VagaPublicada] = [:]
    /// Quantas vezes `publicarEscala` foi chamado, e o que chegou, na ordem: os testes de escala leem isso.
    public private(set) var chamadasAPublicarEscala = 0
    public private(set) var escalasRecebidas: [PublicacaoEscala] = []
    /// As escalas gravadas por chave, como o backend guarda: repetir a chave devolve a mesma, sem gravar de novo.
    private var escalasPorChave: [UUID: EscalaPublicada] = [:]

    // MARK: Equipe da casa (0.2.73 e 0.2.103)

    /// Uma pessoa da casa como o servidor a guarda: o `id` é o do vínculo (`membro_id`).
    private struct MembroGuardado {
        let id: UUID
        var nome: String
        var papel: PapelMembro
        let desde: Date
        let eVoce: Bool
    }

    /// Um convite como o servidor o guarda: de uso único, com validade.
    private struct ConviteGuardado {
        var id = UUID()
        var email = ""
        var criadoEm = Date.distantPast
        let estabelecimentoID: UUID
        let papel: PapelMembro
        let expiraEm: Date
        var usado = false
    }

    public static let cantinaDaEsquinaID = UUID(uuidString: "30000000-0000-0000-0000-000000000002")!
    public static let padariaDoBairroID = UUID(uuidString: "30000000-0000-0000-0000-000000000003")!
    public static let membroDaContaID = UUID(uuidString: "93000000-0000-0000-0000-000000000001")!
    public static let membroRenataID = UUID(uuidString: "93000000-0000-0000-0000-000000000002")!
    public static let membroMarinaID = UUID(uuidString: "93000000-0000-0000-0000-000000000003")!
    public static let membroPauloID = UUID(uuidString: "93000000-0000-0000-0000-000000000004")!
    /// O token do convite de exemplo do cenário `equipeDaCasa`: montado na hora, sem um segredo no código.
    public static let tokenDeConviteDeExemplo = String(repeating: "ef", count: 32)

    private var membrosPorCasa: [UUID: [MembroGuardado]] = [:]
    private var convitesPorToken: [String: ConviteGuardado] = [:]
    /// O próximo cancelamento apaga e perde a resposta, e a releitura logo depois também falha.
    private var cancelamentoPerdeAResposta = false
    private var falharProximaLeituraDeConvites = false
    /// As casas que só entram na conta pelo aceite de um convite.
    private var casasDeConvite: [UUID: Estabelecimento] = [:]
    public private(set) var chamadasAMembrosDaCasa = 0
    public private(set) var convitesGerados: [(estabelecimentoID: UUID, email: String, papel: PapelMembro)] = []
    /// O que chegou a `aceitarConviteDeMembro`, na ordem: o teste confere que texto inválido nunca chega aqui.
    public private(set) var tokensRecebidosNoAceite: [String] = []
    public private(set) var membrosRemovidos: [UUID] = []
    public private(set) var administracoesTransferidas: [UUID] = []
    /// Registros de presença gravados por turno, como o backend guarda: repetir devolve o gravado.
    private var checkins: [UUID: ResultadoRegistro] = [:]
    private var checkouts: [UUID: ResultadoRegistro] = [:]
    /// Turnos cuja posição foi cancelada. Continuam em `meusTurnos`, como no backend, que não
    /// filtra pelo estado da posição, e no painel, como posição `cancelada`. A posição cancelada
    /// não volta a ficar aberta (RN12).
    private var turnosCancelados: [Turno] = []
    /// Posições novas que um cancelamento ou uma reabertura abriu, por vaga: o painel as mostra com
    /// o id que a chamada devolveu, e a próxima candidatura ocupa a primeira.
    private var posicoesReabertas: [UUID: [UUID]] = [:]
    /// Contrato 0.2.38 (D4 e D5): as posições de vaga em seleção que voltaram a abrir a 24 h ou
    /// menos do início, por vaga. São repostas em **urgência**: a candidatura confirma na hora, e
    /// o fechamento das 24 h não as cancela. A mais de 24 h, a posição reaberta volta a ser seleção.
    private var posicoesEmUrgencia: [UUID: Set<UUID>] = [:]
    /// As posições reabertas por atraso (`reabrir_por_atraso`): aceitam candidatura depois do
    /// início, até 1 h antes do fim (contrato 0.2.19, decisão 8zLfn0mt).
    private var posicoesReabertasPorAtraso: Set<UUID> = []
    /// Ids das posições abertas que nenhum cancelamento abriu, por vaga. O painel os mostra, e a
    /// candidatura ou a escolha ocupa um deles: como no backend, a posição confirmada é uma que o
    /// painel já mostrava como aberta, e o id não muda de uma leitura para a outra.
    private var posicoesAbertasDoPainel: [UUID: [UUID]] = [:]
    /// O que `reabrir_por_atraso` devolveu por posição: reenviar devolve o mesmo.
    private var reaberturasPorAtraso: [UUID: ResultadoCancelamento] = [:]
    /// Quando o contratante confirmou o check-in manual (contrato 0.2.31).
    private var confirmacoesDeCheckin: [UUID: Date] = [:]
    /// O código de check-in em vigor de cada turno, como o estado do servidor (0.2.68). Só a casa o vê.
    private var codigosDeCheckin: [UUID: CodigoEmitido] = [:]
    /// Tentativas erradas por turno: o contador é do servidor, e código novo não o zera.
    private var tentativasErradasDoCodigo: [UUID: Int] = [:]
    private var bloqueioTemporarioDoCodigoAte: [UUID: Date] = [:]
    private var caminhoDoCodigoEncerrado: Set<UUID> = []
    private var codigosEmitidos = 0
    /// Os `sinais` do último `fazer_checkin` e quantas validações chegaram: os testes conferem o que saiu.
    public private(set) var sinaisDoUltimoCheckin: SinaisDoCheckin?
    public private(set) var chamadasAValidarCodigo = 0

    private struct CodigoEmitido {
        let codigo: String
        let expiraEm: Date
    }

    /// Validade do código e do bloqueio temporário: o tempo configurado do servidor (hoje 5 minutos).
    public static let validadeDoCodigoDeCheckin: TimeInterval = 300
    /// Os códigos que o dublê emite, em sequência (o primeiro é o do exemplo do contrato).
    public static let codigosDeExemplo = ["482913", "739104", "205867", "916342"]
    /// Precisão ruim, como no servidor (frila-backend #464): a partir de 100 m. Distância suspeita: de 150 a 200 m, inclusive.
    private static let precisaoRuimNoDuble = 100
    /// Detalhe do cancelamento por posição (contrato 0.2.31).
    private var cancelamentosPorPosicao: [UUID: CancelamentoDaPosicao] = [:]
    /// Resultado e autor original: só o mesmo autor pode repetir sem efeitos (0.2.35).
    private var resultadosDeCancelamento: [UUID: (autor: UUID, resultado: ResultadoCancelamento)] = [:]
    private var vagasCanceladas: [UUID: (autor: UUID, resultado: VagaCancelada)] = [:]
    private var denunciasPorChave: [UUID: Protocolo] = [:]
    private var suportesPorChave: [UUID: Protocolo] = [:]
    private var chamadosDeSuportePorDia: [DataCivil: Int] = [:]
    private var bloqueios: [Alvo: Bloqueio] = [:]
    /// Suspensão dos cenários de conta suspensa e contestação respondida.
    private var suspensao: Suspensao?
    /// A equipe de confiança de cada estabelecimento, como a tabela `equipe_confianca`: os ids dos
    /// profissionais, do incluído mais recente para o mais antigo. Na conta de profissional, ele
    /// começa na equipe da casa das fixtures (RF18); na de contratante, a equipe começa vazia, salvo
    /// no cenário `equipeDeConfiancaComMembro`.
    private var equipesDeConfianca: [UUID: [UUID]] = [:]
    /// Os relatos que chegaram a `pedirRevisaoDespacho`, já aparados: os testes conferem o envio.
    public private(set) var relatosDeRevisaoDespacho: [String] = []
    private var revisoesDeDespacho: [UUID: Protocolo] = [:]
    /// A conta dona de cada token de push, como a tabela `dispositivo`: um dono por token.
    private var dispositivos: [String: UUID] = [:]
    /// O `vinculo_id` de cada token (contrato 0.2.30): novo quando o token entra ou troca de dono,
    /// o mesmo no registro repetido pela mesma conta, e fora quando `remover_dispositivo` o tira.
    private var vinculos: [String: UUID] = [:]
    /// Quanto `responder_chamada` demora, para provar o que a tela faz quando a pessoa volta antes da resposta.
    private let atrasoDaResposta: Duration?
    /// Eventos de telemetria recebidos pelo servidor simulado (contrato 0.2.41, RN15).
    public private(set) var eventosRegistrados: [RegistroDeEvento] = []

    public init(
        cenario: Cenario = .sucesso,
        relogio: any Relogio = RelogioDoSistema(),
        vagas: [Vaga]? = nil,
        sessaoAtivaInicial: Bool = false,
        erroSimuladoRepublicarPosicoesRestantes: ErroDaApi? = nil,
        simularFalhaTransitoriaRepublicar: Bool = false,
        paraCompararLigado: Bool = false,
        chamadaDiretaDesligada: Bool = false,
        denunciaUrgente: Bool = false,
        aceiteDoBloqueio: Bool = false,
        cancelarConvite: Bool = false,
        cancelamentoSemResposta: Bool = false,
        atrasoDaResposta: Duration? = nil,
        saidaNaFilaRecusada: Bool? = nil,
        respostaDaSaidaPerdida: Bool = false,
        entradaNaFilaRecusada: Bool? = nil,
        enderecoEscondido: Bool = false
    ) {
        self.enderecoEscondido = enderecoEscondido
        self.saidaNaFilaRecusada = saidaNaFilaRecusada
        self.respostaDaSaidaPerdida = respostaDaSaidaPerdida
        self.entradaNaFilaRecusada = entradaNaFilaRecusada
        self.atrasoDaResposta = atrasoDaResposta
        cancelamentoPerdeAResposta = cancelamentoSemResposta
        self.cenario = cenario
        self.relogio = relogio
        if cenario == .buscaComTermosPendentes { termosAceitos = nil }
        self.sessaoAtiva = sessaoAtivaInicial
        self.erroSimuladoRepublicarPosicoesRestantes = erroSimuladoRepublicarPosicoesRestantes
        self.simularFalhaTransitoriaRepublicar = simularFalhaTransitoriaRepublicar
        do {
            envelopes = try FixturesDoContrato.erros()
            catalogo = try FixturesDoContrato.carregar("funcoes", como: [ContratoAPI.FuncaoDTO].self).map { $0.dominio() }
            regioesAdministrativasCadastradas = (try? FixturesDoContrato.carregar("regioes-administrativas", como: [ContratoAPI.RegiaoAdministrativaDTO].self).map { $0.dominio() }) ?? []
            let configuracaoBase = try FixturesDoContrato.carregar("configuracao-do-app", como: ContratoAPI.ConfiguracaoDoAppDTO.self).dominio()
            let perfilRicoHabilitado = (cenario == .perfilRicoHabilitado || cenario == .servicosVazios || cenario == .servicosInclusosRecusados
                || cenario == .servicosMudadosFora)
            configuracao = ConfiguracaoApp(
                versaoMinima: configuracaoBase.versaoMinima,
                versaoRecomendada: configuracaoBase.versaoRecomendada,
                mensagem: configuracaoBase.mensagem,
                urlDaLoja: configuracaoBase.urlDaLoja,
                recursos: RecursosDoApp(
                    fotoDePerfil: cenario.fotoDePerfilLigada,
                    // `chamadaDiretaDesligada`: a chave desligada depois que a vaga direta já existe.
                    chamadaDireta: !chamadaDiretaDesligada && (cenario.deChamada || cenario.deProfissionalChamado),
                    perfilRico: perfilRicoHabilitado,
                    checkinPorCodigo: cenario.checkinPorCodigoLigado,
                    buscaProfissionais: !chamadaDiretaDesligada && cenario.deBusca,
                    valorSugerido: paraCompararLigado,
                    denunciaUrgente: denunciaUrgente,
                    aceiteDoBloqueio: aceiteDoBloqueio,
                    cancelarConvite: cancelarConvite
                )
            )
            midias = Self.midiasIniciais(cenario, agora: relogio.agora)
            perfilPublicoDeExemplo = try FixturesDoContrato.carregar("perfil-publico", como: ContratoAPI.PerfilPublicoDTO.self).dominio()
            candidatosDeExemplo = try FixturesDoContrato.carregar("candidatos", como: [ContratoAPI.CandidatoDTO].self).map { $0.dominio() }
            let usuario = try FixturesDoContrato.carregar("usuario", como: ContratoAPI.UsuarioDTO.self).dominio()
            #if DEBUG
            let ehCicloContratante = cenario == .cicloContratanteTurnoConcluido || cenario.deChamada
            #else
            let ehCicloContratante = cenario.deChamada
            #endif
            if cenario == .primeiroAcesso || cenario == .entrada || cenario == .menorDeIdade || cenario == .codigoErrado || cenario == .codigoExpirado {
                conta = nil
                perfilProfissional = nil
            } else {
                if cenario == .contratante || cenario.checkinManualPendente || cenario == .atrasoNoTurno || cenario == .painelContratante || (cenario == .equipeDeConfiancaComMembro || cenario.deChamada) || cenario == .painelVazio || cenario == .alertaVagaVazia || cenario == .contratanteSemEstabelecimento || cenario == .vagaEncerradaContratante || cenario == .checkinConfirmado || cenario == .posicaoCanceladaComMotivo || cenario == .servidorAntigo || cenario.selecaoDoContratante || ehCicloContratante || cenario == .erroAoLerMeuEstabelecimento || cenario == .publicarSemRede || cenario == .turnoNaoVerificadoContratante || cenario.deEquipeDaCasa {
                    conta = Conta(
                        id: usuario.id,
                        perfil: .contratante,
                        nome: usuario.nome,
                        telefone: usuario.telefone,
                        email: usuario.email,
                        nascimento: usuario.nascimento,
                        estado: usuario.estado
                    )
                    perfilProfissional = nil
                } else {
                    conta = usuario
                    if cenario == .semPerfilProfissional || cenario == .erroCriacaoPerfilProfissional {
                        perfilProfissional = nil
                    } else {
                        perfilProfissional = try FixturesDoContrato.carregar("perfil-profissional", como: ContratoAPI.PerfilProfissionalDTO.self).dominio()
                    }
                }
            }
            if cenario == .funcaoIncompativel, let perfil = perfilProfissional {
                perfilProfissional = PerfilProfissional(
                    id: perfil.id, usuarioID: perfil.usuarioID,
                    funcoes: catalogo.filter { $0.nome == "Bartender" }, pontoBase: perfil.pontoBase,
                    disponibilidades: perfil.disponibilidades, reputacao: perfil.reputacao
                )
            }
            if (cenario == .contaSuspensa || cenario == .contestacaoRespondida), let ativa = conta {
                conta = Conta(
                    id: ativa.id, perfil: ativa.perfil, nome: ativa.nome, telefone: ativa.telefone, email: ativa.email,
                    nascimento: ativa.nascimento, estado: .suspensa
                )
                suspensao = Suspensao(
                    motivo: "Denúncia grave confirmada pela Equipe Frila",
                    desde: relogio.agora.addingTimeInterval(-20 * 24 * 60 * 60),
                    contestacao: cenario == .contestacaoRespondida ? Protocolo(
                        ocorrenciaID: UUID(uuidString: "11111111-2222-3333-4444-555555555555")!,
                        tipo: .contestacao, criadaEm: relogio.agora.addingTimeInterval(-10 * 86400),
                        prazoRespostaAte: DataCivil.deSaoPaulo(relogio.agora, somandoDias: -3)!
                    ) : nil
                )
            }
            if cenario == .despachoComProtocolo, let ativa = conta {
                revisoesDeDespacho[ativa.id] = Protocolo(
                    ocorrenciaID: UUID(uuidString: "a0000000-0000-0000-0000-000000000003")!,
                    tipo: .revisaoDespacho, criadaEm: relogio.agora.addingTimeInterval(-2 * 86400),
                    prazoRespostaAte: DataCivil.deSaoPaulo(relogio.agora, somandoDias: 3)!
                )
            }
            estabelecimentos = (conta == nil || cenario == .contratanteSemEstabelecimento) ? [] : [try FixturesDoContrato.carregar("estabelecimento", como: ContratoAPI.EstabelecimentoDTO.self).dominio()]
            if cenario.deEquipeDaCasa, let casa = estabelecimentos.first, let conta {
                let agora = relogio.agora
                let dia: TimeInterval = 24 * 60 * 60
                let operadora = cenario == .equipeDaCasaOperador
                let outras = Estabelecimento(
                    id: Self.cantinaDaEsquinaID, nome: "Cantina da Esquina", tipo: .foodService, endereco: "CLN 207, Asa Norte, Brasília - DF",
                    regiaoAdministrativa: casa.regiaoAdministrativa, ponto: casa.ponto, papel: .operador
                )
                let padaria = Estabelecimento(
                    id: Self.padariaDoBairroID, nome: "Padaria do Bairro", tipo: .foodService, endereco: "SQS 308, Asa Sul, Brasília - DF",
                    regiaoAdministrativa: casa.regiaoAdministrativa, ponto: casa.ponto, papel: .operador
                )
                if operadora {
                    estabelecimentos = [Estabelecimento(
                        id: casa.id, nome: casa.nome, tipo: casa.tipo, endereco: casa.endereco,
                        regiaoAdministrativa: casa.regiaoAdministrativa, ponto: casa.ponto, papel: .operador
                    )]
                } else {
                    estabelecimentos = estabelecimentos + [outras]
                }
                membrosPorCasa[casa.id] = [
                    MembroGuardado(id: Self.membroDaContaID, nome: conta.nome, papel: operadora ? .operador : .administrador,
                                   desde: agora.addingTimeInterval(-400 * dia), eVoce: true),
                    MembroGuardado(id: Self.membroRenataID, nome: "Renata Dias", papel: .administrador,
                                   desde: agora.addingTimeInterval(-200 * dia), eVoce: false),
                    MembroGuardado(id: Self.membroMarinaID, nome: "Marina Souza", papel: .operador,
                                   desde: agora.addingTimeInterval(-120 * dia), eVoce: false),
                    MembroGuardado(id: Self.membroPauloID, nome: "Paulo Lima", papel: .operador,
                                   desde: agora.addingTimeInterval(-30 * dia), eVoce: false),
                ]
                casasDeConvite[Self.padariaDoBairroID] = padaria
                convitesPorToken[Self.tokenDeConviteDeExemplo] = ConviteGuardado(
                    estabelecimentoID: padaria.id, papel: .operador, expiraEm: agora.addingTimeInterval(7 * dia)
                )
                // Dois pendentes fictícios da própria casa (contrato 0.2.158).
                for (indice, (email, papel)) in [("joana.alves@exemplo.com", PapelMembro.operador), ("bruno.teixeira@exemplo.com", .administrador)].enumerated() {
                    let criadoEm = agora.addingTimeInterval(-Double(indice + 1) * dia)
                    convitesPorToken[String(repeating: indice == 0 ? "ab" : "cd", count: 32)] = ConviteGuardado(
                        email: email, criadoEm: criadoEm, estabelecimentoID: casa.id, papel: papel,
                        expiraEm: criadoEm.addingTimeInterval(7 * dia)
                    )
                }
            }
            if let casa = estabelecimentos.first, conta?.perfil == .profissional || (cenario == .equipeDeConfiancaComMembro || cenario.deChamada) {
                equipesDeConfianca[casa.id] = [perfilPublicoDeExemplo.id]
            }
            if let casa = estabelecimentos.first, cenario == .selecaoComCandidatoDaEquipe, candidatosDeExemplo.count > 1 {
                equipesDeConfianca[casa.id] = [candidatosDeExemplo[1].profissional.id]
            }
            if let vagas {
                self.vagas = vagas
            } else {
                let vaga = try FixturesDoContrato.carregar("vaga", como: ContratoAPI.VagaDTO.self).dominio()
                let ateInicio: TimeInterval = switch cenario {
                case .alertaVagaVazia: 2 * 60 * 60
                case .checkinManualPendente, .checkinPorCodigoCasa, .checkinPorCodigoCasaEspera, .checkinConfirmado, .servidorAntigo, .posicaoCanceladaComMotivo: -10 * 60
                case .atrasoNoTurno: -20 * 60
                case .vagaEncerradaContratante: -10 * 60 * 60
                #if DEBUG
                case .cicloContratanteTurnoConcluido: -10 * 60 * 60
                #endif
                // Os dois lados das 24 h da RN12: a 10 h o cancelamento do profissional é falta; a 48 h, não.
                // A meia hora a mais segura o "10 h"/"48 h" do aviso (horas para baixo) durante o teste.
                case .turnoConfirmadoPerto: 10 * 60 * 60 + 30 * 60
                case .turnoConfirmadoLonge, .cancelarSemRede: 48 * 60 * 60 + 30 * 60
                case .aCaminho: 1 * 60 * 60
                // A vaga de seleção exige mais de 24 h (RN24); a que fechou sozinha já está dentro delas.
                case .selecaoUltimoCandidato: 72 * 60 * 60
                case .selecaoEncerradaSemEscolha, .candidaturaExpirada: 20 * 60 * 60
                case .selecaoComCandidatos, .escolhaPerdeCorrida, .selecaoComCandidatoDaEquipe, .denunciaDeFoto, .vagaEmSelecao, .candidaturaPendente,
                     .retirarSemRede, .candidaturaEscolhida, .escolhidaComVagaAberta, .candidaturaRecusada: 72 * 60 * 60
                case .sucesso, .semRede, .primeiroAcesso, .profissionalServidorAntigo: 30 * 60
                // Começou 8 h atrás e terminou faz 2 h (a vaga de exemplo dura 6 h).
                case .turnoNaoVerificadoContratante: -8 * 60 * 60
                default: 24 * 60 * 60
                }
                let baseVaga = (cenario == .vagaEncerradaContratante || ehCicloContratante || cenario == .turnoNaoVerificadoContratante) ? Self.copia(vaga, estado: .encerrada) : vaga
                #if DEBUG
                // Só para teste de tela (`-FRILA_VAGA_COMECA_EM <segundos>`, negativo para a que já começou).
                let comecaEm = Self.segundos(de: "-FRILA_VAGA_COMECA_EM") ?? ateInicio
                #else
                let comecaEm = ateInicio
                #endif
                self.vagas = [try Self.noFuturo(baseVaga, agora: relogio.agora, inicioEm: comecaEm)]
            }
            if cenario == .painelVazio || cenario == .contratanteSemEstabelecimento { self.vagas = [] }
            if cenario == .painelContratante || (cenario == .equipeDeConfiancaComMembro || cenario.deChamada) || cenario.checkinManualPendente || cenario == .atrasoNoTurno
                || cenario == .checkinConfirmado || cenario == .posicaoCanceladaComMotivo || cenario == .servidorAntigo || ehCicloContratante
                || cenario == .turnoNaoVerificadoContratante,
                let vaga = self.vagas.first {
                let turnoID = UUID(uuidString: "82000000-0000-0000-0000-000000000001")!
                let posicaoID = UUID(uuidString: "82000000-0000-0000-0000-000000000002")!
                let turnoExemplo = Turno(
                    id: turnoID, posicaoID: posicaoID, vaga: vaga.resumo,
                    contraparte: perfilPublicoDeExemplo,
                    verificacao: cenario == .turnoNaoVerificadoContratante ? .naoVerificado
                        : (cenario == .painelContratante || (cenario == .equipeDeConfiancaComMembro || cenario.deChamada) || cenario == .checkinConfirmado || ehCicloContratante || cenario == .servidorAntigo) ? .verificado : .pendente,
                    valorAcordado: vaga.valor, podeAvaliar: false
                )
                if cenario == .posicaoCanceladaComMotivo {
                    turnos = []
                    turnosCancelados = [turnoExemplo]
                    cancelamentosPorPosicao[posicaoID] = CancelamentoDaPosicao(
                        causa: .profissional,
                        falta: true,
                        motivo: "Imprevisto de saúde e não poderei comparecer.",
                        canceladaEm: relogio.agora.addingTimeInterval(-30 * 60)
                    )
                } else {
                    turnos = [turnoExemplo]
                    if cenario == .turnoNaoVerificadoContratante {
                        // O check-in manual que a casa não confirmou até o fim: o turno fecha não verificado.
                        checkins[turnoID] = ResultadoRegistro(
                            turnoID: turnoID, tipo: .manual, verificacao: .naoVerificado,
                            registradoEm: vaga.periodo.inicio.addingTimeInterval(-2 * 60), distanciaMetros: nil
                        )
                    } else if cenario == .checkinPorCodigoCasa {
                        // Na casa do check-in por código, o profissional chegou há 2 min a 20m (elegível)
                        checkins[turnoID] = ResultadoRegistro(
                            turnoID: turnoID, tipo: .manual, verificacao: .pendente,
                            registradoEm: relogio.agora.addingTimeInterval(-2 * 60), distanciaMetros: 20
                        )
                    } else if cenario == .checkinPorCodigoCasaEspera {
                        // Na casa do check-in por código, o profissional ainda não chegou (distância acima do raio)
                        checkins[turnoID] = ResultadoRegistro(
                            turnoID: turnoID, tipo: .manual, verificacao: .pendente,
                            registradoEm: relogio.agora.addingTimeInterval(-2 * 60), distanciaMetros: 350
                        )
                    } else if cenario.checkinManualPendente {
                        checkins[turnoID] = ResultadoRegistro(
                            turnoID: turnoID, tipo: .manual, verificacao: .pendente,
                            registradoEm: vaga.periodo.inicio.addingTimeInterval(-2 * 60), distanciaMetros: nil
                        )
                    } else if cenario == .checkinConfirmado || ehCicloContratante {
                        checkins[turnoID] = ResultadoRegistro(
                            turnoID: turnoID, tipo: .manual, verificacao: .verificado,
                            registradoEm: vaga.periodo.inicio.addingTimeInterval(-5 * 60), distanciaMetros: nil
                        )
                        confirmacoesDeCheckin[turnoID] = vaga.periodo.inicio.addingTimeInterval(2 * 60)
                        if ehCicloContratante {
                            checkouts[turnoID] = ResultadoRegistro(
                                turnoID: turnoID, tipo: .manual, verificacao: .verificado,
                                registradoEm: vaga.periodo.fim, distanciaMetros: nil
                            )
                        }
                    }
                }
                self.vagas[0] = Self.comPosicoesAbertas(max(0, vaga.posicoesAbertas - 1), em: vaga)
            }
            if cenario.daSelecao, let vaga = self.vagas.first {
                // Uma posição só: a escolha de um candidato enche a vaga e libera os outros.
                let posicoes = cenario == .selecaoUltimoCandidato ? 2 : 1
                let selecao = Self.copia(vaga, posicoes: posicoes, posicoesAbertas: posicoes, modo: .selecao)
                self.vagas[0] = selecao
                let agora = relogio.agora
                if cenario.selecaoDoContratante {
                    // Por ordem de chegada, como `candidatos_da_vaga` os devolve. Os valores saem para
                    // variáveis locais: o `init` do ator não pode deixar o `self` entrar no fechamento.
                    let exemplos = cenario == .selecaoUltimoCandidato ? Array(candidatosDeExemplo.prefix(1)) : candidatosDeExemplo
                    let estado: EstadoCandidatura = cenario == .selecaoEncerradaSemEscolha ? .expirada : .pendente
                    let comFoto = cenario == .denunciaDeFoto
                    candidaturas = exemplos.enumerated().map { indice, candidato in
                        let profissional = comFoto && candidato.profissional.id == Self.candidatoComFotoID
                            ? Self.comFoto(candidato.profissional) : candidato.profissional
                        return CandidaturaGuardada(
                            id: candidato.candidaturaID, vagaID: selecao.id, profissional: profissional, daConta: false,
                            estado: estado, criadaEm: agora.addingTimeInterval(TimeInterval(indice - exemplos.count) * 60 * 60)
                        )
                    }
                }
                if cenario == .selecaoEncerradaSemEscolha {
                    posicoesFechadas[selecao.id] = [UUID(uuidString: "83000000-0000-0000-0000-000000000001")!]
                    self.vagas[0] = Self.copia(selecao, posicoesAbertas: 0, estado: .encerrada)
                }
                if let estado = cenario.candidaturaDaConta {
                    let pendente = try FixturesDoContrato.carregar("candidatura-selecao", como: ContratoAPI.CandidaturaDTO.self).dominio()
                    candidaturas = [CandidaturaGuardada(
                        id: pendente.candidaturaID, vagaID: selecao.id, profissional: perfilPublicoDeExemplo, daConta: true,
                        estado: estado, criadaEm: agora.addingTimeInterval(-60 * 60)
                    )]
                    switch estado {
                    case .aceita:
                        // O que `escolher_candidato` deixa para quem foi escolhido: o turno, sem contato
                        // (0.2.122), e a vaga cheia.
                        let turnoID = UUID(uuidString: "84000000-0000-0000-0000-000000000001")!
                        turnos = [Turno(
                            id: turnoID, posicaoID: UUID(uuidString: "84000000-0000-0000-0000-000000000002")!, vaga: selecao.resumo,
                            contraparte: selecao.estabelecimento,
                            verificacao: .pendente, valorAcordado: selecao.valor, podeAvaliar: false
                        )]
                        self.vagas[0] = cenario == .escolhidaComVagaAberta
                            ? Self.copia(vaga, posicoes: 2, posicoesAbertas: 1, modo: .selecao)
                            : Self.copia(selecao, posicoesAbertas: 0, estado: .preenchida)
                        if cenario == .candidaturaComTurnoCancelado {
                            candidaturas[0].turnoID = turnoID
                            let cancelamento = CancelamentoDoTurno(causa: .estabelecimento, falta: false, canceladaEm: relogio.agora)
                            turnosCancelados = turnos.map { t in
                                Turno(
                                    id: t.id, posicaoID: t.posicaoID, vaga: t.vaga, contraparte: t.contraparte,
                                    contatoVisivelAte: t.contatoVisivelAte, checkin: t.checkin, checkout: t.checkout,
                                    verificacao: t.verificacao, valorAcordado: t.valorAcordado, podeAvaliar: false,
                                    estado: .cancelada, avaliacaoInformada: true, cancelamento: cancelamento
                                )
                            }
                            turnos = []
                        }
                    case .recusada:
                        self.vagas[0] = Self.copia(selecao, posicoesAbertas: 0, estado: .preenchida)
                    case .expirada:
                        self.vagas[0] = Self.copia(selecao, posicoesAbertas: 0, estado: .encerrada)
                    case .pendente, .retirada:
                        break
                    }
                }
            }
            if (cenario == .turnoEncerrado || cenario == .avaliacaoSemRede || cenario == .turnoEncerradoVerificado || cenario == .turnoAvaliado || cenario.deTurnoCancelado || cenario == .profissionalServidorAntigo), let vaga = self.vagas.first {
                let turnoID = UUID(uuidString: "22000000-0000-0000-0000-000000000001")!
                let posicaoID = UUID(uuidString: "22000000-0000-0000-0000-000000000002")!
                let duracao: TimeInterval = 6 * 3600
                let fim = relogio.agora.addingTimeInterval(-2 * 3600)
                let inicio = fim.addingTimeInterval(-duracao)
                let periodo = try Periodo(inicio: inicio, fim: fim)
                let vagaPassadaID = (cenario == .profissionalServidorAntigo) ? UUID(uuidString: "20000000-0000-0000-0000-000000000001")! : vaga.id
                let resumo = VagaResumo(
                    id: vagaPassadaID,
                    funcao: vaga.funcao.nome,
                    local: vaga.local,
                    regiaoAdministrativa: vaga.regiaoAdministrativa,
                    periodo: periodo,
                    valor: vaga.valor
                )
                let checkinPresenca = Presenca(
                    instante: inicio,
                    tipo: .geolocalizado,
                    distanciaMetros: 45,
                    confirmadaEm: inicio
                )
                let checkoutPresenca = Presenca(
                    instante: fim,
                    tipo: .geolocalizado,
                    distanciaMetros: 50,
                    confirmadaEm: nil
                )
                let turnoEncerrado = Turno(
                    id: turnoID,
                    posicaoID: posicaoID,
                    vaga: resumo,
                    contraparte: vaga.estabelecimento,
                    aCaminhoEm: inicio.addingTimeInterval(-30 * 60),
                    checkin: checkinPresenca,
                    checkout: checkoutPresenca,
                    verificacao: .verificado,
                    valorAcordado: vaga.valor,
                    podeAvaliar: true
                )
                if cenario == .profissionalServidorAntigo {
                    turnos.append(turnoEncerrado)
                } else {
                    turnos = [turnoEncerrado]
                }
                checkins[turnoID] = ResultadoRegistro(
                    turnoID: turnoID,
                    tipo: .geolocalizado,
                    verificacao: .verificado,
                    registradoEm: inicio,
                    distanciaMetros: 45
                )
                checkouts[turnoID] = ResultadoRegistro(
                    turnoID: turnoID,
                    tipo: .geolocalizado,
                    verificacao: .verificado,
                    registradoEm: fim,
                    distanciaMetros: 50
                )
            }
            if cenario.deTurnoCancelado {
                let causa: CausaDoCancelamento = cenario == .turnoCanceladoComFalta ? .reaberturaPorAtraso : (cenario == .turnoCanceladoOutro ? .outro : .profissional)
                let cancelamento: CancelamentoDoTurno? = cenario == .turnoCanceladoSemDetalhes ? nil :
                    CancelamentoDoTurno(causa: causa, falta: cenario == .turnoCanceladoComFalta, canceladaEm: relogio.agora)
                // Check-in guardado no aparelho e recusado pelo cancelamento: o servidor não tem esse registro.
                let semRegistro = ProcessInfo.processInfo.arguments.contains("-FRILA_CHECKIN_CANCELADO_NA_FILA_UI_TEST")
                turnosCancelados = turnos.map { t in
                    // Contrato 0.2.131: o cancelado volta à regra de quem não confirmou.
                    let vista = enderecoEscondido ? VagaResumo(
                        id: t.vaga.id, funcao: t.vaga.funcao, local: "Endereço após a confirmação",
                        regiaoAdministrativa: t.vaga.regiaoAdministrativa, periodo: t.vaga.periodo, valor: t.vaga.valor,
                        origem: t.vaga.origem, vagaOrigemId: t.vaga.vagaOrigemId) : t.vaga
                    return Turno(id: t.id, posicaoID: t.posicaoID, vaga: vista, contraparte: t.contraparte,
                          contatoVisivelAte: t.contatoVisivelAte, checkin: semRegistro ? nil : t.checkin,
                          checkout: semRegistro ? nil : t.checkout,
                          verificacao: t.verificacao, valorAcordado: t.valorAcordado, podeAvaliar: false,
                          estado: .cancelada, avaliacaoInformada: true, cancelamento: cancelamento)
                }
                turnos = []
            }
            if cenario == .turnoAvaliado, let turno = turnos.first {
                avaliacoes[turno.id] = Avaliacao(turnoID: turno.id, resposta: false, criadaEm: relogio.agora)
            }
            if cenario.deTurnoConfirmado, let vaga = self.vagas.first {
                // O turno que a candidatura confirmou, sem contato (0.2.122). A vaga perde uma posição
                // aberta, como no backend; o cancelamento devolve uma nova (RN12).
                let turnoID = UUID(uuidString: "23000000-0000-0000-0000-000000000001")!
                let posicaoID = UUID(uuidString: "23000000-0000-0000-0000-000000000002")!
                turnos = [Turno(
                    id: turnoID, posicaoID: posicaoID, vaga: vaga.resumo, contraparte: vaga.estabelecimento,
                    verificacao: .pendente, valorAcordado: vaga.valor, podeAvaliar: false
                )]
                self.vagas[0] = Self.comPosicoesAbertas(max(0, vaga.posicoesAbertas - 1), em: vaga)
            }
            if cenario == .turnoNaoVerificado, let vaga = self.vagas.first {
                let turnoID = UUID(uuidString: "22000000-0000-0000-0000-000000000001")!
                let fim = relogio.agora.addingTimeInterval(-2 * 3600)
                let inicio = fim.addingTimeInterval(-6 * 3600)
                let resumo = VagaResumo(id: vaga.id, funcao: vaga.funcao.nome, local: vaga.local,
                                        regiaoAdministrativa: vaga.regiaoAdministrativa,
                                        periodo: try Periodo(inicio: inicio, fim: fim), valor: vaga.valor)
                // Check-in manual feito, que a casa não confirmou até o fim: a presença fica não verificada.
                let checkin = Presenca(instante: inicio.addingTimeInterval(-2 * 60), tipo: .manual, distanciaMetros: nil)
                turnos = [Turno(
                    id: turnoID, posicaoID: UUID(uuidString: "22000000-0000-0000-0000-000000000002")!, vaga: resumo,
                    contraparte: vaga.estabelecimento, checkin: checkin,
                    verificacao: .naoVerificado, valorAcordado: vaga.valor, podeAvaliar: false
                )]
                checkins[turnoID] = ResultadoRegistro(turnoID: turnoID, tipo: .manual, verificacao: .naoVerificado,
                                                      registradoEm: checkin.instante, distanciaMetros: nil)
            }
            if cenario == .checkinPorCodigo, let vaga = self.vagas.first {
                // Turno que começou há 10 minutos, sem check-in: o profissional faz o check-in e, pendente,
                // lê o código da casa (0.2.68).
                let turnoID = UUID(uuidString: "24000000-0000-0000-0000-000000000001")!
                let inicio = relogio.agora.addingTimeInterval(-10 * 60)
                let resumo = VagaResumo(id: vaga.id, funcao: vaga.funcao.nome, local: vaga.local,
                                        regiaoAdministrativa: vaga.regiaoAdministrativa,
                                        periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(6 * 3600)), valor: vaga.valor)
                turnos = [Turno(
                    id: turnoID, posicaoID: UUID(uuidString: "24000000-0000-0000-0000-000000000002")!, vaga: resumo,
                    contraparte: vaga.estabelecimento, verificacao: .pendente,
                    valorAcordado: vaga.valor, podeAvaliar: false
                )]
                codigosDeCheckin[turnoID] = CodigoEmitido(
                    codigo: Self.codigosDeExemplo[0],
                    expiraEm: relogio.agora.addingTimeInterval(Self.validadeDoCodigoDeCheckin)
                )
            }
            if cenario == .chamadaAceitaESaiu, let vaga = self.vagas.first {
                let agora = relogio.agora
                let direta = try Self.vagaDireta(de: vaga, id: UUID(uuidString: "c1000000-0000-0000-0000-000000000006")!,
                                                 inicio: agora.addingTimeInterval(30 * 3600), agora: agora)
                self.vagas.append(direta)
                let quemSaiu = PerfilPublico(
                    id: UUID(uuidString: "c3000000-0000-0000-0000-000000000006")!, tipo: perfilPublicoDeExemplo.tipo,
                    nome: "Conta encerrada", funcoes: [vaga.funcao.nome], reputacao: perfilPublicoDeExemplo.reputacao)
                let turno = Turno(
                    id: UUID(uuidString: "c4000000-0000-0000-0000-000000000006")!,
                    posicaoID: UUID(uuidString: "c5000000-0000-0000-0000-000000000006")!, vaga: direta.resumo,
                    contraparte: vaga.estabelecimento, verificacao: .pendente, valorAcordado: vaga.valor, podeAvaliar: false,
                    estado: .cancelada)
                turnosCancelados.append(turno)
                profissionaisEscolhidos[turno.id] = quemSaiu
                cancelamentosPorPosicao[turno.posicaoID] = CancelamentoDaPosicao(
                    causa: .outro, falta: false, motivo: nil, canceladaEm: agora.addingTimeInterval(-3600))
                let aceita = Chamada(
                    id: UUID(uuidString: "c2000000-0000-0000-0000-000000000006")!, vagaID: direta.id, profissionalID: quemSaiu.id,
                    estabelecimentoID: vaga.estabelecimento.id, estado: .aceita, expiraEm: agora.addingTimeInterval(8 * 3600),
                    respondidaEm: agora.addingTimeInterval(-2 * 3600), criadaEm: agora.addingTimeInterval(-3 * 3600))
                chamadasPorID[aceita.id] = aceita
            }
            if cenario == .chamadaRecebida || cenario == .chamadasRecebidas || cenario == .chamadasEnviadas, let vaga = self.vagas.first {
                let agora = relogio.agora
                let profissionalID = perfilPublicoDeExemplo.id
                let casaID = vaga.estabelecimento.id
                if cenario == .chamadaRecebida || cenario == .chamadasRecebidas {
                    let direta = try Self.vagaDireta(de: vaga, id: UUID(uuidString: "c1000000-0000-0000-0000-000000000001")!, inicio: agora.addingTimeInterval(26 * 3600), agora: agora)
                    self.vagas.append(direta)
                    chamadasPorID[Self.chamadaRecebidaID] = Chamada(
                        id: Self.chamadaRecebidaID, vagaID: direta.id, profissionalID: profissionalID, estabelecimentoID: casaID,
                        recado: "Precisamos de reforço no salão para um evento de sexta.",
                        expiraEm: agora.addingTimeInterval(11 * 3600), criadaEm: agora.addingTimeInterval(-15 * 60)
                    )
                    if cenario == .chamadasRecebidas {
                        let outras: [(sufixo: Int, estado: EstadoChamada, horas: TimeInterval)] = [
                            (4, .aceita, 2), (5, .recusada, 26), (6, .expirada, 50),
                        ]
                        for outra in outras {
                            let vagaDela = try Self.vagaDireta(de: vaga, id: UUID(uuidString: "c1000000-0000-0000-0000-00000000000\(outra.sufixo)")!,
                                                               inicio: agora.addingTimeInterval((outra.horas + 40) * 3600), agora: agora)
                            self.vagas.append(vagaDela)
                            let id = UUID(uuidString: "c2000000-0000-0000-0000-00000000000\(outra.sufixo)")!
                            chamadasPorID[id] = Chamada(
                                id: id, vagaID: vagaDela.id, profissionalID: profissionalID, estabelecimentoID: casaID, estado: outra.estado,
                                expiraEm: agora.addingTimeInterval((11 - outra.horas) * 3600),
                                respondidaEm: agora.addingTimeInterval(-(outra.horas - 1) * 3600),
                                criadaEm: agora.addingTimeInterval(-outra.horas * 3600)
                            )
                        }
                    }
                } else {
                    let aberta = try Self.vagaDireta(de: vaga, id: UUID(uuidString: "c1000000-0000-0000-0000-000000000002")!, inicio: agora.addingTimeInterval(30 * 3600), agora: agora)
                    let recusada = try Self.vagaDireta(de: vaga, id: UUID(uuidString: "c1000000-0000-0000-0000-000000000003")!, inicio: agora.addingTimeInterval(54 * 3600), agora: agora)
                    self.vagas.append(contentsOf: [aberta, recusada])
                    let chamadaAberta = Chamada(
                        id: UUID(uuidString: "c2000000-0000-0000-0000-000000000002")!, vagaID: aberta.id, profissionalID: profissionalID,
                        estabelecimentoID: casaID, expiraEm: agora.addingTimeInterval(10 * 3600), criadaEm: agora.addingTimeInterval(-30 * 60)
                    )
                    let chamadaRecusada = Chamada(
                        id: UUID(uuidString: "c2000000-0000-0000-0000-000000000003")!, vagaID: recusada.id, profissionalID: profissionalID,
                        estabelecimentoID: casaID, estado: .recusada, motivoRecusa: .agenda,
                        expiraEm: agora.addingTimeInterval(8 * 3600), respondidaEm: agora.addingTimeInterval(-20 * 60),
                        criadaEm: agora.addingTimeInterval(-2 * 3600)
                    )
                    chamadasPorID[chamadaAberta.id] = chamadaAberta
                    chamadasPorID[chamadaRecusada.id] = chamadaRecusada
                }
            }
            #if DEBUG
            // Só para os testes de tela: anota os pedidos e, com `-FRILA_OUTRA_VAGA`, copia a vaga de exemplo com o
            // turno e os candidatos dela numa segunda vaga, para um aviso abrir uma estando a outra na tela.
            let argumentos = ProcessInfo.processInfo.arguments
            func depois(_ nome: String) -> String? {
                argumentos.firstIndex(of: nome).flatMap { argumentos.indices.contains($0 + 1) ? argumentos[$0 + 1] : nil }
            }
            registroDePedidos = depois("-FRILA_REGISTRO_DE_PEDIDOS")
            pedidoRetido = depois("-FRILA_PEDIDO_RETIDO")
            pedidoRecusado = depois("-FRILA_PEDIDO_RECUSADO")
            if argumentos.contains("-FRILA_OUTRA_VAGA"), let primeira = self.vagas.first {
                let outra = try Self.outraVaga(a: primeira)
                self.vagas.append(outra)
                if let turno = turnos.first {
                    let turnoID = UUID(uuidString: "b0000000-0000-0000-0000-0000000000b2")!
                    // O horário é o do turno copiado, que nos cenários de turno encerrado não é o da vaga.
                    let resumo = VagaResumo(id: outra.id, funcao: outra.funcao.nome, local: outra.local,
                                            regiaoAdministrativa: turno.vaga.regiaoAdministrativa,
                                            periodo: turno.vaga.periodo, valor: turno.vaga.valor)
                    turnos.append(Turno(
                        id: turnoID, posicaoID: UUID(uuidString: "b0000000-0000-0000-0000-0000000000b3")!, vaga: resumo,
                        contraparte: turno.contraparte, contatoVisivelAte: turno.contatoVisivelAte, aCaminhoEm: turno.aCaminhoEm,
                        checkin: turno.checkin, checkout: turno.checkout, verificacao: turno.verificacao,
                        valorAcordado: turno.valorAcordado, podeAvaliar: turno.podeAvaliar, contato: turno.contato,
                        estado: turno.estado, avaliacao: turno.avaliacao, avaliacaoInformada: turno.avaliacaoInformada,
                        cancelamento: turno.cancelamento))
                    func doOutro(_ r: ResultadoRegistro) -> ResultadoRegistro {
                        ResultadoRegistro(turnoID: turnoID, tipo: r.tipo, verificacao: r.verificacao, registradoEm: r.registradoEm,
                                          distanciaMetros: r.distanciaMetros)
                    }
                    if let registro = checkins[turno.id] { checkins[turnoID] = doOutro(registro) }
                    if let registro = checkouts[turno.id] { checkouts[turnoID] = doOutro(registro) }
                }
                for (indice, c) in candidaturas.filter({ $0.vagaID == primeira.id }).enumerated() {
                    candidaturas.append(CandidaturaGuardada(
                        id: UUID(uuidString: "b0000000-0000-0000-0000-0000000000c\(indice)")!, vagaID: outra.id,
                        profissional: c.profissional, daConta: c.daConta, estado: c.estado, criadaEm: c.criadaEm))
                }
            }
            #endif
        } catch {
            preconditionFailure("Fixture do contrato ilegível: \(error)")
        }
        // Dentro do `init` os observadores não rodam: o estado inicial é anotado aqui.
        identidade.iniciar(conta: conta?.id, ativa: sessaoAtiva)
    }

    /// Anota o pedido antes de qualquer espera. Sem os argumentos de teste, não faz nada.
    private func anotar(_ pedido: String, _ id: UUID) async throws {
        #if DEBUG
        guard let registroDePedidos else { return }
        ProvaDeTela.anotar(pedido, id, em: registroDePedidos)
        // `-FRILA_PEDIDO_RETIDO nome`: a resposta espera o teste soltar, e `nome-respondido` diz que ela saiu.
        if pedidoRetido == pedido {
            try await ProvaDeTela.aguardarLiberacao()
            ProvaDeTela.anotar("\(pedido)-respondido", id, em: registroDePedidos)
        }
        if pedidoRecusado == pedido { throw ErroDaApi(codigo: .desconhecido) }
        #endif
    }

    #if DEBUG
    /// `-FRILA_OUTRO_APARELHO <arquivo>`: criado o arquivo, o turno confirmado de exemplo passa a ter a chegada, como se
    /// outro aparelho a tivesse registrado.
    private func receberChegadaDeOutroAparelho() {
        guard let arquivo = ProvaDeTela.argumento("-FRILA_OUTRO_APARELHO"), FileManager.default.fileExists(atPath: arquivo),
              let turno = turnos.first(where: { $0.id.uuidString == "23000000-0000-0000-0000-000000000001" }),
              checkins[turno.id] == nil else { return }
        checkins[turno.id] = ResultadoRegistro(
            turnoID: turno.id, tipo: .geolocalizado, verificacao: .verificado, registradoEm: relogio.agora, distanciaMetros: 20)
        atualizarTurnoAposPresenca(turnoID: turno.id)
    }
    #endif

    #if DEBUG
    /// A segunda vaga dos testes de tela: a mesma de exemplo, com outro id, outro nome e outro endereço, começando 5 min antes.
    private static func outraVaga(a vaga: Vaga) throws -> Vaga {
        let funcao = Funcao(id: vaga.funcao.id, nome: "Copeiro da outra vaga", categoria: vaga.funcao.categoria)
        let periodo = try Periodo(inicio: vaga.periodo.inicio.addingTimeInterval(-300), fim: vaga.periodo.fim.addingTimeInterval(-300))
        return Vaga(
            id: UUID(uuidString: "b0000000-0000-0000-0000-0000000000b1")!, estabelecimento: vaga.estabelecimento, funcao: funcao,
            periodo: periodo, local: "Rua da Outra Vaga, 2", regiaoAdministrativa: vaga.regiaoAdministrativa, ponto: vaga.ponto,
            distanciaKm: vaga.distanciaKm, valor: vaga.valor, posicoes: vaga.posicoes, posicoesAbertas: vaga.posicoesAbertas,
            inclusos: vaga.inclusos, responsavelLocal: vaga.responsavelLocal, traje: vaga.traje,
            participaRateio: vaga.participaRateio, observacoes: vaga.observacoes, modo: vaga.modo, estado: vaga.estado,
            oculta: vaga.oculta, publicadoEm: vaga.publicadoEm, origem: vaga.origem, vagaOrigemId: vaga.vagaOrigemId,
            enderecoLiberado: vaga.enderecoLiberado)
    }
    #endif

    #if DEBUG
    /// Só em Debug (#96): o Release não lê argumentos de lançamento.
    public static func pelosArgumentos(_ argumentos: [String] = ProcessInfo.processInfo.arguments, agora: Date = Date()) -> ApiClienteEmMemoria {
        let pedidoDaSaida = argumentos.firstIndex(of: "-FRILA_SAIDA_NA_FILA").flatMap { indice in
            argumentos.indices.contains(indice + 1) ? argumentos[indice + 1] : nil
        }
        let saidaNaFila = pedidoDaSaida.map { $0 != "aceita" }
        let entradaNaFila = argumentos.firstIndex(of: "-FRILA_ENTRADA_NA_FILA").flatMap { indice in
            argumentos.indices.contains(indice + 1) ? argumentos[indice + 1] != "aceita" : nil
        }
        var erroRepublicar: ErroDaApi?
        if let indiceErro = argumentos.firstIndex(of: "-FRILA_REPUBLICAR_RECUSA"), argumentos.indices.contains(indiceErro + 1) {
            erroRepublicar = ErroDaApi(
                codigo: .republicacaoIndisponivel,
                detalhes: argumentos[indiceErro + 1]
            )
        }
        let falhaTransitoria = argumentos.contains("-FRILA_REPUBLICAR_FALHA_TRANSITORIA")

        // `-FRILA_SEM_SESSAO`: começa sem sessão pelo mesmo caminho do app publicado (a avaliação da
        // sessão leva à entrada), sem o atalho de `-FRILA_ENTRADA`.
        let semSessaoArgumento = argumentos.contains("-FRILA_ABRIR_CATALOGO") || argumentos.contains("-FRILA_ENTRADA")
            || argumentos.contains("-FRILA_SEM_SESSAO")

        var vagasPersonalizadas: [Vaga]? = nil
        var relogio: any Relogio = RelogioDoSistema()
        if let indiceHorario = argumentos.firstIndex(of: "-FRILA_HORARIO_VAGA"), argumentos.indices.contains(indiceHorario + 1) {
            let tipo = argumentos[indiceHorario + 1]
            var cal = Calendar(identifier: .gregorian)
            cal.timeZone = TimeZone(identifier: "America/Sao_Paulo") ?? .current
            if let vagaBase = try? FixturesDoContrato.carregar("vaga", como: ContratoAPI.VagaDTO.self).dominio() {
                let inicio: Date?
                if tipo == "amanha-23h30" {
                    let amanha = cal.date(byAdding: .day, value: 1, to: agora) ?? agora
                    inicio = cal.date(bySettingHour: 23, minute: 30, second: 0, of: amanha)
                } else if tipo == "hoje-18h" {
                    inicio = cal.date(bySettingHour: 18, minute: 0, second: 0, of: agora)
                    // O dublê fica no meio-dia de hoje: depois das 18h, a vaga já teria começado e o detalhe não abriria.
                    relogio = RelogioFixo(agora: cal.date(bySettingHour: 12, minute: 0, second: 0, of: agora) ?? agora)
                } else {
                    inicio = nil
                }
                if let inicio, let periodo = try? Periodo(inicio: inicio, fim: inicio.addingTimeInterval(4 * 3600)) {
                    vagasPersonalizadas = [copia(vagaBase, periodo: periodo, publicadoEm: agora)]
                }
            }
        }

        guard let indice = argumentos.firstIndex(of: "-FRILA_SCENARIO"), argumentos.indices.contains(indice + 1),
              let cenario = Cenario(rawValue: argumentos[indice + 1]) else {
            return ApiClienteEmMemoria(
                relogio: relogio,
                vagas: vagasPersonalizadas,
                sessaoAtivaInicial: !semSessaoArgumento,
                erroSimuladoRepublicarPosicoesRestantes: erroRepublicar,
                simularFalhaTransitoriaRepublicar: falhaTransitoria,
                denunciaUrgente: argumentos.contains("-FRILA_DENUNCIA_URGENTE"),
                aceiteDoBloqueio: argumentos.contains("-FRILA_ACEITE_DO_BLOQUEIO"),
                cancelarConvite: argumentos.contains("-FRILA_CANCELAR_CONVITE"),
                cancelamentoSemResposta: argumentos.contains("-FRILA_CANCELAMENTO_SEM_RESPOSTA"),
                saidaNaFilaRecusada: saidaNaFila,
                respostaDaSaidaPerdida: pedidoDaSaida == "perdida",
                entradaNaFilaRecusada: entradaNaFila,
                enderecoEscondido: argumentos.contains("-FRILA_ENDERECO_ESCONDIDO")
            )
        }
        let cenariosSemSessao: Set<Cenario> = [.primeiroAcesso, .entrada, .menorDeIdade, .codigoErrado, .codigoExpirado]
        let sessaoAtiva = !semSessaoArgumento && !cenariosSemSessao.contains(cenario)
        if cenario == .semRede {
            DestinoGuardado.salvar(.profissional)
        } else if !sessaoAtiva {
            DestinoGuardado.limpar()
        }
        return ApiClienteEmMemoria(
            cenario: cenario,
            relogio: relogio,
            vagas: vagasPersonalizadas,
            sessaoAtivaInicial: sessaoAtiva,
            erroSimuladoRepublicarPosicoesRestantes: erroRepublicar,
            simularFalhaTransitoriaRepublicar: falhaTransitoria,
            // A chave do servidor desligada num cenário que já tem vaga direta (RN46).
            paraCompararLigado: argumentos.contains("-FRILA_PARA_COMPARAR"),
            chamadaDiretaDesligada: argumentos.contains("-FRILA_CHAMADA_DIRETA_DESLIGADA"),
            denunciaUrgente: argumentos.contains("-FRILA_DENUNCIA_URGENTE"),
            aceiteDoBloqueio: argumentos.contains("-FRILA_ACEITE_DO_BLOQUEIO"),
            cancelarConvite: argumentos.contains("-FRILA_CANCELAR_CONVITE"),
            cancelamentoSemResposta: argumentos.contains("-FRILA_CANCELAMENTO_SEM_RESPOSTA"),
            atrasoDaResposta: argumentos.contains("-FRILA_RESPOSTA_DE_CHAMADA_MUITO_LENTA") ? .seconds(15)
                : argumentos.contains("-FRILA_RESPOSTA_DE_CHAMADA_LENTA") ? .seconds(5) : nil,
            saidaNaFilaRecusada: saidaNaFila,
            respostaDaSaidaPerdida: pedidoDaSaida == "perdida",
            entradaNaFilaRecusada: entradaNaFila,
            enderecoEscondido: argumentos.contains("-FRILA_ENDERECO_ESCONDIDO")
        )
    }
    #endif

    // MARK: Entrada

    public func solicitarCodigo(email: String) async throws { try verificarRede() }

    public func solicitarCodigoDeRecuperacao(email: String) async throws {
        chamadasASolicitarRecuperacao += 1
        await Task.yield()
        try verificarRede()
        if cenario == .identidadeInexistenteNaRecuperacao || cenario == .primeiroAcesso {
            throw ErroDaApi(codigo: .naoEncontrado, codigoOriginal: "otp_disabled")
        }
    }

    public func verificarCodigo(email: String, codigo: String) async throws {
        chamadasAVerificarCodigo += 1
        await Task.yield()
        try verificarRede()
        if cenario == .codigoErrado || codigo == "000000" {
            throw ErroDaApi(codigo: .naoAutenticado, codigoOriginal: "otp_expired")
        }
        if cenario == .codigoExpirado || codigo == "999999" {
            throw ErroDaApi(codigo: .naoAutenticado, codigoOriginal: "otp_expired")
        }
        sessaoAtiva = true
    }

    public func entrarComSenha(email: String, senha: String) async throws -> ResultadoEntradaComSenha {
        chamadasAEntrarComSenha += 1
        await Task.yield()
        try verificarRede()
        if cenario == .senhaErrada || senha == "senha-incorreta" {
            throw ErroDaApi(codigo: .naoAutenticado, codigoOriginal: "credenciais_invalidas")
        }
        sessaoAtiva = true
        return .autenticado(precisaDefinirSenha: false)
    }

    public func confirmarDispositivoOTP(
        origem: OrigemConfirmacaoDispositivoOTP,
        codigo: String,
        lembrarDispositivo: Bool
    ) async throws -> ResultadoConfirmacaoDispositivoOTP {
        chamadasAVerificarCodigo += 1
        await Task.yield()
        try verificarRede()
        if cenario == .codigoErrado || codigo == "000000" {
            throw ErroDaApi(codigo: .codigoInvalido, codigoOriginal: "codigo_invalido")
        }
        if cenario == .codigoExpirado || codigo == "999999" {
            let codigoOriginal = switch origem {
            case .loginDispositivo: "desafio_expirado"
            case .cadastro, .recuperacao: "otp_expired"
            }
            throw ErroDaApi(codigo: .naoAutenticado, codigoOriginal: codigoOriginal)
        }
        sessaoAtiva = true
        let precisaSenha: Bool = switch origem {
        case .cadastro, .recuperacao: true
        case .loginDispositivo: false
        }
        return ResultadoConfirmacaoDispositivoOTP(
            precisaDefinirSenha: precisaSenha,
            dispositivoLembrado: lembrarDispositivo
        )
    }

    public func reenviarDispositivoOTP(desafioID: String) async throws -> ResultadoReenvioDispositivoOTP {
        await Task.yield()
        try verificarRede()
        return ResultadoReenvioDispositivoOTP(desafioID: desafioID, expiraEm: nil, reenviarEmSegundos: 60)
    }

    public func definirSenha(_ novaSenha: String, manterDispositivoAtual: Bool) async throws {
        await Task.yield()
        try verificarRede()
        guard sessaoAtiva else {
            throw ErroDaApi(codigo: .naoAutenticado, codigoOriginal: "session_missing")
        }
        if cenario == .reautenticacaoNecessaria {
            throw ErroDaApi(codigo: .naoAutenticado, codigoOriginal: "reautenticacao_necessaria")
        }
        if cenario == .senhaFraca || novaSenha.count < 8 {
            throw ErroDaApi(codigo: .campoInvalido, codigoOriginal: "senha_fraca", detalhes: "senha")
        }
        senhasDefinidas += 1
    }

    public func revogarDispositivos() async throws -> Int {
        await Task.yield()
        try verificarRede()
        guard sessaoAtiva else {
            throw ErroDaApi(codigo: .naoAutenticado, codigoOriginal: "nao_autenticado")
        }
        return 1
    }

    public func estadoAutenticacao() async throws -> EstadoAutenticacao {
        await Task.yield()
        try verificarRede()
        return EstadoAutenticacao(
            autenticado: sessaoAtiva,
            dispositivoVerificado: sessaoAtiva,
            precisaDefinirSenha: false,
            temConta: sessaoAtiva && cenario != .primeiroAcesso
        )
    }

    public func possuiSessao() async -> Bool { sessaoAtiva }

    public func entrarDemonstracao(email: String, codigo: String) async throws {
        try verificarRede()
        guard !codigo.isEmpty else { throw erro("nao_encontrado") }
        if cenario == .codigoErrado || codigo == "000000" {
            throw erro("nao_encontrado")
        }
        if cenario == .codigoExpirado || codigo == "999999" {
            throw erro("nao_encontrado")
        }
        sessaoAtiva = true
    }

    // MARK: Conta e perfil

    public func minhaConta() async throws -> Conta {
        try verificarRede()
        guard let conta else { throw erro("nao_encontrado") }
        return conta.comTermosVersao(termosAceitos)
    }

    /// As versões dos Termos que o servidor tem publicadas (13/11/2026 e 16/11/2026, 0.2.91): `aceitar_termos` só vale
    /// para elas.
    private static let versoesDosTermosPublicadas: Set<String> = ["2026-11-13", "2026-11-16"]

    /// 0.2.90. Registra o aceite com o instante do relógio do dublê. Sem conta: `nao_encontrado`, como `minha_conta`.
    /// Versão vazia: `campo_obrigatorio`; fora do formato `AAAA-MM-DD`, não publicada ou anterior à já aceita:
    /// `campo_invalido` (o aceite não volta atrás); a mesma versão devolve o aceite que existe.
    public func aceitarTermos(versao: String) async throws -> AceiteDeTermos {
        aceitesDeTermosRecebidos.append(versao)
        try verificarRede()
        guard conta != nil else { throw erro("nao_encontrado") }
        let limpa = versao.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !limpa.isEmpty else { throw erro("campo_obrigatorio", detalhes: "termos_versao") }
        guard limpa.range(of: #"^[0-9]{4}-[0-9]{2}-[0-9]{2}$"#, options: .regularExpression) != nil,
              Self.versoesDosTermosPublicadas.contains(limpa) else { throw erro("campo_invalido", detalhes: "termos_versao") }
        if let atual = termosAceitos, limpa < atual { throw erro("campo_invalido", detalhes: "termos_versao") }
        if termosAceitos != limpa || instanteDoAceiteDeTermos == nil { instanteDoAceiteDeTermos = relogio.agora }
        termosAceitos = limpa
        return AceiteDeTermos(termosVersao: limpa, aceitoEm: instanteDoAceiteDeTermos ?? relogio.agora)
    }

    private var instanteDoAceiteDeTermos: Date?

    /// Demonstração: grava na conta em memória. O argumento de lançamento desliga a capacidade, para os
    /// testes de cópia que não querem a parada Editar.
    public nonisolated var suportaEdicaoDeContato: Bool {
        !ProcessInfo.processInfo.arguments.contains("-FRILA_SEM_EDICAO_DE_CONTATO")
    }

    public func atualizarContato(_ alteracao: AlteracaoDeContato) async throws -> Conta {
        try verificarRede()
        guard let atual = conta else { throw erro("nao_encontrado") }
        let nova = Conta(
            id: atual.id, perfil: atual.perfil, nome: atual.nome,
            telefone: atual.telefone, email: alteracao.email ?? atual.email,
            nascimento: atual.nascimento, estado: atual.estado
        )
        conta = nova
        return nova.comTermosVersao(termosAceitos)
    }

    public func criarConta(_ cadastro: CadastroConta) async throws -> Conta {
        chamadasACriarConta += 1
        await Task.yield()
        try verificarRede()
        guard conta == nil && cenario != .contaExistente else { throw erro("conta_existente") }
        if cenario == .menorDeIdade {
            throw erro("menor_de_idade")
        }
        if let hoje = DataCivil.deSaoPaulo(relogio.agora),
           let aniversario18 = try? DataCivil(ano: cadastro.nascimento.ano + 18, mes: cadastro.nascimento.mes, dia: cadastro.nascimento.dia),
           aniversario18 > hoje {
            throw erro("menor_de_idade")
        }
        let nova = Conta(
            id: UUID(), perfil: cadastro.perfil, nome: cadastro.nome,
            email: "voce@frila.app", nascimento: cadastro.nascimento, estado: .ativa
        )
        conta = nova
        termosAceitos = cadastro.versaoTermos
        return nova.comTermosVersao(termosAceitos)
    }

    public func criarPerfilProfissional(_ dados: DadosPerfilProfissional) async throws -> PerfilProfissional {
        tentativasCriacaoPerfil += 1
        if cenario == .erroCriacaoPerfilProfissional, tentativasCriacaoPerfil == 1 {
            throw ErroDaApi(codigo: .semRede)
        }
        try verificarFalhaGeral()
        let conta = try await minhaConta()
        guard conta.perfil == .profissional else { throw erro("perfil_incompativel") }
        guard perfilProfissional?.usuarioID != conta.id else { throw erro("perfil_ja_existe") }
        let perfil = PerfilProfissional(
            id: UUID(), usuarioID: conta.id, funcoes: try doCatalogo(dados.funcoes), pontoBase: dados.pontoBase,
            disponibilidades: dados.disponibilidades,
            reputacao: Reputacao(positivas: 0, total: 0, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)
        )
        perfilProfissional = perfil
        return perfil
    }

    public func meuPerfilProfissional() async throws -> PerfilProfissional {
        try verificarRede()
        if cenario == .perfilProfissionalComErroDeRede {
            throw ErroDaApi(codigo: .semRede)
        }
        guard let perfilProfissional else { throw erro("nao_encontrado") }
        return perfilProfissional
    }

    public func especialidades(funcaoID: UUID) async throws -> [Especialidade] {
        try verificarFalhaGeral()
        return try FixturesDoContrato.carregar("especialidades-servicos", como: [ContratoAPI.EspecialidadeDTO].self)
            .map { $0.dominio() }.filter { $0.funcaoID == funcaoID && $0.ativo == true }
    }

    public func meusServicos() async throws -> [ServicoNoPerfil] {
        let perfil = try await meuPerfilProfissional()
        if let servicosDoPerfil { return servicosDoPerfil.filter { item in perfil.funcoes.contains { $0.id == item.id } } }
        if cenario == .servicosVazios { return [] }
        return perfil.funcoes.prefix(1).map {
            ServicoNoPerfil(funcao: $0, servico: ServicoOferecido(funcaoID: $0.id, unidade: .diaria, valorCentavos: 18000, horasIncluidas: 8))
        }
    }

    /// Como no servidor (0.2.164), a versão é um texto opaco que só muda quando o conjunto muda.
    private static func versao(de servicos: [ServicoNoPerfil]) -> String {
        String(describing: servicos.map(\.servico).sorted { $0.funcaoID.uuidString < $1.funcaoID.uuidString })
    }

    private var versaoDasRegioes: String { "\(atendeTodoDFCadastrado) \(regioesAtendidasCadastradas.sorted())" }

    public func servicosComVersao() async throws -> ServicosComVersao {
        let servicos = try await meusServicos()
        return ServicosComVersao(servicos: servicos, versao: Self.versao(de: servicos))
    }

    public func definirServicos(_ servicos: [ServicoOferecido], versaoVista: String?) async throws -> ServicosComVersao {
        // Só uma vez: depois de mudados, `servicosDoPerfil` já existe.
        if cenario == .servicosMudadosFora, servicosDoPerfil == nil {
            servicosDoPerfil = try await meusServicos().map {
                ServicoNoPerfil(funcao: $0.funcao, servico: ServicoOferecido(
                    funcaoID: $0.servico.funcaoID, unidade: .hora, valorCentavos: 3500, valorMaxCentavos: 4500, minimoHoras: 4))
            }
        }
        let atuais = try await meusServicos()
        // O conflito vem antes das outras recusas, como com uma função tirada depois da versão vista.
        if let versaoVista, versaoVista != Self.versao(de: atuais), Set(atuais.map(\.servico)) != Set(servicos) {
            throw ErroDaApi(codigo: .perfilMudou, detalhes: "servicos")
        }
        let gravados = try await definirServicos(servicos)
        return ServicosComVersao(servicos: gravados, versao: versaoVista == nil ? nil : Self.versao(de: gravados))
    }

    public func definirServicos(_ servicos: [ServicoOferecido]) async throws -> [ServicoNoPerfil] {
        try verificarFalhaGeral()
        if cenario == .servicosSemRede { throw erro("sem_rede") }
        if cenario == .servicosInclusosRecusados, servicos.contains(where: { $0.itensInclusos != nil }) { throw erro("campo_invalido", detalhes: "inclui") }
        let conta = try await minhaConta()
        guard conta.perfil == .profissional else { throw erro("perfil_incompativel") }
        guard conta.estado == .ativa else { throw erro("sem_permissao", detalhes: "conta_suspensa") }
        let perfil = try await meuPerfilProfissional()
        guard servicos.count <= 10, Set(servicos.map(\.funcaoID)).count == servicos.count else { throw erro("campo_invalido", detalhes: "servicos") }
        var novos: [ServicoNoPerfil] = []
        for servico in servicos {
            guard let funcao = perfil.funcoes.first(where: { $0.id == servico.funcaoID }) else { throw erro("funcao_nao_marcada", detalhes: servico.funcaoID.uuidString) }
            try servico.validar()
            let ativas = try await especialidades(funcaoID: funcao.id)
            let ids = servico.especialidadeIDs ?? []
            guard ids.allSatisfy({ id in ativas.contains { $0.id == id } }) else { throw erro("campo_invalido", detalhes: "especialidade_ids") }
            novos.append(ServicoNoPerfil(funcao: funcao, servico: servico, especialidades: ativas.filter { ids.contains($0.id) }))
        }
        servicosDoPerfil = novos
        return novos
    }

    public func atualizarPerfilProfissional(_ alteracao: AlteracaoPerfilProfissional) async throws -> PerfilProfissional {
        try verificarFalhaGeral()
        let atual = try await meuPerfilProfissional()
        let perfil = PerfilProfissional(
            id: atual.id, usuarioID: atual.usuarioID,
            funcoes: try alteracao.funcoes.map(doCatalogo) ?? atual.funcoes,
            pontoBase: alteracao.pontoBase ?? atual.pontoBase,
            disponibilidades: alteracao.disponibilidades ?? atual.disponibilidades,
            reputacao: atual.reputacao
        )
        perfilProfissional = perfil
        return perfil
    }

    public func meuPerfilDetalhado() async throws -> PerfilProfissionalDetalhado {
        try verificarRede()
        if cenario == .perfilProfissionalComErroDeRede {
            throw ErroDaApi(codigo: .semRede)
        }
        guard let perfil = perfilProfissional else { throw erro("nao_encontrado") }
        let regioesObjetos = regioesAdministrativasCadastradas.filter { regioesAtendidasCadastradas.contains($0.id) }
        let versaoDosServicos = Self.versao(de: try await meusServicos())
        return PerfilProfissionalDetalhado(
            perfil: perfil,
            apresentacao: apresentacaoProfissional?.apresentacao,
            ondeTrabalhei: apresentacaoProfissional?.ondeTrabalhei,
            experienciaFaixa: apresentacaoProfissional?.experienciaFaixa,
            cursos: apresentacaoProfissional?.cursos ?? [],
            idiomas: apresentacaoProfissional?.idiomas ?? [],
            regioes: regioesObjetos,
            atendeTodoDF: atendeTodoDFCadastrado,
            preferenciaChamadas: preferenciasDeChamadaArmazenadas,
            versaoDosServicos: versaoDosServicos,
            versaoDasRegioes: versaoDasRegioes
        )
    }

    public func atualizarApresentacaoProfissional(_ apresentacao: ApresentacaoDoProfissional) async throws -> PerfilProfissionalDetalhado {
        try verificarFalhaGeral()
        if let erro = cenarioApresentacaoErro {
            throw ErroDaApi(codigo: erro, detalhes: detalhesErroApresentacao)
        }
        if let sobre = apresentacao.apresentacao, contemContatoOuPix(sobre) {
            throw ErroDaApi(codigo: .campoInvalido, detalhes: "apresentacao")
        }
        if let onde = apresentacao.ondeTrabalhei, contemContatoOuPix(onde) {
            throw ErroDaApi(codigo: .campoInvalido, detalhes: "onde_trabalhei")
        }
        if let cursos = apresentacao.cursos, cursos.contains(where: { contemContatoOuPix($0) }) {
            throw ErroDaApi(codigo: .campoInvalido, detalhes: "cursos")
        }
        var nova = apresentacao
        let atual = apresentacaoProfissional
        if apresentacao.manter.contains(.apresentacao) { nova.apresentacao = atual?.apresentacao }
        if apresentacao.manter.contains(.ondeTrabalhei) { nova.ondeTrabalhei = atual?.ondeTrabalhei }
        if apresentacao.manter.contains(.experienciaFaixa) { nova.experienciaFaixa = atual?.experienciaFaixa }
        if apresentacao.manter.contains(.cursos) { nova.cursos = atual?.cursos }
        if apresentacao.manter.contains(.idiomas) { nova.idiomas = atual?.idiomas }
        nova.manter = []
        self.apresentacaoProfissional = nova
        return try await meuPerfilDetalhado()
    }

    public func definirRegioesAtendidas(_ regioes: RegioesAtendidas) async throws -> PerfilProfissionalDetalhado {
        try verificarFalhaGeral()
        if let erro = cenarioApresentacaoErro {
            throw ErroDaApi(codigo: erro, detalhes: detalhesErroApresentacao)
        }
        let querem = regioes.atendeTodoDF ? [] : regioes.regioes
        if let vista = regioes.versaoVista, vista != versaoDasRegioes,
           regioes.atendeTodoDF != atendeTodoDFCadastrado || Set(querem) != Set(regioesAtendidasCadastradas) {
            throw ErroDaApi(codigo: .perfilMudou, detalhes: "regioes")
        }
        self.atendeTodoDFCadastrado = regioes.atendeTodoDF
        self.regioesAtendidasCadastradas = querem
        return try await meuPerfilDetalhado()
    }

    public func definirApresentacaoDetalhada(
        apresentacao: ApresentacaoDoProfissional,
        regioes: [Int] = [],
        atendeTodoDF: Bool = false
    ) {
        self.apresentacaoProfissional = apresentacao
        self.regioesAtendidasCadastradas = regioes
        self.atendeTodoDFCadastrado = atendeTodoDF
    }

    public func simularErroApresentacao(_ codigo: CodigoErroAPI?, detalhes: String? = nil) {
        self.cenarioApresentacaoErro = codigo
        self.detalhesErroApresentacao = detalhes
    }

    private func contemContatoOuPix(_ texto: String) -> Bool {
        let minusculo = texto.lowercased()
        if minusculo.contains("pix") || minusculo.contains("@") || minusculo.contains("http://") || minusculo.contains("https://") || minusculo.contains(".com") {
            return true
        }
        let digitos = texto.filter { $0.isNumber }
        if digitos.count >= 8 {
            return true
        }
        return false
    }

    // MARK: Por que recebo vagas (RF27)

    /// Segue `criterios_de_notificacao` do backend (`20260929190000_contestar_despacho.sql`): sem
    /// conta é `401`; conta de contratante, `422 perfil_incompativel`; sem perfil profissional,
    /// `404`. A leitura não exige conta ativa, e a suspensa também lê. Funções, grade e equipes saem
    /// na ordem do backend: nome, dia e hora, nome. A distância e o teto são os parâmetros de hoje.
    /// Desde a 0.2.62 (`20261108010000_criterios_notificacao_contestacao.sql`), traz o protocolo da
    /// revisão já pedida por esta conta, ou `nil`.
    public func criteriosDeNotificacao() async throws -> CriteriosDeNotificacao {
        try verificarRede()
        guard let conta else { throw erro("nao_autenticado") }
        guard conta.perfil == .profissional else { throw erro("perfil_incompativel") }
        guard let perfil = perfilProfissional else { throw erro("nao_encontrado") }
        let equipes = estabelecimentos
            .filter { equipesDeConfianca[$0.id]?.contains(perfil.id) == true }
            .map { EquipeDeConfiancaDoProfissional(estabelecimentoID: $0.id, nome: $0.nome) }
            .sorted { $0.nome < $1.nome }
        return CriteriosDeNotificacao(
            funcoes: perfil.funcoes.sorted { $0.nome < $1.nome },
            disponibilidades: perfil.disponibilidades.sorted { ($0.diaDaSemana, $0.inicio) < ($1.diaDaSemana, $1.inicio) },
            distanciaMaximaKm: 15,
            equipesDeConfianca: equipes,
            notificacoesNoMaximoACadaMin: 30,
            contestacao: revisoesDeDespacho[conta.id]
        )
    }

    /// Segue `pedir_revisao_despacho` do backend (`20260929190000_contestar_despacho.sql`), na ordem
    /// dele: sem conta é `401`; contratante, `422 perfil_incompativel`; conta suspensa, `403
    /// sem_permissao/conta_suspensa`; relato em branco, `422 campo_obrigatorio`; com menos de 10
    /// caracteres, `422 campo_invalido`. A 0.2.37 recusa uma segunda revisão pelo mesmo autor.
    public func pedirRevisaoDespacho(relato: String) async throws -> Protocolo {
        try verificarRede()
        guard let conta else { throw erro("nao_autenticado") }
        guard conta.perfil == .profissional else { throw erro("perfil_incompativel") }
        guard conta.estado != .suspensa else { throw erro("sem_permissao", detalhes: "conta_suspensa") }
        try validarRelato(relato)
        guard revisoesDeDespacho[conta.id] == nil, cenario != .despachoContestacaoJaAberta else {
            throw erro("contestacao_ja_aberta")
        }
        let protocolo = try novoProtocolo(.revisaoDespacho)
        revisoesDeDespacho[conta.id] = protocolo
        relatosDeRevisaoDespacho.append(relato.trimmingCharacters(in: .whitespacesAndNewlines))
        return protocolo
    }

    // MARK: Estabelecimento

    public func cadastrarEstabelecimento(_ cadastro: CadastroEstabelecimento) async throws -> Estabelecimento {
        try verificarFalhaGeral()
        if let conta, conta.perfil == .profissional { throw erro("perfil_incompativel") }
        // Obrigatória desde o contrato 0.2.20; em branco é ausência, como no backend.
        let regiao = cadastro.regiaoAdministrativa.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !regiao.isEmpty else { throw erro("campo_obrigatorio", detalhes: "regiao_administrativa") }
        guard !estabelecimentos.contains(where: { $0.documento == cadastro.documento }) else { throw erro("documento_ja_cadastrado") }
        let novo = Estabelecimento(
            id: UUID(), nome: cadastro.nome, documento: cadastro.documento, tipo: cadastro.tipo,
            endereco: cadastro.endereco, regiaoAdministrativa: regiao, ponto: cadastro.ponto, papel: .administrador
        )
        estabelecimentos.append(novo)
        return novo
    }

    public func meusEstabelecimentos() async throws -> [EstabelecimentoDaConta] {
        try verificarFalhaGeral()
        return estabelecimentos.map { EstabelecimentoDaConta(id: $0.id, nome: $0.nome, papel: $0.papel, tipo: $0.tipo, reputacao: perfilDo($0).reputacao) }
    }

    public func meuEstabelecimento(id: UUID) async throws -> Estabelecimento {
        try verificarFalhaGeral()
        if cenario == .erroAoLerMeuEstabelecimento {
            throw ErroDaApi(codigo: .desconhecido, codigoOriginal: "PGRST202")
        }
        // O contrato 0.2.29 manda 403 sem_permissao para conta de profissional.
        guard conta?.perfil == .contratante else { throw erro("sem_permissao") }
        // Como no backend: o id que não existe responde igual ao da casa de outra conta.
        guard let estabelecimento = estabelecimentos.first(where: { $0.id == id }) else { throw erro("sem_permissao") }
        // Como no contrato 0.2.29: MeuEstabelecimento não devolve documento.
        return Estabelecimento(
            id: estabelecimento.id,
            nome: estabelecimento.nome,
            documento: "",
            tipo: estabelecimento.tipo,
            endereco: estabelecimento.endereco,
            regiaoAdministrativa: estabelecimento.regiaoAdministrativa,
            ponto: estabelecimento.ponto,
            papel: estabelecimento.papel
        )
    }

    // MARK: Equipe da casa (RF21, US24)

    /// Só o administrador da casa: o operador, quem não é membro e a casa que não existe recebem o mesmo `403 sem_permissao`.
    private func exigirAdministradorDaEquipe(de estabelecimentoID: UUID) throws {
        guard conta?.perfil == .contratante,
              estabelecimentos.first(where: { $0.id == estabelecimentoID })?.papel == .administrador else { throw erro("sem_permissao") }
    }

    public func membrosDaCasa(estabelecimentoID: UUID) async throws -> [MembroDaCasa] {
        chamadasAMembrosDaCasa += 1
        try verificarFalhaGeral()
        try exigirAdministradorDaEquipe(de: estabelecimentoID)
        let membros = membrosPorCasa[estabelecimentoID] ?? []
        // Como o servidor: os administradores primeiro e, em cada papel, do mais antigo ao mais novo.
        return membros
            .sorted { ($0.papel == .administrador ? 0 : 1, $0.desde) < ($1.papel == .administrador ? 0 : 1, $1.desde) }
            .map { MembroDaCasa(id: $0.id, nome: $0.nome, papel: $0.papel, desde: $0.desde, eVoce: $0.eVoce) }
    }

    public func convidarMembro(estabelecimentoID: UUID, email: String, papel: PapelMembro) async throws -> ConviteDeMembro {
        try verificarFalhaGeral()
        try exigirAdministradorDaEquipe(de: estabelecimentoID)
        let limpo = email.trimmingCharacters(in: .whitespacesAndNewlines)
        let partes = limpo.split(separator: "@", omittingEmptySubsequences: false)
        guard partes.count == 2, !partes[0].isEmpty, partes[1].contains("."), !limpo.contains(" ") else {
            throw erro("campo_invalido", detalhes: "email")
        }
        convitesGerados.append((estabelecimentoID, limpo, papel))
        // O token é de 64 hexadecimais: dois UUIDs sem hífen.
        let token = (UUID().uuidString + UUID().uuidString).replacingOccurrences(of: "-", with: "").lowercased()
        let expiraEm = relogio.agora.addingTimeInterval(7 * 24 * 60 * 60)
        let guardado = ConviteGuardado(email: limpo, criadoEm: relogio.agora, estabelecimentoID: estabelecimentoID, papel: papel, expiraEm: expiraEm)
        convitesPorToken[token] = guardado
        return ConviteDeMembro(id: guardado.id, token: token, expiraEm: expiraEm)
    }

    public func aceitarConviteDeMembro(token: String) async throws -> MembroAdicionado {
        tokensRecebidosNoAceite.append(token)
        try verificarFalhaGeral()
        guard conta?.perfil == .contratante else { throw erro("perfil_incompativel") }
        guard let convite = convitesPorToken[token], !convite.usado, convite.expiraEm > relogio.agora,
              !estabelecimentos.contains(where: { $0.id == convite.estabelecimentoID }) else { throw erro("convite_invalido") }
        convitesPorToken[token]?.usado = true
        if let casa = casasDeConvite[convite.estabelecimentoID] {
            estabelecimentos.append(Estabelecimento(
                id: casa.id, nome: casa.nome, tipo: casa.tipo, endereco: casa.endereco,
                regiaoAdministrativa: casa.regiaoAdministrativa, ponto: casa.ponto, papel: convite.papel
            ))
        }
        return MembroAdicionado(estabelecimentoID: convite.estabelecimentoID, papel: convite.papel)
    }

    public func convitesDaCasa(estabelecimentoID: UUID) async throws -> [ConvitePendente] {
        try verificarFalhaGeral()
        try exigirAdministradorDaEquipe(de: estabelecimentoID)
        if falharProximaLeituraDeConvites {
            falharProximaLeituraDeConvites = false
            throw ErroDaApi(codigo: .semRede)
        }
        return convitesPorToken.values
            // Os semeados sem e-mail são só o código de "Tenho um convite": não são pendentes desta casa.
            .filter { $0.estabelecimentoID == estabelecimentoID && !$0.email.isEmpty && !$0.usado && $0.expiraEm > relogio.agora }
            .sorted { $0.criadoEm > $1.criadoEm }
            .map { ConvitePendente(id: $0.id, email: $0.email, papel: $0.papel, criadoEm: $0.criadoEm, expiraEm: $0.expiraEm) }
    }

    /// As recusas na ordem do contrato: perfil, convite que não existe, membro que não administra, aceito, vencido.
    public func cancelarConviteDeMembro(conviteID: UUID) async throws {
        try verificarFalhaGeral()
        guard conta?.perfil == .contratante else { throw erro("perfil_incompativel") }
        guard let (token, convite) = convitesPorToken.first(where: { $0.value.id == conviteID }),
              estabelecimentos.contains(where: { $0.id == convite.estabelecimentoID }) else { throw erro("nao_encontrado") }
        try exigirAdministradorDaEquipe(de: convite.estabelecimentoID)
        if convite.usado { throw erro("convite_ja_aceito") }
        if convite.expiraEm <= relogio.agora { throw erro("convite_expirado") }
        convitesPorToken[token] = nil
        if cancelamentoPerdeAResposta {
            cancelamentoPerdeAResposta = false
            falharProximaLeituraDeConvites = true
            throw ErroDaApi(codigo: .semRede)
        }
    }

    public func removerMembro(estabelecimentoID: UUID, membroID: UUID) async throws {
        try verificarFalhaGeral()
        try exigirAdministradorDaEquipe(de: estabelecimentoID)
        var membros = membrosPorCasa[estabelecimentoID] ?? []
        guard let indice = membros.firstIndex(where: { $0.id == membroID }) else { throw erro("nao_encontrado") }
        if membros[indice].papel == .administrador, membros.filter({ $0.papel == .administrador }).count == 1 {
            throw erro("ultimo_administrador")
        }
        membros.remove(at: indice)
        membrosPorCasa[estabelecimentoID] = membros
        membrosRemovidos.append(membroID)
    }

    public func transferirAdministracao(estabelecimentoID: UUID, novoAdministradorID: UUID) async throws {
        try verificarFalhaGeral()
        try exigirAdministradorDaEquipe(de: estabelecimentoID)
        guard let indice = membrosPorCasa[estabelecimentoID]?.firstIndex(where: { $0.id == novoAdministradorID }) else {
            throw erro("nao_encontrado")
        }
        membrosPorCasa[estabelecimentoID]?[indice].papel = .administrador
        administracoesTransferidas.append(novoAdministradorID)
    }

    public func painelEstabelecimento(id: UUID, periodo: Periodo) async throws -> Painel {
        try await anotar("painelEstabelecimento", id)
        try verificarFalhaGeral()
        guard estabelecimentos.contains(where: { $0.id == id }) else { throw erro("sem_permissao") }
        let agora = relogio.agora
        let daCasa = vagas.filter { $0.estabelecimento.id == id && $0.periodo.sobrepoe(periodo) }
        return Painel(
            estabelecimentoID: id,
            vagas: daCasa.map { vaga in
                // `em_atraso` do backend: confirmada, sem check-in, dos 15 minutos do início até o fim (D06).
                let atrasada = agora >= vaga.periodo.inicio.addingTimeInterval(Self.toleranciaDeAtraso) && agora < vaga.periodo.fim
                let confirmadas = turnos.filter { $0.vaga.id == vaga.id }.map { turno in
                    let registro = checkins[turno.id]
                    let checkinEm: Date?
                    let checkinTipo: TipoRegistro?
                    let checkinConfirmadoEm: Date?
                    if cenario == .servidorAntigo {
                        checkinEm = nil
                        checkinTipo = nil
                        checkinConfirmadoEm = nil
                    } else {
                        checkinEm = registro?.registradoEm ?? turno.checkin?.instante
                        checkinTipo = registro?.tipo ?? turno.checkin?.tipo
                        checkinConfirmadoEm = confirmacoesDeCheckin[turno.id] ?? turno.checkin?.confirmadaEm
                    }
                    return PosicaoNoPainel(
                        id: turno.posicaoID, estado: .confirmada, profissional: profissionalDo(turno), turnoID: turno.id,
                        verificacao: registro?.verificacao ?? turno.verificacao,
                        emAtraso: atrasada && registro == nil && turno.checkin == nil, aCaminhoEm: turno.aCaminhoEm,
                        checkinEm: checkinEm, checkinTipo: checkinTipo, checkinConfirmadoEm: checkinConfirmadoEm,
                        cancelamento: nil
                    )
                }
                let canceladas = turnosCancelados.filter { $0.vaga.id == vaga.id }.map { turno in
                    let registro = checkins[turno.id]
                    let checkinEm: Date?
                    let checkinTipo: TipoRegistro?
                    let checkinConfirmadoEm: Date?
                    let cancelamento: CancelamentoDaPosicao?
                    if cenario == .servidorAntigo {
                        checkinEm = nil
                        checkinTipo = nil
                        checkinConfirmadoEm = nil
                        cancelamento = nil
                    } else {
                        checkinEm = registro?.registradoEm ?? turno.checkin?.instante
                        checkinTipo = registro?.tipo ?? turno.checkin?.tipo
                        checkinConfirmadoEm = confirmacoesDeCheckin[turno.id] ?? turno.checkin?.confirmadaEm
                        cancelamento = cancelamentosPorPosicao[turno.posicaoID]
                    }
                    return PosicaoNoPainel(
                        id: turno.posicaoID, estado: .cancelada, profissional: profissionalDo(turno), turnoID: turno.id,
                        verificacao: turno.verificacao, emAtraso: false, aCaminhoEm: turno.aCaminhoEm,
                        checkinEm: checkinEm, checkinTipo: checkinTipo, checkinConfirmadoEm: checkinConfirmadoEm,
                        cancelamento: cancelamento
                    )
                }
                // A posição que o fechamento das 24 h cancelou aberta não tem profissional nem turno (RN24).
                let fechadas = (posicoesFechadas[vaga.id] ?? []).map { id in
                    PosicaoNoPainel(id: id, estado: .cancelada, profissional: nil, turnoID: nil, verificacao: nil, emAtraso: false)
                }
                let abertas = idsDasPosicoesAbertas(vaga).map { id in
                    PosicaoNoPainel(id: id, estado: .aberta, profissional: nil, turnoID: nil, verificacao: nil, emAtraso: false)
                }
                // `alerta_vaga_vazia` do backend: vaga publicada, com posição aberta, dentro da janela
                // crítica e antes do início. A janela do dublê é a padrão, de 3 horas.
                let vazia = vaga.estado == .publicada && vaga.posicoesAbertas > 0 && agora < vaga.periodo.inicio
                    && vaga.periodo.inicio.timeIntervalSince(agora) <= 3 * 60 * 60
                let analiseRepublicacao = calcularRepublicacaoDaSelecao(vaga: vaga)
                let republicavel = (analiseRepublicacao.motivo == nil && (analiseRepublicacao.restantes ?? 0) > 0) ? analiseRepublicacao.restantes : nil
                return VagaNoPainel(
                    vaga: vaga.resumo, modo: vaga.modo, estado: vaga.estado, oculta: vaga.oculta, alertaVagaVazia: vazia,
                    // Como `candidatos_pendentes` do backend: o candidato que a casa bloqueou não entra
                    // na conta (nem em `candidatos_da_vaga`, desde a 0.2.42).
                    candidatosPendentes: candidaturas.count {
                        $0.vagaID == vaga.id && $0.estado == .pendente && bloqueios[Alvo($0.profissional)] == nil
                    },
                    posicoes: confirmadas + canceladas + fechadas + abertas,
                    republicavelEmUrgencia: republicavel
                )
            },
            // Check-in manual que ninguém da casa confirmou ainda, do mais antigo para o mais novo.
            checkinsPendentes: turnos
                .filter { turno in daCasa.contains { $0.id == turno.vaga.id } }
                .compactMap { checkins[$0.id] }
                .filter { $0.tipo == .manual && $0.verificacao == .pendente }
                .sorted { $0.registradoEm < $1.registradoEm }
                .map(\.turnoID)
        )
    }

    // MARK: Equipe de confiança (RF18, UC11)

    /// Segue `equipe_de_confianca` do backend (`20260929210000_equipe_de_confianca.sql`): sem conta é
    /// `401`; quem não é membro da casa, `403 sem_permissao`. A leitura não exige conta ativa nem
    /// perfil de contratante: quem não é membro cai no 403. Do incluído mais recente para o mais antigo.
    public func equipeDeConfianca(estabelecimentoID: UUID) async throws -> [PerfilPublico] {
        try verificarRede()
        guard conta != nil else { throw erro("nao_autenticado") }
        guard estabelecimentos.contains(where: { $0.id == estabelecimentoID }) else { throw erro("sem_permissao") }
        return (equipesDeConfianca[estabelecimentoID] ?? []).compactMap(perfilDoProfissional)
    }

    /// Segue `incluir_na_equipe` do backend, na ordem dele: sem conta é `401`; conta de profissional,
    /// `422 perfil_incompativel`; conta suspensa, `403 sem_permissao/conta_suspensa`; quem não é
    /// administrador da casa, `403 sem_permissao`; profissional que não existe, `404`; sem turno com
    /// presença verificada na casa, `403 sem_permissao/sem_turno_cumprido`. Idempotente: incluir de
    /// novo devolve o mesmo par e não muda a ordem.
    public func incluirNaEquipe(_ membro: MembroDaEquipe) async throws -> MembroDaEquipe {
        try exigirAdministrador(de: membro.estabelecimentoID)
        guard perfilDoProfissional(membro.profissionalID) != nil else { throw erro("nao_encontrado") }
        // Backend #505 (B-022 / D-14): bloqueio em qualquer sentido resulta em 404 nao_encontrado
        guard bloqueios[Alvo(tipo: .profissional, id: membro.profissionalID)] == nil,
              bloqueios[Alvo(tipo: .estabelecimento, id: membro.estabelecimentoID)] == nil else {
            throw erro("nao_encontrado")
        }
        guard cumpriuTurnoVerificado(membro.profissionalID, em: membro.estabelecimentoID) else {
            throw erro("sem_permissao", detalhes: "sem_turno_cumprido")
        }
        var equipe = equipesDeConfianca[membro.estabelecimentoID] ?? []
        if !equipe.contains(membro.profissionalID) { equipe.insert(membro.profissionalID, at: 0) }
        equipesDeConfianca[membro.estabelecimentoID] = equipe
        return membro
    }

    /// Segue `remover_da_equipe` do backend: as mesmas conferências de conta, perfil, suspensão e
    /// administrador; depois apaga, sem penalidade nem aviso (RN16). Idempotente: remover quem não
    /// está na equipe devolve o par do mesmo jeito.
    public func removerDaEquipe(_ membro: MembroDaEquipe) async throws -> MembroDaEquipe {
        try exigirAdministrador(de: membro.estabelecimentoID)
        equipesDeConfianca[membro.estabelecimentoID]?.removeAll { $0 == membro.profissionalID }
        return membro
    }

    /// Segue `sair_da_equipe` do backend: conta suspensa, depois perfil, depois o vínculo.
    public func sairDaEquipe(estabelecimentoID: UUID) async throws {
        try verificarRede()
        guard let conta else { throw erro("nao_autenticado") }
        guard conta.estado != .suspensa else { throw erro("sem_permissao", detalhes: "conta_suspensa") }
        guard conta.perfil == .profissional, let perfil = perfilProfissional else { throw erro("sem_permissao") }
        guard equipesDeConfianca[estabelecimentoID]?.contains(perfil.id) == true else {
            throw erro("campo_invalido", detalhes: "estabelecimento_id")
        }
        equipesDeConfianca[estabelecimentoID]?.removeAll { $0 == perfil.id }
    }

    private func exigirAdministrador(de estabelecimentoID: UUID) throws {
        try verificarRede()
        guard let conta else { throw erro("nao_autenticado") }
        guard conta.perfil == .contratante else { throw erro("perfil_incompativel") }
        guard conta.estado != .suspensa else { throw erro("sem_permissao", detalhes: "conta_suspensa") }
        guard let casa = estabelecimentos.first(where: { $0.id == estabelecimentoID }), casa.papel == .administrador else {
            throw erro("sem_permissao")
        }
    }

    /// O profissional como a casa o vê: o de exemplo, um candidato ou alguém que ela escolheu.
    private func perfilDoProfissional(_ id: UUID) -> PerfilPublico? {
        if id == perfilPublicoDeExemplo.id { return perfilPublicoDeExemplo }
        if let candidato = candidaturas.first(where: { $0.profissional.id == id }) { return candidato.profissional }
        if let daBusca = profissionalNaBusca(id) { return perfilPublicoDaBusca(daBusca) }
        return profissionaisEscolhidos.values.first { $0.id == id }
    }

    /// Como a consulta do backend: um turno de uma vaga da casa, deste profissional, com presença
    /// verificada; a posição pode até ter sido cancelada depois.
    private func cumpriuTurnoVerificado(_ profissionalID: UUID, em estabelecimentoID: UUID) -> Bool {
        (turnos + turnosCancelados).contains { turno in
            guard profissionalDo(turno).id == profissionalID,
                  vagas.first(where: { $0.id == turno.vaga.id })?.estabelecimento.id == estabelecimentoID else { return false }
            return (checkins[turno.id]?.verificacao ?? turno.verificacao) == .verificado
        }
    }

    // MARK: Catálogo e vagas

    public func funcoes() async throws -> [Funcao] {
        try verificarFalhaGeral()
        return catalogo
    }

    /// A tabela da convenção para as funções que o catálogo de teste tem; a validade é a do contrato.
    public func valoresParaComparar() async throws -> [ValorParaComparar] {
        try verificarFalhaGeral()
        guard configuracao.recursos.valorSugerido,
              let fonte = URL(string: "https://sindhobar.com.br/wp-content/uploads/2026/06/CCT-2026-2028.pdf") else { return [] }
        let tabela = ["Garçom": (17800, 25200), "Bartender": (17800, 25200), "Chapeiro": (17800, 25200),
                      "Auxiliar de cozinha": (14600, 20200), "Copeiro": (14600, 20200), "Churrasqueiro": (22000, 30500),
                      "Maître": (26500, 37500)]
        return catalogo.compactMap { funcao in
            tabela[funcao.nome].flatMap { dentro, fora in
                ValorParaComparar(funcaoID: funcao.id,
                                  titulo: "Para comparar: \(funcao.nome.lowercased()) em serviço de bufê no DF",
                                  noEstabelecimentoCentavos: dentro, foraCentavos: fora, horasLimite: 7, fonte: fonte,
                                  validoAte: "2027-04-30")
            }
        }
    }

    public func resolverServico(termo: String) async throws -> [Funcao] {
        try verificarFalhaGeral()
        let limpo = termo.trimmingCharacters(in: .whitespacesAndNewlines)
        guard limpo.count >= 2 else {
            throw erro("campo_invalido", detalhes: "termo")
        }
        return ResolucaoDeFuncoes.resolver(termo: termo, em: catalogo)
    }

    public func regioesAdministrativas() async throws -> [RegiaoAdministrativa] {
        try verificarFalhaGeral()
        return regioesAdministrativasCadastradas
    }

    public func chamarProfissional(_ recebido: PedidoChamada) async throws -> Chamada {
        pedidosChamadaRecebidos.append(recebido)
        try exigirAdministrador(de: recebido.estabelecimentoID)
        guard cenario.deChamada else { throw erro("sem_permissao", detalhes: "recurso_desligado") }
        guard let perfil = perfilDoProfissional(recebido.profissionalID), bloqueios[Alvo(perfil)] == nil else {
            throw erro("nao_encontrado")
        }
        // 0.2.90: com a busca ligada e sem os Termos 1.1, a busca não conta como caminho. Sem turno cumprido nem equipe
        // de confiança com o profissional, é `termos_pendentes`, antes de qualquer conferência sobre ele.
        let vinculoDaCasa = equipesDeConfianca[recebido.estabelecimentoID]?.contains(perfil.id) == true
            || cumpriuTurnoVerificado(perfil.id, em: recebido.estabelecimentoID)
        if recursosEfetivos.buscaProfissionais, !vinculoDaCasa, !VersaoDosTermos.atendeABusca(termosAceitos) {
            throw erro("sem_permissao", detalhes: "termos_pendentes")
        }
        if let existente = chamadasPorChave[recebido.chave] { return existente }
        let recusaORecado = cenario == .buscaComRecadoRecusado || (cenario == .buscaComRecadoRecusadoNoSegundo && recebido.vagaID != nil)
        if recusaORecado, recebido.recado?.contains("99999") == true { throw erro("campo_invalido", detalhes: "recado") }
        // Pelo `vaga_id`, as regras abaixo valem com a função, o horário e a região da vaga direta.
        let (pedido, vagaExistente) = try pedidoComAVagaDireta(recebido)
        guard let t = pedido.trabalho else { throw erro("campo_invalido", detalhes: "vaga_id") }
        let pelaBusca = try entraPelaBusca(perfil.id, pedido: pedido)
        let comVinculo = equipesDeConfianca[t.estabelecimentoID]?.contains(perfil.id) == true
            || cumpriuTurnoVerificado(perfil.id, em: t.estabelecimentoID)
        guard comVinculo || pelaBusca else {
            throw erro("profissional_indisponivel", detalhes: "nao_aceita_chamadas")
        }
        try conferirRegrasDoProfissionalDaBusca(perfil.id, pedido: pedido)
        guard let funcao = catalogo.first(where: { $0.id == t.funcaoID }), perfil.funcoes.contains(funcao.nome) else {
            throw erro("funcao_incompativel")
        }
        guard t.periodo.inicio.timeIntervalSince(relogio.agora) >= 2 * 3600 else {
            throw erro("profissional_indisponivel", detalhes: "antecedencia_insuficiente")
        }
        guard (2 * 3600...16 * 3600).contains(t.periodo.fim.timeIntervalSince(t.periodo.inicio)),
              t.valor.centavos > 0, t.posicoes == 1, t.modo == .urgencia else { throw erro("campo_invalido") }
        guard !t.local.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              !t.regiaoAdministrativa.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              !t.responsavelLocal.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              (pedido.recado?.unicodeScalars.count ?? 0) <= 300 else { throw erro("campo_invalido") }
        let abertas = chamadasPorChave.values.filter { $0.estado == .aberta && $0.expiraEm > relogio.agora }
        guard !abertas.contains(where: { $0.profissionalID == perfil.id && $0.estabelecimentoID == t.estabelecimentoID }) else {
            throw erro("chamada_ja_aberta")
        }
        guard abertas.filter({ $0.profissionalID == perfil.id }).count + chamadasAbertasForaDoDuble(perfil.id) < 5 else {
            throw erro("profissional_indisponivel", detalhes: "agenda_cheia")
        }
        guard abertas.filter({ $0.estabelecimentoID == t.estabelecimentoID }).count < 10 else { throw erro("limite_de_chamadas") }
        // Este cenário representa uma casa CPF com duas chamadas anteriores na janela de sete dias.
        if cenario == .chamadaRecorrente, !pedido.confirmoRecorrencia { throw erro("recorrencia_nao_confirmada") }
        let casa = estabelecimentos.first { $0.id == t.estabelecimentoID }!
        let vaga = vagaExistente ?? Vaga(id: UUID(), estabelecimento: perfilDo(casa), funcao: funcao, periodo: t.periodo,
                        local: t.local, regiaoAdministrativa: t.regiaoAdministrativa, ponto: t.ponto,
                        valor: t.valor, posicoes: 1, posicoesAbertas: 1, inclusos: t.inclusos,
                        responsavelLocal: t.responsavelLocal, modo: .urgencia, estado: .publicada,
                        publicadoEm: relogio.agora, origem: .chamadaDireta)
        var calendario = Calendar(identifier: .gregorian)
        calendario.timeZone = TimeZone(identifier: "America/Sao_Paulo")!
        let hora = calendario.component(.hour, from: relogio.agora)
        let inicioAntesDasDez = calendario.component(.hour, from: t.periodo.inicio) < 10
        let envio: Date
        if (hora >= 22 || hora < 7), !inicioAntesDasDez {
            envio = calendario.nextDate(after: relogio.agora, matching: DateComponents(hour: 7), matchingPolicy: .nextTime) ?? relogio.agora
        } else { envio = relogio.agora }
        let chamada = Chamada(id: UUID(), vagaID: vaga.id, profissionalID: perfil.id,
                              estabelecimentoID: casa.id, recado: pedido.recado,
                              expiraEm: min(envio.addingTimeInterval(12 * 3600), t.periodo.inicio.addingTimeInterval(-3600)), criadaEm: relogio.agora)
        if vagaExistente == nil {
            vagas.append(vaga)
            regiaoDaVagaDireta[vaga.id] = pedido.regiaoID
        }
        chamadasPorChave[t.chave] = chamada
        chamadasPorID[chamada.id] = chamada
        return chamada
    }

    /// `vaga_id` em `chamar_profissional` (contrato 0.2.55): vaga de outra casa ou que não existe é
    /// `404`; vaga normal, já sem posição aberta, encerrada ou já começada é `409 vaga_encerrada`;
    /// 3 chamadas abertas na vaga é `422 limite_de_chamadas` (`por_vaga`). Devolve o pedido com os
    /// campos da vaga (para as mesmas regras do trabalho novo) e a vaga, que não é criada de novo.
    private func pedidoComAVagaDireta(_ pedido: PedidoChamada) throws -> (PedidoChamada, Vaga?) {
        guard case let .vagaExistente(vagaID, estabelecimentoID, chave) = pedido.alvo else { return (pedido, nil) }
        guard let vaga = vagas.first(where: { $0.id == vagaID }), vaga.estabelecimento.id == estabelecimentoID else {
            throw erro("nao_encontrado")
        }
        guard vaga.origem == .chamadaDireta, vaga.posicoes == 1, vaga.posicoesAbertas > 0, vaga.estado == .publicada,
              vaga.periodo.inicio > relogio.agora else { throw erro("vaga_encerrada") }
        guard chamadasAbertasNoDuble().filter({ $0.vagaID == vagaID }).count < 3 else {
            throw erro("limite_de_chamadas", detalhes: "por_vaga")
        }
        let trabalho = PublicacaoVaga(
            estabelecimentoID: estabelecimentoID, funcaoID: vaga.funcao.id, periodo: vaga.periodo, local: vaga.local,
            regiaoAdministrativa: vaga.regiaoAdministrativa, ponto: vaga.ponto, valor: vaga.valor, posicoes: 1,
            inclusos: vaga.inclusos, responsavelLocal: vaga.responsavelLocal, modo: .urgencia, chave: chave)
        let comOsCampos = PedidoChamada(profissionalID: pedido.profissionalID, trabalho: trabalho, recado: pedido.recado,
                                        confirmoRecorrencia: pedido.confirmoRecorrencia, regiaoID: regiaoDaVagaDireta[vagaID])
        return (comOsCampos, vaga)
    }

    public func responderChamada(id: UUID, resposta: RespostaChamada, motivoRecusa: MotivoRecusaChamada? = nil) async throws -> ResultadoChamada {
        if let atrasoDaResposta { try await Task.sleep(for: atrasoDaResposta) }
        try verificarFalhaGeral()
        guard cenario.deChamada || configuracao.recursos.chamadaDireta else {
            throw erro("sem_permissao", detalhes: "recurso_desligado")
        }
        guard let chamadaExistente = chamadasPorID[id] ?? chamadasPorChave.values.first(where: { $0.id == id }) else {
            throw erro("nao_encontrado")
        }

        // Se já respondida com a mesma resposta: idempotente
        if chamadaExistente.estado == .recusada, resposta == .recusar {
            return ResultadoChamada(chamada: chamadaExistente)
        }
        if chamadaExistente.estado == .aceita, resposta == .aceitar {
            let vaga = vagas.first { $0.id == chamadaExistente.vagaID }
            let turno = turnos.first { $0.vaga.id == chamadaExistente.vagaID }
            return ResultadoChamada(
                chamada: chamadaExistente,
                turnoID: turno?.id,
                local: vaga?.local,
                ponto: vaga?.ponto,
                responsavelLocal: vaga?.responsavelLocal
            )
        }

        // Se a chamada está em estado final ou concorrência
        if chamadaExistente.estado == .encerrada || chamadaExistente.estado == .aceita || chamadaExistente.estado == .recusada {
            // Como em `responder_chamada`: o `details` é o estado em que a chamada está.
            throw erro("chamada_indisponivel", detalhes: chamadaExistente.estado.rawValue)
        }
        if chamadaExistente.estado == .cancelada {
            throw erro("chamada_indisponivel", detalhes: "cancelada")
        }
        if chamadaExistente.estado == .expirada || relogio.agora >= chamadaExistente.expiraEm {
            let expirada = Chamada(
                id: chamadaExistente.id, vagaID: chamadaExistente.vagaID,
                profissionalID: chamadaExistente.profissionalID,
                estabelecimentoID: chamadaExistente.estabelecimentoID,
                estado: .expirada, recado: chamadaExistente.recado,
                motivoRecusa: chamadaExistente.motivoRecusa,
                expiraEm: chamadaExistente.expiraEm,
                respondidaEm: relogio.agora, criadaEm: chamadaExistente.criadaEm
            )
            chamadasPorID[id] = expirada
            throw erro("chamada_indisponivel", detalhes: "expirada")
        }
        if chamadaExistente.estado != .aberta {
            throw erro("chamada_indisponivel")
        }

        if resposta == .recusar {
            let recusada = Chamada(
                id: chamadaExistente.id, vagaID: chamadaExistente.vagaID,
                profissionalID: chamadaExistente.profissionalID,
                estabelecimentoID: chamadaExistente.estabelecimentoID,
                estado: .recusada, recado: chamadaExistente.recado,
                motivoRecusa: motivoRecusa, expiraEm: chamadaExistente.expiraEm,
                respondidaEm: relogio.agora, criadaEm: chamadaExistente.criadaEm
            )
            chamadasPorID[id] = recusada
            return ResultadoChamada(chamada: recusada)
        }

        // Aceite
        guard let vagaIndex = vagas.firstIndex(where: { $0.id == chamadaExistente.vagaID }) else {
            throw erro("nao_encontrado")
        }
        let vaga = vagas[vagaIndex]
        if vaga.posicoesAbertas == 0 || vaga.estado == .cancelada || vaga.estado == .encerrada {
            let encerrada = Chamada(
                id: chamadaExistente.id, vagaID: chamadaExistente.vagaID,
                profissionalID: chamadaExistente.profissionalID,
                estabelecimentoID: chamadaExistente.estabelecimentoID,
                estado: .encerrada, recado: chamadaExistente.recado,
                motivoRecusa: chamadaExistente.motivoRecusa, expiraEm: chamadaExistente.expiraEm,
                respondidaEm: relogio.agora, criadaEm: chamadaExistente.criadaEm
            )
            chamadasPorID[id] = encerrada
            throw erro("chamada_indisponivel", detalhes: "encerrada")
        }

        let turnoID = UUID()
        let posicaoID = UUID()
        let turno = Turno(
            id: turnoID,
            posicaoID: posicaoID,
            vaga: vaga.resumo,
            contraparte: vaga.estabelecimento,
            verificacao: .pendente,
            valorAcordado: vaga.valor,
            podeAvaliar: false
        )
        turnos.append(turno)

        let aceita = Chamada(
            id: chamadaExistente.id, vagaID: chamadaExistente.vagaID,
            profissionalID: chamadaExistente.profissionalID,
            estabelecimentoID: chamadaExistente.estabelecimentoID,
            estado: .aceita, recado: chamadaExistente.recado,
            motivoRecusa: nil, expiraEm: chamadaExistente.expiraEm,
            respondidaEm: relogio.agora, criadaEm: chamadaExistente.criadaEm
        )
        chamadasPorID[id] = aceita

        // Encerra as outras chamadas abertas para a mesma vaga
        for (k, ch) in chamadasPorID where ch.vagaID == vaga.id && ch.id != id && ch.estado == .aberta {
            chamadasPorID[k] = Chamada(
                id: ch.id, vagaID: ch.vagaID, profissionalID: ch.profissionalID,
                estabelecimentoID: ch.estabelecimentoID, estado: .encerrada,
                recado: ch.recado, motivoRecusa: ch.motivoRecusa, expiraEm: ch.expiraEm,
                respondidaEm: relogio.agora, criadaEm: ch.criadaEm
            )
        }

        return ResultadoChamada(
            chamada: aceita,
            turnoID: turnoID,
            local: vaga.local,
            ponto: vaga.ponto,
            responsavelLocal: vaga.responsavelLocal
        )
    }

    public func cancelarChamada(id: UUID) async throws -> Chamada {
        try verificarFalhaGeral()
        guard cenario.deChamada || configuracao.recursos.chamadaDireta else {
            throw erro("sem_permissao", detalhes: "recurso_desligado")
        }
        guard let chamada = chamadasPorID[id] ?? chamadasPorChave.values.first(where: { $0.id == id }) else {
            throw erro("nao_encontrado")
        }
        if chamada.estado == .cancelada { return chamada }
        if chamada.estado != .aberta {
            throw erro("chamada_indisponivel")
        }
        let cancelada = Chamada(
            id: chamada.id, vagaID: chamada.vagaID, profissionalID: chamada.profissionalID,
            estabelecimentoID: chamada.estabelecimentoID, estado: .cancelada,
            recado: chamada.recado, motivoRecusa: chamada.motivoRecusa, expiraEm: chamada.expiraEm,
            respondidaEm: relogio.agora, criadaEm: chamada.criadaEm
        )
        chamadasPorID[id] = cancelada
        return cancelada
    }

    public func minhasChamadas(estado: EstadoChamada? = nil, cursor: String? = nil, limite: Int? = nil) async throws -> [ChamadaResumo] {
        try verificarFalhaGeral()
        guard cenario.deChamada || configuracao.recursos.chamadaDireta else {
            throw erro("sem_permissao", detalhes: "recurso_desligado")
        }
        let todas = Array(chamadasPorID.values)
        let filtradas = todas.filter { ch in
            if let estado, ch.estado != estado { return false }
            return true
        }
        return filtradas.compactMap { ch in
            guard let vaga = vagas.first(where: { $0.id == ch.vagaID }) else { return nil }
            return ChamadaResumo(
                id: ch.id, vagaID: ch.vagaID, profissionalID: ch.profissionalID,
                estabelecimentoID: ch.estabelecimentoID, estado: ch.estado,
                recado: ch.recado, motivoRecusa: ch.motivoRecusa, expiraEm: ch.expiraEm,
                respondidaEm: ch.respondidaEm, criadaEm: ch.criadaEm,
                funcao: vaga.funcao, inicioEm: vaga.periodo.inicio, fimEm: vaga.periodo.fim,
                valorCentavos: vaga.valor.centavos, outraParte: vaga.estabelecimento
            )
        }.sorted { $0.criadaEm > $1.criadaEm }
    }

    public func detalheChamada(id: UUID) async throws -> ChamadaDetalhe {
        try verificarFalhaGeral()
        guard cenario.deChamada || configuracao.recursos.chamadaDireta else {
            throw erro("sem_permissao", detalhes: "recurso_desligado")
        }
        guard let ch = chamadasPorID[id] ?? chamadasPorChave.values.first(where: { $0.id == id }) else {
            throw erro("nao_encontrado")
        }
        guard let vaga = vagas.first(where: { $0.id == ch.vagaID }) else {
            throw erro("nao_encontrado")
        }
        let turno = turnos.first { $0.vaga.id == vaga.id }
        let ehAceita = ch.estado == .aceita
        return ChamadaDetalhe(
            id: ch.id,
            vagaID: ch.vagaID,
            profissionalID: ch.profissionalID,
            estabelecimentoID: ch.estabelecimentoID,
            estado: ch.estado,
            recado: ch.recado,
            motivoRecusa: ch.motivoRecusa,
            expiraEm: ch.expiraEm,
            respondidaEm: ch.respondidaEm,
            criadaEm: ch.criadaEm,
            funcao: vaga.funcao,
            inicioEm: vaga.periodo.inicio,
            fimEm: vaga.periodo.fim,
            valorCentavos: vaga.valor.centavos,
            outraParte: vaga.estabelecimento,
            tipoEstabelecimento: .foodService,
            contaNova: false,
            regiaoAdministrativa: vaga.regiaoAdministrativa,
            distanciaFaixa: .ate5km,
            incluiRefeicao: vaga.inclusos.refeicao,
            incluiTransporte: vaga.inclusos.transporte,
            exigeMaterialProprio: vaga.inclusos.exigeMaterialProprio,
            local: ehAceita ? vaga.local : nil,
            ponto: ehAceita ? vaga.ponto : nil,
            responsavelLocal: ehAceita ? vaga.responsavelLocal : nil,
            turnoID: ehAceita ? turno?.id : nil
        )
    }

    public func publicarAPartirDaChamada(vagaID: UUID, chave: UUID, modo: ModoPreenchimento? = nil) async throws -> VagaPublicada {
        try verificarFalhaGeral()
        guard cenario.deChamada || configuracao.recursos.chamadaDireta else {
            throw erro("sem_permissao", detalhes: "recurso_desligado")
        }
        guard let vaga = vagas.first(where: { $0.id == vagaID }) else {
            throw erro("nao_encontrado")
        }
        if vaga.estado == .cancelada || vaga.estado == .encerrada {
            throw erro("vaga_encerrada")
        }
        // Encerra chamadas abertas da vaga
        for (k, ch) in chamadasPorID where ch.vagaID == vagaID && ch.estado == .aberta {
            chamadasPorID[k] = Chamada(
                id: ch.id, vagaID: ch.vagaID, profissionalID: ch.profissionalID,
                estabelecimentoID: ch.estabelecimentoID, estado: .encerrada,
                recado: ch.recado, motivoRecusa: ch.motivoRecusa, expiraEm: ch.expiraEm,
                respondidaEm: relogio.agora, criadaEm: ch.criadaEm
            )
        }
        let novaVaga = Vaga(
            id: UUID(), estabelecimento: vaga.estabelecimento, funcao: vaga.funcao,
            periodo: vaga.periodo, local: vaga.local, regiaoAdministrativa: vaga.regiaoAdministrativa,
            ponto: vaga.ponto, valor: vaga.valor, posicoes: 1, posicoesAbertas: 1,
            inclusos: vaga.inclusos, responsavelLocal: vaga.responsavelLocal,
            modo: modo ?? .urgencia, estado: .publicada, publicadoEm: relogio.agora,
            origem: .publicacao, vagaOrigemId: vagaID
        )
        vagas.append(novaVaga)
        return VagaPublicada(vagaID: novaVaga.id, posicoes: [UUID()])
    }

    public func definirPreferenciaChamadas(_ alteracao: AlteracaoPreferenciaChamadas) async throws -> PreferenciaChamadas {
        try verificarFalhaGeral()
        guard cenario.deChamada || configuracao.recursos.chamadaDireta else {
            throw erro("sem_permissao", detalhes: "recurso_desligado")
        }
        let novaPausa: Date?
        if alteracao.removerPausa {
            novaPausa = nil
        } else if let pausa = alteracao.pausadoAte {
            novaPausa = pausa
        } else {
            novaPausa = preferenciasDeChamadaArmazenadas.pausadoAte
        }
        let aceitaChamadas = try conferirAceitaChamadas(alteracao) ?? preferenciasDeChamadaArmazenadas.aceitaChamadas

        preferenciasDeChamadaArmazenadas = PreferenciaChamadas(
            aceitaDeQuemJaTrabalhou: alteracao.aceitaDeQuemJaTrabalhou ?? preferenciasDeChamadaArmazenadas.aceitaDeQuemJaTrabalhou,
            pausadoAte: novaPausa,
            antecedenciaMinimaH: alteracao.antecedenciaMinimaH ?? preferenciasDeChamadaArmazenadas.antecedenciaMinimaH,
            aceitaDe: alteracao.aceitaDe ?? preferenciasDeChamadaArmazenadas.aceitaDe,
            aceitaChamadas: aceitaChamadas,
            pendenciasParaBusca: aceitaChamadas ? pendenciasDaContaParaBusca(pausadoAte: novaPausa) : []
        )
        return preferenciasDeChamadaArmazenadas
    }

    /// Permite aos testes injetar uma chamada direta pronta para simular cenários de recebimento.
    public func configurarChamadaSimulada(_ chamada: Chamada, vaga: Vaga) {
        chamadasPorID[chamada.id] = chamada
        if !vagas.contains(where: { $0.id == vaga.id }) {
            vagas.append(vaga)
        }
    }

    public func publicarVaga(_ publicacao: PublicacaoVaga) async throws -> VagaPublicada {
        try conferirSessaoEsperada()
        chamadasAPublicarVaga += 1
        chavesPublicacaoRecebidas.append(publicacao.chave)
        publicacoesRecebidas.append(publicacao)
        if let resposta = publicacoesPorChave[publicacao.chave] { return resposta }
        try verificarFalhaGeral()
        if cenario == .publicarSemRede { throw ErroDaApi(codigo: .semRede) }
        guard let estabelecimento = estabelecimentos.first(where: { $0.id == publicacao.estabelecimentoID }) else { throw erro("sem_permissao") }
        let regiao = publicacao.regiaoAdministrativa.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !regiao.isEmpty else { throw erro("campo_obrigatorio", detalhes: "regiao_administrativa") }
        guard let funcao = catalogo.first(where: { $0.id == publicacao.funcaoID }) else { throw erro("campo_invalido", detalhes: "funcao_id") }
        // RN24, contrato 0.2.24: o modo seleção fecha 24 h antes do início; com 24 h ou menos, a vaga nem entra.
        if publicacao.modo == .selecao, publicacao.periodo.inicio <= relogio.agora.addingTimeInterval(Self.antecedenciaDaSelecao) {
            throw erro("selecao_sem_antecedencia")
        }
        let vaga = Vaga(
            id: UUID(), estabelecimento: perfilDo(estabelecimento), funcao: funcao, periodo: publicacao.periodo,
            local: publicacao.local, regiaoAdministrativa: regiao, ponto: publicacao.ponto, valor: publicacao.valor, posicoes: publicacao.posicoes,
            posicoesAbertas: publicacao.posicoes, inclusos: publicacao.inclusos, responsavelLocal: publicacao.responsavelLocal,
            traje: publicacao.traje, participaRateio: publicacao.participaRateio, observacoes: publicacao.observacoes,
            modo: publicacao.modo, estado: .publicada, publicadoEm: relogio.agora
        )
        vagas.append(vaga)
        vagasCriadas += 1
        let resposta = VagaPublicada(vagaID: vaga.id, posicoes: (0..<publicacao.posicoes).map { _ in UUID() })
        publicacoesPorChave[publicacao.chave] = resposta
        if cenario == .respostaPerdidaPublicacao { throw ErroDaApi(codigo: .semRede) }
        if cenario == .respostaInvalidaPublicacao { throw ErroDaApi(codigo: .respostaInvalida) }
        return resposta
    }

    /// `publicar_escala` (0.2.96): tudo ou nada. Confere na ordem do contrato (quem pode, a chave, o evento, os limites e os
    /// itens do primeiro ao último) e só grava as vagas depois que todas passaram. A mesma chave devolve a mesma escala.
    public func publicarEscala(_ escala: PublicacaoEscala) async throws -> EscalaPublicada {
        chamadasAPublicarEscala += 1
        escalasRecebidas.append(escala)
        try verificarFalhaGeral()
        guard let estabelecimento = estabelecimentos.first(where: { $0.id == escala.estabelecimentoID }) else { throw erro("sem_permissao") }
        if let gravada = escalasPorChave[escala.chave] { return gravada }

        let nome = escala.evento.nome.trimmingCharacters(in: .whitespacesAndNewlines)
        if nome.isEmpty { throw erro("campo_obrigatorio", detalhes: "evento.nome") }
        if !(3...100).contains(nome.count) { throw erro("campo_invalido", detalhes: "evento.nome") }
        if escala.evento.local.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { throw erro("campo_obrigatorio", detalhes: "evento.local") }
        if escala.evento.regiaoAdministrativa.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw erro("campo_obrigatorio", detalhes: "evento.regiao_administrativa")
        }
        if !(1...PublicacaoEscala.limiteDeVagas).contains(escala.vagas.count) { throw erro("campo_invalido", detalhes: "vagas") }
        if escala.vagas.reduce(0, { $0 + max($1.posicoes, 0) }) > PublicacaoEscala.limiteDePosicoes { throw erro("campo_invalido", detalhes: "posicoes") }

        var novas: [Vaga] = []
        for (indice, item) in escala.vagas.enumerated() {
            guard let funcao = catalogo.first(where: { $0.id == item.funcaoID }) else { throw erro("campo_invalido", detalhes: "vagas[\(indice)].funcao_id") }
            if !(1...PublicacaoEscala.limiteDePosicoes).contains(item.posicoes) { throw erro("campo_invalido", detalhes: "vagas[\(indice)].posicoes") }
            if item.valor.centavos < 1 { throw erro("campo_invalido", detalhes: "vagas[\(indice)].valor_centavos") }
            if item.responsavelLocal.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                throw erro("campo_obrigatorio", detalhes: "vagas[\(indice)].responsavel_local")
            }
            if item.periodo.inicio <= relogio.agora { throw erro("horario_invalido", detalhes: "vagas[\(indice)]") }
            if item.modo == .selecao, item.periodo.inicio <= relogio.agora.addingTimeInterval(Self.antecedenciaDaSelecao) {
                throw erro("selecao_sem_antecedencia", detalhes: "vagas[\(indice)]")
            }
            novas.append(Vaga(
                id: UUID(), estabelecimento: perfilDo(estabelecimento), funcao: funcao, periodo: item.periodo,
                local: escala.evento.local, regiaoAdministrativa: escala.evento.regiaoAdministrativa, ponto: escala.evento.ponto,
                valor: item.valor, posicoes: item.posicoes, posicoesAbertas: item.posicoes, inclusos: item.inclusos,
                responsavelLocal: item.responsavelLocal, traje: item.traje, participaRateio: item.participaRateio,
                observacoes: item.observacoes, modo: item.modo, estado: .publicada, publicadoEm: relogio.agora
            ))
        }

        vagas.append(contentsOf: novas)
        vagasCriadas += novas.count
        let resposta = EscalaPublicada(
            eventoID: UUID(),
            vagas: novas.map { VagaPublicada(vagaID: $0.id, posicoes: (0..<$0.posicoes).map { _ in UUID() }) }
        )
        escalasPorChave[escala.chave] = resposta
        return resposta
    }

    public func republicarVaga(id: UUID, periodo: Periodo, chave: UUID) async throws -> VagaPublicada {
        try conferirSessaoEsperada()
        try await anotar("republicarVaga", id)
        guard let original = vagas.first(where: { $0.id == id }) else { throw erro("nao_encontrado") }
        // Contrato 0.2.23: republicar não contorna a moderação.
        guard !original.oculta else { throw erro("vaga_oculta") }
        return try await publicarVaga(
            PublicacaoVaga(
                estabelecimentoID: original.estabelecimento.id, funcaoID: original.funcao.id, periodo: periodo,
                local: original.local, regiaoAdministrativa: original.regiaoAdministrativa, ponto: original.ponto,
                valor: original.valor, posicoes: original.posicoes,
                inclusos: original.inclusos, responsavelLocal: original.responsavelLocal, traje: original.traje,
                participaRateio: original.participaRateio, observacoes: original.observacoes, modo: original.modo, chave: chave
            )
        )
    }

    /// Fonte única da RPC e do painel (RR-RN01, RR-RN03, RR-RN05).
    private func calcularRepublicacaoDaSelecao(vaga: Vaga) -> (restantes: Int?, motivo: MotivoRepublicacaoIndisponivel?) {
        // RR-RN01: Só vale para vaga de origem de modo seleção
        guard vaga.modo == .selecao else {
            return (nil, .naoESelecao)
        }
        // RR-RN01: Vaga publicada (seleção em curso)
        if vaga.estado == .publicada {
            return (nil, .selecaoEmCurso)
        }
        // RR-RN01: Vaga cancelada pela casa
        if vaga.estado == .cancelada {
            return (nil, .vagaCancelada)
        }
        // RR-RN01: inicio_em ainda no futuro
        if relogio.agora >= vaga.periodo.inicio {
            return (nil, .jaComecou)
        }
        // RR-RN05: Uma ativa por vez (publicada ou preenchida) da mesma origem
        let temAtiva = vagas.contains { outra in
            republicadasDe[outra.id] == vaga.id && (outra.estado == .publicada || outra.estado == .preenchida)
        }
        if temAtiva {
            return (nil, .jaRepublicada)
        }
        // RR-RN03: posicoes da origem menos confirmadas ou cumpridas
        let confirmadasOuCumpridas = turnos.count { turno in
            turno.vaga.id == vaga.id && (turno.estado == nil || turno.estado == .confirmada || turno.estado == .cumprida)
        }
        let restantes = vaga.posicoes - confirmadasOuCumpridas
        if restantes <= 0 {
            return (nil, .semPosicoesRestantes)
        }
        return (restantes, nil)
    }

    /// 0.2.41: Republica em urgência as posições restantes de uma vaga de seleção que fechou (D1-C).
    public func republicarPosicoesRestantes(vagaID: UUID, chave: UUID) async throws -> VagaPublicada {
        try await anotar("republicarPosicoesRestantes", vagaID)
        chamadasARepublicarPosicoesRestantes += 1
        try verificarFalhaGeral()

        #if DEBUG
        if let arquivoChaves = ProcessInfo.processInfo.environment["FRILA_CHAVES_ARQUIVO"], !arquivoChaves.isEmpty {
            let linha = "\(chave.uuidString)\n"
            if let handle = FileHandle(forWritingAtPath: arquivoChaves) {
                handle.seekToEndOfFile()
                if let data = linha.data(using: .utf8) {
                    handle.write(data)
                }
                try? handle.close()
            } else {
                try? linha.write(toFile: arquivoChaves, atomically: true, encoding: .utf8)
            }
        }

        if simularFalhaTransitoriaRepublicar && chamadasARepublicarPosicoesRestantes == 1 {
            chavePrimeiraTentativaRepublicar = chave
            throw ErroDaApi(codigo: .semRede)
        }
        #endif

        if let erroSimulado = erroSimuladoRepublicarPosicoesRestantes {
            if let index = vagas.firstIndex(where: { $0.id == vagaID }) {
                let atual = vagas[index]
                if erroSimulado.detalhes == MotivoRepublicacaoIndisponivel.semPosicoesRestantes.rawValue {
                    vagas[index] = Self.copia(atual, posicoes: 0)
                } else if erroSimulado.detalhes == MotivoRepublicacaoIndisponivel.vagaCancelada.rawValue {
                    vagas[index] = Self.copia(atual, estado: .cancelada)
                }
            }
            throw erroSimulado
        }

        // 1. Sem sessão: 401 nao_autenticado
        guard conta != nil else { throw erro("nao_autenticado") }

        // 2. Exigir perfil de contratante (RR-RN06): profissional recebe 422 perfil_incompativel
        guard conta?.perfil == .contratante else { throw erro("perfil_incompativel") }

        // Conta suspensa: 403 sem_permissao com details: conta_suspensa
        if suspensao != nil { throw erro("sem_permissao", detalhes: "conta_suspensa") }

        // 4. Origem inexistente: 404 nao_encontrado. Origem de outra casa: 403 sem_permissao
        guard let original = vagas.first(where: { $0.id == vagaID }) else {
            throw erro("nao_encontrado")
        }
        guard estabelecimentos.contains(where: { $0.id == original.estabelecimento.id }) else {
            throw erro("sem_permissao")
        }

        // 5. Reenvio pela chave (RR-RN04 / passo 5 do requisito):
        if let existente = publicacoesPorChave[chave] {
            return existente
        }

        // 5. Origem oculta: 422 vaga_oculta
        guard !original.oculta else { throw erro("vaga_oculta") }

        // 6. Elegibilidade e sobras (RR-RN01, RR-RN03, RR-RN05):
        let analise = calcularRepublicacaoDaSelecao(vaga: original)
        if let motivo = analise.motivo {
            throw erro("republicacao_indisponivel", detalhes: motivo.rawValue)
        }

        guard let restantes = analise.restantes, restantes > 0 else {
            throw erro("republicacao_indisponivel", detalhes: MotivoRepublicacaoIndisponivel.semPosicoesRestantes.rawValue)
        }

        // 7. Publica vaga nova em urgência
        let novoID = (cenario == .selecaoEncerradaSemEscolha && original.id == UUID(uuidString: "40000000-0000-0000-0000-000000000001")!)
            ? UUID(uuidString: "50000000-0000-0000-0000-000000000001")!
            : UUID()
        let novaVaga = Vaga(
            id: novoID,
            estabelecimento: original.estabelecimento,
            funcao: original.funcao,
            periodo: original.periodo,
            local: original.local,
            regiaoAdministrativa: original.regiaoAdministrativa,
            ponto: original.ponto,
            valor: original.valor,
            posicoes: restantes,
            posicoesAbertas: restantes,
            inclusos: original.inclusos,
            responsavelLocal: original.responsavelLocal,
            traje: original.traje,
            participaRateio: original.participaRateio,
            observacoes: original.observacoes,
            modo: .urgencia,
            estado: .publicada,
            publicadoEm: relogio.agora
        )
        vagas.append(novaVaga)
        vagasCriadas += 1
        republicadasDe[novaVaga.id] = original.id

        let posicoesIDs = (0..<restantes).map { _ in UUID() }
        let resposta = VagaPublicada(vagaID: novaVaga.id, posicoes: posicoesIDs)
        publicacoesPorChave[chave] = resposta
        return resposta
    }

    public func vagasAbertas(_ filtro: FiltroVagas) async throws -> [VagaNaLista] {
        try verificarFalhaGeral()
        if cenario == .erroNaLista { throw erro("campo_invalido", detalhes: "limite") }

        let limite = filtro.limite ?? 30
        let deslocamento = filtro.deslocamento ?? 0
        if limite < 1 || limite > 100 {
            throw erro("campo_invalido", detalhes: "limite")
        }
        if deslocamento < 0 {
            throw erro("campo_invalido", detalhes: "deslocamento")
        }

        let referencia = filtro.referencia ?? perfilProfissional?.pontoBase
        let agora = relogio.agora
        let ordenadas = vagas
            .filter { vaga in
                // Fora da vitrine: a vaga ocultada pela moderação (contrato 0.2.23) e a que já começou (0.2.19).
                guard vaga.origem != .chamadaDireta, vaga.estado == .publicada, !vaga.oculta, vaga.periodo.inicio > agora else { return false }
                // RF26: as partes de um bloqueio não se cruzam em lista, detalhe nem candidatura.
                guard !bloqueada(vaga) else { return false }
                if let funcaoID = filtro.funcaoID, vaga.funcao.id != funcaoID { return false }
                if let data = filtro.data, DataCivil.deSaoPaulo(vaga.periodo.inicio) != data { return false }
                return true
            }
            .map { vaga in
                let vista = comoQuemNaoConfirmou(vaga)
                let distancia = vista.enderecoEscondido ? vista.distanciaKm ?? 0
                    : referencia.map { vaga.ponto.distancia(emMetrosDe: $0) / 1_000 } ?? 0
                return VagaNaLista(
                    id: vaga.id, funcao: vaga.funcao, estabelecimento: vaga.estabelecimento, periodo: vaga.periodo,
                    local: vista.local, regiaoAdministrativa: vaga.regiaoAdministrativa, distanciaKm: distancia,
                    valor: vaga.valor, posicoesAbertas: vaga.posicoesAbertas, inclusos: vaga.inclusos, modo: vaga.modo,
                    enderecoLiberado: vista.enderecoLiberado
                )
            }
            .filter { vaga in filtro.distanciaMaximaKm.map { vaga.distanciaKm <= $0 } ?? true }
            .sorted {
                if $0.distanciaKm != $1.distanciaKm {
                    return $0.distanciaKm < $1.distanciaKm
                }
                return $0.id.uuidString < $1.id.uuidString
            }

        let inicio = min(deslocamento, ordenadas.count)
        let fim = min(inicio + limite, ordenadas.count)
        return Array(ordenadas[inicio..<fim])
    }

    public func detalheDaVaga(id: UUID) async throws -> Vaga {
        try await anotar("detalheDaVaga", id)
        try verificarFalhaGeral()
        guard let vaga = vagas.first(where: { $0.id == id }), vaga.origem != .chamadaDireta, !bloqueada(vaga) else { throw erro("nao_encontrado") }
        // Contrato 0.2.23: a vaga ocultada só abre, com `oculta: true`, para quem ocupa posição ou tem
        // candidatura nela; para os demais é o mesmo 404 da vaga escondida por bloqueio.
        if vaga.oculta, !turnos.contains(where: { $0.vaga.id == id }), candidaturaDaConta(na: id) == nil {
            throw erro("nao_encontrado")
        }
        if cenario == .vagaFechouDepoisDaLista { return Self.copia(vaga, posicoesAbertas: 0, estado: .encerrada) }
        // Contrato 0.2.19: depois do início o detalhe continua respondendo, com o estado real e sem
        // nada para pegar. Não vira 404, para o toque numa notificação antiga abrir a vaga.
        guard vaga.periodo.inicio > relogio.agora else { return Self.copia(comoQuemNaoConfirmou(vaga), posicoesAbertas: 0) }
        return comoQuemNaoConfirmou(vaga)
    }

    private func comoQuemNaoConfirmou(_ vaga: Vaga) -> Vaga {
        guard enderecoEscondido, !turnos.contains(where: { $0.vaga.id == vaga.id && $0.estado != .cancelada }),
              let centro = try? Coordenada(latitude: -15.7942, longitude: -47.8822) else { return vaga }
        return Vaga(
            id: vaga.id, estabelecimento: vaga.estabelecimento, funcao: vaga.funcao, periodo: vaga.periodo,
            local: "Endereço após a confirmação", regiaoAdministrativa: vaga.regiaoAdministrativa, ponto: centro,
            distanciaKm: 10, valor: vaga.valor, posicoes: vaga.posicoes, posicoesAbertas: vaga.posicoesAbertas,
            inclusos: vaga.inclusos, responsavelLocal: "Informado após a confirmação", traje: vaga.traje,
            participaRateio: vaga.participaRateio, observacoes: vaga.observacoes, modo: vaga.modo, estado: vaga.estado,
            oculta: vaga.oculta, publicadoEm: vaga.publicadoEm, origem: vaga.origem, vagaOrigemId: vaga.vagaOrigemId,
            enderecoLiberado: false
        )
    }

    public func candidatar(vagaID: UUID) async throws -> ResultadoCandidatura {
        try await anotar("candidatar", vagaID)
        chamadasACandidatar += 1
        try verificarFalhaGeral()
        if cenario == .vagaPreenchida { throw erro("posicao_ja_preenchida") }
        if cenario == .vagaEncerrada { throw erro("vaga_encerrada") }
        if cenario == .inelegivel { throw erro("inelegivel", detalhes: "turno_sobreposto") }
        if cenario == .inelegivelSuspenso {
            // A suspensão acontece após a entrada, ao tentar se candidatar.
            if let ativa = conta {
                conta = Conta(id: ativa.id, perfil: ativa.perfil, nome: ativa.nome, telefone: ativa.telefone,
                              email: ativa.email, nascimento: ativa.nascimento, estado: .suspensa)
                suspensao = suspensao ?? Suspensao(motivo: "Denúncia grave confirmada pela Equipe Frila",
                                                  desde: relogio.agora, contestacao: nil)
            }
            throw erro("inelegivel", detalhes: "perfil_suspenso")
        }
        guard let indice = vagas.firstIndex(where: { $0.id == vagaID }) else { throw erro("nao_encontrado") }
        let vaga = vagas[indice]
        if cenario == .funcaoIncompativel,
           perfilProfissional?.funcoes.contains(where: { $0.id == vaga.funcao.id }) != true {
            throw erro("inelegivel", detalhes: "funcao_incompativel")
        }
        // Quem a casa já escolheu recebe o próprio turno de volta, antes de qualquer conferência do
        // estado da vaga, como no backend. Só na seleção: no modo urgência o dublê não devolve o mesmo.
        if vaga.modo == .selecao, !bloqueada(vaga), let minha = candidaturaDaConta(na: vagaID), minha.estado == .aceita,
           let turno = turnos.first(where: { $0.vaga.id == vagaID && profissionaisEscolhidos[$0.id] == nil }) {
            return ResultadoCandidatura(
                estado: .confirmada, candidaturaID: minha.id, posicaoID: turno.posicaoID, turnoID: turno.id
            )
        }
        // Contrato 0.2.23: candidatura nova em vaga ocultada responde 404, como a escondida por bloqueio.
        guard !vaga.oculta, !bloqueada(vaga) else { throw erro("nao_encontrado") }
        // A vaga cancelada não existe mais para quem chega: `vaga_encerrada`, e não "alguém chegou antes".
        guard vaga.estado != .cancelada, vaga.estado != .encerrada else { throw erro("vaga_encerrada") }
        // Chegar depois da última posição é o funcionamento normal do modo urgência (RN19).
        guard vaga.estado != .preenchida, vaga.posicoesAbertas > 0 else { throw erro("posicao_ja_preenchida") }
        guard vaga.estado == .publicada else { throw erro("vaga_encerrada") }
        // Contrato 0.2.19: início já passado é vaga encerrada, salvo a posição reaberta por atraso,
        // que aceita candidatura até 1 h antes do fim (decisão 8zLfn0mt).
        let agora = relogio.agora
        let reabertaPorAtraso = (posicoesReabertas[vagaID] ?? []).contains { posicoesReabertasPorAtraso.contains($0) }
            && agora < vaga.periodo.fim.addingTimeInterval(-60 * 60)
        guard vaga.periodo.inicio > agora || reabertaPorAtraso else { throw erro("vaga_encerrada") }
        // Contrato 0.2.24: na vaga de seleção a candidatura fica pendente, sem posição nem turno,
        // e a vaga não aceita candidatura a partir de 24 h antes do início (RN24). A
        // exceção é a posição reposta em urgência (0.2.38, D4 e D5): nela a candidatura segue o
        // caminho da urgência, abaixo, e confirma na hora.
        if vaga.modo == .selecao, posicaoEmUrgenciaAberta(vagaID) == nil {
            guard agora < vaga.periodo.inicio.addingTimeInterval(-Self.antecedenciaDaSelecao) else { throw erro("vaga_encerrada") }
            let candidaturaID: UUID
            if let minha = candidaturas.firstIndex(where: { $0.vagaID == vagaID && $0.daConta }) {
                // Reenviar devolve a mesma pendente, sem mexer nela; a retirada volta a valer, com a
                // hora de agora, e é o caminho para desfazer a retirada.
                if candidaturas[minha].estado != .pendente {
                    candidaturas[minha].estado = .pendente
                    candidaturas[minha].criadaEm = agora
                }
                candidaturaID = candidaturas[minha].id
            } else {
                candidaturaID = UUID()
                candidaturas.append(CandidaturaGuardada(
                    id: candidaturaID, vagaID: vagaID, profissional: perfilPublicoDeExemplo, daConta: true, estado: .pendente, criadaEm: agora
                ))
            }
            return ResultadoCandidatura(estado: .pendente, candidaturaID: candidaturaID, posicaoID: nil, turnoID: nil)
        }

        // A posição que um cancelamento reabriu é ocupada com o id que o painel já mostrava.
        let posicaoID = ocuparPosicaoAberta(vagaID)
        let turno = Turno(
            id: UUID(), posicaoID: posicaoID, vaga: try Self.resumoParaOTurno(vaga, agora: agora), contraparte: vaga.estabelecimento,
            verificacao: .pendente, valorAcordado: vaga.valor, podeAvaliar: false
        )
        turnos.append(turno)
        #if DEBUG
        // Perto do limite o botão de check-in já fechou: a entrada vem feita.
        if Self.segundosAteOLimiteDoCheckout != nil {
            checkins[turno.id] = ResultadoRegistro(turnoID: turno.id, tipo: .geolocalizado, verificacao: .verificado,
                                                   registradoEm: turno.vaga.periodo.inicio, distanciaMetros: 20)
            atualizarTurnoAposPresenca(turnoID: turno.id)
        }
        #endif
        vagas[indice] = Self.comPosicoesAbertas(vaga.posicoesAbertas - 1, em: vaga)
        // No modo urgência a candidatura já nasce aceita, e é assim que `minhas_candidaturas` a lista.
        let candidaturaID = UUID()
        candidaturas.append(CandidaturaGuardada(
            id: candidaturaID, vagaID: vagaID, profissional: perfilPublicoDeExemplo, daConta: true, estado: .aceita, criadaEm: agora,
            turnoID: turno.id
        ))
        return ResultadoCandidatura(estado: .confirmada, candidaturaID: candidaturaID, posicaoID: turno.posicaoID, turnoID: turno.id)
    }

    #if DEBUG
    /// `-FRILA_LIMITE_DO_CHECKOUT_EM <segundos>`: o turno da candidatura já terminou, e o limite de envio do check-out
    /// (fim + 60 min) cai daqui a esses segundos. `-FRILA_FIM_DO_TURNO_EM <segundos>`: o turno em andamento termina daqui a
    /// esses segundos, que é o limite de envio do check-in.
    private static var segundosAteOLimiteDoCheckout: TimeInterval? { segundos(de: "-FRILA_LIMITE_DO_CHECKOUT_EM") }
    private static var segundosAteOFimDoTurno: TimeInterval? { segundos(de: "-FRILA_FIM_DO_TURNO_EM") }
    /// `-FRILA_JANELA_DO_CHECKIN_EM <segundos>`: o turno começa daqui a 60 min mais esses segundos.
    private static var segundosAteAJanelaDoCheckin: TimeInterval? { segundos(de: "-FRILA_JANELA_DO_CHECKIN_EM") }

    private static func segundos(de argumento: String) -> TimeInterval? {
        let argumentos = ProcessInfo.processInfo.arguments
        guard let indice = argumentos.firstIndex(of: argumento), argumentos.indices.contains(indice + 1) else { return nil }
        return TimeInterval(argumentos[indice + 1])
    }
    #endif

    private static func resumoParaOTurno(_ vaga: Vaga, agora: Date) throws -> VagaResumo {
        #if DEBUG
        let fimPedido = segundosAteOFimDoTurno ?? segundosAteOLimiteDoCheckout.map { $0 - RegraDePresenca.janelaDoCheckoutDepoisDoFim }
        if let segundos = fimPedido {
            let resumo = vaga.resumo
            let fim = agora.addingTimeInterval(segundos)
            return VagaResumo(id: resumo.id, funcao: resumo.funcao, local: resumo.local, regiaoAdministrativa: resumo.regiaoAdministrativa,
                              periodo: try Periodo(inicio: fim.addingTimeInterval(-3 * 60 * 60), fim: fim), valor: resumo.valor)
        }
        if let segundos = segundosAteAJanelaDoCheckin {
            let resumo = vaga.resumo
            let inicio = agora.addingTimeInterval(60 * 60 + segundos)
            return VagaResumo(id: resumo.id, funcao: resumo.funcao, local: resumo.local, regiaoAdministrativa: resumo.regiaoAdministrativa,
                              periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(3 * 60 * 60)), valor: resumo.valor)
        }
        // Só para teste de tela: quem se candidatou pega o turno já em andamento, que é quando o check-out existe.
        if ProcessInfo.processInfo.arguments.contains("-FRILA_TURNO_JA_COMECOU") {
            let resumo = vaga.resumo
            return VagaResumo(id: resumo.id, funcao: resumo.funcao, local: resumo.local, regiaoAdministrativa: resumo.regiaoAdministrativa,
                              periodo: try Periodo(inicio: agora.addingTimeInterval(-10 * 60), fim: vaga.periodo.fim), valor: resumo.valor)
        }
        #endif
        return vaga.resumo
    }

    public func perfilPublico(id: UUID) async throws -> PerfilPublico {
        // `20261001140000_perfil_publico_bloqueio.sql` não exige conta ativa nesta leitura.
        try verificarRede()
        guard !bloqueios.keys.contains(where: { $0.id == id }) else { throw erro("nao_encontrado") }
        if id == perfilPublicoDeExemplo.id { return perfilPublicoDeExemplo }
        if let candidato = candidaturas.first(where: { $0.profissional.id == id }) { return candidato.profissional }
        if let daBusca = profissionalNaBusca(id) { return perfilPublicoDaBusca(daBusca) }
        // A casa da conta que ainda não publicou vaga também tem perfil público (a Conta o lê ao trocar de casa).
        if let casa = estabelecimentos.first(where: { $0.id == id }) { return perfilDo(casa) }
        guard let perfil = vagas.map(\.estabelecimento).first(where: { $0.id == id }) else { throw erro("nao_encontrado") }
        return perfil
    }

    // MARK: Modo seleção

    /// Segue `candidatos_da_vaga` do backend (`20260929234100_modo_selecao.sql`): vaga que não existe
    /// é `404`; a de outra casa, `403 sem_permissao`; só os pendentes, por ordem de chegada, e nunca
    /// pela reputação nem pela equipe (RN06). `da_equipe` (0.2.38, D7) diz quem está na equipe de
    /// confiança da casa e não muda a ordem. Continua respondendo na vaga ocultada, fechada ou cheia.
    /// 0.2.42 (RF26, RN10): candidato com bloqueio com a casa não aparece na lista.
    public func candidatosDaVaga(id: UUID) async throws -> [Candidato] {
        try await anotar("candidatosDaVaga", id)
        try verificarFalhaGeral()
        guard let vaga = vagas.first(where: { $0.id == id }) else { throw erro("nao_encontrado") }
        guard estabelecimentos.contains(where: { $0.id == vaga.estabelecimento.id }) else { throw erro("sem_permissao") }
        let equipe = equipesDeConfianca[vaga.estabelecimento.id] ?? []
        return candidaturas
            .filter { $0.vagaID == id && $0.estado == .pendente && bloqueios[Alvo($0.profissional)] == nil }
            .sorted { $0.criadaEm != $1.criadaEm ? $0.criadaEm < $1.criadaEm : $0.id.uuidString < $1.id.uuidString }
            .map {
                Candidato(candidaturaID: $0.id, profissional: $0.profissional, criadaEm: $0.criadaEm, daEquipe: equipe.contains($0.profissional.id))
            }
    }

    /// Segue `escolher_candidato` do backend (`20260929234100_modo_selecao.sql`), na ordem das recusas
    /// dele: candidatura que não existe, de outra casa ou de candidato com bloqueio com a casa é `403
    /// sem_permissao` sem `details`, antes de qualquer `409` (0.2.42, RF26, RN10); a já escolhida, `409
    /// candidatura_indisponivel`; vaga ocultada, `422 vaga_oculta`; vaga cheia, `409
    /// posicao_ja_preenchida`, antes do estado da candidatura, que é o que ouve quem perde a corrida
    /// (RN19); vaga fechada pelas 24 h, cancelada ou encerrada, `409 vaga_encerrada`; candidatura
    /// retirada, recusada ou expirada, `409 candidatura_indisponivel`. A última posição escolhida
    /// enche a vaga e recusa quem ainda esperava. Não é idempotente: escolher de novo é o 409 da já
    /// escolhida. O `422 inelegivel` (`turno_sobreposto`, `perfil_suspenso`) só sai no cenário
    /// `inelegivel` e no `inelegivelSuspenso`.
    public func escolherCandidato(candidaturaID: UUID) async throws -> ResultadoConfirmacao {
        try await anotar("escolherCandidato", candidaturas.first { $0.id == candidaturaID }?.vagaID ?? candidaturaID)
        chamadasAEscolherCandidato += 1
        try verificarFalhaGeral()
        guard let indice = candidaturas.firstIndex(where: { $0.id == candidaturaID }),
              let daVaga = vagas.firstIndex(where: { $0.id == candidaturas[indice].vagaID }),
              estabelecimentos.contains(where: { $0.id == vagas[daVaga].estabelecimento.id }),
              bloqueios[Alvo(candidaturas[indice].profissional)] == nil else { throw erro("sem_permissao") }
        if cenario == .escolhaPerdeCorrida, !corridaJaPerdida {
            // Outro membro da casa escolheu outro candidato um instante antes, e a escolha dele vale.
            corridaJaPerdida = true
            if let outra = candidaturas.firstIndex(where: {
                $0.vagaID == vagas[daVaga].id && $0.estado == .pendente && $0.id != candidaturaID
            }) {
                _ = confirmarEscolha(candidatura: outra, vaga: daVaga)
            }
        }
        let vaga = vagas[daVaga]
        let candidatura = candidaturas[indice]
        guard vaga.modo == .selecao, candidatura.estado != .aceita else { throw erro("candidatura_indisponivel") }
        guard !vaga.oculta else { throw erro("vaga_oculta") }
        guard vaga.estado != .preenchida else { throw erro("posicao_ja_preenchida") }
        guard vaga.estado == .publicada, relogio.agora < vaga.periodo.inicio.addingTimeInterval(-Self.antecedenciaDaSelecao) else {
            throw erro("vaga_encerrada")
        }
        guard candidatura.estado == .pendente else { throw erro("candidatura_indisponivel") }
        if cenario == .inelegivelSuspenso { throw erro("inelegivel", detalhes: "perfil_suspenso") }
        if cenario == .inelegivel { throw erro("inelegivel", detalhes: "turno_sobreposto") }
        guard vaga.posicoesAbertas > 0 else { throw erro("posicao_ja_preenchida") }
        return confirmarEscolha(candidatura: indice, vaga: daVaga)
    }

    /// Segue `retirar_candidatura` do backend (`20260929234100_modo_selecao.sql`): a que não é de
    /// quem chama é `404`; a pendente passa a `retirada`; retirar de novo devolve a mesma; escolhida,
    /// recusada ou expirada é `409 candidatura_indisponivel`.
    public func retirarCandidatura(id: UUID) async throws -> Candidatura {
        try await anotar("retirarCandidatura", candidaturas.first { $0.id == id }?.vagaID ?? id)
        chamadasARetirarCandidatura += 1
        try verificarFalhaGeral()
        if cenario == .retirarSemRede { throw ErroDaApi(codigo: .semRede) }
        guard let indice = candidaturas.firstIndex(where: { $0.id == id && $0.daConta }),
              let vaga = vagas.first(where: { $0.id == candidaturas[indice].vagaID }) else { throw erro("nao_encontrado") }
        switch candidaturas[indice].estado {
        case .pendente: candidaturas[indice].estado = .retirada
        case .retirada: break
        case .aceita, .recusada, .expirada: throw erro("candidatura_indisponivel")
        }
        return self.candidatura(candidaturas[indice], em: vaga)
    }

    /// Segue `minhas_candidaturas` do backend (`20260929234100_modo_selecao.sql`): da mais nova para
    /// a mais antiga, com o filtro opcional de estado. Só as da conta do dublê, nunca as dos
    /// candidatos simulados.
    public func minhasCandidaturas(estado: EstadoCandidatura?) async throws -> [Candidatura] {
        try verificarFalhaGeral()
        return candidaturas
            .filter { $0.daConta && (estado == nil || $0.estado == estado) }
            .sorted { $0.criadaEm != $1.criadaEm ? $0.criadaEm > $1.criadaEm : $0.id.uuidString < $1.id.uuidString }
            .compactMap { guardada in vagas.first { $0.id == guardada.vagaID }.map { self.candidatura(guardada, em: $0) } }
    }

    // MARK: Turno

    /// Como `meus_turnos` na 0.2.31, mantém cancelados e devolve o voto deste lado.
    public func meusTurnos() async throws -> [Turno] {
        #if DEBUG
        receberChegadaDeOutroAparelho()
        #endif
        try verificarFalhaGeral()
        let agora = relogio.agora
        let lista = cenario.isServidorAntigo ? turnos : (turnos + turnosCancelados)
        return lista.filter { profissionaisEscolhidos[$0.id] == nil }.map { t in
            let fimPassou = t.vaga.periodo.fim <= agora
            let estado: EstadoPosicao = t.cancelado ? .cancelada : (fimPassou && t.checkin != nil ? .cumprida : .confirmada)
            let avaliacao = avaliacoes[t.id]
            let pode = estado != .cancelada && t.verificacao == .verificado && fimPassou && avaliacao == nil
            if cenario.isServidorAntigo {
                return Turno(
                    id: t.id, posicaoID: t.posicaoID, vaga: t.vaga, contraparte: t.contraparte,
                    contatoVisivelAte: t.contatoVisivelAte, aCaminhoEm: t.aCaminhoEm,
                    checkin: t.checkin, checkout: t.checkout, verificacao: t.verificacao,
                    valorAcordado: t.valorAcordado, podeAvaliar: pode, contato: t.contato,
                    estado: nil, avaliacao: nil, avaliacaoInformada: nil, cancelamento: nil,
                    avaliacaoLidaEm: nil
                )
            }
            return Turno(
                id: t.id, posicaoID: t.posicaoID, vaga: t.vaga, contraparte: t.contraparte,
                contatoVisivelAte: t.contatoVisivelAte, aCaminhoEm: t.aCaminhoEm,
                checkin: t.checkin, checkout: t.checkout, verificacao: t.verificacao,
                valorAcordado: t.valorAcordado, podeAvaliar: pode, contato: t.contato,
                estado: estado, avaliacao: avaliacao, avaliacaoInformada: true, cancelamento: t.cancelamento,
                avaliacaoLidaEm: Date()
            )
        }
    }

    public func turnosDaCasa(estabelecimentoID: UUID) async throws -> [Turno] {
        try verificarFalhaGeral()
        guard estabelecimentos.contains(where: { $0.id == estabelecimentoID }) else { throw erro("sem_permissao") }
        let daCasa = Set(vagas.filter { $0.estabelecimento.id == estabelecimentoID }.map(\.id))
        let agora = relogio.agora
        return turnos.filter { daCasa.contains($0.vaga.id) }.map { turno in
            let registro = checkins[turno.id]
            return Turno(
                id: turno.id, posicaoID: turno.posicaoID, vaga: turno.vaga, contraparte: profissionalDo(turno),
                contatoVisivelAte: turno.contatoVisivelAte, aCaminhoEm: turno.aCaminhoEm,
                checkin: turno.checkin ?? registro.map { Presenca(instante: $0.registradoEm, tipo: $0.tipo, distanciaMetros: $0.distanciaMetros) },
                checkout: turno.checkout, verificacao: registro?.verificacao ?? turno.verificacao,
                valorAcordado: turno.valorAcordado, podeAvaliar: false, contato: turno.contato,
                estado: turno.vaga.periodo.fim <= agora && registro != nil ? .cumprida : .confirmada,
                avaliacao: nil, avaliacaoInformada: true, cancelamento: nil, avaliacaoLidaEm: agora
            )
        }
    }

    /// Segue `avisar_a_caminho` do backend (`20260930160000_avisar_a_caminho.sql`): o aviso já
    /// gravado volta como está, antes de conferir a janela; a janela vai de 3 h antes até 15 min
    /// depois do início, com as duas bordas dentro; turno que não é de quem chama é `403 sem_permissao`.
    public func avisarACaminho(turnoID: UUID) async throws -> ResultadoACaminho {
        try verificarFalhaGeral()
        guard let indice = turnos.firstIndex(where: { $0.id == turnoID }) else { throw erro("sem_permissao") }
        let turno = turnos[indice]
        if let gravado = turno.aCaminhoEm { return ResultadoACaminho(turnoID: turnoID, aCaminhoEm: gravado) }
        let agora = relogio.agora
        let inicio = turno.vaga.periodo.inicio
        guard agora >= inicio.addingTimeInterval(-3 * 60 * 60), agora <= inicio.addingTimeInterval(15 * 60) else {
            throw erro("a_caminho_fora_da_janela")
        }
        turnos[indice] = turno.com(aCaminhoEm: agora)
        return ResultadoACaminho(turnoID: turnoID, aCaminhoEm: agora)
    }

    /// Segue `fazer_checkin` do backend (definição vigente em
    /// `20260925233000_notificacao_para_qualquer_conta.sql`): repetir devolve o registro gravado;
    /// até 200 m é `geolocalizado` e `verificado`, acima disso ou sem distância é `manual` e
    /// `pendente`, e o manual não guarda a distância.
    public func fazerCheckin(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        try await fazerCheckin(turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm, sinais: nil)
    }

    /// Com a chave `checkin_por_codigo` ligada e um sinal suspeito (localização simulada, precisão ruim,
    /// salto de posição ou distância entre 150 e 200 m), a distância de até 200 m não verifica: o check-in
    /// fica `manual` e `pendente`, com `codigo_exigido`. Precisão nula não é ruim. Sem `sinais`, ou com a
    /// chave desligada, é o check-in de antes. A janela de 60 minutos o dublê não confere.
    public func fazerCheckin(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date, sinais: SinaisDoCheckin?) async throws -> ResultadoRegistro {
        try conferirSessaoEsperada()
        try await anotar("fazerCheckin", turnoID)
        if let recusada = entradaNaFilaRecusada {
            guard entradaJaFicouSemRede else {
                entradaJaFicouSemRede = true
                throw ErroDaApi(codigo: .semRede)
            }
            if recusada { throw ErroDaApi(codigo: .foraDaJanela) }
        }
        try verificarFalhaGeral()
        if turnosCancelados.contains(where: { $0.id == turnoID }) {
            throw erro("vaga_encerrada", detalhes: "posicao_cancelada")
        }
        guard turnos.contains(where: { $0.id == turnoID }) else { throw erro("nao_encontrado") }
        if let gravado = checkins[turnoID] {
            // O reenvio devolve o registro, com `codigo_disponivel` do estado do momento.
            return comCodigoDisponivel(gravado)
        }
        try validarRegistro(distanciaMetros: distanciaMetros, registradoEm: registradoEm)
        let chaveLigada = recursosEfetivos.checkinPorCodigo
        if chaveLigada { sinaisDoUltimoCheckin = sinais }
        let sinalSuspeito = sinais.map(Self.sinalSuspeito) ?? false
        // A faixa só vale com sinais presentes: o app 1.0 e o 1.1 não os mandam e seguem como hoje (servidor #464).
        let faixaSuspeita = sinais != nil && (distanciaMetros.map { $0 >= 150 && $0 <= 200 } ?? false)
        let suspeito = chaveLigada && (sinalSuspeito || faixaSuspeita)
        let perto = distanciaMetros.map { $0 <= 200 } ?? false
        let verificaPeloGPS = perto && !suspeito
        let gravado = ResultadoRegistro(
            turnoID: turnoID, tipo: verificaPeloGPS ? .geolocalizado : .manual, verificacao: verificaPeloGPS ? .verificado : .pendente,
            registradoEm: registradoEm, distanciaMetros: verificaPeloGPS ? distanciaMetros : nil, codigoExigido: suspeito
        )
        checkins[turnoID] = gravado
        let registro = comCodigoDisponivel(gravado)
        atualizarTurnoAposPresenca(turnoID: turnoID)
        return registro
    }

    /// Segue `fazer_checkout` do backend (`20260925000000_checkin_e_checkout.sql`): sem check-in é
    /// `409 checkin_pendente`; a distância não tem teto e é gravada como veio; repetir devolve o
    /// registro gravado. Tipo e verificação vêm do check-in gravado no dublê, que o
    /// `confirmarCheckinManual` atualiza, como a verificação atual do turno no backend.
    public func fazerCheckout(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        try conferirSessaoEsperada()
        if let recusada = saidaNaFilaRecusada {
            guard saidaJaFicouSemRede else {
                saidaJaFicouSemRede = true
                // Aceita com a resposta perdida: a saída fica gravada, mas o app não fica sabendo.
                if respostaDaSaidaPerdida, let checkin = checkins[turnoID] {
                    _ = gravarCheckout(checkin, turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm)
                }
                throw ErroDaApi(codigo: .semRede)
            }
            if recusada { throw ErroDaApi(codigo: .foraDaJanela) }
        }
        try verificarFalhaGeral()
        if turnosCancelados.contains(where: { $0.id == turnoID }) {
            throw erro("vaga_encerrada", detalhes: "posicao_cancelada")
        }
        guard turnos.contains(where: { $0.id == turnoID }) else { throw erro("nao_encontrado") }
        if let gravado = checkouts[turnoID] { return gravado }
        guard let checkin = checkins[turnoID] else { throw erro("checkin_pendente") }
        try validarRegistro(distanciaMetros: distanciaMetros, registradoEm: registradoEm)
        return gravarCheckout(checkin, turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm)
    }

    private func gravarCheckout(_ checkin: ResultadoRegistro, turnoID: UUID, distanciaMetros: Int?,
                                registradoEm: Date) -> ResultadoRegistro {
        let registro = ResultadoRegistro(
            turnoID: turnoID, tipo: checkin.tipo, verificacao: checkin.verificacao,
            registradoEm: registradoEm, distanciaMetros: distanciaMetros
        )
        checkouts[turnoID] = registro
        atualizarTurnoAposPresenca(turnoID: turnoID)
        return registro
    }

    private func atualizarTurnoAposPresenca(turnoID: UUID) {
        guard let indice = turnos.firstIndex(where: { $0.id == turnoID }) else { return }
        let t = turnos[indice]
        let presencaCheckin = checkins[turnoID].map { c in
            Presenca(
                instante: c.registradoEm,
                tipo: c.tipo,
                distanciaMetros: c.distanciaMetros,
                confirmadaEm: c.verificacao == .verificado ? c.registradoEm : nil
            )
        } ?? t.checkin
        let presencaCheckout = checkouts[turnoID].map { o in
            Presenca(
                instante: o.registradoEm,
                tipo: o.tipo,
                distanciaMetros: o.distanciaMetros,
                confirmadaEm: nil
            )
        } ?? t.checkout
        let novaVerificacao = checkins[turnoID]?.verificacao ?? t.verificacao
        let fimPassou = t.vaga.periodo.fim <= relogio.agora
        let podeAvaliar = novaVerificacao == .verificado && fimPassou
        turnos[indice] = Turno(
            id: t.id,
            posicaoID: t.posicaoID,
            vaga: t.vaga,
            contraparte: t.contraparte,
            contatoVisivelAte: t.contatoVisivelAte,
            aCaminhoEm: t.aCaminhoEm,
            checkin: presencaCheckin,
            checkout: presencaCheckout,
            verificacao: novaVerificacao,
            valorAcordado: t.valorAcordado,
            podeAvaliar: podeAvaliar,
            contato: t.contato,
            estado: t.estado, avaliacao: t.avaliacao, avaliacaoInformada: t.avaliacaoInformada,
            cancelamento: t.cancelamento
        )
    }

    /// Segue `avaliar` do backend (`20260926060100_exigir_conta_ativa_escrita.sql`): turno que não
    /// existe ou não é de quem chama é `403 sem_permissao`, e não `404`, para não dizer a um estranho
    /// que o turno existe; a avaliação já gravada é conferida antes do prazo; antes do fim previsto é
    /// `422 avaliacao_indisponivel` com `antes_do_fim`, e sem presença verificada, com
    /// `sem_presenca_verificada`. O turno cancelado continua sendo de quem chama, e o cancelamento o
    /// deixa sem presença verificada. Diferença declarada: o backend devolve a avaliação gravada
    /// quando o reenvio traz a mesma resposta; o dublê responde `409` a qualquer segunda avaliação.
    public func avaliar(turnoID: UUID, resposta: Bool) async throws -> Avaliacao {
        try conferirSessaoEsperada()
        try await anotar("avaliar", turnoID)
        try verificarFalhaGeral()
        if cenario == .avaliacaoSemRede { throw ErroDaApi(codigo: .semRede) }
        let cancelado = turnosCancelados.first(where: { $0.id == turnoID })
        guard let turno = turnos.first(where: { $0.id == turnoID }) ?? cancelado else { throw erro("sem_permissao") }
        guard avaliacoes[turnoID] == nil else { throw erro("avaliacao_ja_registrada") }
        guard turno.vaga.periodo.fim <= relogio.agora else { throw erro("avaliacao_indisponivel", detalhes: "antes_do_fim") }
        guard cancelado == nil, turno.verificacao == .verificado else {
            throw erro("avaliacao_indisponivel", detalhes: "sem_presenca_verificada")
        }
        let avaliacao = Avaliacao(turnoID: turnoID, resposta: resposta, criadaEm: relogio.agora)
        avaliacoes[turnoID] = avaliacao
        return avaliacao
    }

    // MARK: Turno do contratante

    /// Segue `confirmar_checkin_manual` do backend (`20260926060100_exigir_conta_ativa_escrita.sql`):
    /// turno que não existe é `404`; sem check-in, `409 checkin_pendente`; check-in geolocalizado,
    /// `409 checkin_ja_confirmado`; o manual já confirmado volta como está. O `403` de quem não é
    /// membro da casa (inclusive o profissional do turno) não é modelado: o dublê simula uma conta só.
    public func confirmarCheckinManual(turnoID: UUID) async throws -> ResultadoRegistro {
        try await anotar("confirmarCheckinManual", turnoID)
        try verificarFalhaGeral()
        guard turnos.contains(where: { $0.id == turnoID }) else { throw erro("nao_encontrado") }
        guard let checkin = checkins[turnoID] else { throw erro("checkin_pendente") }
        guard checkin.tipo == .manual else { throw erro("checkin_ja_confirmado") }
        guard checkin.verificacao != .verificado else { return checkin }
        let confirmado = ResultadoRegistro(
            turnoID: turnoID, tipo: checkin.tipo, verificacao: .verificado,
            registradoEm: checkin.registradoEm, distanciaMetros: checkin.distanciaMetros
        )
        checkins[turnoID] = confirmado
        confirmacoesDeCheckin[turnoID] = relogio.agora
        // O check-out já gravado passa a responder com a verificação atual do turno.
        if let checkout = checkouts[turnoID] {
            checkouts[turnoID] = ResultadoRegistro(
                turnoID: turnoID, tipo: checkout.tipo, verificacao: .verificado,
                registradoEm: checkout.registradoEm, distanciaMetros: checkout.distanciaMetros
            )
        }
        atualizarTurnoAposPresenca(turnoID: turnoID)
        return confirmado
    }

    // MARK: Check-in por código (contrato 0.2.68)

    /// Os recursos em vigor: o que o teste definiu, ou o do cenário.
    private var recursosEfetivos: RecursosDoApp { recursosConfigurados ?? configuracao.recursos }

    /// O que o aparelho mandou que pesa como suspeito: localização simulada, salto de posição ou precisão
    /// ruim. Precisão nula não é ruim (regra do João Paulo, 08/11/2026).
    private static func sinalSuspeito(_ sinais: SinaisDoCheckin) -> Bool {
        sinais.localizacaoSimulada || sinais.saltoDePosicao || (sinais.precisaoMetros.map { $0 >= precisaoRuimNoDuble } ?? false)
    }

    /// `codigo_disponivel`: presença pendente, chave ligada e caminho do código não encerrado.
    private func comCodigoDisponivel(_ registro: ResultadoRegistro) -> ResultadoRegistro {
        let disponivel = registro.verificacao == .pendente && recursosEfetivos.checkinPorCodigo
            && !caminhoDoCodigoEncerrado.contains(registro.turnoID)
        return ResultadoRegistro(
            turnoID: registro.turnoID, tipo: registro.tipo, verificacao: registro.verificacao,
            registradoEm: registro.registradoEm, distanciaMetros: registro.distanciaMetros,
            codigoExigido: registro.codigoExigido, codigoDisponivel: disponivel
        )
    }

    private func codigoEmVigor(turnoID: UUID) -> CodigoEmitido? {
        codigosDeCheckin[turnoID].flatMap { $0.expiraEm > relogio.agora ? $0 : nil }
    }

    /// Segue `gerar_codigo_checkin` (0.2.68): quem não é da casa é `403 sem_permissao`; chave desligada,
    /// `403 recurso_desligado` sem tocar em dado; turno que não existe, `404`; sem check-in, `409
    /// checkin_pendente`; presença já verificada, `409 checkin_ja_confirmado`; caminho encerrado, `409
    /// codigo_bloqueado` (`encerrado`). Dentro da validade devolve o mesmo código; vencido, um novo. O
    /// bloqueio temporário não impede a casa de gerar, e código novo não zera as tentativas. Diferenças
    /// declaradas: a janela de 60 minutos e o bloqueio entre as partes o dublê não confere.
    public func gerarCodigoCheckin(turnoID: UUID) async throws -> CodigoDeCheckin {
        try verificarFalhaGeral()
        guard let conta, conta.perfil == .contratante else { throw erro("sem_permissao") }
        guard recursosEfetivos.checkinPorCodigo else { throw erro("sem_permissao", detalhes: "recurso_desligado") }
        guard turnos.contains(where: { $0.id == turnoID }) else { throw erro("nao_encontrado") }
        guard let checkin = checkins[turnoID] else { throw erro("checkin_pendente") }
        guard checkin.verificacao == .pendente else { throw erro("checkin_ja_confirmado") }
        guard !caminhoDoCodigoEncerrado.contains(turnoID) else { throw erro("codigo_bloqueado", detalhes: BloqueioDoCodigo.encerrado.rawValue) }
        #if DEBUG
        if let segundos = Self.segundos(de: "-FRILA_CODIGO_ABRE_EM") {
            let abre = codigoAbreEm ?? relogio.agora.addingTimeInterval(segundos)
            codigoAbreEm = abre
            if relogio.agora < abre { throw erro("fora_da_janela") }
        }
        #endif
        if cenario == .checkinPorCodigoCasaEspera { throw erro("checkin_pendente") }
        let vigente = codigoEmVigor(turnoID: turnoID) ?? {
            let emitido = CodigoEmitido(
                codigo: Self.codigosDeExemplo[codigosEmitidos % Self.codigosDeExemplo.count],
                expiraEm: relogio.agora.addingTimeInterval(Self.validadeDoCodigoDeCheckin)
            )
            codigosEmitidos += 1
            codigosDeCheckin[turnoID] = emitido
            return emitido
        }()
        let restantes = max(0, Int(vigente.expiraEm.timeIntervalSince(relogio.agora).rounded(.down)))
        return CodigoDeCheckin(turnoID: turnoID, codigo: vigente.codigo, expiraEm: vigente.expiraEm, segundosRestantes: min(restantes, 300))
    }

    /// Segue `validar_codigo_checkin` (0.2.68). Ordem das recusas: conta de contratante, `422
    /// perfil_incompativel`; chave desligada, `403 recurso_desligado` sem contar tentativa; código fora do
    /// formato de 6 dígitos, `422 campo_invalido` sem contar; turno que não existe, `404`; sem check-in,
    /// `409 checkin_pendente`; presença já verificada, `409 checkin_ja_confirmado`; caminho encerrado, `409
    /// codigo_bloqueado` (`encerrado`); bloqueio temporário em vigor, `409 codigo_bloqueado` (`temporario`).
    /// Código certo, em vigor e com `distancia_m` de até 100 m (ou nula, que o servidor marca de confiança
    /// baixa): `tipo: codigo`, verificado, uso único. Qualquer outro caso é `422 codigo_invalido` e conta
    /// como tentativa errada: a terceira já responde `temporario`, e a sexta, `encerrado`.
    public func validarCodigoCheckin(turnoID: UUID, codigo: String, distanciaMetros: Int?) async throws -> ResultadoRegistro {
        chamadasAValidarCodigo += 1
        try verificarFalhaGeral()
        guard let conta, conta.perfil == .profissional else { throw erro("perfil_incompativel") }
        guard recursosEfetivos.checkinPorCodigo else { throw erro("sem_permissao", detalhes: "recurso_desligado") }
        guard codigo.count == 6, codigo.allSatisfy({ $0.isASCII && $0.isNumber }) else { throw erro("campo_invalido", detalhes: "codigo") }
        guard turnos.contains(where: { $0.id == turnoID }) else { throw erro("nao_encontrado") }
        guard let checkin = checkins[turnoID] else { throw erro("checkin_pendente") }
        guard checkin.verificacao == .pendente else { throw erro("checkin_ja_confirmado") }
        guard !caminhoDoCodigoEncerrado.contains(turnoID) else { throw erro("codigo_bloqueado", detalhes: BloqueioDoCodigo.encerrado.rawValue) }
        if let ate = bloqueioTemporarioDoCodigoAte[turnoID], ate > relogio.agora {
            throw erro("codigo_bloqueado", detalhes: BloqueioDoCodigo.temporario.rawValue)
        }
        let perto = distanciaMetros.map { $0 <= RegraDePresenca.raioDoCodigoMetros } ?? true
        if let vigente = codigoEmVigor(turnoID: turnoID), vigente.codigo == codigo, perto {
            let validado = ResultadoRegistro(
                turnoID: turnoID, tipo: .codigo, verificacao: .verificado,
                registradoEm: checkin.registradoEm, distanciaMetros: nil
            )
            checkins[turnoID] = validado
            confirmacoesDeCheckin[turnoID] = relogio.agora
            codigosDeCheckin[turnoID] = nil
            atualizarTurnoAposPresenca(turnoID: turnoID)
            return validado
        }
        let erradas = (tentativasErradasDoCodigo[turnoID] ?? 0) + 1
        tentativasErradasDoCodigo[turnoID] = erradas
        if erradas >= 6 {
            caminhoDoCodigoEncerrado.insert(turnoID)
            throw erro("codigo_bloqueado", detalhes: BloqueioDoCodigo.encerrado.rawValue)
        }
        if erradas % 3 == 0 {
            bloqueioTemporarioDoCodigoAte[turnoID] = relogio.agora.addingTimeInterval(Self.validadeDoCodigoDeCheckin)
            throw erro("codigo_bloqueado", detalhes: BloqueioDoCodigo.temporario.rawValue)
        }
        throw erro("codigo_invalido")
    }

    /// Segue `reabrir_por_atraso` do backend (`20260928220000_alerta_de_atraso_e_reabrir_por_atraso.sql`):
    /// posição que não existe ou de outra casa é `403 sem_permissao`; reenviar devolve o mesmo
    /// resultado; posição que não está confirmada é `409 posicao_nao_cancelavel`, e com check-in o
    /// mesmo código traz `checkin_registrado`; antes dos 15 minutos, `422
    /// reabertura_antes_da_tolerancia`; a menos de 1 h do fim, marca a falta e não abre posição.
    /// Diferença declarada: o backend conta os 15 minutos do início ou da confirmação, o que for
    /// mais tarde; o dublê não guarda a hora da confirmação e conta do início.
    public func reabrirPorAtraso(posicaoID: UUID) async throws -> ResultadoCancelamento {
        try await anotar("reabrirPorAtraso", turnos.first { $0.posicaoID == posicaoID }?.id ?? posicaoID)
        try verificarFalhaGeral()
        if let gravado = reaberturasPorAtraso[posicaoID] { return gravado }
        guard let indice = turnos.firstIndex(where: { $0.posicaoID == posicaoID }) else {
            throw erro(conhecidaSemTurno(posicaoID) ? "posicao_nao_cancelavel" : "sem_permissao")
        }
        let turno = turnos[indice]
        guard checkins[turno.id] == nil, turno.checkin == nil else { throw erro("posicao_nao_cancelavel", detalhes: "checkin_registrado") }
        let agora = relogio.agora
        guard agora >= turno.vaga.periodo.inicio.addingTimeInterval(Self.toleranciaDeAtraso) else {
            throw erro("reabertura_antes_da_tolerancia")
        }
        let resultado = cancelarTurno(
            em: indice, falta: true, reabrir: agora < turno.vaga.periodo.fim.addingTimeInterval(-60 * 60),
            causa: .reaberturaPorAtraso, motivo: nil
        )
        reaberturasPorAtraso[posicaoID] = resultado
        return resultado
    }

    // MARK: Cancelamento

    /// Segue `cancelar_posicao` do backend (`20260926060100_exigir_conta_ativa_escrita.sql` e
    /// `privado.cancelar_uma_posicao`): motivo com menos de 3 caracteres é `422 campo_obrigatorio`;
    /// posição que não existe, `404`; aberta, cumprida ou com check-in, `409 posicao_nao_cancelavel`.
    /// Antes do início a vaga ganha uma posição nova; depois, sem check-in, o turno fica descoberto.
    /// Repetir pelo mesmo autor devolve o resultado
    /// original, sem repetir efeitos (0.2.35). Quem cancela é
    /// a conta do dublê: com perfil de profissional é o profissional da posição, e a menos de 24 h
    /// do início leva falta; com perfil de contratante é a casa, sem falta. O filtro de termos da
    /// diretriz 1.2 (`422 campo_invalido`, `motivo`) não é modelado.
    public func cancelarPosicao(id: UUID, motivo: String) async throws -> ResultadoCancelamento {
        try conferirSessaoEsperada()
        try await anotar("cancelarPosicao", turnos.first { $0.posicaoID == id }?.id ?? id)
        try verificarFalhaGeral()
        if cenario == .cancelarSemRede { throw ErroDaApi(codigo: .semRede) }
        try validarMotivo(motivo)
        if let original = resultadosDeCancelamento[id], original.autor == conta?.id {
            return original.resultado
        }
        guard let indice = turnos.firstIndex(where: { $0.posicaoID == id }) else {
            throw erro(conhecidaSemTurno(id) ? "posicao_nao_cancelavel" : "nao_encontrado")
        }
        let agora = relogio.agora
        let turno = turnos[indice]
        let inicio = turno.vaga.periodo.inicio
        guard turno.estado != .cumprida, checkins[turno.id] == nil, turno.checkin == nil else {
            throw erro("posicao_nao_cancelavel")
        }
        let peloProfissional = conta?.perfil == .profissional
        let causa: CausaDoCancelamento = peloProfissional ? .profissional : .estabelecimento
        let resultado = cancelarTurno(
            em: indice, falta: peloProfissional && inicio.timeIntervalSince(agora) < 24 * 60 * 60, reabrir: inicio > agora,
            causa: causa, motivo: motivo
        )
        if let autor = conta?.id { resultadosDeCancelamento[id] = (autor, resultado) }
        return resultado
    }

    /// Segue `cancelar_vaga` do backend (`20260925020000_cancelamentos.sql`): vaga que não existe
    /// ou de outra casa é `404`; iniciada, encerrada ou cancelada por outro autor é `409 vaga_encerrada`.
    /// Repetir pelo mesmo autor devolve o resultado original, sem efeitos novos (0.2.35). As posições
    /// confirmadas caem sem falta e sem reabertura, e as abertas, junto. O `422 perfil_incompativel`
    /// da conta de profissional não é modelado: o dublê não cobra RN25 fora dos cadastros.
    public func cancelarVaga(id: UUID, motivo: String) async throws -> VagaCancelada {
        try conferirSessaoEsperada()
        try await anotar("cancelarVaga", id)
        try verificarFalhaGeral()
        try validarMotivo(motivo)
        guard let indice = vagas.firstIndex(where: { $0.id == id }),
              estabelecimentos.contains(where: { $0.id == vagas[indice].estabelecimento.id }) else { throw erro("nao_encontrado") }
        let vaga = vagas[indice]
        if let original = vagasCanceladas[id], original.autor == conta?.id { return original.resultado }
        guard vaga.estado != .cancelada, vaga.estado != .encerrada,
              vaga.periodo.inicio > relogio.agora else { throw erro("vaga_encerrada") }
        var confirmadas = 0
        while let turno = turnos.firstIndex(where: { $0.vaga.id == id }) {
            _ = cancelarTurno(em: turno, falta: false, reabrir: false, causa: .estabelecimento, motivo: motivo)
            confirmadas += 1
        }
        // Como no backend, as posições abertas passam a `cancelada` e continuam no painel.
        posicoesFechadas[id, default: []] += idsDasPosicoesAbertas(vaga)
        posicoesReabertas[id] = nil
        posicoesEmUrgencia[id] = nil
        posicoesAbertasDoPainel[id] = nil
        expirarPendentes(da: id)
        vagas[indice] = Self.copia(vaga, posicoesAbertas: 0, estado: .cancelada)
        let resultado = VagaCancelada(vagaID: id, estado: .cancelada, posicoesCanceladas: vaga.posicoesAbertas + confirmadas)
        if let autor = conta?.id { vagasCanceladas[id] = (autor, resultado) }
        return resultado
    }

    // MARK: Confiança e direitos

    /// Segue `abrir_suporte` do backend (contrato 0.2.40, UC14, RF23, RN15):
    /// 1. Exige conta autenticada (401);
    /// 2. Exige conta ativa: conta suspensa recebe 403 `sem_permissao` com `details: conta_suspensa`;
    /// 3. Idempotência por `chave`: reenvio devolve o mesmo protocolo gravado e não conta no limite diário;
    /// 4. Turno precisa existir e pertencer a quem chama (como profissional ou membro da vaga): senão 404 `nao_encontrado`;
    /// 5. Limite diário: no máximo 5 chamados por dia (429 `limite_excedido`).
    public func abrirSuporte(turnoID: UUID, categoria: CategoriaSuporte, chave: UUID) async throws -> Protocolo {
        try await anotar("abrirSuporte", turnoID)
        try verificarFalhaGeral()
        guard conta != nil else { throw erro("nao_autenticado") }
        if suspensao != nil { throw erro("sem_permissao", detalhes: "conta_suspensa") }
        if let gravado = suportesPorChave[chave] { return gravado }

        let turnosPossiveis = turnos + turnosCancelados
        guard turnosPossiveis.contains(where: { $0.id == turnoID }) else {
            throw erro("nao_encontrado")
        }

        guard let hoje = DataCivil.deSaoPaulo(relogio.agora) else {
            throw erro("falha_inesperada")
        }
        let contagemHoje = chamadosDeSuportePorDia[hoje] ?? 0
        guard contagemHoje < 5 else {
            throw erro("limite_excedido")
        }

        let protocolo = try novoProtocolo(.suporte)
        suportesPorChave[chave] = protocolo
        chamadosDeSuportePorDia[hoje] = contagemHoje + 1
        return protocolo
    }

    /// Segue `denunciar` do backend (`20260929100000_denunciar_e_bloquear.sql`): a chave decide antes
    /// de qualquer validação, e reenviar devolve o mesmo protocolo; relato em branco é `422
    /// campo_obrigatorio`, e com menos de 10 caracteres, `422 campo_invalido`; alvo que não existe e
    /// turno que não é das duas partes são `404`. Denunciar a si mesmo (`422 campo_invalido`,
    /// `alvo_id`) não é modelado: a conta única do dublê é também o profissional e a casa de exemplo.
    public func denunciar(_ denuncia: Denuncia) async throws -> Protocolo {
        try verificarFalhaGeral()
        if let gravado = denunciasPorChave[denuncia.chave] { return gravado }
        try validarRelato(denuncia.relato)
        guard existe(denuncia.alvo) else { throw erro("nao_encontrado") }
        // 0.2.54: `midia_id` tem de ser a foto do próprio alvo; senão, `422 campo_invalido`. A contagem
        // por denunciante distinto, que oculta a foto na 2ª denúncia, é do servidor: o dublê tem uma conta só.
        if let midiaID = denuncia.midiaID, fotoID(de: denuncia.alvo) != midiaID {
            throw erro("campo_invalido", detalhes: "midia_id")
        }
        if let turnoID = denuncia.turnoID {
            guard let turno = (turnos + turnosCancelados).first(where: { $0.id == turnoID }) else { throw erro("nao_encontrado") }
            let casa = vagas.first { $0.id == turno.vaga.id }?.estabelecimento.id
            guard [turno.contraparte.id, perfilPublicoDeExemplo.id, casa].contains(denuncia.alvo.id) else { throw erro("nao_encontrado") }
        }
        var protocolo = try novoProtocolo(.denuncia)
        if denuncia.motivo.urgente {
            // 0.2.139: o conteúdo é obrigatório, o papel no íntimo e a representação de quem representa.
            guard let conteudo = denuncia.conteudo else { throw erro("campo_obrigatorio", detalhes: "conteudo") }
            if denuncia.motivo == .conteudoIntimo, denuncia.papel == nil { throw erro("campo_obrigatorio", detalhes: "papel") }
            if denuncia.papel == .representante, denuncia.representacao == nil {
                throw erro("campo_obrigatorio", detalhes: "representacao")
            }
            let decidirAte = protocolo.criadaEm.addingTimeInterval(denuncia.motivo == .conteudoIntimo ? 2 * 3600 : 24 * 3600)
            protocolo = Protocolo(ocorrenciaID: protocolo.ocorrenciaID, tipo: protocolo.tipo, criadaEm: protocolo.criadaEm,
                                  prazoRespostaAte: protocolo.prazoRespostaAte,
                                  conteudoOculto: conteudo != .nenhum, decidirAte: decidirAte)
        }
        denunciasPorChave[denuncia.chave] = protocolo
        denunciasRecebidas.append(denuncia)
        return protocolo
    }

    /// Segue `bloquear` do backend (`20260929100000_denunciar_e_bloquear.sql`): alvo que não existe é
    /// `404`, e bloquear de novo devolve o bloqueio que já existe. A partir daí as vagas da casa
    /// bloqueada saem da lista, e detalhe e candidatura respondem `404`. O `perfil_publico`
    /// também responde `404`, conforme o contrato 0.2.28. O alvo é do outro perfil: conta de profissional
    /// bloqueia estabelecimento, e conta de contratante, profissional; o contrário é `422
    /// campo_invalido`, com `alvo_tipo`, conferido antes de procurar o alvo.
    /// As versões da regra que chegaram junto de um bloqueio.
    public private(set) var regrasDoBloqueioRecebidas: [String] = []

    public func bloquear(_ alvo: Alvo, regraDoBloqueio: String?) async throws -> Bloqueio {
        let bloqueio = try await bloquear(alvo)
        if let regraDoBloqueio { regrasDoBloqueioRecebidas.append(regraDoBloqueio) }
        return bloqueio
    }

    public func bloquear(_ alvo: Alvo) async throws -> Bloqueio {
        try verificarFalhaGeral()
        guard let perfil = conta?.perfil, (perfil == .profissional) == (alvo.tipo == .estabelecimento) else {
            throw erro("campo_invalido", detalhes: "alvo_tipo")
        }
        guard existe(alvo) else { throw erro("nao_encontrado") }
        if let gravado = bloqueios[alvo] { return gravado }
        let bloqueio = Bloqueio(alvo: alvo, criadoEm: relogio.agora)
        bloqueios[alvo] = bloqueio
        // B-022: o servidor tira o par bloqueado da equipe de confiança; desbloquear não devolve.
        if alvo.tipo == .profissional {
            for chave in equipesDeConfianca.keys {
                equipesDeConfianca[chave]?.removeAll { $0 == alvo.id }
            }
        } else if alvo.tipo == .estabelecimento {
            if let profID = conta?.id {
                equipesDeConfianca[alvo.id]?.removeAll { $0 == profID }
            }
        }
        return bloqueio
    }

    /// Segue `listar_bloqueios` do backend (`20261105150000_listar_bloqueios_e_desbloquear.sql`):
    /// devolve os bloqueios que o chamador criou, ordenados do mais recente para o mais antigo,
    /// com o nome de exibição público e sem expor id de conta (RN10). Lista vazia quando não há bloqueios.
    public func bloqueios() async throws -> [ItemBloqueio] {
        try verificarFalhaGeral()
        guard conta != nil else { throw erro("nao_autenticado") }
        return bloqueios.values
            .sorted { $0.criadoEm > $1.criadoEm }
            .map { ItemBloqueio(alvo: $0.alvo, nome: nomeDoAlvo($0.alvo), criadoEm: $0.criadoEm) }
    }

    /// Segue `desbloquear` do backend (`20261105150000_listar_bloqueios_e_desbloquear.sql`):
    /// desfaz o bloqueio imediatamente nos dois sentidos e para a casa inteira (RF26).
    /// Idempotente: desbloquear quem já não está bloqueado devolve 200 com a data atual.
    public func desbloquear(_ alvo: Alvo) async throws -> Bloqueio {
        try verificarFalhaGeral()
        guard conta != nil else { throw erro("nao_autenticado") }
        guard let perfil = conta?.perfil, (perfil == .profissional) == (alvo.tipo == .estabelecimento) else {
            throw erro("campo_invalido", detalhes: "alvo_tipo")
        }
        guard existe(alvo) else { throw erro("nao_encontrado") }
        let removido = bloqueios.removeValue(forKey: alvo)
        let agora = relogio.agora
        return Bloqueio(alvo: alvo, criadoEm: removido?.criadoEm ?? agora)
    }

    /// Segue `situacao_da_conta` do backend (`20261001100000_suspensao_da_conta.sql`): responde
    /// também para a conta suspensa, que as outras operações recusam; sem conta é `401`.
    public func situacaoDaConta() async throws -> SituacaoDaConta {
        try verificarRede()
        guard let conta else { throw erro("nao_autenticado") }
        return SituacaoDaConta(estado: conta.estado, suspensao: suspensao)
    }

    /// Segue `contestar_suspensao` do backend (`20261001100000_suspensao_da_conta.sql`), na ordem
    /// dele: sem suspensão é `422 sem_suspensao_ativa`; relato em branco, `422 campo_obrigatorio`; com
    /// menos de 10 caracteres, `422 campo_invalido`; contestação já feita, `409 contestacao_ja_aberta`.
    /// O 409 vale também para a contestação já respondida. `situacao_da_conta` mantém o protocolo
    /// nos dois casos, sem expor o resultado da análise (0.2.36).
    public func contestarSuspensao(relato: String) async throws -> Protocolo {
        #if DEBUG
        if prenderProximoEnvio {
            prenderProximoEnvio = false
            await withCheckedContinuation { envioPreso = $0 }
            throw erro("sem_suspensao_ativa")
        }
        #endif
        try verificarRede()
        guard conta != nil else { throw erro("nao_autenticado") }
        guard let atual = suspensao else { throw erro("sem_suspensao_ativa") }
        try validarRelato(relato)
        guard atual.contestacao == nil else { throw erro("contestacao_ja_aberta") }
        let protocolo = try novoProtocolo(.contestacao)
        suspensao = Suspensao(motivo: atual.motivo, desde: atual.desde, contestacao: protocolo)
        return protocolo
    }

    private var erroExportarMeusDados: (any Error)?

    public func definirErroExportarMeusDados(_ erro: (any Error)?) {
        self.erroExportarMeusDados = erro
    }

    public func exportarMeusDados() async throws -> Data {
        chamadasAExportarMeusDados += 1
        await Task.yield()
        try verificarRede()

        if let erroExportarMeusDados {
            throw erroExportarMeusDados
        }

        if cenario == .exportarSemRede {
            throw ErroDaApi(codigo: .semRede)
        }
        if cenario == .exportarErroServidor {
            throw ErroDaApi(codigo: .desconhecido)
        }

        let agoraISO = ISO8601DateFormatter().string(from: relogio.agora)
        let jsonString = """
        {
          "gerado_em": "\(agoraISO)",
          "conta": {
            "id": "\(conta?.id.uuidString.lowercased() ?? "a0000000-0000-4000-8000-000000000001")",
            "perfil": "\(conta?.perfil.rawValue ?? "profissional")",
            "nome": "\(conta?.nome ?? "Ana")",
            "telefone": "\(conta?.telefone ?? "+5561999990001")",
            "email": "\(conta?.email ?? "ana@frila.test")",
            "nascimento": "\(conta?.nascimento.contrato ?? "1998-04-02")",
            "estado": "\(conta?.estado.rawValue ?? "ativa")"
          },
          "perfil_profissional": null,
          "estabelecimentos": [],
          "disponibilidade": [],
          "turnos": [],
          "avaliacoes_dadas": [],
          "avaliacoes_recebidas": [],
          "dispositivos": [],
          "candidaturas": [],
          "ocorrencias": [],
          "bloqueios": [],
          "notificacoes": [],
          "despachos": [],
          "equipe_confianca": [],
          "aceites_do_bloqueio": [\(regrasDoBloqueioRecebidas.map { #"{"versao":"\#($0)","aceito_em":"\#(agoraISO)"}"# }.joined(separator: ","))],
          "pedido_de_exclusao": null
        }
        """
        guard let data = jsonString.data(using: .utf8) else {
            throw ErroDaApi(codigo: .desconhecido)
        }
        return data
    }

    /// Devolve o CSV ou o PDF de exemplo de `Resources/Fixtures`, que não muda com o período: quem
    /// confere se os valores batem com os turnos gravados é o backend, com seed. O estabelecimento
    /// que não é da conta responde 403, como no contrato.
    public func exportarTurnos(_ pedido: PedidoExportacaoTurnos) async throws -> ResultadoExportacaoTurnos {
        pedidosDeExportacaoDeTurnos.append(pedido)
        await Task.yield()
        try verificarRede()
        guard conta != nil else { throw erro("nao_autenticado") }
        if cenario == .exportarSemRede { throw ErroDaApi(codigo: .semRede) }
        if cenario == .exportarErroServidor { throw ErroDaApi(codigo: .desconhecido) }
        let intervalo = pedido.instantes(agora: relogio.agora)
        guard intervalo.de <= intervalo.ate else { throw erro("campo_invalido", detalhes: "de") }
        guard intervalo.ate.timeIntervalSince(intervalo.de) <= 31 * 24 * 3600 else {
            throw erro("intervalo_maximo_excedido")
        }
        if let estabelecimentoID = pedido.estabelecimentoID, !estabelecimentos.contains(where: { $0.id == estabelecimentoID }) {
            throw erro("sem_permissao")
        }
        if cenario == .exportarIntervaloMaximoExcedido { throw erro("intervalo_maximo_excedido") }
        if cenario == .exportarTurnosSemTurnos { return .semTurnos }
        return .arquivo(try FixturesDoContrato.arquivo("exportar-turnos", extensao: pedido.formato.rawValue))
    }

    // MARK: Foto de perfil (contrato 0.2.54)

    /// A foto de exemplo dos cenários: um JPEG minúsculo em `data:`, que o `URLSession` lê sem rede.
    static let urlDaFotoDeExemplo = URL(string: "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAASABIAAD/4QBARXhpZgAATU0AKgAAAAgAAYdpAAQAAAABAAAAGgAAAAAAAqACAAQAAAABAAAAGKADAAQAAAABAAAAGAAAAAD/7QA4UGhvdG9zaG9wIDMuMAA4QklNBAQAAAAAAAA4QklNBCUAAAAAABDUHYzZjwCyBOmACZjs+EJ+/8AAEQgAGAAYAwEiAAIRAQMRAf/EAB8AAAEFAQEBAQEBAAAAAAAAAAABAgMEBQYHCAkKC//EALUQAAIBAwMCBAMFBQQEAAABfQECAwAEEQUSITFBBhNRYQcicRQygZGhCCNCscEVUtHwJDNicoIJChYXGBkaJSYnKCkqNDU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6g4SFhoeIiYqSk5SVlpeYmZqio6Slpqeoqaqys7S1tre4ubrCw8TFxsfIycrS09TV1tfY2drh4uPk5ebn6Onq8fLz9PX29/j5+v/EAB8BAAMBAQEBAQEBAQEAAAAAAAABAgMEBQYHCAkKC//EALURAAIBAgQEAwQHBQQEAAECdwABAgMRBAUhMQYSQVEHYXETIjKBCBRCkaGxwQkjM1LwFWJy0QoWJDThJfEXGBkaJicoKSo1Njc4OTpDREVGR0hJSlNUVVZXWFlaY2RlZmdoaWpzdHV2d3h5eoKDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uLj5OXm5+jp6vLz9PX29/j5+v/bAEMAAgICAgICAwICAwQDAwMEBQQEBAQFBwUFBQUFBwgHBwcHBwcICAgICAgICAoKCgoKCgsLCwsLDQ0NDQ0NDQ0NDf/bAEMBAgICAwMDBgMDBg0JBwkNDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDQ0NDf/dAAQAAv/aAAwDAQACEQMRAD8A+07O86EGvnu1/bD8JReNF8Otps/9k/aPs39recuM7tnmeTtz5Wed2/dt5254r1axvunNfJcH7KE0vjAXP9rW/wDwjn2jzjHh/tflbt3lY27Ony793vt7V+C8P/2bL2n9oO2nu7/PbrtY/pvi3CZnB0/7Oje797b5b9N7s/UGxvunNa328V5xY33Tmtb7d715samhwV8v9/Y//9DI+NfxQ1jw1b2vh3w9O1rdXsRmnuUOJEhyVUIf4SxDZYcgDjrkfII1XVBef2iLy4F1nd5/mt5ufXfndmvZv2gP+RusP+wZH/6Omrwqvi+EcHRp5XTnCKvJXb76n6t4h4+vVz2vTnJ8sHaK6LRbH6Hfsx/F/XPFi3nhLxNO15eafCtzb3TnMskAYIyyH+JkZlwx5IPPTJ+vPt3v+tfm3+yR/wAlE1P/ALAs3/pRb1+h1fn/ABVh6dDMZwpKydnb1R91whWnicshUru7Tav6M//Z")!

    /// Ids fixos, para os testes de interface acharem a foto do cenário.
    static let idDaFotoDeExemplo = UUID(uuidString: "5D0F1C2A-7B7E-4C1B-9A55-0C6B2E4F7A10")!

    private static func midiasIniciais(_ cenario: Cenario, agora: Date) -> [Midia] {
        guard cenario.daFotoDePerfil, cenario != .fotoSemFoto else { return [] }
        let enviada = agora.addingTimeInterval(-3 * 60 * 60)
        let decidida = agora.addingTimeInterval(-2 * 60 * 60)
        let id = idDaFotoDeExemplo
        switch cenario {
        case .fotoEmAnalise:
            return [Midia(id: id, estado: .emAnalise, enviadaEm: agora.addingTimeInterval(-60))]
        case .fotoAprovada, .fotoRecursoDesligado:
            return [Midia(id: id, estado: .aprovada, url: urlDaFotoDeExemplo, enviadaEm: enviada, decididaEm: decidida)]
        case .fotoRecusada:
            return [Midia(
                id: id, estado: .recusada, motivoRecusa: .textoOuDadoPessoal, podePedirNovaAnalise: true,
                enviadaEm: enviada, decididaEm: decidida
            )]
        case .fotoNaoPublicada:
            return [Midia(
                id: id, estado: .naoPublicada, motivoRecusa: .naoAnalisada, podePedirNovaAnalise: true,
                enviadaEm: enviada, decididaEm: decidida
            )]
        case .fotoOcultada:
            return [Midia(id: id, estado: .ocultada, enviadaEm: enviada, decididaEm: decidida)]
        default:
            return []
        }
    }

    private func exigirFotoDePerfilLigada() throws {
        guard configuracao.recursos.fotoDePerfil else { throw erro("sem_permissao", detalhes: "recurso_desligado") }
    }

    private func indiceDaMidia(_ id: UUID) throws -> Int {
        guard let indice = midias.firstIndex(where: { $0.id == id }) else { throw erro("nao_encontrado") }
        return indice
    }

    public func solicitarUploadMidia(_ pedido: PedidoDeUploadDeMidia) async throws -> UploadDeMidia {
        try verificarFalhaGeral()
        try exigirFotoDePerfilLigada()
        pedidosDeUploadDeMidia.append(pedido)
        guard pedido.tipo == .fotoPerfil else { throw erro("midia_invalida", detalhes: "tipo_indisponivel") }
        guard pedido.mime == LimitesDaFoto.mime else { throw erro("midia_invalida", detalhes: "formato") }
        guard pedido.bytes >= 1, pedido.bytes <= LimitesDaFoto.bytesMaximos else { throw erro("midia_invalida", detalhes: "tamanho") }
        let midia = Midia(id: UUID(), estado: .enviando, enviadaEm: relogio.agora)
        midias.append(midia)
        return UploadDeMidia(
            midiaID: midia.id,
            uploadURL: URL(string: "https://armazenamento.frila.invalid/midia-perfil/\(midia.id.uuidString.lowercased()).jpg")!,
            expiraEm: relogio.agora.addingTimeInterval(2 * 60 * 60)
        )
    }

    public func confirmarUploadMidia(id: UUID) async throws -> Midia {
        try verificarFalhaGeral()
        try exigirFotoDePerfilLigada()
        let indice = try indiceDaMidia(id)
        // Idempotente: só `enviando` vai a `em_analise`; nos outros estados devolve o atual.
        if midias[indice].estado == .enviando {
            let atual = midias[indice]
            midias[indice] = Midia(id: atual.id, estado: .emAnalise, enviadaEm: atual.enviadaEm)
        }
        return midias[indice]
    }

    public func removerMidia(id: UUID) async throws -> Midia {
        // Remover o próprio dado nunca depende do interruptor; conta suspensa ainda é recusada.
        try verificarFalhaGeral()
        let indice = try indiceDaMidia(id)
        let atual = midias[indice]
        if atual.estado != .removida {
            midias[indice] = Midia(id: atual.id, estado: .removida, enviadaEm: atual.enviadaEm, decididaEm: atual.decididaEm)
        }
        return midias[indice]
    }

    public func minhasMidias() async throws -> [Midia] {
        try verificarFalhaGeral()
        return midias
    }

    public func pedirNovaAnaliseMidia(id: UUID) async throws -> Midia {
        try verificarFalhaGeral()
        try exigirFotoDePerfilLigada()
        let indice = try indiceDaMidia(id)
        let atual = midias[indice]
        if novasAnalisesPedidas.contains(id) { return atual }
        guard atual.estado == .recusada || atual.estado == .naoPublicada else {
            throw erro("midia_indisponivel", detalhes: "estado_invalido")
        }
        guard !midiasExpurgadas.contains(id), atual.podePedirNovaAnalise else {
            throw erro("midia_indisponivel", detalhes: "expurgada")
        }
        novasAnalisesPedidas.insert(id)
        midias[indice] = Midia(id: atual.id, estado: .emAnalise, enviadaEm: atual.enviadaEm)
        return midias[indice]
    }

    /// Só para testes e previews: a decisão da análise automática, que no servidor vem depois, em segundo plano.
    public func decidirMidiaParaTeste(id: UUID, estado: EstadoMidia, motivo: MotivoRecusaMidia? = nil) throws {
        let indice = try indiceDaMidia(id)
        let atual = midias[indice]
        let recusada = estado == .recusada || estado == .naoPublicada
        midias[indice] = Midia(
            id: atual.id, estado: estado, motivoRecusa: recusada ? motivo : nil,
            podePedirNovaAnalise: recusada && !novasAnalisesPedidas.contains(id) && !midiasExpurgadas.contains(id),
            url: estado == .aprovada ? Self.urlDaFotoDeExemplo : nil,
            enviadaEm: atual.enviadaEm, decididaEm: relogio.agora
        )
    }

    /// Só para testes: o expurgo apagou o arquivo da foto recusada (`expurgada`).
    public func expurgarMidiaParaTeste(id: UUID) throws {
        let indice = try indiceDaMidia(id)
        midiasExpurgadas.insert(id)
        let atual = midias[indice]
        midias[indice] = Midia(
            id: atual.id, estado: atual.estado, motivoRecusa: atual.motivoRecusa, podePedirNovaAnalise: false,
            enviadaEm: atual.enviadaEm, decididaEm: atual.decididaEm
        )
    }

    // MARK: Aplicativo e dispositivo

    private var recursosConfigurados: RecursosDoApp?

    public func recursosDaSessao() async -> RecursosDoApp? { recursosEfetivos }

    public func definirRecursos(_ recursos: RecursosDoApp) {
        self.recursosConfigurados = recursos
    }

    public func configuracaoDoApp() async throws -> ConfiguracaoApp {
        try verificarRede()
        if cenario == .atualizacaoObrigatoria {
            return ConfiguracaoApp(
                versaoMinima: "99.0.0",
                versaoRecomendada: "99.0.0",
                mensagem: configuracao.mensagem,
                urlDaLoja: configuracao.urlDaLoja,
                recursos: configuracao.recursos
            )
        }
        if let recursosConfigurados {
            return ConfiguracaoApp(
                versaoMinima: configuracao.versaoMinima,
                versaoRecomendada: configuracao.versaoRecomendada,
                mensagem: configuracao.mensagem,
                urlDaLoja: configuracao.urlDaLoja,
                recursos: recursosConfigurados
            )
        }
        return configuracao
    }

    /// Segue `registrar_dispositivo` do backend (`20260926060100_exigir_conta_ativa_escrita.sql`): o
    /// token é único, e registrar o que era de outra conta troca o dono.
    public func registrarDispositivo(tokenFCM: String) async throws -> Dispositivo {
        try await registrarDispositivo(tokenFCM: tokenFCM, versaoApp: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.0.0")
    }

    public func registrarDispositivo(tokenFCM: String, versaoApp: String?) async throws -> Dispositivo {
        try verificarRede()
        ultimaVersaoAppRegistrada = versaoApp ?? Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.0.0"
        guard let conta else { throw erro("nao_autenticado") }
        let token = tokenFCM.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !token.isEmpty else { throw erro("campo_obrigatorio", detalhes: "token_fcm") }
        guard token.count >= Self.tamanhoMinimoDoToken else { throw erro("campo_invalido", detalhes: "token_fcm") }
        if dispositivos[token] != conta.id || vinculos[token] == nil { vinculos[token] = UUID() }
        dispositivos[token] = conta.id
        return Dispositivo(plataforma: .ios, atualizadoEm: relogio.agora, vinculoID: vinculos[token])
    }

    /// Segue `remover_dispositivo` do backend (`20260926070000_ciclo_token_push.sql`): só tira o token
    /// da conta que chamou, e o token curto ou que não estava registrado não é erro.
    public func removerDispositivo(tokenFCM: String) async throws {
        try verificarRede()
        guard let conta else { throw erro("nao_autenticado") }
        let token = tokenFCM.trimmingCharacters(in: .whitespacesAndNewlines)
        if dispositivos[token] == conta.id {
            dispositivos[token] = nil
            vinculos[token] = nil
        }
    }

    /// A conta dona do token no servidor simulado. Fica fora da porta: serve aos testes.
    public func donoDoDispositivo(tokenFCM: String) -> UUID? { dispositivos[tokenFCM] }

    /// O `vinculo_id` do token no servidor simulado. Fica fora da porta: serve aos testes.
    public func vinculoDoDispositivo(tokenFCM: String) -> UUID? { vinculos[tokenFCM] }

    /// Simula o aparelho que já estava registrado para outra conta. Fica fora da porta: o dublê tem
    /// uma conta só, e a troca de conta no mesmo iPhone precisa da outra.
    public func registrarDispositivo(tokenFCM: String, deOutraConta contaID: UUID) {
        dispositivos[tokenFCM] = contaID
        vinculos[tokenFCM] = UUID()
    }

    public func sair(tokenFCM: String?) async {
        // Como no cliente real: tira o aparelho antes de encerrar a sessão, e a falha não segura a saída.
        if let tokenFCM { try? await removerDispositivo(tokenFCM: tokenFCM) }
        sessaoAtiva = false
        DestinoGuardado.limpar()
    }

    // MARK: Telemetria (RN15, RNF08, contrato 0.2.41)

    /// Registra um evento de telemetria do dicionário fechado (RPC registrar_evento, contrato 0.2.41).
    /// Sem texto livre nem dado pessoal (RN15).
    public func registrarEvento(_ registro: RegistroDeEvento) async throws -> Bool {
        try verificarRede()
        guard conta != nil else { throw erro("nao_autenticado") }
        if let ocorridoEm = registro.ocorridoEm, ocorridoEm > relogio.agora {
            throw erro("registro_no_futuro")
        }
        if let vagaID = registro.vagaID {
            guard vagas.contains(where: { $0.id == vagaID }) else {
                throw erro("campo_invalido", detalhes: "vaga_id")
            }
        }
        if let turnoID = registro.turnoID {
            guard turnos.contains(where: { $0.id == turnoID }) else {
                throw erro("campo_invalido", detalhes: "turno_id")
            }
        }
        eventosRegistrados.append(registro)
        return true
    }

    public func limparEventosRegistrados() {
        eventosRegistrados.removeAll()
    }

    // MARK: Moderação

    /// Ocultar e reexibir uma vaga (contrato 0.2.23). Fica fora da porta `ApiCliente` de propósito:
    /// no backend é operação da Equipe Frila pela chave de serviço. Aqui serve aos testes e às prévias.
    public func moderar(vagaID: UUID, oculta: Bool) {
        guard let indice = vagas.firstIndex(where: { $0.id == vagaID }) else { return }
        vagas[indice] = Self.copia(vagas[indice], oculta: oculta)
    }

    /// Para testes: altera o estabelecimento da vaga para simular uma vaga pertencente a outra casa.
    public func alterarEstabelecimento(vagaID: UUID, estabelecimentoID: UUID) {
        guard let indice = vagas.firstIndex(where: { $0.id == vagaID }) else { return }
        let original = vagas[indice]
        let outroEstab = PerfilPublico(
            id: estabelecimentoID, tipo: .estabelecimento, nome: "Outro Estabelecimento",
            funcoes: [], reputacao: original.estabelecimento.reputacao
        )
        vagas[indice] = Self.copia(original, estabelecimento: outroEstab)
    }

    // MARK: Modo seleção, fora da porta

    /// Outro profissional se candidata à vaga de seleção. Fica fora da porta `ApiCliente`: o dublê
    /// simula uma conta só, e os candidatos entre os quais a casa escolhe são de outras. Vale o que
    /// vale para `candidatar`: vaga de seleção, publicada e a mais de 24 h do início.
    @discardableResult
    public func receberCandidatura(vagaID: UUID, de profissional: PerfilPublico) throws -> UUID {
        guard let vaga = vagas.first(where: { $0.id == vagaID }), vaga.modo == .selecao else { throw erro("nao_encontrado") }
        guard vaga.estado != .preenchida else { throw erro("posicao_ja_preenchida") }
        let agora = relogio.agora
        guard vaga.estado == .publicada, agora < vaga.periodo.inicio.addingTimeInterval(-Self.antecedenciaDaSelecao) else {
            throw erro("vaga_encerrada")
        }
        let id = UUID()
        candidaturas.append(CandidaturaGuardada(
            id: id, vagaID: vagaID, profissional: profissional, daConta: false, estado: .pendente, criadaEm: agora
        ))
        return id
    }

    /// O fechamento automático de `privado.fechar_selecoes` (RN24), que no backend é um job a cada
    /// minuto e fica fora da API: a 24 h do início, a vaga de seleção ainda publicada fecha. As
    /// pendentes passam a `expirada`, as posições abertas a `cancelada`, e a vaga vai a `encerrada`
    /// quando ninguém foi escolhido, ou a `preenchida` quando alguma posição foi. A posição reposta
    /// em urgência (0.2.38, D4 e D5) fica aberta, e a vaga segue `publicada` por causa dela. Devolve
    /// quantas vagas fechou, cada uma contada uma vez.
    @discardableResult
    public func fecharSelecoes() -> Int {
        let agora = relogio.agora
        var fechadas = 0
        for indice in vagas.indices {
            let vaga = vagas[indice]
            guard vaga.modo == .selecao, vaga.estado == .publicada,
                  vaga.periodo.inicio.addingTimeInterval(-Self.antecedenciaDaSelecao) <= agora else { continue }
            expirarPendentes(da: vaga.id)
            let emUrgencia = posicoesEmUrgencia[vaga.id] ?? []
            let abertas = idsDasPosicoesAbertas(vaga)
            posicoesFechadas[vaga.id, default: []] += abertas.filter { !emUrgencia.contains($0) }
            posicoesReabertas[vaga.id] = (posicoesReabertas[vaga.id] ?? []).filter { emUrgencia.contains($0) }
            posicoesAbertasDoPainel[vaga.id] = nil
            let restantes = abertas.count { emUrgencia.contains($0) }
            if restantes == 0 {
                let escolhida = turnos.contains { $0.vaga.id == vaga.id }
                vagas[indice] = Self.copia(vaga, posicoesAbertas: 0, estado: escolhida ? .preenchida : .encerrada)
                fechadas += 1
            } else {
                // A posição reposta em urgência segura a vaga em `publicada`: o fechamento só
                // expira os pendentes e cancela as outras abertas, e não conta a vaga como fechada.
                vagas[indice] = Self.comPosicoesAbertas(restantes, em: vaga)
            }
        }
        return fechadas
    }

    // MARK: Apoio

    /// A escrita de `escolher_candidato` depois das recusas: confirma o candidato numa posição
    /// aberta, cria o turno e, se era a última posição, enche a vaga e recusa quem ainda esperava.
    private func confirmarEscolha(candidatura indice: Int, vaga daVaga: Int) -> ResultadoConfirmacao {
        let vaga = vagas[daVaga]
        let escolhida = candidaturas[indice]
        // A resposta não traz contato (0.2.122): o Frila não troca contato entre as partes.
        let posicaoID = ocuparPosicaoAberta(vaga.id)
        let turno = Turno(
            id: UUID(), posicaoID: posicaoID, vaga: vaga.resumo,
            contraparte: escolhida.daConta ? vaga.estabelecimento : escolhida.profissional,
            verificacao: .pendente, valorAcordado: vaga.valor, podeAvaliar: false
        )
        turnos.append(turno)
        if !escolhida.daConta {
            profissionaisEscolhidos[turno.id] = escolhida.profissional
        }
        candidaturas[indice].estado = .aceita
        candidaturas[indice].turnoID = turno.id
        vagas[daVaga] = Self.comPosicoesAbertas(vaga.posicoesAbertas - 1, em: vaga)
        if vagas[daVaga].posicoesAbertas == 0 {
            for outra in candidaturas.indices where candidaturas[outra].vagaID == vaga.id && candidaturas[outra].estado == .pendente {
                candidaturas[outra].estado = .recusada
            }
        }
        return ResultadoConfirmacao(posicaoID: posicaoID, turnoID: turno.id)
    }

    /// As posições abertas da vaga, primeiro as que um cancelamento abriu. Gera e guarda os ids
    /// que faltam, para o painel mostrar os mesmos a cada leitura.
    private func idsDasPosicoesAbertas(_ vaga: Vaga) -> [UUID] {
        let reabertas = posicoesReabertas[vaga.id] ?? []
        var outras = posicoesAbertasDoPainel[vaga.id] ?? []
        let faltam = max(0, vaga.posicoesAbertas - reabertas.count)
        if outras.count > faltam { outras.removeLast(outras.count - faltam) }
        while outras.count < faltam { outras.append(UUID()) }
        posicoesAbertasDoPainel[vaga.id] = outras
        return Array((reabertas + outras).prefix(vaga.posicoesAbertas))
    }

    /// A primeira posição aberta da vaga que foi reposta em urgência (0.2.38), se houver.
    private func posicaoEmUrgenciaAberta(_ vagaID: UUID) -> UUID? {
        guard let emUrgencia = posicoesEmUrgencia[vagaID] else { return nil }
        return (posicoesReabertas[vagaID] ?? []).first { emUrgencia.contains($0) }
    }

    /// Ocupa uma posição aberta da vaga: a reposta em urgência primeiro, depois a reaberta, depois
    /// a que o painel já mostrava.
    private func ocuparPosicaoAberta(_ vagaID: UUID) -> UUID {
        if let id = posicaoEmUrgenciaAberta(vagaID) {
            posicoesReabertas[vagaID]?.removeAll { $0 == id }
            posicoesEmUrgencia[vagaID]?.remove(id)
            return id
        }
        if var reabertas = posicoesReabertas[vagaID], !reabertas.isEmpty {
            let id = reabertas.removeFirst()
            posicoesReabertas[vagaID] = reabertas
            return id
        }
        if var outras = posicoesAbertasDoPainel[vagaID], !outras.isEmpty {
            let id = outras.removeFirst()
            posicoesAbertasDoPainel[vagaID] = outras
            return id
        }
        return UUID()
    }

    /// O gatilho `vaga_fechada_expira_candidaturas` do backend: vaga cancelada ou encerrada expira
    /// as candidaturas que ainda esperavam.
    private func expirarPendentes(da vagaID: UUID) {
        for indice in candidaturas.indices where candidaturas[indice].vagaID == vagaID && candidaturas[indice].estado == .pendente {
            candidaturas[indice].estado = .expirada
        }
    }

    private func candidaturaDaConta(na vagaID: UUID) -> CandidaturaGuardada? {
        candidaturas.first { $0.vagaID == vagaID && $0.daConta }
    }

    /// O profissional que o painel mostra na posição: o candidato que a casa escolheu, ou o de exemplo.
    private func profissionalDo(_ turno: Turno) -> PerfilPublico {
        profissionaisEscolhidos[turno.id] ?? perfilPublicoDeExemplo
    }

    private func candidatura(_ guardada: CandidaturaGuardada, em vaga: Vaga) -> Candidatura {
        let turnoID = cenario.isServidorAntigo ? nil : guardada.turnoID
        return Candidatura(id: guardada.id, vaga: vaga.resumo, estado: guardada.estado, criadaEm: guardada.criadaEm, turnoID: turnoID)
    }

    /// O contrato pede `token_fcm` com pelo menos 20 caracteres.
    private static let tamanhoMinimoDoToken = 20

    /// RN24: a vaga de seleção fecha 24 horas antes do início.
    private static let antecedenciaDaSelecao: TimeInterval = 24 * 60 * 60

    /// D06: aos 15 minutos do início sem check-in a posição está em atraso e pode ser reaberta.
    private static let toleranciaDeAtraso: TimeInterval = 15 * 60

    /// O que `privado.cancelar_uma_posicao` faz: a posição cancelada guarda de quem era, e a vaga,
    /// quando reabre, ganha uma posição nova e volta a `publicada`.
    private func cancelarTurno(
        em indice: Int, falta: Bool, reabrir: Bool,
        causa: CausaDoCancelamento = .outro, motivo: String? = nil
    ) -> ResultadoCancelamento {
        let turno = turnos.remove(at: indice)
        let agora = relogio.agora
        cancelamentosPorPosicao[turno.posicaoID] = CancelamentoDaPosicao(
            causa: causa, falta: falta, motivo: motivo, canceladaEm: agora
        )
        // A presença que ainda esperava prova fica `nao_verificado`.
        let verificacao = checkins[turno.id]?.verificacao ?? turno.verificacao
        turnosCancelados.append(Turno(
            id: turno.id, posicaoID: turno.posicaoID, vaga: turno.vaga, contraparte: turno.contraparte,
            contatoVisivelAte: turno.contatoVisivelAte, aCaminhoEm: turno.aCaminhoEm, checkin: turno.checkin,
            checkout: turno.checkout, verificacao: verificacao == .pendente ? .naoVerificado : verificacao,
            valorAcordado: turno.valorAcordado, podeAvaliar: false,
            estado: .cancelada, avaliacao: avaliacoes[turno.id], avaliacaoInformada: true,
            cancelamento: CancelamentoDoTurno(causa: causa, falta: falta, canceladaEm: relogio.agora)
        ))
        var nova: UUID?
        if reabrir, let daVaga = vagas.firstIndex(where: { $0.id == turno.vaga.id }) {
            let vaga = vagas[daVaga]
            let id = UUID()
            nova = id
            posicoesReabertas[vaga.id, default: []].append(id)
            // Contrato 0.2.38 (D4 e D5): na vaga de seleção, a posição que volta a abrir a 24 h ou
            // menos do início é reposta em urgência; a mais de 24 h volta a ser seleção. A
            // reabertura por atraso vem sempre depois do início, portanto é sempre urgência.
            if vaga.modo == .selecao, vaga.periodo.inicio.timeIntervalSince(agora) <= Self.antecedenciaDaSelecao {
                posicoesEmUrgencia[vaga.id, default: []].insert(id)
            }
            if causa == .reaberturaPorAtraso { posicoesReabertasPorAtraso.insert(id) }
            vagas[daVaga] = Self.copia(
                vaga, posicoesAbertas: vaga.posicoesAbertas + 1, estado: vaga.estado == .preenchida ? .publicada : vaga.estado
            )
        }
        // `reaberta` só é verdadeiro quando a posição de fato voltou à fila (0.2.38): aqui, sempre
        // que `nova` existe, porque a reposta em urgência não é cancelada pelo fechamento das 24 h.
        return ResultadoCancelamento(posicaoID: turno.posicaoID, falta: falta, reaberta: nova != nil, novaPosicaoID: nova)
    }

    /// Posição que o dublê conhece e que não tem turno confirmado: já cancelada, ou aberta por uma reabertura.
    private func conhecidaSemTurno(_ posicaoID: UUID) -> Bool {
        turnosCancelados.contains { $0.posicaoID == posicaoID }
            || posicoesReabertas.values.contains { $0.contains(posicaoID) }
            || posicoesAbertasDoPainel.values.contains { $0.contains(posicaoID) }
            || posicoesFechadas.values.contains { $0.contains(posicaoID) }
    }

    private func validarMotivo(_ motivo: String) throws {
        guard motivo.trimmingCharacters(in: .whitespacesAndNewlines).count >= 3 else { throw erro("campo_obrigatorio", detalhes: "motivo") }
    }

    private func validarRelato(_ relato: String) throws {
        let limpo = relato.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !limpo.isEmpty else { throw erro("campo_obrigatorio", detalhes: "relato") }
        guard limpo.count >= 10 else { throw erro("campo_invalido", detalhes: "relato") }
    }

    /// O `foto_id` que o perfil público do alvo mostra, quando mostra.
    private func fotoID(de alvo: Alvo) -> UUID? {
        guard alvo.tipo == .profissional else { return nil }
        if alvo.id == perfilPublicoDeExemplo.id { return perfilPublicoDeExemplo.fotoID }
        return candidaturas.first { $0.profissional.id == alvo.id }?.profissional.fotoID
    }

    /// O perfil do Bruno (`candidatos.json`): a candidatura dele é a `70000000-…-0002`.
    static let candidatoComFotoID = UUID(uuidString: "80000000-0000-0000-0000-000000000002")!
    static let fotoDoCandidatoID = UUID(uuidString: "5d0f1c2a-7b7e-4c1b-9a55-0c6b2e4f7a10")!

    /// O mesmo perfil, com a foto aprovada de exemplo (`denuncia-de-foto`).
    static func comFoto(_ p: PerfilPublico) -> PerfilPublico {
        PerfilPublico(id: p.id, tipo: p.tipo, nome: p.nome, funcoes: p.funcoes, reputacao: p.reputacao,
                      fotoURL: urlDaFotoDeExemplo, fotoID: fotoDoCandidatoID, apresentacao: p.apresentacao,
                      experienciaFaixa: p.experienciaFaixa, ondeTrabalhei: p.ondeTrabalhei, cursos: p.cursos,
                      idiomas: p.idiomas, servicos: p.servicos, regioes: p.regioes, atendeTodoDF: p.atendeTodoDF,
                      noFrilaDesde: p.noFrilaDesde)
    }

    /// O profissional de exemplo, que o painel mostra nas posições, ou uma casa que o dublê conhece.
    private func existe(_ alvo: Alvo) -> Bool {
        switch alvo.tipo {
        case .profissional:
            alvo.id == perfilPublicoDeExemplo.id
            || candidaturas.contains { $0.profissional.id == alvo.id }
            || equipesDeConfianca.values.contains { $0.contains(alvo.id) }
            || profissionalNaBusca(alvo.id) != nil
        case .estabelecimento:
            estabelecimentos.contains { $0.id == alvo.id } || vagas.contains { $0.estabelecimento.id == alvo.id }
        }
    }

    private func nomeDoAlvo(_ alvo: Alvo) -> String {
        switch alvo.tipo {
        case .profissional:
            if alvo.id == perfilPublicoDeExemplo.id { return perfilPublicoDeExemplo.nome }
            if let c = candidaturas.first(where: { $0.profissional.id == alvo.id }) { return c.profissional.nome }
            if let t = turnos.first(where: { $0.contraparte.id == alvo.id }) { return t.contraparte.nome }
            if let daBusca = profissionalNaBusca(alvo.id) { return perfilPublicoDaBusca(daBusca).nome }
            return "Profissional"
        case .estabelecimento:
            if let e = estabelecimentos.first(where: { $0.id == alvo.id }) { return e.nome }
            if let v = vagas.first(where: { $0.estabelecimento.id == alvo.id }) { return v.estabelecimento.nome }
            if let t = turnos.first(where: { $0.contraparte.id == alvo.id }) { return t.contraparte.nome }
            return "Estabelecimento"
        }
    }

    private func bloqueada(_ vaga: Vaga) -> Bool {
        bloqueios[Alvo(vaga.estabelecimento)] != nil
    }

    private func novoProtocolo(_ tipo: TipoDeProtocolo) throws -> Protocolo {
        let agora = relogio.agora
        guard let prazo = Self.prazoDeResposta(agora) else { throw ErroDaApi(codigo: .respostaInvalida) }
        return Protocolo(ocorrenciaID: UUID(), tipo: tipo, criadaEm: agora, prazoRespostaAte: prazo)
    }

    /// `privado.prazo_de_resposta` do backend: o quinto dia útil (segunda a sexta) contado do dia
    /// seguinte ao registro, no dia de São Paulo, sem calendário de feriados.
    private static func prazoDeResposta(_ instante: Date) -> DataCivil? {
        var calendario = Calendar(identifier: .gregorian)
        guard let fuso = TimeZone(identifier: "America/Sao_Paulo") else { return nil }
        calendario.timeZone = fuso
        var uteis = 0
        for dias in 1...14 {
            guard let dia = calendario.date(byAdding: .day, value: dias, to: instante) else { return nil }
            if calendario.isDateInWeekend(dia) { continue }
            uteis += 1
            if uteis == 5 { return DataCivil.deSaoPaulo(dia) }
        }
        return nil
    }

    /// O que os dois registros validam depois da idempotência, na ordem do backend
    /// (`privado.exigir_janela`). Diferenças declaradas: o backend tolera até 2 minutos no futuro
    /// e o dublê recusa qualquer instante no futuro; o backend é mais restritivo na janela do turno
    /// (`fora_da_janela` fora de início − 60 min até o fim), que o dublê não confere, então o
    /// dublê aceita registros que o backend recusaria; a exceção de janela da conta de
    /// demonstração também não é modelada.
    private func validarRegistro(distanciaMetros: Int?, registradoEm: Date) throws {
        guard registradoEm <= relogio.agora else { throw erro("registro_no_futuro") }
        if let distanciaMetros, distanciaMetros < 0 { throw erro("campo_invalido", detalhes: "distancia_m") }
    }

    private func doCatalogo(_ ids: [UUID]) throws -> [Funcao] {
        try ids.map { id in
            guard let funcao = catalogo.first(where: { $0.id == id }) else { throw erro("campo_invalido", detalhes: "funcoes") }
            return funcao
        }
    }

    private func perfilDo(_ estabelecimento: Estabelecimento) -> PerfilPublico {
        vagas.map(\.estabelecimento).first { $0.id == estabelecimento.id }
            ?? PerfilPublico(
                id: estabelecimento.id, tipo: .estabelecimento, nome: estabelecimento.nome,
                reputacao: Reputacao(positivas: 0, total: 0, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)
            )
    }

    /// Como o cliente real: com sessão esperada anotada, o pedido só vale nela.
    private func conferirSessaoEsperada() throws {
        if let esperada = SessaoDaAcao.esperada, sessaoDaAcao() != .aberta(esperada) { throw SessaoDaAcaoRecusada() }
    }

    private func verificarRede() throws {
        if cenario == .semRede || redeCaida { throw ErroDaApi(codigo: .semRede) }
    }

    /// Derruba e devolve a rede no meio de um teste (o cenário `.semRede` é fixo desde a criação).
    public func definirRedeCaida(_ caida: Bool) { redeCaida = caida }

    #if DEBUG
    /// O que muda no servidor enquanto a pessoa está fora do app, para os testes de tela da conta suspensa.
    public enum MudancaForaDoApp: String, Sendable {
        /// Suspende quem já está dentro do app; quem percebe é a guarda (`GuardaDeDocumento`).
        case suspensa
        case reativada
        /// Uma suspensão diferente da que a pessoa estava vendo.
        case outra
        case semRede = "sem-rede"
        /// Responde o envio de contestação que `-FRILA_ENVIO_PRESO` deixou esperando: a suspensão já não existia.
        case soltarEnvio = "soltar-envio"
        /// O aviso (push) sobre a situação da conta. Quem o entrega é o app, não o dublê.
        case aviso
    }

    /// O envio de contestação que espera o teste mandar responder.
    private var envioPreso: CheckedContinuation<Void, Never>?
    private var prenderProximoEnvio = ProcessInfo.processInfo.arguments.contains("-FRILA_ENVIO_PRESO")

    public func mudarForaDoApp(_ mudanca: MudancaForaDoApp) {
        switch mudanca {
        case .suspensa:
            mudarEstadoDaConta(.suspensa, motivo: "Denúncia grave confirmada pela Equipe Frila")
            // A guarda só pergunta a situação com o documento obrigatório ligado.
            let atual = recursosEfetivos
            recursosConfigurados = RecursosDoApp(
                fotoDePerfil: atual.fotoDePerfil, chamadaDireta: atual.chamadaDireta, perfilRico: atual.perfilRico,
                checkinPorCodigo: atual.checkinPorCodigo, buscaProfissionais: atual.buscaProfissionais,
                documentoProfissionalObrigatorio: true, valorSugerido: atual.valorSugerido,
                denunciaUrgente: atual.denunciaUrgente, aceiteDoBloqueio: atual.aceiteDoBloqueio,
                cancelarConvite: atual.cancelarConvite)
        case .reativada: mudarEstadoDaConta(.ativa, motivo: nil)
        case .outra: mudarEstadoDaConta(.suspensa, motivo: "Outra denúncia confirmada pela Equipe Frila")
        case .semRede: redeCaida = true
        case .aviso: break
        case .soltarEnvio:
            envioPreso?.resume()
            envioPreso = nil
        }
    }

    private func mudarEstadoDaConta(_ estado: EstadoConta, motivo: String?) {
        if let atual = conta {
            conta = Conta(id: atual.id, perfil: atual.perfil, nome: atual.nome, telefone: atual.telefone, email: atual.email,
                          nascimento: atual.nascimento, estado: estado)
        }
        suspensao = motivo.map { Suspensao(motivo: $0, desde: relogio.agora, contestacao: nil) }
    }
    #endif

    private func verificarFalhaGeral() throws {
        try verificarRede()
        if cenario == .contaSuspensa || cenario == .contestacaoRespondida, conta?.estado != .ativa {
            throw erro("sem_permissao", detalhes: "conta_suspensa")
        }
    }

    /// Erro montado a partir do envelope em `erros.json`, como o cliente real recebe.
    private func erro(_ codigo: String, detalhes: String? = nil) -> ErroDaApi {
        let envelope = envelopes.values.first { $0.code == codigo && (detalhes == nil || $0.details == detalhes) } ?? envelopes[codigo]
        return DecodificadorErroAPI.mapear(codigo: envelope?.code ?? codigo, detalhes: detalhes ?? envelope?.details)
    }

    /// A chamada aberta do cenário `chamada-recebida`.
    public static let chamadaRecebidaID = UUID(uuidString: "c2000000-0000-0000-0000-000000000001")!

    /// Uma vaga direta da casa (`origem = chamada_direta`, `urgencia`, uma posição), como a que
    /// `chamar_profissional` cria, com o mesmo trabalho da vaga de exemplo.
    private static func vagaDireta(de vaga: Vaga, id: UUID, inicio: Date, agora: Date) throws -> Vaga {
        let duracao = vaga.periodo.fim.timeIntervalSince(vaga.periodo.inicio)
        return Vaga(id: id, estabelecimento: vaga.estabelecimento, funcao: vaga.funcao,
                    periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(duracao)),
                    local: vaga.local, regiaoAdministrativa: vaga.regiaoAdministrativa, ponto: vaga.ponto,
                    valor: vaga.valor, posicoes: 1, posicoesAbertas: 1, inclusos: vaga.inclusos,
                    responsavelLocal: vaga.responsavelLocal, modo: .urgencia, estado: .publicada,
                    publicadoEm: agora, origem: .chamadaDireta)
    }

    private static func noFuturo(_ vaga: Vaga, agora: Date, inicioEm: TimeInterval = 24 * 60 * 60) throws -> Vaga {
        let inicio = agora.addingTimeInterval(inicioEm)
        let periodo = try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(vaga.periodo.fim.timeIntervalSince(vaga.periodo.inicio)))
        return copia(vaga, periodo: periodo, publicadoEm: agora)
    }

    private static func comPosicoesAbertas(_ abertas: Int, em vaga: Vaga) -> Vaga {
        copia(vaga, posicoesAbertas: abertas, estado: abertas == 0 ? .preenchida : vaga.estado)
    }

    /// A vaga com o que o dublê muda nela; o que não vier fica como está.
    private static func copia(
        _ vaga: Vaga, estabelecimento: PerfilPublico? = nil, periodo: Periodo? = nil, posicoes: Int? = nil, posicoesAbertas: Int? = nil, modo: ModoPreenchimento? = nil,
        estado: EstadoVaga? = nil, oculta: Bool? = nil, publicadoEm: Date? = nil
    ) -> Vaga {
        Vaga(
            id: vaga.id, estabelecimento: estabelecimento ?? vaga.estabelecimento, funcao: vaga.funcao, periodo: periodo ?? vaga.periodo,
            local: vaga.local, regiaoAdministrativa: vaga.regiaoAdministrativa, ponto: vaga.ponto, distanciaKm: vaga.distanciaKm,
            valor: vaga.valor, posicoes: posicoes ?? vaga.posicoes, posicoesAbertas: posicoesAbertas ?? vaga.posicoesAbertas,
            inclusos: vaga.inclusos, responsavelLocal: vaga.responsavelLocal, traje: vaga.traje,
            participaRateio: vaga.participaRateio, observacoes: vaga.observacoes, modo: modo ?? vaga.modo,
            estado: estado ?? vaga.estado, oculta: oculta ?? vaga.oculta, publicadoEm: publicadoEm ?? vaga.publicadoEm, origem: vaga.origem, vagaOrigemId: vaga.vagaOrigemId,
            enderecoLiberado: vaga.enderecoLiberado
        )
    }

    // MARK: Busca de profissionais (contrato 0.2.88)

    /// Um profissional como o servidor o vê para a busca: preferências, serviços, regiões, grade e o
    /// que as regras da busca conferem. Os testes montam os casos com `definirProfissionaisNaBusca`.
    public struct ProfissionalSimuladoNaBusca: Sendable {
        public var id: UUID
        /// O nome inteiro; a casa sem vínculo só vê o primeiro nome e a inicial.
        public var nomeCompleto: String
        public var servicos: [ServicoNoPerfil]
        public var regioes: [Int]
        public var atendeTodoDF: Bool
        public var aceitaChamadas: Bool
        /// Dia final da pausa (inclusive), como `pausado_ate`.
        public var pausadoAte: Date?
        public var suspenso: Bool
        public var aceitaDe: QuemPodeChamar
        public var antecedenciaMinimaH: Int
        public var distanciaFaixa: FaixaDistancia
        /// Grade semanal em America/Sao_Paulo.
        public var grade: [JanelaDeDisponibilidade]
        public var aparelhoAtualizado: Bool
        public var reputacao: Reputacao
        /// Chamadas abertas de outras casas, que o dublê não guarda (o teto é 5, CD-B10).
        public var chamadasAbertasDeOutrasCasas: Int
        /// `par_em_pausa` ou `par_bloqueado_temporariamente` com a casa (RN33, RN34).
        public var emPausaComACasa: Bool
        /// Turnos confirmados: não tiram ninguém da busca nem mudam o selo (0.2.88).
        public var turnosConfirmados: [Periodo]
        /// A foto aprovada, se houver (0.2.90): o cartão e o perfil público só a levam com `foto_de_perfil` ligado.
        public var fotoID: UUID?

        public init(id: UUID = UUID(), nomeCompleto: String, servicos: [ServicoNoPerfil], regioes: [Int] = [1],
                    atendeTodoDF: Bool = false, aceitaChamadas: Bool = true, pausadoAte: Date? = nil,
                    suspenso: Bool = false, aceitaDe: QuemPodeChamar = .todos, antecedenciaMinimaH: Int = 2,
                    distanciaFaixa: FaixaDistancia = .ate5km, grade: [JanelaDeDisponibilidade] = [],
                    aparelhoAtualizado: Bool = true,
                    reputacao: Reputacao = Reputacao(positivas: 0, total: 0, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0),
                    chamadasAbertasDeOutrasCasas: Int = 0, emPausaComACasa: Bool = false, turnosConfirmados: [Periodo] = [],
                    fotoID: UUID? = nil) {
            self.id = id; self.nomeCompleto = nomeCompleto; self.servicos = servicos; self.regioes = regioes
            self.atendeTodoDF = atendeTodoDF; self.aceitaChamadas = aceitaChamadas; self.pausadoAte = pausadoAte
            self.suspenso = suspenso; self.aceitaDe = aceitaDe; self.antecedenciaMinimaH = antecedenciaMinimaH
            self.distanciaFaixa = distanciaFaixa; self.grade = grade; self.aparelhoAtualizado = aparelhoAtualizado
            self.reputacao = reputacao; self.chamadasAbertasDeOutrasCasas = chamadasAbertasDeOutrasCasas
            self.emPausaComACasa = emPausaComACasa; self.turnosConfirmados = turnosConfirmados; self.fotoID = fotoID
        }
    }

    /// Buscas por hora por conta antes do `429 limite_excedido` (CD-B08).
    public static let limiteDeBuscasPorHora = 60

    private var profissionaisNaBuscaGuardados: [ProfissionalSimuladoNaBusca]?
    /// Instantes das buscas que contaram (as primeiras páginas), para o limite por hora.
    private var buscasQueContaram: [Date] = []
    /// Os filtros que a busca recebeu, na ordem: os testes conferem o que chegou.
    public private(set) var buscasRecebidas: [FiltroBuscaProfissionais] = []

    /// Troca quem está na busca (os testes montam cada regra com os seus casos).
    public func definirProfissionaisNaBusca(_ profissionais: [ProfissionalSimuladoNaBusca]) {
        profissionaisNaBuscaGuardados = profissionais
    }

    /// Quem está na busca: o que o teste definiu, ou os de exemplo do cenário.
    private var profissionaisNaBusca: [ProfissionalSimuladoNaBusca] {
        if let profissionaisNaBuscaGuardados { return profissionaisNaBuscaGuardados }
        let exemplo = cenario.deBusca ? Self.profissionaisNaBuscaDeExemplo(catalogo: catalogo, agora: relogio.agora) : []
        profissionaisNaBuscaGuardados = exemplo
        return exemplo
    }

    private func profissionalNaBusca(_ id: UUID) -> ProfissionalSimuladoNaBusca? {
        profissionaisNaBusca.first { $0.id == id }
    }

    public func buscarProfissionais(_ filtro: FiltroBuscaProfissionais, cursor: String?, limite: Int?) async throws -> PaginaBuscaProfissionais {
        buscasRecebidas.append(filtro)
        try verificarRede()
        guard let conta else { throw erro("nao_autenticado") }
        guard conta.perfil == .contratante else { throw erro("sem_permissao") }
        guard conta.estado != .suspensa, suspensao == nil, cenario != .contaSuspensa else {
            throw erro("sem_permissao", detalhes: "conta_suspensa")
        }
        guard recursosEfetivos.buscaProfissionais else { throw erro("sem_permissao", detalhes: "recurso_desligado") }
        guard let casa = estabelecimentos.first(where: { $0.id == filtro.estabelecimentoID }) else { throw erro("sem_permissao") }
        // Depois das três recusas acima (0.2.90): sem os Termos 1.1 aceitos, o app pede o aceite e repete a busca.
        guard VersaoDosTermos.atendeABusca(termosAceitos) else { throw erro("sem_permissao", detalhes: "termos_pendentes") }
        if let limite, !(1...FiltroBuscaProfissionais.limiteDaPagina).contains(limite) { throw erro("campo_invalido", detalhes: "limite") }
        guard catalogo.contains(where: { $0.id == filtro.funcaoID }) else { throw erro("campo_invalido", detalhes: "funcao_id") }
        let regiaoID: Int
        if let pedida = filtro.regiaoID {
            guard regioesAdministrativasCadastradas.contains(where: { $0.id == pedida && $0.ativo != false }) else {
                throw erro("campo_invalido", detalhes: "regiao_id")
            }
            regiaoID = pedida
        } else {
            guard let daCasa = regioesAdministrativasCadastradas.first(where: { $0.nome == casa.regiaoAdministrativa }) else {
                throw erro("campo_obrigatorio", detalhes: "regiao_id")
            }
            regiaoID = daCasa.id
        }
        if let horario = filtro.horario, horario.inicio < relogio.agora { throw erro("campo_invalido", detalhes: "inicio_em") }

        let dia = Self.diaEmBrasilia(relogio.agora)
        let assinatura = Self.assinatura(filtro, regiaoID: regiaoID)
        let inicio: Int
        if let cursor {
            // O cursor não conta como busca nova; de outra busca, de outro dia ou adulterado é 422.
            guard let deslocamento = Self.lerCursor(cursor, assinatura: assinatura, dia: dia) else {
                throw erro("cursor_invalido")
            }
            inicio = deslocamento
        } else {
            let umaHoraAtras = relogio.agora.addingTimeInterval(-3600)
            buscasQueContaram.removeAll { $0 <= umaHoraAtras }
            guard buscasQueContaram.count < Self.limiteDeBuscasPorHora else { throw erro("limite_excedido") }
            buscasQueContaram.append(relogio.agora)
            inicio = 0
        }

        let todos = Array(resultadosDaBusca(filtro, regiaoID: regiaoID, casa: casa, conta: conta, dia: dia)
            .prefix(FiltroBuscaProfissionais.maximoDeResultados))
        let tamanho = limite ?? FiltroBuscaProfissionais.limiteDaPagina
        let fim = min(inicio + tamanho, todos.count)
        let itens = inicio < fim ? Array(todos[inicio..<fim]) : []
        let proximo = fim < todos.count ? Self.cursor(assinatura: assinatura, dia: dia, deslocamento: fim) : nil
        return PaginaBuscaProfissionais(itens: itens, proximoCursor: proximo)
    }

    /// As regras do contrato, na ordem: quem aparece, depois disponível no horário → faixa de
    /// distância → embaralhado estável por contratante e por dia. A reputação não entra na ordem.
    private func resultadosDaBusca(_ filtro: FiltroBuscaProfissionais, regiaoID: Int, casa: Estabelecimento,
                                   conta: Conta, dia: String) -> [CartaoProfissional] {
        let casaPessoaFisica = casa.documento.filter(\.isNumber).count == 11
        let candidatos = profissionaisNaBusca.compactMap { p -> (CartaoProfissional, Int, Int, UInt64)? in
            guard p.aceitaChamadas, !pausaEmVigor(p.pausadoAte), !p.suspenso, p.aparelhoAtualizado,
                  let servico = p.servicos.first(where: { $0.funcao.id == filtro.funcaoID }),
                  p.atendeTodoDF || p.regioes.contains(regiaoID),
                  bloqueios[Alvo(tipo: .profissional, id: p.id)] == nil,
                  !(p.aceitaDe == .soCnpj && casaPessoaFisica),
                  !p.emPausaComACasa,
                  totalDeChamadasAbertas(p.id) < 5,
                  !temChamadaAberta(p.id, da: casa.id) else { return nil }
            var disponivel: Bool?
            if let horario = filtro.horario {
                let prazo = Double(max(2, p.antecedenciaMinimaH)) * 3600
                guard horario.inicio.timeIntervalSince(relogio.agora) >= prazo else { return nil }
                disponivel = Self.gradeCobre(p.grade, horario)
            }
            let cartao = CartaoProfissional(
                id: p.id, nome: Self.nomeComInicial(p.nomeCompleto), servico: servico,
                regioes: p.regioes.compactMap { id in regioesAdministrativasCadastradas.first { $0.id == id } },
                atendeTodoDF: p.atendeTodoDF, distanciaFaixa: p.distanciaFaixa, reputacao: p.reputacao,
                disponivelNoHorario: disponivel,
                fotoURL: temFoto(p) ? Self.urlDaFotoDeExemplo : nil, fotoID: temFoto(p) ? p.fotoID : nil
            )
            let ordemDoSelo = disponivel == true ? 0 : 1
            return (cartao, ordemDoSelo, Self.ordemDaFaixa(p.distanciaFaixa), Self.fnv1a("\(conta.id)|\(dia)|\(p.id)"))
        }
        return candidatos.sorted { a, b in
            if a.1 != b.1 { return a.1 < b.1 }
            if a.2 != b.2 { return a.2 < b.2 }
            return a.3 < b.3
        }.map(\.0)
    }

    /// A foto aprovada só sai com a chave `foto_de_perfil` ligada e o titular ativo (0.2.90).
    private func temFoto(_ p: ProfissionalSimuladoNaBusca) -> Bool {
        recursosEfetivos.fotoDePerfil && p.fotoID != nil && !p.suspenso
    }

    /// O caminho da busca em `chamar_profissional`: chave ligada, `aceita_chamadas`, serviço para a
    /// função e região atendida (a do `regiao_id` copiado da busca; sem ele, a de mesmo nome).
    /// A pausa não decide aqui: ela é a recusa `pausado`, depois das genéricas.
    private func entraPelaBusca(_ id: UUID, pedido: PedidoChamada) throws -> Bool {
        guard recursosEfetivos.buscaProfissionais, let p = profissionalNaBusca(id), p.aceitaChamadas, !p.suspenso,
              let t = pedido.trabalho else { return false }
        let regiaoID: Int?
        if let pedida = pedido.regiaoID {
            guard let regiao = regioesAdministrativasCadastradas.first(where: { $0.id == pedida && $0.ativo != false }),
                  regiao.nome == t.regiaoAdministrativa else { throw erro("campo_invalido", detalhes: "regiao_id") }
            regiaoID = pedida
        } else {
            regiaoID = regioesAdministrativasCadastradas.first { $0.nome == t.regiaoAdministrativa }?.id
        }
        let atende = p.atendeTodoDF || regiaoID.map { p.regioes.contains($0) } == true
        return atende && p.servicos.contains { $0.funcao.id == t.funcaoID }
    }

    /// As regras do próprio profissional da busca que a chamada confere: pausa e antecedência mínima.
    private func conferirRegrasDoProfissionalDaBusca(_ id: UUID, pedido: PedidoChamada) throws {
        guard let p = profissionalNaBusca(id) else { return }
        if pausaEmVigor(p.pausadoAte) { throw erro("profissional_indisponivel", detalhes: "pausado") }
        let prazo = Double(max(2, p.antecedenciaMinimaH)) * 3600
        if let t = pedido.trabalho, t.periodo.inicio.timeIntervalSince(relogio.agora) < prazo {
            throw erro("profissional_indisponivel", detalhes: "antecedencia_insuficiente")
        }
    }

    private func chamadasAbertasForaDoDuble(_ id: UUID) -> Int {
        profissionalNaBusca(id)?.chamadasAbertasDeOutrasCasas ?? 0
    }

    private func chamadasAbertasNoDuble() -> [Chamada] {
        chamadasPorChave.values.filter { $0.estado == .aberta && $0.expiraEm > relogio.agora }
    }

    private func totalDeChamadasAbertas(_ id: UUID) -> Int {
        chamadasAbertasNoDuble().filter { $0.profissionalID == id }.count + chamadasAbertasForaDoDuble(id)
    }

    private func temChamadaAberta(_ id: UUID, da estabelecimentoID: UUID) -> Bool {
        chamadasAbertasNoDuble().contains { $0.profissionalID == id && $0.estabelecimentoID == estabelecimentoID }
    }

    /// `pausado_ate` é o último dia da pausa, inclusive.
    private func pausaEmVigor(_ pausadoAte: Date?) -> Bool {
        guard let pausadoAte else { return false }
        return pausadoAte.addingTimeInterval(24 * 3600) > relogio.agora
    }

    /// O perfil público de quem veio da busca: com `aceita_chamadas` ligado, os campos ricos valem
    /// como vínculo de leitura (com ou sem pausa), mas sem foto e com o nome cortado para a casa sem
    /// candidatura, turno ou equipe com ele (0.2.88).
    private func perfilPublicoDaBusca(_ p: ProfissionalSimuladoNaBusca) -> PerfilPublico {
        let temVinculo = estabelecimentos.contains { casa in
            equipesDeConfianca[casa.id]?.contains(p.id) == true || cumpriuTurnoVerificado(p.id, em: casa.id)
        }
        // Desde a 0.2.90 a busca só conta como vínculo de leitura para quem aceitou os Termos 1.1.
        let viaBusca = recursosEfetivos.buscaProfissionais && p.aceitaChamadas && VersaoDosTermos.atendeABusca(termosAceitos)
        let rico = temVinculo || viaBusca
        // 0.2.90: o vínculo pela busca, com os Termos aceitos, abre também a foto (se a chave está ligada).
        let comFoto = rico && temFoto(p)
        return PerfilPublico(
            id: p.id, tipo: .profissional, nome: temVinculo ? p.nomeCompleto : Self.nomeComInicial(p.nomeCompleto),
            funcoes: p.servicos.map(\.funcao.nome), reputacao: p.reputacao,
            fotoURL: comFoto ? Self.urlDaFotoDeExemplo : nil, fotoID: comFoto ? p.fotoID : nil,
            servicos: rico ? p.servicos : [],
            regioes: rico ? p.regioes.compactMap { id in regioesAdministrativasCadastradas.first { $0.id == id } } : [],
            atendeTodoDF: rico && p.atendeTodoDF
        )
    }

    /// `aceita_chamadas` em `definir_preferencia_chamadas`: chave desligada é 403; ligar sem a versão
    /// do texto (1 a 20 caracteres) é `422 campo_obrigatorio`.
    private func conferirAceitaChamadas(_ alteracao: AlteracaoPreferenciaChamadas) throws -> Bool? {
        guard let aceita = alteracao.aceitaChamadas else { return nil }
        guard recursosEfetivos.buscaProfissionais else { throw erro("sem_permissao", detalhes: "recurso_desligado") }
        if aceita {
            let versao = alteracao.versaoTextoBusca?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !versao.isEmpty else { throw erro("campo_obrigatorio", detalhes: "versao_texto_busca") }
            guard versao.count <= 20 else { throw erro("campo_invalido", detalhes: "versao_texto_busca") }
        }
        return aceita
    }

    /// O que falta para a conta do dublê aparecer na busca.
    private func pendenciasDaContaParaBusca(pausadoAte: Date?) -> [PendenciaParaBusca] {
        var pendencias: [PendenciaParaBusca] = []
        if (servicosDoPerfil ?? []).isEmpty { pendencias.append(.semServicoComPreco) }
        if regioesAtendidasCadastradas.isEmpty && !atendeTodoDFCadastrado { pendencias.append(.semRegiao) }
        if pausaEmVigor(pausadoAte) { pendencias.append(.pausado) }
        if dispositivos.isEmpty { pendencias.append(.semAparelhoAtualizado) }
        return pendencias
    }

    // Apoio da busca

    /// "Maria Souza" vira "Maria S.", como o `CartaoProfissional.nome`.
    static func nomeComInicial(_ completo: String) -> String {
        let partes = completo.split(whereSeparator: \.isWhitespace)
        guard let primeiro = partes.first else { return completo }
        guard partes.count > 1, let inicial = partes.last?.first else { return String(primeiro) }
        return "\(primeiro) \(inicial)."
    }

    private static func ordemDaFaixa(_ faixa: FaixaDistancia) -> Int {
        switch faixa {
        case .ate5km: 0
        case .de5a15km: 1
        case .maisDe15km: 2
        }
    }

    private static var calendarioDeBrasilia: Calendar {
        var calendario = Calendar(identifier: .gregorian)
        calendario.timeZone = TimeZone(identifier: "America/Sao_Paulo")!
        return calendario
    }

    private static func diaEmBrasilia(_ instante: Date) -> String {
        let c = calendarioDeBrasilia.dateComponents([.year, .month, .day], from: instante)
        return String(format: "%04d-%02d-%02d", c.year ?? 0, c.month ?? 0, c.day ?? 0)
    }

    /// Uma janela da grade cobre o horário inteiro (America/Sao_Paulo). Janela com fim antes do
    /// início passa da meia-noite; a do dia anterior que atravessa a noite também vale.
    static func gradeCobre(_ grade: [JanelaDeDisponibilidade], _ horario: Periodo) -> Bool {
        let calendario = calendarioDeBrasilia
        let inicioDoDia = calendario.startOfDay(for: horario.inicio)
        let diaDaSemana = calendario.component(.weekday, from: horario.inicio) - 1
        let de = horario.inicio.timeIntervalSince(inicioDoDia) / 60
        let ate = horario.fim.timeIntervalSince(inicioDoDia) / 60
        return grade.contains { janela in
            let abre = Double(janela.inicio.hora * 60 + janela.inicio.minuto)
            var fecha = Double(janela.fim.hora * 60 + janela.fim.minuto)
            if fecha <= abre { fecha += 24 * 60 }
            if janela.diaDaSemana == diaDaSemana, abre <= de, ate <= fecha { return true }
            if janela.diaDaSemana == (diaDaSemana + 6) % 7, fecha > 24 * 60, ate <= fecha - 24 * 60 { return true }
            return false
        }
    }

    /// Hash estável entre execuções (o `Hasher` do Swift muda a cada processo).
    private static func fnv1a(_ texto: String) -> UInt64 {
        var hash: UInt64 = 0xcbf29ce484222325
        for byte in texto.utf8 {
            hash ^= UInt64(byte)
            hash = hash &* 0x100000001b3
        }
        return hash
    }

    private static func assinatura(_ filtro: FiltroBuscaProfissionais, regiaoID: Int) -> String {
        let horario = filtro.horario.map { "\($0.inicio.timeIntervalSince1970)-\($0.fim.timeIntervalSince1970)" } ?? "-"
        return "\(filtro.estabelecimentoID)|\(filtro.funcaoID)|\(regiaoID)|\(horario)"
    }

    private static func cursor(assinatura: String, dia: String, deslocamento: Int) -> String {
        Data("v1|\(fnv1a(assinatura))|\(dia)|\(deslocamento)".utf8).base64EncodedString()
    }

    private static func lerCursor(_ cursor: String, assinatura: String, dia: String) -> Int? {
        guard let dados = Data(base64Encoded: cursor), let texto = String(data: dados, encoding: .utf8) else { return nil }
        let partes = texto.split(separator: "|").map(String.init)
        guard partes.count == 4, partes[0] == "v1", partes[1] == "\(fnv1a(assinatura))", partes[2] == dia,
              let deslocamento = Int(partes[3]), deslocamento > 0,
              deslocamento < FiltroBuscaProfissionais.maximoDeResultados else { return nil }
        return deslocamento
    }

    /// Os ids fixos do cenário `busca-de-profissionais`, para testes e previews.
    public enum IDsDaBusca {
        public static let disponivel = UUID(uuidString: "b5000000-0000-0000-0000-000000000001")!
        public static let longeComReputacaoAlta = UUID(uuidString: "b5000000-0000-0000-0000-000000000002")!
        public static let pausado = UUID(uuidString: "b5000000-0000-0000-0000-000000000003")!
        public static let naoAceita = UUID(uuidString: "b5000000-0000-0000-0000-000000000004")!
        public static let semRegiao = UUID(uuidString: "b5000000-0000-0000-0000-000000000005")!
        public static let agendaCheia = UUID(uuidString: "b5000000-0000-0000-0000-000000000006")!
        public static let suspenso = UUID(uuidString: "b5000000-0000-0000-0000-000000000007")!
        /// A foto aprovada de `disponivel` (a única com foto no exemplo).
        public static let fotoDaDisponivel = UUID(uuidString: "b5f00000-0000-0000-0000-000000000001")!
    }

    /// 24 garçons que aparecem (a página tem 20, então há segunda página), em faixas e grades
    /// diferentes, e um de cada regra que tira da lista. Todos atendem o Plano Piloto (região 1).
    static func profissionaisNaBuscaDeExemplo(catalogo: [Funcao], agora: Date) -> [ProfissionalSimuladoNaBusca] {
        guard let garcom = catalogo.first else { return [] }
        let servico = ServicoNoPerfil(funcao: garcom, servico: ServicoOferecido(funcaoID: garcom.id, unidade: .hora, valorCentavos: 3_500))
        let semHistorico = Reputacao(positivas: 0, total: 0, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)
        let todaNoite = (0...6).map { (try? JanelaDeDisponibilidade(diaDaSemana: $0, inicio: HoraDoDia(hora: 17, minuto: 0), fim: HoraDoDia(hora: 2, minuto: 0))) }.compactMap { $0 }
        let nomes = ["Ana Lima", "Bruno Costa", "Carla Dias", "Davi Rocha", "Elisa Prado", "Fábio Nunes", "Gabi Melo", "Hugo Reis",
                     "Iara Luz", "João Paz", "Kátia Sá", "Léo Brito", "Marta Cruz", "Nina Faria", "Otávio Lins", "Paula Vaz",
                     "Rui Teles", "Sara Gomes", "Tiago Mota", "Úrsula Pires", "Vítor Leal", "Wanda Souto", "Xavier Rios"]
        var lista: [ProfissionalSimuladoNaBusca] = [
            ProfissionalSimuladoNaBusca(id: IDsDaBusca.disponivel, nomeCompleto: "Maria Souza", servicos: [servico],
                                        distanciaFaixa: .ate5km, grade: todaNoite, reputacao: semHistorico,
                                        fotoID: IDsDaBusca.fotoDaDisponivel),
            ProfissionalSimuladoNaBusca(id: IDsDaBusca.longeComReputacaoAlta, nomeCompleto: "Rosa Andrade", servicos: [servico],
                                        atendeTodoDF: true, distanciaFaixa: .maisDe15km,
                                        reputacao: Reputacao(positivas: 40, total: 40, taxaComparecimento: 1, turnosConsiderados: 40, turnosRealizados: 40)),
        ]
        let faixas: [FaixaDistancia] = [.ate5km, .de5a15km, .maisDe15km]
        for (indice, nome) in nomes.enumerated() {
            lista.append(ProfissionalSimuladoNaBusca(
                id: UUID(uuidString: String(format: "b5100000-0000-0000-0000-%012d", indice + 1))!,
                nomeCompleto: nome, servicos: [servico], distanciaFaixa: faixas[indice % 3],
                grade: indice.isMultiple(of: 4) ? todaNoite : [],
                reputacao: Reputacao(positivas: indice, total: indice + 1, taxaComparecimento: 0.9, turnosConsiderados: indice + 1, turnosRealizados: indice + 1)
            ))
        }
        lista += [
            ProfissionalSimuladoNaBusca(id: IDsDaBusca.pausado, nomeCompleto: "Pedro Pausa", servicos: [servico],
                                        pausadoAte: agora.addingTimeInterval(3 * 24 * 3600)),
            ProfissionalSimuladoNaBusca(id: IDsDaBusca.naoAceita, nomeCompleto: "Nuno Fora", servicos: [servico], aceitaChamadas: false),
            ProfissionalSimuladoNaBusca(id: IDsDaBusca.semRegiao, nomeCompleto: "Sílvia Sem", servicos: [servico], regioes: []),
            ProfissionalSimuladoNaBusca(id: IDsDaBusca.agendaCheia, nomeCompleto: "Caio Cheio", servicos: [servico], chamadasAbertasDeOutrasCasas: 5),
            ProfissionalSimuladoNaBusca(id: IDsDaBusca.suspenso, nomeCompleto: "Sérgio Susp", servicos: [servico], suspenso: true),
        ]
        return lista
    }
}

// MARK: - Exclusão de Conta (Porta ExclusaoDeContaPorta)

public enum CenarioExclusaoConta: Sendable, Equatable {
    case padrao
    case comTurnosCancelados(Int)
    case administradorUnico
    case semRede
    case naoAutenticado
}

private actor ArmazenamentoCenarioExclusao {
    static let compartilhado = ArmazenamentoCenarioExclusao()
    private var cenarios: [ObjectIdentifier: CenarioExclusaoConta] = [:]

    func definir(_ cenario: CenarioExclusaoConta, para cliente: ApiClienteEmMemoria) {
        cenarios[ObjectIdentifier(cliente)] = cenario
    }

    func consumir(para cliente: ApiClienteEmMemoria) -> CenarioExclusaoConta {
        cenarios.removeValue(forKey: ObjectIdentifier(cliente)) ?? .padrao
    }

    func limpar() {
        cenarios.removeAll()
    }
}

extension ApiClienteEmMemoria: ExclusaoDeContaPorta {
    public func configurarCenarioExclusao(_ cenario: CenarioExclusaoConta) async {
        await ArmazenamentoCenarioExclusao.compartilhado.definir(cenario, para: self)
    }

    /// Sem olhar `sessaoAtiva`: os testes usam o dublê sem entrar antes.
    /// Como no servidor, quem entrou e ainda não se cadastrou tem identidade de sessão.
    public func contaDaSessao() async -> UUID? { conta?.id ?? (sessaoAtiva ? Self.sessaoSemCadastro : nil) }

    fileprivate static let sessaoSemCadastro = UUID(uuidString: "00000000-0000-0000-0000-0000000000aa")!

    public func temIdentidadeApple() async -> Bool {
        ProcessInfo.processInfo.arguments.contains("-FRILA_CONTA_COM_APPLE")
    }

    public func encerrarSessao(de contaEncerrada: UUID) async {
        // Depois da exclusão o dublê já não tem a conta.
        if let atual = conta?.id, atual != contaEncerrada { return }
        await sair(tokenFCM: nil)
    }

    public func excluirConta(conta contaConfirmada: UUID, codigoDaApple: String?) async throws -> ExclusaoDeConta {
        guard contaConfirmada == (await contaDaSessao()) else { throw SessaoDaExclusaoMudou() }
        let configurado = await ArmazenamentoCenarioExclusao.compartilhado.consumir(para: self)

        let argumentos = ProcessInfo.processInfo.arguments
        let cenarioEfetivo: CenarioExclusaoConta
        if configurado != .padrao {
            cenarioEfetivo = configurado
        } else if argumentos.contains("-FRILA_EXCLUSAO_ADMIN_UNICO") {
            cenarioEfetivo = .administradorUnico
        } else if argumentos.contains("-FRILA_EXCLUSAO_SEM_REDE") {
            cenarioEfetivo = .semRede
        } else if argumentos.contains("-FRILA_EXCLUSAO_401") {
            cenarioEfetivo = .naoAutenticado
        } else if let idx = argumentos.firstIndex(of: "-FRILA_EXCLUSAO_TURNOS"), argumentos.indices.contains(idx + 1), let n = Int(argumentos[idx + 1]) {
            cenarioEfetivo = .comTurnosCancelados(n)
        } else {
            cenarioEfetivo = .padrao
        }

        if cenarioEfetivo == .semRede || cenario == .semRede {
            throw ErroDaApi(codigo: .semRede)
        }
        try verificarRede()

        if cenarioEfetivo == .naoAutenticado {
            throw ErroDaApi(codigo: .naoAutenticado, codigoOriginal: "nao_autenticado")
        }

        if cenarioEfetivo == .administradorUnico {
            throw ErroDaApi(codigo: .administradorUnico, codigoOriginal: "administrador_unico")
        }

        let cancelados: Int
        switch cenarioEfetivo {
        case let .comTurnosCancelados(quantidade):
            cancelados = quantidade
        default:
            cancelados = turnos.count
        }

        turnos.removeAll()
        conta = nil
        perfilProfissional = nil
        estabelecimentos = []
        sessaoAtiva = false
        DestinoGuardado.limpar()

        let agora = relogio.agora
        let dataLimite = DataCivil.deSaoPaulo(agora, somandoDias: 15) ?? (try! DataCivil("2026-10-16"))
        return ExclusaoDeConta(
            perfilRemovidoEm: agora,
            dadosApagadosAte: dataLimite,
            turnosCancelados: cancelados
        )
    }

    // MARK: - Suporte a cenários de teste da suspensão (#41)

    /// Troca o autor sem alterar posições e vagas, para conferir o reenvio por outra parte/membro.
    public func definirContaParaTeste(_ novaConta: Conta) {
        conta = novaConta
    }

    public func reativarConta() {
        if let contaAtual = conta {
            conta = Conta(
                id: contaAtual.id,
                perfil: contaAtual.perfil,
                nome: contaAtual.nome,
                telefone: contaAtual.telefone,
                email: contaAtual.email,
                nascimento: contaAtual.nascimento,
                estado: .ativa
            )
        }
        suspensao = nil
    }

    public func definirContestacaoExistente(protocolo: Protocolo? = nil) throws {
        guard let atual = suspensao else { throw erro("sem_suspensao_ativa") }
        let prot = try protocolo ?? novoProtocolo(.contestacao)
        suspensao = Suspensao(motivo: atual.motivo, desde: atual.desde, contestacao: prot)
    }
}

/// A identidade do dublê, legível sem suspensão. Cada entrada cria outra geração.
private final class IdentidadeEmMemoria: @unchecked Sendable {
    private let trava = NSLock()
    private var contaID: UUID?
    private var ativa = false
    private var encerrada = false
    private var geracao = 0

    func iniciar(conta: UUID?, ativa: Bool) {
        trava.withLock { contaID = conta; self.ativa = ativa }
    }

    func conta(_ conta: UUID?) {
        trava.withLock { contaID = conta; geracao += 1 }
    }

    func entrada(ativa: Bool, conta: UUID?) {
        trava.withLock { self.ativa = ativa; encerrada = !ativa; contaID = conta; geracao += 1 }
    }

    /// Como `contaDaSessao`: o dublê com conta vale sem entrar antes; depois de sair, não há sessão.
    var leitura: LeituraDaSessao {
        trava.withLock {
            guard !encerrada, let id = contaID ?? (ativa ? ApiClienteEmMemoria.sessaoSemCadastro : nil) else { return .semSessao }
            return .aberta(SessaoDaAcao(contaID: id, geracao: "memoria-\(geracao)"))
        }
    }
}
