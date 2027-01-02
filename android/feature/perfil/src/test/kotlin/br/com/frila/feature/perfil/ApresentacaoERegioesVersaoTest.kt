package br.com.frila.feature.perfil

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ApresentacaoDoProfissionalDto
import br.com.frila.core.rede.DefinirRegioesAtendidasDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PerfilProfissionalDetalhadoDto
import br.com.frila.core.rede.RegiaoAdministrativaDto
import br.com.frila.core.rede.ReputacaoDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * `versao_vista` em `definir_regioes_atendidas`: o pedido leva a versão das regiões que a pessoa viu. Com o 409 `perfil_mudou`, as
 * regiões não são gravadas, a tela mostra as salvas e a pessoa escolhe. Servidor sem o campo de versão continua como antes.
 */
class ApresentacaoERegioesVersaoTest {

    private val regioes = listOf(
        RegiaoAdministrativaDto(1, "I", "Plano Piloto", true),
        RegiaoAdministrativaDto(3, "III", "Taguatinga", true),
        RegiaoAdministrativaDto(5, "V", "Ceilândia", true),
    )

    private fun perfil(
        versao: String?,
        ids: List<Int> = listOf(1),
        todoDf: Boolean = false,
        apresentacao: String = "Garçom há 8 anos",
    ) = PerfilProfissionalDetalhadoDto(
        id = "p1", usuarioId = "u1", reputacao = ReputacaoDto(0, 0, null, 0, 0),
        apresentacao = apresentacao,
        regioes = regioes.filter { it.id in ids }, atendeTodoDf = todoDf, versaoDasRegioes = versao,
    )

    private inner class Servidor(var perfil: PerfilProfissionalDetalhadoDto) {
        val apresentacoes = mutableListOf<ApresentacaoDoProfissionalDto>()
        val enviadas = mutableListOf<DefinirRegioesAtendidasDto>()
        val respostas = ArrayDeque<Result<PerfilProfissionalDetalhadoDto>>()
        var falhaDaApresentacao: Throwable? = null

        fun aceitar(resposta: PerfilProfissionalDetalhadoDto) = respostas.addLast(Result.success(resposta))

        fun conflito() = respostas.addLast(
            Result.failure(
                ErroDaApi(codigo = CodigoErroAPI.PERFIL_MUDOU, codigoOriginal = "perfil_mudou", detalhes = "regioes", mensagemCrua = "x"),
            ),
        )

        fun viewModel() = ApresentacaoERegioesViewModel(
            carregarPerfil = { perfil },
            carregarRegioes = { regioes },
            salvarApresentacao = { apresentacoes += it; falhaDaApresentacao?.let { f -> falhaDaApresentacao = null; throw f }; perfil },
            salvarRegioes = { enviadas += it; respostas.removeFirst().getOrThrow() },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
    }

    @Test
    fun `manda a versao lida e, depois de salvar, a versao da resposta`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        servidor.aceitar(perfil("v2", listOf(1, 3)))
        servidor.aceitar(perfil("v3", listOf(1, 3, 5)))

        vm.alternarRegiao(3)
        vm.salvar().join()
        vm.alternarRegiao(5)
        vm.salvar().join()

        assertEquals(listOf("v1", "v2"), servidor.enviadas.map { it.versaoVista })
        assertTrue(vm.estado.value.sucesso)
    }

    @Test
    fun `servidor sem o campo de versao nao recebe versao_vista`() = runBlocking {
        val servidor = Servidor(perfil(null))
        val vm = servidor.viewModel()
        vm.carregar().join()
        servidor.aceitar(perfil(null, listOf(1, 3)))
        vm.alternarRegiao(3)

        vm.salvar().join()

        assertNull(servidor.enviadas.single().versaoVista)
        assertTrue(vm.estado.value.sucesso)
        assertNull(vm.estado.value.conflito)
    }

    @Test
    fun `conflito com a apresentacao gravada fala so das regioes e o proximo salvar nao regrava a apresentacao`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.alterarSobreMim("Texto novo")
        vm.alternarRegiao(3)
        servidor.perfil = perfil("v2", listOf(5), apresentacao = "Texto novo")
        servidor.conflito()

        vm.salvar().join()

