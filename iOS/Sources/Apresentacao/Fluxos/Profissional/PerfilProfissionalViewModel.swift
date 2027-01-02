import Foundation
import FrilaDominio
import MapKit
import Observation

@MainActor @Observable
public final class PerfilProfissionalViewModel {
    public enum Modo: Equatable, Sendable {
        case criacao
        case edicao
    }

    public private(set) var modo: Modo
    public private(set) var funcoesDisponiveis: [Funcao] = []
    public var funcoesSelecionadas: Set<UUID> = []
    public var enderecoTexto: String = "" {
        didSet { if enderecoTexto != oldValue { avisoDaBusca = nil } }
    }
    /// Por que a última busca não trouxe endereço. Some quando o texto muda.
    public private(set) var avisoDaBusca: AvisoDaBusca?
    @ObservationIgnored public var monitor: (any MonitorDeConexao)?
    @ObservationIgnored private var buscaMaisNova = 0
    public private(set) var pontoBase: Coordenada?
    public private(set) var descricaoPontoBase: String?
    /// Unidade federativa e país que o geocodificador deu ao endereço escolhido na busca. Sem eles
    /// (ponto vindo do perfil salvo ou definido por coordenada), a conferência usa só a coordenada.
    private var areaDoPontoBase: String?
    private var paisDoPontoBase: String?
    public private(set) var sugestoes: [MKMapItem] = []
    public private(set) var carregandoBusca: Bool = false
    public private(set) var disponibilidades: [JanelaDeDisponibilidade] = []
    public var diaNovo: Int = 5 {
        didSet { temJanelaPendente = true }
    }
    public var inicioNovo: Date = Calendar.current.date(bySettingHour: 18, minute: 0, second: 0, of: .now) ?? .now {
        didSet { temJanelaPendente = true }
    }
    public var fimNovo: Date = Calendar.current.date(bySettingHour: 2, minute: 0, second: 0, of: .now) ?? .now {
        didSet { temJanelaPendente = true }
    }
    public private(set) var temJanelaPendente = false
    public private(set) var carregando: Bool = false
    public private(set) var salvando: Bool = false
    public var mensagemDeErro: String?
    public private(set) var perfilSalvo: PerfilProfissional?
    public private(set) var sucesso: Bool = false
    public private(set) var suportaPerfilRico: Bool = false
    /// O perfil como o servidor o tinha na última leitura ou gravação que deu certo. Na edição, sem ele não há
    /// formulário (salvar gravaria o vazio por cima), e só o que difere dele vai.
    private var perfilNoServidor: PerfilProfissional?
    /// Conta os envios: uma leitura que cruzou com um deles pode ser de antes dele, e não mexe nos campos.
    @ObservationIgnored private var envios = 0
    /// O formulário e o "Salvar": na criação, sempre; na edição, só depois de ler o perfil.
    public var podeEditar: Bool { modo == .criacao || perfilNoServidor != nil }
    /// Só a primeira leitura tira o formulário: numa releitura, trocá-lo por "carregando" fecharia o horário em edição.
    public var primeiraLeituraEmCurso: Bool { carregando && (funcoesDisponiveis.isEmpty || !podeEditar) }

    private let api: any ApiCliente
    public var apiCliente: any ApiCliente { api }
    private let buscarPontoBase: (@MainActor (String) async throws -> [MKMapItem])?
    private let prazoDoMapa: Duration

    public init(
        api: any ApiCliente,
        modo: Modo = .criacao,
        buscarPontoBase: (@MainActor (String) async throws -> [MKMapItem])? = nil,
        prazoDoMapa: Duration = PrazoDaAbertura.padrao
    ) {
        self.api = api
        self.modo = modo
        self.buscarPontoBase = buscarPontoBase
        self.prazoDoMapa = prazoDoMapa
    }

    public func carregar() async {
        guard !carregando else { return }
        carregando = true
        defer { carregando = false }
        mensagemDeErro = nil
        let (salvandoAoPedir, enviosAoPedir) = (salvando, envios)
        var cruzouComEnvio: Bool { salvandoAoPedir || envios != enviosAoPedir }

        let api = api
        do {
            if let config = try? await PrazoDaAbertura.esperar(.seconds(15), { try await api.configuracaoDoApp() }) {
                suportaPerfilRico = config.recursos.perfilRico
            }
            funcoesDisponiveis = try await PrazoDaAbertura.esperar(.seconds(15)) { try await api.funcoes() }
            if modo == .edicao {
                do {
                    let perfil = try await PrazoDaAbertura.esperar(.seconds(15)) { try await api.meuPerfilProfissional() }
                    if !cruzouComEnvio { aplicarPerfil(perfil) }
                } catch let erro as ErroDaApi where erro.codigo == .naoEncontrado {
                    // Ainda não há perfil: não há o que apagar, e a tela cria. Só o 404 do perfil diz isso.
                    if !cruzouComEnvio { (perfilNoServidor, modo) = (nil, .criacao) }
                }
            }
        } catch let erro as ErroDaApi {
            mensagemDeErro = MensagemDoErroAPI.texto(erro)
        } catch {
            mensagemDeErro = TextosDoProfissional.Perfil.erroCarregar
        }
    }

