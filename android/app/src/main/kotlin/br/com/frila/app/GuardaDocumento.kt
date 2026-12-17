package br.com.frila.app

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.regra.instanteDoServidor
import br.com.frila.core.rede.AcaoPendente
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.TipoAcaoPendente
import br.com.frila.core.rede.TurnoDto
import br.com.frila.core.rede.UsuarioDto
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

data class DecisaoDocumento(val destino: String? = null, val reavaliarEmMs: Long? = null)

/** Mesmo intervalo das ações de presença: check-in até fim; check-out até fim + 60 min. */
internal fun turnoAdiaDocumento(turno: TurnoDto, agora: Instant): Boolean {
    if (turno.estado == "cancelada" || turno.checkoutEm != null) return false
    val inicio = runCatching { instanteDoServidor(turno.vaga.inicioEm) }.getOrNull() ?: return false
    val fim = runCatching { instanteDoServidor(turno.vaga.fimEm) }.getOrNull() ?: return false
    return if (turno.checkinEm != null) agora <= fim.plusSeconds(3600)
        else turno.estado == "confirmada" && agora >= inicio.minusSeconds(3600) && agora <= fim
}

/** Só lê; nunca limpa ou reenvia a fila. O sincronizador da Application funciona independentemente da navegação. */
class GuardaDocumento(
    private val buscarConta: suspend () -> UsuarioDto,
    private val buscarTurnos: suspend () -> List<TurnoDto>,
    private val pendentes: () -> List<AcaoPendente>,
    private val contaAtual: () -> String?,
    private val agora: () -> Instant = Instant::now,
) {
    private var ultimaConta: UsuarioDto? = null

    /** Último estado conhecido desta conta sem pendência: a rota aparece na hora e a conferência segue em segundo plano. */
    fun liberaDeImediato(identidade: String?): Boolean = ultimaConta?.let {
        it.id == identidade && it.faltaDocumento != true && it.estado != "suspensa"
    } ?: false

    suspend fun avaliar(rota: String, turnoId: String? = null): DecisaoDocumento {
        if (dispensa(rota)) return DecisaoDocumento()
        val identidade = contaAtual() ?: return DecisaoDocumento().also { ultimaConta = null }
        if (ultimaConta?.id != identidade) ultimaConta = null
        val conta = try {
            withTimeout(8_000) { buscarConta() }.takeIf { it.id == identidade }?.also { ultimaConta = it }
        } catch (erro: Exception) {
            if (erro is CancellationException && erro !is TimeoutCancellationException) throw erro
            ultimaConta
        } ?: return DecisaoDocumento()
        if (contaAtual() != identidade) return DecisaoDocumento()
        if (conta.estado == "suspensa") return DecisaoDocumento(Rotas.contaSuspensa())
        if (conta.faltaDocumento != true) return DecisaoDocumento()
        if (conta.perfil != "profissional") return cobrar(rota)

        val turnos = try { withTimeout(8_000) { buscarTurnos() } } catch (erro: Exception) {
            if (erro is CancellationException && erro !is TimeoutCancellationException) throw erro
            if (erro is ErroDaApi && erro.codigo == CodigoErroAPI.SEM_PERMISSAO && erro.detalhes == "conta_suspensa") {
                return DecisaoDocumento(Rotas.contaSuspensa())
            }
            null
        }
        if (contaAtual() != identidade) return DecisaoDocumento()
        val instante = agora()
        val ativos = turnos.orEmpty().filter { turnoAdiaDocumento(it, instante) }
        val idsAtivos = ativos.map { it.id }.toSet()
        val filaDaConta = pendentes().filter {
            it.contaId == identidade && it.tipo in setOf(TipoAcaoPendente.CHECKIN, TipoAcaoPendente.CHECKOUT)
        }
        val idsPresenca = idsAtivos + filaDaConta.mapNotNull { it.turnoId }
        if (turnos == null || idsPresenca.isNotEmpty()) {
            val permitido = rota == Rotas.MEUS_TURNOS ||
                (rota == Rotas.TURNO_AVISO && (turnos == null || turnoId in idsPresenca)) ||
                (rota == Rotas.OCORRENCIA && turnoId in idsPresenca)
            // Reavalia também quando o prazo expira sem navegação. Mudança de fila/checkout dispara antes.
            val proximaJanela = ativos.minOfOrNull {
                val limite = instanteDoServidor(it.vaga.fimEm).plusSeconds(if (it.checkinEm == null) 0 else 3600)
                java.time.Duration.between(instante, limite).toMillis().coerceAtLeast(0) + 1
            }
            val espera = if (turnos == null || filaDaConta.isNotEmpty()) minOf(proximaJanela ?: 30_000, 30_000) else proximaJanela
            return DecisaoDocumento(if (permitido) null else Rotas.MEUS_TURNOS, espera)
        }
        return cobrar(rota)
    }

    /** Já na tela do documento não há para onde navegar: ela se reavalia, para soltar quem entra na janela de presença. */
    private fun cobrar(rota: String) =
        if (rota == Rotas.DOCUMENTO) DecisaoDocumento(reavaliarEmMs = 30_000) else DecisaoDocumento(Rotas.DOCUMENTO)

    companion object {
        fun dispensa(rota: String?): Boolean = rota == null || rota in GuardaBiometrico.ROTAS_SEM_GATE ||
            rota in setOf(Rotas.ABERTURA, Rotas.CADASTRO, Rotas.EXCLUSAO_DE_CONTA,
                Rotas.CONTA_SUSPENSA, Rotas.PERFIL, Rotas.DEFINIR_SENHA, Rotas.ATUALIZACAO_OBRIGATORIA)
    }
}
