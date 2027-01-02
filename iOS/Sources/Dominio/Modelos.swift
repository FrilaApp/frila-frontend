import Foundation

public enum PerfilConta: String, Codable, CaseIterable, Sendable {
    case profissional
    case contratante
}

public enum EstadoConta: String, Codable, Sendable {
    case ativa
    case suspensa
}

public struct SessaoUsuario: Codable, Equatable, Sendable {
    public let usuarioID: UUID
    public let perfil: PerfilConta

    public init(usuarioID: UUID, perfil: PerfilConta) {
        self.usuarioID = usuarioID
        self.perfil = perfil
    }
}

/// Troca de contato da conta. O que vem nulo não muda.
public struct AlteracaoDeContato: Equatable, Sendable {
    public let email: String?

    public init(email: String? = nil) {
        self.email = email
    }
}

/// A conta no produto (`Usuario` do contrato). Existe sessão sem conta: é o primeiro acesso.
public struct Conta: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let perfil: PerfilConta
    public let nome: String
    /// O cadastro não pede telefone; quem já tinha continua com ele no servidor. O app não o mostra.
    public let telefone: String?
    public let email: String
    public let nascimento: DataCivil
    public let estado: EstadoConta
    /// 0.2.90. A última versão dos Termos e da Política que a conta aceitou (`Usuario.termos_versao`). Ausente, o app
    /// trata como não aceita.
    public let termosVersao: String?
    public let faltaDocumento: Bool?
    /// Máscara totalmente redigida do servidor; nunca contém o documento original.
    public let documentoMascarado: String?

    public init(id: UUID, perfil: PerfilConta, nome: String, telefone: String? = nil, email: String, nascimento: DataCivil,
                estado: EstadoConta, termosVersao: String? = nil, faltaDocumento: Bool? = nil, documentoMascarado: String? = nil) {
        self.id = id
        self.perfil = perfil
        self.nome = nome
        self.telefone = telefone
        self.email = email
        self.nascimento = nascimento
        self.estado = estado
        self.faltaDocumento = faltaDocumento
        self.documentoMascarado = documentoMascarado
        self.termosVersao = termosVersao
    }

    public var sessao: SessaoUsuario { SessaoUsuario(usuarioID: id, perfil: perfil) }

    /// A mesma conta com outra versão de termos aceita.
    public func comTermosVersao(_ versao: String?) -> Conta {
        Conta(id: id, perfil: perfil, nome: nome, telefone: telefone, email: email, nascimento: nascimento,
              estado: estado, termosVersao: versao, faltaDocumento: faltaDocumento, documentoMascarado: documentoMascarado)
    }
}

/// As versões dos Termos e da Política (datas `AAAA-MM-DD`, que se comparam como texto, contrato 0.2.90).
public enum VersaoDosTermos {
    /// A que a tela de aceite da busca exibe e manda em `aceitar_termos` (Termos 1.2 e Política 1.3, 16/11/2026, contrato
    /// 0.2.91). O cadastro tem a sua própria constante, que se acerta à parte.
    public static let vigente = "2026-11-16"
    /// A mais antiga com que o servidor deixa buscar profissionais (Termos 1.1): quem já aceitou `2026-11-13` ou uma
    /// mais nova não precisa aceitar de novo.
    public static let minimaParaBuscar = "2026-11-13"

    /// `true` se a versão aceita vale para a busca. Sem versão (campo ausente), não aceitou.
    public static func atendeABusca(_ aceita: String?) -> Bool {
        guard let aceita else { return false }
        return aceita >= minimaParaBuscar
    }
}

/// O aceite em vigor que `aceitar_termos` devolve (0.2.90).
public struct AceiteDeTermos: Equatable, Sendable {
    public let termosVersao: String
    public let aceitoEm: Date

    public init(termosVersao: String, aceitoEm: Date) {
        self.termosVersao = termosVersao
        self.aceitoEm = aceitoEm
    }
}

public enum FormatoDeTrabalho: String, Codable, Sendable {
    case turno
    case servico
}

public struct Funcao: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let nome: String
    public let categoria: String
    public let formatoPadrao: FormatoDeTrabalho?
    public let grupoBusca: String?
    public let dicaPerfil: String?
    public let exemploPerfil: String?

    public init(
        id: UUID,
        nome: String,
        categoria: String,
        formatoPadrao: FormatoDeTrabalho? = nil,
        grupoBusca: String? = nil,
        dicaPerfil: String? = nil,
        exemploPerfil: String? = nil
    ) {
        self.id = id
        self.nome = nome
        self.categoria = categoria
        self.formatoPadrao = formatoPadrao
        self.grupoBusca = grupoBusca
        self.dicaPerfil = dicaPerfil
        self.exemploPerfil = exemploPerfil
    }

    enum CodingKeys: String, CodingKey {
        case id
        case nome
        case categoria
        case formatoPadrao = "formato_padrao"
        case grupoBusca = "grupo_busca"
        case dicaPerfil = "dica_perfil"
        case exemploPerfil = "exemplo_perfil"
    }
}

public struct RegiaoAdministrativa: Codable, Hashable, Identifiable, Sendable {
    public let id: Int
    public let numero: String
    public let nome: String
    public let ativo: Bool?

    public init(id: Int, numero: String, nome: String, ativo: Bool? = true) {
        self.id = id
        self.numero = numero
        self.nome = nome
        self.ativo = ativo
    }
}

public struct Especialidade: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let funcaoID: UUID
    public let nome: String
    public let ativo: Bool?

    public init(id: UUID, funcaoID: UUID, nome: String, ativo: Bool? = true) {
        self.id = id
        self.funcaoID = funcaoID
        self.nome = nome
        self.ativo = ativo
    }

    enum CodingKeys: String, CodingKey {
        case id
        case funcaoID = "funcao_id"
        case nome
        case ativo
    }
}

public enum UnidadePreco: String, Codable, CaseIterable, Sendable {
    case hora, diaria, evento, pacote
    case porPessoa = "por_pessoa"
    case aCombinar = "a_combinar"
}

public enum LevaMaterial: String, Codable, CaseIterable, Sendable {
    case sim, nao, depende
}

public enum ExperienciaFaixa: String, Codable, CaseIterable, Sendable {
    case menosDe1Ano = "menos_de_1_ano"
    case de1A3Anos = "de_1_a_3_anos"
    case de3A5Anos = "de_3_a_5_anos"
    case de5A10Anos = "de_5_a_10_anos"
    case maisDe10Anos = "mais_de_10_anos"
}

public enum Idioma: String, Codable, CaseIterable, Sendable {
    case portugues, ingles, espanhol, libras, outro
}

public struct ServicoOferecido: Codable, Hashable, Sendable {
    public var funcaoID: UUID
    public var unidade: UnidadePreco
    public var valorCentavos: Int?
    public var valorMaxCentavos: Int?
    public var horasIncluidas: Int?
    public var minimoHoras: Int?
    public var duracaoTipicaH: Int?
    public var atePessoas: Int?
    public var minimoPessoas: Int?
    public var descricaoPacote: String?
    public var levaMaterial: LevaMaterial?
    public var itensInclusos: String?
    public var especialidadeIDs: [UUID]?

    public init(funcaoID: UUID, unidade: UnidadePreco, valorCentavos: Int? = nil,
                valorMaxCentavos: Int? = nil, horasIncluidas: Int? = nil, minimoHoras: Int? = nil,
                duracaoTipicaH: Int? = nil, atePessoas: Int? = nil, minimoPessoas: Int? = nil,
                descricaoPacote: String? = nil, levaMaterial: LevaMaterial? = nil,
                itensInclusos: String? = nil, especialidadeIDs: [UUID]? = nil) {
        self.funcaoID = funcaoID; self.unidade = unidade; self.valorCentavos = valorCentavos
        self.valorMaxCentavos = valorMaxCentavos; self.horasIncluidas = horasIncluidas
        self.minimoHoras = minimoHoras; self.duracaoTipicaH = duracaoTipicaH; self.atePessoas = atePessoas
        self.minimoPessoas = minimoPessoas; self.descricaoPacote = descricaoPacote
        self.levaMaterial = levaMaterial; self.itensInclusos = itensInclusos; self.especialidadeIDs = especialidadeIDs
    }

    public func validar() throws {
        func exigir(_ condicao: Bool, _ campo: String) throws {
            if !condicao { throw ErroDaApi(codigo: .campoInvalido, detalhes: campo) }
        }
        try exigir(unidade == .aCombinar ? valorCentavos == nil : valorCentavos.map { (1000...1000000).contains($0) } == true, "valor_centavos")
        try exigir(valorMaxCentavos == nil || ([.hora, .diaria, .pacote].contains(unidade) && valorMaxCentavos.map { ((valorCentavos ?? 1000)...1000000).contains($0) } == true), "valor_max_centavos")
        try exigir(unidade == .diaria ? horasIncluidas.map { (4...12).contains($0) } == true : horasIncluidas == nil, "horas_incluidas")
        try exigir(minimoHoras == nil || (unidade == .hora && minimoHoras.map { (1...12).contains($0) } == true), "minimo_horas")
        try exigir(duracaoTipicaH == nil || (unidade == .evento && duracaoTipicaH.map { (1...24).contains($0) } == true), "duracao_tipica_h")
        try exigir(atePessoas == nil || (unidade == .evento && atePessoas.map { (1...2000).contains($0) } == true), "ate_pessoas")
        try exigir(unidade == .porPessoa ? minimoPessoas.map { (1...2000).contains($0) } == true : minimoPessoas == nil, "minimo_pessoas")
        try exigir(unidade == .pacote ? descricaoPacote.map { !$0.aparadoParaEnvio.isEmpty && $0.tamanhoNoServidor <= 120 } == true : descricaoPacote == nil, "descricao_pacote")
        try exigir((itensInclusos?.tamanhoNoServidor ?? 0) <= 300, "inclui")
        let ids = especialidadeIDs ?? []
        try exigir(ids.count <= 8 && Set(ids).count == ids.count, "especialidade_ids")
    }

    enum CodingKeys: String, CodingKey {
        case funcaoID = "funcao_id"
        case unidade
        case valorCentavos = "valor_centavos"
        case valorMaxCentavos = "valor_max_centavos"
        case horasIncluidas = "horas_incluidas"
        case minimoHoras = "minimo_horas"
        case duracaoTipicaH = "duracao_tipica_h"
        case atePessoas = "ate_pessoas"
        case minimoPessoas = "minimo_pessoas"
        case descricaoPacote = "descricao_pacote"
        case levaMaterial = "leva_material"
        case itensInclusos = "inclui"
        case especialidadeIDs = "especialidade_ids"
    }
}

public struct ServicoNoPerfil: Codable, Hashable, Identifiable, Sendable {
    public var id: UUID { funcao.id }
    public let funcao: Funcao
    public let servico: ServicoOferecido
    public let especialidades: [Especialidade]

    public init(funcao: Funcao, servico: ServicoOferecido, especialidades: [Especialidade] = []) {
        self.funcao = funcao; self.servico = servico; self.especialidades = especialidades
    }
}

/// Os serviços do perfil com a `versao_dos_servicos` deles (0.2.164).
public struct ServicosComVersao: Hashable, Sendable {
    public let servicos: [ServicoNoPerfil]
    public let versao: String?

    public init(servicos: [ServicoNoPerfil], versao: String?) {
        self.servicos = servicos
        self.versao = versao
    }
}

public struct Reputacao: Codable, Hashable, Sendable {
    public let positivas: Int
    public let total: Int
    public let taxaComparecimento: Double?
    public let turnosConsiderados: Int
    public let turnosRealizados: Int

    public init(
        positivas: Int,
        total: Int,
        taxaComparecimento: Double?,
        turnosConsiderados: Int,
        turnosRealizados: Int
    ) {
        self.positivas = positivas
        self.total = total
        self.taxaComparecimento = taxaComparecimento
        self.turnosConsiderados = turnosConsiderados
        self.turnosRealizados = turnosRealizados
    }

