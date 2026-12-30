/**
 * Todo texto de `app/textos`, o do catálogo comum e o dos módulos que ficam fora dele. Junta sozinho: módulo novo entra nas
 * varreduras sem ninguém lembrar dele.
 */
export const modulosDeTexto = import.meta.glob<Record<string, unknown>>("../app/textos/*.ts", { eager: true });

export function folhas(no: unknown, caminho: string[] = []): Array<[string, unknown]> {
  if (typeof no === "object" && no !== null) {
    return Object.entries(no).flatMap(([chave, valor]) => folhas(valor, [...caminho, chave]));
  }
  return [[caminho.join("."), no]];
}

/** Cada folha de cada módulo, com o nome do arquivo na chave. */
export const catalogoInteiro = () => folhas(Object.fromEntries(Object.entries(modulosDeTexto).map(([arquivo, modulo]) => [arquivo.replace(/^.*\/|\.ts$/g, ""), modulo])));
