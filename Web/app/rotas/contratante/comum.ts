import type { AndamentoDaChamada } from "../../servidor/contratante/chamadas";
import { type CampoDaVaga, faixaDeAvisoDoValor, type ProblemaDoCampo, valorEmCentavos } from "../../servidor/contratante/publicar-vaga";
import type { SaidaDaVaga } from "../../servidor/contratante/painel";
import { textos } from "../../textos/pt-BR";

/** Aviso não bloqueante para o campo de valor digitado (B-124). */
export function avisoDoValor(bruto: string): string | undefined {
  const faixa = faixaDeAvisoDoValor(valorEmCentavos(bruto.trim()));
  if (faixa === "baixo") return textos.contratante.publicar.avisos.valorBaixo;
  if (faixa === "alto") return textos.contratante.publicar.avisos.valorAlto;
  return undefined;
}

/** O texto do campo que faltou ou que o servidor recusou. O nome com telefone não é falta: a pessoa precisa saber o que tirar. */
export function textoDoCampoRecusado(campo: CampoDaVaga, problema: ProblemaDoCampo): string {
  const { erros } = textos.contratante.publicar;
  return campo === "responsavel_local" && problema === "invalido" ? erros.responsavelRecusado : erros[campo];
}

/** Troca `{chave}` pelos valores: o catálogo guarda só texto, a tela põe os números. */
export const preencher = (modelo: string, valores: Record<string, number | string>) =>
  modelo.replace(/\{(\w+)\}/g, (_, chave: string) => String(valores[chave] ?? ""));

/**
 * Este formulário é o que está em andamento? A tela tem vários formulários e o `navigation.state` é um só:
 * o texto de "Cancelando…" ou "Publicando…" só vale para o botão que a pessoa tocou (e, entre os candidatos, para o escolhido).
 */
export function enviandoEste(navegacao: { formData?: FormData }, intencao: string, candidatura?: string): boolean {
  const enviado = navegacao.formData;
  if (!enviado || enviado.get("intencao") !== intencao) return false;
  return candidatura === undefined || enviado.get("candidatura_id") === candidatura;
}

/** Quem aceitou saiu, e nenhuma chamada aberta nem enviada depois disso mudou a história. */
export const saiuPorUltimo = (andamento: AndamentoDaChamada | undefined, saida: SaidaDaVaga | null): saida is SaidaDaVaga =>
  saida !== null && (!andamento || (andamento.situacao !== "aberta" && Date.parse(andamento.enviadaEm) < Date.parse(saida.em)));

/** O que houve por último: a espera por uma resposta, quem aceitou e saiu, ou a chamada enviada depois dessa saída. */
export function fraseDaChamada(andamento: AndamentoDaChamada | undefined, saida: SaidaDaVaga | null): string {
  const t = textos.contratante.painel.porChamada;
  if (saiuPorUltimo(andamento, saida)) return t.saiu[saida.causa];
  return andamento ? preencher(t[andamento.situacao], { nomes: new Intl.ListFormat("pt-BR").format(andamento.nomes) }) : t.semNinguem;
}

/** "Republicar 1 lugar" no singular, "Republicar 2 lugares" no plural: cada forma é uma frase do catálogo. */
export const rotuloDosRestantes = (n: number) =>
  n === 1 ? textos.contratante.acoes.restantesUm : preencher(textos.contratante.acoes.restantes, { n });
