package br.com.frila.feature.turnos.pagamento

import android.content.ClipData
import android.os.PersistableBundle
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import br.com.frila.core.designsystem.componentes.AvisoFrila
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.CartaoFrila
import br.com.frila.core.designsystem.componentes.EstadoCarregando
import br.com.frila.core.designsystem.componentes.EstadoErro
import br.com.frila.core.designsystem.componentes.EstiloDoSelo
import br.com.frila.core.designsystem.componentes.FrilaBottomSheet
import br.com.frila.core.designsystem.componentes.FrilaGrupoDeLinhas
import br.com.frila.core.designsystem.componentes.SeloDeStatus
import br.com.frila.core.designsystem.componentes.TomAviso
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.dominio.modelo.Dinheiro
import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDaCasa
import br.com.frila.core.dominio.modelo.EstadoDoPagamentoDoProfissional
import br.com.frila.core.dominio.modelo.FonteDoPagamento
import br.com.frila.core.dominio.modelo.PagamentoDaCasa
import br.com.frila.core.dominio.modelo.PagamentoDoProfissional
import br.com.frila.core.dominio.modelo.PixDoPagamento
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** O pagamento do turno para a Casa: situação, valores que o servidor mandou e o Pix enquanto espera o pagamento. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FolhaDoPagamentoDaCasa(posicaoId: String, fonte: FonteDoPagamento, aoFechar: () -> Unit) {
    val areaDeTransferencia = LocalClipboardManager.current
    val modelo = remember(posicaoId, fonte) {
        ModeloDoPagamentoDaCasa(posicaoId, fonte, relogioMs = SystemClock::elapsedRealtime) {
            areaDeTransferencia.setClip(ClipEntry(conteudoSensivel(it)))
        }
    }
    val leitura by modelo.leitor.estado.collectAsState()
    val pix by modelo.pix.collectAsState()
    LerAoRetomar(modelo, modelo::retomar)
    val escopo = rememberCoroutineScope()
    // O contador para com a tela em segundo plano. A leitura que ele pede roda fora dele: o tempo segue com a rede lenta.
    LifecycleResumeEffect(modelo) {
        val contador = escopo.launch {
            while (true) {
                escopo.launch { modelo.passo() }
                delay(1_000)
            }
        }
        onPauseOrDispose { contador.cancel() }
    }
    FrilaBottomSheet(onDismissRequest = aoFechar, titulo = TextosDoPagamento.TITULO) {
        ConteudoDoPagamento(leitura, aoAtualizar = { escopo.launch { modelo.carregar() } }) { pagamento ->
            PagamentoDaCasaNaTela(pagamento, pix, aoCopiar = modelo::copiarPix)
        }
    }
}

/** O pagamento do turno para o profissional: a situação e o valor dele, e nada do que é da Casa. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FolhaDoPagamentoDoProfissional(posicaoId: String, fonte: FonteDoPagamento, aoFechar: () -> Unit) {
    val leitor = remember(posicaoId, fonte) { leitorDoProfissional(posicaoId, fonte, relogioMs = SystemClock::elapsedRealtime) }
    val leitura by leitor.estado.collectAsState()
    LerAoRetomar(leitor, leitor::retomar)
    val escopo = rememberCoroutineScope()
    FrilaBottomSheet(onDismissRequest = aoFechar, titulo = TextosDoPagamento.TITULO) {
        ConteudoDoPagamento(leitura, aoAtualizar = { escopo.launch { leitor.carregar() } }) { PagamentoDoProfissionalNaTela(it) }
    }
}

/** `ClipDescription.EXTRA_IS_SENSITIVE`, que só tem nome a partir do Android 13; antes dele vale o mesmo texto. */
internal const val MARCA_DE_CONTEUDO_SENSIVEL = "android.content.extra.IS_SENSITIVE"

/** O Pix copiado leva a marca que tira o código da prévia do sistema. Colar no app do banco continua igual. */
private fun conteudoSensivel(codigo: String): ClipData = ClipData.newPlainText("Pix", codigo).apply {
    description.extras = PersistableBundle().apply { putBoolean(MARCA_DE_CONTEUDO_SENSIVEL, true) }
}

