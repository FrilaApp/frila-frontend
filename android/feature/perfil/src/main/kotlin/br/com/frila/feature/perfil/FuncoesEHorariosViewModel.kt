package br.com.frila.feature.perfil

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.regra.naReleitura
import br.com.frila.core.rede.AlteracaoDoPerfilProfissionalDto
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.DadosDoPerfilProfissionalDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.JanelaDeDisponibilidadeDto
import br.com.frila.core.rede.PedidoDaSessao
import br.com.frila.core.rede.PerfilProfissionalDto
import br.com.frila.core.rede.SessaoDaAcao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EstadoFuncoesEHorarios(
    val carregando: Boolean = false,
    val salvando: Boolean = false,
    val salvo: Boolean = false,
    val erro: String? = null,
    val erroValidacaoHorario: String? = null,
    val funcoesDisponiveis: List<FuncaoDto> = emptyList(),
    val funcoesSelecionadas: Set<String> = emptySet(),
    val disponibilidades: List<JanelaDeDisponibilidadeDto> = emptyList(),
    val diaSelecionado: Int = 1, // 1 = Segunda-feira
    val semPerfil: Boolean = false,
    val pontoBaseExistente: CoordenadaDto? = null,
    /** As regiões que a criação do perfil oferece como ponto base. Vazia: esta tela não escolhe o ponto base. */
    val opcoesDePontoBase: List<OpcaoDePontoBase> = emptyList(),
    val pontoBaseEscolhido: OpcaoDePontoBase? = null,
    val buscaFuncao: String = "",
    val buscandoFuncao: Boolean = false,
    val sugestoesFuncao: List<FuncaoDto> = emptyList(),
    val erroBuscaFuncao: String? = null,
    val janelaEmEdicao: JanelaDeDisponibilidadeDto? = null,
) {
    /** Sem perfil, a tela cria um: funções, ponto base e horários de uma vez, como o modo `criacao` do iOS. */
    val criandoPerfil: Boolean
        get() = semPerfil && opcoesDePontoBase.isNotEmpty()

    /**
     * Sem perfil profissional cadastrado, sem ponto base salvo e sem como escolher um aqui, o salvar não pode criar
     * perfil com coordenadas fictícias. A pessoa deve definir o ponto base antes.
     */
    val precisaDefinirPontoBase: Boolean
        get() = semPerfil && pontoBaseExistente == null && !criandoPerfil
}

/**
 * Funções e horários de disponibilidade (Item #17 da Paridade, Lote B).
 * Permite ao profissional visualizar e editar as funções do catálogo que exerce
 * e a grade semanal de disponibilidade (7 dias, início e fim).
 */
