package br.com.frila.feature.suporte

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.BloqueiosDaSessao
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.ConteudoDenunciado
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.PapelDeQuemAvisa
import br.com.frila.core.dominio.modelo.PareceMenor
import br.com.frila.core.dominio.modelo.RepresentacaoDeQuemAvisa
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.BloqueioDto
import br.com.frila.core.rede.DenunciarDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.ProtocoloDto
import br.com.frila.core.rede.SessaoDaAcao
import br.com.frila.core.rede.SessaoMudou
import br.com.frila.core.rede.foiRespostaPerdida
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * O relato mínimo vale no contrato: `relato` com menos de 10 caracteres recebe `422 campo_invalido`. O servidor conta caracteres
 * (`char_length` depois de `btrim`), não unidades UTF-16: um emoji vale 1.
 */
const val RELATO_MINIMO_CARACTERES = 10

data class EstadoDenuncia(
    /** Nulo até a pessoa escolher: um motivo já marcado sairia errado de quem não reparou nele. */
    val motivo: MotivoDenuncia? = null,
    val relato: String = "",
    /** CD-RF12: a denúncia é sobre a foto de perfil que a tela mostrou (`midia_id`), não sobre o perfil. */
    val sobreAFoto: Boolean = false,
    val enviando: Boolean = false,
    val protocolo: ProtocoloDto? = null,
    val erroDenuncia: String? = null,
    val respostaPerdidaDenuncia: Boolean = false,
    val mudouDepoisDeDuvidaDenuncia: Boolean = false,
    val dialogoBloqueioAberto: Boolean = false,
    val bloqueando: Boolean = false,
    val bloqueado: Boolean = false,
    val erroBloqueio: String? = null,
    val respostaPerdidaBloqueio: Boolean = false,
    /** Nulo com `recursos.denuncia_urgente` desligado ou não lido: a tela é a de sempre. */
    val urgente: PerguntasUrgentes? = null,
    val respostas: RespostasUrgentes = RespostasUrgentes(),
    val faltam: Set<FaltaNaUrgente> = emptySet(),
    val frasesDaUrgente: List<String>? = null,
    /** Foto denunciada por motivo comum, com "Sim" à idade. */
    val equipeAvisada: Boolean = false,
    /** A frase da regra está no diálogo aberto (ou estava no que foi confirmado). */
    val regraNoDialogo: Boolean = false,
) {
    val relatoValido: Boolean get() = relato.trim().let { it.codePointCount(0, it.length) } >= RELATO_MINIMO_CARACTERES
    val podeEnviar: Boolean get() = motivo != null && relatoValido && !enviando && protocolo == null
}

/**
 * Denúncia e bloqueio de outra parte (RF26, UC17). O par [alvoTipo] + [alvoId] é o `id` do
 * `PerfilPublico` como chegou à tela, nunca o id de conta (RN10). [turnoId] e [chamadaId] são
 * opcionais e só associam a denúncia a um turno ou a uma chamada direta (contrato 0.2.71: a
 * chamada precisa envolver as duas partes, senão `422 campo_invalido` com `details: chamada_id`).
 *
 * [fotoId] é o `foto_id` do perfil, quando o servidor mandou a foto: só então a tela oferece denunciar a foto, e o
 * `midia_id` só vai no corpo com essa opção ligada (como o iOS, `SegurancaViewModel`).
 *
 * A `chave` de idempotência é gerada uma vez por conteúdo: repetir o envio depois de perder a
 * resposta reutiliza a chave e não abre uma segunda ocorrência; editar motivo, relato ou a opção da
 * foto inicia outra denúncia, e uma chave nunca serve a dois corpos diferentes. Apenas um resumo
 * criptográfico do conteúdo e a chave vão para o estado salvo (`SavedStateHandle`), sobrevivendo ao
 * encerramento do processo sem gravar o relato em disco.
 *
 * `escopo`: mesma razão do `PerfilViewModel` (teste injeta um escopo próprio).
 */
