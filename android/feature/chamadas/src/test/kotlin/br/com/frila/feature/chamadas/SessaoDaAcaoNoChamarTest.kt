package br.com.frila.feature.chamadas

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.ServicoChamadaDireta
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaResumoDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.chamadas.casa.AcompanharChamadasViewModel
import br.com.frila.feature.chamadas.casa.BuscaDeProfissionaisViewModel
import br.com.frila.feature.chamadas.casa.ChamadaDiretaViewModel
import br.com.frila.feature.chamadas.casa.ChamarOutraPessoaViewModel
import br.com.frila.feature.chamadas.casa.ResultadoDaChamadaDaBusca
import br.com.frila.feature.chamadas.casa.TrabalhoDaChamada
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
import org.junit.jupiter.api.Test

/** Cada ação usa a sessão de quem a pediu. */
class SessaoDaAcaoNoChamarTest {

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
    private val agora: Instant = Instant.parse("2026-11-16T15:00:00Z")
    private var aoReceber: () -> Unit = {}

    private suspend fun esperar(envio: Job) = withTimeout(5_000) { envio.join() }

    private val casa = "11111111-1111-1111-1111-111111111111"
    private val garcom = "33333333-3333-3333-3333-333333333333"
    private val reputacao = """{"positivas":3,"total":4,"turnos_considerados":4,"turnos_realizados":4}"""
    private val funcao = """{"id":"$garcom","nome":"Garçom","categoria":"salao"}"""

    private fun cartao(id: String) =
        """{"id":"$id","nome":"Pessoa $id","servico":{"funcao":$funcao,"unidade":"diaria","valor_centavos":15000,"horas_incluidas":8},"regioes":[],"atende_todo_df":true,"distancia_faixa":"ate_5_km","reputacao":$reputacao}"""

    private val chamadaJson =
        """{"id":"c1","vaga_id":"v1","profissional_id":"a","estabelecimento_id":"$casa","estado":"aberta","expira_em":"2026-11-17T12:00:00Z","criada_em":"2026-11-16T15:00:00Z"}"""

    private var estadoDaChamada = "aberta"

    private fun resumoJson() =
        """{"id":"c1","vaga_id":"v1","profissional_id":"a","estabelecimento_id":"$casa","estado":"$estadoDaChamada","expira_em":"2026-11-17T12:00:00Z","criada_em":"2026-11-16T15:00:00Z","funcao":$funcao,"inicio_em":"2026-11-20T22:00:00Z","fim_em":"2026-11-21T02:00:00Z","valor_centavos":18000,"outra_parte":{"id":"a","tipo":"profissional","nome":"Ana","reputacao":$reputacao}}"""

    private val cliente = ClienteSupabase(
        "https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento,
        engine = MockEngine { pedido ->
            val corpo = when (val operacao = pedido.url.encodedPath.substringAfterLast('/')) {
                "meu_estabelecimento" -> """{"id":"$casa","nome":"Casa sintética","tipo":"pj","endereco":"Endereço sintético","regiao_administrativa":"Plano Piloto","ponto":{"latitude":-15.79,"longitude":-47.88},"papel":"administrador"}"""
                "funcao" -> "[$funcao]"
                "buscar_profissionais" -> """{"itens":[${cartao("a")},${cartao("b")}],"proximo_cursor":null}"""
                "minhas_chamadas" -> """{"itens":[${resumoJson()}],"proximo_cursor":null}"""
                else -> {
                    enviados += operacao
                    aoReceber()
                    if (operacao == "publicar_a_partir_da_chamada") """{"vaga_id":"nova","posicoes":["p1"]}""" else chamadaJson
                }
            }
            respond(corpo, HttpStatusCode.OK, json)
        },
    )

    private val chamadas = ServicoChamadaDireta(cliente)

