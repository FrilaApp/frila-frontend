/**
 * A sessão acabou depois da denúncia e antes do bloqueio: a entrada devolve a pessoa à tela que só bloqueia aquela casa
 * ou aquele profissional. No endereço vão só os ids que ele já tinha; nunca o relato, nem o protocolo.
 */
export function enderecoDeBloquear(tela: "/denunciar" | "/casa/denunciar", alvo: string, casa: string | null = null): string {
  return `${tela}?alvo=${alvo}${casa ? `&casa=${casa}` : ""}&so=bloquear`;
}

const ID = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
const TELA_DE_BLOQUEAR = new RegExp(`^/(?:casa/)?denunciar\\?alvo=${ID}(?:&casa=${ID})?&so=bloquear$`, "i");

/** Mais fechado que o `caminhoDeVolta` da casa: só a tela de bloquear, inteira. Qualquer outro pedido vira `null`, e a entrada leva ao início. */
export function voltaDepoisDeEntrar(request: Request): string | null {
  const pedido = new URL(request.url).searchParams.get("volta") ?? "";
  return TELA_DE_BLOQUEAR.test(pedido) ? pedido : null;
}

export const entrarEVoltar = (volta: string | null | undefined) => (volta ? `/entrar?volta=${encodeURIComponent(volta)}` : "/entrar");
