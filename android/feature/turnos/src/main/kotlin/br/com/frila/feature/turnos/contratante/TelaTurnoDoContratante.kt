package br.com.frila.feature.turnos.contratante

import androidx.activity.compose.BackHandler
import br.com.frila.core.designsystem.componentes.CampoDeTexto
import br.com.frila.core.designsystem.componentes.LinkFrila
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import br.com.frila.core.designsystem.componentes.AcaoDiscreta
import br.com.frila.core.dominio.regra.enderecoNaTela
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.designsystem.componentes.AvisoFrila
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.FrilaGrupoDeLinhas
import br.com.frila.core.designsystem.componentes.FrilaLinhaDeOpcao
import br.com.frila.core.dominio.modelo.MotivoDeCancelamentoDaCasa
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.designsystem.componentes.CartaoFrila
import br.com.frila.core.designsystem.componentes.EstiloDoSelo
import br.com.frila.core.designsystem.componentes.FrilaBarraDeTopo
import br.com.frila.core.designsystem.componentes.LinhaDeEtapas
import br.com.frila.core.designsystem.componentes.MensagemJuntoAoBotao
import br.com.frila.core.designsystem.componentes.RodapeAncorado
import br.com.frila.core.designsystem.componentes.RotuloDeGrupo
import br.com.frila.core.designsystem.componentes.SeloDeStatus
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.componentes.TomAviso
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.dominio.modelo.TextosDoCancelamento
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

/** Tudo o que a tela pode pedir ao [AcompanhamentoContratanteViewModel] e a quem a abriu. */
data class AcoesTurnoDoContratante(
    val aoConfirmarPresenca: () -> Unit = {},
    val aoPedirCancelamento: () -> Unit = {},
    val aoDesistir: () -> Unit = {},
    /** Confirma o cancelamento com o motivo da folha (o ViewModel sabe qual é); sem motivo, ou "Outro motivo" sem detalhe, não envia. */
    val aoConfirmarCancelamento: () -> Unit = {},
    val aoEscolherMotivoDoCancelamento: (MotivoDeCancelamentoDaCasa) -> Unit = {},
    val aoMudarDetalhesDoCancelamento: (String) -> Unit = {},
    val aoVoltar: () -> Unit = {},
    /** L2-2: abrir a pergunta "Reabrir a vaga?", confirmá-la e desistir dela. */
    val aoPedirReabertura: () -> Unit = {},
    val aoConfirmarReabertura: () -> Unit = {},
    val aoDesistirDaReabertura: () -> Unit = {},
    /**
     * C0-9: denunciar o profissional deste turno (id do perfil público, id do turno), como o iOS
     * (`TelaTurnoDoContratante.swift:360`). Nulo esconde o botão.
     */
    val aoDenunciarProfissional: ((profissionalId: String, turnoId: String) -> Unit)? = null,
    /** Pedir ajuda com este turno (relato de ocorrência, RF12/RN15), como a folha de suporte do iOS. Nulo esconde o botão. */
    val aoPedirSuporte: ((turnoId: String) -> Unit)? = null,
    /** Item #27 da Paridade: avaliar o profissional pela casa. Nulo esconde o cartão. */
    val aoAvaliarTurno: ((turnoId: String) -> Unit)? = null,
    /** mLr9rcAE (F7): abrir o perfil público do profissional confirmado (sem "Chamar"). Nulo esconde o link. */
    val aoVerPerfil: ((profissionalId: String) -> Unit)? = null,
)

