package br.com.frila.feature.estabelecimento

import java.math.BigDecimal
import java.math.RoundingMode
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.regra.ClassificacaoCoberturaDF
import br.com.frila.core.dominio.regra.CoberturaDoDF
import br.com.frila.core.rede.CoordenadaDto
import br.com.frila.core.rede.DocumentoLogin
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.EstabelecimentoDto
import br.com.frila.core.rede.NovoEstabelecimentoDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Campos do formulário que podem receber uma recusa. */
enum class CampoCadastro { NOME, DOCUMENTO, ENDERECO, REGIAO_ADMINISTRATIVA, LATITUDE, LONGITUDE }

/** Erro que não é de um campo só, mostrado acima do botão. */
enum class ErroGlobalCadastro(val mensagem: String) {
    DOCUMENTO_DUPLICADO(TextosCadastroEstabelecimento.ERRO_DOCUMENTO_DUPLICADO),
    CONFIRA_CAMPOS(TextosCadastroEstabelecimento.ERRO_CONFIRA_CAMPOS),
    PERFIL_INCOMPATIVEL(TextosCadastroEstabelecimento.ERRO_PERFIL_INCOMPATIVEL),
    SEM_PERMISSAO(TextosCadastroEstabelecimento.ERRO_SEM_PERMISSAO),
    CONTA_SUSPENSA(TextosCadastroEstabelecimento.ERRO_CONTA_SUSPENSA),
    SESSAO_EXPIRADA(TextosCadastroEstabelecimento.ERRO_SESSAO),
    LIMITE_EXCEDIDO(TextosCadastroEstabelecimento.ERRO_LIMITE_EXCEDIDO),
    FORA_DO_DF(TextosCadastroEstabelecimento.AVISO_FORA_DO_DF),
    COBERTURA_NAO_CONFIRMADA(TextosCadastroEstabelecimento.ERRO_COBERTURA_NAO_CONFIRMADA),
    SEM_REDE(TextosCadastroEstabelecimento.ERRO_SEM_REDE),
    GENERICO(TextosCadastroEstabelecimento.ERRO_GENERICO),
}

data class EstadoCadastroEstabelecimento(
    val nome: String = "",
    /** CPF ou CNPJ sem pontuação, letras em maiúscula, no máximo 14. */
    val documento: String = "",
    val tipo: TipoEstabelecimento = TipoEstabelecimento.ALIMENTACAO,
    val endereco: String = "",
    val regiaoAdministrativa: String = "",
    /** Texto digitado; aceita vírgula ou ponto como separador decimal. */
    val latitude: String = "",
    val longitude: String = "",
    val enviando: Boolean = false,
    /** O aparelho tem serviço de busca de endereço. Sem ele, as coordenadas digitadas são o único caminho. */
    val buscaDisponivel: Boolean = false,
    /** De que endereço da busca saiu o ponto. `null` sem ponto, ou com a coordenada digitada. */
    val enderecoDoPonto: String? = null,
    /** Resultado da busca que gerou o ponto (cidade/área/país para cobertura fora do DF). */
    val enderecoEscolhido: EnderecoEncontrado? = null,
    /** A pessoa disse que o endereço dela não aparece na busca e vai digitar a coordenada. */
    val pontoNaMao: Boolean = false,
    /** O ponto saiu porque o complemento passou do limite. Vale até escolher de novo ou ir para a coordenada à mão. */
    val complementoPassouDoLimite: Boolean = false,
    /** O ponto saiu porque um complemento curto entrou sem separar do endereço. Vale o mesmo tempo que o de cima. */
    val complementoSemSeparar: Boolean = false,
    val buscando: Boolean = false,
    val resultadosDaBusca: List<EnderecoEncontrado> = emptyList(),
    /** A busca terminou e não achou nada. */
    val buscaSemResultado: Boolean = false,
    /** A busca falhou (serviço ou rede): quem digita pode tentar de novo ou usar as coordenadas. */
    val erroDaBusca: Boolean = false,
    /** Mensagem por campo, preenchida pela validação local ou pela recusa do servidor. */
    val errosDeCampo: Map<CampoCadastro, String> = emptyMap(),
    val erro: ErroGlobalCadastro? = null,
    val estabelecimentoCriado: EstabelecimentoDto? = null,
) {
    val concluido: Boolean get() = estabelecimentoCriado != null
    val podeEditar: Boolean get() = !enviando && !concluido
    val podeCadastrar: Boolean get() = podeEditar && !foraDoDF

    /** Latitude e longitude só aparecem para quem não tem como escolher o endereço na busca. */
    val mostraCoordenadas: Boolean get() = !buscaDisponivel || pontoNaMao

    /** Classificação local da cobertura do ponto atual (pode ser `INDETERMINADO` em coordenada manual dentro do retângulo). */
    val coberturaLocal: ClassificacaoCoberturaDF?
        get() {
            val lat = lerGrau(latitude) ?: return null
            val lon = lerGrau(longitude) ?: return null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            return CoberturaDoDF.classificar(lat, lon, area = enderecoEscolhido?.area, codigoDoPais = enderecoEscolhido?.codigoDoPais)
        }

    /** Endereço fora do Distrito Federal (paridade com `CadastroEstabelecimentoViewModel.foraDoDF` do iOS). */
    val foraDoDF: Boolean
        get() = coberturaLocal == ClassificacaoCoberturaDF.FORA_DO_DF
}

