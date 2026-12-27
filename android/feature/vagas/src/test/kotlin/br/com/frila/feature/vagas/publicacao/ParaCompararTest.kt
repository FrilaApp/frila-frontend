package br.com.frila.feature.vagas.publicacao

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.regra.ValorParaComparar
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.EscalaPublicadaDto
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.NovaVagaDto
import br.com.frila.core.rede.VagaPublicadaDto
import br.com.frila.core.rede.ValorParaCompararDto
import br.com.frila.feature.vagas.escala.EscalaDeEventoViewModel
import br.com.frila.feature.vagas.escala.TelaEscalaDeEvento
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** O bloco "Para comparar" nas duas telas de publicar (frila-docs, `design/valor-para-comparar-ao-publicar-a-vaga.md`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class ParaCompararTest {

    @get:Rule
    val rule = createComposeRule()

    private val base: Instant = Instant.parse("2026-12-28T15:00:00Z")
    private val casa = EstabelecimentoDaVaga("e1", "CLS 408, Bloco B, Loja 12", "Plano Piloto", CoordenadaDto(-15.7942, -47.8822))
    private val funcoes = listOf(FuncaoDto("f1", "garçom", "Salão"), FuncaoDto("f2", "maître", "Salão"), FuncaoDto("f3", "hostess", "Salão"))
    private val fonte = "https://exemplo.invalid/convencao.pdf"
    private val garcom = linha("f1", "garçom", 17_800, 25_200)
    private val maitre = linha("f2", "maître", 26_500, 37_500)

    private var leituras = 0
    private val abertas = mutableListOf<String>()
    private val enviadas = mutableListOf<NovaVagaDto>()

    /** Vale até 2099: a tela usa o relógio de verdade para vencer. A validade tem os testes dela. */
    private fun linha(id: String, funcao: String, dentro: Long, fora: Long, validoAte: String? = "2099-04-30") =
        ValorParaCompararDto(id, "Para comparar: $funcao em serviço de bufê no DF", dentro, fora, 7, fonte, validoAte)

    private fun publicar(tabela: suspend () -> List<ValorParaCompararDto> = { listOf(garcom, maitre) }) = PublicarVagaViewModel(
        estabelecimento = casa,
        buscarFuncoes = { funcoes },
        enviarVaga = { enviadas += it; VagaPublicadaDto("v1", listOf("p1")) },
        relogio = { base },
        novaChave = { "chave" },
        escopo = CoroutineScope(Dispatchers.Unconfined),
        lerValoresParaComparar = { leituras++; tabela() },
    )

    private fun montar(vm: PublicarVagaViewModel): PublicarVagaViewModel {
        rule.setContent { FrilaTheme { TelaPublicarVaga(vm, aoPublicar = {}, aoVoltar = {}, aoAbrirFonte = { abertas += it }) } }
        return vm
    }

    private fun mudar(acao: () -> Unit) {
        rule.runOnIdle(acao)
        rule.waitForIdle()
    }

    private fun blocos() = rule.onAllNodesWithTag(TAG_PARA_COMPARAR).fetchSemanticsNodes().size

    /** As partes do bloco de número [qual], na ordem da tela, com o espaço que não quebra lido como espaço. */
    private fun textos(qual: Int = 0): List<String> = rule.onAllNodesWithTag(TAG_PARA_COMPARAR)[qual].onChildren().fetchSemanticsNodes()
        .flatMap { no -> no.config[androidx.compose.ui.semantics.SemanticsProperties.Text].map { it.text.replace('\u00A0', ' ') } }

    private val paragrafo = "A tabela é da convenção coletiva 2026/2028 e vale para empregados. Não é piso nem preço para autônomo. " +
        "Você e o profissional combinam o valor."
    private val blocoDoGarcom = listOf(
        "Para comparar: garçom em serviço de bufê no DF",
        "R$ 178 no próprio estabelecimento ou R$ 252 fora dele, por até 7 horas, antes dos descontos.",
        paragrafo,
        "Ver a fonte",
    )

    @Test
    fun `escolher a funcao mostra o bloco inteiro, com o campo de valor vazio, e troca-la troca o bloco`() {
        val vm = montar(publicar())
        assertEquals("sem função não há bloco", 0, blocos())

        mudar { vm.escolherFuncao("f1") }
        assertEquals(blocoDoGarcom, textos())
        assertEquals("", vm.estado.value.valor)

        mudar { vm.escolherFuncao("f2") }
        assertEquals("Para comparar: maître em serviço de bufê no DF", textos().first())
        assertEquals("R$ 265 no próprio estabelecimento ou R$ 375 fora dele, por até 7 horas, antes dos descontos.", textos()[1])

        mudar { vm.escolherFuncao("f3") }
        assertEquals("hostess não tem tabela", 0, blocos())
        assertEquals("trocar de função não lê de novo", 1, leituras)
    }

    @Test
    fun `o bloco e o mesmo com qualquer valor digitado, e o corpo publicado e o mesmo com e sem a tabela`() {
        val vm = montar(publicar())
        mudar { vm.escolherFuncao("f1") }
        for (valor in listOf("40", "150", "178", "178,50", "400", "2500")) {
            mudar { vm.editarValor(valor) }
            assertEquals("valor $valor", blocoDoGarcom, textos())
        }
        val semTabela = publicar { emptyList() }
        for (cada in listOf(vm, semTabela)) runBlocking {
            cada.carregarFuncoes().join()
            cada.escolherFuncao("f1")
            cada.editarValor("40")
            cada.editarResponsavel("Lia")
            cada.publicar().join()
        }
        assertEquals(2, enviadas.size)
        assertEquals(enviadas[0], enviadas[1])
    }

    @Test
    fun `a linha do turno longo entra, muda e sai com o horario`() {
        val vm = montar(publicar())
        val inicio = Instant.parse("2026-12-30T22:00:00Z")
        mudar { vm.escolherFuncao("f1"); vm.editarInicio(inicio); vm.editarFim(inicio.plus(Duration.ofHours(7))) }
        assertEquals(blocoDoGarcom, textos())

        mudar { vm.editarFim(inicio.plus(Duration.ofMinutes(421))) }
        assertEquals("Seu turno tem 7 horas e 1 minuto. A tabela vale para até 7.", textos()[3])
        mudar { vm.editarFim(inicio.plus(Duration.ofHours(9))) }
        assertEquals(blocoDoGarcom.toMutableList().apply { add(3, "Seu turno tem 9 horas. A tabela vale para até 7.") }, textos())

        mudar { vm.editarFim(inicio) }
        assertEquals("horário que não forma turno", 0, blocos())
    }

    @Test
    fun `so o link e tocavel, tem 48 dp e abre a fonte sem mexer no formulario`() {
        val vm = montar(publicar())
        mudar { vm.escolherFuncao("f1"); vm.editarValor("150") }
        val antes = vm.estado.value

        rule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(TAG_PARA_COMPARAR))).assertCountEquals(1)
        rule.onNodeWithText("Ver a fonte").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()

        assertEquals(listOf(fonte), abertas)
        assertEquals(antes, vm.estado.value)
        assertEquals("voltar da fonte não lê de novo", 1, leituras)
    }

    @Test
    fun `sem bloco nao sobra espaco - o proximo campo fica onde esta sem o recurso`() {
        val estado = EstadoPublicarVaga(funcoes = funcoes, funcaoId = "f3", inicio = base, fim = base.plusSeconds(3_600), agora = base)
        var tabela by mutableStateOf(emptyList<ValorParaComparar>())
        rule.setContent { FrilaTheme { ConteudoPublicarVaga(estado, AcoesPublicarVaga(), tabelaParaComparar = tabela) } }
        val semRecurso = rule.onNodeWithText(TextosPublicarVaga.POSICOES).getUnclippedBoundsInRoot()

        mudar { tabela = listOf(garcom.paraValor()!!) }

        assertEquals(semRecurso, rule.onNodeWithText(TextosPublicarVaga.POSICOES).getUnclippedBoundsInRoot())
    }

    @Test
    fun `falha na leitura nao mostra nada nem impede de publicar`() {
        val vm = montar(publicar { throw IOException("sem rede") })
        mudar { vm.escolherFuncao("f1") }
        assertEquals(0, blocos())
        assertEquals(null, vm.estado.value.erro)
        assertTrue(vm.estado.value.podeEditar)
    }

    @Test
    fun `linha incompleta some sozinha e nao derruba as outras`() {
        val vm = montar(publicar { listOf(garcom.copy(validoAte = null), linha("f3", "hostess", 100, 100, validoAte = "30/04/2027"), maitre) })
        mudar { vm.escolherFuncao("f1") }
        assertEquals(0, blocos())
        mudar { vm.escolherFuncao("f3") }
        assertEquals(0, blocos())
        mudar { vm.escolherFuncao("f2") }
        assertEquals(1, blocos())
    }

    @Test
    fun `some na virada de 30-04 para 01-05 em Brasilia com a tela aberta`() {
        var agora = Instant.parse("2027-05-01T02:59:00Z")
        val valor = garcom.paraValor()!!.copy(validoAte = LocalDate.of(2027, 4, 30))
        rule.setContent {
            FrilaTheme { ParaComparar(listOf(valor), "f1", base, base.plusSeconds(3_600), aoAbrirFonte = {}, relogio = { agora }) }
        }
        rule.onNodeWithTag(TAG_PARA_COMPARAR).assertIsDisplayed()

        agora = Instant.parse("2027-05-01T03:00:00Z")
        rule.mainClock.advanceTimeBy(60_000)
        rule.waitForIdle()

        assertEquals(0, blocos())
    }

    @Test
    fun `na escala cada vaga tem o seu bloco, com a sua funcao e a sua duracao`() {
        val vm = EscalaDeEventoViewModel(
            estabelecimento = casa,
            buscarFuncoes = { funcoes },
            enviarEscala = { EscalaPublicadaDto("ev", emptyList()) },
            relogio = { base },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            lerValoresParaComparar = { leituras++; listOf(garcom, maitre) },
        )
        rule.setContent { FrilaTheme { TelaEscalaDeEvento(vm, aoConcluir = {}, aoVoltar = {}, aoAbrirFonte = { abertas += it }) } }
        assertEquals(0, blocos())
        val primeira = vm.estado.value.itens.single()
        mudar { vm.escolherFuncao(primeira.id, "f1"); vm.adicionarVaga() }
        val segunda = vm.estado.value.itens.last()
        mudar { vm.escolherFuncao(segunda.id, "f2"); vm.editarFim(segunda.id, segunda.inicio.plus(Duration.ofHours(9))) }

        assertEquals(2, blocos())
        assertEquals(blocoDoGarcom.first(), textos(0).first())
        assertEquals("Para comparar: maître em serviço de bufê no DF", textos(1).first())
        assertEquals("Seu turno tem 9 horas. A tabela vale para até 7.", textos(1)[3])
        assertEquals(listOf("", ""), vm.estado.value.itens.map { it.valor })
        assertEquals(1, leituras)

        mudar { vm.escolherFuncao(primeira.id, "f3") }
        assertEquals("a vaga de hostess fica sem bloco", 1, blocos())
    }
}
