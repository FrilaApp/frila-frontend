/**
 * A denúncia de quem não tem conta não depende de sessão, e senha ou documento pendente não podem barrar o aviso: ela sai
 * antes de a sessão ser resolvida, sem ler, renovar ou apagar cookie, e os contextos ficam como os de quem não entrou.
 * Vale no HTML e no `.data`, com ou sem a barra no fim, e com as maiúsculas que vierem (o roteador aceita).
 */
import { BASE } from "./porteiro";

export function paginaForaDaSessao(request: Request): boolean {
  const caminho = new URL(request.url).pathname.toLowerCase().replace(/(\/_)?\.data$/, "").replace(/\/+$/, "");
  return caminho === `${BASE}/denunciar-imagem-intima`;
}
