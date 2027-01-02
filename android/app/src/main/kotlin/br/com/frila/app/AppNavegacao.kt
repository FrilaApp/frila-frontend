package br.com.frila.app

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import br.com.frila.app.falhas.GerenciadorConsentimentoCrashlytics
import br.com.frila.app.falhas.TelaConsentimentoCrashlytics
import br.com.frila.app.seguranca.CoordenadorDeLogout
import br.com.frila.core.dominio.regra.AtualizacaoAutomatica
import br.com.frila.core.dominio.regra.ListaAtualizavel
import br.com.frila.core.designsystem.componentes.AvisoFrila
import br.com.frila.core.designsystem.componentes.TomAviso
import br.com.frila.core.dominio.modelo.PapelMembro
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.MonitorDeConectividade
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.StatusConectividade
import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.chamadas.casa.PerfilPublicoViewModel
import br.com.frila.feature.chamadas.casa.TelaPerfilPublico
import br.com.frila.feature.conta.ExclusaoDeContaViewModel
import br.com.frila.feature.conta.ContaSuspensaViewModel
import br.com.frila.feature.conta.ContestarDespachoViewModel
import br.com.frila.feature.conta.TelaContaSuspensaComContestacao
import br.com.frila.feature.conta.TelaContestarDespacho
import br.com.frila.feature.conta.TextosContestarDespacho
import br.com.frila.feature.conta.TelaContaExcluida
import br.com.frila.feature.conta.TelaExclusaoDeConta
import br.com.frila.feature.entrada.cadastro.CadastroViewModel
import br.com.frila.feature.entrada.cadastro.PerfilDaConta
import br.com.frila.feature.entrada.cadastro.TelaCadastro
import br.com.frila.feature.entrada.codigo.CodigoViewModel
import br.com.frila.feature.entrada.codigo.ModoCodigo
import br.com.frila.feature.entrada.codigo.TelaCodigo
import br.com.frila.feature.entrada.criar.CriarContaViewModel
import br.com.frila.feature.entrada.criar.TelaCriarConta
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.TelaEntrada
import br.com.frila.feature.entrada.recuperacao.RecuperacaoSenhaViewModel
import br.com.frila.feature.entrada.recuperacao.TelaRecuperacaoSenha
import br.com.frila.feature.entrada.senha.DefinirSenhaViewModel
import br.com.frila.feature.entrada.senha.EntradaComSenhaViewModel
import br.com.frila.feature.entrada.senha.TelaDefinirSenha
import br.com.frila.feature.entrada.senha.TelaEntradaComSenha
import br.com.frila.feature.vagas.candidatos.CandidatosDaVagaViewModel
import br.com.frila.feature.vagas.candidatos.TelaCandidatosDaVaga
import br.com.frila.feature.vagas.candidaturas.DestinoDaCandidatura
import br.com.frila.feature.vagas.candidaturas.ItemCandidatura
import br.com.frila.feature.vagas.candidaturas.MinhasCandidaturasViewModel
import br.com.frila.feature.vagas.candidaturas.RetirarCandidaturaViewModel
import br.com.frila.feature.vagas.candidaturas.TelaMinhasCandidaturas
import br.com.frila.feature.vagas.candidaturas.TelaRetirarCandidatura
import br.com.frila.feature.vagas.candidaturas.TextosCandidaturas
import br.com.frila.feature.vagas.detalhe.AberturaDeVagaViewModel
import br.com.frila.feature.vagas.detalhe.DetalheVagaViewModel
import br.com.frila.feature.vagas.detalhe.MotivoIndisponibilidadeVaga
import br.com.frila.feature.vagas.detalhe.ModoPreenchimentoVaga
import br.com.frila.feature.vagas.detalhe.MotivoDaVagaPerdida
import br.com.frila.feature.vagas.detalhe.TelaAberturaDeVaga
import br.com.frila.feature.vagas.detalhe.TelaDetalheVaga
import br.com.frila.feature.vagas.detalhe.TelaTurnoConfirmado
import br.com.frila.feature.vagas.detalhe.TelaConflitoHorario
import br.com.frila.feature.vagas.detalhe.TelaFuncaoIncompativel
import br.com.frila.feature.vagas.detalhe.TextosVagaIndisponivel
import br.com.frila.feature.vagas.detalhe.paraVagaAberta
import br.com.frila.feature.vagas.detalhe.TelaVagaIndisponivel
import br.com.frila.feature.vagas.detalhe.TelaVagaPerdida
import br.com.frila.feature.turnos.contratante.TelaAvaliacaoDoContratante
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.feature.vagas.feed.StatusFeed
import br.com.frila.feature.vagas.feed.TelaFeedVagas
import br.com.frila.feature.vagas.escala.TextosEscala
import br.com.frila.feature.vagas.painel.CancelarVagaViewModel
import br.com.frila.feature.vagas.painel.ItemMinhaVaga
import br.com.frila.feature.vagas.painel.ListaMinhasVagas
import br.com.frila.feature.vagas.painel.DadosCopiadosDaVaga
import br.com.frila.feature.vagas.painel.MinhasVagasViewModel
import br.com.frila.feature.vagas.painel.RepublicarPosicoesRestantesViewModel
import br.com.frila.feature.vagas.painel.RepublicarVagaViewModel
import br.com.frila.feature.vagas.painel.TelaCancelarVaga
import br.com.frila.feature.vagas.painel.TelaMinhasVagas
import br.com.frila.feature.vagas.painel.TelaRepublicarPosicoesRestantes
import br.com.frila.feature.vagas.painel.TelaRepublicarVaga
import br.com.frila.feature.equipe.EquipeDeConfiancaViewModel
import br.com.frila.feature.equipe.casa.TelaTenhoUmConvite
import br.com.frila.feature.equipe.casa.TelaTrocarDeCasa
import br.com.frila.feature.equipe.casa.TenhoUmConviteViewModel
import br.com.frila.feature.equipe.casa.TextosEquipeDaCasa
import br.com.frila.feature.equipe.casa.TrocarDeCasaViewModel
import br.com.frila.feature.equipe.TelaEquipeDeConfianca
import br.com.frila.feature.estabelecimento.CadastroEstabelecimentoViewModel
import br.com.frila.feature.estabelecimento.TelaCadastroEstabelecimento
import br.com.frila.feature.estabelecimento.TipoEstabelecimento
import br.com.frila.feature.perfil.AtalhoDaConta
import br.com.frila.feature.perfil.ResumoDaCasa
import br.com.frila.feature.perfil.EnderecosOficiais
import br.com.frila.feature.perfil.ExportarDadosViewModel
import br.com.frila.feature.perfil.ApresentacaoERegioesViewModel
import br.com.frila.feature.perfil.PontoBaseViewModel
import br.com.frila.feature.perfil.StatusPerfil
import br.com.frila.feature.perfil.FuncoesEHorariosViewModel
import br.com.frila.feature.perfil.HistoricoDeTurnosViewModel
import br.com.frila.feature.perfil.ItemExportarDados
import br.com.frila.feature.perfil.PorQueReceboVagasViewModel
import br.com.frila.feature.perfil.FotoDePerfilViewModel
import br.com.frila.feature.perfil.PerfilViewModel
import br.com.frila.feature.perfil.TelaApresentacaoERegioes
import br.com.frila.feature.perfil.TelaPontoBase
import br.com.frila.feature.perfil.TelaFuncoesEHorarios
import br.com.frila.feature.perfil.TelaHistoricoDeTurnos
import br.com.frila.feature.perfil.TelaPorQueReceboVagas
import br.com.frila.feature.perfil.TelaFotoDePerfilConectada
import br.com.frila.feature.perfil.TelaAjudaPerfil
import br.com.frila.feature.perfil.TelaLicencas
import br.com.frila.feature.perfil.TelaPerfil
import br.com.frila.feature.perfil.TextosHistoricoDeTurnos
import br.com.frila.feature.suporte.BloqueiosViewModel
import br.com.frila.feature.suporte.DenunciaViewModel
import br.com.frila.feature.suporte.TelaBloqueios
import br.com.frila.feature.suporte.TextosBloqueios
import br.com.frila.feature.suporte.TelaDenuncia
import br.com.frila.feature.turnos.AvaliacaoViewModel
import br.com.frila.feature.turnos.MeusTurnosViewModel
import br.com.frila.feature.turnos.OcorrenciaTurnoViewModel
import br.com.frila.feature.turnos.QuemRecebeDasVagas
import br.com.frila.feature.turnos.StatusMeusTurnos
import br.com.frila.feature.turnos.TextosMeusTurnos
import br.com.frila.feature.turnos.TelaAvaliacao
import br.com.frila.feature.turnos.TelaMeusTurnos
import br.com.frila.feature.turnos.TelaOcorrencia
import br.com.frila.feature.turnos.TelaTurnoNaoEncontrado
import br.com.frila.feature.turnos.TelaTurnoSemConexao
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.getKoin
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

/** Rotas da navegação declarativa. Única fonte de verdade dos destinos possíveis do app. */
/** Marcas de teste das duas linhas que o app põe no grupo da conta do Perfil. */
internal const val ENTRADA_BLOQUEIOS = "entrada-bloqueios"
internal const val ENTRADA_PUBLICAR_ESCALA = "entrada-publicar-escala"
internal const val ENTRADA_EQUIPE_DA_CASA = "entrada-equipe-da-casa"
internal const val ENTRADA_HISTORICO_DA_CASA = "entrada-historico-da-casa"
internal const val ENTRADA_TENHO_UM_CONVITE = "entrada-tenho-um-convite"
internal const val ENTRADA_TROCAR_DE_CASA = "entrada-trocar-de-casa"
internal const val ENTRADA_CONTESTAR_DESPACHO = "entrada-contestar-despacho"
internal const val ENTRADA_SENHA_DA_CONTA = "entrada-senha-da-conta"

object Rotas {
    const val ENTRADA = "entrada"
    const val CRIAR_CONTA = "criar_conta?email={email}"
    const val RECUPERAR_SENHA = "recuperar_senha?email={email}"
    const val CODIGO = "codigo/{email}?modo={modo}&desafioId={desafioId}&reenviarEmSegundos={reenviarEmSegundos}"
    const val DEFINIR_SENHA = "definir_senha?origem={origem}&manterDispositivo={manterDispositivo}&email={email}"
    const val DOCUMENTO = "documento_conta"
    const val CADASTRO = "cadastro"
    /** Pergunta ao servidor quem é a conta e segue para a tela do papel (#782, #783). */
    const val ABERTURA = "abertura"
    const val FEED = "feed"
    const val DETALHE = "detalhe/{vagaId}"
    const val MEUS_TURNOS = "meus_turnos"
    const val AVALIACAO = "avaliacao/{turnoId}"
    const val PERFIL = "perfil"
    const val APRESENTACAO = "perfil_apresentacao"
    const val PONTO_BASE = "perfil_ponto_base"
    const val FUNCOES_E_HORARIOS = "perfil_funcoes_e_horarios"
    const val HISTORICO_TURNOS = "perfil_historico_turnos"
    const val POR_QUE_RECEBO_VAGAS = "por_que_recebo_vagas"
    const val FOTO_DE_PERFIL = "perfil_foto"
    const val OCORRENCIA = "ocorrencia/{turnoId}"
    const val DESBLOQUEIO = "desbloqueio"
    const val APARENCIA = "aparencia"
    const val AJUDA = "ajuda"
    const val LICENCAS = "licencas"
    /** O perfil público da casa, aberto pelo nome dela no detalhe da vaga (3k9E6ojp). */
    const val PERFIL_DA_CASA = "vaga_casa/{estabelecimentoId}"
    fun perfilDaCasa(estabelecimentoId: String) = "vaga_casa/$estabelecimentoId"
    const val VAGA_INDISPONIVEL = "vaga_indisponivel"
    const val ATUALIZACAO_OBRIGATORIA = "atualizacao_obrigatoria"
    const val TURNO_NAO_ENCONTRADO = "turno_nao_encontrado"
    const val TURNO_AVISO = "meus_turnos/{turnoId}"
    const val EXCLUSAO_DE_CONTA = "exclusao_de_conta"
    const val CONTA_EXCLUIDA = "conta_excluida?turnos={turnos}"
    const val CONTA_SUSPENSA = "conta_suspensa?motivo={motivo}&desde={desde}"
    const val DENUNCIA = "denuncia/{alvoTipo}/{alvoId}?turnoId={turnoId}&chamadaId={chamadaId}&fotoId={fotoId}&vagaId={vagaId}"
    const val EQUIPE = "equipe/{estabelecimentoId}"
    const val CADASTRO_ESTABELECIMENTO = "cadastro_estabelecimento"
    const val PUBLICAR_VAGA = "publicar_vaga/{estabelecimentoId}"
    const val PUBLICAR_ESCALA = "publicar_escala/{estabelecimentoId}"
    const val EQUIPE_DA_CASA = "equipe_da_casa/{estabelecimentoId}"
    const val HISTORICO_TURNOS_DA_CASA = "historico_turnos_da_casa/{estabelecimentoId}"
    const val TENHO_UM_CONVITE = "tenho_um_convite"
    const val TROCAR_DE_CASA = "trocar_de_casa?atual={atual}"
    const val MINHAS_VAGAS = "minhas_vagas/{estabelecimentoId}?nomeEstabelecimento={nomeEstabelecimento}&vagaRecemPublicadaId={vagaRecemPublicadaId}"
    const val TURNO_DO_CONTRATANTE = "turno_do_contratante/{estabelecimentoId}/{vagaId}/{posicaoId}"
    /** O turno da casa aberto pelo toque num push, que traz o `turno_id` e não a vaga nem a posição. */
    const val TURNO_DO_CONTRATANTE_AVISO = "turno_do_contratante_aviso/{estabelecimentoId}/{turnoId}"
    const val CANDIDATOS_DA_VAGA = "candidatos_da_vaga/{vagaId}?posicoesAbertas={posicoesAbertas}&inicioDaVaga={inicioDaVaga}&estabelecimentoId={estabelecimentoId}"

    // Lote 2 do Android (L2-8).
    const val CANCELAR_VAGA = "cancelar_vaga/{vagaId}?inicioDaVaga={inicioDaVaga}&podeParar={podeParar}"
    const val REPUBLICAR_VAGA =
        "republicar_vaga/{vagaId}?selecao={selecao}&duracaoMin={duracaoMin}&funcao={funcao}&valor={valor}&local={local}&regiao={regiao}"
    const val MINHAS_CANDIDATURAS = "minhas_candidaturas"
    const val BLOQUEIOS = "bloqueios"
    const val CONTESTAR_DESPACHO = "contestar_despacho"
    const val CONSENTIMENTO_FALHAS = "consentimento_falhas"

    /** "Funções e horários" como raiz, para o profissional que ainda não tem perfil (iOS: `CriacaoDoPerfilProfissional`). */
    const val CRIAR_PERFIL = "criar_perfil"

    // Paridade iOS - Lote A (#6, #7, #8, #9, #10, #27)
    const val TURNO_CONFIRMADO = "turno_confirmado/{vagaId}?turnoId={turnoId}"
    const val CONFLITO_HORARIO = "conflito_horario/{vagaId}"
    const val VAGA_PREENCHIDA = "vaga_preenchida/{vagaId}"
    const val VAGA_ENCERRADA = "vaga_encerrada/{vagaId}"
    const val FUNCAO_INCOMPATIVEL = "funcao_incompativel/{vagaId}"
    const val AVALIACAO_DO_CONTRATANTE = "avaliacao_contratante/{turnoId}?estabelecimentoId={estabelecimentoId}"

    fun turnoConfirmado(vagaId: String, turnoId: String? = null): String {
        val base = "turno_confirmado/$vagaId"
        return if (turnoId.isNullOrBlank()) base else "$base?turnoId=${Uri.encode(turnoId)}"
    }
    fun conflitoHorario(vagaId: String) = "conflito_horario/$vagaId"
    fun vagaPreenchida(vagaId: String) = "vaga_preenchida/$vagaId"
    fun vagaEncerrada(vagaId: String) = "vaga_encerrada/$vagaId"
    fun funcaoIncompativel(vagaId: String) = "funcao_incompativel/$vagaId"
    fun avaliacaoDoContratante(turnoId: String, estabelecimentoId: String? = null): String {
        val base = "avaliacao_contratante/$turnoId"
        return if (estabelecimentoId == null) base else "$base?estabelecimentoId=${Uri.encode(estabelecimentoId)}"
    }

    fun codigo(
        email: String,
        modo: ModoCodigo = ModoCodigo.ENTRADA,
        desafioId: String? = null,
        reenviarEmSegundos: Int? = null,
    ): String {
        val emailDaRota = email.ifEmpty { "documento" }
        val esperaValida = reenviarEmSegundos?.takeIf { it > 0 }
        val base = if (modo == ModoCodigo.ENTRADA && desafioId.isNullOrBlank() && esperaValida == null) {
            "codigo/$emailDaRota"
        } else {
            val params = buildList {
                if (modo != ModoCodigo.ENTRADA) add("modo=${modo.chave}")
                if (!desafioId.isNullOrBlank()) add("desafioId=${Uri.encode(desafioId)}")
                if (esperaValida != null) add("reenviarEmSegundos=$esperaValida")
            }
            "codigo/$emailDaRota?${params.joinToString("&")}"
        }
        return base
    }

    fun criarConta(email: String = "") =
        if (email.isBlank()) "criar_conta" else "criar_conta?email=${Uri.encode(email)}"

    fun recuperarSenha(email: String = "") =
        if (email.isBlank()) "recuperar_senha" else "recuperar_senha?email=${Uri.encode(email)}"

