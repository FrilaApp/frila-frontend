package br.com.frila.feature.entrada

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoAutenticacao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.TelaEntrada
import br.com.frila.feature.entrada.recuperacao.RecuperacaoSenhaViewModel
import br.com.frila.feature.entrada.recuperacao.TelaRecuperacaoSenha
import br.com.frila.feature.entrada.senha.EntradaComSenhaViewModel
import br.com.frila.feature.entrada.senha.TelaEntradaComSenha
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** xqHJ3fdC: sugestão de domínio de e-mail compartilhada entre entrada, senha e recuperação. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SugestoesDeDominioDeEmailTest {

    @get:Rule
    val rule = createComposeRule()

    private fun servicoFalso(): ServicoAutenticacao {
        val cliente = ClienteSupabase(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = MockEngine {
                respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
        return ServicoAutenticacao(cliente)
    }

    @Test
    fun regraDeCandidatosSegueParidadeIos() {
        assertTrue(SugestaoDeDominioDeEmail.candidatos("").isEmpty())
        assertTrue(SugestaoDeDominioDeEmail.candidatos("ana").isEmpty())
        assertTrue(SugestaoDeDominioDeEmail.candidatos("@gmail").isEmpty())
        assertTrue(SugestaoDeDominioDeEmail.candidatos("ana@@g").isEmpty())
        assertTrue(SugestaoDeDominioDeEmail.candidatos("ana @g").isEmpty())
        assertTrue(SugestaoDeDominioDeEmail.candidatos("ana@g ").isEmpty())
        assertTrue(SugestaoDeDominioDeEmail.candidatos("ana@gmail.com").isEmpty())

        assertEquals(SugestaoDeDominioDeEmail.DOMINIOS, SugestaoDeDominioDeEmail.candidatos("ana@"))
        assertEquals(listOf("gmail.com"), SugestaoDeDominioDeEmail.candidatos("ana@g"))
        assertEquals(listOf("gmail.com"), SugestaoDeDominioDeEmail.candidatos("ana@G"))
        assertEquals(listOf("yahoo.com.br", "yahoo.com"), SugestaoDeDominioDeEmail.candidatos("ana@yahoo.com"))
        assertEquals("ana@gmail.com", SugestaoDeDominioDeEmail.completar("ana@g", "gmail.com"))
    }

    @Test
    fun telaEntradaSugereECompletaComUmToque() {
        val vm = EntradaViewModel(
            servicoAutenticacao = servicoFalso(),
            escopo = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
        vm.aoMudarEmail("ana@g")

        rule.setContent {
            FrilaTheme { TelaEntrada(viewModel = vm, aoReceberCodigo = {}) }
        }

        rule.onNodeWithTag("faixa-sugestoes-dominio").performScrollTo()
        rule.onNodeWithTag("sugestao-dominio-gmail.com")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .performClick()

        assertEquals("ana@gmail.com", vm.estado.value.email)
        rule.onNodeWithTag("sugestao-dominio-gmail.com").assertDoesNotExist()
    }

    @Test
    fun telaEntradaComSenhaOfereceAsMesmasSugestoesECompleta() {
        val armazenamento = ArmazenamentoDeSessaoEmMemoria()
        val vm = EntradaComSenhaViewModel(
            servicoAutenticacao = servicoFalso(),
            armazenamentoDeSessao = armazenamento,
            escopo = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
        vm.aoMudarEmail("ana@")

        rule.setContent {
            FrilaTheme {
                TelaEntradaComSenha(
                    viewModel = vm,
                    aoAutenticar = {},
                    aoCriarConta = {},
                    aoRecuperarSenha = {},
                    aoEntrarDemonstracao = {},
                )
            }
        }

        rule.onNodeWithTag("faixa-sugestoes-dominio").performScrollTo()
        rule.onNodeWithTag("sugestao-dominio-gmail.com").assertIsDisplayed()
        rule.onNodeWithTag("sugestao-dominio-hotmail.com").assertIsDisplayed().performClick()

        assertEquals("ana@hotmail.com", vm.estado.value.email)
        rule.onNodeWithTag("sugestao-dominio-hotmail.com").assertDoesNotExist()
    }

    @Test
    fun telaRecuperacaoSenhaOfereceAsMesmasSugestoesECompleta() {
        val vm = RecuperacaoSenhaViewModel(
            servicoAutenticacao = servicoFalso(),
            escopo = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
        vm.aoMudarEmail("ana@o")

        rule.setContent {
            FrilaTheme {
                TelaRecuperacaoSenha(
                    viewModel = vm,
                    aoAvancarParaCodigo = {},
                    aoVoltarParaLogin = {},
                )
            }
        }

        rule.onNodeWithTag("sugestao-dominio-outlook.com").performScrollTo().assertIsDisplayed().performClick()

        assertEquals("ana@outlook.com", vm.estado.value.email)
        rule.onNodeWithTag("sugestao-dominio-outlook.com").assertDoesNotExist()
    }
}
