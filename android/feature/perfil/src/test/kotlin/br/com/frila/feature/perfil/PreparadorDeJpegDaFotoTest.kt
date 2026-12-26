package br.com.frila.feature.perfil

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** L1-3b: o JPEG que sobe tem o lado maior até 1600 px e até 5 MB (contrato 0.2.54). A leitura e a orientação do Android são provadas no aparelho. */
class PreparadorDeJpegDaFotoTest {

    @Test
    fun `foto maior que 1600 px reduz mantendo a proporcao`() {
        assertEquals(PreparadorDeJpegDaFoto.Medidas(1600, 1067), PreparadorDeJpegDaFoto.medidasFinais(3000, 2000))
        assertEquals(PreparadorDeJpegDaFoto.Medidas(1067, 1600), PreparadorDeJpegDaFoto.medidasFinais(2000, 3000))
    }

    @Test
    fun `foto que ja cabe nao e ampliada nem alterada`() {
        assertEquals(PreparadorDeJpegDaFoto.Medidas(800, 600), PreparadorDeJpegDaFoto.medidasFinais(800, 600))
        assertEquals(PreparadorDeJpegDaFoto.Medidas(1600, 1200), PreparadorDeJpegDaFoto.medidasFinais(1600, 1200))
    }

    @Test
    fun `nunca devolve lado zero, nem em foto muito comprida`() {
        assertEquals(PreparadorDeJpegDaFoto.Medidas(1600, 1), PreparadorDeJpegDaFoto.medidasFinais(40_000, 10))
    }

    @Test
    fun `fica com a primeira qualidade que cabe nos 5 MB`() {
        val tentadas = mutableListOf<Int>()
        val resultado = PreparadorDeJpegDaFoto.comprimirAteCaber(limite = 1000) { qualidade ->
            tentadas += qualidade
            ByteArray(if (qualidade > 70) 5000 else 900)
        }
        assertEquals(listOf(90, 80, 70), tentadas)
        assertEquals(900, resultado!!.size)
    }

    // ---- 96u6Q0Cp: o limite é inclusivo, como o iOS (PreparadorDeFotoDoSistema.swift) ----

    @Test
    fun `exatamente o limite cabe, ja na primeira qualidade`() {
        val tentadas = mutableListOf<Int>()
        val resultado = PreparadorDeJpegDaFoto.comprimirAteCaber(limite = 1000) { qualidade ->
            tentadas += qualidade
            ByteArray(1000)
        }
        assertEquals(1000, resultado?.size)
        assertEquals(listOf(90), tentadas)
    }

    @Test
    fun `um byte acima do limite em todas as qualidades tenta as seis e devolve nulo`() {
        val tentadas = mutableListOf<Int>()
        val resultado = PreparadorDeJpegDaFoto.comprimirAteCaber(limite = 1000) { qualidade ->
            tentadas += qualidade
            ByteArray(1001)
        }
        assertNull(resultado)
        assertEquals(PreparadorDeJpegDaFoto.QUALIDADES, tentadas)
    }

    @Test
    fun `um byte acima na primeira e exatamente o limite na segunda fica com a segunda`() {
        val resultado = PreparadorDeJpegDaFoto.comprimirAteCaber(limite = 1000) { qualidade ->
            ByteArray(if (qualidade == 90) 1001 else 1000)
        }
        assertEquals(1000, resultado?.size)
    }

    @Test
    fun `se nenhuma qualidade couber, devolve nulo`() {
        assertNull(PreparadorDeJpegDaFoto.comprimirAteCaber(limite = 10) { ByteArray(100) })
    }

    @Test
    fun `o limite e o do contrato e a primeira tentativa ja serve quando cabe`() {
        assertEquals(5 * 1024 * 1024, PreparadorDeJpegDaFoto.TAMANHO_MAXIMO_BYTES)
        assertEquals(1600, PreparadorDeJpegDaFoto.LADO_MAXIMO_PX)
        val unico = byteArrayOf(1, 2, 3)
        assertArrayEquals(unico, PreparadorDeJpegDaFoto.comprimirAteCaber { unico })
    }

