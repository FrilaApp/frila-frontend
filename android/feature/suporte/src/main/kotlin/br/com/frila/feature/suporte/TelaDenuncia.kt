package br.com.frila.feature.suporte

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import br.com.frila.core.designsystem.componentes.AcaoDiscreta
import br.com.frila.core.designsystem.componentes.AvisoFrila
import br.com.frila.core.designsystem.componentes.BotaoPrimario
import br.com.frila.core.designsystem.componentes.BotaoSecundario
import br.com.frila.core.designsystem.componentes.CampoDeTexto
import br.com.frila.core.designsystem.componentes.CanaisDoLigue180
import br.com.frila.core.designsystem.componentes.CartaoFrila
import br.com.frila.core.designsystem.componentes.FrilaBarraDeTopo
import br.com.frila.core.designsystem.componentes.FrilaGrupoDeLinhas
import br.com.frila.core.designsystem.componentes.FrilaLinhaDeOpcao
import br.com.frila.core.designsystem.componentes.MensagemJuntoAoBotao
import br.com.frila.core.designsystem.componentes.RodapeAncorado
import br.com.frila.core.designsystem.componentes.TituloDaTela
import br.com.frila.core.designsystem.componentes.TomAviso
import br.com.frila.core.designsystem.tema.FrilaEspacamento
import br.com.frila.core.designsystem.tema.FrilaMetricas
import br.com.frila.core.designsystem.tema.FrilaTema
import br.com.frila.core.designsystem.tema.FrilaTipo
import br.com.frila.core.dominio.modelo.ConteudoDenunciado
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.PapelDeQuemAvisa
import br.com.frila.core.dominio.modelo.PareceMenor
import br.com.frila.core.dominio.modelo.RepresentacaoDeQuemAvisa
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.ProtocoloDto

/** Liga o [DenunciaViewModel] ao [ConteudoDenuncia]. */
@Composable
fun TelaDenuncia(
    viewModel: DenunciaViewModel,
    aoFechar: () -> Unit,
    aoLigar: (numero: String) -> Unit,
    modifier: Modifier = Modifier,
    alvoTipo: TipoDeAlvo = TipoDeAlvo.PROFISSIONAL,
) {
    val estado by viewModel.estado.collectAsState()
    LaunchedEffect(viewModel) { viewModel.acompanharRecursos() }
    ConteudoDenuncia(
        estado = estado,
        associadaAoTurno = viewModel.associadaAoTurno,
        associadaAChamada = viewModel.associadaAChamada,
        podeDenunciarFoto = viewModel.podeDenunciarFoto,
        aoMarcarSobreAFoto = viewModel::marcarSobreAFoto,
        aoEscolherMotivo = viewModel::escolherMotivo,
        aoEditarRelato = viewModel::editarRelato,
        aoEnviar = { viewModel.enviarDenuncia() },
        aoResponder = viewModel::responder,
        aoAbrirBloqueio = viewModel::abrirDialogoBloqueio,
        aoCancelarBloqueio = viewModel::cancelarBloqueio,
        aoConfirmarBloqueio = { viewModel.confirmarBloqueio() },
        aoFechar = aoFechar,
        aoLigar = aoLigar,
        modifier = modifier,
        alvoTipo = viewModel.alvoTipo,
    )
}

/**
 * Denúncia e bloqueio (RF26, UC17, paridade com `AcoesDeSeguranca.swift`). Os atalhos 190/180
 * ficam sempre à vista, também depois do envio, e não esperam a resposta da denúncia (diretriz 1.2 da App Store).
 *
 * Tela de risco e suporte: sem vermelho e com um único laranja, o "Enviar denúncia" (ou o "Concluir") no rodapé
 * ancorado, com o erro do envio logo acima. Bloquear é ação discreta no fim, atrás de uma confirmação.
 */
