import Foundation
import FrilaDominio
import Observation

/// Vive no fluxo da conta, nunca em singleton ou armazenamento persistente. Também filtra
/// respostas que estavam em voo quando o bloqueio foi confirmado.
/// A vaga na denúncia. Desligada na versão da loja: um servidor que ainda não aceita `vaga_id` recusaria a denúncia
/// inteira. Para ligar: `VAGA_ID_NA_DENUNCIA` nas condições de compilação do Prod.xcconfig.
public enum VagaNaDenuncia {
    public static var ligada: Bool {
        #if VAGA_ID_NA_DENUNCIA
        true
        #else
        false
        #endif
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
        fotoID = perfil.fotoID
        self.api = api
        self.bloqueios = bloqueios
        self.cacheEquipe = cacheEquipe
        self.aoBloquear = aoBloquear
    }

    /// Só há foto para denunciar quando o perfil a trouxe.
    public var podeDenunciarFoto: Bool { fotoID != nil }

    public var relatoValido: Bool { relato.trimmingCharacters(in: .whitespacesAndNewlines).count >= 10 }

    public var podeEnviarDenuncia: Bool { motivo != nil && relatoValido && !enviando }

    public func denunciar() async {
        guard !enviando, protocolo == nil else { return }
        guard let motivo else { erroDenuncia = TextosDaSeguranca.escolhaUmMotivo; return }
        guard relatoValido else { erroDenuncia = TextosDaSeguranca.relatoMinimo; return }
        let texto = relato.trimmingCharacters(in: .whitespacesAndNewlines)
        // Repetir o mesmo envio depois de perder a resposta conserva a chave. Editar o conteúdo
        // inicia outra denúncia: nunca reutiliza uma chave para um corpo diferente.
        let midiaID = sobreAFoto ? fotoID : nil
        if tentativa?.motivo != motivo || tentativa?.relato != texto || tentativa?.midiaID != midiaID {
            tentativa = Denuncia(alvo: alvo, turnoID: turnoID, motivo: motivo, relato: texto, chave: UUID(), midiaID: midiaID,
                                 chamadaID: chamadaID, vagaID: midiaID == nil ? vagaID : nil)
        }
        guard let tentativa else { return }
        enviando = true
        erroDenuncia = nil
        defer { enviando = false }
        do { protocolo = try await api.denunciar(tentativa) }
        catch let erro as ErroDaApi where tentativa.vagaID != nil && erro.detalhes == "vaga_id" {
            // A denúncia vale mais que o vínculo: recusada só a vaga, a mesma denúncia vai sem ela.
            let semVaga = Denuncia(alvo: alvo, turnoID: turnoID, motivo: motivo, relato: texto, chave: tentativa.chave,
                                   chamadaID: chamadaID)
            self.tentativa = semVaga
            do { protocolo = try await api.denunciar(semVaga) }
            catch { erroDenuncia = mensagem(error) }
        } catch { erroDenuncia = mensagem(error) }
    }

    func avisoAntesDeBloquear() async -> LeituraDosTurnosDePe? {
        await LeituraDosTurnosDePe.antesDeBloquear(alvo: alvo, api: api)
    }

    func bloquear() async {
        guard !bloqueando, !desbloqueando, !bloqueios.alvos.contains(alvo) else { return }
        bloqueando = true
        erroBloqueio = nil
        defer { bloqueando = false }
        do {
            _ = try await api.bloquear(alvo)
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
            _ = try await api.desbloquear(alvo)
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
