package br.com.frila.feature.turnos

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.frila.core.designsystem.componentes.AcaoDiscreta
import br.com.frila.core.designsystem.componentes.AvisoFrila
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.BotaoVerNoMapa
import br.com.frila.core.designsystem.componentes.CartaoFrila
import br.com.frila.core.designsystem.componentes.ChipFrila
import br.com.frila.core.designsystem.componentes.EstadoErro
import br.com.frila.core.designsystem.componentes.EstadoVazio
import br.com.frila.core.designsystem.componentes.FrilaSkeleton
import br.com.frila.core.designsystem.componentes.IndicadorCarregando
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.componentes.TomAviso
import br.com.frila.core.designsystem.componentes.focoAcessivelFrila
import br.com.frila.core.designsystem.componentes.linkDoMapa
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaRaios
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.dominio.modelo.ComprovanteCheckin
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import br.com.frila.core.dominio.regra.foiRemovido
import br.com.frila.core.localizacao.abrirConfiguracoesComFallback
import br.com.frila.core.localizacao.criarIntentConfiguracoesApp
import br.com.frila.core.localizacao.criarIntentConfiguracoesGps
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive

/** Estados do turno em que o check-in ainda pode ser feito (RF13). */
private const val ESTADO_CHECKIN_DISPONIVEL = "confirmada"