/** Liga o [AcompanhamentoContratanteViewModel] ao [ConteudoTurnoDoContratante]. */
@Composable
fun TelaTurnoDoContratante(
    viewModel: AcompanhamentoContratanteViewModel,
    aoVoltar: () -> Unit,
    modifier: Modifier = Modifier,
    aoDenunciarProfissional: ((profissionalId: String, turnoId: String) -> Unit)? = null,
    aoPedirSuporte: ((turnoId: String) -> Unit)? = null,
    /** L1-5: nulo (chave `checkin_por_codigo` desligada, ou ainda sem fiação) esconde o código de chegada. */
    codigoDaCasa: CodigoDaCasaViewModel? = null,
    /** O que o app põe depois da chegada e antes das ações de risco (incluir na equipe de confiança). Nulo não põe nada. */
    depoisDaChegada: (@Composable () -> Unit)? = null,
    aoAvaliarTurno: ((turnoId: String) -> Unit)? = null,
    /** O profissional deste turno está entre os bloqueados da sessão (I1PonzKJ): a tela o diz, junto das ações de risco. */
    profissionalBloqueado: Boolean = false,
    /**
     * 0P4RwnNi: "Denunciar" e "Bloquear" do profissional, como o iOS (`segurancaDoProfissional`). A tela só reserva o lugar, no fim das
     * ações de risco; o app traz o conteúdo. Com ele, some o "Denunciar" avulso, e o rótulo de bloqueado é o dele.
     */
    acoesDeSeguranca: (@Composable (PerfilPublicoDto) -> Unit)? = null,
    /** A casa deste turno, quando não é a casa em uso (aviso de outra casa da conta): a tela a diz logo abaixo do título. */
    nomeDaOutraCasa: String? = null,
    /** mLr9rcAE (F7): abrir o perfil público do profissional confirmado (sem "Chamar"). */
    aoVerPerfil: ((profissionalId: String) -> Unit)? = null,
) {
    val estado by viewModel.estado.collectAsState()
    ConteudoTurnoDoContratante(
        estado = estado,
        acoes = AcoesTurnoDoContratante(
            aoConfirmarPresenca = { viewModel.confirmarPresenca() },
            aoVoltar = aoVoltar,
            aoPedirCancelamento = viewModel::pedirCancelamento,
            aoDesistir = viewModel::desistir,
            aoConfirmarCancelamento = { viewModel.confirmarCancelamento() },
            aoEscolherMotivoDoCancelamento = viewModel::escolherMotivoDoCancelamento,
            aoMudarDetalhesDoCancelamento = viewModel::mudarDetalhesDoCancelamento,
            aoPedirReabertura = viewModel::pedirReabertura,
            aoConfirmarReabertura = { viewModel.confirmarReabertura() },
            aoDesistirDaReabertura = viewModel::desistirDaReabertura,
            aoDenunciarProfissional = aoDenunciarProfissional,
            aoPedirSuporte = aoPedirSuporte,
            aoAvaliarTurno = aoAvaliarTurno,
            aoVerPerfil = aoVerPerfil,
        ),
        modifier = modifier,
        cartaoDoCodigo = codigoDaCasa?.let { codigo -> { CartaoDoCodigoDaCasa(codigo) } },
        depoisDaChegada = depoisDaChegada,
        profissionalBloqueado = profissionalBloqueado,
        acoesDeSeguranca = acoesDeSeguranca,
        nomeDaOutraCasa = nomeDaOutraCasa,
    )
}

/**
 * Turno visto pela casa (UC05, UC07; paridade com `TelaTurnoDoContratante.swift`): tela em andamento, espelho da
 * do profissional. O cartão de status diz a etapa (selo e linha de etapas), a função, o horário e o local; o
 * profissional confirmado vem logo depois; e a chegada muda com o que o painel sabe: a caminho, atraso de 15
 * minutos, check-in manual esperando confirmação (o único primário da tela, no rodapé) ou presença verificada.
 * Ações de risco (reabrir a vaga, denunciar) ficam no fim, como ação discreta.
 */
@Composable
fun ConteudoTurnoDoContratante(
    estado: EstadoTurnoDoContratante,
    acoes: AcoesTurnoDoContratante,
    modifier: Modifier = Modifier,
    cartaoDoCodigo: (@Composable () -> Unit)? = null,
    depoisDaChegada: (@Composable () -> Unit)? = null,
    profissionalBloqueado: Boolean = false,
    acoesDeSeguranca: (@Composable (PerfilPublicoDto) -> Unit)? = null,
    nomeDaOutraCasa: String? = null,
) {
    // A folha de motivos substitui o corpo (como a tela de cancelar a vaga) em vez de abrir uma janela: assim a tela de baixo não fica
    // focável por baixo da folha, e o campo do detalhe vive na mesma composição.
    if (estado.pedindoCancelamento) {
        FolhaDeMotivosDoCancelamento(estado, acoes, modifier)
    } else {
        CorpoDoTurnoDoContratante(estado, acoes, modifier, cartaoDoCodigo, depoisDaChegada, profissionalBloqueado, acoesDeSeguranca, nomeDaOutraCasa)
    }
}

