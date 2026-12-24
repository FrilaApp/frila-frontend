package br.com.frila.feature.turnos

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.CampoDeTexto
import br.com.frila.core.designsystem.componentes.FrilaGrupoDeLinhas
import br.com.frila.core.designsystem.componentes.FrilaLinhaDeOpcao
import br.com.frila.core.designsystem.componentes.LinkFrila
import br.com.frila.core.designsystem.componentes.MensagemJuntoAoBotao
import br.com.frila.core.designsystem.componentes.RodapeAncorado
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.dominio.modelo.MotivoCancelamento
import br.com.frila.core.dominio.modelo.TextosDoCancelamento

/** Textos da desistência do profissional. Os do Jurídico estão em [TextosDoCancelamento] e ficam à vista. */
internal object TextosCancelarTurno {
    const val TITULO = "Cancelar turno"
    const val COM_FALTA = "Faltam menos de 24 horas. Este cancelamento conta como falta na sua taxa de comparecimento."
    const val SEM_FALTA = "Este cancelamento não afeta sua taxa de comparecimento."
    const val DENUNCIAR = "Denunciar"
    const val MOTIVO_TITULO = "Qual é o motivo?"
    const val DETALHES_OPCIONAIS = "Quer explicar melhor? (opcional)"
    const val DETALHES_OBRIGATORIOS = "Descreva o motivo (pelo menos 3 caracteres)"
    const val CONFIRMAR = "Confirmar cancelamento"
    const val CANCELANDO = "Cancelando…"
    const val VOLTAR = "Voltar"
    const val PEDIR_AJUDA = "Pedir ajuda com o turno"
}

/**
 * Desistir do turno (RN12; paridade com `FolhaDeCancelamento.swift`, no desenho da folha de motivos da casa): o efeito pela antecedência, quem
 * lê o motivo, a lista e o detalhe. Sem motivo o botão não liga. Confirmar é secundário, não laranja: cancelar um turno não é o caminho que o
 * produto quer incentivar. Falta o desenho final.
 */
@Composable
fun TelaCancelarTurno(
    estado: EstadoCancelamentoTurno,
    aoSelecionarMotivo: (MotivoCancelamento) -> Unit,
    aoAtualizarDetalhes: (String) -> Unit,
    aoConfirmar: () -> Unit,
    aoVoltar: () -> Unit,
    modifier: Modifier = Modifier,
    /** Abre a denúncia da casa deste turno. Nulo esconde o link. */
    aoDenunciar: (() -> Unit)? = null,
    /** Abre a ajuda deste turno: a recusa por presença confirmada manda tocar neste botão. Nulo o esconde. */
    aoPedirAjuda: (() -> Unit)? = null,
) {
    val emitirFeedback = lembrarFeedbackAcaoCritica()
    val cores = FrilaTema.cores
    val podeEditar = !estado.enviando && !estado.naFila
    BackHandler { if (!estado.enviando) aoVoltar() }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = cores.fundo,
        bottomBar = {
            RodapeAncorado {
                if (!estado.semVolta) estado.mensagemErro?.let { MensagemJuntoAoBotao(it, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
                if (estado.semVolta) {
                    aoPedirAjuda?.let { LinkFrila(texto = TextosCancelarTurno.PEDIR_AJUDA, aoClicar = it) }
                }
                if (!estado.semVolta) BotaoSecundario(
                    texto = if (estado.enviando) TextosCancelarTurno.CANCELANDO else TextosCancelarTurno.CONFIRMAR,
                    aoClicar = { emitirFeedback(); aoConfirmar() },
                    habilitado = estado.podeConfirmar,
                    modifier = Modifier.fillMaxWidth(),
                )
                LinkFrila(texto = TextosCancelarTurno.VOLTAR, aoClicar = aoVoltar, habilitado = !estado.enviando)
            }
        },
    ) { preenchimento ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .verticalScroll(rememberScrollState())
                .padding(FrilaEspacamento.grupo),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.grupo),
        ) {
            TituloDaTela(TextosCancelarTurno.TITULO)
            if (estado.semVolta) {
                // A presença já foi confirmada: não há motivo a escolher nem falta a avisar. Ficam a recusa inteira e os caminhos de ajuda.
                Text(
                    text = estado.mensagemErro.orEmpty(),
                    style = FrilaTipo.corpo,
                    color = cores.tinta,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
                aoDenunciar?.let {
                    LinkFrila(texto = TextosCancelarTurno.DENUNCIAR, aoClicar = it, modifier = Modifier.testTag("cancelar-turno-denunciar"))
                }
                return@Column
            }
            Text(
                text = if (estado.contaComoFalta) TextosCancelarTurno.COM_FALTA else TextosCancelarTurno.SEM_FALTA,
                style = if (estado.contaComoFalta) FrilaTipo.rotuloSecundario else FrilaTipo.corpo,
                color = cores.tinta,
            )
            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                Text(text = TextosDoCancelamento.A_CASA_VE_O_MOTIVO, style = FrilaTipo.corpo, color = cores.tinta)
                aoDenunciar?.let {
                    LinkFrila(
                        texto = TextosCancelarTurno.DENUNCIAR,
                        aoClicar = it,
                        habilitado = !estado.enviando,
                        modifier = Modifier.testTag("cancelar-turno-denunciar"),
                    )
                }
            }
            FrilaGrupoDeLinhas(titulo = TextosCancelarTurno.MOTIVO_TITULO) {
                MotivoCancelamento.entries.forEach { motivo ->
                    linha {
                        FrilaLinhaDeOpcao(
                            titulo = motivo.descricao,
                            marcada = estado.motivoSelecionado == motivo,
                            aoClicar = { aoSelecionarMotivo(motivo) },
                            habilitada = podeEditar,
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                Text(text = TextosDoCancelamento.SEM_DADOS_DE_SAUDE, style = FrilaTipo.corpo, color = cores.tinta)
                CampoDeTexto(
                    valor = estado.detalhes,
                    aoMudar = aoAtualizarDetalhes,
                    rotulo = if (estado.motivoSelecionado?.exigeDetalhes == true) {
                        TextosCancelarTurno.DETALHES_OBRIGATORIOS
                    } else {
                        TextosCancelarTurno.DETALHES_OPCIONAIS
                    },
                    habilitado = podeEditar,
                    umaLinha = false,
                    linhasMinimas = 3,
                )
            }
        }
    }
}
