package br.com.frila.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoConfianca
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.core.rede.ServicoPerfil
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.equipe.IncluirNaEquipeViewModel
import br.com.frila.feature.perfil.EstadoPerfil
import br.com.frila.feature.perfil.PerfilViewModel
import br.com.frila.feature.perfil.StatusPerfil
import br.com.frila.feature.turnos.AvaliacaoViewModel
import br.com.frila.feature.turnos.CheckinViewModel
import br.com.frila.feature.turnos.ValidacaoDoCodigoViewModel
import br.com.frila.feature.turnos.contratante.CodigoDaCasaViewModel
import br.com.frila.feature.turnos.MeusTurnosViewModel
import br.com.frila.feature.turnos.OcorrenciaTurnoViewModel
import br.com.frila.feature.suporte.BloqueioDeAlvoViewModel
import br.com.frila.feature.turnos.contratante.AcompanhamentoContratanteViewModel
import br.com.frila.feature.turnos.contratante.ContextoDoTurnoContratante
import br.com.frila.feature.vagas.candidatos.CandidatosDaVagaViewModel
import br.com.frila.feature.vagas.detalhe.AberturaDeVagaViewModel
import br.com.frila.feature.vagas.detalhe.DetalheVagaViewModel
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.feature.vagas.painel.MinhasVagasViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * O aviso ou o link de OUTRA vaga (ou turno) tocado com a tela já aberta: a tela passa a ser inteira a do que foi tocado, e
 * nada do que se via ou escolhia antes vai junto.
 *
 * Rota real do aviso: o app abre com a sessão guardada, o papel vem do servidor, e o toque chega por `avisoDoToque`, como a
 * `MainActivity` entrega. ViewModels e serviços de verdade, contra um servidor de mentira.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h3000dp")
class AvisoDeOutraVagaTest {

    @get:Rule(order = 0)
    val registraActivity = RegistraActivityDeTeste()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val restauracao by lazy { StateRestorationTester(rule) }

    private lateinit var nav: NavHostController

    private enum class Papel { PROFISSIONAL, CASA }

    private val casa = "33333333-3333-4333-8333-333333333333"
    private val vagaA = "40000000-0000-0000-0000-00000000000a"
    private val vagaB = "40000000-0000-0000-0000-00000000000b"
    private val turnoA = "60000000-0000-0000-0000-00000000000a"
    private val turnoB = "60000000-0000-0000-0000-00000000000b"
    private val outraCasa = "55555555-5555-4555-8555-555555555555"
    private val mesmaPessoa = "p-mesma"

    /** Conta com duas casas: a mesma pessoa cumpriu o turno A numa e o turno B na outra, com a presença verificada. */
    @Volatile private var duasCasas = false

    private val avisoDoToque = MutableStateFlow<AvisoDoToque?>(null)
    private val linkComAppAberto = MutableStateFlow<Uri?>(null)

    /** Cada pedido que muda algo: a operação e o corpo. */
    private val gravacoes = CopyOnWriteArrayList<Pair<String, String>>()

    /** Os modelos das telas, na ordem em que o app os criou. */
    private val criados = CopyOnWriteArrayList<ViewModel>()

    /** Quando não nulo, a operação com este nome só responde depois de liberada. */
    @Volatile private var presa: Pair<String, CompletableDeferred<Unit>>? = null

    private fun funcao(vaga: String) = if (vaga == vagaA) "Garçom" else "Copeiro"
    private fun pessoa(vaga: String) = if (vaga == vagaA) "Ana Teste" else "Bia Teste"

    private fun perfil(id: String, nome: String, tipo: String = "profissional") = """
        {"id": "$id", "tipo": "$tipo", "nome": "$nome",
         "reputacao": {"positivas": 1, "total": 1, "turnos_considerados": 1, "turnos_realizados": 1}}
    """

    private fun detalhe(vaga: String) = """
        {"id": "$vaga", "estabelecimento": ${perfil("e-1", "Casa ${funcao(vaga)}", "estabelecimento")},
         "funcao": {"id": "f-$vaga", "nome": "${funcao(vaga)}", "categoria": "salao"},
         "inicio_em": "2031-11-01T21:00:00Z", "fim_em": "2031-11-02T03:00:00Z", "local": "CLS 405", "regiao_administrativa": "Plano Piloto",
         "ponto": {"latitude": -15.8, "longitude": -47.9}, "valor_centavos": 16000, "posicoes": 1, "posicoes_abertas": 1,
         "inclusos": {"inclui_refeicao": false, "inclui_transporte": false, "exige_material_proprio": false},
         "responsavel_local": "Responsável", "modo": "urgencia", "estado": "publicada", "oculta": false, "publicado_em": "2027-01-01T12:00:00Z"}
    """

