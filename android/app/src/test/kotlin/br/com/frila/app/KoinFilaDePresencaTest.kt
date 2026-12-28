package br.com.frila.app

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.*
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module

class KoinFilaDePresencaTest {
    @Test fun `o sincronizador real confere a chegada e a saida ja gravadas antes de dar o envio por recusado`() = runBlocking {
        val fila = FilaDeAcoes(null)
        val turnos = mockk<ServicoTurnos>()
        val recusa = ErroDaApi(CodigoErroAPI.FORA_DA_JANELA, "fora_da_janela", null, "sintético")
        coEvery { turnos.fazerCheckin(any(), any(), any()) } throws recusa
        coEvery { turnos.fazerCheckout(any(), any(), any()) } throws recusa
        coEvery { turnos.checkinGravado("turno") } returns true
        coEvery { turnos.checkoutGravado("turno") } returns true
        val conta = mockk<ServicoConta> { coEvery { minhaConta().id } returns "conta-sintetica" }
        val app = koinApplication { modules(moduloRede, module {
            single { turnos }
            single { conta }
            single { mockk<ServicoVagas>() }
            single { fila }
            single { MarcasDaConta(null) }
        }) }
        try {
            listOf(TipoAcaoPendente.CHECKIN, TipoAcaoPendente.CHECKOUT).forEach {
                fila.enfileirar(AcaoPendente(it, "conta-sintetica", "2026-11-02T03:10:00Z", turnoId = "turno"))
            }

            app.koin.get<SincronizadorDeAcoes>().sincronizar()

            assertTrue(fila.pendentes().isEmpty())
            assertTrue(fila.recusadas(true).isEmpty(), "registro gravado não é recusa")
        } finally { app.close() }
    }
}