    @Test
    fun `a chamada direta usa a sessao de quem a pediu`() = runBlocking<Unit> {
        guardar("s1")
        val tela = ChamadaDiretaViewModel(
            profissionalId = "a",
            estabelecimentoId = casa,
            recursoHabilitado = { true },
            buscarCasa = ServicoMembros { cliente }::meuEstabelecimento,
            buscarFuncoes = ServicoVagas { cliente }::listarFuncoes,
            chamar = chamadas::chamarProfissional,
            relogio = { agora },
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )
        esperar(tela.carregar())
        tela.definirValor("180")
        tela.confirmarTotal(true)
        guardar("s2")

        esperar(tela.enviar())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erro)
        assertEquals(false, tela.estado.value.travado)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.enviar())
        assertEquals(listOf("chamar_profissional"), enviados.toList())
    }

    @Test
    fun `chamar outra pessoa usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = ChamarOutraPessoaViewModel(
            vaga = VagaNoPainelDto(
                vaga = VagaResumoDto("v1", "Garçom", "SQN 108", "Asa Norte", "2026-11-20T22:00:00Z", "2026-11-21T02:00:00Z", 18_000),
                modo = "urgencia", estado = "publicada", oculta = false, alertaVagaVazia = false, candidatosPendentes = 0,
                posicoes = listOf(PosicaoNoPainelDto(id = "p1", estado = "aberta", emAtraso = false)),
            ),
            estabelecimentoId = casa,
            buscarEquipe = { emptyList() },
            chamarProfissional = chamadas::chamarProfissional,
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )

        esperar(tela.chamar("a"))

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.chamar("a"))
        assertEquals(listOf("chamar_profissional"), enviados.toList())
    }

    private val trabalho = TrabalhoDaChamada(
        funcaoId = garcom,
        inicio = Instant.parse("2026-11-20T22:00:00Z"),
        fim = Instant.parse("2026-11-21T02:00:00Z"),
        local = "Endereço sintético",
        regiaoAdministrativa = "Plano Piloto",
        ponto = CoordenadaDto(-15.79, -47.88),
        valorCentavos = 18_000,
        responsavelLocal = "Lia",
    )

    private suspend fun buscaComDois(): BuscaDeProfissionaisViewModel {
        val tela = BuscaDeProfissionaisViewModel(
            estabelecimentoId = casa,
            recursoHabilitado = { true },
            buscarProfissionais = chamadas::buscarProfissionais,
            chamarProfissional = chamadas::chamarProfissional,
            aceitarTermos = chamadas::aceitarTermos,
            minhasChamadas = { _, _ -> error("fora deste teste") },
            detalheChamada = { error("fora deste teste") },
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )
        tela.definirFuncao(garcom)
        esperar(tela.buscar())
        tela.alternarSelecao("a")
        tela.alternarSelecao("b")
        return tela
    }

    private fun BuscaDeProfissionaisViewModel.mensagem(id: String) =
        (estado.value.resultadosDaChamada[id] as? ResultadoDaChamadaDaBusca.Erro)?.mensagem

    @Test
    fun `as chamadas da busca usam a sessao de quem as pediu`() = runBlocking<Unit> {
        guardar("s1")
        val tela = buscaComDois()
        guardar("s2")

        esperar(tela.chamar(trabalho))

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.mensagem("a"))
        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.mensagem("b"))
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.chamar(trabalho))
        assertEquals(listOf("chamar_profissional", "chamar_profissional"), enviados.toList())
    }

    @Test
    fun `a segunda chamada da busca usa a sessao de quem pediu a primeira`() = runBlocking<Unit> {
        guardar("s1")
        val tela = buscaComDois()
        aoReceber = { guardar("s2") }

        esperar(tela.chamar(trabalho))

        assertEquals(listOf("chamar_profissional"), enviados.toList())
        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.mensagem("b"))
    }

    private fun acompanhamento() = AcompanharChamadasViewModel(
        vagaId = "v1",
        listar = chamadas::minhasChamadas,
        cancelarChamada = chamadas::cancelarChamada,
        publicarAPartirDaChamada = chamadas::publicarAPartirDaChamada,
        relogio = { agora },
        escopo = escopo,
        sessaoDaAcao = { doToque },
    )

    @Test
    fun `cancelar a chamada usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s1")
        val tela = acompanhamento()
        esperar(tela.carregar())
        guardar("s2")

        esperar(tela.cancelar("c1"))

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.cancelar("c1"))
        assertEquals(listOf("cancelar_chamada"), enviados.toList())
    }

    @Test
    fun `publicar para todos usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s1")
        estadoDaChamada = "recusada"
        val tela = acompanhamento()
        esperar(tela.carregar())
        guardar("s2")

        esperar(tela.publicarParaTodos())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.publicarParaTodos())
        assertEquals(listOf("publicar_a_partir_da_chamada"), enviados.toList())
    }
}
