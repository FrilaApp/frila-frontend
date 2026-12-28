import FrilaDominio
import SwiftUI

/// Textos da denúncia de imagem íntima e de violência contra a mulher: os mesmos da web, sem mudar uma palavra.
enum TextosDaDenunciaUrgente {
    static let oQue = String(localized: "O que você está denunciando?", bundle: bundleApresentacao)
    static func nome(_ conteudo: ConteudoDenunciado) -> String {
        switch conteudo {
        case .fotoPerfil: String(localized: "A foto de perfil", bundle: bundleApresentacao)
        case .textoPerfil: String(localized: "O texto do perfil", bundle: bundleApresentacao)
        case .textoVaga: String(localized: "O texto da vaga", bundle: bundleApresentacao)
        case .recadoChamada: String(localized: "O recado da chamada", bundle: bundleApresentacao)
        case .nome: String(localized: "O nome", bundle: bundleApresentacao)
        case .nenhum: String(localized: "Não é algo publicado no Frila", bundle: bundleApresentacao)
        // Nenhuma tela do app abre a denúncia a partir do motivo de um cancelamento.
        case .motivoCancelamento: ""
        }
    }

    static let quemE = String(localized: "Quem é você neste caso?", bundle: bundleApresentacao)
    static let sobreVoce = String(localized: "Este conteúdo é sobre você?", bundle: bundleApresentacao)
    static func noIntimo(_ papel: PapelDeQuemAvisa) -> String {
        switch papel {
        case .vitima: String(localized: "Sou a pessoa exposta", bundle: bundleApresentacao)
        case .representante: String(localized: "Represento a pessoa exposta", bundle: bundleApresentacao)
        case .outraPessoa: String(localized: "Outra pessoa", bundle: bundleApresentacao)
        }
    }

    static func naViolencia(_ papel: PapelDeQuemAvisa) -> String {
        switch papel {
        case .vitima: String(localized: "Sim", bundle: bundleApresentacao)
        case .representante: String(localized: "Represento a pessoa", bundle: bundleApresentacao)
        case .outraPessoa: String(localized: "Não", bundle: bundleApresentacao)
        }
    }

    static let comoRepresenta = String(localized: "Como você representa essa pessoa?", bundle: bundleApresentacao)
    static func nome(_ representacao: RepresentacaoDeQuemAvisa) -> String {
        switch representacao {
        case .advogado: String(localized: "Advogado", bundle: bundleApresentacao)
        case .autoridade: String(localized: "Autoridade", bundle: bundleApresentacao)
        case .responsavelLegal: String(localized: "Responsável legal", bundle: bundleApresentacao)
        case .pessoaAutorizada: String(localized: "Pessoa autorizada por ela", bundle: bundleApresentacao)
        }
    }

    static let idade = String(localized: "A pessoa que aparece no conteúdo parece ter menos de 18 anos?", bundle: bundleApresentacao)
    static let ajudaDaIdade = String(localized: "Na dúvida, escolha “Não sei”. Isso não atrasa a denúncia.", bundle: bundleApresentacao)
    static func nome(_ parece: PareceMenor) -> String {
        switch parece {
        case .sim: String(localized: "Sim", bundle: bundleApresentacao)
        case .nao: String(localized: "Não", bundle: bundleApresentacao)
        case .naoSei: String(localized: "Não sei", bundle: bundleApresentacao)
        }
    }

    static let poucaGente = String(localized: "Pouca gente leu este texto. Não contamos quem avisou, mas quem escreveu pode desconfiar. Em perigo, ligue 190.", bundle: bundleApresentacao)
    static let faltamTitulo = String(localized: "Falta responder uma pergunta. Nada foi enviado.", bundle: bundleApresentacao)
    static func falta(_ pergunta: PerguntaDaDenuncia) -> String {
        switch pergunta {
        case .conteudo: String(localized: "Escolha o que você está denunciando.", bundle: bundleApresentacao)
        case .papel: String(localized: "Diga quem é você neste caso.", bundle: bundleApresentacao)
        case .representacao: String(localized: "Diga como você representa essa pessoa.", bundle: bundleApresentacao)
        }
    }

    static let outrosCanais = String(localized: "Outros canais do Ligue 180", bundle: bundleApresentacao)
    static let enderecoDoLigue180 = "https://www.gov.br/mulheres/pt-br/ligue180"

    private static let saiuDoAr = String(localized: "Recebemos a sua denúncia, protocolo {protocolo}. O conteúdo já saiu do ar, e uma pessoa da equipe decide em até {horas} horas. Não contamos a quem publicou quem fez a denúncia.", bundle: bundleApresentacao)
    private static let aEquipeFoiAvisada = String(localized: "Recebemos a sua denúncia, protocolo {protocolo}. A equipe já foi avisada e responde em até {horas} horas. Não contamos a quem publicou quem fez a denúncia.", bundle: bundleApresentacao)
    private static let emPerigo = String(localized: "Em perigo, ligue 190. Para violência contra a mulher, ligue 180, a qualquer hora.", bundle: bundleApresentacao)
    private static let comSim = String(localized: "Recebemos o seu aviso, protocolo {protocolo}. {situacao} Uma pessoa da equipe vai olhar com prioridade. Não salve, não copie e não envie a imagem a ninguém, nem a nós. Se houver perigo agora, ligue 190. Para denunciar às autoridades, ligue 100 (Disque 100), grátis, a qualquer hora. Guarde o número do protocolo.", bundle: bundleApresentacao)
    private static let oConteudoSaiu = String(localized: "O conteúdo já saiu do ar.", bundle: bundleApresentacao)
    static let aEquipeJaSabe = String(localized: "A equipe já foi avisada.", bundle: bundleApresentacao)