@Composable
fun ConteudoDenuncia(
    estado: EstadoDenuncia,
    associadaAoTurno: Boolean,
    associadaAChamada: Boolean,
    /** Só com o `foto_id` do perfil a tela oferece denunciar a foto (como o iOS). */
    podeDenunciarFoto: Boolean = false,
    aoMarcarSobreAFoto: (Boolean) -> Unit = {},
    aoEscolherMotivo: (MotivoDenuncia) -> Unit,
    aoEditarRelato: (String) -> Unit,
    aoEnviar: () -> Unit,
    aoAbrirBloqueio: () -> Unit,
    aoCancelarBloqueio: () -> Unit,
    aoConfirmarBloqueio: () -> Unit,
    aoFechar: () -> Unit,
    aoLigar: (numero: String) -> Unit,
    modifier: Modifier = Modifier,
    alvoTipo: TipoDeAlvo = TipoDeAlvo.PROFISSIONAL,
    aoResponder: ((RespostasUrgentes) -> RespostasUrgentes) -> Unit = {},
) {
    ProtegerNosRecentes()
    val protocolo = estado.protocolo
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = FrilaTema.cores.fundo,
        topBar = { FrilaBarraDeTopo(aoVoltar = aoFechar) },
        bottomBar = {
            RodapeAncorado {
                if (protocolo != null) {
                    BotaoPrimario(
                        texto = TextosSuporte.CONCLUIR,
                        aoClicar = aoFechar,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    // O botão nasce desligado: a frase diz por quê, como em cancelar turno.
                    if (estado.motivo == null && estado.erroDenuncia == null && !estado.respostaPerdidaDenuncia && !estado.mudouDepoisDeDuvidaDenuncia) {
                        MensagemJuntoAoBotao(texto = TextosSuporte.MOTIVO_OBRIGATORIO)
                    }
                    if (estado.respostaPerdidaDenuncia) {
                        AvisoFrila(
                            tom = TomAviso.ALERTA,
                            titulo = TextosSuporte.DUVIDA_TITULO,
                            mensagem = TextosSuporte.DUVIDA_DENUNCIA,
                        )
                    } else if (estado.mudouDepoisDeDuvidaDenuncia) {
                        AvisoFrila(
                            tom = TomAviso.ALERTA,
                            titulo = TextosSuporte.DUVIDA_DENUNCIA_MUDOU_TITULO,
                            mensagem = TextosSuporte.DUVIDA_DENUNCIA_MUDOU,
                        )
                    }
                    val falta = TextosDenunciaUrgente.FALTAM_TITULO.takeIf { estado.faltam.isNotEmpty() }
                    (estado.erroDenuncia ?: falta)?.let { mensagem ->
                        MensagemJuntoAoBotao(
                            texto = mensagem,
                            modifier = Modifier.semantics {
                                error(mensagem)
                                liveRegion = LiveRegionMode.Assertive
                            },
                        )
                    }
                    BotaoPrimario(
                        texto = if (estado.enviando) TextosSuporte.ENVIANDO else TextosSuporte.ENVIAR,
                        aoClicar = aoEnviar,
                        habilitado = estado.podeEnviar,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
    ) { preenchimento ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(preenchimento)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FrilaEspacamento.grupo)
                .padding(top = FrilaEspacamento.item, bottom = FrilaEspacamento.grupo),
            verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.grupo),
        ) {
            TituloDaTela(TextosSuporte.TITULO)
            Emergencia(aoLigar)

            if (protocolo != null) {
                DenunciaEnviada(protocolo = protocolo, frasesDaUrgente = estado.frasesDaUrgente, equipeAvisada = estado.equipeAvisada)
            } else {
                FormularioDenuncia(
                    estado = estado,
                    associadaAoTurno = associadaAoTurno,
                    associadaAChamada = associadaAChamada,
                    podeDenunciarFoto = podeDenunciarFoto,
                    aoMarcarSobreAFoto = aoMarcarSobreAFoto,
                    aoEscolherMotivo = aoEscolherMotivo,
                    aoEditarRelato = aoEditarRelato,
                    aoResponder = aoResponder,
                )
            }

            SecaoBloqueio(estado = estado, aoAbrir = aoAbrirBloqueio)
        }
    }

    if (estado.dialogoBloqueioAberto) {
        DialogoDeConfirmacao(
            titulo = TextosSuporte.BLOQUEIO_TITULO,
            mensagem = TextosSuporte.efeitoBloqueio(alvoTipo, estado.regraNoDialogo),
            comRegraDoBloqueio = estado.regraNoDialogo,
            textoConfirmar = TextosSuporte.BLOQUEIO_CONFIRMAR,
            aoConfirmar = aoConfirmarBloqueio,
            textoCancelar = TextosSuporte.CANCELAR,
            aoCancelar = aoCancelarBloqueio,
        )
    }
}

@Composable
private fun Emergencia(aoLigar: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
        AvisoFrila(tom = TomAviso.INFORMATIVO, mensagem = TextosSuporte.EMERGENCIA)
        AvisoFrila(tom = TomAviso.INFORMATIVO, mensagem = TextosSuporte.VIOLENCIA_CONTRA_A_MULHER)
        BotaoSecundario(
            texto = TextosSuporte.LIGAR_190,
            aoClicar = { aoLigar("190") },
            modifier = Modifier.fillMaxWidth(),
        )
        BotaoSecundario(
            texto = TextosSuporte.LIGAR_180,
            aoClicar = { aoLigar("180") },
            modifier = Modifier.fillMaxWidth(),
        )
        CanaisDoLigue180()
    }
}