@Composable
private fun CorpoDoTurnoDoContratante(
    estado: EstadoTurnoDoContratante,
    acoes: AcoesTurnoDoContratante,
    modifier: Modifier = Modifier,
    cartaoDoCodigo: (@Composable () -> Unit)? = null,
    depoisDaChegada: (@Composable () -> Unit)? = null,
    profissionalBloqueado: Boolean = false,
    acoesDeSeguranca: (@Composable (PerfilPublicoDto) -> Unit)? = null,
    nomeDaOutraCasa: String? = null,
) {
    val contexto = estado.contexto
    val pendente = estado.presenca == PresencaDoTurno.CHECKIN_MANUAL_PENDENTE && contexto.estadoDaPosicao != "cancelada"
    // Erro da confirmação fica junto ao botão que o disparou; o resto (resultado, ou erro sem botão) vai no conteúdo.
    val avisoNoRodape = estado.aviso?.takeIf { it.erro && pendente }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = FrilaTema.cores.fundo,
        topBar = { FrilaBarraDeTopo(aoVoltar = acoes.aoVoltar) },
        bottomBar = {
            if (pendente) {
                RodapeAncorado {
                    avisoNoRodape?.let { MensagemJuntoAoBotao(it.mensagem) }
                    BotaoPrimario(
                        texto = if (estado.enviando) TextosTurnoDoContratante.CONFIRMANDO else TextosTurnoDoContratante.CONFIRMAR_PRESENCA,
                        aoClicar = acoes.aoConfirmarPresenca,
                        habilitado = estado.podeConfirmar,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
    ) { preenchimento ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FrilaEspacamento.grupo)
                .padding(bottom = FrilaEspacamento.grupo),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco),
        ) {
            TituloDaTela(TextosTurnoDoContratante.TITULO)
            nomeDaOutraCasa?.let {
                AvisoFrila(tom = TomAviso.INFORMATIVO, mensagem = TextosTurnoDoContratante.TURNO_DE_OUTRA_CASA.format(it))
            }
            CartaoDeStatus(estado)

            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                RotuloDeGrupo(TextosTurnoDoContratante.PROFISSIONAL)
                CartaoFrila(modifier = Modifier.fillMaxWidth()) {
                    val profissional = contexto.profissional
                    if (profissional == null) {
                        Text(text = TextosTurnoDoContratante.SEM_PROFISSIONAL, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto)) {
                            Text(text = profissional.nome, style = FrilaTipo.nome, color = FrilaTema.cores.tinta)
                            profissional.funcoes?.takeIf { it.isNotEmpty() }?.let {
                                Text(
                                    text = TextosTurnoDoContratante.FUNCOES.format(it.joinToString(", ")),
                                    style = FrilaTipo.apoio,
                                    color = FrilaTema.cores.tintaSuave,
                                )
                            }
                            if (!profissionalBloqueado && acoes.aoVerPerfil != null) {
                                LinkFrila(
                                    texto = TextosTurnoDoContratante.VER_PERFIL,
                                    aoClicar = { acoes.aoVerPerfil.invoke(profissional.id) },
                                    modifier = Modifier
                                        .testTag("perfil-publico-turno-${contexto.turnoId}")
                                        .semantics { contentDescription = TextosTurnoDoContratante.VER_PERFIL_DE.format(profissional.nome) },
                                )
                            }
                        }
                    }
                }
            }

            Chegada(estado, cartaoDoCodigo)

            estado.aviso?.takeIf { it != avisoNoRodape }?.let { aviso ->
                AvisoFrila(tom = if (aviso.erro) TomAviso.ERRO else TomAviso.INFORMATIVO, mensagem = aviso.mensagem)
            }
            estado.avisoDaReabertura?.let { aviso ->
                AvisoFrila(tom = if (aviso.erro) TomAviso.ERRO else TomAviso.INFORMATIVO, mensagem = aviso.mensagem)
            }

            depoisDaChegada?.invoke()

            // Com a tela aberta, espera o fim previsto e recompõe, para o aviso dar lugar ao botão sem reabrir o turno (como o iOS).
            // O tique só força a releitura: quem decide é sempre `agora()`; se a espera acordar cedo, espera de novo.
            val liberaEm = estado.liberacaoDaAvaliacao
            var tique by remember { mutableIntStateOf(0) }
            LaunchedEffect(liberaEm, tique) {
                if (liberaEm != null) {
                    delay(Duration.between(estado.agora(), liberaEm).toMillis().coerceAtLeast(0) + 1)
                    tique++
                }
            }
            if (acoes.aoAvaliarTurno != null && liberaEm != null) {
                AvisoFrila(
                    tom = TomAviso.INFORMATIVO,
                    mensagem = TextosTurnoDoContratante.AVALIACAO_LIBERA_AS.format(hora(liberaEm)),
                    modifier = Modifier.testTag("aviso-avaliacao-libera"),
                )
            }
            if (acoes.aoAvaliarTurno != null && estado.presenca == PresencaDoTurno.VERIFICADA &&
                (estado.jaAvaliado || estado.podeAvaliar)
            ) {
                CartaoFrila(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                        if (estado.jaAvaliado) {
                            // A casa já avaliou (o servidor, ou a fila offline): sem a pergunta, só o que ela respondeu e o caminho para rever.
                            Text(
                                text = TextosDaAvaliacaoDaCasa.status(estado.respostaDaAvaliacao),
                                style = FrilaTipo.corpo,
                                color = FrilaTema.cores.tinta,
                                modifier = Modifier.testTag("texto-status-avaliacao"),
                            )
                            BotaoSecundario(
                                texto = TextosDaAvaliacaoDaCasa.VER_AVALIACAO,
                                aoClicar = { acoes.aoAvaliarTurno.invoke(contexto.turnoId) },
                                modifier = Modifier.fillMaxWidth().testTag("botao-ver-avaliacao"),
                            )
                        } else {
                            Text(
                                text = "Como foi sua experiência no turno?",
                                style = FrilaTipo.corpo,
                                color = FrilaTema.cores.tinta,
                            )
                            BotaoSecundario(
                                texto = "Avaliar turno",
                                aoClicar = { acoes.aoAvaliarTurno.invoke(contexto.turnoId) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            // TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
            if (estado.podeCancelar || estado.cancelando) {
                TextButton(onClick = acoes.aoPedirCancelamento, enabled = estado.podeCancelar,
                    modifier = Modifier.heightIn(min = FrilaMetricas.alvoMinimo)) {
                    Text(if (estado.cancelando) "Cancelando…" else "Cancelar posição")
                }
            }
            if (!estado.pedindoCancelamento && estado.presenca != PresencaDoTurno.CANCELADA) estado.avisoDoCancelamento?.let { Text(it) }

            // Ações de risco no fim da tela, uma por linha.
            val reabrirVisivel = estado.presenca == PresencaDoTurno.EM_ATRASO &&
                (estado.podeReabrir || (estado.reaberturaDisponivel && estado.reabrindo))
            val denunciar = acoes.aoDenunciarProfissional
            val profissional = contexto.profissional
            val pedirSuporte = acoes.aoPedirSuporte
            // Com as ações de segurança, elas dizem "Denunciar", "Bloquear" e o rótulo de bloqueado: a tela não os repete.
            val seguranca = acoesDeSeguranca?.takeIf { profissional != null }
            val dizBloqueado = profissionalBloqueado && profissional != null && seguranca == null
            val denunciaAvulsa = denunciar != null && profissional != null && seguranca == null
            if (reabrirVisivel || pedirSuporte != null || denunciaAvulsa || dizBloqueado || seguranca != null) {
                Spacer(Modifier.height(FrilaEspacamento.item))
                if (dizBloqueado) {
                    // iOS: "Você bloqueou este profissional", logo acima das ações de segurança.
                    Text(
                        text = TextosTurnoDoContratante.VOCE_BLOQUEOU_PROFISSIONAL,
                        style = FrilaTipo.apoio,
                        color = FrilaTema.cores.tintaSuave,
                        modifier = Modifier.testTag("turno-profissional-bloqueado"),
                    )
                }
                if (reabrirVisivel) {
                    AcaoDiscreta(
                        texto = when {
                            contexto.buscaEncerrada && estado.reabrindo -> TextosTurnoDoContratante.ENCERRANDO
                            contexto.buscaEncerrada -> TextosTurnoDoContratante.ENCERRAR_TURNO
                            estado.reabrindo -> TextosTurnoDoContratante.REABRINDO
                            else -> TextosTurnoDoContratante.REABRIR_VAGA
                        },
                        aoClicar = acoes.aoPedirReabertura,
                        habilitado = estado.podeReabrir,
                    )
                }
                if (pedirSuporte != null) {
                    AcaoDiscreta(
                        texto = TextosTurnoDoContratante.PEDIR_AJUDA,
                        aoClicar = { pedirSuporte(contexto.turnoId) },
                    )
                }
                if (seguranca == null && denunciar != null && profissional != null) {
                    AcaoDiscreta(
                        texto = TextosTurnoDoContratante.DENUNCIAR,
                        aoClicar = { denunciar(profissional.id, contexto.turnoId) },
                        modifier = Modifier.semantics {
                            contentDescription = TextosTurnoDoContratante.DENUNCIAR_ROTULO.format(profissional.nome)
                        },
                    )
                }
                // Por último, como o iOS (`segurancaDoProfissional` depois de "Ajuda com o turno").
                if (seguranca != null && profissional != null) seguranca(profissional)
            }
        }
    }

    if (estado.pedindoReabertura) {
        AlertDialog(
            onDismissRequest = acoes.aoDesistirDaReabertura,
            containerColor = FrilaTema.cores.superficie,
            title = {
                Text(
                    text = if (contexto.buscaEncerrada) TextosTurnoDoContratante.ENCERRAR_PERGUNTA else TextosTurnoDoContratante.REABRIR_PERGUNTA,
                    style = FrilaTipo.nome,
                    color = FrilaTema.cores.tinta,
                    modifier = Modifier.semantics { heading() },
                )
            },
            text = {
                Text(
                    text = when {
                        contexto.buscaEncerrada -> TextosTurnoDoContratante.ENCERRAR_AVISO
                        contexto.ehChamadaDireta -> TextosTurnoDoContratante.REABRIR_AVISO_DIRETA
                        else -> TextosTurnoDoContratante.REABRIR_AVISO
                    }.format(contexto.profissional?.nome ?: "o profissional"),
                    style = FrilaTipo.corpo,
                    color = FrilaTema.cores.tinta,
                )
            },
            confirmButton = {
                TextButton(onClick = acoes.aoConfirmarReabertura, modifier = Modifier.heightIn(min = FrilaMetricas.alvoMinimo)) {
                    Text(if (contexto.buscaEncerrada) TextosTurnoDoContratante.ENCERRAR_TURNO else TextosTurnoDoContratante.REABRIR_CONFIRMAR, style = FrilaTipo.rotuloSecundario, color = FrilaTema.cores.tinta)
                }
            },
            dismissButton = {
                TextButton(onClick = acoes.aoDesistirDaReabertura, modifier = Modifier.heightIn(min = FrilaMetricas.alvoMinimo)) {
                    Text(TextosTurnoDoContratante.ESPERAR, style = FrilaTipo.rotuloSecundario, color = FrilaTema.cores.tintaSuave)
                }
            },
        )
    }
}

/** O selo e a etapa do cartão de status, pelo que o painel sabe da chegada. */
private data class EtapaDoTurno(val selo: String, val estilo: EstiloDoSelo, /** `null`: sem linha de etapas (posição cancelada). */ val atual: Int?)

private fun etapaDe(presenca: PresencaDoTurno): EtapaDoTurno = when (presenca) {
    PresencaDoTurno.AGUARDANDO, PresencaDoTurno.EM_ATRASO ->
        EtapaDoTurno(TextosTurnoDoContratante.ETAPA_CONFIRMADO, EstiloDoSelo.CONFIRMADO, 0)
    PresencaDoTurno.A_CAMINHO -> EtapaDoTurno(TextosTurnoDoContratante.ETAPA_A_CAMINHO, EstiloDoSelo.ANDAMENTO, 1)
    PresencaDoTurno.CHECKIN_MANUAL_PENDENTE ->
        EtapaDoTurno(TextosTurnoDoContratante.SELO_PRESENCA_MARCADA, EstiloDoSelo.ANDAMENTO, 2)
    PresencaDoTurno.VERIFICADA -> EtapaDoTurno(TextosTurnoDoContratante.VERIFICADA, EstiloDoSelo.ANDAMENTO, 2)
    PresencaDoTurno.NAO_VERIFICADA -> EtapaDoTurno(TextosTurnoDoContratante.NAO_VERIFICADA, EstiloDoSelo.CONTORNO, 2)
    PresencaDoTurno.CANCELADA -> EtapaDoTurno(TextosTurnoDoContratante.SELO_CANCELADA, EstiloDoSelo.ENCERRADO, null)
}

/** Cartão de status do turno: selo, função, horário, local e a linha de etapas (como T4 e T8 do profissional). */
@Composable
private fun CartaoDeStatus(estado: EstadoTurnoDoContratante) {
    val contexto = estado.contexto
    val etapa = etapaDe(estado.presenca)
    CartaoFrila(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
            SeloDeStatus(texto = etapa.selo, estilo = etapa.estilo)
            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto)) {
                Text(text = contexto.funcao, style = FrilaTipo.nome, color = FrilaTema.cores.tinta)
                horario(contexto.inicio, contexto.fim)?.let { Text(text = it, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta) }
                Text(text = enderecoNaTela(contexto.local), style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave)
            }
            if (etapa.atual != null) Spacer(Modifier.height(FrilaEspacamento.item))
            if (etapa.atual != null) LinhaDeEtapas(
                etapas = listOf(
                    TextosTurnoDoContratante.ETAPA_CONFIRMADO,
                    TextosTurnoDoContratante.ETAPA_A_CAMINHO,
                    TextosTurnoDoContratante.ETAPA_PRESENCA,
                    TextosTurnoDoContratante.ETAPA_CONCLUIDO,
                ),
                atual = etapa.atual,
            )
        }
    }
}

