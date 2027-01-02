package br.com.frila.feature.turnos

import br.com.frila.core.rede.PedidoDaSessao
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.CaixasDeCodigo
import br.com.frila.core.designsystem.componentes.LinkFrila
import br.com.frila.core.designsystem.componentes.MensagemJuntoAoBotao
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import java.time.Duration
import java.time.Instant

/**
 * Como a tela cria o [ValidacaoDoCodigoViewModel] de um turno. `null` (padrão): sem confirmação por código na tela,
 * que é o caso da chave `checkin_por_codigo` desligada e de enquanto a fiação (L1-7) não existe.
 */
val LocalCriarValidacaoDoCodigo = staticCompositionLocalOf<(@Composable (turno: ItemTurno) -> ValidacaoDoCodigoViewModel)?> { null }

private const val PASSO_DA_ESPERA_MS = 30_000L

/** Como o iOS (`podeFazerCheckout`: `checkin != .naoFeito`): o check-in já feito, ou guardado na fila, libera o check-out. */
internal fun checkinFeitoOuNaFila(turno: ItemTurno, estado: EstadoCheckin): Boolean =
    estado.comprovante != null || turno.comprovante != null || estado.status == StatusCheckin.NA_FILA

/**
 * O check-out do turno (L1-4). Aparece com o check-in feito e o check-out ainda não, do início do turno até 60 min
 * depois do fim; feito, só diz que foi registrado. O toque pede confirmação, porque o check-out não tem volta; o
 * "tentar de novo" depois de um erro não pergunta outra vez. Com a tela aberta antes do início, [esperar] segura até a
 * hora e o botão aparece sozinho. O botão é o primário só quando [destaque] (nenhum outro laranja no cartão); enquanto o
 * check-out é registrado, fica no lugar, desligado, sem indicador girando. O erro vem logo acima do botão.
 */
