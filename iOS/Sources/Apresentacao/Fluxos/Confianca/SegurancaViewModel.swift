import Foundation
import FrilaDominio
import Observation

/// Vive no fluxo da conta, nunca em singleton ou armazenamento persistente. Também filtra
/// respostas que estavam em voo quando o bloqueio foi confirmado.
/// A vaga na denúncia, ligada por `VAGA_ID_NA_DENUNCIA` nas condições de compilação de cada xcconfig. Se o servidor
/// recusar só o `vaga_id`, a mesma denúncia vai de novo sem ele (`SegurancaViewModel`).
public enum VagaNaDenuncia {
    public static var ligada: Bool {
        #if VAGA_ID_NA_DENUNCIA
        true
        #else
        false
        #endif
    }
}

/// As perguntas obrigatórias dos dois motivos com prazo em lei.
public enum PerguntaDaDenuncia: Hashable, Sendable {
    case conteudo, papel, representacao
}

private extension Denuncia {
    var semVaga: Denuncia {
        Denuncia(alvo: alvo, turnoID: turnoID, motivo: motivo, relato: relato, chave: chave, midiaID: midiaID,
                 chamadaID: chamadaID, vagaID: nil, conteudo: conteudo, papel: papel, representacao: representacao,
                 pareceMenor: pareceMenor)
    }
}

@MainActor @Observable
public final class BloqueiosDaSessao {
    public private(set) var alvos: Set<Alvo> = []
    public init() {}
    public func registrar(_ alvo: Alvo) { alvos.insert(alvo) }
    public func remover(_ alvo: Alvo) { alvos.remove(alvo) }
    public func remover(_ perfil: PerfilPublico) { alvos.remove(Alvo(perfil)) }
    public func contem(_ perfil: PerfilPublico) -> Bool { alvos.contains(Alvo(perfil)) }
    public func contem(_ alvo: Alvo) -> Bool { alvos.contains(alvo) }
    public func contem(id: UUID) -> Bool { alvos.contains { $0.id == id } }
    public func filtrar(_ vagas: [VagaNaLista]) -> [VagaNaLista] {
        vagas.filter { !contem($0.estabelecimento) }
    }
}

@MainActor @Observable
public final class SegurancaViewModel {
    /// Começa sem escolha: o motivo é uma acusação, e quem denuncia é que diz qual é.
    public var motivo: MotivoDenuncia?
    public var relato = ""
    /// CD-RF12: a denúncia é sobre a foto de perfil que a tela mostrou (`midia_id`), e não sobre o perfil.
    public var sobreAFoto = false
    /// Os interruptores do servidor. `nil` até a leitura voltar: sem ela, as telas são as de sempre.
    private var recursos: RecursosDoApp?
    public var urgenteLigada: Bool { recursos?.denunciaUrgente == true }
    /// A chave chegou com a folha já aberta: os motivos com prazo entram no fim, sem mover o que estava na tela.
    public private(set) var chegouComAFolhaAberta = false
    /// "Outros canais do Ligue 180": no bloco de emergência, no topo. Chegando com a folha aberta, entra depois dos motivos
    /// (e das perguntas), para não empurrar o que a pessoa lê. Na confirmação, tela nova, volta ao lugar.
    var atalhoDosCanaisNoTopo: Bool { urgenteLigada && (!chegouComAFolhaAberta || protocolo != nil) }
    var atalhoDosCanaisNoFim: Bool { urgenteLigada && chegouComAFolhaAberta }
    public var mostraRegraDoBloqueio: Bool { recursos?.aceiteDoBloqueio == true }
    /// As perguntas dos dois motivos com prazo em lei. Cada motivo tem o seu "quem é", e só o dele vai.
    public var conteudo: ConteudoDenunciado?
    public var papelIntimo: PapelDeQuemAvisa?
    public var papelNaViolencia: PapelDeQuemAvisa?
    public var representacaoIntimo: RepresentacaoDeQuemAvisa?
    public var representacaoNaViolencia: RepresentacaoDeQuemAvisa?
    public var pareceMenor: PareceMenor?
    /// Perguntas obrigatórias que ficaram sem resposta no último toque em enviar.
    public private(set) var faltam: Set<PerguntaDaDenuncia> = []
    /// Se quem avisou respondeu "Sim" à idade no envio que gerou o protocolo.
    public private(set) var avisouDeMenor = false
    public private(set) var enviando = false
    public private(set) var bloqueando = false
    public private(set) var desbloqueando = false
    public private(set) var protocolo: Protocolo?
    public private(set) var erroDenuncia: String?
    public private(set) var erroBloqueio: String?
    public var bloqueado: Bool { bloqueios.alvos.contains(alvo) }
    /// O que a confirmação diz antes de bloquear: muda entre estabelecimento e profissional.
    var efeitoDoBloqueio: String { TextosDaSeguranca.efeitoDoBloqueio(de: alvo.tipo) }
    var tipoDoAlvo: TipoPerfilPublico { alvo.tipo }
    let api: any ApiCliente
    private let alvo: Alvo
    private let turnoID: UUID?
    /// 0.2.71 (A-001): a chamada da tela em que a denúncia nasceu; nas outras telas, `nil` e o campo não vai.
    private let chamadaID: UUID?
    /// A vaga da tela em que a denúncia nasceu, quando a chave está ligada; nas outras telas, `nil` e o campo não vai.
    private let vagaID: UUID?
    /// A vaga cujo texto pode ser o conteúdo denunciado (`texto_vaga`): não depende da chave da vaga na denúncia.
    private let vagaDoConteudo: UUID?
    /// O `foto_id` do perfil, quando o servidor mandou a foto (recurso ligado e vínculo de leitura).
    private let fotoID: UUID?
    private let bloqueios: BloqueiosDaSessao
    private var tentativa: Denuncia?
    private let cacheEquipe: CacheEquipeDeConfianca
    private let aoBloquear: (@Sendable () async -> Void)?

