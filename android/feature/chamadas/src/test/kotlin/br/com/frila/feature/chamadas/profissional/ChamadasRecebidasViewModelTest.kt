package br.com.frila.feature.chamadas.profissional

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ChamadaResumoDto
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PaginaDeChamadasDto
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Um resumo de chamada sintético; [horas] é há quantas horas ela foi criada. */
internal fun chamadaResumo(id: String, estado: String, horas: Long, expiraEm: String = "2026-11-17T12:00:00Z"): ChamadaResumoDto {
    val criada = AGORA.minusSeconds(horas * 3600)
    return ClienteSupabase.jsonFrila.decodeFromString(
        """{"id":"$id","vaga_id":"${Fixtures.VAGA}","profissional_id":"${Fixtures.PROFISSIONAL}","estabelecimento_id":"${Fixtures.CASA}","estado":"$estado","expira_em":"$expiraEm","criada_em":"$criada","funcao":${Fixtures.funcaoJson},"inicio_em":"2026-11-20T22:00:00Z","fim_em":"2026-11-21T02:00:00Z","valor_centavos":18000,"outra_parte":{"id":"${Fixtures.CASA}","tipo":"estabelecimento","nome":"Bistrô Aurora","reputacao":${Fixtures.reputacaoJson}}}""",
    )
}

internal val AGORA: Instant = Instant.parse("2026-11-16T21:00:00Z")

@OptIn(ExperimentalCoroutinesApi::class)
class ChamadasRecebidasViewModelTest {

    /** `minhas_chamadas`: da mais nova para a mais antiga, paginada, com o filtro do estado. */
    private class Servidor(var chamadas: List<ChamadaResumoDto>, private val porPagina: Int = 2) {
        val pedidos = mutableListOf<Pair<String?, String?>>()
        var falha: ((estado: String?, cursor: String?) -> Exception?) = { _, _ -> null }
        var antes: suspend (estado: String?, cursor: String?) -> Unit = { _, _ -> }
        var cursorPreso = false

        suspend fun listar(estado: String?, cursor: String?, limite: Int?): PaginaDeChamadasDto {
            assertEquals(20, limite)
            pedidos += estado to cursor
            antes(estado, cursor)
            falha(estado, cursor)?.let { throw it }
            val todas = chamadas.filter { estado == null || it.estado == estado }.sortedByDescending { it.criadaEm }
            val inicio = cursor?.toInt() ?: 0
            val fim = inicio + porPagina
            val proximo = if (cursorPreso) "0" else fim.toString().takeIf { fim < todas.size }
            return PaginaDeChamadasDto(itens = todas.drop(inicio).take(porPagina), proximoCursor = proximo)
        }
    }

    private fun TestScope.modelo(servidor: Servidor) = ChamadasRecebidasViewModel(
        listar = servidor::listar,
        agora = { AGORA },
        escopo = CoroutineScope(StandardTestDispatcher(testScheduler)),
    )

    private fun erro(codigo: CodigoErroAPI, detalhes: String? = null) = ErroDaApi(codigo, codigo.name.lowercase(), detalhes, "x")

    private val ChamadasRecebidasViewModel.tela get() = estado.value
    private val ChamadasRecebidasViewModel.ids get() = tela.chamadas.map { it.id }

    private val cinco = listOf(
        chamadaResumo("a", "recusada", 1),
        chamadaResumo("b", "aceita", 2),
        chamadaResumo("c", "cancelada", 3),
        chamadaResumo("d", "encerrada", 4),
        chamadaResumo("velha", "aberta", 5),
    )

    @Test
    fun `abertas primeiro, mesmo a que o servidor manda numa pagina seguinte, e o resto da mais nova para a mais antiga`() = runTest {
        val vm = modelo(Servidor(cinco))
        vm.carregar()
        advanceUntilIdle()

        assertEquals(StatusChamadasRecebidas.CONTEUDO, vm.tela.status)
        assertEquals(listOf("velha", "a", "b"), vm.ids)
        assertTrue(vm.tela.temMais)
        assertFalse(vm.tela.lendo)
    }

