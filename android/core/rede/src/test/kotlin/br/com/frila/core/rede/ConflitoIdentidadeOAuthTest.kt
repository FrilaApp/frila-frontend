package br.com.frila.core.rede

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class ConflitoIdentidadeOAuthTest {

    private fun erro(
        codigo: CodigoErroAPI = CodigoErroAPI.DESCONHECIDO,
        codigoOriginal: String = "outro_erro",
        detalhes: String? = null,
    ) = ErroDaApi(codigo, codigoOriginal, detalhes, mensagemCrua = "sintetica")

    @Test
    fun `codigo CONTA_EXISTENTE e conflito mesmo sem texto reconhecivel`() {
        assertTrue(SegurancaOAuthSocial.ehErroConflitoIdentidade(erro(codigo = CodigoErroAPI.CONTA_EXISTENTE)))
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["conflito_identidade", "identity_already_exists", "manual_linking", "email_conflict", "already registered"],
    )
    fun `cada trecho conhecido em codigoOriginal e conflito`(trecho: String) {
        assertTrue(SegurancaOAuthSocial.ehErroConflitoIdentidade(erro(codigoOriginal = trecho)))
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["conflito_identidade", "identity_already_exists", "manual_linking", "email_conflict", "already registered"],
    )
    fun `cada trecho conhecido em detalhes e conflito`(trecho: String) {
        assertTrue(SegurancaOAuthSocial.ehErroConflitoIdentidade(erro(detalhes = "falha: $trecho no provedor")))
    }

    @Test
    fun `a comparacao ignora maiusculas`() {
        assertTrue(SegurancaOAuthSocial.ehErroConflitoIdentidade(erro(codigoOriginal = "CONFLITO_IDENTIDADE")))
        assertTrue(SegurancaOAuthSocial.ehErroConflitoIdentidade(erro(detalhes = "User Already Registered")))
        assertTrue(SegurancaOAuthSocial.ehErroConflitoIdentidade(erro(detalhes = "Identity_Already_Exists")))
    }

    @Test
    fun `erro comum nao e conflito`() {
        assertFalse(SegurancaOAuthSocial.ehErroConflitoIdentidade(erro()))
        assertFalse(SegurancaOAuthSocial.ehErroConflitoIdentidade(erro(detalhes = "tempo esgotado")))
        assertFalse(SegurancaOAuthSocial.ehErroConflitoIdentidade(erro(codigo = CodigoErroAPI.SEM_REDE)))
    }
}
