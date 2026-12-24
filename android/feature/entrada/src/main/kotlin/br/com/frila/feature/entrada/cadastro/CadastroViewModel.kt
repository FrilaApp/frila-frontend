package br.com.frila.feature.entrada.cadastro

import br.com.frila.core.rede.EventoDeTelemetria
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.DataCivil
import br.com.frila.core.dominio.regra.ValidadorCpf
import br.com.frila.core.dominio.regra.ValidadorMaioridade
import br.com.frila.core.rede.DocumentoLogin
import br.com.frila.core.rede.CriarContaDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ServicoConta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Versão publicada dos Termos e da Política que o cadastro registra (`criar_conta.termos_versao`). */
const val TERMOS_VERSAO_ATUAL = "2026-11-16"

/** Versão anterior, ainda aceita pelo servidor (contrato 0.2.91). */
const val TERMOS_VERSAO_ANTERIOR = "2026-11-13"

private const val MENSAGEM_CADASTRO_INDISPONIVEL = "Não foi possível concluir o cadastro. Tente de novo em instantes."

/**
 * Tela de cadastro: o perfil (profissional ou contratante, fixo na conta: RN25), Nome, CPF, Data de Nascimento e
 * aceite de termos.
 * Validação de maioridade (RN20), e dígitos verificadores de CPF.
 * Com login por documento ativo, envia CPF do profissional em `criar_conta` (contrato 0.2.124).
 * Com a flag desligada, preserva a validação e o payload legados.
 *
 * `escopo` é nulo em produção (usa `viewModelScope`); testes injetam um escopo dedicado.
 * [concluirCadastro] devolve o [Job] do envio (ou `null` quando a validação recusa antes da rede).
 * Sem [servicoConta] o cadastro não conclui: nunca marca `concluido` sem ter criado a conta.
 */
