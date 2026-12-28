package br.com.frila.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.EstadoCarregando
import br.com.frila.core.designsystem.componentes.EstadoErro
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.PapelMembro
import br.com.frila.core.dominio.regra.AtualizacaoAutomatica
import br.com.frila.core.dominio.regra.ListaAtualizavel
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PainelDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.ServicoConfianca
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.feature.chamadas.casa.TextosChamadaCasa
import br.com.frila.feature.chamadas.casa.VagaAnteriorChamada
import br.com.frila.feature.equipe.IncluirNaEquipe
import br.com.frila.feature.equipe.IncluirNaEquipeViewModel
import br.com.frila.feature.suporte.AcoesDeSeguranca
import br.com.frila.feature.turnos.contratante.AcompanhamentoContratanteViewModel
import br.com.frila.feature.turnos.contratante.ContextoDoTurnoContratante
import br.com.frila.feature.turnos.contratante.TelaTurnoDoContratante
import br.com.frila.feature.turnos.contratante.TextosTurnoDoContratante
import br.com.frila.feature.vagas.escala.EscalaDeEventoViewModel
import br.com.frila.feature.vagas.escala.TelaEscalaDeEvento
import br.com.frila.feature.vagas.escala.TextosEscala
import br.com.frila.feature.vagas.painel.MinhasVagasViewModel
import br.com.frila.feature.vagas.publicacao.EstabelecimentoDaVaga
import br.com.frila.feature.vagas.publicacao.PublicarVagaViewModel
import br.com.frila.feature.vagas.publicacao.TelaPublicarVaga
import java.time.Instant
import kotlinx.coroutines.CancellationException
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.getKoin
import org.koin.core.parameter.parametersOf

/** Textos da carga do estabelecimento antes do formulário de publicação. */
internal object TextosPublicarVagaDaRota {
    const val CARREGANDO = "Carregando o estabelecimento…"
    const val TITULO_FALHA = "Não foi possível abrir a publicação"
    const val FALHA = "Não foi possível carregar os dados do estabelecimento. Verifique sua conexão e tente novamente."
    const val SEM_PERMISSAO = "Você não é membro deste estabelecimento, então não pode publicar vagas nele."
}

/** O que o perfil sabe sobre as casas da conta, para decidir quais atalhos de contratante mostrar. */
internal sealed interface CasasDaConta {
    /** Conta de profissional (a lista de casas recusa com `422 perfil_incompativel`) ou sem o serviço: nenhum atalho de contratante. */
    data object Desconhecidas : CasasDaConta

    /**
     * A consulta falhou (sem rede, resposta ilegível, erro do servidor): não dá para saber se a conta é de casa ou de
     * profissional. Nenhum atalho de um papel nem do outro; a tela avisa e "Tentar novamente" refaz todas as consultas.
     */
    data object Indisponivel : CasasDaConta

    /** Contratante sem estabelecimento: pode cadastrar o primeiro. */
    data object Nenhuma : CasasDaConta

    /**
     * A casa em uso, para a equipe, a publicação e Minhas vagas: a que a pessoa escolheu em "Trocar de casa" ou, sem
     * escolha, a primeira por nome. [papel] é o de quem chama nela (`null` se o servidor mandou um papel que o app não
     * conhece); [total] é quantas casas a conta tem, e só com mais de uma "Trocar de casa" faz sentido.
     */
    data class Primeira(
        val id: String,
        val nome: String,
        val papel: PapelMembro? = null,
        val total: Int = 1,
        val tipo: String? = null,
        val reputacao: ReputacaoDto? = null,
    ) : CasasDaConta
}

/**
 * Casas da conta (a lista vem ordenada por nome). Conta de profissional (`422 perfil_incompativel`) e sem o serviço no
 * grafo são [CasasDaConta.Desconhecidas]; qualquer outra falha (sem rede, resposta ilegível, erro do servidor) é
 * [CasasDaConta.Indisponivel]. O perfil nunca quebra por causa disso, e conta de profissional nunca é convidada a
 * cadastrar uma casa.
 */
