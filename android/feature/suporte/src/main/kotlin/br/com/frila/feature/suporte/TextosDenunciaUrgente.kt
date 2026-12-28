package br.com.frila.feature.suporte

import br.com.frila.core.dominio.modelo.ConteudoDenunciado
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.PapelDeQuemAvisa
import br.com.frila.core.dominio.modelo.PareceMenor
import br.com.frila.core.dominio.modelo.RepresentacaoDeQuemAvisa

/** Imagem íntima e violência contra a mulher: os mesmos textos da web. Não mude sem pedir. */
object TextosDenunciaUrgente {
    const val O_QUE = "O que você está denunciando?"
    const val QUEM_E = "Quem é você neste caso?"
    const val SOBRE_VOCE = "Este conteúdo é sobre você?"
    const val COMO_REPRESENTA = "Como você representa essa pessoa?"
    const val IDADE = "A pessoa que aparece no conteúdo parece ter menos de 18 anos?"
    const val AJUDA_DA_IDADE = "Na dúvida, escolha “Não sei”. Isso não atrasa a denúncia."
    const val POUCA_GENTE = "Pouca gente leu este texto. Não contamos quem avisou, mas quem escreveu pode desconfiar. Em perigo, ligue 190."
    const val FALTAM_TITULO = "Falta responder uma pergunta. Nada foi enviado."
    const val FALTA_CONTEUDO = "Escolha o que você está denunciando."
    const val FALTA_PAPEL = "Diga quem é você neste caso."
    const val FALTA_REPRESENTACAO = "Diga como você representa essa pessoa."
    const val SAIU_DO_AR =
        "Recebemos a sua denúncia, protocolo {protocolo}. O conteúdo já saiu do ar, e uma pessoa da equipe decide em até {horas} horas. Não contamos a quem publicou quem fez a denúncia."
    const val A_EQUIPE_FOI_AVISADA =
        "Recebemos a sua denúncia, protocolo {protocolo}. A equipe já foi avisada e responde em até {horas} horas. Não contamos a quem publicou quem fez a denúncia."
    const val EM_PERIGO = "Em perigo, ligue 190. Para violência contra a mulher, ligue 180, a qualquer hora."
    const val COM_SIM =
        "Recebemos o seu aviso, protocolo {protocolo}. {situacao} Uma pessoa da equipe vai olhar com prioridade. Não salve, não copie e não envie a imagem a ninguém, nem a nós. Se houver perigo agora, ligue 190. Para denunciar às autoridades, ligue 100 (Disque 100), grátis, a qualquer hora. Guarde o número do protocolo."
    const val O_CONTEUDO_SAIU = "O conteúdo já saiu do ar."
    const val A_EQUIPE_JA_SABE = "A equipe já foi avisada."

    fun motivo(motivo: MotivoDenuncia): String =
        if (motivo == MotivoDenuncia.CONTEUDO_INTIMO) "Imagem ou texto íntimo sem autorização" else "Violência contra a mulher"

    fun conteudo(conteudo: ConteudoDenunciado): String = when (conteudo) {
        ConteudoDenunciado.FOTO_PERFIL -> "A foto de perfil"
        ConteudoDenunciado.TEXTO_PERFIL -> "O texto do perfil"
        ConteudoDenunciado.TEXTO_VAGA -> "O texto da vaga"
        ConteudoDenunciado.RECADO_CHAMADA -> "O recado da chamada"
        ConteudoDenunciado.NOME -> "O nome"
        ConteudoDenunciado.NENHUM -> "Não é algo publicado no Frila"
    }

    fun papelNoIntimo(papel: PapelDeQuemAvisa): String = when (papel) {
        PapelDeQuemAvisa.VITIMA -> "Sou a pessoa exposta"
        PapelDeQuemAvisa.REPRESENTANTE -> "Represento a pessoa exposta"
        PapelDeQuemAvisa.OUTRA_PESSOA -> "Outra pessoa"
    }

    fun papelNaViolencia(papel: PapelDeQuemAvisa): String = when (papel) {
        PapelDeQuemAvisa.VITIMA -> "Sim"
        PapelDeQuemAvisa.REPRESENTANTE -> "Represento a pessoa"
        PapelDeQuemAvisa.OUTRA_PESSOA -> "Não"
    }

    fun representacao(representacao: RepresentacaoDeQuemAvisa): String = when (representacao) {
        RepresentacaoDeQuemAvisa.ADVOGADO -> "Advogado"
        RepresentacaoDeQuemAvisa.AUTORIDADE -> "Autoridade"
        RepresentacaoDeQuemAvisa.RESPONSAVEL_LEGAL -> "Responsável legal"
        RepresentacaoDeQuemAvisa.PESSOA_AUTORIZADA -> "Pessoa autorizada por ela"
    }

    fun idade(resposta: PareceMenor): String = when (resposta) {
        PareceMenor.SIM -> "Sim"
        PareceMenor.NAO -> "Não"
        PareceMenor.NAO_SEI -> "Não sei"
    }
}
