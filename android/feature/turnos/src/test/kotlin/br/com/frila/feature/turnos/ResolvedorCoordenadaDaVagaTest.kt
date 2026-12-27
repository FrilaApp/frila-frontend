package br.com.frila.feature.turnos

import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.TurnoDto
import br.com.frila.core.rede.VagaResumoDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * RN06 (Uu04zAt4): `TurnoDto.vaga` (`VagaResumoDto`) nunca traz coordenada (MEDIDO em
 * `Dtos.kt` — só `local`/`regiao_administrativa` em texto). Este resolvedor infere uma
 * coordenada aproximada via `GeocodificadorDfOffline`, sem chamada de rede.
 *
 * MEDIDO (Shisui, PR #598, bloqueante): o centroide de Região Administrativa isolado coloca o
 * círculo de 500m a 3-6 km do estabelecimento real (ex.: Asa Norte a 3.776m do centroide "Plano
 * Piloto"). Por isso o polo urbano (granularidade de bairro) tem prioridade sobre a RA inteira.
 */
class ResolvedorCoordenadaDaVagaTest {

    private fun turnoComVaga(
        local: String,
        regiaoAdministrativa: String,
        ponto: CoordenadaDto? = null,
    ) = TurnoDto(
        id = "turno-1",
        posicaoId = "posicao-1",
        vaga = VagaResumoDto(
            id = "vaga-1",
            funcao = "garçom",
            local = local,
            regiaoAdministrativa = regiaoAdministrativa,
            inicioEm = "2026-11-01T20:30:00Z",
            fimEm = "2026-11-02T03:00:00Z",
            valorCentavos = 16_000,
            ponto = ponto,
        ),
        contraparte = PerfilPublicoDto(
            id = "e1",
            tipo = "estabelecimento",
            nome = "Bar do Zé",
            reputacao = ReputacaoDto(positivas = 1, total = 1, turnosConsiderados = 1, turnosRealizados = 1),
        ),
        contatoVisivelAte = "2026-11-02T03:00:00Z",
        verificacao = "pendente",
        valorAcordadoCentavos = 16_000,
        podeAvaliar = false,
        estado = "confirmada",
    )

    @Test
    fun `resolve coordenada pelo polo urbano quando o texto do local casa um bairro`() {
        // "regiaoAdministrativa" propositalmente diferente, para provar que o polo (granularidade
        // fina) tem prioridade sobre o centroide da RA inteira (granularidade grosseira).
        val turno = turnoComVaga(local = "SQN 108, Asa Norte", regiaoAdministrativa = "Gama")
        val resolvida = ResolvedorCoordenadaDaVaga.resolver(turno)
        assertEquals(-15.7600, resolvida?.coordenada?.latitude)
        assertEquals(-47.8850, resolvida?.coordenada?.longitude)
        assertEquals("Asa Norte", resolvida?.rotulo)
    }

    @Test
    fun `polo so casa como palavra inteira, nao dentro de outra palavra`() {
        // "Gamarra" contem "gama"; sem a fronteira de palavra o polo Gama venceria a regiao Ceilandia.
        val resolvida = ResolvedorCoordenadaDaVaga.resolver(turnoComVaga(local = "Rua Gamarra 10", regiaoAdministrativa = "Ceilândia"))
        assertEquals("Ceilândia", resolvida?.rotulo)
    }

    @Test
    fun `polo casa sem acento e sem diferenca de caixa`() {
        listOf("Aguas Claras", "ÁGUAS CLARAS", "rua 12, aguas claras").forEach { local ->
            val resolvida = ResolvedorCoordenadaDaVaga.resolver(turnoComVaga(local = local, regiaoAdministrativa = "Gama"))
            assertEquals("Águas Claras", resolvida?.rotulo, local)
            assertEquals(-15.8397, resolvida?.coordenada?.latitude, local)
            assertEquals(-48.0264, resolvida?.coordenada?.longitude, local)
        }
        assertEquals("Asa Norte", ResolvedorCoordenadaDaVaga.resolver(turnoComVaga(local = "SQN 108 ASA NORTE", regiaoAdministrativa = "Gama"))?.rotulo)
    }

    @Test
    fun `quando dois polos casam o nome mais longo vence`() {
        // "Guará I" vem antes de "Samambaia Norte" na lista e e mais curto: so o nome mais longo escolhe o segundo.
        val resolvida = ResolvedorCoordenadaDaVaga.resolver(turnoComVaga(local = "Guará I e Samambaia Norte", regiaoAdministrativa = "Gama"))
        assertEquals("Samambaia Norte", resolvida?.rotulo)
        assertEquals(-15.8650, resolvida?.coordenada?.latitude)
        assertEquals(-48.0850, resolvida?.coordenada?.longitude)
        // "Asa Sul" (7) contra "Gama" (4): o curto vem depois na lista, entao ordem crescente escolheria Gama.
        assertEquals("Asa Sul", ResolvedorCoordenadaDaVaga.resolver(turnoComVaga(local = "Asa Sul, perto do Gama", regiaoAdministrativa = "Gama"))?.rotulo)
    }

    @Test
    fun `cai para o centroide da regiao administrativa quando nenhum polo urbano casa`() {
        val turno = turnoComVaga(local = "endereço sem bairro reconhecivel", regiaoAdministrativa = "Gama")
        val resolvida = ResolvedorCoordenadaDaVaga.resolver(turno)
        assertEquals(-16.016667, resolvida?.coordenada?.latitude)
        assertEquals(-48.066667, resolvida?.coordenada?.longitude)
        assertEquals("Gama", resolvida?.rotulo)
    }

    @Test
    fun `SCIA, como o servidor escreve, e a mesma regiao que o app chama de SCIA e Estrutural`() {
        val turno = turnoComVaga(local = "Quadra 2, lote 5", regiaoAdministrativa = "SCIA")
        val resolvida = ResolvedorCoordenadaDaVaga.resolver(turno)
        assertEquals("SCIA / Estrutural", resolvida?.rotulo)
        assertEquals(-15.783333, resolvida?.coordenada?.latitude)
    }

    @Test
    fun `degrada graciosamente para null quando nada casa`() {
        val turno = turnoComVaga(local = "endereço sem bairro reconhecivel", regiaoAdministrativa = "regiao inexistente")
        assertNull(ResolvedorCoordenadaDaVaga.resolver(turno))
    }

    @Test
    fun `resolve para coordenada exata da vaga quando ponto esta presente, tendo prioridade sobre polo e regiao`() {
        val pontoExato = CoordenadaDto(latitude = -15.7500, longitude = -47.8900)
        val turno = turnoComVaga(
            local = "SQN 108, Asa Norte",
            regiaoAdministrativa = "Gama",
            ponto = pontoExato,
        )
        val resolvida = ResolvedorCoordenadaDaVaga.resolver(turno)
        assertEquals(-15.7500, resolvida?.coordenada?.latitude)
        assertEquals(-47.8900, resolvida?.coordenada?.longitude)
        assertEquals("SQN 108, Asa Norte", resolvida?.rotulo)
    }

    @Test
    fun `quando ponto e nulo preserva resolucao anterior por polo urbano`() {
        val turno = turnoComVaga(
            local = "SQN 108, Asa Norte",
            regiaoAdministrativa = "Gama",
            ponto = null,
        )
        val resolvida = ResolvedorCoordenadaDaVaga.resolver(turno)
        assertEquals(-15.7600, resolvida?.coordenada?.latitude)
        assertEquals(-47.8850, resolvida?.coordenada?.longitude)
        assertEquals("Asa Norte", resolvida?.rotulo)
    }
}
