/** A vaga, na mesma conta de `identidade-do-envio.ts`. Um módulo por tela: cada uma só carrega o seu validador. */
import { escrever, texto } from "./identidade-do-envio";
import { CAMPOS_DA_VAGA, lerFormularioDaVaga, valoresDoFormulario } from "./servidor/contratante/publicar-vaga";

/** O que `identidadeDaVaga` lê do formulário. */
export const CAMPOS_DA_IDENTIDADE_DA_VAGA: readonly string[] = ["casa", ...CAMPOS_DA_VAGA, "inclui_refeicao", "inclui_transporte", "exige_material_proprio"];

// O que o validador não consegue montar não vai ao servidor: ali vale o que foi digitado.
export function identidadeDaVaga(formulario: FormData): string {
  const digitado = valoresDoFormulario(formulario);
  const lido = lerFormularioDaVaga(digitado);
  return escrever(["vaga", texto(formulario, "casa"), lido.ok ? lido.vaga : digitado]);
}
