package br.com.frila.app

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import br.com.frila.feature.chamadas.casa.AcompanharChamadasViewModel
import br.com.frila.feature.chamadas.casa.ChamadaDiretaViewModel
import br.com.frila.feature.chamadas.casa.ChamarOutraPessoaViewModel
import br.com.frila.feature.chamadas.casa.BuscaDeProfissionaisViewModel
import br.com.frila.core.designsystem.componentes.FrilaDivisoria
import br.com.frila.feature.chamadas.casa.EstadoPerfilPublico
import br.com.frila.feature.chamadas.casa.PerfilPublicoViewModel
import br.com.frila.feature.chamadas.casa.RascunhoDeVagaDaBusca
import br.com.frila.feature.chamadas.casa.HorarioDaBusca
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.feature.perfil.EnderecosOficiais
import br.com.frila.feature.chamadas.casa.TelaAcompanharChamadas
import br.com.frila.feature.chamadas.casa.TelaBuscaDeProfissionais
import br.com.frila.feature.chamadas.casa.TelaChamadaDireta
import br.com.frila.feature.chamadas.casa.TelaChamarOutraPessoa
import br.com.frila.feature.chamadas.casa.TelaPerfilPublico
import br.com.frila.feature.chamadas.casa.VagaAnteriorChamada
import br.com.frila.feature.suporte.AcoesDeSeguranca
import java.time.Instant
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Destinos do lado da casa na chamada direta (perfil público, folha de chamar, acompanhar). Ficam num arquivo
 * próprio para o grafo principal só ganhar uma chamada. As rotas existem sempre; quem decide mostrar a entrada
 * é a chave `chamada_direta` (`chamadaDiretaHabilitada` em [AppNavegacao]), e a folha confere a chave de novo
 * ao carregar.
 */
internal object RotasChamadaCasa {
    /** `comChamar=false` abre o perfil só para ler (os candidatos da vaga, como o iOS); ausente vale `true` (a busca). */
    const val PERFIL_PUBLICO = "chamada/perfil/{estabelecimentoId}/{profissionalId}?comChamar={comChamar}"
    const val CHAMAR =
        "chamada/chamar/{estabelecimentoId}/{profissionalId}" +
            "?regiaoId={regiaoId}&funcao={funcao}&valorCentavos={valorCentavos}&inicio={inicio}&fim={fim}"
    /** `buscaEncerrada=true`: a casa parou de procurar gente para a vaga, então a tela não oferece publicar para todos. */
    const val ACOMPANHAR = "chamada/acompanhar/{vagaId}?buscaEncerrada={buscaEncerrada}&estabelecimentoId={estabelecimentoId}"

    /** Busca de profissionais (tela provisória): só existe no grafo com a chave `busca_profissionais` ligada. */
    const val BUSCA = "chamada/buscar/{estabelecimentoId}"

    /** "Publicar para todos" da busca vazia: a publicação de vaga já com o serviço e o horário buscados. */
    const val PUBLICAR_DA_BUSCA = "chamada/publicar-da-busca/{estabelecimentoId}/{funcaoId}?inicio={inicio}&fim={fim}"

    private const val SEM_HORARIO = -1L

    private const val SEM_REGIAO = -1

    private const val SEM_VALOR = -1L

    fun perfilPublico(estabelecimentoId: String, profissionalId: String, comChamar: Boolean = true) =
        "chamada/perfil/${Uri.encode(estabelecimentoId)}/${Uri.encode(profissionalId)}" + (if (comChamar) "" else "?comChamar=false")

    /** [regiaoId] é o da busca, quando a chamada nasce dela (0.2.88); [vagaAnterior] vem de "Chamar de novo" no turno (rZB0pa5a / F6). */
    fun chamar(
        estabelecimentoId: String,
        profissionalId: String,
        regiaoId: Int? = null,
        vagaAnterior: VagaAnteriorChamada? = null,
    ): String {
        val params = buildList {
            regiaoId?.let { add("regiaoId=$it") }
            vagaAnterior?.let { anterior ->
                if (anterior.funcao.isNotBlank()) add("funcao=${Uri.encode(anterior.funcao)}")
                anterior.valorCentavos?.takeIf { it > 0L }?.let { add("valorCentavos=$it") }
                anterior.inicio?.let { add("inicio=${it.epochSecond}") }
                anterior.fim?.let { add("fim=${it.epochSecond}") }
            }
        }
        val query = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        return "chamada/chamar/${Uri.encode(estabelecimentoId)}/${Uri.encode(profissionalId)}$query"
    }

