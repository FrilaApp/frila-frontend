package br.com.frila.feature.equipe.casa

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.PapelMembro
import br.com.frila.core.rede.AdministracaoTransferidaDto
import br.com.frila.core.rede.ConviteCanceladoDto
import br.com.frila.core.rede.ConviteMembroDto
import br.com.frila.core.rede.ConvitePendenteDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.MembroRemovidoDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Convites pendentes da casa: a chave do servidor, o cancelar e o que a tela pode afirmar. */
class ConvitesPendentesViewModelTest {

    private val casa = "11111111-1111-4111-8111-111111111111"
    private val a = ConvitePendenteDto("conv-a", "a@exemplo.com", "operador", "2026-12-27T12:00:00Z", "2027-01-03T12:00:00Z")
    private val b = ConvitePendenteDto("conv-b", "b@exemplo.com", "administrador", "2026-12-26T12:00:00Z", "2027-01-02T12:00:00Z")

    private fun erro(codigo: CodigoErroAPI, original: String = codigo.name.lowercase(), detalhes: String? = null) =
        ErroDaApi(codigo, original, detalhes, "x")

    private val semResposta = erro(CodigoErroAPI.SEM_REDE)

    private inner class Servidor {
        var pendentes = listOf(a, b)
        var falhaDaLista: Throwable? = null
        var falhaDoConvite: Throwable? = null
        var falhaDoCancelar: Throwable? = null
        var leituras = 0
        var leiturasDeMembros = 0
        val cancelados = mutableListOf<String>()

        fun viewModel(
            ligado: Boolean = true,
            papel: PapelMembro = PapelMembro.ADMINISTRADOR,
            listar: (suspend () -> List<ConvitePendenteDto>)? = null,
        ) = EquipeDaCasaViewModel(
            estabelecimentoId = casa,
            papel = papel,
            listar = { leiturasDeMembros++; emptyList() },
            convidar = { id, email, papelConvidado ->
                falhaDoConvite?.let { throw it }
                ConviteMembroDto("conv-a", "ab".repeat(32), "2027-01-03T12:00:00Z", id, email, papelConvidado)
            },
            remover = { id, membro -> MembroRemovidoDto("membro_removido", true, id, membro) },
            transferir = { id, novo -> AdministracaoTransferidaDto("administracao_transferida", id, novo, null, "administrador") },
            montarLink = { "https://frilabr.com/app/convite#$it" },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            convitesLigados = ligado,
            listarConvites = {
                leituras++
                falhaDaLista?.let { throw it }
                listar?.invoke() ?: pendentes
            },
            cancelarConvite = { id ->
                cancelados += id
                falhaDoCancelar?.let { throw it }
                pendentes = pendentes.filterNot { it.conviteId == id }
                ConviteCanceladoDto(id, true)
            },
        )
    }

    private fun EquipeDaCasaViewModel.pendentes() = (estado.value.convites as ConvitesDaEquipe.Conteudo).convites.map { it.conviteId }

    private fun EquipeDaCasaViewModel.cancelar(id: String) = runBlocking {
        pedirCancelamento((estado.value.convites as ConvitesDaEquipe.Conteudo).convites.first { it.conviteId == id })
        confirmarCancelamento().join()
    }

    private fun EquipeDaCasaViewModel.convidarAlguem() = runBlocking {
        editarEmail("a@exemplo.com")
        gerarConvite().join()
    }

    private fun pronto(servidor: Servidor) = servidor.viewModel().also { runBlocking { it.carregarConvites().join() } }

    @Test
    fun `com a chave desligada nao ha lista nem pedido novo, nem depois de convidar`() = runBlocking {
        val servidor = Servidor()
        val vm = servidor.viewModel(ligado = false)

        vm.carregarConvites().join()
        vm.convidarAlguem()

        assertEquals(ConvitesDaEquipe.Oculto, vm.estado.value.convites)
        assertEquals(0, servidor.leituras)
        assertNotNull(vm.estado.value.convite)
    }

    @Test
    fun `quem nao administra nao pede os convites`() = runBlocking {
        val servidor = Servidor()
        val vm = servidor.viewModel(papel = PapelMembro.OPERADOR)

        vm.carregarConvites().join()

        assertEquals(0, servidor.leituras)
        assertEquals(ConvitesDaEquipe.Oculto, vm.estado.value.convites)
    }

