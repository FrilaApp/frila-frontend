import Foundation
import FrilaDados
import FrilaDominio
import Testing

/// Base dos dublês de teste que conformam a `ApiCliente`: encaminha todas as operações da porta
/// para um `ApiClienteEmMemoria`. O dublê herda desta classe e sobrescreve só o que quer espiar ou
/// trocar. Operação nova na porta ganha o encaminhamento aqui, uma vez, e nenhum dublê quebra.
///
/// A subclasse que guarda estado mutável repete `@unchecked Sendable` e protege esse estado.
/// Para partir de outro cenário, ela sobrescreve o `init(base:)` com outro valor padrão.
class ApiClienteEncaminhador: ApiCliente, @unchecked Sendable {
    let base: ApiClienteEmMemoria

    init(base: ApiClienteEmMemoria = ApiClienteEmMemoria()) {
        self.base = base
    }

    func sessaoDaAcao() -> LeituraDaSessao { base.sessaoDaAcao() }

    // Entrada
    func solicitarCodigo(email: String) async throws { try await base.solicitarCodigo(email: email) }
    func solicitarCodigoDeRecuperacao(email: String) async throws { try await base.solicitarCodigoDeRecuperacao(email: email) }
    func verificarCodigo(email: String, codigo: String) async throws { try await base.verificarCodigo(email: email, codigo: codigo) }
    func entrarComSenha(email: String, senha: String) async throws -> ResultadoEntradaComSenha {
        try await base.entrarComSenha(email: email, senha: senha)
    }
    func confirmarDispositivoOTP(
        origem: OrigemConfirmacaoDispositivoOTP,
        codigo: String,
        lembrarDispositivo: Bool
    ) async throws -> ResultadoConfirmacaoDispositivoOTP {
        try await base.confirmarDispositivoOTP(origem: origem, codigo: codigo, lembrarDispositivo: lembrarDispositivo)
    }
    func reenviarDispositivoOTP(desafioID: String) async throws -> ResultadoReenvioDispositivoOTP {
        try await base.reenviarDispositivoOTP(desafioID: desafioID)
    }
    func definirSenha(_ novaSenha: String, manterDispositivoAtual: Bool) async throws {
        try await base.definirSenha(novaSenha, manterDispositivoAtual: manterDispositivoAtual)
    }
    func revogarDispositivos() async throws -> Int { try await base.revogarDispositivos() }
    func estadoAutenticacao() async throws -> EstadoAutenticacao { try await base.estadoAutenticacao() }
    func entrarDemonstracao(email: String, codigo: String) async throws { try await base.entrarDemonstracao(email: email, codigo: codigo) }
    var suportaLoginSocial: Bool { base.suportaLoginSocial }
    func entrarComApple(idToken: String, nonce: String) async throws -> ResultadoEntradaSocial {
        try await base.entrarComApple(idToken: idToken, nonce: nonce)
    }
    func iniciarLoginSocialPKCE(
        provedor: ProvedorSocial,
        redirectTo: URL,
        codeChallenge: String
    ) async throws -> InicioOAuthPKCE {
        try await base.iniciarLoginSocialPKCE(provedor: provedor, redirectTo: redirectTo, codeChallenge: codeChallenge)
    }
    func concluirLoginSocialPKCE(
        provedor: ProvedorSocial,
        transacaoID: String,
        codigo: String,
        verifier: String
    ) async throws -> ResultadoEntradaSocial {
        try await base.concluirLoginSocialPKCE(provedor: provedor, transacaoID: transacaoID, codigo: codigo, verifier: verifier)
    }
    var clienteGoogleDireto: ClienteGoogleIOS? { base.clienteGoogleDireto }
    func entrarComGoogleDireto(codigo: String, transacao: TransacaoGoogleDireta) async throws -> ResultadoEntradaSocial {
        try await base.entrarComGoogleDireto(codigo: codigo, transacao: transacao)
    }
    func possuiSessao() async -> Bool { await base.possuiSessao() }