/**
 * Meus Turnos (T7 do desenho): cada turno é um cartão de status com selo, casa, dia e horário, a linha de etapas e o
 * que a pessoa faz agora (avisar que está a caminho, fazer o check-in, digitar o código da casa, fazer o check-out,
 * avaliar). Cancelar e denunciar ficam no fim do cartão, em ação discreta. Só um botão laranja por cartão.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelaMeusTurnos(
    viewModel: MeusTurnosViewModel,
    criarCheckinViewModel: @Composable (turno: ItemTurno) -> CheckinViewModel,
    modifier: Modifier = Modifier,
    aoAbrirAvaliacao: (turnoId: String) -> Unit = {},
    relogio: () -> Instant = { Instant.now() },
    /** C0-9: denunciar a casa do turno (id do perfil público, id do turno), como o iOS. Nulo esconde o botão. */
    aoDenunciarEstabelecimento: ((estabelecimentoId: String, turnoId: String) -> Unit)? = null,
    /** I1PonzKJ: ids dos estabelecimentos que o profissional bloqueou nesta sessão; o cartão do turno deles diz isso, como o iOS. */
    estabelecimentosBloqueados: Set<String> = emptySet(),
    /** Pedir ajuda com o turno (relato de ocorrência, RF12/RN15), como a folha de suporte do iOS. Nulo esconde o botão. */
    aoPedirSuporte: ((turnoId: String) -> Unit)? = null,
    /** L2-1: "Estou a caminho" no turno confirmado. Nulo esconde o botão (a fiação é o L2-8); a regra da janela é do [podeAvisarACaminho]. */
    aoAvisarACaminho: ((turno: ItemTurno) -> Unit)? = null,
    /** Falso na tela raiz (aba "Meus turnos"): a aba já diz onde a pessoa está, e a lista é o primeiro elemento. */
    comTitulo: Boolean = true,
    /** A espera até o `fim` previsto que libera a avaliação (#672): um `delay` em produção, e o teste a controla (como o `dormir` do iOS). */
    esperar: suspend (milissegundos: Long) -> Unit = { delay(it) },
    turnoId: String? = null,
    focoInicialJaConsumido: Boolean = false,
    aoConsumirFocoInicial: () -> Unit = {},
) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var comprovanteParaExibir by remember { mutableStateOf<ComprovanteCheckin?>(null) }

    LaunchedEffect(estado.mensagemFeedback) {
        estado.mensagemFeedback?.let {
            snackbar.showSnackbar(it)
            viewModel.consumirFeedback()
        }
    }

    // Fica aqui, e não na lista, para quem voltar do cancelamento achar o turno onde o deixou.
    val posicaoDaLista = rememberLazyListState()
    var focoInicialAplicado by key(turnoId) {
        rememberSaveable { mutableStateOf(focoInicialJaConsumido) }
    }
    var indiceAlvoParaFocar by remember(turnoId) { mutableStateOf<Int?>(null) }
    var cartaoAlvoPosicionado by remember(turnoId) { mutableStateOf(false) }
    val focoDoTurnoAlvo = remember(turnoId) { FocusRequester() }
    val consumoExternoAtual by rememberUpdatedState(aoConsumirFocoInicial)
    val estadoAtual by rememberUpdatedState(estado)

    fun consumirFocoInicial() {
        if (!focoInicialAplicado) {
            focoInicialAplicado = true
            indiceAlvoParaFocar = null
            consumoExternoAtual()
        }
    }

    LaunchedEffect(focoInicialJaConsumido) {
        if (focoInicialJaConsumido) {
            focoInicialAplicado = true
            indiceAlvoParaFocar = null
        }
    }

    LaunchedEffect(turnoId, posicaoDaLista) {
        if (turnoId.isNullOrBlank()) return@LaunchedEffect
        posicaoDaLista.interactionSource.interactions.collect { interacao ->
            if (interacao is DragInteraction.Start) {
                consumirFocoInicial()
            }
        }
    }

    LaunchedEffect(turnoId, focoInicialAplicado, estado.status) {
        if (turnoId.isNullOrBlank() || focoInicialAplicado || estado.status != StatusMeusTurnos.SUCESSO) {
            return@LaunchedEffect
        }
        val inicial = estadoAtual
        val emAgendados = inicial.agendados.any { it.turnoId == turnoId }
        val emHistorico = !emAgendados && inicial.historicoCompleto.any { it.turnoId == turnoId }
        if (!emAgendados && !emHistorico) return@LaunchedEffect

        val abaAlvo = if (emAgendados) AbaDeTurnos.AGENDADOS else AbaDeTurnos.HISTORICO
        if (estadoAtual.abaSelecionada != abaAlvo) {
            viewModel.aoSelecionarAba(abaAlvo)
            snapshotFlow { estadoAtual.abaSelecionada }.first { it == abaAlvo }
        }

        while (true) {
            val atual = estadoAtual
            val indice = atual.itensDaAbaAtual.indexOfFirst { it.turnoId == turnoId }
            if (indice >= 0) {
                withFrameNanos { }
                posicaoDaLista.scrollToItem(indice)
                indiceAlvoParaFocar = indice
                break
            }
            if (abaAlvo != AbaDeTurnos.HISTORICO || !atual.temMaisHistorico) break
            if (!atual.carregandoMaisHistorico) {
                viewModel.carregarMaisHistorico()
            }
            snapshotFlow { estadoAtual }.first { novo ->
                novo.itensDaAbaAtual.any { it.turnoId == turnoId } ||
                    (!novo.carregandoMaisHistorico && novo.paginaHistorico > atual.paginaHistorico) ||
                    !novo.temMaisHistorico
            }
        }
    }

    LaunchedEffect(turnoId, focoInicialAplicado, indiceAlvoParaFocar, cartaoAlvoPosicionado) {
        if (turnoId.isNullOrBlank() || focoInicialAplicado || indiceAlvoParaFocar == null || !cartaoAlvoPosicionado) {
            return@LaunchedEffect
        }
        withFrameNanos { }
        if (!focoInicialAplicado) {
            runCatching { focoDoTurnoAlvo.requestFocus() }
            consumirFocoInicial()
        }
    }
    estado.cancelamento?.let { cancelamento ->
        val casaId = cancelamento.turno.contraparteId
        TelaCancelarTurno(
            estado = cancelamento,
            aoSelecionarMotivo = viewModel::selecionarMotivo,
            aoAtualizarDetalhes = viewModel::atualizarDetalhes,
            aoConfirmar = { viewModel.confirmarCancelamento() },
            aoVoltar = viewModel::fecharCancelamento,
            aoDenunciar = if (casaId != null && aoDenunciarEstabelecimento != null) {
                {
                    viewModel.fecharCancelamento()
                    aoDenunciarEstabelecimento(casaId, cancelamento.turno.turnoId)
                }
            } else {
                null
            },
            aoPedirAjuda = aoPedirSuporte?.let { abrir ->
                {
                    viewModel.fecharCancelamento()
                    abrir(cancelamento.turno.turnoId)
                }
            },
            modifier = modifier,
        )
        return
    }

    Scaffold(
        modifier = modifier,
        containerColor = FrilaTema.cores.fundo,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { paddingInterno ->
        PullToRefreshBox(
            isRefreshing = estado.atualizando,
            onRefresh = viewModel::atualizar,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingInterno)
                .semantics {
                    contentDescription = if (estado.atualizando) "Atualizando turnos" else "Meus turnos"
                },
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (comTitulo) {
                    TituloDaTela(
                        texto = "Meus Turnos",
                        modifier = Modifier.padding(
                            start = FrilaEspacamento.grupo,
                            end = FrilaEspacamento.grupo,
                            top = FrilaEspacamento.bloco,
                        ),
                    )
                }
                // Agendados e Histórico: as duas faixas são um filtro da mesma lista, uma marcada por vez.
                // Com letra grande, o que não cabe desce inteiro para a linha de baixo, em vez de partir a palavra (T50).
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = FrilaEspacamento.grupo, vertical = FrilaEspacamento.item)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
                    verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
                ) {
                    ChipFrila(
                        texto = "Agendados",
                        selecionado = estado.abaSelecionada == AbaDeTurnos.AGENDADOS,
                        aoClicar = {
                            consumirFocoInicial()
                            viewModel.aoSelecionarAba(AbaDeTurnos.AGENDADOS)
                        },
                        escolhaUnica = true,
                    )
                    ChipFrila(
                        texto = "Histórico",
                        selecionado = estado.abaSelecionada == AbaDeTurnos.HISTORICO,
                        aoClicar = {
                            consumirFocoInicial()
                            viewModel.aoSelecionarAba(AbaDeTurnos.HISTORICO)
                        },
                        escolhaUnica = true,
                    )
                }

                if (estado.emCache && (estado.status == StatusMeusTurnos.SUCESSO || estado.status == StatusMeusTurnos.VAZIO)) {
                    AvisoFrila(
                        tom = TomAviso.INFORMATIVO,
                        mensagem = AVISO_CACHE_MEUS_TURNOS,
                        modifier = Modifier
                            .padding(horizontal = FrilaEspacamento.grupo)
                            .padding(bottom = FrilaEspacamento.item)
                            .testTag("aviso-cache-turnos"),
                    )
                }

                val comItens = estado.itensDaAbaAtual.isNotEmpty()
                if ((estado.status == StatusMeusTurnos.SUCESSO || estado.status == StatusMeusTurnos.VAZIO) && comItens) {
                    // A leitura que não deu certo e o turno que veio e não pôde ser lido: a lista fica, e a pessoa sabe.
                    val avisos = listOfNotNull(
                        estado.mensagemErro,
                        TextosMeusTurnos.NAO_CARREGADOS.takeIf { estado.abaSelecionada in estado.naoLidos.values },
                    )
                    avisos.forEach { aviso ->
                        AvisoFrila(
                            tom = TomAviso.ALERTA,
                            mensagem = aviso,
                            modifier = Modifier
                                .padding(horizontal = FrilaEspacamento.grupo)
                                .padding(bottom = FrilaEspacamento.item),
                        )
                    }
                }

                when (estado.status) {
                    StatusMeusTurnos.CARREGANDO -> SkeletonMeusTurnos()
                    StatusMeusTurnos.ERRO -> Erro(mensagem = estado.mensagemErro, aoTentarNovamente = viewModel::tentarNovamente)
                    // "Não há turno" só com o servidor dizendo agora: depois de uma leitura que falhou, é falha.
                    StatusMeusTurnos.VAZIO -> if (estado.mensagemErro != null) {
                        Erro(mensagem = estado.mensagemErro, aoTentarNovamente = viewModel::tentarNovamente)
                    } else {
                        Vazio(historico = estado.abaSelecionada == AbaDeTurnos.HISTORICO)
                    }
                    // A cópia do aparelho sem nada nesta aba não prova que não há turno: só o servidor diz isso.
                    StatusMeusTurnos.SUCESSO -> if (estado.itensDaAbaAtual.isEmpty() && estado.abaSelecionada in estado.naoLidos.values) {
                        Erro(mensagem = TextosMeusTurnos.FALHA_AO_CARREGAR, aoTentarNovamente = viewModel::tentarNovamente)
                    } else if ((estado.emCache || estado.mensagemErro != null) && estado.itensDaAbaAtual.isEmpty()) {
                        Erro(
                            mensagem = estado.mensagemErro ?: TextosTurnoNaoEncontrado.SEM_CONEXAO,
                            aoTentarNovamente = viewModel::tentarNovamente,
                        )
                    } else ListaDeTurnos(
                        itens = estado.itensDaAbaAtual,
                        locais = estado.locais,
                        listState = posicaoDaLista,
                        criarCheckinViewModel = criarCheckinViewModel,
                        aoAbrirAvaliacao = aoAbrirAvaliacao,
                        aoCancelar = viewModel::abrirCancelamento,
                        aoExibirComprovante = { comprovanteParaExibir = it },
                        relogio = relogio,
                        abaHistorico = estado.abaSelecionada == AbaDeTurnos.HISTORICO,
                        carregandoMaisHistorico = estado.carregandoMaisHistorico,
                        aoCarregarMaisHistorico = { viewModel.carregarMaisHistorico() },
                        aoDenunciarEstabelecimento = aoDenunciarEstabelecimento,
                        estabelecimentosBloqueados = estabelecimentosBloqueados,
                        aoPedirSuporte = aoPedirSuporte,
                        aoAvisarACaminho = aoAvisarACaminho,
                        avisandoACaminho = estado.avisandoACaminho,
                        erroACaminho = estado.erroACaminho,
                        aoLiberarAvaliacao = { viewModel.atualizarSemPiscar() },
                        recusasDeCancelar = estado.recusasDeCancelar,
                        aoDispensarRecusa = viewModel::dispensarRecusaDeCancelar,
                        esperar = esperar,
                        turnoEmFocoId = turnoId,
                        focoDoTurnoAlvo = focoDoTurnoAlvo,
                        aoPosicionarTurnoEmFoco = {
                            if (!focoInicialAplicado) cartaoAlvoPosicionado = true
                        },
                    )
                }
            }
        }
    }

    comprovanteParaExibir?.let { comprovante ->
        DialogoComprovanteCheckin(
            comprovante = comprovante,
            aoFechar = { comprovanteParaExibir = null },
        )
    }
}

