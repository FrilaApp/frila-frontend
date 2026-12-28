package br.com.frila.feature.vagas.painel

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import br.com.frila.core.designsystem.componentes.AcaoDiscreta
import br.com.frila.core.designsystem.componentes.AvisoFrila
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.CartaoFrila
import br.com.frila.core.designsystem.componentes.EstadoCarregando
import br.com.frila.core.designsystem.componentes.EstadoErro
import br.com.frila.core.designsystem.componentes.EstadoVazio
import br.com.frila.core.designsystem.componentes.EstiloDoSelo
import br.com.frila.core.designsystem.componentes.FrilaBarraDeTopo
import br.com.frila.core.designsystem.componentes.FrilaBottomSheet
import br.com.frila.core.designsystem.componentes.FrilaDivisoria
import br.com.frila.core.designsystem.componentes.FrilaLinhaDeDado
import br.com.frila.core.designsystem.componentes.LinkFrila
import br.com.frila.core.designsystem.componentes.MensagemJuntoAoBotao
import br.com.frila.core.designsystem.componentes.RodapeAncorado
import br.com.frila.core.designsystem.componentes.RotuloDeGrupo
import br.com.frila.core.designsystem.componentes.SeloDeStatus
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.componentes.TomAviso
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.dominio.regra.enderecoNaTela
import br.com.frila.feature.vagas.publicacao.formatarData
import br.com.frila.feature.vagas.escala.TextosEscala
import br.com.frila.feature.vagas.feed.AvisoDeNotificacoesDesligadas
import br.com.frila.feature.vagas.feed.PermissaoDeNotificacao
import br.com.frila.feature.vagas.feed.TextosAvisoDeNotificacoes
import br.com.frila.feature.vagas.feed.lerPermissaoDeNotificacao
import br.com.frila.feature.vagas.publicacao.formatarHora
import br.com.frila.feature.vagas.publicacao.formatarReais
import java.time.Duration
import java.time.Instant

/** Tudo o que a tela pode pedir ao [MinhasVagasViewModel] e a quem a abriu; o padrão `{}` mantém o teste curto. */
data class AcoesMinhasVagas(
    val aoCarregar: () -> Unit = {},
    val aoAtualizar: () -> Unit = {},
    val aoVerCandidatos: (ItemMinhaVaga) -> Unit = {},
    val aoAcompanharTurno: (vagaId: String, posicaoId: String) -> Unit = { _, _ -> },
    /** "Confirmar presença" no cartão de "Presenças a confirmar", com o id do turno. `null` esconde o botão. */
    val aoConfirmarPresenca: ((turnoId: String) -> Unit)? = null,
    val aoPublicarVaga: () -> Unit = {},
    /** RF19: "Publicar escala do evento", ao lado de "Publicar vaga". `null` esconde a entrada (a vaga avulsa não muda). */
    val aoPublicarEscala: (() -> Unit)? = null,
    /** Nulo é a lista como tela raiz (aba "Minhas vagas"): sem a barra do voltar, e o nome da casa abre a tela no lugar do título. */
    val aoVoltar: (() -> Unit)? = {},
    /** As três ações da vaga (L2-3). `null` esconde o botão: a tela só oferece o que quem a abriu sabe atender. */
    val aoCancelarVaga: ((ItemMinhaVaga) -> Unit)? = null,
    val aoRepublicarVaga: ((ItemMinhaVaga) -> Unit)? = null,
    val aoRepublicarPosicoesRestantes: ((ItemMinhaVaga) -> Unit)? = null,
    /**
     * "Acompanhar chamadas" na vaga que nasceu de uma chamada direta (CD-RF09), com o id da vaga. `null` esconde a entrada: quem monta a
     * navegação só a passa com a funcionalidade de chamada direta ligada (a chave `chamada_direta`).
     */
    val aoAcompanharChamadas: ((vagaId: String) -> Unit)? = null,
    /** Fecha, no cartão da vaga, o aviso de que o cancelamento guardado sem internet foi recusado. */
    val aoDispensarRecusa: (vagaId: String) -> Unit = {},
    /** "Parar de procurar": abrir a pergunta, confirmar e desistir. O botão só existe na vaga com lugar em oferta. */
    val aoPararDeProcurar: (vagaId: String) -> Unit = {},
    val aoConfirmarParada: () -> Unit = {},
    val aoDesistirDaParada: () -> Unit = {},
    /** Abre os ajustes de notificação do app quando o aviso fixo está em estado negado (N9 critério 4). `null` esconde o aviso. */
    val aoAbrirAjustesDeNotificacao: (() -> Unit)? = null,
    val lerPermissaoDeNotificacao: (Context) -> PermissaoDeNotificacao = ::lerPermissaoDeNotificacao,
)

