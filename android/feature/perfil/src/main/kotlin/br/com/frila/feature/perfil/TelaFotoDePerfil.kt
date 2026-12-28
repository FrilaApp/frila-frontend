// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
package br.com.frila.feature.perfil

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.EstadoCarregando
import br.com.frila.core.designsystem.componentes.MensagemJuntoAoBotao
import br.com.frila.core.designsystem.componentes.RodapeAncorado
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaRaios
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A tela da foto de perfil (L1-3b, 1dRm7FAH e UdW2cdnZ):
 * - mostra a situação atual (`aprovada` = "Foto publicada", `ocultada` = "Foto oculta", `recusada`/`nao_publicada` = "Foto não publicada",
 *   `em_analise` = "Foto em análise", recurso desligado com foto = "Foto guardada");
 * - oferece "Remover foto" com confirmação sempre que existe foto, inclusive com a chave `foto_de_perfil` desligada;
 * - permite ajustar o corte quadrado 1:1 ("Ajustar a foto") antes de preparar e enviar uma nova foto.
 * Textos do iOS em [TextosDaFotoDePerfil].
 */
@Composable
fun TelaFotoDePerfil(
    etapa: EtapaDaFoto,
    aoEscolherFoto: () -> Unit,
    aoEnviarMesmoAssim: () -> Unit,
    aoEscolherOutra: () -> Unit,
    aoTentarDeNovo: () -> Unit,
    aoVoltar: (() -> Unit)? = null,
    situacao: SituacaoDaFoto = SituacaoDaFoto(),
    aoPedirNovaAnalise: () -> Unit = {},
    aoRemoverFoto: () -> Unit = {},
    aoTentarLimparFotoLocalNovamente: () -> Unit = {},
    aoConfirmarRecorte: (RecorteQuadradoDaFoto) -> Unit = {},
    aoCancelarRecorte: () -> Unit = {},
    carregarPreviaRecorte: (suspend (String) -> Bitmap?)? = null,
    aoTirarFoto: (() -> Unit)? = null,
) {
    if (etapa is EtapaDaFoto.AjustandoRecorte) {
        TelaAjustarFotoDePerfil(
            referencia = etapa.referencia,
            aoConfirmar = aoConfirmarRecorte,
            aoCancelar = aoCancelarRecorte,
            carregarPrevia = carregarPreviaRecorte,
        )
        return
    }

    val cores = FrilaTema.cores
    var pedirConfirmacaoDeRemocao by remember { mutableStateOf(false) }
    var mostrarOrigemDaFoto by remember { mutableStateOf(false) }
    val acaoEscolherFoto: () -> Unit = {
        if (aoTirarFoto != null) {
            mostrarOrigemDaFoto = true
        } else {
            aoEscolherFoto()
        }
    }

    if (mostrarOrigemDaFoto && aoTirarFoto != null) {
        DialogoOrigemDaFoto(
            aoTirarFoto = aoTirarFoto,
            aoEscolherDaGaleria = aoEscolherFoto,
            aoCancelar = { mostrarOrigemDaFoto = false },
        )
    }

    if (pedirConfirmacaoDeRemocao) {
        AlertDialog(
            onDismissRequest = { pedirConfirmacaoDeRemocao = false },
            title = { Text(TextosDaFotoDePerfil.CONFIRMAR_REMOCAO_TITULO, style = FrilaTipo.nome, color = cores.tinta) },
            text = { Text(TextosDaFotoDePerfil.CONFIRMAR_REMOCAO_MENSAGEM, style = FrilaTipo.corpo, color = cores.tinta) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pedirConfirmacaoDeRemocao = false
                        aoRemoverFoto()
                    },
                    modifier = Modifier.testTag("confirmar-remover-foto"),
                ) {
                    Text(TextosDaFotoDePerfil.REMOVER_FOTO, color = cores.tinta)
                }
            },
            dismissButton = {
                TextButton(onClick = { pedirConfirmacaoDeRemocao = false }) {
                    Text(TextosDaFotoDePerfil.CANCELAR, color = cores.tinta)
                }
            },
        )
    }

    Scaffold(
        containerColor = cores.fundo,
        topBar = { if (aoVoltar != null) BarraDeTopoDoPerfil(aoVoltar = aoVoltar) },
        bottomBar = {
            when (etapa) {
                EtapaDaFoto.Parada -> {
                    val temAcao = situacao.podeEscolherFoto || situacao.podePedirNovaAnalise || situacao.podeRemover ||
                        situacao.podeTentarLimpezaLocalNovamente || situacao.aviso != null
                    if (temAcao) {
                        RodapeAncorado {
                            situacao.aviso?.let { MensagemJuntoAoBotao(it) }
                            if (situacao.podeEscolherFoto) {
                                when (situacao.midia?.estado) {
                                    "recusada", "nao_publicada", "ocultada" ->
                                        BotaoPrimario(TextosDaFotoDePerfil.TENTAR_OUTRA_FOTO, acaoEscolherFoto, Modifier.fillMaxWidth())
                                    "aprovada" ->
                                        BotaoPrimario(TextosDaFotoDePerfil.TROCAR_FOTO, acaoEscolherFoto, Modifier.fillMaxWidth())
                                    "em_analise" -> Unit
                                    else ->
                                        BotaoPrimario(TextosDaFotoDePerfil.ESCOLHER_FOTO, acaoEscolherFoto, Modifier.fillMaxWidth())
                                }
                            }
                            if (situacao.podePedirNovaAnalise) {
                                BotaoSecundario(TextosDaFotoDePerfil.PEDIR_NOVA_ANALISE, aoPedirNovaAnalise, Modifier.fillMaxWidth())
                            }
                            if (situacao.podeRemover) {
                                BotaoSecundario(
                                    texto = TextosDaFotoDePerfil.REMOVER_FOTO,
                                    aoClicar = { pedirConfirmacaoDeRemocao = true },
                                    modifier = Modifier.fillMaxWidth().testTag("botao-remover-foto"),
                                )
                            }
                            if (situacao.podeTentarLimpezaLocalNovamente) {
                                BotaoSecundario(
                                    texto = TextosDaFotoDePerfil.TENTAR_APAGAR_COPIA_LOCAL,
                                    aoClicar = aoTentarLimparFotoLocalNovamente,
                                    modifier = Modifier.fillMaxWidth().testTag("botao-tentar-limpeza-local"),
                                )
                            }
                        }
                    }
                }
                EtapaDaFoto.AvisoSemRosto -> RodapeAncorado {
                    BotaoPrimario(TextosDaFotoDePerfil.ENVIAR_MESMO_ASSIM, aoEnviarMesmoAssim, Modifier.fillMaxWidth())
                    BotaoSecundario(TextosDaFotoDePerfil.ESCOLHER_OUTRA_FOTO, aoEscolherOutra, Modifier.fillMaxWidth())
                }
                is EtapaDaFoto.Bloqueada -> RodapeAncorado {
                    BotaoPrimario(TextosDaFotoDePerfil.TENTAR_OUTRA_FOTO, aoEscolherOutra, Modifier.fillMaxWidth())
                }
                is EtapaDaFoto.Falhou -> RodapeAncorado {
                    MensagemJuntoAoBotao(etapa.mensagem)
                    BotaoPrimario(TextosDaFotoDePerfil.TENTAR_DE_NOVO, aoTentarDeNovo, Modifier.fillMaxWidth())
                    BotaoSecundario(TextosDaFotoDePerfil.ESCOLHER_OUTRA_FOTO, aoEscolherOutra, Modifier.fillMaxWidth())
                }
                EtapaDaFoto.Preparando, EtapaDaFoto.Enviando, is EtapaDaFoto.Enviada, is EtapaDaFoto.AjustandoRecorte -> Unit
            }
        },
    ) { preenchimento ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FrilaEspacamento.grupo, vertical = FrilaEspacamento.item),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
        ) {
            TituloDaTela(TextosDaFotoDePerfil.TITULO)
            when (etapa) {
                EtapaDaFoto.Parada -> ConteudoSituacaoDaFoto(situacao = situacao)
                EtapaDaFoto.Preparando -> EstadoCarregando(mensagem = TextosDaFotoDePerfil.PREPARANDO)
                EtapaDaFoto.Enviando -> EstadoCarregando(mensagem = TextosDaFotoDePerfil.ENVIANDO)
                EtapaDaFoto.AvisoSemRosto -> Corpo(TextosDaFotoDePerfil.AVISO_SEM_ROSTO)
                is EtapaDaFoto.Bloqueada -> Corpo(TextosDaFotoDePerfil.bloqueio(etapa.motivo))
                is EtapaDaFoto.Enviada -> {
                    Subtitulo(TextosDaFotoDePerfil.TITULO_EM_ANALISE)
                    Corpo(TextosDaFotoDePerfil.TEXTO_EM_ANALISE)
                }
                // A mensagem da falha vai no rodapé, junto ao botão que tenta de novo.
                is EtapaDaFoto.Falhou -> Unit
                is EtapaDaFoto.AjustandoRecorte -> Unit
            }
        }
    }
}