    public init(
        perfil: PerfilPublico,
        turnoID: UUID? = nil,
        chamadaID: UUID? = nil,
        vagaID: UUID? = nil,
        vagaDoConteudo: UUID? = nil,
        vagaNaDenuncia: Bool = VagaNaDenuncia.ligada,
        api: any ApiCliente,
        bloqueios: BloqueiosDaSessao,
        cacheEquipe: CacheEquipeDeConfianca = .compartilhado,
        aoBloquear: (@Sendable () async -> Void)? = nil
    ) {
        alvo = Alvo(perfil)
        self.turnoID = turnoID
        self.chamadaID = chamadaID
        self.vagaID = vagaNaDenuncia ? vagaID : nil
        self.vagaDoConteudo = vagaDoConteudo ?? vagaID
        fotoID = perfil.fotoID
        self.api = api
        self.bloqueios = bloqueios
        self.cacheEquipe = cacheEquipe
        self.aoBloquear = aoBloquear
    }

    /// Só há foto para denunciar quando o perfil a trouxe.
    public var podeDenunciarFoto: Bool { fotoID != nil }

    /// Os motivos da folha, os dois com prazo em lei primeiro, como na web.
    public var motivos: [MotivoDenuncia] {
        guard urgenteLigada else { return MotivoDenuncia.comuns }
        return chegouComAFolhaAberta ? MotivoDenuncia.comuns + MotivoDenuncia.urgentes
            : MotivoDenuncia.urgentes + MotivoDenuncia.comuns
    }

    /// Só o que existe no caminho por onde a pessoa chegou.
    public var conteudos: [ConteudoDenunciado] {
        // Sem a foto identificada o app não sabe dizer qual ela é, e não a oferece.
        let foto: [ConteudoDenunciado] = fotoID == nil ? [] : [.fotoPerfil]
        guard alvo.tipo == .estabelecimento else { return foto + [.textoPerfil, .nome, .nenhum] }
        return foto + (vagaDoConteudo == nil ? [] : [.textoVaga]) + (chamadaID == nil ? [] : [.recadoChamada])
            + [.nome, .nenhum]
    }

    /// Antes de enviar um recado que pouca gente leu.
    public var avisaPoucaGente: Bool { motivo?.urgente == true && conteudo == .recadoChamada }

    /// Chamada ao tocar em Denunciar, antes de a folha aparecer: ela abre na hora com o que a sessão já leu.
    public func lerRecursos() async {
        chegouComAFolhaAberta = false
        recursos = await api.recursosDaSessao()
    }