    public var semHistorico: Bool { total == 0 }

    public func descricao() -> String {
        guard !semHistorico else { return "Sem histórico" }
        return "\(positivas) de \(total) chamariam de novo"
    }
}

public enum TipoPerfilPublico: String, Codable, Sendable {
    case profissional
    case estabelecimento
}

/// Paridade com o schema TipoDeAlvo do contrato OpenAPI.
public typealias TipoDeAlvo = TipoPerfilPublico

/// O que uma parte vê da outra: nome e reputação, nunca contato (RN10).
public struct PerfilPublico: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let tipo: TipoPerfilPublico
    public let nome: String
    public let funcoes: [String]
    public let reputacao: Reputacao
    /// Foto `aprovada` (miniatura de 320 px, URL assinada por 1 h). Só vem para quem tem vínculo de
    /// leitura e com o recurso ligado (contrato 0.2.54); ausente nos demais casos.
    public let fotoURL: URL?
    /// Identificador opaco da foto exibida: é o que `denunciar.midia_id` recebe.
    public let fotoID: UUID?
    /// 0.2.53: Campos aditivos de perfil rico para leitor com vínculo de leitura.
    public let apresentacao: String?
    public let experienciaFaixa: ExperienciaFaixa?
    public let ondeTrabalhei: String?
    public let cursos: [String]
    public let idiomas: [Idioma]
    public let servicos: [ServicoNoPerfil]
    public let regioes: [RegiaoAdministrativa]
    public let atendeTodoDF: Bool
    public let noFrilaDesde: String?

    public init(
        id: UUID,
        tipo: TipoPerfilPublico,
        nome: String,
        funcoes: [String] = [],
        reputacao: Reputacao,
        fotoURL: URL? = nil,
        fotoID: UUID? = nil,
        apresentacao: String? = nil,
        experienciaFaixa: ExperienciaFaixa? = nil,
        ondeTrabalhei: String? = nil,
        cursos: [String] = [],
        idiomas: [Idioma] = [],
        servicos: [ServicoNoPerfil] = [],
        regioes: [RegiaoAdministrativa] = [],
        atendeTodoDF: Bool = false,
        noFrilaDesde: String? = nil
    ) {
        self.id = id
        self.tipo = tipo
        self.nome = nome
        self.funcoes = funcoes
        self.reputacao = reputacao
        self.fotoURL = fotoURL
        self.fotoID = fotoID
        self.apresentacao = apresentacao
        self.experienciaFaixa = experienciaFaixa
        self.ondeTrabalhei = ondeTrabalhei
        self.cursos = cursos
        self.idiomas = idiomas
        self.servicos = servicos
        self.regioes = regioes
        self.atendeTodoDF = atendeTodoDF
        self.noFrilaDesde = noFrilaDesde
    }

    private enum CodingKeys: String, CodingKey {
        case id, tipo, nome, funcoes, reputacao, fotoURL, fotoID
        case apresentacao, experienciaFaixa, ondeTrabalhei, cursos, idiomas, servicos, regioes, atendeTodoDF, noFrilaDesde
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(UUID.self, forKey: .id)
        tipo = try container.decode(TipoPerfilPublico.self, forKey: .tipo)
        nome = try container.decode(String.self, forKey: .nome)
        funcoes = (try? container.decode([String].self, forKey: .funcoes)) ?? []
        reputacao = try container.decode(Reputacao.self, forKey: .reputacao)
        fotoURL = try container.decodeIfPresent(URL.self, forKey: .fotoURL)
        fotoID = try container.decodeIfPresent(UUID.self, forKey: .fotoID)
        apresentacao = try container.decodeIfPresent(String.self, forKey: .apresentacao)
        experienciaFaixa = try container.decodeIfPresent(ExperienciaFaixa.self, forKey: .experienciaFaixa)
        ondeTrabalhei = try container.decodeIfPresent(String.self, forKey: .ondeTrabalhei)
        cursos = (try? container.decode([String].self, forKey: .cursos)) ?? []
        idiomas = (try? container.decode([Idioma].self, forKey: .idiomas)) ?? []
        servicos = (try? container.decode([ServicoNoPerfil].self, forKey: .servicos)) ?? []
        regioes = (try? container.decode([RegiaoAdministrativa].self, forKey: .regioes)) ?? []
        atendeTodoDF = (try? container.decode(Bool.self, forKey: .atendeTodoDF)) ?? false
        noFrilaDesde = try container.decodeIfPresent(String.self, forKey: .noFrilaDesde)
    }
}

public struct PerfilProfissional: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let usuarioID: UUID
    public let funcoes: [Funcao]
    public let pontoBase: Coordenada
    public let disponibilidades: [JanelaDeDisponibilidade]
    public let reputacao: Reputacao

    public init(
        id: UUID,
        usuarioID: UUID,
        funcoes: [Funcao],
        pontoBase: Coordenada,
        disponibilidades: [JanelaDeDisponibilidade],
        reputacao: Reputacao
    ) {
        self.id = id
        self.usuarioID = usuarioID
        self.funcoes = funcoes
        self.pontoBase = pontoBase
        self.disponibilidades = disponibilidades
        self.reputacao = reputacao
    }
}


/// Um campo de `ApresentacaoDoProfissional`.
public enum CampoDaApresentacaoDoProfissional: String, Codable, CaseIterable, Sendable {
    case apresentacao, ondeTrabalhei, experienciaFaixa, cursos, idiomas
}

public struct ApresentacaoDoProfissional: Codable, Hashable, Sendable {
    public var apresentacao: String?
    public var ondeTrabalhei: String?
    public var experienciaFaixa: ExperienciaFaixa?
    public var cursos: [String]?
    public var idiomas: [Idioma]?
    /// Campos que ficam como estão no servidor: não vão no corpo. Os demais vão, e nulo limpa o campo.
    public var manter: Set<CampoDaApresentacaoDoProfissional> = []

    public init(
        apresentacao: String? = nil,
        ondeTrabalhei: String? = nil,
        experienciaFaixa: ExperienciaFaixa? = nil,
        cursos: [String]? = nil,
        idiomas: [Idioma]? = nil,
        manter: Set<CampoDaApresentacaoDoProfissional> = []
    ) {
        self.apresentacao = apresentacao
        self.ondeTrabalhei = ondeTrabalhei
        self.experienciaFaixa = experienciaFaixa
        self.cursos = cursos
        self.idiomas = idiomas
        self.manter = manter
    }
}

public struct RegioesAtendidas: Codable, Hashable, Sendable {
    public var regioes: [Int]
    public var atendeTodoDF: Bool
    /// A `versao_das_regioes` da leitura que a pessoa viu; sem ela, o servidor grava sem conferir.
    public var versaoVista: String?

    public init(regioes: [Int] = [], atendeTodoDF: Bool = false, versaoVista: String? = nil) {
        self.versaoVista = versaoVista
        self.regioes = regioes
        self.atendeTodoDF = atendeTodoDF
    }
}

public struct PerfilProfissionalDetalhado: Codable, Hashable, Identifiable, Sendable {
    public var id: UUID { perfil.id }
    public let perfil: PerfilProfissional
    public let apresentacao: String?
    public let ondeTrabalhei: String?
    public let experienciaFaixa: ExperienciaFaixa?
    public let cursos: [String]
    public let idiomas: [Idioma]
    public let regioes: [RegiaoAdministrativa]
    public let atendeTodoDF: Bool
    /// As preferências de chamada salvas no servidor (0.2.56; `aceita_chamadas` e as pendências
    /// desde a 0.2.88). Nulo quando o servidor não as mandou: valem os padrões.
    public let preferenciaChamadas: PreferenciaChamadas?
    /// As versões dos serviços e das regiões (0.2.164): textos opacos, que o app guarda e devolve. Nulas no
    /// servidor que não as manda.
    public let versaoDosServicos: String?
    public let versaoDasRegioes: String?

    public init(
        perfil: PerfilProfissional,
        apresentacao: String? = nil,
        ondeTrabalhei: String? = nil,
        experienciaFaixa: ExperienciaFaixa? = nil,
        cursos: [String] = [],
        idiomas: [Idioma] = [],
        regioes: [RegiaoAdministrativa] = [],
        atendeTodoDF: Bool = false,
        preferenciaChamadas: PreferenciaChamadas? = nil,
        versaoDosServicos: String? = nil,
        versaoDasRegioes: String? = nil
    ) {
        self.versaoDosServicos = versaoDosServicos
        self.versaoDasRegioes = versaoDasRegioes
        self.perfil = perfil
        self.apresentacao = apresentacao
        self.ondeTrabalhei = ondeTrabalhei
        self.experienciaFaixa = experienciaFaixa
        self.cursos = cursos
        self.idiomas = idiomas
        self.regioes = regioes
        self.atendeTodoDF = atendeTodoDF
        self.preferenciaChamadas = preferenciaChamadas
    }
}

public enum TipoEstabelecimento: String, Codable, CaseIterable, Sendable {
    case foodService = "food_service"
    case evento
    case varejo
    case logistica
    case servicoDomestico = "servico_domestico"
    case outro

    /// Tipo novo do contrato cai em `outro`, que é o que ele significa para este app.
    public init(from decoder: Decoder) throws {
        let valor = try decoder.singleValueContainer().decode(String.self)
        self = TipoEstabelecimento(rawValue: valor) ?? .outro
    }
}

public enum PapelMembro: String, Codable, CaseIterable, Sendable {
    case administrador
    case operador

    /// Papel novo do contrato cai em `operador`, o de menos permissão: a tela nunca libera mais do que o servidor liberaria.
    public init(from decoder: Decoder) throws {
        let valor = try decoder.singleValueContainer().decode(String.self)
        self = PapelMembro(rawValue: valor) ?? .operador
    }
}

public struct Estabelecimento: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let nome: String
    public let documento: String
    public let tipo: TipoEstabelecimento
    public let endereco: String
    /// Região Administrativa do DF (contrato 0.2.20): vai para os pushes no lugar do endereço com número.
    public let regiaoAdministrativa: String
    public let ponto: Coordenada
    public let papel: PapelMembro

    public init(
        id: UUID,
        nome: String,
        documento: String = "",
        tipo: TipoEstabelecimento,
        endereco: String,
        regiaoAdministrativa: String,
        ponto: Coordenada,
        papel: PapelMembro = .administrador
    ) {
        self.id = id
        self.nome = nome
        self.documento = documento
        self.tipo = tipo
        self.endereco = endereco
        self.regiaoAdministrativa = regiaoAdministrativa
        self.ponto = ponto
        self.papel = papel
    }
}

/// Estabelecimento que a conta opera, com o papel dela (RF21).
public struct EstabelecimentoDaConta: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let nome: String
    public let papel: PapelMembro
    public let tipo: TipoEstabelecimento?
    public let reputacao: Reputacao?

    public init(id: UUID, nome: String, papel: PapelMembro, tipo: TipoEstabelecimento? = nil, reputacao: Reputacao? = nil) {
        self.id = id
        self.nome = nome
        self.papel = papel
        self.tipo = tipo
        self.reputacao = reputacao
    }
}

public struct Inclusos: Codable, Hashable, Sendable {
    public let refeicao: Bool
    public let transporte: Bool
    public let exigeMaterialProprio: Bool

    public init(refeicao: Bool, transporte: Bool, exigeMaterialProprio: Bool) {
        self.refeicao = refeicao
        self.transporte = transporte
        self.exigeMaterialProprio = exigeMaterialProprio
    }
}

public enum ModoPreenchimento: String, Codable, Sendable {
    case urgencia
    case selecao
}

/// A regra das 24 horas do modo seleção (RN24, contrato 0.2.38). O prazo de escolha é 24 h antes
/// do início; a partir dele a vaga fecha sozinha. Uma posição que volta a ficar aberta a 24 h ou
/// menos do início (cancelamento do escolhido, reabertura por atraso) é reposta em **urgência**:
/// o primeiro elegível que se candidata é confirmado na hora (decisões D4 e D5, 07/10/2026).
///
/// O contrato não manda um campo que diga "esta posição é de urgência": a vaga de seleção ainda
/// `publicada` com posição aberta dentro das 24 h só pode ser uma reposição, porque o agendador a
/// teria fechado. É a única leitura do app que depende do relógio do aparelho, e só muda o que a
/// tela explica; quem decide a candidatura continua sendo o servidor.
public enum RegraDaSelecao {
    public static let antecedencia: TimeInterval = 24 * 60 * 60