class DenunciaViewModel(
    val alvoTipo: TipoDeAlvo,
    private val alvoId: String,
    private val denunciar: suspend (DenunciarDto) -> ProtocoloDto,
    private val bloquear: suspend (alvoTipo: String, alvoId: String) -> BloqueioDto,
    private val turnoId: String? = null,
    private val chamadaId: String? = null,
    private val fotoId: String? = null,
    private val vagaId: String? = null,
    private val enviarVagaId: Boolean = false,
    private val gerarChave: () -> String = { UUID.randomUUID().toString() },
    /** O que a sessão já bloqueou (I1PonzKJ): a tela abre sabendo se este alvo já foi bloqueado. `null` ignora (testes antigos). */
    private val bloqueios: BloqueiosDaSessao? = null,
    escopo: CoroutineScope? = null,
    private val estadoSalvo: SavedStateHandle = SavedStateHandle(),
    /** `recursos.denuncia_urgente` como estava na abertura da tela. */
    denunciaUrgente: Boolean = false,
    /** A mesma chave quando a configuração chega com a tela já aberta. Acompanhar não faz pedido nenhum. */
    private val denunciaUrgenteDepois: Flow<Boolean>? = null,
    /** A vaga do turno, quando a denúncia não veio de uma vaga. */
    private val vagaDoTurno: suspend (turnoId: String) -> String? = { null },
    /** Só com `recursos.aceite_do_bloqueio`: a confirmação mostra a frase da regra, e o bloqueio leva a versão dela. */
    private val bloquearComRegra: (suspend (alvoTipo: String, alvoId: String) -> BloqueioDto)? = null,
    private val chavesIncertas: ChavesIncertas = ChavesIncertas.Nenhuma,
    /** Cada ação usa a sessão de quem a pediu. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private data class ChaveDeConteudoDenuncia(
        val motivo: String,
        val relato: String,
        val midiaId: String?,
        val pareceMenorDaFoto: PareceMenor? = null,
        /** Só nos motivos urgentes. */
        val urgente: DetalhesDaUrgente? = null,
    )

    private data class DetalhesDaUrgente(
        val conteudo: ConteudoDenunciado?,
        val papel: PapelDeQuemAvisa?,
        val representacao: RepresentacaoDeQuemAvisa?,
        val pareceMenor: PareceMenor?,
        val vagaDoConteudo: String?,
    )

    /** Chaves e resumos (SHA-256) persistidos apenas para tentativas em dúvida (teto de [MAX_DUVIDAS_SALVAS]). */
    private val resumosIncertos = linkedSetOf<String>().apply {
        estadoSalvo.get<List<String>>(CHAVE_SALVA_RESUMOS_INCERTOS)?.forEach { resumo ->
            if (resumo.isNotBlank() && size < MAX_DUVIDAS_SALVAS) add(resumo)
        }
    }
    private val chavesPorResumo = linkedMapOf<String, String>().apply {
        estadoSalvo.get<List<String>>(CHAVE_SALVA_POR_RESUMO)?.forEach { item ->
            val partes = item.split('|', limit = 2)
            if (partes.size == 2 && partes[0] in resumosIncertos && partes[1].isNotBlank()) {
                put(partes[0], partes[1])
            }
        }
    }

    private val _estado = MutableStateFlow(
        EstadoDenuncia(
            bloqueado = bloqueios?.contem(alvoTipo, alvoId) == true,
            mudouDepoisDeDuvidaDenuncia = resumosIncertos.isNotEmpty(),
            urgente = if (denunciaUrgente) perguntasUrgentes(alvoTipo, vagaId?.takeIf { it.isNotBlank() }, chamadaId, fotoId != null) else null,
        ),
    )
    val estado: StateFlow<EstadoDenuncia> = _estado.asStateFlow()

    /** Quem chama é a tela, no escopo dela. Sem o recurso, a tela fica como está. */
    suspend fun acompanharRecursos() {
        if (_estado.value.urgente == null) {
            val depois = denunciaUrgenteDepois ?: return
            depois.firstOrNull { it } ?: return
            _estado.update {
                it.copy(
                    urgente = perguntasUrgentes(alvoTipo, vagaId?.takeIf { vaga -> vaga.isNotBlank() }, chamadaId, fotoId != null)
                        .copy(noFim = true),
                )
            }
        }
        lerVagaDoTurno()
    }

    /**
     * A vaga do turno, para oferecer o texto dela. Com o recurso desligado não há pedido nenhum. Escolhido um motivo urgente, as
     * opções que estão na tela não mudam mais.
     */
    private suspend fun lerVagaDoTurno() {
        val perguntas = _estado.value.urgente ?: return
        val turno = turnoId?.takeIf { alvoTipo == TipoDeAlvo.ESTABELECIMENTO && perguntas.vagaId == null } ?: return
        val vaga = withTimeoutOrNull(PRAZO_DA_VAGA_MS) {
            try {
                vagaDoTurno(turno)
            } catch (cancelamento: CancellationException) {
                throw cancelamento
            } catch (_: Exception) {
                null
            }
        } ?: return
        _estado.update {
            if (it.motivo?.urgente == true) it else it.copy(urgente = perguntasUrgentes(alvoTipo, vaga, chamadaId, fotoId != null).copy(noFim = perguntas.noFim))
        }
    }

    val associadaAoTurno: Boolean get() = turnoId != null
    val associadaAChamada: Boolean get() = chamadaId != null

    /** Só há foto para denunciar quando o perfil a trouxe. */
    val podeDenunciarFoto: Boolean get() = fotoId != null

    private fun conteudoDe(estado: EstadoDenuncia): ChaveDeConteudoDenuncia? {
        val motivo = estado.motivo ?: return null
        val respostas = estado.respostas
        return ChaveDeConteudoDenuncia(
            motivo = motivo.chave,
            relato = estado.relato.trim(),
            // Vai a foto que a pessoa viu: nos motivos urgentes, quem diz que é ela é o `conteudo`.
            midiaId = fotoId?.takeIf { if (motivo.urgente) respostas.conteudo == ConteudoDenunciado.FOTO_PERFIL else estado.sobreAFoto },
            // Denúncia comum de foto, com o recurso ligado, também pergunta a idade.
            pareceMenorDaFoto = respostas.pareceMenor.takeIf { !motivo.urgente && estado.sobreAFoto && estado.urgente != null },
            urgente = if (motivo.urgente) {
                DetalhesDaUrgente(
                    conteudo = respostas.conteudo,
                    papel = respostas.papel(motivo),
                    representacao = respostas.representacao(motivo),
                    pareceMenor = respostas.pareceMenor,
                    vagaDoConteudo = estado.urgente?.vagaId?.takeIf { respostas.conteudo == ConteudoDenunciado.TEXTO_VAGA },
                )
            } else {
                null
            },
        )
    }

    private fun resumoDoConteudo(conteudo: ChaveDeConteudoDenuncia): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun adicionar(campo: String?) {
            val bytes = campo?.toByteArray(Charsets.UTF_8)
            val tamanho = bytes?.size ?: -1
            digest.update(
                byteArrayOf(
                    (tamanho ushr 24).toByte(),
                    (tamanho ushr 16).toByte(),
                    (tamanho ushr 8).toByte(),
                    tamanho.toByte(),
                ),
            )
            if (bytes != null) digest.update(bytes)
        }
        adicionar(alvoTipo.chave)
        adicionar(alvoId)
        adicionar(turnoId)
        adicionar(chamadaId)
        adicionar(vagaId?.takeIf { enviarVagaId && it.isNotBlank() })
        adicionar(conteudo.motivo)
        adicionar(conteudo.relato)
        adicionar(conteudo.midiaId)
        conteudo.pareceMenorDaFoto?.let { adicionar(it.chave) }
        conteudo.urgente?.let {
            adicionar(it.conteudo?.chave)
            adicionar(it.papel?.chave)
            adicionar(it.representacao?.chave)
            adicionar(it.pareceMenor?.chave)
            adicionar(it.vagaDoConteudo)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** A denúncia sai mesmo que o aparelho não consiga ler ou guardar a chave de repetição. */
    private fun <T> noAparelho(acao: () -> T): T? = runCatching(acao).getOrNull()

    private fun registrarDuvida(resumo: String, chave: String) {
        resumosIncertos.remove(resumo)
        resumosIncertos.add(resumo)
        chavesPorResumo[resumo] = chave
        noAparelho { chavesIncertas.guardar(resumo, chave) }
        while (resumosIncertos.size > MAX_DUVIDAS_SALVAS) {
            val maisAntigo = resumosIncertos.first()
            resumosIncertos.remove(maisAntigo)
            chavesPorResumo.remove(maisAntigo)
        }
        persistirEstadoSalvo()
    }

    private fun removerDuvida(
        resumo: String,
        manterChaveEmMemoria: Boolean = false,
        restaurarDespejada: Pair<String, String>? = null,
    ) {
        if (!manterChaveEmMemoria) {
            chavesPorResumo.remove(resumo)
        }
        // Só chega aqui o que não foi gravado no servidor.
        noAparelho { chavesIncertas.esquecer(resumo) }
        val mudou = resumosIncertos.remove(resumo)
        if (restaurarDespejada != null && resumosIncertos.size < MAX_DUVIDAS_SALVAS && restaurarDespejada.first !in resumosIncertos) {
            // Reinsere na frente para manter a ordem cronológica das dúvidas preservadas antes da tentativa que nem saiu.
            val antigas = resumosIncertos.toList()
            resumosIncertos.clear()
            resumosIncertos.add(restaurarDespejada.first)
            resumosIncertos.addAll(antigas)
            chavesPorResumo[restaurarDespejada.first] = restaurarDespejada.second
            persistirEstadoSalvo()
            return
        }
        if (mudou) {
            persistirEstadoSalvo()
        }
    }

    private fun persistirEstadoSalvo() {
        val entradasIncertas = resumosIncertos.mapNotNull { resumo ->
            chavesPorResumo[resumo]?.let { chave -> "$resumo|$chave" }
        }
        if (entradasIncertas.isEmpty()) {
            estadoSalvo.remove<ArrayList<String>>(CHAVE_SALVA_POR_RESUMO)
            estadoSalvo.remove<ArrayList<String>>(CHAVE_SALVA_RESUMOS_INCERTOS)
        } else {
            estadoSalvo[CHAVE_SALVA_POR_RESUMO] = ArrayList(entradasIncertas)
            estadoSalvo[CHAVE_SALVA_RESUMOS_INCERTOS] = ArrayList(resumosIncertos)
        }
    }

    private fun atualizarConteudo(transformar: (EstadoDenuncia) -> EstadoDenuncia) {
        _estado.update { atual ->
            if (atual.enviando || atual.protocolo != null) return@update atual
            val proximo = transformar(atual)
            val resumo = conteudoDe(proximo)?.let(::resumoDoConteudo)
            val bateComIncerto = resumo != null && resumo in resumosIncertos
            proximo.copy(
                faltam = emptySet(),
                erroDenuncia = null,
                respostaPerdidaDenuncia = bateComIncerto,
                mudouDepoisDeDuvidaDenuncia = !bateComIncerto && resumosIncertos.isNotEmpty(),
            )
        }
    }

    fun escolherMotivo(motivo: MotivoDenuncia) {
        atualizarConteudo { it.copy(motivo = motivo) }
    }

    fun responder(transformar: (RespostasUrgentes) -> RespostasUrgentes) {
        atualizarConteudo { it.copy(respostas = transformar(it.respostas)) }
    }

    fun marcarSobreAFoto(sobreAFoto: Boolean) {
        if (fotoId == null) return
        atualizarConteudo { it.copy(sobreAFoto = sobreAFoto) }
    }

    fun editarRelato(relato: String) {
        atualizarConteudo { it.copy(relato = relato) }
    }

    fun enviarDenuncia(): Job {
        val atual = _estado.value
        if (atual.enviando || atual.protocolo != null) return escopoDeTrabalho.launch { }
        val motivo = atual.motivo
        if (motivo == null) {
            _estado.update { it.copy(erroDenuncia = TextosSuporte.MOTIVO_OBRIGATORIO, respostaPerdidaDenuncia = false, mudouDepoisDeDuvidaDenuncia = false) }
            return escopoDeTrabalho.launch { }
        }
        if (!atual.relatoValido) {
            _estado.update { it.copy(erroDenuncia = TextosSuporte.RELATO_MINIMO, respostaPerdidaDenuncia = false, mudouDepoisDeDuvidaDenuncia = false) }
            return escopoDeTrabalho.launch { }
        }
        if (motivo.urgente) {
            val faltam = atual.respostas.faltam(motivo)
            if (faltam.isNotEmpty()) {
                _estado.update { it.copy(faltam = faltam, erroDenuncia = null, respostaPerdidaDenuncia = false, mudouDepoisDeDuvidaDenuncia = false) }
                return escopoDeTrabalho.launch { }
            }
        }
        val conteudo = conteudoDe(atual) ?: return escopoDeTrabalho.launch { }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null)
        val urgente = conteudo.urgente
        val resumo = resumoDoConteudo(conteudo)
        val guardada = noAparelho { chavesIncertas.chave(resumo) }
        // A chave que a tela (ou o estado restaurado) ainda lembra pode ter sido confirmada por outra tela: aí não vale mais.
        chavesPorResumo[resumo]?.let { lembrada ->
            if (noAparelho { chavesIncertas.confirmada(lembrada) } == true) {
                chavesPorResumo.remove(resumo)
                resumosIncertos.remove(resumo)
            }
        }
        val chave = chavesPorResumo.getOrPut(resumo) { guardada ?: gerarChave() }
        val jaEstavaEmDuvida = resumo in resumosIncertos || guardada != null
        val despejadaSeSemRede = if (!jaEstavaEmDuvida && resumosIncertos.size >= MAX_DUVIDAS_SALVAS) {
            resumosIncertos.firstOrNull()?.let { antigo -> chavesPorResumo[antigo]?.let { antigo to it } }
        } else {
            null
        }
        // Persiste antes de o pedido sair: se o sistema matar o app com o envio no ar, a retomada usa a mesma chave.
        registrarDuvida(resumo, chave)
        val corpo = DenunciarDto(
            alvoTipo = alvoTipo.chave,
            alvoId = alvoId,
            turnoId = turnoId,
            motivo = conteudo.motivo,
            relato = conteudo.relato,
            chave = chave,
            chamadaId = chamadaId,
            midiaId = conteudo.midiaId,
            // No texto da vaga, a vaga é o que se denuncia; fora dele, é o vínculo de sempre.
            vagaId = urgente?.vagaDoConteudo ?: vagaId?.takeIf { enviarVagaId && it.isNotBlank() },
            conteudo = urgente?.conteudo?.chave,
            papel = urgente?.papel?.chave,
            representacao = urgente?.representacao?.chave,
            pareceMenor = (urgente?.pareceMenor ?: conteudo.pareceMenorDaFoto)?.chave,
        )
        _estado.update { it.copy(faltam = emptySet(), enviando = true, erroDenuncia = null, respostaPerdidaDenuncia = false, mudouDepoisDeDuvidaDenuncia = false) }
        return escopoDeTrabalho.launch {
            val enviar: suspend (DenunciarDto) -> ProtocoloDto = { dto -> pedido?.enviar { denunciar(dto) } ?: denunciar(dto) }
            try {
                val protocolo = try {
                    enviar(corpo)
                } catch (erro: ErroDaApi) {
                    // A denúncia vale mais que o vínculo: recusada só a vaga, ela vai sem a vaga, com a mesma chave. Quando a vaga
                    // é o próprio conteúdo denunciado, não há o que tirar.
                    val soOVinculo = urgente?.vagaDoConteudo == null && corpo.vagaId != null &&
                        erro.codigo == CodigoErroAPI.CAMPO_INVALIDO && erro.detalhes == "vaga_id"
                    if (!soOVinculo) throw erro
                    enviar(corpo.copy(vagaId = null))
                }
                noAparelho { chavesIncertas.confirmar(resumo, chave) }
                chavesPorResumo.clear()
                resumosIncertos.clear()
                persistirEstadoSalvo()
                val frases = urgente?.let { frasesDaUrgente(protocolo, it.pareceMenor) }
                val avisada = conteudo.pareceMenorDaFoto == PareceMenor.SIM
                _estado.update {
                    it.copy(
                        enviando = false,
                        protocolo = protocolo,
                        frasesDaUrgente = frases,
                        equipeAvisada = avisada,
                        mudouDepoisDeDuvidaDenuncia = false,
                    )
                }
            } catch (_: TimeoutCancellationException) {
                registrarDuvida(resumo, chave)
                _estado.update { it.copy(enviando = false, respostaPerdidaDenuncia = true, mudouDepoisDeDuvidaDenuncia = false, erroDenuncia = null) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                if (erro.foiRespostaPerdida) {
                    registrarDuvida(resumo, chave)
                    _estado.update { it.copy(enviando = false, respostaPerdidaDenuncia = true, mudouDepoisDeDuvidaDenuncia = false, erroDenuncia = null) }
                } else {
                    val ehSemRede = erro.codigo == CodigoErroAPI.SEM_REDE
                    if (!ehSemRede || !jaEstavaEmDuvida) {
                        removerDuvida(
                            resumo,
                            manterChaveEmMemoria = ehSemRede,
                            restaurarDespejada = despejadaSeSemRede.takeIf { ehSemRede },
                        )
                    }
                    val apontado = urgente != null &&
                        (erro.codigo == CodigoErroAPI.CAMPO_INVALIDO || erro.codigo == CodigoErroAPI.CAMPO_OBRIGATORIO) &&
                        erro.detalhes in CAMPOS_APONTADOS
                    _estado.update {
                        it.copy(
                            enviando = false,
                            respostaPerdidaDenuncia = false,
                            mudouDepoisDeDuvidaDenuncia = false,
                            faltam = if (apontado) setOf(FaltaNaUrgente.CONTEUDO) else emptySet(),
                            erroDenuncia = if (apontado) null else mensagemDeErro(erro),
                        )
                    }
                }
            } catch (_: SessaoMudou) {
                if (!jaEstavaEmDuvida) {
                    removerDuvida(resumo, manterChaveEmMemoria = true, restaurarDespejada = despejadaSeSemRede)
                }
                _estado.update { it.copy(enviando = false, respostaPerdidaDenuncia = false, mudouDepoisDeDuvidaDenuncia = false, erroDenuncia = PedidoDaSessao.SEM_SESSAO) }
            } catch (erro: Exception) {
                if (erro.foiRespostaPerdida()) {
                    registrarDuvida(resumo, chave)
                    _estado.update { it.copy(enviando = false, respostaPerdidaDenuncia = true, mudouDepoisDeDuvidaDenuncia = false, erroDenuncia = null) }
                } else {
                    if (!jaEstavaEmDuvida) {
                        removerDuvida(resumo, manterChaveEmMemoria = true, restaurarDespejada = despejadaSeSemRede)
                    }
                    _estado.update { it.copy(enviando = false, respostaPerdidaDenuncia = false, mudouDepoisDeDuvidaDenuncia = false, erroDenuncia = TextosSuporte.ERRO_SEM_REDE) }
                }
            }
        }
    }

    fun abrirDialogoBloqueio() {
        _estado.update {
            if (it.bloqueado || it.bloqueando) {
                it
            } else {
                it.copy(dialogoBloqueioAberto = true, regraNoDialogo = bloquearComRegra != null, erroBloqueio = null, respostaPerdidaBloqueio = false)
            }
        }
    }

    fun cancelarBloqueio() {
        _estado.update { it.copy(dialogoBloqueioAberto = false) }
    }

    /** Idempotente no servidor; aqui, sem segundo pedido se já bloqueou ou se há um em curso. */
    fun confirmarBloqueio(): Job {
        val atual = _estado.value
        if (atual.bloqueado || atual.bloqueando) return escopoDeTrabalho.launch { }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(dialogoBloqueioAberto = false, erroBloqueio = PedidoDaSessao.SEM_SESSAO, respostaPerdidaBloqueio = false) }
            return escopoDeTrabalho.launch { }
        }
        _estado.update { it.copy(dialogoBloqueioAberto = false, bloqueando = true, erroBloqueio = null, respostaPerdidaBloqueio = false) }
        return escopoDeTrabalho.launch {
            try {
                val pedir = bloquearComRegra?.takeIf { atual.regraNoDialogo } ?: bloquear
                pedido.enviar { pedir(alvoTipo.chave, alvoId) }
                _estado.update { it.copy(bloqueando = false, bloqueado = true) }
            } catch (_: TimeoutCancellationException) {
                _estado.update { it.copy(bloqueando = false, respostaPerdidaBloqueio = true, erroBloqueio = null) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                if (erro.foiRespostaPerdida) {
                    _estado.update { it.copy(bloqueando = false, respostaPerdidaBloqueio = true, erroBloqueio = null) }
                } else {
                    _estado.update { it.copy(bloqueando = false, respostaPerdidaBloqueio = false, erroBloqueio = mensagemDeErro(erro)) }
                }
            } catch (_: SessaoMudou) {
                _estado.update { it.copy(bloqueando = false, respostaPerdidaBloqueio = false, erroBloqueio = PedidoDaSessao.SEM_SESSAO) }
            } catch (erro: Exception) {
                if (erro.foiRespostaPerdida()) {
                    _estado.update { it.copy(bloqueando = false, respostaPerdidaBloqueio = true, erroBloqueio = null) }
                } else {
                    _estado.update { it.copy(bloqueando = false, respostaPerdidaBloqueio = false, erroBloqueio = TextosSuporte.ERRO_SEM_REDE) }
                }
            }
        }
    }

    private fun mensagemDeErro(erro: ErroDaApi): String = when (erro.codigo) {
        CodigoErroAPI.SEM_REDE -> TextosSuporte.ERRO_SEM_REDE
        CodigoErroAPI.CAMPO_OBRIGATORIO, CodigoErroAPI.CAMPO_INVALIDO ->
            if (erro.detalhes == "relato") TextosSuporte.RELATO_MINIMO else TextosSuporte.ERRO_DADOS
        CodigoErroAPI.NAO_ENCONTRADO -> TextosSuporte.INDISPONIVEL
        else -> TextosSuporte.ERRO_GENERICO
    }

    private companion object {
        const val CHAVE_SALVA_POR_RESUMO = "denuncia_chaves_por_resumo"
        const val CHAVE_SALVA_RESUMOS_INCERTOS = "denuncia_resumos_incertos"
        const val MAX_DUVIDAS_SALVAS = 5
        const val PRAZO_DA_VAGA_MS = 2_000L
        val CAMPOS_APONTADOS = setOf("conteudo", "vaga_id", "chamada_id")
    }
}

/** Protocolo curto (contrato `Protocolo`): 8 primeiros hexadecimais de `ocorrencia_id`, sem hifens, em maiúsculas. */
val ProtocoloDto.protocoloCurto: String
    get() = ocorrenciaId.replace("-", "").take(8).uppercase()

/** `prazo_resposta_ate` chega como data (`2026-11-17`); mostra `17/11/2026` e cai no texto cru se vier outro formato. */
fun formatarPrazo(prazo: String): String =
    runCatching { LocalDate.parse(prazo.take(10)).format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) }
        .getOrDefault(prazo)
