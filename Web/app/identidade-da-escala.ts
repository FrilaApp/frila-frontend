/** A escala, na mesma conta de `identidade-do-envio.ts`. */
import { escrever, texto } from "./identidade-do-envio";
import { lerFormularioDaEscala, valoresDaEscala } from "./servidor/contratante/escala";

export function identidadeDaEscala(formulario: FormData): string {
  const digitado = valoresDaEscala(formulario);
  const lido = lerFormularioDaEscala(digitado);
  return escrever(["escala", texto(formulario, "casa"), lido.ok ? [lido.evento, lido.itens] : digitado]);
}
