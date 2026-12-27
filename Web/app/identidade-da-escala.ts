/** A escala, na mesma conta de `identidade-do-envio.ts`. */
import { escrever, texto } from "./identidade-do-envio";
import { lerFormularioDaEscala, valoresDaEscala } from "./servidor/contratante/escala";

/** O que `identidadeDaEscala` e a tela leem do formulário: o evento e os campos de cada vaga. */
export const campoDaEscala = (nome: string) => ["casa", "intencao", "itens", "nome", "data"].includes(nome) || nome.startsWith("vagas.");

export function identidadeDaEscala(formulario: FormData): string {
  const digitado = valoresDaEscala(formulario);
  const lido = lerFormularioDaEscala(digitado);
  return escrever(["escala", texto(formulario, "casa"), lido.ok ? [lido.evento, lido.itens] : digitado]);
}
