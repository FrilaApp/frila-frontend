package br.com.frila.app

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ProtocoloDto
import br.com.frila.feature.suporte.DenunciaViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

    private val enviadas = mutableListOf<String>()

    /** Uma tela de denúncia sobre o mesmo pedido, com as mesmas chaves guardadas. [responde] diz se o servidor responde. */
    private fun tela(responde: () -> Boolean) = DenunciaViewModel(
        alvoTipo = TipoDeAlvo.PROFISSIONAL,
        alvoId = "alvo",
        denunciar = { corpo ->
            enviadas += corpo.chave
            if (!responde()) throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "sem resposta")
            ProtocoloDto("6f1c2a4e-1111-2222-3333-444455556666", "denuncia", "2026-11-10T12:00:00Z", "2026-11-17")
        },
        bloquear = { _, _ -> error("não bloqueia") },
        escopo = CoroutineScope(Dispatchers.Unconfined),
        chavesIncertas = guardadas(),
    ).also {
        it.escolherMotivo(MotivoDenuncia.ASSEDIO)
        it.editarRelato("Relato com mais de dez caracteres.")
    }

    @Test
    fun confirmadaEmOutraTelaAPrimeiraMandaChaveNova() {
        val primeira = tela { false }
        primeira.enviarDenuncia()
        tela { true }.enviarDenuncia()

        primeira.enviarDenuncia()

        assertEquals(enviadas[0], enviadas[1])
        assertNotEquals(enviadas[0], enviadas[2])
    }

    @Test
    fun semConfirmacaoAPrimeiraTelaRepeteAChave() {
        val primeira = tela { false }
        primeira.enviarDenuncia()
        tela { false }.enviarDenuncia()

        primeira.enviarDenuncia()

        assertEquals(listOf(enviadas[0], enviadas[0], enviadas[0]), enviadas)
    }

    private companion object {
        const val HORA = 60 * 60 * 1000L
    }
}
