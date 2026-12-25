package br.com.frila.app.seguranca

import br.com.frila.feature.perfil.CompressorDeFotoPerfil
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.w3c.dom.Element

/**
 * Todo arquivo `EncryptedSharedPreferences` do app fica fora da cópia na nuvem e da troca de aparelho. A lista vem do código: um
 * arquivo cifrado novo reprova aqui até entrar nas regras. A foto de perfil não é cifrada: entra pela pasta em que o app a grava
 * ([CompressorDeFotoPerfil.PASTA]; que a foto só é gravada ali, quem confere é o `CompressorDeFotoPerfilIntegradoTest`).
 */
class CopiaDeSegurancaSemArquivoCifradoTest {

    /** Os módulos do `settings.gradle.kts` de [projeto]: um módulo novo entra na varredura sozinho. */
    private fun modulos(projeto: File): List<File> = Regex("""include\("([^"]+)"\)""").findAll(File(projeto, "settings.gradle.kts").readText())
        .map { File(projeto, it.groupValues[1].removePrefix(":").replace(':', '/')) }.toList()

    /** Os arquivos cifrados que o código do app cria, em todos os módulos e variantes (`main`, `debug`, `release`…), fora os testes. */
    private fun arquivosCifradosEm(projeto: File): Set<String> = modulos(projeto)
        .flatMap { modulo -> File(modulo, "src").listFiles { pasta -> pasta.isDirectory && !pasta.name.contains("test", ignoreCase = true) }.orEmpty().asList() }
        .flatMap { fonte -> fonte.walkTopDown().filter { it.extension == "kt" || it.extension == "java" }.toList() }
        .filter { "EncryptedSharedPreferences.create(" in it.readText() }
        .map { arquivo ->
            val nome = Regex("""const val NOME_PREFERENCIAS = "([^"]+)"""").find(arquivo.readText())
            checkNotNull(nome) { "${arquivo.name} cria um arquivo cifrado sem o nome em NOME_PREFERENCIAS: este teste não o enxerga" }.groupValues[1] + ".xml"
        }
        .toSet()

    private val projeto = File("..")
    private val arquivosCifrados: Set<String> = arquivosCifradosEm(projeto)

    private fun excluidos(arquivo: String, bloco: String, dominio: String = "sharedpref"): Set<String> {
        val raiz = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/xml/$arquivo")).documentElement
        val pai = if (raiz.tagName == bloco) raiz else raiz.getElementsByTagName(bloco).item(0) as Element
        val nos = pai.getElementsByTagName("exclude")
        return (0 until nos.length).map { nos.item(it) as Element }
            .filter { it.getAttribute("domain") == dominio }.map { it.getAttribute("path") }.toSet()
    }

    private val blocos = listOf(
        "data_extraction_rules.xml" to "cloud-backup",
        "data_extraction_rules.xml" to "device-transfer",
        "backup_rules.xml" to "full-backup-content",
    )

    @Test
    fun `os arquivos cifrados sao a sessao, o aparelho lembrado e a entrada em andamento`() {
        assertEquals(setOf("sessao_segura.xml", "dispositivo_confiavel_seguro.xml", "oauth_pendente_seguro.xml"), arquivosCifrados)
    }

    @Test
    fun `a varredura passa por todos os modulos do projeto`() {
        val pastas = modulos(projeto)
        assertTrue(pastas.size > 10, "o settings.gradle.kts mudou de formato: $pastas")
        for (pasta in pastas) assertTrue(File(pasta, "src").isDirectory, "não achei o código de $pasta")
    }

    @Test
    fun `um arquivo cifrado criado num modulo core ou feature e visto, e o de um teste nao`(@TempDir falso: File) {
        fun codigo(caminho: String, nome: String) = File(falso, caminho).apply { parentFile.mkdirs() }
            .writeText("const val NOME_PREFERENCIAS = \"$nome\"\nval p = EncryptedSharedPreferences.create(contexto, NOME_PREFERENCIAS)")
        File(falso, "settings.gradle.kts").writeText("include(\":app\")\ninclude(\":core:rede\")\ninclude(\":feature:conta\")")
        codigo("core/rede/src/main/kotlin/A.kt", "do_core")
        codigo("feature/conta/src/release/kotlin/B.kt", "da_feature")
        codigo("app/src/test/kotlin/C.kt", "do_teste")

        assertEquals(setOf("do_core.xml", "da_feature.xml"), arquivosCifradosEm(falso))
    }

    @Test
    fun `nenhum arquivo cifrado sai na copia da nuvem, na troca de aparelho ou na copia antiga`() {
        for ((arquivo, bloco) in blocos) {
            val faltam = arquivosCifrados - excluidos(arquivo, bloco)
            assertTrue(faltam.isEmpty(), "$arquivo ($bloco) deixa sair $faltam")
        }
    }

    @Test
    fun `a pasta da foto de perfil tambem fica de fora`() {
        for ((arquivo, bloco) in blocos) {
            assertTrue(CompressorDeFotoPerfil.PASTA in excluidos(arquivo, bloco, dominio = "file"), "$arquivo ($bloco) deixa sair a foto de perfil")
        }
    }

    @Test
    fun `a copia das regras em core seguranca e igual a do app`() {
        for (arquivo in listOf("data_extraction_rules.xml", "backup_rules.xml")) {
            assertEquals(File("src/main/res/xml/$arquivo").readText(), File("../core/seguranca/src/main/resources/xml/$arquivo").readText(), arquivo)
        }
    }
}
