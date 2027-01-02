package br.com.frila.feature.turnos

/** O que um registro de presença faz: de cada tipo, um por turno de cada vez. */
enum class AcaoDePresenca { CHEGADA, SAIDA, CODIGO }

/** Os registros de presença em andamento na sessão. Ainda não segura nada. */
class RegistrosEmAndamento {
    fun pegar(turnoId: String, acao: AcaoDePresenca, dono: Any): Boolean = true
    fun limpar() = Unit
}
