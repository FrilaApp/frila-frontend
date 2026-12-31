import Foundation
import FrilaApresentacao
@testable import FrilaDados
import FrilaDominio
import Testing

@Suite("Preferências de chamada: Aceito chamadas diretas (busca, 0.2.88)")
@MainActor
struct PreferenciasBuscaTests {
    @Test("A versão do texto cabe no contrato (1 a 20 caracteres)")
    func versaoDoTexto() {
        #expect((1...20).contains(PreferenciasChamadaViewModel.versaoDoTextoDaBusca.count))
    }

    @Test("Aparece na busca só com o aceite ligado e sem pendência")
    func apareceNaBusca() {
        let vm = PreferenciasChamadaViewModel(api: ApiClienteEmMemoria(cenario: .buscaDeProfissionais))
        #expect(!vm.apareceNaBusca)
        vm.aceitaChamadas = true
        #expect(vm.apareceNaBusca) // sem resposta do servidor ainda, nada pendente
    }

    @Test("Sem mexer no Aceito chamadas diretas, salvar outra preferência não manda o campo (nem com a chave desligada)")
    func naoMandaSemMexer() async {
        let vm = PreferenciasChamadaViewModel(api: ApiQueLeOPerfil(cenario: .chamadaDireta)) // busca desligada
        await vm.carregar()
        vm.antecedenciaMinimaH = 12
        await vm.salvar()
        #expect(vm.sucesso)
        #expect(vm.erro == nil)
        #expect(!vm.aceitaChamadas)
        #expect(vm.pendenciasParaBusca.isEmpty)
    }

    @Test("Ligar manda aceita_chamadas com a versão do texto; a resposta traz as pendências")
    func ligarComVersaoDoTexto() async {
        // O dublê recusa ligar sem a versão (campo_obrigatorio): salvar com sucesso prova que ela foi.
        let vm = PreferenciasChamadaViewModel(api: ApiQueLeOPerfil(cenario: .buscaDeProfissionais))
        await vm.carregar()
        vm.aceitaChamadas = true
        await vm.salvar()
        #expect(vm.sucesso)
        #expect(vm.erro == nil)
        #expect(vm.aceitaChamadas)
        #expect(vm.apareceNaBusca == vm.pendenciasParaBusca.isEmpty)
    }

    @Test("Desligar zera as pendências e tira da busca")
    func desligar() async {
        let vm = PreferenciasChamadaViewModel(api: ApiQueLeOPerfil(cenario: .buscaDeProfissionais))
        await vm.carregar()
        vm.aceitaChamadas = true
        await vm.salvar()
        vm.aceitaChamadas = false
        await vm.salvar()
        #expect(vm.sucesso)
        #expect(!vm.aceitaChamadas)
        #expect(vm.pendenciasParaBusca.isEmpty)
        #expect(!vm.apareceNaBusca)
    }

    @Test("Com a chave da busca desligada, ligar volta como recurso desligado")
    func chaveDesligada() async {
        let vm = PreferenciasChamadaViewModel(api: ApiQueLeOPerfil(cenario: .chamadaDireta))
        await vm.carregar()
        vm.aceitaChamadas = true
        await vm.salvar()
        #expect(!vm.sucesso)
        #expect(vm.erro == TextosChamadaDireta.desligado)
    }

    // F-035.11 item 1: o toggle abria desligado mesmo ligado no servidor (achado J do QA).

    @Test("Servidor com aceita_chamadas ligado: a tela abre com tudo como está salvo")
    func abreComOQueOServidorGuardou() async {
        let pausa = Date(timeIntervalSince1970: 1_800_000_000)
        let api = ApiComPreferenciasSalvas(.salvas(PreferenciaChamadas(
            aceitaDeQuemJaTrabalhou: false, pausadoAte: pausa, antecedenciaMinimaH: 24, aceitaDe: .soCnpj,
            aceitaChamadas: true, pendenciasParaBusca: [.semRegiao]
        )))
        let vm = PreferenciasChamadaViewModel(api: api)

        await vm.carregar()

        #expect(vm.erro == nil)
        #expect(!vm.carregando)
        #expect(vm.aceitaChamadas)
        #expect(!vm.aceitaDeQuemJaTrabalhou)
        #expect(vm.pausarChamadas)
        #expect(vm.pausadoAte == pausa)
        #expect(vm.antecedenciaMinimaH == 24)
        #expect(vm.aceitaDe == .soCnpj)
        #expect(vm.pendenciasParaBusca == [.semRegiao])
        #expect(!vm.apareceNaBusca)
    }