    /// O instante em que a seleção fecha (RN24).
    public static func prazoDeEscolha(inicio: Date) -> Date {
        inicio.addingTimeInterval(-antecedencia)
    }

    /// Com 24 h ou menos para o início a posição aberta de uma vaga em seleção é reposta em urgência.
    public static func reposicaoEmUrgencia(
        modo: ModoPreenchimento, estado: EstadoVaga, posicoesAbertas: Int, inicio: Date, agora: Date
    ) -> Bool {
        modo == .selecao && estado == .publicada && posicoesAbertas > 0 && inicio.timeIntervalSince(agora) <= antecedencia
    }
}

public enum EstadoVaga: String, Codable, Sendable {
    case publicada
    case preenchida
    case encerrada
    case cancelada
}

public enum ErroValidacaoVaga: String, Error, CaseIterable, Sendable {
    case funcaoObrigatoria
    case estabelecimentoObrigatorio
    case localObrigatorio
    case responsavelObrigatorio
    case valorInvalido
    case quantidadeDePosicoesInvalida
    case horarioNoPassado
    case selecaoSemAntecedencia
}

public enum OrigemVaga: String, Codable, CaseIterable, Sendable {
    case publicacao
    case chamadaDireta = "chamada_direta"
}

public struct Vaga: Codable, Hashable, Identifiable, Sendable {
    public let origem: OrigemVaga?
    public let vagaOrigemId: UUID?
    public let id: UUID
    public let estabelecimento: PerfilPublico
    public let funcao: Funcao
    public let periodo: Periodo
    public let local: String
    public let regiaoAdministrativa: String
    public let ponto: Coordenada
    public let distanciaKm: Double?
    public let valor: Dinheiro
    public let posicoes: Int
    public let posicoesAbertas: Int
    public let inclusos: Inclusos
    public let responsavelLocal: String
    public let traje: String?
    public let participaRateio: Bool?
    public let observacoes: String?
    public let modo: ModoPreenchimento
    public let estado: EstadoVaga
    /// A moderação da Equipe Frila ocultou a vaga (contrato 0.2.23). Só chega verdadeiro a quem ocupa
    /// posição ou tem candidatura nela; o `estado` continua o do ciclo de vida.
    public let oculta: Bool
    /// Contrato 0.2.131: `false` quando a casa não tem CNPJ e quem lê não tem o turno confirmado. Aí `local` é um
    /// texto no lugar do endereço, `ponto` é o centro da região e a distância é até o centro da região. Ausente vale liberado.
    public let enderecoLiberado: Bool?
    public var enderecoEscondido: Bool { enderecoLiberado == false }
    public let publicadoEm: Date

    public init(
        id: UUID,
        estabelecimento: PerfilPublico,
        funcao: Funcao,
        periodo: Periodo,
        local: String,
        regiaoAdministrativa: String,
        ponto: Coordenada,
        distanciaKm: Double? = nil,
        valor: Dinheiro,
        posicoes: Int,
        posicoesAbertas: Int,
        inclusos: Inclusos,
        responsavelLocal: String,
        traje: String? = nil,
        participaRateio: Bool? = nil,
        observacoes: String? = nil,
        modo: ModoPreenchimento,
        estado: EstadoVaga,
        oculta: Bool = false,
        publicadoEm: Date,
        origem: OrigemVaga? = nil, vagaOrigemId: UUID? = nil, enderecoLiberado: Bool? = nil
    ) {
        self.enderecoLiberado = enderecoLiberado
        self.origem = origem
        self.vagaOrigemId = vagaOrigemId
        self.id = id
        self.estabelecimento = estabelecimento
        self.funcao = funcao
        self.periodo = periodo
        self.local = local
        self.regiaoAdministrativa = regiaoAdministrativa
        self.ponto = ponto
        self.distanciaKm = distanciaKm
        self.valor = valor
        self.posicoes = posicoes
        self.posicoesAbertas = posicoesAbertas
        self.inclusos = inclusos
        self.responsavelLocal = responsavelLocal
        self.traje = traje
        self.participaRateio = participaRateio
        self.observacoes = observacoes
        self.modo = modo
        self.estado = estado
        self.oculta = oculta
        self.publicadoEm = publicadoEm
    }

    public var resumo: VagaResumo {
        VagaResumo(id: id, funcao: funcao.nome, local: local, regiaoAdministrativa: regiaoAdministrativa, periodo: periodo, valor: valor, origem: origem, vagaOrigemId: vagaOrigemId)
    }

    public func validar(agora: Date) -> [ErroValidacaoVaga] {
        var erros: [ErroValidacaoVaga] = []
        if funcao.nome.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { erros.append(.funcaoObrigatoria) }
        if estabelecimento.nome.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { erros.append(.estabelecimentoObrigatorio) }
        if local.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { erros.append(.localObrigatorio) }
        if responsavelLocal.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { erros.append(.responsavelObrigatorio) }
        if valor.centavos < 1 { erros.append(.valorInvalido) }
        if !(1...200).contains(posicoes) { erros.append(.quantidadeDePosicoesInvalida) }
        if periodo.inicio <= agora { erros.append(.horarioNoPassado) }
        // Como o servidor: o início tem de estar a mais de 24 h; com 24 h exatas é recusa (RN24).
        if modo == .selecao, periodo.inicio.timeIntervalSince(agora) <= 24 * 60 * 60 {
            erros.append(.selecaoSemAntecedencia)
        }
        return erros
    }
}

extension Vaga {
    /// Como esta vaga é preenchida **agora**: a de seleção com posição aberta a 24 h ou menos do
    /// início está em reposição por urgência (`RegraDaSelecao`), e é isso que a tela de quem
    /// trabalha explica, em vez de "o estabelecimento escolhe entre os candidatos".
    public func modoEfetivo(em agora: Date) -> ModoPreenchimento {
        RegraDaSelecao.reposicaoEmUrgencia(modo: modo, estado: estado, posicoesAbertas: posicoesAbertas, inicio: periodo.inicio, agora: agora)
            ? .urgencia : modo
    }
}

/// Item da lista de vagas abertas: sem endereço exato nem responsável, que só o detalhe traz.
public struct VagaNaLista: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let funcao: Funcao
    public let estabelecimento: PerfilPublico
    public let periodo: Periodo
    public let local: String
    public let regiaoAdministrativa: String
    public let distanciaKm: Double
    public let valor: Dinheiro
    public let posicoesAbertas: Int
    public let inclusos: Inclusos
    /// Contrato 0.2.131: `false` quando a casa não tem CNPJ e quem lê não tem o turno confirmado. Aí `local` é um
    /// texto no lugar do endereço, e a distância é até o centro da região. Ausente vale liberado.
    public let enderecoLiberado: Bool?
    public var enderecoEscondido: Bool { enderecoLiberado == false }
    public let modo: ModoPreenchimento

    public init(
        id: UUID,
        funcao: Funcao,
        estabelecimento: PerfilPublico,
        periodo: Periodo,
        local: String,
        regiaoAdministrativa: String,
        distanciaKm: Double,
        valor: Dinheiro,
        posicoesAbertas: Int,
        inclusos: Inclusos,
        modo: ModoPreenchimento,
        enderecoLiberado: Bool? = nil
    ) {
        self.enderecoLiberado = enderecoLiberado
        self.id = id
        self.funcao = funcao
        self.estabelecimento = estabelecimento
        self.periodo = periodo
        self.local = local
        self.regiaoAdministrativa = regiaoAdministrativa
        self.distanciaKm = distanciaKm
        self.valor = valor
        self.posicoesAbertas = posicoesAbertas
        self.inclusos = inclusos
        self.modo = modo
    }
}

public struct VagaResumo: Codable, Hashable, Identifiable, Sendable {
    public let origem: OrigemVaga?
    public let vagaOrigemId: UUID?
    public let id: UUID
    public let funcao: String
    public let local: String
    public let regiaoAdministrativa: String
    public let periodo: Periodo
    public let valor: Dinheiro

    public init(id: UUID, funcao: String, local: String, regiaoAdministrativa: String, periodo: Periodo, valor: Dinheiro, origem: OrigemVaga? = nil, vagaOrigemId: UUID? = nil) {
        self.origem = origem
        self.vagaOrigemId = vagaOrigemId
        self.id = id
        self.funcao = funcao
        self.local = local
        self.regiaoAdministrativa = regiaoAdministrativa
        self.periodo = periodo
        self.valor = valor
    }

    /// O `Codable` do domínio é o formato do cache do aparelho (`TurnoPersistido`), não o da API.
    /// Turno guardado por um build anterior ao contrato 0.2.20 não tem a região: continua legível,
    /// com a região vazia, até a próxima leitura com rede regravar o cache. Sem isto, Meus turnos
    /// deixaria de abrir em modo avião logo depois da atualização do app.
    public init(from decoder: any Decoder) throws {
        let campos = try decoder.container(keyedBy: CodingKeys.self)
        origem = try campos.decodeIfPresent(OrigemVaga.self, forKey: .origem)
        vagaOrigemId = try campos.decodeIfPresent(UUID.self, forKey: .vagaOrigemId)
        id = try campos.decode(UUID.self, forKey: .id)
        funcao = try campos.decode(String.self, forKey: .funcao)
        local = try campos.decode(String.self, forKey: .local)
        regiaoAdministrativa = try campos.decodeIfPresent(String.self, forKey: .regiaoAdministrativa) ?? ""
        periodo = try campos.decode(Periodo.self, forKey: .periodo)
        valor = try campos.decode(Dinheiro.self, forKey: .valor)
    }
}

public enum EstadoPosicao: String, Codable, Sendable {
    case aberta
    case confirmada
    case cumprida
    case cancelada
}

public struct Posicao: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let vagaID: UUID
    public let estado: EstadoPosicao
    public let profissionalID: UUID?

    public init(id: UUID, vagaID: UUID, estado: EstadoPosicao, profissionalID: UUID?) {
        self.id = id
        self.vagaID = vagaID
        self.estado = estado
        self.profissionalID = profissionalID
    }
}

public enum Verificacao: String, Codable, Sendable {
    case pendente
    case verificado
    case naoVerificado = "nao_verificado"

    /// Verificação nova do contrato cai em `pendente`: a tela não afirma nem nega a presença.
    public init(from decoder: Decoder) throws {
        let valor = try decoder.singleValueContainer().decode(String.self)
        self = Verificacao(rawValue: valor) ?? .pendente
    }
}

public enum TipoRegistro: String, Codable, Sendable {
    case geolocalizado
    case manual
    /// Presença verificada pela leitura do código que a casa mostrou (contrato 0.2.68). O check-in nasce
    /// `manual` e passa a `codigo` na validação.
    case codigo

    /// Valor desconhecido de `ResultadoRegistro` cai em `manual`, o que menos afirma: a tela o trata como
    /// registro que ainda espera confirmação. Nos DTOs de turno e do painel, que leem com
    /// `TipoRegistro(rawValue:)`, o valor desconhecido vira nulo.
    public init(from decoder: Decoder) throws {
        let valor = try decoder.singleValueContainer().decode(String.self)
        self = TipoRegistro(rawValue: valor) ?? .manual
    }
}

public struct Contato: Codable, Hashable, Sendable {
    public let nome: String
    public let telefone: String
    public let whatsappURL: URL
    public let visivelAte: Date

    public init(nome: String, telefone: String, whatsappURL: URL, visivelAte: Date) {
        self.nome = nome
        self.telefone = telefone
        self.whatsappURL = whatsappURL
        self.visivelAte = visivelAte
    }

