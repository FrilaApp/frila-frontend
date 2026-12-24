package br.com.frila.core.designsystem.componentes

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** Os textos da confirmação de saída, os mesmos do iOS (`PerfisDaConta.swift`, `FolhaDeConfirmacaoDeSaida`). */
object TextosConfirmarSaida {
    const val TITULO = "Sair da conta?"
    const val EXPLICACAO = "Encerra a sessão neste aparelho. Você pode entrar de novo quando quiser."
    const val CANCELAR = "Cancelar"
    const val SAIR = "Sair"

    /** Só para quem parou no meio do cadastro e ainda não tem a aba Conta (iOS: `ExclusaoDeContaNoCadastro`). */
    const val EXCLUIR_CONTA = "Excluir conta"

    /** Os mesmos identificadores de acessibilidade do iOS. */
    const val TAG_CANCELAR = "botao-cancelar-saida-dialogo"
    const val TAG_SAIR = "botao-confirmar-saida-dialogo"
    const val TAG_EXCLUIR_CONTA = "cadastro-excluir-conta"
}

/**
 * A confirmação de "Sair da conta", a mesma no Perfil e na conta suspensa. Quem chama guarda se está aberta: o diálogo
 * só avisa a escolha. Fechar por fora (voltar, tocar fora) conta como Cancelar.
 *
 * [aoExcluirConta] acrescenta "Excluir conta" a esta saída, como a folha do iOS na criação do perfil: abre a tela de
 * exclusão, que tem a própria confirmação.
 */
@Composable
fun DialogoConfirmarSaida(
    aoCancelar: () -> Unit,
    aoConfirmar: () -> Unit,
    aoExcluirConta: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = aoCancelar,
        title = { Text(TextosConfirmarSaida.TITULO) },
        text = {
            Column {
                Text(TextosConfirmarSaida.EXPLICACAO)
                aoExcluirConta?.let {
                    AcaoDiscreta(
                        texto = TextosConfirmarSaida.EXCLUIR_CONTA,
                        aoClicar = it,
                        modifier = Modifier.testTag(TextosConfirmarSaida.TAG_EXCLUIR_CONTA),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = aoConfirmar, modifier = Modifier.testTag(TextosConfirmarSaida.TAG_SAIR)) {
                Text(TextosConfirmarSaida.SAIR)
            }
        },
        dismissButton = {
            TextButton(onClick = aoCancelar, modifier = Modifier.testTag(TextosConfirmarSaida.TAG_CANCELAR)) {
                Text(TextosConfirmarSaida.CANCELAR)
            }
        },
    )
}
