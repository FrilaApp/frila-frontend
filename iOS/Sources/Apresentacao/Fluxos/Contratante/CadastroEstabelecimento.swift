import FrilaDominio
import MapKit
import Observation
import SwiftUI

private enum TextosCadastro {
    static let titulo = String(localized: "Dados do negócio", bundle: bundleApresentacao)
    static let subtitulo = String(localized: "Conta de contratante", bundle: bundleApresentacao)
    static let nome = String(localized: "Nome", bundle: bundleApresentacao)
    static let nomeCampo = String(localized: "Nome do estabelecimento", bundle: bundleApresentacao)
    static let documento = String(localized: "Documento", bundle: bundleApresentacao)
    static let documentoCampo = String(localized: "CNPJ ou CPF", bundle: bundleApresentacao)
    static let tipo = String(localized: "Tipo", bundle: bundleApresentacao)
    static let tipoCampo = String(localized: "Tipo do estabelecimento", bundle: bundleApresentacao)
    static let endereco = String(localized: "Endereço", bundle: bundleApresentacao)
    static let buscarEndereco = String(localized: "Buscar endereço", bundle: bundleApresentacao)
    static let buscarEnderecoAjuda = String(localized: "Pesquisa o endereço digitado e atualiza o mapa", bundle: bundleApresentacao)
    static let selecionarEnderecoAjuda = String(localized: "Seleciona este endereço e ajusta o marcador no mapa", bundle: bundleApresentacao)
    static let regiaoAdministrativa = String(localized: "Região Administrativa", bundle: bundleApresentacao)
    static let selecioneRegiaoAdministrativa = String(localized: "Selecione a Região Administrativa", bundle: bundleApresentacao)
    static let selecionar = String(localized: "Selecionar", bundle: bundleApresentacao)
    static let regiaoAdministrativaAjuda = String(localized: "A Região Administrativa do DF onde o estabelecimento fica. Ex.: Plano Piloto, Águas Claras, Taguatinga.", bundle: bundleApresentacao)
    static let ponto = String(localized: "Ponto do estabelecimento", bundle: bundleApresentacao)
    static let pontoNaoMarcado = String(localized: "Ponto ainda não marcado", bundle: bundleApresentacao)
    static let mapa = String(localized: "Mapa do estabelecimento", bundle: bundleApresentacao)
    static let dicaMapa = String(localized: "Ajuste o ponto movendo o marcador no mapa.", bundle: bundleApresentacao)
    static let dicaMarcador = String(localized: "Arraste para ajustar o ponto do estabelecimento no mapa", bundle: bundleApresentacao)
    static let responsavel = String(localized: "Responsável", bundle: bundleApresentacao)
    static let salvarEPublicar = String(localized: "Salvar e publicar a primeira vaga", bundle: bundleApresentacao)
    static let continuar = String(localized: "Continuar", bundle: bundleApresentacao)
    static let publicarVaga = String(localized: "Publicar vaga", bundle: bundleApresentacao)
    static let documentoDuplicado = String(localized: "Este documento já está cadastrado.", bundle: bundleApresentacao)
    static let documentoDuplicadoMensagem = String(localized: "CNPJ ou CPF: este documento já tem um estabelecimento no Frila. Se o negócio é seu, entre com o e-mail usado nesse cadastro.", bundle: bundleApresentacao)
    static let ajudaSobCta = String(localized: "Revise o CNPJ ou CPF para seguir.", bundle: bundleApresentacao)
    static let falha = String(localized: "Não foi possível cadastrar o estabelecimento. Tente novamente.", bundle: bundleApresentacao)
    static let muitasTentativas = String(localized: "Você tentou muitas vezes. Espere uma hora e tente de novo.", bundle: bundleApresentacao)
    static let confiraCampo = String(localized: "Confira o campo indicado.", bundle: bundleApresentacao)
    static let campoObrigatorio = String(localized: "Preencha este campo.", bundle: bundleApresentacao)
    static let campoInvalido = String(localized: "Confira o valor informado.", bundle: bundleApresentacao)
    static let alimentacao = String(localized: "Alimentação", bundle: bundleApresentacao)
    static let evento = String(localized: "Evento", bundle: bundleApresentacao)
    static let varejo = String(localized: "Varejo", bundle: bundleApresentacao)
    static let logistica = String(localized: "Logística", bundle: bundleApresentacao)
    static let servicoDomestico = String(localized: "Serviço doméstico", bundle: bundleApresentacao)
    static let outro = String(localized: "Outro", bundle: bundleApresentacao)
}

/// Metadados administrativos obtidos por geocodificação reversa de uma coordenada.
public struct MetadadosDeLocal: Equatable, Sendable {
    public let area: String?
    public let codigoDoPais: String?

    public init(area: String? = nil, codigoDoPais: String? = nil) {
        self.area = area
        self.codigoDoPais = codigoDoPais
    }
}

@MainActor @Observable
public final class CadastroEstabelecimentoViewModel {
    public var nome = ""
    public var documento = ""
    public var tipo: TipoEstabelecimento = .foodService
    public var endereco: String = "" {
        didSet { if endereco != oldValue { avisoDaBusca = nil } }
    }
    /// Por que a última busca não trouxe endereço. Some quando o texto muda.
    public private(set) var avisoDaBusca: AvisoDaBusca?
    @ObservationIgnored public var monitor: (any MonitorDeConexao)?
    @ObservationIgnored private var buscaMaisNova = 0
    /// Região Administrativa do DF, obrigatória desde o contrato 0.2.20. Texto livre: quem informa é a casa.
    public var regiaoAdministrativa = ""
    public var ponto: CLLocationCoordinate2D?
    /// O que o geocodificador disse sobre o endereço escolhido na busca. Só vale enquanto o marcador
    /// continua no ponto da busca: arrastado, a conferência do DF passa a usar só a coordenada.
    private var enderecoEscolhido: EnderecoEscolhido?
    public private(set) var alvoDaCamera: CLLocationCoordinate2D?
    public var sugestoes: [MKMapItem] = []
    public var carregandoBusca = false
    public private(set) var enviando = false
    public private(set) var erro: ErroDeCadastroEstabelecimento?
    public private(set) var concluido = false
    public private(set) var estabelecimentoCriado: Estabelecimento?
    private let cadastrar: (CadastroEstabelecimento) async throws -> Estabelecimento
    private let consultarLocal: (Double, Double) async throws -> MetadadosDeLocal?
    private let prazoDoMapa: Duration
    private let buscarLugares: (@MainActor (MKLocalSearch.Request) async throws -> [MKMapItem])?

