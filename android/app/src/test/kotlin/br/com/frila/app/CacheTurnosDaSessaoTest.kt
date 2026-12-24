package br.com.frila.app

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ResultadoTurnos
import br.com.frila.core.rede.TurnoDto
import br.com.frila.core.rede.VagaResumoDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import java.io.File
import java.time.Instant
import java.util.Base64
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CacheTurnosDaSessaoTest {
    @TempDir lateinit var raiz: File

    private fun sessao(pessoa: String, renovacao: String = "renovacao-teste"): Sessao {
        val corpo = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"$pessoa\"}".toByteArray())
        return Sessao("cabecalho.$corpo.assinatura-sintetica", renovacao, "bearer", 60)
    }

    private val turno = TurnoDto(
        id = "turno-1",
        posicaoId = "pos-1",
        vaga = VagaResumoDto(
            id = "vaga-1",
            funcao = "Garçom",
            local = "CLS 405 Bloco C",
            regiaoAdministrativa = "Plano Piloto",
            inicioEm = Instant.now().plusSeconds(3600).toString(),
            fimEm = Instant.now().plusSeconds(7200).toString(),
            valorCentavos = 16000,
        ),
        contraparte = PerfilPublicoDto(
            id = "casa-1",
            tipo = "estabelecimento",
            nome = "Bar do Zé",
            reputacao = ReputacaoDto(1, 1, turnosConsiderados = 1, turnosRealizados = 1),
        ),
        verificacao = "pendente",
        valorAcordadoCentavos = 16000,
        podeAvaliar = false,
        estado = "confirmada",
    )

    @Test
    fun `contas distintas usam arquivos distintos e refresh mantem o mesmo arquivo`() {
        assertNull(arquivoCacheTurnos(raiz, null))
        val a1 = arquivoCacheTurnos(raiz, sessao("pessoa-a", "r1"))!!
        val a2 = arquivoCacheTurnos(raiz, sessao("pessoa-a", "r2"))!!
        val b = arquivoCacheTurnos(raiz, sessao("pessoa-b", "r1"))!!
        assertEquals(a1, a2)
        assertNotEquals(a1, b)
        assertFalse(a1.name.contains("pessoa-a"))
    }

    @Test
    fun `sair da conta apaga cache de turnos em disco e memoria`() = runTest {
        val cache = CacheVagasDaSessao(raiz)
        val armazenamento = SessaoComCacheVagas(ArmazenamentoDeSessaoEmMemoria(), cache)
        armazenamento.salvarSessao(sessao("pessoa-a"))
        val arquivo = arquivoCacheTurnos(raiz, armazenamento.obterSessao())!!

        val repo = cache.criarTurnos(armazenamento) { listOf(turno) }
        assertEquals(ResultadoTurnos(listOf(turno), emCache = false), repo.listar())
        assertTrue(arquivo.exists())

        armazenamento.limparSessao()
        assertFalse(arquivo.exists(), "Sair da conta deve apagar o cache de turnos")
        assertNull(repo.obterCache())
    }

    @Test
    fun `trocar de conta apaga cache de turnos da conta anterior`() = runTest {
        val cache = CacheVagasDaSessao(raiz)
        val armazenamento = SessaoComCacheVagas(ArmazenamentoDeSessaoEmMemoria(), cache)
        armazenamento.salvarSessao(sessao("pessoa-a"))
        val arquivoA = arquivoCacheTurnos(raiz, armazenamento.obterSessao())!!

        cache.criarTurnos(armazenamento) { listOf(turno) }.listar()
        assertTrue(arquivoA.exists())

        armazenamento.salvarSessao(sessao("pessoa-b"))
        assertFalse(arquivoA.exists(), "Trocar de conta deve apagar o cache de turnos da conta anterior")

        val repoB = cache.criarTurnos(armazenamento) {
            throw ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "Sem rede")
        }
        assertNull(repoB.obterCache())
    }
}
