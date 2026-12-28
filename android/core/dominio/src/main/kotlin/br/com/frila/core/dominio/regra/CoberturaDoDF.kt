package br.com.frila.core.dominio.regra

import br.com.frila.core.dominio.modelo.Coordenada
import java.text.Normalizer
import java.util.Locale

/**
 * Cobertura atual do Frila: o Distrito Federal. Endereço fora dele pode ser cadastrado, mas a pessoa é avisada de que o foco e
 * a cobertura do Frila, por ora, são só do DF (decisão da PO sobre o relatório de testes da 0.5.5, item A6). Porte de
 * `iOS/Sources/Dominio/CoberturaDoDF.swift`, com os mesmos limites e a mesma ordem de decisão.
 *
 * A conferência é uma heurística local, sem rede: usa a unidade federativa que o geocodificador devolve quando existe e, sem
 * ela, um retângulo que envolve o DF. O retângulo é folgado de propósito e inclui um pedaço do Entorno em Goiás, então um ponto
 * de fora pode passar por dentro. O aviso é informativo: nunca impede o cadastro nem decide quem recebe vaga (isso é do servidor).
 */
/**
 * Resultado da classificação de cobertura para fluxos que exigem confirmação do Distrito Federal
 * (ex.: cadastro de estabelecimento). Sem unidade federativa confiável dentro do retângulo folgado,
 * devolve [INDETERMINADO] para que o fluxo resolva via geocodificação reversa ou falhe fechado.
 */
enum class ClassificacaoCoberturaDF {
    DENTRO_DO_DF,
    FORA_DO_DF,
    INDETERMINADO,
}

object CoberturaDoDF {
    /** Retângulo que envolve o Distrito Federal (limites do GDF, com folga de cerca de 1 km). */
    internal val LATITUDES = -16.06..-15.49
    internal val LONGITUDES = -48.30..-47.29

    /**
     * Classifica o ponto em [ClassificacaoCoberturaDF.DENTRO_DO_DF], [ClassificacaoCoberturaDF.FORA_DO_DF]
     * ou [ClassificacaoCoberturaDF.INDETERMINADO].
     *
     * Sem [area] (UF) confiável, um ponto dentro do retângulo folgado do DF (que inclui o Entorno em GO)
     * nunca é promovido a [ClassificacaoCoberturaDF.DENTRO_DO_DF]: retorna [ClassificacaoCoberturaDF.INDETERMINADO].
     */
    fun classificar(
        latitude: Double,
        longitude: Double,
        area: String? = null,
        codigoDoPais: String? = null,
    ): ClassificacaoCoberturaDF {
        val pais = codigoDoPais?.trim()?.uppercase(Locale.ROOT)
        if (!pais.isNullOrEmpty() && pais != "BR") return ClassificacaoCoberturaDF.FORA_DO_DF
        val uf = normalizar(area)
        if (!uf.isNullOrEmpty()) {
            return if (uf in NOMES_DO_DF) ClassificacaoCoberturaDF.DENTRO_DO_DF else ClassificacaoCoberturaDF.FORA_DO_DF
        }
        return if (latitude in LATITUDES && longitude in LONGITUDES) {
            ClassificacaoCoberturaDF.INDETERMINADO
        } else {
            ClassificacaoCoberturaDF.FORA_DO_DF
        }
    }

    fun classificar(coordenada: Coordenada, area: String? = null, codigoDoPais: String? = null): ClassificacaoCoberturaDF =
        classificar(coordenada.latitude, coordenada.longitude, area, codigoDoPais)

    /**
     * `true` quando o ponto está fora do Distrito Federal. [area] é a unidade federativa como o geocodificador a devolveu
     * ("DF", "Distrito Federal", "Federal District", "GO"…) e, quando vem, vale mais que o retângulo; [codigoDoPais] é o código
     * ISO do país ("BR"…), quando o geocodificador o traz.
     */
    fun estaForaDoDF(latitude: Double, longitude: Double, area: String? = null, codigoDoPais: String? = null): Boolean =
        classificar(latitude, longitude, area, codigoDoPais) == ClassificacaoCoberturaDF.FORA_DO_DF

    fun estaForaDoDF(coordenada: Coordenada, area: String? = null, codigoDoPais: String? = null): Boolean =
        estaForaDoDF(coordenada.latitude, coordenada.longitude, area, codigoDoPais)

    private val NOMES_DO_DF = setOf("df", "distrito federal", "federal district")

    /** Sem acento e em minúsculas, como o `folding(.diacriticInsensitive, .caseInsensitive)` do iOS. */
    private fun normalizar(texto: String?): String? = texto?.trim()?.let {
        Normalizer.normalize(it, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
    }
}