    fun acompanhar(vagaId: String, buscaEncerrada: Boolean = false, estabelecimentoId: String? = null): String {
        val params = buildList {
            if (buscaEncerrada) add("buscaEncerrada=true")
            if (!estabelecimentoId.isNullOrBlank()) add("estabelecimentoId=${Uri.encode(estabelecimentoId)}")
        }
        val query = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        return "chamada/acompanhar/${Uri.encode(vagaId)}$query"
    }

    fun buscar(estabelecimentoId: String) = "chamada/buscar/${Uri.encode(estabelecimentoId)}"

    /** O horário vai em segundos desde 1970 (UTC), ou fica de fora quando a busca não filtrou por horário. */
    fun publicarDaBusca(rascunho: RascunhoDeVagaDaBusca) =
        "chamada/publicar-da-busca/${Uri.encode(rascunho.estabelecimentoId)}/${Uri.encode(rascunho.funcaoId)}" +
            (rascunho.horario?.let { "?inicio=${it.inicio.epochSecond}&fim=${it.fim.epochSecond}" } ?: "")

    internal fun horarioDaRota(inicio: Long?, fim: Long?): HorarioDaBusca? {
        if (inicio == null || fim == null || inicio == SEM_HORARIO || fim == SEM_HORARIO) return null
        return HorarioDaBusca(Instant.ofEpochSecond(inicio), Instant.ofEpochSecond(fim)).takeIf { it.valido }
    }

    internal val argumentoDeHorario = listOf("inicio", "fim").map { nome ->
        navArgument(nome) {
            type = NavType.LongType
            defaultValue = SEM_HORARIO
        }
    }

    internal fun regiaoDaRota(valor: Int?): Int? = valor?.takeIf { it != SEM_REGIAO }

    internal val argumentoDeRegiao = navArgument("regiaoId") {
        type = NavType.IntType
        defaultValue = SEM_REGIAO
    }

    internal fun vagaAnteriorDaRota(
        funcao: String?,
        valorCentavos: Long?,
        inicio: Long?,
        fim: Long?,
    ): VagaAnteriorChamada? {
        val funcaoLimpa = funcao?.takeIf { it.isNotBlank() }
        val valor = valorCentavos?.takeIf { it > 0L }
        val inicioInstante = inicio?.takeIf { it != SEM_HORARIO }?.let(Instant::ofEpochSecond)
        val fimInstante = fim?.takeIf { it != SEM_HORARIO }?.let(Instant::ofEpochSecond)
        if (funcaoLimpa == null && valor == null && inicioInstante == null && fimInstante == null) return null
        return VagaAnteriorChamada(
            funcao = funcaoLimpa.orEmpty(),
            valorCentavos = valor,
            inicio = inicioInstante,
            fim = fimInstante,
        )
    }

    internal val argumentosDeVagaAnterior = listOf(
        navArgument("funcao") { type = NavType.StringType; nullable = true; defaultValue = null },
        navArgument("valorCentavos") { type = NavType.LongType; defaultValue = SEM_VALOR },
    ) + argumentoDeHorario
}

