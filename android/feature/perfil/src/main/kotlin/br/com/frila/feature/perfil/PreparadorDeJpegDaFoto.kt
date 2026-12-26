package br.com.frila.feature.perfil

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Recorte quadrado 1:1 escolhido na tela (paridade com `RecorteQuadrado` do iOS em `FotoDePerfilNoAparelho.swift`):
 * [zoom] de 1 (lado menor inteiro) até 8 e deslocamentos normalizados em `[-1, 1]` relativos à folga de cada eixo.
 */
data class RecorteQuadradoDaFoto(
    val zoom: Double = 1.0,
    val deslocamentoX: Double = 0.0,
    val deslocamentoY: Double = 0.0,
) {
    val zoomLimitado: Double = if (zoom.isFinite()) zoom.coerceIn(1.0, 8.0) else 1.0
    val dxLimitado: Double = if (deslocamentoX.isFinite()) deslocamentoX.coerceIn(-1.0, 1.0) else 0.0
    val dyLimitado: Double = if (deslocamentoY.isFinite()) deslocamentoY.coerceIn(-1.0, 1.0) else 0.0

    data class Retangulo(val x: Int, val y: Int, val lado: Int)

    /** O quadrado em pixels dentro da imagem, ou `null` se a imagem não tiver área. */
    fun retangulo(larguraDaImagem: Int, alturaDaImagem: Int): Retangulo? {
        if (larguraDaImagem <= 0 || alturaDaImagem <= 0) return null
        val lado = floor(minOf(larguraDaImagem, alturaDaImagem) / zoomLimitado).toInt()
        if (lado < 1) return null
        val folgaX = (larguraDaImagem - lado) / 2.0
        val folgaY = (alturaDaImagem - lado) / 2.0
        val x = (folgaX + dxLimitado * folgaX).roundToInt().coerceIn(0, larguraDaImagem - lado)
        val y = (folgaY + dyLimitado * folgaY).roundToInt().coerceIn(0, alturaDaImagem - lado)
        return Retangulo(x = x, y = y, lado = lado)
    }

    companion object {
        val CENTRALIZADO = RecorteQuadradoDaFoto()
    }
}

/**
 * Transformação e limites por eixo compartilhados entre a prévia ("Ajustar a foto") e o recorte real do JPEG
 * (paridade com `TelaRecorteDeFoto.escalaBase/limites/recorteAtual` do iOS em `SecaoFotoDePerfil.swift`).
 * Garante que imagens retangulares (paisagem ou retrato) em qualquer zoom/arrasto enviem exatamente os pixels visíveis no quadro.
 */
object GeometriaDoRecorte {
    data class DimensoesDesenhadas(val largura: Double, val altura: Double)
    data class LimitesPorEixo(val maxX: Double, val maxY: Double)

    /** Escala em que o lado menor da imagem preenche o quadrado de lado [ladoQuadro]. */
    fun escalaBase(larguraImagem: Int, alturaImagem: Int, ladoQuadro: Double): Double {
        val menor = minOf(larguraImagem, alturaImagem)
        if (menor <= 0 || ladoQuadro <= 0.0) return 1.0
        return ladoQuadro / menor.toDouble()
    }

    /** Tamanho da imagem desenhada no quadro no dado [zoom]. */
    fun dimensoesDesenhadas(larguraImagem: Int, alturaImagem: Int, ladoQuadro: Double, zoom: Double): DimensoesDesenhadas {
        val zoomSeguro = if (zoom.isFinite()) zoom.coerceIn(1.0, 8.0) else 1.0
        val escala = escalaBase(larguraImagem, alturaImagem, ladoQuadro) * zoomSeguro
        return DimensoesDesenhadas(largura = larguraImagem * escala, altura = alturaImagem * escala)
    }

    /** Quanto a imagem desenhada pode andar em cada eixo (em px do quadro) sem deixar o quadrado vazio. */
    fun limites(larguraImagem: Int, alturaImagem: Int, ladoQuadro: Double, zoom: Double): LimitesPorEixo {
        if (larguraImagem <= 0 || alturaImagem <= 0 || ladoQuadro <= 0.0) return LimitesPorEixo(0.0, 0.0)
        val dim = dimensoesDesenhadas(larguraImagem, alturaImagem, ladoQuadro, zoom)
        return LimitesPorEixo(
            maxX = ((dim.largura - ladoQuadro) / 2.0).coerceAtLeast(0.0),
            maxY = ((dim.altura - ladoQuadro) / 2.0).coerceAtLeast(0.0),
        )
    }

    /** Limita o deslocamento de tela `(tx, ty)` dentro dos limites do eixo no [zoom] atual (usado no arrasto e ao afastar). */
    fun limitarDeslocamento(
        tx: Double,
        ty: Double,
        larguraImagem: Int,
        alturaImagem: Int,
        ladoQuadro: Double,
        zoom: Double,
    ): Pair<Double, Double> {
        val lim = limites(larguraImagem, alturaImagem, ladoQuadro, zoom)
        val x = if (tx.isFinite()) tx.coerceIn(-lim.maxX, lim.maxX) else 0.0
        val y = if (ty.isFinite()) ty.coerceIn(-lim.maxY, lim.maxY) else 0.0
        return x to y
    }

