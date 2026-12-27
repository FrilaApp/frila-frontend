package br.com.frila.feature.vagas.feed

import java.math.BigDecimal
import java.util.Locale

/** A distância e o que ela mede, para a linha de dado: "4,2 km" "de distância" ou "até 5 km" "do centro da região". */
internal data class DistanciaDaVaga(val valor: String, val medida: String)

/**
 * Sem o endereço liberado (casa sem CNPJ, para quem ainda não tem o turno confirmado), o servidor mede até o centro da região, em
 * degraus. A casa pode estar mais longe, então a tela nunca diz só "até X km".
 */
internal fun distanciaDaVaga(km: Double, enderecoLiberado: Boolean): DistanciaDaVaga =
    if (enderecoLiberado) {
        DistanciaDaVaga("%.1f km".format(Locale("pt", "BR"), km), "de distância")
    } else {
        val semCasasVazias = BigDecimal.valueOf(km).stripTrailingZeros().toPlainString().replace('.', ',')
        DistanciaDaVaga("até $semCasasVazias km", "do centro da região")
    }