/** Lê ao abrir e a cada volta à tela: quem paga sai para o app do banco. A leitura em voo não é cancelada pela saída. */
@Composable
private fun LerAoRetomar(chave: Any, ler: suspend () -> Unit) {
    val escopo = rememberCoroutineScope()
    LifecycleResumeEffect(chave) {
        escopo.launch { ler() }
        onPauseOrDispose { }
    }
}

/** O que os dois lados têm em comum: carregar, falhar, não saber mostrar, avisar que a leitura é velha e atualizar. */
@Composable
internal fun <P> ConteudoDoPagamento(
    leitura: EstadoDaLeitura<P>,
    aoAtualizar: () -> Unit,
    modifier: Modifier = Modifier,
    pagamentoNaTela: @Composable ColumnScope.(P) -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = FrilaEspacamento.grupo)
            .padding(top = FrilaEspacamento.item, bottom = FrilaEspacamento.grupo)
            .testTag("folha-pagamento"),
        verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco),
    ) {
        when (val situacao = leitura.situacao) {
            SituacaoDaLeitura.Carregando -> EstadoCarregando()
            SituacaoDaLeitura.Falhou -> EstadoErro(mensagem = TextosDoPagamento.FALHOU, aoTentarNovamente = aoAtualizar)
            SituacaoDaLeitura.Neutra -> {
                AvisoFrila(TomAviso.INFORMATIVO, TextosDoPagamento.NEUTRO, Modifier.testTag("pagamento-neutro"))
                UltimaLeitura(leitura, aoAtualizar)
            }
            is SituacaoDaLeitura.Mostrando -> {
                if (leitura.desatualizado) {
                    AvisoFrila(TomAviso.ALERTA, TextosDoPagamento.DESATUALIZADO, Modifier.testTag("pagamento-desatualizado"))
                }
                pagamentoNaTela(situacao.pagamento)
                UltimaLeitura(leitura, aoAtualizar)
            }
        }
    }
}

