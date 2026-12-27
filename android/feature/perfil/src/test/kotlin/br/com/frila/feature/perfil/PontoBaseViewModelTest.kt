package br.com.frila.feature.perfil

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.rede.AlteracaoDoPerfilProfissionalDto
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.DadosDoPerfilProfissionalDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.PerfilProfissionalDto
import br.com.frila.core.rede.ReputacaoDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Ponto base (tela provisória): a região é escolhida numa lista do app e gravada como o iOS grava (criar ou atualizar o perfil). */
class PontoBaseViewModelTest {

    private val planoPiloto = OpcaoDePontoBase("Plano Piloto", Coordenada(-15.793889, -47.882778))
    private val taguatinga = OpcaoDePontoBase("Taguatinga", Coordenada(-15.833333, -48.056944))
    /** Fora do DF: a lista do app só tem regiões do DF, mas o ViewModel não pode depender disso para aceitar e avisar. */
    private val goiania = OpcaoDePontoBase("Goiânia", Coordenada(-16.6869, -49.2648))
    private val garcom = FuncaoDto(id = "f-garcom", nome = "garçom", categoria = "Salão")
    private val cozinheiro = FuncaoDto(id = "f-cozinheiro", nome = "cozinheiro", categoria = "Cozinha")

    private fun perfil(pontoBase: CoordenadaDto?) = PerfilProfissionalDto(
        id = "perfil-1",
        usuarioId = "usuario-1",
        funcoes = listOf(garcom),
        pontoBase = pontoBase,
        reputacao = ReputacaoDto(positivas = 0, total = 0, turnosConsiderados = 0, turnosRealizados = 0),
    )

    private fun erro(codigo: CodigoErroAPI) = ErroDaApi(codigo, codigo.name.lowercase(), null, "teste")

    /** Servidor de mentira: guarda o que foi pedido e responde o que o teste mandar. */
    private inner class Servidor(
        var perfilSalvo: PerfilProfissionalDto? = perfil(pontoBase = null),
        var falhaAoCarregar: ErroDaApi? = null,
        var falhaAoCriar: ErroDaApi? = null,
        var falhaAoAtualizar: ErroDaApi? = null,
    ) {
        val criacoes = mutableListOf<DadosDoPerfilProfissionalDto>()
        val alteracoes = mutableListOf<AlteracaoDoPerfilProfissionalDto>()
        var pedidosDeFuncoes = 0

        fun viewModel(opcoes: List<OpcaoDePontoBase> = listOf(planoPiloto, taguatinga)) = PontoBaseViewModel(
            opcoes = opcoes,
            carregarPerfil = { falhaAoCarregar?.let { throw it }; perfilSalvo ?: throw erro(CodigoErroAPI.NAO_ENCONTRADO) },
            carregarFuncoes = { pedidosDeFuncoes++; listOf(garcom, cozinheiro) },
            criarPerfil = { dados -> criacoes += dados; falhaAoCriar?.let { throw it }; perfil(dados.pontoBase) },
            atualizarPerfil = { alteracao -> alteracoes += alteracao; falhaAoAtualizar?.let { throw it }; perfil(alteracao.pontoBase) },
            escopo = CoroutineScope(Dispatchers.Default),
        )
    }

    @Test
    fun `com perfil sem ponto base mostra as regioes e nenhuma escolhida`() = runBlocking {
        val servidor = Servidor()
        val viewModel = servidor.viewModel()

        viewModel.carregar().join()

        val estado = viewModel.estado.value
        assertFalse(estado.carregando)
        assertEquals(listOf(planoPiloto, taguatinga), estado.opcoes)
        assertNull(estado.escolhida)
        assertFalse(estado.temPontoBaseSalvo)
        assertFalse(estado.semPerfil)
        assertEquals(0, servidor.pedidosDeFuncoes)
    }

    @Test
    fun `ponto base ja salvo que e o centro de uma regiao vem escolhido`() = runBlocking {
        val servidor = Servidor(perfilSalvo = perfil(CoordenadaDto(-15.833333, -48.056944)))
        val viewModel = servidor.viewModel()

        viewModel.carregar().join()

        assertEquals(taguatinga, viewModel.estado.value.escolhida)
        assertTrue(viewModel.estado.value.temPontoBaseSalvo)
    }

