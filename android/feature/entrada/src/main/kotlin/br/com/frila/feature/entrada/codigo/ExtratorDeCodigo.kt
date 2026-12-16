package br.com.frila.feature.entrada.codigo

/**
 * Tira o código de entrada de um texto colado, que pode vir com sujeira ("Seu código: 123456"). Porta de
 * `ExtratorDeCodigo.swift:3-39` (iOS é a referência): a regra é a do campo do código, exatamente 6 números;
 * espaço e traço entre números ("123 456", "123-456") fazem parte do mesmo código. Se não houver exatamente
 * um código possível, devolve `null` e nada é preenchido. Dois grupos de 6 diferentes valem `null`; o mesmo
 * grupo repetido vale um só; 7 ou mais números seguidos não são um código.
 */
internal object ExtratorDeCodigo {
    const val TAMANHO = 6

    /** O mesmo conjunto do iOS: `-`, espaço, espaço sem quebra (U+00A0), hífen sem quebra (U+2011) e meia-risca (U+2013). */
    private val SEPARADORES = setOf('-', ' ', ' ', '‑', '–')

    fun extrair(texto: String): String? {
        val grupos = mutableListOf<String>()
        val atual = StringBuilder()
        val pendente = StringBuilder()

        for (caractere in texto) {
            if (caractere.isDigit()) {
                atual.append(pendente)
                pendente.clear()
                atual.append(caractere)
            } else if (caractere in SEPARADORES && atual.isNotEmpty()) {
                pendente.append(caractere)
            } else {
                if (atual.isNotEmpty()) grupos += atual.toString()
                atual.clear()
                pendente.clear()
            }
        }
        if (atual.isNotEmpty()) grupos += atual.toString()

        val candidatos = grupos
            .map { grupo -> grupo.filter { it.isDigit() } }
            .filter { it.length == TAMANHO }
            .distinct()
        return candidatos.singleOrNull()
    }
}