    /// Com a folha aberta e sem leitura nenhuma na sessão, tenta até ler (a rede pode voltar no meio do relato). Só a
    /// chave ligada muda a tela. Acaba quando a folha fecha.
    public func acompanharRecursos(intervalo: Duration = .seconds(3)) async {
        while recursos == nil, !Task.isCancelled {
            var lidos = await api.recursosDaSessao()
            if lidos == nil { lidos = try? await api.configuracaoDoApp().recursos }
            if let lidos {
                guard lidos.denunciaUrgente, !Task.isCancelled else { return }
                chegouComAFolhaAberta = true
                recursos = lidos
                return
            }
            try? await Task.sleep(for: intervalo)
        }
    }

    /// Chamada ao tocar em Bloquear: sem leitura na sessão, espera até 2 segundos, para a regra aparecer antes do aceite.
    public func lerRecursosAntesDeBloquear() async {
        recursos = await api.recursosParaAbrir()
    }

    /// A pergunta da idade vale nos dois motivos com prazo em lei e, por qualquer motivo, na denúncia da foto (0.2.143).
    public var perguntaIdade: Bool {
        guard urgenteLigada, let motivo else { return false }
        return motivo.urgente || (sobreAFoto && fotoID != nil)
    }

    public var relatoValido: Bool { relato.trimmingCharacters(in: .whitespacesAndNewlines).count >= 10 }

    public var podeEnviarDenuncia: Bool { motivo != nil && relatoValido && !enviando }

    public func denunciar() async {
        guard !enviando, protocolo == nil else { return }
        guard let motivo else { erroDenuncia = TextosDaSeguranca.escolhaUmMotivo; return }
        guard relatoValido else { erroDenuncia = TextosDaSeguranca.relatoMinimo; return }
        let texto = relato.trimmingCharacters(in: .whitespacesAndNewlines)
        // Repetir o mesmo envio depois de perder a resposta conserva a chave. Editar o conteúdo
        // inicia outra denúncia: nunca reutiliza uma chave para um corpo diferente.
        let urgente = motivo.urgente
        let papel = motivo == .conteudoIntimo ? papelIntimo : motivo == .violenciaMulher ? papelNaViolencia : nil
        let representacao = papel != .representante ? nil
            : motivo == .conteudoIntimo ? representacaoIntimo : representacaoNaViolencia
        if urgente {
            var semResposta: Set<PerguntaDaDenuncia> = []
            if conteudo == nil { semResposta.insert(.conteudo) }
            if motivo == .conteudoIntimo, papel == nil { semResposta.insert(.papel) }
            if papel == .representante, representacao == nil { semResposta.insert(.representacao) }
            faltam = semResposta
            guard semResposta.isEmpty else { erroDenuncia = TextosDaDenunciaUrgente.faltamTitulo; return }
        } else {
            faltam = []
        }
        // Vai o `foto_id` que a tela mostrou: sem ele, o servidor valeria a foto que estiver no ar na hora.
        let midiaID = (urgente ? conteudo == .fotoPerfil : sobreAFoto) ? fotoID : nil
        let idade = perguntaIdade ? pareceMenor : nil
        func montar(chave: UUID) -> Denuncia {
            // No texto da vaga, a vaga é o que se denuncia; fora dele, é só o vínculo de sempre.
            let vaga = urgente && conteudo == .textoVaga ? vagaDoConteudo : midiaID == nil ? vagaID : nil
            return Denuncia(alvo: alvo, turnoID: turnoID, motivo: motivo, relato: texto, chave: chave, midiaID: midiaID,
                            chamadaID: urgente && conteudo != .recadoChamada ? nil : chamadaID, vagaID: vaga,
                            conteudo: urgente ? conteudo : nil, papel: papel, representacao: representacao,
                            pareceMenor: idade)
        }
        // A tentativa pode ter perdido a vaga recusada: com a mesma chave ou sem ela, é a mesma denúncia.
        if tentativa.map({ montar(chave: $0.chave).semVaga != $0.semVaga }) ?? true {
            tentativa = montar(chave: UUID())
        }
        guard let tentativa else { return }
        enviando = true
        erroDenuncia = nil
        defer { enviando = false }
        let sessao = api.sessaoDaAcao().sessao
        do { concluir(try await enviar(tentativa, na: sessao), de: tentativa) }
        // Quando a vaga é o próprio conteúdo, não há denúncia sem ela.
        catch let erro as ErroDaApi where tentativa.vagaID != nil && tentativa.conteudo != .textoVaga && erro.detalhes == "vaga_id" {
            // A denúncia vale mais que o vínculo: recusada só a vaga, a mesma denúncia vai sem ela.
            let semVaga = tentativa.semVaga
            self.tentativa = semVaga
            do { concluir(try await enviar(semVaga, na: sessao), de: semVaga) }
            catch { erroDenuncia = mensagem(error) }
        } catch { erroDenuncia = mensagem(error) }
    }

