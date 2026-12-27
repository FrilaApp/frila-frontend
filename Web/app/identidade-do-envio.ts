/**
 * Uma conta só para "é o mesmo pedido?". Daqui saem a chave que vai ao servidor e o aviso da tela: o pedido como o
 * validador o monta, com o contexto. Vale no servidor e no navegador.
 */
export const texto = (formulario: FormData, campo: string) => String(formulario.get(campo) ?? "").trim();
/** O envio troca a quebra de linha por CRLF, e o `FormData` lido na tela, não. */
export const escrever = (partes: unknown[]) => JSON.stringify(partes, (_, v: unknown) => (typeof v === "string" ? v.replace(/\r\n/g, "\n") : v));

export const identidadeDoSuporte = (turnoId: string, formulario: FormData): string => escrever(["suporte", turnoId.toLowerCase(), String(formulario.get("categoria") ?? "")]);

/** Os envios sem resposta que o formulário carrega (campo `incertas`). Sem JavaScript, é assim que eles sobrevivem. */
export function incertasDoFormulario(formulario: FormData, maximo = 5): string[] {
  try {
    const lista: unknown = JSON.parse(String(formulario.get("incertas") ?? "[]"));
    return Array.isArray(lista) ? lista.filter((item): item is string => typeof item === "string").slice(-maximo) : [];
  } catch {
    return [];
  }
}
