@testable import FrilaApresentacao
import Foundation
import FrilaDominio
import Testing

/// O servidor de mentira dos convites: a lista que ele devolve e como responde ao cancelamento.
private actor ServidorDeConvites {
    var pendentes: [ConvitePendente]
    var falhaDaLista: Error?
    var falhaDoCancelamento: Error?
    var falhaDoConvite: Error?
    /// O pedido chega e apaga, mas a resposta se perde.
    var apagaAntesDeFalhar = false
    private(set) var leituras = 0
    private(set) var cancelados: [UUID] = []
    private var porteira: CheckedContinuation<Void, Never>?
    private var segurar = false
    var idDoProximoConvite: UUID?
    private var segurarLeitura = false
    private var porteiraDaLeitura: CheckedContinuation<Void, Never>?

    init(_ pendentes: [ConvitePendente]) { self.pendentes = pendentes }

    func falharLista(_ erro: Error?) { falhaDaLista = erro }
    func falharCancelamento(_ erro: Error?, apaga: Bool = false) { falhaDoCancelamento = erro; apagaAntesDeFalhar = apaga }
    func falharConvite(_ erro: Error?) { falhaDoConvite = erro }
    func proximoConvite(_ id: UUID?) { idDoProximoConvite = id }
    func segurarCancelamento() { segurar = true }
    func soltarCancelamento() { segurar = false; porteira?.resume(); porteira = nil }

    func segurarProximaLeitura() { segurarLeitura = true }
    func soltarLeitura() { porteiraDaLeitura?.resume(); porteiraDaLeitura = nil }

    func listar() async throws -> [ConvitePendente] {
        leituras += 1
        if let falhaDaLista { throw falhaDaLista }
        // A resposta é a do momento em que o pedido chegou, mesmo que ela demore a voltar.
        let resposta = pendentes
        if segurarLeitura {
            segurarLeitura = false
            await withCheckedContinuation { porteiraDaLeitura = $0 }
        }
        return resposta
    }

    func cancelar(_ id: UUID) async throws {
        cancelados.append(id)
        if segurar { await withCheckedContinuation { porteira = $0 } }
        if let falhaDoCancelamento {
            if apagaAntesDeFalhar { pendentes.removeAll { $0.id == id } }
            throw falhaDoCancelamento
        }
        pendentes.removeAll { $0.id == id }
    }

    func convidar() throws -> ConviteDeMembro {
        if let falhaDoConvite { throw falhaDoConvite }
        return ConviteDeMembro(id: idDoProximoConvite, token: String(repeating: "ef", count: 32), expiraEm: nil)
    }
}

private final class ApiSemConfiguracaoLida: ApiClienteEncaminhador, @unchecked Sendable {
    private(set) var pedidosDeConfiguracao = 0
    private(set) var leiturasDeConvites = 0

    override func recursosDaSessao() async -> RecursosDoApp? { nil }
    override func configuracaoDoApp() async throws -> ConfiguracaoApp {
        pedidosDeConfiguracao += 1
        return try await super.configuracaoDoApp()
    }
    override func convitesDaCasa(estabelecimentoID: UUID) async throws -> [ConvitePendente] {
        leiturasDeConvites += 1
        return []
    }
}

/// Convites pendentes e "Cancelar convite" (RF21, US24; contrato 0.2.158), atrás de `recursos.cancelar_convite`.
@MainActor
@Suite("Equipe da casa: convites pendentes e cancelar (0.2.158)")
struct ConvitesPendentesViewModelTests {
    private let casa = UUID(uuidString: "30000000-0000-0000-0000-000000000001")!
    private let a = ConvitePendente(id: UUID(uuidString: "94000000-0000-0000-0000-000000000001")!, email: "joana@exemplo.com", papel: .operador)
    private let b = ConvitePendente(id: UUID(uuidString: "94000000-0000-0000-0000-000000000002")!, email: "bruno@exemplo.com", papel: .administrador)