    /// O que a tela diz depois de uma denúncia urgente. `nil`: falta algo para afirmar, e fica a confirmação de sempre.
    static func depoisDoEnvio(_ protocolo: Protocolo, menor: Bool) -> [String]? {
        guard let oculto = protocolo.conteudoOculto, protocolo.horasParaDecidir != nil || menor else { return nil }
        func preencher(_ frase: String) -> String {
            frase.replacingOccurrences(of: "{protocolo}", with: protocolo.protocoloCurto)
                .replacingOccurrences(of: "{horas}", with: String(protocolo.horasParaDecidir ?? 0))
        }
        if menor {
            return [preencher(comSim).replacingOccurrences(of: "{situacao}", with: oculto ? oConteudoSaiu : aEquipeJaSabe)]
        }
        return [preencher(oculto ? saiuDoAr : aEquipeFoiAvisada), emPerigo]
    }
}

/// Escolha única, na mesma lista com visto do motivo. O título é texto solto para quebrar em qualquer tamanho de letra.
private struct GrupoDaDenuncia<Valor: RawRepresentable<String> & Hashable>: View {
    let titulo: String
    let valores: [Valor]
    let rotulo: (Valor) -> String
    @Binding var escolha: Valor?
    let id: String
    var erro: String? = nil
    var ajuda: String? = nil
    let desligado: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text(verbatim: titulo)
                .font(FrilaTipo.rotuloDeGrupo)
                .foregroundStyle(FrilaCor.textoSecundario)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            if let ajuda {
                Text(verbatim: ajuda)
                    .font(FrilaTipo.apoio)
                    .foregroundStyle(FrilaCor.textoSecundario)
                    .fixedSize(horizontal: false, vertical: true)
            }
            FrilaGrupoDeLinhas(linhasComIcone: false) {
                ForEach(valores, id: \.self) { valor in
                    FrilaLinhaDeOpcao(titulo: rotulo(valor), remate: .marcada(escolha == valor)) {
                        escolha = valor
                    }
                    .accessibilityIdentifier("\(id)-\(valor.rawValue)")
                }
            }
            if let erro {
                MensagemJuntoAoBotao(verbatim: erro)
                    .accessibilityIdentifier("\(id)-falta")
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .disabled(desligado)
    }
}

/// "Parece menor?": nos dois motivos com prazo em lei e na denúncia da foto.
struct PerguntaDaIdade: View {
    @Bindable var model: SegurancaViewModel

    var body: some View {
        GrupoDaDenuncia(titulo: TextosDaDenunciaUrgente.idade, valores: PareceMenor.allCases,
                        rotulo: TextosDaDenunciaUrgente.nome, escolha: $model.pareceMenor, id: "denuncia-idade",
                        ajuda: TextosDaDenunciaUrgente.ajudaDaIdade, desligado: model.enviando)
    }
}

/// As perguntas dos dois motivos com prazo em lei, entre o motivo e o relato.
struct PerguntasDaDenunciaUrgente: View {
    @Bindable var model: SegurancaViewModel

    var body: some View {
        grupo(TextosDaDenunciaUrgente.oQue, model.conteudos, TextosDaDenunciaUrgente.nome, $model.conteudo,
              id: "denuncia-conteudo", falta: .conteudo)

        if model.motivo == .conteudoIntimo {
            grupo(TextosDaDenunciaUrgente.quemE, PapelDeQuemAvisa.allCases, TextosDaDenunciaUrgente.noIntimo, $model.papelIntimo,
                  id: "denuncia-papel", falta: .papel)
            if model.papelIntimo == .representante { representacao($model.representacaoIntimo) }
        } else {
            grupo(TextosDaDenunciaUrgente.sobreVoce, PapelDeQuemAvisa.allCases, TextosDaDenunciaUrgente.naViolencia,
                  $model.papelNaViolencia, id: "denuncia-papel", falta: nil)
            if model.papelNaViolencia == .representante { representacao($model.representacaoNaViolencia) }
        }
    }

    private func representacao(_ escolha: Binding<RepresentacaoDeQuemAvisa?>) -> some View {
        grupo(TextosDaDenunciaUrgente.comoRepresenta, RepresentacaoDeQuemAvisa.allCases, TextosDaDenunciaUrgente.nome, escolha,
              id: "denuncia-representacao", falta: .representacao)
    }

    private func grupo<Valor: RawRepresentable<String> & Hashable>(
        _ titulo: String, _ valores: [Valor], _ rotulo: @escaping (Valor) -> String, _ escolha: Binding<Valor?>,
        id: String, falta: PerguntaDaDenuncia?
    ) -> some View {
        GrupoDaDenuncia(titulo: titulo, valores: valores, rotulo: rotulo, escolha: escolha, id: id,
                        erro: falta.flatMap { model.faltam.contains($0) ? TextosDaDenunciaUrgente.falta($0) : nil },
                        desligado: model.enviando)
    }
}