    fun definirSenha(origem: String = "entrada", manterDispositivoAtual: Boolean = false, email: String? = null): String {
        val base = "definir_senha?origem=${Uri.encode(origem)}&manterDispositivo=$manterDispositivoAtual"
        return if (email.isNullOrBlank()) base else "$base&email=${Uri.encode(email)}"
    }
    fun detalhe(vagaId: String) = "detalhe/$vagaId"
    fun avaliacao(turnoId: String) = "avaliacao/$turnoId"
    fun ocorrencia(turnoId: String) = "ocorrencia/$turnoId"
    fun turnoAviso(turnoId: String) = "meus_turnos/$turnoId"

    /** `motivo` e `desde` ficaram só por compatibilidade com links antigos: desde o L2-5 a tela lê `situacao_da_conta` e mostra o que o servidor diz. */
    fun contaSuspensa(motivo: String? = null, desde: String? = null): String {
        val parametros = listOfNotNull(
            motivo?.let { "motivo=${Uri.encode(it)}" },
            desde?.let { "desde=${Uri.encode(it)}" },
        )
        return if (parametros.isEmpty()) "conta_suspensa" else "conta_suspensa?" + parametros.joinToString("&")
    }

    /** [turnosCancelados] nulo: a conta foi excluída e a resposta do servidor se perdeu. */
    fun contaExcluida(turnosCancelados: Int?): String = if (turnosCancelados == null) "conta_excluida" else "conta_excluida?turnos=$turnosCancelados"

    /**
     * `alvoId` é o `id` do `PerfilPublico`; `turnoId` e `chamadaId` só associam a denúncia (contrato 0.2.71). `fotoId` é o
     * `foto_id` do perfil, quando ele veio com foto: só com ele a tela oferece denunciar a foto (`midia_id`, 0.2.54).
     */
    fun denuncia(
        alvoTipo: TipoDeAlvo,
        alvoId: String,
        turnoId: String? = null,
        chamadaId: String? = null,
        fotoId: String? = null,
        vagaId: String? = null,
    ): String {
        val parametros = listOfNotNull(
            turnoId?.let { "turnoId=${Uri.encode(it)}" },
            chamadaId?.let { "chamadaId=${Uri.encode(it)}" },
            fotoId?.let { "fotoId=${Uri.encode(it)}" },
            vagaId?.let { "vagaId=${Uri.encode(it)}" },
        )
        val base = "denuncia/${alvoTipo.chave}/${Uri.encode(alvoId)}"
        return if (parametros.isEmpty()) base else base + "?" + parametros.joinToString("&")
    }

    fun equipe(estabelecimentoId: String) = "equipe/$estabelecimentoId"

    /** `inicioDaVaga` (ISO-8601 UTC) só serve ao aviso do que o cancelamento causa; sem ele a tela fica sem o aviso de prazo. */
    /** `podeParar`: a vaga tem lugar em oferta, então a recusa de cancelar oferece "Parar de procurar". */
    fun cancelarVaga(vagaId: String, inicioDaVaga: Instant? = null, podeParar: Boolean = false): String {
        val parametros = listOfNotNull(
            inicioDaVaga?.let { "inicioDaVaga=${Uri.encode(it.toString())}" },
            "podeParar=true".takeIf { podeParar },
        )
        return "cancelar_vaga/${Uri.encode(vagaId)}" + if (parametros.isEmpty()) "" else parametros.joinToString("&", prefix = "?")
    }

    /** O id da vaga que a tela de cancelar devolve a Minhas vagas para ela abrir a pergunta "Parar de procurar?". */
    const val PARAR_DE_PROCURAR = "parar_de_procurar"

    /** `duracaoMin` é a duração da vaga de origem, em minutos: o novo horário sugerido a mantém. */
    fun republicarVaga(vagaId: String, duracaoMin: Long, copiados: DadosCopiadosDaVaga) =
        "republicar_vaga/${Uri.encode(vagaId)}?selecao=${copiados.selecao}&duracaoMin=$duracaoMin" +
            "&funcao=${Uri.encode(copiados.funcao)}&valor=${copiados.valorCentavos}" +
            "&local=${Uri.encode(copiados.local)}&regiao=${Uri.encode(copiados.regiao)}"

    fun publicarVaga(estabelecimentoId: String) = "publicar_vaga/${Uri.encode(estabelecimentoId)}"

    fun publicarEscala(estabelecimentoId: String) = "publicar_escala/${Uri.encode(estabelecimentoId)}"

    fun equipeDaCasa(estabelecimentoId: String) = "equipe_da_casa/${Uri.encode(estabelecimentoId)}"
    fun historicoDeTurnosDaCasa(estabelecimentoId: String) = "historico_turnos_da_casa/${Uri.encode(estabelecimentoId)}"

    fun trocarDeCasa(atual: String? = null) = if (atual == null) "trocar_de_casa" else "trocar_de_casa?atual=${Uri.encode(atual)}"

    /** O turno da posição `posicaoId` da vaga `vagaId`, lido do painel do estabelecimento. */
    fun turnoDoContratanteAviso(estabelecimentoId: String, turnoId: String) =
        "turno_do_contratante_aviso/${Uri.encode(estabelecimentoId)}/${Uri.encode(turnoId)}"

    fun turnoDoContratante(estabelecimentoId: String, vagaId: String, posicaoId: String) =
        "turno_do_contratante/${Uri.encode(estabelecimentoId)}/${Uri.encode(vagaId)}/${Uri.encode(posicaoId)}"

    /** `nomeEstabelecimento` e `vagaRecemPublicadaId` são opcionais; a vaga recém-publicada sobe na lista. */
    fun minhasVagas(estabelecimentoId: String, nomeEstabelecimento: String? = null, vagaRecemPublicadaId: String? = null): String {
        val parametros = listOfNotNull(
            nomeEstabelecimento?.let { "nomeEstabelecimento=${Uri.encode(it)}" },
            vagaRecemPublicadaId?.let { "vagaRecemPublicadaId=${Uri.encode(it)}" },
        )
        val base = "minhas_vagas/${Uri.encode(estabelecimentoId)}"
        return if (parametros.isEmpty()) base else base + "?" + parametros.joinToString("&")
    }

    /**
     * `posicoesAbertas` e `inicioDaVaga` são opcionais: a tela de origem os informa quando conhece a vaga.
     * O início vai em ISO-8601 UTC, como o contrato o entrega.
     */
    fun candidatosDaVaga(vagaId: String, posicoesAbertas: Int? = null, inicioDaVaga: Instant? = null, estabelecimentoId: String? = null): String {
        val parametros = listOfNotNull(
            posicoesAbertas?.let { "posicoesAbertas=$it" },
            inicioDaVaga?.let { "inicioDaVaga=${Uri.encode(it.toString())}" },
            estabelecimentoId?.let { "estabelecimentoId=${Uri.encode(it)}" },
        )
        val base = "candidatos_da_vaga/${Uri.encode(vagaId)}"
        return if (parametros.isEmpty()) base else base + "?" + parametros.joinToString("&")
    }
}

object DeepLinks {
    const val DETALHE_VAGA = "frila://vagas/{vagaId}"
    const val MEUS_TURNOS = "frila://meus_turnos"
    const val TURNO_AVISO = "frila://meus_turnos/{turnoId}"
    const val SUPORTE = "frila://suporte?turno_id={turnoId}"
}

/**
 * Rota inicial (RN15): sem sessão válida vai para [Rotas.ENTRADA]; com sessão válida e
 * desbloqueio rápido ativado (RN15), passa primeiro por [Rotas.DESBLOQUEIO] em vez de abrir o
 * feed direto — é o gate real da flag `isBiometriaAtivada()`, não só a pintura do toggle no
 * perfil (MEDIDO, Shisui PR #591: antes desta correção nada consumia a flag na inicialização).
 * Sem biometria ativada, vai direto para [Rotas.FEED] — ver `AppNavegacaoTest`.
 */
fun rotaInicial(armazenamentoDeSessao: ArmazenamentoDeSessao, biometriaHabilitada: Boolean = false): String = when {
    !armazenamentoDeSessao.estaAutenticado() -> Rotas.ENTRADA
    biometriaHabilitada && armazenamentoDeSessao.isBiometriaAtivada() -> Rotas.DESBLOQUEIO
    else -> Rotas.FEED
}

