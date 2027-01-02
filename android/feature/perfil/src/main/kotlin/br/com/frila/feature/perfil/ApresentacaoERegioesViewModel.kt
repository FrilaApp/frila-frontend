package br.com.frila.feature.perfil

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.regra.naReleitura
import br.com.frila.core.rede.ApresentacaoDoProfissionalDto
import br.com.frila.core.rede.DefinirRegioesAtendidasDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.PerfilProfissionalDetalhadoDto
import br.com.frila.core.rede.RegiaoAdministrativaDto
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.SessaoMudou
import br.com.frila.core.rede.foiRespostaPerdida
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/** O rascunho e o estado da tela de apresentação e regiões do profissional. */
data class EstadoApresentacaoERegioes(
    val carregando: Boolean = false,
    /**
     * A leitura deu certo ao menos uma vez (ou o servidor disse que ainda não há perfil). Sem ela o formulário apareceria vazio, e
     * salvar apagaria o que está guardado: a tela não o desenha e [ApresentacaoERegioesViewModel.salvar] não manda nada.
     */
    val leituraFeita: Boolean = false,
    val salvando: Boolean = false,
    val sucesso: Boolean = false,
    val erroGeral: String? = null,
    val erroSobreMim: String? = null,
    val erroOndeTrabalhei: String? = null,
    val erroCursos: String? = null,
    val erroRegioes: String? = null,
    val sobreMim: String = "",
    val ondeTrabalhei: String = "",
    /** `menos_de_1_ano`... `mais_de_10_anos`; `null` = não informado. */
    val experienciaFaixa: String? = null,
    val cursos: List<String> = emptyList(),
    val novoCurso: String = "",
    /** `portugues`, `ingles`, `espanhol`, `libras`, `outro`. */
    val idiomas: Set<String> = emptySet(),
    val atendeTodoDf: Boolean = false,
    val regioesSelecionadas: Set<Int> = emptySet(),
    val regioesDisponiveis: List<RegiaoAdministrativaDto> = emptyList(),
    /** As regiões mudaram em outro aparelho: o aviso fica até a pessoa escolher. */
    val conflito: ConflitoDeRegioes? = null,
)

/** [mensagem] diz o que não foi gravado; [salvoAgora], o que o servidor tem. Sem [escolher], é só aviso. */
data class ConflitoDeRegioes(val mensagem: String, val salvoAgora: String, val escolher: Boolean = true)

/**
 * "Sobre mim", experiência, onde já trabalhou, cursos, idiomas e regiões atendidas (RN26/RN38/RN39/RN44; contrato 0.2.52 e
 * 0.2.53). Paridade com `ApresentacaoERegioesViewModel.swift`. Os limites são os do contrato: 600 caracteres em "Sobre mim", 400 em
 * "Onde já trabalhei", até 5 cursos de até 80 caracteres, contados em letras (um emoji vale um).
 *
 * As quatro operações chegam por função, para não amarrar o ViewModel a um serviço (a ligação é do L1-7): [carregarPerfil] é
 * `meu_perfil_detalhado`, [carregarRegioes] é `ServicoPerfil.regioesAdministrativas`, [salvarApresentacao] e [salvarRegioes] são
 * `ServicoPerfil.atualizarApresentacaoProfissional` e `definirRegioesAtendidas`.
 *
 * Só se salva depois de uma leitura que deu certo, como no iOS: os dois pedidos respondidos, ou `404` do perfil com o catálogo.
 * A releitura que falha depois disso mantém o que está na tela.
 *
 * Salvar manda a apresentação, só quando ela difere do que o servidor tinha na última leitura (ou o envio anterior ficou sem
 * resposta), e depois as regiões; se a apresentação falhar, as regiões não vão. Texto e experiência vazios saem
 * como `null`, que é o que limpa o campo no servidor (omitido deixaria como estava).
 *
 * As regiões vão com a versão do que a pessoa viu. Com `409 perfil_mudou` elas não são gravadas e a pessoa escolhe entre
 * [usarOSalvo] e [manterOQueEstaNaTela]; quem não mexeu nelas só vê o aviso e a lista salva. Servidor sem o campo de versão
 * não a recebe.
 */
