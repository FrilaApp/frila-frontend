package br.com.frila.feature.vagas.candidatos

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.CandidatoDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class TelaCandidatosDaVagaTest {

    @get:Rule
    val rule = createComposeRule()

    private val agora: Instant = Instant.parse("2026-11-10T15:00:00Z")

    private fun candidato(
        id: String,
        nome: String,
        daEquipe: Boolean = false,
        funcoes: List<String>? = listOf("garçom", "barman"),
        total: Int = 5,
        fotoUrl: String? = null,
    ) = CandidatoDto(
        candidaturaId = id,
        profissional = PerfilPublicoDto(
            id = "p-$id", tipo = "profissional", nome = nome, funcoes = funcoes,
            reputacao = ReputacaoDto(positivas = 4, total = total, taxaComparecimento = if (total == 0) null else 0.9, turnosConsiderados = total, turnosRealizados = total),
            fotoUrl = fotoUrl,
        ),
        criadaEm = "2026-11-10T12:00:00Z",
        daEquipe = daEquipe,
    )

    private val ana = candidato("c1", "Ana", daEquipe = true)
    private val beto = candidato("c2", "Beto", total = 0, funcoes = null)

    private fun estado(
        lista: EstadoDosCandidatos = EstadoDosCandidatos.Carregados(listOf(ana, beto)),
        mudar: EstadoCandidatosDaVaga.() -> EstadoCandidatosDaVaga = { this },
    ) = EstadoCandidatosDaVaga(lista = lista, agora = agora).mudar()

    private class Chamadas {
        val escolhas = mutableListOf<String>()
        var carregou = 0
        var atualizou = 0
        var desistiu = 0
        var confirmou = 0
        var voltou = 0
        val denunciados = mutableListOf<String>()
        val perfisAbertos = mutableListOf<String>()
    }

    private fun montar(
        estado: EstadoCandidatosDaVaga = estado(),
        chamadas: Chamadas = Chamadas(),
        carregarFoto: suspend (String) -> ImageBitmap? = { null },
        comDenunciar: Boolean = false,
        comVerPerfil: Boolean = false,
    ): Chamadas {
        rule.setContent {
            FrilaTheme {
                ConteudoCandidatosDaVaga(
                    estado = estado,
                    acoes = AcoesCandidatosDaVaga(
                        aoCarregar = { chamadas.carregou++ },
                        aoAtualizar = { chamadas.atualizou++ },
                        aoPedirEscolha = { chamadas.escolhas += it.candidaturaId },
                        aoDesistirDaEscolha = { chamadas.desistiu++ },
                        aoConfirmarEscolha = { chamadas.confirmou++ },
                        aoVoltar = { chamadas.voltou++ },
                        aoDenunciar = if (comDenunciar) ({ chamadas.denunciados += it.id }) else null,
                        aoVerPerfil = if (comVerPerfil) ({ chamadas.perfisAbertos += it }) else null,
                    ),
                    carregarFoto = carregarFoto,
                )
            }
        }
        return chamadas
    }

    @Test
    fun `mostra o titulo em cabecalho, a explicacao e um cartao por candidato na ordem recebida`() {
        montar()

        rule.onNodeWithText(TextosCandidatosDaVaga.TITULO)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        rule.onNodeWithText(TextosCandidatosDaVaga.EXPLICACAO).assertIsDisplayed()
        rule.onNodeWithText("Ana").assertIsDisplayed()
        rule.onNodeWithText("Beto").assertIsDisplayed()
        val topoAna = rule.onNodeWithText("Ana").getUnclippedBoundsInRoot().top
        val topoBeto = rule.onNodeWithText("Beto").getUnclippedBoundsInRoot().top
        assertTrue("a ordem de chegada se mantém (RN06)", topoAna < topoBeto)
    }

    @Test
    fun `o link de ver perfil mostra o texto do iOS em cada cartao e abre o perfil do candidato`() {
        val c = montar(comVerPerfil = true)

        assertEquals(2, rule.onAllNodesWithTextCount("Ver perfil público"))
        rule.onNodeWithContentDescription("Ver perfil público de Ana").performClick()
        assertEquals(listOf("p-c1"), c.perfisAbertos)
    }

    @Test
    fun `a descricao acessivel do link diz de quem e o perfil, como no iOS`() {
        montar(comVerPerfil = true)

        rule.onNodeWithContentDescription("Ver perfil público de Ana").assertIsDisplayed()
        rule.onNodeWithContentDescription("Ver perfil público de Beto").assertIsDisplayed()
    }

    @Test
    fun `sem aoVerPerfil o link nao aparece`() {
        montar()

        assertEquals(0, rule.onAllNodesWithTextCount("Ver perfil público"))
        assertEquals(0, rule.onAllNodesWithTag("perfil-do-candidato-c1").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithTag("perfil-do-candidato-c2").fetchSemanticsNodes().size)
    }

    @Test
    fun `o selo da equipe aparece so para quem e da equipe, em texto`() {
        montar()

        rule.onNodeWithText(TextosCandidatosDaVaga.DA_EQUIPE).assertIsDisplayed()
        rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.DA_EQUIPE).let { assertEquals(1, it) }
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(texto: String) =
        onAllNodesWithText(texto).fetchSemanticsNodes().size

    @Test
    fun `mostra funcoes e reputacao, e sem historico quando nao ha`() {
        montar()

        rule.onNodeWithText("Funções: garçom, barman").assertIsDisplayed()
        rule.onNodeWithText("4 de 5 chamariam de novo · 90% de comparecimento").assertIsDisplayed()
        rule.onNodeWithText("Sem histórico").assertIsDisplayed()
        rule.onAllNodesWithTextCount("Sem avaliações ainda").let { assertEquals(0, it) }
        rule.onAllNodesWithTextCount("Funções: ").let { assertEquals(0, it) }
    }

    @Test
    fun `total negativo na reputacao tambem mostra sem historico como na equipe`() {
        montar(estado(EstadoDosCandidatos.Carregados(listOf(candidato("c3", "Caio", total = -1)))))

        rule.onNodeWithText("Sem histórico").assertIsDisplayed()
    }

    @Test
    fun `tocar em escolher pede a escolha do candidato do cartao`() {
        val chamadas = montar()

        rule.onNodeWithContentDescription("Escolher Beto").performClick()

        assertEquals(listOf("c2"), chamadas.escolhas)
    }

    @Test
    fun `denunciar entrega o perfil publico do candidato do cartao e tem alvo de toque minimo`() {
        val chamadas = montar(comDenunciar = true)

        rule.onNodeWithContentDescription("Denunciar Ana").assertIsEnabled().assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
        rule.onNodeWithContentDescription("Denunciar Beto").performClick()

        assertEquals(listOf("p-c2"), chamadas.denunciados)
    }

    @Test
    fun `sem o callback de denuncia a acao nao aparece`() {
        montar()

        rule.onNodeWithContentDescription("Denunciar Ana").assertDoesNotExist()
    }

    @Test
    fun `o botao de escolher tem alvo de toque minimo`() {
        montar()

        rule.onNodeWithContentDescription("Escolher Ana").assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
    }

    @Test
    fun `com uma escolha em voo os botoes ficam desabilitados e o do escolhido mostra confirmando`() {
        montar(estado { copy(escolhendo = "c1") })

        rule.onNodeWithContentDescription("Escolher Ana").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Escolher Beto").assertIsNotEnabled()
        rule.onNodeWithText(TextosCandidatosDaVaga.ESCOLHENDO).assertIsDisplayed()
    }

    @Test
    fun `sem escolha em voo os botoes ficam habilitados`() {
        montar()

        rule.onNodeWithContentDescription("Escolher Ana").assertIsEnabled()
    }

    @Test
    fun `o dialogo pergunta antes de confirmar e confirmar chama o ViewModel`() {
        val chamadas = montar(estado { copy(emConfirmacao = ana) })

        rule.onNodeWithText(TextosCandidatosDaVaga.PERGUNTA_DA_ESCOLHA).assertIsDisplayed()
        rule.onNodeWithText("Você vai confirmar Ana nesta vaga.").assertIsDisplayed()
        rule.onNodeWithText(TextosCandidatosDaVaga.CONFIRMAR).performClick()

        assertEquals(1, chamadas.confirmou)
        assertEquals(0, chamadas.desistiu)
    }

    @Test
    fun `cancelar o dialogo desiste da escolha`() {
        val chamadas = montar(estado { copy(emConfirmacao = ana) })

        rule.onNodeWithText(TextosCandidatosDaVaga.CANCELAR).performClick()

        assertEquals(1, chamadas.desistiu)
        assertEquals(0, chamadas.confirmou)
    }

    @Test
    fun `na ultima posicao o dialogo avisa que os outros candidatos serao avisados`() {
        montar(estado { copy(emConfirmacao = ana, posicoesAbertas = 1) })

        rule.onNodeWithText(
            "Você vai confirmar Ana nesta vaga. É a última posição: os outros candidatos serão avisados de que não foram escolhidos.",
        ).assertIsDisplayed()
    }

    @Test
    fun `na ultima posicao com um so candidato, a pergunta nao fala de outros`() {
        montar(estado(lista = EstadoDosCandidatos.Carregados(listOf(ana))) { copy(emConfirmacao = ana, posicoesAbertas = 1) })

        rule.onNodeWithText("Você vai confirmar Ana nesta vaga.").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTextCount("outros candidatos"))
    }

    @Test
    fun `a folha da pergunta fecha em portugues no leitor de tela`() {
        montar(estado { copy(emConfirmacao = ana, posicoesAbertas = 1) })

        assertEquals(0, rule.onAllNodes(hasContentDescription("Close sheet")).fetchSemanticsNodes().size)
        rule.onNode(hasContentDescription("Fechar")).assertExists()
    }

    @Test
    fun `lista vazia nao afirma que ninguem se candidatou`() {
        // Vale para a vaga reaberta depois de confirmar quem havia: sem resultado na tela, mas houve candidato.
        montar(estado(lista = EstadoDosCandidatos.Vazio))

        rule.onNodeWithText("Nenhum candidato esperando agora").assertIsDisplayed()
        // Sem promessa: a tela também se abre numa vaga cheia, por um aviso antigo, e o app não sabe disso.
        rule.onNodeWithText("Puxe para atualizar.").assertIsDisplayed()
    }

    @Test
    fun `carregando mostra o indicador e nenhum cartao`() {
        montar(estado(lista = EstadoDosCandidatos.Carregando))

        rule.onNodeWithContentDescription("Carregando…").assertExists()
        assertEquals(0, rule.onAllNodesWithTextCount("Ana"))
        assertEquals(0, rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.VAZIO_TITULO))
    }

    @Test
    fun `falha mostra a mensagem e tentar novamente chama o carregar`() {
        val chamadas = montar(estado(lista = EstadoDosCandidatos.Falha))

        rule.onNodeWithText(TextosCandidatosDaVaga.FALHA).assertIsDisplayed()
        rule.onNodeWithText(TextosCandidatosDaVaga.TENTAR_NOVAMENTE).performClick()

        assertEquals(1, chamadas.carregou)
    }

    @Test
    fun `sem conexao mostra a mensagem propria e tentar novamente chama o carregar`() {
        val chamadas = montar(estado(lista = EstadoDosCandidatos.SemConexao))

        rule.onNodeWithText(TextosCandidatosDaVaga.SEM_CONEXAO).assertIsDisplayed()
        rule.onNodeWithText(TextosCandidatosDaVaga.TENTAR_NOVAMENTE).performClick()

        assertEquals(1, chamadas.carregou)
    }

    @Test
    fun `o banner mostra o prazo de escolha em horario de Brasilia`() {
        montar(estado { copy(prazoDeEscolha = Instant.parse("2026-11-11T18:00:00Z")) })

        rule.onNodeWithText("Escolha até 11/11/2026 às 15:00, quando a vaga fecha.").assertIsDisplayed()
    }

    @Test
    fun `prazo que ja passou troca o banner`() {
        montar(estado { copy(prazoDeEscolha = Instant.parse("2026-11-10T15:00:00Z")) })

        rule.onNodeWithText(TextosCandidatosDaVaga.PRAZO_PASSOU).assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTextCount("Escolha até 10/11/2026 às 12:00, quando a vaga fecha."))
    }

    @Test
    fun `sem prazo conhecido nao ha banner de prazo`() {
        montar()

        assertEquals(0, rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.PRAZO_PASSOU))
    }

    @Test
    fun `lista possivelmente velha avisa`() {
        montar(estado { copy(desatualizada = true) })

        rule.onNodeWithText(TextosCandidatosDaVaga.DESATUALIZADA).assertIsDisplayed()
    }

    @Test
    fun `resultado da escolha e anunciado, com e sem vaga preenchida`() {
        montar(estado { copy(resultado = ResultadoDaEscolha("Ana", vagaPreenchida = false)) })
        rule.onNodeWithText("Você confirmou Ana.").assertIsDisplayed()
    }

    @Test
    fun `quando a vaga enche o resultado diz que os outros foram avisados`() {
        montar(estado(lista = EstadoDosCandidatos.Vazio) { copy(resultado = ResultadoDaEscolha("Ana", vagaPreenchida = true)) })

        rule.onNodeWithText("Você confirmou Ana. Os outros candidatos foram avisados.").assertIsDisplayed()
    }

    @Test
    fun `depois de confirmar o ultimo candidato nao diz que ninguem se candidatou`() {
        montar(estado(lista = EstadoDosCandidatos.Vazio) { copy(resultado = ResultadoDaEscolha("Ana", vagaPreenchida = false)) })

        rule.onNodeWithText("Você confirmou Ana.").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.VAZIO_TITULO))
        // A vaga segue com posição aberta: a explicação da escolha continua valendo.
        rule.onNodeWithText(TextosCandidatosDaVaga.EXPLICACAO).assertIsDisplayed()
    }

    @Test
    fun `vaga preenchida nao mostra vazio nem convite a escolher`() {
        montar(estado(lista = EstadoDosCandidatos.Vazio) {
            copy(resultado = ResultadoDaEscolha("Ana", vagaPreenchida = true), prazoDeEscolha = Instant.parse("2026-11-11T18:00:00Z"))
        })

        rule.onNodeWithText("Você confirmou Ana. Os outros candidatos foram avisados.").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.VAZIO_TITULO))
        assertEquals(0, rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.EXPLICACAO))
        assertEquals(0, rule.onAllNodesWithTextCount("Escolha até 11/11/2026 às 15:00, quando a vaga fecha."))
    }

    @Test
    fun `sem outros candidatos a vaga que enche nao diz que outros foram avisados`() {
        montar(estado(lista = EstadoDosCandidatos.Vazio) { copy(resultado = ResultadoDaEscolha("Ana", vagaPreenchida = true, avisouOutros = false)) })

        rule.onNodeWithText("Você confirmou Ana.").assertIsDisplayed()
    }

    @Test
    fun `falha da escolha e mostrada`() {
        montar(estado { copy(falha = FalhaDaEscolha.TurnoSobreposto("Ana")) })

        rule.onNodeWithText("Ana já tem outro turno confirmado no mesmo horário. Escolha outro candidato.").assertIsDisplayed()
    }

    @Test
    fun `quando a escolha falha e a lista esvazia nao mostra vazio e mantem o aviso da falha`() {
        montar(estado(lista = EstadoDosCandidatos.Vazio) {
            copy(falha = FalhaDaEscolha.CandidaturaIndisponivel("Ana"))
        })

        rule.onNodeWithText(mensagemDaFalha(FalhaDaEscolha.CandidaturaIndisponivel("Ana"))).assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.VAZIO_TITULO))
        assertEquals(0, rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.VAZIO_MENSAGEM))
        // A vaga ainda pode ter posição aberta: a explicação da escolha continua valendo.
        rule.onNodeWithText(TextosCandidatosDaVaga.EXPLICACAO).assertIsDisplayed()
    }

    @Test
    fun `posicao ja preenchida com lista vazia nao mostra vazio nem convite a escolher`() {
        montar(estado(lista = EstadoDosCandidatos.Vazio) {
            copy(
                falha = FalhaDaEscolha.PosicaoJaPreenchida,
                prazoDeEscolha = Instant.parse("2026-11-11T18:00:00Z"),
            )
        })

        rule.onNodeWithText(TextosCandidatosDaVaga.POSICAO_JA_PREENCHIDA).assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.VAZIO_TITULO))
        assertEquals(0, rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.EXPLICACAO))
        assertEquals(0, rule.onAllNodesWithTextCount("Escolha até 11/11/2026 às 15:00, quando a vaga fecha."))
    }

    @Test
    fun `selecao encerrada com lista vazia nao mostra vazio nem convite a escolher`() {
        montar(estado(lista = EstadoDosCandidatos.Vazio) {
            copy(
                falha = FalhaDaEscolha.SelecaoEncerrada,
                prazoDeEscolha = Instant.parse("2026-11-11T18:00:00Z"),
            )
        })

        rule.onNodeWithText(TextosCandidatosDaVaga.SELECAO_ENCERRADA).assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.VAZIO_TITULO))
        assertEquals(0, rule.onAllNodesWithTextCount(TextosCandidatosDaVaga.EXPLICACAO))
        assertEquals(0, rule.onAllNodesWithTextCount("Escolha até 11/11/2026 às 15:00, quando a vaga fecha."))
    }

    @Test
    fun `cada falha da escolha tem mensagem propria e as que citam o candidato levam o nome`() {
        val falhas = listOf(
            FalhaDaEscolha.PosicaoJaPreenchida,
            FalhaDaEscolha.CandidaturaIndisponivel("Ana"),
            FalhaDaEscolha.SelecaoEncerrada,
            FalhaDaEscolha.TurnoSobreposto("Ana"),
            FalhaDaEscolha.Inelegivel("Ana"),
            FalhaDaEscolha.VagaOculta,
            FalhaDaEscolha.SemPermissao,
            FalhaDaEscolha.PerfilIncompativel,
            FalhaDaEscolha.ContaSuspensa,
            FalhaDaEscolha.SessaoExpirada,
            FalhaDaEscolha.SemRede,
            FalhaDaEscolha.ResultadoIncerto("Ana"),
            FalhaDaEscolha.Generica,
        )

        val mensagens = falhas.map(::mensagemDaFalha)

        assertEquals(falhas.size, mensagens.toSet().size)
        mensagens.forEach { assertTrue(it.isNotBlank()) }
        listOf(1, 3, 4, 11).forEach { assertTrue(mensagens[it], "Ana" in mensagens[it]) }
    }

    @Test
    fun `sem foto o cartao mostra a inicial do nome`() {
        montar()

        assertEquals(2, rule.onAllNodesWithTag("inicial-do-candidato", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithTag("foto-do-candidato", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithContentDescriptionCount(texto: String) =
        onAllNodes(hasContentDescription(texto)).fetchSemanticsNodes().size

    @Test
    fun `falha ao baixar a foto cai na inicial sem derrubar a tela`() {
        montar(
            estado(lista = EstadoDosCandidatos.Carregados(listOf(candidato("c1", "Ana", fotoUrl = "https://frila.supabase.co/foto.jpg")))),
            carregarFoto = { error("sem rede") },
        )
        rule.waitForIdle()

        rule.onNodeWithTag("inicial-do-candidato", useUnmergedTree = true).assertExists()
        assertEquals(0, rule.onAllNodesWithTag("foto-do-candidato", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `candidato sem foto_url nao pede foto`() {
        var pedidas = 0
        montar(carregarFoto = { pedidas++; null })
        rule.waitForIdle()

        assertEquals(0, pedidas)
    }

    @Test
    fun `puxar a lista chama o atualizar`() {
        val chamadas = montar()

        rule.onNodeWithContentDescription(TextosCandidatosDaVaga.LISTA).performTouchInput { swipeDown() }
        rule.waitForIdle()

        assertTrue("atualizou ${chamadas.atualizou}x", chamadas.atualizou >= 1)
    }

    @Test
    fun `atualizando o container anuncia a atualizacao`() {
        montar(estado { copy(atualizando = true) })

        rule.onNodeWithContentDescription(TextosCandidatosDaVaga.ATUALIZANDO).assertExists()
    }

    @Test
    fun `voltar chama o ViewModel`() {
        val chamadas = montar()

        rule.onNodeWithContentDescription(TextosCandidatosDaVaga.ROTULO_VOLTAR).performClick()

        assertEquals(1, chamadas.voltou)
    }

    // ---- hKEQmSop (item 185): o perfil rico no cartão, como o blocoPerfilRico do iOS ----

    private val apresentacaoLonga = "Trabalho com eventos desde 2015, atendo casamentos, formaturas e festas corporativas. " +
        "Gosto de organizar o salão antes de o público chegar e de cuidar do bar. ".repeat(6)

    private val caio = CandidatoDto(
        candidaturaId = "c3",
        profissional = PerfilPublicoDto(
            id = "p-c3", tipo = "profissional", nome = "Caio",
            reputacao = ReputacaoDto(positivas = 4, total = 5, taxaComparecimento = 0.9, turnosConsiderados = 5, turnosRealizados = 5),
            servicos = listOf(
                br.com.frila.core.rede.ServicoNoPerfilDto(
                    funcao = br.com.frila.core.rede.FuncaoDto("f1", "Garçom", "Salão"),
                    unidade = "diaria", valorCentavos = 15_000, horasIncluidas = 8, inclui = "Avental e bandeja",
                    especialidades = listOf(br.com.frila.core.rede.EspecialidadeDto("e1", "f1", "Casamentos"), br.com.frila.core.rede.EspecialidadeDto("e2", "f1", "Formaturas")),
                ),
            ),
            apresentacao = apresentacaoLonga,
            experienciaFaixa = "de_3_a_5_anos",
            ondeTrabalhei = "Bar do Zé, Bistrô Ipê",
            cursos = listOf("Bartender", "Primeiros socorros"),
            idiomas = listOf("portugues", "ingles"),
            regioes = listOf(br.com.frila.core.rede.RegiaoAdministrativaDto(1, "I", "Plano Piloto"), br.com.frila.core.rede.RegiaoAdministrativaDto(2, "II", "Gama")),
            atendeTodoDf = false,
        ),
        criadaEm = "2026-11-10T12:00:00Z",
    )

    private val partesDoPerfilRico = listOf("servicos", "apresentacao", "experiencia", "cursos", "idiomas", "regioes")

    @Test
    fun `o cartao mostra servicos, apresentacao, experiencia, cursos, idiomas e regioes, nessa ordem`() {
        montar(estado(EstadoDosCandidatos.Carregados(listOf(caio))))

        rule.onNodeWithText("R$\u00A0150,00 por diária de 8 h", substring = true, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Avental e bandeja", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Casamentos, Formaturas", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("3 a 5 anos", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Bar do Zé, Bistrô Ipê", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Bartender • Primeiros socorros", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Português, Inglês", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Plano Piloto, Gama", useUnmergedTree = true).assertExists()

        val topos = partesDoPerfilRico.map { parte -> rule.onNodeWithTag("$parte-do-candidato-c3", useUnmergedTree = true).getUnclippedBoundsInRoot().top }
        assertEquals("a ordem do iOS: $partesDoPerfilRico", topos.sorted(), topos)
    }

    /** Com os gráficos nativos: no modo padrão do Robolectric o texto não tem largura e nunca quebra a linha. */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `a apresentacao corta em 3 linhas, como o iOS`() {
        montar(estado(EstadoDosCandidatos.Carregados(listOf(caio))))

        val resultados = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        rule.onNodeWithTag("apresentacao-do-candidato-c3", useUnmergedTree = true)
            .fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!.invoke(resultados)
        val layout = resultados.single()
        assertEquals(3, layout.lineCount)
        assertTrue("o texto longo tem de ser cortado", layout.hasVisualOverflow)
    }

    private fun linhasDe(no: androidx.compose.ui.test.SemanticsNodeInteraction): androidx.compose.ui.text.TextLayoutResult {
        val resultados = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        no.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!.invoke(resultados)
        return resultados.single()
    }

    /** Sharingan no #1244: o corte de "onde trabalhou" (2 linhas, como o iOS) também precisa de teste. */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `onde trabalhou corta em 2 linhas, como o iOS`() {
        val ondeLongo = "Bar do Zé, Bistrô Ipê, Restaurante Sabor do Cerrado, Buffet Alvorada, Hotel Nacional, " +
            "Choperia do Lago, Pizzaria Cruzeiro, Espaço de Eventos Asa Sul, Casa de Festas Sudoeste"
        val candidato = caio.copy(profissional = caio.profissional.copy(ondeTrabalhei = ondeLongo))
        montar(estado(EstadoDosCandidatos.Carregados(listOf(candidato))))

        val layout = linhasDe(rule.onNodeWithText(ondeLongo, useUnmergedTree = true))
        assertEquals(2, layout.lineCount)
        assertTrue("o texto longo tem de ser cortado", layout.hasVisualOverflow)
    }

    /** Sharingan no #1244: o corte dos cursos (2 linhas, como o iOS) também precisa de teste. */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `cursos cortam em 2 linhas, como o iOS`() {
        val cursosLongos = listOf(
            "Bartender clássico", "Primeiros socorros", "Higiene e manipulação de alimentos", "Atendimento ao cliente",
            "Coquetelaria autoral", "Serviço de vinhos", "Cerimonial e etiqueta", "Brigada de incêndio",
        )
        val candidato = caio.copy(profissional = caio.profissional.copy(cursos = cursosLongos))
        montar(estado(EstadoDosCandidatos.Carregados(listOf(candidato))))

        val layout = linhasDe(rule.onNodeWithTag("cursos-do-candidato-c3", useUnmergedTree = true))
        assertEquals(2, layout.lineCount)
        assertTrue("o texto longo tem de ser cortado", layout.hasVisualOverflow)
    }

    @Test
    fun `atende todo o DF aparece no lugar das regioes`() {
        val todoDf = caio.copy(profissional = caio.profissional.copy(atendeTodoDf = true))
        montar(estado(EstadoDosCandidatos.Carregados(listOf(todoDf))))

        rule.onNodeWithText("Atender em todo o DF", useUnmergedTree = true).assertExists()
        assertEquals(0, rule.onAllNodesWithText("Plano Piloto, Gama", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `campo vazio nao ocupa espaco`() {
        // A Ana não tem perfil rico; Caio tem serviço sem inclusos nem especialidades, e textos em branco.
        val vazio = caio.copy(
            candidaturaId = "c4",
            profissional = caio.profissional.copy(
                servicos = emptyList(), apresentacao = "  ", experienciaFaixa = null, ondeTrabalhei = "",
                cursos = emptyList(), idiomas = emptyList(), regioes = emptyList(), atendeTodoDf = false,
            ),
        )
        montar(estado(EstadoDosCandidatos.Carregados(listOf(ana, vazio))))

        for (id in listOf("c1", "c4")) {
            for (parte in partesDoPerfilRico) {
                assertEquals("$parte em $id", 0, rule.onAllNodesWithTag("$parte-do-candidato-$id", useUnmergedTree = true).fetchSemanticsNodes().size)
            }
        }
    }
}
