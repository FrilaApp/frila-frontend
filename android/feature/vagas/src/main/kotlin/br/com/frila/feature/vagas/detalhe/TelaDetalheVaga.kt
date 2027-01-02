package br.com.frila.feature.vagas.detalhe

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import br.com.frila.core.designsystem.componentes.FrilaGrupoDeLinhas
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.dominio.regra.enderecoComRegiao
import br.com.frila.feature.vagas.feed.distanciaDaVaga
import br.com.frila.core.dominio.regra.foiRemovido
import br.com.frila.core.dominio.regra.nomeNaTela
import br.com.frila.core.dominio.regra.semMarca
import br.com.frila.core.rede.InclusosDto
import br.com.frila.core.rede.VagaDto
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.feature.vagas.candidaturas.TextosCandidaturas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import br.com.frila.core.rede.ReputacaoDto
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.frila.core.designsystem.componentes.TomAviso
import br.com.frila.core.designsystem.componentes.AvisoFrila
import br.com.frila.core.designsystem.componentes.BotaoVerNoMapa
import br.com.frila.core.designsystem.componentes.linkDoMapa
import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.designsystem.componentes.CartaoFrila
import br.com.frila.core.designsystem.componentes.EstiloDoSelo
import br.com.frila.core.designsystem.componentes.FrilaBarraDeTopo
import br.com.frila.core.designsystem.componentes.FrilaDivisoria
import br.com.frila.core.designsystem.componentes.FrilaLinhaDeDado
import br.com.frila.core.designsystem.componentes.MensagemJuntoAoBotao
import br.com.frila.core.designsystem.componentes.RotuloDeGrupo
import br.com.frila.core.designsystem.componentes.SeloDeStatus
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.dominio.modelo.Dinheiro
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.feature.vagas.feed.IconeCamisa
import br.com.frila.feature.vagas.feed.IconeFuncao
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val FUSO_BRASILIA: ZoneId = ZoneId.of("America/Sao_Paulo")
private val PT_BR: Locale = Locale("pt", "BR")
private val FORMATO_DATA_POR_EXTENSO: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM 'de' yyyy", PT_BR)
private val FORMATO_HORA: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", PT_BR)

