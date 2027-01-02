package br.com.frila.feature.chamadas.profissional

import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * `versao_vista` em `definir_servicos`: o pedido leva a versão do que a pessoa viu. Com o 409 `perfil_mudou`, nada é gravado, a tela
 * mostra o que está salvo e a pessoa escolhe. Servidor sem o campo de versão continua como antes.
 */
class EditarServicosVersaoTest {

    private fun servico(funcao: String, centavos: Long) =
        """{"funcao":$funcao,"unidade":"diaria","valor_centavos":$centavos,"horas_incluidas":8}"""

    private fun garcom(centavos: Long) = servico(Fixtures.funcaoJson, centavos)

    private fun barman(centavos: Long) = servico(Fixtures.barmanJson, centavos)

    private fun perfil(
        versao: String?,
        servicos: List<String> = listOf(garcom(15_000)),
        funcoes: List<String> = listOf(Fixtures.funcaoJson, Fixtures.barmanJson),
    ): String {
        val base = Fixtures.perfilDetalhadoJson(funcoes = funcoes, servicos = servicos)
        return if (versao == null) base else base.dropLast(1) + ",\"versao_dos_servicos\":\"" + versao + "\"}"
    }

    /** O que `meu_perfil_detalhado` responde agora; `definir_servicos` responde o que o teste enfileirar. */
    private class Servidor(var perfil: String) {
        val respostas = ArrayDeque<Pair<HttpStatusCode, String>>()
        var leituraFalha = false
        private val cabecalhos = headersOf(HttpHeaders.ContentType, "application/json")

        val rede = RedeDeTeste().apply {
            resposta("/rpc/meu_perfil_detalhado") {
                if (leituraFalha) {
                    respond("""{"code":"erro","message":"x"}""", HttpStatusCode.InternalServerError, cabecalhos)
                } else {
                    respond(this@Servidor.perfil, HttpStatusCode.OK, cabecalhos)
                }
            }
            resposta("/rpc/definir_servicos") {
                val (status, corpo) = respostas.removeFirst()
                respond(corpo, status, cabecalhos)
            }
        }

        fun aceitar(corpo: String) = respostas.addLast(HttpStatusCode.OK to corpo)

        fun conflito() = respostas.addLast(HttpStatusCode.Conflict to Fixtures.erro("perfil_mudou", "servicos"))

        fun enviados(): List<JsonObject> = rede.doCaminho("/rpc/definir_servicos").map { it.corpo!! }
    }

    private fun viewModel(servidor: Servidor) = EditarServicosViewModel(
        carregarPerfil = servidor.rede.servico::meuPerfilDetalhado,
        listarEspecialidades = { emptyList() },
        definir = servidor.rede.servico::definirServicos,
        escopo = CoroutineScope(Dispatchers.Unconfined),
    )

    private fun JsonObject.versao(): String? = get("versao_vista")?.jsonPrimitive?.content

    private fun JsonObject.valores(): List<Long> =
        getValue("servicos").jsonArray.map { it.jsonObject.getValue("valor_centavos").jsonPrimitive.content.toLong() }

    private fun valores(vm: EditarServicosViewModel) = vm.estado.value.rascunhos.map { it.valor }

    private fun EditarServicosViewModel.digitarValorDoGarcom(valor: String) = editar(Fixtures.FUNCAO) { it.copy(valor = valor) }

    @Test
    fun `manda a versao lida e, depois de salvar, a versao da resposta`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = viewModel(servidor)
        vm.carregar().join()
        servidor.aceitar(perfil("v2", listOf(garcom(20_000))))
        servidor.aceitar(perfil("v3", listOf(garcom(25_000))))

        vm.digitarValorDoGarcom("200")
        vm.salvar().join()
        vm.digitarValorDoGarcom("250")
        vm.salvar().join()

