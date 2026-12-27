package br.com.frila.feature.perfil

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import br.com.frila.core.dominio.modelo.Dinheiro
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.TurnoDto
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Extrato de remunerações em PDF (RF16/RNF10), desenhado nativamente com
 * [android.graphics.pdf.PdfDocument] — sem bibliotecas terceiras, zero impacto no tamanho do APK.
 *
 * RN09 (Zero Escrow): o extrato é só uma leitura dos valores combinados diretamente entre
 * profissional e estabelecimento. O rodapé deixa isso explícito — o Frila nunca retém, custodia
 * nem intermedia o pagamento.
 *
 * Paginação (achado bloqueante do Shisui, MEDIDO em emulador: acima de ~29 turnos a tabela
 * estourava a página e o rodapé, truncando o extrato em silêncio): [dividirEmPaginas] e
 * [quebrarEmLinhas] são funções puras, sem nenhuma dependência de `android.graphics` — testáveis
 * em JVM comum, diferente do restante desta classe que só funciona com o framework Android real.
 */
object GeradorExtratoPdf {

    // Página A4 a 72 dpi: 595 x 842 pt, margens de 40 pt.
    private const val LARGURA_PAGINA = 595
    private const val ALTURA_PAGINA = 842
    private const val MARGEM = 40f
    private const val LARGURA_UTIL = LARGURA_PAGINA - 2 * MARGEM

    private const val COR_TERRACOTA = 0xFFEA5A36.toInt()
    private const val COR_CAIXA_RESUMO = 0xFFF2F2F0.toInt()
    private const val COR_TEXTO = 0xFF111110.toInt()
    private const val COR_TEXTO_SECUNDARIO = 0xFF5C5B57.toInt()

    private val FUSO_BRASILIA: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val FORMATO_EMISSAO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
    private val FORMATO_LINHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

    private val rotuloStatus = mapOf(
        "cumprida" to "Cumprido",
        "confirmada" to "Agendado",
        "cancelada" to "Cancelado",
    )

    // Geometria fixa do layout, em pontos — usada tanto para desenhar quanto para calcular
    // quantas linhas cabem por página (mesma aritmética dos dois lados, nunca duplicada).
    private const val Y_INICIO_CABECALHO_COMPLETO = MARGEM + 20f + 20f + 16f + 24f // título + meta + emitido + respiro
    private const val PADDING_CAIXA_RESUMO = 16f
    internal const val LARGURA_INTERNA_CAIXA_RESUMO = LARGURA_UTIL - 2 * PADDING_CAIXA_RESUMO
    private const val ALTURA_CAIXA_RESUMO = 90f
    private const val ESPACO_LINHA_EXTRA_SOMA = 18f
    private const val RESPIRO_APOS_CAIXA = 24f
    private const val Y_INICIO_TABELA_PAGINA_1 = Y_INICIO_CABECALHO_COMPLETO + ALTURA_CAIXA_RESUMO + RESPIRO_APOS_CAIXA
    private const val Y_INICIO_CABECALHO_CONTINUACAO = MARGEM + 20f + 16f + 24f // título + "continuação" + respiro
    private const val ALTURA_CABECALHO_TABELA = 22f // linha de títulos de coluna + fio
    private const val ALTURA_LINHA = 18f

    /** Reserva no fim da página para o rodapé: fio + até 3 linhas de aviso + número da página. */
    private const val RESERVA_RODAPE = 80f
    private const val LIMITE_INFERIOR_CONTEUDO = ALTURA_PAGINA - MARGEM - RESERVA_RODAPE

    /** Quantos turnos cabem na tabela da primeira página (depois do cabeçalho e da caixa-resumo). */
    internal val LINHAS_POR_PAGINA_PRIMEIRA: Int =
        ((LIMITE_INFERIOR_CONTEUDO - Y_INICIO_TABELA_PAGINA_1 - ALTURA_CABECALHO_TABELA) / ALTURA_LINHA).toInt()

    /** Quantos turnos cabem nas páginas de continuação (só cabeçalho curto, sem caixa-resumo). */
    internal val LINHAS_POR_PAGINA_CONTINUACAO: Int =
        ((LIMITE_INFERIOR_CONTEUDO - Y_INICIO_CABECALHO_CONTINUACAO - ALTURA_CABECALHO_TABELA) / ALTURA_LINHA).toInt()

    private const val MAX_CARACTERES_POR_LINHA_RODAPE = 90

