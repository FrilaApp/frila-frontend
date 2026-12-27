package br.com.frila.feature.suporte

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import br.com.frila.core.designsystem.componentes.AcaoDiscreta
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaRaios
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo

/**
 * Confirmação de uma só etapa, com a consequência escrita (bloquear e desbloquear), no sistema do Frila: `AlertDialog`
 * nativo em superfície com raio de cartão, texto em tinta e SEM laranja nem vermelho (o laranja é do botão que avança
 * na tela por baixo). Por padrão confirmar é [BotaoSecundario] e cancelar é [AcaoDiscreta]; com [destaqueNoCancelar],
 * manter o estado atual é que recebe o [BotaoSecundario] (T13: "Manter bloqueio" em destaque).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DialogoDeConfirmacao(
    titulo: String,
    mensagem: String,
    textoConfirmar: String,
    aoConfirmar: () -> Unit,
    textoCancelar: String,
    aoCancelar: () -> Unit,
    destaqueNoCancelar: Boolean = false,
    /** A frase da regra do bloqueio, acima dos botões. */
    comRegraDoBloqueio: Boolean = false,
) {
    val cores = FrilaTema.cores
    AlertDialog(
        onDismissRequest = aoCancelar,
        containerColor = cores.superficie,
        shape = RoundedCornerShape(FrilaRaios.cartao),
        title = {
            Text(
                text = titulo,
                style = FrilaTipo.nome,
                color = cores.tinta,
                modifier = Modifier.semantics { heading() },
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco),
            ) {
                Text(text = mensagem, style = FrilaTipo.corpo, color = cores.tinta)
                if (comRegraDoBloqueio) RegraDoBloqueio()
            }
        },
        confirmButton = {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item, Alignment.CenterVertically),
            ) {
                if (destaqueNoCancelar) {
                    AcaoDiscreta(texto = textoConfirmar, aoClicar = aoConfirmar, modifier = Modifier.testTag("dialogo-discreto"))
                    BotaoSecundario(texto = textoCancelar, aoClicar = aoCancelar, modifier = Modifier.testTag("dialogo-destaque"))
                } else {
                    AcaoDiscreta(texto = textoCancelar, aoClicar = aoCancelar, modifier = Modifier.testTag("dialogo-discreto"))
                    BotaoSecundario(texto = textoConfirmar, aoClicar = aoConfirmar, modifier = Modifier.testTag("dialogo-destaque"))
                }
            }
        },
    )
}

internal const val URL_DOS_TERMOS = "https://frilabr.com/termos"

/** A frase da regra: tocar em "Bloquear" é o aceite; "Termos de Uso" abre o texto. */
@Composable
private fun RegraDoBloqueio() {
    val cores = FrilaTema.cores
    val link = TextLinkStyles(SpanStyle(color = cores.tinta, textDecoration = TextDecoration.Underline))
    Text(
        text = buildAnnotatedString {
            append(TextosSuporte.REGRA_ANTES_DOS_TERMOS)
            withLink(LinkAnnotation.Url(URL_DOS_TERMOS, link)) { append(TextosSuporte.TERMOS_DE_USO) }
            append(TextosSuporte.REGRA_DEPOIS_DOS_TERMOS)
        },
        style = FrilaTipo.corpo,
        color = cores.tinta,
        modifier = Modifier.testTag("regra-do-bloqueio"),
    )
}
