package br.com.frila.feature.chamadas

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.ServicoChamadaDireta
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.Sessao
import br.com.frila.feature.chamadas.casa.BuscaDeProfissionaisViewModel
import br.com.frila.feature.chamadas.casa.EstadoDaBusca
import br.com.frila.feature.chamadas.profissional.EditarServicosViewModel
import br.com.frila.feature.chamadas.profissional.Fixtures
import br.com.frila.feature.chamadas.profissional.PreferenciasChamadaViewModel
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
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

/** Cada ação usa a sessão de quem a pediu. */
class SessaoDaAcaoNasChamadasTest {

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

    private val perfil = Fixtures.perfilDetalhadoJson(servicos = listOf(Fixtures.servicoDiariaJson))

    private val servico = ServicoChamadaDireta(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento, engine = MockEngine { pedido ->
            when (val operacao = pedido.url.encodedPath.substringAfterLast('/')) {
                "meu_perfil_detalhado" -> respond(perfil, HttpStatusCode.OK, json)
                "buscar_profissionais" -> respond(
                    """{"code":"sem_permissao","message":"x","details":"termos_pendentes"}""", HttpStatusCode.Forbidden, json,
                )
                else -> {
                    enviados += operacao
                    respond("""{"code":"erro","message":"x"}""", HttpStatusCode.InternalServerError, json)
                }
            }
        }),
    )

    @Test
    fun `os servicos usam a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = EditarServicosViewModel(
            carregarPerfil = servico::meuPerfilDetalhado,
            listarEspecialidades = { emptyList() },
            definir = servico::definirServicos,
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )
        esperar(tela.carregar())

        esperar(tela.salvar())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.salvar())
        assertEquals(listOf("definir_servicos"), enviados.toList())
    }

    @Test
    fun `a preferencia de chamadas usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = PreferenciasChamadaViewModel(
            carregarPerfil = servico::meuPerfilDetalhado,
            definirPreferencias = servico::definirPreferenciaChamadas,
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )
        esperar(tela.carregar())
        tela.escolherAntecedencia(12)

        esperar(tela.salvar())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.salvar())
        assertEquals(listOf("definir_preferencia_chamadas"), enviados.toList())
    }

    @Test
    fun `aceitar os termos da busca usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s1")
        val tela = BuscaDeProfissionaisViewModel(
            estabelecimentoId = Fixtures.CASA,
            recursoHabilitado = { true },
            buscarProfissionais = servico::buscarProfissionais,
            chamarProfissional = servico::chamarProfissional,
            aceitarTermos = servico::aceitarTermos,
            minhasChamadas = { _, _ -> error("fora deste teste") },
            detalheChamada = { error("fora deste teste") },
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )
        tela.definirFuncao(Fixtures.FUNCAO)
        esperar(tela.buscar())
        assertNotNull(tela.estado.value.estado as? EstadoDaBusca.TermosPendentes)
        guardar("s2")

        esperar(tela.aceitarTermosEBuscar())

        assertEquals(PedidoDaSessao.SEM_SESSAO, (tela.estado.value.estado as EstadoDaBusca.TermosPendentes).erro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.aceitarTermosEBuscar())
        assertEquals(listOf("aceitar_termos"), enviados.toList())
    }
}
