package br.com.frila.feature.perfil

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoChamadaDireta
import br.com.frila.core.rede.ServicoPerfil
import br.com.frila.core.rede.StatusConectividade
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Apresentação e regiões: só dá para salvar depois de uma leitura que deu certo. Sem ela o formulário apareceria vazio, e salvar
 * apagaria o que está guardado. Aqui a pilha é a de verdade (serviços, cliente, ViewModel e tela) e o servidor é de mentira, para
 * contar os pedidos de gravação que saem.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp")
class ApresentacaoERegioesLeituraTest {

    @get:Rule
    val rule = createComposeRule()

    private class Resposta(val status: HttpStatusCode, val corpo: String, val tipo: String = "application/json")

    private val json = { corpo: String -> Resposta(HttpStatusCode.OK, corpo) }

    private val perfilGuardado = """{"id":"p1","usuario_id":"u1",
        "reputacao":{"positivas":0,"total":0,"turnos_considerados":0,"turnos_realizados":0},
        "apresentacao":"Garçom há 8 anos","onde_trabalhei":"Buffet de casamento","experiencia_faixa":"de_5_a_10_anos",
        "cursos":["Coquetelaria"],"idiomas":["portugues"],"atende_todo_df":false,
        "regioes":[{"id":3,"numero":"III","nome":"Taguatinga"}]}"""

    private val perfilVazio = """{"id":"p1","usuario_id":"u1",
        "reputacao":{"positivas":0,"total":0,"turnos_considerados":0,"turnos_realizados":0},
        "apresentacao":null,"onde_trabalhei":null,"experiencia_faixa":null,"cursos":[],"idiomas":[],"atende_todo_df":false,"regioes":[]}"""

    private val catalogoGuardado = """[{"id":1,"numero":"I","nome":"Plano Piloto"},{"id":3,"numero":"III","nome":"Taguatinga"}]"""

    private val semPerfil = Resposta(HttpStatusCode.NotFound, """{"code":"nao_encontrado","message":"x"}""")
    private val falhaDoServidor = Resposta(HttpStatusCode.InternalServerError, """{"code":"erro","message":"x"}""")
    private val paginaDoRoteador = Resposta(HttpStatusCode.OK, "<html><body>Entre na rede</body></html>", "text/html")

    private var perfil = json(perfilGuardado)
    private var catalogo = json(catalogoGuardado)
    private var seguraOPerfil: CompletableDeferred<Unit>? = null
    private var respostaDasRegioes: Resposta? = null
    private val gravacoes: MutableList<Pair<String, String>> = Collections.synchronizedList(mutableListOf())

    private val rede = MonitorDeConectividadeFalso()
    private val cliente = ClienteSupabase(
        baseUrl = "https://frila.supabase.co",
        apiKey = "chave-teste",
        monitorDeConectividade = rede,
        engine = MockEngine { pedido ->
            val caminho = pedido.url.encodedPath
            val resposta = when {
                caminho.endsWith("meu_perfil_detalhado") -> {
                    seguraOPerfil?.await()
                    perfil
                }
                caminho.endsWith("regiao_administrativa") -> catalogo
                caminho.endsWith("atualizar_apresentacao_profissional") || caminho.endsWith("definir_regioes_atendidas") -> {
                    gravacoes += caminho.substringAfterLast('/') to (pedido.body as TextContent).text
                    respostaDasRegioes?.takeIf { caminho.endsWith("definir_regioes_atendidas") } ?: json(perfilGuardado)
                }
                else -> error("pedido não esperado: $caminho")
            }
            respond(resposta.corpo, resposta.status, headersOf(HttpHeaders.ContentType, resposta.tipo))
        },
    )
    private val servicoPerfil = ServicoPerfil { cliente }
    private val chamadas = ServicoChamadaDireta { cliente }
    private val viewModel = ApresentacaoERegioesViewModel(
        carregarPerfil = chamadas::meuPerfilDetalhado,
        carregarRegioes = servicoPerfil::regioesAdministrativas,
        salvarApresentacao = servicoPerfil::atualizarApresentacaoProfissional,
        salvarRegioes = servicoPerfil::definirRegioesAtendidas,
        escopo = CoroutineScope(Dispatchers.Default),
    )

    private val tentarDeNovo = "Tentar de novo"

    private fun abrir() {
        rule.setContent { FrilaTheme { TelaApresentacaoERegioes(viewModel = viewModel, aoVoltar = {}) } }
        rule.waitForIdle()
    }

    private fun contar(texto: String) = rule.onAllNodesWithText(texto).fetchSemanticsNodes().size

    private fun esperar(condicao: () -> Boolean) = rule.waitUntil(5_000) { condicao() }

    private fun semComoSalvar() {
        // A rede pode ter voltado entre a leitura que falhou e o toque em salvar: é aí que o formulário vazio apagaria.
        rede.definirStatus(StatusConectividade.CONECTADO)
        assertEquals(0, contar(TextosApresentacaoERegioes.SALVAR))
        assertEquals(0, rule.onAllNodesWithTag("campo-sobre-mim").fetchSemanticsNodes().size)
        // Mesmo um toque que chegasse ao ViewModel não pode gravar nada.
        runBlocking { viewModel.salvar().join() }
        assertEquals(emptyList<Pair<String, String>>(), gravacoes.toList())
    }