class FuncoesEHorariosViewModel(
    private val carregarPerfil: suspend () -> PerfilProfissionalDto,
    private val carregarFuncoes: suspend () -> List<FuncaoDto>,
    private val criarPerfil: suspend (DadosDoPerfilProfissionalDto) -> PerfilProfissionalDto,
    private val atualizarPerfil: suspend (AlteracaoDoPerfilProfissionalDto) -> PerfilProfissionalDto,
    private val opcoesDePontoBase: List<OpcaoDePontoBase> = emptyList(),
    escopo: CoroutineScope? = null,
    private val resolverFuncoes: (suspend (String) -> List<FuncaoDto>)? = null,
    /** Cada ação usa a sessão de quem a pediu. */
    private val sessaoDaAcao: (() -> SessaoDaAcao?)? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope
    private var buscaFuncaoJob: Job? = null
    private var buscaFuncaoToken: Long = 0L

    private val _estado = MutableStateFlow(EstadoFuncoesEHorarios(opcoesDePontoBase = opcoesDePontoBase))
    val estado: StateFlow<EstadoFuncoesEHorarios> = _estado.asStateFlow()

    /** As funções e os horários como vieram na última leitura. */
    private var lido = EstadoFuncoesEHorarios()

    fun carregar(): Job {
        _estado.update { it.copy(carregando = true, erro = null) }
        return escopoDeTrabalho.launch {
            try {
                val funcoes = carregarFuncoes()
                val perfil = try {
                    carregarPerfil()
                } catch (erro: ErroDaApi) {
                    if (erro.codigo != CodigoErroAPI.NAO_ENCONTRADO) throw erro
                    null
                }
                val antes = lido
                val agora = EstadoFuncoesEHorarios(
                    funcoesSelecionadas = perfil?.funcoes.orEmpty().map { f -> f.id }.toSet(),
                    disponibilidades = perfil?.disponibilidades.orEmpty(),
                )
                lido = agora
                if (perfil == null) {
                    _estado.update {
                        it.copy(
                            carregando = false,
                            funcoesDisponiveis = funcoes,
                            funcoesSelecionadas = naReleitura(it.funcoesSelecionadas, antes.funcoesSelecionadas, agora.funcoesSelecionadas),
                            disponibilidades = naReleitura(it.disponibilidades, antes.disponibilidades, agora.disponibilidades),
                            semPerfil = true,
                            pontoBaseExistente = null,
                            erro = if (opcoesDePontoBase.isEmpty()) TextosFuncoesEHorarios.ERRO_SEM_PONTO_BASE else null,
                        )
                    }
                } else {
                    _estado.update {
                        it.copy(
                            carregando = false,
                            funcoesDisponiveis = funcoes,
                            funcoesSelecionadas = naReleitura(it.funcoesSelecionadas, antes.funcoesSelecionadas, agora.funcoesSelecionadas),
                            disponibilidades = naReleitura(it.disponibilidades, antes.disponibilidades, agora.disponibilidades),
                            pontoBaseExistente = perfil.pontoBase,
                            semPerfil = false,
                            erro = if (perfil.pontoBase == null) TextosFuncoesEHorarios.ERRO_SEM_PONTO_BASE else null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ErroDaApi) {
                _estado.update { it.copy(carregando = false, erro = mensagemDoErro(e)) }
            } catch (e: Exception) {
                _estado.update { it.copy(carregando = false, erro = TextosFuncoesEHorarios.ERRO_CARREGAR) }
            }
        }
    }

    fun alternarFuncao(id: String) {
        _estado.update {
            val novas = if (id in it.funcoesSelecionadas) it.funcoesSelecionadas - id else it.funcoesSelecionadas + id
            it.copy(funcoesSelecionadas = novas, erro = if (it.precisaDefinirPontoBase) TextosFuncoesEHorarios.ERRO_SEM_PONTO_BASE else null)
        }
    }

    fun aoMudarBuscaFuncao(termo: String) {
        buscaFuncaoJob?.cancel()
        buscaFuncaoJob = null
        buscaFuncaoToken++
        _estado.update {
            it.copy(
                buscaFuncao = termo,
                buscandoFuncao = false,
                sugestoesFuncao = emptyList(),
                erroBuscaFuncao = null,
            )
        }
    }

    /** Busca funções por sinônimo no servidor (`GET /rpc/resolver_servico`, RN44) quando há 2+ caracteres. */
    fun buscarFuncao(): Job {
        val resolver = resolverFuncoes ?: return escopoDeTrabalho.launch {}
        val termo = _estado.value.buscaFuncao.trim()
        if (termo.length < 2) {
            buscaFuncaoJob?.cancel()
            buscaFuncaoJob = null
            buscaFuncaoToken++
            _estado.update { it.copy(buscandoFuncao = false, sugestoesFuncao = emptyList(), erroBuscaFuncao = null) }
            return escopoDeTrabalho.launch {}
        }
        buscaFuncaoJob?.cancel()
        val token = ++buscaFuncaoToken
        _estado.update { it.copy(buscandoFuncao = true, sugestoesFuncao = emptyList(), erroBuscaFuncao = null) }
        val novoJob = escopoDeTrabalho.launch {
            try {
                val encontradas = resolver(termo)
                if (token != buscaFuncaoToken || _estado.value.buscaFuncao.trim() != termo) return@launch
                _estado.update { it.copy(buscandoFuncao = false, sugestoesFuncao = encontradas) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ErroDaApi) {
                if (token != buscaFuncaoToken || _estado.value.buscaFuncao.trim() != termo) return@launch
                _estado.update { it.copy(buscandoFuncao = false, sugestoesFuncao = emptyList(), erroBuscaFuncao = mensagemDoErro(e)) }
            } catch (_: Exception) {
                if (token != buscaFuncaoToken || _estado.value.buscaFuncao.trim() != termo) return@launch
                _estado.update { it.copy(buscandoFuncao = false, sugestoesFuncao = emptyList(), erroBuscaFuncao = TextosFuncoesEHorarios.ERRO_GENERICO) }
            }
        }
        buscaFuncaoJob = novoJob
        return novoJob
    }

    fun escolherPontoBase(opcao: OpcaoDePontoBase) = _estado.update { it.copy(pontoBaseEscolhido = opcao, erro = null) }

    fun selecionarDia(dia: Int) {
        if (dia in 0..6) {
            _estado.update { it.copy(diaSelecionado = dia, erroValidacaoHorario = null, janelaEmEdicao = null) }
        }
    }

    fun iniciarEdicaoJanela(janela: JanelaDeDisponibilidadeDto) {
        _estado.update { it.copy(diaSelecionado = janela.diaSemana, janelaEmEdicao = janela, erroValidacaoHorario = null) }
    }

    fun cancelarEdicaoJanela() {
        _estado.update { it.copy(janelaEmEdicao = null, erroValidacaoHorario = null) }
    }

    /** Substitui [original] pela nova faixa validada, mantendo a grade ordenada e sem duplicatas. */
    fun editarJanela(original: JanelaDeDisponibilidadeDto, diaSemana: Int, inicio: String, fim: String): Boolean {
        val atual = _estado.value
        if (original !in atual.disponibilidades) {
            _estado.update {
                it.copy(
                    janelaEmEdicao = if (it.janelaEmEdicao == original) null else it.janelaEmEdicao,
                    erroValidacaoHorario = null,
                )
            }
            return false
        }
        val nova = validarJanela(diaSemana, inicio, fim) ?: return false
        val jaExiste = atual.disponibilidades.any {
            it != original && it.diaSemana == nova.diaSemana && it.inicio == nova.inicio && it.fim == nova.fim
        }
        if (jaExiste) {
            _estado.update { it.copy(erroValidacaoHorario = TextosFuncoesEHorarios.ERRO_JANELA_DUPLICADA) }
            return false
        }
        val listaOrdenada = (atual.disponibilidades - original + nova).sortedWith(
            compareBy({ it.diaSemana }, { converterParaMinutos(it.inicio) }, { converterParaMinutos(it.fim) }),
        )
        _estado.update {
            it.copy(
                disponibilidades = listaOrdenada,
                janelaEmEdicao = null,
                erroValidacaoHorario = null,
                erro = if (it.precisaDefinirPontoBase) TextosFuncoesEHorarios.ERRO_SEM_PONTO_BASE else null,
            )
        }
        return true
    }

    private fun validarJanela(diaSemana: Int, inicio: String, fim: String): JanelaDeDisponibilidadeDto? {
        if (diaSemana !in 0..6) {
            _estado.update { it.copy(erroValidacaoHorario = TextosFuncoesEHorarios.ERRO_DIA_INVALIDO) }
            return null
        }
        val iniFormatado = padronizarHora(inicio)
        val fimFormatado = padronizarHora(fim)
        val regex = Regex("^([0-1]?[0-9]|2[0-3]):[0-5][0-9]$")
        if (!regex.matches(iniFormatado) || !regex.matches(fimFormatado)) {
            _estado.update { it.copy(erroValidacaoHorario = TextosFuncoesEHorarios.ERRO_FORMATO_HORA) }
            return null
        }
        if (iniFormatado == fimFormatado) {
            _estado.update { it.copy(erroValidacaoHorario = TextosFuncoesEHorarios.ERRO_HORARIOS_IGUAIS) }
            return null
        }
        return JanelaDeDisponibilidadeDto(diaSemana = diaSemana, inicio = iniFormatado, fim = fimFormatado)
    }

    fun adicionarJanela(diaSemana: Int, inicio: String, fim: String): Boolean {
        if (diaSemana !in 0..6) {
            _estado.update { it.copy(erroValidacaoHorario = TextosFuncoesEHorarios.ERRO_DIA_INVALIDO) }
            return false
        }
        val iniFormatado = padronizarHora(inicio)
        val fimFormatado = padronizarHora(fim)
        val regex = Regex("^([0-1]?[0-9]|2[0-3]):[0-5][0-9]$")
        if (!regex.matches(iniFormatado) || !regex.matches(fimFormatado)) {
            _estado.update { it.copy(erroValidacaoHorario = TextosFuncoesEHorarios.ERRO_FORMATO_HORA) }
            return false
        }
        if (iniFormatado == fimFormatado) {
            _estado.update { it.copy(erroValidacaoHorario = TextosFuncoesEHorarios.ERRO_HORARIOS_IGUAIS) }
            return false
        }
        val nova = JanelaDeDisponibilidadeDto(
            diaSemana = diaSemana,
            inicio = iniFormatado,
            fim = fimFormatado,
        )
        val atual = _estado.value
        val jaExiste = atual.disponibilidades.any {
            it.diaSemana == nova.diaSemana && it.inicio == nova.inicio && it.fim == nova.fim
        }
        if (jaExiste) {
            _estado.update { it.copy(erroValidacaoHorario = TextosFuncoesEHorarios.ERRO_JANELA_DUPLICADA) }
            return false
        }
        val listaOrdenada = (atual.disponibilidades + nova).sortedWith(
            compareBy({ it.diaSemana }, { converterParaMinutos(it.inicio) }, { converterParaMinutos(it.fim) }),
        )
        _estado.update {
            it.copy(
                disponibilidades = listaOrdenada,
                erroValidacaoHorario = null,
                erro = if (it.precisaDefinirPontoBase) TextosFuncoesEHorarios.ERRO_SEM_PONTO_BASE else null,
            )
        }
        return true
    }

    fun removerJanela(janela: JanelaDeDisponibilidadeDto) {
        _estado.update {
            val encerrouEdicao = it.janelaEmEdicao == janela
            it.copy(
                disponibilidades = it.disponibilidades - janela,
                janelaEmEdicao = if (encerrouEdicao) null else it.janelaEmEdicao,
                erroValidacaoHorario = if (encerrouEdicao) null else it.erroValidacaoHorario,
                erro = if (it.precisaDefinirPontoBase) TextosFuncoesEHorarios.ERRO_SEM_PONTO_BASE else null,
            )
        }
    }

    fun salvar(): Job {
        val atual = _estado.value
        if (atual.salvando) return escopoDeTrabalho.launch {}
        if (atual.precisaDefinirPontoBase) {
            _estado.update { it.copy(erro = TextosFuncoesEHorarios.ERRO_SEM_PONTO_BASE) }
            return escopoDeTrabalho.launch {}
        }
        if (atual.funcoesSelecionadas.isEmpty()) {
            _estado.update { it.copy(erro = TextosFuncoesEHorarios.ERRO_SEM_FUNCAO) }
            return escopoDeTrabalho.launch {}
        }
        val pontoBaseDaCriacao = atual.pontoBaseExistente
            ?: atual.pontoBaseEscolhido?.coordenada?.let { CoordenadaDto(it.latitude, it.longitude) }
        if (atual.semPerfil && pontoBaseDaCriacao == null) {
            _estado.update { it.copy(erro = TextosFuncoesEHorarios.ERRO_INFORME_PONTO_BASE) }
            return escopoDeTrabalho.launch {}
        }
        val pedido = PedidoDaSessao.colher(sessaoDaAcao, fila = null) ?: run {
            _estado.update { it.copy(erro = PedidoDaSessao.SEM_SESSAO) }
            return escopoDeTrabalho.launch {}
        }
        _estado.update { it.copy(salvando = true, erro = null) }
        return escopoDeTrabalho.launch {
            try {
                pedido.enviar<Unit> {
                    if (atual.semPerfil) {
                        criarOuManter(
                            DadosDoPerfilProfissionalDto(
                                funcoes = atual.funcoesSelecionadas.toList(),
                                pontoBase = checkNotNull(pontoBaseDaCriacao),
                                disponibilidades = atual.disponibilidades,
                            ),
                        )
                    } else {
                        atualizarPerfil(
                            AlteracaoDoPerfilProfissionalDto(
                                funcoes = atual.funcoesSelecionadas.toList(),
                                disponibilidades = atual.disponibilidades,
                            ),
                        )
                    }
                }
                _estado.update { it.copy(salvando = false, salvo = true, erro = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ErroDaApi) {
                _estado.update { it.copy(salvando = false, erro = mensagemDoErro(e)) }
            } catch (e: Exception) {
                _estado.update { it.copy(salvando = false, erro = pedido.avisoDeSessao(e) ?: TextosFuncoesEHorarios.ERRO_SALVAR) }
            }
        }
    }

    /** O `409 perfil_ja_existe` é o envio anterior, que gravou e só perdeu a resposta: vale o perfil gravado, como no iOS. */
    private suspend fun criarOuManter(dados: DadosDoPerfilProfissionalDto) {
        try {
            criarPerfil(dados)
        } catch (erro: ErroDaApi) {
            if (erro.codigo != CodigoErroAPI.PERFIL_JA_EXISTE) throw erro
        }
    }

    /** Texto fixo por código, como o iOS (`MensagemDoErroAPI.texto`): o campo e a mensagem técnica da recusa nunca vão para a tela. */
    private fun mensagemDoErro(erro: ErroDaApi): String = when (erro.codigo) {
        CodigoErroAPI.SEM_REDE -> TextosFuncoesEHorarios.ERRO_SEM_REDE
        CodigoErroAPI.NAO_AUTENTICADO -> TextosFuncoesEHorarios.ERRO_SESSAO
        CodigoErroAPI.SEM_PERMISSAO, CodigoErroAPI.PERFIL_INCOMPATIVEL -> TextosFuncoesEHorarios.ERRO_SEM_PERMISSAO
        CodigoErroAPI.LIMITE_EXCEDIDO -> TextosFuncoesEHorarios.ERRO_LIMITE
        else -> TextosFuncoesEHorarios.ERRO_GENERICO
    }

    internal fun padronizarHora(hora: String): String {
        val limpa = hora.trim()
        val partes = limpa.split(":")
        return if (partes.size == 2) {
            val h = partes[0].padStart(2, '0')
            val m = partes[1].padStart(2, '0')
            "$h:$m"
        } else limpa
    }

    internal fun converterParaMinutos(hora: String): Int {
        val (h, m) = hora.split(":").map { it.toInt() }
        return h * 60 + m
    }
}