    public init(
        api: any ApiCliente,
        consultarLocal: @escaping (Double, Double) async throws -> MetadadosDeLocal? = CadastroEstabelecimentoViewModel.consultarLocalComGeocoder,
        prazoDoMapa: Duration = PrazoDaAbertura.padrao,
        buscarLugares: (@MainActor (MKLocalSearch.Request) async throws -> [MKMapItem])? = nil
    ) {
        cadastrar = { try await api.cadastrarEstabelecimento($0) }
        self.consultarLocal = consultarLocal
        self.prazoDoMapa = prazoDoMapa
        self.buscarLugares = buscarLugares
    }

    public init(
        cadastrar: @escaping (CadastroEstabelecimento) async throws -> Estabelecimento,
        consultarLocal: @escaping (Double, Double) async throws -> MetadadosDeLocal? = { _, _ in nil },
        prazoDoMapa: Duration = PrazoDaAbertura.padrao,
        buscarLugares: (@MainActor (MKLocalSearch.Request) async throws -> [MKMapItem])? = nil
    ) {
        self.cadastrar = cadastrar
        self.consultarLocal = consultarLocal
        self.prazoDoMapa = prazoDoMapa
        self.buscarLugares = buscarLugares
    }

    public static func consultarLocalComGeocoder(latitude: Double, longitude: Double) async throws -> MetadadosDeLocal? {
        try await ConsultaAoServicoDeMapas.lugar(latitude: latitude, longitude: longitude)
    }

    public var documentoFormatado: String {
        get { Self.formatarDocumento(documento) }
        set { atualizarDocumento(newValue) }
    }

    static func formatarDocumento(_ texto: String) -> String {
        let digitos = normalizarDocumento(texto)
        if digitos.count <= 11, digitos.allSatisfy(\.isNumber) {
            return Self.mascara(digitos, padroes: [(3, "."), (6, "."), (9, "-")])
        }
        return Self.mascara(digitos, padroes: [(2, "."), (5, "."), (8, "/"), (12, "-")])
    }

    public func atualizarDocumento(_ texto: String) { documento = Self.normalizarDocumento(texto) }

    /// O rótulo que vem junto no texto colado. Só conta com espaço, dois-pontos ou ponto depois: sem separador,
    /// as mesmas letras podem ser o começo de um CNPJ com letras. A máscara nunca põe "CPF" ou "CNPJ" juntos.
    private static let rotuloDoDocumento = #"^\s*(?i:cpf|cnpj)(?=[\s:.])"#

    /// Até 14 caracteres. Letra (maiúscula) só nas 12 primeiras posições, que é o CNPJ com letras; as 2 últimas são número.
    static func normalizarDocumento(_ texto: String) -> String {
        var valor = ""
        let semRotulo = texto.replacingOccurrences(of: rotuloDoDocumento, with: "", options: .regularExpression)
        for caractere in semRotulo where caractere.isASCII && valor.count < 14 {
            if caractere.isNumber || (caractere.isLetter && valor.count < 12) { valor += caractere.uppercased() }
        }
        return valor
    }

    public func buscarEndereco() async {
        let perguntado = endereco
        guard !perguntado.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        buscaMaisNova += 1
        let esta = buscaMaisNova
        carregandoBusca = true
        defer { if esta == buscaMaisNova { carregandoBusca = false } }
        avisoDaBusca = nil
        let request = Self.requisicaoDeBusca(para: perguntado)
        let resposta = await BuscaDeEndereco.perguntar(monitor: monitor, prazo: prazoDoMapa) { [buscarLugares] in
            if let buscarLugares { return try await buscarLugares(request) }
            return try await ConsultaAoServicoDeMapas.buscar(request)
        }
        // Só a busca mais nova grava, e só se o que foi perguntado ainda é o que está no campo.
        guard esta == buscaMaisNova, perguntado == endereco else { return }
        sugestoes = resposta.itens
        avisoDaBusca = resposta.aviso
    }

    /// O Distrito Federal inteiro (o retângulo de `CoberturaDoDF`). Só inclina a busca: sem isso, um CEP ou um
    /// "S1" digitado volta com resultados de qualquer lugar do país.
    static let regiaoDaBusca = MKCoordinateRegion(
        center: CLLocationCoordinate2D(latitude: -15.775, longitude: -47.795),
        span: MKCoordinateSpan(latitudeDelta: 0.57, longitudeDelta: 1.01)
    )

    /// A busca de endereço: inclinada para o DF e só com endereços e locais, sem regiões nem cidades soltas.
    static func requisicaoDeBusca(para texto: String) -> MKLocalSearch.Request {
        let request = MKLocalSearch.Request()
        request.naturalLanguageQuery = texto
        request.region = regiaoDaBusca
        request.resultTypes = [.address, .pointOfInterest]
        return request
    }

    /// O texto que vai para o campo Endereço. O `title` do MapKit costuma já começar pelo nome do item
    /// ("S1, Gama, DF" para o item "S1"); nesse caso o nome não entra de novo.
    static func textoDoEndereco(nome: String?, titulo: String?, atual: String) -> String {
        let nome = nome?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let titulo = titulo?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !titulo.isEmpty else { return nome.isEmpty ? atual : nome }
        guard !nome.isEmpty else { return titulo }
        let comparacao: String.CompareOptions = [.caseInsensitive, .diacriticInsensitive]
        return titulo.range(of: nome, options: comparacao.union(.anchored)) != nil ? titulo : "\(nome), \(titulo)"
    }