    private fun candidatos(vaga: String) = """
        [{"candidatura_id": "cand-${pessoa(vaga).first()}", "profissional": ${perfil("p-$vaga", pessoa(vaga))},
          "criada_em": "2026-12-01T12:00:00Z", "da_equipe": false}]
    """

    private fun posicao(turno: String, vaga: String) = """
        {"id": "pos-$turno", "estado": "confirmada", "em_atraso": false, "turno_id": "$turno", "verificacao": "${verificacao(turno)}",
         "profissional": ${perfil("p-$vaga", pessoa(vaga))}${chegadaNoPainel(turno)}}
    """

    private fun chegadaNoPainel(turno: String) =
        if (codigoDeChegada && turno == turnoA) """, "checkin_em": "${java.time.Instant.now().minusSeconds(300)}", "checkin_tipo": "manual"""" else ""

    private fun vagaNoPainel(vaga: String, turno: String) = """
        {"vaga": {"id": "$vaga", "funcao": "${funcao(vaga)}", "local": "CLS 405", "regiao_administrativa": "Plano Piloto",
                  "inicio_em": "2027-03-01T21:00:00Z", "fim_em": "2027-03-02T03:00:00Z", "valor_centavos": 16000},
         "modo": "urgencia", "estado": "preenchida", "oculta": false, "alerta_vaga_vazia": false, "candidatos_pendentes": 0,
         "posicoes": [${posicao(turno, vaga)}]}
    """

    private fun turno(id: String, vaga: String) = """
        {"id": "$id", "posicao_id": "pos-$id",
         "vaga": {"id": "$vaga", "funcao": "${funcao(vaga)}", "local": "CLS 405", "regiao_administrativa": "Plano Piloto",
                  "inicio_em": "2031-11-01T21:00:00Z", "fim_em": "2031-11-02T03:00:00Z", "valor_centavos": 16000},
         "contraparte": ${perfil("e-$id", "Casa ${funcao(vaga)}", "estabelecimento")},
         "contato_visivel_ate": null, "a_caminho_em": null, "checkin_em": null, "checkin_tipo": null,
         "checkin_distancia_m": null, "checkin_confirmado_em": null, "checkout_em": null, "checkout_distancia_m": null,
         "verificacao": "pendente", "valor_acordado_centavos": 16000, "pode_avaliar": true,
         "estado": "confirmada", "avaliacao": null, "cancelamento": null}
    """

    private fun painelDaCasa(estabelecimento: String): String {
        val (vaga, turno) = if (estabelecimento == outraCasa) vagaB to turnoB else vagaA to turnoA
        val posicaoCumprida = """
            {"id": "pos-$turno", "estado": "confirmada", "em_atraso": false, "turno_id": "$turno", "verificacao": "verificado",
             "profissional": ${perfil(mesmaPessoa, "Ana Teste")}}
        """
        val vagaCumprida = vagaNoPainel(vaga, turno).replace(posicao(turno, vaga), posicaoCumprida)
        return """{"estabelecimento_id":"$estabelecimento","checkins_pendentes":[],"vagas":[$vagaCumprida]}"""
    }

    /** Chave `checkin_por_codigo` ligada: a chegada do turno A está pendente; o profissional digita o código, a casa o mostra. */
    @Volatile private var codigoDeChegada = false

    /** Turnos com a presença já verificada no servidor. */
    private val verificados = CopyOnWriteArrayList<String>()

    /** Cada operação pedida, na ordem. */
    private val consultas = CopyOnWriteArrayList<String>()

    private fun consultou(operacao: String) = consultas.count { it == operacao }

    private fun verificacao(turno: String) = if (turno in verificados) "verificado" else "pendente"

    /** O turno A com a chegada manual registrada: agora, no relógio do aparelho, para o cartão mostrar o código. */
    private fun comChegada(json: String, turno: String): String {
        if (!codigoDeChegada || turno != turnoA) return json
        val agora = java.time.Instant.now()
        val confirmado = if (turno in verificados) "\"$agora\"" else "null"
        return json
            .replace("\"checkin_em\": null, \"checkin_tipo\": null", "\"checkin_em\": \"${agora.minusSeconds(300)}\", \"checkin_tipo\": \"manual\"")
            .replace("\"checkin_confirmado_em\": null", "\"checkin_confirmado_em\": $confirmado")
            .replace("\"inicio_em\": \"2031-11-01T21:00:00Z\", \"fim_em\": \"2031-11-02T03:00:00Z\"",
                "\"inicio_em\": \"${agora.minusSeconds(600)}\", \"fim_em\": \"${agora.plusSeconds(18_000)}\"")
            .replace("\"verificacao\": \"pendente\"", "\"verificacao\": \"${verificacao(turno)}\"")
    }