@Composable
private fun ListaDeTurnos(
    itens: List<ItemTurno>,
    listState: LazyListState,
    criarCheckinViewModel: @Composable (turno: ItemTurno) -> CheckinViewModel,
    aoAbrirAvaliacao: (turnoId: String) -> Unit,
    aoCancelar: (ItemTurno) -> Unit,
    aoExibirComprovante: (ComprovanteCheckin) -> Unit,
    relogio: () -> Instant = { Instant.now() },
    abaHistorico: Boolean = false,
    carregandoMaisHistorico: Boolean = false,
    aoCarregarMaisHistorico: () -> Unit = {},
    aoDenunciarEstabelecimento: ((estabelecimentoId: String, turnoId: String) -> Unit)? = null,
    estabelecimentosBloqueados: Set<String> = emptySet(),
    aoPedirSuporte: ((turnoId: String) -> Unit)? = null,
    aoAvisarACaminho: ((turno: ItemTurno) -> Unit)? = null,
    avisandoACaminho: String? = null,
    erroACaminho: ErroDoACaminho? = null,
    aoLiberarAvaliacao: () -> Unit = {},
    recusasDeCancelar: Map<String, RecusaDeCancelarTurno> = emptyMap(),
    aoDispensarRecusa: (turnoId: String) -> Unit = {},
    esperar: suspend (milissegundos: Long) -> Unit = { delay(it) },
    turnoEmFocoId: String? = null,
    focoDoTurnoAlvo: FocusRequester? = null,
    aoPosicionarTurnoEmFoco: (() -> Unit)? = null,
    locais: Map<String, LocalDoTurno> = emptyMap(),
) {
    if (itens.isEmpty()) {
        Vazio(historico = abaHistorico)
        return
    }

    // RF16: gatilho de rolagem infinita — quando faltam 2 itens para o fim da lista do
    // histórico, pede a próxima fatia. derivedStateOf evita recompor a cada frame de scroll.
    val deveCarregarMais by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val ultimoVisivel = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && ultimoVisivel >= total - 2
        }
    }

    LaunchedEffect(deveCarregarMais, abaHistorico) {
        if (deveCarregarMais && abaHistorico) {
            aoCarregarMaisHistorico()
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(
            start = FrilaEspacamento.grupo,
            end = FrilaEspacamento.grupo,
            top = FrilaEspacamento.item,
            bottom = FrilaEspacamento.grupo,
        ),
        verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco),
        modifier = Modifier.testTag("lista-de-turnos"),
    ) {
        items(itens, key = { it.turnoId }) { daLista ->
            // Um lugar só: cabeçalho, mapa, ajuda, metros, ações e código leem deste turno.
            val turno = daLista.comOLocal(locais[daLista.turnoId])
            CartaoDoTurno(
                turno = turno,
                criarCheckinViewModel = criarCheckinViewModel,
                aoAbrirAvaliacao = aoAbrirAvaliacao,
                aoCancelar = aoCancelar,
                aoExibirComprovante = aoExibirComprovante,
                relogio = relogio,
                aoDenunciarEstabelecimento = aoDenunciarEstabelecimento,
                estabelecimentoBloqueado = turno.contraparteId in estabelecimentosBloqueados,
                aoPedirSuporte = aoPedirSuporte,
                aoAvisarACaminho = aoAvisarACaminho,
                avisandoACaminho = avisandoACaminho,
                erroACaminho = erroACaminho,
                aoLiberarAvaliacao = aoLiberarAvaliacao,
                recusaDeCancelar = recusasDeCancelar[turno.turnoId],
                aoDispensarRecusa = { aoDispensarRecusa(turno.turnoId) },
                esperar = esperar,
                turnoEmFocoId = turnoEmFocoId,
                focoDoTurnoAlvo = focoDoTurnoAlvo,
                aoPosicionarTurnoEmFoco = aoPosicionarTurnoEmFoco,
            )
        }
        if (abaHistorico && carregandoMaisHistorico) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(FrilaEspacamento.item),
                    contentAlignment = Alignment.Center,
                ) {
                    IndicadorCarregando(modifier = Modifier.padding(FrilaEspacamento.junto))
                }
            }
        }
    }
}

/**
 * O estado da contagem até a janela de check-in do turno confirmado. Recalcula a cada segundo enquanto a janela não
 * abriu, e para quando ela abre ou o turno acaba.
 */
@Composable
private fun lembrarContagem(turno: ItemTurno, relogio: () -> Instant): EstadoContagemRegressiva {
    var estadoContagem by remember(turno.inicio, turno.fim) {
        mutableStateOf(CalculadorContagemRegressiva.calcular(turno.inicio, turno.fim, relogio()))
    }

    LaunchedEffect(turno.inicio, turno.fim) {
        while (isActive) {
            val novoEstado = CalculadorContagemRegressiva.calcular(turno.inicio, turno.fim, relogio())
            estadoContagem = novoEstado
            if (novoEstado !is EstadoContagemRegressiva.AguardandoJanela) break
            delay(1000L)
        }
    }
    return estadoContagem
}