@Composable
private fun FormularioDenuncia(
    estado: EstadoDenuncia,
    associadaAoTurno: Boolean,
    associadaAChamada: Boolean,
    podeDenunciarFoto: Boolean,
    aoMarcarSobreAFoto: (Boolean) -> Unit,
    aoEscolherMotivo: (MotivoDenuncia) -> Unit,
    aoEditarRelato: (String) -> Unit,
    aoResponder: ((RespostasUrgentes) -> RespostasUrgentes) -> Unit,
) {
    val motivoUrgente = estado.motivo?.takeIf { it.urgente && estado.urgente != null }
    // Chegando com a tela aberta, os dois motivos e as perguntas deles vão depois de tudo, sem deslocar o campo em uso.
    val tardios = estado.urgente?.noFim == true
    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.grupo)) {
        FrilaGrupoDeLinhas(titulo = TextosSuporte.SECAO_MOTIVO) {
            val motivos = if (tardios) MotivoDenuncia.COMUNS else estado.urgente?.let { MotivoDenuncia.URGENTES + MotivoDenuncia.COMUNS } ?: MotivoDenuncia.COMUNS
            motivos.forEach { motivo ->
                linha { LinhaDoMotivo(estado, motivo, aoEscolherMotivo) }
            }
        }

        if (motivoUrgente != null && !tardios) {
            PerguntasDaUrgente(estado = estado, motivo = motivoUrgente, aoResponder = aoResponder)
        }

        CampoDeTexto(
            valor = estado.relato,
            aoMudar = aoEditarRelato,
            rotulo = TextosSuporte.SECAO_RELATO,
            habilitado = !estado.enviando,
            umaLinha = false,
            linhasMinimas = 4,
            apoio = if (estado.relatoValido) TextosSuporte.RELATO_VALIDO else TextosSuporte.RELATO_DICA,
        )

        if (!tardios && motivoUrgente != null && estado.respostas.conteudo == ConteudoDenunciado.RECADO_CHAMADA) {
            Text(TextosDenunciaUrgente.POUCA_GENTE, style = FrilaTipo.nome, color = FrilaTema.cores.tinta)
        }

        if (podeDenunciarFoto && motivoUrgente == null) {
            InterruptorSobreAFoto(ligado = estado.sobreAFoto, editavel = !estado.enviando, aoMudar = aoMarcarSobreAFoto)
            if (estado.sobreAFoto && estado.urgente != null) {
                PerguntaDaIdade(estado = estado, aoResponder = aoResponder)
            }
        }

        if (associadaAoTurno || associadaAChamada) {
            Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto)) {
                if (associadaAoTurno) {
                    Text(TextosSuporte.ASSOCIADA_AO_TURNO, style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave)
                }
                if (associadaAChamada) {
                    Text(TextosSuporte.ASSOCIADA_A_CHAMADA, style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave)
                }
            }
        }
        if (tardios) {
            FrilaGrupoDeLinhas {
                MotivoDenuncia.URGENTES.forEach { motivo -> linha { LinhaDoMotivo(estado, motivo, aoEscolherMotivo) } }
            }
            if (motivoUrgente != null) {
                PerguntasDaUrgente(estado = estado, motivo = motivoUrgente, aoResponder = aoResponder)
                if (estado.respostas.conteudo == ConteudoDenunciado.RECADO_CHAMADA) {
                    Text(TextosDenunciaUrgente.POUCA_GENTE, style = FrilaTipo.nome, color = FrilaTema.cores.tinta)
                }
            }
        }
    }
}