    /// Na sessão de quem pediu.
    private func enviar(_ denuncia: Denuncia, na sessao: SessaoDaAcao?) async throws -> Protocolo {
        try await SessaoDaAcao.$esperada.withValue(sessao) { try await api.denunciar(denuncia) }
    }

    private func concluir(_ recebido: Protocolo, de denuncia: Denuncia) {
        avisouDeMenor = denuncia.pareceMenor == .sim
        protocolo = recebido
    }

    /// Ao tocar em Bloquear. `nil`: a confirmação de sempre. Com a regra ligada no servidor, a folha, com a frase e os
    /// turnos confirmados com o alvo.
    func folhaDeBloqueio() async -> LeituraDosTurnosDePe? {
        await lerRecursosAntesDeBloquear()
        guard mostraRegraDoBloqueio else { return nil }
        return await LeituraDosTurnosDePe.ler(alvo: alvo, api: api)
    }

    /// `comAFrase`: a tela mostrou a regra, e o toque em Bloquear é o aceite dela.
    func bloquear(comAFrase: Bool = false) async {
        guard !bloqueando, !desbloqueando, !bloqueios.alvos.contains(alvo) else { return }
        bloqueando = true
        erroBloqueio = nil
        defer { bloqueando = false }
        do {
            _ = try await SessaoDaAcao.$esperada.withValue(api.sessaoDaAcao().sessao) {
                try await api.bloquear(alvo, regraDoBloqueio: comAFrase ? RegraDoBloqueio.versao : nil)
            }
            bloqueios.registrar(alvo)
            // B-022: o servidor tira o par bloqueado da equipe de confiança; desbloquear não devolve.
            cacheEquipe.limpar()
            if let aoBloquear {
                await aoBloquear()
            }
        } catch { erroBloqueio = mensagem(error) }
    }

    func desbloquear() async {
        guard !desbloqueando, !bloqueando, bloqueios.alvos.contains(alvo) else { return }
        desbloqueando = true
        erroBloqueio = nil
        defer { desbloqueando = false }
        do {
            _ = try await SessaoDaAcao.$esperada.withValue(api.sessaoDaAcao().sessao) { try await api.desbloquear(alvo) }
            bloqueios.remover(alvo)
            // B-022: desbloquear não devolve o par à equipe de confiança
        } catch { erroBloqueio = mensagem(error) }
    }

    private func mensagem(_ erro: Error) -> String {
        guard let erro = erro as? ErroDaApi else { return TextosDaSeguranca.erro }
        switch erro.codigo {
        case .semRede: return TextosDaSeguranca.semRede
        case .campoObrigatorio, .campoInvalido:
            return erro.detalhes == "relato" ? TextosDaSeguranca.relatoMinimo : TextosDaSeguranca.dadosInvalidos
        case .naoEncontrado: return TextosDaSeguranca.indisponivel
        default: return TextosDaSeguranca.erro
        }
    }
}

@MainActor @Observable
final class PerfilPublicoViewModel {
    enum Estado: Equatable {
        case carregando, carregado(PerfilPublico), indisponivel, falha(String)
    }
    private(set) var estado: Estado = .carregando
    private let id: UUID
    private let api: any ApiCliente
    init(id: UUID, api: any ApiCliente) { self.id = id; self.api = api }
    func carregar() async {
        estado = .carregando
        do { estado = .carregado(try await api.perfilPublico(id: id)) }
        catch let erro as ErroDaApi where erro.codigo == .naoEncontrado { estado = .indisponivel }
        catch let erro as ErroDaApi where erro.codigo == .semRede { estado = .falha(TextosDaSeguranca.semRede) }
        catch { estado = .falha(TextosDaSeguranca.erro) }
    }
}

extension ApiCliente {
    /// A configuração já lida na sessão, sem pedido novo. Só quando nenhuma leitura deu certo (abertura sem internet) é
    /// que se tenta de novo, na hora de usar, sem esperar além de 2 segundos. `nil`: segue como desligado.
    func recursosParaAbrir() async -> RecursosDoApp? {
        if let lidos = await recursosDaSessao() { return lidos }
        return try? await PrazoDaAbertura.esperar(.seconds(2)) { try await self.configuracaoDoApp().recursos }
    }
}