    // Conta e perfil
    func informarDocumento(_ documento: String) async throws -> Conta { try await base.informarDocumento(documento) }
    func minhaConta() async throws -> Conta { try await base.minhaConta() }
    func criarConta(_ cadastro: CadastroConta) async throws -> Conta { try await base.criarConta(cadastro) }
    func criarPerfilProfissional(_ dados: DadosPerfilProfissional) async throws -> PerfilProfissional { try await base.criarPerfilProfissional(dados) }
    func meuPerfilProfissional() async throws -> PerfilProfissional { try await base.meuPerfilProfissional() }
    func atualizarPerfilProfissional(_ alteracao: AlteracaoPerfilProfissional) async throws -> PerfilProfissional { try await base.atualizarPerfilProfissional(alteracao) }
    func meusServicos() async throws -> [ServicoNoPerfil] { try await base.meusServicos() }
    func definirServicos(_ servicos: [ServicoOferecido]) async throws -> [ServicoNoPerfil] { try await base.definirServicos(servicos) }
    // Sem a versão, e pelos dois de cima, para os dublês que só os sobrescrevem continuarem valendo. Quem testa a versão
    // sobrescreve estes.
    func servicosComVersao() async throws -> ServicosComVersao { ServicosComVersao(servicos: try await meusServicos(), versao: nil) }
    func definirServicos(_ servicos: [ServicoOferecido], versaoVista: String?) async throws -> ServicosComVersao {
        ServicosComVersao(servicos: try await definirServicos(servicos), versao: nil)
    }
    func meuPerfilDetalhado() async throws -> PerfilProfissionalDetalhado { try await base.meuPerfilDetalhado() }
    func atualizarApresentacaoProfissional(_ apresentacao: ApresentacaoDoProfissional) async throws -> PerfilProfissionalDetalhado { try await base.atualizarApresentacaoProfissional(apresentacao) }
    func definirRegioesAtendidas(_ regioes: RegioesAtendidas) async throws -> PerfilProfissionalDetalhado { try await base.definirRegioesAtendidas(regioes) }

    // Por que recebo vagas
    func criteriosDeNotificacao() async throws -> CriteriosDeNotificacao { try await base.criteriosDeNotificacao() }
    func pedirRevisaoDespacho(relato: String) async throws -> Protocolo { try await base.pedirRevisaoDespacho(relato: relato) }

    // Estabelecimento
    func cadastrarEstabelecimento(_ cadastro: CadastroEstabelecimento) async throws -> Estabelecimento { try await base.cadastrarEstabelecimento(cadastro) }
    func meusEstabelecimentos() async throws -> [EstabelecimentoDaConta] { try await base.meusEstabelecimentos() }
    func meuEstabelecimento(id: UUID) async throws -> Estabelecimento { try await base.meuEstabelecimento(id: id) }
    func painelEstabelecimento(id: UUID, periodo: Periodo) async throws -> Painel { try await base.painelEstabelecimento(id: id, periodo: periodo) }

    // Equipe da casa
    func membrosDaCasa(estabelecimentoID: UUID) async throws -> [MembroDaCasa] { try await base.membrosDaCasa(estabelecimentoID: estabelecimentoID) }
    func convidarMembro(estabelecimentoID: UUID, email: String, papel: PapelMembro) async throws -> ConviteDeMembro {
        try await base.convidarMembro(estabelecimentoID: estabelecimentoID, email: email, papel: papel)
    }
    func aceitarConviteDeMembro(token: String) async throws -> MembroAdicionado { try await base.aceitarConviteDeMembro(token: token) }
    func convitesDaCasa(estabelecimentoID: UUID) async throws -> [ConvitePendente] { try await base.convitesDaCasa(estabelecimentoID: estabelecimentoID) }
    func cancelarConviteDeMembro(conviteID: UUID) async throws { try await base.cancelarConviteDeMembro(conviteID: conviteID) }
    func removerMembro(estabelecimentoID: UUID, membroID: UUID) async throws {
        try await base.removerMembro(estabelecimentoID: estabelecimentoID, membroID: membroID)
    }
    func transferirAdministracao(estabelecimentoID: UUID, novoAdministradorID: UUID) async throws {
        try await base.transferirAdministracao(estabelecimentoID: estabelecimentoID, novoAdministradorID: novoAdministradorID)
    }

