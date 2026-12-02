package br.com.frila.feature.turnos

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.ServicoVagas
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Cartão QpgRwPFM (fatia 2): as observações da vaga (`Vaga.observacoes`) vêm do mesmo `detalhe_vaga` que já traz o responsável do local,
 * então não custam leitura a mais. Presente aparece aparada; ausente, vazia ou em branco não aparece; o histórico não lê nada.
 */
class ObservacoesNosAgendadosTest {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun turno(id: String, estado: String, vagaId: String) = """
        {"id":"$id","posicao_id":"posicao-$id",
         "vaga":{"id":"$vagaId","funcao":"garçom","local":"CLS 405 Bloco C","regiao_administrativa":"Plano Piloto",
                 "inicio_em":"2026-11-01T21:00:00Z","fim_em":"2026-11-02T03:00:00Z","valor_centavos":16000},
         "contraparte":{"id":"e1","tipo":"estabelecimento","nome":"Bar do Zé",
                        "reputacao":{"positivas":1,"total":1,"turnos_considerados":1,"turnos_realizados":1}},
         "contato_visivel_ate":"2026-11-09T03:00:00Z","a_caminho_em":null,"checkin_em":null,"checkin_tipo":null,
         "checkin_distancia_m":null,"checkin_confirmado_em":null,"checkout_em":null,"checkout_distancia_m":null,
         "verificacao":"pendente","valor_acordado_centavos":16000,"pode_avaliar":false,"estado":"$estado",
         "avaliacao":null,"cancelamento":null}
    """.trimIndent()

    /** [observacoes] `null` omite o campo, como o servidor faz quando a casa não escreveu nada. */
    private fun detalhe(vagaId: String, observacoes: String?, responsavel: String = "Carlos Silva") = """
        {"id":"$vagaId","estabelecimento":{"id":"e1","tipo":"estabelecimento","nome":"Bar do Zé",
          "reputacao":{"positivas":1,"total":1,"turnos_considerados":1,"turnos_realizados":1}},
         "funcao":{"id":"f1","nome":"garçom","categoria":"Salão"},"inicio_em":"2026-11-01T21:00:00Z","fim_em":"2026-11-02T03:00:00Z",
         "local":"CLS 405 Bloco C","regiao_administrativa":"Plano Piloto","ponto":{"latitude":-15.79,"longitude":-47.88},
         "valor_centavos":16000,"posicoes":1,"posicoes_abertas":0,
         "inclusos":{"inclui_refeicao":false,"inclui_transporte":false,"exige_material_proprio":false},
         "responsavel_local":"$responsavel",${if (observacoes != null) "\"observacoes\":\"$observacoes\"," else ""}
         "modo":"urgencia","estado":"publicada","oculta":false,"publicado_em":"2026-10-30T12:00:00Z"}
    """.trimIndent()

    private fun viewModel(
        turnos: String,
        observacoesDe: (String) -> String?,
        leituras: MutableList<String>,
        responsavel: String = "Carlos Silva",
    ): MeusTurnosViewModel {
        val engine = MockEngine { request ->
            if (request.url.encodedPath.endsWith("/meus_turnos")) {
                respond(turnos, HttpStatusCode.OK, json)
            } else {
                val vagaId = Json.parseToJsonElement((request.body as TextContent).text).jsonObject["vaga_id"]!!.jsonPrimitive.content
                leituras += vagaId
                respond(detalhe(vagaId, observacoesDe(vagaId), responsavel), HttpStatusCode.OK, json)
            }
        }
        val cliente = ClienteSupabase("https://frila.supabase.co", "chave-teste", engine = engine)
        val vagas = ServicoVagas(cliente)
        val cache = QuemRecebeDasVagas { id ->
            val vaga = vagas.detalheVaga(id)
            QuemRecebeDasVagas.DetalheDoLocal(vaga.responsavelLocal, vaga.observacoes)
        }
        return MeusTurnosViewModel(ServicoTurnos(cliente), escopo = CoroutineScope(Dispatchers.Default), quemRecebeDasVagas = cache)
    }