@Composable
fun AppNavegacao(
    /**
     * #789: o padrão é o [CoordenadorDeLogout], que fecha o cliente Ktor da conta que saiu e, no Sair
     * explícito, solicita a revogação no Auth.
     * Grafo sem o coordenador (testes com Koin mínimo) usa o armazenamento; o de produção sempre o tem
     * (`KoinGrafoTest`), e o token em memória já não passa de uma conta a outra pelo próprio `ClienteSupabase`.
     */
    armazenamentoDeSessao: ArmazenamentoDeSessao = getKoin().getOrNull<CoordenadorDeLogout>() ?: koinInject(),
    monitorDeConectividade: MonitorDeConectividade = koinInject(),
    navController: NavHostController = rememberNavController(),
    aoPronto: (() -> Unit)? = null,
    /**
     * Chave `chamada_direta` (`configuracao_do_app`): desligada, "Chamar de novo" nem aparece na equipe de
     * confiança. Ligada, a equipe leva à folha de chamar do lado da casa.
     */
    chamadaDiretaHabilitada: Boolean = false,
    /**
     * Chave `busca_profissionais` (`configuracao_do_app`, RN46): desligada, as preferências de chamada ficam como no
     * iOS de hoje, sem o "Aceito chamadas diretas" nem as pendências da busca.
     */
    buscaProfissionaisHabilitada: Boolean = false,
    /**
     * Chave `checkin_por_codigo` (`configuracao_do_app`, a do servidor): ligada, o profissional digita o código que a casa mostra e a casa vê o
     * código do turno. Desligada (padrão), a tela de turnos fica como antes.
     */
    checkinPorCodigoHabilitado: Boolean = false,
    loginDocumentoAtivo: Boolean = BuildConfig.LOGIN_DOCUMENTO_ATIVO,
    guardaDocumento: GuardaDocumento? = if (loginDocumentoAtivo) getKoin().getOrNull() else null,
    callbackOAuthSocial: StateFlow<String?>? = null,
    aoConsumirCallbackOAuthSocial: () -> Unit = {},
    /** Abre o navegador do login social; `false` quando o aparelho não tem navegador (a navegação avisa). */
    aoAbrirLoginSocial: (String) -> Boolean = { true },
    /** O toque num push (`frila://aviso`), pendente até a navegação escolher a tela pelo papel ([rotaDoAviso]). */
    avisoDoToque: StateFlow<AvisoDoToque?>? = null,
    aoConsumirAvisoDoToque: () -> Unit = {},
    /** O `frila://` de fora que chegou com o app aberto, pendente até a navegação decidir ([podeSeguirLinkComAppAberto]). */
    linkComAppAberto: StateFlow<Uri?>? = null,
    aoConsumirLinkComAppAberto: () -> Unit = {},
    /** Link HTTPS de convite (`https://.../app/convite#<64 hex>`) recebido por intent inicial ou com app aberto (NUapsI9J). */
    linkDeConvite: StateFlow<String?>? = null,
    aoConsumirLinkDeConvite: () -> Unit = {},
    /**
     * Quem é membro de um estabelecimento ganha no perfil os atalhos da equipe de confiança e da
     * publicação de vaga; contratante sem casa ganha o do cadastro. Nulo (grafo sem o serviço) esconde
     * todos. Conta de profissional recebe `422 perfil_incompativel` e também não vê nenhum.
     */
    servicoMembros: ServicoMembros? = getKoin().getOrNull(),
    /** Lê o painel para a rota do turno do contratante. Nulo (grafo sem o serviço) mostra a falha da rota. */
    servicoVagas: ServicoVagas? = getKoin().getOrNull(),
    /** Quem recebe o profissional no local (`responsavel_local`), lido do detalhe da vaga, para o turno confirmado. Nulo: fica o nome da casa. */
    quemRecebeDasVagas: QuemRecebeDasVagas? = getKoin().getOrNull(),
    /**
     * Decide a tela inicial pelo papel da conta, depois do código e a cada abertura com sessão. Nulo (grafo
     * sem o serviço) mantém o caminho antigo: cadastro depois do código e feed na abertura.
     */
    avaliadorDeDestino: AvaliadorDeDestino? = getKoin().getOrNull(),
    /**
     * C0-8: conta as sessões apagadas (token recusado, Sair, exclusão). Sem sessão, tela de dentro só falha, e a
     * navegação volta à entrada, como o iOS (`FrilaApp.swift:519`). Nulo (grafo sem a [SessaoComCacheVagas]) não observa.
     */
    encerramentosDaSessao: StateFlow<Int>? = (getKoin().getOrNull<ArmazenamentoDeSessao>() as? SessaoComCacheVagas)?.encerramentos,
    /**
     * C0-11 (decisão de 16/11/2026: o Android fica só com o que o iOS tem): o iOS não tem desbloqueio por biometria.
     * Desligada (padrão; nada no app a liga), a abertura não pede a digital nem a quem a tinha ligado antes.
     */
    biometriaHabilitada: Boolean = false,
    /**
     * Chave `perfil_rico` (`configuracao_do_app`, a do servidor): ligada, o profissional vê no perfil o atalho "Apresentação e regiões". Desligada
     * (padrão), o perfil fica como era.
     */
    perfilRicoHabilitado: Boolean = false,
    /** Chave `foto_de_perfil` (`configuracao_do_app`, a do servidor): ligada, o profissional vê no perfil o atalho "Foto de perfil". Desligada (padrão), não vê. */
    fotoDePerfilHabilitada: Boolean = false,
    /** Política opcional de espera (segundos) para fluxos GoTrue direto, vinda de `configuracao_do_app.reenviar_otp_em_segundos`. */
    reenviarOtpEmSegundos: Int? = null,
    gerenciadorConsentimento: GerenciadorConsentimentoCrashlytics = getKoin().getOrNull() ?: object : GerenciadorConsentimentoCrashlytics {
        override val recursoHabilitado: Boolean = false
        override fun coletaAtiva(): Boolean = false
        override fun precisaPerguntar(): Boolean = false
        override fun definirConsentimento(concedido: Boolean) {}
    },
) {
    // A rota com que o app abre: sem sessão, a entrada; com a trava, o desbloqueio; com o papel a decidir, a abertura.
    fun rotaDeAbertura(comTrava: Boolean): String =
        rotaInicial(armazenamentoDeSessao, comTrava).let { if (it == Rotas.FEED && avaliadorDeDestino != null) Rotas.ABERTURA else it }
    val destinoInicial = remember(armazenamentoDeSessao, avaliadorDeDestino, biometriaHabilitada) { rotaDeAbertura(biometriaHabilitada) }
    // Uma tela protegida só se desenha com a trava aberta: quem sai dela por falta do item não a pede de novo.
    val rotaSemNadaEmbaixo: () -> String = { rotaDeAbertura(comTrava = false) }
    // RN15: gate em memória independente de rotaInicial — pega deep link (frila://vagas/...,
    // frila://meus_turnos, frila://suporte) que chega direto numa rota autenticada sem passar
    // pela decisão de abertura (MEDIDO, Shisui PR #591). Ver GuardaBiometrico.
    val guardaBiometrico = remember(armazenamentoDeSessao, biometriaHabilitada) {
        GuardaBiometrico(sessaoDesbloqueadaInicial = !(biometriaHabilitada && armazenamentoDeSessao.isBiometriaAtivada()))
    }

    DisposableEffect(navController, guardaBiometrico) {
        val listener = instalarGuardaBiometrico(navController, guardaBiometrico)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }

    // RN: o papel da conta diz que abas a raiz mostra. Vem da abertura; quando só a rota diz quem é (link que cai direto
    // numa raiz do profissional, grafo sem a abertura), a rota decide, e o papel fica lembrado para a aba Conta.
    var papelDaRaiz by rememberSaveable(stateSaver = SalvadorDoPapelDaRaiz) { mutableStateOf<PapelDaRaiz?>(null) }
    // Contratante sem casa não tem abas (papelDaRaiz == null), mas pode aceitar convite de equipe por link.
    var contaContratante by rememberSaveable { mutableStateOf(false) }
    // "Trocar de casa": a casa que a pessoa escolheu vale até ela sair do app; sem escolha, vale a primeira por nome.
    var casaEscolhidaId by rememberSaveable { mutableStateOf<String?>(null) }
    // O papel veio do servidor nesta abertura. Sem rede a abertura usa o último destino guardado, e o toque num push
    // não escolhe tela por ele.
    var papelConfirmadoNoServidor by rememberSaveable { mutableStateOf(false) }
    val padraoAtual = padraoDoTopoDaPilha(navController)
    LaunchedEffect(padraoAtual) {
        if (papelDaRaiz == null) papelPelaRota(padraoAtual)?.let { papelDaRaiz = it }
        if (padraoAtual == Rotas.CADASTRO_ESTABELECIMENTO || padraoAtual == Rotas.TENHO_UM_CONVITE) {
            contaContratante = true
        }
    }
    val comBarraDaRaiz = temBarraDaRaiz(papelDaRaiz, padraoAtual)

    // C0-8: toda saída da sessão (Sair, exclusão, 401 na abertura, outra conta, sessão que caiu) termina aqui, numa
    // navegação só: quem chega com a pilha já reduzida à entrada não navega de novo.
    fun sairPara(rota: String) {
        guardaBiometrico.liberarAposLimparSessao()
        papelDaRaiz = null
        contaContratante = false
        papelConfirmadoNoServidor = false
        // O aviso pendente era da conta que saiu.
        aoConsumirAvisoDoToque()
        aoConsumirLinkDeConvite()
        // A casa escolhida em "Trocar de casa" é da conta que saiu: a próxima abertura vale a padrão do servidor.
        casaEscolhidaId = null
        if (navController.currentDestination?.route == rota && navController.previousBackStackEntry == null) return
        navController.navigate(rota) {
            popUpTo(0) { inclusive = true }
        }
    }

    fun irParaEntrada() = sairPara(Rotas.ENTRADA)

    // A tela de exclusão aberta, enquanto há um pedido no ar ou um recado dele: a sessão cai no meio (a conta deixou de existir), e
    // levar à entrada nessa hora esconderia o que aconteceu.
    val exclusaoTemRecado = remember { mutableStateOf<(() -> Boolean)?>(null) }

    fun sairDaConta() {
        val coordenador = armazenamentoDeSessao as? CoordenadorDeLogout
        if (coordenador != null) coordenador.sairDaConta() else armazenamentoDeSessao.limparSessao()
        irParaEntrada()
    }

    // RN: o voltar do detalhe da vaga. Aberto por link, sem tela embaixo, leva às vagas em vez de esvaziar a pilha.
    val voltarDoDetalhe: () -> Unit = {
        if (navController.previousBackStackEntry != null) {
            navController.popBackStack()
        } else {
            navController.navigate(Rotas.FEED) { popUpTo(Rotas.DETALHE) { inclusive = true } }
        }
    }

    // C0-9: a profissional denuncia a casa pelo turno dela, como o iOS (`TelaMeuTurno.swift:125`).
    val denunciarCasa: (String, String) -> Unit = { casaId, turnoId ->
        navController.navigate(Rotas.denuncia(TipoDeAlvo.ESTABELECIMENTO, casaId, turnoId = turnoId))
    }
    // O relato de ocorrência nasce do turno (antes só o link frila://suporte chegava nele), como a folha de suporte do iOS.
    val pedirSuporte: (String) -> Unit = { turnoId -> navController.navigate(Rotas.ocorrencia(turnoId)) }

    // O toque num push escolhe a tela pelo tipo e pelo papel confirmado no servidor, como o `RoteadorDePush` do iOS.
    // Enquanto a abertura decide, ou a trava está fechada, o aviso espera; sem papel confirmado, o app fica na raiz que a abertura escolheu.
    val avisoPendente = avisoDoToque?.collectAsStateWithLifecycle()?.value
    val abrindo = padraoAtual == null || padraoAtual == Rotas.ABERTURA || padraoAtual == Rotas.DESBLOQUEIO
    val papelPorConfirmar = !papelConfirmadoNoServidor && avaliadorDeDestino != null && !abrindo && armazenamentoDeSessao.estaAutenticado()
    LaunchedEffect(avisoPendente, papelDaRaiz, papelConfirmadoNoServidor, padraoAtual) {
        val aviso = avisoPendente ?: return@LaunchedEffect
        val papel = papelDaRaiz?.takeIf { papelConfirmadoNoServidor }
        if (papel == null && abrindo && armazenamentoDeSessao.estaAutenticado()) return@LaunchedEffect
        // Com o papel ainda por confirmar, o aviso espera a pergunta ao servidor, logo abaixo.
        if (papelPorConfirmar) return@LaunchedEffect
        aoConsumirAvisoDoToque()
        val rota = papel?.let { rotaDoAviso(aviso, it) } ?: return@LaunchedEffect
        if (rota == Rotas.ABERTURA) {
            // Suspensão ou reativação: a abertura relê a conta no servidor e leva à tela da situação dela, com a pilha
            // de antes fora (ela é da conta como estava).
            if (avaliadorDeDestino != null) navController.navigate(Rotas.ABERTURA) { popUpTo(0) { inclusive = true } }
            return@LaunchedEffect
        }
        // Por cima do que está aberto: um formulário a meio fica embaixo, e "voltar" o devolve.
        navController.abrirRota(rota)
    }

    val linkPendente = linkComAppAberto?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(linkPendente, papelDaRaiz, padraoAtual) {
        val link = linkPendente ?: return@LaunchedEffect
        // A abertura ainda está decidindo quem é a conta: o link espera.
        if (padraoAtual == null || padraoAtual == Rotas.ABERTURA) return@LaunchedEffect
        aoConsumirLinkComAppAberto()
        if (!podeSeguirLinkComAppAberto(papelDaRaiz, padraoAtual) || !navController.graph.hasDeepLink(link)) return@LaunchedEffect
        // Por cima do que está aberto, como o toque num aviso: "voltar" devolve a tela de antes.
        navController.abrirLink(link)
    }

    val convitePendente = linkDeConvite?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(convitePendente, papelDaRaiz, contaContratante, padraoAtual) {
        if (convitePendente == null) return@LaunchedEffect
        val autenticado = armazenamentoDeSessao.estaAutenticado()
        // No cold start deslogado ou durante etapas intermediárias/abertura/desbloqueio, o convite
        // aguarda em memória no escopo da Activity; logout/troca limpa via sairPara.
        if (deveAguardarAutenticacaoParaConvite(padraoAtual, autenticado)) return@LaunchedEffect
        if (!podeAbrirConvitePorLink(papelDaRaiz, contaContratante, padraoAtual, autenticado)) {
            aoConsumirLinkDeConvite()
            return@LaunchedEffect
        }
        // Não consome antes de aplicar na tela: se a Activity recriar antes do preenchimento ou
        // durante aceite em voo / resultado incerto, a pendência sobrevive em memória no ViewModel da Activity.
        if (padraoAtual != Rotas.TENHO_UM_CONVITE) {
            navController.navigate(Rotas.TENHO_UM_CONVITE) { launchSingleTop = true }
        }
    }

    // O app abriu sem o servidor (sem rede, rede lenta) ou por um link, e ninguém confirmou o papel desde então: pergunta uma vez por
    // aviso tocado, com um sinal enquanto houver aviso à espera.
    val abrindoPeloAviso = avisoPendente != null && papelPorConfirmar
    var avisoNaoAbriu by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(avisoPendente, papelPorConfirmar) {
        if (!abrindoPeloAviso || avaliadorDeDestino == null) return@LaunchedEffect
        val raiz = papelDaRaiz
        val decisao = decidirPeloAviso(raiz, avaliadorDeDestino::avaliar) { navController.currentBackStackEntry?.id }
        withContext(Dispatchers.Main.immediate) {
            when (decisao) {
                is DecisaoPeloAviso.Abrir -> {
                    if (papelDaRaiz == null) papelDaRaiz = decisao.papel
                    papelConfirmadoNoServidor = true
                }
                DecisaoPeloAviso.ContaMudou -> {
                    aoConsumirAvisoDoToque()
                    navController.navigate(Rotas.ABERTURA) { popUpTo(0) { inclusive = true } }
                }
                is DecisaoPeloAviso.SaiuDaTela -> {
                    aoConsumirAvisoDoToque()
                    // Sem raiz antes, quem diz o papel é a tela para onde a pessoa foi, e o próximo aviso pergunta de novo.
                    if (raiz != null && decisao.papelConfirmado) papelConfirmadoNoServidor = true
                }
                DecisaoPeloAviso.SemPapel -> aoConsumirAvisoDoToque()
                DecisaoPeloAviso.SemResposta -> {
                    aoConsumirAvisoDoToque()
                    avisoNaoAbriu = true
                }
            }
        }
    }

    // N3 e N16: confere ao abrir (link frila:// sem sessão, pilha restaurada) e a cada sessão apagada. O cliente de
    // rede apaga fora da thread principal quando o Auth recusa o token, e a navegação só anda na principal.
    // Sem sessão, tela de dentro só falha.
    LaunchedEffect(encerramentosDaSessao, navController, guardaBiometrico) {
        encerramentosDaSessao?.collect {
            withContext(Dispatchers.Main.immediate) {
                val rota = navController.currentDestination?.route
                val recadoDaExclusao = rota == Rotas.EXCLUSAO_DE_CONTA && exclusaoTemRecado.value?.invoke() == true
                if (rota != null && rota !in GuardaBiometrico.ROTAS_SEM_GATE && !recadoDaExclusao && !armazenamentoDeSessao.estaAutenticado()) {
                    irParaEntrada()
                }
            }
        }
    }

    // RNF04 (bloqueante do Shisui, PR #604): collectAsState() não é lifecycle-aware — a
    // composição ficava viva com a Activity parada, então o StateFlow nunca perdia assinante e
    // o callback do ConnectivityManager nunca era desregistrado em segundo plano (MEDIDO:
    // dumpsys connectivity continuava mostrando os registros depois de +15s/+24s em background).
    val statusConectividade by monitorDeConectividade.status.collectAsStateWithLifecycle()

    // Cartão B7bqwHxg: e-mail, discador ou navegador que não abre vira um aviso com o endereço para copiar, nunca silêncio.
    val contextoDaNavegacao = LocalContext.current
    var avisoDeAberturaExterna by rememberSaveable(stateSaver = AvisoDeAberturaExterna.Salvador) {
        mutableStateOf<AvisoDeAberturaExterna?>(null)
    }
    val abrirForaDoApp: (Intent, AvisoDeAberturaExterna) -> Unit = { intent, aviso ->
        if (!abrirExterno(contextoDaNavegacao, intent)) avisoDeAberturaExterna = aviso
    }

    // P3: se um callback OAuth for recebido enquanto o app não está em Rotas.ENTRADA, descarta para não reter.
    val callbackGlobal = callbackOAuthSocial?.collectAsStateWithLifecycle()?.value
    val rotaNoTopo = padraoAtual
    LaunchedEffect(callbackGlobal, rotaNoTopo) {
        if (callbackGlobal != null && rotaNoTopo != null && rotaNoTopo != Rotas.ENTRADA) {
            aoConsumirCallbackOAuthSocial()
        }
    }

    // Só em memória: o hash do CPF é reversível e não vai na rota (que é salva com o estado). Perdido, o aparelho apenas não é lembrado.
    val chavesPorDesafio = androidx.compose.runtime.remember { mutableMapOf<String, br.com.frila.core.rede.ChaveDispositivoDocumento>() }
    val documentoLiberado = conferirDocumentoDaRota(loginDocumentoAtivo, guardaDocumento, navController,
        armazenamentoDeSessao, statusConectividade)
    androidx.compose.runtime.CompositionLocalProvider(LocalDocumentoLiberado provides documentoLiberado) {
    Column(modifier = Modifier.fillMaxSize().background(br.com.frila.core.designsystem.tema.FrilaTema.cores.fundo)) {
    FaixaEConteudo(
        status = statusConectividade,
        // Com a barra de abas embaixo, é ela que recua para a barra de navegação do sistema: a tela não recua de novo.
        modifier = if (comBarraDaRaiz) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier,
    ) {
        if (!documentoLiberado) androidx.compose.material3.Text("Conferindo sua conta…", modifier = Modifier.align(Alignment.Center))
        NavHost(navController = navController, startDestination = destinoInicial) {
            composable(Rotas.ENTRADA) {
                val koin = getKoin()
                val viewModelSenha: EntradaComSenhaViewModel? = if (koin.getOrNull<EntradaComSenhaViewModel>() != null) {
                    koinViewModel<EntradaComSenhaViewModel>()
                } else {
                    null
                }
                LaunchedEffect(Unit) {
                    aoPronto?.invoke()
                }
                if (viewModelSenha != null) {
                    val callbackPendente = callbackOAuthSocial?.collectAsStateWithLifecycle()?.value
                    LaunchedEffect(callbackPendente) {
                        if (callbackPendente != null) {
                            viewModelSenha.aoReceberCallbackOAuth(callbackPendente)
                            aoConsumirCallbackOAuthSocial()
                        }
                    }
                    TelaEntradaComSenha(
                        viewModel = viewModelSenha,
                        aoAutenticar = {
                            val proximoDestino = if (avaliadorDeDestino != null) Rotas.ABERTURA else Rotas.CADASTRO
                            if (gerenciadorConsentimento.precisaPerguntar()) {
                                navController.navigate(Rotas.CONSENTIMENTO_FALHAS) {
                                    popUpTo(Rotas.ENTRADA) { inclusive = true }
                                }
                            } else {
                                navController.navigate(proximoDestino) {
                                    popUpTo(Rotas.ENTRADA) { inclusive = true }
                                }
                            }
                        },
                        aoCriarConta = { email -> navController.navigate(Rotas.criarConta(email)) },
                        aoRecuperarSenha = { email -> navController.navigate(Rotas.recuperarSenha(email)) },
                        aoEntrarDemonstracao = { email ->
                            navController.navigate(Rotas.codigo(email, ModoCodigo.DEMO))
                        },
                        aoExigirDesafioOtpComEspera = { email, desafioId, reenviarEmSegundos ->
                            navController.navigate(
                                Rotas.codigo(email, ModoCodigo.LOGIN_DISPOSITIVO, desafioId, reenviarEmSegundos),
                            )
                        },
                        aoExigirDesafioDocumento = { desafio ->
                            desafio.chaveDocumento?.let { chavesPorDesafio[desafio.desafioId] = it }
                            navController.navigate(Rotas.codigo("", ModoCodigo.LOGIN_DISPOSITIVO, desafio.desafioId, desafio.reenviarEmSegundos))
                        },
                        aoExigirDefinirSenha = {
                            navController.navigate(Rotas.definirSenha(origem = "pendente", manterDispositivoAtual = true)) {
                                popUpTo(Rotas.ENTRADA) { inclusive = true }
                            }
                        },
                        aoAbrirLoginSocial = { url ->
                            if (!aoAbrirLoginSocial(url)) avisoDeAberturaExterna = AvisoDeAberturaExterna.semNavegadorParaEntrar
                        },
                    )
                } else {
                    val viewModel: EntradaViewModel = koinViewModel()
                    TelaEntrada(
                        viewModel = viewModel,
                        aoReceberCodigo = {
                            navController.navigate(
                                Rotas.codigo(
                                    viewModel.estado.value.email,
                                    reenviarEmSegundos = reenviarOtpEmSegundos,
                                ),
                            )
                        },
                    )
                }
            }

            composable(
                route = Rotas.CRIAR_CONTA,
                arguments = listOf(navArgument("email") { type = NavType.StringType; defaultValue = "" }),
            ) { entrada ->
                val emailInicial = entrada.arguments?.getString("email").orEmpty()
                val viewModel: CriarContaViewModel = koinViewModel(parameters = { parametersOf(emailInicial) })
                TelaCriarConta(
                    viewModel = viewModel,
                    aoEnviarCodigo = { email ->
                        navController.navigate(
                            Rotas.codigo(
                                email,
                                ModoCodigo.CRIACAO,
                                reenviarEmSegundos = reenviarOtpEmSegundos,
                            ),
                        )
                    },
                    aoVoltarParaLogin = { if (!navController.popBackStack(Rotas.ENTRADA, inclusive = false)) irParaEntrada() },
                )
            }

            composable(
                route = Rotas.RECUPERAR_SENHA,
                arguments = listOf(navArgument("email") { type = NavType.StringType; defaultValue = "" }),
            ) { entrada ->
                val emailInicial = entrada.arguments?.getString("email").orEmpty()
                val viewModel: RecuperacaoSenhaViewModel = koinViewModel(parameters = { parametersOf(emailInicial) })
                TelaRecuperacaoSenha(
                    viewModel = viewModel,
                    aoAvancarParaCodigo = { email ->
                        navController.navigate(
                            Rotas.codigo(
                                email,
                                ModoCodigo.RECUPERACAO,
                                reenviarEmSegundos = reenviarOtpEmSegundos,
                            ),
                        )
                    },
                    aoVoltarParaLogin = { if (!navController.popBackStack(Rotas.ENTRADA, inclusive = false)) irParaEntrada() },
                )
            }

            composable(
                route = Rotas.CODIGO,
                arguments = listOf(
                    navArgument("email") { type = NavType.StringType },
                    navArgument("modo") { type = NavType.StringType; defaultValue = ModoCodigo.ENTRADA.chave },
                    navArgument("desafioId") { type = NavType.StringType; defaultValue = "" },
                    navArgument("reenviarEmSegundos") { type = NavType.IntType; defaultValue = 0 },
                ),
            ) { entrada ->
                val email = entrada.arguments?.getString("email").orEmpty().let { if (BuildConfig.LOGIN_DOCUMENTO_ATIVO && it == "documento") "" else it }
                val modo = ModoCodigo.deChave(entrada.arguments?.getString("modo"))
                val desafioId = entrada.arguments?.getString("desafioId")?.takeIf { it.isNotBlank() }
                val reenviarEmSegundos = entrada.arguments?.getInt("reenviarEmSegundos")?.takeIf { it > 0 }
                val viewModel: CodigoViewModel = koinViewModel(
                    parameters = { parametersOf(email, modo, desafioId, reenviarEmSegundos, desafioId?.let { chavesPorDesafio[it] }) },
                )
                TelaCodigo(
                    viewModel = viewModel,
                    aoAutenticar = {
                        val estadoCodigo = viewModel.estado.value
                        if (modo == ModoCodigo.CRIACAO || modo == ModoCodigo.RECUPERACAO || estadoCodigo.precisaDefinirSenha) {
                            navController.navigate(
                                Rotas.definirSenha(
                                    origem = modo.chave,
                                    manterDispositivoAtual = estadoCodigo.dispositivoLembrado,
                                    email = email,
                                ),
                            ) {
                                popUpTo(Rotas.CODIGO) { inclusive = true }
                            }
                        } else {
                            val proximoDestino = if (avaliadorDeDestino != null) Rotas.ABERTURA else Rotas.CADASTRO
                            if (gerenciadorConsentimento.precisaPerguntar()) {
                                navController.navigate(Rotas.CONSENTIMENTO_FALHAS) {
                                    popUpTo(Rotas.ENTRADA) { inclusive = true }
                                }
                            } else {
                                navController.navigate(proximoDestino) {
                                    popUpTo(Rotas.ENTRADA) { inclusive = true }
                                }
                            }
                        }
                    },
                    aoTrocarEmail = {
                        val voltou = when (modo) {
                            ModoCodigo.CRIACAO -> navController.popBackStack(Rotas.CRIAR_CONTA, inclusive = false)
                            ModoCodigo.RECUPERACAO -> navController.popBackStack(Rotas.RECUPERAR_SENHA, inclusive = false)
                            else -> navController.popBackStack(Rotas.ENTRADA, inclusive = false)
                        }
                        if (!voltou) irParaEntrada()
                    },
                )
            }

            composable(
                route = Rotas.DEFINIR_SENHA,
                arguments = listOf(
                    navArgument("origem") { type = NavType.StringType; defaultValue = "entrada" },
                    navArgument("manterDispositivo") { type = NavType.BoolType; defaultValue = false },
                    navArgument("email") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entrada ->
                val origem = entrada.arguments?.getString("origem").orEmpty()
                val manterDispositivo = entrada.arguments?.getBoolean("manterDispositivo") ?: false
                val emailDefinir = entrada.arguments?.getString("email")?.takeIf { it.isNotBlank() }
                val viewModel: DefinirSenhaViewModel = koinViewModel(parameters = { parametersOf(manterDispositivo, emailDefinir) })
                TelaDefinirSenha(
                    viewModel = viewModel,
                    aoSair = if (origem == "pendente") ::sairDaConta else null,
                    aoConcluir = {
                        if (origem == "perfil") {
                            navController.popBackStack()
                        } else {
                            val proximoDestino = if (avaliadorDeDestino != null) Rotas.ABERTURA else Rotas.CADASTRO
                            if (gerenciadorConsentimento.precisaPerguntar()) {
                                navController.navigate(Rotas.CONSENTIMENTO_FALHAS) {
                                    popUpTo(Rotas.ENTRADA) { inclusive = true }
                                }
                            } else {
                                navController.navigate(proximoDestino) {
                                    popUpTo(Rotas.ENTRADA) { inclusive = true }
                                }
                            }
                        }
                    },
                )
            }

            composable(Rotas.CONSENTIMENTO_FALHAS) {
                val proximoDestino = if (avaliadorDeDestino != null) Rotas.ABERTURA else Rotas.CADASTRO
                fun continuar() {
                    navController.navigate(proximoDestino) {
                        popUpTo(Rotas.CONSENTIMENTO_FALHAS) { inclusive = true }
                    }
                }
                if (!gerenciadorConsentimento.recursoHabilitado) {
                    LaunchedEffect(Unit) { continuar() }
                } else {
                    TelaConsentimentoCrashlytics(
                        aoPermitir = {
                            gerenciadorConsentimento.definirConsentimento(true)
                            continuar()
                        },
                        aoRecusar = {
                            gerenciadorConsentimento.definirConsentimento(false)
                            continuar()
                        },
                    )
                }
            }

            composable(Rotas.ABERTURA) {
                RotaProtegida(guardaBiometrico) {
                    if (avaliadorDeDestino != null) {
                        RotaDeAbertura(
                            avaliador = avaliadorDeDestino,
                            aoDecidir = { destino, doServidor ->
                                // Cada abertura decide a casa pelo servidor; uma escolha de antes não vale para esta conta.
                                casaEscolhidaId = null
                                papelConfirmadoNoServidor = doServidor
                                contaContratante = destino is DestinoDaConta.Contratante
                                val casa = (destino as? DestinoDaConta.Contratante)?.casa
                                if (destino is DestinoDaConta.Contratante && casa == null) {
                                    // Contratante ainda sem casa não tem abas: o Perfil (Sair, Excluir conta) fica como
                                    // raiz da pilha e o cadastro da casa entra por cima dele. "Voltar" do cadastro leva
                                    // ao Perfil; "Voltar" no Perfil sai do app (pilha nunca vazia).
                                    navController.navigate(Rotas.PERFIL) {
                                        popUpTo(Rotas.ABERTURA) { inclusive = true }
                                    }
                                    navController.navigate(destino.rota())
                                } else {
                                    // Profissional e casa abrem na primeira aba; a Conta (Sair, Equipe) é a última aba.
                                    destino.papelDaRaiz()?.let { papelDaRaiz = it }
                                    navController.navigate(destino.rota()) {
                                        popUpTo(Rotas.ABERTURA) { inclusive = true }
                                    }
                                }
                            },
                            aoSessaoVencida = {
                                // 401: a renovação já falhou; sai da árvore autenticada como o logout faz.
                                armazenamentoDeSessao.limparSessao()
                                irParaEntrada()
                            },
                            aoTerminarDeAvaliar = { aoPronto?.invoke() },
                        )
                    }
                }
            }

            composable(Rotas.CADASTRO) {
                val viewModel: CadastroViewModel = koinViewModel()
                val koinDoCadastro = getKoin()
                val destinoGuardado = remember(koinDoCadastro) { koinDoCadastro.getOrNull<DestinoGuardado>() }
                TelaCadastro(
                    viewModel = viewModel,
                    // #784: o destino segue o perfil criado e fica guardado, como o iOS (`DestinoGuardado.salvar`).
                    aoConcluir = { perfil ->
                        when (perfil) {
                            PerfilDaConta.PROFISSIONAL -> {
                                contaContratante = false
                                // A conta nova ainda não tem perfil: funções, ponto base e horários vêm antes das vagas (#1434).
                                destinoGuardado?.salvar(DestinoDaConta.FuncoesEHorarios)
                                navController.navigate(Rotas.CRIAR_PERFIL) {
                                    popUpTo(Rotas.CADASTRO) { inclusive = true }
                                }
                            }
                            PerfilDaConta.CONTRATANTE -> {
                                contaContratante = true
                                destinoGuardado?.salvar(DestinoDaConta.Contratante(casa = null))
                                // Como na abertura de quem ainda não tem casa: o Perfil (Sair, Excluir conta) fica como
                                // raiz e o cadastro da casa entra por cima; "Voltar" do cadastro leva ao Perfil.
                                navController.navigate(Rotas.PERFIL) {
                                    popUpTo(Rotas.CADASTRO) { inclusive = true }
                                }
                                navController.navigate(Rotas.CADASTRO_ESTABELECIMENTO)
                            }
                        }
                    },
                    aoExcluirConta = { navController.navigate(Rotas.EXCLUSAO_DE_CONTA) },
                    aoSair = ::sairDaConta,
                )
            }

            composable(Rotas.CRIAR_PERFIL) {
                RotaProtegida(guardaBiometrico) {
                    val koinDaCriacao = getKoin()
                    val destinoGuardado = remember(koinDaCriacao) { koinDaCriacao.getOrNull<DestinoGuardado>() }
                    val viewModel: FuncoesEHorariosViewModel = koinViewModel()
                    TelaFuncoesEHorarios(
                        viewModel = viewModel,
                        aoVoltar = null,
                        aoSalvo = {
                            destinoGuardado?.salvar(DestinoDaConta.Profissional)
                            papelDaRaiz = PapelDaRaiz.Profissional
                            // O servidor acabou de aceitar o perfil de profissional desta conta.
                            papelConfirmadoNoServidor = true
                            navController.navigate(Rotas.FEED) {
                                popUpTo(Rotas.CRIAR_PERFIL) { inclusive = true }
                            }
                        },
                        aoSair = ::sairDaConta,
                        aoExcluirConta = { navController.navigate(Rotas.EXCLUSAO_DE_CONTA) },
                    )
                }
            }

            composable(Rotas.FEED) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: FeedVagasViewModel = koinViewModel()
                    LaunchedEffect(viewModel) { viewModel.carregar() }
                    // HaRJJ0L0: relê ao voltar do segundo plano e com um push da conta, em silêncio (a lista não pisca). Sem o ponto central no Koin (testes de navegação que montam o próprio módulo), a rota segue sem a atualização.
                    getKoin().getOrNull<AtualizacaoAutomatica>()?.let { atualizacao ->
                        AtualizacaoAutomaticaDaLista(ListaAtualizavel.VAGAS, atualizacao) { viewModel.atualizarEmSilencio().join() }
                    }
                    val estadoFeed by viewModel.estado.collectAsStateWithLifecycle()
                    LaunchedEffect(estadoFeed.status) {
                        if (estadoFeed.status != StatusFeed.CARREGANDO) {
                            aoPronto?.invoke()
                        }
                    }
                    // Meus turnos, Candidaturas e Conta são abas da raiz (`AbasDaRaiz.kt`), como no iOS.
                    TelaFeedVagas(
                        viewModel = viewModel,
                        aoAbrirDetalhe = { vagaId -> navController.navigate(Rotas.detalhe(vagaId)) },
                        aoDefinirPontoBase = { navController.navigate(Rotas.PONTO_BASE) },
                        aoAbrirAjustesDeNotificacao = {
                            abrirForaDoApp(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, contextoDaNavegacao.packageName),
                                AvisoDeAberturaExterna.semAjustesDeNotificacao,
                            )
                        },
                    )
                }
            }

            composable(
                route = Rotas.DETALHE,
                deepLinks = listOf(navDeepLink { uriPattern = DeepLinks.DETALHE_VAGA }),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val vagaId = entrada.arguments?.getString("vagaId").orEmpty()
                    if (voltouSemIdentificador(vagaId, navController, rotaSemNadaEmbaixo)) return@RotaProtegida
                    // Só o feed conhece a lista de vagas; de qualquer outro lugar (candidaturas, link, aviso) a vaga é lida do servidor.
                    val feedAnterior = navController.previousBackStackEntry?.takeIf { it.destination.route == Rotas.FEED }?.let {
                        koinViewModel<FeedVagasViewModel>(viewModelStoreOwner = it)
                    }
                    val bloqueadosDaSessao = alvosBloqueadosDaSessao()
                    val estadoFeed = feedAnterior?.estado?.collectAsStateWithLifecycle()?.value
                    // Mantém a vaga inicial na entrada: getStateFlow acompanha a escrita no savedStateHandle se o feed a remover depois.
                    val jsonVagaSalva by entrada.savedStateHandle.getStateFlow<String?>(CHAVE_VAGA_SALVA, null)
                        .collectAsStateWithLifecycle()
                    val vagaSalva = remember(jsonVagaSalva) {
                        jsonVagaSalva?.let {
                            runCatching { ClienteSupabase.jsonFrila.decodeFromString(VagaAbertaDto.serializer(), it) }.getOrNull()
                        }
                    }
                    val vagaDaLista = estadoFeed?.let { feedAnterior.encontrarVagaPorId(vagaId) }
                    if (vagaSalva == null && vagaDaLista != null) {
                        entrada.savedStateHandle[CHAVE_VAGA_SALVA] =
                            ClienteSupabase.jsonFrila.encodeToString(VagaAbertaDto.serializer(), vagaDaLista)
                    }
                    val vaga: VagaAbertaDto? = vagaSalva ?: vagaDaLista
                    val aoVerMeuTurnoNoDetalhe: (String?) -> Unit = { turnoId ->
                        if (!turnoId.isNullOrBlank()) {
                            navController.navigate(Rotas.turnoAviso(turnoId))
                        } else {
                            navController.navigate(Rotas.MEUS_TURNOS) {
                                popUpTo(Rotas.FEED) { saveState = true }
                                launchSingleTop = true
                            }
                        }
                    }

                    if (vaga != null && bloqueadosDaSessao.bloqueia(vaga.estabelecimento)) {
                        // A casa foi bloqueada com a vaga da lista aberta: a mesma troca do detalhe aberto pelo id, logo abaixo.
                        TelaVagaIndisponivel(
                            motivo = MotivoIndisponibilidadeVaga.CASA_BLOQUEADA,
                            aoVoltarParaFeed = { voltarParaOFeed(navController) },
                        )
                    } else if (vaga != null) {
                        val viewModel: DetalheVagaViewModel = koinViewModel(parameters = { parametersOf(vaga) })
                        AoVoltarAInternet(statusConectividade) { viewModel.relerSeFaltou() }
                        Column {
                            if (estadoFeed?.emCache == true) Text(
                                "Disponibilidade não confirmada. Conecte-se e atualize o feed antes de se candidatar.",
                                modifier = Modifier.padding(16.dp),
                            )
                            TelaDetalheVaga(
                                viewModel = viewModel,
                                aoVoltar = voltarDoDetalhe,
                                aoAbrirPerfilDaCasa = { navController.navigate(Rotas.perfilDaCasa(it)) },
                                aoNavegarParaConfirmada = { vagaConfirmada, turnoId ->
                                    navegarComVaga(navController, Rotas.turnoConfirmado(vagaConfirmada.id, turnoId), vagaConfirmada)
                                },
                                aoNavegarParaConflito = { vagaConflito ->
                                    navegarComVaga(navController, Rotas.conflitoHorario(vagaConflito.id), vagaConflito)
                                },
                                aoNavegarParaVagaPreenchida = { vagaPreenchida ->
                                    navegarComVaga(navController, Rotas.vagaPreenchida(vagaPreenchida.id), vagaPreenchida)
                                },
                                aoNavegarParaVagaEncerrada = { vagaEncerrada ->
                                    feedAnterior?.retirarEncerrada(vagaEncerrada.id)
                                    navegarComVaga(navController, Rotas.vagaEncerrada(vagaEncerrada.id), vagaEncerrada)
                                },
                                aoNavegarParaContaSuspensa = {
                                    navController.navigate(Rotas.contaSuspensa())
                                },
                                aoNavegarParaFuncaoIncompativel = { vagaRecusada ->
                                    navegarComVaga(navController, Rotas.funcaoIncompativel(vagaRecusada.id), vagaRecusada)
                                },
                                aoVerMeuTurno = aoVerMeuTurnoNoDetalhe,
                                acoesDeSeguranca = { SegurancaDaCasa(vaga.estabelecimento, "vaga-$vagaId", navController, vagaId = vagaId) },
                            )
                        }
                    } else {
                        // L2-4: a vaga fora da lista (link, aviso, candidatura) é lida do servidor pelo id; 404 é "não encontrada".
                        val abertura: AberturaDeVagaViewModel = koinViewModel(parameters = { parametersOf(vagaId) })
                        // kNHS9OQ6: quem veio da aba Candidaturas volta para ela, como o iOS (`FluxoDoProfissional.swift:248-256`); o resto
                        // (link, aviso) segue para as vagas perto.
                        val daAbaCandidaturas = navController.previousBackStackEntry?.destination?.route == Rotas.MINHAS_CANDIDATURAS
                        TelaAberturaDeVaga(
                            viewModel = abertura,
                            aoVoltarParaFeed = {
                                if (daAbaCandidaturas) {
                                    navController.popBackStack()
                                } else {
                                    voltarParaOFeed(navController)
                                }
                            },
                            rotuloDoVoltar = TextosVagaIndisponivel.BOTAO_VER_MINHAS_CANDIDATURAS.takeIf { daAbaCandidaturas },
                            aoAbrirMeuTurno = { turnoId ->
                                val doAceite = entrada.savedStateHandle.get<String>(CHAVE_VAGA_DO_ACEITE)?.let {
                                    runCatching { ClienteSupabase.jsonFrila.decodeFromString(VagaAbertaDto.serializer(), it) }.getOrNull()
                                }
                                val semODetalhe: NavOptionsBuilder.() -> Unit = { popUpTo(entrada.destination.id) { inclusive = true } }
                                if (doAceite != null) {
                                    navegarComVaga(navController, Rotas.turnoConfirmado(vagaId, turnoId), doAceite, semODetalhe)
                                } else {
                                    navController.navigate(Rotas.turnoAviso(turnoId), semODetalhe)
                                }
                            },
                        ) { detalhe ->
                            // I1PonzKJ: vaga de estabelecimento que o profissional bloqueou nesta sessão não abre (iOS: `naoEncontradaView`);
                            // a leitura é estado, então bloquear com o detalhe aberto também o troca.
                            if (bloqueadosDaSessao.bloqueia(detalhe.estabelecimento)) {
                                TelaVagaIndisponivel(
                                    motivo = MotivoIndisponibilidadeVaga.CASA_BLOQUEADA,
                                    aoVoltarParaFeed = { voltarParaOFeed(navController) },
                                )
                            } else {
                            val viewModel: DetalheVagaViewModel = koinViewModel(parameters = { parametersOf(detalhe.paraVagaAberta(), detalhe) })
                            AoVoltarAInternet(statusConectividade) { viewModel.relerSeFaltou() }
                            // O aceite fica anotado na entrada até o "Turno confirmado!" aparecer: antes dele vem o pedido de notificação.
                            LaunchedEffect(viewModel) {
                                val aceito = viewModel.estado.first { it.turnoDoAceiteId != null }
                                if (!entrada.savedStateHandle.contains(CHAVE_VAGA_DO_ACEITE)) {
                                    entrada.savedStateHandle[CHAVE_VAGA_DO_ACEITE] =
                                        ClienteSupabase.jsonFrila.encodeToString(VagaAbertaDto.serializer(), aceito.vagaComOLugarLido)
                                }
                            }
                            TelaDetalheVaga(
                                viewModel = viewModel,
                                aoVoltar = voltarDoDetalhe,
                                aoAbrirPerfilDaCasa = { navController.navigate(Rotas.perfilDaCasa(it)) },
                                aoNavegarParaConfirmada = { vagaConfirmada, turnoId ->
                                    entrada.savedStateHandle[CHAVE_VAGA_DO_ACEITE] = ""
                                    navegarComVaga(navController, Rotas.turnoConfirmado(vagaConfirmada.id, turnoId), vagaConfirmada)
                                },
                                aoNavegarParaConflito = { vagaConflito ->
                                    navegarComVaga(navController, Rotas.conflitoHorario(vagaConflito.id), vagaConflito)
                                },
                                aoNavegarParaVagaPreenchida = { vagaPreenchida ->
                                    navegarComVaga(navController, Rotas.vagaPreenchida(vagaPreenchida.id), vagaPreenchida)
                                },
                                aoNavegarParaVagaEncerrada = { vagaEncerrada ->
                                    feedAnterior?.retirarEncerrada(vagaEncerrada.id)
                                    navegarComVaga(navController, Rotas.vagaEncerrada(vagaEncerrada.id), vagaEncerrada)
                                },
                                aoNavegarParaContaSuspensa = {
                                    navController.navigate(Rotas.contaSuspensa())
                                },
                                aoNavegarParaFuncaoIncompativel = { vagaRecusada ->
                                    navegarComVaga(navController, Rotas.funcaoIncompativel(vagaRecusada.id), vagaRecusada)
                                },
                                aoVerMeuTurno = aoVerMeuTurnoNoDetalhe,
                                acoesDeSeguranca = { SegurancaDaCasa(detalhe.estabelecimento, "vaga-$vagaId", navController, vagaId = vagaId) },
                            )
                            }
                        }
                    }
                }
            }

            composable(
                route = Rotas.PERFIL_DA_CASA,
                arguments = listOf(navArgument("estabelecimentoId") { type = NavType.StringType }),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty()
                    val viewModel: PerfilPublicoViewModel = koinViewModel(parameters = { parametersOf(estabelecimentoId) })
                    // O profissional só lê o perfil da casa: sem "Chamar", que é da casa chamando um profissional.
                    TelaPerfilPublico(
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                        acoesDeSeguranca = { perfil -> SegurancaDaCasa(perfil, "perfil-da-casa", navController) },
                    )
                }
            }

            composable(Rotas.VAGA_INDISPONIVEL) {
                RotaProtegida(guardaBiometrico) {
                    TelaVagaIndisponivel(
                        motivo = MotivoIndisponibilidadeVaga.NAO_ENCONTRADA,
                        aoVoltarParaFeed = { voltarParaOFeed(navController) },
                    )
                }
            }

            composable(
                route = Rotas.TURNO_CONFIRMADO,
                arguments = listOf(
                    navArgument("turnoId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val vagaId = entrada.arguments?.getString("vagaId").orEmpty()
                    val turnoId = entrada.arguments?.getString("turnoId")?.takeIf { it.isNotBlank() }
                    val vaga = vagaDaPilha(navController, entrada, vagaId)
                    // Quem recebe no local (`responsavel_local`), pelo cache do detalhe da vaga (o contato da candidatura é descontinuado).
                    // Falhou ou veio em branco: a tela mostra o nome da casa, como o iOS.
                    // O endereço da casa sem CNPJ só vem depois da confirmação: é nesta mesma leitura que ele chega.
                    val lidoDaVaga by produceState(initialValue = quemRecebeDasVagas?.noCache(vagaId), vagaId, quemRecebeDasVagas) {
                        quemRecebeDasVagas?.de(vagaId)?.let { value = it }
                    }
                    if (vaga != null) {
                        TelaTurnoConfirmado(
                            vaga = vaga,
                            quemRecebe = lidoDaVaga?.valor,
                            enderecoLiberado = lidoDaVaga?.endereco,
                            temTurnoEspecifico = turnoId != null,
                            aoVerMeusTurnos = {
                                val destino = if (turnoId != null) Rotas.turnoAviso(turnoId) else Rotas.MEUS_TURNOS
                                navController.navigate(destino) {
                                    popUpTo(Rotas.FEED) { saveState = true }
                                    launchSingleTop = true
                                }
                            },
                            aoVoltarAoFeed = {
                                navController.navigate(Rotas.FEED) {
                                    popUpTo(Rotas.FEED) { inclusive = true }
                                }
                            },
                        )
                    } else {
                        // Fallback se a vaga não estiver em memória: volta ao feed (só enquanto esta rota estiver no topo)
                        FallbackVoltarAoFeed(navController, entrada)
                    }
                }
            }

            composable(Rotas.CONFLITO_HORARIO) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val vagaId = entrada.arguments?.getString("vagaId").orEmpty()
                    val vaga = vagaDaPilha(navController, entrada, vagaId)
                    if (vaga != null) {
                        TelaConflitoHorario(
                            vaga = vaga,
                            aoVoltarAoFeed = { voltarParaOFeed(navController) },
                        )
                    } else {
                        FallbackVoltarAoFeed(navController, entrada)
                    }
                }
            }

            composable(Rotas.FUNCAO_INCOMPATIVEL) {
                RotaProtegida(guardaBiometrico) {
                    TelaFuncaoIncompativel(
                        // Como o iOS (`ajustarFuncoes` reabre a vaga): o resultado sai da pilha, e salvar ou voltar das
                        // funções devolve a pessoa ao detalhe da vaga, para tentar de novo.
                        aoAjustarFuncoes = {
                            navController.navigate(Rotas.FUNCOES_E_HORARIOS) {
                                popUpTo(Rotas.FUNCAO_INCOMPATIVEL) { inclusive = true }
                            }
                        },
                        aoVoltarAoFeed = { voltarParaOFeed(navController) },
                    )
                }
            }

            composable(Rotas.VAGA_PREENCHIDA) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val vagaId = entrada.arguments?.getString("vagaId").orEmpty()
                    val vaga = vagaDaPilha(navController, entrada, vagaId)
                    val modo = if (vaga?.modo == "selecao") ModoPreenchimentoVaga.SELECAO else ModoPreenchimentoVaga.URGENCIA
                    val aoVoltarParaFeed = { voltarParaOFeed(navController) }
                    // Como o iOS: o resultado com a "Vaga original". Sem a vaga em memória, fica a tela de vaga indisponível do aviso.
                    if (vaga != null) {
                        TelaVagaPerdida(motivo = MotivoDaVagaPerdida.PREENCHIDA, vaga = vaga, modo = modo, aoVoltarAoFeed = aoVoltarParaFeed)
                    } else {
                        TelaVagaIndisponivel(motivo = MotivoIndisponibilidadeVaga.PREENCHIDA, modo = modo, aoVoltarParaFeed = aoVoltarParaFeed)
                    }
                }
            }

            composable(Rotas.VAGA_ENCERRADA) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val vagaId = entrada.arguments?.getString("vagaId").orEmpty()
                    val vaga = vagaDaPilha(navController, entrada, vagaId)
                    val aoVoltarParaFeed = { voltarParaOFeed(navController) }
                    if (vaga != null) {
                        TelaVagaPerdida(motivo = MotivoDaVagaPerdida.ENCERRADA, vaga = vaga, aoVoltarAoFeed = aoVoltarParaFeed)
                    } else {
                        TelaVagaIndisponivel(motivo = MotivoIndisponibilidadeVaga.ENCERRADA, aoVoltarParaFeed = aoVoltarParaFeed)
                    }
                }
            }

            composable(Rotas.TURNO_NAO_ENCONTRADO) {
                RotaProtegida(guardaBiometrico) {
                    TelaTurnoNaoEncontrado(
                        aoVoltar = { navController.popBackStack() },
                        aoVerMeusTurnos = {
                            navController.navigate(Rotas.MEUS_TURNOS) {
                                popUpTo(Rotas.MEUS_TURNOS) { inclusive = true }
                            }
                        },
                    )
                }
            }

            composable(
                route = Rotas.TURNO_AVISO,
                deepLinks = listOf(navDeepLink { uriPattern = DeepLinks.TURNO_AVISO }),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val turnoId = entrada.arguments?.getString("turnoId").orEmpty()
                    if (voltouSemIdentificador(turnoId, navController, rotaSemNadaEmbaixo)) return@RotaProtegida
                    val viewModel: MeusTurnosViewModel = koinViewModel()
                    ComATelaAVista(viewModel)
                    val estado by viewModel.estado.collectAsStateWithLifecycle()
                    // I1PonzKJ: o turno de uma casa que o profissional bloqueou nesta sessão diz isso (estado: bloquear com a lista aberta também vale).
                    val estabelecimentosBloqueados = alvosBloqueadosDaSessao().idsDeEstabelecimentos()

                    LaunchedEffect(turnoId) { viewModel.carregar() }

                    val chaveConsumoFoco = "turno_aviso_foco_consumido_$turnoId"
                    var focoInicialConsumido by remember(turnoId) {
                        mutableStateOf(entrada.savedStateHandle.get<Boolean>(chaveConsumoFoco) == true)
                    }
                    val consumirFocoInicial = {
                        focoInicialConsumido = true
                        entrada.savedStateHandle[chaveConsumoFoco] = true
                    }

                    when (estado.status) {
                        StatusMeusTurnos.CARREGANDO -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Carregando...",
                                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        StatusMeusTurnos.SUCESSO -> {
                            val turnoEncontrado = estado.agendados.any { it.turnoId == turnoId } ||
                                estado.historicoCompleto.any { it.turnoId == turnoId }
                            if (turnoEncontrado) {
                                ComConfirmacaoPorCodigo(
                                    habilitada = checkinPorCodigoHabilitado,
                                    aoPresencaVerificada = { viewModel.carregar() },
                                ) {
                                    TelaMeusTurnos(
                                        viewModel = viewModel,
                                        criarCheckinViewModel = { turno ->
                                            // C0-7: um check-in por turno (key), com o ponto da vaga para medir a distância.
                                            koinViewModel(key = "checkin-${turno.turnoId}", parameters = { parametersOf(turno.turnoId, turno.pontoDaVaga) })
                                        },
                                        aoAbrirAvaliacao = { id -> navController.navigate(Rotas.avaliacao(id)) },
                                        aoDenunciarEstabelecimento = denunciarCasa,
                                        estabelecimentosBloqueados = estabelecimentosBloqueados,
                                        aoPedirSuporte = pedirSuporte,
                                        aoAvisarACaminho = { turno -> viewModel.avisarACaminho(turno) },
                                        turnoId = turnoId,
                                        focoInicialJaConsumido = focoInicialConsumido,
                                        aoConsumirFocoInicial = consumirFocoInicial,
                                    )
                                }
                            } else if (turnoId in estado.naoLidos) {
                                // Veio na resposta e não deu para ler: existe, e tentar de novo pode abrir.
                                TelaTurnoSemConexao(
                                    aoVoltar = { navController.popBackStack() },
                                    aoTentarNovamente = { viewModel.carregar() },
                                    mensagem = TextosMeusTurnos.FALHA_AO_CARREGAR,
                                )
                            } else if (estado.emCache || estado.mensagemErro != null) {
                                // Só a resposta do servidor, e agora, autoriza dizer "não encontramos".
                                TelaTurnoSemConexao(aoVoltar = { navController.popBackStack() }, aoTentarNovamente = { viewModel.carregar() })
                            } else {
                                TelaTurnoNaoEncontrado(
                                    aoVoltar = { navController.popBackStack() },
                                    aoVerMeusTurnos = {
                                        navController.navigate(Rotas.MEUS_TURNOS) {
                                            popUpTo(Rotas.MEUS_TURNOS) { inclusive = true }
                                        }
                                    },
                                )
                            }
                        }
                        StatusMeusTurnos.VAZIO -> if (estado.mensagemErro != null) {
                            TelaTurnoSemConexao(aoVoltar = { navController.popBackStack() }, aoTentarNovamente = { viewModel.carregar() })
                        } else {
                            TelaTurnoNaoEncontrado(
                                aoVoltar = { navController.popBackStack() },
                                aoVerMeusTurnos = {
                                    navController.navigate(Rotas.MEUS_TURNOS) {
                                        popUpTo(Rotas.MEUS_TURNOS) { inclusive = true }
                                    }
                                },
                            )
                        }
                        StatusMeusTurnos.ERRO -> {
                            // Não transforma erro de conexão em "não encontrado" (DestinosDoAviso.swift:208)
                            ComConfirmacaoPorCodigo(
                                habilitada = checkinPorCodigoHabilitado,
                                aoPresencaVerificada = { viewModel.carregar() },
                            ) {
                                TelaMeusTurnos(
                                    viewModel = viewModel,
                                    criarCheckinViewModel = { turno ->
                                        // C0-7: um check-in por turno (key), com o ponto da vaga para medir a distância.
                                        koinViewModel(key = "checkin-${turno.turnoId}", parameters = { parametersOf(turno.turnoId, turno.pontoDaVaga) })
                                    },
                                    aoAbrirAvaliacao = { id -> navController.navigate(Rotas.avaliacao(id)) },
                                    aoDenunciarEstabelecimento = denunciarCasa,
                                    estabelecimentosBloqueados = estabelecimentosBloqueados,
                                    aoPedirSuporte = pedirSuporte,
                                    aoAvisarACaminho = { turno -> viewModel.avisarACaminho(turno) },
                                )
                            }
                        }
                    }
                }
            }

            composable(
                route = Rotas.MEUS_TURNOS,
                deepLinks = listOf(navDeepLink { uriPattern = DeepLinks.MEUS_TURNOS }),
            ) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: MeusTurnosViewModel = koinViewModel()
                    ComATelaAVista(viewModel)
                    LaunchedEffect(viewModel) { viewModel.carregar() }
                    // I1PonzKJ: o turno de uma casa que o profissional bloqueou nesta sessão diz isso (estado: bloquear com a lista aberta também vale).
                    val estabelecimentosBloqueados = alvosBloqueadosDaSessao().idsDeEstabelecimentos()
                    getKoin().getOrNull<AtualizacaoAutomatica>()?.let { atualizacao ->
                        AtualizacaoAutomaticaDaLista(ListaAtualizavel.MEUS_TURNOS, atualizacao) { viewModel.atualizarSemPiscar().join() }
                    }
                    ComConfirmacaoPorCodigo(
                        habilitada = checkinPorCodigoHabilitado,
                        aoPresencaVerificada = { viewModel.carregar() },
                    ) {
                        TelaMeusTurnos(
                            viewModel = viewModel,
                            criarCheckinViewModel = { turno ->
                                // C0-7: um check-in por turno (key; antes todos os cartões dividiam um só), com o ponto
                                // da vaga (`VagaResumo.ponto`), para medir a distância até ela (RN06).
                                koinViewModel(key = "checkin-${turno.turnoId}", parameters = { parametersOf(turno.turnoId, turno.pontoDaVaga) })
                            },
                            aoAbrirAvaliacao = { turnoId -> navController.navigate(Rotas.avaliacao(turnoId)) },
                            aoDenunciarEstabelecimento = denunciarCasa,
                            estabelecimentosBloqueados = estabelecimentosBloqueados,
                            aoPedirSuporte = pedirSuporte,
                            aoAvisarACaminho = { turno -> viewModel.avisarACaminho(turno) },
                            // Raiz com aba: abre sem título de página (a aba já diz onde a pessoa está).
                            comTitulo = false,
                        )
                    }
                }
            }

            composable(Rotas.AVALIACAO) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val turnoId = entrada.arguments?.getString("turnoId").orEmpty()
                    val viewModel: AvaliacaoViewModel = koinViewModel()
                    TelaAvaliacao(
                        turnoId = turnoId,
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                    )
                }
            }

            composable(
                route = Rotas.AVALIACAO_DO_CONTRATANTE,
                arguments = listOf(
                    navArgument("estabelecimentoId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val turnoId = entrada.arguments?.getString("turnoId").orEmpty()
                    val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId")
                    val viewModel: AvaliacaoViewModel = koinViewModel()
                    TelaAvaliacaoDoContratante(
                        turnoId = turnoId,
                        estabelecimentoId = estabelecimentoId,
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                    )
                }
            }

            composable(
                route = Rotas.OCORRENCIA,
                // O relato é sempre de um turno: sem a chave dele na consulta, o link não é reconhecido.
                arguments = listOf(navArgument("turnoId") { type = NavType.StringType }),
                deepLinks = listOf(navDeepLink { uriPattern = DeepLinks.SUPORTE }),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val turnoId = entrada.arguments?.getString("turnoId").orEmpty()
                    if (voltouSemIdentificador(turnoId, navController, rotaSemNadaEmbaixo)) return@RotaProtegida
                    val viewModel: OcorrenciaTurnoViewModel = koinViewModel(parameters = { parametersOf(turnoId) })
                    val contexto = LocalContext.current
                    TelaOcorrencia(
                        viewModel = viewModel,
                        emailDeSuporte = EnderecosOficiais.padrao.emailSuporte,
                        // O relato só existe no corpo deste e-mail (nunca sobe numa RPC): sem app de e-mail, a tela avisa e mantém o relato.
                        aoAbrirEmailDeSuporte = { pedido ->
                            abrirExterno(contexto, intentDoEmailDeSuporte(EnderecosOficiais.padrao.emailSuporte, turnoId, pedido))
                        },
                        aoLigar = { numero -> abrirForaDoApp(intentParaLigar(numero), AvisoDeAberturaExterna.semTelefone(numero)) },
                        aoVoltar = { navController.popBackStack() },
                    )
                }
            }

            composable(Rotas.DESBLOQUEIO) {
                if (!biometriaHabilitada) {
                    // C0-11 (P2 do Lince no #854): com a trava desligada não há desbloqueio, mas o Android ainda restaura
                    // uma pilha salva nesta rota (processo morto, rotação). Não desenha a tela, que pediria a digital
                    // sozinha, e segue para o destino normal da conta.
                    LaunchedEffect(Unit) {
                        navController.navigate(destinoInicial) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                    return@composable
                }
                LaunchedEffect(Unit) {
                    aoPronto?.invoke()
                }
                TelaDesbloqueioBiometrico(
                    aoDesbloquear = {
                        val liberado = guardaBiometrico.aoDesbloquearComSucesso()
                        // Sem deep link pendente a guarda devolve o feed: a casa não pode cair nele (#783).
                        val destino = if (liberado == Rotas.FEED && avaliadorDeDestino != null) Rotas.ABERTURA else liberado
                        navController.navigate(destino) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    aoEntrarComOutraConta = { irParaEntrada() },
                    armazenamentoDeSessao = armazenamentoDeSessao,
                )
            }

            composable(Rotas.PERFIL) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: PerfilViewModel = koinViewModel()
                    LaunchedEffect(viewModel) { viewModel.carregar() }
                    var casasConsultadas by remember { mutableStateOf<CasasDaConta>(CasasDaConta.Desconhecidas) }
                    // Refaz a consulta das casas sem esperar a rota ser recriada (Tentar novamente, retomada e volta da rede).
                    var tentativaDasCasas by remember { mutableIntStateOf(0) }
                    LaunchedEffect(servicoMembros, casaEscolhidaId, tentativaDasCasas) { casasConsultadas = buscarCasasDaConta(servicoMembros, casaEscolhidaId) }
                    val estadoDoPerfil by viewModel.estado.collectAsStateWithLifecycle()
                    // Casas indisponíveis, mas a conta (minha_conta) já disse que é profissional: ele não tem casa mesmo, então
                    // segue como profissional (atalhos e "Definir ponto base"). Sem a conta (ainda não chegou ou também
                    // falhou) o papel é desconhecido e vale `Indisponivel`. Contratante não muda.
                    val casas = if (casasConsultadas == CasasDaConta.Indisponivel && estadoDoPerfil.ehProfissional) {
                        CasasDaConta.Desconhecidas
                    } else {
                        casasConsultadas
                    }
                    // A recuperação olha a consulta crua: o profissional também refaz as casas quando elas falharam.
                    val precisaRecuperar by rememberUpdatedState(casasConsultadas == CasasDaConta.Indisponivel || estadoDoPerfil.status == StatusPerfil.ERRO)
                    // Perfil e casas são consultas separadas: recuperar uma sem a outra deixava o menu errado (QA 17/12).
                    val recarregarPerfilECasas: () -> Unit = {
                        viewModel.carregar()
                        tentativaDasCasas++
                    }
                    // Volta da rede: só conta a passagem de "sem conexão" para "conectado" enquanto esta tela está aberta.
                    var estavaSemConexao by remember { mutableStateOf(statusConectividade == StatusConectividade.SEM_CONEXAO) }
                    LaunchedEffect(statusConectividade) {
                        if (statusConectividade == StatusConectividade.SEM_CONEXAO) {
                            estavaSemConexao = true
                        } else if (estavaSemConexao) {
                            estavaSemConexao = false
                            if (precisaRecuperar) recarregarPerfilECasas()
                        }
                    }
                    // Retomada: a primeira é a própria abertura da tela, que já carregou; só as seguintes (voltar do segundo plano) refazem.
                    var jaAbriu by remember { mutableStateOf(false) }
                    LifecycleResumeEffect(Unit) {
                        if (jaAbriu && precisaRecuperar) recarregarPerfilECasas()
                        jaAbriu = true
                        onPauseOrDispose {}
                    }
                    val primeiraCasa = casas as? CasasDaConta.Primeira
                    // L2-5 e L2-6: "Pessoas e locais bloqueados" é dos dois papéis; contestar o despacho é só do profissional
                    // (mesma regra de `casas` das outras entradas dele). São linhas do grupo da conta, no Perfil.
                    val atalhosDaConta = listOfNotNull(
                        AtalhoDaConta(androidx.compose.ui.res.stringResource(br.com.frila.feature.perfil.R.string.aparencia_titulo), "perfil-aparencia") { navController.navigate(Rotas.APARENCIA) },
                        AtalhoDaConta("Senha da conta", ENTRADA_SENHA_DA_CONTA) { navController.navigate(Rotas.definirSenha(origem = "perfil")) },
                        if (casas == CasasDaConta.Desconhecidas) {
                            AtalhoDaConta(TextosContestarDespacho.TITULO, ENTRADA_CONTESTAR_DESPACHO) { navController.navigate(Rotas.CONTESTAR_DESPACHO) }
                        } else {
                            null
                        },
                        AtalhoDaConta(TextosBloqueios.TITULO, ENTRADA_BLOQUEIOS) { navController.navigate(Rotas.BLOQUEIOS) },
                        // RF19: a escala do evento é da casa; entra ao lado de "Publicar vaga", que continua como está.
                        primeiraCasa?.let { casa ->
                            AtalhoDaConta(TextosEscala.ENTRADA, ENTRADA_PUBLICAR_ESCALA) { navController.navigate(Rotas.publicarEscala(casa.id)) }
                        },
                        // RF21: só o administrador vê a equipe da casa; o operador não tem esta linha (o servidor recusaria).
                        primeiraCasa?.takeIf { it.papel?.podeGerenciarEquipe == true }?.let { casa ->
                            AtalhoDaConta(TextosEquipeDaCasa.ENTRADA_EQUIPE, ENTRADA_EQUIPE_DA_CASA) { navController.navigate(Rotas.equipeDaCasa(casa.id)) }
                        },
                        // rUFapFEL: o histórico e o extrato (CSV) da casa; o servidor recusa quem não é membro, e `primeiraCasa` já é membro.
                        primeiraCasa?.let { casa ->
                            AtalhoDaConta(TextosHistoricoDeTurnos.TITULO, ENTRADA_HISTORICO_DA_CASA) { navController.navigate(Rotas.historicoDeTurnosDaCasa(casa.id)) }
                        },
                        primeiraCasa?.takeIf { it.total > 1 }?.let { casa ->
                            AtalhoDaConta(TextosEquipeDaCasa.ENTRADA_TROCAR, ENTRADA_TROCAR_DE_CASA) { navController.navigate(Rotas.trocarDeCasa(casa.id)) }
                        },
                        // Sem deep link: quem recebeu o link cola aqui. Só contas de contratante (com casa ou a caminho da primeira).
                        if (casas is CasasDaConta.Primeira || casas == CasasDaConta.Nenhuma) {
                            AtalhoDaConta(TextosEquipeDaCasa.ENTRADA_CONVITE, ENTRADA_TENHO_UM_CONVITE) { navController.navigate(Rotas.TENHO_UM_CONVITE) }
                        } else {
                            null
                        },
                    )
                    var relatoriosDeFalhasAtivados by remember { mutableStateOf(gerenciadorConsentimento.coletaAtiva()) }
                    // UdW2cdnZ: com a chave foto_de_perfil desligada, quem já tem foto ainda pode abrir a tela para removê-la (paridade iOS).
                    val servicoMidiaFoto = org.koin.compose.getKoin().getOrNull<br.com.frila.core.rede.ServicoMidia>()
                    var temFotoGuardada by remember(fotoDePerfilHabilitada, casas, servicoMidiaFoto) { mutableStateOf(false) }
                    LaunchedEffect(fotoDePerfilHabilitada, casas, servicoMidiaFoto) {
                        temFotoGuardada = if (!fotoDePerfilHabilitada && casas == CasasDaConta.Desconhecidas && servicoMidiaFoto != null) {
                            runCatching {
                                servicoMidiaFoto.minhasMidias().any {
                                    it.tipo == "foto_perfil" && it.estabelecimentoId == null && it.estado != "removida"
                                }
                            }.getOrDefault(false)
                        } else {
                            false
                        }
                    }
                    TelaPerfil(
                        viewModel = viewModel,
                        atalhosExtras = atalhosDaConta,
                        resumoDaCasa = primeiraCasa?.let { casa ->
                            ResumoDaCasa(
                                nome = casa.nome,
                                tipoRotulo = TipoEstabelecimento.entries.firstOrNull { it.chave == casa.tipo }?.rotulo,
                                acessoRotulo = when (casa.papel) {
                                    PapelMembro.ADMINISTRADOR -> "Administrador"
                                    PapelMembro.OPERADOR -> "Operador"
                                    null -> null
                                },
                                reputacao = casa.reputacao,
                            )
                        },
                        manterAtalhosDeContratanteNoErro = primeiraCasa != null,
                        atalhosIndisponiveis = casas == CasasDaConta.Indisponivel,
                        aoTentarNovamente = recarregarPerfilECasas,
                        relatoriosDeFalhasAtivados = if (gerenciadorConsentimento.recursoHabilitado) relatoriosDeFalhasAtivados else false,
                        aoAlternarRelatoriosDeFalhas = if (gerenciadorConsentimento.recursoHabilitado) {
                            { ligado ->
                                gerenciadorConsentimento.definirConsentimento(ligado)
                                relatoriosDeFalhasAtivados = gerenciadorConsentimento.coletaAtiva()
                            }
                        } else {
                            null
                        },
                        aoDeslogar = { irParaEntrada() },
                        aoAbrirAjuda = { navController.navigate(Rotas.AJUDA) },
                        aoAbrirExclusaoDeConta = { navController.navigate(Rotas.EXCLUSAO_DE_CONTA) },
                        aoAbrirEquipe = primeiraCasa?.let { casa ->
                            { navController.navigate(Rotas.equipe(casa.id)) }
                        },
                        aoPublicarVaga = primeiraCasa?.let { casa ->
                            { navController.navigate(Rotas.publicarVaga(casa.id)) }
                        },
                        // Com as abas da casa, "Minhas vagas" é a primeira aba: o atalho do Perfil sai.
                        aoMinhasVagas = primeiraCasa?.takeIf { papelDaRaiz !is PapelDaRaiz.Contratante }?.let { casa ->
                            { navController.navigate(Rotas.minhasVagas(casa.id, casa.nome)) }
                        },
                        aoCadastrarEstabelecimento = if (casas == CasasDaConta.Nenhuma) {
                            { navController.navigate(Rotas.CADASTRO_ESTABELECIMENTO) }
                        } else {
                            null
                        },
                        // Busca de profissionais (tela provisória): só para quem é membro de uma casa e com a chave ligada.
                        aoEncontrarProfissional = if (buscaProfissionaisHabilitada && primeiraCasa != null) {
                            { navController.navigate(RotasChamadaCasa.buscar(primeiraCasa.id)) }
                        } else {
                            null
                        },
                        // Chamadas recebidas e preferências de chamada são do profissional (como `suportaChamadaDireta` no iOS): quem tem
                        // casa, ou pode cadastrar uma, é contratante e não vê os atalhos. Só `Desconhecidas` (conta de
                        // profissional recebe `perfil_incompativel` da lista de casas) os mostra.
                        aoAbrirChamadasRecebidas = if (chamadaDiretaHabilitada && casas == CasasDaConta.Desconhecidas) {
                            { navController.navigate(RotasChamadaProfissional.RECEBIDAS) }
                        } else {
                            null
                        },
                        aoAbrirChamadasDiretas = if (chamadaDiretaHabilitada && casas == CasasDaConta.Desconhecidas) {
                            { navController.navigate(RotasChamadaProfissional.PREFERENCIAS) }
                        } else {
                            null
                        },
                        // L1-7c: apresentação e foto são do profissional, como as preferências de chamada (mesma regra de `casas`).
                        aoAbrirApresentacao = if (perfilRicoHabilitado && casas == CasasDaConta.Desconhecidas) {
                            { navController.navigate(Rotas.APRESENTACAO) }
                        } else {
                            null
                        },
                        // UdW2cdnZ: com a chave desligada, quem já tem foto ainda precisa poder abrir a tela para removê-la (paridade iOS).
                        aoAbrirFotoDePerfil = if ((fotoDePerfilHabilitada || temFotoGuardada) && casas == CasasDaConta.Desconhecidas) {
                            { navController.navigate(Rotas.FOTO_DE_PERFIL) }
                        } else {
                            null
                        },
                        fotoDePerfilHabilitada = fotoDePerfilHabilitada,
                        // O ponto base é do profissional (mesma regra de `casas`). Sem chave: sem ele a lista de vagas não abre.
                        aoAbrirPontoBase = if (casas == CasasDaConta.Desconhecidas) {
                            { navController.navigate(Rotas.PONTO_BASE) }
                        } else {
                            null
                        },
                        aoAbrirFuncoesEHorarios = if (casas == CasasDaConta.Desconhecidas) {
                            { navController.navigate(Rotas.FUNCOES_E_HORARIOS) }
                        } else {
                            null
                        },
                        aoAbrirHistoricoTurnos = { navController.navigate(Rotas.HISTORICO_TURNOS) },
                        aoAbrirPorQueReceboVagas = if (casas == CasasDaConta.Desconhecidas) {
                            { navController.navigate(Rotas.POR_QUE_RECEBO_VAGAS) }
                        } else {
                            null
                        },
                    )
                }
            }

            // Ao salvar, volta para quem abriu: a lista de vagas recarrega sozinha ao reaparecer.
            composable(Rotas.PONTO_BASE) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: PontoBaseViewModel = koinViewModel()
                    TelaPontoBase(
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                        aoSalvo = { navController.popBackStack() },
                    )
                }
            }

            composable(Rotas.FUNCOES_E_HORARIOS) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: FuncoesEHorariosViewModel = koinViewModel()
                    TelaFuncoesEHorarios(
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                        aoSalvo = { navController.popBackStack() },
                    )
                }
            }

            composable(Rotas.HISTORICO_TURNOS) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: HistoricoDeTurnosViewModel = koinViewModel()
                    TelaHistoricoDeTurnos(
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                    )
                }
            }

            composable(
                route = Rotas.HISTORICO_TURNOS_DA_CASA,
                arguments = listOf(navArgument("estabelecimentoId") { type = NavType.StringType }),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty()
                    val viewModel: HistoricoDeTurnosViewModel = koinViewModel(parameters = { parametersOf(estabelecimentoId) })
                    TelaHistoricoDeTurnos(
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                    )
                }
            }

            composable(Rotas.POR_QUE_RECEBO_VAGAS) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: PorQueReceboVagasViewModel = koinViewModel()
                    TelaPorQueReceboVagas(
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                        aoContestar = { navController.navigate(Rotas.CONTESTAR_DESPACHO) },
                    )
                }
            }

            composable(Rotas.APRESENTACAO) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: ApresentacaoERegioesViewModel = koinViewModel()
                    TelaApresentacaoERegioes(viewModel = viewModel, aoVoltar = { navController.popBackStack() })
                }
            }

            composable(Rotas.FOTO_DE_PERFIL) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: FotoDePerfilViewModel = koinViewModel()
                    TelaFotoDePerfilConectada(
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                        recursoLigado = fotoDePerfilHabilitada,
                    )
                }
            }

            composable(Rotas.DOCUMENTO) {
                RotaProtegida(guardaBiometrico) {
                    if (loginDocumentoAtivo) {
                        val vm: br.com.frila.feature.conta.DocumentoPendenteViewModel = koinViewModel()
                        val estado by vm.estado.collectAsStateWithLifecycle()
                        LaunchedEffect(estado.concluido, estado.suspensa, estado.semConta, estado.semSessao) {
                            val destino = when {
                                estado.suspensa -> Rotas.contaSuspensa()
                                estado.semSessao -> { armazenamentoDeSessao.limparSessao(); Rotas.ENTRADA }
                                estado.semConta -> Rotas.CADASTRO
                                estado.concluido -> if (avaliadorDeDestino != null) Rotas.ABERTURA else Rotas.FEED
                                else -> null
                            }
                            if (destino != null) navController.navigate(destino) { popUpTo(Rotas.DOCUMENTO) { inclusive = true } }
                        }
                        br.com.frila.feature.conta.TelaDocumentoPendente(vm,
                            aoSair = ::sairDaConta,
                            aoExcluir = { navController.navigate(Rotas.EXCLUSAO_DE_CONTA) })
                    } else {
                        LaunchedEffect(Unit) {
                            navController.navigate(if (avaliadorDeDestino != null) Rotas.ABERTURA else Rotas.FEED) {
                                popUpTo(Rotas.DOCUMENTO) { inclusive = true }
                            }
                        }
                    }
                }
            }

            composable(Rotas.EXCLUSAO_DE_CONTA) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: ExclusaoDeContaViewModel = koinViewModel()
                    val estado by viewModel.estado.collectAsStateWithLifecycle()
                    DisposableEffect(viewModel) {
                        val temRecado = { viewModel.estado.value.let { it.excluindo || it.concluida || it.mensagemErro != null } }
                        exclusaoTemRecado.value = temRecado
                        onDispose { if (exclusaoTemRecado.value === temRecado) exclusaoTemRecado.value = null }
                    }
                    // Sessão já limpa por `aoConcluir`; sai da árvore autenticada para a tela que conta o que aconteceu. Se outra conta
                    // entrou com o pedido no ar, a sessão é dela e ninguém é tirado de onde está: esta tela só avisa.
                    LaunchedEffect(estado.concluida) {
                        if (estado.concluida && !estado.outraContaNoAparelho) sairPara(Rotas.contaExcluida(estado.resultado?.turnosCancelados))
                    }
                    TelaExclusaoDeConta(
                        viewModel = viewModel,
                        // Sem sessão, embaixo só há tela que falha.
                        aoVoltar = { if (armazenamentoDeSessao.estaAutenticado()) navController.popBackStack() else irParaEntrada() },
                    )
                }
            }

            composable(
                route = Rotas.CONTA_EXCLUIDA,
                arguments = listOf(navArgument("turnos") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { entrada ->
                TelaContaExcluida(
                    turnosCancelados = entrada.arguments?.getString("turnos")?.toIntOrNull(),
                    aoVoltarParaEntrada = ::irParaEntrada,
                )
            }

            composable(
                route = Rotas.CONTA_SUSPENSA,
                arguments = listOf(
                    navArgument("motivo") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("desde") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) {
                // L2-5: a tela lê `situacao_da_conta` (motivo, data, contestação já aberta). Conta reativada: reavalia a abertura, que a leva ao destino de sempre.
                val aoReativar: () -> Unit = {
                    navController.navigate(if (avaliadorDeDestino != null) Rotas.ABERTURA else Rotas.FEED) {
                        popUpTo(Rotas.CONTA_SUSPENSA) { inclusive = true }
                    }
                }
                val viewModel: ContaSuspensaViewModel = koinViewModel(parameters = { parametersOf(aoReativar) })
                val koin = getKoin()
                val exportacao = androidx.lifecycle.viewmodel.compose.viewModel {
                    ExportarDadosViewModel(exportarMeusDados = { koin.get<ServicoConta>().exportarMeusDados() })
                }
                TelaContaSuspensaComContestacao(
                    itemExportarDados = { ItemExportarDados(exportacao) },
                    viewModel = viewModel,
                    emailSuporte = EnderecosOficiais.padrao.emailSuporte,
                    aoContatarSuporte = { email ->
                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        abrirForaDoApp(intent, AvisoDeAberturaExterna.semEmail(email))
                    },
                    aoSair = ::sairDaConta,
                    aoExcluirConta = { navController.navigate(Rotas.EXCLUSAO_DE_CONTA) },
                )
            }

            composable(Rotas.CONTESTAR_DESPACHO) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: ContestarDespachoViewModel = koinViewModel()
                    TelaContestarDespacho(viewModel = viewModel, aoVoltar = { navController.popBackStack() })
                }
            }

            composable(Rotas.BLOQUEIOS) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: BloqueiosViewModel = koinViewModel()
                    TelaBloqueios(viewModel = viewModel, aoVoltar = { navController.popBackStack() })
                }
            }

            composable(
                route = Rotas.DENUNCIA,
                arguments = listOf(
                    navArgument("alvoTipo") { type = NavType.StringType },
                    navArgument("alvoId") { type = NavType.StringType },
                    navArgument("turnoId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("chamadaId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("fotoId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("vagaId") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val alvoTipo = TipoDeAlvo.entries.firstOrNull { it.chave == entrada.arguments?.getString("alvoTipo") }
                    val alvoId = entrada.arguments?.getString("alvoId").orEmpty()
                    if (alvoTipo == null || alvoId.isEmpty()) {
                        // Rota montada à mão com um tipo fora do contrato: não há quem denunciar.
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    } else {
                        val turnoId = entrada.arguments?.getString("turnoId")
                        val chamadaId = entrada.arguments?.getString("chamadaId")
                        val fotoId = entrada.arguments?.getString("fotoId")
                        val vagaId = entrada.arguments?.getString("vagaId")
                            ?: entrada.savedStateHandle.get<String>("vagaId")
                        vagaId?.let { entrada.savedStateHandle["vagaId"] = it }
                        val viewModel: DenunciaViewModel = koinViewModel(
                            parameters = { parametersOf(alvoTipo, alvoId, turnoId, chamadaId, fotoId, vagaId, entrada.savedStateHandle) },
                        )
                        TelaDenuncia(
                            viewModel = viewModel,
                            aoFechar = { navController.popBackStack() },
                            aoLigar = { numero ->
                                abrirForaDoApp(intentParaLigar(numero), AvisoDeAberturaExterna.semTelefone(numero))
                            },
                        )
                    }
                }
            }

            composable(
                route = Rotas.EQUIPE,
                arguments = listOf(navArgument("estabelecimentoId") { type = NavType.StringType }),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty()
                    val viewModel: EquipeDeConfiancaViewModel = koinViewModel(
                        parameters = { parametersOf(estabelecimentoId) },
                    )
                    // A tela relê sozinha a cada aparição: só a volta do segundo plano e o push entram (`.nunca` do iOS).
                    getKoin().getOrNull<AtualizacaoAutomatica>()?.let { atualizacao ->
                        AtualizacaoAutomaticaDaLista(ListaAtualizavel.EQUIPE_DE_CONFIANCA, atualizacao, AtualizacaoAoAparecer.NUNCA) {
                            viewModel.atualizarEmSilencio().join()
                        }
                    }
                    // I1PonzKJ: quem a pessoa bloqueou nesta sessão some da lista já carregada (o servidor o tirou da equipe, B-022).
                    val bloqueados = alvosBloqueadosDaSessao()
                    TelaEquipeDeConfianca(
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                        estaBloqueado = { perfil -> bloqueados.bloqueia(perfil) },
                        aoChamarDeNovo = if (chamadaDiretaHabilitada) {
                            { profissional ->
                                navController.navigate(RotasChamadaCasa.chamar(estabelecimentoId, profissional.id))
                            }
                        } else {
                            null
                        },
                        // Denúncia sem turno associado: o alvo é o perfil público do membro da equipe.
                        aoDenunciar = { profissional ->
                            navController.navigate(Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, profissional.id, fotoId = profissional.fotoId))
                        },
                    )
                }
            }

            rotasDaChamadaDiretaCasa(navController, guardaBiometrico, buscaProfissionaisHabilitada, servicoMembros, abrirForaDoApp)
            rotasDaChamadaDiretaProfissional(navController, guardaBiometrico, rotaSemNadaEmbaixo, buscaProfissionaisHabilitada)

            composable(Rotas.CADASTRO_ESTABELECIMENTO) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: CadastroEstabelecimentoViewModel = koinViewModel()
                    TelaCadastroEstabelecimento(
                        viewModel = viewModel,
                        // Recém-cadastrada, a casa segue direto para a primeira vaga; "Voltar" da
                        // publicação leva ao perfil, não de volta ao formulário já concluído.
                        aoConcluir = { criado ->
                            // A casa acabou de nascer: a partir daqui a raiz tem as abas dela.
                            papelDaRaiz = PapelDaRaiz.Contratante(criado.id, Rotas.minhasVagas(criado.id, criado.nome))
                            navController.navigate(Rotas.publicarVaga(criado.id)) {
                                popUpTo(Rotas.CADASTRO_ESTABELECIMENTO) { inclusive = true }
                            }
                        },
                        aoVoltar = { navController.popBackStack() },
                    )
                }
            }

            composable(
                route = Rotas.PUBLICAR_VAGA,
                arguments = listOf(navArgument("estabelecimentoId") { type = NavType.StringType }),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    RotaPublicarVaga(
                        estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty(),
                        servicoMembros = servicoMembros,
                        aoVoltar = { navController.popBackStack() },
                        aoAbrirFonte = { url -> abrirForaDoApp(intentParaPagina(url), AvisoDeAberturaExterna.semNavegador(url)) },
                    )
                }
            }

            composable(
                route = Rotas.EQUIPE_DA_CASA,
                arguments = listOf(navArgument("estabelecimentoId") { type = NavType.StringType }),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    RotaEquipeDaCasa(
                        estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty(),
                        servicoMembros = servicoMembros,
                        aoVoltar = { navController.popBackStack() },
                    )
                }
            }

            composable(Rotas.TENHO_UM_CONVITE) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: TenhoUmConviteViewModel = koinViewModel()
                    val estadoConvite by viewModel.estado.collectAsStateWithLifecycle()
                    val sairDaTela: () -> Unit = {
                        aoConsumirLinkDeConvite()
                        navController.popBackStack()
                    }
                    // Unifica seta e Voltar do sistema/gesto: descarta pendência retida sem depender de onDispose
                    // (preservando a pendência em recriação por configuração).
                    BackHandler(onBack = sairDaTela)
                    LaunchedEffect(convitePendente, estadoConvite.enviando, estadoConvite.erro) {
                        val link = convitePendente ?: return@LaunchedEffect
                        if (viewModel.aplicarLinkRecebido(link)) {
                            aoConsumirLinkDeConvite()
                        }
                    }
                    TelaTenhoUmConvite(
                        viewModel = viewModel,
                        aoVoltar = sairDaTela,
                        aoAbrirCasa = { id ->
                            if (id == null) {
                                navController.popBackStack()
                            } else {
                                abrirCasa(navController, id, null, { papelDaRaiz = it }, { casaEscolhidaId = it })
                            }
                        },
                    )
                }
            }

            composable(
                route = Rotas.TROCAR_DE_CASA,
                arguments = listOf(navArgument("atual") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val viewModel: TrocarDeCasaViewModel = koinViewModel()
                    TelaTrocarDeCasa(
                        viewModel = viewModel,
                        casaEmUsoId = entrada.arguments?.getString("atual"),
                        aoEscolher = { casa -> abrirCasa(navController, casa.id, casa.nome, { papelDaRaiz = it }, { casaEscolhidaId = it }) },
                        aoVoltar = { navController.popBackStack() },
                    )
                }
            }

            composable(
                route = Rotas.PUBLICAR_ESCALA,
                arguments = listOf(navArgument("estabelecimentoId") { type = NavType.StringType }),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty()
                    RotaEscalaDeEvento(
                        estabelecimentoId = estabelecimentoId,
                        servicoMembros = servicoMembros,
                        aoVoltar = { navController.popBackStack() },
                        aoAbrirFonte = { url -> abrirForaDoApp(intentParaPagina(url), AvisoDeAberturaExterna.semNavegador(url)) },
                        // "Ver em Minhas vagas" abre Minhas vagas sempre, também quando a escala veio do Perfil: com a lista na
                        // pilha, volta até ela; sem a lista (rota aberta direto), abre a da casa no lugar da escala.
                        aoConcluir = {
                            if (!navController.popBackStack(Rotas.MINHAS_VAGAS, inclusive = false)) {
                                navController.navigate(Rotas.minhasVagas(estabelecimentoId)) {
                                    popUpTo(Rotas.PUBLICAR_ESCALA) { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        },
                    )
                }
            }

            composable(
                route = Rotas.MINHAS_VAGAS,
                arguments = listOf(
                    navArgument("estabelecimentoId") { type = NavType.StringType },
                    navArgument("nomeEstabelecimento") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("vagaRecemPublicadaId") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty()
                    val nomeEstabelecimento = entrada.arguments?.getString("nomeEstabelecimento")?.takeIf { it.isNotBlank() }
                    val vagaRecemPublicadaId = entrada.arguments?.getString("vagaRecemPublicadaId")?.takeIf { it.isNotBlank() }
                    val viewModel: MinhasVagasViewModel = koinViewModel(
                        parameters = { parametersOf(estabelecimentoId, nomeEstabelecimento, vagaRecemPublicadaId) },
                    )
                    getKoin().getOrNull<AtualizacaoAutomatica>()?.let { atualizacao ->
                        AtualizacaoAutomaticaDaLista(ListaAtualizavel.MINHAS_VAGAS, atualizacao) { viewModel.atualizarEmSilencio().join() }
                    }
                    val pararDeProcurar by entrada.savedStateHandle.getStateFlow<String?>(Rotas.PARAR_DE_PROCURAR, null).collectAsStateWithLifecycle()
                    LaunchedEffect(pararDeProcurar) {
                        pararDeProcurar?.let {
                            viewModel.perguntarSeParaDeProcurar(it)
                            entrada.savedStateHandle[Rotas.PARAR_DE_PROCURAR] = null
                        }
                    }
                    // L2-3: "Republicar posições em urgência" é uma confirmação na própria lista; cancelar e republicar são telas.
                    var restantesDe by remember { mutableStateOf<ItemMinhaVaga?>(null) }
                    TelaMinhasVagas(
                        viewModel = viewModel,
                        // Com as abas da casa, Minhas vagas é raiz: sem voltar. Sem elas (aberta pelo Perfil), volta.
                        aoVoltar = if (papelDaRaiz is PapelDaRaiz.Contratante) null else ({ navController.popBackStack() }),
                        aoCancelarVaga = { item -> navController.navigate(Rotas.cancelarVaga(item.id, item.inicio, item.podePararDeProcurar)) },
                        aoRepublicarVaga = { item ->
                            val copiados = DadosCopiadosDaVaga(item.selecao, item.funcao, item.valorCentavos, item.local, item.regiaoAdministrativa)
                            navController.navigate(Rotas.republicarVaga(item.id, duracaoDaVagaEmMinutos(item.inicio, item.fim), copiados))
                        },
                        aoRepublicarPosicoesRestantes = { item -> restantesDe = item },
                        aoVerCandidatos = { vagaId, posicoesAbertas, inicioDaVaga ->
                            navController.navigate(Rotas.candidatosDaVaga(vagaId, posicoesAbertas, inicioDaVaga, estabelecimentoId))
                        },
                        aoPublicarVaga = { id -> navController.navigate(Rotas.publicarVaga(id)) },
                        aoPublicarEscala = { id -> navController.navigate(Rotas.publicarEscala(id)) },
                        // CD-RF09: da vaga que nasceu de uma chamada direta a casa acompanha as chamadas; só com a chave `chamada_direta` ligada.
                        aoAcompanharChamadas = if (chamadaDiretaHabilitada) {
                            { vagaId ->
                                val parou = (viewModel.estado.value.lista as? ListaMinhasVagas.Sucesso)?.itens
                                    ?.any { it.id == vagaId && it.buscaEncerrada } == true
                                navController.navigate(RotasChamadaCasa.acompanhar(vagaId, parou, estabelecimentoId))
                            }
                        } else {
                            null
                        },
                        aoAcompanharTurno = { vagaId, posicaoId ->
                            navController.navigate(Rotas.turnoDoContratante(estabelecimentoId, vagaId, posicaoId))
                        },
                        aoAbrirAjustesDeNotificacao = {
                            abrirForaDoApp(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, contextoDaNavegacao.packageName),
                                AvisoDeAberturaExterna.semAjustesDeNotificacao,
                            )
                        },
                    )
                    restantesDe?.let { item ->
                        val republicar: RepublicarPosicoesRestantesViewModel = koinViewModel(
                            key = "restantes-${item.id}",
                            parameters = { parametersOf(item.id, item.republicavelEmUrgencia, { _: String -> }, { viewModel.carregar() }) },
                        )
                        TelaRepublicarPosicoesRestantes(viewModel = republicar, aoFechar = { restantesDe = null })
                    }
                }
            }

            composable(
                route = Rotas.CANCELAR_VAGA,
                arguments = listOf(
                    navArgument("vagaId") { type = NavType.StringType },
                    navArgument("inicioDaVaga") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("podeParar") { type = NavType.BoolType; defaultValue = false },
                ),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val vagaId = entrada.arguments?.getString("vagaId").orEmpty()
                    val inicioDaVaga = entrada.arguments?.getString("inicioDaVaga")?.let { runCatching { Instant.parse(it) }.getOrNull() }
                    val viewModel: CancelarVagaViewModel = koinViewModel(parameters = { parametersOf(vagaId, inicioDaVaga) })
                    val pararDeProcurar = {
                        navController.previousBackStackEntry?.savedStateHandle?.set(Rotas.PARAR_DE_PROCURAR, vagaId)
                        navController.popBackStack()
                        Unit
                    }
                    TelaCancelarVaga(
                        viewModel = viewModel,
                        aoFechar = { navController.popBackStack() },
                        aoPararDeProcurar = pararDeProcurar.takeIf { entrada.arguments?.getBoolean("podeParar") == true },
                    )
                }
            }

            composable(
                route = Rotas.REPUBLICAR_VAGA,
                arguments = listOf(
                    navArgument("vagaId") { type = NavType.StringType },
                    navArgument("selecao") { type = NavType.StringType; defaultValue = "false" },
                    navArgument("duracaoMin") { type = NavType.StringType; defaultValue = "" },
                    navArgument("funcao") { type = NavType.StringType; defaultValue = "" },
                    navArgument("valor") { type = NavType.StringType; defaultValue = "" },
                    navArgument("local") { type = NavType.StringType; defaultValue = "" },
                    navArgument("regiao") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val vagaId = entrada.arguments?.getString("vagaId").orEmpty()
                    val selecao = entrada.arguments?.getString("selecao") == "true"
                    val duracao = Duration.ofMinutes(
                        entrada.arguments?.getString("duracaoMin")?.toLongOrNull() ?: RepublicarVagaViewModel.DURACAO_MINIMA.toMinutes(),
                    )
                    val viewModel: RepublicarVagaViewModel = koinViewModel(parameters = { parametersOf(vagaId, selecao, duracao) })
                    val copiados = DadosCopiadosDaVaga(
                        selecao = selecao,
                        funcao = entrada.arguments?.getString("funcao").orEmpty(),
                        valorCentavos = entrada.arguments?.getString("valor")?.toLongOrNull() ?: 0,
                        local = entrada.arguments?.getString("local").orEmpty(),
                        regiao = entrada.arguments?.getString("regiao").orEmpty(),
                    )
                    TelaRepublicarVaga(viewModel = viewModel, copiados = copiados, aoFechar = { navController.popBackStack() })
                }
            }

            composable(Rotas.MINHAS_CANDIDATURAS) {
                RotaProtegida(guardaBiometrico) {
                    val viewModel: MinhasCandidaturasViewModel = koinViewModel()
                    getKoin().getOrNull<AtualizacaoAutomatica>()?.let { atualizacao ->
                        AtualizacaoAutomaticaDaLista(ListaAtualizavel.MINHAS_CANDIDATURAS, atualizacao) { viewModel.atualizarEmSilencio().join() }
                    }
                    var retirando by remember { mutableStateOf<ItemCandidatura?>(null) }
                    TelaMinhasCandidaturas(
                        viewModel = viewModel,
                        // Raiz com aba: sem voltar e sem título de página.
                        aoVoltar = null,
                        aoAbrir = { destino ->
                            when (destino) {
                                is DestinoDaCandidatura.Vaga -> navController.navigate(Rotas.detalhe(destino.vagaId))
                                is DestinoDaCandidatura.Turno -> navController.navigate(Rotas.turnoAviso(destino.turnoId))
                                DestinoDaCandidatura.MeusTurnos -> navController.navigate(Rotas.MEUS_TURNOS)
                            }
                        },
                        aoRetirar = { item -> retirando = item },
                    )
                    retirando?.let { item ->
                        // Um ViewModel por candidatura: a pergunta fecha e reabre sem perder o que o servidor já respondeu.
                        val retirar: RetirarCandidaturaViewModel = koinViewModel(
                            key = "retirar-${item.id}",
                            parameters = { parametersOf(item.id, { viewModel.carregar() }) },
                        )
                        TelaRetirarCandidatura(viewModel = retirar, aoFechar = { retirando = null; viewModel.carregar() })
                    }
                }
            }

            composable(
                route = Rotas.TURNO_DO_CONTRATANTE,
                arguments = listOf(
                    navArgument("estabelecimentoId") { type = NavType.StringType },
                    navArgument("vagaId") { type = NavType.StringType },
                    navArgument("posicaoId") { type = NavType.StringType },
                ),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId").orEmpty()
                    RotaTurnoDoContratante(
                        estabelecimentoId = estabelecimentoId,
                        vagaId = entrada.arguments?.getString("vagaId").orEmpty(),
                        posicaoId = entrada.arguments?.getString("posicaoId").orEmpty(),
                        buscarPainel = servicoVagas?.let { servico -> servico::painelEstabelecimento },
                        aoVoltar = { navController.popBackStack() },
                        checkinPorCodigoHabilitado = checkinPorCodigoHabilitado,
                        // C0-9: a casa denuncia a profissional pelo turno, como o iOS (`TelaTurnoDoContratante.swift:360`).
                        aoDenunciarProfissional = { profissionalId, turnoId ->
                            navController.navigate(Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, profissionalId, turnoId = turnoId))
                        },
                        aoPedirSuporte = pedirSuporte,
                        aoAvaliarTurno = { turnoId ->
                            navController.navigate(Rotas.avaliacaoDoContratante(turnoId, estabelecimentoId))
                        },
                        // mLr9rcAE (F7): perfil público do profissional confirmado, só leitura (comChamar = false), sem depender de chamada_direta.
                        aoVerPerfil = { profissionalId ->
                            navController.navigate(RotasChamadaCasa.perfilPublico(estabelecimentoId, profissionalId, comChamar = false))
                        },
                        // rZB0pa5a (F6): "Chamar de novo" após o fim do turno com presença verificada (com chamada_direta ligada).
                        chamadaDiretaHabilitada = chamadaDiretaHabilitada,
                        aoChamarDeNovo = { casaId, profissionalId, vagaAnterior ->
                            navController.navigate(RotasChamadaCasa.chamar(casaId, profissionalId, vagaAnterior = vagaAnterior))
                        },
                    )
                }
            }

            // O toque num push da casa: o turno é achado pelo `turno_id` no painel da casa em uso e, fora dele, no das outras casas da
            // conta (D50). A casa em uso não muda, e o que estava embaixo fica. Turno que nenhuma casa tem dá lugar a Minhas vagas.
            composable(
                route = Rotas.TURNO_DO_CONTRATANTE_AVISO,
                arguments = listOf(
                    navArgument("estabelecimentoId") { type = NavType.StringType },
                    navArgument("turnoId") { type = NavType.StringType },
                ),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val casaEmUso = entrada.arguments?.getString("estabelecimentoId").orEmpty()
                    val turnoDoAviso = entrada.arguments?.getString("turnoId").orEmpty()
                    var estabelecimentoId by rememberSaveable { mutableStateOf(casaEmUso) }
                    var nomeDaOutraCasa by rememberSaveable { mutableStateOf<String?>(null) }
                    RotaTurnoDoContratante(
                        estabelecimentoId = estabelecimentoId,
                        vagaId = "",
                        posicaoId = "",
                        turnoId = turnoDoAviso,
                        nomeDaOutraCasa = nomeDaOutraCasa,
                        buscarPainel = servicoVagas?.let { servico -> servico::painelEstabelecimento },
                        aoVoltar = { navController.popBackStack() },
                        checkinPorCodigoHabilitado = checkinPorCodigoHabilitado,
                        aoDenunciarProfissional = { profissionalId, turnoId ->
                            navController.navigate(Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, profissionalId, turnoId = turnoId))
                        },
                        aoPedirSuporte = pedirSuporte,
                        aoAvaliarTurno = { turnoId ->
                            navController.navigate(Rotas.avaliacaoDoContratante(turnoId, estabelecimentoId))
                        },
                        aoVerPerfil = { profissionalId ->
                            navController.navigate(RotasChamadaCasa.perfilPublico(estabelecimentoId, profissionalId, comChamar = false))
                        },
                        chamadaDiretaHabilitada = chamadaDiretaHabilitada,
                        aoChamarDeNovo = { casaId, profissionalId, vagaAnterior ->
                            navController.navigate(RotasChamadaCasa.chamar(casaId, profissionalId, vagaAnterior = vagaAnterior))
                        },
                        aoNaoEncontrar = {
                            val buscarPainel = servicoVagas?.let { servico -> servico::painelEstabelecimento }
                            when (val casa = acharCasaDoTurno(servicoMembros, buscarPainel, turnoDoAviso, menos = estabelecimentoId)) {
                                is CasaDoTurnoDoAviso.Achada -> {
                                    nomeDaOutraCasa = casa.nome.takeIf { casa.id != casaEmUso }
                                    estabelecimentoId = casa.id
                                    null
                                }
                                CasaDoTurnoDoAviso.SemResposta ->
                                    EstadoDoTurnoDaRota.Falha(TextosTurnoDoContratanteDaRota.FALHA, podeTentarDeNovo = true)
                                CasaDoTurnoDoAviso.Nenhuma -> {
                                    val minhasVagas = (papelDaRaiz as? PapelDaRaiz.Contratante)?.rotaDeMinhasVagas ?: Rotas.minhasVagas(casaEmUso)
                                    navController.navigate(minhasVagas) {
                                        popUpTo(Rotas.TURNO_DO_CONTRATANTE_AVISO) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                    null
                                }
                            }
                        },
                    )
                }
            }

            composable(
                route = Rotas.CANDIDATOS_DA_VAGA,
                arguments = listOf(
                    navArgument("vagaId") { type = NavType.StringType },
                    navArgument("posicoesAbertas") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("inicioDaVaga") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("estabelecimentoId") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entrada ->
                RotaProtegida(guardaBiometrico) {
                    val vagaId = entrada.arguments?.getString("vagaId").orEmpty()
                    // A casa, quando quem abriu a tela a conhece (Minhas vagas); o aviso push só traz a vaga.
                    val estabelecimentoId = entrada.arguments?.getString("estabelecimentoId")
                    // Valor que não é número, negativo ou data inválida vira "não informado": o ViewModel
                    // só perde o aviso da última posição e o prazo, nunca recebe lixo.
                    val posicoesAbertas = entrada.arguments?.getString("posicoesAbertas")?.toIntOrNull()?.takeIf { it >= 0 }
                    val inicioDaVaga = entrada.arguments?.getString("inicioDaVaga")?.let { runCatching { instanteDoServidor(it) }.getOrNull() }
                    val viewModel: CandidatosDaVagaViewModel = koinViewModel(
                        parameters = { parametersOf(vagaId, posicoesAbertas, inicioDaVaga, estabelecimentoId) },
                    )
                    TelaCandidatosDaVaga(
                        viewModel = viewModel,
                        aoVoltar = { navController.popBackStack() },
                        // Denúncia sem turno associado: a candidatura ainda não virou turno.
                        aoDenunciar = { profissional ->
                            navController.navigate(Rotas.denuncia(TipoDeAlvo.PROFISSIONAL, profissional.id, fotoId = profissional.fotoId))
                        },
                        // R2fbierN / mLr9rcAE (F7): o perfil do candidato abre só para ler, sem "Chamar" (como o iOS,
                        // `MinhasVagas.swift:1019`), independentemente da chave `chamada_direta`. Sem a casa na rota
                        // (aviso push), o segmento dela leva um marcador: com comChamar=false a rota não o usa.
                        aoVerPerfil = { profissionalId ->
                            navController.navigate(RotasChamadaCasa.perfilPublico(estabelecimentoId ?: "sem-casa", profissionalId, comChamar = false))
                        },
                    )
                }
            }

            composable(Rotas.APARENCIA) {
                RotaProtegida(guardaBiometrico) {
                    val preferencias: PreferenciasAparencia = koinInject()
                    AparenciaDoAparelho(preferencias, aoVoltar = { navController.popBackStack() })
                }
            }

            composable(Rotas.AJUDA) {
                RotaProtegida(guardaBiometrico) {
                    TelaAjudaPerfil(
                        aoVoltar = { navController.popBackStack() },
                        aoNavegarParaLicencas = { navController.navigate(Rotas.LICENCAS) },
                        aoNavegarParaTermos = { url ->
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            abrirForaDoApp(intent, AvisoDeAberturaExterna.semNavegador(url))
                        },
                        aoNavegarParaPrivacidade = { url ->
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            abrirForaDoApp(intent, AvisoDeAberturaExterna.semNavegador(url))
                        },
                        aoAbrirEmailSuporte = { email ->
                            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            abrirForaDoApp(intent, AvisoDeAberturaExterna.semEmail(email))
                        },
                    )
                }
            }

            composable(Rotas.LICENCAS) {
                RotaProtegida(guardaBiometrico) {
                    TelaLicencas(
                        aoVoltar = { navController.popBackStack() },
                    )
                }
            }

            composable(Rotas.ATUALIZACAO_OBRIGATORIA) {
                val contexto = androidx.compose.ui.platform.LocalContext.current
                br.com.frila.core.designsystem.componentes.TelaAtualizacaoObrigatoria(
                    aoAtualizar = {
                        val uriLoja = android.net.Uri.parse("market://details?id=${contexto.packageName}")
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, uriLoja).apply {
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        try {
                            contexto.startActivity(intent)
                        } catch (e: Exception) {
                            contexto.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://play.google.com/store/apps/details?id=${contexto.packageName}"),
                                ).apply {
                                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                },
                            )
                        }
                    },
                )
            }
        }

        if (abrindoPeloAviso) SinalDeAbrindoPeloAviso(Modifier.align(Alignment.BottomCenter))
        if (avisoNaoAbriu) {
            DialogoDeAberturaExterna(aviso = AvisoDeAberturaExterna.semRespostaAoAviso, aoFechar = { avisoNaoAbriu = false })
        }
        avisoDeAberturaExterna?.let { aviso ->
            DialogoDeAberturaExterna(aviso = aviso, aoFechar = { avisoDeAberturaExterna = null })
        }
    }
    BarraDaRaiz(navController = navController, papel = papelDaRaiz, padraoAtual = padraoAtual)
    }
    } // CompositionLocalProvider: conferência de documento

}