    // Equipe de confiança
    func equipeDeConfianca(estabelecimentoID: UUID) async throws -> [PerfilPublico] { try await base.equipeDeConfianca(estabelecimentoID: estabelecimentoID) }
    func incluirNaEquipe(_ membro: MembroDaEquipe) async throws -> MembroDaEquipe { try await base.incluirNaEquipe(membro) }
    func removerDaEquipe(_ membro: MembroDaEquipe) async throws -> MembroDaEquipe { try await base.removerDaEquipe(membro) }
    func sairDaEquipe(estabelecimentoID: UUID) async throws { try await base.sairDaEquipe(estabelecimentoID: estabelecimentoID) }

    // Catálogo e vagas
    func funcoes() async throws -> [Funcao] { try await base.funcoes() }
    func valoresParaComparar() async throws -> [ValorParaComparar] { try await base.valoresParaComparar() }
    func chamarProfissional(_ pedido: PedidoChamada) async throws -> Chamada { try await base.chamarProfissional(pedido) }
    func cancelarChamada(id: UUID) async throws -> Chamada { try await base.cancelarChamada(id: id) }
    func minhasChamadas(estado: EstadoChamada?, cursor: String?, limite: Int?) async throws -> [ChamadaResumo] {
        try await base.minhasChamadas(estado: estado, cursor: cursor, limite: limite)
    }
    func detalheChamada(id: UUID) async throws -> ChamadaDetalhe { try await base.detalheChamada(id: id) }
    func responderChamada(id: UUID, resposta: RespostaChamada, motivoRecusa: MotivoRecusaChamada?) async throws -> ResultadoChamada {
        try await base.responderChamada(id: id, resposta: resposta, motivoRecusa: motivoRecusa)
    }
    func paginaDeMinhasChamadas(estado: EstadoChamada?, cursor: String?, limite: Int?) async throws -> PaginaChamadas {
        try await base.paginaDeMinhasChamadas(estado: estado, cursor: cursor, limite: limite)
    }
    func publicarAPartirDaChamada(vagaID: UUID, chave: UUID, modo: ModoPreenchimento?) async throws -> VagaPublicada {
        try await base.publicarAPartirDaChamada(vagaID: vagaID, chave: chave, modo: modo)
    }
    func publicarVaga(_ publicacao: PublicacaoVaga) async throws -> VagaPublicada { try await base.publicarVaga(publicacao) }
    func publicarEscala(_ escala: PublicacaoEscala) async throws -> EscalaPublicada { try await base.publicarEscala(escala) }
    func republicarVaga(id: UUID, periodo: Periodo, chave: UUID) async throws -> VagaPublicada { try await base.republicarVaga(id: id, periodo: periodo, chave: chave) }
    func republicarPosicoesRestantes(vagaID: UUID, chave: UUID) async throws -> VagaPublicada { try await base.republicarPosicoesRestantes(vagaID: vagaID, chave: chave) }
    func vagasAbertas(_ filtro: FiltroVagas) async throws -> [VagaNaLista] { try await base.vagasAbertas(filtro) }
    func detalheDaVaga(id: UUID) async throws -> Vaga { try await base.detalheDaVaga(id: id) }
    func candidatar(vagaID: UUID) async throws -> ResultadoCandidatura { try await base.candidatar(vagaID: vagaID) }
    func perfilPublico(id: UUID) async throws -> PerfilPublico { try await base.perfilPublico(id: id) }

    // Modo seleção
    func candidatosDaVaga(id: UUID) async throws -> [Candidato] { try await base.candidatosDaVaga(id: id) }
    func escolherCandidato(candidaturaID: UUID) async throws -> ResultadoConfirmacao { try await base.escolherCandidato(candidaturaID: candidaturaID) }
    func retirarCandidatura(id: UUID) async throws -> Candidatura { try await base.retirarCandidatura(id: id) }
    func minhasCandidaturas(estado: EstadoCandidatura?) async throws -> [Candidatura] { try await base.minhasCandidaturas(estado: estado) }

