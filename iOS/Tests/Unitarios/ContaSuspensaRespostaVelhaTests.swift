import Foundation
@testable import FrilaApresentacao
import FrilaDominio
import Testing

/// As consultas da situação respondem na ordem que o teste mandar, para a mais velha chegar por último.
@MainActor
private final class Consultas {
    private(set) var pendentes: [CheckedContinuation<SituacaoDaConta, any Error>] = []
    private(set) var reativacoes = 0

    func consultar() async throws -> SituacaoDaConta {
        try await withCheckedThrowingContinuation { pendentes.append($0) }
    }

    func esperar(_ quantas: Int) async {
        while pendentes.count < quantas { await Task.yield() }
    }

    func responder(_ indice: Int, _ situacao: SituacaoDaConta) { pendentes[indice].resume(returning: situacao) }

    func contarReativacao() { reativacoes += 1 }

    func falhar(_ indice: Int) { pendentes[indice].resume(throwing: ErroDaApi(codigo: .semRede)) }
}

@MainActor
@Suite("Conta suspensa: resposta velha não vale")
struct ContaSuspensaRespostaVelhaTests {
    nonisolated private static let protocolo = Protocolo(
        ocorrenciaID: UUID(uuidString: "11111111-2222-3333-4444-555555555555")!, tipo: .contestacao,
        criadaEm: Date(timeIntervalSince1970: 1_800_000_000),
        prazoRespostaAte: DataCivil.deSaoPaulo(Date(timeIntervalSince1970: 1_800_400_000))!)

    nonisolated private static func suspensa(_ motivo: String) -> SituacaoDaConta {
        SituacaoDaConta(estado: .suspensa, suspensao: Suspensao(
            motivo: motivo, desde: Date(timeIntervalSince1970: 1_799_000_000), contestacao: nil))
    }

    private static let ativa = SituacaoDaConta(estado: .ativa, suspensao: nil)

    private func modelo(_ consultas: Consultas, situacao: SituacaoDaConta) -> ContaSuspensaViewModel {
        let protocolo = Self.protocolo
        return ContaSuspensaViewModel(
            situacao: situacao,
            obterSituacao: { try await consultas.consultar() },
            enviarContestacaoAcao: { _ in protocolo },
            aoReativar: { consultas.contarReativacao() })
    }

    @Test("Duas voltas: a resposta antiga não apaga o texto escrito na suspensão nova")
    func respostaVelhaNaoApagaOTexto() async {
        let consultas = Consultas()
        let vm = modelo(consultas, situacao: Self.suspensa("A"))
        let primeira = Task { await vm.conferirNaVolta() }
        await consultas.esperar(1)
        let segunda = Task { await vm.conferirNaVolta() }
        await consultas.esperar(2)

        consultas.responder(1, Self.suspensa("B"))
        await segunda.value
        vm.abrirFormularioContestacao()
        vm.relato = "Escrevi sobre a suspensão B"
        consultas.responder(0, Self.suspensa("A"))
        await primeira.value

        #expect(vm.motivo == "B")
        #expect(vm.relato == "Escrevi sobre a suspensão B")
        #expect(vm.mostrarFormularioContestacao)
    }

    @Test("Uma consulta pedida antes do envio não apaga o protocolo quando responde depois")
    func respostaVelhaNaoApagaOProtocolo() async {
        let consultas = Consultas()
        let vm = modelo(consultas, situacao: Self.suspensa("B"))
        let antiga = Task { await vm.conferirNaVolta() }
        await consultas.esperar(1)

        vm.abrirFormularioContestacao()
        vm.relato = "Contesto a suspensão B"
        await vm.enviarContestacao()
        #expect(vm.protocolo != nil)
        consultas.responder(0, Self.suspensa("A"))
        await antiga.value

        #expect(vm.protocolo != nil, "o protocolo do envio continua na tela")
        #expect(vm.motivo == "B")
        #expect(!vm.podeContestar)
    }

    @Test("A leitura da abertura que chega depois da volta não vale")
    func aberturaVelhaNaoVolta() async {
        let consultas = Consultas()
        let vm = modelo(consultas, situacao: Self.suspensa("A"))
        let abertura = Task { await vm.carregar() }
        await consultas.esperar(1)
        let volta = Task { await vm.conferirNaVolta() }
        await consultas.esperar(2)

        consultas.responder(1, Self.suspensa("B"))
        await volta.value
        consultas.responder(0, Self.suspensa("A"))
        await abertura.value

        #expect(vm.motivo == "B")
    }

    @Test("Com a conta já trocada, a resposta da anterior não reativa nada, mesmo antes de a tarefa ser cancelada")
    func contaTrocadaNaoReativa() async {
        let consultas = Consultas()
        let vm = ContaSuspensaViewModel(
            situacao: Self.suspensa("A"),
            obterSituacao: { try await consultas.consultar() },
            enviarContestacaoAcao: { _ in Self.protocolo },
            contaAindaVale: { false },
            rascunho: RascunhoDaContestacao(),
            aoReativar: { consultas.contarReativacao() })
        let consulta = Task { await vm.conferirNaVolta() }
        await consultas.esperar(1)
        consultas.responder(0, Self.ativa)
        await consulta.value

        #expect(consultas.reativacoes == 0)
    }

