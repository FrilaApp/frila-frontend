package br.com.frila.app

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ChavesIncertasDaContaTest {
    private val contexto = ApplicationProvider.getApplicationContext<Context>()
    private val disco = contexto.getSharedPreferences("denuncias_sem_resposta", Context.MODE_PRIVATE)
    private var hora = 1_000_000_000_000L
    private var conta: String? = "conta"
    private val chave = UUID.randomUUID().toString()

    @Before
    fun limpar() {
        disco.edit().clear().commit()
    }

    /** Uma instância por tela, como no app. */
    private fun guardadas(preferencias: SharedPreferences = disco) = ChavesIncertasDaConta(contexto, { conta }, { hora }, preferencias)

    /** O disco recusa a gravação: nada muda, e o `commit` devolve falso. */
    private fun discoQueNaoGrava(): SharedPreferences = object : SharedPreferences by disco {
        override fun edit(): SharedPreferences.Editor {
            val editor = disco.edit()
            return object : SharedPreferences.Editor by editor {
                override fun putString(chave: String?, valor: String?) = this
                override fun commit() = false
            }
        }
    }

    @Test
    fun semRespostaAMesmaChaveValeAteCompletar24HorasSemRenovarNoReenvio() {
        guardadas().guardar("resumo", chave)
        hora += 23 * HORA
        guardadas().guardar("resumo", chave)
        assertEquals(chave, guardadas().chave("resumo"))

        hora += HORA

        assertNull(guardadas().chave("resumo"))
        assertEquals("", disco.getString("conta", null))
    }

    @Test
    fun semHoraOuComHoraNoFuturoNaoValeEEApagada() {
        disco.edit().putString("conta", "resumo|$chave").commit()
        assertNull(guardadas().chave("resumo"))
        assertEquals("", disco.getString("conta", null))

        guardadas().guardar("resumo", chave)
        hora -= HORA

        assertNull(guardadas().chave("resumo"))
    }

    @Test
    fun confirmadaNaoVoltaMesmoComODiscoRecusandoApagar() {
        guardadas().guardar("resumo", chave)

        guardadas(discoQueNaoGrava()).confirmar("resumo", chave)

        assertNull(guardadas().chave("resumo"))
    }

    @Test
    fun confirmadaNaoVoltaMesmoSemContaLegivelNaHora() {
        guardadas().guardar("resumo", chave)
        conta = null
        guardadas().confirmar("resumo", chave)
        conta = "conta"

        assertNull(guardadas().chave("resumo"))
    }

    private companion object {
        const val HORA = 60 * 60 * 1000L
    }
}
