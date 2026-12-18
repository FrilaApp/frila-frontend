import Foundation
@testable import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

@MainActor @Suite("Documento pendente")
struct DocumentoPendenteTests {
    private let agora = Date(timeIntervalSince1970: 1_800_000_000)

    @Test("Sem pendência conhecida libera imediatamente; flag OFF ignora sinal do servidor")
    func flagDesligada() async throws {
        let api = ApiDocumento(ativo: false, falta: true)
        let modelo = DocumentoPendenteViewModel(api: api)
        #expect(!modelo.exigeDocumento)
        await modelo.atualizar(repositorio: api, fila: nil, consultarRede: true)
        #expect(!modelo.exigeDocumento)
    }

    @Test("OFF lê configuração uma vez por ativação e encerra; não consulta conta nem turnos")
    func semLacoComFlagOff() async {
        let api = ApiDocumento(ativo: false, falta: true)
        let modelo = DocumentoPendenteViewModel(api: api)
        await modelo.acompanhar(repositorio: api, fila: nil)
        #expect(api.chamadasConfiguracao == 1)
        #expect(api.chamadasConta == 0)
        #expect(!modelo.deveReavaliar)
        await modelo.acompanhar(repositorio: api, fila: nil)
        #expect(api.chamadasConfiguracao == 2)
        #expect(api.chamadasConta == 0)
    }

    @Test("ON sem pendência lê uma conta e encerra sem sondagem")
    func semSondagemSemPendencia() async {
        let api = ApiDocumento(ativo: true, falta: false)
        let modelo = DocumentoPendenteViewModel(api: api)
        await modelo.acompanhar(repositorio: api, fila: nil)
        #expect(api.chamadasConfiguracao == 1)
        #expect(api.chamadasConta == 1)
        #expect(!modelo.deveReavaliar)
        #expect(!modelo.exigeDocumento)
    }

    @Test("Pendência conhecida cobra, salvar libera, reinício de conta apaga estado pessoal")
    func salvarEReiniciar() async throws {
        let api = ApiDocumento(ativo: true, falta: true)
        let modelo = DocumentoPendenteViewModel(api: api)
        await modelo.atualizar(repositorio: api, fila: nil, consultarRede: true)
        #expect(modelo.exigeDocumento)
        modelo.documento = "52998224725"
        await modelo.salvar()
        #expect(!modelo.exigeDocumento)
        #expect(modelo.documento.isEmpty)
        modelo.reiniciar()
        #expect(modelo.conta == nil)
        #expect(!modelo.exigeDocumento)
    }

    @Test("Sinal ausente é retrocompatível; DTO mantém o sinal ao alterar termos")
    func dtoSinal() throws {
        let json = #"{"id":"00000000-0000-0000-0000-000000000001","perfil":"profissional","nome":"Teste","email":"teste@exemplo.test","nascimento":"1990-01-01","estado":"ativa","falta_documento":true}"#
        let conta = try ContratoAPI.decodificador().decode(ContratoAPI.UsuarioDTO.self, from: Data(json.utf8)).dominio()
        #expect(conta.faltaDocumento == true)
        #expect(conta.comTermosVersao("2026-11-16").faltaDocumento == true)
        let antigo = json.replacingOccurrences(of: ",\"falta_documento\":true", with: "")
        #expect(try ContratoAPI.decodificador().decode(ContratoAPI.UsuarioDTO.self, from: Data(antigo.utf8)).dominio().faltaDocumento == nil)
    }

    @Test("Janela abre pelo temporizador e fecha após presença; fila da mesma conta mantém acesso")
    func janelaEFila() throws {
        let vaga = VagaResumo(id: UUID(), funcao: "Teste", local: "Casa", regiaoAdministrativa: "Teste",
                             periodo: try Periodo(inicio: agora.addingTimeInterval(3600), fim: agora.addingTimeInterval(7200)), valor: Dinheiro(centavos: 10000))
        let turno = Turno(id: UUID(), posicaoID: UUID(), vaga: vaga,
                          contraparte: PerfilPublico(id: UUID(), tipo: .estabelecimento, nome: "Casa", reputacao: Reputacao(positivas: 0, total: 0, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)),
                          verificacao: .pendente, valorAcordado: vaga.valor, podeAvaliar: false)
        #expect(!DocumentoPendenteViewModel.liberaPresenca(turnos: [turno], pendentes: [], contaID: nil, agora: agora.addingTimeInterval(-1)))
        #expect(DocumentoPendenteViewModel.liberaPresenca(turnos: [turno], pendentes: [], contaID: nil, agora: agora))
        #expect(!DocumentoPendenteViewModel.liberaPresenca(turnos: [turno], pendentes: [], contaID: nil, agora: agora.addingTimeInterval(10801)))
        let id = UUID()
        let acao = AcaoPendente(tipo: .checkout, contaID: id, instanteDoToque: agora, chave: UUID())
        #expect(DocumentoPendenteViewModel.liberaPresenca(turnos: [], pendentes: [acao], contaID: id, agora: agora))
        #expect(!DocumentoPendenteViewModel.liberaPresenca(turnos: [], pendentes: [acao], contaID: UUID(), agora: agora))
    }

