/**
 * Mudar a grade de horários sem perder o que está salvo: a tela leva a grade inteira, janela a janela, e o que não foi
 * mexido volta igual, na mesma ordem e com os repetidos.
 */
import { lerJanelas, textoDaJanela, type Janela } from "./cadastro";

/** A janela do texto `dia-início-fim`, se a web sabe devolvê-la como está. */
export function janelaDe(texto: string): Janela | null {
  const [janela] = lerJanelas([texto]);
  return janela && textoDaJanela(janela) === texto ? janela : null;
}

/** Há janela salva que a web não saberia devolver como está? Então a grade não é gravada. */
export const gradeImpedida = (salvas: readonly Janela[]) => salvas.some((janela) => !janelaDe(textoDaJanela(janela)));

/** A grade salva em textos, em ordem estável: a marca não muda se o servidor devolver os empates em outra ordem. */
export const textosDaGrade = (salvas: readonly Janela[]) => salvas.map(textoDaJanela).sort();

export type NovoHorario = { dias: string[]; inicio: string; fim: string };

/** O que a tela mandou, inteiro: a grade com a contagem dela, uma marca e uma intenção só. `null`: chegou pela metade. */
export function lerEnvioDaGrade(formulario: FormData) {
  const textos = (nome: string) => formulario.getAll(nome).map(String);
  const janelas = textos("janelas");
  const [lido, quantas, intencao, remover] = ["lido", "quantas", "intencao", "remover"].map(textos);
  if (lido?.length !== 1 || quantas?.length !== 1 || quantas[0] !== String(janelas.length)) return null;
  const pedidos = [...(intencao ?? []), ...(remover ?? [])];
  if (pedidos.length !== 1) return null;
  const tirar = remover?.length ? Number(remover[0]) : null;
  if (tirar === null ? intencao?.[0] !== "salvar" && intencao?.[0] !== "adicionar" : !Number.isInteger(tirar) || tirar < 0 || tirar >= janelas.length) return null;
  return { lido: lido[0] as string, janelas, tirar, salvar: intencao?.[0] === "salvar" };
}

export const lerNovoHorario = (formulario: FormData): NovoHorario => ({
  dias: formulario.getAll("dias").map(String),
  inicio: String(formulario.get("inicio") ?? ""),
  fim: String(formulario.get("fim") ?? ""),
});