internal suspend fun buscarCasasDaConta(servicoMembros: ServicoMembros?, preferidaId: String? = null): CasasDaConta = try {
    val casas = servicoMembros?.listarMeusEstabelecimentos().orEmpty()
    // A casa escolhida em "Trocar de casa" vale enquanto a conta ainda é membro dela; senão, a primeira por nome.
    (casas.firstOrNull { it.id == preferidaId } ?: casas.firstOrNull())
        ?.let { CasasDaConta.Primeira(it.id, it.nome, PapelMembro.deChave(it.papel), casas.size, it.tipo, it.reputacao) }
        ?: if (servicoMembros == null) CasasDaConta.Desconhecidas else CasasDaConta.Nenhuma
} catch (erro: CancellationException) {
    throw erro
} catch (erro: ErroDaApi) {
    if (erro.codigo == CodigoErroAPI.PERFIL_INCOMPATIVEL) CasasDaConta.Desconhecidas else CasasDaConta.Indisponivel
} catch (_: Exception) {
    CasasDaConta.Indisponivel
}

internal sealed interface EstadoDoEstabelecimentoDaRota {
    data object Carregando : EstadoDoEstabelecimentoDaRota
    data class Pronto(val estabelecimento: EstabelecimentoDaVaga) : EstadoDoEstabelecimentoDaRota
    data class Falha(val semPermissao: Boolean) : EstadoDoEstabelecimentoDaRota
}

/** Lê `meu_estabelecimento`; qualquer falha vira [EstadoDoEstabelecimentoDaRota.Falha], nunca derruba a tela. */
internal suspend fun carregarEstabelecimentoDaVaga(
    servicoMembros: ServicoMembros?,
    estabelecimentoId: String,
): EstadoDoEstabelecimentoDaRota {
    if (servicoMembros == null) return EstadoDoEstabelecimentoDaRota.Falha(semPermissao = false)
    return try {
        val casa = servicoMembros.meuEstabelecimento(estabelecimentoId)
        EstadoDoEstabelecimentoDaRota.Pronto(
            EstabelecimentoDaVaga(
                id = casa.id,
                endereco = casa.endereco,
                regiaoAdministrativa = casa.regiaoAdministrativa,
                ponto = casa.ponto,
                nome = casa.nome,
            ),
        )
    } catch (erro: CancellationException) {
        throw erro
    } catch (erro: ErroDaApi) {
        EstadoDoEstabelecimentoDaRota.Falha(semPermissao = erro.codigo == CodigoErroAPI.SEM_PERMISSAO)
    } catch (_: Exception) {
        // Corpo que não é JSON ou campo ausente escapam do ErroDaApi; sem isto o spinner ficaria para sempre.
        EstadoDoEstabelecimentoDaRota.Falha(semPermissao = false)
    }
}

/**
 * Rota de publicação de vaga: lê o estabelecimento da rota e só então cria o [PublicarVagaViewModel]
 * (que precisa do endereço, da Região Administrativa e do ponto, não só do id). Falha de carga mostra
 * o erro com "Tentar novamente"; quem não é membro (`403 sem_permissao`) vê o motivo, sem retentativa.
 * A confirmação "Vaga publicada." fica na própria tela, e o contratante sai por "Voltar".
 */
