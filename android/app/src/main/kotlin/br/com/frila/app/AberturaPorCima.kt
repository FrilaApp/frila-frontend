package br.com.frila.app

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDeepLinkRequest
import androidx.navigation.NavOptions
import androidx.navigation.navOptions

/*
 * O que um aviso ou um link abre, sempre por cima do que está aberto: nenhuma tela é fechada.
 *
 * Cada item (vaga, turno, chamada) tem a sua entrada na pilha, com os seus modelos de tela: o de antes fica como estava, com o
 * que estiver em andamento nele, e voltar o devolve. Só quando o item pedido já é o do topo a entrada é reaproveitada, para
 * não perder texto, folha nem rolagem.
 */

internal fun NavController.abrirRota(rota: String) = navigate(rota, comoAbrir(Uri.parse(rota)))

internal fun NavController.abrirLink(link: Uri) = navigate(NavDeepLinkRequest.Builder.fromUri(link).build(), comoAbrir(link))

private fun NavController.comoAbrir(alvo: Uri): NavOptions {
    val mesmoItemNoTopo = currentBackStackEntry?.mostra(alvo) == true
    return navOptions { launchSingleTop = mesmoItemNoTopo }
}

/**
 * [alvo] pede o item desta entrada: o caminho da tela dela, ou o do link dela, com os mesmos identificadores. Só conta o que
 * identifica o item, pelo nome; outro parâmetro e o que vem depois de `#` são ignorados. Na dúvida (identificador ausente, vazio ou repetido) não é o
 * mesmo item: abrir outra tela nunca mistura dois.
 */
private fun NavBackStackEntry.mostra(alvo: Uri): Boolean {
    val rota = destination.route ?: return false
    val caminho = rota.substringBefore('?')
    return listOfNotNull(caminho, "frila://$caminho", LINKS_DE_NOME_DIFERENTE[rota]).any { pede(alvo, it) }
}

/** [padrao] é um caminho de rota ou de link: `{nome}` no caminho, ou `chave={nome}` na consulta, identifica o item. */
private fun NavBackStackEntry.pede(alvo: Uri, padrao: String): Boolean {
    val identificadores = ARGUMENTO.findAll(padrao).map { it.groupValues[1] }.toList()
    if (identificadores.any { arguments?.getString(it).isNullOrEmpty() }) return false
    fun preencher(trecho: String) = ARGUMENTO.replace(trecho) { arguments?.getString(it.groupValues[1]).orEmpty() }
    val semFragmento = alvo.toString().substringBefore('#')
    if (Uri.decode(semFragmento.substringBefore('?')) != preencher(padrao.substringBefore('?'))) return false
    val chaveDe = padrao.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
        .associate { it.substringAfter('=').removeSurrounding("{", "}") to it.substringBefore('=') }
    return identificadores.all { nome ->
        val chave = chaveDe[nome]
        // Do caminho: não pode vir de novo na consulta. Da consulta: exatamente uma vez, e só com a chave do link.
        val naConsulta = chave?.let { alvo.getQueryParameters(it) }
        val comOutroNome = if (chave == nome) emptyList() else alvo.getQueryParameters(nome)
        comOutroNome.isEmpty() && (naConsulta == null || naConsulta == listOf(arguments?.getString(nome)))
    }
}

/** As telas cujo link não repete o nome da rota. */
private val LINKS_DE_NOME_DIFERENTE = mapOf(
    Rotas.DETALHE to DeepLinks.DETALHE_VAGA,
    Rotas.OCORRENCIA to DeepLinks.SUPORTE,
    RotasChamadaProfissional.RECEBIDA to RotasChamadaProfissional.DEEP_LINK_RECEBIDA,
)

private val ARGUMENTO = Regex("""\{(\w+)\}""")

/**
 * Uma tela de item só existe com o identificador dele. Um link pode trazer a chave e não o valor: aí a tela sai, para a de
 * baixo ou, sem nenhuma (link com o app fechado), para a rota com que o app abre. Devolve se saiu.
 */
@Composable
internal fun voltouSemIdentificador(identificador: String, navController: NavController, rotaDeAbertura: () -> String): Boolean {
    if (identificador.isNotBlank()) return false
    LaunchedEffect(Unit) {
        if (navController.previousBackStackEntry != null) {
            navController.popBackStack()
        } else {
            navController.navigate(rotaDeAbertura()) { popUpTo(0) { inclusive = true } }
        }
    }
    return true
}
