package br.com.frila.feature.vagas.publicacao

import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.NovaVagaDto
import br.com.frila.core.rede.VagaPublicadaDto
import br.com.frila.feature.vagas.painel.RepublicarVagaViewModel
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Sair da tela com o resultado incerto não perde a `chave`: publicar de novo manda o mesmo pedido, nunca uma segunda vaga. */
class PublicacaoForaDaTelaTest {

    private val agora: Instant = Instant.parse("2026-11-10T15:00:00Z")
    private val guarda = GuardaDaPublicacao()
    private val daRepublicacao = GuardaDaRepublicacao()
    private var chaves = 0
    private var resposta = CompletableDeferred<VagaPublicadaDto>()
    private val publicadas = CopyOnWriteArrayList<NovaVagaDto>()
    private val republicadas = CopyOnWriteArrayList<Triple<Instant, Instant, String>>()

    private fun publicacao(escopo: CoroutineScope = CoroutineScope(Dispatchers.Unconfined)) = PublicarVagaViewModel(
        estabelecimento = EstabelecimentoDaVaga("e1", "Endereço sintético", "Região sintética", CoordenadaDto(-15.79, -47.88)),
        buscarFuncoes = { listOf(FuncaoDto("f1", "Garçom", "Salão")) },
        enviarVaga = { publicadas += it; resposta.await() },
        relogio = { agora },
        novaChave = { "chave-${++chaves}" },
        escopo = escopo,
        guarda = guarda,
    )

    private fun republicacao(escopo: CoroutineScope = CoroutineScope(Dispatchers.Unconfined)) = RepublicarVagaViewModel(
        vagaId = "v1",
        selecao = false,
        duracaoOriginal = Duration.ofHours(6),
        republicar = { _, inicio, fim, chave -> republicadas += Triple(inicio, fim, chave); resposta.await() },
        relogio = { agora },
        novaChave = { "chave-${++chaves}" },
        escopo = escopo,
        guarda = daRepublicacao,
    )

    private suspend fun publicarESair() {
        val escopoDaTela = CoroutineScope(Job() + Dispatchers.Unconfined)
        val tela = publicacao(escopoDaTela)
        withTimeout(5_000) { tela.carregarFuncoes().join() }
        tela.escolherFuncao("f1")
        tela.editarValor("140")
        tela.editarResponsavel("Lia")
        tela.publicar()
        escopoDaTela.cancel()
    }

    @Test
    fun `sair com a publicacao no ar guarda o pedido, e voltar reenvia com a mesma chave`() = runBlocking<Unit> {
        publicarESair()

        val volta = publicacao()

        assertEquals("chave-1", volta.estado.value.pendente?.chave)
        assertFalse(volta.estado.value.enviando)
        resposta = CompletableDeferred(VagaPublicadaDto("v1", listOf("p1")))
        withTimeout(5_000) { volta.publicar().join() }
        assertEquals(listOf("chave-1", "chave-1"), publicadas.map { it.chave })
        assertNotNull(volta.estado.value.publicada)
        assertNull(publicacao().estado.value.pendente, "publicada, a casa sai da guarda")
    }

    @Test
    fun `sair da conta esvazia a publicacao guardada`() = runBlocking<Unit> {
        publicarESair()

        guarda.limpar()

        assertNull(publicacao().estado.value.pendente)
    }

    @Test
    fun `sair com a republicacao no ar guarda a chave e o horario`() = runBlocking<Unit> {
        val escopoDaTela = CoroutineScope(Job() + Dispatchers.Unconfined)
        val tela = republicacao(escopoDaTela)
        tela.mudarInicio(agora.plus(Duration.ofHours(30)))
        tela.republicar()
        escopoDaTela.cancel()

        val volta = republicacao()

        assertTrue(volta.estado.value.camposBloqueados)
        assertFalse(volta.estado.value.enviando)
        resposta = CompletableDeferred(VagaPublicadaDto("nova", emptyList()))
        withTimeout(5_000) { volta.republicar()?.join() }
        assertEquals(2, republicadas.size)
        assertEquals(republicadas[0], republicadas[1])
        assertFalse(republicacao().estado.value.camposBloqueados, "republicada, a vaga sai da guarda")
    }

    @Test
    fun `outra tela de publicar sem pedido nao apaga a chave guardada`() = runBlocking<Unit> {
        val outra = publicacao()
        publicarESair()

        outra.editarValor("150")

        assertEquals("chave-1", publicacao().estado.value.pendente?.chave)
    }

    @Test
    fun `outra tela de republicar sem pedido nao apaga a chave guardada`() = runBlocking<Unit> {
        val outra = republicacao()
        val escopoDaTela = CoroutineScope(Job() + Dispatchers.Unconfined)
        republicacao(escopoDaTela).republicar()
        escopoDaTela.cancel()

        outra.mudarInicio(agora.plus(Duration.ofHours(30)))

        assertTrue(republicacao().estado.value.camposBloqueados)
    }
}