/** No lugar de "Chegada" quando a posição foi cancelada: quem cancelou, se contou falta, o motivo e quando (como o iOS). */
@Composable
private fun Cancelamento(estado: EstadoTurnoDoContratante) {
    val cancelamento = estado.contexto.cancelamento
    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
        RotuloDeGrupo(TextosTurnoDoContratante.CANCELAMENTO)
        estado.avisoDoCancelamento?.let { AvisoFrila(tom = TomAviso.INFORMATIVO, mensagem = it) }
        CorpoDaChegada(TextosTurnoDoContratante.POSICAO_CANCELADA)
        if (cancelamento != null) {
            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto)) {
                TextosTurnoDoContratante.causaDoCancelamento(cancelamento.causa)?.let { CorpoDaChegada(it) }
                listOfNotNull(
                    if (cancelamento.falta) TextosTurnoDoContratante.CONTOU_FALTA else TextosTurnoDoContratante.NAO_CONTOU_FALTA,
                    cancelamento.motivo?.takeIf { it.isNotBlank() }?.let { TextosTurnoDoContratante.MOTIVO_DO_CANCELAMENTO.format(it) },
                    runCatching { instanteDoServidor(cancelamento.canceladaEm) }.getOrNull()
                        ?.let { TextosTurnoDoContratante.CANCELADA_EM.format(it.atZone(FUSO).format(FORMATO_DATA_E_HORA)) },
                ).forEach { Text(text = it, style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave) }
            }
        }
    }
}

