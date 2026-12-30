/** O ponto base salvo, dito por uma Região. */
import { centroDaRegiao, type Coordenada } from "./cadastro-centros";

export type DescricaoDoPonto = { tipo: "centro" | "perto"; regiao: string } | { tipo: "outro" };

/** Um ponto a mais disto de todo centro (cerca de 30 km) não é dito por Região nenhuma. */
const LONGE_EM_GRAUS = 0.3;

export function descricaoDoPonto(ponto: Coordenada, regioes: ReadonlyArray<{ id: number; nome: string }>): DescricaoDoPonto {
  let perto: { nome: string; distancia: number } | null = null;
  for (const { id, nome } of regioes) {
    const centro = centroDaRegiao(id);
    if (!centro) continue;
    const latitude = ponto.latitude - centro.latitude;
    const longitude = (ponto.longitude - centro.longitude) * Math.cos((centro.latitude * Math.PI) / 180);
    const distancia = Math.hypot(latitude, longitude);
    if (!perto || distancia < perto.distancia) perto = { nome, distancia };
  }
  if (!perto || perto.distancia > LONGE_EM_GRAUS) return { tipo: "outro" };
  return { tipo: perto.distancia < 0.0001 ? "centro" : "perto", regiao: perto.nome };
}