    /**
     * Fatia [turnos] (já na ordem final de impressão) em páginas: a primeira com
     * [LINHAS_POR_PAGINA_PRIMEIRA] itens (cabeçalho completo + caixa-resumo ocupam espaço), as
     * demais com [LINHAS_POR_PAGINA_CONTINUACAO]. Lista vazia devolve uma página vazia — o
     * extrato sempre tem ao menos a página de cabeçalho/resumo.
     */
    internal fun dividirEmPaginas(
        turnos: List<TurnoDto>,
        linhasPrimeiraPagina: Int = LINHAS_POR_PAGINA_PRIMEIRA,
    ): List<List<TurnoDto>> {
        if (turnos.isEmpty()) return listOf(emptyList())

        val paginas = mutableListOf<List<TurnoDto>>()
        var indice = 0
        var primeiraPagina = true
        while (indice < turnos.size) {
            val tamanho = if (primeiraPagina) linhasPrimeiraPagina else LINHAS_POR_PAGINA_CONTINUACAO
            paginas.add(turnos.subList(indice, minOf(indice + tamanho, turnos.size)))
            indice += tamanho
            primeiraPagina = false
        }
        return paginas
    }

    /**
     * Quebra [texto] em linhas de até [maxCaracteres], sem cortar palavras no meio — nenhuma
     * linha do rodapé estoura a largura útil da página (achado bloqueante do Shisui).
     */
    internal fun quebrarEmLinhas(texto: String, maxCaracteres: Int = MAX_CARACTERES_POR_LINHA_RODAPE): List<String> {
        if (texto.isEmpty()) return emptyList()

        val linhas = mutableListOf<String>()
        val linhaAtual = StringBuilder()
        for (palavra in texto.split(" ")) {
            val candidata = if (linhaAtual.isEmpty()) palavra else "${linhaAtual} $palavra"
            if (candidata.length > maxCaracteres && linhaAtual.isNotEmpty()) {
                linhas.add(linhaAtual.toString())
                linhaAtual.clear()
                linhaAtual.append(palavra)
            } else {
                linhaAtual.clear()
                linhaAtual.append(candidata)
            }
        }
        if (linhaAtual.isNotEmpty()) linhas.add(linhaAtual.toString())
        return linhas
    }

    /**
     * Gera o PDF em [diretorioSaida] (criado se não existir) e devolve o [File] resultante.
     * Nome do arquivo com timestamp para nunca colidir entre exportações (`relatorio_dos_turnos_{ts}.pdf`).
     */
    fun gerar(
        diretorioSaida: File,
        resumo: ResumoFinanceiroPerfil,
        turnos: List<TurnoDto>,
        nomeProfissional: String,
        instanteGeracao: Instant = Instant.now(),
        nomeArquivoPersonalizado: String? = null,
    ): File {
        diretorioSaida.mkdirs()
        val arquivo = File(diretorioSaida, nomeArquivoPersonalizado ?: nomeArquivo(instanteGeracao))

        val ordenados = ordenarTurnosParaExtrato(turnos)
        val pincelNegrito = criarPincelNegritoResumo()
        val linhasSoma = quebrarLinhaSoma(
            texto = linhaSoma(resumo),
            larguraMaxima = LARGURA_INTERNA_CAIXA_RESUMO,
            medir = larguraDoTexto(pincelNegrito),
        )
        val paginas = dividirEmPaginas(ordenados, linhasParaPrimeiraPagina(linhasSoma.size))
        val totalPaginas = paginas.size

        val documento = PdfDocument()
        paginas.forEachIndexed { indice, itensDaPagina ->
            val numeroPagina = indice + 1
            val pagina = documento.startPage(
                PdfDocument.PageInfo.Builder(LARGURA_PAGINA, ALTURA_PAGINA, numeroPagina).create(),
            )
            val tela = pagina.canvas

            val yInicioTabela = if (numeroPagina == 1) {
                val y = desenharCabecalho(tela, nomeProfissional, instanteGeracao)
                desenharCaixaResumo(tela, y, resumo, pincelNegrito, linhasSoma)
            } else {
                desenharCabecalhoContinuacao(tela, numeroPagina)
            }
            desenharTabelaTurnos(tela, yInicioTabela, itensDaPagina)
            desenharRodape(tela, numeroPagina, totalPaginas)

            documento.finishPage(pagina)
        }

        FileOutputStream(arquivo).use { saida -> documento.writeTo(saida) }
        documento.close()

        return arquivo
    }

    /** Nome seguro e sem colisão entre exportações: `relatorio_dos_turnos_{timestamp}.pdf`. */
    fun nomeArquivo(instanteGeracao: Instant): String = "relatorio_dos_turnos_${instanteGeracao.epochSecond}.pdf"

