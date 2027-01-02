package br.com.frila.feature.perfil

import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.AlteracaoDoPerfilProfissionalDto
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.DadosDoPerfilProfissionalDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.JanelaDeDisponibilidadeDto
import br.com.frila.core.rede.PerfilProfissionalDto
import br.com.frila.core.rede.ReputacaoDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testes unitários do [FuncoesEHorariosViewModel] (Item #17 da Paridade, Lote B).
 * Cobre: estado inicial, sucesso, erro e validação de início < fim.
 */
class FuncoesEHorariosViewModelTest {

    private val garcom = FuncaoDto(id = "f-garcom", nome = "Garçom", categoria = "Salão")
    private val cozinheiro = FuncaoDto(id = "f-cozinheiro", nome = "Cozinheiro", categoria = "Cozinha")
    private val bartender = FuncaoDto(id = "f-bartender", nome = "Bartender", categoria = "Bar")

    private val janelaSegunda = JanelaDeDisponibilidadeDto(diaSemana = 1, inicio = "08:00", fim = "16:00")

    private fun perfilExemplo(funcoes: List<FuncaoDto> = listOf(garcom), janelas: List<JanelaDeDisponibilidadeDto> = listOf(janelaSegunda)) =
        PerfilProfissionalDto(
            id = "perfil-teste",
            usuarioId = "usuario-teste",
            funcoes = funcoes,
            pontoBase = CoordenadaDto(-15.793889, -47.882778),
            disponibilidades = janelas,
            reputacao = ReputacaoDto(positivas = 10, total = 10, turnosConsiderados = 10, turnosRealizados = 10),
        )

    private fun erroApi(codigo: CodigoErroAPI, msg: String = "Erro") =
        ErroDaApi(codigo = codigo, codigoOriginal = codigo.name.lowercase(), detalhes = msg, mensagemCrua = msg)

    private inner class ServidorFalso(
        var perfilSalvo: PerfilProfissionalDto? = perfilExemplo(),
        var falhaCarregarPerfil: ErroDaApi? = null,
        var falhaCarregarFuncoes: ErroDaApi? = null,
        var falhaCriar: ErroDaApi? = null,
        var falhaAtualizar: ErroDaApi? = null,
    ) {
        val criacoes = mutableListOf<DadosDoPerfilProfissionalDto>()
        val atualizacoes = mutableListOf<AlteracaoDoPerfilProfissionalDto>()

        fun viewModel(opcoes: List<OpcaoDePontoBase> = emptyList()) = FuncoesEHorariosViewModel(
            opcoesDePontoBase = opcoes,
            carregarPerfil = {
                falhaCarregarPerfil?.let { throw it }
                perfilSalvo ?: throw erroApi(CodigoErroAPI.NAO_ENCONTRADO, "Perfil não encontrado")
            },
            carregarFuncoes = {
                falhaCarregarFuncoes?.let { throw it }
                listOf(garcom, cozinheiro, bartender)
            },
            criarPerfil = { dados ->
                criacoes += dados
                falhaCriar?.let { throw it }
                perfilExemplo(funcoes = dados.funcoes.map { FuncaoDto(it, it, "Geral") }, janelas = dados.disponibilidades)
            },
            atualizarPerfil = { alt ->
                atualizacoes += alt
                falhaAtualizar?.let { throw it }
                perfilExemplo(
                    funcoes = alt.funcoes?.map { FuncaoDto(it, it, "Geral") } ?: emptyList(),
                    janelas = alt.disponibilidades ?: emptyList(),
                )
            },
            escopo = CoroutineScope(Dispatchers.Default),
        )
    }

    @Test
    fun `estado inicial antes e apos carregar perfil com dados`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()

        // Antes de carregar
        val estadoInicial = vm.estado.value
        assertFalse(estadoInicial.carregando)
        assertFalse(estadoInicial.salvo)
        assertNull(estadoInicial.erro)
        assertTrue(estadoInicial.funcoesDisponiveis.isEmpty())
        assertTrue(estadoInicial.funcoesSelecionadas.isEmpty())

        // Ao carregar
        vm.carregar().join()
        val estadoCarregado = vm.estado.value
        assertFalse(estadoCarregado.carregando)
        assertFalse(estadoCarregado.semPerfil)
        assertEquals(3, estadoCarregado.funcoesDisponiveis.size)
        assertEquals(setOf("f-garcom"), estadoCarregado.funcoesSelecionadas)
        assertEquals(1, estadoCarregado.disponibilidades.size)
        assertEquals(janelaSegunda, estadoCarregado.disponibilidades.first())
    }

    @Test
    fun `carregar quando perfil nao existe (404) marca semPerfil e exibe aviso de ponto base`() = runBlocking {
        val servidor = ServidorFalso(perfilSalvo = null)
        val vm = servidor.viewModel()

        vm.carregar().join()
        val estado = vm.estado.value
        assertFalse(estado.carregando)
        assertTrue(estado.semPerfil)
        assertTrue(estado.precisaDefinirPontoBase)
        assertEquals(TextosFuncoesEHorarios.ERRO_SEM_PONTO_BASE, estado.erro)
        assertEquals(3, estado.funcoesDisponiveis.size)
        assertTrue(estado.funcoesSelecionadas.isEmpty())
        assertTrue(estado.disponibilidades.isEmpty())
    }

    @Test
    fun `validacao aceita janelas noturnas que cruzam a meia-noite como 18h ate 02h`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()

        // 18:00 até 02:00 cruza a meia-noite e deve ser aceito conforme contrato OpenAPI
        val aceitou = vm.adicionarJanela(diaSemana = 6, inicio = "18:00", fim = "02:00")
        assertTrue(aceitou)
        assertNull(vm.estado.value.erroValidacaoHorario)
        assertTrue(vm.estado.value.disponibilidades.any { it.diaSemana == 6 && it.inicio == "18:00" && it.fim == "02:00" })
    }

    @Test
    fun `validacao recusa horarios iguais como 09h ate 09h`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()

        val resultadoIgual = vm.adicionarJanela(diaSemana = 1, inicio = "09:00", fim = "09:00")
        assertFalse(resultadoIgual)
        assertEquals("O horário de início e fim não podem ser iguais.", vm.estado.value.erroValidacaoHorario)
    }

    @Test
    fun `validacao recusa dia da semana fora de 0 a 6`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()

        assertFalse(vm.adicionarJanela(diaSemana = -1, inicio = "08:00", fim = "16:00"))
        assertEquals(TextosFuncoesEHorarios.ERRO_DIA_INVALIDO, vm.estado.value.erroValidacaoHorario)

        assertFalse(vm.adicionarJanela(diaSemana = 7, inicio = "08:00", fim = "16:00"))
        assertEquals(TextosFuncoesEHorarios.ERRO_DIA_INVALIDO, vm.estado.value.erroValidacaoHorario)
    }

    @Test
    fun `adicionar janela duplicada identica e recusada`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()

        // Já existe janelaSegunda (dia 1, 08:00 até 16:00)
        val duplicada = vm.adicionarJanela(diaSemana = 1, inicio = "08:00", fim = "16:00")
        assertFalse(duplicada)
        assertEquals(TextosFuncoesEHorarios.ERRO_JANELA_DUPLICADA, vm.estado.value.erroValidacaoHorario)
    }

    @Test
    fun `adicionar janelas mantem lista ordenada por dia e inicio`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()

        // Remove a janela inicial
        vm.removerJanela(janelaSegunda)

        // Adiciona fora de ordem
        vm.adicionarJanela(diaSemana = 5, inicio = "18:00", fim = "02:00")
        vm.adicionarJanela(diaSemana = 0, inicio = "12:00", fim = "16:00")
        vm.adicionarJanela(diaSemana = 5, inicio = "08:00", fim = "12:00")
        vm.adicionarJanela(diaSemana = 2, inicio = "10:00", fim = "18:00")

        val ordenadas = vm.estado.value.disponibilidades
        assertEquals(4, ordenadas.size)
        assertEquals(0, ordenadas[0].diaSemana)
        assertEquals("12:00", ordenadas[0].inicio)

        assertEquals(2, ordenadas[1].diaSemana)
        assertEquals("10:00", ordenadas[1].inicio)

        assertEquals(5, ordenadas[2].diaSemana)
        assertEquals("08:00", ordenadas[2].inicio)

        assertEquals(5, ordenadas[3].diaSemana)
        assertEquals("18:00", ordenadas[3].inicio)
    }

    @Test
    fun `janelas do mesmo dia e mesmo inicio se ordenam pelo fim`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.removerJanela(janelaSegunda)

        // Entram na ordem inversa da esperada, para que só o fim as ordene.
        vm.adicionarJanela(diaSemana = 1, inicio = "08:00", fim = "16:00")
        vm.adicionarJanela(diaSemana = 1, inicio = "08:00", fim = "09:30")

        assertEquals(listOf("09:30", "16:00"), vm.estado.value.disponibilidades.map { it.fim })
    }

    @Test
    fun `a ordem compara horas e minutos como minutos do dia`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.removerJanela(janelaSegunda)

        // 07:59 vem antes de 08:00 (479 < 480 min); somar hora + minuto daria 66 > 8.
        vm.adicionarJanela(diaSemana = 1, inicio = "08:00", fim = "12:00")
        vm.adicionarJanela(diaSemana = 1, inicio = "07:59", fim = "12:00")

        assertEquals(listOf("07:59", "08:00"), vm.estado.value.disponibilidades.map { it.inicio })
    }

    @Test
    fun `validacao de formato recusa entradas invalidas`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()

        val resultadoInvalido = vm.adicionarJanela(diaSemana = 1, inicio = "abc", fim = "16:00")
        assertFalse(resultadoInvalido)
        assertEquals("Horário inválido. Use o formato HH:mm.", vm.estado.value.erroValidacaoHorario)
    }

    // ---- O8VICMDx: as bordas da hora, como o contrato pede (HoraDoDia ^([01][0-9]|2[0-3]):[0-5][0-9]$) ----

    @Test
    fun `23h59 e a ultima hora aceita, e 24h00 e recusada`() {
        val vm = ServidorFalso().viewModel()

        assertTrue(vm.adicionarJanela(diaSemana = 1, inicio = "22:00", fim = "23:59"))
        assertFalse(vm.adicionarJanela(diaSemana = 2, inicio = "24:00", fim = "02:00"))
        assertEquals(TextosFuncoesEHorarios.ERRO_FORMATO_HORA, vm.estado.value.erroValidacaoHorario)
    }

    @Test
    fun `minuto 60 e recusado`() {
        val vm = ServidorFalso().viewModel()

        assertFalse(vm.adicionarJanela(diaSemana = 3, inicio = "10:60", fim = "12:00"))
        assertEquals(TextosFuncoesEHorarios.ERRO_FORMATO_HORA, vm.estado.value.erroValidacaoHorario)
    }

    @Test
    fun `hora e minuto de um digito ficam com dois digitos na janela`() {
        val vm = ServidorFalso().viewModel()

        assertTrue(vm.adicionarJanela(diaSemana = 2, inicio = "8:5", fim = "9:00"))

        val janela = vm.estado.value.disponibilidades.single { it.diaSemana == 2 }
        assertEquals("08:05", janela.inicio)
        assertEquals("09:00", janela.fim)
    }

    @Test
    fun `a hora de um digito chega ao servidor com dois digitos`() {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        runBlocking { vm.carregar().join() }

        assertTrue(vm.adicionarJanela(diaSemana = 4, inicio = "8:00", fim = "16:30"))
        runBlocking { vm.salvar().join() }

        val enviadas = servidor.atualizacoes.single().disponibilidades.orEmpty()
        assertTrue("enviadas: $enviadas", enviadas.any { it.diaSemana == 4 && it.inicio == "08:00" && it.fim == "16:30" })
    }

    @Test
    fun `adicionar janela valida inclui nova faixa e limpa erro`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()

        val adicionou = vm.adicionarJanela(diaSemana = 2, inicio = "09:00", fim = "18:00")
        assertTrue(adicionou)
        assertNull(vm.estado.value.erroValidacaoHorario)
        assertEquals(2, vm.estado.value.disponibilidades.size)
        assertTrue(vm.estado.value.disponibilidades.any { it.diaSemana == 2 && it.inicio == "09:00" && it.fim == "18:00" })
    }

    @Test
    fun `remover janela remove da lista de disponibilidades`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()

        assertEquals(1, vm.estado.value.disponibilidades.size)
        vm.removerJanela(janelaSegunda)
        assertTrue(vm.estado.value.disponibilidades.isEmpty())
    }

    @Test
    fun `alternar funcao adiciona e remove do conjunto`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()

        // Já tinha f-garcom
        assertTrue("f-garcom" in vm.estado.value.funcoesSelecionadas)

        // Adiciona f-cozinheiro
        vm.alternarFuncao("f-cozinheiro")
        assertTrue("f-cozinheiro" in vm.estado.value.funcoesSelecionadas)
        assertEquals(2, vm.estado.value.funcoesSelecionadas.size)

        // Remove f-garcom
        vm.alternarFuncao("f-garcom")
        assertFalse("f-garcom" in vm.estado.value.funcoesSelecionadas)
        assertEquals(setOf("f-cozinheiro"), vm.estado.value.funcoesSelecionadas)
    }

    @Test
    fun `salvar sem funcoes selecionadas bloqueia e exibe erro`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()

        // Remove garçom ficando sem nenhuma função
        vm.alternarFuncao("f-garcom")
        assertTrue(vm.estado.value.funcoesSelecionadas.isEmpty())

        vm.salvar().join()
        assertEquals("Selecione ao menos uma função.", vm.estado.value.erro)
        assertFalse(vm.estado.value.salvo)
        assertTrue(servidor.atualizacoes.isEmpty())
    }

    @Test
    fun `salvar com sucesso atualiza perfil existente`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()

        vm.alternarFuncao("f-bartender")
        vm.salvar().join()

        assertTrue(vm.estado.value.salvo)
        assertNull(vm.estado.value.erro)
        assertEquals(1, servidor.atualizacoes.size)
        val alt = servidor.atualizacoes.first()
        assertEquals(listOf("f-garcom", "f-bartender"), alt.funcoes)
        assertEquals(listOf(janelaSegunda), alt.disponibilidades)
    }

    @Test
    fun `salvar quando semPerfil e sem ponto base nao cria perfil e exibe erro`() = runBlocking {
        val servidor = ServidorFalso(perfilSalvo = null)
        val vm = servidor.viewModel()
        vm.carregar().join()

        vm.alternarFuncao("f-cozinheiro")
        vm.adicionarJanela(diaSemana = 5, inicio = "18:00", fim = "23:00")
        vm.salvar().join()

        assertFalse(vm.estado.value.salvo)
        assertEquals(TextosFuncoesEHorarios.ERRO_SEM_PONTO_BASE, vm.estado.value.erro)
        assertTrue(servidor.criacoes.isEmpty())
        assertTrue(servidor.atualizacoes.isEmpty())
    }

    @Test
    fun `erro da API ao carregar funcoes exibe mensagem de erro no estado`() = runBlocking {
        val servidor = ServidorFalso(falhaCarregarFuncoes = erroApi(CodigoErroAPI.SEM_REDE, "Sem conexão"))
        val vm = servidor.viewModel()

        vm.carregar().join()
        assertFalse(vm.estado.value.carregando)
        // Antes o teste esperava o texto cru do fixture ("Sem conexão" em `details`); o servidor manda ali o campo do contrato.
        assertEquals(TextosFuncoesEHorarios.ERRO_SEM_REDE, vm.estado.value.erro)
    }

    @Test
    fun `erro da API ao salvar exibe mensagem de erro no estado`() = runBlocking {
        val servidor = ServidorFalso(falhaAtualizar = erroApi(CodigoErroAPI.SEM_PERMISSAO, "Não autorizado"))
        val vm = servidor.viewModel()
        vm.carregar().join()

        vm.salvar().join()
        assertFalse(vm.estado.value.salvo)
        // Antes o teste esperava o texto cru do fixture ("Não autorizado" em `details`).
        assertEquals(TextosFuncoesEHorarios.ERRO_SEM_PERMISSAO, vm.estado.value.erro)
    }

    // ── Erro do servidor vira texto fixo, como o iOS (MensagemDoErroAPI.texto), cartão fZPgZzWu ─────────────────

    /** Como o servidor manda: o campo do contrato em `details` e a mensagem técnica em `message`, nunca texto de tela. */
    private fun erroDoServidor(codigo: CodigoErroAPI, detalhes: String? = "funcoes") =
        ErroDaApi(codigo = codigo, codigoOriginal = codigo.name.lowercase(), detalhes = detalhes, mensagemCrua = "violates check constraint")

    @Test
    fun `salvar recusado mostra o texto fixo do iOS, nunca o campo nem a mensagem crua do servidor`() = runBlocking {
        val casos = listOf(
            erroDoServidor(CodigoErroAPI.CAMPO_INVALIDO) to TextosFuncoesEHorarios.ERRO_GENERICO,
            erroDoServidor(CodigoErroAPI.CAMPO_OBRIGATORIO, detalhes = null) to TextosFuncoesEHorarios.ERRO_GENERICO,
            erroDoServidor(CodigoErroAPI.SEM_REDE, detalhes = null) to TextosFuncoesEHorarios.ERRO_SEM_REDE,
            erroDoServidor(CodigoErroAPI.NAO_AUTENTICADO, detalhes = null) to TextosFuncoesEHorarios.ERRO_SESSAO,
            erroDoServidor(CodigoErroAPI.SEM_PERMISSAO) to TextosFuncoesEHorarios.ERRO_SEM_PERMISSAO,
            erroDoServidor(CodigoErroAPI.PERFIL_INCOMPATIVEL) to TextosFuncoesEHorarios.ERRO_SEM_PERMISSAO,
            erroDoServidor(CodigoErroAPI.LIMITE_EXCEDIDO) to TextosFuncoesEHorarios.ERRO_LIMITE,
        )
        for ((erro, esperado) in casos) {
            val vm = ServidorFalso(falhaAtualizar = erro).viewModel()
            vm.carregar().join()
            vm.salvar().join()
            assertEquals(erro.codigo.name, esperado, vm.estado.value.erro)
            assertFalse(vm.estado.value.salvando)
        }
    }

    @Test
    fun `carregar recusado mostra o texto fixo do iOS, nunca o campo nem a mensagem crua do servidor`() = runBlocking {
        val vm = ServidorFalso(falhaCarregarPerfil = erroDoServidor(CodigoErroAPI.CAMPO_INVALIDO)).viewModel()
        vm.carregar().join()
        assertEquals(TextosFuncoesEHorarios.ERRO_GENERICO, vm.estado.value.erro)

        val semRede = ServidorFalso(falhaCarregarFuncoes = erroDoServidor(CodigoErroAPI.SEM_REDE, detalhes = null)).viewModel()
        semRede.carregar().join()
        assertEquals(TextosFuncoesEHorarios.ERRO_SEM_REDE, semRede.estado.value.erro)
    }

    // ───── criação do perfil com o ponto base na mesma tela (#1434) ─────

    private val guara = OpcaoDePontoBase("Guará", Coordenada(-15.8267, -47.9218))

    @Test
    fun `sem perfil e com regioes para escolher, a tela cria o perfil em vez de mostrar erro`() = runBlocking {
        val vm = ServidorFalso(perfilSalvo = null).viewModel(listOf(guara))

        vm.carregar().join()

        assertTrue(vm.estado.value.criandoPerfil)
        assertFalse(vm.estado.value.precisaDefinirPontoBase)
        assertNull(vm.estado.value.erro)
    }

    @Test
    fun `criar pede a funcao e depois o ponto base, sem ir ao servidor`() = runBlocking {
        val servidor = ServidorFalso(perfilSalvo = null)
        val vm = servidor.viewModel(listOf(guara))
        vm.carregar().join()

        vm.salvar().join()
        assertEquals("Selecione ao menos uma função.", vm.estado.value.erro)
        vm.alternarFuncao("f-garcom")
        vm.salvar().join()
        assertEquals("Informe o ponto base.", vm.estado.value.erro)
        assertTrue(servidor.criacoes.isEmpty())
    }

    @Test
    fun `criar envia funcoes, ponto base e horarios de uma vez`() = runBlocking {
        val servidor = ServidorFalso(perfilSalvo = null)
        val vm = servidor.viewModel(listOf(guara))
        vm.carregar().join()
        vm.alternarFuncao("f-garcom")
        vm.escolherPontoBase(guara)
        vm.adicionarJanela(1, "08:00", "16:00")

        vm.salvar().join()

        val enviado = servidor.criacoes.single()
        assertEquals(listOf("f-garcom"), enviado.funcoes)
        assertEquals(CoordenadaDto(-15.8267, -47.9218), enviado.pontoBase)
        assertEquals(listOf(janelaSegunda), enviado.disponibilidades)
        assertTrue(vm.estado.value.salvo)
    }

    @Test
    fun `perfil que ja existe e o envio anterior que gravou, e a criacao termina`() = runBlocking {
        val vm = ServidorFalso(perfilSalvo = null, falhaCriar = erroApi(CodigoErroAPI.PERFIL_JA_EXISTE)).viewModel(listOf(guara))
        vm.carregar().join()
        vm.alternarFuncao("f-garcom")
        vm.escolherPontoBase(guara)

        vm.salvar().join()

        assertTrue(vm.estado.value.salvo)
        assertNull(vm.estado.value.erro)
    }

    @Test
    fun `criar sem internet mostra a falha e guarda as escolhas`() = runBlocking {
        val vm = ServidorFalso(perfilSalvo = null, falhaCriar = erroApi(CodigoErroAPI.SEM_REDE)).viewModel(listOf(guara))
        vm.carregar().join()
        vm.alternarFuncao("f-garcom")
        vm.escolherPontoBase(guara)

        vm.salvar().join()

        assertFalse(vm.estado.value.salvo)
        assertEquals(TextosFuncoesEHorarios.ERRO_SEM_REDE, vm.estado.value.erro)
        assertEquals(guara, vm.estado.value.pontoBaseEscolhido)
        assertEquals(setOf("f-garcom"), vm.estado.value.funcoesSelecionadas)
    }

    @Test
    fun `buscarFuncao ignora termo curto e devolve sinonimos do servidor`() = runBlocking {
        val chamadas = mutableListOf<String>()
        val vm = FuncoesEHorariosViewModel(
            carregarPerfil = { perfilExemplo(janelas = emptyList()) },
            carregarFuncoes = { listOf(garcom, bartender) },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { perfilExemplo() },
            escopo = CoroutineScope(Dispatchers.Default),
            resolverFuncoes = { termo -> chamadas += termo; listOf(garcom) },
        )
        vm.carregar().join()

        vm.aoMudarBuscaFuncao("a")
        vm.buscarFuncao().join()
        assertTrue(chamadas.isEmpty())
        assertTrue(vm.estado.value.sugestoesFuncao.isEmpty())

        vm.aoMudarBuscaFuncao("  garconete  ")
        vm.buscarFuncao().join()
        assertEquals(listOf("garconete"), chamadas)
        assertEquals(listOf(garcom), vm.estado.value.sugestoesFuncao)
        assertNull(vm.estado.value.erroBuscaFuncao)
        assertFalse(vm.estado.value.buscandoFuncao)
    }

    @Test
    fun `buscarFuncao trata erro sem travar estado`() = runBlocking {
        val vm = FuncoesEHorariosViewModel(
            carregarPerfil = { perfilExemplo(janelas = emptyList()) },
            carregarFuncoes = { listOf(garcom) },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { perfilExemplo() },
            escopo = CoroutineScope(Dispatchers.Default),
            resolverFuncoes = { throw erroApi(CodigoErroAPI.SEM_REDE) },
        )
        vm.carregar().join()

        vm.aoMudarBuscaFuncao("diarista")
        vm.buscarFuncao().join()

        assertFalse(vm.estado.value.buscandoFuncao)
        assertTrue(vm.estado.value.sugestoesFuncao.isEmpty())
        assertEquals(TextosFuncoesEHorarios.ERRO_SEM_REDE, vm.estado.value.erroBuscaFuncao)
    }

    @Test
    fun `editarJanela substitui faixa existente e recusa duplicata de outra janela`() = runBlocking {
        val janela1 = JanelaDeDisponibilidadeDto(diaSemana = 1, inicio = "08:00", fim = "12:00")
        val janela2 = JanelaDeDisponibilidadeDto(diaSemana = 1, inicio = "18:00", fim = "22:00")
        val vm = ServidorFalso(perfilSalvo = perfilExemplo(janelas = listOf(janela1, janela2))).viewModel()
        vm.carregar().join()

        vm.iniciarEdicaoJanela(janela1)
        assertEquals(janela1, vm.estado.value.janelaEmEdicao)

        assertFalse(vm.editarJanela(janela1, 1, "18:00", "22:00"))
        assertEquals(TextosFuncoesEHorarios.ERRO_JANELA_DUPLICADA, vm.estado.value.erroValidacaoHorario)
        assertEquals(janela1, vm.estado.value.janelaEmEdicao)

        assertTrue(vm.editarJanela(janela1, 1, "09:00", "13:00"))
        assertNull(vm.estado.value.janelaEmEdicao)
        assertEquals(
            listOf(JanelaDeDisponibilidadeDto(1, "09:00", "13:00"), janela2),
            vm.estado.value.disponibilidades,
        )

        vm.iniciarEdicaoJanela(janela2)
        vm.cancelarEdicaoJanela()
        assertNull(vm.estado.value.janelaEmEdicao)
    }

    @Test
    fun `trocar busca diarista para garcom limpa faxina e descarta resposta tardia`() = runBlocking {
        val faxina = FuncaoDto(id = "f-faxina", nome = "Faxina", categoria = "Limpeza")
        val buscaDiaristaIniciada = CompletableDeferred<Unit>()
        val respostaDiarista = CompletableDeferred<List<FuncaoDto>>()
        val vm = FuncoesEHorariosViewModel(
            carregarPerfil = { perfilExemplo(janelas = emptyList()) },
            carregarFuncoes = { listOf(garcom, faxina) },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { perfilExemplo() },
            escopo = CoroutineScope(Dispatchers.Default),
            resolverFuncoes = { termo ->
                if (termo == "diarista") {
                    buscaDiaristaIniciada.complete(Unit)
                    respostaDiarista.await()
                } else {
                    listOf(garcom)
                }
            },
        )
        vm.carregar().join()

        vm.aoMudarBuscaFuncao("diarista")
        val jobDiarista = vm.buscarFuncao()
        buscaDiaristaIniciada.await()

        vm.aoMudarBuscaFuncao("garçom")
        assertFalse(vm.estado.value.buscandoFuncao)
        assertTrue(vm.estado.value.sugestoesFuncao.isEmpty())

        respostaDiarista.complete(listOf(faxina))
        jobDiarista.join()
        assertTrue(vm.estado.value.sugestoesFuncao.isEmpty())

        vm.buscarFuncao().join()
        assertEquals(listOf(garcom), vm.estado.value.sugestoesFuncao)
        assertFalse(vm.estado.value.sugestoesFuncao.contains(faxina))
    }

    @Test
    fun `trocar termo apos busca concluida invalida sugestoes antigas de diarista`() = runBlocking {
        val faxina = FuncaoDto(id = "f-faxina", nome = "Faxina", categoria = "Limpeza")
        val vm = FuncoesEHorariosViewModel(
            carregarPerfil = { perfilExemplo(janelas = emptyList()) },
            carregarFuncoes = { listOf(garcom, faxina) },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { perfilExemplo() },
            escopo = CoroutineScope(Dispatchers.Default),
            resolverFuncoes = { termo -> if (termo == "diarista") listOf(faxina) else listOf(garcom) },
        )
        vm.carregar().join()

        vm.aoMudarBuscaFuncao("diarista")
        vm.buscarFuncao().join()
        assertEquals(listOf(faxina), vm.estado.value.sugestoesFuncao)

        vm.aoMudarBuscaFuncao("garçom")
        assertTrue(vm.estado.value.sugestoesFuncao.isEmpty())
    }

    @Test
    fun `limpar busca durante requisicao suspensa descarta resposta tardia`() = runBlocking {
        val faxina = FuncaoDto(id = "f-faxina", nome = "Faxina", categoria = "Limpeza")
        val iniciada = CompletableDeferred<Unit>()
        val resposta = CompletableDeferred<List<FuncaoDto>>()
        val vm = FuncoesEHorariosViewModel(
            carregarPerfil = { perfilExemplo(janelas = emptyList()) },
            carregarFuncoes = { listOf(faxina) },
            criarPerfil = { error("não deve criar") },
            atualizarPerfil = { perfilExemplo() },
            escopo = CoroutineScope(Dispatchers.Default),
            resolverFuncoes = {
                iniciada.complete(Unit)
                resposta.await()
            },
        )
        vm.carregar().join()

        vm.aoMudarBuscaFuncao("diarista")
        val job = vm.buscarFuncao()
        iniciada.await()

        vm.aoMudarBuscaFuncao("")
        resposta.complete(listOf(faxina))
        job.join()

        assertEquals("", vm.estado.value.buscaFuncao)
        assertFalse(vm.estado.value.buscandoFuncao)
        assertTrue(vm.estado.value.sugestoesFuncao.isEmpty())
    }

    @Test
    fun `remover janela em edicao encerra edicao e impede recriacao ao salvar`() = runBlocking {
        val janela1 = JanelaDeDisponibilidadeDto(diaSemana = 1, inicio = "08:00", fim = "12:00")
        val janela2 = JanelaDeDisponibilidadeDto(diaSemana = 1, inicio = "18:00", fim = "22:00")
        val servidor = ServidorFalso(perfilSalvo = perfilExemplo(janelas = listOf(janela1, janela2)))
        val vm = servidor.viewModel()
        vm.carregar().join()

        vm.iniciarEdicaoJanela(janela1)
        assertEquals(janela1, vm.estado.value.janelaEmEdicao)

        vm.removerJanela(janela1)
        assertNull(vm.estado.value.janelaEmEdicao)
        assertEquals(listOf(janela2), vm.estado.value.disponibilidades)

        assertFalse(vm.editarJanela(janela1, 1, "09:00", "13:00"))
        assertEquals(listOf(janela2), vm.estado.value.disponibilidades)

        vm.salvar().join()
        assertEquals(listOf(janela2), servidor.atualizacoes.single().disponibilidades)
        assertTrue(vm.estado.value.salvo)
    }

    @Test
    fun `releitura mantem a funcao que a pessoa marcou e atualiza os horarios que ela nao tocou`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()
        vm.alternarFuncao("f-cozinheiro")

        val janelaSabado = JanelaDeDisponibilidadeDto(diaSemana = 6, inicio = "10:00", fim = "14:00")
        servidor.perfilSalvo = perfilExemplo(janelas = listOf(janelaSabado))
        vm.carregar().join()

        assertEquals(setOf("f-garcom", "f-cozinheiro"), vm.estado.value.funcoesSelecionadas)
        assertEquals(listOf(janelaSabado), vm.estado.value.disponibilidades)
    }

    @Test
    fun `releitura mantem o horario que a pessoa acrescentou e atualiza as funcoes que ela nao tocou`() = runBlocking {
        val servidor = ServidorFalso()
        val vm = servidor.viewModel()
        vm.carregar().join()
        assertTrue(vm.adicionarJanela(diaSemana = 2, inicio = "18:00", fim = "22:00"))

        servidor.perfilSalvo = perfilExemplo(funcoes = listOf(bartender))
        vm.carregar().join()

        assertEquals(setOf("f-bartender"), vm.estado.value.funcoesSelecionadas)
        assertEquals(listOf(1, 2), vm.estado.value.disponibilidades.map { it.diaSemana })
    }
}