    public func estaVisivel(em instante: Date) -> Bool { instante <= visivelAte }
}

/// O ciclo da candidatura (`EstadoCandidatura` do contrato). No modo seleção ela nasce `pendente`
/// e só a escolha a leva a `aceita`; no modo urgência já nasce `aceita`.
public enum EstadoCandidatura: String, Codable, CaseIterable, Sendable {
    /// Candidatou-se e espera a escolha.
    case pendente
    case aceita
    /// A vaga encheu com outros escolhidos.
    case recusada
    /// O profissional desistiu antes da escolha, sem penalidade (RN24).
    case retirada
    /// A vaga fechou sem escolhê-la: 24 h antes do início, cancelada ou encerrada.
    case expirada
}

/// A candidatura como o profissional a vê em `minhas_candidaturas` (`Candidatura` do contrato).
/// Traz o `turnoID` (0.2.32) quando a candidatura for aceita.
public struct Candidatura: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let vaga: VagaResumo
    public let estado: EstadoCandidatura
    public let criadaEm: Date
    public let turnoID: UUID?

    public init(id: UUID, vaga: VagaResumo, estado: EstadoCandidatura, criadaEm: Date, turnoID: UUID? = nil) {
        self.id = id
        self.vaga = vaga
        self.estado = estado
        self.criadaEm = criadaEm
        self.turnoID = turnoID
    }
}

/// Quem espera a escolha numa vaga de seleção, como a casa vê em `candidatos_da_vaga` (`Candidato`
/// do contrato): o perfil público, com a reputação e o denominador (RN08), e nunca o contato (RN10).
public struct Candidato: Codable, Hashable, Identifiable, Sendable {
    public let candidaturaID: UUID
    public let profissional: PerfilPublico
    public let criadaEm: Date
    /// `da_equipe` (contrato 0.2.38, decisão D7): o profissional está na equipe de confiança da
    /// casa. Serve só ao selo "da sua equipe"; a lista continua em ordem de chegada (RN06).
    /// Ausente na resposta vale `false`.
    public let daEquipe: Bool

    public init(candidaturaID: UUID, profissional: PerfilPublico, criadaEm: Date, daEquipe: Bool = false) {
        self.candidaturaID = candidaturaID
        self.profissional = profissional
        self.criadaEm = criadaEm
        self.daEquipe = daEquipe
    }

    public var id: UUID { candidaturaID }
}

/// Quem confirmou a presença (contrato 0.2.163): a casa, à mão ou pelo código, ou uma pessoa da Equipe Frila. Valor que o
/// app não conhece fica sem valor, e a tela usa a frase neutra.
public enum QuemConfirmouPresenca: String, Codable, Sendable {
    case estabelecimento
    case equipeFrila = "equipe_frila"
}

/// Check-in ou check-out de um turno. A coordenada nunca sai do aparelho, só a distância (RN22).
public struct Presenca: Codable, Hashable, Sendable {
    public let instante: Date
    public let tipo: TipoRegistro?
    public let distanciaMetros: Int?
    public let confirmadaEm: Date?
    public let confirmadaPor: QuemConfirmouPresenca?

    public init(instante: Date, tipo: TipoRegistro? = nil, distanciaMetros: Int?, confirmadaEm: Date? = nil,
                confirmadaPor: QuemConfirmouPresenca? = nil) {
        self.instante = instante
        self.tipo = tipo
        self.distanciaMetros = distanciaMetros
        self.confirmadaEm = confirmadaEm
        self.confirmadaPor = confirmadaPor
    }
}

/// Registro que as duas partes leem na 0.2.32. Não contém o motivo privado do painel.
public struct CancelamentoDoTurno: Codable, Hashable, Sendable {
    public let causa: CausaDoCancelamento
    public let falta: Bool
    public let canceladaEm: Date

    public init(causa: CausaDoCancelamento, falta: Bool, canceladaEm: Date) {
        self.causa = causa
        self.falta = falta
        self.canceladaEm = canceladaEm
    }
}

public struct Turno: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let posicaoID: UUID
    public let vaga: VagaResumo
    public let contraparte: PerfilPublico
    /// Desde o contrato 0.2.122 o servidor manda `null`: o Frila não troca contato entre as partes. Fica
    /// opcional só para ler o servidor anterior à Fase 2 e os caches antigos; o app não o usa.
    public let contatoVisivelAte: Date?
    /// Quando o profissional avisou que está a caminho (contrato 0.2.25). Não é presença: o
    /// check-in continua sendo o registro que vale.
    public let aCaminhoEm: Date?
    public let checkin: Presenca?
    public let checkout: Presenca?
    public let verificacao: Verificacao
    public let valorAcordado: Dinheiro
    public let podeAvaliar: Bool
    /// Ausente no servidor anterior à 0.2.31; não presume confirmação.
    public let estado: EstadoPosicao?
    /// Avaliação deste lado do turno, nunca o voto recebido da contraparte.
    public let avaliacao: Avaliacao?
    /// `nil` preserva caches antigos. `true` distingue resposta nula de campo ausente.
    public let avaliacaoInformada: Bool?
    /// Instante local da leitura da API; o cache conserva a data, sem renovar um nulo antigo.
    public let avaliacaoLidaEm: Date?
    public let cancelamento: CancelamentoDoTurno?
    public var servidorInformaAvaliacao: Bool { avaliacaoInformada == true || avaliacao != nil }
    public var cancelado: Bool { estado == .cancelada }
    /// Sempre `nil` desde o contrato 0.2.122: o Frila não troca contato entre as partes. Fica para ler
    /// caches de versões antigas, que o cache esvazia na leitura.
    public let contato: Contato?

    public init(
        id: UUID,
        posicaoID: UUID,
        vaga: VagaResumo,
        contraparte: PerfilPublico,
        contatoVisivelAte: Date? = nil,
        aCaminhoEm: Date? = nil,
        checkin: Presenca? = nil,
        checkout: Presenca? = nil,
        verificacao: Verificacao,
        valorAcordado: Dinheiro,
        podeAvaliar: Bool,
        contato: Contato? = nil,
        estado: EstadoPosicao? = nil,
        avaliacao: Avaliacao? = nil,
        avaliacaoInformada: Bool? = nil,
        cancelamento: CancelamentoDoTurno? = nil,
        avaliacaoLidaEm: Date? = nil
    ) {
        self.id = id
        self.posicaoID = posicaoID
        self.vaga = vaga
        self.contraparte = contraparte
        self.contatoVisivelAte = contatoVisivelAte
        self.aCaminhoEm = aCaminhoEm
        self.checkin = checkin
        self.checkout = checkout
        self.verificacao = verificacao
        self.valorAcordado = valorAcordado
        self.podeAvaliar = podeAvaliar
        self.contato = contato
        self.estado = estado
        self.avaliacao = avaliacao
        self.avaliacaoInformada = avaliacaoInformada
        self.cancelamento = cancelamento
        self.avaliacaoLidaEm = avaliacaoLidaEm
    }

    // A data da leitura é metadado do cache, não muda a identidade nem o conteúdo do turno.
    public static func == (lhs: Turno, rhs: Turno) -> Bool {
        lhs.id == rhs.id && lhs.posicaoID == rhs.posicaoID && lhs.vaga == rhs.vaga &&
        lhs.contraparte == rhs.contraparte && lhs.contatoVisivelAte == rhs.contatoVisivelAte &&
        lhs.aCaminhoEm == rhs.aCaminhoEm && lhs.checkin == rhs.checkin && lhs.checkout == rhs.checkout &&
        lhs.verificacao == rhs.verificacao && lhs.valorAcordado == rhs.valorAcordado &&
        lhs.podeAvaliar == rhs.podeAvaliar && lhs.contato == rhs.contato && lhs.estado == rhs.estado &&
        lhs.avaliacao == rhs.avaliacao && lhs.avaliacaoInformada == rhs.avaliacaoInformada &&
        lhs.cancelamento == rhs.cancelamento
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(id)
    }

    public func com(contato: Contato?) -> Turno {
        Turno(
            id: id, posicaoID: posicaoID, vaga: vaga, contraparte: contraparte, contatoVisivelAte: contatoVisivelAte,
            aCaminhoEm: aCaminhoEm, checkin: checkin, checkout: checkout, verificacao: verificacao,
            valorAcordado: valorAcordado, podeAvaliar: podeAvaliar, contato: contato,
            estado: estado, avaliacao: avaliacao, avaliacaoInformada: avaliacaoInformada,
            cancelamento: cancelamento, avaliacaoLidaEm: avaliacaoLidaEm
        )
    }

    public func com(aCaminhoEm: Date?) -> Turno {
        Turno(
            id: id, posicaoID: posicaoID, vaga: vaga, contraparte: contraparte, contatoVisivelAte: contatoVisivelAte,
            aCaminhoEm: aCaminhoEm, checkin: checkin, checkout: checkout, verificacao: verificacao,
            valorAcordado: valorAcordado, podeAvaliar: podeAvaliar, contato: contato,
            estado: estado, avaliacao: avaliacao, avaliacaoInformada: avaliacaoInformada,
            cancelamento: cancelamento, avaliacaoLidaEm: avaliacaoLidaEm
        )
    }

    public func com(avaliacao: Avaliacao) -> Turno {
        Turno(
            id: id, posicaoID: posicaoID, vaga: vaga, contraparte: contraparte, contatoVisivelAte: contatoVisivelAte,
            aCaminhoEm: aCaminhoEm, checkin: checkin, checkout: checkout, verificacao: verificacao,
            valorAcordado: valorAcordado, podeAvaliar: false, contato: contato,
            estado: estado, avaliacao: avaliacao, avaliacaoInformada: true,
            cancelamento: cancelamento, avaliacaoLidaEm: avaliacaoLidaEm
        )
    }

}

public struct ResultadoRegistro: Codable, Hashable, Sendable {
    public let turnoID: UUID
    public let tipo: TipoRegistro
    public let verificacao: Verificacao
    public let registradoEm: Date
    public let distanciaMetros: Int?
    /// Só em `fazer_checkin` (0.2.68): o servidor recusou a verificação pelo GPS por sinal suspeito, e a
    /// casa precisa atestar a chegada. A tela não diz qual sinal pesou. Ausente vale `false`.
    public let codigoExigido: Bool
    /// Só em `fazer_checkin` (0.2.68): a presença está pendente e o caminho do código está aberto para o
    /// turno. O app só oferece a leitura do código com `true`. Ausente vale `false`.
    public let codigoDisponivel: Bool

    public init(
        turnoID: UUID, tipo: TipoRegistro, verificacao: Verificacao, registradoEm: Date, distanciaMetros: Int?,
        codigoExigido: Bool = false, codigoDisponivel: Bool = false
    ) {
        self.turnoID = turnoID
        self.tipo = tipo
        self.verificacao = verificacao
        self.registradoEm = registradoEm
        self.distanciaMetros = distanciaMetros
        self.codigoExigido = codigoExigido
        self.codigoDisponivel = codigoDisponivel
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        turnoID = try c.decode(UUID.self, forKey: .turnoID)
        tipo = try c.decode(TipoRegistro.self, forKey: .tipo)
        verificacao = try c.decode(Verificacao.self, forKey: .verificacao)
        registradoEm = try c.decode(Date.self, forKey: .registradoEm)
        distanciaMetros = try c.decodeIfPresent(Int.self, forKey: .distanciaMetros)
        codigoExigido = try c.decodeIfPresent(Bool.self, forKey: .codigoExigido) ?? false
        codigoDisponivel = try c.decodeIfPresent(Bool.self, forKey: .codigoDisponivel) ?? false
    }
}

/// O que o aparelho diz da leitura de localização do toque do check-in, para a proteção por risco
/// (contrato 0.2.68). Nenhuma coordenada. O servidor usa os sinais na decisão e não os grava. Só vai com
/// `recursos.checkinPorCodigo` ligado; sem a chave, o corpo do check-in fica como era.
public struct SinaisDoCheckin: Equatable, Sendable {
    /// A leitura veio de fonte simulada por software (`CLLocationSourceInformation.isSimulatedBySoftware`).
    public let localizacaoSimulada: Bool
    /// Precisão horizontal em metros inteiros; `nil` quando o aparelho não a informa. Nulo não é precisão ruim.
    public let precisaoMetros: Int?
    /// Entre as leituras do mesmo toque, a posição saltou mais do que um deslocamento possível.
    public let saltoDePosicao: Bool