    @Test
    fun `aberta com o prazo vencido aparece expirada, na ordem das que terminaram`() = runTest {
        val vencida = chamadaResumo("vencida", "aberta", 3, expiraEm = AGORA.toString())
        val vm = modelo(Servidor(listOf(chamadaResumo("a", "recusada", 1), vencida, chamadaResumo("b", "aberta", 4))))
        vm.carregar()
        advanceUntilIdle()

        assertEquals(listOf("b" to "aberta", "a" to "recusada", "vencida" to "expirada"), vm.tela.chamadas.map { it.id to it.estado })
    }

    @Test
    fun `sem chamada nenhuma o estado e vazio`() = runTest {
        val vm = modelo(Servidor(emptyList()))
        vm.carregar()
        advanceUntilIdle()
        assertEquals(EstadoChamadasRecebidas(status = StatusChamadasRecebidas.VAZIO), vm.tela)
    }

    @Test
    fun `a primeira leitura que falha diz o que houve, e tentar de novo le`() = runTest {
        mapOf(
            erro(CodigoErroAPI.SEM_REDE) to StatusChamadasRecebidas.SEM_REDE,
            erro(CodigoErroAPI.SEM_PERMISSAO, "recurso_desligado") to StatusChamadasRecebidas.DESLIGADO,
            erro(CodigoErroAPI.CONTA_SUSPENSA) to StatusChamadasRecebidas.CONTA_SUSPENSA,
            erro(CodigoErroAPI.SEM_PERMISSAO, "conta_suspensa") to StatusChamadasRecebidas.CONTA_SUSPENSA,
            erro(CodigoErroAPI.DESCONHECIDO) to StatusChamadasRecebidas.ERRO,
            IllegalStateException("x") to StatusChamadasRecebidas.ERRO,
        ).forEach { (falha, esperado) ->
            val servidor = Servidor(cinco).apply { this.falha = { _, _ -> falha } }
            val vm = modelo(servidor)
            vm.carregar()
            advanceUntilIdle()
            assertEquals(esperado, vm.tela.status)
            assertFalse(vm.tela.lendo)

            servidor.falha = { _, _ -> null }
            vm.carregar()
            assertEquals(StatusChamadasRecebidas.CARREGANDO, vm.tela.status)
            advanceUntilIdle()
            assertEquals(StatusChamadasRecebidas.CONTEUDO, vm.tela.status)
        }
    }

    @Test
    fun `servidor que nao responde vira erro no prazo`() = runTest {
        val vm = modelo(Servidor(cinco).apply { antes = { _, _ -> awaitCancellation() } })
        vm.carregar()
        advanceUntilIdle()
        assertEquals(StatusChamadasRecebidas.ERRO, vm.tela.status)
        assertEquals(ChamadasRecebidasViewModel.PRAZO_POR_PAGINA_MS, testScheduler.currentTime)
    }

    @Test
    fun `carregar mais traz a pagina seguinte, e a releitura mantem as paginas abertas e traz o estado novo`() = runTest {
        val servidor = Servidor(cinco)
        val vm = modelo(servidor)
        vm.carregar()
        advanceUntilIdle()
        vm.carregarMais()
        assertTrue(vm.tela.lendo)
        assertNull(vm.carregarMais(), "um toque de cada vez")
        advanceUntilIdle()
        assertEquals(listOf("velha", "a", "b", "c", "d"), vm.ids)

        servidor.chamadas = cinco.map { if (it.id == "velha") it.copy(estado = "aceita") else it }
        vm.carregar()
        assertEquals(5, vm.ids.size, "relê sem apagar")
        advanceUntilIdle()
        assertEquals(listOf("a", "b", "c", "d"), vm.ids, "a respondida deixa o topo e fica na página dela")
        assertTrue(vm.tela.temMais)
        vm.carregarMais()
        advanceUntilIdle()
        assertEquals("velha" to "aceita", vm.tela.chamadas.last().let { it.id to it.estado })
        assertFalse(vm.tela.temMais)
    }

