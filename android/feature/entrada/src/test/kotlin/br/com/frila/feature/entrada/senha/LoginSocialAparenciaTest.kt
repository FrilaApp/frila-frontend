package br.com.frila.feature.entrada.senha

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.ServicoAutenticacao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class LoginSocialAparenciaTest {
    @get:Rule val tela = createComposeRule()

    private fun montarTela(escuro: Boolean, grande: Boolean, social: Boolean, apple: Boolean) {
        val armazenamento = ArmazenamentoDeSessaoEmMemoria()
        val servico = ServicoAutenticacao(ClienteSupabase("https://frila.supabase.co", "chave-teste",
            armazenamentoDeSessao = armazenamento, engine = MockEngine { respond("{}") }))
        val vm = EntradaComSenhaViewModel(servico, armazenamento,
            escopo = CoroutineScope(Dispatchers.Default), mostrarLoginSocial = social, mostrarApple = apple)
        tela.setContent {
            val densidade = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(densidade.density, if (grande) 2f else 1f)) {
                FrilaTheme(temaEscuro = escuro) {
                    TelaEntradaComSenha(vm, aoAutenticar = {}, aoCriarConta = {},
                        aoRecuperarSenha = {}, aoEntrarDemonstracao = {})
                }
            }
        }
    }

    @Test fun releaseSemOptInNaoExibeLoginSocial() {
        montarTela(escuro = false, grande = false, social = false, apple = false)
        tela.onNodeWithText("Continuar com o Google").assertDoesNotExist()
        tela.onNodeWithText("Continuar com a Apple").assertDoesNotExist()
    }

    @Test fun releaseComOptInExibeApenasGoogle() {
        montarTela(escuro = false, grande = false, social = true, apple = false)
        conferirApenasGoogle()
    }

    @Test fun apenasGoogleNoEscuroComFonteDupla() {
        montarTela(escuro = true, grande = true, social = true, apple = false)
        conferirApenasGoogle()
    }

    private fun conferirApenasGoogle() {
        tela.onNodeWithText("Continuar com o Google").performScrollTo().assertHasClickAction()
        tela.onNodeWithText("Continuar com a Apple").assertDoesNotExist()
        tela.onNodeWithText("Private Relay", substring = true).assertDoesNotExist()
    }

    private fun conferirBotoes(escuro: Boolean, grande: Boolean) {
        montarTela(escuro, grande, social = true, apple = true)
        tela.onNodeWithText("Continuar com o Google").performScrollTo().assertHasClickAction()
        tela.onNodeWithText("Continuar com a Apple").performScrollTo().assertHasClickAction()
        val alturaGoogle = tela.onNodeWithText("Continuar com o Google").fetchSemanticsNode().size.height
        val alturaApple = tela.onNodeWithText("Continuar com a Apple").fetchSemanticsNode().size.height
        assertEquals("Apple e Google devem ter a mesma altura", alturaGoogle, alturaApple)
    }
    @Test fun toqueUsaAcaoExistente() {
        var toques = 0
        tela.setContent { FrilaTheme { BotaoGoogleOficial("Continuar com o Google", { toques++ }, true) } }
        tela.onNodeWithText("Continuar com o Google").performClick()
        assertEquals(1, toques)
    }
    @Test fun carregandoImpedeNovoToque() {
        tela.setContent { FrilaTheme { BotaoGoogleOficial("Continuar com o Google", {}, false) } }
        tela.onNodeWithText("Continuar com o Google").assertIsNotEnabled()
    }
    @Test fun appleEncaminhaUmToque() {
        var toques = 0
        tela.setContent { FrilaTheme { BotaoAppleOficial("Continuar com a Apple", { toques++ }, true) } }
        tela.onNodeWithText("Continuar com a Apple").performClick()
        assertEquals(1, toques)
    }
    @Test fun appleCarregandoImpedeToque() {
        tela.setContent { FrilaTheme { BotaoAppleOficial("Continuar com a Apple", {}, false) } }
        tela.onNodeWithText("Continuar com a Apple").assertIsNotEnabled()
    }
    @Test fun appleTelaEstreitaFonteGrandeMantemRespiro() {
        var margemPx = 0f
        tela.setContent {
            val densidade = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(densidade.density, 2f)) {
                margemPx = with(LocalDensity.current) { 12.dp.toPx() }
                FrilaTheme {
                    Box(Modifier.width(272.dp)) {
                        BotaoAppleOficial("Continuar com a Apple", {}, true, Modifier.fillMaxWidth())
                    }
                }
            }
        }
        val botao = tela.onRoot().fetchSemanticsNode().boundsInRoot
        val texto = tela.onNodeWithText("Continuar com a Apple", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Texto encostou na borda esquerda (${texto.left} < ${botao.left + margemPx})",
            texto.left >= botao.left + margemPx - 1f,
        )
        assertTrue(
            "Texto encostou/ultrapassou a borda direita (${texto.right} > ${botao.right - margemPx})",
            texto.right <= botao.right - margemPx + 1f,
        )
    }

    @Test fun claro() = conferirBotoes(false, false)
    @Test fun escuro() = conferirBotoes(true, false)
    @Test fun claroGrande() = conferirBotoes(false, true)
    @Test fun escuroGrande() = conferirBotoes(true, true)
}