    private fun falhou(aviso: String) {
        esperar { contar(aviso) > 0 }
        rule.onNodeWithText(aviso, substring = true).assertIsDisplayed()
        rule.onNodeWithText(tentarDeNovo).assertIsDisplayed()
        semComoSalvar()
    }

    // ---- A leitura falha ----

    @Test
    fun `sem rede - nao ha Salvar nem formulario, e nenhum pedido de gravacao sai`() {
        rede.definirStatus(StatusConectividade.SEM_CONEXAO)
        abrir()

        falhou("Sem conexão. Verifique sua internet e tente novamente.")
    }

    @Test
    fun `resposta que nao e a do servidor - nao ha como salvar`() {
        perfil = paginaDoRoteador
        abrir()

        falhou(TextosApresentacaoERegioes.ERRO_CARREGAR)
    }

    @Test
    fun `resposta sem os campos do perfil nao vira perfil vazio`() {
        perfil = json("{}")
        abrir()

        falhou(TextosApresentacaoERegioes.ERRO_CARREGAR)
    }

    @Test
    fun `resposta parcial - o perfil veio e o catalogo nao`() {
        catalogo = falhaDoServidor
        abrir()

        falhou(TextosApresentacaoERegioes.ERRO_CARREGAR)
    }

    @Test
    fun `resposta parcial - o catalogo veio e o perfil nao`() {
        perfil = falhaDoServidor
        abrir()

        falhou(TextosApresentacaoERegioes.ERRO_CARREGAR)
    }

    @Test
    fun `sem perfil e sem catalogo nao ha como salvar`() {
        perfil = semPerfil
        catalogo = falhaDoServidor
        abrir()

        falhou(TextosApresentacaoERegioes.ERRO_CARREGAR)
    }

    @Test
    fun `enquanto le nao ha Salvar, e nenhum pedido de gravacao sai`() {
        val liberar = CompletableDeferred<Unit>()
        seguraOPerfil = liberar
        abrir()

        rule.onNodeWithText(TextosApresentacaoERegioes.CARREGANDO).assertIsDisplayed()
        assertEquals(0, contar(tentarDeNovo))
        semComoSalvar()

        liberar.complete(Unit)
        esperar { contar(TextosApresentacaoERegioes.SALVAR) > 0 }
    }

    @Test
    fun `tentar de novo le o perfil e salvar manda o que estava guardado`() {
        perfil = falhaDoServidor
        abrir()
        esperar { contar(tentarDeNovo) > 0 }

        perfil = json(perfilGuardado)
        rule.onNodeWithText(tentarDeNovo).performClick()

        esperar { contar(TextosApresentacaoERegioes.SALVAR) > 0 }
        rule.onNodeWithText("Garçom há 8 anos").performScrollTo().assertIsDisplayed()
        assertEquals(0, contar(tentarDeNovo))
        assertEquals(0, contar(TextosApresentacaoERegioes.ERRO_CARREGAR))
        // Só há pedido da apresentação quando ela mudou: o pedido leva junto o que estava guardado.
        rule.runOnIdle { viewModel.alternarIdioma("ingles") }
        rule.onNodeWithText(TextosApresentacaoERegioes.SALVAR).assertIsEnabled().performClick()
        esperar { gravacoes.size == 2 }
        val (apresentacao, regioes) = gravacoes.map { it.second }
        assertTrue(apresentacao, apresentacao.contains("Garçom há 8 anos") && apresentacao.contains("Coquetelaria"))
        assertTrue(regioes, regioes.contains("[3]"))
    }

    // ---- Quem pode salvar com o formulário em branco ----

    private fun salvarEmBranco() {
        abrir()
        esperar { contar(TextosApresentacaoERegioes.SALVAR) > 0 }
        assertEquals(0, contar(tentarDeNovo))

        rule.onNodeWithText(TextosApresentacaoERegioes.SALVAR).assertIsEnabled().performClick()

        // Em branco não há o que mudar na apresentação: só as regiões vão.
        esperar { gravacoes.size == 1 && !viewModel.estado.value.salvando }
        assertEquals(listOf("definir_regioes_atendidas"), gravacoes.map { it.first })

        rule.runOnIdle { viewModel.alterarSobreMim("Primeiro texto") }
        rule.onNodeWithText(TextosApresentacaoERegioes.SALVAR).assertIsEnabled().performClick()
        esperar { gravacoes.size == 3 }
        assertEquals(
            listOf("definir_regioes_atendidas", "atualizar_apresentacao_profissional", "definir_regioes_atendidas"),
            gravacoes.map { it.first },
        )
    }

    @Test
    fun `perfil que existe e esta vazio continua podendo salvar`() {
        perfil = json(perfilVazio)
        salvarEmBranco()
    }

    @Test
    fun `quem ainda esta criando o perfil continua podendo salvar`() {
        // O servidor de mentira responde 404 só à leitura; o que o de verdade diz à gravação não é assunto deste teste.
        perfil = semPerfil
        salvarEmBranco()
    }

