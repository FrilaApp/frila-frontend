/**
 * O envio que caiu, guardado junto da marca de dúvida que o representa (`pwa/sem-internet.tsx` guarda,
 * `useUltimoEnvio` lê). Numa queda na hora, a tela não chega a desenhar o envio no ar, e não o saberia de outro jeito.
 * Só as rotas que leem o envio o pedem (`camposDaQueda` no `handle`), e só os campos que leem ficam: senha, documento
 * e o resto do formulário não são guardados.
 */
export const envioQueCaiu = new WeakMap<object, FormData>();

/** Os campos que a tela lê do envio: os nomes, ou uma função que diz se o campo entra. */
export type CamposDaQueda = readonly string[] | ((nome: string) => boolean);

export function soOsCampos(envio: FormData, campos: CamposDaQueda): FormData {
  const fica = typeof campos === "function" ? campos : (nome: string) => campos.includes(nome);
  const guardado = new FormData();
  for (const [nome, valor] of envio) if (fica(nome)) guardado.append(nome, valor);
  return guardado;
}
