package br.com.frila.feature.turnos.pagamento

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import br.com.frila.core.designsystem.componentes.FrilaGrupoDeLinhas
import br.com.frila.core.designsystem.componentes.FrilaLinhaDeNavegacao
import br.com.frila.core.dominio.modelo.FonteDoPagamento
import kotlinx.coroutines.CancellationException

/** A chave do pagamento: nula é desligada, e é o padrão. Hoje só o build de debug põe uma fonte aqui. */
val LocalFonteDoPagamento = staticCompositionLocalOf<FonteDoPagamento?> { null }

enum class LadoDoPagamento {
    CASA,
    PROFISSIONAL,
    ;

    /** Se o servidor mandou pagamento para esta posição; nulo é leitura que falhou. */
    internal suspend fun temPagamento(posicaoId: String, fonte: FonteDoPagamento, aoLerNome: (String?) -> Unit = {}): Boolean? = semFalhar {
        when (this) {
            CASA -> fonte.pagamentoDaCasa(posicaoId).also { aoLerNome(it?.favorecidoNome) } != null
            PROFISSIONAL -> fonte.pagamentoDoProfissional(posicaoId) != null
        }
    }
}

private inline fun <T> semFalhar(ler: () -> T): T? = try {
    ler()
} catch (cancelada: CancellationException) {
    throw cancelada
} catch (_: Exception) {
    null
}

/** Na memória, a resposta é a posição com pagamento; vazio é "não há". */
private const val SEM_PAGAMENTO = ""

/**
 * O único caminho para as telas do pagamento. Com a chave desligada não desenha nem pergunta nada, e a tela fica como é.
 * Ligada, pergunta ao abrir e ao voltar do segundo plano, e só aparece se o servidor mandar pagamento. Numa lista, a [memoria] é
 * da tela, e não do cartão: rolar não repete a pergunta.
 */
@Composable
fun EntradaDoPagamento(
    posicaoId: String,
    lado: LadoDoPagamento,
    modifier: Modifier = Modifier,
    memoria: MemoriaDoPagamento = lembrarMemoriaDoPagamento(),
    /** Onde há várias linhas, cada uma diz de quem é: o nome que a vaga já mostra ou, na posição aberta, o do pagamento. */
    identificar: Boolean = false,
    nomeNaVaga: String? = null,
) {
    val fonte = LocalFonteDoPagamento.current ?: return
    LaunchedEffect(posicaoId, fonte, memoria, memoria.versao) {
        memoria.perguntar(posicaoId) {
            lado.temPagamento(posicaoId, fonte) { memoria.anotarNome(posicaoId, it) }?.let { if (it) posicaoId else SEM_PAGAMENTO }
        }
    }
    val nome = if (identificar) nomeNaVaga ?: memoria.nome(posicaoId) else null
    memoria.posicao(posicaoId)?.let { LinhaDoPagamento(it, lado, fonte, modifier, nome) }
}

/** A entrada do profissional na candidatura, antes do turno. Só aparece depois de a cobrança dele existir. */
@Composable
fun PagamentoDaCandidatura(
    candidaturaId: String,
    modifier: Modifier = Modifier,
    memoria: MemoriaDoPagamento = lembrarMemoriaDoPagamento(),
) {
    val fonte = LocalFonteDoPagamento.current ?: return
    val chave = "candidatura:$candidaturaId"
    LaunchedEffect(chave, fonte, memoria, memoria.versao) {
        memoria.perguntar(chave) { semFalhar { fonte.posicaoComPagamento(candidaturaId) ?: SEM_PAGAMENTO } }
    }
    memoria.posicao(chave)?.let { LinhaDoPagamento(it, LadoDoPagamento.PROFISSIONAL, fonte, modifier) }
}

@Composable
private fun LinhaDoPagamento(
    posicaoId: String,
    lado: LadoDoPagamento,
    fonte: FonteDoPagamento,
    modifier: Modifier,
    nome: String? = null,
) {
    var aberta by rememberSaveable(posicaoId) { mutableStateOf(false) }
    FrilaGrupoDeLinhas(modifier = modifier) {
        linha {
            FrilaLinhaDeNavegacao(
                titulo = TextosDoPagamento.TITULO,
                subtitulo = nome ?: TextosDoPagamento.SUBTITULO_DA_ENTRADA,
                aoClicar = { aberta = true },
                modifier = Modifier.testTag("abrir-pagamento"),
            )
        }
    }
    if (aberta) {
        when (lado) {
            LadoDoPagamento.CASA -> FolhaDoPagamentoDaCasa(posicaoId, fonte, aoFechar = { aberta = false })
            LadoDoPagamento.PROFISSIONAL -> FolhaDoPagamentoDoProfissional(posicaoId, fonte, aoFechar = { aberta = false })
        }
    }
}
