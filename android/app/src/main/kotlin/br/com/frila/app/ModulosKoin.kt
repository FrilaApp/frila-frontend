package br.com.frila.app

import org.koin.core.scope.Scope
import br.com.frila.core.rede.BloqueioDto
import android.content.Context
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import br.com.frila.app.conectividade.MonitorDeConectividadeAndroid
import br.com.frila.app.falhas.ColetaDeFalhas
import br.com.frila.app.falhas.DestinoCrashlytics
import br.com.frila.app.falhas.DestinoDeFalhas
import br.com.frila.app.falhas.FalhasDoFirebase
import br.com.frila.app.falhas.FalhasDoFirebaseReal
import br.com.frila.app.falhas.GerenciadorConsentimentoCrashlytics
import br.com.frila.app.falhas.GerenciadorConsentimentoCrashlyticsReal
import br.com.frila.app.falhas.TelemetriaDeFalhas
import br.com.frila.app.seguranca.ArmazenamentoDeDispositivoKeystore
import br.com.frila.app.seguranca.ArmazenamentoDeSessaoKeystore
import br.com.frila.app.seguranca.ArmazenamentoOAuthPendenteKeystore
import br.com.frila.app.seguranca.CoordenadorDeLogout
import br.com.frila.app.seguranca.LeitorDeAmbienteAndroid
import br.com.frila.core.dominio.regra.AtualizacaoAutomatica
import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.dominio.modelo.PapelMembro
import br.com.frila.core.dominio.modelo.BloqueiosDaSessao
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.localizacao.GeocodificadorDfOffline
import br.com.frila.core.localizacao.ProvedorDeLocalizacao
import br.com.frila.core.localizacao.ProvedorDeLocalizacaoFused
import br.com.frila.core.localizacao.RemovedorDeGeofencesAntigos
import br.com.frila.core.localizacao.RemovedorDeGeofencesAntigosDoPlayServices
import br.com.frila.core.notificacoes.GerenciadorPreferenciasNotificacao
import br.com.frila.core.notificacoes.GerenciadorPreferenciasNotificacaoEmMemoria
import br.com.frila.core.notificacoes.GerenciadorPreferenciasNotificacaoSharedPrefs
import br.com.frila.core.notificacoes.ProcessadorDePush
import br.com.frila.core.rede.SegurancaOAuthSocial
import br.com.frila.core.notificacoes.RegistradorDeDispositivo
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.FilaDeTelemetria
import br.com.frila.core.rede.RegistradorDeTelemetria
import br.com.frila.core.rede.ServicoTelemetria
import br.com.frila.core.rede.SessaoDaExclusaoMudou
import br.com.frila.core.rede.SituacaoDaConta
import br.com.frila.core.rede.contaDaSessaoParaTelemetria
import br.com.frila.core.rede.EnviosDaSessao
import br.com.frila.core.rede.sessaoDaAcao
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.cancel
import br.com.frila.core.rede.ClienteSupabase
import br.com.frila.core.rede.GestorClienteKtor
import br.com.frila.core.rede.MonitorDeConectividade
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.rede.ServicoAutenticacao
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.rede.ServicoChamadaDireta
import br.com.frila.core.rede.ServicoConfianca
import br.com.frila.core.rede.ServicoMembros
import br.com.frila.core.rede.ServicoDispositivo
import br.com.frila.core.rede.RegistroDeErroDaApi
import br.com.frila.core.rede.ServicoMidia
import br.com.frila.core.rede.ServicoPerfil
import br.com.frila.core.rede.ServicoTurnos
import br.com.frila.core.rede.ServicoVagas
import br.com.frila.core.rede.RepositorioVagas
import br.com.frila.core.rede.MarcasDaConta
import br.com.frila.core.rede.SincronizadorDeAcoes
import br.com.frila.core.rede.enviarCheckinDaFila
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.VagaAbertaDto
import br.com.frila.core.rede.VagaDto
import br.com.frila.core.seguranca.ArmazenamentoDeDispositivo
import br.com.frila.core.seguranca.ArmazenamentoDeDispositivoEmMemoria
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.core.seguranca.ArmazenamentoOAuthPendente
import br.com.frila.core.seguranca.ArmazenamentoOAuthPendenteEmMemoria
import br.com.frila.core.seguranca.LeitorDeAmbiente
import br.com.frila.core.seguranca.LeitorDeAmbienteNulo
import br.com.frila.feature.conta.ContaSuspensaViewModel
import br.com.frila.feature.conta.ContestarDespachoViewModel
import br.com.frila.feature.conta.ExclusaoDeContaViewModel
import br.com.frila.feature.conta.ExclusaoEmVoo
import br.com.frila.feature.entrada.cadastro.CadastroViewModel
import br.com.frila.feature.entrada.codigo.CodigoViewModel
import br.com.frila.feature.entrada.codigo.ModoCodigo
import br.com.frila.feature.entrada.criar.CriarContaViewModel
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.recuperacao.RecuperacaoSenhaViewModel
import br.com.frila.feature.entrada.senha.DefinirSenhaViewModel
import br.com.frila.feature.entrada.senha.EntradaComSenhaViewModel
import br.com.frila.feature.vagas.candidaturas.MinhasCandidaturasViewModel
import br.com.frila.feature.vagas.candidaturas.RetirarCandidaturaViewModel
import br.com.frila.feature.vagas.detalhe.AberturaDeVagaViewModel
import br.com.frila.feature.vagas.detalhe.DetalheVagaViewModel
import br.com.frila.feature.vagas.feed.ArmazenamentoPreferenciasFiltro
import br.com.frila.feature.vagas.feed.ArmazenamentoPreferenciasFiltroEmMemoria
import br.com.frila.feature.vagas.feed.ArmazenamentoPreferenciasFiltroDataStore
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.feature.vagas.painel.CancelarVagaViewModel
import br.com.frila.feature.vagas.painel.MinhasVagasViewModel
import br.com.frila.feature.vagas.painel.RepublicarPosicoesRestantesViewModel
import br.com.frila.feature.vagas.painel.RepublicarVagaViewModel
import br.com.frila.feature.chamadas.profissional.ChamadaRecebidaViewModel
import br.com.frila.feature.chamadas.profissional.ChamadasRecebidasViewModel
import br.com.frila.feature.chamadas.profissional.EditarServicosViewModel
import br.com.frila.feature.chamadas.profissional.PreferenciasChamadaViewModel
import br.com.frila.feature.chamadas.profissional.ServicoDeEspecialidades
import br.com.frila.feature.chamadas.casa.AcompanharChamadasViewModel
import br.com.frila.feature.chamadas.casa.BuscaDeProfissionaisViewModel
import br.com.frila.feature.chamadas.casa.GuardaDaBusca
import br.com.frila.feature.chamadas.casa.ChamadaDiretaViewModel
import br.com.frila.feature.chamadas.casa.VagaAnteriorChamada
import br.com.frila.feature.chamadas.casa.ChamarOutraPessoaViewModel
import br.com.frila.feature.chamadas.casa.PerfilPublicoViewModel
import br.com.frila.feature.chamadas.casa.ServicoDeRegioes
import br.com.frila.feature.equipe.EquipeDeConfiancaViewModel
import br.com.frila.feature.equipe.casa.EquipeDaCasaViewModel
import br.com.frila.feature.equipe.casa.TenhoUmConviteViewModel
import br.com.frila.feature.equipe.casa.TrocarDeCasaViewModel
import br.com.frila.feature.equipe.IncluirNaEquipeViewModel
import br.com.frila.feature.estabelecimento.BuscadorDeEnderecoDoSistema
import br.com.frila.feature.estabelecimento.CadastroEstabelecimentoViewModel
import br.com.frila.feature.vagas.candidatos.CandidatosDaVagaViewModel
import br.com.frila.feature.vagas.publicacao.EstabelecimentoDaVaga
import br.com.frila.feature.vagas.escala.EscalaDeEventoViewModel
import br.com.frila.feature.vagas.escala.GuardaDaEscala
import br.com.frila.feature.vagas.publicacao.GuardaDaPublicacao
import br.com.frila.feature.vagas.publicacao.GuardaDaRepublicacao
import br.com.frila.feature.vagas.publicacao.PublicarVagaViewModel
import br.com.frila.feature.perfil.ApresentacaoERegioesViewModel
import br.com.frila.feature.perfil.EnderecosOficiais
import br.com.frila.feature.perfil.OpcaoDePontoBase
import br.com.frila.feature.perfil.PontoBaseViewModel
import br.com.frila.feature.perfil.FuncoesEHorariosViewModel
import br.com.frila.feature.perfil.HistoricoDeTurnosViewModel
import br.com.frila.feature.perfil.PorQueReceboVagasViewModel
import br.com.frila.feature.perfil.ConferidorDeRostoDaFoto
import br.com.frila.feature.perfil.ConferidorDeRostoDoAndroid
import br.com.frila.feature.perfil.FluxoDaFotoDePerfil
import br.com.frila.feature.perfil.FotoDePerfilViewModel
import br.com.frila.feature.perfil.PerfilViewModel
import br.com.frila.feature.perfil.PreparadorDeJpegDoAparelho
import br.com.frila.feature.suporte.BloqueioDeAlvoViewModel
import br.com.frila.feature.suporte.BloqueiosViewModel
import br.com.frila.feature.suporte.ChavesIncertas
import br.com.frila.feature.suporte.DenunciaViewModel
import br.com.frila.feature.suporte.VERSAO_DA_REGRA_DO_BLOQUEIO
import br.com.frila.feature.turnos.AvaliacaoViewModel
import br.com.frila.feature.turnos.contratante.AcompanhamentoContratanteViewModel
import br.com.frila.feature.turnos.contratante.ContextoDoTurnoContratante
import br.com.frila.feature.turnos.contratante.LidoDoTurnoDaCasa
import br.com.frila.feature.turnos.CheckinViewModel
import br.com.frila.feature.turnos.MedidorDeDistancia
import br.com.frila.feature.turnos.MeusTurnosViewModel
import br.com.frila.feature.turnos.QuemRecebeDasVagas
import br.com.frila.feature.turnos.OcorrenciaTurnoViewModel
import br.com.frila.feature.turnos.ValidacaoDoCodigoViewModel
import br.com.frila.feature.turnos.contratante.CodigoDaCasaViewModel
import java.time.Duration
import java.time.Instant
import org.koin.androidx.viewmodel.dsl.viewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.qualifier.named
import org.koin.dsl.onClose
import org.koin.dsl.module

