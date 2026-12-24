package br.com.frila.feature.conta

import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ExclusaoDeContaDto
import br.com.frila.core.rede.MarcasDaConta
import br.com.frila.core.rede.ServicoPerfil
import br.com.frila.core.rede.SessaoDaExclusaoMudou
import br.com.frila.core.rede.SituacaoDaConta
import java.io.IOException
import java.time.Instant
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExclusaoDeContaViewModelTest {

    private val sucesso = ExclusaoDeContaDto(
        perfilRemovidoEm = "2026-11-10T12:00:00Z",
        dadosApagadosAte = "2026-11-25",
        turnosCancelados = 2,
    )

    private fun erro(codigo: CodigoErroAPI, original: String = codigo.name.lowercase()) =
        ErroDaApi(codigo = codigo, codigoOriginal = original, detalhes = null, mensagemCrua = original)

    private fun viewModel(
        aoConcluir: () -> Unit = {},
        excluir: suspend () -> ExclusaoDeContaDto = { sucesso },
    ) = ExclusaoDeContaViewModel(
        excluir = excluir,
        aoConcluir = aoConcluir,
        escopo = CoroutineScope(Dispatchers.Unconfined),
    )

    @Test
    fun `sem a caixa marcada o pedido nao sai`() = runBlocking {
        var chamadas = 0
        val vm = viewModel(excluir = { chamadas++; sucesso })

        vm.confirmarExclusao().join()

        assertEquals(0, chamadas)
        assertFalse(vm.estado.value.podeExcluir)
    }

    @Test
    fun `com a caixa marcada exclui, guarda o resultado e avisa o chamador uma vez`() = runBlocking {
        var concluiu = 0
        val vm = viewModel(aoConcluir = { concluiu++ })

        vm.alterarConfirmacao(true)
        vm.confirmarExclusao().join()

        assertEquals(sucesso, vm.estado.value.resultado)
        assertFalse(vm.estado.value.excluindo)
        assertNull(vm.estado.value.mensagemErro)
        assertEquals(1, concluiu)
    }

    @Test
    fun `segundo toque durante o pedido nao dispara um segundo pedido`() = runBlocking {
        val liberar = CompletableDeferred<Unit>()
        var chamadas = 0
        val vm = viewModel(excluir = { chamadas++; liberar.await(); sucesso })

        vm.alterarConfirmacao(true)
        val primeiro = vm.confirmarExclusao()
        assertTrue(vm.estado.value.excluindo)
        val segundo = vm.confirmarExclusao()
        liberar.complete(Unit)
        withTimeout(5_000) {
            primeiro.join()
            segundo.join()
        }

        assertEquals(1, chamadas)
    }

    @Test
    fun `depois de concluida a exclusao nao repete nem aceita desmarcar`() = runBlocking {
        var chamadas = 0
        val vm = viewModel(excluir = { chamadas++; sucesso })
        vm.alterarConfirmacao(true)
        vm.confirmarExclusao().join()

        vm.confirmarExclusao().join()
        vm.alterarConfirmacao(false)

        assertEquals(1, chamadas)
        assertTrue(vm.estado.value.confirmouConsequencias)
    }

    @Test
    fun `administrador_unico mostra a mensagem especifica, nao conclui e permite tentar de novo`() = runBlocking {
        var concluiu = 0
        var falhar = true
        val vm = viewModel(aoConcluir = { concluiu++ }, excluir = {
            if (falhar) throw erro(CodigoErroAPI.ADMINISTRADOR_UNICO) else sucesso
        })
        vm.alterarConfirmacao(true)

        vm.confirmarExclusao().join()

        assertEquals(TextosExclusaoDeConta.ERRO_ADMIN_UNICO, vm.estado.value.mensagemErro)
        assertNull(vm.estado.value.resultado)
        assertFalse(vm.estado.value.excluindo)
        assertEquals(0, concluiu)

        falhar = false
        vm.confirmarExclusao().join()

        assertNull(vm.estado.value.mensagemErro)
        assertNotNull(vm.estado.value.resultado)
        assertEquals(1, concluiu)
    }

    @Test
    fun `sem rede e sessao expirada tem mensagens proprias e o resto cai na generica`() = runBlocking {
        val casos = mapOf(
            CodigoErroAPI.SEM_REDE to TextosExclusaoDeConta.ERRO_SEM_REDE,
            CodigoErroAPI.NAO_AUTENTICADO to TextosExclusaoDeConta.ERRO_SESSAO,
            CodigoErroAPI.DESCONHECIDO to TextosExclusaoDeConta.ERRO_GENERICO,
        )
        casos.forEach { (codigo, mensagem) ->
            val vm = viewModel(excluir = { throw erro(codigo) })
            vm.alterarConfirmacao(true)
            vm.confirmarExclusao().join()
            assertEquals(mensagem, vm.estado.value.mensagemErro, codigo.name)
        }
    }

    @Test
    fun `excecao que nao e ErroDaApi nao deixa a tela travada em excluindo`() = runBlocking {
        val vm = viewModel(excluir = { throw IllegalStateException("corpo html do gateway") })
        vm.alterarConfirmacao(true)

        vm.confirmarExclusao().join()

        assertFalse(vm.estado.value.excluindo)
        // O servidor aceitou e a resposta veio ilegível: sem conferência, não dá para dizer que falhou.
        assertEquals(TextosExclusaoDeConta.NAO_CONFIRMADA, vm.estado.value.mensagemErro)
    }

    private class Conferencia(val situacao: SituacaoDaConta) {
        var vezes = 0
        val esperas = mutableListOf<Long>()
        var concluiu = 0
    }

    /** Pede a exclusão, que falha com [falha] [demorou] segundos depois, e o Auth responde a situação de [c]. */
    private suspend fun falharEConferir(falha: Exception, c: Conferencia, demorou: Long = 0): EstadoExclusaoDeConta {
        var agora = Instant.parse("2026-12-24T12:00:00Z")
        val vm = ExclusaoDeContaViewModel(
            excluir = { agora = agora.plusSeconds(demorou); throw falha },
            aoConcluir = { c.concluiu++ },
            relogio = { agora },
            conferirConta = { c.vezes++; c.situacao },
            esperar = { c.esperas += it },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.alterarConfirmacao(true)
        vm.confirmarExclusao().join()
        return vm.estado.value
    }

    private val prazoVencido get() = erro(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO)
    private val conexaoCaiu get() = erro(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_CONEXAO_INTERROMPIDA)

    @Test
    fun `sem resposta e com a conta apagada, a exclusao concluiu (E4)`() = runBlocking {
        listOf(prazoVencido, conexaoCaiu, IllegalStateException("corpo ilegível"), erro(CodigoErroAPI.DESCONHECIDO)).forEach { falha ->
            val c = Conferencia(SituacaoDaConta.APAGADA)
            val estado = falharEConferir(falha, c)
            assertTrue(estado.concluida, "$falha")
            assertNull(estado.resultado)
            assertNull(estado.mensagemErro)
            assertEquals(1, c.concluiu)
        }
    }

    @Test
    fun `sem resposta, espera o servidor terminar antes de conferir (E4)`() = runBlocking {
        val caiuCedo = Conferencia(SituacaoDaConta.ATIVA)
        assertEquals(TextosExclusaoDeConta.ERRO_GENERICO, falharEConferir(conexaoCaiu, caiuCedo, demorou = 3).mensagemErro)
        assertEquals(listOf(10_500L), caiuCedo.esperas)

        val prazo = Conferencia(SituacaoDaConta.ATIVA)
        falharEConferir(prazoVencido, prazo, demorou = 15)
        assertEquals(emptyList<Long>(), prazo.esperas)
        assertEquals(1, prazo.vezes)
        assertEquals(0, prazo.concluiu)
    }

    @Test
    fun `sem resposta e sem conseguir conferir, a tela nao diz que falhou nem que excluiu (E4)`() = runBlocking {
        val c = Conferencia(SituacaoDaConta.DESCONHECIDA)
        val estado = falharEConferir(prazoVencido, c, demorou = 15)
        assertEquals(TextosExclusaoDeConta.NAO_CONFIRMADA, estado.mensagemErro)
        assertFalse(estado.concluida)
        assertTrue(estado.podeExcluir)
        assertEquals(0, c.concluiu)
    }

    @Test
    fun `401 so vira conta excluida se o Auth confirmar, e sessao vencida continua sessao vencida (E5)`() = runBlocking {
        val apagada = Conferencia(SituacaoDaConta.APAGADA)
        assertTrue(falharEConferir(erro(CodigoErroAPI.NAO_AUTENTICADO), apagada).concluida)
        assertEquals(1, apagada.concluiu)

        val vencida = Conferencia(SituacaoDaConta.DESCONHECIDA)
        val estado = falharEConferir(erro(CodigoErroAPI.NAO_AUTENTICADO), vencida)
        assertEquals(TextosExclusaoDeConta.ERRO_SESSAO, estado.mensagemErro)
        assertFalse(estado.concluida)
        assertEquals(0, vencida.concluiu)
    }

    @Test
    fun `depois de um pedido sem confirmacao, sessao que caiu confere de novo antes de dizer que nada foi excluido`() = runBlocking {
        val esperado = mapOf(
            SituacaoDaConta.APAGADA to null,
            SituacaoDaConta.ATIVA to TextosExclusaoDeConta.SESSAO_MUDOU,
            SituacaoDaConta.DESCONHECIDA to TextosExclusaoDeConta.NAO_CONFIRMADA,
        )
        esperado.forEach { (naSegundaVez, mensagem) ->
            var toques = 0
            var situacao = SituacaoDaConta.DESCONHECIDA
            val vm = ExclusaoDeContaViewModel(
                // O 401 derruba a sessão do aparelho: o segundo toque já não tem com que pedir.
                excluir = { if (toques++ == 0) throw erro(CodigoErroAPI.NAO_AUTENTICADO) else throw SessaoDaExclusaoMudou() },
                conferirConta = { situacao },
                escopo = CoroutineScope(Dispatchers.Unconfined),
            )
            vm.alterarConfirmacao(true)
            vm.confirmarExclusao().join()
            assertEquals(TextosExclusaoDeConta.ERRO_SESSAO, vm.estado.value.mensagemErro)

            situacao = naSegundaVez
            vm.confirmarExclusao().join()

            assertEquals(mensagem, vm.estado.value.mensagemErro, naSegundaVez.name)
            assertEquals(naSegundaVez == SituacaoDaConta.APAGADA, vm.estado.value.concluida, naSegundaVez.name)
        }
    }

    @Test
    fun `depois de um pedido sem confirmacao, ficar sem internet nao vira conta nao excluida`() = runBlocking {
        val falhas = ArrayDeque(listOf(prazoVencido, erro(CodigoErroAPI.SEM_REDE), erro(CodigoErroAPI.ADMINISTRADOR_UNICO), erro(CodigoErroAPI.SEM_REDE)))
        val vm = ExclusaoDeContaViewModel(
            excluir = { throw falhas.removeFirst() },
            conferirConta = { SituacaoDaConta.DESCONHECIDA },
            esperar = { },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.alterarConfirmacao(true)
        suspend fun tocar(): String? { vm.confirmarExclusao().join(); return vm.estado.value.mensagemErro }

        assertEquals(TextosExclusaoDeConta.NAO_CONFIRMADA, tocar())
        assertEquals(TextosExclusaoDeConta.NAO_CONFIRMADA, tocar(), "sem internet, com a dúvida do pedido anterior")
        assertEquals(TextosExclusaoDeConta.ERRO_ADMIN_UNICO, tocar(), "o servidor respondeu: a conta existe")
        assertEquals(TextosExclusaoDeConta.ERRO_SEM_REDE, tocar(), "a dúvida acabou")
    }

    @Test
    fun `a duvida vale para a tela reaberta, e nao passa para outra conta`() = runBlocking {
        suspend fun tocar(marcas: MarcasDaConta, falha: ErroDaApi, outraConta: Boolean = false): String? {
            val vm = ExclusaoDeContaViewModel(
                excluir = { throw falha },
                outraContaNoAparelho = { outraConta },
                conferirConta = { SituacaoDaConta.DESCONHECIDA },
                esperar = { },
                escopo = CoroutineScope(Dispatchers.Unconfined),
                marcas = marcas,
            )
            vm.alterarConfirmacao(true)
            vm.confirmarExclusao().join()
            return vm.estado.value.mensagemErro
        }
        val marcas = MarcasDaConta(null)
        assertEquals(TextosExclusaoDeConta.NAO_CONFIRMADA, tocar(marcas, prazoVencido))
        assertEquals(TextosExclusaoDeConta.NAO_CONFIRMADA, tocar(marcas, erro(CodigoErroAPI.SEM_REDE)), "tela reaberta sem internet")
        assertEquals(TextosExclusaoDeConta.ERRO_ADMIN_UNICO, tocar(marcas, erro(CodigoErroAPI.ADMINISTRADOR_UNICO)))
        assertEquals(TextosExclusaoDeConta.ERRO_SEM_REDE, tocar(marcas, erro(CodigoErroAPI.SEM_REDE)), "a dúvida acabou")

        val daOutra = MarcasDaConta(null)
        tocar(daOutra, prazoVencido, outraConta = true)
        assertFalse(daOutra.exclusaoSemConfirmacao)
    }

    @Test
    fun `recusa clara e pedido que nem saiu nao esperam nem conferem`() = runBlocking {
        listOf(erro(CodigoErroAPI.ADMINISTRADOR_UNICO), erro(CodigoErroAPI.SEM_REDE)).forEach { falha ->
            val c = Conferencia(SituacaoDaConta.APAGADA)
            assertFalse(falharEConferir(falha, c).concluida)
            assertEquals(0, c.vezes)
            assertEquals(emptyList<Long>(), c.esperas)
        }
    }

    @Test
    fun `contra o ServicoPerfil real, 202 conclui e 409 administrador_unico vira a mensagem especifica`() = runBlocking {
        fun servico(status: HttpStatusCode, corpo: String) = ServicoPerfil(
            ClienteSupabase(
                baseUrl = "https://frila.supabase.co",
                apiKey = "chave-teste",
                provedorDeToken = { "cabecalho.${java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"conta-a\"}".toByteArray())}.assinatura-sintetica" },
                engine = MockEngine {
                    respond(corpo, status, headersOf(HttpHeaders.ContentType, "application/json"))
                },
            ),
        )

        val ok = servico(
            HttpStatusCode.Accepted,
            """{"perfil_removido_em":"2026-11-10T12:00:00Z","dados_apagados_ate":"2026-11-25","turnos_cancelados":0}""",
        )
        val vmOk = viewModel(excluir = { ok.excluirConta("conta-a") })
        vmOk.alterarConfirmacao(true)
        vmOk.confirmarExclusao().join()
        assertEquals("2026-11-25", vmOk.estado.value.resultado?.dadosApagadosAte)

        val conflito = servico(HttpStatusCode.Conflict, """{"code":"administrador_unico","message":"transfira"}""")
        val vmErro = viewModel(excluir = { conflito.excluirConta("conta-a") })
        vmErro.alterarConfirmacao(true)
        vmErro.confirmarExclusao().join()
        assertEquals(TextosExclusaoDeConta.ERRO_ADMIN_UNICO, vmErro.estado.value.mensagemErro)
    }

    // ---- 9NpQTfGG: lista os turnos futuros do profissional antes de confirmar ----

    private val agora = Instant.parse("2026-11-20T15:00:00Z")

    private fun turno(id: String, inicio: String, fim: String = "2026-12-31T23:00:00Z", funcao: String = "garçom", contraparte: String = "Bar do Zé") =
        TurnoFuturoDaExclusao(
            id = id, funcao = funcao, contraparte = contraparte,
            inicio = Instant.parse(inicio), fim = Instant.parse(fim), local = "CLS 405 Bloco $id",
        )

    private fun viewModelComTurnos(
        chamadas: MutableList<Int> = mutableListOf(),
        excluir: suspend () -> ExclusaoDeContaDto = { sucesso },
        limitada: Boolean = false,
        consultar: suspend () -> List<TurnoFuturoDaExclusao>,
    ) = ExclusaoDeContaViewModel(
        excluir = excluir,
        consultarTurnos = { chamadas += 1; ConsultaDeTurnosDaExclusao(consultar(), limitada) },
        relogio = { agora },
        escopo = CoroutineScope(Dispatchers.Unconfined),
    )

    private fun ExclusaoDeContaViewModel.ids(): List<String> =
        (estado.value.turnosFuturos as TurnosFuturosDaExclusao.Lista).turnos.map { it.id }

    @Test
    fun `um turno passado e dois futuros listam exatamente os dois futuros, do mais proximo ao mais distante`() = runBlocking {
        val vm = viewModelComTurnos {
            listOf(
                turno("passado", "2026-11-10T20:00:00Z", "2026-11-11T02:00:00Z"),
                turno("distante", "2026-12-20T20:00:00Z"),
                turno("proximo", "2026-11-25T20:00:00Z"),
            )
        }

        vm.carregarTurnos().join()

        assertEquals(listOf("proximo", "distante"), vm.ids())
        val primeiro = (vm.estado.value.turnosFuturos as TurnosFuturosDaExclusao.Lista).turnos.first()
        assertEquals("garçom", primeiro.funcao)
        assertEquals("Bar do Zé", primeiro.contraparte)
        assertEquals("CLS 405 Bloco proximo", primeiro.local)
        assertEquals(Instant.parse("2026-11-25T20:00:00Z"), primeiro.inicio)
    }

    @Test
    fun `turno que comeca exatamente agora ja nao e futuro`() = runBlocking {
        val vm = viewModelComTurnos {
            listOf(turno("agora", "2026-11-20T15:00:00Z"), turno("um-segundo-depois", "2026-11-20T15:00:01Z"))
        }

        vm.carregarTurnos().join()

        assertEquals(listOf("um-segundo-depois"), vm.ids())
    }

    @Test
    fun `a consulta limitada (a da casa) chega a lista, e a do profissional nao e limitada`() = runBlocking {
        val limitada = viewModelComTurnos(limitada = true) { listOf(turno("t", "2026-11-25T20:00:00Z")) }
        limitada.carregarTurnos().join()
        assertEquals(true, (limitada.estado.value.turnosFuturos as TurnosFuturosDaExclusao.Lista).limitada)

        val completa = viewModelComTurnos { listOf(turno("t", "2026-11-25T20:00:00Z")) }
        completa.carregarTurnos().join()
        assertEquals(false, (completa.estado.value.turnosFuturos as TurnosFuturosDaExclusao.Lista).limitada)
    }

    @Test
    fun `sem turnos futuros a lista e vazia, e nao indisponivel`() = runBlocking {
        val vm = viewModelComTurnos { listOf(turno("passado", "2026-11-10T20:00:00Z")) }

        vm.carregarTurnos().join()

        assertEquals(TurnosFuturosDaExclusao.Lista(emptyList()), vm.estado.value.turnosFuturos)
    }

    @Test
    fun `a leitura falhando avisa que a lista esta indisponivel e a exclusao continua liberada`() = runBlocking {
        var excluiu = 0
        for (falha in listOf<Throwable>(erro(CodigoErroAPI.SEM_REDE), erro(CodigoErroAPI.NAO_AUTENTICADO), IOException("x"), IllegalStateException("corpo ilegível"))) {
            val vm = viewModelComTurnos(excluir = { excluiu++; sucesso }) { throw falha }

            vm.carregarTurnos().join()

            assertEquals(TurnosFuturosDaExclusao.Indisponivel, vm.estado.value.turnosFuturos, falha.toString())
            vm.alterarConfirmacao(true)
            assertTrue(vm.estado.value.podeExcluir, "a lista indisponível não bloqueia a exclusão: $falha")
            vm.confirmarExclusao().join()
            assertNotNull(vm.estado.value.resultado, falha.toString())
        }
        assertEquals(4, excluiu)
    }

    @Test
    fun `carregar os turnos nao exclui nada e nao mexe na confirmacao, e abrir duas vezes le uma vez so`() = runBlocking {
        var excluiu = 0
        val leituras = mutableListOf<Int>()
        val vm = viewModelComTurnos(chamadas = leituras, excluir = { excluiu++; sucesso }) { listOf(turno("t", "2026-11-25T20:00:00Z")) }

        vm.carregarTurnos().join()
        vm.carregarTurnos().join()

        assertEquals(0, excluiu)
        assertFalse(vm.estado.value.confirmouConsequencias)
        assertFalse(vm.estado.value.podeExcluir)
        assertEquals(1, leituras.size, "a segunda abertura reaproveita a leitura")
    }

    @Test
    fun `enquanto le, mostra carregando, sem bloquear a confirmacao`() = runBlocking {
        val liberar = CompletableDeferred<Unit>()
        val vm = viewModelComTurnos { liberar.await(); emptyList() }

        val job = vm.carregarTurnos()
        assertEquals(TurnosFuturosDaExclusao.Carregando, vm.estado.value.turnosFuturos)
        vm.alterarConfirmacao(true)
        assertTrue(vm.estado.value.podeExcluir)

        liberar.complete(Unit)
        job.join()
        assertEquals(TurnosFuturosDaExclusao.Lista(emptyList()), vm.estado.value.turnosFuturos)
    }

    @Test
    fun `sem consulta injetada a tela segue so com o texto geral`() = runBlocking {
        val vm = viewModel()

        vm.carregarTurnos().join()

        assertEquals(TurnosFuturosDaExclusao.NaoConsultados, vm.estado.value.turnosFuturos)
    }

    // ---- a exclusão presa à conta que confirmou ----

    @Test
    fun `conta trocada antes do envio avisa que nada foi excluido e nao conclui`() = runBlocking {
        var concluiu = 0
        val vm = viewModel(aoConcluir = { concluiu++ }, excluir = { throw SessaoDaExclusaoMudou() })
        vm.alterarConfirmacao(true)

        vm.confirmarExclusao().join()

        assertEquals(TextosExclusaoDeConta.SESSAO_MUDOU, vm.estado.value.mensagemErro)
        assertNull(vm.estado.value.resultado)
        assertFalse(vm.estado.value.excluindo)
        assertEquals(0, concluiu)
    }

    @Test
    fun `excluida com outra conta ja no aparelho, a tela sabe que a sessao nao e a dela`() = runBlocking {
        val vm = ExclusaoDeContaViewModel(
            excluir = { sucesso },
            outraContaNoAparelho = { true },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.alterarConfirmacao(true)

        vm.confirmarExclusao().join()

        assertNotNull(vm.estado.value.resultado)
        assertTrue(vm.estado.value.outraContaNoAparelho)
    }

    @Test
    fun `falha ao limpar o aparelho depois do aceite nao vira falha da exclusao`() = runBlocking {
        val vm = viewModel(aoConcluir = { throw IOException("cache preso") })
        vm.alterarConfirmacao(true)

        vm.confirmarExclusao().join()

        assertNotNull(vm.estado.value.resultado)
        assertNull(vm.estado.value.mensagemErro)
    }

    @Test
    fun `sem internet, a mensagem e de conexao, a conta continua e da para tentar de novo`() = runBlocking {
        var concluiu = 0
        var semRede = true
        val vm = viewModel(aoConcluir = { concluiu++ }, excluir = { if (semRede) throw erro(CodigoErroAPI.SEM_REDE) else sucesso })
        vm.alterarConfirmacao(true)

        vm.confirmarExclusao().join()

        assertEquals("A conta não foi excluída por falta de conexão. Verifique sua internet e tente novamente.", vm.estado.value.mensagemErro)
        assertEquals(0, concluiu)
        assertTrue(vm.estado.value.podeExcluir)
        semRede = false
        vm.confirmarExclusao().join()
        assertEquals(1, concluiu)
    }
}
