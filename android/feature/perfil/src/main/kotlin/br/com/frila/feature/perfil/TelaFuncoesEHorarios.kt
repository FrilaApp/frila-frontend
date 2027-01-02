// TELA PROVISÓRIA (sistema do Fabrício): ele revê depois
package br.com.frila.feature.perfil

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import br.com.frila.core.designsystem.componentes.AcaoDiscreta
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.CampoDeBusca
import br.com.frila.core.designsystem.componentes.CampoDeTexto
import br.com.frila.core.designsystem.componentes.ChipFrila
import br.com.frila.core.designsystem.componentes.DialogoConfirmarSaida
import br.com.frila.core.designsystem.componentes.EstadoCarregando
import br.com.frila.core.designsystem.componentes.EstadoErro
import br.com.frila.core.designsystem.componentes.EstadoVazio
import br.com.frila.core.designsystem.componentes.FrilaGrupoDeLinhas
import br.com.frila.core.designsystem.componentes.FrilaLinhaDeOpcao
import br.com.frila.core.designsystem.componentes.MensagemJuntoAoBotao
import br.com.frila.core.designsystem.componentes.RodapeAncorado
import br.com.frila.core.designsystem.componentes.RotuloDeGrupo
import br.com.frila.core.designsystem.componentes.TextosConfirmarSaida
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.rede.JanelaDeDisponibilidadeDto

@Composable
fun TelaFuncoesEHorarios(
    viewModel: FuncoesEHorariosViewModel,
    aoVoltar: (() -> Unit)?,
    aoSalvo: () -> Unit,
    modifier: Modifier = Modifier,
    /** Na criação do perfil a tela é a raiz: no lugar do voltar, "Sair" na barra, com "Excluir conta" na confirmação (iOS). */
    aoSair: (() -> Unit)? = null,
    aoExcluirConta: (() -> Unit)? = null,
) {
    val estado by viewModel.estado.collectAsState()
    LaunchedEffect(viewModel) {
        // Girar a tela, ou voltar da exclusão sem excluir, não pode recarregar por cima do que a pessoa já escolheu.
        val criacaoEmAndamento = viewModel.estado.value.let { it.criandoPerfil && it.funcoesDisponiveis.isNotEmpty() }
        if (!criacaoEmAndamento) viewModel.carregar()
    }
    LaunchedEffect(estado.salvo) { if (estado.salvo) aoSalvo() }

    ConteudoFuncoesEHorarios(
        estado = estado,
        aoAlternarFuncao = viewModel::alternarFuncao,
        aoMudarBuscaFuncao = viewModel::aoMudarBuscaFuncao,
        aoBuscarFuncao = { viewModel.buscarFuncao() },
        aoSelecionarDia = viewModel::selecionarDia,
        aoAdicionarJanela = viewModel::adicionarJanela,
        aoIniciarEdicaoJanela = viewModel::iniciarEdicaoJanela,
        aoCancelarEdicaoJanela = viewModel::cancelarEdicaoJanela,
        aoEditarJanela = viewModel::editarJanela,
        aoRemoverJanela = viewModel::removerJanela,
        aoSalvar = { viewModel.salvar() },
        aoTentarRecarregar = { viewModel.carregar() },
        aoVoltar = aoVoltar,
        modifier = modifier,
        aoEscolherPontoBase = viewModel::escolherPontoBase,
        aoSair = aoSair,
        aoExcluirConta = aoExcluirConta,
    )
}

fun nomeDoDiaSemana(dia: Int): String = when (dia) {
    0 -> "Domingo"
    1 -> "Segunda-feira"
    2 -> "Terça-feira"
    3 -> "Quarta-feira"
    4 -> "Quinta-feira"
    5 -> "Sexta-feira"
    6 -> "Sábado"
    else -> ""
}