    /// As 35 Regiões Administrativas oficiais do Distrito Federal (fonte oficial GDF / SEGOV: https://segov.df.gov.br/category/administracoes-regionais).
    public static let regioesAdministrativas: [String] = [
        "Água Quente",
        "Águas Claras",
        "Arapoanga",
        "Arniqueira",
        "Brazlândia",
        "Candangolândia",
        "Ceilândia",
        "Cruzeiro",
        "Fercal",
        "Gama",
        "Guará",
        "Itapoã",
        "Jardim Botânico",
        "Lago Norte",
        "Lago Sul",
        "Núcleo Bandeirante",
        "Paranoá",
        "Park Way",
        "Planaltina",
        "Plano Piloto",
        "Recanto das Emas",
        "Riacho Fundo",
        "Riacho Fundo II",
        "Samambaia",
        "Santa Maria",
        "São Sebastião",
        "SCIA / Estrutural",
        "SIA",
        "Sobradinho",
        "Sobradinho II",
        "Sol Nascente/Pôr do Sol",
        "Sudoeste/Octogonal",
        "Taguatinga",
        "Varjão",
        "Vicente Pires"
    ]

    private struct RegraCasamentoRA {
        let regex: NSRegularExpression
        let regiao: String

        init?(padrao: String, regiao: String) {
            guard let regex = try? NSRegularExpression(pattern: padrao, options: [.caseInsensitive]) else { return nil }
            self.regex = regex
            self.regiao = regiao
        }
    }