@Composable
internal fun RotaPublicarVaga(
    estabelecimentoId: String,
    servicoMembros: ServicoMembros?,
    aoVoltar: () -> Unit,
    /** Preenche a publicação antes de a pessoa ver (a busca vazia leva o serviço e o horário buscados). */
    aoPreparar: ((PublicarVagaViewModel) -> Unit)? = null,
    aoAbrirFonte: (String) -> Unit = {},
) {
    var tentativa by remember { mutableIntStateOf(0) }
    var estado by remember(estabelecimentoId) { mutableStateOf<EstadoDoEstabelecimentoDaRota>(EstadoDoEstabelecimentoDaRota.Carregando) }
    LaunchedEffect(estabelecimentoId, tentativa, servicoMembros) {
        estado = EstadoDoEstabelecimentoDaRota.Carregando
        estado = carregarEstabelecimentoDaVaga(servicoMembros, estabelecimentoId)
    }

    when (val atual = estado) {
        EstadoDoEstabelecimentoDaRota.Carregando -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EstadoCarregando()
        }
        is EstadoDoEstabelecimentoDaRota.Falha -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EstadoErro(
                titulo = TextosPublicarVagaDaRota.TITULO_FALHA,
                mensagem = if (atual.semPermissao) TextosPublicarVagaDaRota.SEM_PERMISSAO else TextosPublicarVagaDaRota.FALHA,
                aoTentarNovamente = if (atual.semPermissao) null else { { tentativa++ } },
            )
        }
        is EstadoDoEstabelecimentoDaRota.Pronto -> {
            val viewModel: PublicarVagaViewModel = koinViewModel(parameters = { parametersOf(atual.estabelecimento) })
            if (aoPreparar != null) LaunchedEffect(viewModel) { aoPreparar(viewModel) }
            // Depois de publicar a casa é perguntada sobre notificações, como no iOS (`FluxoDoContratante.swift:370-376`).
            var publicou by remember(viewModel) { mutableStateOf(false) }
            TelaPublicarVaga(viewModel = viewModel, aoPublicar = { publicou = true }, aoVoltar = aoVoltar, aoAbrirFonte = aoAbrirFonte)
            if (publicou) PedidoDePermissaoDaCasa()
        }
    }
}

/**
 * Rota da escala de evento (RF19): como a publicação de vaga, lê o estabelecimento da rota (endereço, região e ponto
 * vêm do cadastro) e só então cria o [EscalaDeEventoViewModel]. Falha de carga mostra o erro com "Tentar novamente";
 * quem não é membro (`403 sem_permissao`) vê o motivo, sem retentativa. Publicada, "Ver em Minhas vagas" chama [aoConcluir].
 */
@Composable
internal fun RotaEscalaDeEvento(
    estabelecimentoId: String,
    servicoMembros: ServicoMembros?,
    aoVoltar: () -> Unit,
    aoConcluir: () -> Unit,
    aoAbrirFonte: (String) -> Unit = {},
) {
    var tentativa by remember { mutableIntStateOf(0) }
    var estado by remember(estabelecimentoId) { mutableStateOf<EstadoDoEstabelecimentoDaRota>(EstadoDoEstabelecimentoDaRota.Carregando) }
    LaunchedEffect(estabelecimentoId, tentativa, servicoMembros) {
        estado = EstadoDoEstabelecimentoDaRota.Carregando
        estado = carregarEstabelecimentoDaVaga(servicoMembros, estabelecimentoId)
    }

    when (val atual = estado) {
        EstadoDoEstabelecimentoDaRota.Carregando -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EstadoCarregando()
        }
        is EstadoDoEstabelecimentoDaRota.Falha -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EstadoErro(
                titulo = TextosEscala.ROTA_TITULO_FALHA,
                mensagem = if (atual.semPermissao) TextosPublicarVagaDaRota.SEM_PERMISSAO else TextosPublicarVagaDaRota.FALHA,
                aoTentarNovamente = if (atual.semPermissao) null else { { tentativa++ } },
            )
        }
        is EstadoDoEstabelecimentoDaRota.Pronto -> {
            val viewModel: EscalaDeEventoViewModel = koinViewModel(parameters = { parametersOf(atual.estabelecimento) })
            TelaEscalaDeEvento(viewModel = viewModel, aoConcluir = aoConcluir, aoVoltar = aoVoltar, aoAbrirFonte = aoAbrirFonte)
        }
    }
}

/**
 * Passa a usar a casa [id] (trocar de casa ou entrar numa por convite): a raiz do contratante aponta para as vagas dela e a
 * pilha recomeça ali, sem a tela anterior por baixo. Com a aba "Minhas vagas" na pilha, ela é que dá lugar; sem ela (conta
 * que ainda não tinha casa e abriu pelo Perfil), o Perfil é o chão que sai. [nome] pode faltar (convite aceito): a lista de
 * vagas aceita a casa sem nome.
 */