/**
 * Liga o [MinhasVagasViewModel] ao [ConteudoMinhasVagas].
 *
 * [aoVerCandidatos] recebe o que `CandidatosDaVagaViewModel` precisa da vaga: o id, quantas posições
 * seguem abertas e o início (`null` se o servidor mandou um instante ilegível). [aoPublicarVaga] recebe o
 * id do estabelecimento. Abrir as telas de destino é de quem monta a navegação.
 */
@Composable
fun TelaMinhasVagas(
    viewModel: MinhasVagasViewModel,
    aoVoltar: (() -> Unit)?,
    aoVerCandidatos: (vagaId: String, posicoesAbertas: Int, inicioDaVaga: Instant?) -> Unit,
    aoPublicarVaga: (estabelecimentoId: String) -> Unit,
    modifier: Modifier = Modifier,
    aoPublicarEscala: ((estabelecimentoId: String) -> Unit)? = null,
    aoAcompanharTurno: (vagaId: String, posicaoId: String) -> Unit = { _, _ -> },
    aoCancelarVaga: ((ItemMinhaVaga) -> Unit)? = null,
    aoRepublicarVaga: ((ItemMinhaVaga) -> Unit)? = null,
    aoRepublicarPosicoesRestantes: ((ItemMinhaVaga) -> Unit)? = null,
    aoAcompanharChamadas: ((vagaId: String) -> Unit)? = null,
    aoAbrirAjustesDeNotificacao: (() -> Unit)? = null,
    lerPermissaoDeNotificacao: (Context) -> PermissaoDeNotificacao = ::lerPermissaoDeNotificacao,
) {
    val estado by viewModel.estado.collectAsState()
    LaunchedEffect(viewModel) { viewModel.carregar() }
    ConteudoMinhasVagas(
        estado = estado,
        nomeEstabelecimento = viewModel.nomeEstabelecimento,
        acoes = AcoesMinhasVagas(
            aoCarregar = { viewModel.carregar() },
            aoAtualizar = { viewModel.atualizar() },
            aoVerCandidatos = { aoVerCandidatos(it.id, it.posicoesAbertas, it.inicio) },
            aoAcompanharTurno = aoAcompanharTurno,
            aoConfirmarPresenca = if (viewModel.confirmaPeloCartao) ({ viewModel.confirmarPresenca(it) }) else null,
            aoPublicarVaga = { aoPublicarVaga(viewModel.estabelecimentoId) },
            aoPublicarEscala = aoPublicarEscala?.let { abrir -> { abrir(viewModel.estabelecimentoId) } },
            aoVoltar = aoVoltar,
            aoCancelarVaga = aoCancelarVaga,
            aoRepublicarVaga = aoRepublicarVaga,
            aoAcompanharChamadas = aoAcompanharChamadas,
            aoRepublicarPosicoesRestantes = aoRepublicarPosicoesRestantes,
            aoDispensarRecusa = viewModel::dispensarRecusaDeCancelar,
            aoPararDeProcurar = viewModel::perguntarSeParaDeProcurar,
            aoConfirmarParada = { viewModel.confirmarPararDeProcurar() },
            aoDesistirDaParada = viewModel::desistirDePararDeProcurar,
            aoAbrirAjustesDeNotificacao = aoAbrirAjustesDeNotificacao,
            lerPermissaoDeNotificacao = lerPermissaoDeNotificacao,
        ),
        modifier = modifier,
    )
}

