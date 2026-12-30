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

    public init(api: any ApiCliente) {
        self.api = api
    }

    public func carregar() async {
        guard !carregando else { return }
        carregando = true
        defer { carregando = false }
        limparErros()

        let api = api
        do {
            let (regioes, perfil) = try await PrazoDaAbertura.esperar(.seconds(15)) {
                async let regioes = api.regioesAdministrativas()
                async let perfil = api.meuPerfilDetalhado()
                return try await (regioes, perfil)
            }
            self.regioesDisponiveis = regioes
            aplicarPerfil(perfil)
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

    public func aplicarPerfil(_ perfil: PerfilProfissionalDetalhado) {
        sobreMim = perfil.apresentacao ?? ""
        ondeTrabalhei = perfil.ondeTrabalhei ?? ""
        experienciaFaixa = perfil.experienciaFaixa
        cursos = perfil.cursos
        idiomasSelecionados = Set(perfil.idiomas)
        atendeTodoDF = perfil.atendeTodoDF
        regioesSelecionadas = Set(perfil.regioes.map(\.id))
        apresentacaoNoServidor = ApresentacaoDoProfissional(
            apresentacao: perfil.apresentacao,
            ondeTrabalhei: perfil.ondeTrabalhei,
            experienciaFaixa: perfil.experienciaFaixa,
            cursos: perfil.cursos,
            idiomas: perfil.idiomas
        )
        regioesNoServidor = RegioesAtendidas(regioes: perfil.regioes.map(\.id), atendeTodoDF: perfil.atendeTodoDF)
        leituraFeita = true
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
        guard leituraFeita, !salvando else { return false }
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
        defer { salvando = false }

        let sobre = sobreMim.trimmingCharacters(in: .whitespacesAndNewlines)
        let onde = ondeTrabalhei.trimmingCharacters(in: .whitespacesAndNewlines)

        let payloadApresentacao = ApresentacaoDoProfissional(
            apresentacao: sobre.isEmpty ? nil : sobre,
            ondeTrabalhei: onde.isEmpty ? nil : onde,
            experienciaFaixa: experienciaFaixa,
            cursos: cursos,
            idiomas: Array(idiomasSelecionados)
        )

        let payloadRegioes = RegioesAtendidas(
            regioes: atendeTodoDF ? [] : Array(regioesSelecionadas),
            atendeTodoDF: atendeTodoDF
        )

        do {
            // Só vai o que mudou desde a leitura: o resto pode ter sido escrito em outro aparelho.
            var apresentacaoQueVai = payloadApresentacao
            apresentacaoQueVai.manter = camposSemMudanca(em: payloadApresentacao)
            if apresentacaoQueVai.manter.count < CampoDaApresentacaoDoProfissional.allCases.count {
                _ = try await api.atualizarApresentacaoProfissional(apresentacaoQueVai)
                apresentacaoNoServidor = payloadApresentacao
            }
            if !regioesSemMudanca(em: payloadRegioes) {
                _ = try await api.definirRegioesAtendidas(payloadRegioes)
                regioesNoServidor = payloadRegioes
            }
            sucesso = true
            return true
        } catch let erro as ErroDaApi {
            tratarErroDaApi(erro)
            return false
        } catch {
            erroGeral = TextosApresentacaoERegioes.erroSalvar
            return false
        }
    }

    private func camposSemMudanca(em novo: ApresentacaoDoProfissional) -> Set<CampoDaApresentacaoDoProfissional> {
        guard let lido = apresentacaoNoServidor else { return [] }
        var iguais: Set<CampoDaApresentacaoDoProfissional> = []
        if novo.apresentacao == lido.apresentacao { iguais.insert(.apresentacao) }
        if novo.ondeTrabalhei == lido.ondeTrabalhei { iguais.insert(.ondeTrabalhei) }
        if novo.experienciaFaixa == lido.experienciaFaixa { iguais.insert(.experienciaFaixa) }
        if novo.cursos == lido.cursos { iguais.insert(.cursos) }
        if Set(novo.idiomas ?? []) == Set(lido.idiomas ?? []) { iguais.insert(.idiomas) }
        return iguais
    }

    private func regioesSemMudanca(em novas: RegioesAtendidas) -> Bool {
        guard let lidas = regioesNoServidor, lidas.atendeTodoDF == novas.atendeTodoDF else { return false }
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