    @Test
    fun `ponto base salvo fora da lista fica sem regiao escolhida mas avisa que ha um salvo`() = runBlocking {
        val servidor = Servidor(perfilSalvo = perfil(CoordenadaDto(-15.8280, -47.9780)))
        val viewModel = servidor.viewModel()

        viewModel.carregar().join()

        assertNull(viewModel.estado.value.escolhida)
        assertTrue(viewModel.estado.value.temPontoBaseSalvo)
    }

    @Test
    fun `ponto base salvo fora do DF avisa, sem erro e sem travar a tela`() = runBlocking {
        val servidor = Servidor(perfilSalvo = perfil(CoordenadaDto(-16.6869, -49.2648)))
        val viewModel = servidor.viewModel()

        viewModel.carregar().join()

        val estado = viewModel.estado.value
        assertTrue(estado.avisoForaDoDF)
        assertTrue(estado.temPontoBaseSalvo)
        assertNull(estado.erro)
        assertFalse(estado.carregando)
    }

    @Test
    fun `ponto base salvo dentro do DF nao avisa`() = runBlocking {
        val servidor = Servidor(perfilSalvo = perfil(CoordenadaDto(-15.833333, -48.056944)))
        val viewModel = servidor.viewModel()

        viewModel.carregar().join()

        assertFalse(viewModel.estado.value.avisoForaDoDF)
    }

    @Test
    fun `escolher um ponto fora do DF avisa e salvar continua permitido`() = runBlocking {
        val servidor = Servidor()
        val viewModel = servidor.viewModel(opcoes = listOf(planoPiloto, goiania))
        viewModel.carregar().join()

        viewModel.escolher(goiania)
        assertTrue(viewModel.estado.value.avisoForaDoDF)

        viewModel.salvar().join()

        assertEquals(listOf(AlteracaoDoPerfilProfissionalDto(pontoBase = CoordenadaDto(-16.6869, -49.2648))), servidor.alteracoes)
        assertTrue(viewModel.estado.value.salvo)
        assertNull(viewModel.estado.value.erro)
        assertTrue(viewModel.estado.value.avisoForaDoDF)
    }

    @Test
    fun `escolher uma regiao do DF tira o aviso do ponto salvo fora`() = runBlocking {
        val servidor = Servidor(perfilSalvo = perfil(CoordenadaDto(-16.6869, -49.2648)))
        val viewModel = servidor.viewModel()
        viewModel.carregar().join()

        viewModel.escolher(planoPiloto)

        assertFalse(viewModel.estado.value.avisoForaDoDF)
    }

    @Test
    fun `salvar sem escolher regiao nao chama o servidor e pede o ponto base`() = runBlocking {
        val servidor = Servidor()
        val viewModel = servidor.viewModel()
        viewModel.carregar().join()

        viewModel.salvar().join()

        assertEquals(TextosPontoBase.ERRO_SEM_PONTO_BASE, viewModel.estado.value.erro)
        assertTrue(servidor.alteracoes.isEmpty() && servidor.criacoes.isEmpty())
        assertFalse(viewModel.estado.value.salvo)
    }

    @Test
    fun `com perfil, salvar manda so o ponto base em atualizar_perfil_profissional`() = runBlocking {
        val servidor = Servidor()
        val viewModel = servidor.viewModel()
        viewModel.carregar().join()
        viewModel.escolher(taguatinga)

        viewModel.salvar().join()

        assertEquals(
            listOf(AlteracaoDoPerfilProfissionalDto(pontoBase = CoordenadaDto(-15.833333, -48.056944))),
            servidor.alteracoes,
        )
        assertTrue(servidor.criacoes.isEmpty())
        assertTrue(viewModel.estado.value.salvo)
        assertNull(viewModel.estado.value.erro)
    }

    @Test
    fun `sem perfil a tela pede as funcoes e nao salva sem ao menos uma`() = runBlocking {
        val servidor = Servidor(perfilSalvo = null)
        val viewModel = servidor.viewModel()

        viewModel.carregar().join()
        viewModel.escolher(planoPiloto)
        viewModel.salvar().join()

        val estado = viewModel.estado.value
        assertTrue(estado.semPerfil)
        assertEquals(listOf(garcom, cozinheiro), estado.funcoes)
        assertEquals(TextosPontoBase.ERRO_SEM_FUNCAO, estado.erro)
        assertTrue(servidor.criacoes.isEmpty() && servidor.alteracoes.isEmpty())
    }

