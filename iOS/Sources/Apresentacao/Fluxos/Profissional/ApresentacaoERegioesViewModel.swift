import Foundation
import FrilaDominio
import Observation

@MainActor @Observable
public final class ApresentacaoERegioesViewModel {
    public static let limiteSobreMim = 600
    public static let limiteOndeTrabalhei = 400
    public static let limiteMaxCursos = 5
    public static let limiteCursoCaractere = 80

    private let api: any ApiCliente

    // Estados de fluxo
    public var carregando: Bool = false
    public var salvando: Bool = false
    public var sucesso: Bool = false
    public var erroGeral: String?

    // Erros específicos por campo
    public var erroSobreMim: String?
    public var erroOndeTrabalhei: String?
    public var erroCursos: String?
    public var erroRegioes: String?

    // Rascunho de apresentação
    public var sobreMim: String = "" {
        didSet {
            if erroSobreMim != nil { erroSobreMim = nil }
        }
    }

    public var ondeTrabalhei: String = "" {
        didSet {
            if erroOndeTrabalhei != nil { erroOndeTrabalhei = nil }
        }
    }

    public var experienciaFaixa: ExperienciaFaixa?

    public var cursos: [String] = [] {
        didSet {
            if erroCursos != nil { erroCursos = nil }
        }
    }

    public var novoCursoTexto: String = "" {
        didSet {
            if erroCursos != nil { erroCursos = nil }
        }
    }

    public var idiomasSelecionados: Set<Idioma> = []

    // Rascunho de regiões
    public var atendeTodoDF: Bool = false {
        didSet {
            if atendeTodoDF {
                regioesSelecionadas.removeAll()
            }
            if erroRegioes != nil { erroRegioes = nil }
        }
    }

    public var regioesSelecionadas: Set<Int> = [] {
        didSet {
            if erroRegioes != nil { erroRegioes = nil }
        }
    }

    public var regioesDisponiveis: [RegiaoAdministrativa] = []

    /// A leitura deu certo ao menos uma vez (ou o servidor disse que ainda não há perfil). Sem ela a tela mostraria o
    /// formulário vazio, e salvar apagaria o que o servidor tem.
    public private(set) var leituraFeita = false
    /// O que o servidor tinha na última leitura ou gravação que deu certo; só o que difere disto vai. Nulo sem perfil.
    private var apresentacaoNoServidor: ApresentacaoDoProfissional?
    private var regioesNoServidor: RegioesAtendidas?
    /// A versão das regiões que a pessoa viu e as regiões a que ela se refere: as duas só mudam juntas.
    @ObservationIgnored private var regioesVistas = RegioesAtendidas()
    @ObservationIgnored private var versaoDasRegioes: String?
    /// A leitura feita depois do conflito, guardada até a pessoa escolher.
    @ObservationIgnored private var salvoNoConflito: PerfilProfissionalDetalhado?
    /// Campos de um envio da apresentação que ficou sem resposta: até outra leitura, não se sabe o que o servidor tem.
    @ObservationIgnored private var camposIncertos: Set<CampoDaApresentacaoDoProfissional> = []
    /// Conta os envios: uma leitura que cruzou com um deles pode ser de antes dele, e não mexe nos campos.
    @ObservationIgnored private var envios = 0

    /// As regiões mudaram em outro aparelho e não foram gravadas.
    public private(set) var conflito: ConflitoDeRegioes?

    public init(api: any ApiCliente) {
        self.api = api
    }

    /// As regiões da tela passam a ser as salvas.
    public func usarOSalvo() {
        adotarOSalvo(naTela: true)
        conflito = nil
    }

    /// Fecha o aviso e guarda a versão nova; quem grava é o "Salvar".
    public func manterOQueEstaNaTela() {
        adotarOSalvo(naTela: false)
        conflito = nil
    }

    private func adotarOSalvo(naTela: Bool) {
        guard let salvo = salvoNoConflito else { return }
        salvoNoConflito = nil
        let regioes = Self.regioes(de: salvo)
        (regioesNoServidor, regioesVistas, versaoDasRegioes) = (regioes, regioes, salvo.versaoDasRegioes)
        guard naTela else { return }
        atendeTodoDF = salvo.atendeTodoDF
        regioesSelecionadas = Set(salvo.regioes.map(\.id))
        erroRegioes = nil
    }

