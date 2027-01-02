package br.com.frila.core.rede

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.ResultadoCancelamento
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Corpo de `POST /functions/v1/exportar-turnos` (contrato `exportarTurnos`). */
@Serializable
data class ExportarTurnosRequestDto(
    @SerialName("de") val de: String? = null,
    @SerialName("ate") val ate: String? = null,
    @SerialName("formato") val formato: String,
    @SerialName("estabelecimento_id") val estabelecimentoId: String? = null,
)

/** Resultado de `POST /functions/v1/exportar-turnos`: arquivo gerado ou `204` (nenhum turno no período). */
sealed interface ResultadoExportacaoTurnos {
    data object SemTurnos : ResultadoExportacaoTurnos
    data class Arquivo(val bytes: ByteArray) : ResultadoExportacaoTurnos {
        override fun equals(other: Any?): Boolean = other is Arquivo && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = bytes.contentHashCode()
    }
}

/** Turnos do chamador como profissional (RF13/RF14/RF15/RN06/RN07/RN08/RN11/RN12/RN22/RNF06, UC05/UC06/UC13). */
class ServicoTurnos(
    /** Chamado antes de cada leitura dos turnos de quem chama ([listarMeusTurnos]); o que volta recebe a lista lida. */
    private val aCadaLeitura: () -> (List<TurnoDto>) -> Unit = { {} },
    private val provedorDeCliente: () -> ClienteSupabase,
) {
    constructor(cliente: ClienteSupabase, aCadaLeitura: () -> (List<TurnoDto>) -> Unit = { {} }) : this(aCadaLeitura, { cliente })

    private val _versaoPresenca = kotlinx.coroutines.flow.MutableStateFlow(0)
    val versaoPresenca: kotlinx.coroutines.flow.StateFlow<Int> = _versaoPresenca

    /** Lido a cada chamada: após `GestorClienteKtor.recriar()` o cliente anterior está fechado. */
    private val cliente: ClienteSupabase get() = provedorDeCliente()


    /**
     * `GET /rest/v1/rpc/meus_turnos`. Hoje e os próximos primeiro; os anteriores depois, do
     * mais recente para o mais antigo. Turno cancelado continua na lista (`estado: cancelada`,
     * RN12) — não é filtrado aqui, quem decide o que mostrar é a camada de apresentação.
     */
    suspend fun listarMeusTurnos(): List<TurnoDto> {
        val entregar = aCadaLeitura()
        val resposta = cliente.http.get(cliente.urlRpc("meus_turnos"))
        return cliente.corpoOuErro<List<TurnoDto>>(resposta).also(entregar)
    }

    /**
     * O turno [turnoId] da conta já tem o check-out gravado (`checkout_em`)? Lido de `meus_turnos`. Serve à fila offline: o
     * reenvio de um check-out já gravado, depois de `fim + 60 min`, volta `422 fora_da_janela` (contrato 0.2.83). Falha de rede
     * ou de leitura lança, como [listarMeusTurnos]: quem chama decide o que fazer.
     */
    suspend fun checkoutGravado(turnoId: String): Boolean =
        listarMeusTurnos().any { it.id == turnoId && it.checkoutEm != null }

    /** O mesmo para o check-in (`checkin_em`). */
    suspend fun checkinGravado(turnoId: String): Boolean =
        listarMeusTurnos().any { it.id == turnoId && it.checkinEm != null }

    /**
     * O id do turno de pé da conta na vaga [vagaId], ou `null` quando não há turno confirmado.
     * Vem de `meus_turnos`, e não da candidatura: ela segue `aceita` depois de o turno ser
     * cancelado, e a chamada direta nem cria uma. Falha de rede ou de leitura lança, como [listarMeusTurnos].
     */
    suspend fun turnoConfirmadoNaVaga(vagaId: String): String? =
        listarMeusTurnos()
            .firstOrNull { it.vaga.id == vagaId && (it.estado ?: "confirmada") == "confirmada" && it.cancelamento == null }
            ?.id

    /**
     * `POST /rest/v1/rpc/fazer_checkin`. O chamador só manda a distância já calculada no
     * aparelho (RN22, minimização LGPD) — nunca a coordenada. Até 200 m o backend confirma
     * `geolocalizado`/`verificado` na hora (RN06); sem localização ou acima de 200 m vira
     * `manual`/`pendente`, à espera de `confirmar_checkin_manual`. Erros esperados:
     * `422 fora_da_janela`, `422 registro_no_futuro`, `409 vaga_encerrada` (posição cancelada).
     */
    suspend fun fazerCheckin(turnoId: String, distanciaMetros: Int?, registradoEm: String): ResultadoRegistroDto {
        val resposta = cliente.http.post(cliente.urlRpc("fazer_checkin")) {
            contentType(ContentType.Application.Json)
            setBody(RegistroDePresencaDto(turnoId = turnoId, distanciaM = distanciaMetros, registradoEm = registradoEm))
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * `POST /rest/v1/rpc/fazer_checkout`. Mesma regra do check-in: só a distância calculada no aparelho
     * sai (RN22), e `distanciaMetros` nulo quando não há localização. A janela vai de 60 min antes do início
     * a 60 min depois do fim previsto. Erros esperados: `409 checkin_pendente` (sem check-in),
     * `422 fora_da_janela`, `422 registro_no_futuro`, `404 nao_encontrado`.
     */
    suspend fun fazerCheckout(turnoId: String, distanciaMetros: Int?, registradoEm: String): ResultadoRegistroDto {
        val resposta = cliente.http.post(cliente.urlRpc("fazer_checkout")) {
            contentType(ContentType.Application.Json)
            setBody(RegistroDePresencaDto(turnoId = turnoId, distanciaM = distanciaMetros, registradoEm = registradoEm))
        }
        return cliente.corpoOuErro<ResultadoRegistroDto>(resposta).also { _versaoPresenca.value++ }
    }

    /**
     * `POST /rest/v1/rpc/validar_codigo_checkin` (0.2.68): o profissional digita os 6 dígitos que a casa mostra.
     * Só a distância sai, nunca a coordenada; `distancia_m` é obrigatório e aceita nulo (nulo recusa
     * `422 sem_localizacao` no servidor). Devolve [Result] e **nunca repete sozinho**: a tentativa errada fica
     * gravada no servidor, e repetir contaria outra e anteciparia o bloqueio (0.2.69). Erros esperados:
     * `422 codigo_invalido`, `409 codigo_bloqueado` (`temporario` ou `encerrado`), `422 fora_do_raio`,
     * `422 sem_localizacao`, `409 checkin_ja_confirmado`, `409 checkin_pendente`, `422 fora_da_janela`,
     * `403 sem_permissao` (`recurso_desligado`, `conta_suspensa`), `404 nao_encontrado`.
     */
    suspend fun validarCodigoCheckin(turnoId: String, codigo: String, distanciaMetros: Int?): Result<ResultadoRegistroDto> =
        try {
            val resposta = cliente.http.post(cliente.urlRpc("validar_codigo_checkin")) {
                contentType(ContentType.Application.Json)
                setBody(ValidarCodigoCheckinDto(turnoId = turnoId, codigo = codigo, distanciaM = distanciaMetros))
            }
            Result.success(cliente.corpoOuErro<ResultadoRegistroDto>(resposta))
        } catch (erro: CancellationException) {
            throw erro
        } catch (erro: Exception) {
            Result.failure(erro)
        }

    /**
     * `POST /rest/v1/rpc/confirmar_checkin_manual` (RF13/RF20/RN22/UC07): um toque da casa, e só então o
     * check-in manual conta como presença. Devolve [Result]: qualquer falha (recusa do servidor, sem rede,
     * corpo que não é JSON) vira `Result.failure`, e só o cancelamento da corrotina propaga. Erros
     * esperados: `409 checkin_pendente` (o profissional ainda não fez o check-in),
     * `409 checkin_ja_confirmado` (geolocalizado, ou já confirmado pela casa ou pelo código),
     * `404 nao_encontrado`, `403 sem_permissao`.
     */
    suspend fun confirmarCheckinManual(turnoId: String): Result<ResultadoRegistroDto> =
        try {
            val resposta = cliente.http.post(cliente.urlRpc("confirmar_checkin_manual")) {
                contentType(ContentType.Application.Json)
                setBody(ConfirmarCheckinManualDto(turnoId = turnoId))
            }
            Result.success(cliente.corpoOuErro<ResultadoRegistroDto>(resposta))
        } catch (erro: CancellationException) {
            throw erro
        } catch (erro: Exception) {
            Result.failure(erro)
        }

    /**
     * `POST /rest/v1/rpc/gerar_codigo_checkin` (0.2.68): a casa gera ou revê o código de chegada do turno.
     * Dentro da validade devolve o mesmo código; vencido, um novo. Devolve [Result] como
     * [confirmarCheckinManual]: toda falha vira `Result.failure` e só o cancelamento da corrotina propaga.
     * Não está entre as leituras que se repetem sozinhas, porque é POST. Erros esperados: `403 sem_permissao`
     * (quem não é da casa; também `recurso_desligado` e `conta_suspensa` em `details`), `401 nao_autenticado`,
     * `404 nao_encontrado`, `409 checkin_pendente` (sem check-in, a mais de 50 m ou há mais de 15 min),
     * `409 checkin_ja_confirmado`, `409 codigo_bloqueado` (`encerrado`), `422 fora_da_janela`.
     */
    suspend fun gerarCodigoCheckin(turnoId: String): Result<CodigoDeCheckinDto> =
        try {
            val resposta = cliente.http.post(cliente.urlRpc("gerar_codigo_checkin")) {
                contentType(ContentType.Application.Json)
                setBody(GerarCodigoCheckinDto(turnoId = turnoId))
            }
            Result.success(cliente.corpoOuErro<CodigoDeCheckinDto>(resposta))
        } catch (erro: CancellationException) {
            throw erro
        } catch (erro: Exception) {
            Result.failure(erro)
        }

    /**
     * `GET /rest/v1/rpc/meus_turnos?estabelecimento_id=...`: os turnos **da casa**, para quem é membro dela. Conta de contratante
     * **sem** `estabelecimento_id` recebe lista vazia (contrato), então a tela do contratante tem de usar este método, não
     * [listarMeusTurnos]. Não membro: `403 sem_permissao`.
     */
    suspend fun listarMeusTurnosDaCasa(estabelecimentoId: String): List<TurnoDto> {
        val resposta = cliente.http.get(cliente.urlRpc("meus_turnos")) {
            parameter("estabelecimento_id", estabelecimentoId)
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * `POST /rest/v1/rpc/avaliar`. Avaliação binária ("Você trabalharia nesse local de novo?",
     * RN07) — nunca nota de 1 a 5. Reenviar a mesma resposta devolve a avaliação já gravada;
     * resposta diferente é conflito. Erros esperados: `422 avaliacao_indisponivel`
     * (`antes_do_fim`, `sem_presenca_verificada`), `409 avaliacao_ja_registrada`,
     * `403 sem_permissao`.
     */
    suspend fun avaliarTurno(turnoId: String, resposta: Boolean): AvaliacaoDto {
        val respostaHttp = cliente.http.post(cliente.urlRpc("avaliar")) {
            contentType(ContentType.Application.Json)
            setBody(AvaliarDto(turnoId = turnoId, resposta = resposta))
        }
        return cliente.corpoOuErro(respostaHttp)
    }

    /**
     * Cancela uma posição confirmada com motivo (RN12). O backend é a fonte de verdade para
     * `falta` e reabertura; `409 posicao_nao_cancelavel` e recusas `422` preservam seus códigos
     * em [ErroDaApi].
     */
    suspend fun cancelarPosicao(posicaoId: String, motivo: String): ResultadoCancelamento {
        val resposta = cliente.http.post(cliente.urlRpc("cancelar_posicao")) {
            contentType(ContentType.Application.Json)
            setBody(CancelarPosicaoDto(posicaoId = posicaoId, motivo = motivo))
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * `POST /rest/v1/rpc/abrir_suporte` (RF12/RF23/RN15, UC14). Abre o chamado de ocorrência do
     * turno e devolve o `Protocolo` — o relato de texto livre e a foto nunca sobem por aqui,
     * só a `categoria` normativa; o restante segue por e-mail do aparelho, fora deste serviço.
     * Idempotente pela `chave`: reenviar com a mesma chave devolve o mesmo protocolo. Erros
     * esperados: `422 campo_obrigatorio`/`campo_invalido`, `404 nao_encontrado`,
     * `403 sem_permissao` (conta suspensa), `429 limite_excedido`.
     */
    suspend fun abrirSuporte(turnoId: String, categoria: String, chave: String): ProtocoloDto {
        val resposta = cliente.http.post(cliente.urlRpc("abrir_suporte")) {
            contentType(ContentType.Application.Json)
            setBody(AbrirSuporteDto(turnoId = turnoId, categoria = categoria, chave = chave))
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * `POST /rest/v1/rpc/avisar_a_caminho` (US14, RF12): o "Estou a caminho" do profissional confirmado no turno.
     * Não muda presença nem substitui o check-in; a casa vê o sinal no painel. Vale de 3 horas antes do início
     * até 15 minutos depois. Idempotente: repetir devolve o mesmo `a_caminho_em`. Erros esperados:
     * `422 a_caminho_fora_da_janela`, `403 sem_permissao` (quem não é o profissional do turno; conta suspensa
     * vem com `details: conta_suspensa`), `422 campo_obrigatorio` (`details: turno_id`), `401 nao_autenticado`.
     */
    suspend fun avisarACaminho(turnoId: String): ResultadoACaminhoDto {
        val resposta = cliente.http.post(cliente.urlRpc("avisar_a_caminho")) {
            contentType(ContentType.Application.Json)
            setBody(AvisarACaminhoDto(turnoId = turnoId))
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * `POST /rest/v1/rpc/reabrir_por_atraso` (RF13, D06): a casa reabre a posição de quem não chegou, a partir de
     * 15 minutos do início sem check-in. Marca falta do profissional e abre uma posição nova (`nova_posicao_id`);
     * `reaberta = false` quando o turno ficou descoberto. Na vaga de chamada direta reabre sem despacho nem aviso
     * (0.2.55). Não é idempotente e nunca se repete sozinha. Erros esperados: `422 reabertura_antes_da_tolerancia`,
     * `409 posicao_nao_cancelavel` (`details: checkin_registrado` quando o check-in já foi feito),
     * `403 sem_permissao` (quem não é da casa), `422 campo_obrigatorio` (`details: posicao_id`), `401 nao_autenticado`.
     */
    suspend fun reabrirPorAtraso(posicaoId: String): ResultadoCancelamento {
        val resposta = cliente.http.post(cliente.urlRpc("reabrir_por_atraso")) {
            contentType(ContentType.Application.Json)
            setBody(ReabrirPorAtrasoDto(posicaoId = posicaoId))
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * `POST /functions/v1/exportar-turnos` (RF22, RN09, RN17, UC13): exporta os turnos do período em CSV ou PDF.
     * Devolve [ResultadoExportacaoTurnos.SemTurnos] para `204` (sem gerar arquivo vazio). Em `200`, valida que o
     * `Content-Type` corresponde ao formato pedido e que o corpo não está vazio; caso contrário lança [ErroDaApi]
     * com [CodigoErroAPI.RESPOSTA_INVALIDA]. Erros HTTP não 2xx viram [ErroDaApi] via [ClienteSupabase.erroDaResposta].
     */
    suspend fun exportarTurnos(
        de: String? = null,
        ate: String? = null,
        formato: String,
        estabelecimentoId: String? = null,
    ): ResultadoExportacaoTurnos {
        val resposta = cliente.http.post(cliente.urlFunction("exportar-turnos")) {
            contentType(ContentType.Application.Json)
            setBody(
                ExportarTurnosRequestDto(
                    de = de,
                    ate = ate,
                    formato = formato,
                    estabelecimentoId = estabelecimentoId,
                ),
            )
        }
        if (resposta.status == HttpStatusCode.NoContent) {
            return ResultadoExportacaoTurnos.SemTurnos
        }
        if (!resposta.status.isSuccess()) {
            throw cliente.erroDaResposta(resposta)
        }
        val esperado = when (formato) {
            "pdf" -> "application/pdf"
            "csv" -> "text/csv"
            else -> throw ErroDaApi(CodigoErroAPI.CAMPO_INVALIDO, "campo_invalido", "formato", "Formato de exportação inválido.")
        }
        val tipoRecebido = resposta.headers[HttpHeaders.ContentType]
            ?.substringBefore(";")
            ?.trim()
            ?.lowercase()
        val bytes = resposta.body<ByteArray>()
        if (tipoRecebido != esperado || bytes.isEmpty()) {
            throw ErroDaApi(
                codigo = CodigoErroAPI.RESPOSTA_INVALIDA,
                codigoOriginal = "arquivo_inesperado",
                detalhes = tipoRecebido,
                mensagemCrua = "Resposta inesperada ao exportar turnos.",
            )
        }
        return ResultadoExportacaoTurnos.Arquivo(bytes)
    }
}
