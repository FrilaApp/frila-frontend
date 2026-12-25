package br.com.frila.app

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ErroDaApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** D38: o que o toque num aviso decide com o papel por confirmar. Tempo simulado: nada aqui espera o relógio. */
@OptIn(ExperimentalCoroutinesApi::class)
class DecisaoPeloAvisoTest {
    private var tela = "vagas"

    private fun avaliador(descobrir: suspend () -> DestinoDaConta) = AvaliadorDeDestino(
        descobrir = descobrir,
        guardado = DestinoGuardadoEmMemoria().apply { salvar(DestinoDaConta.Profissional) },
        sessaoGuardada = { true },
    )

    private suspend fun decidir(raiz: PapelDaRaiz? = PapelDaRaiz.Profissional, descobrir: suspend () -> DestinoDaConta) =
        decidirPeloAviso(raiz, avaliador(descobrir)::avaliar) { tela }

    @Test
    fun `papel confirmado abre, e conta mudada vai para a abertura`() = runTest {
        assertEquals(DecisaoPeloAviso.Abrir(PapelDaRaiz.Profissional), decidir { DestinoDaConta.Profissional })
        assertEquals(DecisaoPeloAviso.ContaMudou, decidir { DestinoDaConta.ContaSuspensa })
        val casa = PapelDaRaiz.Contratante("casa-1", "rota")
        assertEquals(DecisaoPeloAviso.Abrir(casa), decidir(casa) { DestinoDaConta.Contratante(CasaDoContratante("casa-2", "Outra")) })
        assertEquals(DecisaoPeloAviso.ContaMudou, decidir(casa) { DestinoDaConta.Contratante(casa = null) })
    }

    @Test
    fun `sem papel ainda, o servidor diz qual e, e a conta sem perfil nem casa segue onde esta`() = runTest {
        assertEquals(DecisaoPeloAviso.Abrir(PapelDaRaiz.Profissional), decidir(raiz = null) { DestinoDaConta.Profissional })
        assertEquals(
            DecisaoPeloAviso.Abrir(PapelDaRaiz.Contratante("casa-2", Rotas.minhasVagas("casa-2", "Outra"))),
            decidir(raiz = null) { DestinoDaConta.Contratante(CasaDoContratante("casa-2", "Outra")) },
        )
        assertEquals(DecisaoPeloAviso.ContaMudou, decidir(raiz = null) { DestinoDaConta.ContaSuspensa })
        listOf(DestinoDaConta.Contratante(casa = null), DestinoDaConta.Cadastro, DestinoDaConta.FuncoesEHorarios).forEach { destino ->
            assertEquals(DecisaoPeloAviso.SemPapel, decidir(raiz = null) { destino })
        }
        assertEquals(DecisaoPeloAviso.SemResposta, decidir(raiz = null) { throw ErroDaApi(CodigoErroAPI.SEM_REDE, "x", null, "x") })
    }

    @Test
    fun `sem rede e erro do servidor nao abrem nada, mesmo com destino guardado`() = runTest {
        for (codigo in listOf(CodigoErroAPI.SEM_REDE, CodigoErroAPI.DESCONHECIDO)) {
            assertEquals(DecisaoPeloAviso.SemResposta, decidir { throw ErroDaApi(codigo, "x", null, "x") }, codigo.name)
        }
    }

    @Test
    fun `o prazo vence em 8 segundos`() = runTest {
        assertEquals(DecisaoPeloAviso.SemResposta, decidir { awaitCancellation() })
        assertEquals(8_000, currentTime)
    }

    @Test
    fun `quem mudou de tela na espera nao e levado a outra`() = runTest {
        val decisao = decidir { delay(3_000); tela = "conta"; DestinoDaConta.Profissional }
        assertEquals(DecisaoPeloAviso.SaiuDaTela(papelConfirmado = true), decisao)

        tela = "vagas"
        assertEquals(DecisaoPeloAviso.SaiuDaTela(papelConfirmado = false), decidir { tela = "conta"; awaitCancellation() })
    }

    @Test
    fun `cancelada no meio, a espera nao decide nada`() = runTest {
        var decisao: DecisaoPeloAviso? = null
        val espera = launch { decisao = decidir { awaitCancellation() } }
        advanceTimeBy(1_000)

        espera.cancel()
        advanceTimeBy(20_000)

        assertTrue(espera.isCancelled)
        assertNull(decisao)
    }
}