    private fun desenharCabecalho(tela: Canvas, nomeProfissional: String, instanteGeracao: Instant): Float {
        var y = MARGEM

        val pincelFaixa = Paint().apply { color = COR_TERRACOTA }
        tela.drawRect(RectF(0f, 0f, LARGURA_PAGINA.toFloat(), MARGEM / 2), pincelFaixa)

        val pincelTitulo = Paint().apply {
            color = COR_TEXTO
            textSize = 18f
            isFakeBoldText = true
            isAntiAlias = true
        }
        y += 20f
        tela.drawText(TextosRelatorioDosTurnos.TITULO_DO_PDF, MARGEM, y, pincelTitulo)

        val pincelMeta = Paint().apply {
            color = COR_TEXTO_SECUNDARIO
            textSize = 11f
            isAntiAlias = true
        }
        y += 20f
        tela.drawText("Profissional: $nomeProfissional", MARGEM, y, pincelMeta)
        y += 16f
        val emitidoEm = instanteGeracao.atZone(FUSO_BRASILIA).format(FORMATO_EMISSAO)
        tela.drawText("Emitido em: $emitidoEm", MARGEM, y, pincelMeta)

        return y + 24f
    }

    private fun desenharCabecalhoContinuacao(tela: Canvas, numeroPagina: Int): Float {
        var y = MARGEM

        val pincelFaixa = Paint().apply { color = COR_TERRACOTA }
        tela.drawRect(RectF(0f, 0f, LARGURA_PAGINA.toFloat(), MARGEM / 2), pincelFaixa)

        val pincelTitulo = Paint().apply {
            color = COR_TEXTO
            textSize = 14f
            isFakeBoldText = true
            isAntiAlias = true
        }
        y += 20f
        tela.drawText(TextosRelatorioDosTurnos.TITULO_DA_CONTINUACAO, MARGEM, y, pincelTitulo)

        val pincelMeta = Paint().apply { color = COR_TEXTO_SECUNDARIO; textSize = 10f; isAntiAlias = true }
        y += 16f
        tela.drawText("Página $numeroPagina", MARGEM, y, pincelMeta)

        return y + 24f
    }

    internal fun rotuloStatusNoPdf(turno: TurnoDto): String =
        if (turnoCanceladoParaExtrato(turno)) "Cancelado" else (rotuloStatus[turno.estado] ?: (turno.estado ?: "—"))

    internal fun linhaSoma(resumo: ResumoFinanceiroPerfil): String =
        TextosRelatorioDosTurnos.somaComCancelados(resumo.totalGeralFormatado, resumo.turnosCanceladosQtd)

    /**
     * Quebra a linha da soma em até duas linhas quando a largura medida ultrapassa [larguraMaxima] (483 pt internos da caixa).
     * Prefere quebrar no separador ` | ` dos cancelados para não deixar um separador solto.
     */
    internal fun quebrarLinhaSoma(
        texto: String,
        larguraMaxima: Float = LARGURA_INTERNA_CAIXA_RESUMO,
        medir: (String) -> Float,
    ): List<String> {
        if (texto.isEmpty()) return emptyList()
        if (medir(texto) <= larguraMaxima) return listOf(texto)

        val separador = " | "
        val posSeparador = texto.indexOf(separador)
        if (posSeparador > 0) {
            val primeira = texto.substring(0, posSeparador)
            val segunda = texto.substring(posSeparador + separador.length)
            if (medir(primeira) <= larguraMaxima && medir(segunda) <= larguraMaxima) {
                return listOf(primeira, segunda)
            }
        }

        val linhas = mutableListOf<String>()
        val atual = StringBuilder()
        for (palavra in texto.split(" ")) {
            val candidata = if (atual.isEmpty()) palavra else "$atual $palavra"
            if (medir(candidata) > larguraMaxima && atual.isNotEmpty()) {
                linhas.add(atual.toString())
                atual.clear()
                atual.append(palavra)
            } else {
                atual.clear()
                atual.append(candidata)
            }
        }
        if (atual.isNotEmpty()) linhas.add(atual.toString())
        return if (linhas.size <= 2) linhas else listOf(linhas.first(), linhas.drop(1).joinToString(" "))
    }

    private fun criarPincelNegritoResumo(): Paint = Paint().apply {
        color = COR_TEXTO
        textSize = 13f
        isFakeBoldText = true
        isAntiAlias = true
    }

    private fun larguraDoTexto(pincel: Paint): (String) -> Float =
        if (pincel.measureText("M") > 0f) {
            pincel::measureText
        } else {
            { texto -> texto.length * (pincel.textSize * 0.56f) }
        }

    private fun alturaCaixaResumo(qtdLinhasSoma: Int): Float =
        ALTURA_CAIXA_RESUMO + (qtdLinhasSoma - 1).coerceAtLeast(0) * ESPACO_LINHA_EXTRA_SOMA

    private fun linhasParaPrimeiraPagina(qtdLinhasSoma: Int): Int {
        val yInicioTabela = Y_INICIO_CABECALHO_COMPLETO + alturaCaixaResumo(qtdLinhasSoma) + RESPIRO_APOS_CAIXA
        return ((LIMITE_INFERIOR_CONTEUDO - yInicioTabela - ALTURA_CABECALHO_TABELA) / ALTURA_LINHA).toInt()
    }

