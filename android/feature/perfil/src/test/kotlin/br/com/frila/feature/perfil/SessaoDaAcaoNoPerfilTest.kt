package br.com.frila.feature.perfil

import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.PerfilProfissionalDetalhadoDto
import br.com.frila.core.rede.PerfilProfissionalDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ServicoPerfil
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
class SessaoDaAcaoNoPerfilTest {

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

    private var aoReceber: (String) -> Unit = {}
    private val reputacao = ReputacaoDto(positivas = 0, total = 0, turnosConsiderados = 0, turnosRealizados = 0)
    private val perfil = PerfilProfissionalDto(
        id = "p1", usuarioId = "u1", funcoes = listOf(FuncaoDto("f1", "Garçom", "Salão")),
        pontoBase = CoordenadaDto(-15.79, -47.88), reputacao = reputacao,
    )
    private val detalhado = PerfilProfissionalDetalhadoDto(id = "p1", usuarioId = "u1", reputacao = reputacao)

    private val servico = ServicoPerfil(
        ClienteSupabase("https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento, engine = MockEngine { pedido ->
            val operacao = pedido.url.encodedPath.substringAfterLast('/')
            enviados += operacao
            aoReceber(operacao)
            val corpo = if (operacao.endsWith("perfil_profissional") && !operacao.startsWith("atualizar_apresentacao")) {
                ClienteSupabase.jsonFrila.encodeToString(PerfilProfissionalDto.serializer(), perfil)
            } else {
                ClienteSupabase.jsonFrila.encodeToString(PerfilProfissionalDetalhadoDto.serializer(), detalhado)
            }
            respond(corpo, HttpStatusCode.OK, json)
        }),
    )

    private fun apresentacao() = ApresentacaoERegioesViewModel(
        carregarPerfil = { detalhado },
        carregarRegioes = { emptyList() },
        salvarApresentacao = servico::atualizarApresentacaoProfissional,
        salvarRegioes = servico::definirRegioesAtendidas,
        escopo = escopo,
        sessaoDaAcao = { doToque },
    )

    @Test
    fun `apresentacao e regioes usam a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = apresentacao()
        esperar(tela.carregar())
        tela.alterarSobreMim("Texto sintético")

        esperar(tela.salvar())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erroGeral)
        assertEquals("Texto sintético", tela.estado.value.sobreMim)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.salvar())
        assertEquals(listOf("atualizar_apresentacao_profissional", "definir_regioes_atendidas"), enviados.toList())
    }

    @Test
    fun `as regioes usam a sessao de quem pediu a apresentacao`() = runBlocking<Unit> {
        guardar("s1")
        val tela = apresentacao()
        esperar(tela.carregar())
        tela.alterarSobreMim("Texto sintético")
        aoReceber = { guardar("s2") }

        esperar(tela.salvar())

        assertEquals(listOf("atualizar_apresentacao_profissional"), enviados.toList())
        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erroGeral)
    }

    @Test
    fun `funcoes e horarios usam a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val tela = FuncoesEHorariosViewModel(
            carregarPerfil = { perfil },
            carregarFuncoes = { perfil.funcoes },
            criarPerfil = servico::criarPerfilProfissional,
            atualizarPerfil = servico::atualizarPerfilProfissional,
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )
        esperar(tela.carregar())

        esperar(tela.salvar())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.salvar())
        assertEquals(listOf("atualizar_perfil_profissional"), enviados.toList())
    }

    @Test
    fun `o ponto base usa a sessao de quem pediu`() = runBlocking<Unit> {
        guardar("s2")
        val regiao = OpcaoDePontoBase("Plano Piloto", Coordenada(-15.793889, -47.882778))
        val tela = PontoBaseViewModel(
            opcoes = listOf(regiao),
            carregarPerfil = { perfil },
            carregarFuncoes = { perfil.funcoes },
            criarPerfil = servico::criarPerfilProfissional,
            atualizarPerfil = servico::atualizarPerfilProfissional,
            escopo = escopo,
            sessaoDaAcao = { doToque },
        )
        esperar(tela.carregar())
        tela.escolher(regiao)

        esperar(tela.salvar())

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erro)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        esperar(tela.salvar())
        assertEquals(listOf("atualizar_perfil_profissional"), enviados.toList())
    }
}
