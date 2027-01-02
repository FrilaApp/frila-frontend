import Foundation
import FrilaDominio
import Observation

public struct ServicoEmEdicao: Identifiable, Equatable {
    public var id: UUID { funcao.id }
    let funcao: Funcao
    var habilitado: Bool
    var dados: ServicoOferecido
    var valor: String
    var valorMaximo: String

    init(funcao: Funcao, existente: ServicoOferecido?) {
        self.funcao = funcao; habilitado = existente != nil
        dados = existente ?? ServicoOferecido(funcaoID: funcao.id, unidade: .aCombinar)
        valor = existente?.valorCentavos.map(Self.texto) ?? ""
        valorMaximo = existente?.valorMaxCentavos.map(Self.texto) ?? ""
    }

    private static func texto(_ centavos: Int) -> String { "\(centavos / 100)," + String(format: "%02d", centavos % 100) }

    static func centavos(_ texto: String) throws -> Int? {
        let texto = texto.trimmingCharacters(in: .whitespacesAndNewlines)
        if texto.isEmpty { return nil }
        guard texto.range(of: #"^[0-9]{1,5}(,[0-9]{1,2})?$"#, options: .regularExpression) != nil,
              let decimal = Decimal(string: texto.replacingOccurrences(of: ",", with: "."), locale: Locale(identifier: "en_US_POSIX")) else {
            throw ErroDaApi(codigo: .campoInvalido, detalhes: "valor_centavos")
        }
        return NSDecimalNumber(decimal: decimal * 100).intValue
    }

    func oferta() throws -> ServicoOferecido {
        var oferta = dados
        // Sai aparado, do jeito que foi contado.
        oferta.itensInclusos = dados.itensInclusos.flatMap { $0.aparadoParaEnvio.isEmpty ? nil : $0.aparadoParaEnvio }
        oferta.descricaoPacote = dados.descricaoPacote?.aparadoParaEnvio
        oferta.valorCentavos = dados.unidade == .aCombinar ? nil : try Self.centavos(valor)
        do { oferta.valorMaxCentavos = try Self.centavos(valorMaximo) }
        catch { throw ErroDaApi(codigo: .campoInvalido, detalhes: "valor_max_centavos") }
        try oferta.validar()
        return oferta
    }

    /// A unidade escolhida pela pessoa: trocar limpa os campos da anterior. A linha que chega pronta de uma leitura
    /// não passa por aqui, e fica como veio.
    var unidade: UnidadePreco {
        get { dados.unidade }
        set {
            guard newValue != dados.unidade else { return }
            dados.unidade = newValue
            trocarUnidade()
        }
    }

    mutating func trocarUnidade() {
        dados.valorMaxCentavos = nil; valorMaximo = ""
        dados.horasIncluidas = dados.unidade == .diaria ? 8 : nil
        dados.minimoHoras = nil; dados.duracaoTipicaH = nil; dados.atePessoas = nil
        dados.descricaoPacote = dados.unidade == .pacote ? "" : nil
        dados.minimoPessoas = dados.unidade == .porPessoa ? 1 : nil
    }
}

@MainActor @Observable
public final class ServicosDoProfissionalViewModel {
    var rascunhos: [ServicoEmEdicao] = []
    private(set) var especialidades: [UUID: [Especialidade]] = [:]
    private(set) var carregando = false
    private(set) var carregou = false
    private(set) var salvando = false
    private(set) var sucesso = false
    private(set) var erro: ErroDaApi?
    private(set) var funcaoComErro: UUID?
    /// Os serviços com texto no campo que o servidor recusou. A recusa diz o campo, não o serviço.
    private(set) var rascunhosRecusados: [ServicoEmEdicao.ID] = []
    /// Cresce a cada recusa de texto, para a tela levar até o campo mesmo quando a recusa se repete.
    private(set) var recusasDeTexto = 0
    var textoRecusado: Bool { !rascunhosRecusados.isEmpty }
    private let api: any ApiCliente

    /// Os serviços mudaram em outro aparelho e nada foi gravado: o que está salvo, em uma linha.
    private(set) var conflito: String?

    /// As linhas como o servidor as tinha na última leitura ou gravação: a igual a elas não foi mexida.
    @ObservationIgnored private var lido: [ServicoEmEdicao] = []
    /// A `versao_dos_servicos` do que a pessoa viu.
    @ObservationIgnored private var versaoVista: String?
    /// A leitura feita depois do conflito, guardada até a pessoa escolher.
    @ObservationIgnored private var salvoNoConflito: Leitura?

    private struct Leitura {
        let rascunhos: [ServicoEmEdicao]
        let especialidades: [UUID: [Especialidade]]
        let salvos: ServicosComVersao
    }

    public init(api: any ApiCliente) { self.api = api }

    func usarOSalvo() {
        guard let leitura = salvoNoConflito else { return }
        adotar(leitura, rascunhos: leitura.rascunhos)
    }

    /// Fica a linha em que a pessoa mexeu; as outras passam a mostrar o salvo. Quem grava é o "Salvar".
    func manterOQueEstaNaTela() {
        guard let leitura = salvoNoConflito else { return }
        adotar(leitura, rascunhos: leitura.rascunhos.map { salvo in
            guard let naTela = rascunhos.first(where: { $0.id == salvo.id }),
                  let antes = lido.first(where: { $0.id == salvo.id }), naTela != antes else { return salvo }
            return naTela
        })
    }

    private func adotar(_ leitura: Leitura, rascunhos novos: [ServicoEmEdicao]) {
        rascunhos = novos
        especialidades = leitura.especialidades
        lido = leitura.rascunhos
        versaoVista = leitura.salvos.versao
        salvoNoConflito = nil
        conflito = nil
        erro = nil
        funcaoComErro = nil
        rascunhosRecusados = []
    }