    /// As regiões não foram gravadas: lê o que está salvo sem trocar o que a pessoa mexeu. Sem essa leitura, fica a frase.
    private func avisarConflito(_ mensagem: String) async {
        let api = api
        guard let perfil = try? await PrazoDaAbertura.esperar(.seconds(15), { try await api.meuPerfilDetalhado() }) else {
            erroGeral = mensagem
            return
        }
        salvoNoConflito = perfil
        let mexeu = !regioesSemMudanca(em: regioesNaTela, desde: regioesNoServidor ?? RegioesAtendidas())
        let nomes = perfil.atendeTodoDF ? TextosDoConflito.todoODF : perfil.regioes.map(\.nome).joined(separator: ", ")
        conflito = ConflitoDeRegioes(
            mensagem: mensagem, salvo: TextosDoConflito.salvoAgora(nomes.isEmpty ? TextosDoConflito.nenhumaRegiao : nomes),
            escolher: mexeu
        )
        // Quem não mexeu nas regiões não tem o que manter: a tela passa a mostrar o salvo, e fica só o aviso.
        if !mexeu { adotarOSalvo(naTela: true) }
        aplicarPerfil(perfil)
    }

    /// Sem uma recusa que explique, o envio pode ter valido.
    private static func respostaPerdida(_ erro: any Error) -> Bool {
        // O que não chegou a sair não deixa dúvida.
        if erro is SessaoDaAcaoRecusada || (erro as? ErroDaApi)?.nadaFoiEnviado == true { return false }
        return switch (erro as? ErroDaApi)?.codigo {
        case .campoInvalido?, .campoObrigatorio?, .semPermissao?, .perfilIncompativel?, .contaSuspensa?, .naoEncontrado?,
             .naoAutenticado?:
            false
        default:
            true
        }
    }

    public func carregar() async {
        guard !carregando else { return }
        carregando = true
        defer { carregando = false }
        limparErros()
        let (salvandoAoPedir, enviosAoPedir) = (salvando, envios)

        let api = api
        do {
            let (regioes, perfil) = try await PrazoDaAbertura.esperar(.seconds(15)) {
                async let regioes = api.regioesAdministrativas()
                async let perfil = api.meuPerfilDetalhado()
                return try await (regioes, perfil)
            }
            self.regioesDisponiveis = regioes
            if !salvandoAoPedir, envios == enviosAoPedir { aplicarPerfil(perfil) }
        } catch let erro as ErroDaApi where erro.codigo == .naoEncontrado {
            // Ainda não há perfil: não há o que apagar, e o formulário em branco vale. Sem o catálogo de regiões, não.
            do {
                regioesDisponiveis = try await PrazoDaAbertura.esperar(.seconds(15)) { try await api.regioesAdministrativas() }
                apresentacaoNoServidor = nil
                regioesNoServidor = nil
                leituraFeita = true
            } catch {
                registrarFalhaDaLeitura(error)
            }
        } catch {
            // A releitura que falha não apaga o que está na tela.
            registrarFalhaDaLeitura(error)
        }
    }

    /// Sem rede, a frase é a de conexão: a de salvar fala de um rascunho que aqui não existe.
    private func registrarFalhaDaLeitura(_ erro: any Error) {
        if let erro = erro as? ErroDaApi, erro.codigo == .semRede {
            erroGeral = MensagemDoErroAPI.texto(erro)
        } else {
            erroGeral = TextosApresentacaoERegioes.erroCarregar
        }
    }