/** A duração da vaga de origem, em minutos, dentro do que a republicação aceita (2 a 16 h). Sem os dois instantes, o mínimo. */
private fun duracaoDaVagaEmMinutos(inicio: Instant?, fim: Instant?): Long {
    val minima = RepublicarVagaViewModel.DURACAO_MINIMA
    val maxima = RepublicarVagaViewModel.DURACAO_MAXIMA
    if (inicio == null || fim == null) return minima.toMinutes()
    return minOf(maxOf(Duration.between(inicio, fim), minima), maxima).toMinutes()
}

private const val CHAVE_VAGA_SALVA = "vaga_aberta_json"

/** A vaga aceita nesta entrada que ainda não mostrou o "Turno confirmado!"; vazia depois de mostrada. */
private const val CHAVE_VAGA_DO_ACEITE = "vaga_do_aceite_json"

/** Diz ao modelo se a tela dele está à vista: coberta por outra, ele não relê a lista a cada mudança da fila. */
@Composable
private fun ComATelaAVista(viewModel: MeusTurnosViewModel) {
    DisposableEffect(viewModel) {
        viewModel.aTelaAbriu()
        onDispose { viewModel.aTelaSaiu() }
    }
}

/** Chama [aoVoltar] na passagem de "sem conexão" para "conectado", só enquanto a tela está aberta. */
@Composable
private fun AoVoltarAInternet(status: StatusConectividade, aoVoltar: () -> Unit) {
    val acao by rememberUpdatedState(aoVoltar)
    var estavaSemConexao by remember { mutableStateOf(status == StatusConectividade.SEM_CONEXAO) }
    LaunchedEffect(status) {
        if (status == StatusConectividade.SEM_CONEXAO) {
            estavaSemConexao = true
        } else if (estavaSemConexao) {
            estavaSemConexao = false
            acao()
        }
    }
}

