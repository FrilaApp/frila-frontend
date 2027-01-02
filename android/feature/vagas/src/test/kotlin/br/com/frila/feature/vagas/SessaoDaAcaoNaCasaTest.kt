package br.com.frila.feature.vagas

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.InclusosDto
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.rede.VagaDto
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaResumoDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.vagas.candidatos.CandidatosDaVagaViewModel
import br.com.frila.feature.vagas.candidatos.FalhaDaEscolha
import br.com.frila.feature.vagas.candidaturas.RetirarCandidaturaViewModel
import br.com.frila.feature.vagas.detalhe.DetalheVagaViewModel
import br.com.frila.feature.vagas.detalhe.StatusCandidatura
import br.com.frila.feature.vagas.detalhe.vagaDoServidor
import br.com.frila.feature.vagas.escala.ErroGlobalEscala
import br.com.frila.feature.vagas.escala.EscalaDeEventoViewModel
import br.com.frila.feature.vagas.painel.AvisoDaPresenca
import br.com.frila.feature.vagas.painel.MinhasVagasViewModel
import br.com.frila.feature.vagas.painel.RepublicarPosicoesRestantesViewModel
import br.com.frila.feature.vagas.publicacao.EstabelecimentoDaVaga
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Cada ação usa a sessão de quem a pediu. */
class SessaoDaAcaoNaCasaTest {

    private val doToque = SessaoDaAcao("conta-a", "s1")
    private val armazenamento = ArmazenamentoDeSessaoEmMemoria()

