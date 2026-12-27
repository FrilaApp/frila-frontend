package br.com.frila.app

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.feature.suporte.AcoesDeSeguranca
import br.com.frila.feature.suporte.BloqueioDeAlvoViewModel
import br.com.frila.feature.suporte.TextosSuporte
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Denunciar e bloquear o perfil público que uma tela mostra (CD-RF12): a chamada recebida do profissional e, no item 187, o perfil
 * público visto pela casa. O alvo é o `id` do `PerfilPublico` como chegou à tela, nunca o id de conta (RN10).
 */
internal fun tipoDeAlvoDe(perfil: PerfilPublicoDto): TipoDeAlvo =
    if (perfil.tipo == TipoDeAlvo.PROFISSIONAL.chave) TipoDeAlvo.PROFISSIONAL else TipoDeAlvo.ESTABELECIMENTO

/**
 * O bloqueio avulso do [perfil], ou `null` enquanto a tela ainda não o conhece. [chave] separa o view model por tela e por
 * perfil: outro perfil na mesma posição da pilha recria o estado do bloqueio em vez de herdar o do anterior.
 */
@Composable
internal fun bloqueioDoPerfil(perfil: PerfilPublicoDto?, chave: String): BloqueioDeAlvoViewModel? =
    perfil?.let { koinViewModel(key = "$chave-${it.id}", parameters = { parametersOf(tipoDeAlvoDe(it), it.id) }) }

/**
 * Denunciar e bloquear a casa antes de ter turno com ela: no detalhe da vaga e no perfil que o nome da casa abre (D06). A
 * denúncia vai sem turno nem chamada, como na web.
 */
@Composable
internal fun SegurancaDaCasa(
    casa: PerfilPublicoDto,
    chave: String,
    navController: NavHostController,
    vagaId: String? = null,
) {
    val bloqueio = bloqueioDoPerfil(casa, chave) ?: return
    AcoesDeSeguranca(
        nome = casa.nome,
        viewModel = bloqueio,
        aoDenunciar = {
            navController.navigate(
                Rotas.denuncia(tipoDeAlvoDe(casa), casa.id, fotoId = casa.fotoId, vagaId = vagaId),
            )
        },
        rotuloBloqueado = TextosSuporte.BLOQUEOU_ESTABELECIMENTO,
        tagBase = "casa",
    )
}