@Composable
private fun ConteudoSituacaoDaFoto(situacao: SituacaoDaFoto) {
    val midia = situacao.midia
    if (!situacao.recursoLigado) {
        if (midia != null) {
            Subtitulo(TextosDaFotoDePerfil.TITULO_RECURSO_DESLIGADO)
            Corpo(TextosDaFotoDePerfil.TEXTO_RECURSO_DESLIGADO_COM_FOTO)
        } else {
            Corpo(TextosDaFotoDePerfil.ERRO_RECURSO_DESLIGADO)
        }
        return
    }
    when (midia?.estado) {
        "aprovada" -> {
            Subtitulo(TextosDaFotoDePerfil.TITULO_APROVADA)
            Corpo(TextosDaFotoDePerfil.TEXTO_APROVADA)
        }
        "ocultada" -> {
            Subtitulo(TextosDaFotoDePerfil.TITULO_OCULTADA)
            Corpo(TextosDaFotoDePerfil.TEXTO_OCULTADA)
        }
        "recusada", "nao_publicada" -> {
            Subtitulo(TextosDaFotoDePerfil.TITULO_NAO_PUBLICADA)
            Corpo(
                when {
                    situacao.novaAnaliseJaPedida -> TextosDaFotoDePerfil.TEXTO_NOVA_ANALISE_JA_PEDIDA
                    midia.estado == "nao_publicada" -> TextosDaFotoDePerfil.TEXTO_NAO_PUBLICADA
                    else -> TextosDaFotoDePerfil.motivoDaRecusa(midia.motivoRecusa)
                },
            )
        }
        "em_analise" -> {
            Subtitulo(TextosDaFotoDePerfil.TITULO_EM_ANALISE)
            Corpo(TextosDaFotoDePerfil.TEXTO_EM_ANALISE)
        }
        else -> Corpo(TextosDaFotoDePerfil.EXPLICACAO)
    }
}

