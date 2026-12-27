package br.com.frila.core.rede

import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.http.contentType
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Denúncia, bloqueio e equipe de confiança: listar, remover e sair (RF26/RF18/RN16/RN13, UC17/UC11). */
class ServicoConfianca(private val provedorDeCliente: () -> ClienteSupabase) {
    constructor(cliente: ClienteSupabase) : this({ cliente })

    /** Lido a cada chamada: após `GestorClienteKtor.recriar()` o cliente anterior está fechado. */
    private val cliente: ClienteSupabase get() = provedorDeCliente()

    /**
     * `POST /rest/v1/rpc/denunciar`. Idempotente pela `chave`. Erros esperados: `422 campo_obrigatorio`
     * e `422 campo_invalido` (o campo em `details`, inclusive `chamada_id` inexistente ou de
     * terceiros), `404 nao_encontrado`, `403 conta_suspensa`.
     */
    suspend fun denunciar(denuncia: DenunciarDto): ProtocoloDto {
        val resposta = cliente.http.post(cliente.urlRpc("denunciar")) {
            contentType(ContentType.Application.Json)
            setBody(denuncia)
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * `POST /rest/v1/rpc/bloquear`. Imediato e idempotente; vale nos dois sentidos e, quando uma
     * das partes é membro de estabelecimento, para o estabelecimento inteiro. Erros esperados:
     * `422 campo_invalido` (`details`: `alvo_tipo`, `alvo_id` ou tentativa de bloquear a si mesmo),
     * `404 nao_encontrado`, `403 conta_suspensa`.
     */
    suspend fun bloquear(alvoTipo: String, alvoId: String): BloqueioDto {
        val resposta = cliente.http.post(cliente.urlRpc("bloquear")) {
            contentType(ContentType.Application.Json)
            setBody(BloquearDto(alvoTipo = alvoTipo, alvoId = alvoId))
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * [bloquear] de quem viu a frase da regra na tela: vai também `regra_do_bloqueio`, a versão da frase mostrada. O aceite nunca
     * impede o bloqueio: num servidor sem o parâmetro (`404 PGRST202`), o pedido se repete uma vez sem ele.
     */
    suspend fun bloquearComRegra(alvoTipo: String, alvoId: String, regraDoBloqueio: String): BloqueioDto {
        val resposta = cliente.http.post(cliente.urlRpc("bloquear")) {
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    put("alvo_tipo", alvoTipo)
                    put("alvo_id", alvoId)
                    put("regra_do_bloqueio", regraDoBloqueio)
                },
            )
        }
        if (resposta.status.isSuccess()) return cliente.corpoOuErro(resposta)
        val erro = cliente.erroDaResposta(resposta)
        if (resposta.status == HttpStatusCode.NotFound && erro.codigoOriginal == "PGRST202") return bloquear(alvoTipo, alvoId)
        throw erro
    }

    /**
     * `POST /rest/v1/rpc/equipe_de_confianca`: os profissionais da equipe da casa, como `PerfilPublico`.
     * Lista vazia é resposta legítima. Só membro do estabelecimento lê: quem não é recebe
     * `403 sem_permissao`.
     */
    suspend fun equipeDeConfianca(estabelecimentoId: String): List<PerfilPublicoDto> {
        val resposta = cliente.http.post(cliente.urlRpc("equipe_de_confianca")) {
            contentType(ContentType.Application.Json)
            setBody(EstabelecimentoParametrosDto(estabelecimentoId = estabelecimentoId))
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * `POST /rest/v1/rpc/remover_da_equipe`. Idempotente, sem penalidade nem aviso ao profissional
     * (RN16); devolve o par removido. Só o administrador remove: `403 sem_permissao`; conta
     * suspensa recebe `403` com `details: conta_suspensa`.
     */
    suspend fun removerDaEquipe(estabelecimentoId: String, profissionalId: String): MembroDaEquipeDto {
        val resposta = cliente.http.post(cliente.urlRpc("remover_da_equipe")) {
            contentType(ContentType.Application.Json)
            setBody(MembroDaEquipeDto(estabelecimentoId = estabelecimentoId, profissionalId = profissionalId))
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * `POST /rest/v1/rpc/sair_da_equipe` (0.2.72). O profissional sai por vontade própria da
     * equipe de confiança de um estabelecimento, sem penalidade nem aviso a ele. Erros esperados:
     * `403 sem_permissao` (chamador não é profissional), `422 campo_invalido` (`details:
     * estabelecimento_id`, quando não faz parte da equipe daquela casa).
     */
    suspend fun sairDaEquipe(estabelecimentoId: String) {
        val resposta = cliente.http.post(cliente.urlRpc("sair_da_equipe")) {
            contentType(ContentType.Application.Json)
            setBody(SairDaEquipeDto(estabelecimentoId = estabelecimentoId))
        }
        cliente.corpoOuErro<Unit>(resposta)
    }

    /**
     * `POST /rest/v1/rpc/incluir_na_equipe` (RF18, UC11). Idempotente; devolve o par incluído. Só o administrador
     * inclui, e só quem já cumpriu um turno com presença verificada na casa. Erros esperados: `403 sem_permissao`
     * (`details`: `sem_turno_cumprido` ou `conta_suspensa`; sem `details` para quem não é administrador),
     * `404 nao_encontrado` (profissional ou casa inexistente, ou bloqueio), `422 campo_obrigatorio`.
     */
    suspend fun incluirNaEquipe(estabelecimentoId: String, profissionalId: String): MembroDaEquipeDto {
        val resposta = cliente.http.post(cliente.urlRpc("incluir_na_equipe")) {
            contentType(ContentType.Application.Json)
            setBody(MembroDaEquipeDto(estabelecimentoId = estabelecimentoId, profissionalId = profissionalId))
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * `listar_bloqueios` (decisão A8, RF26): os bloqueios que o chamador criou, do mais recente para o mais antigo,
     * com o par que [desbloquear] recebe. Lista vazia é resposta legítima. Vai em POST com corpo vazio, como no iOS.
     * Erros esperados: `403 sem_permissao` (`details: conta_suspensa`), `401 nao_autenticado`.
     */
    suspend fun listarBloqueios(): List<ItemBloqueioDto> {
        val resposta = cliente.http.post(cliente.urlRpc("listar_bloqueios")) {
            contentType(ContentType.Application.Json)
            setBody(JsonObject(emptyMap()))
        }
        return cliente.corpoOuErro(resposta)
    }

    /**
     * `POST /rest/v1/rpc/desbloquear` (decisão A8, RF26). Imediato e idempotente: desbloquear quem já não está
     * bloqueado devolve `200`. Membro de estabelecimento desfaz para a casa inteira. Erros esperados:
     * `422 campo_obrigatorio` e `422 campo_invalido` (`details`: `alvo_tipo` ou `alvo_id`), `404 nao_encontrado`,
     * `403 sem_permissao` (`details: conta_suspensa`).
     */
    suspend fun desbloquear(alvoTipo: String, alvoId: String): BloqueioDto {
        val resposta = cliente.http.post(cliente.urlRpc("desbloquear")) {
            contentType(ContentType.Application.Json)
            setBody(DesbloquearDto(alvoTipo = alvoTipo, alvoId = alvoId))
        }
        return cliente.corpoOuErro(resposta)
    }
}
