package br.com.frila.feature.perfil

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.TurnoDto
import br.com.frila.core.rede.VagaResumoDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * rUFapFEL: o histórico e o extrato da casa. `meus_turnos` sem `estabelecimento_id` devolve lista vazia para conta de contratante
 * (contrato), então a casa lê `listarMeusTurnosDaCasa(id)`. O PDF local é do profissional ("Remunerações", "Profissional:"), então
 * nesta entrega a casa exporta só CSV; o iOS gera os dois lados pelo `/exportar-turnos`, o que aqui fica de fora.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HistoricoDeTurnosDaCasaTest {

    private val testDispatcher = StandardTestDispatcher()
    private val relogio = Clock.fixed(Instant.parse("2026-10-03T15:00:00Z"), ZoneId.of("America/Sao_Paulo"))
    private val servicoTurnos: ServicoTurnos = mockk(relaxed = true)
    private val casa = "casa-1"

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun turno(funcao: String, estado: String = "cumprida", inicioEm: String = "2026-10-02T21:00:00Z") = TurnoDto(
        id = "t-$funcao",
        posicaoId = "posicao-$funcao",
        vaga = VagaResumoDto(
            id = "vaga-$funcao", funcao = funcao, local = "Asa Norte", regiaoAdministrativa = "Brasília",
            inicioEm = inicioEm, fimEm = inicioEm, valorCentavos = 10_000,
        ),
        contraparte = PerfilPublicoDto(id = "p-$funcao", tipo = "profissional", nome = "Ana", reputacao = ReputacaoDto(0, 0, null, 0, 0)),
        verificacao = "verificado",
        valorAcordadoCentavos = 10_000,
        podeAvaliar = false,
        estado = estado,
        checkinEm = null,
        checkoutEm = null,
    )

    private fun viewModelDaCasa(geradorPdf: (File, ResumoFinanceiroPerfil, List<TurnoDto>, String, Instant, String?) -> File = { d, _, _, _, _, _ -> File(d, "x.pdf") }) =
        HistoricoDeTurnosViewModel(servicoTurnos, relogio, geradorPdf, estabelecimentoId = casa)

    /** Exporta no formato que o view model já tem; só escolhe CSV quando [forcarCsv]. */
    private fun TestScope.exportarCsv(vm: HistoricoDeTurnosViewModel, forcarCsv: Boolean = true): String? {
        val pasta = Files.createTempDirectory("extrato-casa").toFile()
        try {
            if (forcarCsv) vm.escolher(FormatoExportacao.CSV)
            vm.exportar(pasta)
            advanceUntilIdle()
            return vm.estado.value.arquivoParaCompartilhar?.readText()
        } finally {
            pasta.deleteRecursively()
        }
    }

    @Test
    fun `a casa le os turnos da casa pelo id e nao le meus_turnos sem o id`() = runTest {
        coEvery { servicoTurnos.listarMeusTurnosDaCasa(casa) } returns listOf(turno("Garcom"))

        exportarCsv(viewModelDaCasa())

        coVerify(exactly = 1) { servicoTurnos.listarMeusTurnosDaCasa(casa) }
        coVerify(exactly = 0) { servicoTurnos.listarMeusTurnos() }
    }

    @Test
    fun `sem o id da casa o profissional continua lendo meus_turnos e nunca os da casa`() = runTest {
        coEvery { servicoTurnos.listarMeusTurnos() } returns listOf(turno("Garcom"))

        exportarCsv(HistoricoDeTurnosViewModel(servicoTurnos, relogio))

        coVerify(exactly = 1) { servicoTurnos.listarMeusTurnos() }
        coVerify(exactly = 0) { servicoTurnos.listarMeusTurnosDaCasa(any()) }
    }

    @Test
    fun `o CSV da casa traz os turnos cumpridos, confirmados e cancelados da casa, com o mesmo filtro do profissional`() = runTest {
        coEvery { servicoTurnos.listarMeusTurnosDaCasa(casa) } returns listOf(
            turno("Cumprido", "cumprida"),
            turno("Confirmado", "confirmada"),
            turno("Cancelado", "cancelada"),
            turno("ForaDoPeriodo", "cumprida", inicioEm = "2026-09-10T15:00:00Z"),
        )

        val csv = exportarCsv(viewModelDaCasa())!!

        assertTrue(csv.contains("Cumprido") && csv.contains("Confirmado") && csv.contains("Cancelado"))
        assertFalse(csv.contains("ForaDoPeriodo"))
    }

    @Test
    fun `casa sem turnos no periodo cai em sem turnos e nao gera arquivo`() = runTest {
        coEvery { servicoTurnos.listarMeusTurnosDaCasa(casa) } returns emptyList()
        val vm = viewModelDaCasa()

        exportarCsv(vm)

        assertEquals(EstadoHistorico.SemTurnos, vm.estado.value.estado)
        assertEquals(null, vm.estado.value.arquivoParaCompartilhar)
    }

    @Test
    fun `quem nao e membro da casa recebe sem permissao, sem repetir`() = runTest {
        coEvery { servicoTurnos.listarMeusTurnosDaCasa(casa) } throws ErroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", null, "x")
        val vm = viewModelDaCasa()

        exportarCsv(vm)

        val erro = vm.estado.value.estado as EstadoHistorico.Erro
        assertEquals(TextosHistoricoDeTurnos.SEM_PERMISSAO, erro.mensagem)
        assertFalse(erro.repetivel)
    }

    @Test
    fun `casa e profissional tem CSV e PDF disponiveis`() = runTest {
        val casaVm = viewModelDaCasa()
        assertEquals(listOf(FormatoExportacao.CSV, FormatoExportacao.PDF), casaVm.formatosDisponiveis)
        casaVm.escolher(FormatoExportacao.PDF)
        assertEquals(FormatoExportacao.PDF, casaVm.estado.value.formato)

        val profissional = HistoricoDeTurnosViewModel(servicoTurnos, relogio)
        assertEquals(listOf(FormatoExportacao.CSV, FormatoExportacao.PDF), profissional.formatosDisponiveis)
        profissional.escolher(FormatoExportacao.PDF)
        assertEquals(FormatoExportacao.PDF, profissional.estado.value.formato)
    }

    @Test
    fun `o PDF do profissional nunca e gerado para a casa e o PDF da casa vem do servidor`() = runTest {
        val pdfBytes = "%PDF-1.4\ncasa\n".toByteArray()
        coEvery {
            servicoTurnos.exportarTurnos(
                de = "2026-10-01T03:00:00Z",
                ate = "2026-10-04T02:59:59.999999Z",
                formato = "pdf",
                estabelecimentoId = casa,
            )
        } returns br.com.frila.core.rede.ResultadoExportacaoTurnos.Arquivo(pdfBytes)
        var geradoPdfLocal = false
        val vm = viewModelDaCasa(geradorPdf = { d, _, _, _, _, _ -> geradoPdfLocal = true; File(d, "x.pdf") })

        val pasta = Files.createTempDirectory("extrato-casa-pdf").toFile()
        try {
            vm.escolher(FormatoExportacao.PDF)
            vm.exportar(pasta)
            advanceUntilIdle()

            assertFalse("o PDF do profissional nao pode sair para a casa", geradoPdfLocal)
            val arquivo = vm.estado.value.arquivoParaCompartilhar!!
            assertTrue(arquivo.name.endsWith(".pdf"))
            assertTrue(arquivo.readBytes().contentEquals(pdfBytes))
        } finally {
            pasta.deleteRecursively()
        }
    }

    @Test
    fun `PDF da casa com 204 do servidor cai em sem turnos e nao grava arquivo`() = runTest {
        coEvery { servicoTurnos.exportarTurnos(any(), any(), "pdf", casa) } returns br.com.frila.core.rede.ResultadoExportacaoTurnos.SemTurnos
        val vm = viewModelDaCasa()

        val pasta = Files.createTempDirectory("extrato-casa-204").toFile()
        try {
            vm.escolher(FormatoExportacao.PDF)
            vm.exportar(pasta)
            advanceUntilIdle()

            assertEquals(EstadoHistorico.SemTurnos, vm.estado.value.estado)
            assertEquals(null, vm.estado.value.arquivoParaCompartilhar)
            assertTrue(File(pasta, "extratos").listFiles().orEmpty().isEmpty())
        } finally {
            pasta.deleteRecursively()
        }
    }

    @Test
    fun `PDF da casa de 31 dias vai do comeco do primeiro ao fim do ultimo e cabe em 31 x 24 h`() = runTest {
        val de = slot<String>()
        val ate = slot<String>()
        coEvery { servicoTurnos.exportarTurnos(capture(de), capture(ate), "pdf", casa) } returns
            br.com.frila.core.rede.ResultadoExportacaoTurnos.SemTurnos
        val vm = viewModelDaCasa()

        val pasta = Files.createTempDirectory("extrato-casa-31-dias").toFile()
        try {
            vm.escolher(AtalhoHistorico.INTERVALO)
            // 03/09 a 03/10 em São Paulo = 31 dias
            vm.escolherInicio(LocalDate.of(2026, 9, 3))
            vm.escolherFim(LocalDate.of(2026, 10, 3))
            vm.escolher(FormatoExportacao.PDF)
            assertEquals(31L, vm.estado.value.periodoEscolhido?.dias)
            vm.exportar(pasta)
            advanceUntilIdle()

            assertTrue("o pedido tinha de chegar ao servidor", de.isCaptured && ate.isCaptured)
            assertEquals("2026-09-03T03:00:00Z", de.captured)
            assertEquals("2026-10-04T02:59:59.999999Z", ate.captured)
            val duracao = Duration.between(Instant.parse(de.captured), Instant.parse(ate.captured))
            assertTrue("passou de 31 x 24 h: $duracao", duracao <= Duration.ofHours(31 * 24))
        } finally {
            pasta.deleteRecursively()
        }
    }

    @Test
    fun `PDF da casa de 32 dias nem chega a pedir ao servidor`() = runTest {
        val vm = viewModelDaCasa()

        val pasta = Files.createTempDirectory("extrato-casa-32-dias").toFile()
        try {
            vm.escolher(AtalhoHistorico.INTERVALO)
            vm.escolherInicio(LocalDate.of(2026, 9, 2))
            vm.escolherFim(LocalDate.of(2026, 10, 3))
            vm.escolher(FormatoExportacao.PDF)
            assertEquals(32L, vm.estado.value.periodoEscolhido?.dias)
            vm.exportar(pasta)
            advanceUntilIdle()

            coVerify(exactly = 0) { servicoTurnos.exportarTurnos(any(), any(), any(), any()) }
        } finally {
            pasta.deleteRecursively()
        }
    }

    @Test
    fun `PDF da casa com 422 intervalo_maximo_excedido mostra mensagem sem repetir`() = runTest {
        coEvery { servicoTurnos.exportarTurnos(any(), any(), "pdf", casa) } throws
            ErroDaApi(CodigoErroAPI.DESCONHECIDO, "intervalo_maximo_excedido", null, "x")
        val vm = viewModelDaCasa()

        val pasta = Files.createTempDirectory("extrato-casa-422").toFile()
        try {
            vm.escolher(FormatoExportacao.PDF)
            vm.exportar(pasta)
            advanceUntilIdle()

            val erro = vm.estado.value.estado as EstadoHistorico.Erro
            assertEquals("Escolha um período de até 31 dias para exportar os turnos.", erro.mensagem)
            assertFalse(erro.repetivel)
            assertEquals(null, vm.estado.value.arquivoParaCompartilhar)
        } finally {
            pasta.deleteRecursively()
        }
    }
}
