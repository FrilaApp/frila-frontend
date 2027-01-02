package br.com.frila.feature.chamadas.casa

import br.com.frila.core.rede.CancelamentoDaPosicaoDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaResumoDto
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Sem a leitura do painel, a chamada aceita não vale como confirmação de que a pessoa continua no turno. */
class ConfirmacaoSemPainelTest {

    private val vaga = "55555555-5555-5555-5555-555555555555"
    private var listaFora = false
    private var estadoDaChamada = "aceita"

    private fun chamada() =
        """{"id":"c1","vaga_id":"$vaga","profissional_id":"p1","estabelecimento_id":"casa-1","estado":"$estadoDaChamada","expira_em":"2026-11-17T12:00:00Z","respondida_em":"2026-11-16T16:00:00Z","criada_em":"2026-11-16T15:00:00Z","funcao":{"id":"f1","nome":"Garçom","categoria":"salao"},"inicio_em":"2026-11-20T22:00:00Z","fim_em":"2026-11-21T02:00:00Z","valor_centavos":18000,"outra_parte":{"id":"p1","tipo":"profissional","nome":"Maria S.","reputacao":{"positivas":7,"total":7,"turnos_considerados":7,"turnos_realizados":7}}}"""

    private fun painel(vararg posicoes: PosicaoNoPainelDto) = VagaNoPainelDto(
        vaga = VagaResumoDto(
            id = vaga, funcao = "Garçom", local = "SQN 108", regiaoAdministrativa = "Asa Norte",
            inicioEm = "2026-11-20T22:00:00Z", fimEm = "2026-11-21T02:00:00Z", valorCentavos = 18_000, origem = "chamada_direta",
        ),
        modo = "urgencia", estado = "publicada", oculta = false, alertaVagaVazia = false, candidatosPendentes = 0,
        posicoes = posicoes.toList(),
    )

    private val confirmado = painel(PosicaoNoPainelDto(id = "a", estado = "confirmada", emAtraso = false))
    private val comSaida = painel(
        PosicaoNoPainelDto(
            id = "a", estado = "cancelada", emAtraso = false,
            cancelamento = CancelamentoDaPosicaoDto(causa = "profissional", falta = false, canceladaEm = "2026-11-17T09:00:00Z"),
        ),
        PosicaoNoPainelDto(id = "b", estado = "aberta", emAtraso = false),
    )

    private fun viewModel(prazoMs: Long = 5_000, ler: suspend () -> VagaNoPainelDto?): AcompanharChamadasViewModel {
        val rede = RedeDeTeste().apply {
            rota("minhas_chamadas") {
                if (listaFora) throw ConnectTimeoutException("sem rota", null)
                respond("""{"itens":[${chamada()}],"proximo_cursor":null}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        return AcompanharChamadasViewModel(
            vagaId = vaga,
            listar = rede.chamadas::minhasChamadas,
            cancelarChamada = rede.chamadas::cancelarChamada,
            publicarAPartirDaChamada = rede.chamadas::publicarAPartirDaChamada,
            prazoMs = prazoMs,
            relogio = { Instant.parse("2026-11-17T10:00:00Z") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            buscarVagaNoPainel = { ler() },
        )
    }

    @Test
    fun `painel que passa do prazo nao esconde a lista e fica como nao conferido`() = runBlocking {
        // Folga para a lista, que responde na hora; o painel nunca chega a tempo.
        val vm = viewModel(prazoMs = 1_000) { delay(60_000); confirmado }

        vm.carregar().join()

        assertNull(vm.estado.value.falhaAoCarregar)
        assertEquals(1, vm.estado.value.chamadas.size)
        assertTrue(vm.estado.value.confirmacaoNaoConferida)
    }

    @Test
    fun `lista que falha na releitura deixa de afirmar a confirmacao que estava na tela`() = runBlocking {
        val vm = viewModel { confirmado }
        vm.carregar().join()
        assertFalse(vm.estado.value.confirmacaoNaoConferida)

        listaFora = true
        vm.carregar().join()

        assertEquals(TextosChamadaCasa.ERRO, vm.estado.value.falhaAoCarregar)
        assertTrue(vm.estado.value.confirmacaoNaoConferida)
    }

    @Test
    fun `lista que falha na releitura suspende a saida ja lida e as acoes ate ler de novo`() = runBlocking {
        val vm = viewModel { comSaida }
        vm.carregar().join()
        assertTrue(vm.estado.value.podeChamarOutraPessoa)

        listaFora = true
        vm.carregar().join()

        assertTrue(vm.estado.value.confirmacaoNaoConferida)
        assertFalse(vm.estado.value.quemAceitouSaiu)
        assertFalse(vm.estado.value.podePublicarParaTodos)
        assertFalse(vm.estado.value.podeChamarOutraPessoa)

        listaFora = false
        vm.carregar().join()

        assertTrue(vm.estado.value.quemAceitouSaiu)
        assertTrue(vm.estado.value.podeChamarOutraPessoa)
    }

    @Test
    fun `lista que falha na releitura suspende publicar mesmo sem chamada aceita`() = runBlocking {
        estadoDaChamada = "recusada"
        val vm = viewModel { null }
        vm.carregar().join()
        assertTrue(vm.estado.value.podePublicarParaTodos)

        listaFora = true
        vm.carregar().join()

        assertFalse(vm.estado.value.podePublicarParaTodos)
        assertTrue(vm.estado.value.oferecerNovaLeitura)
    }

    @Test
    fun `painel que falha na releitura nao afirma saida nem confirmacao e nao chama mais ninguem`() = runBlocking {
        var leitura: VagaNoPainelDto? = comSaida
        val vm = viewModel { leitura }
        vm.carregar().join()
        assertTrue(vm.estado.value.podeChamarOutraPessoa)

        leitura = null
        vm.carregar().join()

        assertTrue(vm.estado.value.confirmacaoNaoConferida)
        assertFalse(vm.estado.value.quemAceitouSaiu)
        assertFalse(vm.estado.value.podePublicarParaTodos)
        assertFalse(vm.estado.value.podeChamarOutraPessoa)
    }

    @Test
    fun `sem chamada aceita nao ha confirmacao a conferir e publicar segue como antes`() = runBlocking {
        estadoDaChamada = "recusada"
        val vm = viewModel { null }

        vm.carregar().join()

        assertFalse(vm.estado.value.confirmacaoNaoConferida)
        assertTrue(vm.estado.value.podePublicarParaTodos)
    }
}