    public init(localizacaoSimulada: Bool, precisaoMetros: Int?, saltoDePosicao: Bool) {
        self.localizacaoSimulada = localizacaoSimulada
        self.precisaoMetros = precisaoMetros
        self.saltoDePosicao = saltoDePosicao
    }

    /// Os sinais de uma leitura. A precisão que o aparelho não informa (negativa ou não finita) sai nula.
    public init(leitura: LeituraDeLocalizacao) {
        let precisao = leitura.precisaoHorizontalMetros
        self.init(
            localizacaoSimulada: leitura.simulada,
            precisaoMetros: precisao.isFinite && precisao >= 0 ? Int(precisao.rounded()) : nil,
            saltoDePosicao: leitura.saltoDePosicao
        )
    }
}

/// O código de check-in em vigor, só para quem opera a casa do turno (contrato 0.2.68). O QR carrega
/// exatamente `codigo`. Não entra em log, aviso nem resposta de terceiros.
public struct CodigoDeCheckin: Equatable, Sendable {
    public let turnoID: UUID
    public let codigo: String
    public let expiraEm: Date
    /// A validade que resta, contada pelo servidor na resposta (até 300): a tela conta a partir dela.
    public let segundosRestantes: Int

    public init(turnoID: UUID, codigo: String, expiraEm: Date, segundosRestantes: Int) {
        self.turnoID = turnoID
        self.codigo = codigo
        self.expiraEm = expiraEm
        self.segundosRestantes = segundosRestantes
    }
}

/// Resposta de `avisar_a_caminho` (contrato 0.2.25): o instante que ficou gravado no turno.
public struct ResultadoACaminho: Codable, Hashable, Sendable {
    public let turnoID: UUID
    public let aCaminhoEm: Date

    public init(turnoID: UUID, aCaminhoEm: Date) {
        self.turnoID = turnoID
        self.aCaminhoEm = aCaminhoEm
    }
}

public struct Avaliacao: Codable, Hashable, Sendable {
    public let turnoID: UUID
    public let resposta: Bool
    public let criadaEm: Date

    public init(turnoID: UUID, resposta: Bool, criadaEm: Date) {
        self.turnoID = turnoID
        self.resposta = resposta
        self.criadaEm = criadaEm
    }
}

/// Resposta de `cancelar_posicao` e de `reabrir_por_atraso`. A posição cancelada não volta a ficar
/// aberta: quando a vaga reabre, é uma posição nova, e é ela que `novaPosicaoID` traz (RN12).
public struct ResultadoCancelamento: Codable, Hashable, Sendable {
    public let posicaoID: UUID
    /// Conta como falta do profissional: cancelamento dele a menos de 24 h do início, ou reabertura
    /// por atraso.
    public let falta: Bool
    /// Falso quando o turno ficou descoberto, sem posição nova para preencher.
    public let reaberta: Bool
    public let novaPosicaoID: UUID?

    public init(posicaoID: UUID, falta: Bool, reaberta: Bool, novaPosicaoID: UUID?) {
        self.posicaoID = posicaoID
        self.falta = falta
        self.reaberta = reaberta
        self.novaPosicaoID = novaPosicaoID
    }
}

/// Resposta de `cancelar_vaga`: a vaga inteira cancelada, com as posições abertas e as confirmadas.
public struct VagaCancelada: Codable, Hashable, Sendable {
    public let vagaID: UUID
    public let estado: EstadoVaga
    public let posicoesCanceladas: Int

    public init(vagaID: UUID, estado: EstadoVaga, posicoesCanceladas: Int) {
        self.vagaID = vagaID
        self.estado = estado
        self.posicoesCanceladas = posicoesCanceladas
    }
}

public enum CausaDoCancelamento: String, Codable, CaseIterable, Hashable, Sendable {
    case profissional
    case estabelecimento
    case reaberturaPorAtraso = "reabertura_por_atraso"
    case noShowSemCheckin = "no_show_sem_checkin"
    case outro

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let rawValue = try container.decode(String.self)
        self = CausaDoCancelamento(rawValue: rawValue) ?? .outro
    }
}

/// O que o servidor grava no lugar do dado que saiu. Não é texto para a tela.
public enum MarcaDeDadoRemovido: String, CaseIterable, Sendable {
    case porExclusao = "[removido por exclusão de conta]"
    case pelaModeracao = "[removido pela moderação]"
    /// Fim do prazo de guarda.
    case peloPrazo = "Expurgado (LGPD)"

    /// Só a marca inteira conta; texto que apenas a cita não é marca.
    public init?(_ texto: String?) {
        self.init(rawValue: texto?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")
    }
}

public struct CancelamentoDaPosicao: Codable, Hashable, Sendable {
    public let causa: CausaDoCancelamento
    public let falta: Bool
    public let motivo: String?
    public let canceladaEm: Date

    public init(causa: CausaDoCancelamento, falta: Bool, motivo: String?, canceladaEm: Date) {
        self.causa = causa
        self.falta = falta
        self.motivo = Self.paraACasa(motivo)
        self.canceladaEm = canceladaEm
    }

    public init(from decoder: any Decoder) throws {
        let campos = try decoder.container(keyedBy: CodingKeys.self)
        self.init(causa: try campos.decode(CausaDoCancelamento.self, forKey: .causa),
                  falta: try campos.decode(Bool.self, forKey: .falta),
                  motivo: try campos.decodeIfPresent(String.self, forKey: .motivo),
                  canceladaEm: try campos.decode(Date.self, forKey: .canceladaEm))
    }

    /// A casa não vê dado de saúde: o motivo antigo "Problema de saúde" vira "Imprevisto pessoal", sem o detalhe que
    /// vinha depois dos dois-pontos. O motivo que o servidor removeu some, sem mostrar a marca. Vale para o que chega do
    /// servidor e para o painel guardado no aparelho.
    private static func paraACasa(_ motivo: String?) -> String? {
        guard MarcaDeDadoRemovido(motivo) == nil else { return nil }
        // Só para comparar, como na web e no Android: decompõe, tira acento e marca (Mn) e caractere invisível (Cf), e só
        // então junta os espaços em sequência num só.
        let letras = (motivo ?? "").decomposedStringWithCanonicalMapping.unicodeScalars
            .filter { ![.nonspacingMark, .format].contains($0.properties.generalCategory) }
        let antigo = String(String.UnicodeScalarView(letras)).split(whereSeparator: \.isWhitespace).joined(separator: " ")
            .range(of: "Problema de saude", options: [.anchored, .caseInsensitive])
        return antigo == nil ? motivo : "Imprevisto pessoal"
    }
}

public struct PosicaoNoPainel: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let estado: EstadoPosicao
    public let profissional: PerfilPublico?
    public let turnoID: UUID?
    public let verificacao: Verificacao?
    public let emAtraso: Bool
    /// Nulo enquanto o profissional não avisou, ou se a posição ainda não tem turno (contrato 0.2.25).
    public let aCaminhoEm: Date?
    /// Hora do toque no check-in (contrato 0.2.31). Opcional: o servidor anterior à 0.2.31 não manda.
    public let checkinEm: Date?
    /// Tipo do check-in (contrato 0.2.31). Opcional.
    public let checkinTipo: TipoRegistro?
    /// Quando o contratante confirmou o check-in manual (contrato 0.2.31). Opcional.
    public let checkinConfirmadoEm: Date?
    /// Quem confirmou a presença (contrato 0.2.163). Opcional.
    public let checkinConfirmadoPor: QuemConfirmouPresenca?
    /// Por que a posição foi cancelada (contrato 0.2.31, RN12). Opcional.
    public let cancelamento: CancelamentoDaPosicao?

    public init(
        id: UUID, estado: EstadoPosicao, profissional: PerfilPublico?, turnoID: UUID?, verificacao: Verificacao?,
        emAtraso: Bool, aCaminhoEm: Date? = nil, checkinEm: Date? = nil, checkinTipo: TipoRegistro? = nil,
        checkinConfirmadoEm: Date? = nil, checkinConfirmadoPor: QuemConfirmouPresenca? = nil,
        cancelamento: CancelamentoDaPosicao? = nil
    ) {
        self.id = id
        self.estado = estado
        self.profissional = profissional
        self.turnoID = turnoID
        self.verificacao = verificacao
        self.emAtraso = emAtraso
        self.aCaminhoEm = aCaminhoEm
        self.checkinEm = checkinEm
        self.checkinTipo = checkinTipo
        self.checkinConfirmadoEm = checkinConfirmadoEm
        self.checkinConfirmadoPor = checkinConfirmadoPor
        self.cancelamento = cancelamento
    }
}

public struct VagaNoPainel: Codable, Hashable, Sendable {
    public let vaga: VagaResumo
    public let modo: ModoPreenchimento
    public let estado: EstadoVaga
    /// "Oculta pela Equipe" (contrato 0.2.23): fora da vitrine e do despacho, sem escolha de
    /// candidato e sem republicação, até a Equipe Frila reexibi-la. O `estado` não muda.
    public let oculta: Bool
    public let alertaVagaVazia: Bool
    public let candidatosPendentes: Int
    public let posicoes: [PosicaoNoPainel]
    /// 0.2.41: Quantas posições republicar_posicoes_restantes republicaria agora, ou nulo quando a
    /// vaga não é republicável por esse caminho. O botão só aparece quando for > 0.
    public let republicavelEmUrgencia: Int?

    public init(
        vaga: VagaResumo, modo: ModoPreenchimento, estado: EstadoVaga, oculta: Bool = false, alertaVagaVazia: Bool,
        candidatosPendentes: Int, posicoes: [PosicaoNoPainel], republicavelEmUrgencia: Int? = nil
    ) {
        self.vaga = vaga
        self.modo = modo
        self.estado = estado
        self.oculta = oculta
        self.alertaVagaVazia = alertaVagaVazia
        self.candidatosPendentes = candidatosPendentes
        self.posicoes = posicoes
        self.republicavelEmUrgencia = republicavelEmUrgencia
    }
}

extension VagaNoPainel {
    /// O botão "Republicar N posições em urgência" só aparece quando maior que zero (0.2.41, D1-C).
    public var podeRepublicarEmUrgencia: Bool {
        guard let republicavelEmUrgencia else { return false }
        return republicavelEmUrgencia > 0
    }

    /// As posições que contam no total da vaga. O painel traz também a cancelada (para dizer a causa):
    /// reaberta, o mesmo lugar viria duas vezes, e quem parou de procurar fechou os vazios. Vazia (vaga
    /// cancelada, ou parou sem ninguém), a tela não mostra contagem: diz só o estado.
    public var posicoesNaContagem: [PosicaoNoPainel] { posicoes.filter { $0.estado != .cancelada } }

    /// Quantas posições ainda esperam alguém.
    public var posicoesAbertas: Int { posicoes.count { $0.estado == .aberta } }

    /// Nasceu de uma chamada direta e está sem ninguém: o servidor não a mostra a mais ninguém (0.2.55), e só chamar outra
    /// pessoa ou publicar para todos a preenche.
    public var soPorChamada: Bool {
        vaga.origem == .chamadaDireta && estado == .publicada
            && !posicoes.contains { $0.estado == .confirmada || $0.estado == .cumprida }
    }

    /// Por que caiu a última posição que alguém ocupou; `nil` se ninguém chegou a ocupar.
    public var causaDaUltimaSaida: CausaDoCancelamento? {
        posicoes.filter { $0.estado == .cancelada }.compactMap(\.cancelamento).max { $0.canceladaEm < $1.canceladaEm }?.causa
    }