/** O bloco "Chegada". Presença verificada ou não verificada já está dita no selo do cartão de status. */
@Composable
private fun Chegada(estado: EstadoTurnoDoContratante, cartaoDoCodigo: (@Composable () -> Unit)?) {
    val contexto = estado.contexto
    val nome = contexto.profissional?.nome ?: ""
    if (estado.presenca == PresencaDoTurno.CANCELADA) return Cancelamento(estado)
    if (estado.presenca == PresencaDoTurno.NAO_VERIFICADA) return
    if (estado.presenca == PresencaDoTurno.VERIFICADA) {
        val checkinEm = contexto.checkinEm ?: return
        Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
            RotuloDeGrupo(TextosTurnoDoContratante.CHEGADA)
            CorpoDaChegada(TextosTurnoDoContratante.detalheDoCheckin(hora(checkinEm), contexto.checkinTipo))
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
        RotuloDeGrupo(TextosTurnoDoContratante.CHEGADA)
        when (estado.presenca) {
            PresencaDoTurno.AGUARDANDO -> CorpoDaChegada(TextosTurnoDoContratante.AGUARDANDO)
            PresencaDoTurno.A_CAMINHO ->
                CorpoDaChegada(TextosTurnoDoContratante.A_CAMINHO.format(nome, contexto.aCaminhoEm?.let(::hora).orEmpty()))
            PresencaDoTurno.EM_ATRASO -> AvisoFrila(tom = TomAviso.ALERTA, mensagem = if (contexto.buscaEncerrada) TextosTurnoDoContratante.EM_ATRASO_SEM_REABRIR else TextosTurnoDoContratante.EM_ATRASO)
            PresencaDoTurno.CHECKIN_MANUAL_PENDENTE -> {
                CorpoDaChegada(
                    contexto.checkinEm
                        ?.let { TextosTurnoDoContratante.CHECKIN_PENDENTE_COM_HORA.format(nome, hora(it)) }
                        ?: TextosTurnoDoContratante.CHECKIN_PENDENTE.format(nome),
                )
                cartaoDoCodigo?.invoke()
            }
            PresencaDoTurno.VERIFICADA, PresencaDoTurno.NAO_VERIFICADA, PresencaDoTurno.CANCELADA -> Unit
        }
    }
}