    private fun desenharCaixaResumo(
        tela: Canvas,
        yInicial: Float,
        resumo: ResumoFinanceiroPerfil,
        pincelNegrito: Paint,
        linhasSoma: List<String>,
    ): Float {
        val alturaCaixa = alturaCaixaResumo(linhasSoma.size)
        val pincelFundo = Paint().apply { color = COR_CAIXA_RESUMO; isAntiAlias = true }
        tela.drawRoundRect(
            RectF(MARGEM, yInicial, MARGEM + LARGURA_UTIL, yInicial + alturaCaixa),
            8f,
            8f,
            pincelFundo,
        )

        val pincelTexto = Paint().apply { color = COR_TEXTO; textSize = 12f; isAntiAlias = true }

        var y = yInicial + 24f
        tela.drawText(
            TextosRelatorioDosTurnos.cumpridos(resumo.totalConcluidoFormatado, resumo.turnosCumpridosQtd),
            MARGEM + PADDING_CAIXA_RESUMO,
            y,
            pincelTexto,
        )
        y += 22f
        tela.drawText(
            TextosRelatorioDosTurnos.agendados(resumo.totalPendenteFormatado, resumo.turnosAgendadosQtd),
            MARGEM + PADDING_CAIXA_RESUMO,
            y,
            pincelTexto,
        )
        y += 24f
        linhasSoma.forEachIndexed { indice, linha ->
            if (indice > 0) y += ESPACO_LINHA_EXTRA_SOMA
            tela.drawText(linha, MARGEM + PADDING_CAIXA_RESUMO, y, pincelNegrito)
        }

        return yInicial + alturaCaixa + RESPIRO_APOS_CAIXA
    }

    private fun desenharTabelaTurnos(tela: Canvas, yInicial: Float, turnos: List<TurnoDto>) {
        val pincelCabecalho = Paint().apply {
            color = COR_TEXTO
            textSize = 11f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val pincelLinha = Paint().apply { color = COR_TEXTO; textSize = 10f; isAntiAlias = true }
        val pincelFio = Paint().apply { color = Color.LTGRAY; strokeWidth = 1f }

        val colData = MARGEM
        val colFuncao = MARGEM + 100f
        val colEstabelecimento = MARGEM + 190f
        val colStatus = MARGEM + 330f
        val colValor = MARGEM + 410f

        var y = yInicial
        tela.drawText("Data/Horário", colData, y, pincelCabecalho)
        tela.drawText("Função", colFuncao, y, pincelCabecalho)
        tela.drawText("Estabelecimento", colEstabelecimento, y, pincelCabecalho)
        tela.drawText("Status", colStatus, y, pincelCabecalho)
        tela.drawText(TextosRelatorioDosTurnos.COLUNA_VALOR, colValor, y, pincelCabecalho)
        y += 6f
        tela.drawLine(MARGEM, y, MARGEM + LARGURA_UTIL, y, pincelFio)
        y += 16f

        for (turno in turnos) {
            val dataFormatada = runCatching {
                instanteDoServidor(turno.vaga.inicioEm).atZone(FUSO_BRASILIA).format(FORMATO_LINHA)
            }.getOrDefault(turno.vaga.inicioEm)

            tela.drawText(dataFormatada, colData, y, pincelLinha)
            tela.drawText(turno.vaga.funcao, colFuncao, y, pincelLinha)
            tela.drawText(turno.contraparte.nome, colEstabelecimento, y, pincelLinha)
            tela.drawText(rotuloStatusNoPdf(turno), colStatus, y, pincelLinha)
            tela.drawText(Dinheiro(turno.valorAcordadoCentavos).formatado(), colValor, y, pincelLinha)
            y += ALTURA_LINHA
        }
    }

    private fun desenharRodape(tela: Canvas, numeroPagina: Int, totalPaginas: Int) {
        val pincelRodape = Paint().apply { color = COR_TEXTO_SECUNDARIO; textSize = 9f; isAntiAlias = true }
        val pincelFio = Paint().apply { color = Color.LTGRAY; strokeWidth = 1f }

        val yFio = ALTURA_PAGINA - MARGEM - RESERVA_RODAPE + 20f
        tela.drawLine(MARGEM, yFio, MARGEM + LARGURA_UTIL, yFio, pincelFio)

        var y = yFio + 14f
        for (linha in quebrarEmLinhas(TextosRelatorioDosTurnos.AVISO_DO_RODAPE)) {
            tela.drawText(linha, MARGEM, y, pincelRodape)
            y += 12f
        }
        tela.drawText("Página $numeroPagina de $totalPaginas", MARGEM, y, pincelRodape)
    }
}