    @Test("Conta com estado suspensa e pendência abre contestação sem laço")
    func estadoSuspensa() async {
        let api = ApiDocumento(ativo: true, falta: true, estado: .suspensa)
        let modelo = DocumentoPendenteViewModel(api: api)
        await modelo.acompanhar(repositorio: api, fila: nil)
        #expect(modelo.suspensao?.estado == .suspensa)
        #expect(!modelo.exigeDocumento)
        #expect(!modelo.deveReavaliar)
        #expect(api.chamadasConta == 1)
    }

    @Test("Coleta recusa Unicode antes da rede e explica documento_invalido do servidor")
    func validarDocumentoPendente() async {
        let api = ApiDocumento(ativo: true, falta: true)
        let modelo = DocumentoPendenteViewModel(api: api)
        await modelo.atualizar(repositorio: api, fila: nil, consultarRede: true)
        for invalido in ["５２９９８２２４７２５", "12АBC34501DE35", "52998224725\n", "１２.ABC.345/01DE-35"] {
            modelo.documento = invalido
            await modelo.salvar()
            #expect(modelo.erro == "Documento inválido. Confira o CPF ou CNPJ informado.")
        }
        #expect(api.chamadasSalvar == 0)
        let erroDocumento = DecodificadorErroAPI.mapear(codigo: "documento_invalido", detalhes: nil)
        #expect(erroDocumento.codigo == .documentoInvalido)
        #expect(erroDocumento.codigoOriginal == "documento_invalido")
        let recusando = ApiDocumento(ativo: true, falta: true, erroAoSalvar: erroDocumento)
        let outro = DocumentoPendenteViewModel(api: recusando)
        await outro.atualizar(repositorio: recusando, fila: nil, consultarRede: true)
        outro.documento = "52998224725"
        await outro.salvar()
        #expect(recusando.chamadasSalvar == 1)
        #expect(outro.erro == "Documento inválido. Confira o CPF ou CNPJ informado.")
        #expect(outro.exigeDocumento)
    }

    @Test("409 documento_ja_em_uso: contratante é orientado a usar o CPF pessoal; profissional só vê o suporte")
    func documentoEmUsoPorPerfil() async {
        let erro = DecodificadorErroAPI.mapear(codigo: "documento_ja_em_uso", detalhes: nil)
        #expect(erro.codigoOriginal == "documento_ja_em_uso")
        let esperado: [(PerfilConta, String)] = [
            (.contratante, "Este documento já está em uso. Se você foi convidado para uma casa, informe o seu CPF pessoal. Se acha que é engano, fale com suporte@frilabr.com."),
            (.profissional, "Este documento já está em uso. Se acha que é engano, fale com suporte@frilabr.com."),
        ]
        for (perfil, texto) in esperado {
            let api = ApiDocumento(ativo: true, falta: true, perfil: perfil, erroAoSalvar: erro)
            let modelo = DocumentoPendenteViewModel(api: api)
            await modelo.atualizar(repositorio: api, fila: nil, consultarRede: true)
            modelo.documento = "52998224725"
            await modelo.salvar()
            #expect(api.chamadasSalvar == 1)
            #expect(modelo.erro == texto)
        }
    }

