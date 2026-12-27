package br.com.frila.feature.perfil

import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.TurnoDto
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** Mesma regra do servidor (`p.estado = 'cancelada'`): CSV, PDF e contagem concordam mesmo se `cancelamento` vier preenchido em outro estado. */
internal fun turnoCanceladoParaExtrato(turno: TurnoDto): Boolean = turno.estado == "cancelada"

/** Mesma ordem do servidor (`20260930120000_exportar_turnos.sql:95, 124`): início crescente e, no empate, id crescente. */
internal fun ordenarTurnosParaExtrato(turnos: List<TurnoDto>): List<TurnoDto> =
    turnos.sortedWith(
        compareBy<TurnoDto>(
            { runCatching { instanteDoServidor(it.vaga.inicioEm) }.getOrNull() },
            { it.id },
        ),
    )

/**
 * Geração de extrato de turnos em CSV gerado localmente no dispositivo (Item #32 da Paridade, Lote C).
 * Alinhado à Edge Function `/exportar-turnos` (backend #890):
 * `Data,Função,Início Previsto,Fim Previsto,Checkin,Checkout,Valor Acordado,Contraparte,Status`
 * com BOM UTF-8 (`\uFEFF`), quebras `\r\n`, datas `dd/MM/yyyy` no fuso de Brasília e ausência `-`.
 */
object GeradorExtratoCsv {

    internal const val BOM_UTF8 = "\uFEFF"
    internal const val CABECALHO =
        "Data,Função,Início Previsto,Fim Previsto,Checkin,Checkout,Valor Acordado,Contraparte,Status"

    private val FUSO_BRASILIA: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val FORMATO_DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val FORMATO_HORA = DateTimeFormatter.ofPattern("HH:mm")

    fun gerar(
        diretorioSaida: File,
        turnos: List<TurnoDto>,
        nomeArquivo: String,
    ): File {
        diretorioSaida.mkdirs()
        val arquivo = File(diretorioSaida, nomeArquivo)
        val linhas = mutableListOf(CABECALHO)

        val ordenados = ordenarTurnosParaExtrato(turnos)

        for (t in ordenados) {
            val dataFmt = formatarDataLocal(t.vaga.inicioEm)
            val inicioFmt = formatarHoraLocal(t.vaga.inicioEm)
            val fimFmt = formatarHoraLocal(t.vaga.fimEm)
            val checkinFmt = formatarHoraLocal(t.checkinEm)
            val checkoutFmt = formatarHoraLocal(t.checkoutEm)
            val valorFmt = formatarCentavosReais(t.valorAcordadoCentavos)
            val statusFmt = situacaoDoTurno(t)

            linhas.add(
                listOf(
                    escaparCsv(dataFmt),
                    escaparCsv(t.vaga.funcao),
                    escaparCsv(inicioFmt),
                    escaparCsv(fimFmt),
                    escaparCsv(checkinFmt),
                    escaparCsv(checkoutFmt),
                    escaparCsv(valorFmt),
                    escaparCsv(t.contraparte.nome),
                    escaparCsv(statusFmt),
                ).joinToString(","),
            )
        }

        arquivo.writeText(BOM_UTF8 + linhas.joinToString("\r\n"), Charsets.UTF_8)
        return arquivo
    }

    internal fun formatarDataLocal(dataIso: String?): String {
        if (dataIso.isNullOrBlank()) return "-"
        return runCatching {
            instanteDoServidor(dataIso).atZone(FUSO_BRASILIA).format(FORMATO_DATA)
        }.getOrDefault("-")
    }

    internal fun formatarHoraLocal(dataIso: String?): String {
        if (dataIso.isNullOrBlank()) return "-"
        return runCatching {
            instanteDoServidor(dataIso).atZone(FUSO_BRASILIA).format(FORMATO_HORA)
        }.getOrDefault("-")
    }

    internal fun formatarCentavosReais(centavos: Long): String {
        val sinal = if (centavos < 0) "-" else ""
        val total = abs(centavos)
        val inteiros = total / 100
        val fracao = total % 100
        return "${sinal}R$ $inteiros,${fracao.toString().padStart(2, '0')}"
    }

    internal fun situacaoDoTurno(turno: TurnoDto): String = when {
        turnoCanceladoParaExtrato(turno) -> "Cancelado"
        turno.verificacao == "verificado" -> "Verificado"
        turno.verificacao == "nao_verificado" -> "Não verificado"
        else -> "Pendente"
    }

    /**
     * Mesma regra do backend (`exportar-turnos/index.ts`, `neutralizarFormulaCsv` e `escaparCelulaCsv`): texto que começa
     * com um caractere de fórmula ganha um apóstrofo na frente (OWASP CSV Injection, CWE-1236), menos os marcadores de
     * ausência `-` e `--`; o campo vai entre aspas, com as aspas internas dobradas, quando tem vírgula, aspas, `\n` ou `\r`.
     */
    internal fun escaparCsv(valor: String): String {
        if (valor.isEmpty()) return ""
        val texto = if (valor != "-" && valor != "--" && valor.first() in CARACTERES_FORMULA_INICIO) "'$valor" else valor
        return if (CARACTERES_QUE_PEDEM_ASPAS.any { it in texto }) {
            "\"${texto.replace("\"", "\"\"")}\""
        } else {
            texto
        }
    }

    private val CARACTERES_FORMULA_INICIO = setOf('=', '+', '-', '@', '\t', '\r')
    private val CARACTERES_QUE_PEDEM_ASPAS = listOf(',', '"', '\n', '\r')
}
