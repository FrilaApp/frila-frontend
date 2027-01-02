package br.com.frila.feature.chamadas.profissional

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.EspecialidadeDto
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A fiação da [TelaEditarServicos] ao [EditarServicosViewModel]: o `TelasDoProfissionalTest` prova o
 * [ConteudoEditarServicos] com callbacks soltos; este prova que o botão Salvar da tela montada chega ao servidor.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelaEditarServicosTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun salvarNaTelaMontadaEnviaOServicoCarregadoAoServidor() {
        val rede = RedeDeTeste().apply {
            val perfil = Fixtures.perfilDetalhadoJson(servicos = listOf(Fixtures.servicoDiariaJson))
            ok("/rpc/meu_perfil_detalhado", perfil)
            ok("/rpc/definir_servicos", perfil)
        }
        val viewModel = EditarServicosViewModel(
            carregarPerfil = rede.servico::meuPerfilDetalhado,
            listarEspecialidades = { funcaoId ->
                listOf(EspecialidadeDto(id = Fixtures.ESPECIALIDADE, funcaoId = funcaoId, nome = "Eventos", ativo = true))
            },
            definir = rede.servico::definirServicos,
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        rule.setContent {
            FrilaTheme {
                TelaEditarServicos(viewModel = viewModel, aoVoltar = {})
            }
        }
        rule.waitUntil(TIMEOUT_MS) { viewModel.estado.value.carregou }

        rule.onNodeWithTag("salvar-servicos").performClick()
        rule.waitUntil(TIMEOUT_MS) { viewModel.estado.value.sucesso }

        val enviados = rede.doCaminho("/rpc/definir_servicos").single().corpo!!["servicos"]!!.jsonArray
        assertEquals(1, enviados.size)
        val servico = enviados[0].jsonObject
        assertEquals(Fixtures.FUNCAO, servico["funcao_id"]!!.jsonPrimitive.content)
        assertEquals("diaria", servico["unidade"]!!.jsonPrimitive.content)
        assertEquals(15000L, servico["valor_centavos"]!!.jsonPrimitive.content.toLong())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h2400dp")
    fun servicosMudadosEmOutroAparelhoAvisamEDeixamAPessoaEscolher() {
        var leituras = 0
        var envios = 0
        val rede = RedeDeTeste().apply {
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            fun perfil(versao: String, centavos: Int) = Fixtures.perfilDetalhadoJson(
                servicos = listOf(Fixtures.servicoDiariaJson.replace("15000", centavos.toString())),
            ).dropLast(1) + ",\"versao_dos_servicos\":\"" + versao + "\"}"
            resposta("/rpc/meu_perfil_detalhado") {
                leituras++
                respond(if (leituras == 1) perfil("v1", 15000) else perfil("v2", 18000), HttpStatusCode.OK, json)
            }
            resposta("/rpc/definir_servicos") {
                envios++
                if (envios == 1) {
                    respond(Fixtures.erro("perfil_mudou", "servicos"), HttpStatusCode.Conflict, json)
                } else {
                    respond(perfil("v3", 15000), HttpStatusCode.OK, json)
                }
            }
        }
        val viewModel = EditarServicosViewModel(
            carregarPerfil = rede.servico::meuPerfilDetalhado,
            listarEspecialidades = { emptyList() },
            definir = rede.servico::definirServicos,
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        rule.setContent {
            FrilaTheme {
                TelaEditarServicos(viewModel = viewModel, aoVoltar = {})
            }
        }
        rule.waitUntil(TIMEOUT_MS) { viewModel.estado.value.carregou }
        rule.runOnIdle { viewModel.editar(Fixtures.FUNCAO) { it.copy(valor = "200") } }
        rule.onNodeWithTag("salvar-servicos").performClick()
        rule.waitUntil(TIMEOUT_MS) { viewModel.estado.value.conflito != null }

        rule.onNodeWithText(TextosChamadaProfissional.SERVICOS_MUDARAM).assertIsDisplayed()
        rule.onNodeWithText(TextosChamadaProfissional.USAR_O_SALVO).assertIsDisplayed()
        rule.onNodeWithTag("salvar-servicos").assertIsNotEnabled()

        rule.onNodeWithText(TextosChamadaProfissional.MANTER_O_DA_TELA).performClick()
        rule.waitForIdle()
        assertEquals(1, envios)
        rule.onNodeWithTag("salvar-servicos").assertIsEnabled().performClick()
        rule.waitUntil(TIMEOUT_MS) { viewModel.estado.value.sucesso }

        val enviado = rede.doCaminho("/rpc/definir_servicos").last().corpo!!
        assertEquals("v2", enviado["versao_vista"]!!.jsonPrimitive.content)
        assertEquals(20000L, enviado["servicos"]!!.jsonArray[0].jsonObject["valor_centavos"]!!.jsonPrimitive.content.toLong())
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
