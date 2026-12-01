package br.com.frila.feature.chamadas.casa

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Cartão do item 310: a inicial do avatar sem foto é a 1ª letra do nome, sem espaços, em maiúscula, e "?" quando não há nome. */
class InicialDoNomeTest {

    @Test
    fun `pega a primeira letra em maiuscula`() = assertEquals("M", inicialDoNome("maria"))

    @Test
    fun `ignora espacos antes do nome`() = assertEquals("J", inicialDoNome("   joão silva"))

    @Test
    fun `nome vazio vira interrogacao`() = assertEquals("?", inicialDoNome(""))

    @Test
    fun `nome so de espacos vira interrogacao`() = assertEquals("?", inicialDoNome("   "))

    @Test
    fun `letra acentuada vai para maiuscula acentuada`() = assertEquals("Á", inicialDoNome("álvaro"))
}