    @Test("A consulta de uma tela que já saiu não reativa nada", arguments: [false, true])
    func consultaDeTelaQueSaiuNaoReativa(naAbertura: Bool) async {
        let consultas = Consultas()
        let vm = modelo(consultas, situacao: Self.suspensa("A"))
        // A tela da conta A é desmontada (a pessoa saiu e entrou em outra) e a tarefa dela é cancelada.
        let consulta = Task { if naAbertura { await vm.carregar() } else { await vm.conferirNaVolta() } }
        await consultas.esperar(1)
        consulta.cancel()
        consultas.responder(0, Self.ativa)
        await consulta.value

        #expect(consultas.reativacoes == 0)
        #expect(!vm.contaReativada)
    }

    /// A guarda abre a tela só com "suspensa": o motivo e o protocolo vêm da leitura.
    private static let semDetalhes = SituacaoDaConta(estado: .suspensa, suspensao: nil)

    @Test("A volta que falha não derruba a leitura inicial que ia dar certo")
    func voltaQueFalhaNaoDerrubaALeituraInicial() async {
        let consultas = Consultas()
        let vm = modelo(consultas, situacao: Self.semDetalhes)
        let abertura = Task { await vm.carregar() }
        await consultas.esperar(1)
        let volta = Task { await vm.conferirNaVolta() }
        await consultas.esperar(2)

        consultas.falhar(1)
        await volta.value
        consultas.responder(0, Self.suspensa("B"))
        await abertura.value

        #expect(vm.motivo == "B")
        #expect(vm.podeContestar)
        #expect(vm.mensagemErro == nil, "a falha que ficou para trás não continua na tela")
    }

    @Test("Sem a situação, não libera a contestação: mostra a falha e deixa tentar de novo")
    func semSituacaoNaoLibera() async {
        let consultas = Consultas()
        let vm = modelo(consultas, situacao: Self.semDetalhes)
        let abertura = Task { await vm.carregar() }
        await consultas.esperar(1)
        consultas.falhar(0)
        await abertura.value

        #expect(!vm.podeContestar)
        #expect(vm.mensagemErro != nil)

        let nova = Task { await vm.carregar() }
        await consultas.esperar(2)
        consultas.responder(1, Self.suspensa("B"))
        await nova.value
        #expect(vm.podeContestar)
        #expect(vm.mensagemErro == nil)
    }

    @Test("O protocolo que chega na volta tira o erro do envio que ficou sem resposta")
    func protocoloTiraOErroDoEnvio() async {
        let consultas = Consultas()
        let vm = ContaSuspensaViewModel(
            situacao: Self.suspensa("A"),
            obterSituacao: { try await consultas.consultar() },
            enviarContestacaoAcao: { _ in throw ErroDaApi(codigo: .semRede) })
        vm.abrirFormularioContestacao()
        vm.relato = "Peço a revisão da suspensão"
        await vm.enviarContestacao()
        #expect(vm.mensagemErro == TextosContaSuspensa.erroSemRede)

        let volta = Task { await vm.conferirNaVolta() }
        await consultas.esperar(1)
        consultas.responder(0, SituacaoDaConta(estado: .suspensa, suspensao: Suspensao(
            motivo: "A", desde: Date(timeIntervalSince1970: 1_799_000_000), contestacao: Self.protocolo)))
        await volta.value

        #expect(vm.protocolo == Self.protocolo)
        #expect(vm.mensagemErro == nil)
    }

    @Test("A tela recriada recupera o texto só da mesma suspensão, e a sessão encerrada o esquece")
    func rascunhoSoDaMesmaSuspensao() {
        let sessao = SessaoDaConta()
        func tela(_ motivo: String) -> ContaSuspensaViewModel {
            ContaSuspensaViewModel(
                situacao: Self.suspensa(motivo), obterSituacao: { Self.suspensa(motivo) },
                enviarContestacaoAcao: { _ in Self.protocolo }, rascunho: sessao.rascunho)
        }
        let primeira = tela("A")
        primeira.abrirFormularioContestacao()
        primeira.relato = "Peço a revisão da suspensão"

        let recriada = tela("A")
        #expect(recriada.relato == "Peço a revisão da suspensão")
        #expect(recriada.mostrarFormularioContestacao)
        #expect(tela("B").relato.isEmpty)

        sessao.encerrar()
        #expect(tela("A").relato.isEmpty)
    }

    @Test("Sem a situação na abertura, o texto volta quando ela é lida")
    func rascunhoVoltaComALeitura() async {
        let sessao = SessaoDaConta()
        let situacao = Self.suspensa("A")
        let primeira = ContaSuspensaViewModel(
            situacao: situacao, obterSituacao: { situacao },
            enviarContestacaoAcao: { _ in Self.protocolo }, rascunho: sessao.rascunho)
        primeira.abrirFormularioContestacao()
        primeira.relato = "Peço a revisão da suspensão"

        let semSituacao = ContaSuspensaViewModel(
            obterSituacao: { situacao }, enviarContestacaoAcao: { _ in Self.protocolo }, rascunho: sessao.rascunho)
        #expect(semSituacao.relato.isEmpty)
        await semSituacao.carregar()

        #expect(semSituacao.relato == "Peço a revisão da suspensão")
        #expect(semSituacao.mostrarFormularioContestacao)
    }
}
