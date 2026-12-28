package br.com.frila.feature.perfil

import android.graphics.Bitmap
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.MidiaDto
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** L1-3b: a tela PROVISÓRIA da foto de perfil (escolher, aviso de "sem rosto", andamento e resultado). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelaFotoDePerfilTest {

    @get:Rule
    val rule = createComposeRule()

    private val toques = mutableListOf<String>()
    private var ultimoRecorte: RecorteQuadradoDaFoto? = null

    private fun mostrar(
        etapa: EtapaDaFoto,
        situacao: SituacaoDaFoto = SituacaoDaFoto(),
        carregarPreviaRecorte: (suspend (String) -> Bitmap?)? = null,
        comCamera: Boolean = false,
    ) {
        toques.clear()
        ultimoRecorte = null
        rule.setContent {
            FrilaTheme {
                TelaFotoDePerfil(
                    etapa = etapa,
                    aoEscolherFoto = { toques += "escolher" },
                    aoEnviarMesmoAssim = { toques += "mesmo-assim" },
                    aoEscolherOutra = { toques += "outra" },
                    aoTentarDeNovo = { toques += "de-novo" },
                    situacao = situacao,
                    aoPedirNovaAnalise = { toques += "nova-analise" },
                    aoRemoverFoto = { toques += "remover" },
                    aoTentarLimparFotoLocalNovamente = { toques += "limpar-local" },
                    aoConfirmarRecorte = {
                        ultimoRecorte = it
                        toques += "confirmar-recorte"
                    },
                    aoCancelarRecorte = { toques += "cancelar-recorte" },
                    carregarPreviaRecorte = carregarPreviaRecorte,
                    aoTirarFoto = if (comCamera) {
                        { toques += "camera" }
                    } else {
                        null
                    },
                )
            }
        }
    }

    @Test
    fun paradaMostraTituloExplicacaoEOBotaoDeEscolher() {
        mostrar(EtapaDaFoto.Parada)
        rule.onNodeWithText("Foto de perfil").assertIsDisplayed()
        rule.onNodeWithText(TextosDaFotoDePerfil.EXPLICACAO).assertIsDisplayed()
        rule.onNodeWithText("Escolher foto").assertIsDisplayed().assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).performClick()
        assertEquals(listOf("escolher"), toques)
    }

    @Test
    fun avisoSemRostoTemOTextoDoIosEOsDoisBotoes() {
        mostrar(EtapaDaFoto.AvisoSemRosto)
        rule.onNodeWithText("Não achei seu rosto. Tente com mais luz e de frente").assertIsDisplayed()
        rule.onNodeWithText("Enviar mesmo assim").assertIsDisplayed().assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).performClick()
        rule.onNodeWithText("Escolher outra foto").assertIsDisplayed().assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).performClick()
        assertEquals(listOf("mesmo-assim", "outra"), toques)
    }

    @Test
    fun bloqueioDeVariosRostosNaoOfereceEnviarMesmoAssim() {
        mostrar(EtapaDaFoto.Bloqueada(MotivoDeBloqueioLocal.MULTIPLOS_ROSTOS))
        rule.onNodeWithText("Escolha uma foto em que apareça apenas você.").assertIsDisplayed()
        rule.onNodeWithText("Tentar outra foto").assertIsDisplayed().performClick()
        rule.onNodeWithText("Enviar mesmo assim").assertDoesNotExist()
        assertEquals(listOf("outra"), toques)
    }

    @Test
    fun preparandoEEnviandoMostramSoOAndamento() {
        mostrar(EtapaDaFoto.Preparando)
        rule.onNodeWithText("Preparando a foto…").assertIsDisplayed()
        rule.onNodeWithText("Escolher foto").assertDoesNotExist()
    }

    @Test
    fun enviandoMostraOAndamentoSemBotoes() {
        mostrar(EtapaDaFoto.Enviando)
        rule.onNodeWithText("Conferindo e enviando a foto…").assertIsDisplayed()
        rule.onNodeWithText("Escolher foto").assertDoesNotExist()
        rule.onNodeWithText("Enviar mesmo assim").assertDoesNotExist()
    }

    @Test
    fun enviadaDizQueEstaEmAnalise() {
        mostrar(EtapaDaFoto.Enviada(MidiaDto(id = "m", tipo = "foto_perfil", estado = "em_analise", podePedirNovaAnalise = false)))
        rule.onNodeWithText("Foto em análise").assertIsDisplayed()
        rule.onNodeWithText(TextosDaFotoDePerfil.TEXTO_EM_ANALISE).assertIsDisplayed()
    }

    @Test
    fun falhaMostraAMensagemETentarDeNovo() {
        mostrar(EtapaDaFoto.Falhou(TextosDaFotoDePerfil.ERRO_SEM_REDE))
        rule.onNodeWithText(TextosDaFotoDePerfil.ERRO_SEM_REDE).assertIsDisplayed()
        rule.onNodeWithText("Tentar de novo").assertIsDisplayed().performClick()
        rule.onNodeWithText("Escolher outra foto").assertIsDisplayed().performClick()
        assertEquals(listOf("de-novo", "outra"), toques)
    }

    // ---- Foto recusada ou não publicada (cartão 1dRm7FAH, fatia 1) ----

    private fun midia(estado: String, motivo: String? = null, podePedir: Boolean = true) =
        MidiaDto(id = "m1", tipo = "foto_perfil", estado = estado, motivoRecusa = motivo, podePedirNovaAnalise = podePedir)

    @Test
    fun recusadaMostraOEstadoOMotivoEOsDoisBotoes() {
        mostrar(EtapaDaFoto.Parada, SituacaoDaFoto(midia = midia("recusada", motivo = "texto_ou_dado_pessoal")))

        rule.onNodeWithText("Foto não publicada").assertIsDisplayed()
        rule.onNodeWithText("Use uma foto sem texto, telefone, Pix, QR code ou documento.").assertIsDisplayed()
        rule.onNodeWithText("Tentar outra foto").assertIsDisplayed().assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).performClick()
        rule.onNodeWithText("Pedir nova análise").assertIsDisplayed().assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).performClick()
        assertEquals(listOf("escolher", "nova-analise"), toques)
    }

    @Test
    fun naoPublicadaTemOTextoProprioEOsDoisBotoes() {
        mostrar(EtapaDaFoto.Parada, SituacaoDaFoto(midia = midia("nao_publicada")))

        rule.onNodeWithText("Foto não publicada").assertIsDisplayed()
        rule.onNodeWithText("Não conseguimos analisar sua foto agora. Peça uma nova análise ou tente outra foto.").assertIsDisplayed()
        rule.onNodeWithText("Pedir nova análise").assertIsDisplayed()
    }

    @Test
    fun semPermissaoDoServidorNaoOferecePedirNovaAnalise() {
        mostrar(EtapaDaFoto.Parada, SituacaoDaFoto(midia = midia("recusada", podePedir = false)))

        rule.onNodeWithText("Tentar outra foto").assertIsDisplayed()
        rule.onNodeWithText("Pedir nova análise").assertDoesNotExist()
    }

    @Test
    fun novaAnaliseJaPedidaTrocaOTextoENaoOfereceDeNovo() {
        mostrar(EtapaDaFoto.Parada, SituacaoDaFoto(midia = midia("recusada", motivo = "foto_inadequada"), novaAnaliseJaPedida = true))

        rule.onNodeWithText("A nova análise já foi pedida. Se a foto continuar sem aparecer, tente outra foto.").assertIsDisplayed()
        rule.onNodeWithText("Pedir nova análise").assertDoesNotExist()
        rule.onNodeWithText("Tentar outra foto").assertIsDisplayed()
    }

    @Test
    fun depoisDoPedidoAFotoEstaEmAnalise() {
        mostrar(EtapaDaFoto.Parada, SituacaoDaFoto(midia = midia("em_analise", podePedir = false), novaAnaliseJaPedida = true))

        rule.onNodeWithText("Foto em análise").assertIsDisplayed()
        rule.onNodeWithText(TextosDaFotoDePerfil.TEXTO_EM_ANALISE).assertIsDisplayed()
        rule.onNodeWithText("Pedir nova análise").assertDoesNotExist()
    }

    @Test
    fun falhaDoPedidoAparecePerto() {
        mostrar(EtapaDaFoto.Parada, SituacaoDaFoto(midia = midia("recusada"), aviso = TextosDaFotoDePerfil.ERRO_SEM_REDE))

        rule.onNodeWithText(TextosDaFotoDePerfil.ERRO_SEM_REDE).assertIsDisplayed()
        rule.onNodeWithText("Pedir nova análise").assertIsDisplayed()
    }

    @Test
    fun aprovadaMostraFotoPublicadaTrocarERemoverComConfirmacao() {
        mostrar(EtapaDaFoto.Parada, SituacaoDaFoto(midia = midia("aprovada", podePedir = false)))

        rule.onNodeWithText("Foto publicada").assertIsDisplayed()
        rule.onNodeWithText(TextosDaFotoDePerfil.TEXTO_APROVADA).assertIsDisplayed()
        rule.onNodeWithText("Trocar foto").assertIsDisplayed()
        rule.onNodeWithText("Pedir nova análise").assertDoesNotExist()
        rule.onNodeWithTag("botao-remover-foto").assertIsDisplayed().performClick()

        rule.onNodeWithText("Remover sua foto?").assertIsDisplayed()
        rule.onNodeWithText(TextosDaFotoDePerfil.CONFIRMAR_REMOCAO_MENSAGEM).assertIsDisplayed()
        rule.onNodeWithTag("confirmar-remover-foto").performClick()

        assertEquals(listOf("remover"), toques)
    }

    @Test
    fun ocultadaMostraFotoOcultaTentarOutraERemover() {
        mostrar(EtapaDaFoto.Parada, SituacaoDaFoto(midia = midia("ocultada", podePedir = false)))

        rule.onNodeWithText("Foto oculta").assertIsDisplayed()
        rule.onNodeWithText(TextosDaFotoDePerfil.TEXTO_OCULTADA).assertIsDisplayed()
        rule.onNodeWithText("Tentar outra foto").assertIsDisplayed()
        rule.onNodeWithTag("botao-remover-foto").assertIsDisplayed()
    }

    @Test
    fun recursoDesligadoComFotoMostraFotoGuardadaEContinuaDeixandoRemover() {
        mostrar(EtapaDaFoto.Parada, SituacaoDaFoto(midia = midia("aprovada", podePedir = false), recursoLigado = false))

        rule.onNodeWithText("Foto guardada").assertIsDisplayed()
        rule.onNodeWithText(TextosDaFotoDePerfil.TEXTO_RECURSO_DESLIGADO_COM_FOTO).assertIsDisplayed()
        rule.onNodeWithText("Trocar foto").assertDoesNotExist()
        rule.onNodeWithText("Escolher foto").assertDoesNotExist()
        rule.onNodeWithTag("botao-remover-foto").assertIsDisplayed().performClick()
        rule.onNodeWithTag("confirmar-remover-foto").performClick()

        assertEquals(listOf("remover"), toques)
    }

    @Test
    fun ajustandoRecorteEnquantoCarregaDesabilitaConfirmarEPreservaCancelar() {
        val aguardando = CompletableDeferred<Bitmap?>()
        mostrar(
            etapa = EtapaDaFoto.AjustandoRecorte("content://foto/ficticia"),
            carregarPreviaRecorte = { aguardando.await() },
        )

        rule.onNodeWithText("Ajustar a foto").assertIsDisplayed()
        rule.onNodeWithText(TextosDaFotoDePerfil.PREPARANDO).assertIsDisplayed()
        rule.onNodeWithTag("confirmar-recorte-foto").assertIsNotEnabled()
        rule.onNodeWithText("Cancelar").assertIsDisplayed().performClick()

        assertEquals(listOf("cancelar-recorte"), toques)
        assertEquals(null, ultimoRecorte)
    }

    @Test
    fun ajustandoRecorteComFalhaMostraErroBloqueiaConfirmarEPreservaCancelar() {
        mostrar(
            etapa = EtapaDaFoto.AjustandoRecorte("content://foto/ficticia"),
            carregarPreviaRecorte = { null },
        )

        rule.onNodeWithText(TextosDaFotoDePerfil.ERRO_IMAGEM_INVALIDA).assertIsDisplayed()
        rule.onNodeWithTag("confirmar-recorte-foto").assertIsNotEnabled()
        rule.onNodeWithText("Cancelar").assertIsDisplayed().performClick()

        assertEquals(listOf("cancelar-recorte"), toques)
        assertEquals(null, ultimoRecorte)
    }

    @Test
    fun ajustandoRecortePermiteAproximarEConfirmarRecorte() {
        val ficticia = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
        mostrar(
            etapa = EtapaDaFoto.AjustandoRecorte("content://foto/ficticia"),
            carregarPreviaRecorte = { ficticia },
        )

        rule.onNodeWithText("Ajustar a foto").assertIsDisplayed()
        rule.onNodeWithText(TextosDaFotoDePerfil.RECORTE_INSTRUCAO).assertIsDisplayed()
        rule.onNodeWithText("Aproximar").performScrollTo().assertIsEnabled().performClick()
        rule.onNodeWithTag("confirmar-recorte-foto").assertIsEnabled().performClick()

        assertEquals(listOf("confirmar-recorte"), toques)
        assertEquals(1.25, ultimoRecorte?.zoom ?: 0.0, 0.001)
    }

    @Test
    fun ajustandoRecorteComImagemMenorQue256MantemZoomEmUmEDesabilitaAproximar() {
        val pequena = Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888)
        mostrar(
            etapa = EtapaDaFoto.AjustandoRecorte("content://foto/pequena"),
            carregarPreviaRecorte = { pequena },
        )

        rule.onNodeWithText("Afastar").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Aproximar").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("confirmar-recorte-foto").assertIsEnabled().performClick()

        assertEquals(listOf("confirmar-recorte"), toques)
        assertEquals(1.0, ultimoRecorte?.zoom ?: 0.0, 0.001)
    }

    @Test
    fun ajustandoRecorteDesabilitaAproximarAoAtingirZoomMaximoDaImagem() {
        // 640x320 -> menor lado 320 -> zoomMaximo = 320 / 256 = 1.25 (um toque em Aproximar atinge o teto)
        val media = Bitmap.createBitmap(640, 320, Bitmap.Config.ARGB_8888)
        mostrar(
            etapa = EtapaDaFoto.AjustandoRecorte("content://foto/media"),
            carregarPreviaRecorte = { media },
        )

        rule.onNodeWithText("Afastar").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Aproximar").performScrollTo().assertIsEnabled().performClick()
        rule.onNodeWithText("Aproximar").assertIsNotEnabled()
        rule.onNodeWithText("Afastar").assertIsEnabled()
        rule.onNodeWithTag("confirmar-recorte-foto").assertIsEnabled().performClick()

        assertEquals(listOf("confirmar-recorte"), toques)
        assertEquals(1.25, ultimoRecorte?.zoom ?: 0.0, 0.001)
    }

    @Test
    fun arquivoExpurgadoDizQueFoiApagadoESoOferecePedirOutraFoto() {
        mostrar(
            EtapaDaFoto.Parada,
            SituacaoDaFoto(midia = midia("recusada"), aviso = TextosDaFotoDePerfil.ERRO_EXPURGADA, arquivoExpurgado = true),
        )

        rule.onNodeWithText("O arquivo dessa foto já foi apagado. Envie outra foto.").assertIsDisplayed()
        rule.onNodeWithText("Tentar outra foto").assertIsDisplayed().performClick()
        rule.onNodeWithText("Pedir nova análise").assertDoesNotExist()
        assertEquals(listOf("escolher"), toques)
    }

    // ---- fsidGZJ9: câmera ou galeria na tela da foto, preservando foto anterior ao cancelar ----

    @Test
    fun trocarFotoComCameraOfereceCameraOuGaleria() {
        mostrar(
            etapa = EtapaDaFoto.Parada,
            situacao = SituacaoDaFoto(midia = midia("aprovada", podePedir = false)),
            comCamera = true,
        )

        rule.onNodeWithText("Trocar foto").assertIsDisplayed().performClick()
        rule.onNodeWithText(TextosDaFotoDePerfil.AVISO_PREVIO_TITULO).assertIsDisplayed()
        rule.onNodeWithTag("origem-foto-camera").assertIsDisplayed()
        rule.onNodeWithTag("origem-foto-galeria").assertIsDisplayed()

        rule.onNodeWithTag("origem-foto-camera").performClick()
        assertEquals(listOf("camera"), toques)
    }

    @Test
    fun cancelarEscolhaDeOrigemOuCameraPreservaFotoAnterior() {
        mostrar(
            etapa = EtapaDaFoto.Parada,
            situacao = SituacaoDaFoto(midia = midia("aprovada", podePedir = false)),
            comCamera = true,
        )

        rule.onNodeWithText("Trocar foto").performClick()
        rule.onNodeWithText(TextosDaFotoDePerfil.CANCELAR).performClick()

        rule.onNodeWithText("Foto publicada").assertIsDisplayed()
        assertEquals(emptyList<String>(), toques)

        val temp = kotlin.io.path.createTempFile("camera-teste-", ".jpg").toFile()
        val destino = CameraFotoDePerfil.DestinoTemporario(temp, android.net.Uri.fromFile(temp))
        var capturada: android.net.Uri? = null
        CameraFotoDePerfil.processarResultado(sucesso = false, destino = destino) { capturada = it }
        assertEquals(null, capturada)
        assertEquals(false, temp.exists())
    }

    @Test
    fun avisoDeRemocaoLocalPendenteApareceNaTelaMesmoSemMidiaEComChaveDesligada() {
        mostrar(
            etapa = EtapaDaFoto.Parada,
            situacao = SituacaoDaFoto(
                midia = null,
                recursoLigado = false,
                aviso = TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE,
            ),
        )

        rule.onNodeWithText(TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE).assertIsDisplayed()
    }

    @Test
    fun comRemocaoLocalPendenteEChaveDesligadaMostraAcaoSomenteDeLimpezaLocal() {
        mostrar(
            etapa = EtapaDaFoto.Parada,
            situacao = SituacaoDaFoto(
                midia = null,
                recursoLigado = false,
                remocaoLocalPendente = true,
                aviso = TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE,
            ),
        )

        rule.onNodeWithText(TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE).assertIsDisplayed()
        rule.onNodeWithText(TextosDaFotoDePerfil.ESCOLHER_FOTO).assertDoesNotExist()
        rule.onNodeWithText(TextosDaFotoDePerfil.TROCAR_FOTO).assertDoesNotExist()
        rule.onNodeWithText(TextosDaFotoDePerfil.REMOVER_FOTO).assertDoesNotExist()
        rule.onNodeWithTag("botao-tentar-limpeza-local")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .performClick()

        assertEquals(listOf("limpar-local"), toques)
    }

    @Test
    fun tentarLimpezaLocalPendenteComViewModelRealMantemAvisoEmFalhaELimpaNoSucessoSemRepetirRemocaoRemota() {
        var existeNoServidor = true
        var chamadasRemotas = 0
        var chamadasLocais = 0
        var limpezaDevePassar = false
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { byteArrayOf() },
            enviar = { _, _ -> throw AssertionError("não devia enviar") },
            listarMidias = { if (existeNoServidor) listOf(midia("aprovada", podePedir = false)) else emptyList() },
            removerMidia = {
                chamadasRemotas++
                existeNoServidor = false
                midia("removida", podePedir = false)
            },
            aoRemoverFotoLocal = {
                chamadasLocais++
                limpezaDevePassar
            },
            recursoLigado = false,
            escopo = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        )
        kotlinx.coroutines.runBlocking {
            vm.carregar().join()
            vm.remover().join()
        }

        rule.setContent {
            val etapa by vm.etapa.collectAsState()
            val situacao by vm.situacao.collectAsState()
            FrilaTheme {
                TelaFotoDePerfil(
                    etapa = etapa,
                    aoEscolherFoto = { toques += "escolher" },
                    aoEnviarMesmoAssim = {},
                    aoEscolherOutra = {},
                    aoTentarDeNovo = {},
                    situacao = situacao,
                    aoRemoverFoto = vm::remover,
                    aoTentarLimparFotoLocalNovamente = vm::tentarLimparFotoLocalNovamente,
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE).assertIsDisplayed()
        rule.onNodeWithText(TextosDaFotoDePerfil.ESCOLHER_FOTO).assertDoesNotExist()
        rule.onNodeWithText(TextosDaFotoDePerfil.REMOVER_FOTO).assertDoesNotExist()

        // Nova falha mantém o aviso e o botão sem repetir remoção remota.
        rule.onNodeWithTag("botao-tentar-limpeza-local").assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals(1, chamadasRemotas)
        assertEquals(2, chamadasLocais)
        rule.onNodeWithText(TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE).assertIsDisplayed()
        rule.onNodeWithTag("botao-tentar-limpeza-local").assertIsDisplayed()

        // Sucesso limpa o aviso e esconde o botão sem reativar upload nem repetir remoção remota.
        limpezaDevePassar = true
        rule.onNodeWithTag("botao-tentar-limpeza-local").performClick()
        rule.waitForIdle()
        assertEquals(1, chamadasRemotas)
        assertEquals(3, chamadasLocais)
        rule.onNodeWithText(TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE).assertDoesNotExist()
        rule.onNodeWithTag("botao-tentar-limpeza-local").assertDoesNotExist()
        rule.onNodeWithText(TextosDaFotoDePerfil.ESCOLHER_FOTO).assertDoesNotExist()
    }
}