    @Test("Abrir não conta como mexer: salvar outra preferência não reenvia aceita_chamadas")
    func abrirNaoReenviaOAceite() async {
        let api = ApiComPreferenciasSalvas(.salvas(PreferenciaChamadas(aceitaChamadas: true)))
        let vm = PreferenciasChamadaViewModel(api: api)
        await vm.carregar()

        vm.antecedenciaMinimaH = 48
        await vm.salvar()

        #expect(vm.sucesso)
        #expect(api.ultimaAlteracao?.aceitaChamadas == nil)
        #expect(api.ultimaAlteracao?.versaoTextoBusca == nil)
        #expect(api.ultimaAlteracao?.antecedenciaMinimaH == 48)
    }

    // A pausa pode ter sido posta em outro aparelho depois desta leitura: sem mexer nela, a tela não a manda.
    @Test("Salvar outra preferência não manda a pausa")
    func salvarSemMexerNaPausaNaoAManda() async {
        let api = ApiComPreferenciasSalvas(.semPreferencias)
        let vm = PreferenciasChamadaViewModel(api: api)
        await vm.carregar()

        vm.antecedenciaMinimaH = 48
        await vm.salvar()

        #expect(api.ultimaAlteracao?.removerPausa == false)
        #expect(api.ultimaAlteracao?.pausadoAte == nil)
    }

    @Test("Mexer na pausa manda o que a pessoa escolheu, e só daquela vez")
    func mexerNaPausaManda() async {
        let pausa = Date(timeIntervalSince1970: 1_800_000_000)
        let api = ApiComPreferenciasSalvas(.salvas(PreferenciaChamadas(pausadoAte: pausa)))
        let vm = PreferenciasChamadaViewModel(api: api)
        await vm.carregar()

        vm.pausarChamadas = false
        await vm.salvar()
        #expect(api.ultimaAlteracao?.removerPausa == true)

        // Sem mexer em mais nada, não há o que gravar: nenhum pedido novo, e a tela confirma.
        api.esquecerUltimaAlteracao()
        await vm.salvar()
        #expect(api.ultimaAlteracao == nil)
        #expect(vm.sucesso)

        let outraData = pausa.addingTimeInterval(86_400)
        vm.pausarChamadas = true
        vm.pausadoAte = outraData
        await vm.salvar()
        #expect(api.ultimaAlteracao?.pausadoAte == outraData)
        #expect(api.ultimaAlteracao?.removerPausa == false)
    }

    @Test("Ligar e desligar antes de salvar não manda a pausa nem o aceite")
    func idaEVoltaNaoManda() async {
        let api = ApiComPreferenciasSalvas(.semPreferencias)
        let vm = PreferenciasChamadaViewModel(api: api)
        await vm.carregar()

        vm.pausarChamadas = true
        vm.pausarChamadas = false
        vm.aceitaChamadas = true
        vm.aceitaChamadas = false
        await vm.salvar()

        #expect(api.ultimaAlteracao == nil)
        #expect(vm.sucesso)
    }

    @Test("Mudar só a data manda a pausa; voltar ao mesmo dia, não")
    func mudarSoAData() async {
        let pausa = Date(timeIntervalSince1970: 1_800_000_000)
        let api = ApiComPreferenciasSalvas(.salvas(PreferenciaChamadas(pausadoAte: pausa)))
        let vm = PreferenciasChamadaViewModel(api: api)
        await vm.carregar()

        vm.pausadoAte = pausa.addingTimeInterval(86_400)
        vm.pausadoAte = pausa.addingTimeInterval(60)
        await vm.salvar()
        #expect(api.ultimaAlteracao == nil)

        let outroDia = pausa.addingTimeInterval(86_400)
        vm.pausadoAte = outroDia
        await vm.salvar()
        #expect(api.ultimaAlteracao?.pausadoAte == outroDia)
        #expect(api.ultimaAlteracao?.removerPausa == false)
    }

