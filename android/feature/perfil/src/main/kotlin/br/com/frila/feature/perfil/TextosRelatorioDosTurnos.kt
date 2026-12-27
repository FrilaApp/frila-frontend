package br.com.frila.feature.perfil

/**
 * Textos do relatório dos turnos: o PDF, o compartilhamento e o bloco do perfil. O nome é o da web ("Relatório dos turnos").
 * O valor é o combinado entre a casa e o profissional, pago direto entre eles (Termos, seção 6): nada aqui pode sugerir que o
 * dinheiro passa pelo Frila.
 */
object TextosRelatorioDosTurnos {
    const val TITULO_DO_PDF = "FRILA — Relatório dos turnos"
    const val TITULO_DA_CONTINUACAO = "FRILA — Relatório dos turnos (continuação)"
    const val AVISO_DO_RODAPE =
        "O valor é o combinado entre a casa e o profissional, pago direto entre eles. O Frila não recebe, não repassa e não garante esse valor."
    const val COLUNA_VALOR = "Valor combinado"

    const val ASSUNTO = "Relatório dos turnos no Frila"
    const val COMPARTILHAR = "Compartilhar o relatório dos turnos"

    const val BLOCO_TITULO = "Valores combinados"
    const val BLOCO_EXPLICACAO = "Combinados e pagos direto entre você e a casa."
    const val EXPORTAR = "Exportar o relatório dos turnos"

    fun cumpridos(valor: String, quantos: Int) = "Turnos cumpridos: $valor (${turnos(quantos)})"
    fun agendados(valor: String, quantos: Int) = "Turnos agendados: $valor (${turnos(quantos)})"
    fun soma(valor: String) = "Soma dos valores combinados: $valor"

    fun somaComCancelados(valor: String, cancelados: Int): String {
        if (cancelados <= 0) return soma(valor)
        val rotulo = if (cancelados == 1) "1 cancelado, fora do valor" else "$cancelados cancelados, fora do valor"
        return "${soma(valor)} | $rotulo"
    }

    private fun turnos(quantos: Int) = if (quantos == 1) "1 turno" else "$quantos turnos"
}
