package br.com.frila.app

import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.rede.ServicoConfianca
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.core.rede.ServicoPerfil
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.conta.ExclusaoDeContaViewModel
import br.com.frila.feature.conta.TurnosFuturosDaExclusao
import br.com.frila.feature.equipe.EquipeDeConfiancaViewModel
import br.com.frila.feature.equipe.EstadoEquipe
import br.com.frila.feature.perfil.EstadoPorQueReceboVagas
import br.com.frila.feature.perfil.PorQueReceboVagasViewModel
import br.com.frila.feature.suporte.DenunciaViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.get

private val moduloLocalizacaoDeTeste = module {
    single<ProvedorDeLocalizacao> { mockk(relaxed = true) }
}

/**
 * Cartão i25gMr5D: o grafo monta os serviços e ViewModels de Conta, Suporte e Equipe, e o que
 * está atrás de cada fiação é de fato chamado (rota, corpo e efeito na sessão), não só resolvido.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KoinGrafoContaSuporteEquipeTest : KoinTest {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val casa = "11111111-1111-1111-1111-111111111111"

    private class Pedido(val caminho: String, val corpo: String?)

    private class Rede(val resposta: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) {
        val pedidos = mutableListOf<Pedido>()
    }

    private fun clienteCom(rede: Rede) = clienteSupabaseDeTeste(
        provedorDeToken = { get<ArmazenamentoDeSessao>().obterSessao()?.accessToken },
        baseUrl = "https://frila.supabase.co",
        apiKey = "chave-teste",
        engine = MockEngine { request ->
            rede.pedidos += Pedido(request.url.encodedPath, (request.body as? TextContent)?.text)
            rede.resposta(this, request)
        },
    )

    /** Grafo real de produção, com a rede dos três serviços trocada por um motor falso. */
    private fun iniciar(rede: Rede) {
        startKoin {
            modules(
                listOf(moduloSeguranca, moduloRede, moduloNotificacoes, moduloLocalizacaoDeTeste, moduloFeatures) +
                    module {
                        single { ServicoPerfil(clienteCom(rede)) }
                        single { ServicoTurnos(clienteCom(rede)) }
                        single { ServicoConta(clienteCom(rede)) }
                        single { ServicoVagas(clienteCom(rede)) }
                        single { ServicoConfianca(clienteCom(rede)) }
                        single { ServicoMembros(clienteCom(rede)) }
                    },
            )
        }
    }

    @BeforeEach
    fun antes() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun depois() {
        encerrarOsClientesDoTeste()
        stopKoin()
        Dispatchers.resetMain()
    }

    @Test
    fun `grafo resolve servicos e ViewModels de conta, suporte e equipe`() {
        startKoin {
            modules(listOf(moduloSeguranca, moduloRede, moduloNotificacoes, moduloLocalizacaoDeTeste, moduloFeatures))
        }

        assertNotNull(get<ServicoConfianca>())
        assertNotNull(get<ServicoMembros>())
        assertNotNull(get<ExclusaoDeContaViewModel>())
        assertNotNull(get<DenunciaViewModel> { parametersOf(TipoDeAlvo.PROFISSIONAL, "p1", null, null, null) })
        assertNotNull(get<DenunciaViewModel> { parametersOf(TipoDeAlvo.ESTABELECIMENTO, "e1", "turno-1", "chamada-1", null) })
        // A rota passa o `foto_id` do perfil como 5º parâmetro: só com ele a denúncia oferece a foto.
        assertTrue(get<DenunciaViewModel> { parametersOf(TipoDeAlvo.PROFISSIONAL, "p1", null, null, "foto-1") }.podeDenunciarFoto)
        assertFalse(get<DenunciaViewModel> { parametersOf(TipoDeAlvo.PROFISSIONAL, "p1", null, null, null) }.podeDenunciarFoto)
        assertNotNull(get<EquipeDeConfiancaViewModel> { parametersOf(casa) })
    }

    @Test
    fun `exclusao de conta com sucesso limpa a sessao do grafo, e recusa 409 deixa a sessao de pe`() = runBlocking {
        val ok = Rede {
            respond(
                """{"perfil_removido_em":"2026-11-10T12:00:00Z","dados_apagados_ate":"2026-11-25","turnos_cancelados":1}""",
                HttpStatusCode.Accepted,
                json,
            )
        }
        iniciar(ok)
        val sessao = get<ArmazenamentoDeSessao>()
        sessao.salvarSessao(Sessao(tokenSinteticoDe("conta-a"), "r", "bearer", 3600))
        val viewModel = get<ExclusaoDeContaViewModel>()
        viewModel.alterarConfirmacao(true)

        viewModel.confirmarExclusao().join()

        assertEquals("/functions/v1/excluir-conta", ok.pedidos.single().caminho)
        assertEquals(1, viewModel.estado.value.resultado?.turnosCancelados)
        assertFalse(sessao.estaAutenticado())

        stopKoin()
        val recusa = Rede { respond("""{"code":"administrador_unico","message":"transfira"}""", HttpStatusCode.Conflict, json) }
        iniciar(recusa)
        val sessaoViva = get<ArmazenamentoDeSessao>()
        sessaoViva.salvarSessao(Sessao(tokenSinteticoDe("conta-a"), "r", "bearer", 3600))
        val viewModelRecusado = get<ExclusaoDeContaViewModel>()
        viewModelRecusado.alterarConfirmacao(true)

        viewModelRecusado.confirmarExclusao().join()

        assertTrue(sessaoViva.estaAutenticado())
        assertNotNull(viewModelRecusado.estado.value.mensagemErro)
    }

    @Test
    fun `DenunciaViewModel do grafo usa os parametros da rota e chama denunciar e bloquear`() = runBlocking {
        val rede = Rede { request ->
            if (request.url.encodedPath.endsWith("/denunciar")) {
                respond(
                    """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                    HttpStatusCode.OK,
                    json,
                )
            } else {
                respond("""{"alvo_tipo":"estabelecimento","alvo_id":"e1","criado_em":"2026-11-10T12:00:00Z"}""", HttpStatusCode.OK, json)
            }
        }
        iniciar(rede)
        val corpoDoToken = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"conta-a","session_id":"sessao-a"}""".toByteArray())
        get<ArmazenamentoDeSessao>().salvarSessao(Sessao("cabecalho.$corpoDoToken.assinatura-sintetica", "r", "bearer", 3600))
        val viewModel = get<DenunciaViewModel> { parametersOf(TipoDeAlvo.ESTABELECIMENTO, "e1", "turno-1", "chamada-1", null) }
        viewModel.escolherMotivo(br.com.frila.core.dominio.modelo.MotivoDenuncia.ASSEDIO)
        viewModel.editarRelato("Relato com mais de dez caracteres.")

        viewModel.enviarDenuncia().join()
        viewModel.abrirDialogoBloqueio()
        viewModel.confirmarBloqueio().join()

        assertEquals("/rest/v1/rpc/denunciar", rede.pedidos[0].caminho)
        val corpo = rede.pedidos[0].corpo.orEmpty()
        assertTrue(corpo.contains("\"alvo_tipo\":\"estabelecimento\""), corpo)
        assertTrue(corpo.contains("\"alvo_id\":\"e1\""), corpo)
        assertTrue(corpo.contains("\"turno_id\":\"turno-1\""), corpo)
        assertTrue(corpo.contains("\"chamada_id\":\"chamada-1\""), corpo)
        assertEquals("/rest/v1/rpc/bloquear", rede.pedidos[1].caminho)
        assertTrue(viewModel.estado.value.bloqueado)
    }

    @Test
    fun `EquipeDeConfiancaViewModel do grafo lista, remove e sai com o estabelecimento da rota`() = runBlocking {
        val rede = Rede { request ->
            when {
                request.url.encodedPath.endsWith("/equipe_de_confianca") -> respond(
                    """[{"id":"a1","tipo":"profissional","nome":"Ana","funcoes":["garçom"],
                        "reputacao":{"positivas":1,"total":1,"turnos_considerados":1,"turnos_realizados":1}}]""",
                    HttpStatusCode.OK,
                    json,
                )
                request.url.encodedPath.endsWith("/remover_da_equipe") ->
                    respond("""{"estabelecimento_id":"$casa","profissional_id":"a1"}""", HttpStatusCode.OK, json)
                else -> respond("{}", HttpStatusCode.OK, json)
            }
        }
        iniciar(rede)
        val viewModel = get<EquipeDeConfiancaViewModel> { parametersOf(casa) }

        viewModel.carregar().join()
        val ana = (viewModel.estado.value.estado as EstadoEquipe.Conteudo).membros.single()
        viewModel.remover(ana).join()
        viewModel.sairDaEquipe(casa).join()

        assertEquals(
            listOf("/rest/v1/rpc/equipe_de_confianca", "/rest/v1/rpc/remover_da_equipe", "/rest/v1/rpc/sair_da_equipe"),
            rede.pedidos.map { it.caminho },
        )
        rede.pedidos.forEach { assertTrue(it.corpo.orEmpty().contains(casa), it.corpo) }
        assertEquals(EstadoEquipe.Vazio, viewModel.estado.value.estado)
        assertTrue(viewModel.estado.value.saiu)
    }

    // 9NpQTfGG: o grafo liga a leitura dos turnos (meus_turnos) à tela de exclusão; ler não exclui, e a falha não bloqueia.

    private fun turnoJson(id: String, inicio: String, fim: String) = """
        {"id":"$id","posicao_id":"pos-$id",
         "vaga":{"id":"vaga-$id","funcao":"garçom","local":"CLS 405","regiao_administrativa":"Plano Piloto",
                 "inicio_em":"$inicio","fim_em":"$fim","valor_centavos":16000},
         "contraparte":{"id":"e-$id","tipo":"estabelecimento","nome":"Bar do Zé",
                        "reputacao":{"positivas":1,"total":1,"turnos_considerados":1,"turnos_realizados":1}},
         "verificacao":"pendente","valor_acordado_centavos":16000,"pode_avaliar":false,"estado":"confirmada"}
    """.trimIndent()

    private fun usuarioJson(perfil: String) =
        """{"id":"u1","perfil":"$perfil","nome":"Fulana","telefone":"+5561999990000","email":"f@t.test","nascimento":"1990-01-01","estado":"ativa"}"""

    @Test
    fun `o grafo le meus_turnos e lista so os futuros, sem excluir nada`() = runBlocking {
        val rede = Rede { request ->
            if (request.url.encodedPath.endsWith("/minha_conta")) {
                respond(usuarioJson("profissional"), HttpStatusCode.OK, json)
            } else if (request.url.encodedPath.endsWith("/meus_turnos")) {
                respond(
                    "[${turnoJson("passado", "2001-01-01T20:00:00Z", "2001-01-02T02:00:00Z")}," +
                        "${turnoJson("futuro-1", "2099-01-01T20:00:00Z", "2099-01-02T02:00:00Z")}," +
                        "${turnoJson("futuro-2", "2099-03-01T20:00:00Z", "2099-03-02T02:00:00Z")}]",
                    HttpStatusCode.OK,
                    json,
                )
            } else {
                respond("{}", HttpStatusCode.OK, json)
            }
        }
        iniciar(rede)
        val viewModel = get<ExclusaoDeContaViewModel>()

        viewModel.carregarTurnos().join()

        val lista = viewModel.estado.value.turnosFuturos as TurnosFuturosDaExclusao.Lista
        assertEquals(listOf("futuro-1", "futuro-2"), lista.turnos.map { it.id })
        assertTrue(rede.pedidos.any { it.caminho == "/rest/v1/rpc/meus_turnos" })
        assertTrue(rede.pedidos.none { it.caminho.endsWith("/excluir-conta") }, "ler a lista nunca exclui")
    }

    @Test
    fun `no grafo, a lista indisponivel nao impede a exclusao`() = runBlocking {
        val rede = Rede { request ->
            if (request.url.encodedPath.endsWith("/minha_conta")) {
                respond(usuarioJson("profissional"), HttpStatusCode.OK, json)
            } else if (request.url.encodedPath.endsWith("/meus_turnos")) {
                respond("""{"code":"erro_interno","message":"x"}""", HttpStatusCode.InternalServerError, json)
            } else {
                respond(
                    """{"perfil_removido_em":"2026-11-10T12:00:00Z","dados_apagados_ate":"2026-11-25","turnos_cancelados":0}""",
                    HttpStatusCode.Accepted,
                    json,
                )
            }
        }
        iniciar(rede)
        val sessao = get<ArmazenamentoDeSessao>()
        sessao.salvarSessao(Sessao(tokenSinteticoDe("conta-a"), "r", "bearer", 3600))
        val viewModel = get<ExclusaoDeContaViewModel>()

        viewModel.carregarTurnos().join()
        assertEquals(TurnosFuturosDaExclusao.Indisponivel, viewModel.estado.value.turnosFuturos)
        viewModel.alterarConfirmacao(true)
        viewModel.confirmarExclusao().join()

        assertTrue(rede.pedidos.any { it.caminho == "/functions/v1/excluir-conta" })
        assertFalse(sessao.estaAutenticado())
    }

    @Test
    fun `no grafo, o contratante tem a lista das casas, limitada, e ler nao exclui nada`() = runBlocking {
        val painel = """
            {"estabelecimento_id":"casa-1","checkins_pendentes":[],
             "vagas":[{"vaga":{"id":"v1","funcao":"bartender","local":"SCLN 406","regiao_administrativa":"Plano Piloto",
                               "inicio_em":"2099-01-01T20:00:00Z","fim_em":"2099-01-02T02:00:00Z","valor_centavos":16000},
                       "modo":"selecao","estado":"publicada","oculta":false,"alerta_vaga_vazia":false,"candidatos_pendentes":0,
                       "posicoes":[{"id":"p1","estado":"confirmada","em_atraso":false,"turno_id":"turno-1",
                                    "profissional":{"id":"pr1","tipo":"profissional","nome":"Ana",
                                      "reputacao":{"positivas":0,"total":0,"turnos_considerados":0,"turnos_realizados":0}}}]}]}
        """.trimIndent()
        val rede = Rede { request ->
            val caminho = request.url.encodedPath
            when {
                caminho.endsWith("/minha_conta") -> respond(usuarioJson("contratante"), HttpStatusCode.OK, json)
                caminho.endsWith("/meus_estabelecimentos") ->
                    respond("""[{"id":"casa-1","nome":"Bar 1","papel":"administrador"}]""", HttpStatusCode.OK, json)
                caminho.endsWith("/painel_estabelecimento") -> respond(painel, HttpStatusCode.OK, json)
                else -> respond("{}", HttpStatusCode.OK, json)
            }
        }
        iniciar(rede)
        val viewModel = get<ExclusaoDeContaViewModel>()

        viewModel.carregarTurnos().join()

        val lista = viewModel.estado.value.turnosFuturos as TurnosFuturosDaExclusao.Lista
        assertEquals(listOf("turno-1"), lista.turnos.map { it.id })
        assertEquals("Ana", lista.turnos.single().contraparte)
        assertTrue(lista.limitada)
        assertTrue(rede.pedidos.none { it.caminho.endsWith("/meus_turnos") }, "contratante não lê meus_turnos")
        assertTrue(rede.pedidos.none { it.caminho.endsWith("/excluir-conta") }, "ler a lista nunca exclui")
    }

    @Test
    fun `PorQueReceboVagasViewModel do grafo carrega criterios e sai da equipe via sair_da_equipe`() = runBlocking {
        val rede = Rede { request ->
            when {
                request.url.encodedPath.endsWith("/criterios_de_notificacao") -> respond(
                    """{"funcoes":[{"id":"f1","nome":"Garçom","categoria":"Salão"}],
                        "disponibilidades":[],
                        "distancia_maxima_km":15.0,
                        "equipes_de_confianca":[{"estabelecimento_id":"$casa","nome":"Bar do Zé"}],
                        "notificacoes_no_maximo_a_cada_min":30}""",
                    HttpStatusCode.OK,
                    json,
                )
                request.url.encodedPath.endsWith("/sair_da_equipe") -> respond("{}", HttpStatusCode.OK, json)
                else -> respond("{}", HttpStatusCode.OK, json)
            }
        }
        iniciar(rede)
        val viewModel = get<PorQueReceboVagasViewModel>()

        viewModel.carregar().join()
        val equipe = (viewModel.estado.value as EstadoPorQueReceboVagas.Conteudo).criterios.equipesDeConfianca.single()
        viewModel.sairDaEquipe(equipe).join()

        assertEquals(
            listOf("/rest/v1/rpc/criterios_de_notificacao", "/rest/v1/rpc/sair_da_equipe"),
            rede.pedidos.map { it.caminho },
        )
        assertTrue(rede.pedidos[1].corpo.orEmpty().contains(casa), rede.pedidos[1].corpo)
        val final = viewModel.estado.value as EstadoPorQueReceboVagas.Conteudo
        assertTrue(final.criterios.equipesDeConfianca.isEmpty())
        assertEquals("Você saiu da equipe de confiança.", final.avisoDaEquipe)
    }
}