    public func carregarMeuPerfil() async {
        modo = .edicao
        await carregar()
    }

    func editorDeServicos() -> ServicosDoProfissionalViewModel { ServicosDoProfissionalViewModel(api: api) }

    public func alternarFuncao(_ id: UUID) {
        if funcoesSelecionadas.contains(id) {
            funcoesSelecionadas.remove(id)
        } else {
            funcoesSelecionadas.insert(id)
        }
        mensagemDeErro = nil
    }

    /// O ponto base está fora do Distrito Federal (cobertura atual do Frila, decisão A6 da PO). Só avisa:
    /// salvar continua permitido.
    public var pontoBaseForaDoDF: Bool {
        guard let pontoBase else { return false }
        return CoberturaDoDF.estaForaDoDF(pontoBase, area: areaDoPontoBase, codigoDoPais: paisDoPontoBase)
    }

    public func definirPontoBase(_ coordenada: Coordenada, nome: String? = nil) {
        pontoBase = coordenada
        areaDoPontoBase = nil
        paisDoPontoBase = nil
        if let nome {
            enderecoTexto = nome
            descricaoPontoBase = nome
        } else {
            descricaoPontoBase = TextosDoProfissional.Perfil.pontoBaseSalvo
        }
        sugestoes = []
        mensagemDeErro = nil
    }

    public func buscarEndereco() async {
        let perguntado = enderecoTexto
        let texto = perguntado.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !texto.isEmpty else {
            sugestoes = []
            return
        }
        buscaMaisNova += 1
        let esta = buscaMaisNova
        carregandoBusca = true
        defer { if esta == buscaMaisNova { carregandoBusca = false } }
        avisoDaBusca = nil
        let request = MKLocalSearch.Request()
        request.naturalLanguageQuery = texto
        let resposta = await BuscaDeEndereco.perguntar(monitor: monitor, prazo: prazoDoMapa) { [buscarPontoBase] in
            if let buscarPontoBase { return try await buscarPontoBase(texto) }
            return try await ConsultaAoServicoDeMapas.buscar(request)
        }
        // Só a busca mais nova grava, e só se o que foi perguntado ainda é o que está no campo.
        guard esta == buscaMaisNova, perguntado == enderecoTexto else { return }
        sugestoes = resposta.itens
        avisoDaBusca = resposta.aviso
    }

    public func selecionarSugestao(_ item: MKMapItem) {
        let coord = item.placemark.coordinate
        do {
            pontoBase = try Coordenada(latitude: coord.latitude, longitude: coord.longitude)
            areaDoPontoBase = item.placemark.administrativeArea
            paisDoPontoBase = item.placemark.isoCountryCode
            let titulo = item.name.map { "\($0), \(item.placemark.title ?? "")" } ?? (item.placemark.title ?? enderecoTexto)
            enderecoTexto = titulo
            descricaoPontoBase = titulo
            sugestoes = []
            mensagemDeErro = nil
        } catch {
            mensagemDeErro = TextosDoProfissional.Perfil.erroCoordenadasInvalidas
        }
    }

    public func adicionarJanela(diaDaSemana: Int, inicio: HoraDoDia, fim: HoraDoDia) {
        guard (0...6).contains(diaDaSemana) else { return }
        guard inicio != fim else {
            mensagemDeErro = TextosDoProfissional.Perfil.erroJanelaDuracaoZero
            return
        }
        let nova = JanelaDeDisponibilidade(diaDaSemana: diaDaSemana, inicio: inicio, fim: fim)
        if !disponibilidades.contains(nova) {
            disponibilidades.append(nova)
            disponibilidades.sort {
                if $0.diaDaSemana != $1.diaDaSemana {
                    return $0.diaDaSemana < $1.diaDaSemana
                }
                return $0.inicio < $1.inicio
            }
        }
        mensagemDeErro = nil
    }

    /// O "Concluir" do editor sobre um horário que já existia.
    public func concluirHorario(_ antiga: JanelaDeDisponibilidade, como nova: JanelaDeDisponibilidade) {
        // Trocado ou tirado por fora com o editor aberto: o que a pessoa concluiu entra como horário novo, à vista.
        if !substituirJanela(antiga, por: nova), nova != antiga {
            adicionarJanela(diaDaSemana: nova.diaDaSemana, inicio: nova.inicio, fim: nova.fim)
        }
    }