    private func modelo(_ servidor: ServidorDeConvites, papel: PapelMembro? = .administrador, ligado: Bool = true) -> EquipeDaCasaViewModel {
        EquipeDaCasaViewModel(
            estabelecimentoID: casa, nomeDaCasa: "Casa de Exemplo", papel: papel, prazo: .seconds(5),
            listar: { _ in [] },
            convidar: { _, _, _ in try await servidor.convidar() },
            remover: { _, _ in },
            transferir: { _, _ in },
            convitesLigados: { ligado },
            listarConvites: { _ in try await servidor.listar() },
            cancelar: { try await servidor.cancelar($0) },
            montarLink: { ConviteDaCasa.link(origem: OrigemDaWeb.dev, token: $0) }
        )
    }

    private func abrir(_ servidor: ServidorDeConvites) async -> EquipeDaCasaViewModel {
        let vm = modelo(servidor)
        await vm.carregarConvites()
        return vm
    }

    private func cancelar(_ convite: ConvitePendente, em vm: EquipeDaCasaViewModel) async {
        vm.pedirCancelamento(convite)
        await vm.confirmarCancelamento()
    }

    private func gerar(em vm: EquipeDaCasaViewModel) async {
        vm.email = "nova@exemplo.com"
        await vm.gerarConvite()
    }

    @Test("O e-mail mostrado quebra entre quaisquer letras, sem mudar o endereço")
    func emailQuebraSemHifen() {
        let mostrado = "bruno@exemplo.com".quebravelSemHifen
        #expect(mostrado.replacingOccurrences(of: "\u{200B}", with: "") == "bruno@exemplo.com")
        #expect(mostrado.unicodeScalars.filter { $0 == "\u{200B}" }.count == "bruno@exemplo.com".count - 1)
    }

    @Test("Ligado, o administrador vê os pendentes")
    func leOsPendentes() async {
        let vm = await abrir(ServidorDeConvites([a, b]))
        #expect(vm.convitesPendentes == .conteudo([a, b]))
    }

    @Test("Desligado, ou sem ser administrador, a tela não muda e o pedido nem sai")
    func desligadoNaoPede() async {
        for (papel, ligado) in [(PapelMembro.administrador, false), (PapelMembro.operador, true)] {
            let servidor = ServidorDeConvites([a])
            let vm = modelo(servidor, papel: papel, ligado: ligado)
            await vm.carregarConvites()
            vm.pedirCancelamento(a)
            await vm.confirmarCancelamento()
            #expect(vm.convitesPendentes == .oculto)
            #expect(await servidor.leituras == 0)
            #expect(await servidor.cancelados.isEmpty)
        }
    }

    @Test("Servidor sem a função: nem lista, nem erro")
    func semAFuncao() async {
        let servidor = ServidorDeConvites([a])
        await servidor.falharLista(ErroDaApi(codigo: .desconhecido, codigoOriginal: "PGRST202"))
        let vm = await abrir(servidor)
        #expect(vm.convitesPendentes == .oculto)
        #expect(vm.erroDaAcao == nil)
        #expect(vm.mensagemDosConvites == nil)
    }

    @Test("Limite ou falta de rede não escondem a lista: dizem que não deu para ler")
    func falhaPassageiraMostraErro() async {
        for codigo in [CodigoErroAPI.limiteExcedido, .semRede] {
            let servidor = ServidorDeConvites([a])
            await servidor.falharLista(ErroDaApi(codigo: codigo))
            let vm = await abrir(servidor)
            guard case .erro = vm.convitesPendentes else { Issue.record("esperava erro, veio \(vm.convitesPendentes)"); continue }
        }
    }

