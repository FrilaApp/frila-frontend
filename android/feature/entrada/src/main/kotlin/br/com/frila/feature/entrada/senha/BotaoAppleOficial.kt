package br.com.frila.feature.entrada.senha

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import br.com.frila.core.designsystem.componentes.focoAcessivelFrila
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.feature.entrada.R
import kotlin.math.max

@Composable
internal fun BotaoAppleOficial(texto: String, aoClicar: () -> Unit, habilitado: Boolean, modifier: Modifier = Modifier) {
    val escuro = FrilaTema.cores.fundo.luminance() < 0.5f
    val fundo = if (escuro) Color.White else Color.Black
    val tinta = if (escuro) Color.Black else Color.White
    OutlinedButton(
        onClick = aoClicar,
        enabled = habilitado,
        modifier = modifier.heightIn(min = FrilaMetricas.alturaBotao).focoAcessivelFrila(forma = CircleShape),
        shape = CircleShape,
        border = BorderStroke(1.dp, fundo),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = fundo, contentColor = tinta,
            disabledContainerColor = fundo, disabledContentColor = tinta,
        ),
        contentPadding = PaddingValues(0.dp),
    ) {
        Layout(content = {
            Image(painterResource(if (escuro) R.drawable.login_apple_logo_only_preto else R.drawable.login_apple_logo_only_branco), contentDescription = null)
            Text(texto, style = FrilaTipo.rotuloSecundario, textAlign = TextAlign.Center)
        }) { itens, limites ->
            val margem = 12.dp.roundToPx()
            val minimo = FrilaMetricas.alturaBotao.roundToPx()
            // Em fonte normal tamanhoLogo == altura (48 dp); em fonte grande evita que o ícone cresça e roube largura do título.
            val tamanhoLogo = minimo
            val titulo = itens[1].measure(limites.copy(minWidth = 0, minHeight = 0,
                maxWidth = (limites.maxWidth - 2 * margem - tamanhoLogo).coerceAtLeast(0)))
            val altura = max(minimo, titulo.height + 2 * margem)
            val logo = itens[0].measure(androidx.compose.ui.unit.Constraints.fixed(tamanhoLogo, tamanhoLogo))
            val largura = limites.constrainWidth(logo.width + titulo.width + 2 * margem)
            layout(largura, limites.constrainHeight(altura)) {
                val inicio = (largura - logo.width - titulo.width) / 2
                logo.placeRelative(inicio, (altura - logo.height) / 2)
                titulo.placeRelative(inicio + logo.width, (altura - titulo.height) / 2)
            }
        }
    }
}
