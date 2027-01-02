package br.com.frila.feature.turnos

import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.ResultadoRegistroDto
import java.time.Instant

/** O que um registro de presença faz: de cada tipo, um por turno de cada vez. */
enum class AcaoDePresenca { CHEGADA, SAIDA, CODIGO }

/** Os registros de presença da sessão. Ainda não segura nem guarda nada. */
class RegistrosEmAndamento {
    /** [deNovo]: é a chegada de novo, que vale com a presença ainda pendente. */
    fun pegar(turnoId: String, acao: AcaoDePresenca, dono: Any, deNovo: Boolean = false): Boolean = true

    fun entrouNaFila(acao: AcaoPendente) = Unit

    fun aceitaPelaFila(acao: AcaoPendente, resultado: ResultadoRegistroDto? = null, codigoLiberadoEm: Instant? = null) = Unit

    fun recusadaPelaFila(acao: AcaoPendente) = Unit

    /** Para o `ServicoTurnos`: o que o servidor lê entra na sessão. */
    fun leitura(): (List<br.com.frila.core.rede.TurnoDto>) -> Unit = {}

    fun limpar() = Unit
}
