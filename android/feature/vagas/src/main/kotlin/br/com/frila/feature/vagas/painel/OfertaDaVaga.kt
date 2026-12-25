package br.com.frila.feature.vagas.painel

import br.com.frila.core.rede.VagaNoPainelDto
import java.time.Duration
import java.time.Instant

/**
 * A vaga ainda está aberta no servidor, mas nenhum profissional consegue mais o lugar vazio? A mesma regra da web: vale o número de
 * lugares em oferta que o servidor manda (0.2.138); sem ele, a leitura local. A vaga que só existe por chamada não entra: ela nunca
 * foi oferecida a todos.
 */
internal fun VagaNoPainelDto.foraDeOferta(inicio: Instant?, fim: Instant?, ocupadas: Int, agora: Instant): Boolean {
    if (inicio == null || fim == null) return false
    // Encerrado o turno de quem não veio, sem reabrir o lugar, o servidor deixa a vaga sem ninguém como preenchida até o fim.
    if (estado == "preenchida") return ocupadas == 0 && !agora.isBefore(inicio)
    if (estado != "publicada" || vaga.origem == "chamada_direta") return false
    return posicoesAbertas?.let { it == 0 } ?: !aindaOferecidaPeloRelogio(inicio, fim, agora)
}

/**
 * Lugar comum é oferecido até o início; o reaberto por atraso, até 1 hora antes do fim. O painel antigo diz que houve reabertura, e não
 * qual lugar: na dúvida, a vaga conta como oferecida.
 */
private fun VagaNoPainelDto.aindaOferecidaPeloRelogio(inicio: Instant, fim: Instant, agora: Instant): Boolean {
    if (posicoes.none { it.estado == "aberta" }) return false
    val reaberta = posicoes.any { it.cancelamento?.causa == "reabertura_por_atraso" }
    val limite = if (reaberta) maxOf(inicio, fim.minus(Duration.ofHours(1))) else inicio
    return agora.isBefore(limite)
}

/** O que dizer do que não é mais oferecido: a vaga inteira, ou só os lugares vazios quando há gente confirmada. */
internal fun fraseForaDeOferta(foraDeOferta: Boolean, ocupadas: Int, total: Int): String? = when {
    !foraDeOferta -> null
    ocupadas == 0 -> TextosMinhasVagas.VAGA_FORA_DE_OFERTA
    total - ocupadas == 1 -> TextosMinhasVagas.LUGAR_FORA_DE_OFERTA
    total > ocupadas -> TextosMinhasVagas.LUGARES_FORA_DE_OFERTA
    else -> null
}