/**
 * Um turno da lista: o cartão de status e, dentro dele, na ordem em que a pessoa precisa: avisar que está a caminho,
 * a presença (contagem, check-in, código da casa, check-out), a avaliação e as ações discretas (cancelar, denunciar).
 *
 * Laranja: um só botão por cartão. "Estou a caminho" vence enquanto é oferecido (e o check-in vira secundário, como
 * o "Marcar presença" da T4); depois, o check-in (64dp) ou o código da casa; o check-out só é primário quando nada
 * disso está em jogo.
 */
@Composable
private fun CartaoDoTurno(
    turno: ItemTurno,
    criarCheckinViewModel: @Composable (turno: ItemTurno) -> CheckinViewModel,
    aoAbrirAvaliacao: (turnoId: String) -> Unit,
    aoCancelar: (ItemTurno) -> Unit,
    aoExibirComprovante: (ComprovanteCheckin) -> Unit,
    relogio: () -> Instant,
    aoDenunciarEstabelecimento: ((estabelecimentoId: String, turnoId: String) -> Unit)?,
    estabelecimentoBloqueado: Boolean,
    aoPedirSuporte: ((turnoId: String) -> Unit)?,
    aoAvisarACaminho: ((turno: ItemTurno) -> Unit)?,
    avisandoACaminho: String?,
    erroACaminho: ErroDoACaminho?,
    aoLiberarAvaliacao: () -> Unit = {},
    recusaDeCancelar: RecusaDeCancelarTurno? = null,
    aoDispensarRecusa: () -> Unit = {},
    esperar: suspend (milissegundos: Long) -> Unit = { delay(it) },
    turnoEmFocoId: String? = null,
    focoDoTurnoAlvo: FocusRequester? = null,
    aoPosicionarTurnoEmFoco: (() -> Unit)? = null,
) {
    val confirmado = turno.estado == ESTADO_CHECKIN_DISPONIVEL
    val contagem = if (confirmado) lembrarContagem(turno, relogio) else null
    // O check-in só nasce quando a janela abre (como antes): a contagem não cria o ViewModel do turno.
    // Turno encerrado sem saída gravada: o ViewModel relê a fila, para dizer se o check-out guardado foi recusado.
    val encerradoSemSaida = turno.estado == "cumprida" && turno.checkoutEm == null
    val viewModel = if (encerradoSemSaida || (contagem != null && contagem !is EstadoContagemRegressiva.AguardandoJanela)) {
        criarCheckinViewModel(turno)
    } else {
        null
    }
    val estadoCheckin = viewModel?.estado?.collectAsStateWithLifecycle()?.value?.comOServidor(turno)
    val comprovante = estadoCheckin?.comprovante ?: turno.comprovante
    // Quem já chegou não está a caminho: o check-in feito agora, ou na fila, ainda não está na lista lida do servidor.
    val jaChegou = estadoCheckin != null && checkinFeitoOuNaFila(turno, estadoCheckin)
    val aCaminhoOferecido = confirmado && aoAvisarACaminho != null && !jaChegou && podeAvisarACaminho(turno, relogio())
    val presencaPendente = comprovante?.tipoVerificacao == TipoVerificacaoCheckin.MANUAL_PENDENTE ||
        estadoCheckin?.status == StatusCheckin.MANUAL_PENDENTE
    val modifierDoCartao = if (turno.turnoId == turnoEmFocoId && focoDoTurnoAlvo != null) {
        Modifier
            .testTag("cartao-turno-${turno.turnoId}")
            .focoAcessivelFrila(forma = RoundedCornerShape(FrilaRaios.cartao))
            .focusRequester(focoDoTurnoAlvo)
            .focusable()
            .onGloballyPositioned { aoPosicionarTurnoEmFoco?.invoke() }
    } else {
        Modifier.testTag("cartao-turno-${turno.turnoId}")
    }

    CartaoDeStatusDoTurno(turno = turno, selo = seloDoTurno(turno, comprovante, horaDaSaida(turno, estadoCheckin)), modifier = modifierDoCartao) {
        // O pedido de cancelar esperou a internet e foi recusado depois: a folha pode já estar fechada, então o aviso fica no cartão.
        recusaDeCancelar?.let {
            AvisoFrila(
                tom = TomAviso.ERRO,
                mensagem = it.mensagem,
                modifier = Modifier.testTag("recusa-de-cancelar-${turno.turnoId}"),
                aoDispensar = aoDispensarRecusa,
            )
        }
        // O ponto só vem no turno confirmado ou verificado (contrato, `VagaResumo.ponto`): é ele que libera o atalho.
        val ponto = turno.pontoDaVaga
        val local = turno.local
        if (ponto != null && !local.isNullOrBlank() && !foiRemovido(local)) {
            BotaoVerNoMapa(link = linkDoMapa(local, ponto.latitude, ponto.longitude))
        }
        if (confirmado && aoAvisarACaminho != null && (turno.aCaminhoEm != null || !jaChegou)) {
            SecaoACaminho(
                turno = turno,
                avisando = avisandoACaminho == turno.turnoId,
                mensagemErro = erroACaminho?.takeIf { it.turnoId == turno.turnoId }?.mensagem,
                aoAvisar = { aoAvisarACaminho(turno) },
                agora = relogio(),
            )
        }
        when (contagem) {
            is EstadoContagemRegressiva.AguardandoJanela -> BlocoContagemRegressiva(texto = contagem.textoFormatado)
            is EstadoContagemRegressiva.JanelaAberta -> if (viewModel != null) {
                SecaoDeCheckin(
                    turno = turno,
                    viewModel = viewModel,
                    aoExibirComprovante = aoExibirComprovante,
                    destaque = !aCaminhoOferecido,
                )
                SecaoDeCheckout(turno = turno, viewModel = viewModel, relogio = relogio, esperar = esperar, destaque = !aCaminhoOferecido && !presencaPendente)
            }
            // Turno finalizado não exibe check-in nem cancelamento. L1-4: o check-out ainda vale até 60 min depois do fim.
            is EstadoContagemRegressiva.TurnoFinalizado -> if (viewModel != null) {
                SecaoDeCheckout(turno = turno, viewModel = viewModel, relogio = relogio, esperar = esperar, destaque = !presencaPendente)
            }
            null -> {
                // A equipe só confirma com o turno já cumprido, que não tem seção de chegada: entram a frase e o comprovante do
                // servidor, sem ação, antes do aviso da saída (a ordem do iPhone).
                val daEquipe = turno.comprovante?.takeIf { turno.estado == "cumprida" && it.fraseDaEquipe != null }
                if (daEquipe != null) {
                    FatoDoCheckin(texto = daEquipe.descricao, descricao = daEquipe.descricao)
                    BotaoVerComprovante { aoExibirComprovante(daEquipe) }
                }
                if (encerradoSemSaida) estadoCheckin?.avisoCheckout?.let { MensagemDeAcao(texto = it) }
            }
        }
        // Agendamento pontual (sem polling): espera o `fim` previsto com a tela aberta, esconde o aviso e relê os turnos para o
        // servidor confirmar `pode_avaliar`. O aviso some mesmo se a releitura falhar, para não ficar uma hora que já passou.
        val liberaEm = liberacaoDaAvaliacao(turno, comprovante, relogio())
        var liberacaoPassou by remember(liberaEm) { mutableStateOf(false) }
        LaunchedEffect(liberaEm) {
            if (liberaEm != null) {
                val espera = Duration.between(relogio(), liberaEm).toMillis()
                if (espera > 0) esperar(espera)
                liberacaoPassou = true
                aoLiberarAvaliacao()
            }
        }
        SecaoDeAvaliacao(turno = turno, liberaEm = liberaEm.takeUnless { liberacaoPassou }, aoAbrirAvaliacao = aoAbrirAvaliacao)

        // Quem já chegou não cancela, como no iPhone (`podeCancelar`) e na web, mesmo com a chegada ainda pendente ou na fila: um toque
        // viraria falta de quem foi.
        val chegou = turno.comprovante != null || turno.checkoutEm != null ||
            jaChegou || estadoCheckin?.status == StatusCheckin.REGISTRANDO
        val podeCancelar = !chegou && recusaDeCancelar?.semVolta != true &&
            (contagem is EstadoContagemRegressiva.AguardandoJanela || contagem is EstadoContagemRegressiva.JanelaAberta)
        val casaId = turno.contraparteId
        val podeDenunciar = aoDenunciarEstabelecimento != null && casaId != null
        if (podeCancelar || podeDenunciar || aoPedirSuporte != null || estabelecimentoBloqueado) {
            Spacer(modifier = Modifier.height(FrilaEspacamento.item))
            Column {
                if (estabelecimentoBloqueado) {
                    // iOS: "Você bloqueou este estabelecimento", logo acima das ações de segurança do turno.
                    Text(
                        text = TextosMeusTurnos.VOCE_BLOQUEOU_ESTABELECIMENTO,
                        style = FrilaTipo.apoio,
                        color = FrilaTema.cores.tintaSuave,
                        modifier = Modifier.testTag("turno-estabelecimento-bloqueado"),
                    )
                }
                if (podeCancelar) {
                    AcaoDiscreta(texto = "Cancelar turno", aoClicar = { aoCancelar(turno) })
                }
                if (aoPedirSuporte != null) {
                    AcaoDiscreta(
                        texto = "Pedir ajuda com o turno",
                        aoClicar = { aoPedirSuporte(turno.turnoId) },
                        modifier = Modifier.semantics { contentDescription = "Pedir ajuda com o turno em ${turno.estabelecimentoNome}" },
                    )
                }
                if (podeDenunciar && casaId != null && aoDenunciarEstabelecimento != null) {
                    AcaoDiscreta(
                        texto = "Denunciar",
                        aoClicar = { aoDenunciarEstabelecimento(casaId, turno.turnoId) },
                        modifier = Modifier.semantics { contentDescription = "Denunciar ${turno.estabelecimentoNome}" },
                    )
                }
            }
        }
    }
}