    /// Troca uma janela por outra, sem remover a antiga antes de saber que a nova é válida: se a nova
    /// for inválida (início igual ao fim) ou a antiga não existir, nada muda. Se a nova já existir, a antiga
    /// some e as duas viram uma só.
    @discardableResult
    public func substituirJanela(_ antiga: JanelaDeDisponibilidade, por nova: JanelaDeDisponibilidade) -> Bool {
        guard nova.inicio != nova.fim, disponibilidades.contains(antiga) else { return false }
        guard nova != antiga else { return true }
        disponibilidades.removeAll { $0 == antiga }
        if !disponibilidades.contains(nova) {
            disponibilidades.append(nova)
        }
        disponibilidades.sort {
            if $0.diaDaSemana != $1.diaDaSemana {
                return $0.diaDaSemana < $1.diaDaSemana
            }
            return $0.inicio < $1.inicio
        }
        mensagemDeErro = nil
        return true
    }

    @discardableResult
    public func adicionarJanelaDoFormulario() -> Bool {
        let calendario = Calendar.current
        do {
            let inicio = try HoraDoDia(hora: calendario.component(.hour, from: inicioNovo), minuto: calendario.component(.minute, from: inicioNovo))
            let fim = try HoraDoDia(hora: calendario.component(.hour, from: fimNovo), minuto: calendario.component(.minute, from: fimNovo))
            guard (0...6).contains(diaNovo), inicio != fim else {
                mensagemDeErro = TextosDoProfissional.Perfil.erroJanelaDuracaoZero
                return false
            }
            adicionarJanela(diaDaSemana: diaNovo, inicio: inicio, fim: fim)
            temJanelaPendente = false
            return true
        } catch {
            mensagemDeErro = TextosDoProfissional.Perfil.erroHorarioInvalido
            return false
        }
    }

    public func removerJanela(em indices: IndexSet) {
        disponibilidades.remove(atOffsets: indices)
    }

    public func removerJanela(_ janela: JanelaDeDisponibilidade) {
        disponibilidades.removeAll { $0 == janela }
    }

    public func formatarJanela(_ janela: JanelaDeDisponibilidade) -> (dia: String, horario: String) {
        let dia = Self.nomeDoDia(janela.diaDaSemana)
        let inicio = janela.inicio.contrato
        let fim = janela.fim.contrato
        let base = String(localized: "\(inicio) às \(fim)", bundle: bundleApresentacao)
        let horario: String
        if janela.atravessaMeiaNoite {
            let sufixo = String(localized: "(dia seguinte)", bundle: bundleApresentacao)
            horario = "\(base) \(sufixo)"
        } else {
            horario = base
        }
        return (dia, horario)
    }

    public func descricaoJanela(_ janela: JanelaDeDisponibilidade) -> String {
        let (dia, horario) = formatarJanela(janela)
        return "\(dia): \(horario)"
    }

    public static func nomeDoDia(_ diaDaSemana: Int) -> String {
        switch diaDaSemana {
        case 0: return TextosDoProfissional.Perfil.domingo
        case 1: return TextosDoProfissional.Perfil.segunda
        case 2: return TextosDoProfissional.Perfil.terca
        case 3: return TextosDoProfissional.Perfil.quarta
        case 4: return TextosDoProfissional.Perfil.quinta
        case 5: return TextosDoProfissional.Perfil.sexta
        case 6: return TextosDoProfissional.Perfil.sabado
        default: return ""
        }
    }

