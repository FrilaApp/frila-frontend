package br.com.frila.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ChavesDeDenunciaEBloqueioTest {
    private fun recursos(corpo: String) = configuracaoDoAppDeJson(Json.parseToJsonElement(corpo).jsonObject)

    @Test
    fun ausentesValemDesligadas() {
        val dto = recursos("""{"plataforma":"android","versao_minima":"1.0.0","recursos":{}}""")

        assertEquals(false, dto.recursos.denunciaUrgente)
        assertEquals(false, dto.recursos.aceiteDoBloqueio)
    }

    /** As telas leem a configuração guardada: as duas chaves têm de sobreviver à ida e volta. */
    @Test
    fun ligadasSobrevivemAoQueOAppGuarda() {
        val dto = recursos(
            """{"plataforma":"android","versao_minima":"1.0.0","recursos":{"denuncia_urgente":true,"aceite_do_bloqueio":true}}""",
        )
        val guardado = configuracaoDoAppDeJson(dto.paraJson())

        assertEquals(true, guardado.recursos.denunciaUrgente)
        assertEquals(true, guardado.recursos.aceiteDoBloqueio)
    }

    @Test
    fun cancelarConviteSoLigadoQuandoOServidorDizEContinuaLigadoNoQueOAppGuarda() {
        assertEquals(false, recursos("""{"plataforma":"android","versao_minima":"1.0.0","recursos":{}}""").recursos.cancelarConvite)
        val dto = recursos("""{"plataforma":"android","versao_minima":"1.0.0","recursos":{"cancelar_convite":true}}""")

        assertEquals(true, configuracaoDoAppDeJson(dto.paraJson()).recursos.cancelarConvite)
    }
}
