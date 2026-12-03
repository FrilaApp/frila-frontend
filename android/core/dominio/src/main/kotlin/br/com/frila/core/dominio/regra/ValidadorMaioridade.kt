package br.com.frila.core.dominio.regra

import br.com.frila.core.dominio.modelo.DataCivil

/** Idade mínima para cadastro de profissional (RN20), verificada sempre no fuso de Brasília. */
object ValidadorMaioridade {

    /** Plausibilidade do nascimento; a recusa de menor continua separada (RN20). */
    fun nascimentoValido(nascimento: DataCivil, hoje: DataCivil = DataCivil.hoje()): Boolean =
        nascimento <= hoje && nascimento.idadeEm(hoje) <= 100

    const val IDADE_MINIMA_ANOS = 18

    fun ehMaiorDeIdade(nascimento: DataCivil, hoje: DataCivil = DataCivil.hoje()): Boolean =
        nascimento.idadeEm(hoje) >= IDADE_MINIMA_ANOS
}
