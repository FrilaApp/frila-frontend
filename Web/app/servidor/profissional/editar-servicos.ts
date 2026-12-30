/**
 * Mudar um serviço do perfil sem apagar o resto. `definir_servicos` troca a lista inteira: a web lê o perfil de novo,
 * muda só o serviço editado e devolve os outros como estão, com o que ela não mostra (o que inclui, material,
 * especialidades). O que ela não saberia devolver impede a gravação.
 */
import type { components } from "../../contrato/tipos.gerado";
import { centavos, inteiro, UNIDADES, type Unidade } from "./cadastro";
import type { PerfilDetalhado } from "./perfil";

export type ServicoSalvo = PerfilDetalhado["servicos"][number];
export type Servico = components["schemas"]["ServicoOferecido"];

/** O que cada unidade admite, além do que vale para todas (a regra é a de `definir_servicos`). */
const DA_UNIDADE: Record<Unidade, readonly string[]> = {
  hora: ["valor_centavos", "valor_max_centavos", "minimo_horas"],
  diaria: ["valor_centavos", "valor_max_centavos", "horas_incluidas"],
  evento: ["valor_centavos", "duracao_tipica_h", "ate_pessoas"],
  pacote: ["valor_centavos", "valor_max_centavos", "descricao_pacote"],
  por_pessoa: ["valor_centavos", "minimo_pessoas"],
  a_combinar: [],
};
const DE_TODAS = ["funcao", "unidade", "inclui", "leva_material", "especialidades"];

export type Impedimento = { funcao: string; motivo: "desconhecido" | "pacote_sem_descricao" };

/** Há serviço que a web não saberia devolver como está? Então nada da lista é gravado. */
export function impedimento(servicos: readonly ServicoSalvo[]): Impedimento | null {
  for (const servico of servicos) {
    const daUnidade = DA_UNIDADE[servico.unidade as Unidade];
    const funcao = servico.funcao.nome;
    if (!daUnidade || Object.keys(servico).some((campo) => !DE_TODAS.includes(campo) && !daUnidade.includes(campo))) return { funcao, motivo: "desconhecido" };
    // A descrição é obrigatória no pacote: sem ela na leitura (pode estar em análise), a lista não volta como está.
    if (servico.unidade === "pacote" && !servico.descricao_pacote) return { funcao, motivo: "pacote_sem_descricao" };
  }
  return null;
}

/** O serviço salvo, na forma do envio. */
export function paraEnviar({ funcao, especialidades, ...campos }: ServicoSalvo): Servico {
  const especialidadeIds = (especialidades ?? []).map(({ id }) => id).sort();
  return { funcao_id: funcao.id, ...campos, ...(especialidadeIds.length ? { especialidade_ids: especialidadeIds } : {}) } as Servico;
}

const NOMES_DOS_CAMPOS = ["unidade", "valor", "valor_max", "horas", "minimo_horas", "duracao", "ate_pessoas", "pessoas", "pacote"] as const;
export type CampoDaEdicao = (typeof NOMES_DOS_CAMPOS)[number];
export type Campos = Record<CampoDaEdicao, string>;

// A descrição do pacote não é aparada: não mexida, ela volta como está gravada.
export const lerCampos = (formulario: FormData): Campos =>
  Object.fromEntries(NOMES_DOS_CAMPOS.map((nome) => [nome, nome === "pacote" ? String(formulario.get(nome) ?? "") : String(formulario.get(nome) ?? "").trim()])) as Campos;

/** O campo do formulário de cada campo da unidade. */
const NO_FORMULARIO: Record<string, CampoDaEdicao> = { valor_centavos: "valor", valor_max_centavos: "valor_max", horas_incluidas: "horas", minimo_horas: "minimo_horas", duracao_tipica_h: "duracao", ate_pessoas: "ate_pessoas", minimo_pessoas: "pessoas", descricao_pacote: "pacote" };
export const camposDaUnidade = (unidade: string): CampoDaEdicao[] => (DA_UNIDADE[unidade as Unidade] ?? []).flatMap((campo) => NO_FORMULARIO[campo] ?? []);

/**
 * A intenção de um envio inteiro; `null` se não é um. Campo que não veio não é campo limpo: sem um campo da unidade, ou
 * com mais de uma intenção, nada é gravado.
 */
export function envioInteiro(formulario: FormData): "salvar" | "tirar" | null {
  const um = (nome: string) => formulario.getAll(nome).length === 1;
  const intencao = formulario.get("intencao");
  if (!["intencao", "funcao_id", "lido"].every(um) || (intencao !== "salvar" && intencao !== "tirar")) return null;
  if (intencao === "salvar" && !(um("unidade") && camposDaUnidade(String(formulario.get("unidade"))).every(um))) return null;
  return intencao;
}

