package br.com.frila.feature.entrada.cadastro

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.frila.core.designsystem.componentes.AcaoDiscreta
import br.com.frila.core.designsystem.componentes.AvisoFrila
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.CampoDeTexto
import br.com.frila.core.designsystem.componentes.DialogoConfirmarSaida
import br.com.frila.core.designsystem.componentes.FrilaGrupoDeLinhas
import br.com.frila.core.designsystem.componentes.FrilaLinhaDeOpcao
import br.com.frila.core.designsystem.componentes.MensagemJuntoAoBotao
import br.com.frila.core.designsystem.componentes.RodapeAncorado
import br.com.frila.core.designsystem.componentes.TextosConfirmarSaida
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.componentes.TomAviso
import br.com.frila.core.designsystem.mascara.CpfVisualTransformation
import br.com.frila.core.designsystem.mascara.DataNascimentoVisualTransformation
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.feature.entrada.fraseComLinksLegais

/**
 * Cadastro (o que vem depois do código, para conta nova), no mesmo sistema da entrada:
 * título, a escolha do perfil como no iOS, os campos com o rótulo acima, o aceite dos termos e, ancorado embaixo, o único botão laranja.
 * O erro de cada campo fica junto dele; o do aceite e o da ação (rede, servidor) ficam junto ao botão.
 * Sem desenho dele (extrapolada do mesmo sistema).
 */
