import FrilaDados
import FrilaDominio
import MapKit
import Testing
@testable import FrilaApresentacao

/// Busca de lugares que só responde quando o teste manda, e que ignora o cancelamento.
@MainActor
private final class BuscaMuda {
    private(set) var consultas = 0
    private var espera: CheckedContinuation<Void, Never>?

    /// Responde sempre sem endereço: `MKMapItem` não atravessa a continuação.
    func consultar() async -> [MKMapItem] {
        consultas += 1
        await withCheckedContinuation { espera = $0 }
        return []
    }

    func responder() {
        espera?.resume()
        espera = nil
    }
}

/// Buscas que respondem na ordem que o teste escolher.
@MainActor
private final class BuscasEmFila {
    private(set) var consultas = 0
    private var esperas: [Int: CheckedContinuation<Void, Never>] = [:]
    private let respostas: [[MKMapItem]]

    init(_ respostas: [[MKMapItem]]) { self.respostas = respostas }

    func consultar() async -> [MKMapItem] {
        let numero = consultas
        consultas += 1
        await withCheckedContinuation { esperas[numero] = $0 }
        return respostas[numero]
    }

    func responder(_ numero: Int) { esperas.removeValue(forKey: numero)?.resume() }
}

@MainActor
@Suite("Busca de endereço que não traz endereço diz por quê")
struct BuscaDeEnderecoTests {
    private func cadastro(
        prazo: Duration = .seconds(30), _ buscar: @escaping @MainActor (MKLocalSearch.Request) async throws -> [MKMapItem]
    ) -> CadastroEstabelecimentoViewModel {
        let viewModel = CadastroEstabelecimentoViewModel(
            cadastrar: { _ in throw ErroDaApi(codigo: .desconhecido) }, prazoDoMapa: prazo, buscarLugares: buscar
        )
        viewModel.endereco = "Setor Comercial Sul"
        return viewModel
    }

    @Test("Nada encontrado, com a resposta vazia ou com o erro de nada encontrado do MapKit")
    func nadaEncontrado() async {
        let vazia = cadastro { _ in [] }
        await vazia.buscarEndereco()
        #expect(vazia.avisoDaBusca == .nadaEncontrado)

        let erro = cadastro { _ in throw MKError(.placemarkNotFound) }
        await erro.buscarEndereco()
        #expect(erro.avisoDaBusca == .nadaEncontrado)
    }

    @Test("Busca que estoura o prazo diz que não deu; sem rede, diz que está sem conexão")
    func prazoESemRede() async {
        let servico = BuscaMuda()
        let comRede = cadastro(prazo: .milliseconds(50)) { _ in await servico.consultar() }
        comRede.monitor = RedeDeTeste(true)
        await comRede.buscarEndereco()
        #expect(comRede.avisoDaBusca == .falha)
        #expect(!comRede.carregandoBusca)
        servico.responder()

        let semRede = cadastro { _ in throw MKError(.serverFailure) }
        semRede.monitor = RedeDeTeste(false)
        await semRede.buscarEndereco()
        #expect(semRede.avisoDaBusca == .semRede)
    }

    @Test("A frase só aparece com a resposta em mãos e some quando o texto muda")
    func naoFalaEnquantoDigita() async {
        let servico = BuscaMuda()
        let viewModel = cadastro { _ in await servico.consultar() }
        let busca = Task { await viewModel.buscarEndereco() }
        while servico.consultas == 0 { await Task.yield() }
        #expect(viewModel.avisoDaBusca == nil)
        viewModel.endereco += " Quadra 2"
        servico.responder()
        await busca.value
        #expect(viewModel.avisoDaBusca == nil, "a resposta é do texto que já não está no campo")

        let vazia = cadastro { _ in [] }
        await vazia.buscarEndereco()
        vazia.endereco += "1"
        #expect(vazia.avisoDaBusca == nil)
    }

    @Test("A falha com o aparelho em rede não manda conferir a conexão")
    func falhaSemCulparAConexao() {
        #expect(!AvisoDaBusca.falha.texto.localizedCaseInsensitiveContains("conexão"))
    }

    @Test("Busca antiga que termina depois não grava por cima da nova")
    func antigaNaoGrava() async {
        let item = MKMapItem(placemark: MKPlacemark(coordinate: CLLocationCoordinate2D(latitude: -15.79, longitude: -47.88)))
        let buscas = BuscasEmFila([[], [item]])
        let casa = cadastro { _ in await buscas.consultar() }
        let antiga = Task { await casa.buscarEndereco() }
        while buscas.consultas == 0 { await Task.yield() }
        casa.endereco = "Setor Comercial Norte"
        let nova = Task { await casa.buscarEndereco() }
        while buscas.consultas == 1 { await Task.yield() }
        buscas.responder(1)
        await nova.value
        buscas.responder(0)
        await antiga.value
        #expect(casa.sugestoes == [item])
        #expect(casa.avisoDaBusca == nil)

        let doPerfil = BuscasEmFila([[], [item]])
        let perfil = PerfilProfissionalViewModel(api: ApiClienteEmMemoria(), buscarPontoBase: { _ in await doPerfil.consultar() })
        perfil.enderecoTexto = "Setor Comercial Sul"
        let primeira = Task { await perfil.buscarEndereco() }
        while doPerfil.consultas == 0 { await Task.yield() }
        perfil.enderecoTexto = "Setor Comercial Norte"
        let segunda = Task { await perfil.buscarEndereco() }
        while doPerfil.consultas == 1 { await Task.yield() }
        doPerfil.responder(1)
        await segunda.value
        doPerfil.responder(0)
        await primeira.value
        #expect(perfil.sugestoes == [item])
    }

    @Test("O ponto base do profissional diz o mesmo")
    func pontoBase() async {
        let viewModel = PerfilProfissionalViewModel(api: ApiClienteEmMemoria(), buscarPontoBase: { _ in [] })
        viewModel.enderecoTexto = "Setor Comercial Sul"
        await viewModel.buscarEndereco()
        #expect(viewModel.avisoDaBusca == .nadaEncontrado)
        viewModel.enderecoTexto += " Quadra 2"
        #expect(viewModel.avisoDaBusca == nil)
    }
}
