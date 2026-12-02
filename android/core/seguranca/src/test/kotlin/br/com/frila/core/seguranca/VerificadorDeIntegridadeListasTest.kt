package br.com.frila.core.seguranca

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** Leitor sintético: só o campo de interesse muda; o resto é de um aparelho íntegro de release. */
private class LeitorFalso(
    private val caminhos: Set<String> = emptySet(),
    private val tags: String = "release-keys",
    private val fingerprint: String = "",
    private val hardware: String = "",
    private val produto: String = "",
) : LeitorDeAmbiente {
    override fun arquivoExiste(caminho: String) = caminho in caminhos
    override fun buildTags() = tags
    override fun buildFingerprint() = fingerprint
    override fun buildHardware() = hardware
    override fun buildProduct() = produto
    override fun assinaturasDoPacote() = emptyList<String>()
    override fun assinaturaEsperada(): String? = null
    override fun isDebug() = true
}

class VerificadorDeIntegridadeListasTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/sd/xbin/su", "/system/bin/failsafe/su",
            "/data/local/su", "/data/local/bin/su", "/data/local/xbin/su", "/system/app/Superuser.apk",
            "/system/app/Magisk.apk", "/sbin/.magisk",
        ],
    )
    fun `cada caminho de root conhecido marca root`(caminho: String) {
        val relatorio = VerificadorDeIntegridade.verificar(LeitorFalso(caminhos = setOf(caminho)))

        assertTrue(relatorio.rootDetectado)
        assertFalse(relatorio.emuladorDetectado)
    }

    @ParameterizedTest
    @ValueSource(strings = ["/system/bin/ls", "/sbin/su2", "/data/local/tmp"])
    fun `caminho desconhecido nao marca root`(caminho: String) {
        assertFalse(VerificadorDeIntegridade.verificar(LeitorFalso(caminhos = setOf(caminho))).rootDetectado)
    }

    @ParameterizedTest
    @ValueSource(strings = ["vbox86p", "VBOX86P", "genymotion_phone", "Genymotion_Phone", "emulator_x86", "EMULATOR"])
    fun `produto de emulador marca emulador em qualquer caixa`(produto: String) {
        val relatorio = VerificadorDeIntegridade.verificar(LeitorFalso(produto = produto))

        assertTrue(relatorio.emuladorDetectado)
        assertFalse(relatorio.rootDetectado)
    }

    @ParameterizedTest
    @ValueSource(strings = ["GOLDFISH", "Ranchu"])
    fun `hardware de emulador marca emulador em qualquer caixa`(hardware: String) {
        assertTrue(VerificadorDeIntegridade.verificar(LeitorFalso(hardware = hardware)).emuladorDetectado)
    }

    @ParameterizedTest
    @ValueSource(strings = ["GENERIC_X86/phone", "google/SDK_gphone/x", "Android/EMULATOR/x"])
    fun `fingerprint de emulador marca emulador em qualquer caixa`(fingerprint: String) {
        assertTrue(VerificadorDeIntegridade.verificar(LeitorFalso(fingerprint = fingerprint)).emuladorDetectado)
    }

    @ParameterizedTest
    @ValueSource(strings = ["pixel8", "samsung/a54"])
    fun `aparelho real nao marca emulador`(nome: String) {
        val relatorio = VerificadorDeIntegridade.verificar(
            LeitorFalso(produto = nome, hardware = "qcom", fingerprint = "google/$nome/release"),
        )

        assertFalse(relatorio.emuladorDetectado)
    }
}