fun JanelaDeDisponibilidadeDto.atravessaMeiaNoite(): Boolean {
    val regex = Regex("^([0-1]?[0-9]|2[0-3]):[0-5][0-9]$")
    if (!regex.matches(inicio) || !regex.matches(fim)) return false
    val (hIni, mIni) = inicio.split(":").map { it.toInt() }
    val (hFim, mFim) = fim.split(":").map { it.toInt() }
    val minIni = hIni * 60 + mIni
    val minFim = hFim * 60 + mFim
    return minFim < minIni
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConteudoFuncoesEHorarios(
    estado: EstadoFuncoesEHorarios,
    aoAlternarFuncao: (String) -> Unit,
    aoSelecionarDia: (Int) -> Unit,
    aoAdicionarJanela: (Int, String, String) -> Boolean,
    aoRemoverJanela: (JanelaDeDisponibilidadeDto) -> Unit,
    aoSalvar: () -> Unit,
    aoTentarRecarregar: () -> Unit,
    aoVoltar: (() -> Unit)?,
    modifier: Modifier = Modifier,
    aoEscolherPontoBase: (OpcaoDePontoBase) -> Unit = {},
    aoSair: (() -> Unit)? = null,
    aoExcluirConta: (() -> Unit)? = null,
    aoMudarBuscaFuncao: (String) -> Unit = {},
    aoBuscarFuncao: () -> Unit = {},
    aoIniciarEdicaoJanela: (JanelaDeDisponibilidadeDto) -> Unit = {},
    aoCancelarEdicaoJanela: () -> Unit = {},
    aoEditarJanela: (JanelaDeDisponibilidadeDto, Int, String, String) -> Boolean = { _, _, _, _ -> false },
) {
    val cores = FrilaTema.cores
    var confirmarSair by rememberSaveable { mutableStateOf(false) }
    // Salvos com a tela: girar o aparelho não apaga a faixa que ainda não foi adicionada.
    var horaInicio by rememberSaveable(estado.diaSelecionado, estado.janelaEmEdicao) {
        mutableStateOf(estado.janelaEmEdicao?.inicio ?: "08:00")
    }
    var horaFim by rememberSaveable(estado.diaSelecionado, estado.janelaEmEdicao) {
        mutableStateOf(estado.janelaEmEdicao?.fim ?: "16:00")
    }
    val funcoesVisiveis = remember(estado.funcoesDisponiveis, estado.buscaFuncao, estado.sugestoesFuncao) {
        val termo = semAcentos(estado.buscaFuncao.trim())
        if (termo.isEmpty()) {
            estado.funcoesDisponiveis
        } else {
            val idsSugeridos = estado.sugestoesFuncao.mapTo(mutableSetOf()) { it.id }
            estado.funcoesDisponiveis.filter {
                it.id in idsSugeridos || semAcentos(it.nome).contains(termo) || semAcentos(it.categoria).contains(termo)
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = cores.fundo,
        topBar = {
            BarraDeTopoDoPerfil(aoVoltar = aoVoltar) {
                if (aoSair != null) {
                    AcaoDiscreta(
                        texto = TextosConfirmarSaida.SAIR,
                        aoClicar = { confirmarSair = true },
                        modifier = Modifier
                            .padding(horizontal = FrilaEspacamento.compacto)
                            .testTag("criacao-perfil-sair"),
                    )
                }
            }
        },
        bottomBar = {
            RodapeAncorado {
                val mensagemAbaixo = estado.erro ?: if (estado.precisaDefinirPontoBase) {
                    stringResource(R.string.funcoes_horarios_erro_sem_ponto_base)
                } else null
                mensagemAbaixo?.let { MensagemJuntoAoBotao(it) }
                BotaoPrimario(
                    texto = when {
                        estado.salvando -> stringResource(R.string.funcoes_horarios_salvando)
                        estado.criandoPerfil -> TextosFuncoesEHorarios.SALVAR_CRIACAO
                        else -> stringResource(R.string.funcoes_horarios_salvar)
                    },
                    aoClicar = aoSalvar,
                    habilitado = !estado.salvando && !estado.carregando && !estado.precisaDefinirPontoBase,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("botao-salvar-funcoes-horarios"),
                )
            }
        },
    ) { preenchimento ->
        if (estado.carregando) {
            EstadoCarregando(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(preenchimento),
            )
        } else if (estado.erro != null && estado.funcoesDisponiveis.isEmpty()) {
            EstadoErro(
                mensagem = estado.erro,
                aoTentarNovamente = aoTentarRecarregar,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(preenchimento),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(preenchimento)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = FrilaEspacamento.grupo, vertical = FrilaEspacamento.item),
                verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.secao),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.fio)) {
                    TituloDaTela(stringResource(R.string.funcoes_horarios_titulo))
                    Text(
                        text = stringResource(R.string.funcoes_horarios_dica),
                        style = FrilaTipo.apoio,
                        color = cores.tintaSuave,
                    )
                }

                // (a) Funções exercidas
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                    RotuloDeGrupo(stringResource(R.string.funcoes_horarios_secao_funcoes))
                    Text(
                        text = stringResource(R.string.funcoes_horarios_dica_funcoes),
                        style = FrilaTipo.apoio,
                        color = cores.tintaSuave,
                    )
                    CampoDeBusca(
                        texto = estado.buscaFuncao,
                        aoMudar = aoMudarBuscaFuncao,
                        dica = stringResource(R.string.funcoes_horarios_buscar_funcao),
                        modifier = Modifier.testTag("busca-funcao"),
                    )
                    if (estado.buscaFuncao.trim().length >= 2) {
                        BotaoSecundario(
                            texto = if (estado.buscandoFuncao) {
                                stringResource(R.string.funcoes_horarios_buscando_funcao)
                            } else {
                                stringResource(R.string.funcoes_horarios_botao_buscar_funcao)
                            },
                            aoClicar = aoBuscarFuncao,
                            habilitado = !estado.buscandoFuncao,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("botao-buscar-funcao"),
                        )
                    }
                    estado.erroBuscaFuncao?.let { erroBusca ->
                        MensagemJuntoAoBotao(erroBusca, modifier = Modifier.testTag("erro-busca-funcao"))
                    }
                    if (funcoesVisiveis.isEmpty() && estado.buscaFuncao.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.funcoes_horarios_sem_funcao_encontrada),
                            style = FrilaTipo.apoio,
                            color = cores.tintaSuave,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
                        verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
                    ) {
                        funcoesVisiveis.forEach { funcao ->
                            ChipFrila(
                                texto = funcao.nome,
                                selecionado = funcao.id in estado.funcoesSelecionadas,
                                aoClicar = { aoAlternarFuncao(funcao.id) },
                                modifier = Modifier.testTag("chip-funcao-${funcao.id}"),
                            )
                        }
                    }
                }

                if (estado.criandoPerfil) {
                    SecaoPontoBaseDaCriacao(
                        opcoes = estado.opcoesDePontoBase,
                        escolhida = estado.pontoBaseEscolhido,
                        aoEscolher = aoEscolherPontoBase,
                    )
                }

                // (b) Disponibilidade semanal
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                    RotuloDeGrupo(stringResource(R.string.funcoes_horarios_secao_disponibilidade))
                    Text(
                        text = stringResource(R.string.funcoes_horarios_dica_disponibilidade),
                        style = FrilaTipo.apoio,
                        color = cores.tintaSuave,
                    )

                    // Seletor de dia da semana (0..6)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.fio),
                        verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.fio),
                    ) {
                        listOf(
                            0 to "Dom",
                            1 to "Seg",
                            2 to "Ter",
                            3 to "Qua",
                            4 to "Qui",
                            5 to "Sex",
                            6 to "Sáb",
                        ).forEach { (dia, rotulo) ->
                            ChipFrila(
                                texto = rotulo,
                                selecionado = estado.diaSelecionado == dia,
                                aoClicar = { aoSelecionarDia(dia) },
                                escolhaUnica = true,
                                modifier = Modifier.testTag("dia-$dia"),
                            )
                        }
                    }

                    // Janelas do dia selecionado
                    val janelasDoDia = estado.disponibilidades.filter { it.diaSemana == estado.diaSelecionado }
                    val nomeDia = nomeDoDiaSemana(estado.diaSelecionado)
                    Text(
                        text = nomeDia,
                        style = FrilaTipo.corpo,
                        color = cores.tinta,
                    )

                    if (janelasDoDia.isEmpty()) {
                        Text(
                            text = stringResource(R.string.funcoes_horarios_sem_horarios),
                            style = FrilaTipo.apoio,
                            color = cores.tintaSuave,
                        )
                    } else {
                        FrilaGrupoDeLinhas {
                            janelasDoDia.forEach { janela ->
                                linha {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = FrilaEspacamento.grupo, vertical = FrilaEspacamento.item),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val textoFaixa = if (janela.atravessaMeiaNoite()) {
                                            stringResource(R.string.funcoes_horarios_faixa_ate_dia_seguinte, janela.inicio, janela.fim)
                                        } else {
                                            stringResource(R.string.funcoes_horarios_faixa, janela.inicio, janela.fim)
                                        }
                                        Text(
                                            text = textoFaixa,
                                            style = FrilaTipo.corpo,
                                            color = cores.tinta,
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = { aoIniciarEdicaoJanela(janela) },
                                                modifier = Modifier.testTag("editar-janela-${janela.inicio}-${janela.fim}"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = stringResource(R.string.funcoes_horarios_editar_horario),
                                                    tint = cores.tintaSuave,
                                                )
                                            }
                                            IconButton(
                                                onClick = { aoRemoverJanela(janela) },
                                                modifier = Modifier.testTag("remover-janela-${janela.inicio}-${janela.fim}"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = stringResource(R.string.funcoes_horarios_remover_horario),
                                                    tint = cores.tintaSuave,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Formulário de adição de faixa
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
                    ) {
                        CampoDeTexto(
                            valor = horaInicio,
                            aoMudar = { horaInicio = it },
                            rotulo = stringResource(R.string.funcoes_horarios_inicio),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("campo-inicio"),
                        )
                        CampoDeTexto(
                            valor = horaFim,
                            aoMudar = { horaFim = it },
                            rotulo = stringResource(R.string.funcoes_horarios_fim),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("campo-fim"),
                        )
                    }

                    estado.erroValidacaoHorario?.let { erroHorario ->
                        Text(
                            text = erroHorario,
                            style = FrilaTipo.apoio,
                            color = cores.tinta,
                            modifier = Modifier.testTag("erro-validacao-horario"),
                        )
                    }

                    val emEdicao = estado.janelaEmEdicao
                    BotaoSecundario(
                        texto = if (emEdicao != null) {
                            stringResource(R.string.funcoes_horarios_salvar_horario)
                        } else {
                            stringResource(R.string.funcoes_horarios_adicionar_horario)
                        },
                        aoClicar = {
                            if (emEdicao != null) {
                                aoEditarJanela(emEdicao, estado.diaSelecionado, horaInicio, horaFim)
                            } else {
                                aoAdicionarJanela(estado.diaSelecionado, horaInicio, horaFim)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("botao-adicionar-horario"),
                    )
                    if (emEdicao != null) {
                        AcaoDiscreta(
                            texto = stringResource(R.string.funcoes_horarios_cancelar_edicao),
                            aoClicar = aoCancelarEdicaoJanela,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("botao-cancelar-edicao-horario"),
                        )
                    }
                }
            }
        }
    }

    if (confirmarSair && aoSair != null) {
        DialogoConfirmarSaida(
            aoCancelar = { confirmarSair = false },
            aoConfirmar = {
                confirmarSair = false
                aoSair()
            },
            aoExcluirConta = aoExcluirConta?.let { excluir ->
                {
                    confirmarSair = false
                    excluir()
                }
            },
        )
    }
}

/** Quantas regiões a busca mostra de uma vez, como as sugestões do iOS: a lista inteira empurraria os horários para longe. */
private const val MAXIMO_DE_REGIOES = 5

/**
 * O ponto base dentro da criação do perfil (iOS: `secaoPontoBase`): a busca oferece até [MAXIMO_DE_REGIOES] regiões; sem busca,
 * fica à vista só a escolhida. As regiões já estão no app: nada aqui lê a posição do aparelho nem usa a rede.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SecaoPontoBaseDaCriacao(
    opcoes: List<OpcaoDePontoBase>,
    escolhida: OpcaoDePontoBase?,
    aoEscolher: (OpcaoDePontoBase) -> Unit,
) {
    var busca by rememberSaveable { mutableStateOf("") }
    val visiveis = remember(opcoes, escolhida, busca) {
        val termo = semAcentos(busca.trim())
        if (termo.isEmpty()) listOfNotNull(escolhida) else opcoes.filter { semAcentos(it.nome).contains(termo) }.take(MAXIMO_DE_REGIOES)
    }
    // Com o teclado aberto, o resultado nasce embaixo dele: a tela rola até mostrá-lo.
    val trazerResultado = remember { BringIntoViewRequester() }
    LaunchedEffect(visiveis) { if (busca.isNotBlank()) trazerResultado.bringIntoView() }
    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
        RotuloDeGrupo(TextosPontoBase.TITULO)
        Text(TextosPontoBase.DICA, style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave)
        CampoDeBusca(texto = busca, aoMudar = { busca = it }, dica = TextosPontoBase.BUSCAR_REGIAO)
        if (visiveis.isNotEmpty()) {
            FrilaGrupoDeLinhas(modifier = Modifier.bringIntoViewRequester(trazerResultado)) {
                for (opcao in visiveis) {
                    linha {
                        FrilaLinhaDeOpcao(
                            titulo = opcao.nome,
                            marcada = opcao == escolhida,
                            aoClicar = {
                                busca = ""
                                aoEscolher(opcao)
                            },
                        )
                    }
                }
            }
        } else if (busca.isNotBlank()) {
            EstadoVazio(
                titulo = TextosPontoBase.semResultado(busca.trim()),
                mensagem = TextosPontoBase.SEM_RESULTADO_DICA,
                modifier = Modifier.bringIntoViewRequester(trazerResultado),
            )
        }
    }
}