    private func ler() async throws -> Leitura {
        let api = api
        let perfil = try await PrazoDaAbertura.esperar(.seconds(15)) { try await api.meuPerfilProfissional() }
        let salvos = try await PrazoDaAbertura.esperar(.seconds(15)) { try await api.servicosComVersao() }
        var catalogo: [UUID: [Especialidade]] = [:]
        for funcao in perfil.funcoes {
            let todas = try await PrazoDaAbertura.esperar(.seconds(15)) { try await api.especialidades(funcaoID: funcao.id) }
            catalogo[funcao.id] = todas.filter { $0.ativo == true && $0.funcaoID == funcao.id }
        }
        let linhas = perfil.funcoes.map { funcao in
            ServicoEmEdicao(funcao: funcao, existente: salvos.servicos.first { $0.id == funcao.id }?.servico)
        }
        return Leitura(rascunhos: linhas, especialidades: catalogo, salvos: salvos)
    }

    /// Nada foi gravado: lê o que está salvo sem trocar a tela. Sem essa leitura, fica só a recusa.
    private func avisarConflito(_ falha: ErroDaApi) async {
        guard let leitura = try? await ler() else {
            erro = falha
            return
        }
        salvoNoConflito = leitura
        conflito = resumo(leitura)
    }

    /// O salvo em uma linha; se a tela difere dele em algo que a linha não mostra, ela avisa.
    private func resumo(_ leitura: Leitura) -> String {
        let salvos = leitura.salvos.servicos.map {
            "\($0.funcao.nome): \(TextosDosServicos.resumoDoServico($0.servico) ?? TextosDosServicos.unidade($0.servico.unidade))"
        }
        let linha = TextosDoConflito.salvoAgora(salvos.isEmpty ? TextosDoConflito.nenhumServico : salvos.joined(separator: "; "))
        let escondida = leitura.rascunhos.contains { salvo in
            guard salvo.habilitado, let naTela = rascunhos.first(where: { $0.id == salvo.id }), naTela.habilitado else { return false }
            return Self.foraDoResumo(naTela) != Self.foraDoResumo(salvo)
        }
        return escondida ? "\(linha). \(TextosDoConflito.outrosDetalhes)" : linha
    }

    /// O que a linha do salvo não diz: tudo menos a unidade, o valor e as horas da diária.
    private static func foraDoResumo(_ rascunho: ServicoEmEdicao) -> ServicoOferecido {
        var dados = rascunho.dados
        dados.unidade = .aCombinar
        dados.valorCentavos = nil
        dados.horasIncluidas = nil
        // "250" digitado e "250,00" do servidor são o mesmo valor, e espaço nas pontas não é diferença.
        dados.valorMaxCentavos = try? ServicoEmEdicao.centavos(rascunho.valorMaximo)
        dados.itensInclusos = dados.itensInclusos.flatMap { $0.aparadoParaEnvio.isEmpty ? nil : $0.aparadoParaEnvio }
        dados.descricaoPacote = dados.descricaoPacote.flatMap { $0.aparadoParaEnvio.isEmpty ? nil : $0.aparadoParaEnvio }
        dados.especialidadeIDs = dados.especialidadeIDs.flatMap { $0.isEmpty ? nil : $0.sorted { $0.uuidString < $1.uuidString } }
        return dados
    }

    func limparSucesso() { sucesso = false }

    func carregar() async {
        guard !carregando, !carregou else { return }
        carregando = true; erro = nil
        defer { carregando = false }
        do {
            let leitura = try await ler()
            adotar(leitura, rascunhos: leitura.rascunhos)
            carregou = true
        } catch { self.erro = (error as? ErroDaApi) ?? ErroDaApi(codigo: .respostaInvalida) }
    }

    func salvar() async {
        guard carregou, !salvando, conflito == nil else { return }
        salvando = true; sucesso = false; erro = nil; funcaoComErro = nil; rascunhosRecusados = []
        defer { salvando = false }
        let sessao = api.sessaoDaAcao().sessao
        do {
            var ofertas: [ServicoOferecido] = []
            for rascunho in rascunhos where rascunho.habilitado {
                funcaoComErro = rascunho.id
                ofertas.append(try rascunho.oferta())
            }
            funcaoComErro = nil
            let enviados = rascunhos
            let (servicos, versao) = (ofertas, versaoVista)
            let gravado = try await SessaoDaAcao.$esperada.withValue(sessao) {
                try await api.definirServicos(servicos, versaoVista: versao)
            }
            (lido, versaoVista) = (enviados, gravado.versao)
            sucesso = true
        } catch {
            let falha = (error as? ErroDaApi) ?? ErroDaApi(codigo: .respostaInvalida)
            if falha.codigo == .perfilMudou {
                await avisarConflito(falha)
                return
            }
            erro = falha
            // Com a função marcada, a recusa é da conferência do aparelho, antes do envio.
            if funcaoComErro == nil { marcarTextoRecusado(falha) }
        }
    }

    private func marcarTextoRecusado(_ falha: ErroDaApi) {
        guard falha.codigo == .campoInvalido, let campo = falha.detalhes, ["descricao_pacote", "inclui"].contains(campo) else { return }
        rascunhosRecusados = rascunhos.filter {
            let texto = campo == "inclui" ? $0.dados.itensInclusos : $0.dados.descricaoPacote
            return $0.habilitado && texto?.isEmpty == false
        }.map(\.id)
        if textoRecusado { recusasDeTexto += 1 }
    }
}