    @Test("Salva a pausa e o aceite, mudar depois só a antecedência não os manda de novo")
    func depoisDeSalvarNaoRepete() async {
        let api = ApiComPreferenciasSalvas(.semPreferencias)
        let vm = PreferenciasChamadaViewModel(api: api)
        await vm.carregar()

        vm.pausarChamadas = true
        vm.aceitaChamadas = true
        await vm.salvar()
        #expect(api.ultimaAlteracao?.pausadoAte != nil)
        #expect(api.ultimaAlteracao?.aceitaChamadas == true)

        vm.antecedenciaMinimaH = 48
        await vm.salvar()
        #expect(api.ultimaAlteracao?.pausadoAte == nil)
        #expect(api.ultimaAlteracao?.removerPausa == false)
        #expect(api.ultimaAlteracao?.aceitaChamadas == nil)
        #expect(api.ultimaAlteracao?.antecedenciaMinimaH == 48)
    }

    @Test("Gravação que falha não vira referência: repetir manda de novo")
    func falhaERepeticaoManda() async {
        let api = ApiComPreferenciasSalvas(.salvas(PreferenciaChamadas(pausadoAte: Date(timeIntervalSince1970: 1_800_000_000))))
        let vm = PreferenciasChamadaViewModel(api: api)
        await vm.carregar()
        api.falharProximaGravacao()

        vm.pausarChamadas = false
        vm.aceitaChamadas = true
        await vm.salvar()
        #expect(!vm.sucesso)

        await vm.salvar()
        #expect(vm.sucesso)
        #expect(api.ultimaAlteracao?.removerPausa == true)
        #expect(api.ultimaAlteracao?.aceitaChamadas == true)
    }

    @Test("Servidor sem preferencia_chamadas: a tela abre com os padrões e sem erro")
    func semPreferenciasSalvas() async {
        let vm = PreferenciasChamadaViewModel(api: ApiComPreferenciasSalvas(.semPreferencias))

        await vm.carregar()

        #expect(vm.erro == nil)
        #expect(!vm.aceitaChamadas)
        #expect(vm.aceitaDeQuemJaTrabalhou)
        #expect(!vm.pausarChamadas)
        #expect(vm.antecedenciaMinimaH == 6)
        #expect(vm.aceitaDe == .todos)
    }

    @Test("Erro ao ler as preferências mostra a mensagem e não deixa a tela carregando",
          arguments: [ErroDaApi(codigo: .semRede), ErroDaApi(codigo: .naoAutenticado), ErroDaApi(codigo: .desconhecido)])
    func erroAoLer(erro: ErroDaApi) async {
        let vm = PreferenciasChamadaViewModel(api: ApiComPreferenciasSalvas(.falha(erro)))

        await vm.carregar()

        #expect(vm.erro == TextosChamadaDireta.erro)
        #expect(!vm.carregando)
        #expect(!vm.aceitaChamadas)
    }

    // Revisão do #792 (Lince F, IMPORTANTE 1): sem a leitura, a tela mostra os padrões; gravar por cima
    // tiraria a pausa e voltaria a 6 h e a "todos" no servidor.
    @Test("Leitura falhou: salvar não grava os padrões por cima do servidor")
    func leituraFalhouNaoGrava() async {
        let api = ApiComPreferenciasSalvas(.falha(ErroDaApi(codigo: .semRede)))
        let vm = PreferenciasChamadaViewModel(api: api)

        await vm.carregar()
        await vm.salvar()

        #expect(api.ultimaAlteracao == nil)
        #expect(!vm.sucesso)
        #expect(!vm.podeSalvar)
    }

    @Test("Antes da leitura o Salvar fica desligado; com a leitura certa, liga")
    func salvarSoDepoisDaLeitura() async {
        let vm = PreferenciasChamadaViewModel(api: ApiComPreferenciasSalvas(.semPreferencias))
        #expect(!vm.podeSalvar)

        await vm.carregar()

        #expect(vm.podeSalvar)
    }

    @Test("Tentar de novo depois da falha: a leitura dá certo, mostra o que o servidor tem e o Salvar volta")
    func tentarDeNovoReligaOSalvar() async {
        let pausa = Date(timeIntervalSince1970: 1_800_000_000)
        let api = ApiComPreferenciasSalvas(.falhaUmaVez(ErroDaApi(codigo: .semRede), PreferenciaChamadas(
            aceitaDeQuemJaTrabalhou: true, pausadoAte: pausa, antecedenciaMinimaH: 24, aceitaDe: .soCnpj
        )))
        let vm = PreferenciasChamadaViewModel(api: api)

        await vm.carregar()
        #expect(vm.erro == TextosChamadaDireta.erro)
        #expect(!vm.podeSalvar)

        await vm.carregar()

        #expect(vm.erro == nil)
        #expect(vm.podeSalvar)
        #expect(vm.pausarChamadas)
        #expect(vm.antecedenciaMinimaH == 24)
        #expect(vm.aceitaDe == .soCnpj)
        vm.aceitaDe = .todos
        await vm.salvar()
        #expect(api.ultimaAlteracao?.aceitaDe == .todos)
        // O que não foi mexido não vai: o servidor mantém o que tem.
        #expect(api.ultimaAlteracao?.antecedenciaMinimaH == nil)
        #expect(api.ultimaAlteracao?.pausadoAte == nil)
        #expect(api.ultimaAlteracao?.removerPausa == false)
    }
}