    // ---- UdW2cdnZ: recorte quadrado 1:1 (paridade com RecorteQuadrado do iOS) ----

    @Test
    fun `recorte centralizado pega o quadrado do lado menor no meio da foto`() {
        assertEquals(
            RecorteQuadradoDaFoto.Retangulo(x = 500, y = 0, lado = 1000),
            RecorteQuadradoDaFoto.CENTRALIZADO.retangulo(2000, 1000),
        )
        assertEquals(
            RecorteQuadradoDaFoto.Retangulo(x = 0, y = 500, lado = 1000),
            RecorteQuadradoDaFoto.CENTRALIZADO.retangulo(1000, 2000),
        )
    }

    @Test
    fun `recorte com zoom e deslocamento desloca dentro dos limites da imagem`() {
        val recorte = RecorteQuadradoDaFoto(zoom = 2.0, deslocamentoX = 1.0, deslocamentoY = -1.0)
        assertEquals(
            RecorteQuadradoDaFoto.Retangulo(x = 1500, y = 0, lado = 500),
            recorte.retangulo(2000, 1000),
        )
    }

    @Test
    fun `recorte limita valores fora da faixa ou nao finitos e devolve nulo sem area`() {
        val recorte = RecorteQuadradoDaFoto(zoom = Double.NaN, deslocamentoX = 5.0, deslocamentoY = -5.0)
        assertEquals(1.0, recorte.zoomLimitado)
        assertEquals(1.0, recorte.dxLimitado)
        assertEquals(-1.0, recorte.dyLimitado)
        assertNull(recorte.retangulo(0, 100))
        assertNull(recorte.retangulo(100, -1))
    }

    @Test
    fun `previa e JPEG usam os mesmos limites por eixo em paisagem 2000x1000 com zoom 2 e arrasto extremo`() {
        val ladoQuadro = 300.0
        val lim = GeometriaDoRecorte.limites(2000, 1000, ladoQuadro, zoom = 2.0)
        // escalaBase = 0.3 -> desenhada 1200x600 -> folga X = 450, folga Y = 150
        assertEquals(450.0, lim.maxX, 0.001)
        assertEquals(150.0, lim.maxY, 0.001)

        // Arrasto extremo para esquerda/baixo (tx=-9999, ty=+9999) limita exatamente nas bordas da imagem
        val recorte = GeometriaDoRecorte.recorteDeDeslocamento(-9999.0, 9999.0, 2000, 1000, ladoQuadro, zoom = 2.0)
        assertEquals(RecorteQuadradoDaFoto(zoom = 2.0, deslocamentoX = 1.0, deslocamentoY = -1.0), recorte)
        // JPEG corta exatamente o canto superior direito [1500..2000, 0..500]
        assertEquals(RecorteQuadradoDaFoto.Retangulo(x = 1500, y = 0, lado = 500), recorte.retangulo(2000, 1000))

        // Arrasto intermediario (-150px em X, que seria -1.0 na formula quadrada antiga) deve dar dx = 150/450 = 1/3, nao 1.0!
        val recorteIntermediario = GeometriaDoRecorte.recorteDeDeslocamento(-150.0, 0.0, 2000, 1000, ladoQuadro, zoom = 2.0)
        assertEquals(1.0 / 3.0, recorteIntermediario.dxLimitado, 0.001)
        assertEquals(RecorteQuadradoDaFoto.Retangulo(x = 1000, y = 250, lado = 500), recorteIntermediario.retangulo(2000, 1000))
    }

