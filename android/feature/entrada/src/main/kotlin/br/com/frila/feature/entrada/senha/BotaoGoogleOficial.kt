package br.com.frila.feature.entrada.senha

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.com.frila.core.designsystem.componentes.focoAcessivelFrila
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.feature.entrada.R

// Cores exigidas pela marca Google, isoladas dos tokens da marca Frila.
private val FUNDO_GOOGLE = Color.White
private val TEXTO_GOOGLE = Color(0xFF1F1F1F)
private val BORDA_GOOGLE = Color(0xFF747775)

@Composable
internal fun BotaoGoogleOficial(texto: String, aoClicar: () -> Unit, habilitado: Boolean, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = aoClicar,
        enabled = habilitado,
        modifier = modifier.heightIn(min = FrilaMetricas.alturaBotao).focoAcessivelFrila(forma = CircleShape),
        shape = CircleShape,
        border = BorderStroke(1.dp, BORDA_GOOGLE),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = FUNDO_GOOGLE, contentColor = TEXTO_GOOGLE,
            disabledContainerColor = FUNDO_GOOGLE, disabledContentColor = TEXTO_GOOGLE,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // O arquivo vem diretamente das diretrizes oficiais; sem tint nem distorção.
            Image(painterResource(R.drawable.login_google_oficial), contentDescription = null, modifier = Modifier.size(20.dp))
            Text(texto, style = FrilaTipo.rotuloSecundario, textAlign = TextAlign.Center)
        }
    }
}
