package br.com.frila.app

import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.feature.turnos.AcaoDePresenca
import br.com.frila.feature.turnos.CheckinViewModel
import br.com.frila.feature.turnos.RegistrosEmAndamento
import br.com.frila.feature.turnos.ValidacaoDoCodigoViewModel
import io.mockk.mockk
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.get

/** A trava de um registro por turno é uma só na sessão: os dois cartões a recebem, e sair da conta a esvazia. */
class UmRegistroPorTurnoNoKoinTest : KoinTest {

    private val localizacaoFalsa = module { single<ProvedorDeLocalizacao> { mockk(relaxed = true) } }

    private fun comOGrafo() = startKoin {
        modules(moduloSeguranca, moduloRede, moduloNotificacoes, localizacaoFalsa, moduloFeatures, moduloDestinoDaConta)
    }

    @AfterEach
    fun depoisDeCada() {
        stopKoin()
    }

    @Test
    fun `sair da conta solta os registros em andamento`() {
        comOGrafo()
        val registros = get<RegistrosEmAndamento>()
        assertTrue(registros.pegar("t1", AcaoDePresenca.CHEGADA, Any()))
        assertFalse(registros.pegar("t1", AcaoDePresenca.CHEGADA, Any()), "um registro por turno de cada vez")

        get<CacheVagasDaSessao>().limpar()

        assertTrue(registros.pegar("t1", AcaoDePresenca.CHEGADA, Any()))
    }

    @Test
    fun `o cartao de presenca e o campo do codigo recebem a mesma trava da sessao`() {
        comOGrafo()
        val registros = get<RegistrosEmAndamento>()
        val presenca = get<CheckinViewModel> { parametersOf("t1", null) }
        val codigo = get<ValidacaoDoCodigoViewModel> { parametersOf("t1", null, null) }

        assertSame(registros, campo(presenca, "registros"))
        assertSame(registros, campo(codigo, "registros"))
    }

    private fun campo(alvo: Any, nome: String): Any? =
        alvo.javaClass.getDeclaredField(nome).apply { isAccessible = true }.get(alvo)
}