    @Test
    fun `sem perfil, salvar cria o perfil com as funcoes, o ponto base e a grade vazia`() = runBlocking {
        val servidor = Servidor(perfilSalvo = null)
        val viewModel = servidor.viewModel()
        viewModel.carregar().join()
        viewModel.escolher(planoPiloto)
        viewModel.alternarFuncao(garcom.id)
        viewModel.alternarFuncao(cozinheiro.id)
        viewModel.alternarFuncao(cozinheiro.id)

        viewModel.salvar().join()

        assertEquals(
            listOf(
                DadosDoPerfilProfissionalDto(
                    funcoes = listOf(garcom.id),
                    pontoBase = CoordenadaDto(-15.793889, -47.882778),
                    disponibilidades = emptyList(),
                ),
            ),
            servidor.criacoes,
        )
        assertTrue(servidor.alteracoes.isEmpty())
        assertTrue(viewModel.estado.value.salvo)
    }

    @Test
    fun `criar que responde perfil_ja_existe grava o ponto base pelo atualizar`() = runBlocking {
        val servidor = Servidor(perfilSalvo = null, falhaAoCriar = erro(CodigoErroAPI.PERFIL_JA_EXISTE))
        val viewModel = servidor.viewModel()
        viewModel.carregar().join()
        viewModel.escolher(taguatinga)
        viewModel.alternarFuncao(garcom.id)

        viewModel.salvar().join()

        assertEquals(
            listOf(AlteracaoDoPerfilProfissionalDto(pontoBase = CoordenadaDto(-15.833333, -48.056944))),
            servidor.alteracoes,
        )
        assertTrue(viewModel.estado.value.salvo)
    }

    @Test
    fun `atualizar que responde nao_encontrado passa a pedir as funcoes para criar o perfil`() = runBlocking {
        val servidor = Servidor(falhaAoAtualizar = erro(CodigoErroAPI.NAO_ENCONTRADO))
        val viewModel = servidor.viewModel()
        viewModel.carregar().join()
        viewModel.escolher(taguatinga)

        viewModel.salvar().join()

        val estado = viewModel.estado.value
        assertTrue(estado.semPerfil)
        assertEquals(listOf(garcom, cozinheiro), estado.funcoes)
        assertEquals(TextosPontoBase.ERRO_SEM_FUNCAO, estado.erro)
        assertFalse(estado.salvo)
        assertEquals(taguatinga, estado.escolhida)
    }

    @Test
    fun `falha ao carregar o perfil mostra o erro e nao trava a tela em carregando`() = runBlocking {
        val servidor = Servidor(falhaAoCarregar = erro(CodigoErroAPI.SEM_REDE))
        val viewModel = servidor.viewModel()

        viewModel.carregar().join()

        assertFalse(viewModel.estado.value.carregando)
        assertEquals(TextosPontoBase.ERRO_SEM_REDE, viewModel.estado.value.erro)
    }

    @Test
    fun `falha ao salvar mostra o erro, sai de salvando e deixa tentar de novo`() = runBlocking {
        val servidor = Servidor(falhaAoAtualizar = erro(CodigoErroAPI.SEM_REDE))
        val viewModel = servidor.viewModel()
        viewModel.carregar().join()
        viewModel.escolher(planoPiloto)

        viewModel.salvar().join()
        assertEquals(TextosPontoBase.ERRO_SEM_REDE, viewModel.estado.value.erro)
        assertFalse(viewModel.estado.value.salvando)
        assertFalse(viewModel.estado.value.salvo)

        servidor.falhaAoAtualizar = null
        viewModel.salvar().join()
        assertTrue(viewModel.estado.value.salvo)
        assertNull(viewModel.estado.value.erro)
    }

    @Test
    fun `resposta que nao e erro da API ao salvar vira mensagem e nao sobe crua`() = runBlocking {
        val viewModel = PontoBaseViewModel(
            opcoes = listOf(planoPiloto),
            carregarPerfil = { perfil(pontoBase = null) },
            carregarFuncoes = { emptyList() },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { throw IllegalStateException("resposta ilegível") },
            escopo = CoroutineScope(Dispatchers.Default),
        )
        viewModel.carregar().join()
        viewModel.escolher(planoPiloto)

        viewModel.salvar().join()

        assertEquals(TextosPontoBase.ERRO_SALVAR, viewModel.estado.value.erro)
        assertFalse(viewModel.estado.value.salvando)
        assertFalse(viewModel.estado.value.salvo)
    }