internal fun abrirCasa(
    navController: androidx.navigation.NavHostController,
    id: String,
    nome: String?,
    definirPapelDaRaiz: (PapelDaRaiz) -> Unit,
    definirCasaEscolhida: (String) -> Unit,
) {
    val rota = Rotas.minhasVagas(id, nome)
    definirPapelDaRaiz(PapelDaRaiz.Contratante(id, rota))
    definirCasaEscolhida(id)
    val abaNaPilha = runCatching { navController.getBackStackEntry(Rotas.MINHAS_VAGAS) }.isSuccess
    navController.navigate(rota) {
        popUpTo(if (abaNaPilha) Rotas.MINHAS_VAGAS else Rotas.PERFIL) { inclusive = true }
        launchSingleTop = true
    }
}

/** Textos da carga do turno antes da tela de acompanhamento. */
internal object TextosTurnoDoContratanteDaRota {
    const val TITULO_FALHA = "Não foi possível abrir o turno"
    const val FALHA = "Não foi possível carregar o turno. Verifique sua conexão e tente novamente."
    const val NAO_ENCONTRADO = "Não encontramos este turno. Ele pode ter sido cancelado."
    const val SEM_PERMISSAO = "Você não é membro deste estabelecimento, então não pode acompanhar o turno dele."
}

internal sealed interface EstadoDoTurnoDaRota {
    data object Carregando : EstadoDoTurnoDaRota
    data class Pronto(val contexto: ContextoDoTurnoContratante) : EstadoDoTurnoDaRota
    /** [naoEncontrado]: o painel respondeu e o turno não está nele. */
    data class Falha(val motivo: String, val podeTentarDeNovo: Boolean, val naoEncontrado: Boolean = false) : EstadoDoTurnoDaRota
}

/**
 * Lê o painel do estabelecimento e acha a posição pedida, com o turno dela: o Android não tem leitura de
 * turno para o contratante, e o painel é a fonte (a mesma do iOS). Com [turnoId] (o toque num push, que não traz a
 * posição), a posição é a que tem aquele `turno_id`. Painel de outra casa, vaga ou posição
 * que sumiu, ou posição sem turno viram [EstadoDoTurnoDaRota.Falha] "não encontrado"; qualquer falha da
 * leitura também vira Falha, nunca derruba a tela.
 */
internal suspend fun carregarTurnoDoContratante(
    buscarPainel: (suspend (estabelecimentoId: String, de: Instant, ate: Instant) -> Result<PainelDto>)?,
    estabelecimentoId: String,
    vagaId: String,
    posicaoId: String,
    agora: Instant = Instant.now(),
    turnoId: String? = null,
): EstadoDoTurnoDaRota {
    if (buscarPainel == null) return EstadoDoTurnoDaRota.Falha(TextosTurnoDoContratanteDaRota.FALHA, podeTentarDeNovo = false)
    val hoje = agora.atZone(MinhasVagasViewModel.FUSO_DO_PAINEL)
    val resultado = try {
        buscarPainel(
            estabelecimentoId,
            hoje.minusDays(MinhasVagasViewModel.JANELA_EM_DIAS).toInstant(),
            hoje.plusDays(MinhasVagasViewModel.JANELA_EM_DIAS).toInstant(),
        )
    } catch (erro: CancellationException) {
        throw erro
    } catch (erro: Exception) {
        Result.failure(erro)
    }
    val painel = resultado.getOrElse { erro ->
        return if ((erro as? ErroDaApi)?.codigo == CodigoErroAPI.SEM_PERMISSAO) {
            EstadoDoTurnoDaRota.Falha(TextosTurnoDoContratanteDaRota.SEM_PERMISSAO, podeTentarDeNovo = false)
        } else {
            EstadoDoTurnoDaRota.Falha(TextosTurnoDoContratanteDaRota.FALHA, podeTentarDeNovo = true)
        }
    }
    val vagas = painel.vagas.takeIf { painel.estabelecimentoId == estabelecimentoId }.orEmpty()
    val contexto = if (turnoId != null) {
        vagas.firstNotNullOfOrNull { vaga ->
            vaga.posicoes.firstOrNull { it.turnoId == turnoId }?.let { ContextoDoTurnoContratante.dePainel(vaga.vaga, it, estabelecimentoId, vaga.buscaEncerradaEm != null) }
        }
    } else {
        val vaga = vagas.firstOrNull { it.vaga.id == vagaId }
        vaga?.posicoes?.firstOrNull { it.id == posicaoId }?.let { ContextoDoTurnoContratante.dePainel(vaga.vaga, it, estabelecimentoId, vaga.buscaEncerradaEm != null) }
    }
    return if (contexto == null) {
        EstadoDoTurnoDaRota.Falha(TextosTurnoDoContratanteDaRota.NAO_ENCONTRADO, podeTentarDeNovo = false, naoEncontrado = true)
    } else {
        EstadoDoTurnoDaRota.Pronto(contexto)
    }
}