    private fun agendado(observacoes: String?): Pair<String?, String?> = runBlocking {
        val leituras = Collections.synchronizedList(mutableListOf<String>())
        val vm = viewModel("[${turno("t1", "confirmada", "v1")}]", { observacoes }, leituras)
        vm.carregar().join()
        val item = vm.estado.value.agendados.single()
        item.observacoes to item.observacoesNaTela
    }

    @Test
    fun `observacao presente chega ao item do turno agendado e aparece na tela`() {
        val (lida, naTela) = agendado("Chegar 15 min antes")

        assertEquals("Chegar 15 min antes", lida)
        assertEquals("Chegar 15 min antes", naTela)
    }

    @Test
    fun `observacao presente e aparada`() {
        val (lida, naTela) = agendado("  Entrar pelo portao B  ")

        assertEquals("Entrar pelo portao B", lida)
        assertEquals("Entrar pelo portao B", naTela)
    }

    @Test
    fun `observacao ausente nao aparece`() {
        val (lida, naTela) = agendado(null)

        assertNull(lida)
        assertNull(naTela)
    }

    @Test
    fun `observacao vazia nao aparece`() {
        val (lida, naTela) = agendado("")

        assertNull(lida)
        assertNull(naTela)
    }

    @Test
    fun `observacao so com espacos nao aparece`() {
        val (lida, naTela) = agendado("   ")

        assertNull(lida)
        assertNull(naTela)
    }

    @Test
    fun `a releitura da lista nao faz a observacao sumir`() = runBlocking {
        val leituras = Collections.synchronizedList(mutableListOf<String>())
        val vm = viewModel("[${turno("t1", "confirmada", "v1")}]", { "Chegar 15 min antes" }, leituras)
        vm.carregar().join()

        vm.atualizarSemPiscar().join()

        assertEquals("Chegar 15 min antes", vm.estado.value.agendados.single().observacoesNaTela)
        assertEquals(listOf("v1"), leituras.toList())
    }

    @Test
    fun `observacao presente aparece mesmo sem responsavel no detalhe`() = runBlocking {
        val leituras = Collections.synchronizedList(mutableListOf<String>())
        val vm = viewModel("[${turno("t1", "confirmada", "v1")}]", { "Chegar 15 min antes" }, leituras, responsavel = "")
        vm.carregar().join()

        val item = vm.estado.value.agendados.single()

        assertEquals("Chegar 15 min antes", item.observacoesNaTela)
        assertEquals("Bar do Zé", item.quemRecebeNaTela)
    }

    @Test
    fun `o item so mostra observacao no estado agendado e nunca em branco`() = runBlocking {
        val leituras = Collections.synchronizedList(mutableListOf<String>())
        val vm = viewModel("[${turno("t1", "confirmada", "v1")}]", { "x" }, leituras)
        vm.carregar().join()
        val item = vm.estado.value.agendados.single()

        assertNull(item.copy(observacoes = "   ").observacoesNaTela)
        assertNull(item.copy(observacoes = "").observacoesNaTela)
        assertEquals("Entrar pelo portao B", item.copy(observacoes = "  Entrar pelo portao B ").observacoesNaTela)
        assertNull(item.copy(estado = "cumprida").observacoesNaTela)
    }

    @Test
    fun `o historico nao le nem mostra observacoes e a leitura do agendado e a mesma do responsavel`() = runBlocking {
        val leituras = Collections.synchronizedList(mutableListOf<String>())
        val turnos = "[${turno("t1", "confirmada", "v1")},${turno("h1", "cumprida", "vh1")},${turno("h2", "cancelada", "vh2")}]"
        val vm = viewModel(turnos, { "Chegar 15 min antes" }, leituras)

        vm.carregar().join()

        assertEquals(listOf("v1"), leituras.toList())
        assertEquals("Chegar 15 min antes", vm.estado.value.agendados.single().observacoesNaTela)
        assertEquals(2, vm.estado.value.historicoCompleto.size)
        assertNull(vm.estado.value.historicoCompleto.firstNotNullOfOrNull { it.observacoesNaTela })
    }
}
