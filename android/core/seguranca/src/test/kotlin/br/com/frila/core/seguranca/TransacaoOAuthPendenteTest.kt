package br.com.frila.core.seguranca

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TransacaoOAuthPendenteTest {

    private fun transacao(expiraEm: Long) = TransacaoOAuthPendente(
        provedor = ProvedorOAuthSocial.GOOGLE,
        transacaoId = "tx-sintetica",
        verifier = "verifier-sintetico",
        txLocal = "local-sintetico",
        expiraEmMillis = expiraEm,
    )

    @Test
    fun `provedor aceita apple e google em qualquer caixa e com espacos`() {
        assertEquals(ProvedorOAuthSocial.APPLE, ProvedorOAuthSocial.doValorOuNull("apple"))
        assertEquals(ProvedorOAuthSocial.GOOGLE, ProvedorOAuthSocial.doValorOuNull("google"))
        assertEquals(ProvedorOAuthSocial.APPLE, ProvedorOAuthSocial.doValorOuNull("  APPLE "))
        assertEquals(ProvedorOAuthSocial.GOOGLE, ProvedorOAuthSocial.doValorOuNull(" Google\n"))
    }

    @Test
    fun `provedor desconhecido, vazio ou nulo devolve null`() {
        assertNull(ProvedorOAuthSocial.doValorOuNull(null))
        assertNull(ProvedorOAuthSocial.doValorOuNull(""))
        assertNull(ProvedorOAuthSocial.doValorOuNull("   "))
        assertNull(ProvedorOAuthSocial.doValorOuNull("facebook"))
        assertNull(ProvedorOAuthSocial.doValorOuNull("goog le"))
    }

    @Test
    fun `transacao expira exatamente no instante limite`() {
        val t = transacao(expiraEm = 1_000L)

        assertFalse(t.expirou(agoraMillis = 999L))
        assertTrue(t.expirou(agoraMillis = 1_000L))
        assertTrue(t.expirou(agoraMillis = 1_001L))
    }
}