/** Onde está o turno de um aviso que a casa em uso não tem. */
internal sealed interface CasaDoTurnoDoAviso {
    data class Achada(val id: String, val nome: String) : CasaDoTurnoDoAviso
    /** Todas as casas da conta responderam, e nenhuma tem o turno. */
    data object Nenhuma : CasaDoTurnoDoAviso
    /** Alguma leitura falhou: não dá para dizer que o turno não existe. */
    data object SemResposta : CasaDoTurnoDoAviso
}

/**
 * D50: o aviso traz só o `turno_id`, e a conta pode cuidar de mais de uma casa. Procura o turno no painel das outras casas da
 * conta, uma por vez, e para na primeira que o tem. Casa que recusa a leitura (a conta deixou de ser membro) é pulada.
 */
internal suspend fun acharCasaDoTurno(
    servicoMembros: ServicoMembros?,
    buscarPainel: (suspend (String, Instant, Instant) -> Result<PainelDto>)?,
    turnoId: String,
    menos: String,
): CasaDoTurnoDoAviso {
    if (servicoMembros == null) return CasaDoTurnoDoAviso.Nenhuma
    val casas = try {
        servicoMembros.listarMeusEstabelecimentos()
    } catch (erro: CancellationException) {
        throw erro
    } catch (_: Exception) {
        return CasaDoTurnoDoAviso.SemResposta
    }
    var falhou = false
    for (casa in casas) {
        if (casa.id == menos) continue
        when (val turno = carregarTurnoDoContratante(buscarPainel, casa.id, "", "", turnoId = turnoId)) {
            is EstadoDoTurnoDaRota.Pronto -> return CasaDoTurnoDoAviso.Achada(casa.id, casa.nome)
            is EstadoDoTurnoDaRota.Falha -> if (turno.podeTentarDeNovo) falhou = true
            EstadoDoTurnoDaRota.Carregando -> Unit
        }
    }
    return if (falhou) CasaDoTurnoDoAviso.SemResposta else CasaDoTurnoDoAviso.Nenhuma
}

/**
 * Rota do turno pela casa: lê o turno do painel e só então cria o [AcompanhamentoContratanteViewModel]
 * (que recebe o contexto pronto). Falha de leitura mostra o erro com "Tentar novamente"; turno que não
 * existe mais e falta de permissão mostram o motivo, sem nova tentativa.
 */
