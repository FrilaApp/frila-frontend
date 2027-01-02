package br.com.frila.feature.vagas

import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.NovaVagaDto
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.SessaoMudou
import br.com.frila.feature.vagas.painel.CancelarVagaViewModel
import br.com.frila.feature.vagas.painel.MotivoDeCancelamentoDaVaga
import br.com.frila.feature.vagas.painel.RepublicarVagaViewModel
import br.com.frila.feature.vagas.publicacao.ErroGlobalPublicacao
import br.com.frila.feature.vagas.publicacao.EstabelecimentoDaVaga
import br.com.frila.feature.vagas.publicacao.PublicarVagaViewModel
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** O envio das telas de vaga confere a sessão; quando não confere, a tela diz e aceita novo toque. */
class SessaoDaAcaoNasVagasTest {

    private val agora: Instant = Instant.parse("2026-11-10T15:00:00Z")
    private val doToque = SessaoDaAcao("conta-a", "s1")
    private val escopo = CoroutineScope(Dispatchers.Unconfined)

    /** O que cada envio devolve, na ordem; os testes usam só falhas. */
    private val falhas = ArrayDeque<Exception>()
    private val chaves = mutableListOf<String>()
    private var geradas = 0

    @Test
    fun `o cancelamento da vaga confere a sessao e aceita novo toque`() = runBlocking<Unit> {
        var chamadas = 0
        val tela = CancelarVagaViewModel(
            vagaId = "v1", inicioDaVaga = agora.plusSeconds(5 * 3600), cancelar = { _, _ -> chamadas++; throw SessaoMudou() },
            relogio = { agora }, escopo = escopo, sessaoDaAcao = { doToque },
        )
        tela.escolherMotivo(MotivoDeCancelamentoDaVaga.PREENCHIDA_FORA)

        repeat(2) {
            tela.confirmar()!!.join()
            assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erro)
            assertEquals(false, tela.estado.value.enviando)
        }

        assertEquals(2, chamadas)
    }

    private fun republicacao() = RepublicarVagaViewModel(
        vagaId = "v1", selecao = false, duracaoOriginal = Duration.ofHours(6),
        republicar = { _, _, _, chave -> chaves += chave; throw falhas.removeFirst() },
        relogio = { agora }, novaChave = { "chave-${++geradas}" }, escopo = escopo, sessaoDaAcao = { doToque },
    )

    @Test
    fun `republicar sem o pedido sair mantem o horario livre e o proximo toque e outra tentativa`() = runBlocking<Unit> {
        falhas += listOf(SessaoMudou(), SessaoMudou())
        val tela = republicacao()

        tela.republicar()!!.join()

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.mensagemErro)
        assertEquals(true, tela.estado.value.podeMudarHorario)
        tela.republicar()!!.join()
        assertEquals(listOf("chave-1", "chave-2"), chaves)
    }

    @Test
    fun `republicar depois de um envio sem resposta guarda a chave e o horario`() = runBlocking<Unit> {
        falhas += listOf(IllegalStateException("sem resposta"), SessaoMudou())
        val tela = republicacao()

        tela.republicar()!!.join()
        tela.republicar()!!.join()

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.mensagemErro)
        assertEquals(false, tela.estado.value.podeMudarHorario)
        assertEquals(listOf("chave-1", "chave-1"), chaves)
    }

    private val corpos = mutableListOf<NovaVagaDto>()

    private suspend fun publicacao(): PublicarVagaViewModel {
        val tela = PublicarVagaViewModel(
            estabelecimento = EstabelecimentoDaVaga("casa", "Endereço sintético", "Plano Piloto", CoordenadaDto(-15.79, -47.88)),
            buscarFuncoes = { listOf(FuncaoDto("f1", "Garçom", "Salão")) },
            enviarVaga = { corpo -> corpos += corpo; throw falhas.removeFirst() },
            relogio = { agora }, novaChave = { "chave-${++geradas}" }, escopo = escopo, sessaoDaAcao = { doToque },
        )
        tela.carregarFuncoes().join()
        tela.escolherFuncao("f1")
        tela.editarValor("140")
        tela.editarPosicoes("2")
        tela.editarResponsavel("Lia")
        return tela
    }

    @Test
    fun `publicar sem o pedido sair nao deixa pendencia e o proximo toque leva o que esta escrito`() = runBlocking<Unit> {
        falhas += listOf(SessaoMudou(), SessaoMudou())
        val tela = publicacao()

        tela.publicar().join()

        assertEquals(ErroGlobalPublicacao.SEM_SESSAO, tela.estado.value.erro)
        assertNull(tela.estado.value.pendente)
        tela.editarValor("150")
        tela.publicar().join()
        assertEquals(listOf(14_000L, 15_000L), corpos.map { it.valorCentavos })
        assertNotEquals(corpos[0].chave, corpos[1].chave)
    }

    @Test
    fun `publicar depois de um envio sem resposta guarda a pendencia`() = runBlocking<Unit> {
        falhas += listOf(IllegalStateException("sem resposta"), SessaoMudou())
        val tela = publicacao()

        tela.publicar().join()
        tela.publicar().join()

        assertEquals(ErroGlobalPublicacao.SEM_SESSAO, tela.estado.value.erro)
        assertNotNull(tela.estado.value.pendente)
        assertEquals(corpos[0], corpos[1])
    }
}
