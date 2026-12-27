package br.com.frila.feature.suporte

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.ConteudoDenunciado
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelaDenunciaUrgenteTest {
    @get:Rule
    val rule = createComposeRule()

    private fun montar(estado: EstadoDenuncia) {
        rule.setContent {
            FrilaTheme {
                ConteudoDenuncia(
                    estado = estado,
                    associadaAoTurno = false,
                    associadaAChamada = true,
                    podeDenunciarFoto = true,
                    aoEscolherMotivo = {},
                    aoEditarRelato = {},
                    aoEnviar = {},
                    aoAbrirBloqueio = {},
                    aoCancelarBloqueio = {},
                    aoConfirmarBloqueio = {},
                    aoFechar = {},
                    aoLigar = {},
                    alvoTipo = TipoDeAlvo.ESTABELECIMENTO,
                )
            }
        }
    }

    private val ligado = perguntasUrgentes(TipoDeAlvo.ESTABELECIMENTO, vagaId = null, chamadaId = "c", temFoto = true)

    /** A própria tela lê a chave: sem isto os motivos nunca apareceriam no app. */
    @Test
    fun aTelaLeAChaveEOfereceOsDoisMotivos() {
        val vm = DenunciaViewModel(
            alvoTipo = TipoDeAlvo.PROFISSIONAL,
            alvoId = "a",
            denunciar = { error("não envia") },
            bloquear = { _, _ -> error("não bloqueia") },
            denunciaUrgente = true,
        )
        rule.setContent { FrilaTheme { TelaDenuncia(viewModel = vm, aoFechar = {}, aoLigar = {}) } }
        rule.waitForIdle()

        MotivoDenuncia.URGENTES.forEach { rule.onNodeWithText(TextosDenunciaUrgente.motivo(it)).assertExists() }
    }

    @Test
    fun desligadoATelaEhADeSempre() {
        montar(EstadoDenuncia(motivo = MotivoDenuncia.ASSEDIO, dialogoBloqueioAberto = true))

        MotivoDenuncia.URGENTES.forEach { rule.onNodeWithText(TextosDenunciaUrgente.motivo(it)).assertDoesNotExist() }
        rule.onNodeWithText(TextosDenunciaUrgente.O_QUE).assertDoesNotExist()
        rule.onNodeWithTag("regra-do-bloqueio").assertDoesNotExist()
        rule.onNodeWithTag("denuncia-sobre-a-foto").assertExists()
    }

    @Test
    fun ligadoPerguntaOQueQuemEIdadeEAvisaDoRecado() {
        montar(
            EstadoDenuncia(
                motivo = MotivoDenuncia.CONTEUDO_INTIMO,
                urgente = ligado,
                respostas = RespostasUrgentes(conteudo = ConteudoDenunciado.RECADO_CHAMADA),
                faltam = setOf(FaltaNaUrgente.PAPEL),
            ),
        )

        listOf(
            TextosDenunciaUrgente.motivo(MotivoDenuncia.CONTEUDO_INTIMO),
            TextosDenunciaUrgente.motivo(MotivoDenuncia.VIOLENCIA_MULHER),
            TextosDenunciaUrgente.O_QUE,
            TextosDenunciaUrgente.QUEM_E,
            TextosDenunciaUrgente.FALTA_PAPEL,
            TextosDenunciaUrgente.IDADE,
            TextosDenunciaUrgente.POUCA_GENTE,
        ).forEach { rule.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        // Fica no rodapé ancorado, fora da rolagem.
        rule.onNodeWithText(TextosDenunciaUrgente.FALTAM_TITULO).assertIsDisplayed()
        rule.onNodeWithTag("denuncia-sobre-a-foto").assertDoesNotExist()
        rule.onNodeWithText(TextosDenunciaUrgente.COMO_REPRESENTA).assertDoesNotExist()
    }

    @Test
    fun motivosQueChegamDepoisEntramNoFimDaLista() {
        montar(EstadoDenuncia(urgente = ligado.copy(noFim = true)))

        fun topo(motivo: MotivoDenuncia) =
            rule.onNodeWithText(TextosSuporte.nome(motivo)).getUnclippedBoundsInRoot().top
        assertTrue(topo(MotivoDenuncia.CONTEUDO_INTIMO) > topo(MotivoDenuncia.OUTRO))
    }

    @Test
    fun fotoPorMotivoComumPerguntaAIdadeSoComORecursoLigado() {
        montar(EstadoDenuncia(motivo = MotivoDenuncia.ASSEDIO, urgente = ligado, sobreAFoto = true))

        rule.onNodeWithText(TextosDenunciaUrgente.IDADE).performScrollTo().assertIsDisplayed()
    }
}