@Composable
private fun LinhaDoMotivo(estado: EstadoDenuncia, motivo: MotivoDenuncia, aoEscolher: (MotivoDenuncia) -> Unit) {
    FrilaLinhaDeOpcao(
        titulo = TextosSuporte.nome(motivo),
        marcada = estado.motivo == motivo,
        aoClicar = { aoEscolher(motivo) },
        habilitada = !estado.enviando,
    )
}

@Composable
private fun PerguntasDaUrgente(
    estado: EstadoDenuncia,
    motivo: MotivoDenuncia,
    aoResponder: ((RespostasUrgentes) -> RespostasUrgentes) -> Unit,
) {
    val perguntas = estado.urgente ?: return
    val respostas = estado.respostas
    val intimo = motivo == MotivoDenuncia.CONTEUDO_INTIMO
    val editavel = !estado.enviando
    fun erro(falta: FaltaNaUrgente, texto: String) = texto.takeIf { falta in estado.faltam }

    GrupoDeOpcoes(
        titulo = TextosDenunciaUrgente.O_QUE,
        opcoes = perguntas.opcoes,
        rotulo = TextosDenunciaUrgente::conteudo,
        marcada = respostas.conteudo,
        editavel = editavel,
        erro = erro(FaltaNaUrgente.CONTEUDO, TextosDenunciaUrgente.FALTA_CONTEUDO),
        aoEscolher = { escolha -> aoResponder { it.copy(conteudo = escolha) } },
    )
    GrupoDeOpcoes(
        titulo = if (intimo) TextosDenunciaUrgente.QUEM_E else TextosDenunciaUrgente.SOBRE_VOCE,
        opcoes = PapelDeQuemAvisa.entries,
        rotulo = if (intimo) TextosDenunciaUrgente::papelNoIntimo else TextosDenunciaUrgente::papelNaViolencia,
        marcada = respostas.papel(motivo),
        editavel = editavel,
        erro = erro(FaltaNaUrgente.PAPEL, TextosDenunciaUrgente.FALTA_PAPEL),
        aoEscolher = { escolha ->
            aoResponder { if (intimo) it.copy(papelNoIntimo = escolha) else it.copy(papelNaViolencia = escolha) }
        },
    )
    if (respostas.papel(motivo) == PapelDeQuemAvisa.REPRESENTANTE) {
        GrupoDeOpcoes(
            titulo = TextosDenunciaUrgente.COMO_REPRESENTA,
            opcoes = RepresentacaoDeQuemAvisa.entries,
            rotulo = TextosDenunciaUrgente::representacao,
            marcada = respostas.representacao(motivo),
            editavel = editavel,
            erro = erro(FaltaNaUrgente.REPRESENTACAO, TextosDenunciaUrgente.FALTA_REPRESENTACAO),
            aoEscolher = { escolha ->
                aoResponder { if (intimo) it.copy(representacaoNoIntimo = escolha) else it.copy(representacaoNaViolencia = escolha) }
            },
        )
    }
    PerguntaDaIdade(estado = estado, aoResponder = aoResponder)
}

@Composable
private fun PerguntaDaIdade(estado: EstadoDenuncia, aoResponder: ((RespostasUrgentes) -> RespostasUrgentes) -> Unit) {
    GrupoDeOpcoes(
        titulo = TextosDenunciaUrgente.IDADE,
        opcoes = PareceMenor.entries,
        rotulo = TextosDenunciaUrgente::idade,
        marcada = estado.respostas.pareceMenor,
        editavel = !estado.enviando,
        ajuda = TextosDenunciaUrgente.AJUDA_DA_IDADE,
        aoEscolher = { escolha -> aoResponder { it.copy(pareceMenor = escolha) } },
    )
}

