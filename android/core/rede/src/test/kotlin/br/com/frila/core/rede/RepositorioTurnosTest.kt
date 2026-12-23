package br.com.frila.core.rede

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class RepositorioTurnosTest {
    @TempDir lateinit var diretorio: File
    private val arquivo get() = File(diretorio, "turnos.json")

    private val agoraBase = Instant.parse("2026-12-22T15:00:00Z")

    private fun turno(id: String, fimEm: Instant, estado: String = "confirmada") = TurnoDto(
        id = id,
        posicaoId = "pos-$id",
        vaga = VagaResumoDto(
            id = "vaga-$id",
            funcao = "Garçom",
            local = "CLS 405 Bloco C",
            regiaoAdministrativa = "Plano Piloto",
            inicioEm = fimEm.minusSeconds(6 * 3600).toString(),
            fimEm = fimEm.toString(),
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
        estado = estado,
    )

    private fun erro(codigo: CodigoErroAPI = CodigoErroAPI.SEM_REDE) =
        ErroDaApi(codigo, codigo.name, null, "Erro sintético")

    @Test
    fun `online persiste sem contato nem quem recebe e reabertura offline recupera`() = runTest {
        val lista = listOf(turno("t1", agoraBase.plusSeconds(3600)))
        val online = RepositorioTurnos(arquivo, agora = { agoraBase }) { lista }.listar()
        assertEquals(ResultadoTurnos(lista, emCache = false), online)
        assertTrue(arquivo.isFile)

        val salvo = arquivo.readText()
        assertFalse(salvo.contains("responsavel_local"), "cache de turnos não pode conter quem recebe")
        assertFalse(salvo.contains("telefone"), "cache de turnos não pode conter contato")
        assertFalse(salvo.contains("whatsapp"), "cache de turnos não pode conter contato")

        val reaberto = RepositorioTurnos(arquivo, agora = { agoraBase }) { throw erro() }.listar()
        assertEquals(ResultadoTurnos(lista, emCache = true), reaberto)
    }

    @Test
    fun `expira 24h apos o fim do turno`() = runTest {
        val fimRecente = agoraBase.minusSeconds(23 * 3600 + 59 * 60) // 23h59 após fim -> válido
        val fimExpirado = agoraBase.minusSeconds(24 * 3600)          // exatamente 24h após fim -> expirado
        val valido = turno("t-valido", fimRecente)
        val expirado = turno("t-expirado", fimExpirado)

        RepositorioTurnos(arquivo, agora = { agoraBase }) { listOf(valido, expirado) }.listar()

        val offline = RepositorioTurnos(arquivo, agora = { agoraBase }) { throw erro() }.listar()
        assertEquals(ResultadoTurnos(listOf(valido), emCache = true), offline)
    }

    @Test
    fun `so SEM_REDE cai no cache e 401 ou 500 sobem`() = runTest {
        val lista = listOf(turno("t1", agoraBase.plusSeconds(3600)))
        RepositorioTurnos(arquivo, agora = { agoraBase }) { lista }.listar()

        for (codigo in listOf(CodigoErroAPI.NAO_AUTENTICADO, CodigoErroAPI.DESCONHECIDO)) {
            val original = erro(codigo)
            val recebido = try {
                RepositorioTurnos(arquivo, agora = { agoraBase }) { throw original }.listar()
                null
            } catch (e: ErroDaApi) {
                e
            }
            assertSame(original, recebido)
        }
    }

    @Test
    fun `invalidar apaga arquivo e barra gravacao de resposta em voo`() = runTest {
        val lista = listOf(turno("t1", agoraBase.plusSeconds(3600)))
        var repositorio: RepositorioTurnos? = null
        repositorio = RepositorioTurnos(arquivo, agora = { agoraBase }) {
            repositorio!!.invalidar()
            lista
        }

        val recebido = try {
            repositorio.listar()
            null
        } catch (e: CancellationException) {
            e
        }
        assertTrue(recebido is CancellationException)
        assertFalse(arquivo.exists())
        assertNull(repositorio.obterCache())
    }
}