internal fun NavGraphBuilder.rotasDaChamadaDiretaCasa(
    navController: NavHostController,
    guardaBiometrico: GuardaBiometrico,
    /**
     * Chave `busca_profissionais` (RN46): desligada, nada leva às rotas da busca, e quem chegar a elas volta. As rotas ficam sempre no
     * grafo: a chave pode chegar com o app em uso, e um grafo com outras rotas recomeçaria a navegação e perderia a tela aberta.
     */
    buscaProfissionaisHabilitada: Boolean = false,
    servicoMembros: ServicoMembros? = null,
    /** Abre o link fora do app e, se nenhum app o tratar, mostra o aviso com o endereço (ver [abrirExterno]). */
    abrirForaDoApp: (Intent, AvisoDeAberturaExterna) -> Unit,
) {
    rotasDaBuscaDeProfissionais(navController, guardaBiometrico, buscaProfissionaisHabilitada, servicoMembros, abrirForaDoApp)
    composable(
        route = RotasChamadaCasa.PERFIL_PUBLICO,
        arguments = listOf(
            navArgument("estabelecimentoId") { type = NavType.StringType },
            navArgument("profissionalId") { type = NavType.StringType },
            navArgument("comChamar") { type = NavType.BoolType; defaultValue = true },
        ),
    ) { entrada ->
        RotaProtegida(guardaBiometrico) {
            val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty()
            val profissionalId = entrada.arguments?.getString("profissionalId").orEmpty()
            val comChamar = entrada.arguments?.getBoolean("comChamar", true) ?: true
            val viewModel: PerfilPublicoViewModel = koinViewModel(parameters = { parametersOf(profissionalId) })
            // CD-RF12: denunciar e bloquear o perfil que a casa está vendo (mesmo componente da chamada recebida do profissional).
            // Bloqueada a pessoa, "Chamar" deixa de ser oferecido nesta tela. O perfil bloqueado continua visível de propósito neste
            // PR: esconder, como o iOS faz (`AcoesDeSeguranca.swift:345-359`), usando `BloqueiosDaSessao`, é o item 374.
            val estado by viewModel.estado.collectAsStateWithLifecycle()
            val bloqueio = bloqueioDoPerfil((estado as? EstadoPerfilPublico.Carregado)?.perfil, "perfil-publico-$profissionalId")
            val estadoDoBloqueio = bloqueio?.estado?.collectAsStateWithLifecycle()?.value
            TelaPerfilPublico(
                viewModel = viewModel,
                aoVoltar = { navController.popBackStack() },
                aoChamar = if (comChamar) {
                    { navController.navigate(RotasChamadaCasa.chamar(estabelecimentoId, it.id)) }
                } else {
                    null
                },
                acoesDeSeguranca = { perfil ->
                    bloqueio?.let { viewModelDoBloqueio ->
                        FrilaDivisoria()
                        AcoesDeSeguranca(
                            nome = perfil.nome,
                            viewModel = viewModelDoBloqueio,
                            aoDenunciar = {
                                navController.navigate(Rotas.denuncia(tipoDeAlvoDe(perfil), perfil.id, fotoId = perfil.fotoId))
                            },
                            tagBase = "perfil-publico",
                        )
                    }
                },
                bloqueado = estadoDoBloqueio?.bloqueado == true,
            )
        }
    }

    composable(
        route = RotasChamadaCasa.CHAMAR,
        arguments = listOf(
            navArgument("estabelecimentoId") { type = NavType.StringType },
            navArgument("profissionalId") { type = NavType.StringType },
            RotasChamadaCasa.argumentoDeRegiao,
        ) + RotasChamadaCasa.argumentosDeVagaAnterior,
    ) { entrada ->
        RotaProtegida(guardaBiometrico) {
            val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty()
            val profissionalId = entrada.arguments?.getString("profissionalId").orEmpty()
            val regiaoId = RotasChamadaCasa.regiaoDaRota(entrada.arguments?.getInt("regiaoId"))
            val vagaAnterior = RotasChamadaCasa.vagaAnteriorDaRota(
                funcao = entrada.arguments?.getString("funcao"),
                valorCentavos = entrada.arguments?.getLong("valorCentavos"),
                inicio = entrada.arguments?.getLong("inicio"),
                fim = entrada.arguments?.getLong("fim"),
            )
            val viewModel: ChamadaDiretaViewModel = koinViewModel(
                parameters = { parametersOf(profissionalId, estabelecimentoId, regiaoId, vagaAnterior) },
            )
            TelaChamadaDireta(
                viewModel = viewModel,
                aoFechar = { navController.popBackStack() },
                aoAcompanhar = { vagaId -> navController.navigate(RotasChamadaCasa.acompanhar(vagaId, estabelecimentoId = estabelecimentoId)) },
            )
        }
    }

    composable(
        route = RotasChamadaCasa.ACOMPANHAR,
        arguments = listOf(
            navArgument("vagaId") { type = NavType.StringType },
            navArgument("buscaEncerrada") { type = NavType.BoolType; defaultValue = false },
            navArgument("estabelecimentoId") { type = NavType.StringType; nullable = true; defaultValue = null },
        ),
    ) { entrada ->
        RotaProtegida(guardaBiometrico) {
            val vagaId = entrada.arguments?.getString("vagaId").orEmpty()
            val buscaEncerrada = entrada.arguments?.getBoolean("buscaEncerrada") ?: false
            val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId")
            // O aviso de outra vaga reaproveita esta mesma entrada: o modelo, a folha aberta e as perguntas são de cada vaga.
            key(vagaId) {
                val viewModel: AcompanharChamadasViewModel =
                    koinViewModel(key = "acompanhar-$vagaId", parameters = { parametersOf(vagaId, buscaEncerrada, estabelecimentoId) })
                val estado by viewModel.estado.collectAsStateWithLifecycle()
                var chamandoOutra by rememberSaveable { mutableStateOf(false) }
                val vagaPainel = estado.vagaNoPainel
                // A casa da vaga, que o modelo tira das chamadas: a rota de um aviso não a traz.
                val casaDaVaga = estado.estabelecimentoId
                if (chamandoOutra && vagaPainel != null && casaDaVaga != null) {
                    val chamarVm: ChamarOutraPessoaViewModel = koinViewModel(
                        key = "chamar-outra-$vagaId",
                        parameters = { parametersOf(vagaPainel, casaDaVaga) },
                    )
                    chamarVm.atualizarVaga(vagaPainel)
                    TelaChamarOutraPessoa(
                        viewModel = chamarVm,
                        aoFechar = { chamandoOutra = false },
                        aoEnviar = {
                            chamandoOutra = false
                            viewModel.chamadaEnviada()
                        },
                    )
                } else {
                    TelaAcompanharChamadas(
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                        aoChamarOutraPessoa = if (casaDaVaga != null && vagaPainel != null) {
                            { chamandoOutra = true }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}

/** Busca de profissionais e o "Publicar para todos" dela. Tela PROVISÓRIA, atrás da chave `busca_profissionais`. */
private fun NavGraphBuilder.rotasDaBuscaDeProfissionais(
    navController: NavHostController,
    guardaBiometrico: GuardaBiometrico,
    habilitada: Boolean,
    servicoMembros: ServicoMembros?,
    abrirForaDoApp: (Intent, AvisoDeAberturaExterna) -> Unit,
) {
    composable(
        route = RotasChamadaCasa.BUSCA,
        arguments = listOf(navArgument("estabelecimentoId") { type = NavType.StringType }),
    ) { entrada ->
        if (!habilitada) {
            LaunchedEffect(Unit) { navController.popBackStack() }
            return@composable
        }
        RotaProtegida(guardaBiometrico) {
            val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty()
            val viewModel: BuscaDeProfissionaisViewModel = koinViewModel(parameters = { parametersOf(estabelecimentoId) })
            TelaBuscaDeProfissionais(
                viewModel = viewModel,
                aoVoltar = { navController.popBackStack() },
                aoAbrirPerfil = { navController.navigate(RotasChamadaCasa.perfilPublico(estabelecimentoId, it)) },
                aoPublicarParaTodos = { navController.navigate(RotasChamadaCasa.publicarDaBusca(it)) },
                aoAbrirTermos = {
                    val url = EnderecosOficiais.padrao.termosDeUso
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    abrirForaDoApp(intent, AvisoDeAberturaExterna.semNavegador(url))
                },
                aoAbrirPolitica = {
                    val url = EnderecosOficiais.padrao.politicaDePrivacidade
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    abrirForaDoApp(intent, AvisoDeAberturaExterna.semNavegador(url))
                },
            )
        }
    }

    composable(
        route = RotasChamadaCasa.PUBLICAR_DA_BUSCA,
        arguments = listOf(
            navArgument("estabelecimentoId") { type = NavType.StringType },
            navArgument("funcaoId") { type = NavType.StringType },
        ) + RotasChamadaCasa.argumentoDeHorario,
    ) { entrada ->
        if (!habilitada) {
            LaunchedEffect(Unit) { navController.popBackStack() }
            return@composable
        }
        RotaProtegida(guardaBiometrico) {
            val funcaoId = entrada.arguments?.getString("funcaoId").orEmpty()
            val horario = RotasChamadaCasa.horarioDaRota(
                entrada.arguments?.getLong("inicio"),
                entrada.arguments?.getLong("fim"),
            )
            RotaPublicarVaga(
                estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty(),
                servicoMembros = servicoMembros,
                aoVoltar = { navController.popBackStack() },
                aoAbrirFonte = { url -> abrirForaDoApp(intentParaPagina(url), AvisoDeAberturaExterna.semNavegador(url)) },
                aoPreparar = { vaga ->
                    vaga.escolherFuncao(funcaoId)
                    horario?.let {
                        vaga.editarInicio(it.inicio)
                        vaga.editarFim(it.fim)
                    }
                },
            )
        }
    }
}