    @Test
    fun `sem buscador de endereco injetado buscaEnderecoDisponivel fica falso`() {
        val viewModel = Servidor().viewModel()
        assertFalse(viewModel.estado.value.buscaEnderecoDisponivel)
    }

    @Test
    fun `busca de endereco retorna sugestoes, permite escolher e salva ponto exato`() = runBlocking {
        val servidor = Servidor()
        val asaNorte = OpcaoDePontoBase("CLN 405, Asa Norte, Brasília - DF", Coordenada(-15.758, -47.887))
        val consultas = mutableListOf<String>()
        val viewModel = PontoBaseViewModel(
            opcoes = listOf(planoPiloto, taguatinga),
            carregarPerfil = { perfil(pontoBase = null) },
            carregarFuncoes = { listOf(garcom) },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { alteracao -> servidor.alteracoes += alteracao; perfil(alteracao.pontoBase) },
            escopo = CoroutineScope(Dispatchers.Default),
            buscarEnderecos = { consulta -> consultas += consulta; listOf(asaNorte) },
        )
        viewModel.carregar().join()

        assertTrue(viewModel.estado.value.buscaEnderecoDisponivel)
        viewModel.aoMudarConsultaEndereco("  CLN 405  ")
        viewModel.buscarEndereco().join()

        val estadoAposBusca = viewModel.estado.value
        assertEquals(listOf("CLN 405"), consultas)
        assertFalse(estadoAposBusca.buscandoEndereco)
        assertTrue(estadoAposBusca.buscaEnderecoRealizada)
        assertEquals(listOf(asaNorte), estadoAposBusca.sugestoesEndereco)
        assertNull(estadoAposBusca.erroBuscaEndereco)

        viewModel.escolher(asaNorte)
        viewModel.salvar().join()

        assertEquals(CoordenadaDto(-15.758, -47.887), servidor.alteracoes.single().pontoBase)
        assertTrue(viewModel.estado.value.salvo)
    }

    @Test
    fun `busca de endereco vazia ou em branco nao chama buscador e falha exibe mensagem amigavel`() = runBlocking {
        var chamadas = 0
        var falhar = false
        val viewModel = PontoBaseViewModel(
            opcoes = listOf(planoPiloto),
            carregarPerfil = { perfil(pontoBase = null) },
            carregarFuncoes = { emptyList() },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { perfil(it.pontoBase) },
            escopo = CoroutineScope(Dispatchers.Default),
            buscarEnderecos = {
                chamadas++
                if (falhar) throw IllegalStateException("geocoder indisponivel")
                emptyList()
            },
        )
        viewModel.aoMudarConsultaEndereco("   ")
        viewModel.buscarEndereco().join()
        assertEquals(0, chamadas)
        assertFalse(viewModel.estado.value.buscaEnderecoRealizada)

        viewModel.aoMudarConsultaEndereco("Rua Inexistente")
        viewModel.buscarEndereco().join()
        assertEquals(1, chamadas)
        assertTrue(viewModel.estado.value.buscaEnderecoRealizada)
        assertTrue(viewModel.estado.value.sugestoesEndereco.isEmpty())
        assertNull(viewModel.estado.value.erroBuscaEndereco)

        falhar = true
        viewModel.aoMudarConsultaEndereco("Asa Sul")
        viewModel.buscarEndereco().join()
        assertEquals(TextosPontoBase.ERRO_BUSCA_ENDERECO, viewModel.estado.value.erroBuscaEndereco)
        assertFalse(viewModel.estado.value.buscandoEndereco)
    }

    @Test
    fun `escolher sugestao de endereco fora do DF aciona aviso informativo sem bloquear`() = runBlocking {
        val viewModel = PontoBaseViewModel(
            opcoes = listOf(planoPiloto),
            carregarPerfil = { perfil(pontoBase = null) },
            carregarFuncoes = { emptyList() },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { perfil(it.pontoBase) },
            escopo = CoroutineScope(Dispatchers.Default),
            buscarEnderecos = { listOf(goiania) },
        )
        viewModel.carregar().join()
        viewModel.aoMudarConsultaEndereco("Goiânia")
        viewModel.buscarEndereco().join()
        viewModel.escolher(goiania)

        assertTrue(viewModel.estado.value.avisoForaDoDF)
        viewModel.salvar().join()
        assertTrue(viewModel.estado.value.salvo)
    }

