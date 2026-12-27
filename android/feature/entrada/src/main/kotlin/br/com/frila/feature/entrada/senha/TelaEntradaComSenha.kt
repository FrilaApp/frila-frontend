package br.com.frila.feature.entrada.senha

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.ImeAction
import br.com.frila.core.rede.DocumentoLogin
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.frila.core.designsystem.abertura.RotuloDaMarca
import br.com.frila.core.designsystem.abertura.destinoDoRotuloDaAbertura
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.CampoDeTexto
import br.com.frila.core.designsystem.componentes.LinkFrila
import br.com.frila.core.designsystem.componentes.MensagemJuntoAoBotao
import br.com.frila.core.designsystem.componentes.RodapeAncorado
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.rede.ProvedorSocial
import br.com.frila.feature.entrada.SugestoesDeDominioDeEmail
import br.com.frila.feature.entrada.entrada.IlustracaoDeBoasVindas
import br.com.frila.feature.entrada.fraseComLinksLegais

private val ALTURA_DA_MARCA = 32.dp
private const val ERRO_EMAIL_INVALIDO = "Informe um e-mail válido."
private const val ERRO_SENHA_VAZIA = "Digite sua senha para entrar."

/**
 * Tela principal de entrada por e-mail e senha (acesso rotineiro sem novo OTP).
 * - Contas novas seguem por "Criar conta" (OTP único + definição de senha).
 * - Contas legadas OTP-only ou esquecimento de senha seguem por "Esqueci ou ainda não tenho senha"
 *   (fluxo recovery-only `create_user: false`).
 * - Contas de demonstração da Play Store seguem exclusivamente pelo botão de modo demonstração.
 */