    // Turno
    func meusTurnos() async throws -> [Turno] { try await base.meusTurnos() }
    func turnosDaCasa(estabelecimentoID: UUID) async throws -> [Turno] { try await base.turnosDaCasa(estabelecimentoID: estabelecimentoID) }
    // Pela porta própria: a subclasse que troca a leitura simples vale também aqui.
    func meusTurnosConferidos() async throws -> ListaConferida<Turno> { ListaConferida(try await meusTurnos()) }
    func turnosDaCasaConferidos(estabelecimentoID: UUID) async throws -> ListaConferida<Turno> {
        ListaConferida(try await turnosDaCasa(estabelecimentoID: estabelecimentoID))
    }
    func meusEstabelecimentosConferidos() async throws -> ListaConferida<EstabelecimentoDaConta> {
        ListaConferida(try await meusEstabelecimentos())
    }
    /// A `ler` da porta tem implementação padrão, que não é despachada pela subclasse: fica aqui para
    /// poder ser sobrescrita. Chama o `meusTurnos` deste objeto, e não o da base.
    func ler() async throws -> LeituraDeTurnos { LeituraDeTurnos(turnos: try await meusTurnos(), origem: .rede) }
    func avisarACaminho(turnoID: UUID) async throws -> ResultadoACaminho { try await base.avisarACaminho(turnoID: turnoID) }
    func fazerCheckin(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        try await base.fazerCheckin(turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm)
    }
    /// Guarda os `sinais` e segue pelo `fazerCheckin` sem eles, para que as subclasses que o sobrescrevem
    /// (os testes de presença) continuem vendo cada check-in.
    func fazerCheckin(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date, sinais: SinaisDoCheckin?) async throws -> ResultadoRegistro {
        travaDosSinais.withLock { _sinaisDoCheckin.append(sinais) }
        return try await fazerCheckin(turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm)
    }
    private let travaDosSinais = NSLock()
    private var _sinaisDoCheckin: [SinaisDoCheckin?] = []
    /// Os `sinais` de cada `fazerCheckin` que chegou, na ordem (`nil`: o check-in de antes, sem sinais).
    var sinaisDoCheckin: [SinaisDoCheckin?] { travaDosSinais.withLock { _sinaisDoCheckin } }
    func fazerCheckout(turnoID: UUID, distanciaMetros: Int?, registradoEm: Date) async throws -> ResultadoRegistro {
        try await base.fazerCheckout(turnoID: turnoID, distanciaMetros: distanciaMetros, registradoEm: registradoEm)
    }
    func avaliar(turnoID: UUID, resposta: Bool) async throws -> Avaliacao { try await base.avaliar(turnoID: turnoID, resposta: resposta) }

    // Turno do contratante
    func confirmarCheckinManual(turnoID: UUID) async throws -> ResultadoRegistro { try await base.confirmarCheckinManual(turnoID: turnoID) }
    func gerarCodigoCheckin(turnoID: UUID) async throws -> CodigoDeCheckin { try await base.gerarCodigoCheckin(turnoID: turnoID) }
    func validarCodigoCheckin(turnoID: UUID, codigo: String, distanciaMetros: Int?) async throws -> ResultadoRegistro {
        try await base.validarCodigoCheckin(turnoID: turnoID, codigo: codigo, distanciaMetros: distanciaMetros)
    }
    func reabrirPorAtraso(posicaoID: UUID) async throws -> ResultadoCancelamento { try await base.reabrirPorAtraso(posicaoID: posicaoID) }

    // Cancelamento
    func cancelarPosicao(id: UUID, motivo: String) async throws -> ResultadoCancelamento { try await base.cancelarPosicao(id: id, motivo: motivo) }
    func cancelarVaga(id: UUID, motivo: String) async throws -> VagaCancelada { try await base.cancelarVaga(id: id, motivo: motivo) }

