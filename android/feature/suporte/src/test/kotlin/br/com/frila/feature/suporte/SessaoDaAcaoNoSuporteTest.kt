package br.com.frila.feature.suporte

import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ItemBloqueioDto
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.ServicoConfianca
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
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
class SessaoDaAcaoNoSuporteTest {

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

    private suspend fun esperar(envio: Job) = withTimeout(5_000) { envio.join() }

    private val alvo = "11111111-1111-1111-1111-111111111111"
    private val relato = "Relato com mais de dez caracteres."
    private var aoReceber: (String) -> Unit = {}
    private var recusarAVaga = false

    private val confianca = ServicoConfianca(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento, engine = MockEngine { pedido ->
            val operacao = pedido.url.encodedPath.substringAfterLast('/')
            if (operacao == "listar_bloqueios") {
                return@MockEngine respond(
                    """[{"alvo_tipo":"estabelecimento","alvo_id":"$alvo","nome":"Casa sintética","criado_em":"2026-11-10T12:00:00Z"}]""",
                    HttpStatusCode.OK, json,
                )
            }
            enviados += operacao
            aoReceber(operacao)
            when {
                recusarAVaga && operacao == "denunciar" -> respond(
                    """{"code":"campo_invalido","message":"x","details":"vaga_id"}""", HttpStatusCode.UnprocessableEntity, json,
                )
                operacao == "denunciar" -> respond(
                    """{"ocorrencia_id":"6f1c2a4e-1111-2222-3333-444455556666","tipo":"denuncia","criada_em":"2026-11-10T12:00:00Z","prazo_resposta_ate":"2026-11-17"}""",
                    HttpStatusCode.OK, json,
                )
                else -> respond("""{"alvo_tipo":"estabelecimento","alvo_id":"$alvo","criado_em":"2026-11-10T12:00:00Z"}""", HttpStatusCode.OK, json)
            }
        }),
    )

    private fun denuncia(vagaId: String? = null) = DenunciaViewModel(
        alvoTipo = TipoDeAlvo.ESTABELECIMENTO,
        alvoId = alvo,
        denunciar = confianca::denunciar,
        bloquear = confianca::bloquear,
        vagaId = vagaId,
        enviarVagaId = vagaId != null,
        escopo = escopo,
        sessaoDaAcao = { doToque },
    ).apply {
        escolherMotivo(MotivoDenuncia.ASSEDIO)
        editarRelato(relato)
    }

    private fun bloqueios() = BloqueiosViewModel(
        listar = confianca::listarBloqueios,
        desfazer = confianca::desbloquear,
        bloquear = confianca::bloquear,
        escopo = escopo,
        sessaoDaAcao = { doToque },
    )

    @Test
    fun `a denuncia usa a sessao de quem a pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = denuncia()

        esperar(tela.enviarDenuncia())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erroDenuncia)
        assertEquals(relato, tela.estado.value.relato)
        assertEquals(false, tela.estado.value.respostaPerdidaDenuncia)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.enviarDenuncia())
        assertEquals(listOf("denunciar"), enviados.toList())
        assertEquals("denuncia", tela.estado.value.protocolo?.tipo)
    }

    @Test
    fun `o segundo envio da denuncia usa a sessao de quem pediu o primeiro`() = runBlocking<Unit> {
        guardar("s1")
        recusarAVaga = true
        aoReceber = { guardar("s2") }
        val tela = denuncia(vagaId = "22222222-2222-2222-2222-222222222222")

        esperar(tela.enviarDenuncia())

        assertEquals(listOf("denunciar"), enviados.toList())
        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erroDenuncia)
    }

    @Test
    fun `a denuncia de quem tocou em enviar sai`() = runBlocking<Unit> {
        guardar("s1")
        val tela = DenunciaViewModel(
            alvoTipo = TipoDeAlvo.ESTABELECIMENTO,
            alvoId = alvo,
            denunciar = confianca::denunciar,
            bloquear = confianca::bloquear,
            escopo = escopo,
            sessaoDaAcao = { null },
        )
        tela.escolherMotivo(MotivoDenuncia.ASSEDIO)
        tela.editarRelato(relato)

        esperar(tela.enviarDenuncia())

        assertEquals(listOf("denunciar"), enviados.toList())
        assertEquals("denuncia", tela.estado.value.protocolo?.tipo)
    }

    @Test
    fun `bloquear pela denuncia usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = denuncia()

        esperar(tela.confirmarBloqueio())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erroBloqueio)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.confirmarBloqueio())
        assertEquals(listOf("bloquear"), enviados.toList())
    }

    @Test
    fun `desbloquear usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s1")
        val tela = bloqueios()
        esperar(tela.carregarNaAbertura())
        val item: ItemBloqueioDto = (tela.estado.value.estado as EstadoBloqueios.Conteudo).itens.single()
        guardar("s2")

        esperar(tela.desbloquear(item))

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.mensagemErro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.desbloquear(item))
        assertEquals(listOf("desbloquear"), enviados.toList())
    }

    @Test
    fun `bloquear de novo usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s1")
        val item = ItemBloqueioDto("estabelecimento", alvo, "Casa sintética", "2026-11-10T12:00:00Z")
        var leituras = 0
        val tela = BloqueiosViewModel(
            listar = { if (leituras++ == 0) listOf(item) else emptyList() },
            desfazer = confianca::desbloquear,
            bloquear = confianca::bloquear,
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )
        esperar(tela.carregarNaAbertura())
        esperar(tela.desbloquear(item))
        enviados.clear()
        guardar("s2")

        esperar(tela.bloquearDeNovo())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.mensagemErro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.bloquearDeNovo())
        assertEquals(listOf("bloquear"), enviados.toList())
    }
}