    @Test("Só cancela depois da confirmação, e o sucesso tira o convite e avisa")
    func cancelaComConfirmacao() async {
        let servidor = ServidorDeConvites([a, b])
        let vm = await abrir(servidor)

        vm.pedirCancelamento(a)
        #expect(vm.conviteACancelar == a)
        #expect(await servidor.cancelados.isEmpty)
        vm.desistirDoCancelamento()
        await vm.confirmarCancelamento()
        #expect(await servidor.cancelados.isEmpty)

        await cancelar(a, em: vm)
        #expect(await servidor.cancelados == [a.id])
        #expect(vm.convitesPendentes == .conteudo([b]))
        #expect(vm.mensagemDosConvites == TextosDaEquipeDaCasa.conviteCancelado)
        #expect(vm.erroDaAcao == nil)
    }

    @Test("Com a releitura falhando depois do sucesso, o cancelado sai da lista mesmo assim")
    func sucessoSemReleitura() async {
        let servidor = ServidorDeConvites([a, b])
        let vm = await abrir(servidor)
        await servidor.falharLista(ErroDaApi(codigo: .semRede))
        await cancelar(a, em: vm)
        #expect(vm.convitesPendentes == .conteudo([b]))
        #expect(vm.mensagemDosConvites == TextosDaEquipeDaCasa.conviteCancelado)
    }

    @Test("O link do convite cancelado sai da tela quando o pedido sai, com ou sem resposta, e não volta", arguments: [true, false])
    func linkCanceladoNaoVolta(respondeu: Bool) async {
        let servidor = ServidorDeConvites([a])
        await servidor.proximoConvite(a.id)
        let vm = await abrir(servidor)
        await gerar(em: vm)
        #expect(vm.convite != nil)

        await servidor.falharCancelamento(respondeu ? nil : ErroDaApi(codigo: .semRede))
        await servidor.segurarCancelamento()
        vm.pedirCancelamento(a)
        let envio = Task { await vm.confirmarCancelamento() }
        // Espera limitada: se o pedido não sair, o teste falha em vez de ficar preso.
        for _ in 0..<2000 {
            if await !servidor.cancelados.isEmpty { break }
            try? await Task.sleep(for: .milliseconds(1))
        }
        #expect(await servidor.cancelados == [a.id])
        #expect(vm.convite == nil, "o link não é oferecido enquanto o cancelamento está em voo")
        await servidor.soltarCancelamento()
        await envio.value
        #expect(vm.convite == nil)

        // Um convite novo que falha não traz o link antigo de volta.
        await servidor.falharConvite(ErroDaApi(codigo: .semRede))
        await gerar(em: vm)
        #expect(vm.convite == nil)
    }

    @Test("Cancelar outro convite deixa o link deste")
    func cancelarOutroGuardaOLink() async {
        let servidor = ServidorDeConvites([a, b])
        await servidor.proximoConvite(a.id)
        let vm = await abrir(servidor)
        await gerar(em: vm)
        await cancelar(b, em: vm)
        #expect(vm.convite != nil)
    }

    @Test("O aviso de sucesso sai no envio seguinte e nunca acompanha outro erro")
    func sucessoNaoAcompanhaErro() async {
        let servidor = ServidorDeConvites([a, b])
        let vm = await abrir(servidor)

        await servidor.falharConvite(ErroDaApi(codigo: .semRede))
        await gerar(em: vm)
        #expect(vm.erroDoConvite != nil)
        await cancelar(a, em: vm)
        #expect(vm.erroDoConvite == nil)
        #expect(vm.mensagemDosConvites == TextosDaEquipeDaCasa.conviteCancelado)

        await gerar(em: vm)
        #expect(vm.erroDoConvite != nil)
        #expect(vm.mensagemDosConvites == nil)

        await cancelar(b, em: vm)
        await servidor.falharConvite(nil)
        await gerar(em: vm)
        #expect(vm.mensagemDosConvites == nil)
    }