    /// Campo a campo: o que a pessoa mexeu desde a última leitura fica, e o resto acompanha o servidor. Antes da primeira,
    /// a referência é o formulário em branco. "Todo o DF" e as regiões marcadas são uma escolha só.
    public func aplicarPerfil(_ perfil: PerfilProfissionalDetalhado) {
        let intactos = camposSemMudanca(em: apresentacaoNaTela, desde: apresentacaoNoServidor ?? ApresentacaoDoProfissional(cursos: [], idiomas: []))
        let regioesIntactas = regioesSemMudanca(em: regioesNaTela, desde: regioesNoServidor ?? RegioesAtendidas())
        camposIncertos = []
        if intactos.contains(.apresentacao) { sobreMim = perfil.apresentacao ?? "" }
        if intactos.contains(.ondeTrabalhei) { ondeTrabalhei = perfil.ondeTrabalhei ?? "" }
        if intactos.contains(.experienciaFaixa) { experienciaFaixa = perfil.experienciaFaixa }
        if intactos.contains(.cursos) { cursos = perfil.cursos }
        if intactos.contains(.idiomas) { idiomasSelecionados = Set(perfil.idiomas) }
        apresentacaoNoServidor = Self.apresentacao(de: perfil)
        // Com a escolha aberta, as regiões só mudam por ela.
        if conflito?.escolher != true {
            if regioesIntactas {
                atendeTodoDF = perfil.atendeTodoDF
                regioesSelecionadas = Set(perfil.regioes.map(\.id))
            }
            let lidas = Self.regioes(de: perfil)
            // A versão só avança quando a tela não esconde uma mudança feita nas regiões desde a que ela tinha.
            if regioesSemMudanca(em: regioesNaTela, desde: lidas) || regioesSemMudanca(em: regioesVistas, desde: lidas) {
                (regioesVistas, versaoDasRegioes) = (lidas, perfil.versaoDasRegioes)
            }
            regioesNoServidor = lidas
        }
        leituraFeita = true
    }

    /// O texto como ele vai no corpo: sem espaço nas pontas, e vazio é ausência. A base lida passa pela mesma regra, senão
    /// um espaço gravado por outro cliente contaria como mudança sem a pessoa tocar.
    private static func aparado(_ texto: String?) -> String? {
        let limpo = texto?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return limpo.isEmpty ? nil : limpo
    }

    private static func apresentacao(de perfil: PerfilProfissionalDetalhado) -> ApresentacaoDoProfissional {
        ApresentacaoDoProfissional(
            apresentacao: aparado(perfil.apresentacao),
            ondeTrabalhei: aparado(perfil.ondeTrabalhei),
            experienciaFaixa: perfil.experienciaFaixa,
            cursos: perfil.cursos,
            idiomas: perfil.idiomas
        )
    }

    private static func regioes(de perfil: PerfilProfissionalDetalhado) -> RegioesAtendidas {
        RegioesAtendidas(regioes: perfil.regioes.map(\.id), atendeTodoDF: perfil.atendeTodoDF)
    }

    /// Os campos como valem: aparados, e sem região marcada quando é todo o DF.
    private var apresentacaoNaTela: ApresentacaoDoProfissional {
        ApresentacaoDoProfissional(
            apresentacao: Self.aparado(sobreMim),
            ondeTrabalhei: Self.aparado(ondeTrabalhei),
            experienciaFaixa: experienciaFaixa,
            cursos: cursos,
            idiomas: Array(idiomasSelecionados)
        )
    }

    private var regioesNaTela: RegioesAtendidas {
        RegioesAtendidas(regioes: atendeTodoDF ? [] : Array(regioesSelecionadas), atendeTodoDF: atendeTodoDF)
    }

    /// O que a tela tinha quando a gravação saiu, para saber o que a pessoa mexeu enquanto ela corria.
    private struct NaTela {
        let sobreMim: String
        let ondeTrabalhei: String
        let experienciaFaixa: ExperienciaFaixa?
        let cursos: [String]
        let idiomas: Set<Idioma>
        let atendeTodoDF: Bool
        let regioes: Set<Int>
    }

    /// Depois de gravar, tela e base passam a ser o que o servidor devolveu, juntas. O que a pessoa mexeu enquanto a
    /// gravação corria fica.
    private func adotarApresentacao(_ perfil: PerfilProfissionalDetalhado, depoisDe enviado: NaTela) {
        let lido = Self.apresentacao(de: perfil)
        apresentacaoNoServidor = lido
        if sobreMim == enviado.sobreMim { sobreMim = lido.apresentacao ?? "" }
        if ondeTrabalhei == enviado.ondeTrabalhei { ondeTrabalhei = lido.ondeTrabalhei ?? "" }
        if experienciaFaixa == enviado.experienciaFaixa { experienciaFaixa = lido.experienciaFaixa }
        if cursos == enviado.cursos { cursos = perfil.cursos }
        if idiomasSelecionados == enviado.idiomas { idiomasSelecionados = Set(perfil.idiomas) }
    }