    // Confiança e direitos
    func abrirSuporte(turnoID: UUID, categoria: CategoriaSuporte, chave: UUID) async throws -> Protocolo {
        try await base.abrirSuporte(turnoID: turnoID, categoria: categoria, chave: chave)
    }
    func denunciar(_ denuncia: Denuncia) async throws -> Protocolo { try await base.denunciar(denuncia) }
    func bloquear(_ alvo: Alvo) async throws -> Bloqueio { try await base.bloquear(alvo) }
    /// Os dublês que só trocam o `bloquear` de cima continuam valendo para quem bloqueia com a regra.
    func bloquear(_ alvo: Alvo, regraDoBloqueio: String?) async throws -> Bloqueio { try await bloquear(alvo) }
    func bloqueios() async throws -> [ItemBloqueio] { try await base.bloqueios() }
    func desbloquear(_ alvo: Alvo) async throws -> Bloqueio { try await base.desbloquear(alvo) }
    func situacaoDaConta() async throws -> SituacaoDaConta { try await base.situacaoDaConta() }
    func contestarSuspensao(relato: String) async throws -> Protocolo { try await base.contestarSuspensao(relato: relato) }
    func exportarMeusDados() async throws -> Data { try await base.exportarMeusDados() }
    func exportarTurnos(_ pedido: PedidoExportacaoTurnos) async throws -> ResultadoExportacaoTurnos { try await base.exportarTurnos(pedido) }

    // Aplicativo e dispositivo
    func configuracaoDoApp() async throws -> ConfiguracaoApp { try await base.configuracaoDoApp() }
    func recursosDaSessao() async -> RecursosDoApp? { await base.recursosDaSessao() }
    func definirPreferenciaChamadas(_ preferencias: AlteracaoPreferenciaChamadas) async throws -> PreferenciaChamadas { try await base.definirPreferenciaChamadas(preferencias) }
    func registrarDispositivo(tokenFCM: String) async throws -> Dispositivo { try await base.registrarDispositivo(tokenFCM: tokenFCM) }
    /// Passa pelo `registrarDispositivo(tokenFCM:)` deste dublê, como fazia a extensão da porta: quem
    /// sobrescreve só aquele continua vendo o registro. Quem quer espiar a versão sobrescreve este.
    func registrarDispositivo(tokenFCM: String, versaoApp: String?) async throws -> Dispositivo {
        try await registrarDispositivo(tokenFCM: tokenFCM)
    }
    func removerDispositivo(tokenFCM: String) async throws { try await base.removerDispositivo(tokenFCM: tokenFCM) }
    func registrarEvento(_ registro: RegistroDeEvento) async throws -> Bool { try await base.registrarEvento(registro) }
    func sair(tokenFCM: String?) async { await base.sair(tokenFCM: tokenFCM) }
}

/// Dublê mínimo, do jeito que a base é usada: sobrescreve uma operação e herda o resto.
private final class ApiSemTurnos: ApiClienteEncaminhador, @unchecked Sendable {
    override func meusTurnos() async throws -> [Turno] { [] }
}

@Suite("Base encaminhadora dos dublês de ApiCliente")
struct ApiClienteEncaminhadorTests {
    @Test("O que a subclasse não sobrescreve vai para o dublê em memória, inclusive as RPCs da Sprint 2")
    func encaminha() async throws {
        let base = ApiClienteEmMemoria()
        let api: any ApiCliente = ApiClienteEncaminhador(base: base)

        let vaga = try #require(try await api.vagasAbertas().first)
        let turnoID = try #require(try await api.candidatar(vagaID: vaga.id).turnoID)

        #expect(await base.chamadasACandidatar == 1)
        #expect(try await api.meusTurnos().map(\.id) == [turnoID])
        #expect(try await api.ler().turnos.map(\.id) == [turnoID])
        #expect(try await api.situacaoDaConta() == SituacaoDaConta(estado: .ativa, suspensao: nil))
        await #expect(throws: ErroDaApi(codigo: .checkinPendente)) { try await api.confirmarCheckinManual(turnoID: turnoID) }
    }

    @Test("A operação sobrescrita vale pela porta, e a leitura de turnos passa por ela")
    func sobrescreve() async throws {
        let base = ApiClienteEmMemoria()
        let api: any ApiCliente = ApiSemTurnos(base: base)
        let vaga = try #require(try await api.vagasAbertas().first)
        _ = try await api.candidatar(vagaID: vaga.id)

        #expect(try await base.meusTurnos().count == 1)
        #expect(try await api.meusTurnos().isEmpty)
        #expect(try await api.ler().turnos.isEmpty)
    }
}