private sealed interface PreviaDoRecorte {
    data object Carregando : PreviaDoRecorte
    data class Pronta(val bitmap: Bitmap) : PreviaDoRecorte
    data object Falhou : PreviaDoRecorte
}

/**
 * Tela provisória de ajuste do recorte 1:1 (paridade com `TelaRecorteDeFoto` do iOS em `SecaoFotoDePerfil.swift`).
 * Produz [RecorteQuadradoDaFoto] (zoom e deslocamentos normalizados); o corte real acontece no preparador de JPEG.
 * Só libera confirmação quando a imagem foi decodificada e o quadro já foi medido com dimensões positivas (sem fallback invisível).
 */
@Composable
private fun TelaAjustarFotoDePerfil(
    referencia: String,
    aoConfirmar: (RecorteQuadradoDaFoto) -> Unit,
    aoCancelar: () -> Unit,
    carregarPrevia: (suspend (String) -> Bitmap?)? = null,
) {
    val cores = FrilaTema.cores
    val contexto = LocalContext.current
    val densidade = LocalDensity.current
    var previa by remember(referencia) { mutableStateOf<PreviaDoRecorte>(PreviaDoRecorte.Carregando) }
    var zoom by remember(referencia) { mutableDoubleStateOf(1.0) }
    var deslocamentoX by remember(referencia) { mutableFloatStateOf(0f) }
    var deslocamentoY by remember(referencia) { mutableFloatStateOf(0f) }
    var tamanhoQuadro by remember { mutableStateOf(IntSize.Zero) }

    val bitmapPronto = (previa as? PreviaDoRecorte.Pronta)?.bitmap
    val zoomMaximo = bitmapPronto?.let { PreparadorDeJpegDaFoto.zoomMaximoPermitido(it.width, it.height) } ?: 1.0
    val podeConfirmar = bitmapPronto != null && tamanhoQuadro.width > 0 && tamanhoQuadro.height > 0

    LaunchedEffect(referencia, carregarPrevia) {
        previa = PreviaDoRecorte.Carregando
        val lida = if (carregarPrevia != null) {
            runCatching { carregarPrevia(referencia) }.getOrNull()
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val origem = ImageDecoder.createSource(contexto.contentResolver, Uri.parse(referencia))
                    ImageDecoder.decodeBitmap(origem) { decoder, info, _ ->
                        val medidas = PreparadorDeJpegDaFoto.medidasFinais(info.size.width, info.size.height, ladoMaximo = 1024)
                        decoder.setTargetSize(medidas.largura, medidas.altura)
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                }.getOrNull()
            }
        }
        previa = if (lida != null && lida.width > 0 && lida.height > 0) {
            PreviaDoRecorte.Pronta(lida)
        } else {
            PreviaDoRecorte.Falhou
        }
    }

    fun aplicarLimites(novoZoom: Double, tx: Double, ty: Double) {
        val zoomSeguro = novoZoom.coerceIn(1.0, zoomMaximo)
        zoom = zoomSeguro
        val img = bitmapPronto
        val lado = tamanhoQuadro.width.toDouble()
        if (img != null && lado > 0.0) {
            val (xLim, yLim) = GeometriaDoRecorte.limitarDeslocamento(tx, ty, img.width, img.height, lado, zoomSeguro)
            deslocamentoX = xLim.toFloat()
            deslocamentoY = yLim.toFloat()
        } else {
            deslocamentoX = 0f
            deslocamentoY = 0f
        }
    }

    Scaffold(
        containerColor = cores.fundo,
        topBar = { BarraDeTopoDoPerfil(aoVoltar = aoCancelar) },
        bottomBar = {
            RodapeAncorado {
                if (previa is PreviaDoRecorte.Falhou) {
                    MensagemJuntoAoBotao(TextosDaFotoDePerfil.ERRO_IMAGEM_INVALIDA)
                }
                BotaoPrimario(
                    texto = TextosDaFotoDePerfil.RECORTE_USAR,
                    aoClicar = {
                        val img = bitmapPronto ?: return@BotaoPrimario
                        val lado = tamanhoQuadro.width.toDouble()
                        if (lado <= 0.0 || tamanhoQuadro.height <= 0) return@BotaoPrimario
                        aoConfirmar(
                            GeometriaDoRecorte.recorteDeDeslocamento(
                                tx = deslocamentoX.toDouble(),
                                ty = deslocamentoY.toDouble(),
                                larguraImagem = img.width,
                                alturaImagem = img.height,
                                ladoQuadro = lado,
                                zoom = zoom.coerceIn(1.0, zoomMaximo),
                            ),
                        )
                    },
                    habilitado = podeConfirmar,
                    modifier = Modifier.fillMaxWidth().testTag("confirmar-recorte-foto"),
                )
                BotaoSecundario(
                    texto = TextosDaFotoDePerfil.CANCELAR,
                    aoClicar = aoCancelar,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) { preenchimento ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FrilaEspacamento.grupo, vertical = FrilaEspacamento.item),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TituloDaTela(TextosDaFotoDePerfil.RECORTE_TITULO)
            Corpo(TextosDaFotoDePerfil.RECORTE_INSTRUCAO)
            val forma = RoundedCornerShape(FrilaRaios.pequeno)
            Box(
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(forma)
                    .background(cores.superficie)
                    .border(2.dp, cores.borda, forma)
                    .onSizeChanged { novoTamanho ->
                        tamanhoQuadro = novoTamanho
                        aplicarLimites(zoom, deslocamentoX.toDouble(), deslocamentoY.toDouble())
                    }
                    .pointerInput(referencia, bitmapPronto, tamanhoQuadro) {
                        if (bitmapPronto == null) return@pointerInput
                        detectTransformGestures { _, pan, zoomChange, _ ->
                            aplicarLimites(
                                novoZoom = zoom * zoomChange,
                                tx = deslocamentoX.toDouble() + pan.x,
                                ty = deslocamentoY.toDouble() + pan.y,
                            )
                        }
                    }
                    .semantics { contentDescription = TextosDaFotoDePerfil.RECORTE_AREA }
                    .testTag("area-recorte-foto"),
                contentAlignment = Alignment.Center,
            ) {
                when (val estadoPrevia = previa) {
                    PreviaDoRecorte.Carregando -> EstadoCarregando(mensagem = TextosDaFotoDePerfil.PREPARANDO)
                    PreviaDoRecorte.Falhou -> Unit
                    is PreviaDoRecorte.Pronta -> {
                        val lado = tamanhoQuadro.width.toDouble()
                        if (lado > 0.0) {
                            val dim = GeometriaDoRecorte.dimensoesDesenhadas(
                                estadoPrevia.bitmap.width,
                                estadoPrevia.bitmap.height,
                                lado,
                                zoom,
                            )
                            val larguraDp = with(densidade) { dim.largura.toFloat().toDp() }
                            val alturaDp = with(densidade) { dim.altura.toFloat().toDp() }
                            Image(
                                bitmap = estadoPrevia.bitmap.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier
                                    .requiredSize(width = larguraDp, height = alturaDp)
                                    .graphicsLayer(
                                        translationX = deslocamentoX,
                                        translationY = deslocamentoY,
                                    ),
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
            ) {
                BotaoSecundario(
                    texto = TextosDaFotoDePerfil.RECORTE_AFASTAR,
                    aoClicar = { aplicarLimites(zoom - 0.25, deslocamentoX.toDouble(), deslocamentoY.toDouble()) },
                    habilitado = podeConfirmar && zoom > 1.0,
                    modifier = Modifier.weight(1f),
                )
                BotaoSecundario(
                    texto = TextosDaFotoDePerfil.RECORTE_APROXIMAR,
                    aoClicar = { aplicarLimites(zoom + 0.25, deslocamentoX.toDouble(), deslocamentoY.toDouble()) },
                    habilitado = podeConfirmar && zoom < zoomMaximo,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun Subtitulo(texto: String) {
    Text(
        texto,
        style = FrilaTipo.nome,
        color = FrilaTema.cores.tinta,
        modifier = Modifier.fillMaxWidth().semantics { heading() },
    )
}

@Composable
private fun Corpo(texto: String) {
    Text(texto, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta, modifier = Modifier.fillMaxWidth())
}

/** Liga a tela ao [FotoDePerfilViewModel] e ao seletor de fotos do sistema (nenhuma permissão: o seletor só entrega a foto escolhida). A fiação é do L1-7. */
@Composable
fun TelaFotoDePerfilConectada(
    viewModel: FotoDePerfilViewModel,
    aoVoltar: (() -> Unit)? = null,
    recursoLigado: Boolean = true,
) {
    val etapa by viewModel.etapa.collectAsState()
    val situacao by viewModel.situacao.collectAsState()
    val contexto = LocalContext.current
    val cameraDisponivel = remember(contexto) { CameraFotoDePerfil.disponivel(contexto) }
    var destinoCamera by remember { mutableStateOf<CameraFotoDePerfil.DestinoTemporario?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            CameraFotoDePerfil.limparTemporario(destinoCamera)
            destinoCamera = null
        }
    }

    LaunchedEffect(viewModel, recursoLigado) {
        viewModel.definirRecursoLigado(recursoLigado)
        viewModel.carregar()
    }
    val seletor = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.selecionarParaRecorte(uri.toString())
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { sucesso ->
        val pendente = destinoCamera
        destinoCamera = null
        CameraFotoDePerfil.processarResultado(sucesso, pendente) { uri ->
            viewModel.selecionarParaRecorte(
                referencia = uri.toString(),
                aoEncerrarReferencia = { CameraFotoDePerfil.limparTemporario(pendente) },
            )
        }
    }
    TelaFotoDePerfil(
        etapa = etapa,
        aoEscolherFoto = { seletor.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        aoTirarFoto = if (cameraDisponivel) {
            {
                CameraFotoDePerfil.limparTemporario(destinoCamera)
                val destino = CameraFotoDePerfil.criarDestino(contexto)
                if (destino != null) {
                    destinoCamera = destino
                    camera.launch(destino.uri)
                }
            }
        } else {
            null
        },
        aoEnviarMesmoAssim = viewModel::enviarMesmoAssim,
        aoEscolherOutra = viewModel::escolherOutra,
        aoTentarDeNovo = viewModel::tentarDeNovo,
        aoVoltar = aoVoltar,
        situacao = situacao,
        aoPedirNovaAnalise = viewModel::pedirNovaAnalise,
        aoRemoverFoto = viewModel::remover,
        aoTentarLimparFotoLocalNovamente = viewModel::tentarLimparFotoLocalNovamente,
        aoConfirmarRecorte = viewModel::confirmarRecorte,
        aoCancelarRecorte = viewModel::cancelarRecorte,
    )
}
