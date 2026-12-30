import type { VagaPorChamada } from "../../servidor/contratante/chamadas";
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
  if (campo === "dia" && problema === "alem_do_limite") return erros.diaAlemDoLimite;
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

/**
 * A frase da vaga fora de oferta: da vaga inteira, se não há ninguém; só dos lugares vazios, com gente no turno. `null`: o
 * servidor já tirou os vazios, e "1 de 1 confirmados" diz tudo.
 */
export function fraseForaDeOferta({ naoOferecida: fora, ocupadas, posicoes }: { naoOferecida: boolean; ocupadas: number; posicoes: number }): string | null {
  const { naoOferecida, lugarNaoOferecido, lugaresNaoOferecidos } = textos.contratante.painel;
  if (!fora || (ocupadas > 0 && posicoes === ocupadas)) return null;
  if (ocupadas === 0) return naoOferecida;
  return posicoes - ocupadas > 1 ? lugaresNaoOferecidos : lugarNaoOferecido;
}

/** O que houve por último: a espera por uma resposta, quem aceitou e saiu, ou a chamada enviada depois dessa saída. */
export function historicoDaChamada(vaga: VagaPorChamada | null, saida: SaidaDaVaga | null): string | null {
  const t = textos.contratante.painel.porChamada;
  const andamento = vaga?.andamento;
  if (saida && (!andamento || (andamento.situacao !== "aberta" && Date.parse(andamento.enviadaEm) < Date.parse(saida.em)))) return t.saiu[saida.causa];
  return andamento ? preencher(t[andamento.situacao], { nomes: new Intl.ListFormat("pt-BR").format(andamento.nomes) }) : null;
}

/** A frase principal. Sem saber o que espera resposta, o aviso vem antes; o histórico, se houver, depois dele. */
export function fraseDaChamada(vaga: VagaPorChamada | null, saida: SaidaDaVaga | null): string {
  const t = textos.contratante.painel.porChamada;
  if (vaga?.naoLida) return t.naoConferidas;
  return historicoDaChamada(vaga, saida) ?? t.semNinguem;
}

/** Sem ninguém vendo a vaga, diz isso e só manda fazer o que o servidor ainda aceita. `null`: há chamada aberta, ou não deu para saber. */
export function oQueFazerSemNinguem(vaga: VagaPorChamada | null): string | null {
  const t = textos.contratante.painel.porChamada;
  if (!vaga?.ninguemVe) return null;
  return !vaga.podePublicar ? t.ninguemVe : vaga.podeChamar ? t.chameOuPublique : t.publique;
}

/** "Republicar 1 lugar" no singular, "Republicar 2 lugares" no plural: cada forma é uma frase do catálogo. */
export const rotuloDosRestantes = (n: number) =>
  n === 1 ? textos.contratante.acoes.restantesUm : preencher(textos.contratante.acoes.restantes, { n });

/**
 * `null` para o que não é data: o texto do endereço nunca volta como veio. Sem milissegundos: o "voltar" do perfil não aceita
 * ponto. Só do ano 2000 ao 2999: fora disso não há vaga, e no fim do calendário do JavaScript nem dá para somar 1 segundo.
 * O dia tem de existir: o JavaScript lê 30 de fevereiro como 2 de março.
 */
export function instanteDoEndereco(texto: string | null): string | null {
  const instante = new Date(texto ?? "");
  if (Number.isNaN(instante.getTime())) return null;
  const [, dia, numero] = /^(\d{4}-\d{2}-(\d{2}))/.exec(texto ?? "") ?? [];
  if (!dia || new Date(dia).getUTCDate() !== Number(numero)) return null;
  const iso = instante.toISOString().replace(/\.\d+Z$/, "Z");
  return /^2\d{3}-/.test(iso) ? iso : null;
}

/** O detalhe da vaga, com a hora em que ela começa: é o que deixa a tela ler só esta vaga, e não o painel inteiro. */
export function enderecoDaVaga(casaId: string, { id, inicioEm }: { id: string; inicioEm: string | null }): string {
  const inicio = instanteDoEndereco(inicioEm);
  return `/painel/vagas/${id}?casa=${casaId}${inicio ? `&inicio=${encodeURIComponent(inicio)}` : ""}`;
}

/** Os grupos abertos no painel, vindos do endereço: o nome da situação, ou ele com `-mais` para o "Ver mais". O resto não volta. */
export function dobrasDoEndereco(texto: string | null): string[] {
  return [...new Set((texto ?? "").split(",").filter((dobra) => /^[a-z_]{1,20}(-mais)?$/.test(dobra)))].slice(0, 12);
}

/** O pedaço do endereço que guarda os grupos abertos, para a página da vaga devolver o painel como estava. Nada aberto: vazio. */
export function comDobras(dobras: Iterable<string>): string {
  const abertas = dobrasDoEndereco([...dobras].sort().join(","));
  return abertas.length > 0 ? `&abertas=${encodeURIComponent(abertas.join(","))}` : "";
}