    @Test("Recusas do cancelamento: o texto de cada uma, sem aviso de sucesso, e a lista é relida")
    func recusas() async {
        let casos: [(ErroDaApi, String)] = [
            (ErroDaApi(codigo: .desconhecido, codigoOriginal: "convite_ja_aceito"), TextosDaEquipeDaCasa.conviteJaAceito),
            (ErroDaApi(codigo: .desconhecido, codigoOriginal: "convite_expirado"), TextosDaEquipeDaCasa.conviteExpirado),
            (ErroDaApi(codigo: .naoEncontrado), TextosDaEquipeDaCasa.conviteNaoPendente),
            (ErroDaApi(codigo: .semPermissao, detalhes: CodigoErroAPI.contaSuspensa.rawValue), TextosDaEquipeDaCasa.contaSuspensaNoConvite),
            (ErroDaApi(codigo: .desconhecido, codigoOriginal: "perfil_incompativel"), TextosDaEquipeDaCasa.perfilIncompativel),
            (ErroDaApi(codigo: .semRede), TextosDaEquipeDaCasa.cancelamentoSemResposta),
        ]
        for (erro, texto) in casos {
            let servidor = ServidorDeConvites([a])
            let vm = await abrir(servidor)
            await servidor.falharCancelamento(erro)
            await cancelar(a, em: vm)
            #expect(vm.mensagemDosConvites == texto)
            #expect(await servidor.leituras == 2)
        }
    }

    @Test("Resposta perdida depois de apagar: a lista relida mostra que ele saiu")
    func respostaPerdida() async {
        let servidor = ServidorDeConvites([a, b])
        let vm = await abrir(servidor)
        await servidor.falharCancelamento(ErroDaApi(codigo: .semRede), apaga: true)
        await cancelar(a, em: vm)
        #expect(vm.convitesPendentes == .conteudo([b]))
        #expect(vm.mensagemDosConvites == TextosDaEquipeDaCasa.conviteNaoPendente)
    }

    @Test("Sem resposta e com a releitura falhando, a lista é dada como desatualizada até uma leitura que dê certo")
    func respostaPerdidaSemReleitura() async {
        let servidor = ServidorDeConvites([a, b])
        let vm = await abrir(servidor)
        await servidor.falharCancelamento(ErroDaApi(codigo: .semRede), apaga: true)
        await servidor.falharLista(ErroDaApi(codigo: .semRede))
        await cancelar(a, em: vm)

        #expect(vm.convitesDesatualizados)
        #expect(vm.mensagemDosConvites == TextosDaEquipeDaCasa.cancelamentoSemResposta)
        vm.pedirCancelamento(a)
        #expect(vm.conviteACancelar == nil, "na lista desatualizada não se cancela")

        // Consultar de novo, ainda sem rede: segue desatualizada.
        await vm.carregarConvites()
        #expect(vm.convitesDesatualizados)

        await servidor.falharLista(nil)
        await vm.carregarConvites()
        #expect(!vm.convitesDesatualizados)
        #expect(vm.convitesPendentes == .conteudo([b]))
        #expect(vm.mensagemDosConvites == TextosDaEquipeDaCasa.conviteNaoPendente)
    }

    @Test("Sem resposta e sem ter apagado: a releitura que dá certo mantém o convite e não conclui que saiu")
    func respostaPerdidaComOConviteDePe() async {
        let servidor = ServidorDeConvites([a])
        let vm = await abrir(servidor)
        await servidor.falharCancelamento(ErroDaApi(codigo: .semRede))
        await cancelar(a, em: vm)
        #expect(!vm.convitesDesatualizados)
        #expect(vm.convitesPendentes == .conteudo([a]))
        #expect(vm.mensagemDosConvites == TextosDaEquipeDaCasa.cancelamentoSemResposta)
    }

    @Test("Gerar com o e-mail vazio tira o aviso de cancelado antes de reclamar do e-mail")
    func emailVazioDepoisDeCancelar() async {
        let servidor = ServidorDeConvites([a])
        let vm = await abrir(servidor)
        await cancelar(a, em: vm)
        vm.email = ""
        await vm.gerarConvite()
        #expect(vm.erroDoEmail == TextosDaEquipeDaCasa.emailInvalido)
        #expect(vm.mensagemDosConvites == nil)
    }

