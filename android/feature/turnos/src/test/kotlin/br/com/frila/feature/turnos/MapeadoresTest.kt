package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.dominio.modelo.TipoVerificacaoCheckin
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.TurnoDto
import br.com.frila.core.rede.VagaResumoDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class MapeadoresTest {

    private fun criarTurnoDto(
        id: String = "turno-123",
        checkinEm: String? = "2026-11-01T21:05:00Z",
        checkinTipo: String? = "geolocalizado",
        checkinDistanciaM: Int? = 50,
        checkinConfirmadoEm: String? = null,
        verificacao: String = "verificado",
        checkoutEm: String? = null,
        checkoutDistanciaM: Int? = null,
    ) = TurnoDto(
        id = id,
        posicaoId = "posicao-1",
        vaga = VagaResumoDto(
            id = "vaga-1",
            funcao = "Garçom",
            local = "CLS 405 Bloco C",
            regiaoAdministrativa = "Plano Piloto",
            inicioEm = "2026-11-01T21:00:00Z",
            fimEm = "2026-11-02T03:00:00Z",
            valorCentavos = 15000,
        ),
        contraparte = PerfilPublicoDto(
            id = "contraparte-1",
            tipo = "estabelecimento",
            nome = "Restaurante Teste",
            reputacao = ReputacaoDto(
                positivas = 1,
                total = 1,
                turnosConsiderados = 1,
                turnosRealizados = 1,
            ),
        ),
        contatoVisivelAte = "2026-11-02T12:00:00Z",
        checkinEm = checkinEm,
        checkinTipo = checkinTipo,
        checkinDistanciaM = checkinDistanciaM,
        checkinConfirmadoEm = checkinConfirmadoEm,
        checkoutEm = checkoutEm,
        checkoutDistanciaM = checkoutDistanciaM,
        verificacao = verificacao,
        valorAcordadoCentavos = 15000,
        podeAvaliar = false,
    )

    @Test
    fun `L1-4 - o item leva a hora do check-out, e nulo enquanto nao houve`() {
        assertNull(criarTurnoDto().paraItem().checkoutEm)
        assertEquals(
            java.time.Instant.parse("2026-11-02T03:10:00Z"),
            criarTurnoDto(checkoutEm = "2026-11-02T03:10:00+00:00").paraItem().checkoutEm,
        )
    }

    @Test
    fun `a distancia do check-out chega ao item, e nula quando o servidor nao a tem`() {
        assertEquals(20, criarTurnoDto(checkoutEm = "2026-11-02T03:10:00Z", checkoutDistanciaM = 20).paraItem().checkoutDistanciaM)
        assertNull(criarTurnoDto(checkoutEm = "2026-11-02T03:10:00Z").paraItem().checkoutDistanciaM)
    }

    @Test
    fun `L1-4 - hora de check-out ilegivel nao derruba o item`() {
        assertNull(criarTurnoDto(checkoutEm = "ontem").paraItem().checkoutEm)
    }

    @Test
    fun `hora de check-in ilegivel e check-in feito com horario desconhecido, nunca a hora de agora`() {
        // O servidor mandou checkin_em (não nulo): o check-in FOI feito, só a hora não lê. Antes: getOrDefault(Instant.now()) inventava a
        // hora; "sem comprovante" (a primeira correção) inventava o estado: a tela voltava a oferecer "Fazer check-in".
        for (ilegivel in listOf("ontem", "")) {
            val comprovante = criarTurnoDto(checkinEm = ilegivel).paraItem().comprovante
            assertNotNull(comprovante, "checkinEm=\"$ilegivel\"")
            assertNull(comprovante!!.registradoEm, "sem hora inventada, checkinEm=\"$ilegivel\"")
            assertEquals(TipoVerificacaoCheckin.GEOLOCALIZADO, comprovante.tipoVerificacao)
        }
    }

    @Test
    fun `hora de check-in legivel vira o comprovante com essa hora, e sem check-in nao ha comprovante`() {
        assertEquals(
            java.time.Instant.parse("2026-11-01T21:05:00Z"),
            criarTurnoDto(checkinEm = "2026-11-01T21:05:00Z").paraItem().comprovante?.registradoEm,
        )
        assertNull(criarTurnoDto(checkinEm = null).paraItem().comprovante)
    }

    @Test
    fun `checkin_em nulo continua sendo sem check-in`() {
        assertNull(criarTurnoDto(checkinEm = null, checkinTipo = null, verificacao = "pendente").paraItem().comprovante)
    }

    @Test
    fun `C0-9 - o item leva o id da casa, alvo de Denunciar no turno`() {
        assertEquals("contraparte-1", criarTurnoDto().paraItem().contraparteId)
    }

    @Test
    fun `checkin geolocalizado verificado mapeia para GEOLOCALIZADO`() {
        val dto = criarTurnoDto(
            checkinTipo = "geolocalizado",
            checkinDistanciaM = 50,
            verificacao = "verificado",
        )
        val item = dto.paraItem()

        assertNotNull(item.comprovante)
        assertEquals(TipoVerificacaoCheckin.GEOLOCALIZADO, item.comprovante!!.tipoVerificacao)
        assertEquals("Geolocalizado na vaga", item.comprovante!!.tipoVerificacao.descricao)
    }

    @Test
    fun `checkin manual pendente mapeia para MANUAL_PENDENTE`() {
        val dto = criarTurnoDto(
            checkinTipo = "manual",
            checkinDistanciaM = null,
            checkinConfirmadoEm = null,
            verificacao = "pendente",
        )
        val item = dto.paraItem()

        assertNotNull(item.comprovante)
        assertEquals(TipoVerificacaoCheckin.MANUAL_PENDENTE, item.comprovante!!.tipoVerificacao)
        assertEquals("Check-in manual pendente de confirmação", item.comprovante!!.tipoVerificacao.descricao)
    }

    @Test
    fun `checkin manual confirmado pela casa mapeia para MANUAL_CONFIRMADO`() {
        val dto = criarTurnoDto(
            checkinTipo = "manual",
            checkinDistanciaM = null,
            checkinConfirmadoEm = "2026-11-01T21:15:00Z",
            verificacao = "verificado",
        ).copy(checkinConfirmadoPor = "estabelecimento")
        val item = dto.paraItem()

        assertNotNull(item.comprovante)
        assertEquals(TipoVerificacaoCheckin.MANUAL_CONFIRMADO, item.comprovante!!.tipoVerificacao)
        assertEquals("Check-in manual confirmado pelo contratante", item.comprovante!!.descricao)
    }

    @Test
    fun `checkin manual sem confirmacao ate o fechamento mapeia para NAO_VERIFICADO`() {
        val dto = criarTurnoDto(
            checkinTipo = "manual",
            checkinDistanciaM = null,
            checkinConfirmadoEm = null,
            verificacao = "nao_verificado",
        )
        val item = dto.paraItem()

        assertNotNull(item.comprovante)
        assertEquals(TipoVerificacaoCheckin.NAO_VERIFICADO, item.comprovante!!.tipoVerificacao)
        assertEquals("Sem verificação", item.comprovante!!.tipoVerificacao.descricao)
    }

    @Test
    fun `reproducao do defeito - checkin manual confirmado com distancia maior que 200m nao fica preso em pendente`() {
        // Antes do fix, Mapeadores olhava só checkinDistanciaM <= 200. Com distancia = 350m,
        // virava MANUAL_PENDENTE mesmo com verificacao=verificado e checkinConfirmadoEm preenchido.
        val dto = criarTurnoDto(
            checkinTipo = "manual",
            checkinDistanciaM = 350,
            checkinConfirmadoEm = "2026-11-01T21:15:00Z",
            verificacao = "verificado",
        )
        val item = dto.paraItem()

        assertNotNull(item.comprovante)
        assertEquals(TipoVerificacaoCheckin.MANUAL_CONFIRMADO, item.comprovante!!.tipoVerificacao)
    }

    @Test
    fun `valor desconhecido de verificacao cai no estado conservador NAO_VERIFICADO sem quebrar`() {
        val dto = criarTurnoDto(
            checkinTipo = "manual",
            checkinDistanciaM = null,
            verificacao = "em_auditoria_futura",
        )
        val item = dto.paraItem()

        assertNotNull(item.comprovante)
        assertEquals(TipoVerificacaoCheckin.NAO_VERIFICADO, item.comprovante!!.tipoVerificacao)
    }

    @Test
    fun `turno sem checkin gera comprovante nulo`() {
        val dto = criarTurnoDto(checkinEm = null)
        val item = dto.paraItem()

        assertNull(item.comprovante)
    }

    @Test
    fun `funcao isolada mapearTipoVerificacaoCheckin cobre todas as combinacoes normativas`() {
        // Geolocalizado padrão
        assertEquals(
            TipoVerificacaoCheckin.GEOLOCALIZADO,
            mapearTipoVerificacaoCheckin("verificado", checkinTipo = "geolocalizado"),
        )
        // Manual confirmado por tipo
        assertEquals(
            TipoVerificacaoCheckin.MANUAL_CONFIRMADO,
            mapearTipoVerificacaoCheckin("verificado", checkinTipo = "manual"),
        )
        // Manual confirmado por timestamp de confirmacao
        assertEquals(
            TipoVerificacaoCheckin.MANUAL_CONFIRMADO,
            mapearTipoVerificacaoCheckin("verificado", checkinTipo = null, checkinConfirmadoEm = "2026-11-01T21:10:00Z"),
        )
        // Verificado sem tipo nem timestamp assume geolocalizado
        assertEquals(
            TipoVerificacaoCheckin.GEOLOCALIZADO,
            mapearTipoVerificacaoCheckin("verificado", checkinTipo = null, checkinConfirmadoEm = null),
        )
        // Pendente
        assertEquals(
            TipoVerificacaoCheckin.MANUAL_PENDENTE,
            mapearTipoVerificacaoCheckin("pendente", checkinTipo = "manual"),
        )
        // Não verificado
        assertEquals(
            TipoVerificacaoCheckin.NAO_VERIFICADO,
            mapearTipoVerificacaoCheckin("nao_verificado", checkinTipo = "manual"),
        )
        // Desconhecido cai no conservador
        assertEquals(
            TipoVerificacaoCheckin.NAO_VERIFICADO,
            mapearTipoVerificacaoCheckin("desconhecido_xyz"),
        )
    }

    /**
     * O servidor devolve os instantes com `+00:00` (Postgres). No Android 9 a 11 `Instant.parse` não lê
     * esse formato e derrubava Meus turnos; a leitura passa por `instanteDoServidor`. No Java 17 dos
     * testes os dois leem: a prova do defeito é em aparelho API 28 a 30.
     */
    @Test
    fun `turno com datas em mais zero zero do servidor mapeia inicio fim e horario de Brasilia`() {
        val base = criarTurnoDto()
        val dto = base.copy(
            vaga = base.vaga.copy(
                inicioEm = "2026-11-01T21:00:00+00:00",
                fimEm = "2026-11-02T03:00:00+00:00",
            ),
        )

        val item = dto.paraItem()

        assertEquals(java.time.Instant.parse("2026-11-01T21:00:00Z"), item.inicio)
        assertEquals(java.time.Instant.parse("2026-11-02T03:00:00Z"), item.fim)
        // v1SJQkm7: o fim (00:00 do dia 2 em Brasília) passa da meia-noite e leva o dia.
        assertEquals("01/11 18:00 – 02/11 00:00", item.dataHorarioFormatado)
    }

    /** C0-7: sem o ponto da vaga, o check-in não mede a distância e sempre vira manual. */
    @Test
    fun `o ponto da vaga chega ao item do turno para o checkin medir a distancia`() {
        val semPonto = criarTurnoDto()
        val comPonto = semPonto.copy(vaga = semPonto.vaga.copy(ponto = CoordenadaDto(latitude = -15.7942, longitude = -47.8822)))

        assertEquals(Coordenada(latitude = -15.7942, longitude = -47.8822), comPonto.paraItem().pontoDaVaga)
        assertNull(semPonto.paraItem().pontoDaVaga)
    }

    // ---- v1SJQkm7 (item 235): início e fim no fuso de São Paulo, com o dia do fim quando passa da meia-noite ----

    private fun comHorario(inicioEm: String, fimEm: String): TurnoDto {
        val base = criarTurnoDto()
        return base.copy(vaga = base.vaga.copy(inicioEm = inicioEm, fimEm = fimEm))
    }

    @Test
    fun `turno de 22h a 2h de Sao Paulo mostra os dois dias, com o aparelho em UTC`() {
        val original = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
            // 22:00 do dia 20 em São Paulo é 01:00Z do dia 21; 02:00 do dia 21 em São Paulo é 05:00Z.
            val item = comHorario("2026-11-21T01:00:00Z", "2026-11-21T05:00:00Z").paraItem()

            assertEquals("20/11 22:00 – 21/11 02:00", item.dataHorarioFormatado)
        } finally {
            java.util.TimeZone.setDefault(original)
        }
    }

    @Test
    fun `turno que termina no mesmo dia nao repete o dia no fim`() {
        val item = comHorario("2026-11-20T21:00:00Z", "2026-11-21T02:00:00Z").paraItem()

        assertEquals("20/11 18:00 – 23:00", item.dataHorarioFormatado)
    }

    @Test
    fun `sem fim legivel o cartao mostra so o inicio`() {
        val item = comHorario("2026-11-20T21:00:00Z", "nao-e-data").paraItem()

        assertNull(item.fim)
        assertEquals("20/11 18:00", item.dataHorarioFormatado)
    }

    // ---- 0KN99zCH (F8): cancelamento do turno do profissional (quem cancelou e se contou falta) ----

    @Test
    fun `turno cancelado mapeia quem cancelou e se contou falta sem repetir em reabertura_por_atraso`() {
        val base = criarTurnoDto().copy(estado = "cancelada")

        val peloProfissional = base.copy(
            cancelamento = br.com.frila.core.rede.CancelamentoDoTurnoDto("profissional", falta = true, canceladaEm = "2026-11-01T18:00:00Z"),
        ).paraItem()
        assertEquals("Você cancelou este turno.", peloProfissional.causaDoCancelamentoNaTela)
        assertEquals("Este cancelamento contou como falta.", peloProfissional.faltaNoCancelamentoNaTela)

        val pelaCasa = base.copy(
            cancelamento = br.com.frila.core.rede.CancelamentoDoTurnoDto("estabelecimento", falta = false, canceladaEm = "2026-11-01T18:00:00Z"),
        ).paraItem()
        assertEquals("O estabelecimento cancelou este turno.", pelaCasa.causaDoCancelamentoNaTela)
        assertEquals("Este cancelamento não contou como falta.", pelaCasa.faltaNoCancelamentoNaTela)

        val porAtraso = base.copy(
            cancelamento = br.com.frila.core.rede.CancelamentoDoTurnoDto("reabertura_por_atraso", falta = true, canceladaEm = "2026-11-01T21:20:00Z"),
        ).paraItem()
        assertEquals("O estabelecimento cancelou a sua participação neste turno por atraso. Isso conta como falta.", porAtraso.causaDoCancelamentoNaTela)
        assertNull(porAtraso.faltaNoCancelamentoNaTela)

        val semCheckin = base.copy(
            cancelamento = br.com.frila.core.rede.CancelamentoDoTurnoDto("no_show_sem_checkin", falta = true, canceladaEm = "2026-11-02T03:00:00Z"),
        ).paraItem()
        assertEquals("O turno terminou sem check-in.", semCheckin.causaDoCancelamentoNaTela)
        assertEquals("Este cancelamento contou como falta.", semCheckin.faltaNoCancelamentoNaTela)
    }
}
