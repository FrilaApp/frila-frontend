package br.com.frila.app

import android.content.Intent
import br.com.frila.core.dominio.modelo.FonteDoPagamento

/** No release não há fonte: o pagamento fica desligado. A simulada só existe em `src/debug`. */
@Suppress("UNUSED_PARAMETER")
internal fun fonteDoPagamentoDoBuild(intent: Intent?): FonteDoPagamento? = null