/**
 * Cadastro do estabelecimento do contratante (RF02, RN25, UC10; paridade com
 * `CadastroEstabelecimentoViewModel.swift`, sem mapa: o ponto vem do endereço escolhido na busca, ou da coordenada digitada). Valida
 * tudo o que o contrato exige antes de chamar a rede e mostra todos os campos errados de uma vez.
 * Cada recusa do servidor vira mensagem própria, e nenhuma falha, inclusive resposta que não é JSON,
 * deixa o botão preso em "Cadastrando…".
 *
 * [cadastrar] é `ServicoMembros.cadastrarEstabelecimento`. `escopo`: mesma razão do `PerfilViewModel`.
 */
class CadastroEstabelecimentoViewModel(
    private val cadastrar: suspend (NovoEstabelecimentoDto) -> EstabelecimentoDto,
    escopo: CoroutineScope? = null,
    private val buscador: BuscadorDeEndereco? = null,
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoCadastroEstabelecimento(buscaDisponivel = buscador?.disponivel == true))
    private var buscaEmAndamento: Job? = null
    val estado: StateFlow<EstadoCadastroEstabelecimento> = _estado.asStateFlow()

    private fun editar(campo: CampoCadastro?, mudar: EstadoCadastroEstabelecimento.() -> EstadoCadastroEstabelecimento) {
        _estado.update {
            if (!it.podeEditar) it else it.mudar().let { novo ->
                novo.copy(errosDeCampo = if (campo == null) novo.errosDeCampo else novo.errosDeCampo - campo, erro = null)
            }
        }
    }

    fun editarNome(nome: String) = editar(CampoCadastro.NOME) { copy(nome = nome) }

    /** Colado, o rótulo "CPF" ou "CNPJ" do começo sai antes do filtro; digitando, nada do que já está no campo sai. */
    fun editarDocumento(texto: String) = editar(CampoCadastro.DOCUMENTO) {
        val semRotulo = if (foiDigitado(documento, texto)) texto else texto.replaceFirst(ROTULO_DO_DOCUMENTO, "")
        copy(documento = filtrarDocumento(semRotulo))
    }

    fun escolherTipo(tipo: TipoEstabelecimento) = editar(null) { copy(tipo = tipo) }

    /**
     * Mudar o texto joga fora a busca em andamento e os resultados: eles eram de outro texto. O ponto e a região que vieram da busca também
     * saem, porque é o ponto que mede a distância e o check-in; só ficam quando a pessoa acrescentou o complemento ([soGanhouComplemento]).
     */
    fun editarEndereco(endereco: String) {
        buscaEmAndamento?.cancel()
        editar(CampoCadastro.ENDERECO) {
            val novo = copy(endereco = endereco, buscando = false, resultadosDaBusca = emptyList(), buscaSemResultado = false, erroDaBusca = false)
            if (enderecoDoPonto == null || soGanhouComplemento(endereco, enderecoDoPonto)) {
                novo
            } else {
                novo.copy(
                    enderecoDoPonto = null, enderecoEscolhido = null, latitude = "", longitude = "", regiaoAdministrativa = "",
                    complementoPassouDoLimite = passouDoComplemento(endereco, enderecoDoPonto),
                    complementoSemSeparar = ficouSemSeparar(endereco, enderecoDoPonto),
                )
            }
        }
    }

    /** Busca o texto do endereço (iOS `buscarEndereco`). Sem texto, sem serviço ou com uma busca em curso, não faz nada. */
    fun buscarEndereco(): Job {
        val atual = _estado.value
        val consulta = atual.endereco.trim()
        if (buscador == null || !atual.buscaDisponivel || !atual.podeEditar || atual.buscando || consulta.isEmpty()) {
            return escopoDeTrabalho.launch { }
        }
        _estado.update { it.copy(buscando = true, resultadosDaBusca = emptyList(), buscaSemResultado = false, erroDaBusca = false) }
        return escopoDeTrabalho.launch {
            try {
                val achados = buscador.buscar(consulta).take(MAXIMO_DE_RESULTADOS)
                // `buscando` falso aqui quer dizer que o texto mudou no meio: o resultado é de outra busca.
                _estado.update { if (!it.buscando) it else it.copy(buscando = false, resultadosDaBusca = achados, buscaSemResultado = achados.isEmpty()) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (_: Exception) {
                _estado.update { if (!it.buscando) it else it.copy(buscando = false, erroDaBusca = true) }
            }
        }.also { buscaEmAndamento = it }
    }

    /**
     * Usa o endereço escolhido: texto, latitude e longitude, e a Região Administrativa quando o texto a revelou (senão o campo fica
     * vazio para a pessoa escolher, como no iOS). Os campos seguem editáveis: é o plano B.
     */
    fun escolherEndereco(encontrado: EnderecoEncontrado) {
        buscaEmAndamento?.cancel()
        _estado.update {
            if (!it.podeEditar) it else it.copy(
                endereco = encontrado.texto,
                latitude = escreverGrau(encontrado.latitude),
                longitude = escreverGrau(encontrado.longitude),
                // Quem tinha aberto a coordenada à mão e achou o endereço na busca não precisa mais dela.
                pontoNaMao = false,
                enderecoDoPonto = encontrado.texto,
                enderecoEscolhido = encontrado,
                complementoPassouDoLimite = false,
                complementoSemSeparar = false,
                regiaoAdministrativa = encontrado.regiaoAdministrativa?.takeIf { regiao -> regiao in REGIOES_ADMINISTRATIVAS_DF }.orEmpty(),
                buscando = false,
                resultadosDaBusca = emptyList(),
                buscaSemResultado = false,
                erroDaBusca = false,
                errosDeCampo = it.errosDeCampo - CampoCadastro.ENDERECO - CampoCadastro.LATITUDE - CampoCadastro.LONGITUDE -
                    CampoCadastro.REGIAO_ADMINISTRATIVA,
                erro = null,
            )
        }
    }

    fun escolherRegiao(regiao: String) = editar(CampoCadastro.REGIAO_ADMINISTRATIVA) { copy(regiaoAdministrativa = regiao) }

    /** "Meu endereço não aparece na busca": abre latitude e longitude. O aviso de escolher na busca deixa de valer. */
    fun informarPontoNaMao() = editar(CampoCadastro.ENDERECO) { copy(pontoNaMao = true, complementoPassouDoLimite = false, complementoSemSeparar = false) }

    fun editarLatitude(texto: String) = editar(CampoCadastro.LATITUDE) { copy(latitude = texto, enderecoDoPonto = null, enderecoEscolhido = null) }

    fun editarLongitude(texto: String) = editar(CampoCadastro.LONGITUDE) { copy(longitude = texto, enderecoDoPonto = null, enderecoEscolhido = null) }

    /** Sem efeito durante o envio ou depois de concluído: o segundo toque não cria dois estabelecimentos. */
    fun cadastrar(): Job {
        val atual = _estado.value
        if (!atual.podeEditar) return escopoDeTrabalho.launch { }
        if (atual.foraDoDF) {
            _estado.update { it.copy(erro = ErroGlobalCadastro.FORA_DO_DF) }
            return escopoDeTrabalho.launch { }
        }

        val erros = validar(atual)
        if (erros.isNotEmpty()) {
            _estado.update { it.copy(errosDeCampo = erros, erro = null) }
            return escopoDeTrabalho.launch { }
        }
        val corpo = NovoEstabelecimentoDto(
            nome = atual.nome.trim(),
            documento = atual.documento,
            tipo = atual.tipo.chave,
            endereco = atual.endereco.trim(),
            regiaoAdministrativa = atual.regiaoAdministrativa,
            ponto = CoordenadaDto(lerGrau(atual.latitude)!!, lerGrau(atual.longitude)!!),
        )
        _estado.update { it.copy(enviando = true, errosDeCampo = emptyMap(), erro = null) }
        return escopoDeTrabalho.launch {
            try {
                if (atual.coberturaLocal == ClassificacaoCoberturaDF.INDETERMINADO) {
                    val lat = corpo.ponto.latitude
                    val lon = corpo.ponto.longitude
                    val metadados = try {
                        buscador?.consultarLocal(lat, lon)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        null
                    }
                    when (CoberturaDoDF.classificar(lat, lon, area = metadados?.area, codigoDoPais = metadados?.codigoDoPais)) {
                        ClassificacaoCoberturaDF.FORA_DO_DF -> {
                            _estado.update {
                                it.copy(
                                    enviando = false,
                                    erro = ErroGlobalCadastro.FORA_DO_DF,
                                    enderecoEscolhido = EnderecoEncontrado(
                                        texto = atual.endereco.trim(),
                                        latitude = lat,
                                        longitude = lon,
                                        regiaoAdministrativa = null,
                                        area = metadados?.area,
                                        codigoDoPais = metadados?.codigoDoPais,
                                    ),
                                )
                            }
                            return@launch
                        }
                        ClassificacaoCoberturaDF.INDETERMINADO -> {
                            _estado.update { it.copy(enviando = false, erro = ErroGlobalCadastro.COBERTURA_NAO_CONFIRMADA) }
                            return@launch
                        }
                        ClassificacaoCoberturaDF.DENTRO_DO_DF -> Unit
                    }
                }
                val criado = cadastrar(corpo)
                _estado.update { it.copy(enviando = false, estabelecimentoCriado = criado) }
            } catch (erro: CancellationException) {
                throw erro
            } catch (erro: ErroDaApi) {
                _estado.update { aplicarRecusa(it.copy(enviando = false), erro) }
            } catch (_: Exception) {
                // Corpo não-JSON de gateway ou campo ausente escapam do ErroDaApi; sem isto o botão
                // ficaria em "Cadastrando…" para sempre. A mensagem nunca carrega o corpo cru (RN15).
                _estado.update { it.copy(enviando = false, erro = ErroGlobalCadastro.GENERICO) }
            }
        }
    }

    private fun validar(estado: EstadoCadastroEstabelecimento): Map<CampoCadastro, String> = buildMap {
        if (estado.nome.isBlank()) put(CampoCadastro.NOME, TextosCadastroEstabelecimento.CAMPO_OBRIGATORIO)
        if (!DocumentoLogin.formatoValido(estado.documento)) {
            put(CampoCadastro.DOCUMENTO, TextosCadastroEstabelecimento.DOCUMENTO_INVALIDO)
        }
        if (estado.endereco.isBlank()) put(CampoCadastro.ENDERECO, TextosCadastroEstabelecimento.CAMPO_OBRIGATORIO)
        if (estado.regiaoAdministrativa.isBlank()) {
            put(CampoCadastro.REGIAO_ADMINISTRATIVA, TextosCadastroEstabelecimento.CAMPO_OBRIGATORIO)
        } else if (estado.regiaoAdministrativa !in REGIOES_ADMINISTRATIVAS_DF) {
            put(CampoCadastro.REGIAO_ADMINISTRATIVA, TextosCadastroEstabelecimento.REGIAO_INVALIDA)
        }
        val latitude = validarGrau(estado.latitude, 90.0)
        val longitude = validarGrau(estado.longitude, 180.0)
        if (estado.mostraCoordenadas) {
            latitude?.let { put(CampoCadastro.LATITUDE, it) }
            longitude?.let { put(CampoCadastro.LONGITUDE, it) }
        } else if ((latitude ?: longitude) != null && estado.endereco.isNotBlank()) {
            put(CampoCadastro.ENDERECO, TextosCadastroEstabelecimento.ENDERECO_ESCOLHER_NA_BUSCA)
        }
    }

    private fun validarGrau(texto: String, limite: Double): String? {
        if (texto.isBlank()) return TextosCadastroEstabelecimento.CAMPO_OBRIGATORIO
        val grau = lerGrau(texto)
        return if (grau == null || grau < -limite || grau > limite) TextosCadastroEstabelecimento.COORDENADA_INVALIDA else null
    }

    private fun aplicarRecusa(estado: EstadoCadastroEstabelecimento, erro: ErroDaApi): EstadoCadastroEstabelecimento =
        when (erro.codigo) {
            CodigoErroAPI.DOCUMENTO_JA_CADASTRADO -> estado.copy(
                erro = ErroGlobalCadastro.DOCUMENTO_DUPLICADO,
                errosDeCampo = mapOf(CampoCadastro.DOCUMENTO to TextosCadastroEstabelecimento.ERRO_DOCUMENTO_DUPLICADO),
            )
            CodigoErroAPI.CAMPO_OBRIGATORIO, CodigoErroAPI.CAMPO_INVALIDO -> {
                val mensagem = if (erro.codigo == CodigoErroAPI.CAMPO_OBRIGATORIO) {
                    TextosCadastroEstabelecimento.CAMPO_OBRIGATORIO
                } else {
                    TextosCadastroEstabelecimento.CAMPO_INVALIDO
                }
                val campos = camposDaRecusa(erro.detalhes)
                if (CampoCadastro.LATITUDE in campos && !estado.mostraCoordenadas) {
                    // Os campos do ponto não estão na tela: o que a pessoa pode fazer é escolher outro endereço na busca.
                    estado.copy(
                        errosDeCampo = mapOf(CampoCadastro.ENDERECO to TextosCadastroEstabelecimento.ENDERECO_ESCOLHER_NA_BUSCA),
                        erro = ErroGlobalCadastro.CONFIRA_CAMPOS,
                    )
                } else if (campos.isEmpty()) {
                    estado.copy(erro = ErroGlobalCadastro.CONFIRA_CAMPOS)
                } else {
                    estado.copy(errosDeCampo = campos.associateWith { mensagem }, erro = ErroGlobalCadastro.CONFIRA_CAMPOS)
                }
            }
            CodigoErroAPI.PERFIL_INCOMPATIVEL -> estado.copy(erro = ErroGlobalCadastro.PERFIL_INCOMPATIVEL)
            CodigoErroAPI.CONTA_SUSPENSA -> estado.copy(erro = ErroGlobalCadastro.CONTA_SUSPENSA)
            CodigoErroAPI.SEM_PERMISSAO -> estado.copy(
                erro = if (erro.detalhes == "conta_suspensa") ErroGlobalCadastro.CONTA_SUSPENSA else ErroGlobalCadastro.SEM_PERMISSAO,
            )
            CodigoErroAPI.NAO_AUTENTICADO -> estado.copy(erro = ErroGlobalCadastro.SESSAO_EXPIRADA)
            CodigoErroAPI.LIMITE_EXCEDIDO -> estado.copy(erro = ErroGlobalCadastro.LIMITE_EXCEDIDO)
            CodigoErroAPI.SEM_REDE -> estado.copy(erro = ErroGlobalCadastro.SEM_REDE)
            else -> estado.copy(erro = ErroGlobalCadastro.GENERICO)
        }

    /** O servidor devolve o nome do campo do contrato em `details`; `ponto` cobre latitude e longitude. */
    private fun camposDaRecusa(detalhes: String?): Set<CampoCadastro> = when (detalhes) {
        "nome" -> setOf(CampoCadastro.NOME)
        "documento" -> setOf(CampoCadastro.DOCUMENTO)
        "endereco" -> setOf(CampoCadastro.ENDERECO)
        "regiao_administrativa" -> setOf(CampoCadastro.REGIAO_ADMINISTRATIVA)
        "ponto", "latitude", "longitude" -> setOf(CampoCadastro.LATITUDE, CampoCadastro.LONGITUDE)
        else -> emptySet()
    }
}

/**
 * O que o campo do documento guarda, como no iPhone: até 14; letra só nas 12 primeiras posições (o CNPJ com letras), em
 * maiúscula; o resto, como a pontuação, sai.
 */
internal fun filtrarDocumento(texto: String): String = buildString {
    for (c in texto) {
        val letra = c in 'a'..'z' || c in 'A'..'Z'
        if (length < 14 && (c in '0'..'9' || (letra && length < 12))) append(c.uppercaseChar())
    }
}

/** "CPF" ou "CNPJ" no começo, seguido de espaço (inclusive o sem quebra), dois-pontos ou ponto. A mesma regra do iPhone. */
private val ROTULO_DO_DOCUMENTO = Regex("""^[\s\p{Z}]*(?i:cpf|cnpj)(?=[\s\p{Z}:.])""")

/** O campo entrega o texto inteiro: digitar é ter um caractere a mais que [antes], em qualquer posição; o resto é colagem. */
private fun foiDigitado(antes: String, depois: String): Boolean =
    depois.length == antes.length + 1 &&
        antes.commonPrefixWith(depois).length + antes.commonSuffixWith(depois).length >= antes.length

/** Aceita "-15,78" e "-15.78"; `null` se não for um número finito. */
/** Como a dica da tela pede: vírgula, e até seis casas (cerca de 11 cm). [lerGrau] lê de volta. */
internal fun escreverGrau(grau: Double): String =
    BigDecimal.valueOf(grau).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')

internal fun lerGrau(texto: String): Double? =
    texto.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

/**
 * O texto é o endereço [escolhido] na busca, inteiro, e o que veio a mais está no fim, separado por vírgula ou espaço ("…, loja 12"). A
 * busca do aparelho não conhece loja nem sala, por isso o complemento é escrito à mão. Qualquer outra mudança, até um algarismo colado
 * ("Quadra 1" virando "Quadra 10"), é outro endereço, e um texto maior que [MAIOR_COMPLEMENTO] também: aí cabe um segundo endereço inteiro.
 */
internal fun soGanhouComplemento(texto: String, escolhido: String): Boolean {
    if (!texto.startsWith(escolhido)) return false
    val sobra = texto.substring(escolhido.length)
    return sobra.isEmpty() || ((sobra.first() == ',' || sobra.first() == ' ') && complementoDe(texto, escolhido).length <= MAIOR_COMPLEMENTO)
}

/**
 * O endereço [escolhido] continua lá e o que veio depois passa do limite: a tela diz por que o ponto saiu,
 * com ou sem vírgula antes (quem cola nem sempre separa). A regra do ponto é a de [soGanhouComplemento].
 */
private fun passouDoComplemento(texto: String, escolhido: String): Boolean =
    texto.startsWith(escolhido) && complementoDe(texto, escolhido).length > MAIOR_COMPLEMENTO

/** Cabia no limite, mas veio grudado no endereço [escolhido], sem vírgula nem espaço: aí o ponto sai. */
private fun ficouSemSeparar(texto: String, escolhido: String): Boolean {
    if (!texto.startsWith(escolhido)) return false
    val primeiro = texto.substring(escolhido.length).firstOrNull() ?: return false
    return primeiro != ',' && primeiro != ' ' && complementoDe(texto, escolhido).length <= MAIOR_COMPLEMENTO
}

/** O que foi escrito depois do endereço [escolhido], sem as vírgulas e os espaços das pontas: é o que conta para o limite. */
internal fun complementoDe(texto: String, escolhido: String): String = texto.removePrefix(escolhido).trim(' ', ',')

/** "loja 12, bloco B, 2º andar" cabe. */
internal const val MAIOR_COMPLEMENTO = 30

private const val MAXIMO_DE_RESULTADOS = 5
