package br.com.frila.feature.conta

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoConta
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import kotlinx.coroutines.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelaDocumentoPendenteTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun telaObrigatoriaNaoTemPularEMantemSairEExcluirAcessiveis() {
        val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine {
            respond("""{"id":"u1","perfil":"profissional","nome":"Pessoa Sintética","email":"p@example.test","nascimento":"1990-01-01","estado":"ativa","falta_documento":true}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val vm = DocumentoPendenteViewModel(ServicoConta(cliente), escopo)
            runBlocking { vm.carregar().join() }
            var saiu = 0; var excluiu = 0
            rule.setContent { FrilaTheme { TelaDocumentoPendente(vm, { saiu++ }, { excluiu++ }) } }
            rule.onNodeWithText("Pular").assertDoesNotExist()
            rule.onNodeWithText("Depois").assertDoesNotExist()
            rule.onNodeWithText("Sair da conta").performScrollTo().performClick()
            rule.onNodeWithText("Excluir conta").performScrollTo().performClick()
            rule.runOnIdle { assertEquals(1, saiu); assertEquals(1, excluiu) }
        } finally { escopo.cancel(); cliente.close() }
    }

    private fun textoDeApoioPara(perfil: String, apoio: String, rotulo: String) {
        val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val cliente = ClienteSupabase("https://sintetico.test", "chave", engine = MockEngine {
            respond("""{"id":"u1","perfil":"$perfil","nome":"Pessoa Sintética","email":"p@example.test","nascimento":"1990-01-01","estado":"ativa","falta_documento":true}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val vm = DocumentoPendenteViewModel(ServicoConta(cliente), escopo)
            runBlocking { vm.carregar().join() }
            rule.setContent { FrilaTheme { TelaDocumentoPendente(vm, {}, {}) } }
            rule.onNodeWithText("Informe seu documento").assertIsDisplayed()
            rule.onNodeWithText(apoio).assertIsDisplayed()
            rule.onNodeWithText(rotulo).assertIsDisplayed()
        } finally { escopo.cancel(); cliente.close() }
    }

    @Test
    fun contratanteVeOApoioDeCpfOuCnpjECasaConvidada() = textoDeApoioPara(
        "contratante",
        "Informe seu CPF. Se você vai cadastrar uma casa, pode informar o CNPJ dela. Se foi convidado para uma casa, use o seu CPF.",
        "CPF ou CNPJ",
    )

    @Test
    fun profissionalMantemOApoioAntigoERotuloCpf() = textoDeApoioPara(
        "profissional", "Para continuar usando sua conta, informe seu documento.", "CPF",
    )
}