        assertEquals(listOf("v1", "v2"), servidor.enviados().map { it.versao() })
        assertTrue(vm.estado.value.sucesso)
    }

    @Test
    fun `servidor sem o campo de versao nao recebe versao_vista`() = runBlocking {
        val servidor = Servidor(perfil(null))
        val vm = viewModel(servidor)
        vm.carregar().join()
        servidor.aceitar(perfil(null))
        vm.digitarValorDoGarcom("200")

        vm.salvar().join()

        assertFalse("versao_vista" in servidor.enviados().single())
        assertTrue(vm.estado.value.sucesso)
        assertNull(vm.estado.value.conflito)
    }

    private suspend fun comConflito(servidor: Servidor, vm: EditarServicosViewModel) {
        vm.carregar().join()
        vm.digitarValorDoGarcom("200")
        servidor.perfil = perfil("v2", listOf(garcom(18_000), barman(9_000)))
        servidor.conflito()
        vm.salvar().join()
    }

    @Test
    fun `no conflito nada e trocado, a tela diz o que esta salvo e nao envia antes da escolha`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = viewModel(servidor)

        comConflito(servidor, vm)

        val tela = vm.estado.value
        assertFalse(tela.salvando)
        assertFalse(tela.sucesso)
        assertNull(tela.erro)
        assertEquals("200", tela.rascunhos[0].valor)
        assertFalse(tela.rascunhos[1].habilitado)
        val salvo = tela.conflito.orEmpty()
        assertTrue("Garçom" in salvo && "180,00" in salvo, salvo)
        assertTrue("Barman" in salvo && "90,00" in salvo, salvo)

        vm.salvar().join()
        vm.carregar().join()

        assertEquals(1, servidor.enviados().size)
        assertEquals("200", vm.estado.value.rascunhos[0].valor)
    }

    @Test
    fun `usar o que esta salvo troca a tela e o proximo salvar leva a versao nova`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = viewModel(servidor)
        comConflito(servidor, vm)

        vm.usarOSalvo()

        assertNull(vm.estado.value.conflito)
        assertEquals(listOf("180,00", "90,00"), valores(vm))

        servidor.aceitar(perfil("v3", listOf(garcom(18_000), barman(9_000))))
        vm.salvar().join()

        assertEquals("v2", servidor.enviados().last().versao())
        assertEquals(listOf(18_000L, 9_000L), servidor.enviados().last().valores())
    }

    @Test
    fun `manter o que esta na tela so fecha o aviso, e quem grava e o salvar`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = viewModel(servidor)
        comConflito(servidor, vm)

        vm.manterOQueEstaNaTela()

        assertNull(vm.estado.value.conflito)
        // O Garçom ela mudou; o Barman, não: acompanha o que está salvo.
        assertEquals(listOf("200", "90,00"), valores(vm))
        assertEquals(1, servidor.enviados().size)

        servidor.aceitar(perfil("v3", listOf(garcom(20_000), barman(9_000))))
        vm.salvar().join()

        assertEquals("v2", servidor.enviados().last().versao())
        assertEquals(listOf(20_000L, 9_000L), servidor.enviados().last().valores())
    }

    private fun barmanComInclui(inclui: String) = barman(9_000).dropLast(1) + ",\"inclui\":\"" + inclui + "\"}"

    private fun JsonObject.inclui(linha: Int): String? =
        getValue("servicos").jsonArray[linha].jsonObject["inclui"]?.jsonPrimitive?.content

    @Test
    fun `manter nao grava por cima do que mudou numa linha em que a pessoa nao mexeu`() = runBlocking {
        val servidor = Servidor(perfil("v1", listOf(garcom(15_000), barmanComInclui("Coqueteleira"))))
        val vm = viewModel(servidor)
        vm.carregar().join()
        vm.digitarValorDoGarcom("200")
        servidor.perfil = perfil("v2", listOf(garcom(15_000), barmanComInclui("Coqueteleira e gelo")))
        servidor.conflito()
        vm.salvar().join()

        // O resumo mostra função e preço, iguais aos da tela: a frase avisa que há mais.
        assertTrue(TextosChamadaProfissional.OUTROS_DETALHES in vm.estado.value.conflito.orEmpty(), vm.estado.value.conflito)
        assertEquals("Coqueteleira", vm.estado.value.rascunhos[1].inclui)

        vm.manterOQueEstaNaTela()

        assertEquals("200", vm.estado.value.rascunhos[0].valor)
        assertEquals("Coqueteleira e gelo", vm.estado.value.rascunhos[1].inclui)
        servidor.aceitar(perfil("v3", listOf(garcom(20_000), barmanComInclui("Coqueteleira e gelo"))))
        vm.salvar().join()
        assertEquals("v2", servidor.enviados().last().versao())
        assertEquals("Coqueteleira e gelo", servidor.enviados().last().inclui(1))
    }

    @Test
    fun `sem diferenca fora do resumo a frase dos outros detalhes nao aparece`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = viewModel(servidor)

        comConflito(servidor, vm)

        val salvo = vm.estado.value.conflito.orEmpty()
        assertTrue("180,00" in salvo, salvo)
        assertFalse(TextosChamadaProfissional.OUTROS_DETALHES in salvo, salvo)
    }

    @Test
    fun `dois conflitos seguidos mostram sempre o salvo mais novo`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = viewModel(servidor)
        comConflito(servidor, vm)
        vm.manterOQueEstaNaTela()

        servidor.perfil = perfil("v3", listOf(garcom(31_000)))
        servidor.conflito()
        vm.salvar().join()

        assertTrue("310,00" in vm.estado.value.conflito.orEmpty())
        assertEquals("200", vm.estado.value.rascunhos[0].valor)

        vm.manterOQueEstaNaTela()
        servidor.aceitar(perfil("v4", listOf(garcom(20_000))))
        vm.salvar().join()

        assertEquals(listOf("v1", "v2", "v3"), servidor.enviados().map { it.versao() })
        assertTrue(vm.estado.value.sucesso)
    }

    @Test
    fun `releitura que mudou o que a pessoa esta editando nao avanca a versao`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = viewModel(servidor)
        vm.carregar().join()
        vm.digitarValorDoGarcom("200")
        servidor.perfil = perfil("v2", listOf(garcom(18_000)))

        vm.carregar().join()
        // A segunda releitura já conhece o valor novo: mesmo assim ele nunca apareceu na tela.
        vm.carregar().join()
        servidor.conflito()
        vm.salvar().join()

        assertEquals("v1", servidor.enviados().single().versao())
        assertEquals("200", vm.estado.value.rascunhos[0].valor)
    }

    @Test
    fun `releitura que mudou so o que a pessoa nao tocou atualiza a tela e a versao`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = viewModel(servidor)
        vm.carregar().join()
        vm.digitarValorDoGarcom("200")
        servidor.perfil = perfil("v2", listOf(garcom(15_000), barman(9_000)))

        vm.carregar().join()

        assertEquals(listOf("200", "90,00"), valores(vm))
        servidor.aceitar(perfil("v3", listOf(garcom(20_000), barman(9_000))))
        vm.salvar().join()
        assertEquals("v2", servidor.enviados().single().versao())
    }

    @Test
    fun `depois de salvar, a mudanca em outro servico ainda atualiza a versao`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = viewModel(servidor)
        vm.carregar().join()
        // Digitado sem os centavos: o servidor devolve "200,00".
        vm.digitarValorDoGarcom("200")
        servidor.aceitar(perfil("v2", listOf(garcom(20_000))))
        vm.salvar().join()
        vm.digitarValorDoGarcom("250")
        servidor.perfil = perfil("v3", listOf(garcom(20_000), barman(9_000)))

        vm.carregar().join()
        servidor.aceitar(perfil("v4", listOf(garcom(25_000), barman(9_000))))
        vm.salvar().join()

        assertEquals(listOf("v1", "v3"), servidor.enviados().map { it.versao() })
    }

    @Test
    fun `depois de trocar as funcoes, abrir de novo rele o perfil antes de gravar`() = runBlocking {
        val servidor = Servidor(perfil("v1", funcoes = listOf(Fixtures.funcaoJson)))
        val vm = viewModel(servidor)
        vm.carregar().join()
        servidor.perfil = perfil("v2", servicos = emptyList(), funcoes = listOf(Fixtures.barmanJson))

        vm.carregar().join()

        assertEquals(listOf("Barman"), vm.estado.value.rascunhos.map { it.funcao.nome })
        servidor.aceitar(perfil("v2", servicos = emptyList(), funcoes = listOf(Fixtures.barmanJson)))
        vm.salvar().join()
        assertEquals("v2", servidor.enviados().single().versao())
    }

    @Test
    fun `se a releitura do conflito falhar, fica o aviso e a versao de antes`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = viewModel(servidor)
        vm.carregar().join()
        vm.digitarValorDoGarcom("200")
        servidor.leituraFalha = true
        servidor.conflito()

        vm.salvar().join()

        assertEquals(TextosChamadaProfissional.SERVICOS_MUDARAM, vm.estado.value.erro)
        assertNull(vm.estado.value.conflito)
        assertFalse(vm.estado.value.salvando)

        servidor.leituraFalha = false
        servidor.perfil = perfil("v2", listOf(garcom(18_000)))
        servidor.conflito()
        vm.salvar().join()

        assertEquals(listOf("v1", "v1"), servidor.enviados().map { it.versao() })
        assertTrue("180,00" in vm.estado.value.conflito.orEmpty())
    }
}