    /// A vaga de seleção com posição aberta a 24 h ou menos do início: a posição é reposta em
    /// urgência (`RegraDaSelecao`), e a casa não escolhe candidato nela.
    public func reposicaoEmUrgencia(em agora: Date) -> Bool {
        RegraDaSelecao.reposicaoEmUrgencia(modo: modo, estado: estado, posicoesAbertas: posicoesAbertas, inicio: vaga.periodo.inicio, agora: agora)
    }
}

public struct Painel: Codable, Hashable, Sendable {
    public let estabelecimentoID: UUID
    public let vagas: [VagaNoPainel]
    public let checkinsPendentes: [UUID]

    public init(estabelecimentoID: UUID, vagas: [VagaNoPainel], checkinsPendentes: [UUID]) {
        self.estabelecimentoID = estabelecimentoID
        self.vagas = vagas
        self.checkinsPendentes = checkinsPendentes
    }
}

// MARK: Confiança e direitos

public enum MotivoDenuncia: String, Codable, CaseIterable, Sendable {
    case assedio
    case discriminacao
    case riscoSeguranca = "risco_seguranca"
    /// Fraude e documento falso chegam por aqui, com o relato (decisão de produto de 30/09).
    case outro
    /// 0.2.139: os dois motivos com prazo em lei. Só aparecem com `recursos.denunciaUrgente`.
    case conteudoIntimo = "conteudo_intimo"
    case violenciaMulher = "violencia_mulher"

    public static let comuns: [MotivoDenuncia] = [.assedio, .discriminacao, .riscoSeguranca, .outro]
    public static let urgentes: [MotivoDenuncia] = [.conteudoIntimo, .violenciaMulher]
    public var urgente: Bool { Self.urgentes.contains(self) }
}

/// A versão da frase da regra do bloqueio que a tela mostra. Muda só quando a frase mudar.
public enum RegraDoBloqueio {
    public static let versao = "2026-12-27"
}

/// 0.2.139: o que se denuncia num dos motivos com prazo em lei.
public enum ConteudoDenunciado: String, Codable, CaseIterable, Sendable {
    case fotoPerfil = "foto_perfil"
    case textoPerfil = "texto_perfil"
    case textoVaga = "texto_vaga"
    case recadoChamada = "recado_chamada"
    case motivoCancelamento = "motivo_cancelamento"
    case nome
    case nenhum
}

/// 0.2.139: quem avisa.
public enum PapelDeQuemAvisa: String, Codable, CaseIterable, Sendable {
    case vitima
    case representante
    case outraPessoa = "outra_pessoa"
}

/// 0.2.139: como o representante representa a pessoa.
public enum RepresentacaoDeQuemAvisa: String, Codable, CaseIterable, Sendable {
    case advogado
    case autoridade
    case responsavelLegal = "responsavel_legal"
    case pessoaAutorizada = "pessoa_autorizada"
}

/// 0.2.141: se a pessoa do conteúdo parece ter menos de 18 anos.
public enum PareceMenor: String, Codable, CaseIterable, Sendable {
    case sim
    case nao
    case naoSei = "nao_sei"
}

/// Quem a denúncia ou o bloqueio aponta: o par `alvo_tipo` + `alvo_id` do contrato. São o `tipo` e
/// o `id` do `PerfilPublico` que já está na tela; o servidor resolve a conta a partir deles, e o
/// app nunca vê o id de conta da outra parte (RN10).
public struct Alvo: Codable, Hashable, Sendable {
    public let tipo: TipoPerfilPublico
    public let id: UUID

    public init(tipo: TipoPerfilPublico, id: UUID) {
        self.tipo = tipo
        self.id = id
    }

    public init(_ perfil: PerfilPublico) {
        self.init(tipo: perfil.tipo, id: perfil.id)
    }
}

public enum TipoDeProtocolo: String, Codable, Sendable {
    case denuncia
    case contestacao
    case revisaoDespacho = "revisao_despacho"
    case suporte

    /// Tipo novo de protocolo cai em `denuncia`: o tipo é informativo, nenhuma tela decide nada por ele; o número e o prazo é que importam.
    public init(from decoder: Decoder) throws {
        let valor = try decoder.singleValueContainer().decode(String.self)
        self = TipoDeProtocolo(rawValue: valor) ?? .denuncia
    }
}

/// Categoria do chamado de suporte no turno (contrato 0.2.40, UC14).
public enum CategoriaSuporte: String, CaseIterable, Codable, Sendable {
    case endereco
    case atraso
    case conduta
    case seguranca
    case outro

    public init(from decoder: Decoder) throws {
        let valor = try decoder.singleValueContainer().decode(String.self)
        self = CategoriaSuporte(rawValue: valor) ?? .outro
    }
}

/// Registro de algo que a Equipe Frila responde por e-mail em até 5 dias úteis.
public struct Protocolo: Codable, Hashable, Sendable {
    public let ocorrenciaID: UUID
    public let tipo: TipoDeProtocolo
    public let criadaEm: Date
    public let prazoRespostaAte: DataCivil
    /// 0.2.139: só nos dois motivos com prazo em lei. Se o conteúdo indicado já saiu do ar, e até quando a equipe decide.
    public let conteudoOculto: Bool?
    public let decidirAte: Date?

    /// Em quantas horas a equipe decide; `nil` quando a resposta não permite afirmar um prazo.
    public var horasParaDecidir: Int? {
        guard let decidirAte else { return nil }
        let horas = Int((decidirAte.timeIntervalSince(criadaEm) / 3600).rounded())
        return (1...48).contains(horas) ? horas : nil
    }

    /// Os 8 primeiros caracteres hexadecimais de `ocorrenciaID` sem hifens, em maiúsculas (contrato 0.2.40).
    public var protocoloCurto: String {
        Self.calcularProtocoloCurto(ocorrenciaID)
    }

    public static func calcularProtocoloCurto(_ id: UUID) -> String {
        String(id.uuidString.replacingOccurrences(of: "-", with: "").prefix(8)).uppercased()
    }

    public init(ocorrenciaID: UUID, tipo: TipoDeProtocolo, criadaEm: Date, prazoRespostaAte: DataCivil,
                conteudoOculto: Bool? = nil, decidirAte: Date? = nil) {
        self.conteudoOculto = conteudoOculto
        self.decidirAte = decidirAte
        self.ocorrenciaID = ocorrenciaID
        self.tipo = tipo
        self.criadaEm = criadaEm
        self.prazoRespostaAte = prazoRespostaAte
    }
}

/// Bloqueio em vigor. Vale nos dois sentidos e, para membro de estabelecimento, na casa inteira (RF26).
public struct Bloqueio: Codable, Hashable, Sendable {
    public let alvo: Alvo
    public let criadoEm: Date

    public init(alvo: Alvo, criadoEm: Date) {
        self.alvo = alvo
        self.criadoEm = criadoEm
    }
}

/// Item de bloqueio retornado por `listar_bloqueios` (decisão A8 da PO, RF26, RN10).
/// Traz o par `alvo_tipo` + `alvo_id`, o nome público e a data de criação.
public struct ItemBloqueio: Codable, Hashable, Identifiable, Sendable {
    public var id: UUID { alvo.id }
    public let alvo: Alvo
    public let nome: String
    public let criadoEm: Date

    public init(alvo: Alvo, nome: String, criadoEm: Date) {
        self.alvo = alvo
        self.nome = nome
        self.criadoEm = criadoEm
    }
}

public struct Suspensao: Codable, Hashable, Sendable {
    public let motivo: String
    public let desde: Date
    /// A contestação em análise, se houver. Nula não garante que dá para contestar: o servidor
    /// recusa com `contestacao_ja_aberta` se já houve contestação desta suspensão, mesmo resolvida,
    /// e a contestação resolvida não aparece aqui.
    public let contestacao: Protocolo?

    public init(motivo: String, desde: Date, contestacao: Protocolo?) {
        self.motivo = motivo
        self.desde = desde
        self.contestacao = contestacao
    }
}

/// O que o titular vê da própria conta: o estado e, quando suspensa, o motivo, a data e a
/// contestação em andamento (RF24, RN13).
public struct SituacaoDaConta: Codable, Hashable, Sendable {
    public let estado: EstadoConta
    public let suspensao: Suspensao?

    public init(estado: EstadoConta, suspensao: Suspensao?) {
        self.estado = estado
        self.suspensao = suspensao
    }
}

/// O par que entra e sai da equipe de confiança de um estabelecimento (RF18, UC11). É o corpo de
/// `incluir_na_equipe` e `remover_da_equipe`, e o que as duas devolvem.
public struct MembroDaEquipe: Codable, Hashable, Sendable {
    public let estabelecimentoID: UUID
    public let profissionalID: UUID

    public init(estabelecimentoID: UUID, profissionalID: UUID) {
        self.estabelecimentoID = estabelecimentoID
        self.profissionalID = profissionalID
    }
}

/// Um estabelecimento cuja equipe de confiança inclui o profissional (RF18): as vagas dele chegam
/// mesmo além da distância máxima, desde que a função e a grade batam.
public struct EquipeDeConfiancaDoProfissional: Codable, Hashable, Identifiable, Sendable {
    public let estabelecimentoID: UUID
    public let nome: String

    public var id: UUID { estabelecimentoID }

    public init(estabelecimentoID: UUID, nome: String) {
        self.estabelecimentoID = estabelecimentoID
        self.nome = nome
    }
}

/// O que decide se o profissional recebe a notificação de uma vaga (RF27, LGPD art. 20): função,
/// grade semanal de disponibilidade, distância do ponto base e as equipes de confiança de que faz
/// parte. O texto da tela "Por que recebo vagas" é do app; aqui só os dados em vigor.
public struct CriteriosDeNotificacao: Codable, Hashable, Sendable {
    public let funcoes: [Funcao]
    public let disponibilidades: [JanelaDeDisponibilidade]
    /// Parâmetro do sistema; hoje, 15 km (RN05).
    public let distanciaMaximaKm: Double
    public let equipesDeConfianca: [EquipeDeConfiancaDoProfissional]
    /// Teto de RN23; hoje, 30 minutos.
    public let notificacoesNoMaximoACadaMin: Int
    /// 0.2.62 (RF27): o protocolo da contestação do despacho que o titular já fez, em análise ou já
    /// respondida. `nil` se ainda não contestou, ou se o servidor é anterior à 0.2.62 e não manda o campo.
    public let contestacao: Protocolo?

    public init(
        funcoes: [Funcao],
        disponibilidades: [JanelaDeDisponibilidade],
        distanciaMaximaKm: Double,
        equipesDeConfianca: [EquipeDeConfiancaDoProfissional],
        notificacoesNoMaximoACadaMin: Int,
        contestacao: Protocolo? = nil
    ) {
        self.funcoes = funcoes
        self.disponibilidades = disponibilidades
        self.distanciaMaximaKm = distanciaMaximaKm
        self.equipesDeConfianca = equipesDeConfianca
        self.notificacoesNoMaximoACadaMin = notificacoesNoMaximoACadaMin
        self.contestacao = contestacao
    }

    /// Sem função, sem grade e sem equipe: nenhuma vaga chega por notificação, e a tela diz isso em
    /// vez de mostrar três seções vazias.
    public var semCriterios: Bool { funcoes.isEmpty && disponibilidades.isEmpty && equipesDeConfianca.isEmpty }
}

// MARK: - Telemetria (RN15, RNF08, contrato 0.2.41)

/// Dicionário estrito e fechado de eventos de telemetria do app (contrato 0.2.41, RN15, RNF08, T-0017).
/// Não aceita texto livre nem parâmetros arbitrários.
public enum EventoDeTelemetria: String, Codable, CaseIterable, Sendable {
    case appAberto = "app_aberto"
    case cadastroConcluido = "cadastro_concluido"
    case permissaoPushNegada = "permissao_push_negada"
    case vagaVista = "vaga_vista"
    case vagaDetalheAberto = "vaga_detalhe_aberto"
    case candidaturaEnviada = "candidatura_enviada"
    case candidaturaRetirada = "candidatura_retirada"
    case checkinTentado = "checkin_tentado"
    case checkinConcluido = "checkin_concluido"
    case checkoutConcluido = "checkout_concluido"
    case avaliacaoEnviada = "avaliacao_enviada"
    case contatoAberto = "contato_aberto"
    case acaoEnfileiradaOffline = "acao_enfileirada_offline"
    case atualizacaoObrigatoriaExibida = "atualizacao_obrigatoria_exibida"
}