    private fun campo(corpo: String, nome: String) = Regex(""""$nome"\s*:\s*"([^"]*)"""").find(corpo)?.groupValues?.get(1).orEmpty()

    private fun servidor(papel: Papel) = MockEngine { pedido ->
        val operacao = pedido.url.encodedPath.substringAfterLast('/')
        val corpo = (pedido.body as? TextContent)?.text.orEmpty()
        // Anota o pedido e monta a resposta dele antes de qualquer espera.
        consultas += operacao
        if (operacao in GRAVAM) gravacoes += operacao to corpo
        val vaga = campo(corpo, "vaga_id")
        val resposta = when (operacao) {
            "minha_conta" -> """{"id":"11111111-1111-4111-8111-111111111111","perfil":"${if (papel == Papel.CASA) "contratante" else "profissional"}","nome":"Conta Teste","telefone":"61999990000","email":"conta@exemplo.com","nascimento":"1990-01-01","estado":"ativa"}"""
            "situacao_da_conta" -> """{"estado":"ativa"}"""
            "meu_perfil_profissional" -> """{"id":"22222222-2222-4222-8222-222222222222","usuario_id":"11111111-1111-4111-8111-111111111111","funcoes":[],"disponibilidades":[],"reputacao":{"positivas":0,"total":0,"turnos_considerados":0,"turnos_realizados":0}}"""
            "meus_estabelecimentos" -> if (duasCasas) {
                """[{"id":"$casa","nome":"Bar Teste","papel":"administrador"},{"id":"$outraCasa","nome":"Bar Dois","papel":"administrador"}]"""
            } else {
                """[{"id":"$casa","nome":"Bar Teste","papel":"administrador"}]"""
            }
            "equipe_de_confianca" -> "[]"
            "incluir_na_equipe" -> """{"estabelecimento_id":"${campo(corpo, "estabelecimento_id")}","profissional_id":"$mesmaPessoa"}"""
            "vagas_abertas", "minhas_candidaturas" -> "[]"
            "detalhe_vaga" -> detalhe(vaga)
            "candidatos_da_vaga" -> candidatos(vaga)
            "escolher_candidato" -> """{"estado":"confirmada","posicao_id":"pos-1","turno_id":"t-1"}"""
            "candidatar" -> """{"estado":"confirmada","posicao_id":"pos-1","turno_id":"t-1"}"""
            "painel_estabelecimento" -> if (duasCasas) painelDaCasa(campo(corpo, "estabelecimento_id")) else """{"estabelecimento_id":"$casa","checkins_pendentes":[],"vagas":[${vagaNoPainel(vagaA, turnoA)},${vagaNoPainel(vagaB, turnoB)}]}"""
            "meus_turnos" -> if (papel == Papel.CASA) "[]" else "[${comChegada(turno(turnoA, vagaA), turnoA)},${turno(turnoB, vagaB)}]"
            "validar_codigo_checkin" -> campo(corpo, "turno_id").let { id ->
                verificados += id
                """{"turno_id":"$id","tipo":"manual","verificacao":"verificado","registrado_em":"${java.time.Instant.now()}"}"""
            }
            "gerar_codigo_checkin" -> campo(corpo, "turno_id").takeIf { it !in verificados }
                ?.let { """{"turno_id":"$it","codigo":"123456","expira_em":"2031-11-01T21:00:00Z","segundos_restantes":300}""" }
            "avaliar" -> """{"turno_id":"${campo(corpo, "turno_id")}","resposta":true,"criada_em":"2027-01-02T10:00:00Z"}"""
            "abrir_suporte" -> """{"protocolo":"abcdef12-0000-0000-0000-000000000000","aberto_em":"2027-01-02T10:00:00Z"}"""
            else -> null
        }
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        presa?.takeIf { it.first == operacao }?.second?.await()
        if (operacao == "gerar_codigo_checkin" && resposta == null) {
            respond("""{"code":"checkin_ja_confirmado","message":"x","details":null}""", HttpStatusCode.Conflict, json)
        } else if (resposta == null) {
            respond("""{"code":"nao_encontrado","message":"x","details":null}""", HttpStatusCode.NotFound, json)
        } else {
            respond(resposta, HttpStatusCode.OK, json)
        }
    }

    private fun montar(papel: Papel) {
        val sessao = ArmazenamentoDeSessaoEmMemoria().apply { salvarSessao(Sessao("tok", "ref", "bearer", 3600)) }
        val cliente = ClienteSupabase(baseUrl = "https://frila.supabase.co", apiKey = "chave-teste", engine = servidor(papel))
        val vagas = ServicoVagas { cliente }
        val turnos = ServicoTurnos { cliente }
        val membros = ServicoMembros(cliente)
        val perfilDaConta = mockk<PerfilViewModel>(relaxed = true) {
            every { estado } returns MutableStateFlow(EstadoPerfil(status = StatusPerfil.SUCESSO))
        }
        restauracao.setContent {
            KoinApplication(application = {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        single { vagas }
                        single { turnos }
                        single { membros }
                        single {
                            val conta = ServicoConta(cliente)
                            val perfis = ServicoPerfil(cliente)
                            AvaliadorDeDestino(
                                descobrir = { avaliarDestinoDaConta(conta::minhaConta, perfis::obterMeuPerfilProfissional, membros::listarMeusEstabelecimentos) },
                                guardado = DestinoGuardadoEmMemoria(),
                                sessaoGuardada = { false },
                            )
                        }
                        viewModel { perfilDaConta }
                        viewModel { FeedVagasViewModel(vagas) }
                        viewModel { (id: String, nome: String?, recente: String?) ->
                            MinhasVagasViewModel(
                                estabelecimentoId = id,
                                nomeEstabelecimento = nome,
                                vagaRecemPublicadaId = recente,
                                buscarPainel = vagas::painelEstabelecimento,
                            )
                        }
                        viewModel { MeusTurnosViewModel(turnos) }
                        viewModel { AvaliacaoViewModel(turnos).also { criados += it } }
                        viewModel { (turnoId: String) -> OcorrenciaTurnoViewModel(turnoId, turnos) }
                        viewModel { (turnoId: String, ponto: br.com.frila.core.dominio.modelo.Coordenada?) ->
                            CheckinViewModel(turnoId, ponto, turnos, mockk(relaxed = true))
                        }
                        viewModel { (turnoId: String, _: br.com.frila.core.dominio.modelo.Coordenada?, aoVerificar: (() -> Unit)?) ->
                            ValidacaoDoCodigoViewModel(turnoId, turnos::validarCodigoCheckin, medirDistancia = { 10 }, aoPresencaVerificada = aoVerificar)
                        }
                        viewModel { (turnoId: String, aoConfirmar: (() -> Unit)?) ->
                            CodigoDaCasaViewModel(turnoId, turnos::gerarCodigoCheckin, aoConfirmar = aoConfirmar)
                        }
                        viewModel { (vagaId: String) -> AberturaDeVagaViewModel(vagaId, buscarDetalhe = vagas::detalheVaga) }
                        viewModel { parametros ->
                            DetalheVagaViewModel(parametros.get(), vagas, detalhe = parametros.getOrNull())
                        }
                        viewModel { (vagaId: String, posicoes: Int?, inicio: java.time.Instant?) ->
                            CandidatosDaVagaViewModel(
                                vagaId = vagaId,
                                buscar = vagas::candidatosDaVaga,
                                escolher = vagas::escolherCandidato,
                                posicoesAbertas = posicoes,
                                inicioDaVaga = inicio,
                            ).also { criados += it }
                        }
                        viewModel { (tipo: TipoDeAlvo, id: String) ->
                            BloqueioDeAlvoViewModel(alvoTipo = tipo, alvoId = id, bloquear = { _, _ -> error("o teste não bloqueia") })
                        }
                        viewModel { (estabelecimentoId: String, profissionalId: String) ->
                            val confianca = ServicoConfianca(cliente)
                            IncluirNaEquipeViewModel(
                                estabelecimentoId = estabelecimentoId,
                                profissionalId = profissionalId,
                                listar = confianca::equipeDeConfianca,
                                incluirMembro = confianca::incluirNaEquipe,
                            )
                        }
                        viewModel { (contexto: ContextoDoTurnoContratante) ->
                            AcompanhamentoContratanteViewModel(
                                contexto = contexto,
                                confirmar = turnos::confirmarCheckinManual,
                                reabrir = turnos::reabrirPorAtraso,
                                cancelar = turnos::cancelarPosicao,
                            )
                        }
                    },
                )
            }) {
                nav = rememberNavController()
                AppNavegacao(
                    armazenamentoDeSessao = sessao,
                    monitorDeConectividade = MonitorDeConectividadeFalso(),
                    navController = nav,
                    servicoMembros = membros,
                    avisoDoToque = avisoDoToque,
                    aoConsumirAvisoDoToque = { avisoDoToque.value = null },
                    linkComAppAberto = linkComAppAberto,
                    aoConsumirLinkComAppAberto = { linkComAppAberto.value = null },
                    checkinPorCodigoHabilitado = codigoDeChegada,
                )
            }
        }
        esperarRota(if (papel == Papel.CASA) Rotas.MINHAS_VAGAS else Rotas.FEED)
    }

    // ---- Toques ----

    private fun rota(): String? {
        var atual: String? = null
        rule.runOnIdle { atual = nav.currentDestination?.route }
        return atual
    }

    private fun esperarRota(esperada: String) {
        runCatching { rule.waitUntil(8_000) { rota() == esperada && avisoDoToque.value == null } }
            .getOrElse { throw AssertionError("não chegou a $esperada (rota: ${rota()}, aviso pendente: ${avisoDoToque.value})") }
        rule.waitForIdle()
    }

    private fun tocarAviso(tipo: String, vaga: String? = null, turno: String? = null) {
        avisoDoToque.value = AvisoDoToque(tipo, vagaId = vaga, turnoId = turno)
        rule.waitUntil(8_000) { rule.runOnIdle { }; avisoDoToque.value == null }
        rule.waitForIdle()
    }

    private fun tocarLink(link: String) {
        linkComAppAberto.value = Uri.parse(link)
        rule.waitUntil(8_000) { rule.runOnIdle { }; linkComAppAberto.value == null }
        rule.waitForIdle()
    }

    private fun contar(texto: String, trecho: Boolean = false) =
        rule.onAllNodesWithText(texto, substring = trecho).fetchSemanticsNodes().size

    private fun esperar(texto: String, trecho: Boolean = false) {
        runCatching { rule.waitUntil(5_000) { rule.runOnIdle { }; contar(texto, trecho) > 0 } }.getOrElse {
            throw AssertionError(
                "não apareceu '$texto'; na tela: Garçom=${contar("Garçom", true)}, Copeiro=${contar("Copeiro", true)}, " +
                    "Ana=${contar("Ana Teste", true)}, Bia=${contar("Bia Teste", true)}, rota=${rota()}",
            )
        }
    }

    private fun tocar(texto: String) {
        esperar(texto)
        // Dentro de um diálogo não há o que rolar.
        runCatching { rule.onNodeWithText(texto).performScrollTo() }
        rule.onNodeWithText(texto).performClick()
        rule.waitForIdle()
    }

    /** O corpo do único pedido desta operação. */
    private fun gravou(operacao: String): String {
        rule.waitUntil(5_000) { rule.runOnIdle { }; gravacoes.any { it.first == operacao } }
        return gravacoes.single { it.first == operacao }.second
    }

    /** Espera o modelo terminar o que estava fazendo: a resposta que ele recebe, e não a hora em que ela saiu. */
    private fun esperarNoModelo(terminou: () -> Boolean) {
        rule.waitUntil(5_000) { rule.runOnIdle { }; terminou() }
        rule.waitForIdle()
    }

    // ---- Candidatos (casa) ----

    private fun abrirCandidatosDaA() {
        montar(Papel.CASA)
        tocarAviso("vaga_vazia", vaga = vagaA)
        esperar("Ana Teste")
    }

    @Test
    fun `candidatos - o aviso da outra vaga mostra os candidatos dela e a escolha vai para ela`() {
        abrirCandidatosDaA()

        tocarAviso("vaga_vazia", vaga = vagaB)

        esperar("Bia Teste")
        assertEquals(0, contar("Ana Teste", true))
        tocar("Escolher")
        tocar("Confirmar")
        assertEquals("cand-B", campo(gravou("escolher_candidato"), "candidatura_id"))
    }

    @Test
    fun `candidatos - a pergunta aberta na A nao sobrevive ao aviso da B`() {
        abrirCandidatosDaA()
        tocar("Escolher")
        esperar("Confirmar a escolha?")

        tocarAviso("vaga_vazia", vaga = vagaB)

        esperar("Bia Teste")
        assertEquals(0, contar("Confirmar a escolha?"))
        assertEquals(0, contar("Ana Teste", true))
    }

    @Test
    fun `candidatos - a resposta atrasada da escolha na A nao pinta a B`() {
        abrirCandidatosDaA()
        val resposta = CompletableDeferred<Unit>()
        presa = "escolher_candidato" to resposta
        tocar("Escolher")
        tocar("Confirmar")
        gravou("escolher_candidato")
        val daA = criados.filterIsInstance<CandidatosDaVagaViewModel>().single()

        tocarAviso("vaga_vazia", vaga = vagaB)
        esperar("Bia Teste")
        esperarNoModelo { !daA.viewModelScope.isActive }
        resposta.complete(Unit)
        presa = null
        rule.waitForIdle()
        assertEquals(0, contar("Ana Teste", true))
        assertEquals(1, contar("Escolher"))
    }

    @Test
    fun `candidatos - depois de recriar a tela segue na vaga do aviso com a pergunta dela`() {
        abrirCandidatosDaA()
        tocarAviso("vaga_vazia", vaga = vagaB)
        tocar("Escolher")
        esperar("Confirmar a escolha?")

        restauracao.emulateSavedInstanceStateRestore()

        esperar("Confirmar a escolha?")
        tocar("Confirmar")
        assertEquals("cand-B", campo(gravou("escolher_candidato"), "candidatura_id"))
    }

    @Test
    fun `candidatos - o aviso da mesma vaga nao derruba a pergunta aberta`() {
        abrirCandidatosDaA()
        tocar("Escolher")
        esperar("Confirmar a escolha?")

        tocarAviso("vaga_vazia", vaga = vagaA)

        esperar("Confirmar a escolha?")
        tocar("Confirmar")
        assertEquals("cand-A", campo(gravou("escolher_candidato"), "candidatura_id"))
    }

    @Test
    fun `candidatos - voltar leva aonde levava`() {
        abrirCandidatosDaA()
        tocarAviso("vaga_vazia", vaga = vagaB)
        esperar("Bia Teste")

        rule.runOnIdle { nav.popBackStack() }

        esperarRota(Rotas.MINHAS_VAGAS)
    }

    private fun entradaAberta(): String? {
        var id: String? = null
        rule.runOnIdle { id = nav.currentBackStackEntry?.id }
        return id
    }

    @Test
    fun `o aviso da mesma vaga reaproveita a tela, o de outra abre uma nova no lugar`() {
        abrirCandidatosDaA()
        val daA = entradaAberta()

        tocarAviso("vaga_vazia", vaga = vagaA)
        assertEquals(daA, entradaAberta())

        tocarAviso("vaga_vazia", vaga = vagaB)
        assertNotEquals(daA, entradaAberta())
    }

    @Test
    fun `candidatos - tocar duas vezes o aviso da outra vaga deixa um so voltar ate Minhas vagas`() {
        abrirCandidatosDaA()
        tocarAviso("vaga_vazia", vaga = vagaB)
        tocarAviso("vaga_vazia", vaga = vagaB)
        esperar("Bia Teste")

        rule.runOnIdle { nav.popBackStack() }

        esperarRota(Rotas.MINHAS_VAGAS)
    }

    // ---- Detalhe da vaga (profissional) ----

    private fun abrirDetalheDaA() {
        montar(Papel.PROFISSIONAL)
        tocarAviso("vaga", vaga = vagaA)
        esperar("Casa Garçom", trecho = true)
    }

    @Test
    fun `detalhe - o aviso da outra vaga mostra ela, e a candidatura vai para ela`() {
        abrirDetalheDaA()

        tocarAviso("vaga", vaga = vagaB)

        esperar("Casa Copeiro", trecho = true)
        assertEquals(0, contar("Casa Garçom", true))
        tocar("Aceitar turno")
        assertEquals(vagaB, campo(gravou("candidatar"), "vaga_id"))
    }

    @Test
    fun `detalhe - o link da outra vaga tambem`() {
        abrirDetalheDaA()

        tocarLink("frila://vagas/$vagaB")

        esperar("Casa Copeiro", trecho = true)
        assertEquals(0, contar("Casa Garçom", true))
    }

    @Test
    fun `detalhe - aberto pelo link com o app fechado, o link de outra vaga com ele aberto a mostra`() {
        montar(Papel.PROFISSIONAL)
        rule.runOnIdle {
            nav.handleDeepLink(
                Intent(Intent.ACTION_VIEW, Uri.parse("frila://vagas/$vagaA"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }
        esperar("Casa Garçom", trecho = true)

        tocarLink("frila://vagas/$vagaB")

        esperar("Casa Copeiro", trecho = true)
        assertEquals(0, contar("Casa Garçom", true))
    }

    // ---- Turno da casa ----

    @Test
    fun `turno da casa - o aviso do outro turno mostra ele`() {
        montar(Papel.CASA)
        tocarAviso("checkin", turno = turnoA)
        esperar("Ana Teste", trecho = true)

        tocarAviso("checkin", turno = turnoB)

        esperar("Bia Teste", trecho = true)
        assertEquals(0, contar("Ana Teste", true))
    }

    @Test
    fun `turno da casa - a folha de cancelar aberta no turno A nao sobrevive ao aviso do B`() {
        montar(Papel.CASA)
        tocarAviso("checkin", turno = turnoA)
        tocar("Cancelar posição")
        tocar("Movimento menor que o esperado")
        esperar("Confirmar cancelamento")

        tocarAviso("checkin", turno = turnoB)

        esperar("Bia Teste", trecho = true)
        assertEquals("a folha do turno A continua aberta sobre o B", 0, contar("Confirmar cancelamento"))
        assertEquals(emptyList<String>(), gravacoes.map { it.first })
    }

    @Test
    fun `turno da casa - depois do aviso de um turno de outra casa, incluir na equipe vai para ela`() {
        duasCasas = true
        montar(Papel.CASA)
        tocarAviso("checkin", turno = turnoA)
        esperar("Incluir na equipe")

        tocarAviso("checkin", turno = turnoB)

        esperar("Bar Dois", trecho = true)
        tocar("Incluir na equipe")
        assertEquals(outraCasa, campo(gravou("incluir_na_equipe"), "estabelecimento_id"))
    }

    // ---- Turno do profissional ----

    @Test
    fun `turno do profissional - a folha de desistir do turno A nao sobrevive ao aviso do B`() {
        montar(Papel.PROFISSIONAL)
        tocarAviso("confirmacao", turno = turnoA)
        esperar("Casa Garçom", trecho = true)
        rule.onAllNodesWithText("Cancelar turno")[0].performScrollTo().performClick()
        esperar("Confirmar cancelamento")

        tocarAviso("confirmacao", turno = turnoB)

        esperar("Casa Copeiro", trecho = true)
        assertEquals("a folha do turno A continua aberta", 0, contar("Confirmar cancelamento"))
    }

    // ---- Código de chegada: quem confirma relê a tela que está aberta ----

    private fun abrirTurnoDoProfissional(turno: String) {
        tocarAviso("confirmacao", turno = turno)
        rule.waitUntil(5_000) { rule.runOnIdle { }; noCampoDoCodigo() == 1 }
    }

    private fun noCampoDoCodigo() = rule.onAllNodesWithTag("campo-do-codigo").fetchSemanticsNodes().size

    private fun confirmarOCodigoNaTelaAberta() {
        val leituras = consultou("meus_turnos")
        rule.onNodeWithTag("campo-do-codigo").performScrollTo().performTextInput("123456")
        rule.waitForIdle()
        tocar("Confirmar presença")

        rule.waitUntil(5_000) { rule.runOnIdle { }; consultou("validar_codigo_checkin") == 1 }
        runCatching { rule.waitUntil(5_000) { rule.runOnIdle { }; consultou("meus_turnos") > leituras && noCampoDoCodigo() == 0 } }.getOrElse {
            throw AssertionError("a tela aberta não releu: leituras a mais=${consultou("meus_turnos") - leituras}, campo do código=${noCampoDoCodigo()}")
        }
    }

    @Test
    fun `codigo - confirmar o turno A na lista aberta pelo aviso do B rele essa lista`() {
        codigoDeChegada = true
        montar(Papel.PROFISSIONAL)
        abrirTurnoDoProfissional(turnoA)

        abrirTurnoDoProfissional(turnoB)

        confirmarOCodigoNaTelaAberta()
    }

    @Test
    fun `codigo - de volta ao turno A depois do B, confirmar rele a tela aberta`() {
        codigoDeChegada = true
        montar(Papel.PROFISSIONAL)
        abrirTurnoDoProfissional(turnoA)
        abrirTurnoDoProfissional(turnoB)
        abrirTurnoDoProfissional(turnoA)

        confirmarOCodigoNaTelaAberta()
    }

    /** O cartão do A aparece primeiro na lista aberta pelo B: o modelo do código dele nasce lá. */
    @Test
    fun `codigo - o turno A visto primeiro pelo aviso do B, confirmar no aviso do A rele a tela aberta`() {
        codigoDeChegada = true
        montar(Papel.PROFISSIONAL)
        abrirTurnoDoProfissional(turnoB)
        abrirTurnoDoProfissional(turnoA)

        confirmarOCodigoNaTelaAberta()
    }

    private fun abrirTurnoDaCasaComCodigo(turno: String) {
        tocarAviso("checkin", turno = turno)
        esperar(if (turno == turnoA) "Ana Teste" else "Bia Teste", trecho = true)
        esperar("Código de chegada")
    }

    /** O profissional confirmou o código: a releitura periódica do cartão descobre, e a tela aberta tem de reler o painel. */
    private fun oProfissionalConfirmaNoAparelhoDele() {
        val leituras = consultou("painel_estabelecimento")
        verificados += turnoA
        rule.mainClock.advanceTimeBy(6_000)
        runCatching {
            rule.waitUntil(5_000) { rule.runOnIdle { }; consultou("painel_estabelecimento") > leituras && contar("Presença verificada") == 1 }
        }.getOrElse {
            throw AssertionError(
                "a tela aberta não releu: leituras a mais=${consultou("painel_estabelecimento") - leituras}, " +
                    "verificada=${contar("Presença verificada")}, cancelar=${contar("Cancelar posição")}",
            )
        }
        assertEquals(0, contar("Cancelar posição"))
    }

    @Test
    fun `codigo na casa - de volta ao turno A depois do B, a confirmacao rele a tela aberta`() {
        codigoDeChegada = true
        montar(Papel.CASA)
        abrirTurnoDaCasaComCodigo(turnoA)
        tocarAviso("checkin", turno = turnoB)
        esperar("Bia Teste", trecho = true)
        abrirTurnoDaCasaComCodigo(turnoA)

        oProfissionalConfirmaNoAparelhoDele()
    }

    @Test
    fun `codigo na casa - depois de recriar a tela, a confirmacao rele a tela aberta`() {
        codigoDeChegada = true
        montar(Papel.CASA)
        abrirTurnoDaCasaComCodigo(turnoA)

        restauracao.emulateSavedInstanceStateRestore()
        esperar("Código de chegada")

        oProfissionalConfirmaNoAparelhoDele()
    }

    // ---- Avaliação ----

    @Test
    fun `avaliacao - a resposta atrasada do turno A nao pinta o B`() {
        montar(Papel.PROFISSIONAL)
        tocarAviso("avaliacao_disponivel", turno = turnoA)
        val resposta = CompletableDeferred<Unit>()
        presa = "avaliar" to resposta
        tocar("Sim, trabalharia")
        gravou("avaliar")
        val daA = criados.filterIsInstance<AvaliacaoViewModel>().single()

        tocarAviso("avaliacao_disponivel", turno = turnoB)
        esperar("Sim, trabalharia")
        esperarNoModelo { !daA.viewModelScope.isActive }
        resposta.complete(Unit)
        presa = null
        rule.waitForIdle()

        assertEquals(0, contar("Avaliação registrada"))
        esperar("Sim, trabalharia")
    }

    // ---- Suporte pelo link ----

    @Test
    fun `suporte - o link do outro turno nao leva o que foi escolhido no anterior`() {
        montar(Papel.PROFISSIONAL)
        tocarLink("frila://suporte?turno_id=$turnoA")
        esperar("Relatar ocorrência")
        tocar("Problema no local")
        rule.onNodeWithText("Problema no local").assertIsSelected()
        rule.onNode(hasSetTextAction()).performScrollTo().performTextInput("escrito no turno A")

        tocarLink("frila://suporte?turno_id=$turnoB")
        esperar("Relatar ocorrência")

        rule.onNodeWithText("Problema no local").assertIsNotSelected()
        rule.onNodeWithText("Enviar").assertIsNotEnabled()
        assertEquals("o relato do turno anterior foi junto", 0, contar("escrito no turno A", true))

        tocar("Atraso ou imprevisto")
        tocar("Enviar")
        val corpo = gravou("abrir_suporte")
        assertEquals(turnoB, campo(corpo, "turno_id"))
        assertEquals("atraso", campo(corpo, "categoria"))
    }

    private companion object {
        val GRAVAM = setOf("escolher_candidato", "candidatar", "avaliar", "abrir_suporte", "cancelar_posicao", "confirmar_checkin_manual", "incluir_na_equipe")
    }
}