/**
 * Minhas vagas do contratante (UC07; paridade com `TelaMinhasVagas` de `MinhasVagas.swift`): seções
 * Precisa de atenção, Hoje, Próximas e Encerradas, cada vaga num cartão com selos, período, local, posições,
 * confirmações e valor. É tela de escolha: a lista não leva laranja, e o único primário é "Publicar vaga",
 * ancorado embaixo quando há vagas e quando não há.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConteudoMinhasVagas(
    estado: EstadoMinhasVagas,
    nomeEstabelecimento: String?,
    acoes: AcoesMinhasVagas,
    modifier: Modifier = Modifier,
) {
    val cores = FrilaTema.cores
    estado.pararDeProcurar?.let {
        FolhaDePararDeProcurar(pergunta = it, aoConfirmar = acoes.aoConfirmarParada, aoFechar = acoes.aoDesistirDaParada)
    }
    val podePublicar = estado.lista is ListaMinhasVagas.Sucesso || estado.lista == ListaMinhasVagas.Vazio
    // Deitado com a letra grande, os botões ancorados não deixam lugar para a lista: eles descem para o fim dela.
    val telaBaixa = LocalConfiguration.current.screenHeightDp / LocalDensity.current.fontScale < ALTURA_COM_BOTOES_ANCORADOS
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = cores.fundo,
        topBar = { acoes.aoVoltar?.let { FrilaBarraDeTopo(aoVoltar = it) } },
        bottomBar = { if (podePublicar && !telaBaixa) RodapeAncorado { BotoesDePublicar(acoes) } },
    ) { preenchimento ->
        PullToRefreshBox(
            isRefreshing = estado.atualizando,
            onRefresh = acoes.aoAtualizar,
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .semantics {
                    contentDescription = if (estado.atualizando) TextosMinhasVagas.ATUALIZANDO else TextosMinhasVagas.LISTA
                },
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = FrilaEspacamento.grupo, vertical = FrilaEspacamento.bloco),
                verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco),
            ) {
                if (acoes.aoVoltar != null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto)) {
                            TituloDaTela(TextosMinhasVagas.TITULO)
                            if (!nomeEstabelecimento.isNullOrBlank()) {
                                Text(text = nomeEstabelecimento, style = FrilaTipo.apoio, color = cores.tintaSuave)
                            }
                        }
                    }
                } else if (!nomeEstabelecimento.isNullOrBlank()) {
                    // Raiz: a aba já diz "Minhas vagas"; o que abre a tela é de qual casa são.
                    item { TituloDaTela(nomeEstabelecimento) }
                }
                acoes.aoAbrirAjustesDeNotificacao?.let { abrirAjustes ->
                    item(key = "aviso-de-notificacoes") {
                        AvisoDeNotificacoesDesligadas(
                            aoAbrirAjustes = abrirAjustes,
                            lerPermissao = acoes.lerPermissaoDeNotificacao,
                            mensagemNegada = TextosAvisoDeNotificacoes.NEGADA_CASA,
                            mensagemNaoPedida = TextosAvisoDeNotificacoes.NAO_PEDIDA_CASA,
                        )
                    }
                }
                if (estado.desatualizada) {
                    item { AvisoFrila(tom = TomAviso.ALERTA, mensagem = TextosMinhasVagas.DESATUALIZADA) }
                }
                when (val lista = estado.lista) {
                    ListaMinhasVagas.Carregando -> item {
                        EstadoCarregando(modifier = Modifier.semantics { contentDescription = TextosMinhasVagas.CARREGANDO })
                    }
                    ListaMinhasVagas.Vazio -> item {
                        EstadoVazio(
                            titulo = TextosMinhasVagas.VAZIA_TITULO,
                            mensagem = TextosMinhasVagas.VAZIA_MENSAGEM,
                        )
                    }
                    is ListaMinhasVagas.Erro -> item {
                        EstadoErro(
                            titulo = TextosMinhasVagas.ERRO_TITULO,
                            mensagem = lista.erro.mensagem,
                            textoBotao = TextosMinhasVagas.TENTAR_DE_NOVO,
                            aoTentarNovamente = if (lista.erro.podeTentarDeNovo) acoes.aoCarregar else null,
                        )
                    }
                    is ListaMinhasVagas.Sucesso -> {
                        estado.avisoDaPresenca?.let { aviso ->
                            item(key = "aviso-da-presenca") {
                                AvisoFrila(
                                    tom = if (aviso.erro) TomAviso.ERRO else TomAviso.INFORMATIVO,
                                    mensagem = aviso.mensagem,
                                    modifier = Modifier.testTag("aviso-da-presenca"),
                                )
                            }
                        }
                        if (estado.presencasAConfirmar.isNotEmpty()) {
                            item(key = "secao-presencas-a-confirmar") {
                                RotuloDeGrupo(
                                    texto = TextosMinhasVagas.PRESENCAS_A_CONFIRMAR,
                                    modifier = Modifier.padding(top = FrilaEspacamento.bloco),
                                )
                            }
                            items(estado.presencasAConfirmar, key = { "presenca-${it.turnoId}" }) { presenca ->
                                CartaoDePresencaAConfirmar(
                                    presenca = presenca,
                                    aoAcompanharTurno = acoes.aoAcompanharTurno,
                                    aoConfirmar = acoes.aoConfirmarPresenca?.takeIf { estado.podeConfirmar(presenca.turnoId) },
                                    confirmando = presenca.turnoId in estado.confirmando,
                                )
                            }
                        }
                        SecaoMinhasVagas.entries.forEach { secao ->
                            val itens = lista.daSecao(secao)
                            if (itens.isNotEmpty()) {
                                item(key = "secao-${secao.name}") {
                                    RotuloDeGrupo(texto = secao.titulo, modifier = Modifier.padding(top = FrilaEspacamento.bloco))
                                }
                                items(itens, key = { it.id }) { item ->
                                    CartaoDaVaga(
                                        item = if (item.id in estado.semCancelar || estado.recusasDeCancelar[item.id]?.semVolta == true) item.copy(podeCancelar = false) else item,
                                        acoes = acoes,
                                        recusa = estado.recusasDeCancelar[item.id],
                                    )
                                }
                            }
                        }
                    }
                }
                if (podePublicar && telaBaixa) {
                    item(key = "botoes-de-publicar") {
                        Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) { BotoesDePublicar(acoes) }
                    }
                }
            }
        }
    }
}

/** Altura da tela em dp, já descontado o tamanho da letra, abaixo da qual os botões de publicar rolam com a lista. */
private const val ALTURA_COM_BOTOES_ANCORADOS = 300f