class CadastroViewModel(
    private val servicoConta: ServicoConta? = null,
    escopo: CoroutineScope? = null,
    private val termosVersao: String = TERMOS_VERSAO_ATUAL,
    private val hoje: () -> DataCivil = DataCivil::hoje,
    private val registrarEvento: (EventoDeTelemetria, String?, String?) -> Unit = { _, _, _ -> },
    private val loginDocumentoAtivo: Boolean = false,
    private val versaoApp: String = "1.0.0",
) : ViewModel() {

    private val escopoDeTrabalho: CoroutineScope = escopo ?: viewModelScope

    private val _estado = MutableStateFlow(EstadoCadastro(loginDocumentoAtivo = loginDocumentoAtivo))
    val estado: StateFlow<EstadoCadastro> = _estado.asStateFlow()

    fun aoMudarNome(novoNome: String) {
        _estado.update { it.copy(nome = novoNome, erro = null) }
    }

    fun aoMudarCpf(novoCpf: String) {
        val digitos = if (loginDocumentoAtivo) {
            DocumentoLogin.normalizar(novoCpf).filter { it in '0'..'9' }.take(11)
        } else {
            novoCpf.filter { it.isDigit() }.take(11)
        }
        val valido = digitos.length < 11 || ValidadorCpf.ehValido(digitos)
        _estado.update {
            it.copy(
                cpf = digitos,
                erro = if (valido) null else MENSAGEM_CPF_INVALIDO,
            )
        }
    }

    fun aoMudarNascimento(novaData: DataCivil) {
        val maiorDeIdade = ValidadorMaioridade.ehMaiorDeIdade(novaData, hoje())
        val digitos = "%02d%02d%04d".format(
            novaData.data.dayOfMonth,
            novaData.data.monthValue,
            novaData.data.year,
        )
        _estado.update {
            it.copy(
                nascimentoDigitos = digitos,
                nascimento = novaData,
                nascimentoValido = maiorDeIdade,
                erro = if (maiorDeIdade) null else MENSAGEM_MENOR_DE_IDADE,
            )
        }
    }

    /**
     * Aceita somente dígitos ASCII no formato `ddmmyyyy` (máximo 8).
     * Limpa [EstadoCadastro.nascimento] quando incompleto ou inválido (ex.: 31/02/1990 ou ano < 1900).
     */
    fun aoMudarNascimentoTexto(novoTexto: String) {
        val digitos = novoTexto.filter { it in '0'..'9' }.take(8)
        if (digitos.length < 8) {
            _estado.update {
                it.copy(
                    nascimentoDigitos = digitos,
                    nascimento = null,
                    nascimentoValido = true,
                    erro = null,
                )
            }
            return
        }

        val dia = digitos.substring(0, 2).toInt()
        val mes = digitos.substring(2, 4).toInt()
        val ano = digitos.substring(4, 8).toInt()
        val dataAtual = hoje()
        val data = if (ano in 1900..dataAtual.data.year) {
            runCatching { DataCivil.de(ano, mes, dia) }.getOrNull()?.takeUnless { it.data.isAfter(dataAtual.data) }
        } else {
            null
        }

        if (data == null) {
            _estado.update {
                it.copy(
                    nascimentoDigitos = digitos,
                    nascimento = null,
                    nascimentoValido = true,
                    erro = MENSAGEM_NASCIMENTO_OBRIGATORIO,
                )
            }
            return
        }

        val maiorDeIdade = ValidadorMaioridade.ehMaiorDeIdade(data, dataAtual)
        _estado.update {
            it.copy(
                nascimentoDigitos = digitos,
                nascimento = data,
                nascimentoValido = maiorDeIdade,
                erro = if (maiorDeIdade) null else MENSAGEM_MENOR_DE_IDADE,
            )
        }
    }

    /** Trocar o perfil com `criar_conta` em voo não muda o que já foi enviado: a troca é ignorada. */
    fun aoEscolherPerfil(perfil: PerfilDaConta) {
        _estado.update { if (it.enviando) it else it.copy(perfil = perfil, erro = null) }
    }

    fun aoMudarAceiteDeTermos(aceitou: Boolean) {
        _estado.update { it.copy(aceitouTermos = aceitou, erro = null) }
    }

    fun concluirCadastro(): Job? {
        val atual = _estado.value
        if (atual.enviando) return null

        val nascimento = atual.nascimento
        if (nascimento == null) {
            _estado.update { it.copy(erro = MENSAGEM_NASCIMENTO_OBRIGATORIO) }
            return null
        }

        if (!ValidadorMaioridade.ehMaiorDeIdade(nascimento, hoje())) {
            // RN20: bloqueio inegociável
            _estado.update { it.copy(nascimentoValido = false, erro = MENSAGEM_MENOR_DE_IDADE, concluido = false) }
            return null
        }

        if (atual.nome.isBlank()) {
            _estado.update { it.copy(erro = MENSAGEM_NOME_OBRIGATORIO) }
            return null
        }

        val exigirCpf = atual.exigeCpf
        if (exigirCpf && atual.cpf.isBlank()) {
            _estado.update { it.copy(erro = MENSAGEM_CPF_OBRIGATORIO) }
            return null
        }

        if (exigirCpf && ((loginDocumentoAtivo && !DocumentoLogin.formatoValido(atual.cpf, somenteCpf = true)) || !ValidadorCpf.ehValido(atual.cpf))) {
            _estado.update { it.copy(erro = MENSAGEM_CPF_INVALIDO) }
            return null
        }

        if (!atual.aceitouTermos) {
            _estado.update { it.copy(erro = MENSAGEM_TERMOS_OBRIGATORIOS) }
            return null
        }

        val servico = servicoConta
        if (servico == null) {
            _estado.update { it.copy(erro = MENSAGEM_CADASTRO_INDISPONIVEL) }
            return null
        }

        val dados = CriarContaDto(
            perfil = atual.perfil.chave,
            nome = atual.nome.trim(),
            nascimento = nascimento.data.toString(),
            termosVersao = termosVersao,
            documento = DocumentoLogin.normalizar(atual.cpf).takeIf { loginDocumentoAtivo && atual.perfil == PerfilDaConta.PROFISSIONAL },
            plataforma = "android".takeIf { loginDocumentoAtivo },
            versaoApp = versaoApp.takeIf { loginDocumentoAtivo },
        )
        _estado.update { it.copy(erro = null, enviando = true) }
        return escopoDeTrabalho.launch {
            try {
                servico.criarConta(dados)
                registrarEvento(EventoDeTelemetria.CADASTRO_CONCLUIDO, null, null)
                _estado.update { it.copy(enviando = false, concluido = true) }
            } catch (erro: ErroDaApi) {
                _estado.update { it.copy(enviando = false, erro = mensagemDeErro(erro)) }
            }
        }
    }

    /** `criar_conta` recusa com `422` (campo ou idade) e `409` (conta ou perfil já existentes). */
    private fun mensagemDeErro(erro: ErroDaApi): String = when (erro.codigo) {
        CodigoErroAPI.DOCUMENTO_JA_EM_USO -> "Este CPF já está em uso. Fale com suporte@frilabr.com."
        CodigoErroAPI.DOCUMENTO_INVALIDO -> MENSAGEM_CPF_INVALIDO
        CodigoErroAPI.MENOR_DE_IDADE -> MENSAGEM_MENOR_DE_IDADE
        CodigoErroAPI.CONTA_EXISTENTE, CodigoErroAPI.PERFIL_JA_EXISTE ->
            "Já existe uma conta com este e-mail. Entre com o código para continuar."
        CodigoErroAPI.CAMPO_INVALIDO, CodigoErroAPI.CAMPO_OBRIGATORIO -> when (erro.detalhes) {
            "nome" -> "Informe um nome válido."
            "nascimento" -> "Informe uma data de nascimento válida."
            else -> MENSAGEM_CADASTRO_INDISPONIVEL
        }
        CodigoErroAPI.NAO_AUTENTICADO -> "Sua sessão expirou. Entre de novo para continuar."
        CodigoErroAPI.SEM_REDE -> "Sem conexão. Confira a internet e tente de novo."
        else -> MENSAGEM_CADASTRO_INDISPONIVEL
    }
}