/** Aviso de que o check-in ainda não abriu: quanto falta, em apoio, num bloco neutro (sem laranja nem alerta). */
@Composable
fun BlocoContagemRegressiva(
    texto: String,
    modifier: Modifier = Modifier,
) {
    val cores = FrilaTema.cores
    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "Check-in abre em: $texto"
            }
            .background(cores.superficiePressionada, RoundedCornerShape(FrilaRaios.interno))
            .padding(FrilaEspacamento.bloco),
        verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto),
    ) {
        Text(
            text = "O check-in abre 1 hora antes do início do turno.",
            style = FrilaTipo.apoio,
            color = cores.tintaSuave,
        )
        Text(
            text = "Check-in abre em $texto",
            style = FrilaTipo.corpo,
            color = cores.tinta,
        )
    }
}

/**
 * Diálogo defensivo (RN06/RN22): antes de tentar o check-in geolocalizado, explica a pendência
 * (permissão ou GPS) e deixa claro que o check-in manual segue disponível, sem bloquear o toque.
 */
@Composable
private fun DialogoDefensivoLocalizacao(
    dialogo: DialogoDefensivoLocalizacao,
    distanciaLonge: Int?,
    /** Abrir as Configurações (permissão, GPS) ou, na leitura imprecisa e longe do local, tentar o GPS de novo. */
    aoAcaoPrincipal: () -> Unit,
    aoContinuarManual: () -> Unit,
    aoDispensar: () -> Unit,
) {
    val (titulo, texto, textoBotaoPrimario) = when (dialogo) {
        DialogoDefensivoLocalizacao.PERMISSAO_NEGADA -> Triple(
            "Permissão de localização",
            "Para confirmar sua presença automaticamente, o Frila precisa da sua localização no " +
                "momento do check-in. Sem ela, você ainda pode registrar o check-in manual, que fica " +
                "pendente até o contratante confirmar.",
            "Abrir configurações",
        )
        DialogoDefensivoLocalizacao.GPS_DESLIGADO -> Triple(
            "GPS desativado",
            "A localização do seu aparelho está desativada. Ative-a para confirmar sua presença " +
                "automaticamente, ou continue com o check-in manual, que fica pendente até o " +
                "contratante confirmar.",
            "Ativar GPS",
        )
        // PPauT5Ll: como o `.semGPS(.semSinal)` do iOS (TextosDaPresenca.motivoSemSinal e manualExplicacao).
        DialogoDefensivoLocalizacao.SEM_SINAL -> Triple(
            "Localização não confirmada",
            "O GPS não respondeu em 10 segundos. Você pode tentar de novo ou fazer o check-in manual, " +
                "que fica pendente até o contratante confirmar.",
            "Tentar de novo",
        )
        // Como o `.semGPS(.imprecisa)` do iOS (TextosDaPresenca.motivoImprecisa e manualExplicacao).
        DialogoDefensivoLocalizacao.LEITURA_IMPRECISA -> Triple(
            "Localização não confirmada",
            "O sinal do GPS está fraco demais para confirmar que você está no endereço. Você pode tentar " +
                "de novo ou fazer o check-in manual, que fica pendente até o contratante confirmar.",
            "Tentar de novo",
        )
        // Como o `.semGPS(.longe)` do iOS (TextosDaPresenca.motivoLonge e manualExplicacao).
        DialogoDefensivoLocalizacao.LONGE_DO_LOCAL -> Triple(
            "Localização não confirmada",
            "O GPS indica que você está a cerca de ${CheckinViewModel.metrosPorExtenso(distanciaLonge ?: CheckinViewModel.LIMITE_METROS)} m " +
                "do endereço da vaga. Quando chegar, tente de novo. Você também pode fazer o check-in manual, que fica " +
                "pendente até o contratante confirmar.",
            "Tentar de novo",
        )
    }

    AlertDialog(
        onDismissRequest = aoDispensar,
        title = { Text(titulo, modifier = Modifier.semantics { heading() }) },
        text = { Text(texto, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta) },
        confirmButton = {
            BotoesDoDialogo {
                BotaoPrimario(texto = textoBotaoPrimario, aoClicar = aoAcaoPrincipal, modifier = Modifier.fillMaxWidth())
                BotaoSecundario(texto = "Continuar manual", aoClicar = aoContinuarManual, modifier = Modifier.fillMaxWidth())
            }
        },
    )
}

