package br.com.frila.app

import android.content.Context
import android.content.SharedPreferences
import br.com.frila.feature.suporte.ChavesIncertas
import java.util.Collections

/**
 * [ChavesIncertas] em `SharedPreferences`, uma lista por conta (`resumo|chave|criadaEm`). Grava com `commit`: tem de estar no disco
 * antes de o pedido sair. Sem conta legível, não guarda nada. A chave vale 24 horas.
 */
class ChavesIncertasDaConta(
    contexto: Context,
    private val conta: () -> String?,
    private val agora: () -> Long = System::currentTimeMillis,
    private val preferencias: SharedPreferences =
        contexto.applicationContext.getSharedPreferences("denuncias_sem_resposta", Context.MODE_PRIVATE),
) : ChavesIncertas {

    /** Só as que valem: sem hora, vencida ou com hora no futuro (relógio voltado) fica de fora. */
    private fun ler(dono: String): List<List<String>> = preferencias.getString(dono, null)
        ?.lines()
        ?.map { it.split('|') }
        ?.filter { linha -> linha.getOrNull(2)?.toLongOrNull()?.let { agora() - it in 0 until VALIDADE_MS } == true }
        .orEmpty()

    private fun mudar(transformar: (List<List<String>>) -> List<List<String>>) {
        val dono = conta() ?: return
        val novas = transformar(ler(dono)).takeLast(MAXIMO)
        preferencias.edit().putString(dono, novas.joinToString("\n") { it.joinToString("|") }).commit()
    }

    override fun chave(resumo: String): String? {
        mudar { it } // o que não vale mais é apagado na leitura
        return conta()?.let { dono -> ler(dono).firstOrNull { it[0] == resumo && it[1] !in confirmadas }?.get(1) }
    }

    /** Repetir o envio não renova a validade. */
    override fun guardar(resumo: String, chave: String) = mudar { atuais ->
        val criadaEm = atuais.firstOrNull { it[0] == resumo && it[1] == chave }?.get(2) ?: agora().toString()
        atuais.filterNot { it[0] == resumo } + listOf(listOf(resumo, chave, criadaEm))
    }

    override fun esquecer(resumo: String) = mudar { atuais -> atuais.filterNot { it[0] == resumo } }

    override fun confirmada(chave: String) = chave in confirmadas

    override fun confirmar(resumo: String, chave: String) = confirmadas.add(chave).let { esquecer(resumo) }

    private companion object {
        const val MAXIMO = 20
        const val VALIDADE_MS = 24 * 60 * 60 * 1000L

        /** Vale enquanto o app estiver aberto, para todas as telas: cobre o que o disco não apagou. */
        val confirmadas: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    }
}