@Composable
internal fun SecaoDeCheckout(
    turno: ItemTurno,
    viewModel: CheckinViewModel,
    relogio: () -> Instant,
    esperar: suspend (milissegundos: Long) -> Unit,
    destaque: Boolean = true,
) {
    val estadoDoAparelho by viewModel.estado.collectAsStateWithLifecycle()
    val estado = estadoDoAparelho.comOServidor(turno)
    val feito = turno.checkoutEm != null || estado.checkout == StatusCheckout.FEITO
    val checkinFeito = checkinFeitoOuNaFila(turno, estado)
    var comecou by remember(turno.inicio) { mutableStateOf(!relogio().isBefore(turno.inicio)) }
    LaunchedEffect(turno.inicio) {
        // Em passos curtos, relendo o relógio: a espera não conta o tempo com o aparelho dormindo, e uma só, até o início,
        // deixaria o botão escondido depois da hora.
        while (relogio().isBefore(turno.inicio)) {
            esperar(Duration.between(relogio(), turno.inicio).toMillis().coerceIn(1, PASSO_DA_ESPERA_MS))
        }
        comecou = true
    }
    // Quem bloqueou o celular e voltou depois do início vê o botão na hora, sem esperar o passo terminar.
    LifecycleResumeEffect(turno.inicio) {
        if (!relogio().isBefore(turno.inicio)) comecou = true
        onPauseOrDispose { }
    }
    var confirmando by rememberSaveable(turno.turnoId) { mutableStateOf(false) }

    estado.dialogoDefensivoCheckout?.let { dialogo ->
        DialogoDefensivoCheckout(
            dialogo = dialogo,
            aoTentarDeNovo = { viewModel.fazerCheckout(turno.localDoTurno) },
            aoConfirmarSemLocalizacao = { viewModel.prosseguirCheckoutSemLocalizacao() },
            aoDispensar = { viewModel.dispensarDialogoDefensivoCheckout() },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
        when {
            feito -> Text(
                text = (turno.checkoutEm ?: estado.checkoutEm)?.let { TextosCheckoutECodigo.checkoutRegistrado(it, turno.checkoutDistanciaM.takeUnless { turno.semEndereco }) }
                    ?: TextosCheckoutECodigo.CHECKOUT_FEITO,
                style = FrilaTipo.corpo,
                color = FrilaTema.cores.tinta,
            )
            estado.checkout == StatusCheckout.REGISTRANDO -> BotaoDeAcaoDoTurno(
                texto = TextosCheckoutECodigo.CHECKOUT_REGISTRANDO,
                aoClicar = {},
                destaque = destaque,
                habilitado = false,
            )
            estado.checkout == StatusCheckout.NA_FILA -> Text(
                estado.checkoutNaFila?.let(TextosDaFilaDePresenca::checkoutNaFila) ?: TextosCheckoutECodigo.CHECKOUT_REGISTRANDO,
                style = FrilaTipo.corpo,
                color = FrilaTema.cores.tinta,
            )
            comecou && RegraDePresenca.podeFazerCheckout(
                checkinFeito, checkoutFeito = false, inicio = turno.inicio, fim = turno.fim, agora = relogio(),
            ) -> {
                val comErro = estado.checkout == StatusCheckout.ERRO
                if (comErro) {
                    MensagemDeAcao(texto = estado.mensagemErroCheckout ?: TextosCheckoutECodigo.CHECKOUT_ERRO_PADRAO)
                }
                estado.avisoCheckout?.let { MensagemDeAcao(texto = it) }
                BotaoDeAcaoDoTurno(
                    texto = if (comErro) TextosCheckoutECodigo.BOTAO_CHECKOUT_TENTAR_DE_NOVO else TextosCheckoutECodigo.BOTAO_CHECKOUT,
                    aoClicar = { if (comErro) viewModel.fazerCheckout(turno.localDoTurno) else confirmando = true },
                    destaque = destaque,
                )
                if (confirmando) {
                    DialogoConfirmarCheckout(
                        aoConfirmar = {
                            confirmando = false
                            viewModel.fazerCheckout(turno.localDoTurno)
                        },
                        aoVoltar = { confirmando = false },
                    )
                }
            }
            // Fora do prazo do botão não dá para repetir, mas a pessoa precisa saber que a saída foi recusada.
            else -> {
                if (estado.checkout == StatusCheckout.ERRO) {
                    MensagemDeAcao(texto = estado.mensagemErroCheckout ?: TextosCheckoutECodigo.CHECKOUT_ERRO_PADRAO)
                }
                estado.avisoCheckout?.let { MensagemDeAcao(texto = it) }
            }
        }
    }
}

@Composable
private fun DialogoConfirmarCheckout(aoConfirmar: () -> Unit, aoVoltar: () -> Unit) {
    AlertDialog(
        onDismissRequest = aoVoltar,
        title = { Text(TextosCheckoutECodigo.CONFIRMAR_CHECKOUT_TITULO, modifier = Modifier.semantics { heading() }) },
        text = { Text(TextosCheckoutECodigo.CONFIRMAR_CHECKOUT_MENSAGEM, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta) },
        confirmButton = { BotaoSecundario(texto = TextosCheckoutECodigo.CONFIRMAR_CHECKOUT, aoClicar = aoConfirmar) },
        dismissButton = { LinkFrila(texto = TextosCheckoutECodigo.CONFIRMAR_CHECKOUT_VOLTAR, aoClicar = aoVoltar) },
    )
}

@Composable
private fun DialogoDefensivoCheckout(
    dialogo: DialogoDefensivoLocalizacao,
    aoTentarDeNovo: () -> Unit,
    aoConfirmarSemLocalizacao: () -> Unit,
    aoDispensar: () -> Unit,
) {
    val texto = when (dialogo) {
        DialogoDefensivoLocalizacao.PERMISSAO_NEGADA -> TextosCheckoutECodigo.CHECKOUT_SEM_GPS_PERMISSAO
        DialogoDefensivoLocalizacao.GPS_DESLIGADO -> TextosCheckoutECodigo.CHECKOUT_SEM_GPS_DESLIGADO
        DialogoDefensivoLocalizacao.SEM_SINAL -> TextosCheckoutECodigo.CHECKOUT_SEM_GPS_SEM_SINAL
        DialogoDefensivoLocalizacao.LEITURA_IMPRECISA,
        DialogoDefensivoLocalizacao.LONGE_DO_LOCAL -> TextosCheckoutECodigo.CHECKOUT_SEM_GPS_IMPRECISA
    }
    AlertDialog(
        onDismissRequest = aoDispensar,
        title = { Text(TextosCheckoutECodigo.CHECKOUT_SEM_GPS_TITULO, modifier = Modifier.semantics { heading() }) },
        text = { Text(texto, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta) },
        confirmButton = {
            BotoesDoDialogo {
                BotaoPrimario(
                    texto = TextosCheckoutECodigo.BOTAO_CHECKOUT_TENTAR_GPS_DE_NOVO,
                    aoClicar = aoTentarDeNovo,
                    modifier = Modifier.fillMaxWidth(),
                )
                BotaoSecundario(
                    texto = TextosCheckoutECodigo.BOTAO_CHECKOUT_SEM_LOCALIZACAO,
                    aoClicar = aoConfirmarSemLocalizacao,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    )
}

/**
 * Digitar o código da casa, com o check-in manual pendente (L1-4). Só aparece se a tela recebeu
 * [LocalCriarValidacaoDoCodigo]. O resultado (código errado, longe do local, bloqueio) vem escrito logo acima do botão,
 * e o botão é o primário do cartão: confirmar o código é o que fecha a presença.
 */
@Composable
internal fun CampoDoCodigo(turno: ItemTurno) {
    val criar = LocalCriarValidacaoDoCodigo.current ?: return
    val viewModel = criar(turno)
    val resultadoDaqui by viewModel.estado.collectAsStateWithLifecycle()
    val emOutroCartao by viewModel.emOutroCartao.collectAsStateWithLifecycle()
    // Com o código em conferência noutro cartão do turno, este espera: cada envio conta uma tentativa.
    val resultado = if (emOutroCartao) ResultadoDaValidacao.Enviando else resultadoDaqui
    var texto by rememberSaveable(turno.turnoId) { mutableStateOf("") }
    val enviando = resultado == ResultadoDaValidacao.Enviando
    val comErro = resultado == ResultadoDaValidacao.Invalido || resultado == ResultadoDaValidacao.FormatoInvalido
    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
        Text(TextosCheckoutECodigo.CODIGO_EXPLICACAO, style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave)
        CaixasDeCodigo(
            codigo = texto,
            aoMudar = { novo -> texto = novo.filter { it in '0'..'9' }.take(6) },
            modifier = Modifier.testTag("campo-do-codigo"),
            comErro = comErro,
            habilitado = !enviando,
            rotulo = TextosCheckoutECodigo.CODIGO_ROTULO,
        )
        textoDoResultado(resultado)?.let { mensagem ->
            MensagemJuntoAoBotao(texto = mensagem)
        }
        BotaoPrimario(
            texto = TextosCheckoutECodigo.BOTAO_CONFIRMAR_CODIGO,
            aoClicar = { viewModel.validar(texto, turno.localDoTurno) },
            modifier = Modifier.fillMaxWidth(),
            habilitado = !enviando && RegraDePresenca.formatoDoCodigoValido(texto),
            carregando = enviando,
        )
    }
}

internal fun textoDoResultado(resultado: ResultadoDaValidacao): String? = when (resultado) {
    ResultadoDaValidacao.Aguardando -> null
    ResultadoDaValidacao.Enviando -> TextosCheckoutECodigo.CODIGO_ENVIANDO
    ResultadoDaValidacao.ForaDoRaio -> TextosCheckoutECodigo.CODIGO_FORA_DO_RAIO
    is ResultadoDaValidacao.ChegueMaisPerto -> TextosCheckoutECodigo.CODIGO_CHEGUE_MAIS_PERTO.format(resultado.distanciaMetros)
    ResultadoDaValidacao.SemLocalizacao -> TextosCheckoutECodigo.CODIGO_SEM_LOCALIZACAO
    ResultadoDaValidacao.FormatoInvalido -> TextosCheckoutECodigo.CODIGO_FORMATO_INVALIDO
    is ResultadoDaValidacao.Verificado -> TextosCheckoutECodigo.CODIGO_VERIFICADO
    ResultadoDaValidacao.JaVerificado -> TextosCheckoutECodigo.CODIGO_JA_VERIFICADO
    ResultadoDaValidacao.Invalido -> TextosCheckoutECodigo.CODIGO_INVALIDO
    is ResultadoDaValidacao.Bloqueado -> when (resultado.bloqueio) {
        BloqueioDoCodigo.TEMPORARIO -> TextosCheckoutECodigo.CODIGO_BLOQUEADO_TEMPORARIO
        BloqueioDoCodigo.ENCERRADO -> TextosCheckoutECodigo.CODIGO_BLOQUEADO_ENCERRADO
    }
    ResultadoDaValidacao.RecursoDesligado -> TextosCheckoutECodigo.CODIGO_RECURSO_DESLIGADO
    ResultadoDaValidacao.RespostaPerdida -> TextosCheckoutECodigo.CODIGO_RESPOSTA_PERDIDA
    ResultadoDaValidacao.SemSessao -> PedidoDaSessao.SEM_SESSAO
    ResultadoDaValidacao.Falhou -> TextosCheckoutECodigo.CODIGO_FALHOU
}