@Composable
private fun CorpoDaChegada(texto: String) {
    Text(text = texto, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta)
}

private val FUSO = ZoneId.of("America/Sao_Paulo")
private val FORMATO_HORA = DateTimeFormatter.ofPattern("HH:mm")
private val FORMATO_DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val FORMATO_DATA_E_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy, HH:mm")

private fun hora(instante: Instant): String = instante.atZone(FUSO).format(FORMATO_HORA)

/** "12/11/2026, 18:00 – 21:00" no mesmo dia; "12/11/2026 18:00 – 13/11/2026 02:00" em dias diferentes. */
internal fun horario(inicio: Instant?, fim: Instant?): String? {
    if (inicio == null || fim == null) return null
    val dataDoInicio = inicio.atZone(FUSO).format(FORMATO_DATA)
    val dataDoFim = fim.atZone(FUSO).format(FORMATO_DATA)
    return if (dataDoInicio == dataDoFim) {
        "$dataDoInicio, ${hora(inicio)} – ${hora(fim)}"
    } else {
        "$dataDoInicio ${hora(inicio)} – $dataDoFim ${hora(fim)}"
    }
}

/** Os textos da folha de cancelamento da posição (os de `TextosCancelarVaga`, no mesmo tom; o efeito é o de `TextosDoCancelamento` do iOS). */
internal object TextosCancelarPosicao {
    const val FALTAM_PARA_O_INICIO = "Faltam %s para o início."
    const val MENOS_DE_UMA_HORA = "menos de 1 h"
    const val HORAS = "%d h"
    const val JA_COMECOU = "O turno já começou."
    const val REABRE = "A posição volta a ser oferecida a outros profissionais, e quem estava confirmado será avisado."
    const val NAO_REABRE = "A posição não será reaberta: o turno fica descoberto, e quem estava confirmado será avisado."
    const val BUSCA_ENCERRADA = "A casa parou de procurar gente, então o lugar não reabre. Quem estava confirmado será avisado."
    const val SEM_FALTA = "Não conta como falta para o profissional."
    /** Sem o início do turno não dá para dizer se reabre: só o que vale nos dois casos. */
    const val SEM_INICIO = "Quem estava confirmado será avisado. $SEM_FALTA"
    const val TITULO = "Cancelar posição"
    const val MOTIVO_TITULO = "Qual é o motivo?"
    const val DETALHES_OPCIONAIS = "Quer explicar melhor? (opcional)"
    const val DETALHES_OBRIGATORIOS = "Descreva o motivo (pelo menos 3 caracteres)"
    const val CONFIRMAR = "Confirmar cancelamento"
    const val VOLTAR = "Voltar"
}