    // ---- Depois de uma leitura que deu certo ----

    @Test
    fun `releitura que falha depois de a pessoa digitar nao perde o que ela digitou`() {
        abrir()
        esperar { contar(TextosApresentacaoERegioes.SALVAR) > 0 }
        rule.runOnIdle { viewModel.alterarSobreMim("Texto novo que digitei") }

        perfil = falhaDoServidor
        runBlocking { viewModel.carregar().join() }

        esperar { contar(TextosApresentacaoERegioes.ERRO_CARREGAR) > 0 }
        rule.onNodeWithText("Texto novo que digitei").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Buffet de casamento").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(TextosApresentacaoERegioes.SALVAR).assertIsEnabled().performClick()
        esperar { gravacoes.size == 2 }
        val (apresentacao, regioes) = gravacoes.map { it.second }
        assertTrue(apresentacao, apresentacao.contains("Texto novo que digitei") && apresentacao.contains("Buffet de casamento"))
        assertTrue(regioes, regioes.contains("[3]"))
        // O servidor deste perfil não tem o campo de versão: o pedido sai como antes.
        assertTrue(regioes, !regioes.contains("versao_vista"))
    }

    // ---- Versão das regiões ----

    private fun comVersao(versao: String) = perfilGuardado.trimEnd().dropLast(1) + ",\"versao_das_regioes\":\"" + versao + "\"}"

    @Test
    fun `regioes mudadas em outro aparelho - a tela avisa, a pessoa escolhe e so o salvar grava`() {
        perfil = json(comVersao("v1"))
        abrir()
        esperar { contar(TextosApresentacaoERegioes.SALVAR) > 0 }
        // Só há o que escolher para quem mexeu nas regiões.
        rule.runOnIdle { viewModel.alternarRegiao(1) }
        perfil = json(comVersao("v2"))
        respostaDasRegioes = Resposta(HttpStatusCode.Conflict, """{"code":"perfil_mudou","message":"x","details":"regioes"}""")

        rule.onNodeWithText(TextosApresentacaoERegioes.SALVAR).performClick()
        esperar { contar(TextosApresentacaoERegioes.MANTER_O_DA_TELA) > 0 }

        rule.onNodeWithText(TextosApresentacaoERegioes.REGIOES_MUDARAM_NADA_SALVO).assertIsDisplayed()
        rule.onNodeWithText(TextosApresentacaoERegioes.USAR_O_SALVO).assertIsDisplayed()
        rule.onNodeWithText(TextosApresentacaoERegioes.SALVAR).assertIsNotEnabled()

        respostaDasRegioes = null
        rule.onNodeWithText(TextosApresentacaoERegioes.MANTER_O_DA_TELA).performClick()
        esperar { contar(TextosApresentacaoERegioes.MANTER_O_DA_TELA) == 0 }
        assertEquals(1, gravacoes.size)

        rule.onNodeWithText(TextosApresentacaoERegioes.SALVAR).assertIsEnabled().performClick()
        esperar { gravacoes.size == 2 }

        val enviadas = gravacoes.filter { it.first == "definir_regioes_atendidas" }.map { it.second }
        assertTrue(enviadas[0], enviadas[0].contains("\"versao_vista\":\"v1\""))
        assertTrue(enviadas[1], enviadas[1].contains("\"versao_vista\":\"v2\""))
        // A pessoa não mexeu na apresentação: ela nunca é enviada.
        assertEquals(0, gravacoes.count { it.first == "atualizar_apresentacao_profissional" })
    }

    @Test
    fun `quem nao mexeu nas regioes ve o aviso sem botoes e pode salvar`() {
        perfil = json(comVersao("v1"))
        abrir()
        esperar { contar(TextosApresentacaoERegioes.SALVAR) > 0 }
        perfil = json(comVersao("v2").replace("\"id\":3,\"numero\":\"III\",\"nome\":\"Taguatinga\"", "\"id\":1,\"numero\":\"I\",\"nome\":\"Plano Piloto\""))
        respostaDasRegioes = Resposta(HttpStatusCode.Conflict, """{"code":"perfil_mudou","message":"x","details":"regioes"}""")

        rule.onNodeWithText(TextosApresentacaoERegioes.SALVAR).performClick()
        esperar { contar(TextosApresentacaoERegioes.REGIOES_MUDARAM_NADA_SALVO) > 0 && !viewModel.estado.value.salvando }

        rule.onNodeWithText(TextosApresentacaoERegioes.salvoAgora("Plano Piloto")).assertIsDisplayed()
        assertEquals(0, contar(TextosApresentacaoERegioes.USAR_O_SALVO))
        assertEquals(0, contar(TextosApresentacaoERegioes.MANTER_O_DA_TELA))

        respostaDasRegioes = null
        rule.onNodeWithText(TextosApresentacaoERegioes.SALVAR).assertIsEnabled().performClick()
        esperar { gravacoes.size == 2 }

        val segunda = gravacoes.last().second
        assertTrue(segunda, segunda.contains("\"versao_vista\":\"v2\"") && segunda.contains("[1]"))
    }
}
