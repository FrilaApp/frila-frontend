/**
 * O link do alerta leva à entrada do Frila com volta para a área: só este endereço. Não depende da chave de ambiente,
 * para a entrada responder igual com a área ligada ou desligada; quem não pode vê-la cai no 404 ao chegar lá. Fora do
 * módulo de `volta-para-bloquear.ts`, que vai ao navegador.
 */
export function voltaParaArea(request: Request): string | null {
  return new URL(request.url).searchParams.get("volta") === "/equipe" ? "/equipe" : null;
}
