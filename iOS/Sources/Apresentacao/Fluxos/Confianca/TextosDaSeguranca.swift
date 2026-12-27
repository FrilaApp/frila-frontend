import Foundation
import FrilaDominio

/// Textos provisórios do cartão #39, para validação do Cauê.
enum TextosDaSeguranca {
    static let denunciar = String(localized: "Denunciar", bundle: bundleApresentacao)
    static let bloquear = String(localized: "Bloquear", bundle: bundleApresentacao)
    static let desbloquear = String(localized: "Desbloquear", bundle: bundleApresentacao)
    static let voceBloqueouProfissional = String(localized: "Você bloqueou este profissional", bundle: bundleApresentacao)
    static let voceBloqueouEstabelecimento = String(localized: "Você bloqueou este estabelecimento", bundle: bundleApresentacao)
    static let ok = String(localized: "OK", bundle: bundleApresentacao)
    static let recolherTeclado = String(localized: "Recolher teclado", bundle: bundleApresentacao)
    static let confirmarBloqueio = String(localized: "Bloquear este perfil?", bundle: bundleApresentacao)
    static let confirmarDesbloqueio = String(localized: "Desbloquear este perfil?", bundle: bundleApresentacao)
    static let efeitoBloqueio = String(localized: "Vocês não voltam a se cruzar em notificações, listas ou candidaturas. O bloqueio vale para todo o estabelecimento e você pode desfazer quando quiser no seu perfil.", bundle: bundleApresentacao)
    /// Quem bloqueia um estabelecimento é o profissional: o texto é o do Jurídico (T13), igual haja ou não outro estabelecimento.
    static let efeitoBloqueioDeEstabelecimento = String(localized: "Enquanto o bloqueio durar, vocês não se cruzam em novas vagas, buscas, candidaturas e chamadas. Ele vale para a equipe de hoje do estabelecimento e, se houver, para outros estabelecimentos em que essas pessoas estejam. Você pode desfazer quando quiser no seu perfil.", bundle: bundleApresentacao)
    /// Quem bloqueia um profissional é a casa. Só com a regra do bloqueio ligada no servidor (T13, palavra por palavra).
    static let efeitoBloqueioDeProfissionalComRegra = String(localized: "Enquanto o bloqueio durar, vocês não se cruzam em novas vagas, buscas, candidaturas e chamadas. O bloqueio vale para todos os estabelecimentos em que você está na equipe, enquanto você estiver nela. Outra pessoa da equipe também pode desfazer.", bundle: bundleApresentacao)
    /// O que a folha do bloqueio diz. A folha só existe com a regra ligada; o alerta segue com o texto de sempre.
    static func efeitoNaFolha(de tipo: TipoPerfilPublico) -> String {
        tipo == .estabelecimento ? efeitoBloqueioDeEstabelecimento : efeitoBloqueioDeProfissionalComRegra
    }
    static func efeitoDoBloqueio(de tipo: TipoPerfilPublico) -> String {
        tipo == .estabelecimento ? efeitoBloqueioDeEstabelecimento : efeitoBloqueio
    }
    static let efeitoDesbloqueio = String(localized: "Vocês voltam a se cruzar em notificações, listas e candidaturas.", bundle: bundleApresentacao)
    static let cancelar = String(localized: "Cancelar", bundle: bundleApresentacao)
    static let fechar = String(localized: "Fechar", bundle: bundleApresentacao)
    static let concluir = String(localized: "Concluir", bundle: bundleApresentacao)
    static let relatoValidoAcessibilidade = String(localized: "Mínimo de caracteres atendido", bundle: bundleApresentacao)
    static let motivo = String(localized: "Motivo da denúncia", bundle: bundleApresentacao)
    static let relato = String(localized: "Relato", bundle: bundleApresentacao)
    static let sobreAFoto = String(localized: "A denúncia é sobre a foto de perfil", bundle: bundleApresentacao)
    static let sobreAFotoExplicacao = String(localized: "Marque se o problema está na foto. A Equipe Frila analisa a foto denunciada.", bundle: bundleApresentacao)
    static let escolhaUmMotivo = String(localized: "Escolha um motivo para continuar.", bundle: bundleApresentacao)
    static let relatoMinimo = String(localized: "O relato deve conter pelo menos 10 caracteres.", bundle: bundleApresentacao)
    static let enviar = String(localized: "Enviar denúncia", bundle: bundleApresentacao)
    static let emergencia = String(localized: "Em risco imediato, ligue 190 (Polícia Militar) ou 180 (Central de Atendimento à Mulher)", bundle: bundleApresentacao)
    /// Texto do jurídico, palavra por palavra.
    static let violenciaContraAMulher = String(localized: "Em situações de violência contra a mulher, inclusive pela internet, ligue 180 (Central de Atendimento à Mulher), grátis, a qualquer hora.", bundle: bundleApresentacao)
    static let policia = String(localized: "Ligar 190 — Polícia Militar", bundle: bundleApresentacao)
    static let mulher = String(localized: "Ligar 180 — Central de Atendimento à Mulher", bundle: bundleApresentacao)
    static let enviada = String(localized: "Denúncia enviada", bundle: bundleApresentacao)
    static let protocolo = String(localized: "Número do protocolo", bundle: bundleApresentacao)
    static let prazo = String(localized: "Resposta por e-mail até", bundle: bundleApresentacao)
    static let perfil = String(localized: "Perfil público", bundle: bundleApresentacao)
    static let verPerfil = String(localized: "Ver perfil público", bundle: bundleApresentacao)
    static let indisponivel = String(localized: "Perfil indisponível", bundle: bundleApresentacao)
    static let tentar = String(localized: "Tentar novamente", bundle: bundleApresentacao)
    static let erro = String(localized: "Não foi possível concluir esta ação. Tente novamente.", bundle: bundleApresentacao)
    static let semRede = String(localized: "Sem conexão. Verifique sua internet e tente novamente.", bundle: bundleApresentacao)
    static let dadosInvalidos = String(localized: "Não foi possível enviar estes dados. Confira as informações e tente novamente.", bundle: bundleApresentacao)
    static func nome(_ motivo: MotivoDenuncia) -> String {
        switch motivo {
        case .assedio: String(localized: "Assédio", bundle: bundleApresentacao)
        case .discriminacao: String(localized: "Discriminação", bundle: bundleApresentacao)
        case .riscoSeguranca: String(localized: "Risco à segurança", bundle: bundleApresentacao)
        case .outro: String(localized: "Outro", bundle: bundleApresentacao)
        case .conteudoIntimo: String(localized: "Imagem ou texto íntimo sem autorização", bundle: bundleApresentacao)
        case .violenciaMulher: String(localized: "Violência contra a mulher", bundle: bundleApresentacao)
        }
    }
}