    @Test
    fun `afastar recalcula limites por eixo em paisagem e retrato sem deixar borda vazia`() {
        val ladoQuadro = 300.0
        // Paisagem 2000x1000 em zoom 2 no extremo (-450, +150), afastando para zoom 1.5 (limites 300, 75) e zoom 1.0 (limites 150, 0)
        val (x15, y15) = GeometriaDoRecorte.limitarDeslocamento(-450.0, 150.0, 2000, 1000, ladoQuadro, zoom = 1.5)
        assertEquals(-300.0, x15, 0.001)
        assertEquals(75.0, y15, 0.001)
        val (x10, y10) = GeometriaDoRecorte.limitarDeslocamento(x15, y15, 2000, 1000, ladoQuadro, zoom = 1.0)
        assertEquals(-150.0, x10, 0.001)
        assertEquals(0.0, y10, 0.001)
        assertEquals(
            RecorteQuadradoDaFoto.Retangulo(x = 1000, y = 0, lado = 1000),
            GeometriaDoRecorte.recorteDeDeslocamento(x10, y10, 2000, 1000, ladoQuadro, zoom = 1.0).retangulo(2000, 1000),
        )

        // Retrato 1000x2000 em zoom 1.0: X nao anda (0), Y anda 150px
        val limRetrato = GeometriaDoRecorte.limites(1000, 2000, ladoQuadro, zoom = 1.0)
        assertEquals(0.0, limRetrato.maxX, 0.001)
        assertEquals(150.0, limRetrato.maxY, 0.001)
        val recRetrato = GeometriaDoRecorte.recorteDeDeslocamento(999.0, -999.0, 1000, 2000, ladoQuadro, zoom = 1.0)
        assertEquals(RecorteQuadradoDaFoto.Retangulo(x = 0, y = 1000, lado = 1000), recRetrato.retangulo(1000, 2000))
    }

    // ---- Orçamento de memória (pior caso 8 B/px + pico de recorte/escala) e tratamento recuperável de OOM ----

    @Test
    fun `entrada grande com zoom alto respeita orcamento em 8 B por pixel, limita recorte a pelo menos 256 px e respeita pico`() {
        val recorteZoomAlto = RecorteQuadradoDaFoto(zoom = 8.0, deslocamentoX = 0.5, deslocamentoY = -0.5)
        val medidas = PreparadorDeJpegDaFoto.medidasDeLeitura(
            largura = 16_320,
            altura = 12_240,
            recorte = recorteZoomAlto,
        )
        assertNotNull(medidas)
        medidas!!
        assertEquals(8L, PreparadorDeJpegDaFoto.BYTES_POR_PIXEL_PIOR_CASO)
        assertTrue(medidas.pixels <= PreparadorDeJpegDaFoto.ORCAMENTO_MAXIMO_PIXELS_DECODIFICACAO)
        assertTrue(medidas.bytesEstimadosPiorCaso <= PreparadorDeJpegDaFoto.ORCAMENTO_MAXIMO_BYTES_DECODIFICACAO)
        assertTrue(
            PreparadorDeJpegDaFoto.estimativaPicoBytes(medidas, recorteZoomAlto) <=
                PreparadorDeJpegDaFoto.ORCAMENTO_MAXIMO_BYTES_PICO,
        )
        assertTrue(medidas.largura < 12_800 && medidas.altura < 9_600)

        // Com o limite de zoom (opção C), zoom 8 é limitado ao teto seguro (4x em 1672x1254 -> crop 313x313 >= 256 px).
        val recorteSeguro = PreparadorDeJpegDaFoto.limitarRecorteParaImagem(recorteZoomAlto, medidas.largura, medidas.altura)
        assertEquals(4.0, recorteSeguro.zoomLimitado, 0.001)
        assertEquals(0.5, recorteSeguro.dxLimitado, 0.001)
        assertEquals(-0.5, recorteSeguro.dyLimitado, 0.001)
        val rect = recorteSeguro.retangulo(medidas.largura, medidas.altura)
        assertNotNull(rect)
        assertTrue(rect!!.lado >= PreparadorDeJpegDaFoto.LADO_MINIMO_RECORTE_PX)
    }