    public func salvar() async -> Bool {
        guard !salvando, podeEditar else { return false }

        // Conta só as funções do catálogo ativo, como o contador da tela: um ID salvo que ficou
        // inativo continua no conjunto, mas não vale como "ao menos uma função". Sem catálogo
        // carregado, não há como distinguir, e vale o conjunto inteiro.
        let catalogoAtivo = Set(funcoesDisponiveis.map(\.id))
        let temFuncaoValida = catalogoAtivo.isEmpty
            ? !funcoesSelecionadas.isEmpty
            : !funcoesSelecionadas.isDisjoint(with: catalogoAtivo)
        guard temFuncaoValida else {
            mensagemDeErro = TextosDoProfissional.Perfil.erroSemFuncao
            return false
        }
        // O servidor recusa função inativa com 422 (privado.gravar_funcoes conta só as ativas), então o
        // envio leva só as do catálogo ativo. O conjunto local fica como está.
        let funcoesParaEnviar = catalogoAtivo.isEmpty
            ? Array(funcoesSelecionadas)
            : Array(funcoesSelecionadas.intersection(catalogoAtivo))

        guard let pontoBase = pontoBase else {
            mensagemDeErro = TextosDoProfissional.Perfil.erroSemPontoBase
            return false
        }

        if temJanelaPendente, !adicionarJanelaDoFormulario() { return false }

        salvando = true
        envios += 1
        defer { salvando = false }
        mensagemDeErro = nil
        let enviado = Enviado(funcoes: funcoesSelecionadas, ponto: self.pontoBase, grade: disponibilidades, endereco: enderecoTexto)
        let sessao = api.sessaoDaAcao().sessao

        do {
            switch modo {
            case .criacao:
                let dados = DadosPerfilProfissional(
                    funcoes: funcoesParaEnviar,
                    pontoBase: pontoBase,
                    disponibilidades: disponibilidades
                )
                let perfil: PerfilProfissional
                do {
                    perfil = try await SessaoDaAcao.$esperada.withValue(sessao) { try await api.criarPerfilProfissional(dados) }
                } catch let erro as ErroDaApi where erro.codigo == .perfilJaExiste {
                    // O envio anterior gravou e só a resposta se perdeu. O contrato responde 409 em
                    // vez de sobrescrever, e o perfil que vale é o gravado.
                    perfil = try await SessaoDaAcao.$esperada.withValue(sessao) { try await api.meuPerfilProfissional() }
                }
                self.perfilSalvo = perfil
                adotar(perfil, depoisDe: enviado)
                self.modo = .edicao
                self.sucesso = true
                return true

            case .edicao:
                guard let lido = perfilNoServidor else { return false }
                // Só vai o que mudou desde a leitura: o resto pode ter sido mexido em outro aparelho.
                let alteracao = AlteracaoPerfilProfissional(
                    funcoes: Set(lido.funcoes.map(\.id)) == funcoesSelecionadas ? nil : funcoesParaEnviar,
                    pontoBase: lido.pontoBase == pontoBase ? nil : pontoBase,
                    disponibilidades: Set(lido.disponibilidades) == Set(disponibilidades) ? nil : disponibilidades
                )
                let mudou = alteracao != AlteracaoPerfilProfissional()
                let perfil = mudou
                    ? try await SessaoDaAcao.$esperada.withValue(sessao) { try await api.atualizarPerfilProfissional(alteracao) }
                    : lido
                self.perfilSalvo = perfil
                adotar(perfil, depoisDe: enviado)
                self.sucesso = true
                return true
            }
        } catch let erro as ErroDaApi {
            mensagemDeErro = MensagemDoErroAPI.texto(erro)
            return false
        } catch {
            mensagemDeErro = TextosDoProfissional.Perfil.erroSalvar
            return false
        }
    }

    /// O que a tela tinha quando a gravação saiu, para saber o que a pessoa mexeu enquanto ela corria.
    private struct Enviado {
        let funcoes: Set<UUID>
        let ponto: Coordenada?
        let grade: [JanelaDeDisponibilidade]
        let endereco: String
    }

    /// Depois de gravar, tela e base passam a ser o que o servidor devolveu, juntas: só com a base nova, o salvar seguinte
    /// mandaria os valores antigos da tela por cima do que outro aparelho mudou. O que a pessoa mexeu enquanto a gravação
    /// corria fica.
    private func adotar(_ perfil: PerfilProfissional, depoisDe enviado: Enviado) {
        perfilNoServidor = perfil
        if funcoesSelecionadas == enviado.funcoes { funcoesSelecionadas = Set(perfil.funcoes.map(\.id)) }
        if disponibilidades == enviado.grade { disponibilidades = perfil.disponibilidades }
        if pontoBase == enviado.ponto, perfil.pontoBase != pontoBase {
            pontoBase = perfil.pontoBase
            areaDoPontoBase = nil
            paisDoPontoBase = nil
            descricaoPontoBase = TextosDoProfissional.Perfil.pontoBaseSalvo
            if enderecoTexto == enviado.endereco { enderecoTexto = "" }
        }
    }

    /// Campo a campo, como em `adotar`: o que a pessoa mexeu desde a última leitura fica, e o resto acompanha o servidor.
    /// O endereço digitado não é tocado.
    private func aplicarPerfil(_ perfil: PerfilProfissional) {
        let lido = perfilNoServidor
        perfilNoServidor = perfil
        if funcoesSelecionadas == Set(lido?.funcoes.map(\.id) ?? []) { funcoesSelecionadas = Set(perfil.funcoes.map(\.id)) }
        if Set(disponibilidades) == Set(lido?.disponibilidades ?? []) { disponibilidades = perfil.disponibilidades }
        if pontoBase == lido?.pontoBase, perfil.pontoBase != pontoBase {
            // O nome do ponto que sai não fica no campo; o digitado e ainda não procurado é outro texto, e fica.
            if enderecoTexto == descricaoPontoBase { enderecoTexto = "" }
            pontoBase = perfil.pontoBase
            areaDoPontoBase = nil
            paisDoPontoBase = nil
            descricaoPontoBase = TextosDoProfissional.Perfil.pontoBaseSalvo
        }
    }
}
