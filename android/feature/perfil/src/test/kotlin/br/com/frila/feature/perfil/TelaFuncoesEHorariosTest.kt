package br.com.frila.feature.perfil

import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.designsystem.componentes.TextosConfirmarSaida
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.JanelaDeDisponibilidadeDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp")
class TelaFuncoesEHorariosTest {

    @get:Rule
    val rule = createComposeRule()

    private val garcom = FuncaoDto(id = "f-garcom", nome = "Garçom", categoria = "Salão")
    private val cozinheiro = FuncaoDto(id = "f-cozinheiro", nome = "Cozinheiro", categoria = "Cozinha")
    private val janelaSegunda = JanelaDeDisponibilidadeDto(diaSemana = 1, inicio = "08:00", fim = "16:00")

    private val estadoPadrao = EstadoFuncoesEHorarios(
        funcoesDisponiveis = listOf(garcom, cozinheiro),
        funcoesSelecionadas = setOf("f-garcom"),
        disponibilidades = listOf(janelaSegunda),
        diaSelecionado = 1,
    )

    private class Eventos {
        val funcoesAlternadas = mutableListOf<String>()
        val diasSelecionados = mutableListOf<Int>()
        val janelasAdicionadas = mutableListOf<Triple<Int, String, String>>()
        val janelasRemovidas = mutableListOf<JanelaDeDisponibilidadeDto>()
        var salvou = 0
        var tentouRecarregar = 0
        var voltou = 0
    }

    private fun montar(estado: EstadoFuncoesEHorarios = estadoPadrao, eventos: Eventos = Eventos()): Eventos {
        rule.setContent {
            FrilaTheme {
                ConteudoFuncoesEHorarios(
                    estado = estado,
                    aoAlternarFuncao = { eventos.funcoesAlternadas += it },
                    aoSelecionarDia = { eventos.diasSelecionados += it },
                    aoAdicionarJanela = { dia, ini, fim ->
                        eventos.janelasAdicionadas += Triple(dia, ini, fim)
                        true
                    },
                    aoRemoverJanela = { eventos.janelasRemovidas += it },
                    aoSalvar = { eventos.salvou++ },
                    aoTentarRecarregar = { eventos.tentouRecarregar++ },
                    aoVoltar = { eventos.voltou++ },
                )
            }
        }
        return eventos
    }

    @Test
    fun `renderiza titulo funcoes do catalogo e seletor de dias`() {
        montar()

        rule.onNodeWithText("Funções e horários").assertIsDisplayed()
        rule.onNodeWithText("Funções exercidas").assertIsDisplayed()
        rule.onNodeWithText("Garçom").assertIsDisplayed()
        rule.onNodeWithText("Cozinheiro").assertIsDisplayed()
        rule.onNodeWithText("Disponibilidade semanal").assertIsDisplayed()
        rule.onNodeWithTag("dia-1").assertIsSelected()
    }

    @Test
    fun `tocar em funcao avisa callback para alternar`() {
        val eventos = montar()

        rule.onNodeWithTag("chip-funcao-f-cozinheiro").performClick()
        assertEquals(listOf("f-cozinheiro"), eventos.funcoesAlternadas)
    }

    @Test
    fun `tocar em dia avisa callback para selecionar dia`() {
        val eventos = montar()

        rule.onNodeWithTag("dia-2").performClick()
        assertEquals(listOf(2), eventos.diasSelecionados)
    }

    @Test
    fun `tocar em adicionar horario avisa callback com valores dos campos`() {
        val eventos = montar()

        rule.onNodeWithTag("botao-adicionar-horario").performScrollTo().performClick()
        assertEquals(1, eventos.janelasAdicionadas.size)
        val adicionada = eventos.janelasAdicionadas.first()
        assertEquals(1, adicionada.first)
        assertEquals("08:00", adicionada.second)
        assertEquals("16:00", adicionada.third)
    }

    @Test
    fun `tocar em remover janela avisa callback com a janela`() {
        val eventos = montar()

        rule.onNodeWithTag("remover-janela-08:00-16:00").performScrollTo().performClick()
        assertEquals(listOf(janelaSegunda), eventos.janelasRemovidas)
    }

    @Test
    fun `exibe erro de validacao quando presente no estado`() {
        montar(estadoPadrao.copy(erroValidacaoHorario = TextosFuncoesEHorarios.ERRO_HORARIOS_IGUAIS))

        rule.onNodeWithTag("erro-validacao-horario").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(TextosFuncoesEHorarios.ERRO_HORARIOS_IGUAIS).assertIsDisplayed()
    }

    @Test
    fun `janela que cruza meia-noite exibe indicacao de ate o dia seguinte`() {
        val janelaNoturna = JanelaDeDisponibilidadeDto(diaSemana = 1, inicio = "18:00", fim = "02:00")
        montar(estadoPadrao.copy(disponibilidades = listOf(janelaNoturna)))

        rule.onNodeWithText("18:00 às 02:00 (até o dia seguinte)").assertIsDisplayed()
    }