    private func adotarRegioes(_ perfil: PerfilProfissionalDetalhado, depoisDe enviado: NaTela) {
        regioesNoServidor = Self.regioes(de: perfil)
        guard atendeTodoDF == enviado.atendeTodoDF, regioesSelecionadas == enviado.regioes else { return }
        atendeTodoDF = perfil.atendeTodoDF
        regioesSelecionadas = Set(perfil.regioes.map(\.id))
    }

    public func adicionarCurso() {
        let limpo = novoCursoTexto.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !limpo.isEmpty else { return }

        guard cursos.count < Self.limiteMaxCursos else {
            erroCursos = TextosApresentacaoERegioes.limiteCursosAtingido
            return
        }

        guard limpo.tamanhoNoServidor <= Self.limiteCursoCaractere else {
            erroCursos = TextosApresentacaoERegioes.cursoMuitoLongo
            return
        }

        cursos.append(limpo)
        novoCursoTexto = ""
        erroCursos = nil
    }

    public func removerCurso(em indice: Int) {
        guard cursos.indices.contains(indice) else { return }
        cursos.remove(at: indice)
        erroCursos = nil
    }

    public func alternarIdioma(_ idioma: Idioma) {
        if idiomasSelecionados.contains(idioma) {
            idiomasSelecionados.remove(idioma)
        } else {
            idiomasSelecionados.insert(idioma)
        }
    }

    public func alternarRegiao(id: Int) {
        if atendeTodoDF {
            atendeTodoDF = false
        }
        if regioesSelecionadas.contains(id) {
            regioesSelecionadas.remove(id)
        } else {
            regioesSelecionadas.insert(id)
        }
    }

    public func limparErros() {
        erroGeral = nil
        erroSobreMim = nil
        erroOndeTrabalhei = nil
        erroCursos = nil
        erroRegioes = nil
    }