/** A folha de motivos da casa ao cancelar a posição (paridade com `CancelamentoViewModel` do iOS): os motivos da casa e o detalhe. */
@Composable
private fun FolhaDeMotivosDoCancelamento(estado: EstadoTurnoDoContratante, acoes: AcoesTurnoDoContratante, modifier: Modifier = Modifier) {
    BackHandler(onBack = acoes.aoDesistir)
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = FrilaTema.cores.fundo,
        bottomBar = {
            RodapeAncorado {
                estado.avisoDoCancelamento?.let { MensagemJuntoAoBotao(it) }
                BotaoPrimario(
                    texto = TextosCancelarPosicao.CONFIRMAR,
                    aoClicar = acoes.aoConfirmarCancelamento,
                    habilitado = estado.motivoCompletoDoCancelamento != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                LinkFrila(texto = TextosCancelarPosicao.VOLTAR, aoClicar = acoes.aoDesistir)
            }
        },
    ) { preenchimento ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FrilaEspacamento.grupo, vertical = FrilaEspacamento.grupo),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.grupo),
        ) {
            TituloDaTela(TextosCancelarPosicao.TITULO)
            Text(
                text = avisoDoEfeitoDoCancelamento(estado.contexto.inicio, estado.agora(), estado.contexto.buscaEncerrada),
                style = FrilaTipo.corpo,
                color = FrilaTema.cores.tinta,
                modifier = Modifier.testTag("efeito-do-cancelamento"),
            )
            FrilaGrupoDeLinhas(titulo = TextosCancelarPosicao.MOTIVO_TITULO) {
                MotivoDeCancelamentoDaCasa.entries.forEach { motivo ->
                    linha {
                        FrilaLinhaDeOpcao(
                            titulo = motivo.texto,
                            marcada = estado.motivoDoCancelamento == motivo,
                            aoClicar = { acoes.aoEscolherMotivoDoCancelamento(motivo) },
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                Text(text = TextosDoCancelamento.SEM_DADOS_DE_SAUDE, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta)
                CampoDeTexto(
                    valor = estado.detalhesDoCancelamento,
                    aoMudar = acoes.aoMudarDetalhesDoCancelamento,
                    rotulo = if (estado.motivoDoCancelamento?.exigeDetalhes == true) {
                        TextosCancelarPosicao.DETALHES_OBRIGATORIOS
                    } else {
                        TextosCancelarPosicao.DETALHES_OPCIONAIS
                    },
                    umaLinha = false,
                    linhasMinimas = 3,
                )
            }
        }
    }
}

/** Os textos do cartão de avaliação da casa quando o turno já foi avaliado (paridade com `TextosDoProfissional.Avaliacao` do iOS). */
internal object TextosDaAvaliacaoDaCasa {
    const val VER_AVALIACAO = "Ver avaliação"

    fun status(resposta: Boolean?): String = when (resposta) {
        true -> "Turno avaliado · Resposta: Sim"
        false -> "Turno avaliado · Resposta: Não"
        null -> "Turno avaliado"
    }
}

/**
 * O que acontece depois de a casa cancelar a posição, dito antes do toque (RN12; `TextosDoCancelamento.aviso` do iOS, lado do contratante):
 * quanto falta para o início e, **antes** dele, que a posição volta a ser oferecida; **a partir** dele (`antecedência <= 0`), que não reabre e
 * o turno fica descoberto. Nos dois, quem estava confirmado é avisado e a casa não gera falta para o profissional. É a leitura local da regra
 * pelo relógio: quem decide é o servidor, e o desfecho de verdade vem no `ResultadoCancelamento.reaberta`. Sem o início, só o que vale sempre.
 */
internal fun avisoDoEfeitoDoCancelamento(inicio: Instant?, agora: Instant, buscaEncerrada: Boolean = false): String {
    if (inicio == null) return TextosCancelarPosicao.SEM_INICIO
    val antecedencia = java.time.Duration.between(agora, inicio)
    if (antecedencia <= java.time.Duration.ZERO) {
        return "${TextosCancelarPosicao.JA_COMECOU} ${TextosCancelarPosicao.NAO_REABRE} ${TextosCancelarPosicao.SEM_FALTA}"
    }
    val tempo = if (antecedencia < java.time.Duration.ofHours(1)) {
        TextosCancelarPosicao.MENOS_DE_UMA_HORA
    } else {
        TextosCancelarPosicao.HORAS.format(antecedencia.toHours())
    }
    return "${TextosCancelarPosicao.FALTAM_PARA_O_INICIO.format(tempo)} ${if (buscaEncerrada) TextosCancelarPosicao.BUSCA_ENCERRADA else TextosCancelarPosicao.REABRE} ${TextosCancelarPosicao.SEM_FALTA}"
}