@Composable
private fun BotoesDePublicar(acoes: AcoesMinhasVagas) {
    BotaoPrimario(
        texto = TextosMinhasVagas.PUBLICAR_VAGA,
        aoClicar = acoes.aoPublicarVaga,
        modifier = Modifier.fillMaxWidth(),
    )
    acoes.aoPublicarEscala?.let { publicarEscala ->
        BotaoSecundario(
            texto = TextosEscala.ENTRADA,
            aoClicar = publicarEscala,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A pergunta antes de parar a busca: diz o efeito, que não tem volta. A recusa do servidor fica logo acima do botão. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolhaDePararDeProcurar(pergunta: PerguntaDePararDeProcurar, aoConfirmar: () -> Unit, aoFechar: () -> Unit) {
    FrilaBottomSheet(onDismissRequest = aoFechar, titulo = TextosPararDeProcurar.PERGUNTA, aoFechar = null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FrilaEspacamento.grupo, vertical = FrilaEspacamento.bloco),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
        ) {
            Text(text = TextosPararDeProcurar.EFEITO, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta)
            pergunta.erro?.let { MensagemJuntoAoBotao(it) }
            BotaoSecundario(
                texto = if (pergunta.enviando) TextosPararDeProcurar.PARANDO else TextosPararDeProcurar.CONFIRMAR,
                aoClicar = aoConfirmar,
                habilitado = !pergunta.enviando,
                modifier = Modifier.fillMaxWidth().testTag("confirmar-parar-de-procurar"),
            )
            AcaoDiscreta(texto = TextosPararDeProcurar.VOLTAR, aoClicar = aoFechar, habilitado = !pergunta.enviando)
        }
    }
}

/** Um check-in manual que espera a casa: quem, a função, o período, o que fazer e o caminho para o turno (como o iOS). */
@Composable
private fun CartaoDePresencaAConfirmar(
    presenca: PresencaAConfirmar,
    aoAcompanharTurno: (vagaId: String, posicaoId: String) -> Unit,
    aoConfirmar: ((turnoId: String) -> Unit)?,
    confirmando: Boolean,
) {
    val cores = FrilaTema.cores
    CartaoFrila(modifier = Modifier.fillMaxWidth().testTag("presenca-a-confirmar-${presenca.turnoId}")) {
        Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco)) {
            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                Text(
                    text = presenca.nomeProfissional ?: TextosMinhasVagas.PROFISSIONAL_CONFIRMADO,
                    style = FrilaTipo.nome,
                    color = cores.tinta,
                )
                FrilaLinhaDeDado(icone = Icons.Default.Person, valor = presenca.funcao)
                periodo(presenca.inicio, presenca.fim).takeIf { it.isNotBlank() }?.let {
                    FrilaLinhaDeDado(icone = Icons.Default.DateRange, valor = it)
                }
            }
            Text(text = TextosMinhasVagas.EXPLICACAO_DA_CONFIRMACAO, style = FrilaTipo.corpo, color = cores.tinta)
            if (aoConfirmar != null) {
                BotaoSecundario(
                    texto = if (confirmando) TextosMinhasVagas.CONFIRMANDO else TextosMinhasVagas.CONFIRMAR_PRESENCA,
                    aoClicar = { aoConfirmar(presenca.turnoId) },
                    habilitado = !confirmando,
                    modifier = Modifier.fillMaxWidth().testTag("confirmar-presenca-${presenca.turnoId}"),
                )
            }
            LinkFrila(
                texto = TextosMinhasVagas.ACOMPANHAR_TURNO,
                aoClicar = { aoAcompanharTurno(presenca.vagaId, presenca.posicaoId) },
                modifier = Modifier.testTag("acompanhar-turno-${presenca.turnoId}"),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CartaoDaVaga(item: ItemMinhaVaga, acoes: AcoesMinhasVagas, recusa: RecusaDeCancelarVaga? = null) {
    val cores = FrilaTema.cores
    val aoVerCandidatos = acoes.aoVerCandidatos
    val aoAcompanharTurno = acoes.aoAcompanharTurno
    val temSelo = item.recemPublicada || item.oculta || item.selecao || item.comecaEm != null || item.emAndamento
    CartaoFrila(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco)) {
            if (temSelo) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
                    verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
                ) {
                    item.comecaEm?.let { SeloDeStatus(texto = textoDoInicio(it), estilo = EstiloDoSelo.URGENCIA) }
                    if (item.emAndamento) SeloDeStatus(texto = TextosMinhasVagas.EM_ANDAMENTO, estilo = EstiloDoSelo.ANDAMENTO)
                    if (item.recemPublicada) SeloDeStatus(texto = TextosMinhasVagas.RECEM_PUBLICADA, estilo = EstiloDoSelo.CONFIRMADO)
                    if (item.oculta) SeloDeStatus(texto = TextosMinhasVagas.OCULTA, estilo = EstiloDoSelo.ENCERRADO)
                    if (item.selecao) SeloDeStatus(texto = TextosMinhasVagas.MODO_SELECAO, estilo = EstiloDoSelo.CONTORNO)
                }
            }
            Text(text = item.funcao, style = FrilaTipo.nome, color = cores.tinta)
            // O pedido de cancelar esperou a internet e foi recusado depois: a tela de cancelar pode já estar fechada, então o aviso fica aqui.
            recusa?.let {
                AvisoFrila(
                    tom = TomAviso.ERRO,
                    mensagem = it.mensagem,
                    modifier = Modifier.testTag("recusa-de-cancelar-${item.id}"),
                    aoDispensar = { acoes.aoDispensarRecusa(item.id) },
                )
                if (it.semVolta && item.podePararDeProcurar) {
                    Text(text = TextosPararDeProcurar.PODE_PARAR, style = FrilaTipo.corpo, color = cores.tinta)
                }
            }
            item.foraDeOferta?.let {
                Text(
                    text = it,
                    style = FrilaTipo.corpo,
                    color = cores.tinta,
                    modifier = Modifier.testTag("fora-de-oferta-${item.id}"),
                )
            }
            if (item.buscaEncerrada) {
                Text(
                    text = TextosPararDeProcurar.BUSCA_ENCERRADA,
                    style = FrilaTipo.corpo,
                    color = cores.tinta,
                    modifier = Modifier.testTag("busca-encerrada-${item.id}"),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                periodo(item.inicio, item.fim).takeIf { it.isNotBlank() }?.let {
                    FrilaLinhaDeDado(icone = Icons.Default.DateRange, valor = it)
                }
                FrilaLinhaDeDado(icone = Icons.Default.Place, valor = enderecoNaTela(item.local))
                val lugares = item.totalPosicoes
                    ?.let { "${posicoes(it)} · ${confirmadas(item.confirmadas, it)}" }
                    ?: item.estadoSemLugar
                lugares?.let { FrilaLinhaDeDado(icone = Icons.Default.Person, valor = it) }
                if (item.candidatosPendentes > 0) {
                    FrilaLinhaDeDado(
                        icone = Icons.Default.Notifications,
                        valor = if (item.candidatosPendentes == 1) {
                            TextosMinhasVagas.CANDIDATO_UM
                        } else {
                            TextosMinhasVagas.CANDIDATOS_VARIOS.format(item.candidatosPendentes)
                        },
                    )
                }
                if (item.emAtraso > 0) {
                    FrilaLinhaDeDado(
                        icone = Icons.Default.Warning,
                        valor = if (item.emAtraso == 1) {
                            TextosMinhasVagas.EM_ATRASO_UM
                        } else {
                            TextosMinhasVagas.EM_ATRASO_VARIOS.format(item.emAtraso)
                        },
                    )
                }
            }
            FrilaDivisoria()
            Text(
                text = valorPorPessoa(item.valorCentavos),
                style = FrilaTipo.valorEmDestaque,
                color = cores.tinta,
            )
            val acompanharChamadas = acoes.aoAcompanharChamadas.takeIf { item.chamadaDireta }
            if (item.turnos.isNotEmpty() || item.podeVerCandidatos || acompanharChamadas != null) {
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                    item.turnos.forEach { turno ->
                        val nome = turno.nomeProfissional ?: TextosMinhasVagas.PROFISSIONAL_SEM_NOME
                        BotaoSecundario(
                            texto = TextosMinhasVagas.ACOMPANHAR_TURNO_DE.format(nome),
                            aoClicar = { aoAcompanharTurno(item.id, turno.posicaoId) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    acompanharChamadas?.let { acompanhar ->
                        BotaoSecundario(
                            texto = TextosMinhasVagas.ACOMPANHAR_CHAMADAS,
                            aoClicar = { acompanhar(item.id) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (item.podeVerCandidatos) {
                        BotaoSecundario(
                            texto = TextosMinhasVagas.VER_CANDIDATOS,
                            aoClicar = { aoVerCandidatos(item) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = TextosMinhasVagas.VER_CANDIDATOS_DE.format(item.funcao) },
                        )
                    }
                }
            }
            AcoesDaVaga(item, acoes)
        }
    }
}

/**
 * Republicar posições vazias e republicar com outro horário (links: abrem outra tela ou uma confirmação),
 * parar de procurar e cancelar (ações discretas, no fim). Cada uma só aparece se a vaga permite e há quem atenda.
 */
@Composable
private fun AcoesDaVaga(item: ItemMinhaVaga, acoes: AcoesMinhasVagas) {
    val temAlguma = item.podePararDeProcurar || (acoes.aoRepublicarPosicoesRestantes != null && item.republicavelEmUrgencia > 0) ||
        (acoes.aoRepublicarVaga != null && item.podeRepublicar) ||
        (acoes.aoCancelarVaga != null && item.podeCancelar)
    if (temAlguma) {
        Column { AcoesDaVagaEmLinhas(item, acoes) }
    }
}

@Composable
private fun AcoesDaVagaEmLinhas(item: ItemMinhaVaga, acoes: AcoesMinhasVagas) {
    acoes.aoRepublicarPosicoesRestantes?.takeIf { item.republicavelEmUrgencia > 0 }?.let { aoTocar ->
        LinkFrila(
            texto = TextosRepublicarPosicoesRestantes.botao(item.republicavelEmUrgencia),
            aoClicar = { aoTocar(item) },
        )
    }
    acoes.aoRepublicarVaga?.takeIf { item.podeRepublicar }?.let { aoTocar ->
        LinkFrila(
            texto = TextosRepublicarVaga.TITULO,
            aoClicar = { aoTocar(item) },
            modifier = Modifier.semantics { contentDescription = TextosRepublicarVaga.REPUBLICAR_VAGA_DE.format(item.funcao) },
        )
    }
    if (item.podePararDeProcurar) {
        AcaoDiscreta(
            texto = TextosPararDeProcurar.BOTAO,
            aoClicar = { acoes.aoPararDeProcurar(item.id) },
            modifier = Modifier.semantics { contentDescription = TextosPararDeProcurar.BOTAO_DE.format(item.funcao) },
        )
    }
    acoes.aoCancelarVaga?.takeIf { item.podeCancelar }?.let { aoTocar ->
        AcaoDiscreta(
            texto = TextosCancelarVaga.TITULO,
            aoClicar = { aoTocar(item) },
            modifier = Modifier.semantics { contentDescription = TextosCancelarVaga.CANCELAR_VAGA_DE.format(item.funcao) },
        )
    }
}

/** "R$ 160,00 por pessoa": o dinheiro em destaque e o resto em apoio, na mesma linha. */
@Composable
private fun valorPorPessoa(valorCentavos: Long): AnnotatedString {
    val reais = formatarReais(valorCentavos)
    val frase = TextosMinhasVagas.VALOR_POR_PESSOA.format(reais)
    val apoio = FrilaTipo.apoio.toSpanStyle().copy(fontFamily = FontFamily.Default, color = FrilaTema.cores.tintaSuave)
    return buildAnnotatedString {
        append(frase)
        if (frase.startsWith(reais)) addStyle(apoio, reais.length, frase.length)
    }
}

private fun posicoes(total: Int): String =
    if (total == 1) TextosMinhasVagas.POSICOES_UMA else TextosMinhasVagas.POSICOES_VARIAS.format(total)

private fun confirmadas(confirmadas: Int, total: Int): String =
    if (total == 1) TextosMinhasVagas.CONFIRMADAS_UMA.format(confirmadas) else TextosMinhasVagas.CONFIRMADAS_VARIAS.format(confirmadas, total)

/** "10/11/2026, 18:00 – 21:00" no mesmo dia; "10/11/2026 18:00 – 11/11/2026 02:00" em dias diferentes. */
internal fun periodo(inicio: Instant?, fim: Instant?): String {
    if (inicio == null || fim == null) return ""
    val dataDoInicio = formatarData(inicio)
    return if (dataDoInicio == formatarData(fim)) {
        TextosMinhasVagas.PERIODO_MESMO_DIA.format(dataDoInicio, formatarHora(inicio), formatarHora(fim))
    } else {
        TextosMinhasVagas.PERIODO.format("$dataDoInicio ${formatarHora(inicio)}", "${formatarData(fim)} ${formatarHora(fim)}")
    }
}

/**
 * "Começa em 2 h 15 min" ou "Começa em 40 min", arredondando os minutos para cima (paridade com
 * `tempoAteInicio` do iOS). Sem tempo restante, a vaga já devia ter começado: "Menos de um minuto para começar".
 */
internal fun textoDoInicio(duracao: Duration): String {
    val minutos = Math.ceil(duracao.toMillis() / 60_000.0).toLong()
    if (minutos <= 0) return TextosMinhasVagas.MENOS_DE_UM_MINUTO
    val horas = minutos / 60
    val resto = minutos % 60
    val tempo = if (horas > 0) TextosMinhasVagas.HORA_MINUTO.format(horas, resto) else TextosMinhasVagas.APENAS_MINUTOS.format(minutos)
    return TextosMinhasVagas.COMECA_EM.format(tempo)
}
