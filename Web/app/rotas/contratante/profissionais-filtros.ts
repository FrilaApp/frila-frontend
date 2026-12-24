/** Filtro, busca e ordem da tela "Profissionais". Tudo vive no endereço, então funciona sem JavaScript e no Voltar. */
import type { ProfissionalDaCasa } from "../../servidor/contratante/profissionais";

export const COLUNAS_QUE_ORDENAM = ["nome", "cumpridos", "ultimo", "faltas", "chamaria", "proximos", "equipe"] as const;
export type ColunaQueOrdena = (typeof COLUNAS_QUE_ORDENAM)[number];
export type Sentido = "asc" | "desc";
export type Filtros = { nome: string; funcao: string; ordem: ColunaQueOrdena; sentido: Sentido };

/** O primeiro toque: nome de A a Z; nas outras colunas, do maior (ou mais recente) para o menor. */
const primeiroSentido = (coluna: ColunaQueOrdena): Sentido => (coluna === "nome" ? "asc" : "desc");

export function lerFiltros(busca: URLSearchParams): Filtros {
  const ordem = COLUNAS_QUE_ORDENAM.find((coluna) => coluna === busca.get("ordem")) ?? "ultimo";
  const sentido = busca.get("sentido");
  return {
    nome: (busca.get("nome") ?? "").trim(),
    funcao: busca.get("funcao") ?? "",
    ordem,
    sentido: sentido === "asc" || sentido === "desc" ? sentido : primeiroSentido(ordem),
  };
}

export const outroSentido = (filtros: Filtros, coluna: ColunaQueOrdena): Sentido =>
  filtros.ordem !== coluna ? primeiroSentido(coluna) : filtros.sentido === "asc" ? "desc" : "asc";

/** O endereço destes filtros, sem os vazios. */
export function enderecoDosFiltros(casaId: string, filtros: Filtros): string {
  const busca = new URLSearchParams({ casa: casaId });
  if (filtros.nome) busca.set("nome", filtros.nome);
  if (filtros.funcao) busca.set("funcao", filtros.funcao);
  busca.set("ordem", filtros.ordem);
  busca.set("sentido", filtros.sentido);
  // %20 em vez de "+": o "voltar" do perfil (caminhoDeVolta) não aceita "+".
  return `/casa/profissionais?${busca.toString().replace(/\+/g, "%20")}`;
}

const semAcento = (texto: string) => texto.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();

/** O valor da coluna; `null` (sem dado) fica sempre no fim, nos dois sentidos. */
function valorDa(linha: ProfissionalDaCasa, coluna: Exclude<ColunaQueOrdena, "nome">): number | null {
  switch (coluna) {
    case "cumpridos":
      return linha.cumpridos;
    case "ultimo":
      return linha.ultimo ? Date.parse(linha.ultimo.em) : null;
    case "faltas":
      return linha.faltas;
    case "chamaria":
      return linha.chamaria ? Number(linha.chamaria.resposta) : null;
    case "proximos":
      return (linha.proximos?.total ?? 0) + (linha.emAndamento ? 1 : 0);
    case "equipe":
      return linha.naEquipe === null ? null : Number(linha.naEquipe);
  }
}

export function filtrarEOrdenar(linhas: ProfissionalDaCasa[], filtros: Filtros): ProfissionalDaCasa[] {
  const { ordem, sentido } = filtros;
  const procurado = semAcento(filtros.nome);
  const lado = sentido === "asc" ? 1 : -1;
  const porNome = (a: ProfissionalDaCasa, b: ProfissionalDaCasa) => a.nome.localeCompare(b.nome, "pt-BR");
  return linhas
    .filter((linha) => (!filtros.funcao || linha.funcoes.includes(filtros.funcao)) && semAcento(linha.nome).includes(procurado))
    .sort((a, b) => {
      if (ordem === "nome") return porNome(a, b) * lado;
      const [va, vb] = [valorDa(a, ordem), valorDa(b, ordem)];
      if (va === vb) return porNome(a, b);
      if (va === null) return 1;
      if (vb === null) return -1;
      return (va - vb) * lado;
    });
}
