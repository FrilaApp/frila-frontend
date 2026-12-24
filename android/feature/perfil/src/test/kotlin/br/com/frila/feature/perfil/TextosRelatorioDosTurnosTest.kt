package br.com.frila.feature.perfil

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** O relatório dos turnos com os textos por extenso, e a trava contra o dinheiro "passar pelo Frila" (Termos, seção 6). */
class TextosRelatorioDosTurnosTest {

    @Test
    fun `o PDF e o compartilhamento usam o nome da web`() {
        assertEquals("FRILA — Relatório dos turnos", TextosRelatorioDosTurnos.TITULO_DO_PDF)
        assertEquals("FRILA — Relatório dos turnos (continuação)", TextosRelatorioDosTurnos.TITULO_DA_CONTINUACAO)
        assertEquals("Relatório dos turnos no Frila", TextosRelatorioDosTurnos.ASSUNTO)
        assertEquals(
            "O valor é o combinado entre a casa e o profissional, pago direto entre eles. O Frila não recebe, não repassa e não garante esse valor.",
            TextosRelatorioDosTurnos.AVISO_DO_RODAPE,
        )
    }

    @Test
    fun `o resumo fala de turnos e da soma combinada, com um e com varios`() {
        assertEquals("Turnos cumpridos: R$ 10 (1 turno)", TextosRelatorioDosTurnos.cumpridos("R$ 10", 1))
        assertEquals("Turnos agendados: R$ 20 (2 turnos)", TextosRelatorioDosTurnos.agendados("R$ 20", 2))
        assertEquals("Soma dos valores combinados: R$ 30", TextosRelatorioDosTurnos.soma("R$ 30"))
    }

    @Test
    fun `nenhum texto do app fala em repasse, remuneracao, extrato ou saldo`() {
        val raiz = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val textoEntreAspas = Regex("\"(?:[^\"\\\\]|\\\\.)*\"")
        val proibido = Regex("repasses?\\b|remuneraç|\\bextrato|\\bsaldo\\b", RegexOption.IGNORE_CASE)
        val achados = raiz.walkTopDown()
            .onEnter { it.name != "build" && it.name != "test" && it.name != "androidTest" }
            .filter { it.extension == "kt" && "/src/main/" in it.path }
            .flatMap { arquivo ->
                arquivo.readLines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("//") || it.trim().startsWith("/*") }
                    .flatMap { linha -> textoEntreAspas.findAll(linha).map { it.value } }
                    // Nome de arquivo ou de pasta não é texto de tela: o que a pessoa lê tem espaço.
                    .filter { ' ' in it && proibido.containsMatchIn(it) }
                    .map { "${arquivo.name}: $it" }
            }
            .toList()
        assertTrue("Textos que sugerem dinheiro passando pelo Frila: $achados", achados.isEmpty())
    }
}