/**
 * RF15/RN11: avaliação binária de turno cumprido. Um voto por lado, sem nota, sem repetição. A resposta já dada é
 * só um fato em apoio; "Avaliar turno" é botão secundário (o laranja do cartão é de quem avança no turno).
 */
@Composable
private fun SecaoDeAvaliacao(turno: ItemTurno, liberaEm: Instant?, aoAbrirAvaliacao: (turnoId: String) -> Unit) {
    val resposta = turno.avaliacaoResposta
    when {
        resposta != null -> Text(
            text = if (resposta) "Você recomendou este local" else "Você não recomendou este local",
            style = FrilaTipo.apoio,
            color = FrilaTema.cores.tintaSuave,
        )
        turno.podeAvaliar -> BotaoSecundario(
            texto = "Avaliar turno",
            aoClicar = { aoAbrirAvaliacao(turno.turnoId) },
            modifier = Modifier.fillMaxWidth(),
        )
        liberaEm != null -> Text(
            text = TextosAvaliacao.liberaAs(horaDaLiberacao(liberaEm)),
            style = FrilaTipo.apoio,
            color = FrilaTema.cores.tintaSuave,
            modifier = Modifier.testTag("aviso-liberacao-avaliacao"),
        )
    }
}

/**
 * Textos normativos do check-in presencial (RF13/RN06/RN22, paridade iOS TextosDaPresenca.swift:42-51).
 */
object TextosCheckin {
    const val REGISTRANDO = "Registrando check-in…"
    const val CHECKIN_VERIFICADO = "Check-in verificado"
    const val CHECKIN_MANUAL_CONFIRMADO = "Check-in manual confirmado"
    const val CHECKIN_MANUAL_PENDENTE = "Check-in manual, aguardando confirmação do contratante"
    const val CHECKIN_SEM_VERIFICACAO = "Check-in sem verificação"
    // Os textos da web (`textos/profissional.ts`): ajudaDaNovaChegada e chegarDeNovo.
    const val NOVA_CHEGADA_AJUDA =
        "Tocou longe do local ou já faz tempo? Quando estiver no local, registre a chegada de novo para a casa conseguir gerar o código."
    const val NOVA_CHEGADA_AJUDA_SEM_ENDERECO =
        "Registre a chegada de novo para a casa conseguir gerar o código. A casa também pode confirmar a sua presença."
    const val BOTAO_NOVA_CHEGADA = "Registrar a chegada de novo"
    const val NOVA_CHEGADA_REGISTRADA = "Chegada registrada. Agora digite o código que a casa mostra."
    const val NOVA_CHEGADA_SEM_CODIGO =
        "Chegada registrada, mas a casa ainda não consegue gerar o código. Peça à casa para confirmar a sua presença."
    const val NOVA_CHEGADA_LONGE = "Você está a cerca de %s m do local. Chegue mais perto e tente de novo: a chegada não foi enviada."
    const val NOVA_CHEGADA_SEM_LOCALIZACAO =
        "Não conseguimos sua localização, e a chegada não foi enviada. Confira se a localização está ligada e liberada para o Frila, ou peça à casa para confirmar a sua presença."
    const val BOTAO_VER_COMPROVANTE = "Ver comprovante"
    const val BOTAO_FAZER_CHECKIN = "Fazer check-in"
    const val BOTAO_TENTAR_NOVAMENTE = "Tentar novamente"
    const val ERRO_PADRAO = "Não foi possível registrar o check-in."
    const val TITULO_EXPLICACAO_LOCALIZACAO = "Localização para o check-in"
    const val EXPLICACAO_LOCALIZACAO =
        "Usamos sua localização só neste momento, para medir a distância até o endereço da vaga. Só a distância é enviada."
    const val BOTAO_CONTINUAR_EXPLICACAO_LOCALIZACAO = "Continuar"
    const val BOTAO_AGORA_NAO = "Agora não"
}

/** Fina ou aproximada: o Android deixa a pessoa escolher, e a aproximada cai na regra dos 100 m. */
private val PERMISSOES_DE_LOCALIZACAO = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

/**
 * Troca o pedido de permissão do sistema num teste (o Robolectric não responde ao diálogo do sistema): recebe quem
 * trata a resposta (`true` = concedida). `null` em produção, e o pedido vai ao sistema.
 */
val LocalPedidoDePermissaoDeLocalizacao = staticCompositionLocalOf<((aoResponder: (Boolean) -> Unit) -> Unit)?> { null }

/**
 * A presença do turno (T4/T8 e o check-in por código da casa). O toque nunca confirma a presença sozinho: o botão faz
 * o check-in (GPS ou manual) e, com ele manual e pendente, a pessoa digita o código da casa ou espera a casa
 * confirmar. Mensagem de erro fica logo acima do botão, que continua ativo para tentar de novo; enquanto o check-in
 * é registrado, o botão fica no lugar, desligado, sem indicador girando.
 */