    private static let regrasDeCasamento: [RegraCasamentoRA] = [
        RegraCasamentoRA(padrao: #"\b(riacho\s+fundo\s+(ii|2))\b"#, regiao: "Riacho Fundo II"),
        RegraCasamentoRA(padrao: #"\b(sobradinho\s+(ii|2))\b"#, regiao: "Sobradinho II"),
        RegraCasamentoRA(padrao: #"\briacho\s+fundo\b"#, regiao: "Riacho Fundo"),
        RegraCasamentoRA(padrao: #"\bsobradinho\b"#, regiao: "Sobradinho"),
        RegraCasamentoRA(padrao: #"\bagua\s+quente\b"#, regiao: "Água Quente"),
        RegraCasamentoRA(padrao: #"\baguas\s+claras\b"#, regiao: "Águas Claras"),
        RegraCasamentoRA(padrao: #"\barapoanga\b"#, regiao: "Arapoanga"),
        RegraCasamentoRA(padrao: #"\barniqueira(s)?\b"#, regiao: "Arniqueira"),
        RegraCasamentoRA(padrao: #"\bbrazlandia\b"#, regiao: "Brazlândia"),
        RegraCasamentoRA(padrao: #"\bcandangolandia\b"#, regiao: "Candangolândia"),
        RegraCasamentoRA(padrao: #"\bceilandia\b"#, regiao: "Ceilândia"),
        RegraCasamentoRA(padrao: #"\bcruzeiro\b"#, regiao: "Cruzeiro"),
        RegraCasamentoRA(padrao: #"\bfercal\b"#, regiao: "Fercal"),
        RegraCasamentoRA(padrao: #"\bgama\b"#, regiao: "Gama"),
        RegraCasamentoRA(padrao: #"\bguara\b"#, regiao: "Guará"),
        RegraCasamentoRA(padrao: #"\bitapoa\b"#, regiao: "Itapoã"),
        RegraCasamentoRA(padrao: #"\bjardim\s+botanico\b"#, regiao: "Jardim Botânico"),
        RegraCasamentoRA(padrao: #"\blago\s+norte\b"#, regiao: "Lago Norte"),
        RegraCasamentoRA(padrao: #"\blago\s+sul\b"#, regiao: "Lago Sul"),
        RegraCasamentoRA(padrao: #"\bnucleo\s+bandeirante\b"#, regiao: "Núcleo Bandeirante"),
        RegraCasamentoRA(padrao: #"\bparanoa\b"#, regiao: "Paranoá"),
        RegraCasamentoRA(padrao: #"\bpark\s+way\b"#, regiao: "Park Way"),
        RegraCasamentoRA(padrao: #"\bplanaltina\b"#, regiao: "Planaltina"),
        RegraCasamentoRA(padrao: #"\b(plano\s+piloto|asa\s+sul|asa\s+norte|noroeste|vila\s+planalto)\b"#, regiao: "Plano Piloto"),
        RegraCasamentoRA(padrao: #"\brecanto\s+das\s+emas\b"#, regiao: "Recanto das Emas"),
        RegraCasamentoRA(padrao: #"\bsamambaia\b"#, regiao: "Samambaia"),
        RegraCasamentoRA(padrao: #"\bsanta\s+maria\b"#, regiao: "Santa Maria"),
        RegraCasamentoRA(padrao: #"\bsao\s+sebastiao\b"#, regiao: "São Sebastião"),
        RegraCasamentoRA(padrao: #"\b(scia|estrutural|cidade\s+estrutural)\b"#, regiao: "SCIA / Estrutural"),
        RegraCasamentoRA(padrao: #"\b(sia|setor\s+de\s+industria\s+e\s+abastecimento)\b"#, regiao: "SIA"),
        RegraCasamentoRA(padrao: #"\b(sol\s+nascente|por\s+do\s+sol)\b"#, regiao: "Sol Nascente/Pôr do Sol"),
        RegraCasamentoRA(padrao: #"\b(sudoeste|octogonal)\b"#, regiao: "Sudoeste/Octogonal"),
        RegraCasamentoRA(padrao: #"\btaguatinga\b"#, regiao: "Taguatinga"),
        RegraCasamentoRA(padrao: #"\bvarjao\b"#, regiao: "Varjão"),
        RegraCasamentoRA(padrao: #"\bvicente\s+pires\b"#, regiao: "Vicente Pires")
    ].compactMap { $0 }

    public static func casarRegiaoAdministrativa(noTexto texto: String) -> String? {
        let normalizado = texto
            .folding(options: [.diacriticInsensitive, .caseInsensitive], locale: Locale(identifier: "pt_BR"))
            .lowercased()
        let range = NSRange(normalizado.startIndex..<normalizado.endIndex, in: normalizado)
        for regra in regrasDeCasamento {
            if regra.regex.firstMatch(in: normalizado, options: [], range: range) != nil {
                return regra.regiao
            }
        }
        return nil
    }

    public static func inferirRegiaoAdministrativa(de item: MKMapItem) -> String? {
        let placemark = item.placemark
        if let subLocality = placemark.subLocality, let casada = casarRegiaoAdministrativa(noTexto: subLocality) {
            return casada
        }
        if let subAdmin = placemark.subAdministrativeArea, let casada = casarRegiaoAdministrativa(noTexto: subAdmin) {
            return casada
        }
        if let title = placemark.title, let casada = casarRegiaoAdministrativa(noTexto: title) {
            return casada
        }
        if let name = placemark.name, let casada = casarRegiaoAdministrativa(noTexto: name) {
            return casada
        }
        if let itemName = item.name, let casada = casarRegiaoAdministrativa(noTexto: itemName) {
            return casada
        }
        return nil
    }

    private struct EnderecoEscolhido {
        let coordenada: CLLocationCoordinate2D
        let area: String?
        let codigoDoPais: String?
        let cidade: String?
    }

    /// Classificação local da cobertura do ponto atual (`.indeterminado` se marcador/coordenada está no retângulo sem UF).
    public var classificacaoCobertura: ClassificacaoCoberturaDF? {
        guard let ponto, let coordenada = try? Coordenada(latitude: ponto.latitude, longitude: ponto.longitude) else { return nil }
        let escolhido = enderecoEscolhido.flatMap { $0.coordenada.latitude == ponto.latitude && $0.coordenada.longitude == ponto.longitude ? $0 : nil }
        return CoberturaDoDF.classificar(coordenada, area: escolhido?.area, codigoDoPais: escolhido?.codigoDoPais)
    }

    /// O endereço está fora do Distrito Federal (cobertura atual do Frila). O cadastro fica bloqueado fora do DF.
    public var foraDoDF: Bool {
        classificacaoCobertura == .foraDoDF
    }

    public func selecionar(_ item: MKMapItem) {
        let marca = item.placemark
        enderecoEscolhido = EnderecoEscolhido(coordenada: marca.coordinate, area: marca.administrativeArea, codigoDoPais: marca.isoCountryCode, cidade: marca.locality)
        endereco = Self.textoDoEndereco(nome: item.name, titulo: marca.title, atual: endereco)
        ponto = item.placemark.coordinate
        alvoDaCamera = item.placemark.coordinate
        if let ra = Self.inferirRegiaoAdministrativa(de: item) {
            regiaoAdministrativa = ra
        } else {
            regiaoAdministrativa = ""
        }
        sugestoes = []
    }

    public func salvar() async {
        guard !enviando else { return }
        erro = nil
        guard !nome.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { erro = .campo(.nome, .obrigatorio); return }
        guard DocumentoPendenteViewModel.documentoTemFormato(documento, perfil: .contratante) else { erro = .campo(.documento, .invalido); return }
        guard !endereco.isEmpty, let ponto else { erro = .campo(.endereco, .obrigatorio); return }
        guard let coordenada = try? Coordenada(latitude: ponto.latitude, longitude: ponto.longitude) else { erro = .campo(.endereco, .invalido); return }
        guard !foraDoDF else { erro = .foraDoDF; return }
        let regiao = regiaoAdministrativa.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !regiao.isEmpty else { erro = .campo(.regiaoAdministrativa, .obrigatorio); return }
        enviando = true
        defer { enviando = false }
        // Tudo lido no mesmo instante do toque: a consulta do lugar pode demorar, e o enviado não mistura o endereço de
        // depois com o ponto de antes.
        let cadastro = CadastroEstabelecimento(nome: nome.trimmingCharacters(in: .whitespacesAndNewlines), documento: documento, tipo: tipo, endereco: endereco, regiaoAdministrativa: regiao, ponto: coordenada)
        if classificacaoCobertura == .indeterminado {
            // Sem resposta no prazo vale como sem resposta: não deu para confirmar, e nada é enviado.
            let metadados = try? await ConsultaAoServicoDeMapas.comPrazo(prazoDoMapa) { [consultarLocal] in
                try await consultarLocal(coordenada.latitude, coordenada.longitude)
            }
            switch CoberturaDoDF.classificar(coordenada, area: metadados?.area, codigoDoPais: metadados?.codigoDoPais) {
            case .foraDoDF:
                enderecoEscolhido = EnderecoEscolhido(coordenada: ponto, area: metadados?.area, codigoDoPais: metadados?.codigoDoPais, cidade: nil)
                erro = .foraDoDF
                return
            case .indeterminado:
                erro = .coberturaNaoConfirmada
                return
            case .dentroDoDF:
                enderecoEscolhido = EnderecoEscolhido(coordenada: ponto, area: metadados?.area, codigoDoPais: metadados?.codigoDoPais, cidade: nil)
            }
        }
        do {
            estabelecimentoCriado = try await cadastrar(cadastro)
            concluido = true
        } catch let api as ErroDaApi {
            switch api.codigo {
            case .documentoJaCadastrado: erro = .documentoDuplicado
            case .campoObrigatorio: erro = .campo(Self.campo(api.detalhes), .obrigatorio)
            case .campoInvalido: erro = .campo(Self.campo(api.detalhes), .invalido)
            case .semRede: erro = .semRede
            case .limiteExcedido: erro = .muitasTentativas
            default: erro = .falha
            }
        } catch { erro = .falha }
    }

    private static func campo(_ detalhes: String?) -> CampoCadastro {
        switch detalhes { case "nome": .nome; case "documento": .documento; case "tipo": .tipo; case "regiao_administrativa": .regiaoAdministrativa; case "endereco", "ponto", "latitude", "longitude": .endereco; default: .endereco }
    }

    private static func mascara(_ valor: String, padroes: [(Int, String)]) -> String {
        var saida = ""
        for (indice, digito) in valor.enumerated() {
            if let separador = padroes.first(where: { $0.0 == indice })?.1 { saida += separador }
            saida.append(digito)
        }
        return saida
    }

    public func mensagem(_ erro: ErroDeCadastroEstabelecimento) -> String {
        switch erro {
        case .documentoDuplicado: TextosCadastro.documentoDuplicado
        case .foraDoDF: TextosDeCobertura.estabelecimento
        case .coberturaNaoConfirmada: TextosDeCobertura.coberturaNaoConfirmada
        case .falha: TextosCadastro.falha
        case .muitasTentativas: TextosCadastro.muitasTentativas
        case .campo: TextosCadastro.confiraCampo
        case .semRede: MensagemDoErroAPI.texto(ErroDaApi(codigo: .semRede))
        }
    }
}

public enum CampoCadastro: Equatable { case nome, documento, tipo, endereco, regiaoAdministrativa }
public enum ErroDeCadastroEstabelecimento: Equatable {
    case documentoDuplicado, campo(CampoCadastro, RegraCampoCadastro), foraDoDF, coberturaNaoConfirmada, falha, semRede, muitasTentativas
}
public enum RegraCampoCadastro: Equatable { case obrigatorio, invalido }

private enum IDScroll: Hashable {
    case avisoGlobal
    case avisoForaDoDF
    case nome
    case documento
    case tipo
    case endereco
    case regiaoAdministrativa
    case responsavel
}

/// Cadastro do estabelecimento no primeiro acesso do contratante, no quadro "Estabelecimento" do MidFi do Fabrício:
/// campos contornados, mapa com raio e o responsável da conta em cartão.
public struct TelaCadastroEstabelecimento: View {
    @Environment(\.accessibilityReduceMotion) private var reduzirMovimento
    @Environment(\.monitorDeConexao) private var monitor
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto
    @State private var model: CadastroEstabelecimentoViewModel
    @State private var posicaoMapa: MapCameraPosition = .automatic
    @State private var posicaoMarcador: CGPoint?
    @State private var tentativaDeEnvio = 0
    @FocusState private var campoFocado: CampoDeTexto?
    @State private var documentoEmEdicao = false
    #if DEBUG
    @State private var regiaoMapa: MKCoordinateRegion?
    #endif
    private let api: any ApiCliente
    private let responsavelNome: String
    private let fila: (any FilaDeAcoes)?
    private let sair: () -> Void
    private let excluirConta: (() -> Void)?
    private let aoPublicarPrimeiraVaga: () -> Void

    public init(api: any ApiCliente, fila: (any FilaDeAcoes)? = nil, responsavelNome: String, sair: @escaping () -> Void = {}, excluirConta: (() -> Void)? = nil, aoPublicarPrimeiraVaga: @escaping () -> Void = {}) {
        #if DEBUG
        let testeDeTela = ProcessInfo.processInfo.arguments.contains("-FRILA_CADASTRO_UI_TEST")
        // O teste de tela não depende do serviço de mapas da Apple: o ponto do roteiro fica no Plano Piloto.
        let model = testeDeTela
            ? CadastroEstabelecimentoViewModel(api: api, consultarLocal: { _, _ in MetadadosDeLocal(area: "DF", codigoDoPais: "BR") })
            : CadastroEstabelecimentoViewModel(api: api)
        if testeDeTela {
            model.nome = "Café de teste"
            model.atualizarDocumento("12345678901")
            model.endereco = "Brasília, DF"
            model.regiaoAdministrativa = "Plano Piloto"
            model.ponto = CLLocationCoordinate2D(latitude: -15.78, longitude: -47.93)
        }
        #else
        let model = CadastroEstabelecimentoViewModel(api: api)
        #endif
        _model = State(initialValue: model)
        self.api = api
        self.responsavelNome = responsavelNome
        self.fila = fila
        self.sair = sair
        self.excluirConta = excluirConta
        self.aoPublicarPrimeiraVaga = aoPublicarPrimeiraVaga
    }

    public var body: some View {
        conteudoDaTela
    }

    @ViewBuilder
    private var conteudoDaTela: some View {
        if model.concluido, let estabelecimento = model.estabelecimentoCriado {
            if let fila {
                // Primeiro acesso: o Estúdio de Criação sem o X (não há para onde voltar), com a tab bar visível.
                TelaEstudioDeVaga(api: api, fila: fila, estabelecimento: estabelecimento, sair: sair, aoPublicar: aoPublicarPrimeiraVaga)
            } else {
                Color.clear.task { aoPublicarPrimeiraVaga() }
            }
        } else {
            NavigationStack {
                formulario
            }
        }
    }

    private enum CampoDeTexto: Hashable {
        case nome
        case endereco
    }

    private var formulario: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                    cabecalho
                    secaoNome
                        .id(IDScroll.nome)
                    secaoTipo
                        .id(IDScroll.tipo)
                    secaoDocumento
                        .id(IDScroll.documento)
                    secaoEndereco
                        .id(IDScroll.endereco)
                    if model.foraDoDF {
                        AvisoForaDoDF(texto: TextosDeCobertura.estabelecimento, identificador: "aviso-fora-do-df")
                            .id(IDScroll.avisoForaDoDF)
                    } else {
                        secaoRegiaoAdministrativa
                            .id(IDScroll.regiaoAdministrativa)
                    }
                    secaoDoMapa
                    secaoResponsavel
                        .id(IDScroll.responsavel)
                    // Com letra de acessibilidade o botão preso tomava quase metade de um iPhone SE, e o arraste que
                    // começava nele salvava o cadastro: o grupo vai para o fim da rolagem.
                    if tamanhoDoTexto.isAccessibilitySize {
                        rodape
                            .id(IDScroll.avisoGlobal)
                    }
                }
                .padding(.horizontal, FrilaEspaco.grupo)
                .padding(.top, FrilaEspaco.bloco)
                .padding(.bottom, FrilaEspaco.secao)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(FrilaCor.fundo.ignoresSafeArea())
            .navigationBarTitleDisplayMode(.inline)
            .fundoSobORelogio()
            .modifier(RodapeAncoradoForaDeAX { rodape })
            .frilaKeyboardDismissScope()
            .onChange(of: tentativaDeEnvio) { _, _ in
                rolarParaErro(proxy: proxy)
            }
            #if DEBUG
            .task {
                let args = ProcessInfo.processInfo.arguments
                let modoCaptura: String? = {
                    if let idx = args.firstIndex(of: "-FRILA_CAPTURA"), idx + 1 < args.count {
                        return args[idx + 1]
                    }
                    for arg in args where arg.hasPrefix("-FRILA_CAPTURA=") {
                        return String(arg.dropFirst("-FRILA_CAPTURA=".count))
                    }
                    return nil
                }()
                guard let modoCaptura else { return }
                if modoCaptura == "rodape" {
                    try? await Task.sleep(nanoseconds: 100_000_000)
                    proxy.scrollTo(IDScroll.responsavel, anchor: .bottom)
                } else if modoCaptura == "erro-nome" {
                    model.nome = ""
                    await model.salvar()
                    tentativaDeEnvio += 1
                    try? await Task.sleep(nanoseconds: 100_000_000)
                    proxy.scrollTo(IDScroll.nome, anchor: .top)
                }
            }
            #endif
        }
    }

    private func rolarParaErro(proxy: ScrollViewProxy) {
        guard let erro = model.erro else { return }
        let id = idDoErro(erro)
        withAnimation(FrilaMovimento.animacao(.easeInOut(duration: 0.3), reduzir: reduzirMovimento)) {
            proxy.scrollTo(id, anchor: .top)
        }
    }

    private func idDoErro(_ erro: ErroDeCadastroEstabelecimento) -> IDScroll {
        switch erro {
        case .campo(let campo, _):
            switch campo {
            case .nome: return .nome
            case .documento: return .documento
            case .tipo: return .tipo
            case .endereco: return .endereco
            case .regiaoAdministrativa: return .regiaoAdministrativa
            }
        case .documentoDuplicado:
            return .documento
        case .foraDoDF:
            return .avisoForaDoDF
        case .coberturaNaoConfirmada, .falha, .semRede, .muitasTentativas:
            return .avisoGlobal
        }
    }

    private var cabecalho: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text(verbatim: TextosCadastro.titulo)
                .font(FrilaTipo.tituloDaTela)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            Text(verbatim: TextosCadastro.subtitulo)
                .font(FrilaTipo.apoio)
                .foregroundStyle(FrilaCor.textoSecundario)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    /// O erro da tela fica logo acima do botão que o provocou, em tinta e sem cartão (o do campo, junto do campo).
    private var rodape: some View {
        VStack(spacing: FrilaEspaco.item) {
            if let erro = model.erro, erro == .falha || erro == .semRede || erro == .muitasTentativas || erro == .coberturaNaoConfirmada {
                MensagemJuntoAoBotao(verbatim: mensagem(erro))
                    .accessibilityIdentifier("erro-cadastro")
            }
            if model.erro == .documentoDuplicado {
                MensagemJuntoAoBotao(verbatim: TextosCadastro.ajudaSobCta)
            }
            BotaoPrimario(verbatim: TextosCadastro.salvarEPublicar, carregando: model.enviando) {
                Task {
                    await model.salvar()
                    tentativaDeEnvio += 1
                }
            }
            .disabled(model.foraDoDF)
            .accessibilityIdentifier("continuar-cadastro")
        }
    }

    /// O rótulo visível do campo, acima dele (DESIGN.md: rótulo de grupo, em apoio).
    private func rotuloDoCampo(_ texto: String) -> some View {
        Text(verbatim: texto)
            .font(FrilaTipo.rotuloDeGrupo)
            .foregroundStyle(FrilaCor.textoSecundario)
            .fixedSize(horizontal: false, vertical: true)
    }

    @ViewBuilder
    private var secaoNome: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            rotuloDoCampo(TextosCadastro.nomeCampo)

            TextField(
                text: $model.nome,
                prompt: Text(verbatim: TextosCadastro.nomeCampo).foregroundStyle(FrilaCor.textoSecundario)
            ) {
                Text(verbatim: TextosCadastro.nomeCampo)
            }
            .textFieldStyle(.plain)
            .font(FrilaTipo.corpo)
            .foregroundStyle(FrilaCor.texto)
            .caixaDoCampoFrila(emFoco: campoFocado == .nome)
            .overlay(bordaDeErro(.nome))
            .accessibilityLabel(Text(verbatim: TextosCadastro.nomeCampo))
            .focused($campoFocado, equals: .nome)
            .frilaFormField(id: "cadastro-estabelecimento-nome", isFocused: campoFocado == .nome, onDismiss: { campoFocado = nil })

            mensagemDeErroAbaixo(do: .nome)
        }
    }

    /// Escolha única de poucas opções: lista com check, não menu (DESIGN.md, regra 9).
    @ViewBuilder
    private var secaoTipo: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            FrilaGrupoDeLinhas(verbatim: TextosCadastro.tipoCampo, linhasComIcone: false) {
                ForEach(TipoEstabelecimento.allCases, id: \.self) { tipo in
                    FrilaLinhaDeOpcao(titulo: tipoNome(tipo), remate: .marcada(model.tipo == tipo)) {
                        model.tipo = tipo
                    }
                    .accessibilityValue(FrilaAcessibilidade.textoSelecao(selecionado: model.tipo == tipo))
                }
            }
            .accessibilityIdentifier("tipo-estabelecimento")

            mensagemDeErroAbaixo(do: .tipo)
        }
    }

    @ViewBuilder
    private var secaoDocumento: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            rotuloDoCampo(TextosCadastro.documentoCampo)

            CampoMascara(
                texto: $model.documentoFormatado,
                placeholder: TextosCadastro.documentoCampo,
                rotuloAcessibilidade: TextosCadastro.documentoCampo,
                // Números à vista, para o CPF, e letras a um toque, para o CNPJ.
                teclado: .numbersAndPunctuation,
                emEdicao: $documentoEmEdicao,
                formatar: { texto, _ in CadastroEstabelecimentoViewModel.formatarDocumento(texto) }
            )
            .caixaDoCampoFrila(emFoco: documentoEmEdicao) { documentoEmEdicao = true }
            .overlay(bordaDeErro(.documento))
            .frilaFormField(id: "cadastro-estabelecimento-documento", isFocused: documentoEmEdicao, onDismiss: { documentoEmEdicao = false })

            mensagemDeErroAbaixo(do: .documento)
        }
    }

    @ViewBuilder
    private var secaoEndereco: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            rotuloDoCampo(TextosCadastro.endereco)

            HStack(spacing: FrilaEspaco.item) {
                Image(systemName: "mappin")
                    .font(FrilaTipo.corpo)
                    .foregroundStyle(FrilaCor.textoSecundario)
                    .accessibilityHidden(true)

                TextField(
                    text: $model.endereco,
                    prompt: Text(verbatim: TextosCadastro.endereco).foregroundStyle(FrilaCor.textoSecundario)
                ) {
                    Text(verbatim: TextosCadastro.endereco)
                }
                .textFieldStyle(.plain)
                .font(FrilaTipo.corpo)
                .foregroundStyle(FrilaCor.texto)
                .submitLabel(.search)
                .focused($campoFocado, equals: .endereco)
                .frilaFormField(id: "cadastro-estabelecimento-endereco", isFocused: campoFocado == .endereco, onDismiss: { campoFocado = nil })
                .onSubmit {
                    Task { await model.buscarEndereco() }
                }

                Button {
                    Task { await model.buscarEndereco() }
                } label: {
                    if model.carregandoBusca {
                        ProgressView()
                            .tint(FrilaCor.textoSecundario)
                            .frame(minWidth: FrilaMetrica.alvo, minHeight: FrilaMetrica.alvo)
                    } else {
                        Image(systemName: "magnifyingglass")
                            .accessibilityHidden(true)
                            .frame(minWidth: FrilaMetrica.alvo, minHeight: FrilaMetrica.alvo)
                            .contentShape(Rectangle())
                    }
                }
                .foregroundStyle(FrilaCor.texto)
                .frame(minWidth: FrilaMetrica.alvo, minHeight: FrilaMetrica.alvo)
                .accessibilityLabel(Text(verbatim: TextosCadastro.buscarEndereco))
                .accessibilityHint(Text(verbatim: TextosCadastro.buscarEnderecoAjuda))
                .accessibilityIdentifier("buscar-endereco-botao")
            }
            .caixaDoCampoFrila(emFoco: campoFocado == .endereco)
            .overlay(bordaDeErro(.endereco))
            .onAppear { model.monitor = monitor }

            mensagemDeErroAbaixo(do: .endereco)

            if let aviso = model.avisoDaBusca {
                RespostaDaBusca(aviso: aviso) { Task { await model.buscarEndereco() } }
            }

            secaoSugestoes
        }
    }

    @ViewBuilder
    private var secaoSugestoes: some View {
        if !model.sugestoes.isEmpty {
            FrilaGrupoDeLinhas(linhasComIcone: false) {
                ForEach(Array(model.sugestoes.enumerated()), id: \.offset) { _, item in
                    FrilaLinhaDeOpcao(titulo: item.placemark.title ?? item.name ?? "", remate: .nenhum) {
                        model.selecionar(item)
                    }
                    .accessibilityHint(Text(verbatim: TextosCadastro.selecionarEnderecoAjuda))
                }
            }
        }
    }

    @ViewBuilder
    private var secaoRegiaoAdministrativa: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            rotuloDoCampo(TextosCadastro.regiaoAdministrativa)

            Menu {
                Button {
                    model.regiaoAdministrativa = ""
                } label: {
                    if model.regiaoAdministrativa.isEmpty {
                        Label(TextosCadastro.selecionar, systemImage: "checkmark")
                    } else {
                        Text(verbatim: TextosCadastro.selecionar)
                    }
                }
                ForEach(CadastroEstabelecimentoViewModel.regioesAdministrativas, id: \.self) { regiao in
                    Button {
                        model.regiaoAdministrativa = regiao
                    } label: {
                        if model.regiaoAdministrativa == regiao {
                            Label(regiao, systemImage: "checkmark")
                        } else {
                            Text(verbatim: regiao)
                        }
                    }
                }
            } label: {
                HStack {
                    Text(verbatim: model.regiaoAdministrativa.isEmpty ? TextosCadastro.selecionar : model.regiaoAdministrativa)
                        .font(FrilaTipo.corpo)
                        .foregroundStyle(model.regiaoAdministrativa.isEmpty ? FrilaCor.textoSecundario : FrilaCor.texto)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer()
                    Image(systemName: "chevron.down")
                        .font(FrilaTipo.apoio)
                        .foregroundStyle(FrilaCor.textoSecundario)
                        .accessibilityHidden(true)
                }
                .caixaDoCampoFrila()
                .overlay(bordaDeErro(.regiaoAdministrativa))
            }
            .accessibilityLabel(Text(verbatim: TextosCadastro.regiaoAdministrativa))
            .accessibilityValue(Text(verbatim: model.regiaoAdministrativa.isEmpty ? TextosCadastro.selecionar : model.regiaoAdministrativa))
            .accessibilityHint(Text(verbatim: TextosCadastro.regiaoAdministrativaAjuda))
            .accessibilityIdentifier("regiao-administrativa")

            mensagemDeErroAbaixo(do: .regiaoAdministrativa)
        }
    }

    @ViewBuilder
    private var secaoDoMapa: some View {
        if let ponto = model.ponto {
            VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                MapReader { proxy in
                    Map(position: $posicaoMapa) {}
                        .accessibilityIdentifier("mapa-estabelecimento")
                        .accessibilityLabel(Text(verbatim: TextosCadastro.mapa))
                        #if DEBUG
                        .accessibilityValue(Text(verbatim: regiaoMapa.map {
                            String(format: "%.6f,%.6f,%.6f,%.6f", locale: Locale(identifier: "en_US_POSIX"), $0.center.latitude, $0.center.longitude, $0.span.latitudeDelta, $0.span.longitudeDelta)
                        } ?? ""))
                        #endif
                        .onMapCameraChange(frequency: .continuous) { contexto in
                            posicaoMarcador = proxy.convert(ponto, to: .named("mapa"))
                            #if DEBUG
                            regiaoMapa = contexto.region
                            #endif
                        }
                        .overlay(alignment: .topLeading) {
                            GeometryReader { geometria in
                                if let posicaoMarcador,
                                   CGRect(origin: .zero, size: geometria.size).contains(posicaoMarcador) {
                                    marcadorMapa(proxy: proxy, ponto: ponto, posicao: posicaoMarcador)
                                }
                            }
                        }
                        .clipped()
                        .contentShape(Rectangle())
                        .coordinateSpace(.named("mapa"))
                        .onChange(of: model.ponto?.latitude) { _, _ in
                            posicaoMarcador = proxy.convert(ponto, to: .named("mapa"))
                        }
                        .onChange(of: model.ponto?.longitude) { _, _ in
                            posicaoMarcador = proxy.convert(ponto, to: .named("mapa"))
                        }
                        .onAppear { centralizarMapa(em: ponto) }
                        .onChange(of: model.alvoDaCamera?.latitude) { _, _ in
                            if let alvo = model.alvoDaCamera { centralizarMapa(em: alvo) }
                        }
                        .onChange(of: model.alvoDaCamera?.longitude) { _, _ in
                            if let alvo = model.alvoDaCamera { centralizarMapa(em: alvo) }
                        }
                }
                .frame(minHeight: 140)
                .clipShape(RoundedRectangle(cornerRadius: FrilaRaio.cartao, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: FrilaRaio.cartao, style: .continuous).strokeBorder(FrilaCor.divisoria, lineWidth: 1))

                Text(verbatim: TextosCadastro.dicaMapa)
                    .font(FrilaTipo.apoio)
                    .foregroundStyle(FrilaCor.textoSecundario)
                    .fixedSize(horizontal: false, vertical: true)
            }
        } else {
            Text(verbatim: TextosCadastro.pontoNaoMarcado)
                .font(FrilaTipo.apoio)
                .foregroundStyle(FrilaCor.textoSecundario)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .padding(FrilaEspaco.bloco)
                .frame(maxWidth: .infinity, minHeight: 140)
                .background(FrilaCor.controle, in: RoundedRectangle(cornerRadius: FrilaRaio.cartao, style: .continuous))
            .accessibilityIdentifier("mapa-estabelecimento")
            .accessibilityLabel(Text(verbatim: TextosCadastro.pontoNaoMarcado))
        }
    }

    @ViewBuilder
    private func marcadorMapa(proxy: MapProxy, ponto: CLLocationCoordinate2D, posicao: CGPoint) -> some View {
        Image(systemName: "mappin.circle.fill")
            .font(FrilaTipo.secao)
            .foregroundStyle(FrilaCor.texto, FrilaCor.superficie)
            .frame(width: FrilaMetrica.alvo, height: FrilaMetrica.alvo)
            .contentShape(Rectangle())
            .accessibilityLabel(Text(verbatim: TextosCadastro.ponto))
            .accessibilityIdentifier("marcador-mapa")
            .accessibilityHint(Text(verbatim: TextosCadastro.dicaMarcador))
            .accessibilityAddTraits(.allowsDirectInteraction)
            .accessibilityValue(Text(verbatim: String(format: "%.6f,%.6f", locale: Locale(identifier: "en_US_POSIX"), ponto.latitude, ponto.longitude)))
            .position(x: posicao.x, y: posicao.y - 15)
            .highPriorityGesture(
                DragGesture(minimumDistance: 10, coordinateSpace: .named("mapa"))
                    .onChanged { valor in
                        if let coordenada = proxy.convert(valor.location, from: .named("mapa")) {
                            model.ponto = coordenada
                            self.posicaoMarcador = valor.location
                        }
                    }
                    .onEnded { valor in
                        if let coordenada = proxy.convert(valor.location, from: .named("mapa")) {
                            model.ponto = coordenada
                            self.posicaoMarcador = valor.location
                        }
                    }
            )
    }

    @ViewBuilder
    private var secaoResponsavel: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text(verbatim: TextosCadastro.responsavel)
                .font(FrilaTipo.rotuloDeGrupo)
                .foregroundStyle(FrilaCor.textoSecundario)
                .accessibilityAddTraits(.isHeader)

            VStack(alignment: .leading, spacing: FrilaEspaco.item) {
                FrilaLinhaDeDado(icone: "person") {
                    Text(verbatim: responsavelNome).font(FrilaTipo.rotuloSecundario)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .cartaoFrila()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("responsavel-conta")
    }

    private func temErroNoCampo(_ campo: CampoCadastro) -> Bool {
        if case let .campo(campoErro, _)? = model.erro, campoErro == campo {
            return true
        }
        if campo == .documento, model.erro == .documentoDuplicado {
            return true
        }
        return false
    }

    /// O campo com problema ganha o fio de 2 pt em tinta; o foco usa o mesmo desenho, então o erro some ao focar.
    @ViewBuilder
    private func bordaDeErro(_ campo: CampoCadastro) -> some View {
        if temErroNoCampo(campo) {
            RoundedRectangle(cornerRadius: FrilaRaio.entrada, style: .continuous)
                .strokeBorder(FrilaCor.texto, lineWidth: 2)
        }
    }

    @ViewBuilder
    private func mensagemDeErroAbaixo(do campo: CampoCadastro) -> some View {
        if campo == .documento, model.erro == .documentoDuplicado {
            Text(verbatim: TextosCadastro.documentoDuplicadoMensagem)
                .font(FrilaTipo.corpo)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("erro-campo-documento")
        } else if case let .campo(campoErro, regra)? = model.erro, campoErro == campo {
            Text(verbatim: erroCampo(regra))
                .font(FrilaTipo.corpo)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier(identificadorDeErro(campo))
        }
    }

    private func identificadorDeErro(_ campo: CampoCadastro) -> String {
        switch campo {
        case .nome: "erro-campo-nome"
        case .documento: "erro-campo-documento"
        case .tipo: "erro-campo-tipo"
        case .endereco: "erro-campo-endereco"
        case .regiaoAdministrativa: "erro-campo-regiao-administrativa"
        }
    }

    private func mensagem(_ erro: ErroDeCadastroEstabelecimento) -> String {
        model.mensagem(erro)
    }

    private func erroCampo(_ regra: RegraCampoCadastro) -> String {
        regra == .obrigatorio ? TextosCadastro.campoObrigatorio : TextosCadastro.campoInvalido
    }

    private func tipoNome(_ tipo: TipoEstabelecimento) -> String {
        switch tipo {
        case .foodService: TextosCadastro.alimentacao
        case .evento: TextosCadastro.evento
        case .varejo: TextosCadastro.varejo
        case .logistica: TextosCadastro.logistica
        case .servicoDomestico: TextosCadastro.servicoDomestico
        case .outro: TextosCadastro.outro
        }
    }

    private func centralizarMapa(em coordenada: CLLocationCoordinate2D) {
        posicaoMapa = .region(MKCoordinateRegion(center: coordenada, span: MKCoordinateSpan(latitudeDelta: 0.01, longitudeDelta: 0.01)))
    }
}
