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
        assertEquals("Soma dos valores combinados: R$ 30", TextosRelatorioDosTurnos.somaComCancelados("R$ 30", 0))
        assertEquals(
            "Soma dos valores combinados: R$ 30 | 1 cancelado, fora do valor",
            TextosRelatorioDosTurnos.somaComCancelados("R$ 30", 1),
        )
        assertEquals(
            "Soma dos valores combinados: R$ 30 | 2 cancelados, fora do valor",
            TextosRelatorioDosTurnos.somaComCancelados("R$ 30", 2),
        )
    }

    @Test
    fun `nenhum texto do app fala em repasse, remuneracao, extrato ou saldo`() {
        val raiz = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val textoEntreAspas = Regex("\"(?:[^\"\\\\]|\\\\.)*\"")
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

        val arquivosXml = raiz.walkTopDown()
            .onEnter { it.name != "build" && it.name != "test" && it.name != "androidTest" }
            .filter { it.name == "strings.xml" && "/src/main/res/" in it.path }
            .toList()
        assertTrue("nenhum strings.xml lido: a varredura não prova nada", arquivosXml.isNotEmpty())
        val achadosNoXml = arquivosXml.flatMap { arquivo -> proibidosNoXml(arquivo.readText()).map { "${arquivo.path}: $it" } }
        assertTrue("Textos que sugerem dinheiro passando pelo Frila: $achadosNoXml", achadosNoXml.isEmpty())
    }

    @Test
    fun `a varredura do strings xml pega o texto e ignora o comentario e o nome do recurso`() {
        val xml = """
            <resources>
                <!-- Histórico de turnos e extrato -->
                <string name="extrato_titulo">Relatório dos turnos</string>
                <string name="a">Seu <b>saldo</b> do mês</string>
                <plurals name="b"><item quantity="one">Repasse</item></plurals>
                <string name="c"><![CDATA[Baixe o <b>extrato</b> do mês]]></string>
                <string name="d"><![CDATA[Sua remuneração]]></string>
            </resources>
        """
        assertEquals(listOf("saldo", "Repasse", "extrato", "Sua remuneração"), proibidosNoXml(xml))
    }

    private val proibido = Regex("repasses?\\b|remuneraç|\\bextrato|\\bsaldo\\b", RegexOption.IGNORE_CASE)

    private val comentario = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val cdata = Regex("<!\\[CDATA\\[(.*?)]]>", RegexOption.DOT_MATCHES_ALL)

    /** Os textos proibidos entre as marcas de um strings.xml, sem os comentários nem os atributos. O texto em CDATA também conta. */
    private fun proibidosNoXml(xml: String): List<String> =
        Regex(">([^<]+)<").findAll(xml.replace(comentario, "").replace(cdata) { it.groupValues[1] })
            .map { it.groupValues[1].trim() }
            .filter { proibido.containsMatchIn(it) }
            .toList()
}
