/** A marca do que o formulário leu: muda com qualquer mudança no serviço, mostrada ou não. */
export async function marcaDe(valor: unknown): Promise<string> {
  const ordenado = JSON.stringify(valor, (_chave, item) => (item && typeof item === "object" && !Array.isArray(item) ? Object.fromEntries(Object.entries(item as object).sort()) : (item as unknown)));
  const resumo = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(ordenado));
  return [...new Uint8Array(resumo).slice(0, 16)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}