@Composable
private fun UltimaLeitura(leitura: EstadoDaLeitura<*>, aoAtualizar: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
        leitura.lidoEm?.let { Apoio(TextosDoPagamento.ULTIMA_LEITURA.format(dataEHora(it))) }
        BotaoSecundario(
            texto = TextosDoPagamento.ATUALIZAR,
            aoClicar = aoAtualizar,
            habilitado = !leitura.emVoo,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun PagamentoDaCasaNaTela(pagamento: PagamentoDaCasa, pix: EstadoDoPix, aoCopiar: () -> Unit) {
    CartaoDaSituacao(TextosDoPagamento.situacao(pagamento, prazoEncerrado = pix.segundos == 0), pagamento.estado.estilo)
    if (pagamento.outroPagamentoEmAnalise) {
        AvisoFrila(
            TomAviso.ALERTA,
            TextosDoPagamento.outroEmAnalise(pagamento, prazoEncerrado = pix.segundos == 0),
            Modifier.testTag("outro-pagamento-em-analise"),
        )
    }
    FrilaGrupoDeLinhas {
        linha { LinhaDeValor(TextosDoPagamento.DIARIA, pagamento.diaria) }
        linha { LinhaDeValor(TextosDoPagamento.TAXA, pagamento.taxa) }
        linha { LinhaDeValor(TextosDoPagamento.TOTAL, pagamento.total, destaque = true) }
        // Na devolução em parte o valor já está na explicação.
        pagamento.valorDevolvido?.takeIf { pagamento.estado == EstadoDoPagamentoDaCasa.DEVOLVIDO }?.let { linha { LinhaDeValor(TextosDoPagamento.VALOR_DEVOLVIDO, it, destaque = true) } }
    }
    pagamento.pix?.let { BlocoDoPix(it, pix, aoCopiar) }
}

@Composable
internal fun PagamentoDoProfissionalNaTela(pagamento: PagamentoDoProfissional) {
    CartaoDaSituacao(TextosDoPagamento.situacao(pagamento), pagamento.estado.estilo)
    FrilaGrupoDeLinhas {
        linha { LinhaDeValor(TextosDoPagamento.SEU_VALOR, pagamento.valor, destaque = true) }
    }
}

@Composable
private fun BlocoDoPix(pix: PixDoPagamento, estado: EstadoDoPix, aoCopiar: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
        if (estado.segundos > 0) {
            Apoio(TextosDoPagamento.VALIDADE.format(tempo(estado.segundos)))
            Apoio(TextosDoPagamento.VENCE_EM.format(dataEHora(pix.expiraEm)))
            if (estado.copiado) AvisoFrila(TomAviso.INFORMATIVO, TextosDoPagamento.PIX_COPIADO)
        } else {
            AvisoFrila(TomAviso.ALERTA, TextosDoPagamento.PIX_NO_ZERO)
        }
        if (estado.segundos > 0) {
            BotaoPrimario(texto = TextosDoPagamento.COPIAR_PIX, aoClicar = aoCopiar, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun CartaoDaSituacao(situacao: TextosDoPagamento.Situacao, estilo: EstiloDoSelo) {
    CartaoFrila(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
        ) {
            SeloDeStatus(texto = situacao.selo, estilo = estilo)
            Text(text = situacao.explicacao, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta)
        }
    }
}

/** Com texto grande, o valor desce para a linha de baixo em vez de cortar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LinhaDeValor(rotulo: String, valor: Dinheiro, destaque: Boolean = false) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = FrilaMetricas.alvoMinimo)
            .padding(horizontal = FrilaEspacamento.bloco, vertical = FrilaEspacamento.compacto)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = rotulo, style = FrilaTipo.corpo, color = FrilaTema.cores.tintaSuave)
        Text(text = valor.formatado(), style = if (destaque) FrilaTipo.nome else FrilaTipo.corpo, color = FrilaTema.cores.tinta)
    }
}

@Composable
private fun Apoio(texto: String) {
    Text(text = texto, style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave)
}

private val EstadoDoPagamentoDaCasa.estilo: EstiloDoSelo
    get() = when (this) {
        EstadoDoPagamentoDaCasa.GERANDO_PIX, EstadoDoPagamentoDaCasa.AGUARDANDO_PAGAMENTO,
        EstadoDoPagamentoDaCasa.DEVOLUCAO_EM_ANDAMENTO,
        -> EstiloDoSelo.ANDAMENTO
        EstadoDoPagamentoDaCasa.PAGO -> EstiloDoSelo.CONFIRMADO
        EstadoDoPagamentoDaCasa.FALHA, EstadoDoPagamentoDaCasa.EM_ANALISE, EstadoDoPagamentoDaCasa.DEVOLUCAO_NAO_CONCLUIDA,
        -> EstiloDoSelo.CONTORNO
        EstadoDoPagamentoDaCasa.VENCIDO, EstadoDoPagamentoDaCasa.DEVOLVIDO, EstadoDoPagamentoDaCasa.DEVOLVIDO_EM_PARTE,
        -> EstiloDoSelo.ENCERRADO
    }

private val EstadoDoPagamentoDoProfissional.estilo: EstiloDoSelo
    get() = when (this) {
        EstadoDoPagamentoDoProfissional.AGUARDANDO_CASA, EstadoDoPagamentoDoProfissional.EM_ANALISE -> EstiloDoSelo.CONTORNO
        EstadoDoPagamentoDoProfissional.CONFIRMADO_RETIDO, EstadoDoPagamentoDoProfissional.A_CAMINHO,
        EstadoDoPagamentoDoProfissional.DEVOLUCAO_EM_ANDAMENTO,
        -> EstiloDoSelo.ANDAMENTO
        EstadoDoPagamentoDoProfissional.RECEBIDO -> EstiloDoSelo.CONFIRMADO
        EstadoDoPagamentoDoProfissional.CANCELADO -> EstiloDoSelo.ENCERRADO
    }

private val DATA_E_HORA =
    DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm", Locale.forLanguageTag("pt-BR")).withZone(ZoneId.of("America/Sao_Paulo"))

private fun dataEHora(instante: Instant): String = DATA_E_HORA.format(instante)

/** "14:54", ou "1:02:03" a partir de uma hora. */
internal fun tempo(segundos: Int): String {
    val minutosESegundos = "%02d:%02d".format(segundos / 60 % 60, segundos % 60)
    return if (segundos >= 3600) "${segundos / 3600}:$minutosESegundos" else minutosESegundos.replaceFirst(Regex("^0"), "")
}
