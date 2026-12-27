package br.com.frila.app

import br.com.frila.core.rede.MarcasDaConta
import br.com.frila.feature.conta.TextosExclusaoDeConta
import androidx.lifecycle.viewModelScope
import br.com.frila.app.seguranca.CoordenadorDeLogout
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ServicoPerfil
import br.com.frila.core.seguranca.ArmazenamentoDeDispositivo
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.conta.ExclusaoDeContaViewModel
import br.com.frila.feature.conta.ExclusaoEmVoo
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.mockk
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.get
import kotlinx.coroutines.CoroutineScope

private val moduloLocalizacaoDoGrafoDaExclusao = module {
    single<ProvedorDeLocalizacao> { mockk(relaxed = true) }
}

/**
 * F4owLsLH (item 213): o grafo real roda o pedido de exclusão num escopo de aplicação próprio. Sair da tela com o pedido no ar (o
 * `viewModelScope` cancelado, como o `clear()` da pilha faz) não o cancela, e um logout no meio (que cancela os filhos do escopo
 * da sessão) também não. O fim do pedido limpa a sessão local mesmo com a tela fora da pilha.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KoinGrafoExclusaoDeContaTest : KoinTest {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val pedidoChegou = CompletableDeferred<Unit>()
    private val liberarOServidor = CompletableDeferred<Unit>()
    @Volatile private var redeCaida = false
    @Volatile private var contaJaExcluida = false
    @Volatile private var conferenciaFora = false
    private val renovacoesRecusadas = java.util.concurrent.atomic.AtomicInteger(0)
    private val pedidosDeExclusao = java.util.concurrent.atomic.AtomicInteger(0)

    @BeforeEach
    fun antes() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        // Só nasce com o grafo de pé: lê, renova e derruba a sessão do grafo, como o cliente de produção.
        val cliente by lazy { clienteSupabaseDeTeste(
            baseUrl = "https://frila.supabase.co",
            apiKey = "chave-teste",
            armazenamentoDeSessao = get(),
            aoRecusarSessao = { get<CoordenadorDeLogout>().encerrarAposRecusa() },
            engine = MockEngine { request ->
                if (request.url.encodedPath.endsWith("excluir-conta")) {
                    pedidosDeExclusao.incrementAndGet()
                    pedidoChegou.complete(Unit)
                    if (redeCaida) throw java.net.ConnectException("sem conexão")
                    if (contaJaExcluida) return@MockEngine respond("""{"code":"nao_autenticado","message":"x"}""", HttpStatusCode.Unauthorized, json)
                    liberarOServidor.await()
                    respond(
                        """{"perfil_removido_em":"2026-11-10T12:00:00Z","dados_apagados_ate":"2026-11-25","turnos_cancelados":2}""",
                        HttpStatusCode.OK,
                        json,
                    )
                } else if (contaJaExcluida && request.url.encodedPath == "/auth/v1/token") {
                    renovacoesRecusadas.incrementAndGet()
                    respond("""{"code":400,"error_code":"refresh_token_not_found","msg":"x"}""", HttpStatusCode.BadRequest, json)
                } else if (conferenciaFora && request.url.encodedPath == "/auth/v1/user") {
                    respond("<html>", HttpStatusCode.InternalServerError, json)
                } else if (contaJaExcluida && request.url.encodedPath == "/auth/v1/user") {
                    respond("""{"code":403,"error_code":"user_not_found","msg":"x"}""", HttpStatusCode.Forbidden, json)
                } else {
                    respond("{}", HttpStatusCode.OK, json)
                }
            },
        ) }
        startKoin {
            modules(
                listOf(moduloSeguranca, moduloRede, moduloNotificacoes, moduloLocalizacaoDoGrafoDaExclusao, moduloFeatures) +
                    module { single { ServicoPerfil { cliente } } },
            )
        }
    }

    @AfterEach
    fun depois() {
        liberarOServidor.complete(Unit)
        // O pedido roda em `Dispatchers.Default` e, ao terminar, solta a trava que as telas observam em `Main`. Sem fechar as telas e
        // esperar a trava, isso acontecia depois do `resetMain`, e a exceção caía no próximo `runTest` da mesma JVM.
        telas.forEach { it.viewModelScope.cancel() }
        runBlocking { esperar("o pedido soltar a trava") { !get<ExclusaoEmVoo>().ativa.value } }
        encerrarOsClientesDoTeste()
        stopKoin()
        Dispatchers.resetMain()
    }

    private fun sessaoDe(pessoa: String): Sessao {
        val corpo = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"$pessoa\",\"email\":\"$pessoa@exemplo.com\"}".toByteArray())
        return Sessao("cabecalho.$corpo.assinatura-sintetica", "renovacao-teste", "bearer", 60, null)
    }

    private suspend fun esperar(descricao: String, condicao: () -> Boolean) {
        try { withTimeout(5_000) { while (!condicao()) delay(10) } } catch (_: Exception) { throw AssertionError("não chegou a: $descricao") }
    }

    private val telas = mutableListOf<ExclusaoDeContaViewModel>()

    private fun abrirTela(): ExclusaoDeContaViewModel = get<ExclusaoDeContaViewModel>().also { telas += it }

    private fun pedirAExclusao(): ExclusaoDeContaViewModel {
        get<ArmazenamentoDeSessao>().salvarSessao(sessaoDe("conta-a"))
        val vm = abrirTela()
        vm.alterarConfirmacao(true)
        vm.confirmarExclusao()
        return vm
    }

    @Test
    fun `o logout cancela os filhos do escopo da sessao e nao os do escopo da exclusao`() = runBlocking {
        val daSessao = get<CoroutineScope>(named(ESCOPO_DA_SESSAO)).launch { delay(60_000) }
        val daExclusao = get<CoroutineScope>(named(ESCOPO_DA_EXCLUSAO)).launch { delay(60_000) }

        get<CoordenadorDeLogout>().limparSessao()

        assertTrue(daSessao.isCancelled, "o logout cancela o escopo da sessao (controle)")
        assertTrue(daExclusao.isActive, "o pedido de exclusao nao pode ser cancelado pelo logout")
        daExclusao.cancel()
    }

    @Test
    fun `sair da tela com o pedido no ar nao o cancela, e a sessao local e limpa no fim`() = runBlocking {
        val vm = pedirAExclusao()
        withTimeout(5_000) { pedidoChegou.await() }
        assertTrue(get<ArmazenamentoDeSessao>().estaAutenticado())

        vm.viewModelScope.cancel() // a rota saiu da pilha: o clear() do ViewModel
        liberarOServidor.complete(Unit)

        esperar("o fim do pedido") { vm.estado.value.resultado != null }
        assertNotNull(vm.estado.value.resultado)
        esperar("a sessao local ser limpa") { !get<ArmazenamentoDeSessao>().estaAutenticado() }
        assertFalse(get<ArmazenamentoDeSessao>().estaAutenticado())
    }

    @Test
    fun `um logout no meio do pedido nao cancela a exclusao`() = runBlocking {
        val vm = pedirAExclusao()
        withTimeout(5_000) { pedidoChegou.await() }

        get<CoordenadorDeLogout>().limparSessao() // por exemplo, o Auth recusou o token por outro caminho
        liberarOServidor.complete(Unit)

        esperar("o fim do pedido") { vm.estado.value.resultado != null }
        assertNotNull(vm.estado.value.resultado)
    }

    // Wx0DhfEh (item 222): a tela reaberta com o pedido no ar é outro ViewModel do grafo; o pedido continua um só.
    @Test
    fun `a tela reaberta com o pedido no ar nao manda um segundo pedido`() = runBlocking {
        val primeira = pedirAExclusao()
        withTimeout(5_000) { pedidoChegou.await() }
        primeira.viewModelScope.cancel() // a tela saiu da pilha e voltou: o ViewModel novo
        val segunda = abrirTela()
        esperar("a tela nova nascer excluindo") { segunda.estado.value.excluindo }

        segunda.alterarConfirmacao(true)
        segunda.confirmarExclusao()
        delay(200)

        assertEquals(1, pedidosDeExclusao.get())
        liberarOServidor.complete(Unit)
        esperar("o fim do pedido") { primeira.estado.value.resultado != null }
        assertEquals(1, pedidosDeExclusao.get())
    }

    // ───── conta trocada no meio, exclusão dupla e rede caindo ─────

    private fun lembrarOsAparelhos() = get<ArmazenamentoDeDispositivo>().apply {
        salvarToken("conta-a@exemplo.com", "aparelho-de-a")
        salvarToken("conta-b@exemplo.com", "aparelho-de-b")
    }

    @Test
    fun `a exclusao tira do aparelho o lembrar este aparelho da conta, e so o dela`() = runBlocking {
        val aparelhos = lembrarOsAparelhos()
        val vm = pedirAExclusao()
        withTimeout(5_000) { pedidoChegou.await() }
        assertEquals("aparelho-de-a", aparelhos.obterToken("conta-a@exemplo.com"), "antes da resposta nada sai")

        liberarOServidor.complete(Unit)
        esperar("a conta sair do aparelho") { vm.estado.value.concluida && get<ArmazenamentoDeSessao>().obterSessao() == null }

        assertNull(aparelhos.obterToken("conta-a@exemplo.com"))
        assertEquals("aparelho-de-b", aparelhos.obterToken("conta-b@exemplo.com"))
    }

    @Test
    fun `a exclusao que so se confirma depois de a sessao cair tambem tira o aparelho lembrado`() = runBlocking {
        val aparelhos = lembrarOsAparelhos()
        contaJaExcluida = true
        val vm = pedirAExclusao()
        esperar("a exclusão ser confirmada") { vm.estado.value.concluida }
        esperar("o aparelho lembrado sair") { aparelhos.obterToken("conta-a@exemplo.com") == null }
    }

    @Test
    fun `a saida comum e a recusa da exclusao mantem o aparelho lembrado`() = runBlocking {
        val aparelhos = lembrarOsAparelhos()
        redeCaida = true
        val vm = pedirAExclusao()
        esperar("o erro aparecer") { vm.estado.value.mensagemErro != null }
        assertEquals("aparelho-de-a", aparelhos.obterToken("conta-a@exemplo.com"))

        get<CoordenadorDeLogout>().sairDaConta()

        assertNull(get<ArmazenamentoDeSessao>().obterSessao())
        assertEquals("aparelho-de-a", aparelhos.obterToken("conta-a@exemplo.com"))
    }

    private fun contaNoAparelho() = br.com.frila.core.rede.contaDaSessaoParaTelemetria(get<ArmazenamentoDeSessao>().obterSessao())

    @Test
    fun `tela aberta em A e confirmada com B no aparelho nao exclui ninguem`() = runBlocking {
        val sessao = get<ArmazenamentoDeSessao>()
        sessao.salvarSessao(sessaoDe("conta-a"))
        val vm = abrirTela()
        vm.alterarConfirmacao(true)
        sessao.salvarSessao(sessaoDe("conta-b"))

        vm.confirmarExclusao().join()

        assertEquals(0, pedidosDeExclusao.get())
        assertEquals(TextosExclusaoDeConta.SESSAO_MUDOU, vm.estado.value.mensagemErro)
        assertEquals("conta-b", contaNoAparelho())
    }

    @Test
    fun `B que entra com o pedido de A no ar continua no aparelho depois da exclusao de A`() = runBlocking {
        val vm = pedirAExclusao()
        withTimeout(5_000) { pedidoChegou.await() }
        get<ArmazenamentoDeSessao>().salvarSessao(sessaoDe("conta-b").copy(refreshToken = "renovacao-b"))

        liberarOServidor.complete(Unit)

        esperar("o fim do pedido") { vm.estado.value.resultado != null }
        assertTrue(vm.estado.value.outraContaNoAparelho)
        assertEquals("conta-b", contaNoAparelho())
    }

    @Test
    fun `dois toques seguidos mandam um pedido so`() = runBlocking {
        val vm = pedirAExclusao()
        vm.confirmarExclusao()
        withTimeout(5_000) { pedidoChegou.await() }
        vm.confirmarExclusao()
        liberarOServidor.complete(Unit)

        esperar("o fim do pedido") { vm.estado.value.resultado != null }
        vm.confirmarExclusao().join()
        assertEquals(1, pedidosDeExclusao.get())
    }

    @Test
    fun `401 de uma conta que ja foi excluida conclui e limpa o aparelho (E5)`() = runBlocking {
        contaJaExcluida = true
        val vm = pedirAExclusao()

        esperar("a conclusão") { vm.estado.value.concluida }

        assertEquals(1, renovacoesRecusadas.get(), "o Auth recusa a renovação e derruba a sessão antes da conferência")
        assertEquals(null, vm.estado.value.mensagemErro)
        esperar("a sessao local ser limpa") { contaNoAparelho() == null }
    }

    @Test
    fun `401 derruba a sessao e a conferencia falha - o novo toque confere com o token do primeiro pedido`() = runBlocking {
        contaJaExcluida = true
        conferenciaFora = true
        val vm = pedirAExclusao()
        esperar("a sessão expirada") { vm.estado.value.mensagemErro == TextosExclusaoDeConta.ERRO_SESSAO }
        assertEquals(null, contaNoAparelho())
        esperar("poder tentar de novo") { vm.estado.value.podeExcluir }

        vm.confirmarExclusao().join()
        assertEquals(TextosExclusaoDeConta.NAO_CONFIRMADA, vm.estado.value.mensagemErro)
        esperar("poder tentar de novo") { vm.estado.value.podeExcluir }
        assertTrue(get<MarcasDaConta>().exclusaoSemConfirmacao("conta-a"))
        assertFalse(get<MarcasDaConta>().exclusaoSemConfirmacao("conta-b"), "quem entrar em seguida não herda a dúvida")

        conferenciaFora = false
        vm.confirmarExclusao().join()
        assertTrue(vm.estado.value.concluida)
        assertEquals(null, vm.estado.value.mensagemErro)
        assertEquals(1, pedidosDeExclusao.get(), "sem sessão, nenhum outro pedido de exclusão sai")
    }

    @Test
    fun `a rede que cai no pedido deixa a conta no aparelho e permite tentar de novo`() = runBlocking {
        redeCaida = true
        val vm = pedirAExclusao()

        esperar("a falha de conexão") { vm.estado.value.mensagemErro != null }

        assertEquals(TextosExclusaoDeConta.ERRO_SEM_REDE, vm.estado.value.mensagemErro)
        assertEquals("conta-a", contaNoAparelho())
        esperar("poder tentar de novo") { vm.estado.value.podeExcluir }
        redeCaida = false
        liberarOServidor.complete(Unit)
        vm.confirmarExclusao().join()
        assertNotNull(vm.estado.value.resultado)
        assertEquals(null, contaNoAparelho())
    }
}
