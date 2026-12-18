package br.com.frila.feature.conta

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.CampoDeTexto
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTipo

// TELA PROVISÓRIA: Fabrício revisa depois; usa os componentes e tokens existentes.
@Composable
fun TelaDocumentoPendente(vm: DocumentoPendenteViewModel, aoSair: () -> Unit, aoExcluir: () -> Unit) {
    val estado by vm.estado.collectAsStateWithLifecycle()
    BackHandler { /* A pendência não oferece pular. Sair e excluir seguem disponíveis. */ }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(FrilaEspacamento.grupo),
        verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.grupo)) {
        TituloDaTela("Informe seu documento")
        Text(
            if (estado.profissional == false) DocumentoPendenteViewModel.APOIO_CONTRATANTE else DocumentoPendenteViewModel.APOIO_PROFISSIONAL,
            style = FrilaTipo.apoio,
        )
        CampoDeTexto(valor = estado.documento, aoMudar = vm::mudarDocumento,
            rotulo = if (estado.profissional == true) "CPF" else "CPF ou CNPJ",
            habilitado = !estado.enviando && !estado.carregando,
            keyboardOptions = KeyboardOptions(keyboardType = if (estado.profissional == true) KeyboardType.Number else KeyboardType.Text))
        estado.erro?.let { Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
        BotaoPrimario(texto = "Salvar documento", aoClicar = { vm.salvar() },
            habilitado = !estado.enviando && !estado.carregando && estado.profissional != null, modifier = Modifier.fillMaxWidth())
        BotaoSecundario(texto = "Atualizar", aoClicar = { vm.carregar() }, habilitado = !estado.enviando && !estado.carregando, modifier = Modifier.fillMaxWidth())
        BotaoSecundario(texto = "Sair da conta", aoClicar = aoSair, modifier = Modifier.fillMaxWidth())
        BotaoSecundario(texto = "Excluir conta", aoClicar = aoExcluir, modifier = Modifier.fillMaxWidth())
    }
}