    @Test
    fun `releitura que falha mantem a lista e avisa, e a seguinte tira o aviso`() = runTest {
        val servidor = Servidor(cinco)
        val vm = modelo(servidor)
        vm.carregar()
        advanceUntilIdle()
        val ids = vm.ids

        servidor.falha = { _, _ -> erro(CodigoErroAPI.SEM_REDE) }
        vm.atualizar()
        assertTrue(vm.tela.atualizando)
        advanceUntilIdle()
        assertEquals(ids, vm.ids)
        assertTrue(vm.tela.desatualizada)
        assertFalse(vm.tela.atualizando)

        servidor.falha = { _, _ -> null }
        vm.carregar()
        advanceUntilIdle()
        assertFalse(vm.tela.desatualizada)
    }

    @Test
    fun `falha ao carregar mais fica na lista, e tentar de novo traz a pagina`() = runTest {
        val servidor = Servidor(cinco)
        val vm = modelo(servidor)
        vm.carregar()
        advanceUntilIdle()
        servidor.falha = { estado, cursor -> if (estado == null && cursor != null) erro(CodigoErroAPI.DESCONHECIDO) else null }
        vm.carregarMais()
        advanceUntilIdle()
        assertTrue(vm.tela.falhouAoCarregarMais)
        assertFalse(vm.tela.desatualizada)
        assertEquals(3, vm.ids.size)
        assertTrue(vm.tela.temMais)

        servidor.falha = { _, _ -> null }
        vm.carregarMais()
        advanceUntilIdle()
        assertFalse(vm.tela.falhouAoCarregarMais)
        assertEquals(5, vm.ids.size)
    }

    @Test
    fun `chave desligada ou conta suspensa com a lista na tela tira os cartoes e o botao`() = runTest {
        mapOf(
            erro(CodigoErroAPI.SEM_PERMISSAO, "recurso_desligado") to StatusChamadasRecebidas.DESLIGADO,
            erro(CodigoErroAPI.CONTA_SUSPENSA) to StatusChamadasRecebidas.CONTA_SUSPENSA,
        ).forEach { (falha, esperado) ->
            val servidor = Servidor(cinco)
            val vm = modelo(servidor)
            vm.carregar()
            advanceUntilIdle()
            servidor.falha = { _, _ -> falha }
            vm.carregarMais()
            advanceUntilIdle()
            assertEquals(EstadoChamadasRecebidas(status = esperado), vm.tela)
        }
    }

    @Test
    fun `cursor que nao avanca vira erro, sem pedir para sempre`() = runTest {
        val servidor = Servidor(cinco).apply { cursorPreso = true }
        val vm = modelo(servidor)
        vm.carregar()
        advanceUntilIdle()
        assertEquals(StatusChamadasRecebidas.ERRO, vm.tela.status)
        assertEquals(listOf<Pair<String?, String?>>("aberta" to null, "aberta" to "0"), servidor.pedidos)
    }

    @Test
    fun `vale a ultima leitura que comecou, e a ultrapassada nao pede mais nada`() = runTest {
        val servidor = Servidor(cinco)
        val solta = CompletableDeferred<Unit>()
        servidor.antes = { _, _ -> solta.await() }
        val vm = modelo(servidor)
        vm.carregar()
        runCurrent()
        assertEquals(1, servidor.pedidos.size)

        servidor.antes = { _, _ -> }
        servidor.chamadas = listOf(chamadaResumo("nova", "aberta", 0))
        vm.carregar()
        advanceUntilIdle()
        assertEquals(listOf("nova"), vm.ids)
        val depois = servidor.pedidos.size

        solta.complete(Unit)
        advanceUntilIdle()
        assertEquals(depois, servidor.pedidos.size)
        assertEquals(listOf("nova"), vm.ids)
        assertFalse(vm.tela.lendo)
    }
}
