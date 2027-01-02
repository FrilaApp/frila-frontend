package br.com.frila.feature.equipe.casa

import br.com.frila.core.dominio.modelo.PapelMembro
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.ServicoMembros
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
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Cada ação usa a sessão de quem a pediu. */
class SessaoDaAcaoNaAdministracaoTest {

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

    private var leiturasDeMembros = 0
    private var leiturasDeConvites = 0
    private var aoLerMembros: () -> HttpStatusCode = { HttpStatusCode.OK }
    private var estadoDaAcao = HttpStatusCode.OK

    private val membros = ServicoMembros(
        ClienteSupabase(
            "https://frila.supabase.co", "chave-teste", armazenamentoDeSessao = armazenamento,
            engine = MockEngine { pedido ->
                var estado = HttpStatusCode.OK
                val corpo = when (val operacao = pedido.url.encodedPath.substringAfterLast('/')) {
                    "membros_do_estabelecimento" -> {
                        leiturasDeMembros++
                        estado = aoLerMembros()
                        """[{"membro_id":"m1","nome":"Ana","papel":"administrador","desde":"2026-11-01T12:00:00Z","e_voce":true},
                            {"membro_id":"m2","nome":"Beto","papel":"operador","desde":"2026-11-01T12:00:00Z","e_voce":false}]"""
                    }
                    "convites_do_estabelecimento" -> {
                        leiturasDeConvites++
                        "[]"
                    }
                    else -> {
                        enviados += operacao
                        estado = estadoDaAcao
                        if (operacao == "remover_membro") {
                            """{"status":"membro_removido","removido":true,"estabelecimento_id":"e1","membro_id":"m2"}"""
                        } else {
                            """{"status":"administracao_transferida","estabelecimento_id":"e1","novo_admin_id":"m2","papel":"administrador"}"""
                        }
                    }
                }
                respond(if (estado == HttpStatusCode.OK) corpo else "", estado, json)
            },
        ),
    )

    private suspend fun tela() = EquipeDaCasaViewModel(
        estabelecimentoId = "e1",
        papel = PapelMembro.ADMINISTRADOR,
        listar = membros::listarMembrosDaCasa,
        convidar = membros::convidarMembro,
        remover = membros::removerMembro,
        transferir = membros::transferirAdministracao,
        montarLink = { "link" },
        escopo = escopo,
        convitesLigados = true,
        listarConvites = membros::listarConvites,
        sessaoDaAcao = { doToque },
    ).also { esperar(it.carregar()) }

    private fun EquipeDaCasaViewModel.outraPessoa() =
        (estado.value.lista as ListaDaEquipe.Conteudo).membros.single { !it.eVoce }

    private suspend fun EquipeDaCasaViewModel.agir(acao: AcaoSobreMembro) {
        pedirConfirmacao(acao, outraPessoa())
        esperar(confirmar())
    }

    private suspend fun cadaAcaoUsaASessao(acao: AcaoSobreMembro, operacao: String) {
        guardar("s1")
        val tela = tela()
        guardar("s2")

        tela.agir(acao)

        assertEquals(PedidoDaSessao.SEM_SESSAO, tela.estado.value.erroDaAcao)
        assertNull(tela.estado.value.agindoEm)
        assertEquals(emptyList<String>(), enviados.toList())
        guardar("s1")
        tela.agir(acao)
        assertEquals(listOf(operacao), enviados.toList())
    }

    @Test
    fun `transferir a administracao usa a sessao de quem pediu`() = runBlocking<Unit> {
        cadaAcaoUsaASessao(AcaoSobreMembro.TRANSFERIR, "transferir_administracao")
    }

    @Test
    fun `remover o membro usa a sessao de quem pediu`() = runBlocking<Unit> {
        cadaAcaoUsaASessao(AcaoSobreMembro.REMOVER, "remover_membro")
    }

    @Test
    fun `depois de remover alguem os convites sao relidos`() = runBlocking<Unit> {
        guardar("s1")
        val tela = tela()
        val antes = leiturasDeConvites

        tela.agir(AcaoSobreMembro.REMOVER)

        assertEquals(antes + 1, leiturasDeConvites)
    }

    @Test
    fun `transferencia sem resposta rele quem administra antes de aceitar nova tentativa`() = runBlocking<Unit> {
        guardar("s1")
        val tela = tela()
        estadoDaAcao = HttpStatusCode.BadGateway
        var ocupadaNaReleitura = false
        aoLerMembros = {
            ocupadaNaReleitura = tela.estado.value.ocupado
            HttpStatusCode.BadRequest
        }

        tela.agir(AcaoSobreMembro.TRANSFERIR)

        assertTrue(ocupadaNaReleitura, "nenhuma ação sai antes de a releitura terminar")
        assertTrue(tela.estado.value.lista is ListaDaEquipe.Erro, "sem releitura, a lista antiga não oferece ação")
        assertNull(tela.estado.value.agindoEm)
        assertEquals(2, leiturasDeMembros)
        aoLerMembros = { HttpStatusCode.OK }
        esperar(tela.carregar())
        assertTrue(tela.estado.value.lista is ListaDaEquipe.Conteudo)
    }
}
