package br.com.frila.core.rede

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** O registro dos pedidos da sessão: um por item, o que fica e o que não fica, e a saída da conta. */
class EnviosDaSessaoTest {

    private val registro = EnviosDaSessao(CoroutineScope(Dispatchers.Unconfined))
    private val dono = Any()
    private var mandados = 0

    private fun enviar(resposta: CompletableDeferred<Envio?>) = registro.enviar("item", dono, "rascunho") { mandados++; resposta.await() }

    private fun falha() = Envio(Envio.Situacao.FALHOU, "não deu")

    @Test
    fun `com um no ar nao manda outro, e a falha fica ate ser esquecida`() = runBlocking<Unit> {
        val resposta = CompletableDeferred<Envio?>()
        assertNotNull(enviar(resposta))

        assertNull(enviar(resposta))
        registro.esquecer("item")

        assertEquals(1, mandados)
        assertEquals(Envio.Situacao.EM_ANDAMENTO, registro.de("item")?.situacao)
        assertEquals("rascunho", registro.de("item")?.dado)
        resposta.complete(falha())
        assertEquals(Envio.Situacao.FALHOU, registro.de("item")?.situacao)
        assertEquals("não deu", registro.de("item")?.dado)
        registro.esquecer("item")
        assertNull(registro.de("item"))
    }

    @Test
    fun `sem nada a guardar o item sai do registro`() = runBlocking<Unit> {
        val resposta = CompletableDeferred<Envio?>()
        assertNotNull(enviar(resposta))

        resposta.complete(null)

        assertNull(registro.de("item"))
        assertEquals(1, mandados)
    }

    @Test
    fun `a resposta que chega depois de sair da conta nao entra`() = runBlocking<Unit> {
        val resposta = CompletableDeferred<Envio?>()
        assertNotNull(enviar(resposta))

        registro.limpar()
        resposta.complete(falha())

        assertNull(registro.de("item"))
        assertEquals(1, mandados)
    }

    @Test
    fun `quem acompanha ve a saida sem desfecho, e o acompanhamento termina`() = runBlocking<Unit> {
        val resposta = CompletableDeferred<Envio?>()
        assertNotNull(enviar(resposta))
        val visto = async(Dispatchers.Unconfined) { withTimeout(5_000) { registro.acompanhar("item").toList() } }

        resposta.complete(null)

        assertEquals(listOf(Envio.Situacao.EM_ANDAMENTO, null), visto.await().map { it?.situacao })
    }
}