@Composable
fun TelaCadastro(
    viewModel: CadastroViewModel,
    /** Recebe o perfil com que a conta foi criada: quem chama decide o destino (profissional ou casa). */
    aoConcluir: (PerfilDaConta) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * As saídas de quem para no meio do cadastro: a conta já nasceu na entrada, e a aba Conta ainda não existe para ela.
     * [aoExcluirConta] abre a tela de exclusão (que confirma); [aoSair] só roda depois da confirmação. Nulas: sem a ação.
     */
    aoExcluirConta: (() -> Unit)? = null,
    aoSair: (() -> Unit)? = null,
) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    var confirmarSair by rememberSaveable { mutableStateOf(false) }
    val cores = FrilaTema.cores
    val erroNome = estado.erro?.takeIf { it == MENSAGEM_NOME_OBRIGATORIO }
    val erroCpf = estado.erro?.takeIf { it == "Informe seu CPF." || it == MENSAGEM_CPF_INVALIDO }
    val erroNascimento = estado.erro?.takeIf {
        it == MENSAGEM_NASCIMENTO_OBRIGATORIO || it == MENSAGEM_MENOR_DE_IDADE
    }
    val erroTermos = estado.erro?.takeIf { it == MENSAGEM_TERMOS_OBRIGATORIOS }

    LaunchedEffect(estado.concluido) {
        if (estado.concluido) {
            aoConcluir(estado.perfil)
        }
    }

    // O que não é de um campo (o aceite, a rede, o servidor) fica junto ao botão, em tinta.
    val erroDaAcao = estado.erro?.takeUnless {
        it == erroNome || it == erroCpf || it == erroNascimento
    }
    val podeSubmeter = estado.nascimentoValido && estado.cpfValido

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = cores.fundo,
        bottomBar = {
            RodapeAncorado {
                erroDaAcao?.let { mensagem ->
                    MensagemJuntoAoBotao(
                        texto = mensagem,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
                BotaoPrimario(
                    texto = "Concluir cadastro",
                    aoClicar = viewModel::concluirCadastro,
                    // Como na main: só a validade do formulário liga o botão (o ViewModel já impede o envio em dobro).
                    habilitado = podeSubmeter,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) { preenchimento ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .verticalScroll(rememberScrollState())
                .padding(
                    start = FrilaEspacamento.grupo,
                    end = FrilaEspacamento.grupo,
                    top = FrilaEspacamento.respiro,
                    bottom = FrilaEspacamento.grupo,
                ),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.grupo),
        ) {
            TituloDaTela("Complete seu cadastro")

            EscolhaDoPerfil(perfil = estado.perfil, aoEscolher = viewModel::aoEscolherPerfil)

            CampoDeTexto(
                valor = estado.nome,
                aoMudar = viewModel::aoMudarNome,
                rotulo = "Nome completo",
                erro = erroNome,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.anunciandoOErro(erroNome),
            )

            if (estado.exigeCpf) {
                CampoDeTexto(
                    valor = estado.cpf,
                    aoMudar = viewModel::aoMudarCpf,
                    rotulo = "CPF",
                    dica = "000.000.000-00",
                    erro = erroCpf,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    visualTransformation = remember { CpfVisualTransformation() },
                    modifier = Modifier.anunciandoOErro(erroCpf),
                )
            }

            CampoDeNascimento(
                digitos = estado.nascimentoDigitos,
                aoMudar = viewModel::aoMudarNascimentoTexto,
                mensagemErro = erroNascimento,
            )

            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(
                            minWidth = FrilaMetricas.alvoMinimo,
                            minHeight = FrilaMetricas.alvoMinimo,
                        )
                        .toggleable(
                            value = estado.aceitouTermos,
                            role = Role.Checkbox,
                            onValueChange = viewModel::aoMudarAceiteDeTermos,
                        )
                        .semantics {
                            stateDescription = if (estado.aceitouTermos) "selecionado" else "não selecionado"
                            erroTermos?.let { error(it) }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
                ) {
                    Checkbox(
                        checked = estado.aceitouTermos,
                        onCheckedChange = null,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                    Text(
                        text = "Li e aceito os termos de uso e a política de privacidade.",
                        style = FrilaTipo.corpo,
                        color = cores.tinta,
                    )
                }
                // Os links ficam fora da caixa: tocar no texto da caixa marca o aceite, tocar no link abre a página.
                Text(
                    text = fraseComLinksLegais(
                        antes = "Leia os ",
                        termos = "Termos de Uso",
                        conector = " e a ",
                        privacidade = "Política de Privacidade",
                        depois = ".",
                    ),
                    style = FrilaTipo.legenda,
                    color = cores.tintaSuave,
                )
            }

            // TELA PROVISÓRIA: a posição e o desenho das duas saídas são do Fabrício.
            if (aoExcluirConta != null || aoSair != null) {
                Column {
                    aoExcluirConta?.let {
                        AcaoDiscreta(
                            texto = TextosConfirmarSaida.EXCLUIR_CONTA,
                            aoClicar = it,
                            modifier = Modifier.testTag(TextosConfirmarSaida.TAG_EXCLUIR_CONTA),
                        )
                    }
                    if (aoSair != null) {
                        AcaoDiscreta(
                            texto = TextosConfirmarSaida.SAIR,
                            aoClicar = { confirmarSair = true },
                            modifier = Modifier.testTag("cadastro-sair"),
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
        )
    }
}

/** Escolha única, como no iOS: duas linhas num grupo, com o check na marcada, e o aviso de que o perfil fica fixo (RN25). */
@Composable
private fun EscolhaDoPerfil(perfil: PerfilDaConta, aoEscolher: (PerfilDaConta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco)) {
        FrilaGrupoDeLinhas(titulo = TextosEscolhaDoPerfil.PERGUNTA) {
            linha {
                FrilaLinhaDeOpcao(
                    titulo = TextosEscolhaDoPerfil.PROFISSIONAL_TITULO,
                    subtitulo = TextosEscolhaDoPerfil.PROFISSIONAL_DESCRICAO,
                    marcada = perfil == PerfilDaConta.PROFISSIONAL,
                    aoClicar = { aoEscolher(PerfilDaConta.PROFISSIONAL) },
                    modifier = Modifier.testTag("cadastro-perfil-profissional"),
                )
            }
            linha {
                FrilaLinhaDeOpcao(
                    titulo = TextosEscolhaDoPerfil.CONTRATANTE_TITULO,
                    subtitulo = TextosEscolhaDoPerfil.CONTRATANTE_DESCRICAO,
                    marcada = perfil == PerfilDaConta.CONTRATANTE,
                    aoClicar = { aoEscolher(PerfilDaConta.CONTRATANTE) },
                    modifier = Modifier.testTag("cadastro-perfil-contratante"),
                )
            }
        }
        AvisoFrila(
            tom = TomAviso.ALERTA,
            titulo = TextosEscolhaDoPerfil.AVISO_FIXO_TITULO,
            mensagem = TextosEscolhaDoPerfil.AVISO_FIXO,
            modifier = Modifier.testTag("cadastro-aviso-fixo"),
        )
    }
}

/** O erro do campo é anunciado quando aparece (live region só enquanto há erro: digitar não repete a leitura). */
private fun Modifier.anunciandoOErro(erro: String?): Modifier = semantics {
    if (erro != null) liveRegion = LiveRegionMode.Assertive
}

@Composable
private fun CampoDeNascimento(
    digitos: String,
    aoMudar: (String) -> Unit,
    mensagemErro: String?,
) {
    CampoDeTexto(
        valor = digitos,
        aoMudar = aoMudar,
        rotulo = "Data de nascimento (dd/mm/aaaa)",
        dica = "dd/mm/aaaa",
        erro = mensagemErro,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        visualTransformation = remember { DataNascimentoVisualTransformation() },
        modifier = Modifier.anunciandoOErro(mensagemErro),
    )
}