    @Test
    fun `editar consulta para outro endereco apos busca concluida limpa sugestoes antigas`() = runBlocking {
        val enderecoA = OpcaoDePontoBase("CLN 405, Asa Norte, Brasília - DF", Coordenada(-15.758, -47.887))
        val viewModel = PontoBaseViewModel(
            opcoes = listOf(planoPiloto, taguatinga),
            carregarPerfil = { perfil(pontoBase = null) },
            carregarFuncoes = { emptyList() },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { perfil(it.pontoBase) },
            escopo = CoroutineScope(Dispatchers.Default),
            buscarEnderecos = { consulta -> if (consulta == "CLN 405") listOf(enderecoA) else emptyList() },
        )
        viewModel.carregar().join()
        viewModel.aoMudarConsultaEndereco("CLN 405")
        viewModel.buscarEndereco().join()
        assertEquals(listOf(enderecoA), viewModel.estado.value.sugestoesEndereco)

        viewModel.aoMudarConsultaEndereco("CLS 202")

        assertTrue(
            viewModel.estado.value.sugestoesEndereco.isEmpty(),
            "Sugestões da consulta antiga não devem permanecer após editar o texto para B",
        )
        assertFalse(viewModel.estado.value.buscaEnderecoRealizada)
    }

    @Test
    fun `limpar consulta apos busca concluida limpa sugestoes antigas`() = runBlocking {
        val enderecoA = OpcaoDePontoBase("CLN 405, Asa Norte, Brasília - DF", Coordenada(-15.758, -47.887))
        val viewModel = PontoBaseViewModel(
            opcoes = listOf(planoPiloto, taguatinga),
            carregarPerfil = { perfil(pontoBase = null) },
            carregarFuncoes = { emptyList() },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { perfil(it.pontoBase) },
            escopo = CoroutineScope(Dispatchers.Default),
            buscarEnderecos = { listOf(enderecoA) },
        )
        viewModel.carregar().join()
        viewModel.aoMudarConsultaEndereco("CLN 405")
        viewModel.buscarEndereco().join()
        assertEquals(listOf(enderecoA), viewModel.estado.value.sugestoesEndereco)

        viewModel.aoMudarConsultaEndereco("")

        assertTrue(
            viewModel.estado.value.sugestoesEndereco.isEmpty(),
            "Sugestões da consulta antiga não devem permanecer após limpar o campo",
        )
        assertFalse(viewModel.estado.value.buscaEnderecoRealizada)
    }

    @Test
    fun `resposta tardia da busca antiga apos editar consulta nao reaparece como sugestao`() = runBlocking {
        val enderecoA = OpcaoDePontoBase("CLN 405, Asa Norte, Brasília - DF", Coordenada(-15.758, -47.887))
        val buscaAIniciada = CompletableDeferred<Unit>()
        val respostaA = CompletableDeferred<List<OpcaoDePontoBase>>()
        val viewModel = PontoBaseViewModel(
            opcoes = listOf(planoPiloto, taguatinga),
            carregarPerfil = { perfil(pontoBase = null) },
            carregarFuncoes = { emptyList() },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { perfil(it.pontoBase) },
            escopo = CoroutineScope(Dispatchers.Default),
            buscarEnderecos = {
                buscaAIniciada.complete(Unit)
                respostaA.await()
            },
        )
        viewModel.carregar().join()
        viewModel.aoMudarConsultaEndereco("CLN 405")

        val jobA = viewModel.buscarEndereco()
        buscaAIniciada.await()

        viewModel.aoMudarConsultaEndereco("CLS 202")
        respostaA.complete(listOf(enderecoA))
        jobA.join()

        assertEquals("CLS 202", viewModel.estado.value.consultaEndereco)
        assertTrue(
            viewModel.estado.value.sugestoesEndereco.isEmpty(),
            "Resposta tardia da busca antiga não deve reaparecer após editar a consulta",
        )
        assertFalse(viewModel.estado.value.buscandoEndereco)
        assertFalse(viewModel.estado.value.buscaEnderecoRealizada)
    }
}
