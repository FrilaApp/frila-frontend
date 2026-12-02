package br.com.frila.core.rede

import java.util.Base64
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ExtrairEmailDoJwtTest {

    private fun jwtComPayload(payloadJson: String): String {
        val codificador = Base64.getUrlEncoder().withoutPadding()
        val cabecalho = codificador.encodeToString("""{"alg":"HS256"}""".toByteArray())
        val payload = codificador.encodeToString(payloadJson.toByteArray())
        return "$cabecalho.$payload.assinatura-sintetica"
    }

    @Test
    fun `email do claim sai aparado e em minusculas`() {
        val jwt = jwtComPayload("""{"sub":"u1","email":"  Pessoa.Teste@Exemplo.COM  "}""")

        assertEquals("pessoa.teste@exemplo.com", ServicoAutenticacao.extrairEmailDoJwt(jwt))
    }

    @Test
    fun `email ja normalizado volta igual`() {
        val jwt = jwtComPayload("""{"email":"a@b.com"}""")

        assertEquals("a@b.com", ServicoAutenticacao.extrairEmailDoJwt(jwt))
    }

    @Test
    fun `sem o claim email devolve null`() {
        assertNull(ServicoAutenticacao.extrairEmailDoJwt(jwtComPayload("""{"sub":"u1"}""")))
    }

    @Test
    fun `claim email nulo devolve null e nao o texto null`() {
        assertNull(ServicoAutenticacao.extrairEmailDoJwt(jwtComPayload("""{"email":null}""")))
    }

    @Test
    fun `jwt com exatamente duas partes ainda entrega o email`() {
        val codificador = Base64.getUrlEncoder().withoutPadding()
        val jwt = "cabecalho." + codificador.encodeToString("""{"email":"A@B.com"}""".toByteArray())

        assertEquals("a@b.com", ServicoAutenticacao.extrairEmailDoJwt(jwt))
    }

    @Test
    fun `claim email vazio ou so com espacos devolve null`() {
        assertNull(ServicoAutenticacao.extrairEmailDoJwt(jwtComPayload("""{"email":""}""")))
        assertNull(ServicoAutenticacao.extrairEmailDoJwt(jwtComPayload("""{"email":"   "}""")))
    }

    @Test
    fun `jwt malformado devolve null sem lancar`() {
        assertNull(ServicoAutenticacao.extrairEmailDoJwt(""))
        assertNull(ServicoAutenticacao.extrairEmailDoJwt("semponto"))
        assertNull(ServicoAutenticacao.extrairEmailDoJwt("a.%%%nao-e-base64.c"))
        assertNull(ServicoAutenticacao.extrairEmailDoJwt("a.${Base64.getUrlEncoder().withoutPadding().encodeToString("nao json".toByteArray())}.c"))
    }
}