/// Registro de evento de telemetria com identificadores relacionais opcionais e instante de ocorrência.
public struct RegistroDeEvento: Codable, Equatable, Sendable {
    public let evento: EventoDeTelemetria
    public let vagaID: UUID?
    public let turnoID: UUID?
    public let ocorridoEm: Date?

    public init(
        evento: EventoDeTelemetria,
        vagaID: UUID? = nil,
        turnoID: UUID? = nil,
        ocorridoEm: Date? = nil
    ) {
        self.evento = evento
        self.vagaID = vagaID
        self.turnoID = turnoID
        self.ocorridoEm = ocorridoEm
    }
}


// MARK: Foto de perfil (contrato 0.2.54, RN37 e RN46)

/// Tipos de mídia do contrato. Nesta versão só `fotoPerfil` está disponível.
/// Descartadas galeria e currículo: se vier qualquer outro tipo desconhecido do servidor,
/// o app tolera e decodifica como `.desconhecido(texto)` sem quebrar.
public enum TipoMidia: Hashable, Sendable, CaseIterable {
    case fotoPerfil
    case desconhecido(String)

    public static var allCases: [TipoMidia] {
        [.fotoPerfil]
    }

    public var rawValue: String {
        switch self {
        case .fotoPerfil: return "foto_perfil"
        case .desconhecido(let texto): return texto
        }
    }

    public init(rawValue: String) {
        switch rawValue {
        case "foto_perfil": self = .fotoPerfil
        default: self = .desconhecido(rawValue)
        }
    }
}

extension TipoMidia: Codable {
    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let texto = try container.decode(String.self)
        self.init(rawValue: texto)
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(rawValue)
    }
}

/// `enviando` → `em_analise` → `aprovada`, `recusada` ou `nao_publicada` (a análise falhou 4 vezes);
/// `aprovada` → `ocultada` (duas denúncias) ou `removida` (pelo dono). Só `aprovada` aparece para outra conta.
public enum EstadoMidia: String, Codable, CaseIterable, Sendable {
    case enviando
    case emAnalise = "em_analise"
    case aprovada
    case recusada
    case naoPublicada = "nao_publicada"
    case ocultada
    case removida
}

/// Motivo genérico da recusa, que a tela traduz em texto amigável. O código fino do modelo nunca sai da API.
public enum MotivoRecusaMidia: String, Codable, CaseIterable, Sendable {
    case fotoInadequada = "foto_inadequada"
    case textoOuDadoPessoal = "texto_ou_dado_pessoal"
    case naoEPessoaOuServico = "nao_e_pessoa_ou_servico"
    case naoAnalisada = "nao_analisada"
}

/// A mídia como o dono a vê. Nunca traz o caminho no Storage, o código fino do motivo nem o hash.
public struct Midia: Codable, Hashable, Identifiable, Sendable {
    public let id: UUID
    public let tipo: TipoMidia
    public let estado: EstadoMidia
    public let motivoRecusa: MotivoRecusaMidia?
    /// `true` só com a mídia `recusada` ou `nao_publicada`, a nova análise ainda não pedida e o
    /// arquivo ainda não expurgado.
    public let podePedirNovaAnalise: Bool
    /// URL assinada por 1 h, só com a mídia `aprovada`.
    public let url: URL?
    public let estabelecimentoID: UUID?
    public let enviadaEm: Date?
    public let decididaEm: Date?

    public init(
        id: UUID,
        tipo: TipoMidia = .fotoPerfil,
        estado: EstadoMidia,
        motivoRecusa: MotivoRecusaMidia? = nil,
        podePedirNovaAnalise: Bool = false,
        url: URL? = nil,
        estabelecimentoID: UUID? = nil,
        enviadaEm: Date? = nil,
        decididaEm: Date? = nil
    ) {
        self.id = id
        self.tipo = tipo
        self.estado = estado
        self.motivoRecusa = motivoRecusa
        self.podePedirNovaAnalise = podePedirNovaAnalise
        self.url = url
        self.estabelecimentoID = estabelecimentoID
        self.enviadaEm = enviadaEm
        self.decididaEm = decididaEm
    }
}

/// O pedido de URL de upload: a mídia nasce em `enviando` e o app envia o JPEG para `uploadURL`.
public struct UploadDeMidia: Equatable, Sendable {
    public let midiaID: UUID
    public let uploadURL: URL
    /// Presente no contrato, mas o app não a usa: a miniatura deriva do servidor (CD-M04b).
    public let uploadURLMiniatura: URL?
    public let expiraEm: Date

    public init(midiaID: UUID, uploadURL: URL, uploadURLMiniatura: URL? = nil, expiraEm: Date) {
        self.midiaID = midiaID
        self.uploadURL = uploadURL
        self.uploadURLMiniatura = uploadURLMiniatura
        self.expiraEm = expiraEm
    }
}

/// Pedido de `solicitar_upload_midia`.
public struct PedidoDeUploadDeMidia: Equatable, Sendable {
    public let tipo: TipoMidia
    public let mime: String
    public let bytes: Int
    public let estabelecimentoID: UUID?

    public init(tipo: TipoMidia = .fotoPerfil, mime: String = "image/jpeg", bytes: Int, estabelecimentoID: UUID? = nil) {
        self.tipo = tipo
        self.mime = mime
        self.bytes = bytes
        self.estabelecimentoID = estabelecimentoID
    }
}

/// Interruptores do servidor (`ConfiguracaoDoApp.recursos`). Ausente vale desligado: no Prod nascem desligados.
public struct RecursosDoApp: Codable, Equatable, Sendable {
    public let fotoDePerfil: Bool
    public let chamadaDireta: Bool
    public let perfilRico: Bool
    /// Check-in por código (contrato 0.2.68). Desligado, o app não manda `sinais` nem oferece o código.
    public let checkinPorCodigo: Bool
    /// Busca de profissionais e "Aceito chamadas diretas" (contrato 0.2.88). Só vale `true` com
    /// `chamadaDireta` também `true`. Desligado, o app esconde "Encontrar profissional" e a preferência.
    public let buscaProfissionais: Bool
    /// Campo de CPF no cadastro profissional (contrato 0.2.124). Ausente vale desligado.
    public let documentoProfissionalObrigatorio: Bool
    /// O texto "Para comparar" ao publicar a vaga (contrato 0.2.142). Desligado, o app nem pede a tabela.
    public let valorSugerido: Bool
    /// Imagem íntima e violência contra a mulher na denúncia (contrato 0.2.139). Ausente vale desligado.
    public let denunciaUrgente: Bool
    /// A frase da regra na tela de bloquear, e o aceite junto do bloqueio. Ausente vale desligado.
    public let aceiteDoBloqueio: Bool
    /// Os convites pendentes da casa e o "Cancelar convite". Ausente vale desligado.
    public let cancelarConvite: Bool

    public init(fotoDePerfil: Bool = false, chamadaDireta: Bool = false, perfilRico: Bool = false, checkinPorCodigo: Bool = false,
                buscaProfissionais: Bool = false, documentoProfissionalObrigatorio: Bool = false, valorSugerido: Bool = false,
                denunciaUrgente: Bool = false, aceiteDoBloqueio: Bool = false, cancelarConvite: Bool = false) {
        self.fotoDePerfil = fotoDePerfil
        self.chamadaDireta = chamadaDireta
        self.perfilRico = perfilRico
        self.checkinPorCodigo = checkinPorCodigo
        self.buscaProfissionais = buscaProfissionais && chamadaDireta
        self.documentoProfissionalObrigatorio = documentoProfissionalObrigatorio
        self.valorSugerido = valorSugerido
        self.denunciaUrgente = denunciaUrgente
        self.aceiteDoBloqueio = aceiteDoBloqueio
        self.cancelarConvite = cancelarConvite
    }

    /// Chave ausente vale `false` (contrato 0.2.54): um valor guardado antes de uma chave nova ainda se lê.
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        fotoDePerfil = try c.decodeIfPresent(Bool.self, forKey: .fotoDePerfil) ?? false
        chamadaDireta = try c.decodeIfPresent(Bool.self, forKey: .chamadaDireta) ?? false
        perfilRico = try c.decodeIfPresent(Bool.self, forKey: .perfilRico) ?? false
        checkinPorCodigo = try c.decodeIfPresent(Bool.self, forKey: .checkinPorCodigo) ?? false
        buscaProfissionais = (try c.decodeIfPresent(Bool.self, forKey: .buscaProfissionais) ?? false) && chamadaDireta
        documentoProfissionalObrigatorio = try c.decodeIfPresent(Bool.self, forKey: .documentoProfissionalObrigatorio) ?? false
        valorSugerido = try c.decodeIfPresent(Bool.self, forKey: .valorSugerido) ?? false
        denunciaUrgente = try c.decodeIfPresent(Bool.self, forKey: .denunciaUrgente) ?? false
        aceiteDoBloqueio = try c.decodeIfPresent(Bool.self, forKey: .aceiteDoBloqueio) ?? false
        cancelarConvite = try c.decodeIfPresent(Bool.self, forKey: .cancelarConvite) ?? false
    }

    public static let desligados = RecursosDoApp()
}

// MARK: - Chamada Direta e Preferências (I5b, I5c, I5d · Contrato 0.2.56/0.2.62)

public enum RespostaChamada: String, Codable, Sendable {
    case aceitar
    case recusar
}

public enum FaixaDistancia: String, Codable, Sendable {
    case ate5km = "ate_5_km"
    case de5a15km = "de_5_a_15_km"
    case maisDe15km = "mais_de_15_km"

    public var rotulo: String {
        switch self {
        case .ate5km: return "Até 5 km"
        case .de5a15km: return "De 5 a 15 km"
        case .maisDe15km: return "Mais de 15 km"
        }
    }
}

public struct ResultadoChamada: Codable, Equatable, Sendable {
    public let chamada: Chamada
    public let turnoID: UUID?
    public let local: String?
    public let ponto: Coordenada?
    public let responsavelLocal: String?

    public init(chamada: Chamada, turnoID: UUID? = nil, local: String? = nil, ponto: Coordenada? = nil, responsavelLocal: String? = nil) {
        self.chamada = chamada
        self.turnoID = turnoID
        self.local = local
        self.ponto = ponto
        self.responsavelLocal = responsavelLocal
    }
}

public struct ChamadaResumo: Codable, Equatable, Sendable, Identifiable {
    public let id: UUID
    public let vagaID: UUID
    public let profissionalID: UUID
    public let estabelecimentoID: UUID
    public let estado: EstadoChamada
    public let recado: String?
    public let motivoRecusa: MotivoRecusaChamada?
    public let expiraEm: Date
    public let respondidaEm: Date?
    public let criadaEm: Date
    public let funcao: Funcao
    public let inicioEm: Date
    public let fimEm: Date
    public let valorCentavos: Int
    public let outraParte: PerfilPublico

    public init(id: UUID, vagaID: UUID, profissionalID: UUID, estabelecimentoID: UUID,
                estado: EstadoChamada, recado: String? = nil, motivoRecusa: MotivoRecusaChamada? = nil,
                expiraEm: Date, respondidaEm: Date? = nil, criadaEm: Date,
                funcao: Funcao, inicioEm: Date, fimEm: Date, valorCentavos: Int,
                outraParte: PerfilPublico) {
        self.id = id
        self.vagaID = vagaID
        self.profissionalID = profissionalID
        self.estabelecimentoID = estabelecimentoID
        self.estado = estado
        self.recado = recado
        self.motivoRecusa = motivoRecusa
        self.expiraEm = expiraEm
        self.respondidaEm = respondidaEm
        self.criadaEm = criadaEm
        self.funcao = funcao
        self.inicioEm = inicioEm
        self.fimEm = fimEm
        self.valorCentavos = valorCentavos
        self.outraParte = outraParte
    }
}

