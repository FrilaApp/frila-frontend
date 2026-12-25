import Foundation

/// Textos da tela e ações de bloqueio e desbloqueio (RF26, decisão A8 da PO, v0.2.51).
public enum TextosBloqueios {
    public static let titulo = String(localized: "Pessoas e locais bloqueados", bundle: bundleApresentacao)
    public static let explicacao = String(localized: "Pessoas e estabelecimentos que você bloqueou. Ao desbloquear, vocês voltam a se cruzar em vagas, notificações e candidaturas.", bundle: bundleApresentacao)
    public static let vazioTitulo = String(localized: "Nenhum bloqueio ativo", bundle: bundleApresentacao)
    public static let vazioMensagem = String(localized: "Quando você bloquear uma pessoa ou um estabelecimento, eles aparecerão aqui.", bundle: bundleApresentacao)
    public static let desbloquear = String(localized: "Desbloquear", bundle: bundleApresentacao)
    public static let confirmarDesbloqueio = String(localized: "Desbloquear este perfil?", bundle: bundleApresentacao)
    public static func efeitoDesbloqueio(_ nome: String) -> String {
        String(localized: "Ao desbloquear \(nome), vocês voltam a se cruzar em notificações, listas e candidaturas.", bundle: bundleApresentacao)
    }
    public static let efeitoDesbloqueioGeral = String(localized: "Vocês voltam a se cruzar em notificações, listas e candidaturas.", bundle: bundleApresentacao)
    public static let cancelar = String(localized: "Cancelar", bundle: bundleApresentacao)
    public static let tipoProfissional = String(localized: "Profissional", bundle: bundleApresentacao)
    public static let tipoEstabelecimento = String(localized: "Estabelecimento", bundle: bundleApresentacao)
    public static let semRede = String(localized: "Sem conexão. Verifique sua internet e tente novamente.", bundle: bundleApresentacao)
    public static let avisoOffline = String(localized: "Sem conexão. Mostrando os bloqueios salvos neste aparelho.", bundle: bundleApresentacao)
    public static let erroCarregar = String(localized: "Não foi possível carregar os bloqueios. Tente novamente.", bundle: bundleApresentacao)
    // Do lado do profissional, palavra por palavra de `o-que-nao-pode-sumir-das-telas.md` (T13, pedido 44 do Jurídico).
    public static let avisoDaListaComEstabelecimento = String(localized: "Se você bloqueou um estabelecimento, outros em que as mesmas pessoas estejam também podem aparecer aqui. Desbloquear um pode desbloquear os outros.", bundle: bundleApresentacao)
    public static func efeitoDesbloqueioDeEstabelecimento(_ nome: String) -> String {
        String(localized: "Ao desbloquear \(nome), vocês podem voltar a se cruzar em vagas, buscas, candidaturas e chamadas. Outros estabelecimentos em que as mesmas pessoas estejam também podem ser desbloqueados. Se você bloqueou por segurança e tem dúvida, mantenha o bloqueio.", bundle: bundleApresentacao)
    }
    public static let manterBloqueio = String(localized: "Manter bloqueio", bundle: bundleApresentacao)
    public static func foiDesbloqueado(_ nome: String) -> String {
        String(localized: "\(nome) foi desbloqueado. Confira a lista: outros estabelecimentos podem ter sido desbloqueados junto.", bundle: bundleApresentacao)
    }
    public static func bloquearDeNovo(_ nome: String) -> String {
        String(localized: "Bloquear \(nome) de novo", bundle: bundleApresentacao)
    }
    // A falha ao desbloquear: só se diz que o bloqueio continua quando é certo que nada saiu do aparelho.
    public static let bloqueioContinua = String(localized: "O bloqueio continua valendo. Não deu para desbloquear agora. Tente de novo em instantes.", bundle: bundleApresentacao)
    public static let desbloqueioNaoConfirmado = String(localized: "Não deu para confirmar se o desbloqueio foi feito. Atualize a lista para conferir.", bundle: bundleApresentacao)
}