    @Test
    fun `quando precisa definir ponto base desabilita botao salvar e exibe mensagem`() {
        montar(
            estadoPadrao.copy(
                semPerfil = true,
                pontoBaseExistente = null,
                erro = "Defina seu ponto base no perfil antes de salvar funções e horários.",
            ),
        )

        rule.onNodeWithTag("botao-salvar-funcoes-horarios").assertIsNotEnabled()
        rule.onNodeWithText("Defina seu ponto base no perfil antes de salvar funções e horários.").assertIsDisplayed()
    }

    @Test
    fun `tocar em salvar alteracoes avisa callback de salvar`() {
        val eventos = montar()

        rule.onNodeWithTag("botao-salvar-funcoes-horarios").performClick()
        assertEquals(1, eventos.salvou)
    }

    // ───── criação do perfil (#1434) ─────

    private val guara = OpcaoDePontoBase("Guará", Coordenada(-15.8267, -47.9218))
    private val gama = OpcaoDePontoBase("Gama", Coordenada(-16.01, -48.06))
    private var saiu = 0
    private var excluiu = 0

    private fun montarCriacao(estado: EstadoFuncoesEHorarios, aoEscolher: (OpcaoDePontoBase) -> Unit = {}) = rule.setContent {
        FrilaTheme {
            ConteudoFuncoesEHorarios(
                estado = estado, aoAlternarFuncao = {}, aoSelecionarDia = {}, aoAdicionarJanela = { _, _, _ -> true },
                aoRemoverJanela = {}, aoSalvar = {}, aoTentarRecarregar = {}, aoVoltar = null,
                aoEscolherPontoBase = aoEscolher, aoSair = { saiu++ }, aoExcluirConta = { excluiu++ },
            )
        }
    }

    private val criando = estadoPadrao.copy(semPerfil = true, opcoesDePontoBase = listOf(guara, gama))

    @Test
    fun `na criacao a busca sem acento acha a regiao e o botao e Salvar e comecar`() {
        val escolhidas = mutableListOf<OpcaoDePontoBase>()
        montarCriacao(criando) { escolhidas += it }

        rule.onNodeWithText("Guará").assertDoesNotExist()
        rule.onNodeWithText(TextosPontoBase.BUSCAR_REGIAO).performTextInput("guara")
        rule.onNodeWithText("Guará").performClick()

        assertEquals(listOf(guara), escolhidas)
        rule.onNodeWithText("Salvar e começar").assertIsDisplayed()
    }

    @Test
    fun `na criacao Sair pede confirmacao, e Excluir conta fica nela`() {
        montarCriacao(criando)

        rule.onNodeWithTag("criacao-perfil-sair").performClick()
        assertEquals(0 to 0, saiu to excluiu)
        rule.onNodeWithTag(TextosConfirmarSaida.TAG_EXCLUIR_CONTA).performClick()
        assertEquals(0 to 1, saiu to excluiu)
        rule.onNodeWithTag("criacao-perfil-sair").performClick()
        rule.onNodeWithTag(TextosConfirmarSaida.TAG_SAIR).performClick()
        assertEquals(1 to 1, saiu to excluiu)
    }

    @Test
    fun `sem internet na criacao, o erro de carga ainda deixa sair e excluir`() {
        montarCriacao(EstadoFuncoesEHorarios(erro = TextosFuncoesEHorarios.ERRO_SEM_REDE))

        rule.onNodeWithTag("criacao-perfil-sair").performClick()
        rule.onNodeWithTag(TextosConfirmarSaida.TAG_EXCLUIR_CONTA).assertIsDisplayed()
    }

    /** T55: com as animações do aparelho desligadas o anel fica parado e quase some; a tela parecia vazia. */
    @Test
    fun `com as animacoes desligadas, o carregando aparece escrito`() {
        val resolver = org.robolectric.RuntimeEnvironment.getApplication().contentResolver
        android.provider.Settings.Global.putFloat(resolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            montar(estado = EstadoFuncoesEHorarios(carregando = true))

            rule.onNodeWithText("Carregando…").assertIsDisplayed()
        } finally {
            android.provider.Settings.Global.putFloat(resolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }

    @Test
    fun `horario digitado e ainda nao adicionado continua depois de recriar a tela`() {
        val restauracao = StateRestorationTester(rule)
        val adicionadas = mutableListOf<Triple<Int, String, String>>()
        restauracao.setContent {
            FrilaTheme {
                ConteudoFuncoesEHorarios(
                    estado = estadoPadrao,
                    aoAlternarFuncao = {},
                    aoSelecionarDia = {},
                    aoAdicionarJanela = { dia, ini, fim ->
                        adicionadas += Triple(dia, ini, fim)
                        true
                    },
                    aoRemoverJanela = {},
                    aoSalvar = {},
                    aoTentarRecarregar = {},
                    aoVoltar = {},
                )
            }
        }
        rule.onNodeWithTag("campo-inicio").performScrollTo().performTextReplacement("19:30")
        rule.onNodeWithTag("campo-fim").performScrollTo().performTextReplacement("23:45")

        restauracao.emulateSavedInstanceStateRestore()

        rule.onNodeWithTag("botao-adicionar-horario").performScrollTo().performClick()
        assertEquals(listOf(Triple(1, "19:30", "23:45")), adicionadas)
    }
}
