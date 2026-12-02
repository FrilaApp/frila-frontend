package br.com.frila.feature.turnos

import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Paridade com o iOS (`TextosDaPresenca.swift:78-79`): hora no fuso de São Paulo (HH:mm) e distância em metros inteiros. */
class TextoCheckoutRegistradoTest {

    private val instante = Instant.parse("2026-11-02T03:05:00Z")

    @Test
    fun `com distancia diz a hora de Brasilia e os metros`() {
        assertEquals(
            "Check-out registrado às 00:05, a 20 m do endereço.",
            TextosCheckoutECodigo.checkoutRegistrado(instante, 20),
        )
    }

    @Test
    fun `sem distancia diz so a hora`() {
        assertEquals("Check-out registrado às 00:05.", TextosCheckoutECodigo.checkoutRegistrado(instante, null))
    }

    @Test
    fun `distancia zero ainda e dita`() {
        assertEquals(
            "Check-out registrado às 21:30, a 0 m do endereço.",
            TextosCheckoutECodigo.checkoutRegistrado(Instant.parse("2026-11-02T00:30:00Z"), 0),
        )
    }
}