    @Test("Sem a configuração lida na sessão, o recurso vale desligado e nenhum pedido sai")
    func configuracaoNaoLida() async {
        let api = ApiSemConfiguracaoLida()
        let vm = EquipeDaCasaViewModel(api: api, estabelecimentoID: casa, nomeDaCasa: "Casa de Exemplo", papel: .administrador)
        await vm.carregarConvites()
        #expect(vm.convitesPendentes == .oculto)
        #expect(api.pedidosDeConfiguracao == 0)
        #expect(api.leiturasDeConvites == 0)
    }

    @Test("A releitura que falha fora do cancelamento também deixa a lista desatualizada")
    func releituraQueFalhaForaDoCancelamento() async {
        let servidor = ServidorDeConvites([a])
        let vm = await abrir(servidor)
        await servidor.falharLista(ErroDaApi(codigo: .semRede))
        await gerar(em: vm)
        #expect(vm.convitesDesatualizados)
        #expect(vm.convitesPendentes == .conteudo([a]))

        await servidor.falharLista(nil)
        await vm.carregarConvites()
        #expect(!vm.convitesDesatualizados)
    }

    @Test("Lista vazia e desatualizada não diz que não há convite pendente")
    func vaziaEDesatualizada() async {
        let servidor = ServidorDeConvites([])
        let vm = await abrir(servidor)
        #expect(vm.mostraSemConvites)
        await servidor.falharLista(ErroDaApi(codigo: .semRede))
        await gerar(em: vm)
        #expect(!vm.mostraSemConvites)
    }

    @Test("A leitura que saiu antes do cancelamento e chega depois não traz o convite de volta")
    func respostaAntigaDepoisDoCancelamento() async {
        let servidor = ServidorDeConvites([a, b])
        let vm = await abrir(servidor)
        await servidor.segurarProximaLeitura()
        let antiga = Task { await vm.carregarConvites() }
        for _ in 0..<2000 {
            if await servidor.leituras == 2 { break }
            try? await Task.sleep(for: .milliseconds(1))
        }
        #expect(await servidor.leituras == 2)

        await cancelar(a, em: vm)
        await servidor.soltarLeitura()
        await antiga.value

        #expect(vm.convitesPendentes == .conteudo([b]))
        #expect(vm.mensagemDosConvites == TextosDaEquipeDaCasa.conviteCancelado)
    }

    @Test("403 sem detalhes tira a administração, a lista e o link")
    func perdeAAdministracao() async {
        let servidor = ServidorDeConvites([a])
        let vm = await abrir(servidor)
        await servidor.falharCancelamento(ErroDaApi(codigo: .semPermissao))
        await cancelar(a, em: vm)
        #expect(!vm.podeGerenciar)
        #expect(vm.convitesPendentes == .oculto)
        #expect(vm.mensagemDosConvites == nil)
        #expect(vm.erroDaAcao == TextosDaEquipeDaCasa.soAdministrador)
    }

    @Test("Cancelar numa função que sumiu volta à tela de hoje, sem erro")
    func cancelarSemAFuncao() async {
        let servidor = ServidorDeConvites([a])
        let vm = await abrir(servidor)
        await servidor.falharCancelamento(ErroDaApi(codigo: .desconhecido, codigoOriginal: "PGRST202"))
        await cancelar(a, em: vm)
        #expect(vm.convitesPendentes == .oculto)
        #expect(vm.mensagemDosConvites == nil)
        #expect(vm.erroDaAcao == nil)
    }

    @Test("Gerar um convite relê os pendentes")
    func gerarReleOsPendentes() async {
        let servidor = ServidorDeConvites([a])
        let vm = await abrir(servidor)
        await gerar(em: vm)
        #expect(await servidor.leituras == 2)
    }
}
