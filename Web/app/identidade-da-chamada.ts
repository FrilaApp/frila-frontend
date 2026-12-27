/** A chamada direta, na mesma conta de `identidade-do-envio.ts`: o pedido como o validador o monta, e para quem vai. */
import { escrever, texto } from "./identidade-do-envio";
import { lerTermos, termosDoFormulario } from "./servidor/contratante/chamar";

/** Cabe quem foi chamado sem resposta em várias buscas: perder o primeiro seria deixar chamar de novo sem aviso. */
export const MAXIMO_DE_CHAMADAS_EM_DUVIDA = 40;

/** O que `identidadeDaChamada` e a busca leem do formulário. */
export const CAMPOS_DA_CHAMADA: readonly string[] = ["casa", "funcao_id", "intencao", "dia", "inicio", "fim", "valor", "responsavel_local", "recado", "total", "inclui_refeicao", "inclui_transporte", "exige_material_proprio"];

/** Os termos como irão no pedido, ou `null` se não montam um. A confirmação do valor não vai no pedido. */
export function termosQueIriam(formulario: FormData) {
  const lido = lerTermos({ ...termosDoFormulario(formulario), total: true });
  return lido.ok ? lido.termos : null;
}

/** `vagaAberta`: chamando por ela, os termos são os dela, e do formulário só vai o recado. */
export function identidadeDaChamada(formulario: FormData, quem: string, vagaAberta: string | undefined): string {
  const pedido = vagaAberta ? [vagaAberta, texto(formulario, "recado")] : [texto(formulario, "funcao_id"), termosQueIriam(formulario) ?? termosDoFormulario(formulario)];
  return escrever(["chamada", texto(formulario, "casa"), quem, ...pedido]);
}

/** Uma chamada sem resposta. Leva a chave do cartão: a busca refeita devolve a mesma a quem foi chamado. */
export type ChamadaIncerta = { quem: string; chave: string; identidade: string };

export function lerChamadaIncerta(bruta: string): ChamadaIncerta | null {
  try {
    const lida = JSON.parse(bruta) as ChamadaIncerta;
    return typeof lida?.quem === "string" && typeof lida.chave === "string" && typeof lida.identidade === "string" ? lida : null;
  } catch {
    return null;
  }
}