/// Uma página de `minhas_chamadas`; `proximoCursor` é `nil` na última. 0.2.95: a busca segue o cursor até achar a
/// chamada aberta da vaga do `409 trabalho_ja_aberto`.
public struct PaginaChamadas: Equatable, Sendable {
    public let itens: [ChamadaResumo]
    public let proximoCursor: String?

    public init(itens: [ChamadaResumo], proximoCursor: String? = nil) {
        self.itens = itens
        self.proximoCursor = proximoCursor
    }
}

public struct ChamadaDetalhe: Codable, Equatable, Sendable, Identifiable {
    public let id: UUID
    public let vagaID: UUID
    public let profissionalID: UUID
    public let estabelecimentoID: UUID
    public let estado: EstadoChamada
    public let recado: String?
    public let motivoRecusa: MotivoRecusaChamada?
    public let expiraEm: Date
    public let respondidaEm: Date?
    public let criadaEm: Date
    public let funcao: Funcao
    public let inicioEm: Date
    public let fimEm: Date
    public let valorCentavos: Int
    public let outraParte: PerfilPublico
    public let tipoEstabelecimento: TipoEstabelecimento?
    public let contaNova: Bool
    public let regiaoAdministrativa: String
    public let distanciaFaixa: FaixaDistancia?
    public let incluiRefeicao: Bool
    public let incluiTransporte: Bool
    public let exigeMaterialProprio: Bool
    public let local: String?
    public let ponto: Coordenada?
    public let responsavelLocal: String?
    public let turnoID: UUID?

    public init(id: UUID, vagaID: UUID, profissionalID: UUID, estabelecimentoID: UUID,
                estado: EstadoChamada, recado: String? = nil, motivoRecusa: MotivoRecusaChamada? = nil,
                expiraEm: Date, respondidaEm: Date? = nil, criadaEm: Date,
                funcao: Funcao, inicioEm: Date, fimEm: Date, valorCentavos: Int,
                outraParte: PerfilPublico, tipoEstabelecimento: TipoEstabelecimento? = nil,
                contaNova: Bool = false, regiaoAdministrativa: String,
                distanciaFaixa: FaixaDistancia? = nil, incluiRefeicao: Bool = false,
                incluiTransporte: Bool = false, exigeMaterialProprio: Bool = false,
                local: String? = nil, ponto: Coordenada? = nil,
                responsavelLocal: String? = nil, turnoID: UUID? = nil) {
        self.id = id
        self.vagaID = vagaID
        self.profissionalID = profissionalID
        self.estabelecimentoID = estabelecimentoID
        self.estado = estado
        self.recado = recado
        self.motivoRecusa = motivoRecusa
        self.expiraEm = expiraEm
        self.respondidaEm = respondidaEm
        self.criadaEm = criadaEm
        self.funcao = funcao
        self.inicioEm = inicioEm
        self.fimEm = fimEm
        self.valorCentavos = valorCentavos
        self.outraParte = outraParte
        self.tipoEstabelecimento = tipoEstabelecimento
        self.contaNova = contaNova
        self.regiaoAdministrativa = regiaoAdministrativa
        self.distanciaFaixa = distanciaFaixa
        self.incluiRefeicao = incluiRefeicao
        self.incluiTransporte = incluiTransporte
        self.exigeMaterialProprio = exigeMaterialProprio
        self.local = local
        self.ponto = ponto
        self.responsavelLocal = responsavelLocal
        self.turnoID = turnoID
    }
}

public enum QuemPodeChamar: String, Codable, CaseIterable, Sendable {
    case todos
    case soCnpj = "so_cnpj"
}

public struct PreferenciaChamadas: Codable, Hashable, Sendable {
    public let aceitaDeQuemJaTrabalhou: Bool
    public let pausadoAte: Date?
    public let antecedenciaMinimaH: Int
    public let aceitaDe: QuemPodeChamar
    /// "Aceito chamadas diretas" (0.2.88): põe o profissional na busca. Ausente vale `false`.
    public let aceitaChamadas: Bool
    /// O que ainda impede de aparecer na busca (0.2.88). Vazia quando aparece ou com
    /// `aceitaChamadas` desligado (o servidor só manda a lista com ele ligado).
    public let pendenciasParaBusca: [PendenciaParaBusca]

    public init(aceitaDeQuemJaTrabalhou: Bool = true,
                pausadoAte: Date? = nil,
                antecedenciaMinimaH: Int = 6,
                aceitaDe: QuemPodeChamar = .todos,
                aceitaChamadas: Bool = false,
                pendenciasParaBusca: [PendenciaParaBusca] = []) {
        self.aceitaDeQuemJaTrabalhou = aceitaDeQuemJaTrabalhou
        self.pausadoAte = pausadoAte
        self.antecedenciaMinimaH = antecedenciaMinimaH
        self.aceitaDe = aceitaDe
        self.aceitaChamadas = aceitaChamadas
        self.pendenciasParaBusca = pendenciasParaBusca
    }

    /// Ligou "Aceito chamadas diretas" e nada falta: aparece na busca.
    public var apareceNaBusca: Bool { aceitaChamadas && pendenciasParaBusca.isEmpty }

    /// Campos da 0.2.88 ausentes valem desligado: um valor guardado antes deles ainda se lê.
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        aceitaDeQuemJaTrabalhou = try c.decode(Bool.self, forKey: .aceitaDeQuemJaTrabalhou)
        pausadoAte = try c.decodeIfPresent(Date.self, forKey: .pausadoAte)
        antecedenciaMinimaH = try c.decode(Int.self, forKey: .antecedenciaMinimaH)
        aceitaDe = try c.decode(QuemPodeChamar.self, forKey: .aceitaDe)
        aceitaChamadas = try c.decodeIfPresent(Bool.self, forKey: .aceitaChamadas) ?? false
        pendenciasParaBusca = try c.decodeIfPresent([PendenciaParaBusca].self, forKey: .pendenciasParaBusca) ?? []
    }
}

public struct AlteracaoPreferenciaChamadas: Codable, Equatable, Sendable {
    public let aceitaDeQuemJaTrabalhou: Bool?
    public let pausadoAte: Date?
    public let removerPausa: Bool
    public let antecedenciaMinimaH: Int?
    public let aceitaDe: QuemPodeChamar?
    /// 0.2.88. Ligar exige `versaoTextoBusca`, a versão do texto que o profissional viu.
    public let aceitaChamadas: Bool?
    /// 0.2.88. Obrigatória com `aceitaChamadas == true` (1 a 20 caracteres); ignorada nos outros casos.
    public let versaoTextoBusca: String?

    public init(aceitaDeQuemJaTrabalhou: Bool? = nil,
                pausadoAte: Date? = nil,
                removerPausa: Bool = false,
                antecedenciaMinimaH: Int? = nil,
                aceitaDe: QuemPodeChamar? = nil,
                aceitaChamadas: Bool? = nil,
                versaoTextoBusca: String? = nil) {
        self.aceitaDeQuemJaTrabalhou = aceitaDeQuemJaTrabalhou
        self.pausadoAte = pausadoAte
        self.removerPausa = removerPausa
        self.antecedenciaMinimaH = antecedenciaMinimaH
        self.aceitaDe = aceitaDe
        self.aceitaChamadas = aceitaChamadas
        self.versaoTextoBusca = versaoTextoBusca
    }
}

// MARK: - Busca de profissionais (contrato 0.2.88, CD-B01 a CD-B11)

/// O que ainda impede o profissional de aparecer na busca (`PreferenciaChamadas.pendencias_para_busca`).
public enum PendenciaParaBusca: String, Codable, CaseIterable, Hashable, Sendable {
    /// Nenhum serviço com unidade de preço.
    case semServicoComPreco = "sem_servico_com_preco"
    /// Nenhuma região marcada nem "atende todo o DF".
    case semRegiao = "sem_regiao"
    /// `pausadoAte` em vigor.
    case pausado
    /// Nenhum aparelho na versão mínima de `chamada_direta`.
    case semAparelhoAtualizado = "sem_aparelho_atualizado"
}

/// Os filtros da busca: serviço obrigatório, região e horário opcionais. Não existe filtro nem
/// ordem por atributo pessoal (RN39). Com o cursor, o servidor exige os mesmos filtros.
public struct FiltroBuscaProfissionais: Hashable, Sendable {
    /// Tamanho máximo da página no contrato.
    public static let limiteDaPagina = 20
    /// Teto de resultados por busca (CD-B08).
    public static let maximoDeResultados = 200

    /// A casa que busca: dá o local da distância e a região padrão.
    public let estabelecimentoID: UUID
    /// O serviço buscado (função do catálogo).
    public let funcaoID: UUID
    /// `nil` vale a região do estabelecimento.
    public let regiaoID: Int?
    /// Início e fim do trabalho, sempre juntos; `nil` busca sem horário.
    public let horario: Periodo?

    public init(estabelecimentoID: UUID, funcaoID: UUID, regiaoID: Int? = nil, horario: Periodo? = nil) {
        self.estabelecimentoID = estabelecimentoID
        self.funcaoID = funcaoID
        self.regiaoID = regiaoID
        self.horario = horario
    }
}

/// Um resultado da busca (`CartaoProfissional`): só o que ajuda a decidir quem chamar. Sem foto,
/// sem contato. O perfil completo sai por `perfilPublico(id:)`.
public struct CartaoProfissional: Hashable, Identifiable, Sendable {
    /// O mesmo id de `PerfilPublico` e de `PedidoChamada.profissionalID`.
    public let id: UUID
    /// Primeiro nome e inicial do sobrenome.
    public let nome: String
    /// O serviço da função buscada, com a unidade e o preço.
    public let servico: ServicoNoPerfil
    public let regioes: [RegiaoAdministrativa]
    public let atendeTodoDF: Bool
    public let distanciaFaixa: FaixaDistancia
    /// Mostra-se com denominador; não ordena a lista (RN06).
    public let reputacao: Reputacao
    /// O selo "disponível nesse horário". `nil` quando a busca não tem horário.
    public let disponivelNoHorario: Bool?
    /// 0.2.90 (CD-B07). Link de leitura de 1 h da foto aprovada, como em `PerfilPublico.fotoURL`. Ausente com a chave
    /// `foto_de_perfil` desligada, sem foto aprovada, ou com o titular suspenso ou com a conta encerrada. Nunca filtra
    /// nem ordena a lista (RN39). Se a foto não carregar (404 ou qualquer erro), a tela mostra a inicial.
    public let fotoURL: URL?
    /// 0.2.90. Identificador opaco da foto (o que `denunciar.midia_id` recebe), com as mesmas condições.
    public let fotoID: UUID?

    public init(id: UUID, nome: String, servico: ServicoNoPerfil, regioes: [RegiaoAdministrativa] = [],
                atendeTodoDF: Bool = false, distanciaFaixa: FaixaDistancia, reputacao: Reputacao,
                disponivelNoHorario: Bool? = nil, fotoURL: URL? = nil, fotoID: UUID? = nil) {
        self.id = id
        self.nome = nome
        self.servico = servico
        self.regioes = regioes
        self.atendeTodoDF = atendeTodoDF
        self.distanciaFaixa = distanciaFaixa
        self.reputacao = reputacao
        self.disponivelNoHorario = disponivelNoHorario
        self.fotoURL = fotoURL
        self.fotoID = fotoID
    }
}

/// Uma página da busca: até 20 itens, por cursor opaco (nunca offset).
public struct PaginaBuscaProfissionais: Hashable, Sendable {
    public let itens: [CartaoProfissional]
    /// `nil` na última página ou ao chegar a 200 resultados.
    public let proximoCursor: String?

    public init(itens: [CartaoProfissional], proximoCursor: String? = nil) {
        self.itens = itens
        self.proximoCursor = proximoCursor
    }

    public var temMais: Bool { proximoCursor != nil }
}
