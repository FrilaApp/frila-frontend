package br.com.frila.feature.suporte

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.ProtocoloDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelaDenunciaTest {

    @get:Rule
    val rule = createComposeRule()

    private class Chamadas {
        val ligacoes = mutableListOf<String>()
        var envios = 0
        var abriuBloqueio = 0
        var cancelouBloqueio = 0
        var confirmouBloqueio = 0
        var fechou = 0
    }

    /** O estado vive no teste, como o `StateFlow` do ViewModel vive na tela; o bloqueio abre o diálogo como o ViewModel abriria. */
    private fun montar(
        inicial: EstadoDenuncia = EstadoDenuncia(),
        chamadas: Chamadas = Chamadas(),
        turno: Boolean = false,
        chamada: Boolean = false,
        comFoto: Boolean = false,
        alvoTipo: TipoDeAlvo = TipoDeAlvo.PROFISSIONAL,
    ): Chamadas {
        rule.setContent {
            var estado by mutableStateOf(inicial)
            FrilaTheme {
                ConteudoDenuncia(
                    estado = estado,
                    associadaAoTurno = turno,
                    associadaAChamada = chamada,
                    podeDenunciarFoto = comFoto,
                    aoMarcarSobreAFoto = { estado = estado.copy(sobreAFoto = it) },
                    aoEscolherMotivo = { estado = estado.copy(motivo = it) },
                    aoEditarRelato = { estado = estado.copy(relato = it) },
                    aoEnviar = { chamadas.envios++ },
                    aoAbrirBloqueio = { chamadas.abriuBloqueio++; estado = estado.copy(dialogoBloqueioAberto = true) },
                    aoCancelarBloqueio = { chamadas.cancelouBloqueio++; estado = estado.copy(dialogoBloqueioAberto = false) },
                    aoConfirmarBloqueio = { chamadas.confirmouBloqueio++; estado = estado.copy(dialogoBloqueioAberto = false) },
                    aoFechar = { chamadas.fechou++ },
                    aoLigar = { chamadas.ligacoes += it },
                    alvoTipo = alvoTipo,
                )
            }
        }
        return chamadas
    }

    @Test
    fun comFotoNoPerfilAOpcaoDaFotoApareceComOTextoDoIosEELigaNoToque() {
        montar(comFoto = true)

        rule.onNodeWithText(TextosSuporte.SOBRE_A_FOTO_EXPLICACAO).performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("denuncia-sobre-a-foto")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .performClick()

        rule.onNodeWithTag("denuncia-sobre-a-foto")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        rule.onNodeWithText(TextosSuporte.SOBRE_A_FOTO).assertIsDisplayed()
    }

    @Test
    fun semFotoNoPerfilAOpcaoDaFotoNaoAparece() {
        montar(comFoto = false)

        rule.onNodeWithTag("denuncia-sobre-a-foto").assertDoesNotExist()
        rule.onNodeWithText(TextosSuporte.SOBRE_A_FOTO).assertDoesNotExist()
    }

    @Test
    fun tituloEhCabecalhoEVoltarTemAlvoMinimo() {
        val c = montar()

        rule.onNodeWithText(TextosSuporte.TITULO)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        rule.onNodeWithContentDescription(TextosSuporte.ROTULO_VOLTAR)
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .performClick()

        assertEquals(1, c.fechou)
    }

    @Test
    fun oAvisoDeViolenciaContraAMulherVemLogoDepoisDoDeRiscoEmQualquerMotivo() {
        montar()
        val risco = "Em risco imediato, ligue 190 (Polícia Militar) ou 180 (Central de Atendimento à Mulher)"
        val violencia =
            "Em situações de violência contra a mulher, inclusive pela internet, ligue 180 (Central de Atendimento à Mulher), grátis, a qualquer hora."

        fun conferir() {
            rule.onNodeWithText(risco).performScrollTo().assertIsDisplayed()
            rule.onNodeWithText(violencia).performScrollTo().assertIsDisplayed()
            val fimDoRisco = rule.onNodeWithText(risco).getUnclippedBoundsInRoot().bottom
            val inicioDaViolencia = rule.onNodeWithText(violencia).getUnclippedBoundsInRoot().top
            assertTrue("o aviso vem depois do de risco", inicioDaViolencia >= fimDoRisco)
        }

        conferir()
        MotivoDenuncia.entries.forEach { motivo ->
            rule.onNodeWithText(TextosSuporte.nome(motivo)).performScrollTo().performClick()
            conferir()
        }
    }

    @Test
    fun atalhosDeEmergenciaFicamSempreAVistaEChamamOsNumeros() {
        val c = montar()

        rule.onNodeWithText(TextosSuporte.EMERGENCIA).assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.LIGAR_190).assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).performClick()
        rule.onNodeWithText(TextosSuporte.LIGAR_180).assertHeightIsAtLeast(FrilaMetricas.alvoMinimo).performClick()

        assertEquals(listOf("190", "180"), c.ligacoes)
    }

    @Test
    fun motivosSaoUmGrupoDeRadioSemNenhumMarcadoEComAlvoMinimo() {
        montar()

        MotivoDenuncia.entries.forEach { motivo ->
            rule.onNodeWithText(TextosSuporte.nome(motivo))
                .performScrollTo()
                .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                .assertIsNotSelected()
        }
        rule.onNodeWithText("Escolha um motivo para continuar.").assertIsDisplayed()

        rule.onNodeWithText(TextosSuporte.nome(MotivoDenuncia.DISCRIMINACAO)).performClick()

        rule.onNodeWithText(TextosSuporte.nome(MotivoDenuncia.DISCRIMINACAO)).assertIsSelected()
        rule.onNodeWithText("Escolha um motivo para continuar.").assertDoesNotExist()
    }

    @Test
    fun enviarSoHabilitaComMotivoERelatoDeDezCaracteresOuMais() {
        val c = montar()

        rule.onNodeWithText(TextosSuporte.ENVIAR).assertIsNotEnabled()
        rule.onNodeWithText(TextosSuporte.RELATO_DICA).performScrollTo().assertIsDisplayed()

        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)).performTextInput("123456789")
        rule.onNodeWithText(TextosSuporte.ENVIAR).assertIsNotEnabled()

        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)).performTextInput("0")
        rule.onNodeWithText(TextosSuporte.ENVIAR).assertIsNotEnabled()
        rule.onNodeWithText(TextosSuporte.nome(MotivoDenuncia.OUTRO)).performScrollTo().performClick()
        rule.onNodeWithText(TextosSuporte.RELATO_VALIDO).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.ENVIAR).assertIsEnabled().performClick()

        assertEquals(1, c.envios)
    }

    @Test
    fun mostraAAssociacaoComOTurnoEComAChamadaQuandoExistem() {
        montar(turno = true, chamada = true)

        rule.onNodeWithText(TextosSuporte.ASSOCIADA_AO_TURNO).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.ASSOCIADA_A_CHAMADA).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun semAssociacaoNaoMostraAvisoDeAssociacao() {
        montar()

        rule.onNodeWithText(TextosSuporte.ASSOCIADA_AO_TURNO).assertDoesNotExist()
        rule.onNodeWithText(TextosSuporte.ASSOCIADA_A_CHAMADA).assertDoesNotExist()
    }

    @Test
    fun enviandoDesabilitaOBotaoEMostraProgresso() {
        montar(EstadoDenuncia(motivo = MotivoDenuncia.ASSEDIO, relato = "relato bem comprido", enviando = true))

        rule.onNodeWithText(TextosSuporte.ENVIANDO).assertIsNotEnabled()
    }

    @Test
    fun erroDeEnvioApareceEOBotaoContinuaDisponivelParaNovaTentativa() {
        montar(EstadoDenuncia(motivo = MotivoDenuncia.ASSEDIO, relato = "relato bem comprido", erroDenuncia = TextosSuporte.ERRO_SEM_REDE))

        rule.onNodeWithText(TextosSuporte.ERRO_SEM_REDE).assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.ENVIAR).assertIsEnabled()
    }

    @Test
    fun denunciaEnviadaMostraProtocoloCurtoEPrazoEEscondeOFormulario() {
        val c = montar(
            EstadoDenuncia(
                relato = "relato bem comprido",
                protocolo = ProtocoloDto("6f1c2a4e-1111-2222-3333-444455556666", "denuncia", "2026-11-10T12:00:00Z", "2026-11-17"),
            ),
        )

        rule.onNodeWithText(TextosSuporte.ENVIADA).performScrollTo().assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        rule.onNodeWithText("#6F1C2A4E", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("17/11/2026", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.ENVIAR).assertDoesNotExist()
        rule.onNodeWithText(TextosSuporte.CONCLUIR).performClick()

        assertEquals(1, c.fechou)
    }

    @Test
    fun bloquearAbreODialogoEOEfeitoEstaEscritoAntesDeConfirmar() {
        val c = montar()

        rule.onNodeWithText(TextosSuporte.BLOQUEAR).performScrollTo().performClick()

        rule.onNodeWithText(TextosSuporte.BLOQUEIO_TITULO).assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        rule.onNodeWithText(TextosSuporte.BLOQUEIO_EFEITO).assertIsDisplayed()
        assertEquals("só abrir o diálogo não bloqueia", 0, c.confirmouBloqueio)
    }

    @Test
    fun cancelarOBloqueioFechaODialogoSemConfirmar() {
        val c = montar()

        rule.onNodeWithText(TextosSuporte.BLOQUEAR).performScrollTo().performClick()
        rule.onNodeWithText(TextosSuporte.CANCELAR).performClick()

        rule.onNodeWithText(TextosSuporte.BLOQUEIO_TITULO).assertDoesNotExist()
        assertEquals(1, c.cancelouBloqueio)
        assertEquals(0, c.confirmouBloqueio)
    }

    @Test
    fun confirmarOBloqueioChamaOCallbackUmaVez() {
        val c = montar(EstadoDenuncia(dialogoBloqueioAberto = true))

        rule.onNodeWithText(TextosSuporte.BLOQUEIO_CONFIRMAR).performClick()

        assertEquals(1, c.confirmouBloqueio)
    }

    @Test
    fun bloqueadoTrocaOBotaoPeloAviso() {
        montar(EstadoDenuncia(bloqueado = true))

        rule.onNodeWithText(TextosSuporte.BLOQUEADO).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.BLOQUEAR).assertDoesNotExist()
    }

    @Test
    fun erroDeBloqueioAparece() {
        montar(EstadoDenuncia(erroBloqueio = TextosSuporte.ERRO_GENERICO))

        rule.onNodeWithText(TextosSuporte.ERRO_GENERICO).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aoDenunciarEstabelecimentoOBloqueioMostraOTextoDaEquipe() {
        montar(alvoTipo = TipoDeAlvo.ESTABELECIMENTO)

        rule.onNodeWithText(TextosSuporte.BLOQUEAR).performScrollTo().performClick()

        rule.onNodeWithText(TextosSuporte.BLOQUEIO_EFEITO_ESTABELECIMENTO).assertIsDisplayed()
    }

    @Test
    fun duvidaNaDenunciaMostraTituloEFraseDaWebMantendoRelatoEBotaoEnviar() {
        montar(
            EstadoDenuncia(
                motivo = MotivoDenuncia.ASSEDIO,
                relato = "Relato guardado na tela.",
                respostaPerdidaDenuncia = true,
            ),
        )

        rule.onNodeWithText("Não deu para confirmar").assertIsDisplayed()
        rule.onNodeWithText("Envie de novo por esta tela, sem sair: assim a denúncia não duplica.").assertIsDisplayed()
        rule.onNodeWithText("Relato guardado na tela.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.ENVIAR).assertIsEnabled()
    }

    @Test
    fun duvidaNoBloqueioComProtocoloMantemProtocoloEMandaConferirEmBloqueados() {
        montar(
            EstadoDenuncia(
                protocolo = ProtocoloDto("6f1c2a4e-1111-2222-3333-444455556666", "denuncia", "2026-11-10T12:00:00Z", "2026-11-17"),
                respostaPerdidaBloqueio = true,
            ),
        )

        rule.onNodeWithText("#6F1C2A4E", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Não deu para confirmar").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.DUVIDA_BLOQUEIO).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.BLOQUEAR).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.BLOQUEADO).assertDoesNotExist()
    }

    @Test
    fun mudarConteudoDepoisDeDuvidaAvisaQueVaiComoNovaDenunciaESomeAPromessa() {
        montar(
            EstadoDenuncia(
                motivo = MotivoDenuncia.OUTRO,
                relato = "Outro relato guardado na tela.",
                mudouDepoisDeDuvidaDenuncia = true,
            ),
        )

        rule.onNodeWithText(TextosSuporte.DUVIDA_DENUNCIA_MUDOU_TITULO).assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.DUVIDA_DENUNCIA_MUDOU).assertIsDisplayed()
        rule.onNodeWithText(TextosSuporte.DUVIDA_DENUNCIA).assertDoesNotExist()
    }

    @Test
    fun outrosCanaisDoLigue180ApareceSempreEAbreAPaginaOficialComSeguranca() {
        val abertos = mutableListOf<android.content.Intent>()
        rule.setContent {
            val origem = androidx.compose.ui.platform.LocalContext.current
            val contexto = object : android.content.ContextWrapper(origem) {
                override fun startActivity(intent: android.content.Intent) {
                    abertos += intent
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides contexto) {
                FrilaTheme {
                    ConteudoDenuncia(
                        estado = EstadoDenuncia(),
                        associadaAoTurno = false,
                        associadaAChamada = false,
                        aoEscolherMotivo = {},
                        aoEditarRelato = {},
                        aoEnviar = {},
                        aoAbrirBloqueio = {},
                        aoCancelarBloqueio = {},
                        aoConfirmarBloqueio = {},
                        aoFechar = {},
                        aoLigar = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Outros canais do Ligue 180")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(FrilaMetricas.alvoMinimo)
            .performClick()

        assertEquals(1, abertos.size)
        assertEquals(android.content.Intent.ACTION_VIEW, abertos.single().action)
        assertEquals("https://www.gov.br/mulheres/pt-br/ligue180", abertos.single().data.toString())
        assertTrue(abertos.single().flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun outrosCanaisDoLigue180SemNavegadorNaoDerrubaATelaESegueAposEnvio() {
        rule.setContent {
            val origem = androidx.compose.ui.platform.LocalContext.current
            val contexto = object : android.content.ContextWrapper(origem) {
                override fun startActivity(intent: android.content.Intent) {
                    throw android.content.ActivityNotFoundException("sem navegador")
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides contexto) {
                FrilaTheme {
                    ConteudoDenuncia(
                        estado = EstadoDenuncia(
                            protocolo = ProtocoloDto("6f1c2a4e-1111-2222-3333-444455556666", "denuncia", "2026-11-10T12:00:00Z", "2026-11-17"),
                        ),
                        associadaAoTurno = false,
                        associadaAChamada = false,
                        aoEscolherMotivo = {},
                        aoEditarRelato = {},
                        aoEnviar = {},
                        aoAbrirBloqueio = {},
                        aoCancelarBloqueio = {},
                        aoConfirmarBloqueio = {},
                        aoFechar = {},
                        aoLigar = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Outros canais do Ligue 180")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
    }
}