    private fun guardar(sessao: String) {
        val corpo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"conta-a","session_id":"$sessao"}""".toByteArray())
        armazenamento.salvarSessao(Sessao("cabecalho.$corpo.assinatura-sintetica", "renovacao-$sessao", "bearer", 3600))
    }

    private val enviados = CopyOnWriteArrayList<String>()
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val escopo = CoroutineScope(Dispatchers.Unconfined)
    private val agora: Instant = Instant.parse("2026-11-10T15:00:00Z")

    private suspend fun esperar(envio: Job) = withTimeout(5_000) { envio.join() }

    private val ana = PerfilPublicoDto("pro-1", "profissional", "Ana", null, ReputacaoDto(1, 1, null, 1, 1))

    private val painel = PainelDto(
        estabelecimentoId = "est-1",
        checkinsPendentes = listOf("t1"),
        vagas = listOf(
            VagaNoPainelDto(
                vaga = VagaResumoDto("v1", "Garçom", "SQN 108", "Asa Norte", "2026-11-12T21:00:00Z", "2026-11-13T03:00:00Z", 16_000),
                modo = "urgencia", estado = "publicada", oculta = false, alertaVagaVazia = false, candidatosPendentes = 0,
                posicoes = listOf(
                    PosicaoNoPainelDto(id = "p1", estado = "aberta", emAtraso = false),
                    PosicaoNoPainelDto(id = "p2", estado = "confirmada", turnoId = "t1", profissional = ana, emAtraso = false),
                ),
                posicoesAbertas = 1,
            ),
        ),
    )

    private val candidatos = """[{"candidatura_id":"c1","criada_em":"2026-11-10T12:00:00Z","da_equipe":false,
        "profissional":{"id":"pro-1","tipo":"profissional","nome":"Ana","funcoes":["garçom"],
        "reputacao":{"positivas":1,"total":1,"turnos_considerados":1,"turnos_realizados":1}}}]"""

    private val candidaturaRetirada = """{"id":"c1","estado":"retirada","vaga":{"id":"v1","funcao":"Garçom","local":"SQN 108",
        "regiao_administrativa":"Asa Norte","inicio_em":"2026-11-12T21:00:00Z","fim_em":"2026-11-13T03:00:00Z","valor_centavos":16000},
        "estabelecimento":{"id":"e1","tipo":"estabelecimento","nome":"Casa sintética","reputacao":{"positivas":1,"total":1,"turnos_considerados":1,"turnos_realizados":1}},
        "criada_em":"2026-11-10T12:00:00Z"}"""

    private val cliente = ClienteSupabase(
        "https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento,
        engine = MockEngine { pedido ->
            val corpo = when (val operacao = pedido.url.encodedPath.substringAfterLast('/')) {
                "funcao" -> """[{"id":"f1","nome":"Garçom","categoria":"Salão"}]"""
                "detalhe_vaga" -> ClienteSupabase.jsonFrila.encodeToString(VagaDto.serializer(), vagaDoServidor())
                "candidatos_da_vaga" -> candidatos
                "painel_estabelecimento" -> ClienteSupabase.jsonFrila.encodeToString(PainelDto.serializer(), painel)
                else -> {
                    enviados += operacao
                    when (operacao) {
                        "publicar_escala" -> """{"evento_id":"ev1","vagas":[{"vaga_id":"v1","posicoes":["p1"]}]}"""
                        "republicar_posicoes_restantes" -> """{"vaga_id":"nova","posicoes":["p1"]}"""
                        "escolher_candidato" -> """{"estado":"confirmada","posicao_id":"p1","turno_id":"t1"}"""
                        "confirmar_checkin_manual" -> """{"turno_id":"t1","tipo":"manual","verificacao":"verificado","registrado_em":"2026-11-12T21:05:00Z"}"""
                        "parar_de_procurar" -> """{"vaga_id":"v1","estado":"publicada","busca_encerrada_em":"2026-11-10T15:00:00Z"}"""
                        "retirar_candidatura" -> candidaturaRetirada
                        else -> "{}"
                    }
                }
            }
            respond(corpo, HttpStatusCode.OK, json)
        },
    )

    private val vagas = ServicoVagas(cliente)
    private val turnos = ServicoTurnos(cliente)

    @Test
    fun `a escala usa a sessao de quem a pediu`() = runBlocking<Unit> {
        guardar("s1")
        val tela = EscalaDeEventoViewModel(
            estabelecimento = EstabelecimentoDaVaga("est-1", "Endereço sintético", "Plano Piloto", CoordenadaDto(-15.79, -47.88)),
            buscarFuncoes = vagas::listarFuncoes,
            enviarEscala = vagas::publicarEscala,
            relogio = { agora },
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )
        esperar(tela.carregarFuncoes())
        tela.editarNome("Evento sintético")
        val item = tela.estado.value.itens.single().id
        tela.escolherFuncao(item, "f1")
        tela.editarValor(item, "180")
        tela.editarPosicoes(item, "4")
        tela.editarResponsavel(item, "Lia")
        guardar("s2")

        esperar(tela.publicar())

        assertEquals(ErroGlobalEscala.SEM_SESSAO, tela.estado.value.erro)
        assertNull(tela.estado.value.pendente)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.publicar())
        assertEquals(listOf("publicar_escala"), enviados.toList())
    }

    @Test
    fun `republicar as posicoes restantes usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = RepublicarPosicoesRestantesViewModel(
            vagaId = "v1",
            posicoesRestantes = 2,
            republicar = vagas::republicarPosicoesRestantes,
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )

        esperar(tela.executar()!!)

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.executar()!!)
        assertEquals(listOf("republicar_posicoes_restantes"), enviados.toList())
    }

    @Test
    fun `escolher o candidato usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s1")
        val tela = CandidatosDaVagaViewModel(
            vagaId = "v1",
            buscar = vagas::candidatosDaVaga,
            escolher = vagas::escolherCandidato,
            relogio = { agora },
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )
        esperar(tela.carregar())
        val candidato = tela.estado.value.candidatos.single()
        tela.pedirEscolha(candidato)
        guardar("s2")

        esperar(tela.confirmarEscolha())

        assertEquals(FalhaDaEscolha.SemSessao, tela.estado.value.falha)
        assertEquals(1, tela.estado.value.candidatos.size)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        tela.pedirEscolha(candidato)
        esperar(tela.confirmarEscolha())
        assertEquals(listOf("escolher_candidato"), enviados.toList())
    }

    private fun painelDaCasa(sessao: () -> SessaoDaAcao?) = MinhasVagasViewModel(
        estabelecimentoId = "est-1",
        buscarPainel = vagas::painelEstabelecimento,
        confirmarCheckin = turnos::confirmarCheckinManual,
        relogio = { agora },
        escopo = escopo,
        pararDeProcurar = vagas::pararDeProcurar,
        sessaoDaAcao = sessao,
    )

    @Test
    fun `confirmar a presenca no painel usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = painelDaCasa { doToque }
        esperar(tela.carregar())

        esperar(tela.confirmarPresenca("t1"))

        assertEquals(AvisoDaPresenca.SEM_SESSAO, tela.estado.value.avisoDaPresenca)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.confirmarPresenca("t1"))
        assertEquals(listOf("confirmar_checkin_manual"), enviados.toList())
    }

    @Test
    fun `a presenca confirmada no painel sai`() = runBlocking<Unit> {
        guardar("s1")
        val tela = painelDaCasa { null }
        esperar(tela.carregar())

        esperar(tela.confirmarPresenca("t1"))

        assertEquals(listOf("confirmar_checkin_manual"), enviados.toList())
        assertEquals(AvisoDaPresenca.CONFIRMADA, tela.estado.value.avisoDaPresenca)
    }

    @Test
    fun `parar de procurar usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = painelDaCasa { doToque }
        esperar(tela.carregar())
        tela.perguntarSeParaDeProcurar("v1")

        esperar(tela.confirmarPararDeProcurar()!!)

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.pararDeProcurar?.erro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.confirmarPararDeProcurar()!!)
        assertEquals(listOf("parar_de_procurar"), enviados.toList())
    }

    @Test
    fun `retirar a candidatura usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = RetirarCandidaturaViewModel(
            candidaturaId = "c1",
            retirar = vagas::retirarCandidatura,
            minhasCandidaturas = { emptyList() },
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )

        esperar(tela.retirar()!!)

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.falha)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.retirar()!!)
        assertEquals(listOf("retirar_candidatura"), enviados.toList())
    }

    @Test
    fun `retirar a candidatura na vaga usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = DetalheVagaViewModel(
            VagaAbertaDto(
                id = "v1",
                funcao = FuncaoDto("f1", "Garçom", "Salão"),
                estabelecimento = PerfilPublicoDto("e1", "estabelecimento", "Casa sintética", null, ReputacaoDto(1, 1, null, 1, 1)),
                inicioEm = "2026-12-01T21:00:00Z",
                fimEm = "2026-12-02T03:00:00Z",
                local = "SQN 108",
                regiaoAdministrativa = "Asa Norte",
                distanciaKm = 4.2,
                valorCentavos = 16_000,
                posicoesAbertas = 2,
                inclusos = InclusosDto(incluiRefeicao = true, incluiTransporte = false, exigeMaterialProprio = false),
                modo = "selecao",
            ),
            vagas,
            detalhe = vagaDoServidor(),
            escopo = escopo,
            buscarTurnoConfirmado = { null },
            buscarCandidaturaPendente = { "c1" },
            sessaoDaAcao = { doToque },
        )
        withTimeout(5_000) { while (tela.estado.value.statusCandidatura != StatusCandidatura.PENDENTE) kotlinx.coroutines.delay(5) }

        esperar(tela.retirarCandidatura())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.mensagem)
        assertNotNull(tela.estado.value.candidaturaPendenteId)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.retirarCandidatura())
        assertEquals(listOf("retirar_candidatura"), enviados.toList())
    }
}