        val tela = vm.estado.value
        assertEquals(TextosApresentacaoERegioes.REGIOES_MUDARAM_SEM_SALVAR, tela.conflito?.mensagem)
        assertTrue("Ceilândia" in tela.conflito?.salvoAgora.orEmpty())
        assertEquals(setOf(1, 3), tela.regioesSelecionadas)
        assertFalse(tela.sucesso)
        assertFalse(tela.salvando)
        assertNull(tela.erroGeral)
        vm.salvar().join()
        assertEquals(1, servidor.enviadas.size)

        vm.manterOQueEstaNaTela()
        servidor.aceitar(perfil("v3", listOf(1, 3), apresentacao = "Texto novo"))
        vm.salvar().join()

        assertEquals(1, servidor.apresentacoes.size)
        assertEquals("v2", servidor.enviadas.last().versaoVista)
        assertEquals(listOf(1, 3), servidor.enviadas.last().regioes)
        assertTrue(vm.estado.value.sucesso)
    }

    @Test
    fun `apresentacao mudada depois do conflito e gravada de novo`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.alternarRegiao(3)
        servidor.perfil = perfil("v2", listOf(5))
        servidor.conflito()
        vm.salvar().join()
        vm.manterOQueEstaNaTela()
        vm.alterarSobreMim("Outro texto")
        servidor.aceitar(perfil("v3", listOf(1, 3)))

        vm.salvar().join()

        assertEquals(1, servidor.apresentacoes.size)
    }

    @Test
    fun `apresentacao que a pessoa nao mudou nao e enviada, e nada foi salvo e verdade`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        // Em outro aparelho mudam o "Sobre mim" e as regiões.
        servidor.perfil = perfil("v2", listOf(5), apresentacao = "Mudada em outro aparelho")
        vm.alternarRegiao(3)
        servidor.conflito()

        vm.salvar().join()

        assertTrue(servidor.apresentacoes.isEmpty())
        assertEquals(TextosApresentacaoERegioes.REGIOES_MUDARAM_NADA_SALVO, vm.estado.value.conflito?.mensagem)
        assertEquals("Mudada em outro aparelho", vm.estado.value.sobreMim)
        vm.manterOQueEstaNaTela()
        servidor.aceitar(perfil("v3", listOf(1, 3), apresentacao = "Mudada em outro aparelho"))
        vm.salvar().join()
        assertTrue(servidor.apresentacoes.isEmpty())
        assertTrue(vm.estado.value.sucesso)
    }

    @Test
    fun `voltar a um texto ja enviado envia de novo se o servidor ja tem outro`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.alterarSobreMim("Texto X")
        vm.alternarRegiao(3)
        servidor.perfil = perfil("v2", listOf(5), apresentacao = "Texto X")
        servidor.conflito()
        vm.salvar().join()
        vm.manterOQueEstaNaTela()
        // Em outro aparelho o texto vira Y, e a tela relê.
        servidor.perfil = perfil("v2", listOf(5), apresentacao = "Texto Y")
        vm.carregar().join()
        assertEquals("Texto Y", vm.estado.value.sobreMim)

        vm.alterarSobreMim("Texto X")
        servidor.aceitar(perfil("v3", listOf(1, 3), apresentacao = "Texto X"))
        vm.salvar().join()

        assertEquals(listOf("Texto X", "Texto X"), servidor.apresentacoes.map { it.apresentacao?.jsonPrimitive?.content })
        assertTrue(vm.estado.value.sucesso)
    }

    @Test
    fun `usar o que esta salvo troca so as regioes`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.alternarRegiao(3)
        servidor.perfil = perfil("v2", emptyList(), todoDf = true)
        servidor.conflito()
        vm.salvar().join()

        // Nada mudou na apresentação: nada foi salvo.
        assertEquals(TextosApresentacaoERegioes.REGIOES_MUDARAM_NADA_SALVO, vm.estado.value.conflito?.mensagem)
        assertEquals("Todo o DF", vm.estado.value.conflito?.salvoAgora)

        vm.usarOSalvo()

        assertNull(vm.estado.value.conflito)
        assertTrue(vm.estado.value.atendeTodoDf)
        assertTrue(vm.estado.value.regioesSelecionadas.isEmpty())
        servidor.aceitar(perfil("v3", emptyList(), todoDf = true))
        vm.salvar().join()
        assertEquals("v2", servidor.enviadas.last().versaoVista)
        assertTrue(servidor.enviadas.last().atendeTodoDf)
    }

    @Test
    fun `dois conflitos seguidos mostram sempre as salvas mais novas`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.alternarRegiao(3)
        servidor.perfil = perfil("v2", listOf(5))
        servidor.conflito()
        vm.salvar().join()
        vm.manterOQueEstaNaTela()

        servidor.perfil = perfil("v3", emptyList())
        servidor.conflito()
        vm.salvar().join()

        assertEquals("Nenhuma região", vm.estado.value.conflito?.salvoAgora)
        assertEquals(setOf(1, 3), vm.estado.value.regioesSelecionadas)

        vm.manterOQueEstaNaTela()
        servidor.aceitar(perfil("v4", listOf(1, 3)))
        vm.salvar().join()

        assertEquals(listOf("v1", "v2", "v3"), servidor.enviadas.map { it.versaoVista })
        assertTrue(vm.estado.value.sucesso)
    }

    @Test
    fun `releitura que mudou as regioes que a pessoa esta editando nao avanca a versao`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.alternarRegiao(3)
        servidor.perfil = perfil("v2", listOf(5))

        vm.carregar().join()
        vm.carregar().join()
        servidor.conflito()
        vm.salvar().join()

        assertEquals("v1", servidor.enviadas.single().versaoVista)
        assertEquals(setOf(1, 3), vm.estado.value.regioesSelecionadas)
    }

    @Test
    fun `releitura sem edicao nas regioes atualiza a tela e a versao`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        servidor.perfil = perfil("v2", listOf(5))

        vm.carregar().join()
        servidor.aceitar(perfil("v2", listOf(5)))
        vm.salvar().join()

        assertEquals(setOf(5), vm.estado.value.regioesSelecionadas)
        assertEquals("v2", servidor.enviadas.single().versaoVista)
    }

    @Test
    fun `releitura com o aviso aberto nao troca as regioes antes da escolha`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.alternarRegiao(3)
        servidor.perfil = perfil("v2", listOf(5))
        servidor.conflito()
        vm.salvar().join()
        // De volta ao que tinha lido, só o aviso aberto impede a releitura de trocar a lista.
        vm.alternarRegiao(3)

        vm.carregar().join()

        assertEquals(setOf(1), vm.estado.value.regioesSelecionadas)
        assertTrue(vm.estado.value.conflito != null)
    }

    @Test
    fun `quem nao mexeu nas regioes ve a lista salva e nao tem o que manter`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.alterarSobreMim("Texto novo")
        servidor.perfil = perfil("v2", listOf(5), apresentacao = "Texto novo")
        servidor.conflito()

        vm.salvar().join()

        assertEquals(setOf(5), vm.estado.value.regioesSelecionadas)
        assertEquals(false, vm.estado.value.conflito?.escolher)
        assertEquals("Ceilândia", vm.estado.value.conflito?.salvoAgora)
        servidor.aceitar(perfil("v3", listOf(5), apresentacao = "Texto novo"))
        vm.salvar().join()
        assertEquals("v2", servidor.enviadas.last().versaoVista)
        assertEquals(listOf(5), servidor.enviadas.last().regioes)
        assertNull(vm.estado.value.conflito)
    }

    @Test
    fun `depois de um envio sem resposta, o proximo salvar manda a apresentacao, seja qual for`() = runBlocking {
        val servidor = Servidor(perfil("v1"))
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.alterarSobreMim("Texto X")
        servidor.falhaDaApresentacao = ErroDaApi(
            codigo = CodigoErroAPI.SEM_REDE, codigoOriginal = ErroDaApi.CODIGO_TEMPO_ESGOTADO, detalhes = null, mensagemCrua = "x",
        )
        vm.salvar().join()
        vm.alterarSobreMim("Garçom há 8 anos")
        servidor.aceitar(perfil("v1"))

        vm.salvar().join()

        assertEquals(
            listOf("Texto X", "Garçom há 8 anos"),
            servidor.apresentacoes.map { it.apresentacao?.jsonPrimitive?.content },
        )
        assertTrue(vm.estado.value.sucesso)
    }
}