/** URL e chave publicável do Supabase, do `BuildConfig` (par DEV no debug, PROD no release; ver app/build.gradle.kts). */
private val configuracaoSupabase = ConfiguracaoSupabase.doBuildConfig()

/** Qualificador do [CoroutineScope] cujos filhos o logout cancela. */
const val ESCOPO_DA_SESSAO = "escopoDaSessao"
/** F4owLsLH: onde roda o pedido de exclusão de conta. Não é o da sessão: o logout cancela os filhos daquele, e o `aoConcluir` cancelaria o job que o chamou. */
const val ESCOPO_DA_EXCLUSAO = "escopoDaExclusao"

/** Usa Android Keystore em produção e mantém o grafo utilizável em testes JVM sem [Context]. */
val moduloSeguranca = module {
    single { FilaDeTelemetria(getOrNull<Context>()?.noBackupFilesDir?.resolve("telemetria/eventos.json")) }
    single {
        val fila = get<FilaDeTelemetria>()
        val contexto = getOrNull<Context>()
        CacheVagasDaSessao(
            contexto?.noBackupFilesDir,
            limparTelemetria = fila::limpar,
            diretorioDosAvatares = contexto?.filesDir,
            // A escala pendente é da conta que saiu: logout, troca e expiração a esvaziam (resolvida só na hora de limpar).
            limparGuardas = {
                // Cada guarda se esvazia sozinha: uma falha numa não deixa a outra com o que é da conta que saiu.
                runCatching { getOrNull<GuardaDaEscala>()?.limpar() }
                runCatching { getOrNull<GuardaDaBusca>()?.limpar() }
                // A publicação e a republicação sem resposta, com a chave delas, também.
                runCatching { getOrNull<GuardaDaPublicacao>()?.limpar() }
                runCatching { getOrNull<GuardaDaRepublicacao>()?.limpar() }
                // O responsável do local de cada vaga agendada (QpgRwPFM) é lido da conta que estava na sessão.
                runCatching { getOrNull<QuemRecebeDasVagas>()?.limpar() }
                // Quem a pessoa bloqueou nesta sessão (I1PonzKJ) é da conta que saiu: a próxima começa sem nenhum.
                runCatching { getOrNull<BloqueiosDaSessao>()?.limpar() }
                // Os registros de presença em andamento, e os aceitos, são da conta que saiu.
                runCatching { getOrNull<br.com.frila.feature.turnos.RegistrosEmAndamento>()?.limpar() }
                // Os pedidos em andamento, com falha ou aceitos também: a resposta que chegar depois não entra.
                runCatching { getOrNull<EnviosDaSessao>()?.limpar() }
            },
        )
    }
    /**
     * Quem a pessoa bloqueou nesta sessão: só em memória, sem hidratar de `listar_bloqueios` (paridade com o iOS). Os escritores abaixo
     * (denúncia, bloqueio avulso, desbloqueio) só o mexem depois de o servidor confirmar; logout, troca de conta e expiração o esvaziam
     * por `limparGuardas`.
     */
    single { BloqueiosDaSessao() }
    single { br.com.frila.feature.turnos.RegistrosEmAndamento() }
    // Na thread principal, como o escopo das telas; o logout cancela os filhos do escopo da sessão.
    single { EnviosDaSessao(get<CoroutineScope>(named(ESCOPO_DA_SESSAO))) { Dispatchers.Main.immediate } }
    single<ArmazenamentoDeSessao> {
        val origem = getOrNull<Context>()?.let(::ArmazenamentoDeSessaoKeystore)
            ?: ArmazenamentoDeSessaoEmMemoria()
        SessaoComCacheVagas(origem, get())
    }
    single<ArmazenamentoDeDispositivo> {
        getOrNull<Context>()?.let(::ArmazenamentoDeDispositivoKeystore)
            ?: ArmazenamentoDeDispositivoEmMemoria()
    }
    single<ArmazenamentoOAuthPendente> {
        getOrNull<Context>()?.let(::ArmazenamentoOAuthPendenteKeystore)
            ?: ArmazenamentoOAuthPendenteEmMemoria()
    }
    /** RN15 (cartão Cdv0sS5w): leitura do ambiente para VerificadorDeIntegridade. */
    single<LeitorDeAmbiente> {
        getOrNull<Context>()
            ?.let(::LeitorDeAmbienteAndroid)
            ?: LeitorDeAmbienteNulo()
    }
    /** Cartão 101: escopo das corrotinas de sessão; o logout cancela os filhos, não o escopo. */
    single(named(ESCOPO_DA_SESSAO)) { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    /** F4owLsLH: sobrevive à tela (o iOS usa uma `Task` não estruturada) e ao logout, que cancela só o [ESCOPO_DA_SESSAO]. */
    single(named(ESCOPO_DA_EXCLUSAO)) { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    /** Wx0DhfEh: o pedido de exclusão em voo, um só para todas as telas (a tela reaberta não manda o segundo). */
    single { ExclusaoEmVoo() }
    /** Cartão 101: coordenador central de logout com limpeza segura de dados. */
    single {
        CoordenadorDeLogout(
            armazenamentoDeSessao = get(),
            diretorioCache = getOrNull<Context>()?.cacheDir,
            diretorioArquivos = getOrNull<Context>()?.filesDir,
            escopoDeCorrotinas = get(named(ESCOPO_DA_SESSAO)),
            gestorClienteKtor = getOrNull(),
            // C0-10: o Sair pede remover_dispositivo depois da limpeza local; falha só vira log, sem token nem sessão.
            servicoDispositivo = getOrNull(),
            provedorDeTokenFcm = { lerTokenDoFcm() },
            escopoDaRemocao = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            registrarFalha = { motivo -> Log.w("FrilaPush", motivo) },
        )
    }
}

val moduloRede = module {
    /** RNF01 (cartão 9Q0sJIzW): fallback inerte (sempre CONECTADO) fora de um Context Android real. */
    single<MonitorDeConectividade> {
        getOrNull<Context>()
            ?.let(::MonitorDeConectividadeAndroid)
            ?: MonitorDeConectividadeFalso()
    }
    /**
     * L1-7d / Parecer P-059: telemetria de falhas (Crashlytics). A coleta sai DESLIGADA no manifesto (LGPD art. 33, VIII);
     * só é ativada se houver consentimento explícito e específico para a versão atual do texto (1.8).
     * Só código, rota e duração; nunca identificador de usuário nem dados pessoais.
     */
    single<FalhasDoFirebase> {
        getOrNull<Context>()?.let(::FalhasDoFirebaseReal) ?: object : FalhasDoFirebase {
            override val configurado: Boolean = false
            override fun apagarRelatoriosPendentes() {}
            override fun definirColetaAtiva(ativa: Boolean) {}
        }
    }
    single<GerenciadorConsentimentoCrashlytics> {
        getOrNull<Context>()?.let { contexto ->
            GerenciadorConsentimentoCrashlyticsReal(
                contexto = contexto,
                firebase = get(),
                recursoHabilitado = BuildConfig.CRASHLYTICS_ATIVO,
            )
        } ?: object : GerenciadorConsentimentoCrashlytics {
            override val recursoHabilitado: Boolean = false
            override fun coletaAtiva(): Boolean = false
            override fun precisaPerguntar(): Boolean = false
            override fun definirConsentimento(concedido: Boolean) {}
        }
    }
    single {
        val consentimento = getOrNull<GerenciadorConsentimentoCrashlytics>()
        TelemetriaDeFalhas(
            leitorColetaLigada = { BuildConfig.CRASHLYTICS_ATIVO && (consentimento?.coletaAtiva() == true) },
            destino = getOrNull<DestinoDeFalhas>() ?: DestinoCrashlytics(),
        )
    }
    /** Cartão 101: gestor de ciclo de vida do cliente Ktor para recriação limpa após logout. */
    single {
        // Debug compilado sem o par DEV: o app sobe, mas diz no log por que não alcança o servidor (sem valores).
        configuracaoSupabase.problema?.let { Log.w("FRILA_CONFIG", "Supabase sem configuração que sirva: $it") }
        val koin = getKoin()
        GestorClienteKtor {
            ClienteSupabase(
                baseUrl = configuracaoSupabase.url,
                apiKey = configuracaoSupabase.chavePublicavel,
                armazenamentoDeSessao = get(),
                monitorDeConectividade = get(),
                registroDeErros = get<TelemetriaDeFalhas>().let { telemetria -> RegistroDeErroDaApi(telemetria::registrarErroDaApi) },
                // #793: a recusa do refresh passa pela limpeza do Sair. O coordenador depende deste gestor, então é resolvido só
                // na hora da recusa, nunca ao montar o cliente: sem ciclo no grafo.
                aoRecusarSessao = { koin.get<CoordenadorDeLogout>().encerrarAposRecusa() },
            )
        }
    }
    /** Sem cache: o cliente muda a cada `GestorClienteKtor.recriar()` (logout). */
    factory { get<GestorClienteKtor>().clienteAtual }
    /** Serviços singleton, mas leem o cliente vigente do gestor a cada chamada. */
    single { ServicoAutenticacao({ get<GestorClienteKtor>().clienteAtual }, get()) }
    single { ServicoConta { get<GestorClienteKtor>().clienteAtual } }
    single { ServicoTelemetria { get<GestorClienteKtor>().clienteAtual } }
    single(named("escopoDaTelemetria")) { CoroutineScope(SupervisorJob() + Dispatchers.IO) } onClose { it?.cancel() }
    single {
        val armazenamento = get<ArmazenamentoDeSessao>()
        val conta = get<ServicoConta>()
        RegistradorDeTelemetria(
            enviar = get<ServicoTelemetria>()::registrarEvento,
            fila = get(),
            contaLocal = { contaDaSessaoParaTelemetria(armazenamento.obterSessao()) },
            consultarConta = { conta.minhaConta().id },
            escopo = get(named("escopoDaTelemetria")),
        )
    }
    single { ServicoVagas { get<GestorClienteKtor>().clienteAtual } }
    factory {
        val servico = get<ServicoVagas>()
        val armazenamento = get<ArmazenamentoDeSessao>()
        get<CacheVagasDaSessao>().criar(armazenamento, pagina = { servico.listarVagasAbertas(deslocamento = it) }) {
            servico.listarVagasAbertas()
        }
    }
    single { ServicoDispositivo { get<GestorClienteKtor>().clienteAtual } }
    single {
        // Toda leitura dos turnos conta à sessão o que o servidor disse, com ou sem cartão aberto.
        ServicoTurnos({ getOrNull<br.com.frila.feature.turnos.RegistrosEmAndamento>()?.leitura() ?: {} }) {
            get<GestorClienteKtor>().clienteAtual
        }
    }
    factory {
        val servico = get<ServicoTurnos>()
        val armazenamento = get<ArmazenamentoDeSessao>()
        get<CacheVagasDaSessao>().criarTurnos(armazenamento) { servico.listarMeusTurnos() }
    }
    /**
     * A6.1: fila das ações sem rede (limpa com o cache da sessão) e o reenvio, com um envio por tipo. Enfileiram: o
     * check-in e o check-out (A6.2); as fatias seguintes (avaliação, cancelamentos, publicação) enfileiram o seu tipo.
     */
    single { get<CacheVagasDaSessao>().filaDeAcoes }
    single { get<CacheVagasDaSessao>().marcas }
    /** O reenvio da fila vive o app todo (o logout cancela só o escopo da sessão): reenvia a cada vez que a rede volta. */
    single(named("escopoDaFilaDeAcoes")) { CoroutineScope(SupervisorJob() + Dispatchers.IO) } onClose { it?.cancel() }
    single {
        val turnos = get<ServicoTurnos>()
        val vagas = get<ServicoVagas>()
        val conta = get<ServicoConta>()
        val marcas = get<MarcasDaConta>()
        val registros = getOrNull<br.com.frila.feature.turnos.RegistrosEmAndamento>()
        SincronizadorDeAcoes(
            fila = get(),
            contaAtual = { conta.minhaConta().id },
            envios = mapOf(
                // A chegada e a saída aceitas entram no registro da sessão antes de a ação sair da fila. Vale na sessão em que o
                // envio começou.
                TipoAcaoPendente.CHECKIN to { a ->
                    val desde = registros?.geracao()
                    val resultado = enviarCheckinDaFila(turnos, marcas, a)
                    registros?.aceitaPelaFila(a, resultado, marcas.codigoLiberadoEm(resultado.turnoId), desde)
                },
                TipoAcaoPendente.CHECKOUT to { a ->
                    val desde = registros?.geracao()
                    turnos.fazerCheckout(checkNotNull(a.turnoId), a.distanciaMetros, a.instanteDoToque)
                    registros?.aceitaPelaFila(a, desde = desde)
                },
                // A avaliação aceita, ou já registrada, também vale para a lista da sessão.
                TipoAcaoPendente.AVALIACAO to { a ->
                    val copia = runCatching { get<br.com.frila.core.rede.RepositorioTurnos>() }.getOrNull()
                    val daGeracao = copia?.geracaoDaSessao()
                    val turnoId = checkNotNull(a.turnoId)
                    suspend fun marcar(avaliacao: br.com.frila.core.rede.AvaliacaoDto?) {
                        if (copia == null || daGeracao == null) return
                        copia.aceitar(daGeracao, turnoId) { it.copy(podeAvaliar = false, avaliacao = avaliacao ?: it.avaliacao) }
                    }
                    try {
                        marcar(turnos.avaliarTurno(turnoId, checkNotNull(a.resposta)))
                    } catch (erro: br.com.frila.core.rede.ErroDaApi) {
                        // A resposta que ficou gravada chega na próxima leitura.
                        if (erro.codigo == br.com.frila.core.dominio.modelo.CodigoErroAPI.AVALIACAO_JA_REGISTRADA) marcar(null)
                        throw erro
                    }
                },
                TipoAcaoPendente.PUBLICACAO_VAGA to { a -> vagas.publicarVaga(checkNotNull(a.publicacao)); Unit },
                TipoAcaoPendente.REPUBLICACAO_VAGA to { a ->
                    val r = checkNotNull(a.republicacao)
                    vagas.republicarVaga(r.vagaId, instanteDoServidor(r.inicioEm), instanteDoServidor(r.fimEm), a.chave)
                    Unit
                },
                // O cancelamento guardado, quando aceito, também vale para a lista da sessão.
                TipoAcaoPendente.CANCELAMENTO_POSICAO to { a ->
                    val copia = runCatching { get<br.com.frila.core.rede.RepositorioTurnos>() }.getOrNull()
                    val daGeracao = copia?.geracaoDaSessao()
                    turnos.cancelarPosicao(checkNotNull(a.alvoId), checkNotNull(a.motivo))
                    val turnoId = a.turnoId
                    if (copia != null && daGeracao != null && turnoId != null) {
                        copia.aceitar(daGeracao, turnoId) { it.copy(estado = "cancelada") }
                    }
                },
                TipoAcaoPendente.CANCELAMENTO_VAGA to { a -> vagas.cancelarVaga(checkNotNull(a.alvoId), checkNotNull(a.motivo)); Unit },
            ),
            // Chegada ou saída recusada com fora_da_janela pode já estar gravada (reenvio depois do prazo, resposta perdida).
            checkoutJaGravado = turnos::checkoutGravado,
            checkinJaGravado = turnos::checkinGravado,
        )
    }
    single { ServicoPerfil { get<GestorClienteKtor>().clienteAtual } }
    /** Foto de perfil (contrato 0.2.54): pedir o envio, PUT na URL assinada, confirmar, remover e listar. */
    single { ServicoMidia { get<GestorClienteKtor>().clienteAtual } }
    /** Denúncia, bloqueio e equipe de confiança (RF26/RF18); membros do estabelecimento (RF21). */
    single { ServicoConfianca { get<GestorClienteKtor>().clienteAtual } }
    single { ServicoMembros { get<GestorClienteKtor>().clienteAtual } }
    /** Chamada direta e busca (contrato 0.2.88): as 11 RPCs; compartilhado pelos dois lados (profissional e casa). */
    single { ServicoChamadaDireta { get<GestorClienteKtor>().clienteAtual } }
    /** Especialidades ativas por função, para o profissional marcar nos serviços (RN44). */
    single { ServicoDeEspecialidades { get<GestorClienteKtor>().clienteAtual } }
    /** Regiões Administrativas ativas, para o filtro da busca de profissionais. */
    single { ServicoDeRegioes { get<GestorClienteKtor>().clienteAtual } }
}

val moduloNotificacoes = module {
    single<GerenciadorPreferenciasNotificacao> {
        getOrNull<Context>()
            ?.let(::GerenciadorPreferenciasNotificacaoSharedPrefs)
            ?: GerenciadorPreferenciasNotificacaoEmMemoria()
    }
    single { ProcessadorDePush(get(), get()) }
    // HaRJJ0L0: as listas abertas relêem ao voltar do segundo plano e quando chega um push da conta; a conta ativa é o vínculo da sessão.
    single { AtualizacaoAutomatica(sessao = { get<ArmazenamentoDeSessao>().obterSessao()?.vinculoId }) }
    // C0-10: o registro do aparelho numa função só (abrir com sessão, depois de entrar e onNewToken), com versao_app.
    // Falha do registro (rede, servidor, token) só vira log, com o motivo e sem token nem sessão.
    single {
        RegistradorDeDispositivo(
            get(), get(), versaoApp = BuildConfig.VERSION_NAME, registrarFalha = { motivo -> Log.w("FrilaPush", motivo) },
        ) { lerTokenDoFcm() }
    }
}

/**
 * Leitura de localização sob demanda, só no toque de marcar presença e saída (RF13/RN06/RN22). Nada lê a posição fora
 * do toque: não há geofence nem leitura ao abrir a lista de vagas.
 */
val moduloLocalizacao = module {
    single<ProvedorDeLocalizacao> { ProvedorDeLocalizacaoFused(get()) }
    /** Só desfaz o que uma versão anterior registrou; sem `Context` (testes) não há Play Services e nada a remover. */
    single<RemovedorDeGeofencesAntigos> {
        getOrNull<Context>()?.let { RemovedorDeGeofencesAntigosDoPlayServices(it) } ?: RemovedorDeGeofencesAntigos { }
    }
    single {
        val turnos = get<ServicoTurnos>()
        LimpezaDeGeofencesAntigos(
            temSessao = get<ArmazenamentoDeSessao>()::estaAutenticado,
            idsDosTurnos = { turnos.listarMeusTurnos().map { it.id } },
            remover = get<RemovedorDeGeofencesAntigos>()::remover,
        )
    }
}

internal data class BotoesSociais(val mostrarGoogle: Boolean, val mostrarApple: Boolean)

internal fun botoesSociais(debug: Boolean, optInRelease: Boolean) =
    BotoesSociais(mostrarGoogle = debug || optInRelease, mostrarApple = debug)

val moduloFeatures = moduloFeaturesCom(botoesSociais(BuildConfig.DEBUG, BuildConfig.LOGIN_SOCIAL_RELEASE_ATIVO))

internal fun moduloFeaturesCom(
    botoes: BotoesSociais,
    vagaIdNaDenunciaAtivo: Boolean = BuildConfig.VAGA_ID_NA_DENUNCIA_ATIVO,
) = module {
    single { PreferenciasAndroid(get()) } onClose { it?.close() }
    single { PreferenciasAparencia(get<PreferenciasAndroid>().dados) }
    single<ArmazenamentoPreferenciasFiltro> {
        getOrNull<Context>()
            ?.let { _ ->
                ArmazenamentoPreferenciasFiltroDataStore(get<PreferenciasAndroid>().dados)
            }
            ?: ArmazenamentoPreferenciasFiltroEmMemoria()
    }
    viewModel { EntradaViewModel(get(), permitirDominioDeTeste = BuildConfig.DEBUG) }
    viewModel {
        EntradaComSenhaViewModel(
            servicoAutenticacao = get(),
            armazenamentoDeSessao = get(),
            aoEntrar = { get<RegistradorDeDispositivo>().registrarEmSegundoPlano() },
            permitirDominioDeTeste = BuildConfig.DEBUG,
            mostrarLoginSocial = botoes.mostrarGoogle,
            mostrarApple = botoes.mostrarApple,
            loginDocumentoAtivo = BuildConfig.LOGIN_DOCUMENTO_ATIVO,
            armazenamentoOAuthPendente = get(),
            urlCallbackOAuth = SegurancaOAuthSocial.urlCallbackParaAmbiente(usarAppLinks = !BuildConfig.DEBUG),
            permitirCustomSchemeDev = BuildConfig.DEBUG,
        )
    }
    viewModel { params ->
        CriarContaViewModel(
            servicoAutenticacao = get(),
            permitirDominioDeTeste = BuildConfig.DEBUG,
            emailInicial = params.getOrNull<String>().orEmpty(),
        )
    }
    viewModel { params ->
        RecuperacaoSenhaViewModel(
            servicoAutenticacao = get(),
            permitirDominioDeTeste = BuildConfig.DEBUG,
            emailInicial = params.getOrNull<String>().orEmpty(),
        )
    }
    viewModel { params ->
        DefinirSenhaViewModel(
            servicoAutenticacao = get(),
            armazenamentoDeSessao = get(),
            manterDispositivoAtual = params.getOrNull<Boolean>() ?: false,
            emailAtual = params.getOrNull<String>(),
        )
    }
    viewModel { params ->
        CodigoViewModel(
            email = params.get(),
            servicoAutenticacao = get(),
            armazenamentoDeSessao = get(),
            aoEntrar = { get<RegistradorDeDispositivo>().registrarEmSegundoPlano() },
            permitirDominioDeTeste = BuildConfig.DEBUG,
            modo = params.getOrNull<ModoCodigo>() ?: ModoCodigo.ENTRADA,
            desafioIdInicial = params.getOrNull<String>(),
            reenviarEmSegundosInicial = params.getOrNull<Int>(),
            chaveDocumento = params.getOrNull<br.com.frila.core.rede.ChaveDispositivoDocumento>(),
        )
    }
    viewModel { CadastroViewModel(get(), registrarEvento = get<RegistradorDeTelemetria>()::disparar, loginDocumentoAtivo = BuildConfig.LOGIN_DOCUMENTO_ATIVO, versaoApp = BuildConfig.VERSION_NAME) }
    // I1PonzKJ: o feed lê os bloqueados da sessão (o mesmo conjunto em que Denúncia e Bloqueio avulso gravam); sem o conjunto, nada se esconde.
    viewModel {
        FeedVagasViewModel(get(), get(), repositorioVagas = get(), registrarEvento = get<RegistradorDeTelemetria>()::disparar, bloqueios = getOrNull())
    }
    /** L2-4: a vaga da lista; aberta pelo id (link, aviso), vem também o detalhe lido do servidor (segundo parâmetro, opcional). */
    viewModel { params ->
        DetalheVagaViewModel(
            params.get<VagaAbertaDto>(),
            get(),
            detalhe = params.getOrNull<VagaDto>(),
            registrarEvento = get<RegistradorDeTelemetria>()::disparar,
            buscarTurnoConfirmado = get<ServicoTurnos>()::turnoConfirmadoNaVaga,
            buscarCandidaturaPendente = { vagaId ->
                get<ServicoVagas>().minhasCandidaturas(estado = "pendente").firstOrNull { it.vaga.id == vagaId }?.id
            },
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
            envios = getOrNull(),
        )
    }
    /**
     * Quem recebe o profissional no local de cada vaga agendada (`detalhe_vaga`, uma leitura por vaga) guardado na sessão: a atualização
     * automática e o puxar para atualizar de Meus turnos não a repetem. Logout, troca de conta e expiração o esvaziam (`limparGuardas`).
     */
    single {
        QuemRecebeDasVagas { vagaId ->
            val vaga = get<ServicoVagas>().detalheVaga(vagaId)
            QuemRecebeDasVagas.DetalheDoLocal(vaga.responsavelLocal, vaga.observacoes, vaga.local.takeIf { vaga.enderecoLiberado != false })
        }
    }
    viewModel {
        val armazenamento = get<ArmazenamentoDeSessao>()
        MeusTurnosViewModel(get(), filaDeAcoes = get(), quemRecebeDasVagas = get(),
            repositorioTurnos = get(), envios = getOrNull(), registros = getOrNull(),
            contaAtual = { contaDaSessaoParaTelemetria(armazenamento.obterSessao()) }, sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
            registrarEvento = get<RegistradorDeTelemetria>()::disparar,
            // Não há evento de telemetria para isto (o conjunto é fechado pelo contrato): só o log, com o id do turno e nada mais.
            registrarLinhaDescartada = { Log.w("FrilaTurnos", "Turno com dados ilegíveis ficou fora de Meus turnos: $it") })
    }
    viewModel { (turnoId: String, coordenadaDaVaga: Coordenada?) ->
        val armazenamento = get<ArmazenamentoDeSessao>()
        val sincronizador = get<SincronizadorDeAcoes>()
        val escopoDaFila = get<CoroutineScope>(named("escopoDaFilaDeAcoes"))
        CheckinViewModel(
            turnoId, coordenadaDaVaga, get(), get(),
            registrarEvento = get<RegistradorDeTelemetria>()::disparar,
            filaDeAcoes = get(),
            contaAtual = { contaDaSessaoParaTelemetria(armazenamento.obterSessao()) }, sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
            pedirReenvio = { escopoDaFila.launch { sincronizador.sincronizar() } },
            marcas = get(),
            registros = get(),
        )
    }
    viewModel {
        val armazenamento = get<ArmazenamentoDeSessao>()
        AvaliacaoViewModel(
            get(), repositorioTurnos = get(), registrarEvento = get<RegistradorDeTelemetria>()::disparar,
            filaDeAcoes = get(),
            contaAtual = { contaDaSessaoParaTelemetria(armazenamento.obterSessao()) }, sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
        )
    }
    /** #789: o "Sair" e a exclusão do perfil passam pelo coordenador, que fecha o cliente Ktor da conta que saiu. */
    viewModel {
        val coordenadorDeLogout = get<CoordenadorDeLogout>()
        PerfilViewModel(
            get(),
            get(),
            coordenadorDeLogout,
            preferenciasNotificacao = get(),
            servicoConta = get(),
            exportarMeusDados = get<ServicoConta>()::exportarMeusDados,
            revogarDispositivos = get<ServicoAutenticacao>()::revogarDispositivos,
            sairDaConta = coordenadorDeLogout::sairDaConta,
        )
    }
    viewModel { (turnoId: String) -> OcorrenciaTurnoViewModel(turnoId, get()) }
    /**
     * Exclusão de conta (RF25, UC16): só depois do sucesso do servidor a sessão local é limpa; uma
     * recusa (`409 administrador_unico`) deixa a conta de pé e a sessão valendo.
     *
     * A conta é a da sessão com que a tela foi aberta: o pedido só sai com o token dela e a limpeza só apaga a sessão dela.
     */
    viewModel {
        val servicoPerfil = get<ServicoPerfil>()
        val servicoTurnos = get<ServicoTurnos>()
        val servicoConta = get<ServicoConta>()
        val servicoMembros = get<ServicoMembros>()
        val servicoVagas = get<ServicoVagas>()
        val coordenadorDeLogout = get<CoordenadorDeLogout>()
        val contaAtual = { contaDaSessaoParaTelemetria(coordenadorDeLogout.obterSessao()) }
        val conta = contaAtual()
        // Lido já: quando a exclusão termina, a sessão pode não estar mais aqui (o 401 de uma conta excluída a apaga).
        val emailDaConta = coordenadorDeLogout.obterSessao()?.accessToken?.let(ServicoAutenticacao::extrairEmailDoJwt)
        val aparelhosLembrados = get<ArmazenamentoDeDispositivo>()
        val marcas = get<MarcasDaConta>()
        // O 401 de uma conta já excluída apaga a sessão guardada antes de a conferência rodar: o token do envio fica para ela.
        var tokenDoEnvio: String? = null
        val tokenDaConta = { coordenadorDeLogout.obterSessao()?.takeIf { conta != null && contaDaSessaoParaTelemetria(it) == conta }?.accessToken }
        ExclusaoDeContaViewModel(
            excluir = {
                // Sem sessão não apaga o token do pedido anterior: é com ele que a conferência ainda pode ser feita.
                tokenDaConta()?.let { tokenDoEnvio = it }
                servicoPerfil.excluirConta(conta ?: throw SessaoDaExclusaoMudou())
            },
            conferirConta = { (tokenDaConta() ?: tokenDoEnvio)?.let { servicoPerfil.conferirConta(it) } ?: SituacaoDaConta.DESCONHECIDA },
            aoConcluir = {
                // Nada da conta excluída fica no aparelho, nem o "lembrar este aparelho", que a saída comum preserva. Só o dela.
                emailDaConta?.let(aparelhosLembrados::removerToken)
                conta?.let(coordenadorDeLogout::encerrarContaExcluida)
            },
            outraContaNoAparelho = { contaAtual().let { it != null && it != conta } },
            // Só lê, para a tela listar os turnos futuros que a exclusão cancela: do profissional, ou das casas do contratante.
            consultarTurnos = { consultarTurnosDaConta(servicoConta, servicoTurnos, servicoMembros, servicoVagas) },
            escopoDoPedido = get(named(ESCOPO_DA_EXCLUSAO)),
            emVoo = get(),
            duvidaGuardada = conta != null && marcas.exclusaoSemConfirmacao(conta),
            guardarDuvida = { duvida -> if (conta != null) marcas.guardarExclusaoSemConfirmacao(conta, duvida) },
        )
    }
    viewModel { params ->
        val alvoTipo = params.values.getOrNull(0) as TipoDeAlvo
        val alvoId = params.values.getOrNull(1) as String
        val turnoId = params.values.getOrNull(2) as? String
        val chamadaId = params.values.getOrNull(3) as? String
        val fotoId = params.values.getOrNull(4) as? String
        val vagaId = params.values.getOrNull(5) as? String
        val estadoSalvo = params.values.getOrNull(6) as? SavedStateHandle
            ?: getOrNull<SavedStateHandle>()
            ?: SavedStateHandle()
        val confianca = get<ServicoConfianca>()
        val bloqueios = get<BloqueiosDaSessao>()
        DenunciaViewModel(
            alvoTipo = alvoTipo,
            alvoId = alvoId,
            denunciar = confianca::denunciar,
            bloquear = { tipo, id -> bloqueios.registrandoAposSucesso(tipo, id) { confianca.bloquear(tipo, id) } },
            turnoId = turnoId,
            chamadaId = chamadaId,
            fotoId = fotoId,
            vagaId = vagaId,
            enviarVagaId = vagaIdNaDenunciaAtivo,
            bloqueios = bloqueios,
            estadoSalvo = estadoSalvo,
            denunciaUrgente = recursosGuardados()?.denunciaUrgente == true,
            denunciaUrgenteDepois = getOrNull<Context>()?.let { contexto ->
                CacheDeConfiguracaoDoAppPreferencias(contexto).aoMudar("android", BuildConfig.VERSION_NAME)
                    .map { it?.recursos?.denunciaUrgente == true }
            },
            vagaDoTurno = { turno -> get<ServicoTurnos>().listarMeusTurnos().firstOrNull { it.id == turno }?.vaga?.id },
            bloquearComRegra = bloqueioComRegra(confianca, bloqueios),
            chavesIncertas = chavesIncertas(),
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    // GpINsbhj: o bloqueio avulso de quem chamou (chamada recebida) e, no item 187, do perfil público visto pela casa.
    viewModel { (alvoTipo: TipoDeAlvo, alvoId: String) ->
        val confianca = get<ServicoConfianca>()
        val bloqueios = get<BloqueiosDaSessao>()
        BloqueioDeAlvoViewModel(
            alvoTipo = alvoTipo,
            alvoId = alvoId,
            bloquear = { tipo, id -> bloqueios.registrandoAposSucesso(tipo, id) { confianca.bloquear(tipo, id) } },
            bloqueios = bloqueios,
            bloquearComRegra = bloqueioComRegra(confianca, bloqueios),
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    viewModel { (estabelecimentoId: String) ->
        val confianca = get<ServicoConfianca>()
        EquipeDeConfiancaViewModel(
            estabelecimentoId = estabelecimentoId,
            listar = confianca::equipeDeConfianca,
            removerMembro = confianca::removerDaEquipe,
            sair = confianca::sairDaEquipe,
        )
    }
    /** Cadastro do estabelecimento do contratante (RF02, UC10). */
    viewModel {
        val membros = get<ServicoMembros>()
        // Busca de endereço pelo Geocoder da plataforma; sem Context (testes de JVM) não há busca e o cadastro segue com as coordenadas digitadas.
        val buscador = getOrNull<Context>()?.let { BuscadorDeEnderecoDoSistema(it, GeocodificadorDfOffline::casarRegiaoAdministrativa) }
        CadastroEstabelecimentoViewModel(cadastrar = membros::cadastrarEstabelecimento, buscador = buscador)
    }
    /**
     * Publicação de vaga (RF04, UC01). A rota só traz o id da casa; endereço, Região Administrativa e
     * ponto vêm de `meu_estabelecimento`, lidos antes de criar o ViewModel, que recebe o conjunto pronto.
     */
    viewModel { (estabelecimento: EstabelecimentoDaVaga) ->
        val vagas = get<ServicoVagas>()
        val armazenamento = get<ArmazenamentoDeSessao>()
        PublicarVagaViewModel(
            estabelecimento = estabelecimento,
            buscarFuncoes = vagas::listarFuncoes,
            enviarVaga = vagas::publicarVaga,
            guarda = getOrNull(),
            lerValoresParaComparar = {
                if (consultarConfiguracaoDoApp(get<GestorClienteKtor>().clienteAtual).recursos.valorSugerido) vagas.valoresParaComparar() else emptyList()
            },
            filaDeAcoes = get(),
            contaAtual = { contaDaSessaoParaTelemetria(armazenamento.obterSessao()) }, sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
            registrarEvento = get<RegistradorDeTelemetria>()::disparar,
        )
    }
    /**
     * Equipe da casa (RF21): lista, convite por link, remover e tornar administrador. O link do convite sai da origem da web
     * dos endereços oficiais; o papel de quem abriu a tela vem da rota (lido de `meus_estabelecimentos`).
     */
    viewModel { (estabelecimentoId: String, papel: PapelMembro?) ->
        val membros = get<ServicoMembros>()
        EquipeDaCasaViewModel(
            estabelecimentoId = estabelecimentoId,
            papel = papel,
            listar = membros::listarMembrosDaCasa,
            convidar = membros::convidarMembro,
            remover = membros::removerMembro,
            transferir = membros::transferirAdministracao,
            // Só com a chave do servidor lida e ligada; sem ela, nenhum pedido novo.
            convitesLigados = recursosGuardados()?.cancelarConvite == true,
            listarConvites = membros::listarConvites,
            cancelarConvite = membros::cancelarConvite,
            // A web do MESMO ambiente do app: o debug (Supabase DEV) abre a web DEV, o release abre a web Prod.
            montarLink = { token -> EnderecosOficiais.padrao.copy(origemDaWeb = OrigemDaWeb.doAmbiente()).linkDoConvite(token) },
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    /** "Tenho um convite": cola o link ou o código e aceita (`aceitar_convite_membro`). */
    viewModel { TenhoUmConviteViewModel(aceitar = get<ServicoMembros>()::aceitarConviteMembro) }
    /** Trocar de casa: `meus_estabelecimentos`, sem RPC própria. */
    viewModel { TrocarDeCasaViewModel(listar = get<ServicoMembros>()::listarMeusEstabelecimentos) }
    /** A escala pendente de cada casa, acima da tela (a pendência sobrevive a sair e voltar); o logout a esvazia pelo [CacheVagasDaSessao]. */
    single { GuardaDaEscala() }
    single { GuardaDaPublicacao() }
    single { GuardaDaRepublicacao() }
    /** Escala de evento (RF19, `publicar_escala`): o mesmo estabelecimento lido da publicação de vaga, com a chave única da escala. */
    viewModel { (estabelecimento: EstabelecimentoDaVaga) ->
        val vagas = get<ServicoVagas>()
        EscalaDeEventoViewModel(
            estabelecimento = estabelecimento,
            buscarFuncoes = vagas::listarFuncoes,
            enviarEscala = vagas::publicarEscala,
            lerValoresParaComparar = {
                if (consultarConfiguracaoDoApp(get<GestorClienteKtor>().clienteAtual).recursos.valorSugerido) vagas.valoresParaComparar() else emptyList()
            },
            guarda = get(),
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    /**
     * Candidatos de uma vaga em seleção e a escolha (RF09, UC04). `posicoesAbertas` e `inicioDaVaga` vêm
     * da tela de origem, que conhece a vaga; nulos escondem o aviso da última posição e o prazo de escolha.
     */
    viewModel { parametros ->
        val vagaId: String = parametros[0]
        val posicoesAbertas: Int? = parametros[1]
        val inicioDaVaga: Instant? = parametros[2]
        // A casa é opcional: a rota aberta por aviso push só traz a vaga. Sem ela, o ViewModel não confere o painel.
        val estabelecimentoId: String? = parametros.values.getOrNull(3) as? String
        val vagas = get<ServicoVagas>()
        CandidatosDaVagaViewModel(
            vagaId = vagaId,
            buscar = vagas::candidatosDaVaga,
            escolher = vagas::escolherCandidato,
            posicoesAbertas = posicoesAbertas,
            inicioDaVaga = inicioDaVaga,
            relerVaga = estabelecimentoId?.let { casa -> { relerVagaNoPainel(vagas, casa, vagaId) } },
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    /**
     * Minhas vagas do contratante (RF20, UC07): o painel do estabelecimento da rota. `nomeEstabelecimento`
     * e `vagaRecemPublicadaId` são opcionais: sem eles a tela não mostra o nome nem destaca uma vaga.
     */
    viewModel { (estabelecimentoId: String, nomeEstabelecimento: String?, vagaRecemPublicadaId: String?) ->
        val vagas = get<ServicoVagas>()
        val armazenamento = get<ArmazenamentoDeSessao>()
        MinhasVagasViewModel(
            estabelecimentoId = estabelecimentoId,
            nomeEstabelecimento = nomeEstabelecimento,
            vagaRecemPublicadaId = vagaRecemPublicadaId,
            buscarPainel = vagas::painelEstabelecimento,
            confirmarCheckin = get<ServicoTurnos>()::confirmarCheckinManual,
            pararDeProcurar = if (BuildConfig.PARAR_DE_PROCURAR) vagas::pararDeProcurar else null,
            filaDeAcoes = get(),
            contaAtual = { contaDaSessaoParaTelemetria(armazenamento.obterSessao()) },
            envios = getOrNull(),
            sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
        )
    }
    /**
     * Acompanhamento do turno pela casa e confirmação do check-in manual (RF13, UC05, UC07). O contexto
     * (vaga, profissional, check-in) vem pronto da rota, que o lê do painel antes de criar o ViewModel.
     */
    viewModel { (contexto: ContextoDoTurnoContratante) ->
        val turnos = get<ServicoTurnos>()
        val vagas = get<ServicoVagas>()
        val armazenamento = get<ArmazenamentoDeSessao>()
        // L2-2: `reabrir` liga o botão "Reabrir vaga" (a tela a pergunta antes: reabrir registra a falta e não tem volta).
        AcompanhamentoContratanteViewModel(
            contexto = contexto,
            confirmar = turnos::confirmarCheckinManual,
            reabrir = turnos::reabrirPorAtraso,
            cancelar = turnos::cancelarPosicao,
            // O painel da casa não traz a avaliação: ela vem de `meus_turnos` da casa (`Turno.avaliacao`, contrato 0.2.31).
            lerTurnoDaCasa = { turnoId, casa ->
                turnos.listarMeusTurnosDaCasa(casa).firstOrNull { it.id == turnoId }
                    ?.let { LidoDoTurnoDaCasa(avaliacao = it.avaliacao?.resposta, saiu = it.checkoutEm != null) }
            },
            filaDeAcoes = get(),
            contaAtual = { contaDaSessaoParaTelemetria(armazenamento.obterSessao()) }, sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
            registrarEvento = get<RegistradorDeTelemetria>()::disparar,
            reler = { atual ->
                val casa = atual.estabelecimentoId
                val inicio = atual.inicio
                val fim = atual.fim
                if (casa == null || inicio == null || fim == null) null else {
                    vagas.painelEstabelecimento(casa, inicio, fim).getOrNull()?.vagas
                        ?.firstNotNullOfOrNull { vaga -> vaga.posicoes.firstOrNull { it.id == atual.posicaoId }
                            ?.let { ContextoDoTurnoContratante.dePainel(vaga.vaga, it, casa, vaga.buscaEncerradaEm != null) } }
                }
            },
            envios = getOrNull(),
        )
    }
    /**
     * Lado da casa na chamada direta (UC de contratação direta, 0.2.88). As chaves `chamada_direta` e
     * `busca_profissionais` vêm da configuração do app, lida a cada abertura da folha ou da busca.
     */
    viewModel { (id: String) ->
        PerfilPublicoViewModel(id = id, buscar = get<ServicoChamadaDireta>()::perfilPublico)
    }
    viewModel { parametros ->
        val profissionalId: String = parametros[0]
        val estabelecimentoId: String = parametros[1]
        val regiaoId = parametros.values.getOrNull(2) as? Int
        val vagaAnterior = parametros.values.getOrNull(3) as? VagaAnteriorChamada
        val chamadas = get<ServicoChamadaDireta>()
        val membros = get<ServicoMembros>()
        val vagas = get<ServicoVagas>()
        val gestor = get<GestorClienteKtor>()
        ChamadaDiretaViewModel(
            profissionalId = profissionalId,
            estabelecimentoId = estabelecimentoId,
            recursoHabilitado = { consultarConfiguracaoDoApp(gestor.clienteAtual).recursos.chamadaDireta },
            buscarCasa = membros::meuEstabelecimento,
            buscarFuncoes = vagas::listarFuncoes,
            chamar = chamadas::chamarProfissional,
            regiaoId = regiaoId,
            vagaAnterior = vagaAnterior,
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    viewModel { parametros ->
        val vagaId: String = parametros[0]
        // Aberta por um aviso, a rota só sabe a vaga: sem o segundo, vale o que o servidor responder.
        val buscaEncerrada = parametros.values.getOrNull(1) as? Boolean ?: false
        val estabelecimentoId = parametros.values.getOrNull(2) as? String
        val chamadas = get<ServicoChamadaDireta>()
        val vagas = get<ServicoVagas>()
        AcompanharChamadasViewModel(
            vagaId = vagaId,
            listar = chamadas::minhasChamadas,
            cancelarChamada = chamadas::cancelarChamada,
            publicarAPartirDaChamada = chamadas::publicarAPartirDaChamada,
            buscaEncerrada = buscaEncerrada,
            estabelecimentoId = estabelecimentoId,
            buscarVagaNoPainel = { casaId -> relerVagaNoPainel(vagas, casaId, vagaId) },
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    viewModel { (vaga: br.com.frila.core.rede.VagaNoPainelDto, estabelecimentoId: String) ->
        val confianca = get<ServicoConfianca>()
        val chamadas = get<ServicoChamadaDireta>()
        ChamarOutraPessoaViewModel(
            vaga = vaga,
            estabelecimentoId = estabelecimentoId,
            buscarEquipe = confianca::equipeDeConfianca,
            chamarProfissional = chamadas::chamarProfissional,
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    /** O envio pendente da busca de cada casa, acima da tela; o logout o esvazia pelo [CacheVagasDaSessao], como a guarda da escala. */
    single { GuardaDaBusca() }
    /** Busca de profissionais (tela PROVISÓRIA até o high-fi do Fabrício), atrás da chave `busca_profissionais`. */
    viewModel { (estabelecimentoId: String) ->
        val chamadas = get<ServicoChamadaDireta>()
        val gestor = get<GestorClienteKtor>()
        BuscaDeProfissionaisViewModel(
            estabelecimentoId = estabelecimentoId,
            recursoHabilitado = { consultarConfiguracaoDoApp(gestor.clienteAtual).recursos.buscaProfissionais },
            buscarProfissionais = chamadas::buscarProfissionais,
            chamarProfissional = chamadas::chamarProfissional,
            aceitarTermos = chamadas::aceitarTermos,
            // 0.2.95: os termos da vaga do 409 trabalho_ja_aberto, como a casa os lê (seguindo o cursor).
            minhasChamadas = { estado, cursor -> chamadas.minhasChamadas(estado = estado, cursor = cursor) },
            detalheChamada = chamadas::detalheChamada,
            listarFuncoes = get<ServicoVagas>()::listarFuncoes,
            listarRegioes = get<ServicoDeRegioes>()::regioesAtivas,
            buscarCasa = get<ServicoMembros>()::meuEstabelecimento,
            guarda = get(),
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    /**
     * Apresentação e regiões do profissional (L1-2): `meu_perfil_detalhado`, as regiões ativas e as duas gravações. As quatro operações chegam por
     * função ao ViewModel; a rota é do `AppNavegacao`.
     */
    viewModel {
        val perfil = get<ServicoPerfil>()
        val chamadas = get<ServicoChamadaDireta>()
        ApresentacaoERegioesViewModel(
            carregarPerfil = chamadas::meuPerfilDetalhado,
            carregarRegioes = perfil::regioesAdministrativas,
            salvarApresentacao = perfil::atualizarApresentacaoProfissional,
            salvarRegioes = perfil::definirRegioesAtendidas,
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    /**
     * Ponto base (tela provisória): a pessoa escolhe uma das regiões administrativas do DF, que já estão no app, e o centro dela vira o ponto
     * base. Nada lê a posição do aparelho nem consulta serviço de endereço.
     */
    viewModel {
        val perfil = get<ServicoPerfil>()
        val buscador = getOrNull<Context>()?.let { BuscadorDeEnderecoDoSistema(it, GeocodificadorDfOffline::casarRegiaoAdministrativa) }
        PontoBaseViewModel(
            opcoes = GeocodificadorDfOffline.REGIOES_ADMINISTRATIVAS.map { OpcaoDePontoBase(it.nome, it.centroide) },
            carregarPerfil = perfil::obterMeuPerfilProfissional,
            carregarFuncoes = get<ServicoVagas>()::listarFuncoes,
            criarPerfil = perfil::criarPerfilProfissional,
            atualizarPerfil = perfil::atualizarPerfilProfissional,
            buscarEnderecos = buscador?.takeIf { it.disponivel }?.let { b ->
                { consulta ->
                    b.buscar(consulta).map { OpcaoDePontoBase(it.texto, br.com.frila.core.dominio.modelo.Coordenada(it.latitude, it.longitude)) }
                }
            },
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    /**
     * Funções e horários (Item #17 da Paridade, Lote B): o profissional vê e edita as funções exercidas
     * e a grade semanal de disponibilidade (7 dias, início e fim).
     */
    viewModel {
        val perfil = get<ServicoPerfil>()
        val vagas = get<ServicoVagas>()
        FuncoesEHorariosViewModel(
            carregarPerfil = perfil::obterMeuPerfilProfissional,
            carregarFuncoes = vagas::listarFuncoes,
            criarPerfil = perfil::criarPerfilProfissional,
            atualizarPerfil = perfil::atualizarPerfilProfissional,
            // Sem perfil, a tela o cria já com o ponto base, como o iOS (#1434).
            opcoesDePontoBase = GeocodificadorDfOffline.REGIOES_ADMINISTRATIVAS.map { OpcaoDePontoBase(it.nome, it.centroide) },
            resolverFuncoes = vagas::resolverServico,
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    /**
     * Histórico de turnos e extrato (Item #32 da Paridade, Lote C).
     */
    // rUFapFEL: com o id da casa como parâmetro é o histórico da casa (só CSV); sem parâmetro, o do profissional.
    viewModel { parametros ->
        HistoricoDeTurnosViewModel(
            servicoTurnos = get<ServicoTurnos>(),
            estabelecimentoId = parametros.getOrNull<String>(),
        )
    }
    /**
     * Por que recebo vagas (Item #34 da Paridade, Lote C): transparência dos critérios de notificação
     * e acompanhamento de revisão do despacho.
     */
    viewModel {
        val conta = get<ServicoConta>()
        val confianca = get<ServicoConfianca>()
        PorQueReceboVagasViewModel(
            carregarCriterios = conta::criteriosDeNotificacao,
            sairDaEquipe = confianca::sairDaEquipe,
        )
    }
    /**
     * Foto de perfil (L1-3): o detector e o preparo do JPEG são do aparelho (sem rede); só o envio fala com o servidor. O `Context` só é pedido
     * na hora de preparar a foto, para o grafo montar também onde não há `Context` (testes).
     */
    single<ConferidorDeRostoDaFoto> { ConferidorDeRostoDoAndroid() }
    single<PreparadorDaFotoDePerfil> {
        val escopo = this
        object : PreparadorDaFotoDePerfil {
            override suspend fun preparar(referencia: String): ByteArray =
                PreparadorDeJpegDoAparelho(escopo.get<Context>()).preparar(referencia)

            override suspend fun preparar(referencia: String, recorte: br.com.frila.feature.perfil.RecorteQuadradoDaFoto): ByteArray =
                PreparadorDeJpegDoAparelho(escopo.get<Context>()).preparar(referencia, recorte)
        }
    }
    viewModel {
        val midia = get<ServicoMidia>()
        val fluxo = FluxoDaFotoDePerfil(get<ConferidorDeRostoDaFoto>(), midia)
        val preparador = get<PreparadorDaFotoDePerfil>()
        FotoDePerfilViewModel(
            prepararJpeg = preparador::preparar,
            prepararJpegComRecorte = preparador::preparar,
            enviar = fluxo::enviar,
            listarMidias = midia::minhasMidias,
            pedirNovaAnaliseMidia = midia::pedirNovaAnaliseMidia,
            removerMidia = midia::removerMidia,
            aoRemoverFotoLocal = {
                val ctx = getOrNull<Context>()
                if (ctx == null) {
                    true
                } else {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        br.com.frila.feature.perfil.CompressorDeFotoPerfil.descartarTodosOsAvatares(ctx)
                    }
                }
            },
        )
    }
    /**
     * Código de chegada (L1-4b): o profissional digita o código que a casa mostra. A distância é medida no toque, até o ponto da vaga (só ela sai,
     * nunca a coordenada); `aoPresencaVerificada` avisa a tela para reler o turno.
     */
    viewModel { (turnoId: String, coordenadaDaVaga: Coordenada?, aoPresencaVerificada: (() -> Unit)?) ->
        val turnos = get<ServicoTurnos>()
        val localizacao = get<ProvedorDeLocalizacao>()
        val armazenamento = get<ArmazenamentoDeSessao>()
        ValidacaoDoCodigoViewModel(
            turnoId = turnoId,
            validar = turnos::validarCodigoCheckin,
            medirDistancia = { lugar -> MedidorDeDistancia(localizacao, if (lugar == null) coordenadaDaVaga else lugar.ponto).medir() },
            aoPresencaVerificada = aoPresencaVerificada,
            registros = get(),
            sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
        )
    }
    /** Código de chegada, lado da casa (L1-5): `gerar_codigo_checkin`; `aoConfirmar` avisa a tela quando a presença foi verificada. */
    viewModel { (turnoId: String, aoConfirmar: (() -> Unit)?) ->
        CodigoDaCasaViewModel(turnoId = turnoId, gerar = get<ServicoTurnos>()::gerarCodigoCheckin, aoConfirmar = aoConfirmar)
    }
    /**
     * Lote 2 do Android (L2-8): as telas provisórias ligadas. Cada ViewModel recebe a chamada do serviço por função; os parâmetros vêm da rota.
     * L2-3: a casa cancela a vaga inteira e a republica (inteira ou só as posições que a seleção deixou vazias).
     */
    viewModel { (vagaId: String, inicioDaVaga: Instant?) ->
        val armazenamento = get<ArmazenamentoDeSessao>()
        CancelarVagaViewModel(vagaId = vagaId, inicioDaVaga = inicioDaVaga, cancelar = get<ServicoVagas>()::cancelarVaga,
            filaDeAcoes = get(), contaAtual = { contaDaSessaoParaTelemetria(armazenamento.obterSessao()) }, sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
            registrarEvento = get<RegistradorDeTelemetria>()::disparar, envios = getOrNull())
    }
    viewModel { (vagaId: String, selecao: Boolean, duracaoOriginal: Duration) ->
        val armazenamento = get<ArmazenamentoDeSessao>()
        RepublicarVagaViewModel(vagaId = vagaId, selecao = selecao, duracaoOriginal = duracaoOriginal,
            republicar = get<ServicoVagas>()::republicarVaga,
            guarda = getOrNull(),
            filaDeAcoes = get(),
            contaAtual = { contaDaSessaoParaTelemetria(armazenamento.obterSessao()) }, sessaoDaAcao = { sessaoDaAcao(armazenamento.obterSessao()) },
            registrarEvento = get<RegistradorDeTelemetria>()::disparar)
    }
    viewModel { (vagaId: String, posicoesRestantes: Int, aoRepublicar: (String) -> Unit, aoMudarOPainel: () -> Unit) ->
        RepublicarPosicoesRestantesViewModel(
            vagaId = vagaId,
            posicoesRestantes = posicoesRestantes,
            republicar = get<ServicoVagas>()::republicarPosicoesRestantes,
            aoRepublicar = aoRepublicar,
            aoMudarOPainel = aoMudarOPainel,
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    /** L2-4: a vaga aberta pelo id (`detalhe_vaga`); as candidaturas da conta e a retirada de uma (`aoRetirar` avisa a lista). */
    viewModel { (vagaId: String) ->
        val vagas = get<ServicoVagas>()
        val turnos = get<ServicoTurnos>()
        // xdvUylw7 + oOHEhZjh: com a vaga indisponível, quem tem turno confirmado vai direto ao turno; senão a candidatura recusada ou expirada muda o texto.
        AberturaDeVagaViewModel(
            vagaId = vagaId,
            buscarDetalhe = vagas::detalheVaga,
            buscarMinhasCandidaturas = { vagas.minhasCandidaturas() },
            buscarTurnoConfirmado = turnos::turnoConfirmadoNaVaga,
        )
    }
    viewModel {
        val vagas = get<ServicoVagas>()
        val turnos = get<ServicoTurnos>()
        // ARHvBJEK: `meus_turnos` reduzido a `turno id -> estado`, para a aceita de turno cancelado não dizer "Confirmada".
        MinhasCandidaturasViewModel(
            buscar = { vagas.minhasCandidaturas() },
            buscarEstadosDosTurnos = { turnos.listarMeusTurnos().associate { it.id to it.estado } },
        )
    }
    viewModel { (candidaturaId: String, aoRetirar: () -> Unit) ->
        val vagas = get<ServicoVagas>()
        RetirarCandidaturaViewModel(
            candidaturaId = candidaturaId,
            retirar = vagas::retirarCandidatura,
            minhasCandidaturas = { vagas.minhasCandidaturas() },
            aoRetirar = aoRetirar,
            registrarEvento = get<RegistradorDeTelemetria>()::disparar,
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    /** L2-5: a situação da conta e a contestação da suspensão (`aoReativar` reavalia a abertura); o pedido de revisão do despacho. */
    viewModel { (aoReativar: () -> Unit) ->
        val conta = get<ServicoConta>()
        ContaSuspensaViewModel(buscarSituacao = conta::situacaoDaConta, contestar = conta::contestarSuspensao, aoReativar = aoReativar)
    }
    single {
        val conta = get<ServicoConta>()
        val turnos = get<ServicoTurnos>()
        val fila = get<br.com.frila.core.rede.FilaDeAcoes>()
        val sessao = get<ArmazenamentoDeSessao>()
        GuardaDocumento(conta::minhaConta, turnos::listarMeusTurnos, fila::pendentes,
            { contaDaSessaoParaTelemetria(sessao.obterSessao()) })
    }
    viewModel { br.com.frila.feature.conta.DocumentoPendenteViewModel(get()) }
    viewModel { ContestarDespachoViewModel(pedirRevisao = get<ServicoConta>()::pedirRevisaoDespacho) }
    /** L2-6: bloqueios da conta (listar e desfazer) e "Incluir na equipe" do profissional que cumpriu turno. */
    viewModel {
        val confianca = get<ServicoConfianca>()
        val bloqueios = get<BloqueiosDaSessao>()
        BloqueiosViewModel(
            listar = confianca::listarBloqueios,
            desfazer = { tipo, id -> bloqueios.removendoAposSucesso(tipo, id) { confianca.desbloquear(tipo, id) } },
            bloquear = { tipo, id -> bloqueios.registrandoAposSucesso(tipo, id) { confianca.bloquear(tipo, id) } },
            bloquearComRegra = bloqueioComRegra(confianca, bloqueios),
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    viewModel { (estabelecimentoId: String, profissionalId: String) ->
        val confianca = get<ServicoConfianca>()
        IncluirNaEquipeViewModel(
            estabelecimentoId = estabelecimentoId,
            profissionalId = profissionalId,
            listar = confianca::equipeDeConfianca,
            incluirMembro = confianca::incluirNaEquipe,
        )
    }
    /** Chamada direta, lado do profissional (contrato 0.2.88): serviços com preço, preferências e chamada recebida. */
    viewModel {
        val chamadas = get<ServicoChamadaDireta>()
        val especialidades = get<ServicoDeEspecialidades>()
        EditarServicosViewModel(
            carregarPerfil = chamadas::meuPerfilDetalhado,
            listarEspecialidades = especialidades::especialidadesDaFuncao,
            definir = chamadas::definirServicos,
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    viewModel {
        val chamadas = get<ServicoChamadaDireta>()
        PreferenciasChamadaViewModel(
            carregarPerfil = chamadas::meuPerfilDetalhado,
            definirPreferencias = chamadas::definirPreferenciaChamadas,
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
        )
    }
    viewModel { (chamadaId: String) ->
        val chamadas = get<ServicoChamadaDireta>()
        ChamadaRecebidaViewModel(
            chamadaId = chamadaId,
            detalhar = chamadas::detalheChamada,
            responder = chamadas::responderChamada,
            sessaoDaAcao = { sessaoDaAcao(get<ArmazenamentoDeSessao>().obterSessao()) },
            envios = getOrNull(),
        )
    }
    viewModel { ChamadasRecebidasViewModel(listar = get<ServicoChamadaDireta>()::minhasChamadas) }
}

val todosOsModulos = listOf(moduloSeguranca, moduloRede, moduloNotificacoes, moduloLocalizacao, moduloFeatures, moduloDestinoDaConta)

/** A última configuração que o app recebeu, sem pedido novo: a tela nasce com ela e não muda no meio. */
private fun Scope.recursosGuardados(): RecursosDoAppDto? {
    val cache = getOrNull<CacheDeConfiguracaoDoApp>() ?: getOrNull<Context>()?.let { CacheDeConfiguracaoDoAppPreferencias(it) }
    return cache?.ler("android", BuildConfig.VERSION_NAME)?.recursos
}

/** `null` com `recursos.aceite_do_bloqueio` desligado: a tela e o pedido são os de sempre. */
private fun Scope.bloqueioComRegra(
    confianca: ServicoConfianca,
    bloqueios: BloqueiosDaSessao,
): (suspend (String, String) -> BloqueioDto)? {
    if (recursosGuardados()?.aceiteDoBloqueio != true) return null
    return { tipo, id ->
        bloqueios.registrandoAposSucesso(tipo, id) { confianca.bloquearComRegra(tipo, id, VERSAO_DA_REGRA_DO_BLOQUEIO) }
    }
}

private fun Scope.chavesIncertas(): ChavesIncertas {
    val contexto = getOrNull<Context>() ?: return ChavesIncertas.Nenhuma
    val sessao = get<ArmazenamentoDeSessao>()
    return ChavesIncertasDaConta(contexto, conta = { contaDaSessaoParaTelemetria(sessao.obterSessao()) })
}