    @Test
    fun `servidor sem a funcao ou conta de profissional deixam a tela como antes, e outra falha avisa`() {
        listOf(erro(CodigoErroAPI.DESCONHECIDO, "PGRST202"), erro(CodigoErroAPI.PERFIL_INCOMPATIVEL, "perfil_incompativel")).forEach { falha ->
            val vm = pronto(Servidor().apply { falhaDaLista = falha })
            assertEquals(ConvitesDaEquipe.Oculto, vm.estado.value.convites)
        }
        val vm = pronto(Servidor().apply { falhaDaLista = semResposta })
        assertEquals(ConvitesDaEquipe.Erro(TextosEquipeDaCasa.ERRO_DOS_CONVITES), vm.estado.value.convites)
    }

    @Test
    fun `a releitura que falha nao apaga a lista, mas a da como desatualizada`() = runBlocking {
        val servidor = Servidor()
        val vm = pronto(servidor)
        servidor.falhaDaLista = semResposta

        vm.carregarConvites().join()

        assertEquals(listOf("conv-a", "conv-b"), vm.pendentes())
        assertEquals(true, vm.lista().desatualizada)
    }

    @Test
    fun `primeiro convite com a releitura falhando nao passa por lista vazia atual`() = runBlocking {
        val servidor = Servidor().apply { pendentes = emptyList() }
        val vm = pronto(servidor)
        servidor.falhaDaLista = semResposta

        vm.convidarAlguem()

        assertNotNull(vm.estado.value.convite)
        assertEquals(true, vm.lista().desatualizada)
    }

    @Test
    fun `a resposta velha que chega depois da nova nao vale, com sucesso ou com falha`() = runBlocking {
        listOf(Result.success(listOf(a)), Result.failure(semResposta)).forEach { velha ->
            val presa = CompletableDeferred<List<ConvitePendenteDto>>()
            var pedidos = 0
            val vm = Servidor().viewModel(listar = { if (pedidos++ == 0) presa.await() else listOf(b) })
            val primeira = vm.carregarConvites()
            vm.carregarConvites().join()

            velha.fold(presa::complete, presa::completeExceptionally)
            primeira.join()

            assertEquals(listOf("conv-b"), vm.pendentes(), "resposta velha: $velha")
            assertEquals(false, vm.lista().desatualizada, "resposta velha: $velha")
        }
    }

    @Test
    fun `cancelar tira o convite da lista, avisa e some com o link gerado dele`() {
        val servidor = Servidor()
        val vm = pronto(servidor)
        vm.convidarAlguem()

        vm.cancelar("conv-a")

        assertEquals(listOf("conv-a"), servidor.cancelados)
        assertEquals(listOf("conv-b"), vm.pendentes())
        assertEquals(ResultadoDoCancelamento(TextosEquipeDaCasa.CONVITE_CANCELADO, true), vm.estado.value.resultadoDoCancelamento)
        assertNull(vm.estado.value.convite)
    }

    @Test
    fun `cancelar outro convite deixa o link gerado na tela`() {
        val vm = pronto(Servidor())
        vm.convidarAlguem()

        vm.cancelar("conv-b")

        assertNotNull(vm.estado.value.convite)
    }

    @Test
    fun `depois de cancelar, com ou sem resposta, convidar sem resposta nao traz o link de volta`() {
        listOf(null, semResposta).forEach { falhaDoCancelar ->
            val servidor = Servidor()
            val vm = pronto(servidor)
            vm.convidarAlguem()
            servidor.falhaDoCancelar = falhaDoCancelar
            vm.cancelar("conv-a")
            servidor.falhaDoConvite = semResposta

            vm.convidarAlguem()

            assertNull(vm.estado.value.convite, "falha do cancelamento: $falhaDoCancelar")
            assertNull(vm.estado.value.resultadoDoCancelamento, "o aviso do envio anterior sai")
        }
    }

