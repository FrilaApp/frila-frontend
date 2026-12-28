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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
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
    val botoes: @Composable () -> Unit = {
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
    }
    // Com a regra, a frase do aceite fica fora da parte que rola, logo acima dos botões. Numa tela baixa demais para a letra em
    // uso, ela e os botões não cabem juntos: aí rola tudo, com os botões no fim, e ninguém bloqueia sem passar pela frase.
    // Janela mais estreita que 360 dp quebra o texto em mais linhas e precisa de mais altura. Só a configuração decide: não há volta.
    val janela = LocalConfiguration.current
    val estreiteza = LARGURA_DE_REFERENCIA_DP / janela.screenWidthDp.coerceIn(1, LARGURA_DE_REFERENCIA_DP.toInt())
    val cabeFixa = janela.screenHeightDp >= ALTURA_POR_ESCALA_DA_LETRA_DP * LocalDensity.current.fontScale * estreiteza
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
            if (comRegraDoBloqueio) {
                val espaco = Arrangement.spacedBy(FrilaEspacamento.bloco)
                val texto: @Composable () -> Unit = {
                    Text(text = mensagem, style = FrilaTipo.corpo, color = cores.tinta)
                    Text(text = TextosSuporte.REGRA_DO_BLOQUEIO, style = FrilaTipo.corpo, color = cores.tinta)
                }
                if (cabeFixa) {
                    Column(verticalArrangement = espaco) {
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = espaco) {
                            texto()
                        }
                        AceiteDaRegra()
                    }
                } else {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = espaco) {
                        texto()
                        AceiteDaRegra()
                        botoes()
                    }
                }
            } else {
                Text(
                    text = mensagem,
                    style = FrilaTipo.corpo,
                    color = cores.tinta,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            }
        },
        confirmButton = { if (!comRegraDoBloqueio || cabeFixa) botoes() },
    )
}

/** Altura de tela, por unidade da escala da letra, a partir da qual o título, a frase do aceite e os botões cabem juntos. */
private const val ALTURA_POR_ESCALA_DA_LETRA_DP = 280
private const val LARGURA_DE_REFERENCIA_DP = 360f

internal const val URL_DOS_TERMOS = "https://frilabr.com/termos"

/** A frase do aceite: tocar em "Bloquear" é o aceite; "Termos de Uso" abre o texto. */
@Composable
private fun AceiteDaRegra() {
    val cores = FrilaTema.cores
    val link = TextLinkStyles(SpanStyle(color = cores.tinta, textDecoration = TextDecoration.Underline))
    Text(
        text = buildAnnotatedString {
            append(TextosSuporte.ACEITE_ANTES_DOS_TERMOS)
            withLink(LinkAnnotation.Url(URL_DOS_TERMOS, link)) { append(TextosSuporte.TERMOS_DE_USO) }
            append(TextosSuporte.ACEITE_DEPOIS_DOS_TERMOS)
        },
        style = FrilaTipo.corpo,
        color = cores.tinta,
        modifier = Modifier.testTag("regra-do-bloqueio"),
    )
}
