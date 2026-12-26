/**
 * O servidor devolve o que já gravou a quem repete a chave, sem olhar o resto do pedido. Por isso a chave que vai é a do
 * formulário junto com o que será gravado: conteúdo igual, a mesma (não duplica); mudou algo, outra.
 */
export async function chaveDerivada(...partes: string[]): Promise<string> {
  const resumo = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(partes.join("|"))));
  // UUID versão 8: 128 bits do resumo, com a versão e a variante nos lugares do formato.
  const bytes = Array.from(resumo.slice(0, 16), (byte, i) => (i === 6 ? (byte & 0x0f) | 0x80 : i === 8 ? (byte & 0x3f) | 0x80 : byte));
  const hex = bytes.map((byte) => byte.toString(16).padStart(2, "0")).join("");
  return [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join("-");
}

/** O pedido com a chave do conteúdo dele. `fora`: o que vai no pedido e não é gravado. */
export async function comChaveDoConteudo<Pedido extends { chave: string }>(pedido: Pedido, ...fora: string[]): Promise<Pedido> {
  const ignorados = new Set(["chave", ...fora]);
  const gravado = Object.fromEntries(Object.entries(pedido).filter(([campo]) => !ignorados.has(campo)));
  return { ...pedido, chave: await chaveDerivada(pedido.chave.toLowerCase(), JSON.stringify(gravado)) };
}