    /**
     * Converte o deslocamento de tela `(tx, ty)` no quadro de lado [ladoQuadro] em [RecorteQuadradoDaFoto].
     * Arrastar a imagem para a esquerda (`tx < 0`) mostra a borda direita (`deslocamentoX > 0`).
     */
    fun recorteDeDeslocamento(
        tx: Double,
        ty: Double,
        larguraImagem: Int,
        alturaImagem: Int,
        ladoQuadro: Double,
        zoom: Double,
    ): RecorteQuadradoDaFoto {
        if (larguraImagem <= 0 || alturaImagem <= 0 || ladoQuadro <= 0.0) {
            return RecorteQuadradoDaFoto(zoom = zoom)
        }
        val lim = limites(larguraImagem, alturaImagem, ladoQuadro, zoom)
        val (xLimitado, yLimitado) = limitarDeslocamento(tx, ty, larguraImagem, alturaImagem, ladoQuadro, zoom)
        val dx = if (lim.maxX > 0.0) -xLimitado / lim.maxX else 0.0
        val dy = if (lim.maxY > 0.0) -yLimitado / lim.maxY else 0.0
        return RecorteQuadradoDaFoto(zoom = zoom, deslocamentoX = dx, deslocamentoY = dy)
    }
}

/** As regras do JPEG que sobe (contrato 0.2.54): sem EXIF, lado maior até 1600 px e até 5 MB. A parte pura; a do Android vem no [PreparadorDeJpegDoAparelho]. */
object PreparadorDeJpegDaFoto {
    const val LADO_MAXIMO_PX = 1600
    const val TAMANHO_MAXIMO_BYTES = 5 * 1024 * 1024
    val QUALIDADES = listOf(90, 80, 70, 60, 50, 40)

    data class Medidas(val largura: Int, val altura: Int)

    /** Reduz mantendo a proporção até o lado maior caber em [ladoMaximo]; nunca amplia e nunca devolve zero. */
    fun medidasFinais(largura: Int, altura: Int, ladoMaximo: Int = LADO_MAXIMO_PX): Medidas {
        val maior = maxOf(largura, altura)
        if (maior <= ladoMaximo) return Medidas(largura, altura)
        val escala = ladoMaximo.toDouble() / maior
        return Medidas((largura * escala).roundToInt().coerceAtLeast(1), (altura * escala).roundToInt().coerceAtLeast(1))
    }

    /** A primeira qualidade (da maior para a menor) em que [comprimir] cabe em [limite] bytes, ou `null` se nenhuma couber. */
    fun comprimirAteCaber(limite: Int = TAMANHO_MAXIMO_BYTES, comprimir: (qualidade: Int) -> ByteArray): ByteArray? {
        for (qualidade in QUALIDADES) {
            val bytes = comprimir(qualidade)
            if (bytes.size <= limite) return bytes
        }
        return null
    }
}

/**
 * Lê a foto escolhida (uma referência do seletor de fotos do sistema), aplica o recorte quadrado 1:1 e devolve o JPEG que sobe:
 * o `ImageDecoder` já aplica a orientação do EXIF, e o `Bitmap.compress` não grava EXIF, então o resultado sai upright e sem metadados
 * (localização, aparelho, data). Lado maior até 1600 px e até 5 MB.
 * Lança se a foto não abrir ou não couber nos 5 MB (o ViewModel mostra "não conseguimos abrir essa foto"). Não roda em teste de JVM: provado no aparelho.
 */
class PreparadorDeJpegDoAparelho(private val contexto: Context) {
    suspend fun preparar(
        referencia: String,
        recorte: RecorteQuadradoDaFoto = RecorteQuadradoDaFoto.CENTRALIZADO,
    ): ByteArray = withContext(Dispatchers.IO) {
        val origem = ImageDecoder.createSource(contexto.contentResolver, Uri.parse(referencia))
        val lida = ImageDecoder.decodeBitmap(origem) { decoder, info, _ ->
            // Se houver zoom > 1, preserva resolução suficiente para o recorte não perder nitidez antes de reduzir a 1600 px.
            val tetoLeitura = (PreparadorDeJpegDaFoto.LADO_MAXIMO_PX * recorte.zoomLimitado).roundToInt()
                .coerceAtMost(maxOf(info.size.width, info.size.height))
                .coerceAtLeast(PreparadorDeJpegDaFoto.LADO_MAXIMO_PX)
            val medidas = PreparadorDeJpegDaFoto.medidasFinais(info.size.width, info.size.height, ladoMaximo = tetoLeitura)
            decoder.setTargetSize(medidas.largura, medidas.altura)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val recortada = try {
            val rect = recorte.retangulo(lida.width, lida.height) ?: error("imagem sem área")
            if (rect.x == 0 && rect.y == 0 && rect.lado == lida.width && rect.lado == lida.height) {
                lida
            } else {
                Bitmap.createBitmap(lida, rect.x, rect.y, rect.lado, rect.lado).also { if (it !== lida) lida.recycle() }
            }
        } catch (erro: Throwable) {
            lida.recycle()
            throw erro
        }
        val medidas = PreparadorDeJpegDaFoto.medidasFinais(recortada.width, recortada.height)
        val bitmap = if (medidas.largura != recortada.width || medidas.altura != recortada.height) {
            Bitmap.createScaledBitmap(recortada, medidas.largura, medidas.altura, true).also { if (it !== recortada) recortada.recycle() }
        } else {
            recortada
        }
        try {
            PreparadorDeJpegDaFoto.comprimirAteCaber { qualidade ->
                ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, qualidade, it) }.toByteArray()
            } ?: error("foto grande demais")
        } finally {
            bitmap.recycle()
        }
    }
}