    @Test("Texto de apoio: contratante vê CPF/casa/convite; profissional mantém o antigo")
    func textoDeApoioPorPerfil() async {
        let esperado: [(PerfilConta, String)] = [
            (.contratante, "Informe seu CPF. Se você vai cadastrar uma casa, pode informar o CNPJ dela. Se foi convidado para uma casa, use o seu CPF."),
            (.profissional, "Para continuar, informe o documento da sua conta."),
        ]
        for (perfil, texto) in esperado {
            let api = ApiDocumento(ativo: true, falta: true, perfil: perfil)
            let modelo = DocumentoPendenteViewModel(api: api)
            await modelo.atualizar(repositorio: api, fila: nil, consultarRede: true)
            #expect(modelo.textoDeApoio == texto)
        }
        #expect(DocumentoPendenteViewModel(api: ApiDocumento(ativo: true, falta: true)).textoDeApoio == "Para continuar, informe o documento da sua conta.")
    }

    @Test("Suspensão durante leitura dos turnos chega à contestação")
    func suspensaNosTurnos() async {
        let api = ApiDocumento(ativo: true, falta: true, perfil: .profissional)
        let modelo = DocumentoPendenteViewModel(api: api)
        await modelo.atualizar(repositorio: api, fila: nil, consultarRede: true)
        #expect(modelo.suspensao == api.situacao)
        #expect(!modelo.exigeDocumento)
    }

    @Test("Instantes com fuso do servidor representam a mesma janela")
    func fusoDoServidor() throws {
        #expect(ContratoAPI.instante("2026-12-16T12:00:00-03:00") == ContratoAPI.instante("2026-12-16T15:00:00Z"))
        #expect(ContratoAPI.instante("2026-12-16T12:00:00") == nil)
    }

    @Test("Suspensa em minha_conta segue para contestação")
    func suspensa() async throws {
        let api = ApiDocumento(ativo: true, falta: true, suspensa: true)
        #expect(try await DestinoDaConta.avaliar(api: api) == .contaSuspensa(api.situacao))
        let modelo = DocumentoPendenteViewModel(api: api)
        await modelo.atualizar(repositorio: api, fila: nil, consultarRede: true)
        #expect(modelo.suspensao == api.situacao)
        #expect(!modelo.exigeDocumento)
    }
}

private final class ApiDocumento: ApiClienteEncaminhador, @unchecked Sendable {
    private let trava = NSLock()
    private var configuracoes = 0
    private var contas = 0
    private var salvamentos = 0
    var chamadasSalvar: Int { trava.withLock { salvamentos } }
    var chamadasConfiguracao: Int { trava.withLock { configuracoes } }
    var chamadasConta: Int { trava.withLock { contas } }
    let ativo: Bool
    let falta: Bool
    let suspensa: Bool
    let perfil: PerfilConta
    let estado: EstadoConta
    let erroAoSalvar: ErroDaApi?
    let situacao = SituacaoDaConta(estado: .suspensa, suspensao: nil)
    init(ativo: Bool, falta: Bool, suspensa: Bool = false, perfil: PerfilConta = .contratante, estado: EstadoConta = .ativa, erroAoSalvar: ErroDaApi? = nil) {
        self.ativo = ativo
        self.falta = falta
        self.suspensa = suspensa
        self.perfil = perfil
        self.estado = estado
        self.erroAoSalvar = erroAoSalvar
        super.init(base: ApiClienteEmMemoria(cenario: .contratante))
    }
    override func configuracaoDoApp() async throws -> ConfiguracaoApp {
        trava.withLock { configuracoes += 1 }
        return ConfiguracaoApp(versaoMinima: "1.0", versaoRecomendada: "1.0", mensagem: nil, urlDaLoja: URL(string: "https://exemplo.test")!, recursos: RecursosDoApp(documentoProfissionalObrigatorio: ativo))
    }
    override func minhaConta() async throws -> Conta {
        trava.withLock { contas += 1 }
        if suspensa { throw ErroDaApi(codigo: .semPermissao, detalhes: "conta_suspensa") }
        return try conta(falta: falta)
    }
    override func informarDocumento(_ documento: String) async throws -> Conta {
        trava.withLock { salvamentos += 1 }
        if let erroAoSalvar { throw erroAoSalvar }
        return try conta(falta: false)
    }
    override func meusTurnos() async throws -> [Turno] { throw ErroDaApi(codigo: .semPermissao, detalhes: "conta_suspensa") }
    override func situacaoDaConta() async throws -> SituacaoDaConta { situacao }
    private func conta(falta: Bool) throws -> Conta {
        Conta(id: UUID(), perfil: perfil, nome: "Teste", email: "teste@exemplo.test", nascimento: try DataCivil("1990-01-01"), estado: estado, faltaDocumento: falta)
    }
}
