package br.com.frila.app

import android.content.Context
import br.com.frila.feature.suporte.ChavesIncertas

/**
 * [ChavesIncertas] em `SharedPreferences`, uma lista por conta (`resumo|chave`). Grava com `commit`: tem de estar no disco antes
 * de o pedido sair. Sem conta legível, não guarda nada.
 */
class ChavesIncertasDaConta(contexto: Context, private val conta: () -> String?) : ChavesIncertas {
    private val preferencias = contexto.applicationContext.getSharedPreferences("denuncias_sem_resposta", Context.MODE_PRIVATE)

    private fun ler(dono: String): List<Pair<String, String>> = preferencias.getString(dono, null)
        ?.lines()
        ?.mapNotNull { linha -> linha.split('|', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
        .orEmpty()

    private fun mudar(transformar: (List<Pair<String, String>>) -> List<Pair<String, String>>) {
        val dono = conta() ?: return
        val novas = transformar(ler(dono)).takeLast(MAXIMO)
        preferencias.edit().putString(dono, novas.joinToString("\n") { "${it.first}|${it.second}" }).commit()
    }

    override fun chave(resumo: String): String? = conta()?.let { dono -> ler(dono).firstOrNull { it.first == resumo }?.second }

    override fun guardar(resumo: String, chave: String) = mudar { atuais -> atuais.filterNot { it.first == resumo } + (resumo to chave) }

    override fun esquecer(resumo: String) = mudar { atuais -> atuais.filterNot { it.first == resumo } }

    private companion object {
        const val MAXIMO = 20
    }
}
