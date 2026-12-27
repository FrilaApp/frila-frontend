package br.com.frila.feature.entrada

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo

/**
 * Predição de domínio para o campo de e-mail nas telas de entrada, senha e recuperação
 * (paridade com `SugestaoDominio.swift` do iOS; cartão Trello `xqHJ3fdC`).
 */
object SugestaoDeDominioDeEmail {
    val DOMINIOS: List<String> = listOf(
        "gmail.com",
        "hotmail.com",
        "outlook.com",
        "yahoo.com.br",
        "icloud.com",
        "yahoo.com",
        "uol.com.br",
    )

    /**
     * Devolve os domínios compatíveis com o prefixo após o único `@` (que não pode abrir o texto nem conter espaços).
     * Retorna lista vazia se não houver candidatos que completem o que já foi digitado.
     */
    fun candidatos(texto: String): List<String> {
        val primeiroArroba = texto.indexOf('@')
        if (primeiroArroba <= 0) return emptyList()
        if (texto.indexOf('@', startIndex = primeiroArroba + 1) >= 0) return emptyList()
        val parteLocal = texto.substring(0, primeiroArroba)
        if (parteLocal.any { it.isWhitespace() }) return emptyList()
        val prefixo = texto.substring(primeiroArroba + 1).lowercase()
        if (prefixo.any { it.isWhitespace() }) return emptyList()
        val compativeis = DOMINIOS.filter { it.startsWith(prefixo) }
        return if (compativeis.any { it != prefixo }) compativeis else emptyList()
    }

    /** Completa o e-mail trocando o trecho depois do `@` pelo [dominio] escolhido. */
    fun completar(texto: String, dominio: String): String {
        val arroba = texto.indexOf('@')
        if (arroba <= 0) return texto
        return "${texto.substring(0, arroba + 1)}$dominio"
    }
}

/**
 * Faixa horizontal de sugestões de domínio (`@gmail.com`, `@hotmail.com`, ...) compartilhada entre
 * `TelaEntrada`, `TelaEntradaComSenha` e `TelaRecuperacaoSenha`.
 */
@Composable
fun SugestoesDeDominioDeEmail(
    email: String,
    aoEscolher: (String) -> Unit,
    modifier: Modifier = Modifier,
    habilitado: Boolean = true,
) {
    if (!habilitado) return
    val candidatos = SugestaoDeDominioDeEmail.candidatos(email)
    if (candidatos.isEmpty()) return

    val cores = FrilaTema.cores
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("faixa-sugestoes-dominio")
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
    ) {
        candidatos.forEach { dominio ->
            SuggestionChip(
                onClick = { aoEscolher(SugestaoDeDominioDeEmail.completar(email, dominio)) },
                label = {
                    Text(
                        text = "@$dominio",
                        style = FrilaTipo.apoio,
                        color = cores.tinta,
                    )
                },
                colors = SuggestionChipDefaults.suggestionChipColors(
                    containerColor = cores.superficie,
                    labelColor = cores.tinta,
                ),
                border = SuggestionChipDefaults.suggestionChipBorder(
                    enabled = true,
                    borderColor = cores.borda,
                ),
                modifier = Modifier
                    .heightIn(min = FrilaMetricas.alvoMinimo)
                    .testTag("sugestao-dominio-$dominio"),
            )
        }
    }
}
