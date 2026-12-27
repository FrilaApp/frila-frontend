package br.com.frila.core.dominio.modelo

/**
 * Motivo normativo de `/rpc/denunciar` (schema `MotivoDenuncia` do contrato, RF26, UC17).
 * Fraude e documento falso chegam por [OUTRO], com o relato.
 */
enum class MotivoDenuncia(val chave: String) {
    ASSEDIO("assedio"),
    DISCRIMINACAO("discriminacao"),
    RISCO_SEGURANCA("risco_seguranca"),
    OUTRO("outro"),
    /** Só com `recursos.denuncia_urgente`. */
    CONTEUDO_INTIMO("conteudo_intimo"),
    VIOLENCIA_MULHER("violencia_mulher"),
    ;

    val urgente: Boolean get() = this == CONTEUDO_INTIMO || this == VIOLENCIA_MULHER

    companion object {
        /** Os que a tela oferece sempre. */
        val COMUNS = entries.filterNot { it.urgente }
        val URGENTES = entries.filter { it.urgente }
    }
}

/** `ConteudoDenunciado` do contrato. `motivo_cancelamento` fica de fora, como na web: a tela não mostra esse texto. */
enum class ConteudoDenunciado(val chave: String) {
    FOTO_PERFIL("foto_perfil"),
    TEXTO_PERFIL("texto_perfil"),
    TEXTO_VAGA("texto_vaga"),
    RECADO_CHAMADA("recado_chamada"),
    NOME("nome"),
    NENHUM("nenhum"),
}

enum class PapelDeQuemAvisa(val chave: String) {
    VITIMA("vitima"),
    REPRESENTANTE("representante"),
    OUTRA_PESSOA("outra_pessoa"),
}

enum class RepresentacaoDeQuemAvisa(val chave: String) {
    ADVOGADO("advogado"),
    AUTORIDADE("autoridade"),
    RESPONSAVEL_LEGAL("responsavel_legal"),
    PESSOA_AUTORIZADA("pessoa_autorizada"),
}

enum class PareceMenor(val chave: String) {
    SIM("sim"),
    NAO("nao"),
    NAO_SEI("nao_sei"),
}

/** Alvo de denúncia ou bloqueio (schema `TipoDeAlvo`): os mesmos valores de `PerfilPublico.tipo`. */
enum class TipoDeAlvo(val chave: String) {
    PROFISSIONAL("profissional"),
    ESTABELECIMENTO("estabelecimento"),
}
