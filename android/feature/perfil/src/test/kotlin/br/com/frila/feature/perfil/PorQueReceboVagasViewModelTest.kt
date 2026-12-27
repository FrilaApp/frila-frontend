package br.com.frila.feature.perfil

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.CriteriosDeNotificacaoDto
import br.com.frila.core.rede.EquipeDeConfiancaCriterioDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.JanelaDeDisponibilidadeDto
import br.com.frila.core.rede.ProtocoloDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testes unitários do [PorQueReceboVagasViewModel] (Item #34 da Paridade, Lote C).
 * Cobre todos os estados: carregando, conteúdo, vazio, semRede, erro e contestação já aberta.
 */
class PorQueReceboVagasViewModelTest {

    private val garcom = FuncaoDto(id = "f-garcom", nome = "Garçom", categoria = "Salão")
    private val cozinheiro = FuncaoDto(id = "f-cozinheiro", nome = "Cozinheiro", categoria = "Cozinha")
    private val janelaSegunda = JanelaDeDisponibilidadeDto(diaSemana = 1, inicio = "08:00", fim = "16:00")
    private val janelaSextaNoturna = JanelaDeDisponibilidadeDto(diaSemana = 5, inicio = "18:00", fim = "02:00")
    private val equipeBar = EquipeDeConfiancaCriterioDto(estabelecimentoId = "est-1", nome = "Bar do Zé")

    private fun criteriosExemplo(
        funcoes: List<FuncaoDto> = listOf(garcom, cozinheiro),
        janelas: List<JanelaDeDisponibilidadeDto> = listOf(janelaSegunda),
        distancia: Double = 15.0,
        equipes: List<EquipeDeConfiancaCriterioDto> = listOf(equipeBar),
        frequencia: Int = 30,
        contestacao: ProtocoloDto? = null,
    ) = CriteriosDeNotificacaoDto(
        funcoes = funcoes,
        disponibilidades = janelas,
        distanciaMaximaKm = distancia,
        equipesDeConfianca = equipes,
        notificacoesNoMaximoACadaMin = frequencia,
        contestacao = contestacao,
    )

    private fun erroApi(codigo: CodigoErroAPI, msg: String = "Erro") =
        ErroDaApi(codigo = codigo, codigoOriginal = codigo.name.lowercase(), detalhes = msg, mensagemCrua = msg)

    @Test
    fun `estado inicial eh carregando`() {
        val vm = PorQueReceboVagasViewModel(carregarCriterios = { criteriosExemplo() }, escopo = CoroutineScope(Dispatchers.Default))
        assertEquals(EstadoPorQueReceboVagas.Carregando, vm.estado.value)
    }

    @Test
    fun `carrega com sucesso e vai para estado conteudo`() = runBlocking {
        val vm = PorQueReceboVagasViewModel(carregarCriterios = { criteriosExemplo() }, escopo = this)
        vm.carregar().join()

        val estado = vm.estado.value
        assertTrue(estado is EstadoPorQueReceboVagas.Conteudo)
        val conteudo = estado as EstadoPorQueReceboVagas.Conteudo
        assertEquals(2, conteudo.criterios.funcoes.size)
        assertEquals(1, conteudo.criterios.disponibilidades.size)
        assertEquals(15.0, conteudo.criterios.distanciaMaximaKm, 0.001)
        assertEquals(1, conteudo.criterios.equipesDeConfianca.size)
        assertFalse(conteudo.contestacaoJaAberta)
        assertNull(conteudo.protocolo)
    }

    @Test
    fun `criterios vazios vai para estado vazio`() = runBlocking {
        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = {
                CriteriosDeNotificacaoDto(
                    funcoes = emptyList(),
                    disponibilidades = emptyList(),
                    equipesDeConfianca = emptyList(),
                )
            },
            escopo = this,
        )
        vm.carregar().join()
        assertEquals(EstadoPorQueReceboVagas.Vazio, vm.estado.value)
    }

    @Test
    fun `erro 404 nao encontrado vai para estado vazio`() = runBlocking {
        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = { throw erroApi(CodigoErroAPI.NAO_ENCONTRADO, "Sem perfil") },
            escopo = this,
        )
        vm.carregar().join()
        assertEquals(EstadoPorQueReceboVagas.Vazio, vm.estado.value)
    }

    @Test
    fun `erro sem rede vai para estado semRede`() = runBlocking {
        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = { throw erroApi(CodigoErroAPI.SEM_REDE, "Offline") },
            escopo = this,
        )
        vm.carregar().join()
        assertEquals(EstadoPorQueReceboVagas.SemRede, vm.estado.value)
    }

    @Test
    fun `erro inesperado vai para estado erro`() = runBlocking {
        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = { throw erroApi(CodigoErroAPI.SEM_PERMISSAO, "Falha interna") },
            escopo = this,
        )
        vm.carregar().join()
        assertTrue(vm.estado.value is EstadoPorQueReceboVagas.Erro)
        val erro = vm.estado.value as EstadoPorQueReceboVagas.Erro
        // Como o iOS (`.erro` sem mensagem): o `details` e a mensagem da recusa nunca vão para a tela.
        assertEquals(null, erro.mensagem)
    }

    @Test
    fun `403 com details conta_suspensa vira erro sem mensagem`() = runBlocking {
        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = { throw ErroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", "conta_suspensa", "permission denied") },
            escopo = this,
        )
        vm.carregar().join()
        assertEquals(EstadoPorQueReceboVagas.Erro(), vm.estado.value)
    }

    @Test
    fun `contestacao ja aberta preenche protocolo e sinaliza contestacaoJaAberta`() = runBlocking {
        val protocoloDto = ProtocoloDto(
            ocorrenciaId = "12345678-abcd-ef01-2345-6789abcdef01",
            tipo = "revisao_despacho",
            criadaEm = "2026-11-20T10:00:00Z",
            prazoRespostaAte = "2026-11-27T18:00:00Z",
        )
        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = { criteriosExemplo(contestacao = protocoloDto) },
            escopo = this,
        )
        vm.carregar().join()

        val estado = vm.estado.value
        assertTrue(estado is EstadoPorQueReceboVagas.Conteudo)
        val conteudo = estado as EstadoPorQueReceboVagas.Conteudo
        assertTrue(conteudo.contestacaoJaAberta)
        assertNotNull(conteudo.protocolo)
        assertEquals("12345678", conteudo.protocolo?.numero)
        assertEquals("20/11/2026", conteudo.protocolo?.enviadoEm)
        assertEquals("27/11/2026", conteudo.protocolo?.prazoRespostaAte)
    }

    @Test
    fun `formatador de janela de disponibilidade formata diurna e noturna`() {
        val descDiurna = PorQueReceboVagasViewModel.descricaoJanela(janelaSegunda)
        assertEquals("Segunda-feira: 08:00 às 16:00", descDiurna)

        val descNoturna = PorQueReceboVagasViewModel.descricaoJanela(janelaSextaNoturna)
        assertEquals("Sexta-feira: 18:00 às 02:00 (até o dia seguinte)", descNoturna)
    }

    @Test
    fun `formatador de distancia formata inteiro e decimal`() {
        assertEquals("15", PorQueReceboVagasViewModel.descricaoDistancia(15.0))
        assertEquals("12,5", PorQueReceboVagasViewModel.descricaoDistancia(12.5))
    }

    @Test
    fun `sair da equipe com sucesso remove a casa e exibe aviso informativo`() = runBlocking {
        val chamadas = mutableListOf<String>()
        val equipeCafe = EquipeDeConfiancaCriterioDto(estabelecimentoId = "est-2", nome = "Café Central")
        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = { criteriosExemplo(equipes = listOf(equipeBar, equipeCafe)) },
            sairDaEquipe = { chamadas.add(it) },
            escopo = this,
        )
        vm.carregar().join()

        vm.sairDaEquipe(equipeBar).join()

        assertEquals(listOf("est-1"), chamadas)
        val conteudo = vm.estado.value as EstadoPorQueReceboVagas.Conteudo
        assertEquals(listOf(equipeCafe), conteudo.criterios.equipesDeConfianca)
        assertNull(conteudo.saindoDaEquipeId)
        assertEquals(PorQueReceboVagasViewModel.MENSAGEM_SAIU_DA_EQUIPE, conteudo.avisoDaEquipe)
        assertNull(conteudo.erroDaEquipe)
    }

    @Test
    fun `sair da unica equipe sem funcoes nem horarios transita para estado vazio`() = runBlocking {
        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = {
                criteriosExemplo(
                    funcoes = emptyList(),
                    janelas = emptyList(),
                    equipes = listOf(equipeBar),
                )
            },
            sairDaEquipe = {},
            escopo = this,
        )
        vm.carregar().join()

        vm.sairDaEquipe(equipeBar).join()

        assertEquals(EstadoPorQueReceboVagas.Vazio, vm.estado.value)
    }

    @Test
    fun `sair da equipe com 422 estabelecimento_id remove casa, mostra aviso e rele criterios`() = runBlocking {
        val equipeCafe = EquipeDeConfiancaCriterioDto(estabelecimentoId = "est-2", nome = "Café Central")
        var leituras = 0
        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = {
                leituras++
                if (leituras == 1) {
                    criteriosExemplo(equipes = listOf(equipeBar, equipeCafe))
                } else {
                    criteriosExemplo(equipes = listOf(equipeCafe))
                }
            },
            sairDaEquipe = {
                throw ErroDaApi(
                    codigo = CodigoErroAPI.CAMPO_INVALIDO,
                    codigoOriginal = "campo_invalido",
                    detalhes = "estabelecimento_id",
                    mensagemCrua = "not in team",
                )
            },
            escopo = this,
        )
        vm.carregar().join()

        vm.sairDaEquipe(equipeBar).join()

        assertEquals(2, leituras)
        val conteudo = vm.estado.value as EstadoPorQueReceboVagas.Conteudo
        assertEquals(listOf(equipeCafe), conteudo.criterios.equipesDeConfianca)
        assertNull(conteudo.saindoDaEquipeId)
        assertEquals(PorQueReceboVagasViewModel.MENSAGEM_NAO_ESTA_NA_EQUIPE, conteudo.avisoDaEquipe)
        assertNull(conteudo.erroDaEquipe)
    }

    @Test
    fun `sair da equipe com 422 estabelecimento_id mantem aviso se releitura falhar`() = runBlocking {
        var leituras = 0
        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = {
                leituras++
                if (leituras == 1) criteriosExemplo(equipes = listOf(equipeBar))
                else throw erroApi(CodigoErroAPI.SEM_REDE, "Offline")
            },
            sairDaEquipe = {
                throw ErroDaApi(CodigoErroAPI.CAMPO_INVALIDO, "campo_invalido", "estabelecimento_id", "raw")
            },
            escopo = this,
        )
        vm.carregar().join()

        vm.sairDaEquipe(equipeBar).join()

        val conteudo = vm.estado.value as EstadoPorQueReceboVagas.Conteudo
        assertTrue(conteudo.criterios.equipesDeConfianca.isEmpty())
        assertNull(conteudo.saindoDaEquipeId)
        assertEquals(PorQueReceboVagasViewModel.MENSAGEM_NAO_ESTA_NA_EQUIPE, conteudo.avisoDaEquipe)
        assertNull(conteudo.erroDaEquipe)
    }

    @Test
    fun `erros ao sair da equipe preservam a casa e mapeiam mensagem sem vazar detalhes crus`() = runBlocking {
        val casos = listOf(
            ErroDaApi(CodigoErroAPI.CONTA_SUSPENSA, "conta_suspensa", "motivo_cru", "raw") to PorQueReceboVagasViewModel.MENSAGEM_SAIR_CONTA_SUSPENSA,
            ErroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", "conta_suspensa", "raw") to PorQueReceboVagasViewModel.MENSAGEM_SAIR_CONTA_SUSPENSA,
            ErroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", "apenas_profissional", "raw") to PorQueReceboVagasViewModel.MENSAGEM_SAIR_SO_PROFISSIONAL,
            ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", "socket_timeout", "raw") to PorQueReceboVagasViewModel.MENSAGEM_SAIR_SEM_REDE,
            ErroDaApi(CodigoErroAPI.RESPOSTA_INVALIDA, "resposta_invalida", "stack_trace", "raw") to PorQueReceboVagasViewModel.MENSAGEM_ERRO_AO_SAIR,
        )

        for ((erro, esperado) in casos) {
            val vm = PorQueReceboVagasViewModel(
                carregarCriterios = { criteriosExemplo(equipes = listOf(equipeBar)) },
                sairDaEquipe = { throw erro },
                escopo = this,
            )
            vm.carregar().join()
            vm.sairDaEquipe(equipeBar).join()

            val conteudo = vm.estado.value as EstadoPorQueReceboVagas.Conteudo
            assertEquals(listOf(equipeBar), conteudo.criterios.equipesDeConfianca)
            assertNull(conteudo.saindoDaEquipeId)
            assertNull(conteudo.avisoDaEquipe)
            assertEquals(esperado, conteudo.erroDaEquipe)
        }
    }

    @Test
    fun `enquanto uma saida esta em andamento segunda chamada a sairDaEquipe e ignorada`() = runBlocking {
        val equipeCafe = EquipeDeConfiancaCriterioDto(estabelecimentoId = "est-2", nome = "Café Central")
        val iniciou = CompletableDeferred<Unit>()
        val liberar = CompletableDeferred<Unit>()
        val chamadas = mutableListOf<String>()
        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = { criteriosExemplo(equipes = listOf(equipeBar, equipeCafe)) },
            sairDaEquipe = { id ->
                chamadas.add(id)
                iniciou.complete(Unit)
                liberar.await()
            },
            escopo = this,
        )
        vm.carregar().join()

        val primeira = vm.sairDaEquipe(equipeBar)
        iniciou.await()
        assertEquals("est-1", (vm.estado.value as EstadoPorQueReceboVagas.Conteudo).saindoDaEquipeId)

        val segunda = vm.sairDaEquipe(equipeCafe)
        segunda.join()
        assertEquals(listOf("est-1"), chamadas)

        liberar.complete(Unit)
        primeira.join()

        val conteudo = vm.estado.value as EstadoPorQueReceboVagas.Conteudo
        assertEquals(listOf(equipeCafe), conteudo.criterios.equipesDeConfianca)
        assertNull(conteudo.saindoDaEquipeId)
    }

    @Test
    fun `reload durante saida preserva trava, impede duplicacao e exibe erro quando primeira saida falha`() = runBlocking {
        val equipeCafe = EquipeDeConfiancaCriterioDto(estabelecimentoId = "est-2", nome = "Café Central")
        val iniciouSaida = CompletableDeferred<Unit>()
        val concluirSaida = CompletableDeferred<Unit>()
        val iniciouRecarga = CompletableDeferred<Unit>()
        val liberarRecarga = CompletableDeferred<Unit>()
        val chamadasSaida = mutableListOf<String>()
        var leituras = 0

        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = {
                leituras++
                if (leituras == 2) {
                    iniciouRecarga.complete(Unit)
                    liberarRecarga.await()
                }
                criteriosExemplo(equipes = listOf(equipeBar, equipeCafe))
            },
            sairDaEquipe = { id ->
                chamadasSaida.add(id)
                iniciouSaida.complete(Unit)
                concluirSaida.await()
                throw erroApi(CodigoErroAPI.SEM_REDE, "Offline")
            },
            escopo = this,
        )
        vm.carregar().join()

        val primeiraSaida = vm.sairDaEquipe(equipeBar)
        iniciouSaida.await()

        // Simula remount/reload enquanto a saída ainda está em andamento.
        val recarga = vm.carregar()
        iniciouRecarga.await()
        assertEquals(EstadoPorQueReceboVagas.Carregando, vm.estado.value)

        liberarRecarga.complete(Unit)
        recarga.join()

        // Mesmo após o reload terminar, a trava da saída pendente continua ativa e bloqueia uma segunda saída.
        val aposRecarga = vm.estado.value as EstadoPorQueReceboVagas.Conteudo
        assertEquals("est-1", aposRecarga.saindoDaEquipeId)
        vm.sairDaEquipe(equipeCafe).join()
        assertEquals(listOf("est-1"), chamadasSaida)

        // Quando a primeira saída falha, o erro aparece e a trava é liberada.
        concluirSaida.complete(Unit)
        primeiraSaida.join()

        val final = vm.estado.value as EstadoPorQueReceboVagas.Conteudo
        assertNull(final.saindoDaEquipeId)
        assertEquals(PorQueReceboVagasViewModel.MENSAGEM_SAIR_SEM_REDE, final.erroDaEquipe)
        assertEquals(listOf(equipeBar, equipeCafe), final.criterios.equipesDeConfianca)
    }

    @Test
    fun `erro da saida ocorrido durante carregar suspenso nao e descartado quando releitura termina`() = runBlocking {
        val iniciouSaida = CompletableDeferred<Unit>()
        val concluirSaida = CompletableDeferred<Unit>()
        val iniciouRecarga = CompletableDeferred<Unit>()
        val liberarRecarga = CompletableDeferred<Unit>()
        var leituras = 0

        val vm = PorQueReceboVagasViewModel(
            carregarCriterios = {
                leituras++
                if (leituras == 2) {
                    iniciouRecarga.complete(Unit)
                    liberarRecarga.await()
                }
                criteriosExemplo(equipes = listOf(equipeBar))
            },
            sairDaEquipe = {
                iniciouSaida.complete(Unit)
                concluirSaida.await()
                throw erroApi(CodigoErroAPI.SEM_REDE, "Offline")
            },
            escopo = this,
        )
        vm.carregar().join()

        val primeiraSaida = vm.sairDaEquipe(equipeBar)
        iniciouSaida.await()

        val recarga = vm.carregar()
        iniciouRecarga.await()
        assertEquals(EstadoPorQueReceboVagas.Carregando, vm.estado.value)

        // A saída falha enquanto a tela ainda está em Carregando.
        concluirSaida.complete(Unit)
        primeiraSaida.join()
        assertEquals(EstadoPorQueReceboVagas.Carregando, vm.estado.value)

        // Quando a releitura termina, o erro da saída aparece em Conteudo e não foi descartado.
        liberarRecarga.complete(Unit)
        recarga.join()

        val aposRecarga = vm.estado.value as EstadoPorQueReceboVagas.Conteudo
        assertNull(aposRecarga.saindoDaEquipeId)
        assertEquals(PorQueReceboVagasViewModel.MENSAGEM_SAIR_SEM_REDE, aposRecarga.erroDaEquipe)
        assertEquals(listOf(equipeBar), aposRecarga.criterios.equipesDeConfianca)

        // Um reload posterior (sem saída pendente) limpa o erro anterior.
        vm.carregar().join()
        val limpo = vm.estado.value as EstadoPorQueReceboVagas.Conteudo
        assertNull(limpo.erroDaEquipe)
    }
}