@Composable
private fun SecaoDeCheckin(
    turno: ItemTurno,
    viewModel: CheckinViewModel,
    aoExibirComprovante: (ComprovanteCheckin) -> Unit,
    destaque: Boolean,
) {
    val estadoDoAparelho by viewModel.estado.collectAsStateWithLifecycle()
    val estado = estadoDoAparelho.comOServidor(turno)
    val contexto = LocalContext.current
    val emitirFeedback = lembrarFeedbackAcaoCritica()

    LaunchedEffect(estado.comprovante) {
        // Pendente não abre sozinho: a presença ainda não vale, e o diálogo cobriria o que falta fazer (o código, a nova chegada).
        // O que veio de outro cartão também não: quem registrou já viu o comprovante lá.
        estado.comprovante?.takeIf { it.tipoVerificacao != TipoVerificacaoCheckin.MANUAL_PENDENTE && !estado.comprovanteDeOutroCartao }
            ?.let { aoExibirComprovante(it) }
    }

    val comprovanteAtivo = estado.comprovante ?: turno.comprovante

    // C0-7: sem permissão, o 1º toque pede ao sistema; a resposta volta à VM (recusa = diálogo das Configurações).
    val pedidoDeTeste = LocalPedidoDePermissaoDeLocalizacao.current
    val lancadorDePermissao = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { respostas ->
        viewModel.respostaDaPermissao(respostas.values.any { it }, turno.localDoTurno)
    }
    LaunchedEffect(estado.pedirPermissao) {
        if (estado.pedirPermissao) {
            viewModel.pedidoDePermissaoAberto()
            if (pedidoDeTeste != null) {
                pedidoDeTeste { concedida -> viewModel.respostaDaPermissao(concedida, turno.localDoTurno) }
            } else {
                lancadorDePermissao.launch(PERMISSOES_DE_LOCALIZACAO)
            }
        }
    }

    if (estado.explicarLocalizacao) {
        AlertDialog(
            onDismissRequest = { viewModel.dispensarExplicacaoDeLocalizacao() },
            title = { Text(TextosCheckin.TITULO_EXPLICACAO_LOCALIZACAO, modifier = Modifier.semantics { heading() }) },
            text = { Text(TextosCheckin.EXPLICACAO_LOCALIZACAO, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta) },
            confirmButton = {
                BotoesDoDialogo {
                    BotaoPrimario(
                        texto = TextosCheckin.BOTAO_CONTINUAR_EXPLICACAO_LOCALIZACAO,
                        aoClicar = { viewModel.confirmarExplicacaoDeLocalizacao() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    BotaoSecundario(
                        texto = TextosCheckin.BOTAO_AGORA_NAO,
                        aoClicar = { viewModel.dispensarExplicacaoDeLocalizacao() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
        )
    }

    estado.dialogoDefensivo?.let { dialogo ->
        DialogoDefensivoLocalizacao(
            dialogo = dialogo,
            distanciaLonge = estado.distanciaLonge,
            aoAcaoPrincipal = {
                when (dialogo) {
                    DialogoDefensivoLocalizacao.PERMISSAO_NEGADA ->
                        abrirConfiguracoesComFallback(contexto, criarIntentConfiguracoesApp(contexto))
                    DialogoDefensivoLocalizacao.GPS_DESLIGADO ->
                        abrirConfiguracoesComFallback(contexto, criarIntentConfiguracoesGps())
                    DialogoDefensivoLocalizacao.SEM_SINAL,
                    DialogoDefensivoLocalizacao.LEITURA_IMPRECISA,
                    DialogoDefensivoLocalizacao.LONGE_DO_LOCAL -> { emitirFeedback(); viewModel.fazerCheckin(turno.localDoTurno) }
                }
            },
            aoContinuarManual = { viewModel.prosseguirCheckinManual() },
            aoDispensar = { viewModel.dispensarDialogoDefensivo() },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
        val comprovante = comprovanteAtivo
        when {
            estado.status == StatusCheckin.REGISTRANDO -> {
                BotaoDeAcaoDoTurno(
                    texto = TextosCheckin.REGISTRANDO,
                    aoClicar = {},
                    destaque = destaque,
                    habilitado = false,
                    presenca = true,
                )
            }
            estado.status == StatusCheckin.VERIFICADO || (estado.status == StatusCheckin.OCIOSO && comprovante?.tipoVerificacao == TipoVerificacaoCheckin.GEOLOCALIZADO) -> {
                val verificado = comprovante?.fraseDaEquipe ?: TextosCheckin.CHECKIN_VERIFICADO
                FatoDoCheckin(texto = verificado, descricao = verificado)
                if (comprovante != null) {
                    BotaoVerComprovante { aoExibirComprovante(comprovante) }
                }
            }
            estado.status == StatusCheckin.OCIOSO && comprovante?.tipoVerificacao == TipoVerificacaoCheckin.MANUAL_CONFIRMADO -> {
                FatoDoCheckin(
                    texto = comprovante.fraseDaEquipe ?: TextosCheckin.CHECKIN_MANUAL_CONFIRMADO,
                    descricao = comprovante.descricao,
                )
                BotaoVerComprovante { aoExibirComprovante(comprovante) }
            }
            estado.status == StatusCheckin.MANUAL_PENDENTE || (estado.status == StatusCheckin.OCIOSO && comprovante?.tipoVerificacao == TipoVerificacaoCheckin.MANUAL_PENDENTE) -> {
                FatoDoCheckin(texto = TextosCheckin.CHECKIN_MANUAL_PENDENTE, descricao = TextosCheckin.CHECKIN_MANUAL_PENDENTE)
                if (comprovante != null) {
                    BotaoVerComprovante { aoExibirComprovante(comprovante) }
                }
                // L1-4: com a confirmação por código ligada (fiação no L1-7), o profissional digita o código da casa.
                CampoDoCodigo(turno)
                // Quem já fez o check-out (ou o tem na fila) não chega de novo, como na web (#1535).
                val saiu = turno.checkoutEm != null || estado.checkout == StatusCheckout.FEITO || estado.checkout == StatusCheckout.NA_FILA
                if (LocalCriarValidacaoDoCodigo.current != null && !saiu && viewModel.podeRegistrarChegadaDeNovo(turno.fim)) {
                    NovaChegada(
                        estado = estado,
                        ajuda = if (turno.semEndereco) TextosCheckin.NOVA_CHEGADA_AJUDA_SEM_ENDERECO else TextosCheckin.NOVA_CHEGADA_AJUDA,
                        codigoLiberado = viewModel::codigoDaCasaLiberado,
                    ) { emitirFeedback(); viewModel.registrarChegadaDeNovo(turno.localDoTurno) }
                }
            }
            estado.status == StatusCheckin.OCIOSO && comprovante?.tipoVerificacao == TipoVerificacaoCheckin.NAO_VERIFICADO -> {
                FatoDoCheckin(texto = TextosCheckin.CHECKIN_SEM_VERIFICACAO, descricao = TextosCheckin.CHECKIN_SEM_VERIFICACAO)
                BotaoVerComprovante { aoExibirComprovante(comprovante) }
            }
            estado.status == StatusCheckin.NA_FILA -> {
                val texto = estado.checkinNaFila?.let(TextosDaFilaDePresenca::checkinNaFila) ?: TextosCheckin.REGISTRANDO
                FatoDoCheckin(texto = texto, descricao = texto)
            }
            estado.status == StatusCheckin.ERRO -> {
                MensagemDeAcao(texto = estado.mensagemErro ?: TextosCheckin.ERRO_PADRAO)
                BotaoDeAcaoDoTurno(
                    texto = TextosCheckin.BOTAO_TENTAR_NOVAMENTE,
                    aoClicar = { emitirFeedback(); viewModel.fazerCheckin(turno.localDoTurno) },
                    destaque = destaque,
                    presenca = true,
                )
            }
            else -> {
                estado.avisoCheckin?.let { MensagemDeAcao(texto = it) }
                BotaoDeAcaoDoTurno(
                    texto = TextosCheckin.BOTAO_FAZER_CHECKIN,
                    aoClicar = { emitirFeedback(); viewModel.fazerCheckin(turno.localDoTurno) },
                    destaque = destaque,
                    presenca = true,
                )
            }
        }
    }
}

/** Quem tocou longe do local, ou há muito tempo, registra a chegada de novo para a casa conseguir gerar o código. */
@Composable
private fun NovaChegada(estado: EstadoCheckin, ajuda: String, codigoLiberado: () -> Boolean, aoRegistrar: () -> Unit) {
    var liberado by remember(estado.codigoLiberadoEm) { mutableStateOf(codigoLiberado()) }
    LaunchedEffect(estado.codigoLiberadoEm) {
        while (codigoLiberado()) delay(30_000)
        liberado = false
    }
    estado.avisoDaNovaChegada?.let { MensagemDeAcao(texto = it.texto, comoErro = it.ehErro) }
    if (liberado) return
    Text(ajuda, style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave)
    BotaoSecundario(
        texto = if (estado.registrandoDeNovo) TextosCheckin.REGISTRANDO else TextosCheckin.BOTAO_NOVA_CHEGADA,
        aoClicar = aoRegistrar,
        modifier = Modifier.fillMaxWidth(),
        habilitado = !estado.registrandoDeNovo,
    )
}

/** O fato do check-in já feito, em corpo e tinta, com o nome acessível que o leitor de tela já ouvia. */
@Composable
private fun FatoDoCheckin(texto: String, descricao: String) {
    Text(
        text = texto,
        style = FrilaTipo.corpo,
        color = FrilaTema.cores.tinta,
        modifier = Modifier.semantics { contentDescription = descricao },
    )
}

@Composable
private fun BotaoVerComprovante(aoClicar: () -> Unit) {
    BotaoSecundario(
        texto = TextosCheckin.BOTAO_VER_COMPROVANTE,
        aoClicar = aoClicar,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * RNF10/RNF04: skeleton da lista de turnos enquanto carrega. Replica os cartões de turno usados em
 * [ListaDeTurnos] (selo, função, casa, data/horário, valor). Container único com `liveRegion`: os ossos
 * individuais ([FrilaSkeleton]) são `clearAndSetSemantics {}`, então o TalkBack anuncia só isto, uma vez.
 */
@Composable
private fun SkeletonMeusTurnos(quantidade: Int = 3) {
    LazyColumn(
        contentPadding = PaddingValues(
            start = FrilaEspacamento.grupo,
            end = FrilaEspacamento.grupo,
            top = FrilaEspacamento.item,
            bottom = FrilaEspacamento.grupo,
        ),
        verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco),
        modifier = Modifier
            .fillMaxSize()
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "Carregando turnos..."
            },
    ) {
        items(quantidade) {
            CartaoFrila(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                    FrilaSkeleton(modifier = Modifier.fillMaxWidth(0.3f).height(28.dp))
                    FrilaSkeleton(modifier = Modifier.fillMaxWidth(0.55f).height(20.dp))
                    FrilaSkeleton(modifier = Modifier.fillMaxWidth(0.8f).height(16.dp))
                    FrilaSkeleton(modifier = Modifier.fillMaxWidth(0.5f).height(16.dp))
                    FrilaSkeleton(modifier = Modifier.fillMaxWidth(0.35f).height(16.dp))
                }
            }
        }
    }
}

/**
 * Estado vazio da aba. Agendados usa o texto do iOS (`TextosDoProfissional.vazioTitulo` e `vazioMensagem`); o iOS não tem a aba
 * Histórico, então o texto dela é próprio, no mesmo tom: diz o que aparece ali (turnos `cumprida` e `cancelada`).
 */
@Composable
private fun Vazio(historico: Boolean) {
    if (historico) {
        EstadoVazio(titulo = "Nenhum turno no histórico", mensagem = "Turnos concluídos e cancelados aparecerão aqui.")
    } else {
        EstadoVazio(titulo = "Nenhum turno confirmado", mensagem = "Quando você tiver turnos confirmados, eles aparecerão aqui.")
    }
}

@Composable
private fun Erro(mensagem: String?, aoTentarNovamente: () -> Unit) {
    EstadoErro(
        titulo = mensagem ?: "Não foi possível carregar seus turnos.",
        mensagem = null,
        aoTentarNovamente = aoTentarNovamente,
    )
}

object TextosMeusTurnos {
    const val FALHA_AO_CARREGAR = "Não foi possível carregar seus turnos. Tente de novo em instantes."

    /** Parte dos turnos veio ilegível: os outros aparecem embaixo. */
    const val NAO_CARREGADOS = "Não deu para carregar todos os turnos."

    /** `TextosDaSeguranca.voceBloqueouEstabelecimento` do iOS. */
    const val VOCE_BLOQUEOU_ESTABELECIMENTO = "Você bloqueou este estabelecimento"
}