@Composable
fun TelaDetalheVaga(
    viewModel: DetalheVagaViewModel,
    /**
     * Tocar no nome da casa abre o perfil público dela, com o id do estabelecimento (como o iOS, `TelaDetalheVaga.swift`). Nulo
     * (o padrão) deixa o nome só como título, sem toque.
     */
    aoAbrirPerfilDaCasa: ((estabelecimentoId: String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    verificarPermissaoNotificacao: (Context) -> Boolean = { ctx ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    },
    jaPediuNaSessao: () -> Boolean = { ControleSessaoNotificacao.jaPediuNaSessao },
    marcarPediuNaSessao: () -> Unit = { ControleSessaoNotificacao.marcarComoPedida() },
    aoResultadoPermissao: (Boolean) -> Unit = {},
    /** Nulo (o padrão) deixa a tela sem a barra de topo: quem a abre ainda volta pelo gesto do sistema. */
    aoVoltar: (() -> Unit)? = null,
    aoNavegarParaConfirmada: ((VagaAbertaDto, String?) -> Unit)? = null,
    aoNavegarParaConflito: ((VagaAbertaDto) -> Unit)? = null,
    aoNavegarParaVagaPreenchida: ((VagaAbertaDto) -> Unit)? = null,
    aoNavegarParaVagaEncerrada: ((VagaAbertaDto) -> Unit)? = null,
    aoNavegarParaContaSuspensa: (() -> Unit)? = null,
    aoNavegarParaFuncaoIncompativel: ((VagaAbertaDto) -> Unit)? = null,
    /** Tocar em "Ver meu turno" quando a conta já tem turno confirmado nesta vaga (paridade iOS #1635). */
    aoVerMeuTurno: ((turnoId: String?) -> Unit)? = null,
    /** "Denunciar" e "Bloquear" a casa, no fim da tela, longe do botão de candidatar. Quem monta a rota decide o destino. */
    acoesDeSeguranca: @Composable () -> Unit = {},
) {
    val contexto = LocalContext.current
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    val vaga = estado.vaga

    var dialogoPermissaoVisivel by rememberSaveable { mutableStateOf(false) }
    var aguardandoPermissaoParaConfirmada by rememberSaveable { mutableStateOf(false) }
    val aoNavegarAtual by rememberUpdatedState(aoNavegarParaConfirmada)
    val aoResultadoAtual by rememberUpdatedState(aoResultadoPermissao)
    val vagaConfirmadaAtual by rememberUpdatedState(estado.vagaComOLugarLido)
    val turnoDoAceiteAtual by rememberUpdatedState(estado.turnoDoAceiteId ?: estado.turnoConfirmadoId)
    val concluirNavegacaoConfirmada = {
        if (aguardandoPermissaoParaConfirmada) {
            aguardandoPermissaoParaConfirmada = false
            aoNavegarAtual?.invoke(vagaConfirmadaAtual, turnoDoAceiteAtual)
        }
    }

    val launcherPermissao = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { concedida ->
        aoResultadoAtual(concedida)
        concluirNavegacaoConfirmada()
    }

    LaunchedEffect(
        estado.navegarParaConfirmada,
        estado.ehConflitoHorario,
        estado.ehVagaPreenchida,
        estado.ehVagaEncerrada,
        estado.ehContaSuspensa,
        estado.ehFuncaoIncompativel,
    ) {
        if (estado.navegarParaConfirmada && viewModel.consumirNavegacaoParaConfirmada()) {
            // Mostra o pedido de notificação na frente antes de sair da tela: navegar antes escondia ou fechava o diálogo atrás de Turno confirmado.
            if (!jaPediuNaSessao() && !verificarPermissaoNotificacao(contexto)) {
                marcarPediuNaSessao()
                aguardandoPermissaoParaConfirmada = true
                dialogoPermissaoVisivel = true
            } else {
                aoNavegarAtual?.invoke(vagaConfirmadaAtual, turnoDoAceiteAtual)
            }
        }
        if (estado.ehConflitoHorario && viewModel.consumirNavegacaoParaConflitoHorario()) {
            aoNavegarParaConflito?.invoke(estado.vagaComOLugarLido)
        }
        if (estado.ehVagaPreenchida && viewModel.consumirNavegacaoParaVagaPreenchida()) {
            aoNavegarParaVagaPreenchida?.invoke(estado.vagaComOLugarLido)
        }
        if (estado.ehVagaEncerrada && viewModel.consumirNavegacaoParaVagaEncerrada()) {
            aoNavegarParaVagaEncerrada?.invoke(estado.vagaComOLugarLido)
        }
        if (estado.ehContaSuspensa && viewModel.consumirNavegacaoParaContaSuspensa()) {
            aoNavegarParaContaSuspensa?.invoke()
        }
        if (estado.ehFuncaoIncompativel && viewModel.consumirNavegacaoParaFuncaoIncompativel()) {
            aoNavegarParaFuncaoIncompativel?.invoke(estado.vaga)
        }
    }

    var confirmandoRetirada by rememberSaveable { mutableStateOf(false) }

    if (confirmandoRetirada) {
        AlertDialog(
            onDismissRequest = { confirmandoRetirada = false },
            title = { Text(TextosCandidaturas.PERGUNTA_DA_RETIRADA) },
            text = { Text(TextosCandidaturas.AVISO_DA_RETIRADA) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmandoRetirada = false
                        viewModel.retirarCandidatura()
                    },
                ) {
                    Text(TextosCandidaturas.CONFIRMAR_RETIRADA)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmandoRetirada = false }) {
                    Text(TextosCandidaturas.CANCELAR)
                }
            },
        )
    }

    if (dialogoPermissaoVisivel) {
        DialogoPermissaoNotificacao(
            aoConfirmar = {
                dialogoPermissaoVisivel = false
                marcarPediuNaSessao()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    launcherPermissao.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    aoResultadoAtual(true)
                    concluirNavegacaoConfirmada()
                }
            },
            aoDispensar = {
                dialogoPermissaoVisivel = false
                marcarPediuNaSessao()
                aoResultadoAtual(false)
                concluirNavegacaoConfirmada()
            },
        )
    }

    val rolagem = rememberScrollState()
    // O cartão inteiro já apareceu: o rodapé vira barra, com o valor ao lado do botão.
    val noFim by remember { derivedStateOf { !rolagem.canScrollForward } }
    val candidaturaJaEnviada = estado.statusCandidatura == StatusCandidatura.CONFIRMADA ||
        estado.statusCandidatura == StatusCandidatura.PENDENTE
    val inicio = instanteDoServidor(vaga.inicioEm).atZone(FUSO_BRASILIA)
    val fim = instanteDoServidor(vaga.fimEm).atZone(FUSO_BRASILIA)
    val duracao = Duration.between(inicio, fim)

    Scaffold(
        modifier = modifier,
        containerColor = FrilaTema.cores.fundo,
        topBar = { if (aoVoltar != null) FrilaBarraDeTopo(aoVoltar = aoVoltar) },
        bottomBar = {
            // Vaga fechada: com turno SIM vai ao turno, com NAO_SEI vai a Meus turnos; em CONFERINDO ou NAO, sem botão de aceitar.
            val jaConfirmado = estado.situacaoTurno == SituacaoTurnoDaVaga.SIM
            val fechadaTurnoIncerto = estado.detalheIndisponivel &&
                !candidaturaJaEnviada &&
                estado.situacaoTurno == SituacaoTurnoDaVaga.NAO_SEI
            val mostrarRodape = when {
                jaConfirmado -> true
                fechadaTurnoIncerto -> true
                estado.indisponivel -> false
                estado.detalheIndisponivel -> candidaturaJaEnviada
                else -> true
            }
            if (mostrarRodape) RodapeDoDetalheDaVaga(
                valor = Dinheiro(vaga.valorCentavos).formatado(),
                periodo = periodoDoRodape(duracao, inicio.hour),
                noFim = noFim,
                textoDoBotao = when {
                    jaConfirmado -> TextosDaFaixaDoModo.VER_MEU_TURNO
                    fechadaTurnoIncerto -> TextosDaVagaIndisponivel.VER_MEUS_TURNOS
                    estado.statusCandidatura == StatusCandidatura.ENVIANDO -> "Enviando…"
                    estado.statusCandidatura == StatusCandidatura.CONFIRMADA -> "Candidatura confirmada"
                    estado.statusCandidatura == StatusCandidatura.PENDENTE -> "Candidatura enviada"
                    else -> if (estado.ehModoUrgencia) "Aceitar turno" else "Candidatar-se"
                },
                aoClicar = {
                    when {
                        jaConfirmado -> aoVerMeuTurno?.invoke(estado.turnoConfirmadoId)
                        fechadaTurnoIncerto -> aoVerMeuTurno?.invoke(null)
                        else -> viewModel.candidatar()
                    }
                },
                habilitado = jaConfirmado ||
                    fechadaTurnoIncerto ||
                    (estado.statusCandidatura != StatusCandidatura.ENVIANDO && !candidaturaJaEnviada && !estado.detalheIndisponivel),
                mensagem = estado.mensagem?.let { mensagem ->
                    {
                        MensagemJuntoAoBotao(
                            texto = mensagem,
                            modifier = Modifier.semantics {
                                when (estado.statusCandidatura) {
                                    StatusCandidatura.ERRO -> {
                                        liveRegion = LiveRegionMode.Assertive
                                        error(mensagem)
                                    }
                                    StatusCandidatura.CONFIRMADA, StatusCandidatura.PENDENTE -> {
                                        liveRegion = LiveRegionMode.Polite
                                    }
                                    else -> Unit
                                }
                            },
                        )
                    }
                },
            )
        },
    ) { preenchimento ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .verticalScroll(rolagem)
                .padding(horizontal = FrilaEspacamento.grupo)
                .padding(top = FrilaEspacamento.item, bottom = FrilaEspacamento.grupo),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.grupo),
        ) {
            // O nome da casa como foi cadastrado. Com o caminho do perfil, o nome é o botão que o abre.
            CabecalhoDaCasa(nome = vaga.estabelecimento.nome, aoAbrir = aoAbrirPerfilDaCasa?.let { abrir -> { abrir(vaga.estabelecimento.id) } })

            if (estado.indisponivel) {
                AvisoFrila(
                    tom = TomAviso.ALERTA,
                    mensagem = TextosDaVagaIndisponivel.MENSAGEM,
                    modifier = Modifier.testTag("detalhe-nao-encontrada"),
                )
            } else if (estado.detalheIndisponivel && !candidaturaJaEnviada && estado.situacaoTurno == SituacaoTurnoDaVaga.NAO_SEI) {
                AvisoFrila(
                    tom = TomAviso.ALERTA,
                    mensagem = TextosDaVagaIndisponivel.FECHADA_TURNO_NAO_SEI,
                    modifier = Modifier.testTag("detalhe-fechada-turno-incerto"),
                )
            }

            // A reputação da casa, logo abaixo do nome (iOS `reputacaoDaCasa`): quantas avaliações indicam que trabalhariam lá de novo.
            Text(
                text = textoDaReputacaoDaCasa(vaga.estabelecimento.reputacao),
                style = FrilaTipo.apoio,
                color = FrilaTema.cores.tintaSuave,
                modifier = Modifier.fillMaxWidth().testTag("detalhe-reputacao"),
            )

            // A faixa do modo, sobre o fundo, sem cartão: o que o toque no botão vai fazer (ou confirmação já obtida).
            val candidaturaEnviada = estado.statusCandidatura == StatusCandidatura.PENDENTE
            if (estado.situacaoTurno == SituacaoTurnoDaVaga.SIM) {
                SeloDeStatus(
                    texto = TextosDaFaixaDoModo.CONFIRMADO,
                    estilo = EstiloDoSelo.CONFIRMADO,
                    modifier = Modifier.testTag("selo-ja-confirmado"),
                )
            } else if (!estado.detalheIndisponivel || candidaturaJaEnviada) {
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                    if (estado.ehModoUrgencia) {
                        SeloDeStatus(texto = "Urgência", estilo = EstiloDoSelo.URGENCIA)
                    } else if (candidaturaEnviada) {
                        SeloDeStatus(texto = TextosDaFaixaDoModo.AGUARDANDO_RESPOSTA, estilo = EstiloDoSelo.CONTORNO)
                    } else {
                        SeloDeStatus(texto = "Por seleção", estilo = EstiloDoSelo.CONTORNO)
                    }
                    Text(
                        text = if (estado.ehModoUrgencia) {
                            TextosDaFaixaDoModo.SE_ACEITAR
                        } else if (candidaturaEnviada) {
                            TextosDaFaixaDoModo.VOCE_SE_CANDIDATOU
                        } else {
                            TextosDaFaixaDoModo.CASA_ESCOLHE
                        },
                        style = FrilaTipo.fraseDoModo,
                        color = FrilaTema.cores.tinta,
                    )
                    // A nota do modo, em texto de apoio (iOS `notaUrgencia` / `notaSelecao`).
                    Text(
                        text = if (estado.ehModoUrgencia) TextosDaFaixaDoModo.NOTA_URGENCIA else TextosDaFaixaDoModo.NOTA_SELECAO,
                        style = FrilaTipo.corpo,
                        color = FrilaTema.cores.tintaSuave,
                        modifier = Modifier.testTag("nota-do-modo"),
                    )
                    if (candidaturaEnviada && estado.candidaturaPendenteId != null) {
                        BotaoSecundario(
                            texto = if (estado.retirandoCandidatura) TextosCandidaturas.RETIRANDO else TextosCandidaturas.RETIRAR,
                            aoClicar = { confirmandoRetirada = true },
                            habilitado = !estado.retirandoCandidatura,
                            modifier = Modifier.fillMaxWidth().testTag("retirar-candidatura-detalhe"),
                        )
                    }
                }
            }

            CartaoFrila(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                    // Dá para ir?
                    FrilaLinhaDeDado(icone = IconeFuncao, valor = vaga.funcao.nome)
                    FrilaLinhaDeDado(
                        icone = Icons.Default.DateRange,
                        valor = dataPorExtenso(inicio.toLocalDate()) + "\ndas ${FORMATO_HORA.format(inicio)} às ${FORMATO_HORA.format(fim)}",
                        qualificador = "(${duracaoCurta(duracao)} de turno)",
                    )
                    val distancia = estado.distanciaKm?.let { distanciaDaVaga(it, estado.enderecoLiberado) }
                    val endereco = enderecoComRegiao(estado.local, estado.regiaoAdministrativa, estado.enderecoLiberado)
                    FrilaLinhaDeDado(
                        icone = Icons.Default.Place,
                        valor = if (distancia == null) endereco else "$endereco\n${distancia.valor}",
                        qualificador = distancia?.medida,
                    )
                    if (estado.enderecoLiberado && !foiRemovido(estado.local)) BotaoVerNoMapa(link = linkDoMapa("${vaga.estabelecimento.nome}, ${estado.local}"))
                    semMarca(estado.detalhe?.traje)?.takeIf { it.isNotBlank() }?.let { traje ->
                        FrilaLinhaDeDado(icone = IconeCamisa, valor = "${TextosAberturaDeVaga.TRAJE}: $traje")
                    }
                }

                FrilaDivisoria(modifier = Modifier.padding(vertical = FrilaEspacamento.bloco))

                // Compensa?
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto)) {
                    Text(
                        text = Dinheiro(vaga.valorCentavos).formatado(),
                        style = FrilaTipo.valorEmDestaque,
                        color = FrilaTema.cores.tinta,
                    )
                    // O valor é por pessoa e integral, e a tela diz isso (iOS `porPessoa` e `valorIntegral`).
                    Text(text = TextosDoValor.POR_PESSOA, style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave, modifier = Modifier.testTag("valor-por-pessoa"))
                    Text(text = TextosDoValor.VALOR_INTEGRAL, style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave, modifier = Modifier.testTag("valor-integral"))
                }
            }

            // "O que está incluso": uma linha por item (iOS `inclusos`). Quem recebe, o rateio e as observações vêm do detalhe (`detalhe_vaga`).
            FrilaGrupoDeLinhas(titulo = TextosAberturaDeVaga.INCLUSO) {
                itensInclusos(vaga.inclusos, estado.detalhe).forEach { item ->
                    linha { LinhaDeItemIncluso(item.rotulo, item.valor) }
                }
            }

            estado.detalhe?.let { detalhe ->
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                    RotuloDeGrupo(texto = TextosAberturaDeVaga.DETALHES)
                    CartaoFrila(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                            LinhaDeTexto(
                                TextosAberturaDeVaga.POSICOES_ABERTAS,
                                TextosAberturaDeVaga.POSICOES_DE.format(detalhe.posicoesAbertas, detalhe.posicoes),
                            )
                        }
                    }
                }
            }

            acoesDeSeguranca()
        }
    }
}