const comUmaQuebra = (texto: string) => texto.replace(/\r\n?/g, "\n");
/** Não mexida, a descrição volta idêntica; mexida, vai sem as sobras das pontas. O navegador só muda a quebra de linha. */
const descricao = (digitada: string, gravada: string | undefined) => (gravada && comUmaQuebra(digitada) === comUmaQuebra(gravada) ? gravada : comUmaQuebra(digitada).trim());

export type Montado = { ok: true; servico: Servico } | { ok: false; campo: CampoDaEdicao };

/** O serviço como fica: os campos da unidade vêm do formulário; o que vale para todas vem do salvo. */
export function montarServico(funcaoId: string, campos: Campos, salvo?: ServicoSalvo): Montado {
  const unidade = UNIDADES.find((nome) => nome === campos.unidade);
  if (!unidade) return { ok: false, campo: "unidade" };
  const gravado = salvo ? paraEnviar(salvo) : undefined;
  const servico: Record<string, unknown> = {
    funcao_id: funcaoId,
    unidade,
    ...(gravado?.inclui === undefined ? {} : { inclui: gravado.inclui }),
    ...(gravado?.leva_material === undefined ? {} : { leva_material: gravado.leva_material }),
    ...(gravado?.especialidade_ids === undefined ? {} : { especialidade_ids: gravado.especialidade_ids }),
  };
  const daUnidade = DA_UNIDADE[unidade];
  const numero = (campo: CampoDaEdicao, chave: string, minimo: number, maximo: number, obrigatorio: boolean) => {
    if (!daUnidade.includes(chave) || (!campos[campo] && !obrigatorio)) return true;
    const valor = inteiro(campos[campo], minimo, maximo);
    if (valor !== null) servico[chave] = valor;
    return valor !== null;
  };
  let valor: number | null = null;
  if (unidade !== "a_combinar") {
    valor = centavos(campos.valor);
    if (valor === null) return { ok: false, campo: "valor" };
    servico.valor_centavos = valor;
  }
  if (daUnidade.includes("valor_max_centavos") && campos.valor_max) {
    const maximo = centavos(campos.valor_max);
    if (maximo === null || maximo < (valor ?? 0)) return { ok: false, campo: "valor_max" };
    servico.valor_max_centavos = maximo;
  }
  if (!numero("horas", "horas_incluidas", 4, 12, true)) return { ok: false, campo: "horas" };
  if (!numero("minimo_horas", "minimo_horas", 1, 12, false)) return { ok: false, campo: "minimo_horas" };
  if (!numero("duracao", "duracao_tipica_h", 1, 24, false)) return { ok: false, campo: "duracao" };
  if (!numero("ate_pessoas", "ate_pessoas", 1, 2000, false)) return { ok: false, campo: "ate_pessoas" };
  if (!numero("pessoas", "minimo_pessoas", 1, 2000, true)) return { ok: false, campo: "pessoas" };
  if (unidade === "pacote") {
    const texto = descricao(campos.pacote, salvo?.descricao_pacote ?? undefined);
    // Contado por caractere, como o banco conta.
    if (!texto.trim() || (texto !== salvo?.descricao_pacote && [...texto].length > 120)) return { ok: false, campo: "pacote" };
    servico.descricao_pacote = texto;
  }
  return { ok: true, servico: servico as Servico };
}

/** A lista que vai: a lida agora, com um serviço trocado, acrescentado ou tirado (`null`). */
export function montarLista(servicos: readonly ServicoSalvo[], funcaoId: string, novo: Servico | null): Servico[] {
  const lista = servicos.flatMap((servico) => (servico.funcao.id !== funcaoId ? [paraEnviar(servico)] : novo ? [novo] : []));
  return novo && !servicos.some((servico) => servico.funcao.id === funcaoId) ? [...lista, novo] : lista;
}

/** A marca do que o formulário leu: muda com qualquer mudança no serviço, mostrada ou não. */
export async function marcaDe(valor: unknown): Promise<string> {
  const ordenado = JSON.stringify(valor, (_chave, item) => (item && typeof item === "object" && !Array.isArray(item) ? Object.fromEntries(Object.entries(item as object).sort()) : (item as unknown)));
  const resumo = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(ordenado));
  return [...new Uint8Array(resumo).slice(0, 16)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

export const impressao = async (servico: ServicoSalvo | undefined) => (servico ? marcaDe(paraEnviar(servico)) : "novo");
