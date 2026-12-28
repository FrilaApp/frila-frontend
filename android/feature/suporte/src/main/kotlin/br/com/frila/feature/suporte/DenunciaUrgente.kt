package br.com.frila.feature.suporte

import br.com.frila.core.dominio.modelo.ConteudoDenunciado
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.PapelDeQuemAvisa
import br.com.frila.core.dominio.modelo.PareceMenor
import br.com.frila.core.dominio.modelo.RepresentacaoDeQuemAvisa
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.ProtocoloDto
import java.time.Duration
import java.time.OffsetDateTime
import kotlin.math.roundToLong

/** O que se pergunta com o recurso ligado: só o que existe no caminho por onde a pessoa chegou. */
/** [noFim]: chegaram com a tela aberta, e os dois motivos entram depois dos de sempre, sem mover o que a pessoa já vê. */
data class PerguntasUrgentes(val opcoes: List<ConteudoDenunciado>, val vagaId: String?, val noFim: Boolean = false)

/** [temFoto]: a foto só é oferecida quando a tela sabe qual foi mostrada. */
fun perguntasUrgentes(alvoTipo: TipoDeAlvo, vagaId: String?, chamadaId: String?, temFoto: Boolean): PerguntasUrgentes {
    val existem = buildList {
        if (temFoto) add(ConteudoDenunciado.FOTO_PERFIL)
        if (alvoTipo == TipoDeAlvo.PROFISSIONAL) {
            add(ConteudoDenunciado.TEXTO_PERFIL)
        } else {
            if (vagaId != null) add(ConteudoDenunciado.TEXTO_VAGA)
            if (chamadaId != null) add(ConteudoDenunciado.RECADO_CHAMADA)
        }
        add(ConteudoDenunciado.NOME)
        add(ConteudoDenunciado.NENHUM)
    }
    return PerguntasUrgentes(existem, vagaId)
}

/** Cada motivo tem o seu "quem é", e só o dele vai. */
data class RespostasUrgentes(
    val conteudo: ConteudoDenunciado? = null,
    val papelNoIntimo: PapelDeQuemAvisa? = null,
    val papelNaViolencia: PapelDeQuemAvisa? = null,
    val representacaoNoIntimo: RepresentacaoDeQuemAvisa? = null,
    val representacaoNaViolencia: RepresentacaoDeQuemAvisa? = null,
    val pareceMenor: PareceMenor? = null,
) {
    fun papel(motivo: MotivoDenuncia?): PapelDeQuemAvisa? =
        if (motivo == MotivoDenuncia.CONTEUDO_INTIMO) papelNoIntimo else papelNaViolencia

    fun representacao(motivo: MotivoDenuncia?): RepresentacaoDeQuemAvisa? {
        if (papel(motivo) != PapelDeQuemAvisa.REPRESENTANTE) return null
        return if (motivo == MotivoDenuncia.CONTEUDO_INTIMO) representacaoNoIntimo else representacaoNaViolencia
    }

    /** As obrigatórias sem resposta: com alguma, nada é enviado. */
    fun faltam(motivo: MotivoDenuncia): Set<FaltaNaUrgente> = buildSet {
        if (conteudo == null) add(FaltaNaUrgente.CONTEUDO)
        if (motivo == MotivoDenuncia.CONTEUDO_INTIMO && papel(motivo) == null) add(FaltaNaUrgente.PAPEL)
        if (papel(motivo) == PapelDeQuemAvisa.REPRESENTANTE && representacao(motivo) == null) add(FaltaNaUrgente.REPRESENTACAO)
    }
}

enum class FaltaNaUrgente { CONTEUDO, PAPEL, REPRESENTACAO }

/** O que a tela diz depois de uma denúncia urgente. `null`: faltou algo na resposta, e fica a frase de sempre. */
fun frasesDaUrgente(protocolo: ProtocoloDto, pareceMenor: PareceMenor?): List<String>? {
    val oculto = protocolo.conteudoOculto ?: return null
    val horas = runCatching {
        val minutos = Duration.between(OffsetDateTime.parse(protocolo.criadaEm), OffsetDateTime.parse(protocolo.decidirAte)).toMinutes()
        (minutos / 60.0).roundToLong()
    }.getOrDefault(0L)
    val comPrazo = horas in 1..48
    val menor = pareceMenor == PareceMenor.SIM
    if (!comPrazo && !menor) return null
    fun preencher(frase: String) = frase.replace("{protocolo}", protocolo.protocoloCurto).replace("{horas}", horas.toString())
    if (menor) {
        val situacao = if (oculto) TextosDenunciaUrgente.O_CONTEUDO_SAIU else TextosDenunciaUrgente.A_EQUIPE_JA_SABE
        return listOf(preencher(TextosDenunciaUrgente.COM_SIM).replace("{situacao}", situacao))
    }
    return listOf(
        preencher(if (oculto) TextosDenunciaUrgente.SAIU_DO_AR else TextosDenunciaUrgente.A_EQUIPE_FOI_AVISADA),
        TextosDenunciaUrgente.EM_PERIGO,
    )
}