class ApresentacaoERegioesViewModel(
    private val carregarPerfil: suspend () -> PerfilProfissionalDetalhadoDto,
    private val carregarRegioes: suspend () -> List<RegiaoAdministrativaDto>,
    private val salvarApresentacao: suspend (ApresentacaoDoProfissionalDto) -> PerfilProfissionalDetalhadoDto,
    private val salvarRegioes: suspend (DefinirRegioesAtendidasDto) -> PerfilProfissionalDetalhadoDto,
    escopo: CoroutineScope? = null,
    /** Cada ação usa a sessão de quem a pediu. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoApresentacaoERegioes())
    val estado: StateFlow<EstadoApresentacaoERegioes> = _estado.asStateFlow()

    /** Os campos como o servidor os tem: vazios antes da primeira leitura, depois o que foi lido ou salvo por último. */
    private var lido = EstadoApresentacaoERegioes()

    /** Conta os envios: uma leitura que cruzou com um deles pode ser de antes dele, e não mexe nos campos. */
    private var envios = 0

    /** Um envio da apresentação ficou sem resposta: até outra leitura, não se sabe o que o servidor tem. */
    private var apresentacaoIncerta = false

    /** As regiões a que [versaoDasRegioes] se refere ("todo o DF" e as marcadas). Só mudam junto com ela. */
    private var vistas: Pair<Boolean, Set<Int>> = false to emptySet()
    private var versaoDasRegioes: String? = null

    /** O que a leitura depois do `409` trouxe, guardado até a pessoa escolher. */
    private var noConflito: Pair<Pair<Boolean, Set<Int>>, String?>? = null

    /** Também é o "Tentar de novo". Com uma leitura em curso, não começa outra. */
    fun carregar(): Job {
        if (_estado.value.carregando) return escopoDeTrabalho.launch { }
        _estado.update { it.copy(carregando = true, erroGeral = null) }
        val salvandoAoPedir = _estado.value.salvando
        val enviosAoPedir = envios
        return escopoDeTrabalho.launch {
            val (perfil, catalogo) = try {
                coroutineScope {
                    val p = async { runCatching { carregarPerfil() } }
                    val c = async { runCatching { carregarRegioes() } }
                    p.await() to c.await()
                }
            } catch (erro: CancellationException) {
                throw erro
            }
            (perfil.exceptionOrNull() as? CancellationException)?.let { throw it }
            (catalogo.exceptionOrNull() as? CancellationException)?.let { throw it }
            val erroDoPerfil = perfil.exceptionOrNull()
            val erroDoCatalogo = catalogo.exceptionOrNull()
            when {
                erroDoCatalogo != null -> falharAoCarregar(erroDoCatalogo)
                // Quem ainda não tem perfil só precisa do catálogo para marcar as regiões.
                (erroDoPerfil as? ErroDaApi)?.codigo == CodigoErroAPI.NAO_ENCONTRADO ->
                    _estado.update { it.copy(carregando = false, leituraFeita = true, regioesDisponiveis = catalogo.getOrThrow()) }
                erroDoPerfil != null -> falharAoCarregar(erroDoPerfil)
                salvandoAoPedir || envios != enviosAoPedir ->
                    _estado.update { it.copy(carregando = false, leituraFeita = true, regioesDisponiveis = catalogo.getOrThrow()) }
                else -> aplicarPerfil(perfil.getOrThrow(), catalogo.getOrThrow())
            }
        }
    }

    private fun falharAoCarregar(erro: Throwable) {
        val semRede = (erro as? ErroDaApi)?.codigo == CodigoErroAPI.SEM_REDE
        _estado.update {
            val mensagem = when {
                !semRede -> TextosApresentacaoERegioes.ERRO_CARREGAR
                // Só com o formulário na tela há rascunho de que falar.
                it.leituraFeita -> TextosApresentacaoERegioes.ERRO_SEM_REDE
                else -> TextosApresentacaoERegioes.ERRO_SEM_REDE_AO_CARREGAR
            }
            it.copy(carregando = false, erroGeral = mensagem)
        }
    }

    private fun aplicarPerfil(perfil: PerfilProfissionalDetalhadoDto, catalogo: List<RegiaoAdministrativaDto>) {
        val antes = lido
        val agora = EstadoApresentacaoERegioes(
            sobreMim = perfil.apresentacao.orEmpty(),
            ondeTrabalhei = perfil.ondeTrabalhei.orEmpty(),
            experienciaFaixa = perfil.experienciaFaixa,
            cursos = perfil.cursos,
            idiomas = perfil.idiomas.toSet(),
            atendeTodoDf = perfil.atendeTodoDf,
            regioesSelecionadas = perfil.regioes.map { r -> r.id }.toSet(),
        )
        // Com o aviso aberto, as regiões só mudam pela escolha da pessoa.
        val esperandoEscolha = _estado.value.conflito?.escolher == true
        apresentacaoIncerta = false
        lido = if (esperandoEscolha) {
            agora.copy(atendeTodoDf = antes.atendeTodoDf, regioesSelecionadas = antes.regioesSelecionadas)
        } else {
            agora
        }
        _estado.update {
            // "Todo o DF" e as regiões marcadas são uma escolha só.
            val (todoDf, regioes) = if (esperandoEscolha) {
                it.atendeTodoDf to it.regioesSelecionadas
            } else {
                naReleitura(
                    it.atendeTodoDf to it.regioesSelecionadas,
                    antes.atendeTodoDf to antes.regioesSelecionadas,
                    agora.atendeTodoDf to agora.regioesSelecionadas,
                )
            }
            it.copy(
                carregando = false,
                leituraFeita = true,
                regioesDisponiveis = catalogo,
                sobreMim = naReleitura(it.sobreMim, antes.sobreMim, agora.sobreMim),
                ondeTrabalhei = naReleitura(it.ondeTrabalhei, antes.ondeTrabalhei, agora.ondeTrabalhei),
                experienciaFaixa = naReleitura(it.experienciaFaixa, antes.experienciaFaixa, agora.experienciaFaixa),
                cursos = naReleitura(it.cursos, antes.cursos, agora.cursos),
                idiomas = naReleitura(it.idiomas, antes.idiomas, agora.idiomas),
                atendeTodoDf = todoDf,
                regioesSelecionadas = regioes,
            )
        }
        // A versão só avança quando a tela não esconde uma mudança de regiões feita desde a versão que ela tinha.
        val doServidor = agora.atendeTodoDf to agora.regioesSelecionadas
        val naTela = _estado.value.let { it.atendeTodoDf to it.regioesSelecionadas }
        if (!esperandoEscolha && (naTela == doServidor || vistas == doServidor)) {
            vistas = doServidor
            versaoDasRegioes = perfil.versaoDasRegioes
        }
    }

    /** "Usar o que está salvo": as regiões da tela passam a ser as do servidor. */
    fun usarOSalvo() {
        val (salvas, _) = noConflito ?: return
        adotarOSalvo()
        _estado.update { it.copy(atendeTodoDf = salvas.first, regioesSelecionadas = salvas.second, conflito = null, erroRegioes = null) }
    }

    /** "Manter o que está na tela": só fecha o aviso e guarda a versão nova; quem grava é o salvar. */
    fun manterOQueEstaNaTela() {
        if (noConflito == null) return
        adotarOSalvo()
        _estado.update { it.copy(conflito = null) }
    }

    private fun adotarOSalvo() {
        val (salvas, versao) = noConflito ?: return
        noConflito = null
        lido = lido.copy(atendeTodoDf = salvas.first, regioesSelecionadas = salvas.second)
        vistas = salvas
        versaoDasRegioes = versao
    }

    fun alterarSobreMim(texto: String) = _estado.update { it.copy(sobreMim = texto, erroSobreMim = null) }

    fun alterarOndeTrabalhei(texto: String) = _estado.update { it.copy(ondeTrabalhei = texto, erroOndeTrabalhei = null) }

    fun escolherExperiencia(faixa: String?) = _estado.update { it.copy(experienciaFaixa = faixa) }

    fun alterarNovoCurso(texto: String) = _estado.update { it.copy(novoCurso = texto, erroCursos = null) }

    fun adicionarCurso() {
        _estado.update { atual ->
            val curso = atual.novoCurso.trim()
            when {
                curso.isEmpty() -> atual
                atual.cursos.size >= LIMITE_CURSOS -> atual.copy(erroCursos = TextosApresentacaoERegioes.LIMITE_CURSOS)
                letras(curso) > LIMITE_CURSO_CARACTERES -> atual.copy(erroCursos = TextosApresentacaoERegioes.CURSO_MUITO_LONGO)
                else -> atual.copy(cursos = atual.cursos + curso, novoCurso = "", erroCursos = null)
            }
        }
    }

    fun removerCurso(indice: Int) {
        _estado.update { atual ->
            if (indice !in atual.cursos.indices) atual
            else atual.copy(cursos = atual.cursos.filterIndexed { i, _ -> i != indice }, erroCursos = null)
        }
    }

    fun alternarIdioma(idioma: String) {
        _estado.update { it.copy(idiomas = if (idioma in it.idiomas) it.idiomas - idioma else it.idiomas + idioma) }
    }

    /** Ligar "todo o DF" limpa as regiões marcadas (o servidor ignora a lista nesse caso). */
    fun alternarTodoDf(ligado: Boolean) {
        _estado.update {
            it.copy(atendeTodoDf = ligado, regioesSelecionadas = if (ligado) emptySet() else it.regioesSelecionadas, erroRegioes = null)
        }
    }

    /** Marcar uma região com "todo o DF" ligado desliga o "todo o DF" e marca só ela. */
    fun alternarRegiao(id: Int) {
        _estado.update {
            val base = if (it.atendeTodoDf) emptySet() else it.regioesSelecionadas
            it.copy(
                atendeTodoDf = false,
                regioesSelecionadas = if (id in base) base - id else base + id,
                erroRegioes = null,
            )
        }
    }

    fun salvar(): Job {
        val atual = _estado.value
        if (!atual.leituraFeita || atual.salvando || atual.conflito?.escolher == true) return escopoDeTrabalho.launch { }
        val invalido = validar(atual)
        if (invalido != null) {
            _estado.update { invalido }
            return escopoDeTrabalho.launch { }
        }
        // Curso digitado e não adicionado entra junto, como no iOS.
        val pendente = atual.novoCurso.trim()
        val cursos = if (pendente.isNotEmpty() && atual.cursos.size < LIMITE_CURSOS && letras(pendente) <= LIMITE_CURSO_CARACTERES) {
            atual.cursos + pendente
        } else {
            atual.cursos
        }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(sucesso = false, erroGeral = PedidoDaSessao.SEM_SESSAO) }
            return escopoDeTrabalho.launch { }
        }
        var iniciou = false
        _estado.update {
            iniciou = !it.salvando
            if (iniciou) {
                it.copy(
                    salvando = true, sucesso = false, cursos = cursos, novoCurso = if (cursos.size > it.cursos.size) "" else it.novoCurso,
                    erroGeral = null, erroSobreMim = null, erroOndeTrabalhei = null, erroCursos = null, erroRegioes = null, conflito = null,
                )
            } else {
                it
            }
        }
        if (!iniciou) return escopoDeTrabalho.launch { }
        envios++
        val apresentacao = pedidoDaApresentacao(atual.copy(cursos = cursos))
        val regioes = DefinirRegioesAtendidasDto(
            regioes = if (atual.atendeTodoDf) emptyList() else atual.regioesSelecionadas.sorted(),
            atendeTodoDf = atual.atendeTodoDf,
            versaoVista = versaoDasRegioes,
        )
        return escopoDeTrabalho.launch {
            var apresentacaoEnviada = false
            try {
                // Sem diferença para o que foi lido não há pedido: o que mudou em outro aparelho não é regravado.
                if (apresentacaoIncerta || apresentacao != pedidoDaApresentacao(lido)) {
                    try {
                        pedido.enviar { salvarApresentacao(apresentacao) }
                    } catch (erro: Throwable) {
                        if (erro !is SessaoMudou && erro.foiRespostaPerdida()) apresentacaoIncerta = true
                        throw erro
                    }
                    apresentacaoIncerta = false
                    apresentacaoEnviada = true
                    // O que foi aceito passa a ser o do servidor: a releitura seguinte pode trazer o que mudou depois.
                    lido = lido.copy(
                        sobreMim = atual.sobreMim, ondeTrabalhei = atual.ondeTrabalhei, experienciaFaixa = atual.experienciaFaixa,
                        cursos = cursos, idiomas = atual.idiomas,
                    )
                }
                val resposta = pedido.enviar { salvarRegioes(regioes) }
                lido = lido.copy(atendeTodoDf = atual.atendeTodoDf, regioesSelecionadas = atual.regioesSelecionadas)
                vistas = atual.atendeTodoDf to atual.regioesSelecionadas
                versaoDasRegioes = resposta.versaoDasRegioes
                _estado.update { it.copy(sucesso = true) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                if (erro.codigo == CodigoErroAPI.PERFIL_MUDOU) {
                    avisarConflito(
                        if (apresentacaoEnviada) {
                            TextosApresentacaoERegioes.REGIOES_MUDARAM_SEM_SALVAR
                        } else {
                            TextosApresentacaoERegioes.REGIOES_MUDARAM_NADA_SALVO
                        },
                    )
                } else {
                    _estado.update { aplicarErroDaApi(it, erro) }
                }
            } catch (erro: Exception) {
                // Resposta 200 ilegível não é ErroDaApi: sem isto o botão ficaria preso em "Salvando…".
                _estado.update { it.copy(erroGeral = pedido.avisoDeSessao(erro) ?: TextosApresentacaoERegioes.ERRO_SALVAR) }
            } finally {
                _estado.update { it.copy(salvando = false) }
            }
        }
    }

    /** As regiões não foram gravadas: lê o que está salvo sem trocar a tela. Sem essa leitura, fica só a mensagem. */
    private suspend fun avisarConflito(mensagem: String) {
        val perfil = try {
            carregarPerfil()
        } catch (cancelamento: CancellationException) {
            throw cancelamento
        } catch (_: Exception) {
            null
        }
        if (perfil == null) {
            _estado.update { it.copy(erroGeral = mensagem) }
            return
        }
        noConflito = (perfil.atendeTodoDf to perfil.regioes.map { it.id }.toSet()) to perfil.versaoDasRegioes
        val salvo = when {
            perfil.atendeTodoDf -> TextosApresentacaoERegioes.SALVO_TODO_O_DF
            perfil.regioes.isEmpty() -> TextosApresentacaoERegioes.SALVO_NENHUMA_REGIAO
            else -> perfil.regioes.joinToString(", ") { it.nome }
        }
        // Quem não mexeu nas regiões não tem o que manter: a lista passa a ser a salva, e fica só o aviso.
        val mexeu = _estado.value.let { it.atendeTodoDf to it.regioesSelecionadas } != (lido.atendeTodoDf to lido.regioesSelecionadas)
        if (!mexeu) usarOSalvo()
        _estado.update { it.copy(conflito = ConflitoDeRegioes(mensagem, salvo, escolher = mexeu)) }
        // Com o aviso aberto a leitura só atualiza a apresentação que a pessoa não mexeu; as regiões esperam a escolha.
        aplicarPerfil(perfil, _estado.value.regioesDisponiveis)
    }

    private fun pedidoDaApresentacao(e: EstadoApresentacaoERegioes) = ApresentacaoDoProfissionalDto(
        apresentacao = textoOuNulo(e.sobreMim),
        ondeTrabalhei = textoOuNulo(e.ondeTrabalhei),
        experienciaFaixa = e.experienciaFaixa?.let { JsonPrimitive(it) } ?: JsonNull,
        cursos = e.cursos,
        idiomas = IDIOMAS.filter { it in e.idiomas },
    )

    private fun validar(e: EstadoApresentacaoERegioes): EstadoApresentacaoERegioes? = when {
        letras(e.sobreMim) > LIMITE_SOBRE_MIM -> e.copy(erroSobreMim = TextosApresentacaoERegioes.LIMITE_SOBRE_MIM)
        letras(e.ondeTrabalhei) > LIMITE_ONDE_TRABALHEI -> e.copy(erroOndeTrabalhei = TextosApresentacaoERegioes.LIMITE_ONDE_TRABALHEI)
        e.cursos.size > LIMITE_CURSOS -> e.copy(erroCursos = TextosApresentacaoERegioes.LIMITE_CURSOS)
        e.cursos.any { letras(it) > LIMITE_CURSO_CARACTERES } -> e.copy(erroCursos = TextosApresentacaoERegioes.CURSO_MUITO_LONGO)
        else -> null
    }

    private fun aplicarErroDaApi(e: EstadoApresentacaoERegioes, erro: ErroDaApi): EstadoApresentacaoERegioes = when (erro.codigo) {
        CodigoErroAPI.CAMPO_INVALIDO -> when (erro.detalhes?.lowercase()) {
            "onde_trabalhei" -> e.copy(erroOndeTrabalhei = TextosApresentacaoERegioes.ERRO_ANTI_CONTATO)
            "cursos" -> e.copy(erroCursos = TextosApresentacaoERegioes.ERRO_ANTI_CONTATO)
            "regioes" -> e.copy(erroRegioes = TextosApresentacaoERegioes.ERRO_REGIOES)
            // `apresentacao`, `sobre`, `sobre_mim` e o que o app não conhece: o filtro de contato pega mais no "Sobre mim".
            else -> e.copy(erroSobreMim = TextosApresentacaoERegioes.ERRO_ANTI_CONTATO)
        }
        CodigoErroAPI.SEM_REDE -> e.copy(erroGeral = TextosApresentacaoERegioes.ERRO_SEM_REDE)
        else -> e.copy(erroGeral = TextosApresentacaoERegioes.ERRO_SALVAR)
    }

    companion object {
        const val LIMITE_SOBRE_MIM = 600
        const val LIMITE_ONDE_TRABALHEI = 400
        const val LIMITE_CURSOS = 5
        const val LIMITE_CURSO_CARACTERES = 80
        val EXPERIENCIAS = listOf("menos_de_1_ano", "de_1_a_3_anos", "de_3_a_5_anos", "de_5_a_10_anos", "mais_de_10_anos")
        val IDIOMAS = listOf("portugues", "ingles", "espanhol", "libras", "outro")

        /** Letras como a pessoa conta: um emoji vale um, não dois. */
        internal fun letras(texto: String): Int = texto.codePointCount(0, texto.length)

        private fun textoOuNulo(texto: String) = texto.trim().takeIf { it.isNotEmpty() }?.let { JsonPrimitive(it) } ?: JsonNull
    }
}
