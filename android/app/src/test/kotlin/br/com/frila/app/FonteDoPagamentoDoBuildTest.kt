package br.com.frila.app

import android.app.Application
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Roda no debug e no release (a CI faz os dois): sem o pedido no Intent fica desligado, e no release nem com ele liga. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FonteDoPagamentoDoBuildTest {

    @Test
    fun `pagamento desligado por padrao, e o release nao tem como ligar`() {
        assertNull(fonteDoPagamentoDoBuild(null))
        assertNull(fonteDoPagamentoDoBuild(Intent()))
        val pedido = Intent().putExtra("frila.pagamento", "pago")
        assertEquals(BuildConfig.DEBUG, fonteDoPagamentoDoBuild(pedido) != null)
    }
}
