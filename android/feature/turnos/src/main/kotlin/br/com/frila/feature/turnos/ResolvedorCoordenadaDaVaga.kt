package br.com.frila.feature.turnos

import br.com.frila.core.dominio.modelo.Coordenada
import br.com.frila.core.localizacao.GeocodificadorDfOffline
import br.com.frila.core.rede.TurnoDto
import java.text.Normalizer

/** Coordenada aproximada do estabelecimento, com o rótulo legível usado na mensagem do alerta. */
data class CoordenadaResolvida(val coordenada: Coordenada, val rotulo: String)

/**
 * Resolve a coordenada do estabelecimento de um turno (RN06, cartões Uu04zAt4 e 72/cR7Oklyu).
 *
 * Quando `TurnoDto.vaga.ponto` é fornecido pelo backend (Cartão 72), a coordenada exata é usada
 * diretamente com prioridade máxima, e o rótulo é o próprio endereço `vaga.local`.
 * Quando `vaga.ponto` for nulo, infere uma coordenada aproximada via geocodificação offline por
 * texto ([GeocodificadorDfOffline]).
 *
 * MEDIDO (Shisui, PR #598, bloqueante): usar só [GeocodificadorDfOffline.casarRegiaoAdministrativa]
 * resolve para o centroide da Região Administrativa inteira — 11 de 22 `POLOS_URBANOS` ficam a
 * mais de 500m desse centroide (ex.: Asa Norte a 3.776m, Asa Sul a 4.171m do centroide "Plano
 * Piloto"), fazendo o alerta de 500m disparar longe do estabelecimento real. Por isso o texto
 * primeiro tenta casar com [GeocodificadorDfOffline.POLOS_URBANOS] (granularidade de bairro/polo),
 * caindo para o centroide da RA só quando nenhum polo é identificável no texto — precisão ainda
 * de "alguns km" nesse caso de fallback (DEDUZIDO: permanece sem solução completa, pois o
 * contrato não traz coordenada alguma; o rótulo retornado reflete essa precisão real, para a
 * notificação nunca prometer mais do que o app sabe).
 */
object ResolvedorCoordenadaDaVaga {

    fun resolver(turno: TurnoDto): CoordenadaResolvida? {
        val vaga = turno.vaga
        vaga.ponto?.let { return CoordenadaResolvida(Coordenada(it.latitude, it.longitude), vaga.local) }

        poloDoTexto(vaga.local)?.let { return CoordenadaResolvida(it.centroide, it.nomeExibicao) }

        val nomeDaRegiao = GeocodificadorDfOffline.casarRegiaoAdministrativa(vaga.local) ?: vaga.regiaoAdministrativa
        // O servidor chama de "SCIA" a região que o app mostra como "SCIA / Estrutural": sem o mesmo nome, vale o apelido.
        val regioes = GeocodificadorDfOffline.REGIOES_ADMINISTRATIVAS
        val regiao = regioes.firstOrNull { it.nome == nomeDaRegiao }
            ?: GeocodificadorDfOffline.casarRegiaoAdministrativa(nomeDaRegiao)?.let { nome -> regioes.firstOrNull { it.nome == nome } }
            ?: return null
        return CoordenadaResolvida(regiao.centroide, regiao.nome)
    }

    /**
     * Casa [texto] contra o nome de exibição de cada polo urbano, com fronteira de palavra (evita
     * que "Sul" dentro de outra palavra qualquer dispare um falso positivo). Prioriza o nome mais
     * longo quando mais de um casa, para "Taguatinga Centro" vencer sobre um casamento parcial.
     */
    private fun poloDoTexto(texto: String): GeocodificadorDfOffline.PoloUrbano? {
        val normalizado = normalizar(texto)
        return GeocodificadorDfOffline.POLOS_URBANOS
            .sortedByDescending { it.nomeExibicao.length }
            .firstOrNull { polo ->
                Regex("""\b${Regex.escape(normalizar(polo.nomeExibicao))}\b""").containsMatchIn(normalizado)
            }
    }

    private fun normalizar(texto: String): String {
        val semAcento = Normalizer.normalize(texto, Normalizer.Form.NFD)
        return Regex("\\p{InCombiningDiacriticalMarks}+").replace(semAcento, "").lowercase()
    }
}
