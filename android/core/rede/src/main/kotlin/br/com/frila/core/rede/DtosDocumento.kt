package br.com.frila.core.rede

@JvmInline
value class ChaveDispositivoDocumento(val valor: String)

@kotlinx.serialization.Serializable
data class InformarDocumentoDto(@kotlinx.serialization.SerialName("documento") val documento: String)

object DocumentoLogin {
    fun chaveDispositivo(documento: String): ChaveDispositivoDocumento = ChaveDispositivoDocumento(
        "doc:" + java.security.MessageDigest.getInstance("SHA-256")
            .digest(normalizar(documento).toByteArray(Charsets.US_ASCII))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) },
    )
    const val ROTULO = "CPF/CNPJ ou e-mail"
    const val AVISO_EMAIL = "Se mais de uma conta usa este documento, entre com o e-mail"
    fun normalizar(valor: String): String = valor.filterNot { it in ".-/ " }.map { if (it in 'a'..'z') it.uppercaseChar() else it }.joinToString("")
    fun formatoValido(valor: String, somenteCpf: Boolean = false): Boolean {
        val normal = normalizar(valor)
        return Regex("[0-9]{11}").matches(normal) || (!somenteCpf && Regex("[0-9A-Z]{12}[0-9]{2}").matches(normal))
    }
    fun mascarar(valor: String): String {
        val normal = normalizar(valor)
        return when {
            Regex("[0-9]{11}").matches(normal) -> normal.replace(Regex("([0-9]{3})([0-9]{3})([0-9]{3})([0-9]{2})"), "$1.$2.$3-$4")
            Regex("[0-9A-Z]{12}[0-9]{2}").matches(normal) -> normal.replace(Regex("(.{2})(.{3})(.{3})(.{4})(.{2})"), "$1.$2.$3/$4-$5")
            else -> valor
        }
    }
}
