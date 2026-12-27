package br.com.frila.feature.vagas.painel

import br.com.frila.core.rede.CancelamentoDaPosicaoDto
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaResumoDto
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** O cartão da casa diz quando ninguém mais consegue pegar a vaga, ou o lugar vazio dela (a mesma regra da web). */
class VagaForaDeOfertaTest {

    private val inicio = Instant.parse("2026-11-10T18:00:00Z")
    private val fim = Instant.parse("2026-11-10T23:00:00Z")

    private fun posicao(estado: String, causa: String? = null) = PosicaoNoPainelDto(
        id = "p-$estado", estado = estado, emAtraso = false,
        cancelamento = causa?.let { CancelamentoDaPosicaoDto(causa = it, falta = true, canceladaEm = "2026-11-10T18:20:00Z") },
    )

    private fun item(
        agora: Instant,
        vararg posicoes: PosicaoNoPainelDto,
        estado: String = "publicada",
        emOferta: Int? = null,
        origem: String? = null,
        alerta: Boolean = false,
        buscaEncerradaEm: String? = null,
    ): ItemMinhaVaga {
        val vaga = VagaNoPainelDto(
            vaga = VagaResumoDto("v1", "Garçom", "SQN 108", "Asa Norte", inicio.toString(), fim.toString(), 16_000, origem = origem),
            modo = "urgencia", estado = estado, oculta = false, alertaVagaVazia = alerta, candidatosPendentes = 0,
            posicoes = posicoes.toList(), posicoesAbertas = emOferta, buscaEncerradaEm = buscaEncerradaEm,
        )
        val vm = MinhasVagasViewModel(
            estabelecimentoId = "est-1",
            buscarPainel = { _, _, _ -> Result.success(PainelDto("est-1", listOf(vaga), emptyList())) },
            relogio = { agora },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar()
        return (vm.estado.value.lista as ListaMinhasVagas.Sucesso).itens.single()
    }

    private val depoisDoInicio = inicio.plusSeconds(600)

    @Test
    fun `sem ninguem confirmado depois do inicio, a vaga vai para Encerradas e diz que nao e mais oferecida`() {
        val item = item(depoisDoInicio, posicao("aberta"), alerta = true)

        assertEquals(SecaoMinhasVagas.ENCERRADAS, item.secao)
        assertEquals("Esta vaga não está mais sendo oferecida.", item.foraDeOferta)
        assertFalse(item.alertaVagaVazia)
        assertFalse(item.emAndamento)
    }

    @Test
    fun `com gente no turno a vaga esta em andamento, e a frase e so dos lugares vazios`() {
        val um = item(depoisDoInicio, posicao("confirmada"), posicao("aberta"))
        val dois = item(depoisDoInicio, posicao("confirmada"), posicao("aberta"), posicao("aberta"))
        val completa = item(depoisDoInicio, posicao("confirmada"), estado = "preenchida")

        assertTrue(um.emAndamento && dois.emAndamento && completa.emAndamento)
        assertEquals(SecaoMinhasVagas.HOJE, um.secao)
        assertEquals("O lugar vazio não está mais sendo oferecido.", um.foraDeOferta)
        assertEquals("Os lugares vazios não estão mais sendo oferecidos.", dois.foraDeOferta)
        assertNull(completa.foraDeOferta)
    }

    @Test
    fun `antes do inicio nada muda`() {
        val item = item(inicio.minusSeconds(1), posicao("confirmada"), posicao("aberta"))

        assertNull(item.foraDeOferta)
        assertFalse(item.emAndamento)
    }

    @Test
    fun `o numero do servidor vale mais que o relogio do aparelho`() {
        assertNull(item(depoisDoInicio, posicao("aberta"), emOferta = 1).foraDeOferta)
        assertEquals("Esta vaga não está mais sendo oferecida.", item(inicio.minusSeconds(60), posicao("aberta"), emOferta = 0).foraDeOferta)
    }

    @Test
    fun `sem o numero do servidor, o lugar reaberto por atraso vale ate 1 hora antes do fim`() {
        val posicoes = arrayOf(posicao("cancelada", causa = "reabertura_por_atraso"), posicao("aberta"))

        assertNull(item(fim.minusSeconds(3_601), *posicoes).foraDeOferta)
        assertEquals("Esta vaga não está mais sendo oferecida.", item(fim.minusSeconds(3_600), *posicoes).foraDeOferta)
    }

    @Test
    fun `a vaga preenchida que ficou sem ninguem depois do inicio tambem acabou`() {
        val item = item(depoisDoInicio, posicao("cancelada", causa = "reabertura_por_atraso"), estado = "preenchida")

        assertEquals(SecaoMinhasVagas.ENCERRADAS, item.secao)
        assertEquals("Esta vaga não está mais sendo oferecida.", item.foraDeOferta)
    }

    @Test
    fun `a vaga que so existe por chamada nao fala em oferta`() {
        assertNull(item(depoisDoInicio, posicao("aberta"), origem = "chamada_direta", emOferta = 0).foraDeOferta)
    }

    @Test
    fun `com a busca encerrada, os lugares fechados saem da conta e a vaga nao pede atencao`() {
        val item = item(
            inicio.minusSeconds(3_600), posicao("confirmada"), posicao("cancelada"), estado = "preenchida", emOferta = 0, alerta = true,
            buscaEncerradaEm = "2026-11-10T12:00:00Z",
        )

        assertEquals(1, item.totalPosicoes)
        assertEquals(1, item.confirmadas)
        assertFalse(item.alertaVagaVazia)
        assertNull(item.foraDeOferta)
    }
}