/// O servidor visto pela tela de preferências: devolve o perfil com as preferências salvas (ou um erro)
/// e guarda o último pedido de alteração. Tudo o mais vem do dublê em memória.
private final class ApiComPreferenciasSalvas: ApiClienteEncaminhador, @unchecked Sendable {
    enum Servidor {
        case salvas(PreferenciaChamadas)
        case semPreferencias
        case falha(ErroDaApi)
        /// Falha na 1ª leitura e devolve as preferências nas seguintes ("Tentar de novo").
        case falhaUmaVez(ErroDaApi, PreferenciaChamadas)
    }

    private let servidor: Servidor
    private let trava = NSLock()
    private var _ultimaAlteracao: AlteracaoPreferenciaChamadas?
    private var leituras = 0
    private var gravadas = PreferenciaChamadas()
    private var falhar = false

    init(_ servidor: Servidor) {
        self.servidor = servidor
        super.init(base: ApiClienteEmMemoria(cenario: .buscaDeProfissionais))
    }

    var ultimaAlteracao: AlteracaoPreferenciaChamadas? { trava.withLock { _ultimaAlteracao } }
    func falharProximaGravacao() { trava.withLock { falhar = true } }
    func esquecerUltimaAlteracao() { trava.withLock { _ultimaAlteracao = nil } }

    override func meuPerfilDetalhado() async throws -> PerfilProfissionalDetalhado {
        // O perfil profissional vem de um dublê de profissional; o cenário da busca é de contratante.
        let perfil = try await ApiClienteEmMemoria().meuPerfilProfissional()
        switch servidor {
        case let .salvas(preferencias): return PerfilProfissionalDetalhado(perfil: perfil, preferenciaChamadas: preferencias)
        case .semPreferencias: return PerfilProfissionalDetalhado(perfil: perfil)
        case let .falha(erro): throw erro
        case let .falhaUmaVez(erro, preferencias):
            let primeira = trava.withLock { leituras += 1; return leituras == 1 }
            if primeira { throw erro }
            return PerfilProfissionalDetalhado(perfil: perfil, preferenciaChamadas: preferencias)
        }
    }

    override func definirPreferenciaChamadas(_ preferencias: AlteracaoPreferenciaChamadas) async throws -> PreferenciaChamadas {
        try trava.withLock {
            _ultimaAlteracao = preferencias
            if falhar {
                falhar = false
                throw ErroDaApi(codigo: .semRede)
            }
            if case let .salvas(lidas) = servidor, gravadas == PreferenciaChamadas() { gravadas = lidas }
            gravadas = PreferenciaChamadas(
                aceitaDeQuemJaTrabalhou: preferencias.aceitaDeQuemJaTrabalhou ?? gravadas.aceitaDeQuemJaTrabalhou,
                pausadoAte: preferencias.removerPausa ? nil : preferencias.pausadoAte ?? gravadas.pausadoAte,
                antecedenciaMinimaH: preferencias.antecedenciaMinimaH ?? gravadas.antecedenciaMinimaH,
                aceitaChamadas: preferencias.aceitaChamadas ?? gravadas.aceitaChamadas
            )
            return gravadas
        }
    }
}

/// Um cenário do dublê em memória cuja leitura das preferências dá certo (sem preferências salvas): os cenários
/// de chamada são de contratante e não têm perfil profissional. O resto, inclusive salvar, vai ao cenário.
final class ApiQueLeOPerfil: ApiClienteEncaminhador, @unchecked Sendable {
    convenience init(cenario: ApiClienteEmMemoria.Cenario) {
        self.init(base: ApiClienteEmMemoria(cenario: cenario))
    }

    override func meuPerfilDetalhado() async throws -> PerfilProfissionalDetalhado {
        PerfilProfissionalDetalhado(perfil: try await ApiClienteEmMemoria().meuPerfilProfissional())
    }
}