@Composable
private fun LinhaDeTexto(rotulo: String, valor: String) {
    Text(text = "$rotulo: $valor", style = FrilaTipo.corpo, color = FrilaTema.cores.tinta)
}

/**
 * Uma linha de "O que está incluso": o rótulo à esquerda e o valor à direita; com fonte grande (130%+), um sobre o
 * outro (paridade com `LinhaDeItemIncluso` do iOS). Os dois são lidos juntos ("Refeição: Sim").
 */
@Composable
internal fun LinhaDeItemIncluso(rotulo: String, valor: String) {
    val empilhada = LocalDensity.current.fontScale >= 1.3f
    val modificadorDaLinha = Modifier
        .fillMaxWidth()
        .heightIn(min = FrilaMetricas.alvoMinimo)
        .padding(horizontal = FrilaEspacamento.bloco, vertical = FrilaEspacamento.item)
        .clearAndSetSemantics { text = AnnotatedString("$rotulo: $valor") }
    if (empilhada) {
        Column(
            modifier = modificadorDaLinha,
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto, Alignment.CenterVertically),
        ) {
            Text(text = rotulo, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta)
            Text(text = valor, style = FrilaTipo.corpo, color = FrilaTema.cores.tintaSuave)
        }
    } else {
        Row(
            modifier = modificadorDaLinha,
            horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = rotulo, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta)
            Text(
                text = valor,
                style = FrilaTipo.corpo,
                color = FrilaTema.cores.tintaSuave,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

internal data class ItemIncluso(val rotulo: String, val valor: String)

/**
 * Os itens de "O que está incluso", na ordem do iOS (`itensInclusos`): refeição, transporte, material, quem recebe, o rateio dos 10% (só se a
 * casa disse) e as observações (só se houver). Os três últimos vêm do detalhe; sem ele, a lista tem só os três primeiros.
 */
internal fun itensInclusos(inclusos: InclusosDto, detalhe: VagaDto?): List<ItemIncluso> = buildList {
    add(ItemIncluso(TextosAberturaDeVaga.REFEICAO, simNao(inclusos.incluiRefeicao)))
    add(ItemIncluso(TextosAberturaDeVaga.TRANSPORTE, simNao(inclusos.incluiTransporte)))
    add(
        ItemIncluso(
            TextosAberturaDeVaga.MATERIAL,
            if (inclusos.exigeMaterialProprio) TextosAberturaDeVaga.PRECISA_LEVAR else TextosAberturaDeVaga.NAO_PRECISA_LEVAR,
        ),
    )
    if (detalhe != null) {
        add(ItemIncluso(TextosAberturaDeVaga.QUEM_RECEBE, nomeNaTela(detalhe.responsavelLocal)))
        detalhe.participaRateio?.let { add(ItemIncluso(TextosAberturaDeVaga.RATEIO, simNao(it))) }
        semMarca(detalhe.observacoes)?.takeIf { it.isNotBlank() }?.let { add(ItemIncluso(TextosAberturaDeVaga.OBSERVACOES, it)) }
    }
}

private fun simNao(valor: Boolean) = if (valor) TextosAberturaDeVaga.SIM else TextosAberturaDeVaga.NAO

/** "Sábado, 21 de novembro de 2026". */
internal fun dataPorExtenso(data: java.time.LocalDate): String =
    FORMATO_DATA_POR_EXTENSO.format(data).replaceFirstChar { it.titlecase(PT_BR) }

/** "6 h" ou "6 h 30 min". */
internal fun duracaoCurta(duracao: Duration): String {
    val horas = duracao.toHours()
    // Não usar `Duration.toMinutesPart()`: só existe na API 31, e o app roda desde a 28.
    val minutos = (duracao.toMinutes() % 60).toInt()
    return if (minutos == 0) "$horas h" else "$horas h $minutos min"
}

/** "6 h à noite": a duração e em que parte do dia o turno começa. */
private fun periodoDoRodape(duracao: Duration, horaDeInicio: Int): String {
    val parteDoDia = when (horaDeInicio) {
        in 5..11 -> "de manhã"
        in 12..17 -> "à tarde"
        else -> "à noite"
    }
    return "${duracaoCurta(duracao)} $parteDoDia"
}

/** Os textos da reputação da casa no detalhe da vaga (paridade com `TextosDoProfissional.Detalhe` do iOS). */
internal object TextosDaReputacaoDaCasa {
    const val SEM_AVALIACOES = "Ainda sem avaliações."
    const val AVALIACOES_TRABALHARIAM_LA_DE_NOVO = "avaliações indicam que trabalhariam lá de novo"
    fun contagem(positivas: Int, total: Int) = "$positivas de $total"
}

/** "7 de 8 avaliações indicam que trabalhariam lá de novo"; sem nenhuma avaliação (`total == 0`, o `semHistorico` do iOS), "Ainda sem avaliações.". */
internal fun textoDaReputacaoDaCasa(reputacao: ReputacaoDto): String =
    if (reputacao.total == 0) {
        TextosDaReputacaoDaCasa.SEM_AVALIACOES
    } else {
        "${TextosDaReputacaoDaCasa.contagem(reputacao.positivas, reputacao.total)} ${TextosDaReputacaoDaCasa.AVALIACOES_TRABALHARIAM_LA_DE_NOVO}"
    }

/**
 * O nome da casa no topo do detalhe. Com [aoAbrir], tocar abre o perfil público uma vez só: um segundo toque antes de a tela
 * sair não navega de novo. Voltando do perfil, o nome abre de novo.
 */
@Composable
private fun CabecalhoDaCasa(nome: String, aoAbrir: (() -> Unit)?) {
    // `remember`, e não `rememberSaveable`: o detalhe sai da composição quando o perfil abre, e volta com a trava desligada.
    var abrindo by remember { mutableStateOf(false) }
    val abrirUmaVez: (() -> Unit)? = aoAbrir?.let { abrir ->
        {
            if (!abrindo) {
                abrindo = true
                abrir()
            }
        }
    }
    TituloDaTela(
        texto = nome,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (abrirUmaVez == null) {
                    Modifier
                } else {
                    Modifier
                        .heightIn(min = FrilaMetricas.alvoMinimo)
                        .clickable(role = Role.Button, onClickLabel = TEXTO_VER_PERFIL_DA_CASA, onClick = abrirUmaVez)
                },
            )
            .testTag(TAG_ABRIR_PERFIL_DA_CASA)
            .clearAndSetSemantics {
                heading()
                text = AnnotatedString(nome)
                if (abrirUmaVez != null) {
                    role = Role.Button
                    onClick(label = TEXTO_VER_PERFIL_DA_CASA) {
                        abrirUmaVez()
                        true
                    }
                }
            },
    )
}

/** O mesmo identificador e a mesma dica do iOS. */
internal const val TAG_ABRIR_PERFIL_DA_CASA = "abrir-perfil-estabelecimento"
internal const val TEXTO_VER_PERFIL_DA_CASA = "Ver perfil público"

/** Os textos da faixa do modo no detalhe da vaga (paridade com `TelaDetalheVaga.swift`, `faixaDoModo`). */
internal object TextosDaFaixaDoModo {
    const val CONFIRMADO = "Você está confirmado"
    const val VER_MEU_TURNO = "Ver meu turno"
    const val AGUARDANDO_RESPOSTA = "Aguardando resposta"
    const val VOCE_SE_CANDIDATOU = "Você se candidatou."
    const val SE_ACEITAR = "Se aceitar, o turno é seu."
    const val CASA_ESCOLHE = "O estabelecimento escolhe entre os interessados."
    const val NOTA_URGENCIA =
        "Se houver uma posição disponível e sua candidatura for válida, o turno é confirmado na hora, sem aprovação do contratante."
    const val NOTA_SELECAO = "O estabelecimento escolhe entre os candidatos. Enviar a candidatura não confirma o turno."
}

/** Os textos que acompanham o valor no detalhe da vaga (paridade com `TextosDoProfissional.Detalhe` do iOS). */
internal object TextosDoValor {
    const val POR_PESSOA = "por pessoa"
    const val VALOR_INTEGRAL = "O valor é integral: o Frila não desconta taxa do turno."
}