@Composable
internal fun RotaTurnoDoContratante(
    estabelecimentoId: String,
    vagaId: String,
    posicaoId: String,
    buscarPainel: (suspend (String, Instant, Instant) -> Result<PainelDto>)?,
    aoVoltar: () -> Unit,
    /** C0-9: denunciar a profissional do turno (id do perfil público, id do turno). */
    aoDenunciarProfissional: ((profissionalId: String, turnoId: String) -> Unit)? = null,
    /** Pedir ajuda com o turno (id do turno): abre o relato de ocorrência. */
    aoPedirSuporte: ((turnoId: String) -> Unit)? = null,
    /** L1-5: chave `checkin_por_codigo`; ligada, a casa vê o código de chegada do turno e, ao confirmar, o turno é relido. */
    checkinPorCodigoHabilitado: Boolean = false,
    /** Item #27 da Paridade: avaliar o profissional pela casa. */
    aoAvaliarTurno: ((turnoId: String) -> Unit)? = null,
    /** O turno do aviso, quando a rota vem do toque num push e não sabe a vaga nem a posição. */
    turnoId: String? = null,
    /**
     * Com ele, turno que não está no painel (aviso de outra casa) não mostra "não encontrado": quem chama decide, com a tela em
     * "carregando" até ele voltar. Devolver uma falha a mostra no lugar.
     */
    aoNaoEncontrar: (suspend () -> EstadoDoTurnoDaRota.Falha?)? = null,
    /** O nome da casa do turno, quando não é a casa em uso: a tela o diz. */
    nomeDaOutraCasa: String? = null,
    /** mLr9rcAE (F7): abrir o perfil público do profissional confirmado (sem "Chamar"). */
    aoVerPerfil: ((profissionalId: String) -> Unit)? = null,
    /** rZB0pa5a (F6): chave `chamada_direta`; ligada, oferece "Chamar de novo" após o fim do turno com presença verificada. */
    chamadaDiretaHabilitada: Boolean = false,
    /** rZB0pa5a (F6): abre a folha de chamada direta pré-preenchida com a vaga anterior do turno. */
    aoChamarDeNovo: ((estabelecimentoId: String, profissionalId: String, vagaAnterior: VagaAnteriorChamada) -> Unit)? = null,
) {
    var tentativa by remember { mutableIntStateOf(0) }
    var estado by remember(estabelecimentoId, vagaId, posicaoId, turnoId) { mutableStateOf<EstadoDoTurnoDaRota>(EstadoDoTurnoDaRota.Carregando) }
    LaunchedEffect(estabelecimentoId, vagaId, posicaoId, turnoId, tentativa) {
        estado = EstadoDoTurnoDaRota.Carregando
        estado = carregarTurnoDoContratante(buscarPainel, estabelecimentoId, vagaId, posicaoId, turnoId = turnoId)
    }
    // HaRJJ0L0: relê o painel ao voltar do segundo plano e com um push, sem trocar o turno por "carregando"; a falha deixa o que está
    // na tela. A rota já carrega ao entrar, por isso a primeira vez ativa só conta como carga (no iOS, `.sempre`, porque lá a tela não carrega).
    getKoin().getOrNull<AtualizacaoAutomatica>()?.let { atualizacao ->
        AtualizacaoAutomaticaDaLista(ListaAtualizavel.TURNO_DO_CONTRATANTE, atualizacao) {
            if (estado is EstadoDoTurnoDaRota.Pronto) {
                val novo = carregarTurnoDoContratante(buscarPainel, estabelecimentoId, vagaId, posicaoId, turnoId = turnoId)
                if (novo is EstadoDoTurnoDaRota.Pronto) estado = novo
            }
        }
    }

    when (val atual = estado) {
        EstadoDoTurnoDaRota.Carregando -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EstadoCarregando() }
        is EstadoDoTurnoDaRota.Falha -> if (atual.naoEncontrado && aoNaoEncontrar != null) {
            LaunchedEffect(atual) { aoNaoEncontrar()?.let { estado = it } }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EstadoCarregando() }
        } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EstadoErro(
                titulo = TextosTurnoDoContratanteDaRota.TITULO_FALHA,
                mensagem = atual.motivo,
                aoTentarNovamente = if (atual.podeTentarDeNovo) { { tentativa++ } } else null,
            )
        }
        is EstadoDoTurnoDaRota.Pronto -> {
            val viewModel: AcompanhamentoContratanteViewModel = koinViewModel(parameters = { parametersOf(atual.contexto) })
            LaunchedEffect(viewModel, atual.contexto) {
                viewModel.atualizarContexto(atual.contexto)
            }
            val estadoTurno by viewModel.estado.collectAsStateWithLifecycle()
            val codigoDaCasa = codigoDaCasaDoTurno(checkinPorCodigoHabilitado, atual.contexto.turnoId) { tentativa++ }
            // L2-6: só com a presença verificada (a condição de `incluir_na_equipe`; o servidor confere de novo), como o iOS.
            // O bloco entra na própria tela do turno, depois da chegada.
            val profissional = atual.contexto.profissional?.takeIf { atual.contexto.verificacao == "verificado" }
            // I1PonzKJ: quem a casa bloqueou nesta sessão não se inclui na equipe (D-14 do iOS), e a tela diz que foi bloqueado.
            val bloqueados = alvosBloqueadosDaSessao()
            val profissionalBloqueado = atual.contexto.profissional?.let { bloqueados.bloqueia(it) } == true
            // 0P4RwnNi: "Denunciar" e "Bloquear" do profissional, como o iOS (`segurancaDoProfissional`). A chave leva o turno e o perfil: a
            // posição reatribuída a outro profissional ganha um bloqueio novo, sem herdar o do anterior. Sem o serviço de confiança no
            // grafo (testes que montam o Koin à mão), não há como bloquear: fica o "Denunciar" avulso de antes.
            val podeBloquear = aoDenunciarProfissional != null && getKoin().getOrNull<ServicoConfianca>() != null
            val bloqueio = if (podeBloquear) bloqueioDoPerfil(atual.contexto.profissional, "turno-${atual.contexto.turnoId}") else null
            val seguranca: (@Composable (PerfilPublicoDto) -> Unit)? = bloqueio?.let { viewModelDoBloqueio ->
                @Composable { perfil: PerfilPublicoDto ->
                    AcoesDeSeguranca(
                        nome = perfil.nome,
                        viewModel = viewModelDoBloqueio,
                        aoDenunciar = { aoDenunciarProfissional?.invoke(perfil.id, atual.contexto.turnoId) },
                        rotuloBloqueado = TextosTurnoDoContratante.VOCE_BLOQUEOU_PROFISSIONAL,
                        tagBase = "turno",
                    )
                }
            }
            TelaTurnoDoContratante(
                viewModel = viewModel,
                aoVoltar = aoVoltar,
                aoDenunciarProfissional = aoDenunciarProfissional,
                aoPedirSuporte = aoPedirSuporte,
                codigoDaCasa = codigoDaCasa,
                aoAvaliarTurno = aoAvaliarTurno,
                aoVerPerfil = aoVerPerfil,
                profissionalBloqueado = profissionalBloqueado,
                nomeDaOutraCasa = nomeDaOutraCasa,
                acoesDeSeguranca = seguranca,
                depoisDaChegada = profissional?.takeIf { !profissionalBloqueado }?.let { pessoa ->
                    {
                        val fimConhecido = estadoTurno.contexto.fim
                        val mostrarChamarDeNovo = chamadaDiretaHabilitada &&
                            aoChamarDeNovo != null &&
                            estadoTurno.podeAvaliar &&
                            fimConhecido != null &&
                            !fimConhecido.isAfter(estadoTurno.agora())
                        Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                            if (mostrarChamarDeNovo) {
                                BotaoSecundario(
                                    texto = TextosChamadaCasa.CHAMAR_DE_NOVO,
                                    aoClicar = {
                                        aoChamarDeNovo.invoke(
                                            estabelecimentoId,
                                            pessoa.id,
                                            VagaAnteriorChamada(
                                                funcao = estadoTurno.contexto.funcao,
                                                valorCentavos = estadoTurno.contexto.valorCentavos,
                                                inicio = estadoTurno.contexto.inicio,
                                                fim = estadoTurno.contexto.fim,
                                            ),
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("chamar-de-novo-${pessoa.id}"),
                                )
                            }
                            val incluir: IncluirNaEquipeViewModel = koinViewModel(
                                key = "incluir-${pessoa.id}",
                                parameters = { parametersOf(estabelecimentoId, pessoa.id) },
                            )
                            IncluirNaEquipe(viewModel = incluir, nome = pessoa.nome)
                        }
                    }
                },
            )
        }
    }
}