    @Test
    fun `zoomMaximoPermitido limita a 1 quando menor lado abaixo de 256, garante lado minimo 256 e mantem previa consistente com JPEG`() {
        // Imagem com menor lado < 256 px: zoom obrigatoriamente 1
        assertEquals(1.0, PreparadorDeJpegDaFoto.zoomMaximoPermitido(255, 500), 0.0)
        assertEquals(1.0, PreparadorDeJpegDaFoto.zoomMaximoPermitido(200, 150), 0.0)
        assertEquals(1.0, PreparadorDeJpegDaFoto.zoomMaximoPermitido(0, 100), 0.0)
        val recorteEmPequena = PreparadorDeJpegDaFoto.limitarRecorteParaImagem(RecorteQuadradoDaFoto(zoom = 8.0), 200, 150)
        assertEquals(1.0, recorteEmPequena.zoomLimitado, 0.0)

        // Exatamente 256 px: zoom máximo = 1.0 e recorte = 256 px
        assertEquals(1.0, PreparadorDeJpegDaFoto.zoomMaximoPermitido(512, 256), 0.0)

        // Exatamente 512 px: zoom máximo = 2.0 e recorte = 256 px
        assertEquals(2.0, PreparadorDeJpegDaFoto.zoomMaximoPermitido(1024, 512), 0.0)
        assertEquals(
            256,
            PreparadorDeJpegDaFoto.limitarRecorteParaImagem(RecorteQuadradoDaFoto(zoom = 8.0), 1024, 512)
                .retangulo(1024, 512)!!.lado,
        )

        // Bordas não-divisíveis por 256 (ex.: 307, 700, 769) nunca caem para 255 por arredondamento IEEE-754
        for (lado in listOf(257, 307, 511, 700, 769, 1023)) {
            val zMax = PreparadorDeJpegDaFoto.zoomMaximoPermitido(lado, lado)
            assertTrue(zMax >= 1.0 && zMax <= PreparadorDeJpegDaFoto.ZOOM_MAXIMO_UI)
            val rect = RecorteQuadradoDaFoto(zoom = zMax).retangulo(lado, lado)!!
            assertTrue(rect.lado >= PreparadorDeJpegDaFoto.LADO_MINIMO_RECORTE_PX, "lado=$lado zMax=$zMax rect=${rect.lado}")
        }

        // Consistência prévia (<=1024 px) vs JPEG (medidasDeLeitura <= 16 MiB em 8 B/px) para 16320x12240:
        // zoom permitido na prévia nunca é rebaixado pelo preparador (zero divergência prévia-JPEG).
        val previa = PreparadorDeJpegDaFoto.medidasFinais(16_320, 12_240, ladoMaximo = 1024)
        val zoomMaxPrevia = PreparadorDeJpegDaFoto.zoomMaximoPermitido(previa.largura, previa.altura)
        val recorteDaPrevia = RecorteQuadradoDaFoto(zoom = zoomMaxPrevia, deslocamentoX = 0.25, deslocamentoY = -0.25)
        val jpeg = PreparadorDeJpegDaFoto.medidasDeLeitura(16_320, 12_240, recorteDaPrevia)!!
        val zoomMaxJpeg = PreparadorDeJpegDaFoto.zoomMaximoPermitido(jpeg.largura, jpeg.altura)
        assertTrue(zoomMaxPrevia <= zoomMaxJpeg)
        val recorteNoJpeg = PreparadorDeJpegDaFoto.limitarRecorteParaImagem(recorteDaPrevia, jpeg.largura, jpeg.altura)
        assertEquals(recorteDaPrevia.zoomLimitado, recorteNoJpeg.zoomLimitado, 0.0)
        assertTrue(recorteNoJpeg.retangulo(jpeg.largura, jpeg.altura)!!.lado >= PreparadorDeJpegDaFoto.LADO_MINIMO_RECORTE_PX)
    }