    @discardableResult
    public func salvar() async -> Bool {
        guard leituraFeita, !salvando, conflito?.escolher != true else { return false }
        limparErros()

        if sobreMim.tamanhoNoServidor > Self.limiteSobreMim {
            erroSobreMim = TextosApresentacaoERegioes.limiteSobreMimExcedido
            return false
        }

        if ondeTrabalhei.tamanhoNoServidor > Self.limiteOndeTrabalhei {
            erroOndeTrabalhei = TextosApresentacaoERegioes.limiteOndeTrabalheiExcedido
            return false
        }

        if cursos.count > Self.limiteMaxCursos {
            erroCursos = TextosApresentacaoERegioes.limiteCursosAtingido
            return false
        }

        for curso in cursos {
            if curso.tamanhoNoServidor > Self.limiteCursoCaractere {
                erroCursos = TextosApresentacaoERegioes.cursoMuitoLongo
                return false
            }
        }

        let cursoPendente = novoCursoTexto.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cursoPendente.isEmpty && cursos.count < Self.limiteMaxCursos && cursoPendente.tamanhoNoServidor <= Self.limiteCursoCaractere {
            cursos.append(cursoPendente)
            novoCursoTexto = ""
        }

        salvando = true
        envios += 1
        conflito = nil
        defer { salvando = false }

        let enviado = NaTela(
            sobreMim: sobreMim, ondeTrabalhei: ondeTrabalhei, experienciaFaixa: experienciaFaixa, cursos: cursos,
            idiomas: idiomasSelecionados, atendeTodoDF: atendeTodoDF, regioes: regioesSelecionadas
        )
        let payloadApresentacao = apresentacaoNaTela
        var payloadRegioes = regioesNaTela
        payloadRegioes.versaoVista = versaoDasRegioes
        var apresentacaoEnviada = false

        // Os dois pedidos saem na sessão de quem tocou em salvar.
        let sessao = api.sessaoDaAcao().sessao

        do {
            // Só vai o que mudou desde a leitura: o resto pode ter sido escrito em outro aparelho.
            var campos = payloadApresentacao
            campos.manter = (apresentacaoNoServidor.map { camposSemMudanca(em: payloadApresentacao, desde: $0) } ?? [])
                .subtracting(camposIncertos)
            let apresentacaoQueVai = campos
            let mandaRegioes = regioesNoServidor.map { !regioesSemMudanca(em: payloadRegioes, desde: $0) } ?? true
            if apresentacaoQueVai.manter.count < CampoDaApresentacaoDoProfissional.allCases.count {
                do {
                    let perfil = try await SessaoDaAcao.$esperada.withValue(sessao) {
                        try await api.atualizarApresentacaoProfissional(apresentacaoQueVai)
                    }
                    // As regiões desta resposta não entram: viriam sem a versão do que a pessoa viu.
                    adotarApresentacao(perfil, depoisDe: enviado)
                } catch {
                    if Self.respostaPerdida(error) {
                        camposIncertos.formUnion(Set(CampoDaApresentacaoDoProfissional.allCases).subtracting(apresentacaoQueVai.manter))
                    }
                    throw error
                }
                camposIncertos = []
                apresentacaoEnviada = true
            }
            if mandaRegioes {
                let perfil = try await SessaoDaAcao.$esperada.withValue(sessao) {
                    try await api.definirRegioesAtendidas(payloadRegioes)
                }
                adotarRegioes(perfil, depoisDe: enviado)
                (regioesVistas, versaoDasRegioes) = (Self.regioes(de: perfil), perfil.versaoDasRegioes)
                adotarApresentacao(perfil, depoisDe: enviado)
            }
            sucesso = true
            return true
        } catch let erro as ErroDaApi where erro.codigo == .perfilMudou {
            await avisarConflito(apresentacaoEnviada ? TextosDoConflito.regioesMudaramSemSalvar : TextosDoConflito.regioesMudaramNadaSalvo)
            return false
        } catch let erro as ErroDaApi {
            tratarErroDaApi(erro)
            return false
        } catch {
            erroGeral = TextosApresentacaoERegioes.erroSalvar
            return false
        }
    }

    private func camposSemMudanca(em novo: ApresentacaoDoProfissional, desde lido: ApresentacaoDoProfissional) -> Set<CampoDaApresentacaoDoProfissional> {
        var iguais: Set<CampoDaApresentacaoDoProfissional> = []
        if novo.apresentacao == lido.apresentacao { iguais.insert(.apresentacao) }
        if novo.ondeTrabalhei == lido.ondeTrabalhei { iguais.insert(.ondeTrabalhei) }
        if novo.experienciaFaixa == lido.experienciaFaixa { iguais.insert(.experienciaFaixa) }
        if novo.cursos == lido.cursos { iguais.insert(.cursos) }
        if Set(novo.idiomas ?? []) == Set(lido.idiomas ?? []) { iguais.insert(.idiomas) }
        return iguais
    }

    private func regioesSemMudanca(em novas: RegioesAtendidas, desde lidas: RegioesAtendidas) -> Bool {
        guard lidas.atendeTodoDF == novas.atendeTodoDF else { return false }
        return novas.atendeTodoDF || Set(novas.regioes) == Set(lidas.regioes)
    }

    private func tratarErroDaApi(_ erro: ErroDaApi) {
        switch erro.codigo {
        case .campoInvalido:
            let detalhe = erro.detalhes?.lowercased()
            if detalhe == "apresentacao" || detalhe == "sobre" || detalhe == "sobre_mim" {
                erroSobreMim = TextosDeRecusa.publicar
            } else if detalhe == "onde_trabalhei" {
                erroOndeTrabalhei = TextosDeRecusa.publicar
            } else if detalhe == "cursos" {
                erroCursos = TextosDeRecusa.publicar
            } else if detalhe == "regioes" {
                erroRegioes = TextosApresentacaoERegioes.erroRegioesInvalidas
            } else {
                erroSobreMim = TextosDeRecusa.publicar
            }
        case .semRede:
            erroGeral = TextosApresentacaoERegioes.erroSemRede
        default:
            erroGeral = TextosApresentacaoERegioes.erroSalvar
        }
    }
}