@Composable
private fun <T> GrupoDeOpcoes(
    titulo: String,
    opcoes: List<T>,
    rotulo: (T) -> String,
    marcada: T?,
    editavel: Boolean,
    aoEscolher: (T) -> Unit,
    ajuda: String? = null,
    erro: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto)) {
        // A pergunta vai fora do título de seção do grupo, para sair por inteiro e sem caixa alta.
        Text(titulo, style = FrilaTipo.nome, color = FrilaTema.cores.tinta, modifier = Modifier.semantics { heading() })
        ajuda?.let { Text(it, style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave) }
        FrilaGrupoDeLinhas {
            opcoes.forEach { opcao ->
                linha {
                    FrilaLinhaDeOpcao(
                        titulo = rotulo(opcao),
                        marcada = marcada == opcao,
                        aoClicar = { aoEscolher(opcao) },
                        habilitada = editavel,
                    )
                }
            }
        }
        erro?.let { MensagemJuntoAoBotao(texto = it) }
    }
}

/** Como o `Toggle` do iOS (`AcoesDeSeguranca.swift`): o rótulo, a explicação e o interruptor numa linha só, lida como um interruptor. */
@Composable
private fun InterruptorSobreAFoto(ligado: Boolean, editavel: Boolean, aoMudar: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = FrilaMetricas.alvoMinimo)
            .toggleable(value = ligado, enabled = editavel, role = Role.Switch, onValueChange = aoMudar)
            .testTag("denuncia-sobre-a-foto"),
        horizontalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.junto)) {
            Text(TextosSuporte.SOBRE_A_FOTO, style = FrilaTipo.corpo, color = FrilaTema.cores.tinta)
            Text(TextosSuporte.SOBRE_A_FOTO_EXPLICACAO, style = FrilaTipo.apoio, color = FrilaTema.cores.tintaSuave)
        }
        Switch(checked = ligado, onCheckedChange = null, enabled = editavel)
    }
}

@Composable
private fun DenunciaEnviada(protocolo: ProtocoloDto, frasesDaUrgente: List<String>?, equipeAvisada: Boolean) {
    val cores = FrilaTema.cores
    CartaoFrila(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item)) {
            Text(
                text = TextosSuporte.ENVIADA,
                style = FrilaTipo.nome,
                color = cores.tinta,
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
            )
            if (frasesDaUrgente != null) {
                frasesDaUrgente.forEach { Text(text = it, style = FrilaTipo.corpo, color = cores.tinta) }
                return@Column
            }
            if (equipeAvisada) {
                Text(text = TextosDenunciaUrgente.A_EQUIPE_JA_SABE, style = FrilaTipo.corpo, color = cores.tinta)
            }
            Text(
                text = "${TextosSuporte.PROTOCOLO}: #${protocolo.protocoloCurto}",
                style = FrilaTipo.corpo,
                color = cores.tinta,
            )
            Text(
                text = "${TextosSuporte.PRAZO} ${formatarPrazo(protocolo.prazoRespostaAte)}",
                style = FrilaTipo.apoio,
                color = cores.tintaSuave,
            )
        }
    }
}

@Composable
private fun SecaoBloqueio(estado: EstadoDenuncia, aoAbrir: () -> Unit) {
    Column(
        modifier = Modifier.padding(top = FrilaEspacamento.item),
        verticalArrangement = Arrangement.spacedBy(FrilaEspacamento.item),
    ) {
        if (estado.respostaPerdidaBloqueio && !estado.bloqueado) {
            AvisoFrila(
                tom = TomAviso.ALERTA,
                titulo = TextosSuporte.DUVIDA_TITULO,
                mensagem = TextosSuporte.DUVIDA_BLOQUEIO,
            )
        }
        estado.erroBloqueio?.let { mensagem ->
            MensagemJuntoAoBotao(
                texto = mensagem,
                modifier = Modifier.semantics {
                    error(mensagem)
                    liveRegion = LiveRegionMode.Assertive
                },
            )
        }
        if (estado.bloqueado) {
            Text(
                text = TextosSuporte.BLOQUEADO,
                style = FrilaTipo.corpo,
                color = FrilaTema.cores.tinta,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else {
            AcaoDiscreta(
                texto = if (estado.bloqueando) TextosSuporte.BLOQUEANDO else TextosSuporte.BLOQUEAR,
                aoClicar = aoAbrir,
                habilitado = !estado.bloqueando,
            )
        }
    }
}