    @Test
    fun `pico intermediario com copia de recorte fica abaixo de 32 MiB em 8 B por pixel mesmo no pior caso quadrado`() {
        // Quadrada 10000x10000 com zoom 1.01 força cópia de quase 100% da imagem (lida + recortada ~= 2x lida)
        val recorteQuaseInteiro = RecorteQuadradoDaFoto(zoom = 1.01, deslocamentoX = 0.0, deslocamentoY = 0.0)
        val medidasQuadrada = PreparadorDeJpegDaFoto.medidasDeLeitura(10_000, 10_000, recorteQuaseInteiro)!!
        val picoQuadrada = PreparadorDeJpegDaFoto.estimativaPicoBytes(medidasQuadrada, recorteQuaseInteiro)
        assertTrue(picoQuadrada > medidasQuadrada.bytesEstimadosPiorCaso)
        assertTrue(picoQuadrada <= PreparadorDeJpegDaFoto.ORCAMENTO_MAXIMO_BYTES_PICO)

        // Paisagem 16320x12240 em zoom 1 (maior recorte possível) também respeita o pico de 32 MiB em 8 B/px
        val medidasZoomUm = PreparadorDeJpegDaFoto.medidasDeLeitura(16_320, 12_240, RecorteQuadradoDaFoto.CENTRALIZADO)!!
        val picoZoomUm = PreparadorDeJpegDaFoto.estimativaPicoBytes(medidasZoomUm, RecorteQuadradoDaFoto.CENTRALIZADO)
        assertTrue(picoZoomUm <= PreparadorDeJpegDaFoto.ORCAMENTO_MAXIMO_BYTES_PICO)
        assertTrue(RecorteQuadradoDaFoto.CENTRALIZADO.retangulo(medidasZoomUm.largura, medidasZoomUm.altura)!!.lado >= 1200)
    }

    @Test
    fun `medidasDeLeitura nunca amplia foto pequena, limita proporcao extrema e rejeita dimensoes invalidas`() {
        // Foto pequena nunca é ampliada mesmo com zoom alto
        val pequena = PreparadorDeJpegDaFoto.medidasDeLeitura(800, 600, RecorteQuadradoDaFoto(zoom = 8.0))
        assertEquals(PreparadorDeJpegDaFoto.Medidas(800, 600), pequena)

        // Proporção extrema (20_000_000 x 2) nunca ultrapassa o orçamento mesmo após piso de 1 px na altura
        val panoramica = PreparadorDeJpegDaFoto.medidasDeLeitura(20_000_000, 2, RecorteQuadradoDaFoto(zoom = 8.0))
        assertNotNull(panoramica)
        assertTrue(panoramica!!.pixels <= PreparadorDeJpegDaFoto.ORCAMENTO_MAXIMO_PIXELS_DECODIFICACAO)
        assertTrue(
            PreparadorDeJpegDaFoto.estimativaPicoBytes(panoramica, RecorteQuadradoDaFoto(zoom = 8.0)) <=
                PreparadorDeJpegDaFoto.ORCAMENTO_MAXIMO_BYTES_PICO,
        )

        // Dimensões inválidas devolvem nulo
        assertNull(PreparadorDeJpegDaFoto.medidasDeLeitura(0, 100))
        assertNull(PreparadorDeJpegDaFoto.medidasDeLeitura(100, -5))
    }

    @Test
    fun `executarComLimiteDeMemoria converte apenas OutOfMemoryError em excecao recuperavel e nao captura Error generico`() {
        val oom = OutOfMemoryError("bitmap grande")
        val convertida = assertThrows(PreparadorDeJpegDaFoto.MemoriaInsuficienteParaFotoException::class.java) {
            PreparadorDeJpegDaFoto.executarComLimiteDeMemoria { throw oom }
        }
        assertSame(oom, convertida.cause)

        // Outro Error da JVM NÃO é capturado nem convertido
        val outroErro = AssertionError("erro fatal de teste")
        val propagado = assertThrows(AssertionError::class.java) {
            PreparadorDeJpegDaFoto.executarComLimiteDeMemoria { throw outroErro }
        }
        assertSame(outroErro, propagado)
    }
}
