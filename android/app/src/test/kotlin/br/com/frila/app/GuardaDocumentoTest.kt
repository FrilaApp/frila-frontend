package br.com.frila.app

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.*
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class GuardaDocumentoTest {
    private val agora = Instant.parse("2026-12-16T12:00:00Z")
    private fun conta(id: String = "u1", perfil: String = "profissional", falta: Boolean? = true, estado: String = "ativa") =
        UsuarioDto(id, perfil, "Pessoa Sintética", email = "p@example.test", nascimento = "1990-01-01", estado = estado, faltaDocumento = falta)
    private fun turno() = TurnoDto("t1", "p1", VagaResumoDto("v1", "Função", "Local", "Região",
        agora.plusSeconds(3600).toString(), agora.plusSeconds(7200).toString(), 10000), mockk(relaxed = true),
        verificacao = "pendente", valorAcordadoCentavos = 10000, podeAvaliar = false, estado = "confirmada")
    private fun acao(conta: String = "u1", tipo: TipoAcaoPendente = TipoAcaoPendente.CHECKOUT) =
        AcaoPendente(tipo, conta, agora.toString(), turnoId = "t1")

    @Test
    fun `sem pendencia e flag ausente preservam navegação e saidas nao consultam`() = runTest {
        for (falta in listOf(false, null)) {
            val guarda = GuardaDocumento({ conta(falta = falta) }, { error("não deve ler turnos") }, { emptyList() }, { "u1" })
            assertNull(guarda.avaliar(Rotas.FEED).destino)
        }
        val guarda = GuardaDocumento({ error("não deve ler conta") }, { emptyList() }, { emptyList() }, { "u1" })
        for (rota in listOf(Rotas.EXCLUSAO_DE_CONTA, Rotas.CONTA_SUSPENSA, Rotas.PERFIL, Rotas.ENTRADA)) {
            assertNull(guarda.avaliar(rota).destino)
        }
    }

    @Test
    fun `sem turno profissional e contratante pendentes vao ao documento`() = runTest {
        for (perfil in listOf("profissional", "contratante")) {
            val guarda = GuardaDocumento({ conta(perfil = perfil) }, { emptyList() }, { emptyList() }, { "u1" })
            assertEquals(Rotas.DOCUMENTO, guarda.avaliar(Rotas.FEED).destino)
        }
    }

    @Test
    fun `janela de checkin e checkout respeita limites e estados invalidos`() {
        val t = turno()
        assertTrue(turnoAdiaDocumento(t, agora))
        assertFalse(turnoAdiaDocumento(t, agora.minusMillis(1)))
        assertTrue(turnoAdiaDocumento(t, agora.plusSeconds(7200)))
        assertFalse(turnoAdiaDocumento(t, agora.plusSeconds(7200).plusMillis(1)))
        assertTrue(turnoAdiaDocumento(t.copy(checkinEm = agora.toString()), agora.plusSeconds(10800)))
        assertFalse(turnoAdiaDocumento(t.copy(checkinEm = agora.toString()), agora.plusSeconds(10800).plusMillis(1)))
        assertFalse(turnoAdiaDocumento(t.copy(estado = "cancelada"), agora))
        assertFalse(turnoAdiaDocumento(t.copy(checkoutEm = agora.toString()), agora))
        assertFalse(turnoAdiaDocumento(t.copy(vaga = t.vaga.copy(fimEm = "inválido")), agora))
        assertFalse(turnoAdiaDocumento(t.copy(estado = null), agora))
    }

    @Test
    fun `presenca e suporte so do turno ativo adiam e checkout ou prazo cobram documento`() = runTest {
        var instante = agora
        var turnos = listOf(turno())
        val guarda = GuardaDocumento({ conta() }, { turnos }, { emptyList() }, { "u1" }, { instante })
        assertEquals(Rotas.MEUS_TURNOS, guarda.avaliar(Rotas.FEED).destino)
        assertNull(guarda.avaliar(Rotas.TURNO_AVISO, "t1").destino)
        assertNull(guarda.avaliar(Rotas.OCORRENCIA, "t1").destino)
        assertEquals(Rotas.MEUS_TURNOS, guarda.avaliar(Rotas.OCORRENCIA, "outro").destino)
        assertEquals(7_200_001L, guarda.avaliar(Rotas.MEUS_TURNOS).reavaliarEmMs)
        turnos = listOf(turno().copy(checkoutEm = agora.toString()))
        assertEquals(Rotas.DOCUMENTO, guarda.avaliar(Rotas.TURNO_AVISO, "t1").destino)
        turnos = listOf(turno()); instante = agora.plusSeconds(7200).plusMillis(1)
        assertEquals(Rotas.DOCUMENTO, guarda.avaliar(Rotas.MEUS_TURNOS).destino)
    }

    @Test
    fun `tela do documento solta quem entra na janela de presenca e nao navega para si mesma`() = runTest {
        var instante = agora.minusSeconds(1)
        val guarda = GuardaDocumento({ conta() }, { listOf(turno()) }, { emptyList() }, { "u1" }, { instante })
        val fora = guarda.avaliar(Rotas.DOCUMENTO)
        assertNull(fora.destino)
        assertEquals(30_000L, fora.reavaliarEmMs)
        instante = agora
        assertEquals(Rotas.MEUS_TURNOS, guarda.avaliar(Rotas.DOCUMENTO).destino)
        val casa = GuardaDocumento({ conta(perfil = "contratante") }, { error("não deve ler turnos") }, { emptyList() }, { "u1" })
        assertNull(casa.avaliar(Rotas.DOCUMENTO).destino)
    }

    @Test
    fun `so libera de imediato com ultimo estado sem pendencia da mesma conta`() = runTest {
        var falta = false
        val guarda = GuardaDocumento({ conta(falta = falta) }, { emptyList() }, { emptyList() }, { "u1" })
        assertFalse(guarda.liberaDeImediato("u1"))
        guarda.avaliar(Rotas.FEED)
        assertTrue(guarda.liberaDeImediato("u1"))
        assertFalse(guarda.liberaDeImediato("u2"))
        falta = true
        guarda.avaliar(Rotas.FEED)
        assertFalse(guarda.liberaDeImediato("u1"))
    }

    @Test
    fun `fila propria de presenca adia ate esvaziar sem tocar em acoes e outra conta nao adia`() = runTest {
        val fila = FilaDeAcoes(null)
        val outra = acao("outra"); fila.enfileirar(outra)
        val guarda = GuardaDocumento({ conta() }, { emptyList() }, fila::pendentes, { "u1" }, { agora })
        assertEquals(Rotas.DOCUMENTO, guarda.avaliar(Rotas.FEED).destino)
        val propria = acao(); fila.enfileirar(propria)
        assertEquals(Rotas.MEUS_TURNOS, guarda.avaliar(Rotas.FEED).destino)
        assertNull(guarda.avaliar(Rotas.TURNO_AVISO, "t1").destino)
        assertEquals(listOf(outra, propria), fila.pendentes())
        fila.remover(propria.id)
        assertEquals(Rotas.DOCUMENTO, guarda.avaliar(Rotas.TURNO_AVISO, "t1").destino)
        assertEquals(listOf(outra), fila.pendentes())
    }

    @Test
    fun `turnos indisponiveis preservam caminho de presenca e suspensao depende de details`() = runTest {
        var detalhes: String? = null
        val guarda = GuardaDocumento({ conta() }, { throw ErroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", detalhes, "recusa") }, { emptyList() }, { "u1" })
        assertNull(guarda.avaliar(Rotas.MEUS_TURNOS).destino)
        assertNull(guarda.avaliar(Rotas.TURNO_AVISO, "t1").destino)
        assertEquals(Rotas.MEUS_TURNOS, guarda.avaliar(Rotas.FEED).destino)
        detalhes = "conta_suspensa"
        assertEquals(Rotas.contaSuspensa(), guarda.avaliar(Rotas.FEED).destino)
    }

    @Test
    fun `suspensa com falta documento vai a contestacao antes da coleta`() = runTest {
        val guarda = GuardaDocumento({ conta(estado = "suspensa") }, { error("não deve ler turnos") }, { emptyList() }, { "u1" })
        assertEquals(Rotas.contaSuspensa(), guarda.avaliar(Rotas.FEED).destino)
    }

    @Test
    fun `troca de sessao ignora resposta antiga e cache nao vaza para proxima conta`() = runTest {
        var identidade = "u1"
        var falhar = false
        val guarda = GuardaDocumento({ if (falhar) error("offline") else conta() }, { emptyList() }, { emptyList() }, { identidade })
        assertEquals(Rotas.DOCUMENTO, guarda.avaliar(Rotas.FEED).destino)
        falhar = true; identidade = "u2"
        assertNull(guarda.avaliar(Rotas.FEED).destino)
        identidade = "u1"
        val tardia = GuardaDocumento({ identidade = "u2"; conta() }, { emptyList() }, { emptyList() }, { identidade })
        assertNull(tardia.avaliar(Rotas.FEED).destino)
    }
}
