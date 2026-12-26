/**
 * O link do alerta leva à entrada do Frila com volta para a área: só este endereço, e só com a área ligada. Fora do
 * módulo de `volta-para-bloquear.ts`, que vai ao navegador.
 */
import { areaDaEquipeLigada } from "../deste-ambiente";

export function voltaParaArea(request: Request): string | null {
  return new URL(request.url).searchParams.get("volta") === "/equipe" && areaDaEquipeLigada() ? "/equipe" : null;
}