    @Test
    fun `sem resposta nao afirma nada, e a lista relida decide o que dizer`() {
        val ainda = Servidor().apply { falhaDoCancelar = semResposta }
        val vmAinda = pronto(ainda)
        vmAinda.cancelar("conv-a")
        assertEquals(TextosEquipeDaCasa.CANCELAMENTO_SEM_RESPOSTA, vmAinda.estado.value.resultadoDoCancelamento?.texto)
        assertEquals(listOf("conv-a", "conv-b"), vmAinda.pendentes())

        val saiu = Servidor()
        val vmSaiu = pronto(saiu)
        saiu.falhaDoCancelar = semResposta
        saiu.pendentes = listOf(b)
        vmSaiu.cancelar("conv-a")
        assertEquals(TextosEquipeDaCasa.CONVITE_NAO_PENDENTE, vmSaiu.estado.value.resultadoDoCancelamento?.texto)

        val semLista = Servidor()
        val vmSemLista = pronto(semLista)
        semLista.falhaDoCancelar = semResposta
        semLista.falhaDaLista = semResposta
        vmSemLista.cancelar("conv-a")
        assertEquals(TextosEquipeDaCasa.CANCELAMENTO_SEM_RESPOSTA, vmSemLista.estado.value.resultadoDoCancelamento?.texto)
    }

    private fun EquipeDaCasaViewModel.lista() = estado.value.convites as ConvitesDaEquipe.Conteudo

    @Test
    fun `sem resposta e com a releitura falhando, a lista e dada como desatualizada ate uma leitura que de certo`() = runBlocking {
        val servidor = Servidor()
        val vm = pronto(servidor)
        servidor.falhaDoCancelar = semResposta
        servidor.falhaDaLista = semResposta

        vm.cancelar("conv-a")

        assertEquals(true, vm.lista().desatualizada)
        assertEquals(TextosEquipeDaCasa.CANCELAMENTO_SEM_RESPOSTA, vm.estado.value.resultadoDoCancelamento?.texto)
        vm.pedirCancelamento(vm.lista().convites.first())
        assertNull(vm.estado.value.conviteACancelar, "na lista desatualizada não se cancela")
        vm.carregarConvites().join()
        assertEquals(true, vm.lista().desatualizada)

        servidor.falhaDaLista = null
        servidor.pendentes = listOf(b)
        vm.carregarConvites().join()

        assertEquals(ConvitesDaEquipe.Conteudo(vm.lista().convites, desatualizada = false), vm.lista())
        assertEquals(listOf("conv-b"), vm.pendentes())
    }

    @Test
    fun `convite cancelado nao fica junto do erro de e-mail vazio`() = runBlocking {
        val vm = pronto(Servidor())
        vm.cancelar("conv-a")

        vm.gerarConvite().join()

        assertEquals(TextosEquipeDaCasa.EMAIL_INVALIDO, vm.estado.value.erroDoEmail)
        assertNull(vm.estado.value.resultadoDoCancelamento)
    }

    @Test
    fun `cada recusa tem a sua mensagem, e o ja aceito rele quem faz parte`() {
        val casos = listOf(
            erro(CodigoErroAPI.DESCONHECIDO, "convite_ja_aceito") to TextosEquipeDaCasa.CONVITE_JA_ACEITO,
            erro(CodigoErroAPI.DESCONHECIDO, "convite_expirado") to TextosEquipeDaCasa.CONVITE_EXPIRADO,
            erro(CodigoErroAPI.NAO_ENCONTRADO) to TextosEquipeDaCasa.CONVITE_NAO_PENDENTE,
            erro(CodigoErroAPI.SEM_PERMISSAO, detalhes = "conta_suspensa") to TextosEquipeDaCasa.CONTA_SUSPENSA_NO_CONVITE,
        )
        casos.forEach { (falha, texto) ->
            val servidor = Servidor().apply { falhaDoCancelar = falha }
            val vm = pronto(servidor)

            vm.cancelar("conv-a")

            assertEquals(ResultadoDoCancelamento(texto, false), vm.estado.value.resultadoDoCancelamento)
            assertEquals(if (texto == TextosEquipeDaCasa.CONVITE_JA_ACEITO) 1 else 0, servidor.leiturasDeMembros, texto)
        }
    }

    @Test
    fun `perder a administracao no cancelamento tira tudo da tela`() {
        val vm = pronto(Servidor().apply { falhaDoCancelar = erro(CodigoErroAPI.SEM_PERMISSAO) })

        vm.cancelar("conv-a")

        assertEquals(null, vm.estado.value.papel)
        assertEquals(ConvitesDaEquipe.Oculto, vm.estado.value.convites)
    }
}
