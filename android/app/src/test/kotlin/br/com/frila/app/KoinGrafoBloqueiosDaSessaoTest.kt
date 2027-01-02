package br.com.frila.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.dominio.modelo.BloqueiosDaSessao
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ServicoConfianca
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.suporte.BloqueioDeAlvoViewModel
import br.com.frila.feature.suporte.BloqueiosViewModel
import br.com.frila.feature.suporte.DenunciaViewModel
import br.com.frila.feature.suporte.EstadoBloqueios
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.mockk
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.parameter.parametersOf
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.get

private val moduloLocalizacaoDoGrafoDosBloqueios = module {
    single<ProvedorDeLocalizacao> { mockk(relaxed = true) }
}

/**
 * I1PonzKJ, fatia 1: o grafo real liga os três escritores do bloqueio (denúncia, bloqueio avulso, desbloqueio) ao conjunto da
 * sessão, só depois de o servidor confirmar, e o ponto único de limpeza o esvazia no logout, na troca de conta e na expiração.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KoinGrafoBloqueiosDaSessaoTest : KoinTest {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val caminhos = CopyOnWriteArrayList<String>()
    private val viewModels = mutableListOf<ViewModel>()
    private var servidorRecusa = false
    private var listaNoServidor = true

    private val casa = "casa-1"
    private val vagaDaCasa = """[{"id":"v-1","funcao":{"id":"f-1","nome":"garçom","categoria":"Salão"},
        "estabelecimento":{"id":"casa-1","tipo":"estabelecimento","nome":"Bar do Zé","reputacao":{"positivas":1,"total":1,"turnos_considerados":1,"turnos_realizados":1}},
        "inicio_em":"2099-11-01T21:00:00Z","fim_em":"2099-11-02T03:00:00Z","local":"SQN 108","regiao_administrativa":"Asa Norte",
        "distancia_km":4.2,"valor_centavos":16000,"posicoes_abertas":2,
        "inclusos":{"inclui_refeicao":true,"inclui_transporte":false,"exige_material_proprio":false},"modo":"selecao"}]"""

    @BeforeEach
    fun antes() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val cliente = clienteSupabaseDeTeste(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            engine = MockEngine { request ->
                val caminho = request.url.encodedPath
                caminhos += caminho
                when {
                    servidorRecusa && (caminho.endsWith("rpc/bloquear") || caminho.endsWith("rpc/desbloquear")) ->
                        respond("""{"code":"erro","message":"x"}""", HttpStatusCode.InternalServerError, json)
                    caminho.endsWith("rpc/bloquear") -> {
                        listaNoServidor = true
                        respond("""{"alvo_tipo":"estabelecimento","alvo_id":"$casa","criado_em":"2026-11-10T12:00:00Z"}""", HttpStatusCode.OK, json)
                    }
                    caminho.endsWith("rpc/desbloquear") -> {
                        listaNoServidor = false
                        respond("""{"alvo_tipo":"estabelecimento","alvo_id":"$casa","criado_em":"2026-11-10T12:00:00Z"}""", HttpStatusCode.OK, json)
                    }
                    caminho.endsWith("rpc/vagas_abertas") -> respond(vagaDaCasa, HttpStatusCode.OK, json)
                    caminho.endsWith("rpc/listar_bloqueios") ->
                        respond(
                            if (listaNoServidor) {
                                """[{"alvo_tipo":"estabelecimento","alvo_id":"$casa","nome":"Bar do Zé","criado_em":"2026-11-10T12:00:00Z"}]"""
                            } else {
                                "[]"
                            },
                            HttpStatusCode.OK,
                            json,
                        )
                    else -> respond("{}", HttpStatusCode.OK, json)
                }
            },
        )
        startKoin {
            modules(
                listOf(moduloSeguranca, moduloRede, moduloNotificacoes, moduloLocalizacaoDoGrafoDosBloqueios, moduloFeatures) +
                    module { single { ServicoConfianca(cliente) }; single { ServicoVagas(cliente) } },
            )
        }
    }

    @AfterEach
    fun depois() {
        encerrarEscoposDoTeste()
        encerrarOsClientesDoTeste()
        stopKoin()
        Dispatchers.resetMain()
    }

    private fun <T : ViewModel> registrar(vm: T): T = vm.also { viewModels += it }

    /**
     * Cancela e aguarda todas as corrotinas dos ViewModels e do escopo da sessão antes de `Dispatchers.resetMain()`,
     * evitando que um retorno tardio do Ktor acesse `Dispatchers.Main` sem dispatcher e contamine o próximo `runTest`.
     */
    private fun encerrarEscoposDoTeste() = runBlocking {
        viewModels.forEach { vm -> vm.viewModelScope.coroutineContext[Job]?.cancelAndJoin() }
        viewModels.clear()
        getKoin().getOrNull<CoroutineScope>(named(ESCOPO_DA_SESSAO))
            ?.coroutineContext?.get(Job)?.cancelAndJoin()
    }

    private fun avulso() = registrar(get<BloqueioDeAlvoViewModel> { parametersOf(TipoDeAlvo.ESTABELECIMENTO, casa) })

    private fun sessaoDe(pessoa: String): Sessao {
        val corpo = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"$pessoa\",\"session_id\":\"sessao-$pessoa\"}".toByteArray())
        return Sessao("cabecalho.$corpo.assinatura-sintetica", "renovacao-teste", "bearer", 60, null)
    }

    private fun entrar() = get<ArmazenamentoDeSessao>().salvarSessao(sessaoDe("pessoa-a"))

    private fun bloquearPeloAvulso() = runBlocking {
        val vm = avulso()
        vm.abrirDialogo()
        vm.confirmar().join()
    }

    @Test
    fun `bloquear pelo bloqueio avulso registra o alvo na sessao, e a tela nova do mesmo alvo ja nasce bloqueada`() {
        entrar()
        val sessao = get<BloqueiosDaSessao>()

        bloquearPeloAvulso()

        assertTrue(sessao.contem(TipoDeAlvo.ESTABELECIMENTO, casa))
        assertTrue(avulso().estado.value.bloqueado, "ao sair e voltar, o bloqueado nao pode reaparecer")
    }

    @Test
    fun `o feed do grafo esconde a vaga da casa bloqueada pelo bloqueio avulso, sem recarregar`() = runBlocking {
        entrar()
        val feed = registrar(get<FeedVagasViewModel>())
        feed.carregar().join()
        assertEquals(listOf("v-1"), feed.estado.value.vagas.map { it.id })

        bloquearPeloAvulso()

        withTimeout(5_000) { feed.estado.first { it.vagas.isEmpty() } }
        assertTrue(feed.estado.value.vagas.isEmpty(), "a vaga da casa bloqueada nao pode seguir no feed")
    }

    @Test
    fun `se o servidor recusa o bloqueio, nada e registrado e a tela nova nao nasce bloqueada`() = runBlocking {
        entrar()
        servidorRecusa = true
        val sessao = get<BloqueiosDaSessao>()
        val vm = avulso()

        vm.abrirDialogo()
        vm.confirmar().join()

        assertTrue(vm.estado.value.erro != null, "esperava o erro do bloqueio")
        assertFalse(vm.estado.value.bloqueado)
        assertTrue(sessao.alvos.value.isEmpty())
        assertFalse(avulso().estado.value.bloqueado)
    }

    @Test
    fun `bloquear pela denuncia tambem registra o alvo na sessao`() = runBlocking {
        entrar()
        val sessao = get<BloqueiosDaSessao>()
        val vm = registrar(get<DenunciaViewModel> { parametersOf(TipoDeAlvo.ESTABELECIMENTO, casa, null, null, null) })

        vm.abrirDialogoBloqueio()
        vm.confirmarBloqueio().join()

        assertTrue(sessao.contem(TipoDeAlvo.ESTABELECIMENTO, casa))
        assertTrue(registrar(get<DenunciaViewModel> { parametersOf(TipoDeAlvo.ESTABELECIMENTO, casa, null, null, null) }).estado.value.bloqueado)
    }

    @Test
    fun `desbloquear pela lista remove o alvo da sessao, e se o servidor recusa ele continua bloqueado`() = runBlocking {
        entrar()
        val sessao = get<BloqueiosDaSessao>()
        bloquearPeloAvulso()
        val lista = registrar(get<BloqueiosViewModel>())
        lista.carregar().join()
        val item = (lista.estado.value.estado as EstadoBloqueios.Conteudo).itens.single()

        servidorRecusa = true
        lista.desbloquear(item).join()
        assertTrue(lista.estado.value.mensagemErro != null)
        assertTrue(sessao.contem(TipoDeAlvo.ESTABELECIMENTO, casa), "a falha do desbloqueio nao pode soltar o bloqueado")

        servidorRecusa = false
        lista.desbloquear(item).join()
        assertFalse(sessao.contem(TipoDeAlvo.ESTABELECIMENTO, casa))
        assertTrue(lista.estado.value.desbloqueadoRecente != null)

        lista.bloquearDeNovo().join()
        assertTrue(sessao.contem(TipoDeAlvo.ESTABELECIMENTO, casa))
    }

    @Test
    fun `teardown encerra corrotinas dos ViewModels antes de resetMain sem vazar excecao para runTest seguinte`() {
        entrar()
        val sessao = get<BloqueiosDaSessao>()
        val feed = registrar(get<FeedVagasViewModel>())
        runBlocking { feed.carregar().join() }
        bloquearPeloAvulso()
        val lista = registrar(get<BloqueiosViewModel>())
        runBlocking {
            lista.carregar().join()
            val item = (lista.estado.value.estado as EstadoBloqueios.Conteudo).itens.single()
            lista.desbloquear(item).join()
            lista.bloquearDeNovo().join()
        }
        assertTrue(sessao.contem(TipoDeAlvo.ESTABELECIMENTO, casa))

        encerrarEscoposDoTeste()
        assertFalse(feed.viewModelScope.coroutineContext[Job]!!.isActive)
        assertFalse(lista.viewModelScope.coroutineContext[Job]!!.isActive)
        Dispatchers.resetMain()

        // Deve entrar em runTest sem UncaughtExceptionsBeforeTest (nenhuma corrotina acessa Main após resetMain).
        runTest { assertTrue(true) }
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @Test
    fun `o logout esvazia os bloqueados da sessao pelo ponto unico de limpeza`() {
        entrar()
        val sessao = get<BloqueiosDaSessao>()
        bloquearPeloAvulso()
        assertEquals(1, sessao.alvos.value.size)

        get<ArmazenamentoDeSessao>().limparSessao()

        assertTrue(sessao.alvos.value.isEmpty())
    }

    @Test
    fun `a troca de conta esvazia os bloqueados, e o refresh da mesma conta nao`() {
        val armazenamento = get<ArmazenamentoDeSessao>()
        val sessao = get<BloqueiosDaSessao>()
        armazenamento.salvarSessao(sessaoDe("pessoa-a"))
        bloquearPeloAvulso()

        armazenamento.salvarSessao(sessaoDe("pessoa-a"))
        assertEquals(1, sessao.alvos.value.size, "o refresh da mesma conta preserva")

        armazenamento.salvarSessao(sessaoDe("pessoa-b"))
        assertTrue(sessao.alvos.value.isEmpty(), "outra conta nao herda os bloqueios da anterior")
    }

    @Test
    fun `a expiracao da sessao esvazia os bloqueados`() {
        entrar()
        val sessao = get<BloqueiosDaSessao>()
        bloquearPeloAvulso()

        get<CacheVagasDaSessao>().limpar()

        assertTrue(sessao.alvos.value.isEmpty())
    }
}