@Composable
fun TelaEntradaComSenha(
    viewModel: EntradaComSenhaViewModel,
    aoAutenticar: () -> Unit,
    aoCriarConta: (String) -> Unit,
    aoRecuperarSenha: (String) -> Unit,
    aoEntrarDemonstracao: (String) -> Unit,
    modifier: Modifier = Modifier,
    aoExigirDesafioOtp: (String, String) -> Unit = { _, _ -> },
    aoExigirDesafioOtpComEspera: ((String, String, Int?) -> Unit)? = null,
    aoExigirDefinirSenha: () -> Unit = aoAutenticar,
    aoExigirDesafioDocumento: ((DesafioOtpPendente) -> Unit)? = null,
    aoAbrirLoginSocial: (String) -> Unit = {},
) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    var identificadorComFoco by remember { mutableStateOf(false) }
    val cores = FrilaTema.cores
    val erroEmail = estado.erro?.takeIf { it == ERRO_EMAIL_INVALIDO }
    val erroSenha = estado.erro?.takeIf { it == ERRO_SENHA_VAZIA }
    val erroDaAcao = estado.erro?.takeUnless { it == ERRO_EMAIL_INVALIDO || it == ERRO_SENHA_VAZIA }

    LaunchedEffect(estado.autenticado, estado.precisaDefinirSenha) {
        if (estado.autenticado) {
            if (estado.precisaDefinirSenha) {
                aoExigirDefinirSenha()
            } else {
                aoAutenticar()
            }
            viewModel.aoConsumirAutenticacao()
        }
    }

    LaunchedEffect(estado.desafioOtp) {
        estado.desafioOtp?.let { desafio ->
            val comEspera = aoExigirDesafioOtpComEspera
            if (desafio.chaveDocumento != null && aoExigirDesafioDocumento != null) {
                aoExigirDesafioDocumento(desafio)
            } else if (comEspera != null) {
                comEspera(desafio.email, desafio.desafioId, desafio.reenviarEmSegundos)
            } else {
                aoExigirDesafioOtp(desafio.email, desafio.desafioId)
            }
            viewModel.aoConsumirDesafioOtp()
        }
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.cancelarTentativaAtual(limparOAuth = false) }
    }

    // Conta de demonstração digitada (profissional ou contratante) segue para o modo demonstração, sem senha.
    val entrarDemonstracao = {
        viewModel.cancelarTentativaAtual()
        aoEntrarDemonstracao(viewModel.emailDaDemonstracao())
    }
    val entrar: () -> Unit = {
        if (viewModel.digitouContaDeDemonstracao()) {
            entrarDemonstracao()
        } else {
            viewModel.entrar()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = cores.fundo,
        bottomBar = {
            RodapeAncorado {
                Text(
                    text = fraseComLinksLegais(
                        antes = "Ao continuar, você aceita os ",
                        termos = "Termos de Uso",
                        conector = " e a ",
                        privacidade = "Política de Privacidade",
                        depois = ".",
                    ),
                    style = FrilaTipo.legenda,
                    color = cores.tintaSuave,
                    modifier = Modifier.fillMaxWidth(),
                )
                erroDaAcao?.let { mensagem ->
                    MensagemJuntoAoBotao(
                        texto = mensagem,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
                BotaoPrimario(
                    texto = if (estado.carregando) "Entrando…" else "Entrar",
                    aoClicar = entrar,
                    habilitado = !estado.carregando,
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
            RotuloDaMarca(
                modifier = Modifier
                    .height(ALTURA_DA_MARCA)
                    .destinoDoRotuloDaAbertura(),
            )

            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto)) {
                IlustracaoDeBoasVindas()
                Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                    TituloDaTela("Entrar com senha")
                    Text(
                        text = if (estado.loginDocumentoAtivo) "Entre com CPF/CNPJ ou e-mail e senha." else "Entre com seu e-mail e senha.",
                        style = FrilaTipo.apoio,
                        color = cores.tintaSuave,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.bloco)) {
                CampoDeTexto(
                    valor = estado.email,
                    aoMudar = viewModel::aoMudarEmail,
                    rotulo = if (estado.loginDocumentoAtivo) DocumentoLogin.ROTULO else "E-mail",
                    dica = if (estado.loginDocumentoAtivo) DocumentoLogin.ROTULO else null,
                    visualTransformation = if (estado.loginDocumentoAtivo && !identificadorComFoco) DocumentoVisualTransformation else VisualTransformation.None,
                    erro = erroEmail,
                    habilitado = !estado.carregando,
                    keyboardOptions = KeyboardOptions(keyboardType = if (estado.loginDocumentoAtivo) KeyboardType.Text else KeyboardType.Email, imeAction = ImeAction.Next),
                    modifier = Modifier.onFocusChanged { identificadorComFoco = it.isFocused }.semantics {
                        contentType = ContentType.Username
                        if (erroEmail != null) liveRegion = LiveRegionMode.Assertive
                    },
                )

                SugestoesDeDominioDeEmail(
                    email = estado.email,
                    aoEscolher = viewModel::aoMudarEmail,
                    habilitado = !estado.carregando,
                )

                if (estado.loginDocumentoAtivo) {
                    Text(DocumentoLogin.AVISO_EMAIL, style = FrilaTipo.apoio, color = cores.tintaSuave)
                }

                CampoDeSenhaComRevelacaoBreve(
                    valor = estado.senha,
                    aoMudar = viewModel::aoMudarSenha,
                    rotulo = "Senha",
                    erro = erroSenha,
                    habilitado = !estado.carregando,
                    ocultarAoEnviar = estado.carregando,
                    revelacaoBreve = false,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(onDone = { entrar() }),
                    modifier = Modifier.semantics {
                        contentType = ContentType.Password
                        if (erroSenha != null) liveRegion = LiveRegionMode.Assertive
                    },
                )

                LinkFrila(
                    texto = "Esqueci minha senha",
                    aoClicar = {
                        viewModel.cancelarTentativaAtual()
                        aoRecuperarSenha(estado.email.trim().lowercase().let { if (estado.loginDocumentoAtivo && !it.contains("@")) "" else it })
                    },
                    habilitado = !estado.carregando,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
                BotaoSecundario(
                    texto = "Criar conta",
                    aoClicar = {
                        viewModel.cancelarTentativaAtual()
                        aoCriarConta(estado.email.trim().lowercase().let { if (estado.loginDocumentoAtivo && !it.contains("@")) "" else it })
                    },
                    habilitado = !estado.carregando,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (estado.mostrarLoginSocial) {
                    BotaoGoogleOficial(
                        texto = "Continuar com o Google",
                        aoClicar = {
                            viewModel.iniciarEntradaSocial(ProvedorSocial.GOOGLE, aoAbrirLoginSocial)
                        },
                        habilitado = !estado.carregando,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (estado.mostrarApple) {
                        BotaoAppleOficial(
                            texto = "Continuar com a Apple",
                            aoClicar = {
                                viewModel.iniciarEntradaSocial(ProvedorSocial.APPLE, aoAbrirLoginSocial)
                            },
                            habilitado = !estado.carregando,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Text(
                        text = if (estado.mostrarApple) {
                            "Se você usar o mesmo e-mail verificado da sua conta Frila, o acesso entra na mesma conta. Se escolher Ocultar Meu E-mail na Apple (Private Relay), pode criar uma conta separada."
                        } else {
                            "Se você usar o mesmo e-mail verificado da sua conta Frila, o acesso entra na mesma conta."
                        },
                        style = FrilaTipo.legenda,
                        color = cores.tintaSuave,
                    )
                }

                LinkFrila(
                    texto = "Entrar em modo demonstração",
                    aoClicar = entrarDemonstracao,
                    habilitado = !estado.carregando,
                )
            }

            Text(
                text = "Só para maiores de 18 anos",
                style = FrilaTipo.legenda,
                color = cores.tintaSuave,
            )
        }
    }
}