/**
 * Navega para uma rota de desfecho do detalhe levando a [VagaAbertaDto] serializada no `SavedStateHandle`
 * da entrada de destino, para sobreviver à morte do processo sem precisar reconstruir `DetalheVagaViewModel`.
 */
private fun navegarComVaga(
    navController: NavHostController,
    rota: String,
    vaga: VagaAbertaDto,
    opcoes: NavOptionsBuilder.() -> Unit = {},
) {
    navController.navigate(rota, opcoes)
    navController.currentBackStackEntry?.savedStateHandle?.set(
        CHAVE_VAGA_SALVA,
        ClienteSupabase.jsonFrila.encodeToString(VagaAbertaDto.serializer(), vaga),
    )
}

/**
 * Volta ao feed quando o destino ficou sem vaga: observa o topo atual como chave do efeito para reavaliar
 * se voltar ao topo depois, e remove a rota sem vaga da pilha mesmo quando `FEED` não estava nela.
 */
@Composable
internal fun FallbackVoltarAoFeed(
    navController: NavHostController,
    entrada: NavBackStackEntry,
) {
    val topoAtual by navController.currentBackStackEntryAsState()
    LaunchedEffect(entrada.id, topoAtual?.id) {
        if (topoAtual?.id == entrada.id) {
            if (!navController.popBackStack(Rotas.FEED, inclusive = false)) {
                navController.navigate(Rotas.FEED) {
                    popUpTo(entrada.destination.id) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
    }
}

/**
 * Volta ao [Rotas.FEED] já presente na pilha (preservando o [FeedVagasViewModel] e seu estado em memória,
 * como as vagas encerradas retiradas recentemente); só cria uma entrada nova quando o feed não está na pilha
 * (por exemplo, abertura por deep link direto no detalhe).
 */
private fun voltarParaOFeed(navController: NavHostController) {
    if (!navController.popBackStack(Rotas.FEED, inclusive = false)) {
        navController.navigate(Rotas.FEED) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }
}

/**
 * Lê a vaga na ordem: `SavedStateHandle` da própria entrada (sobrevive à morte do processo) ->
 * `FeedVagasViewModel` do `FEED` na pilha -> `null`. Nunca instancia `DetalheVagaViewModel` fora de `DETALHE`.
 */
@Composable
private fun vagaDaPilha(
    navController: NavHostController,
    entrada: NavBackStackEntry,
    vagaId: String,
): VagaAbertaDto? {
    val jsonSalvo = entrada.savedStateHandle.get<String>(CHAVE_VAGA_SALVA)
    val vagaSalva = remember(entrada.id, vagaId, jsonSalvo) {
        jsonSalvo?.let { json ->
            runCatching { ClienteSupabase.jsonFrila.decodeFromString(VagaAbertaDto.serializer(), json) }
                .getOrNull()
                ?.takeIf { it.id == vagaId }
        }
    }
    if (vagaSalva != null) return vagaSalva

    val feedNaPilha = runCatching { navController.getBackStackEntry(Rotas.FEED) }.getOrNull()
        ?.let { koinViewModel<FeedVagasViewModel>(viewModelStoreOwner = it) }
    return feedNaPilha?.estado?.collectAsStateWithLifecycle()?.value
        ?.let { feedNaPilha.encontrarVagaPorId(vagaId) }
}

/**
 * A faixa "Sem conexão" em cima e as telas embaixo dela, sem cobrir nada. RNF01 (cartão 9Q0sJIzW): uma faixa só, do app, nunca
 * dentro de uma tela de feature. Enquanto a faixa está à vista, inclusive abrindo ou fechando, o lugar dela nunca fica menor
 * que a barra do sistema e a tela não recua de novo para a barra: o título anda junto com a faixa, sem salto.
 */
@Composable
internal fun ColumnScope.FaixaEConteudo(status: StatusConectividade, modifier: Modifier = Modifier, conteudo: @Composable BoxScope.() -> Unit) {
    val faixa = remember { MutableTransitionState(status == StatusConectividade.SEM_CONEXAO) }
    faixa.targetState = status == StatusConectividade.SEM_CONEXAO
    val aVista = faixa.currentState || faixa.targetState
    val alto = WindowInsets.safeDrawing.only(WindowInsetsSides.Top)
    val alturaDaBarra = with(LocalDensity.current) { alto.getTop(this).toDp() }
    Box(Modifier.heightIn(min = if (aVista) alturaDaBarra else 0.dp)) {
        BannerDeConectividade(status = status, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), faixa = faixa)
    }
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .then(if (aVista) Modifier.consumeWindowInsets(alto) else Modifier)
            .then(modifier),
        content = conteudo,
    )
}

/** Extraído para ser testável sozinho, sem montar o grafo Koin/NavHost completo. */
@Composable
fun BannerDeConectividade(
    status: StatusConectividade,
    modifier: Modifier = Modifier,
    faixa: MutableTransitionState<Boolean> = remember { MutableTransitionState(status == StatusConectividade.SEM_CONEXAO) },
) {
    faixa.targetState = status == StatusConectividade.SEM_CONEXAO
    AnimatedVisibility(visibleState = faixa) {
        AvisoFrila(
            // O app desenha de borda a borda: a faixa fica abaixo da barra do sistema e fora do recorte da tela. As margens vão
            // dentro da animação, para encolherem junto com a faixa.
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .then(modifier),
            tom = TomAviso.ALERTA,
            mensagem = "Sem conexão com a internet. Verifique sua rede.",
        )
    }
}
