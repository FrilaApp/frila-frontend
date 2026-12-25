/**
 * A tabela da convenção coletiva, texto de apoio embaixo do campo de valor ao publicar (frila-docs,
 * `design/valor-para-comparar-ao-publicar-a-vaga.md`). Condições do texto: nada preenche, bloqueia, ordena, avisa, compara
 * nem registra o valor que a casa digitou, nem em log. Por isso, aqui nada recebe esse valor.
 */
import type { Api } from "../api";
import { lerConfiguracaoDoApp } from "../configuracao";

/** A operação é da 0.2.142, e o espelho do contrato ainda não a traz: quando trouxer, os dois tipos saem. */
export type ValorParaComparar = {
  funcao_id: string;
  /** O título pronto, como a tela o mostra. */
  titulo: string;
  /** Duas situações, e não um mínimo e um máximo. */
  valor_no_estabelecimento_centavos: number;
  valor_fora_centavos: number;
  horas_limite: number;
  fonte_url: string;
  /** O último dia em que aparece, no horário de Brasília. */
  valido_ate: string;
};
type ApiComTabela = {
  GET(rota: "/rpc/valores_para_comparar", pedido: { signal: AbortSignal }): Promise<{ data?: unknown }>;
};

/** É só apoio: a página de publicar não espera mais que isto por ela. */
export const PRAZO_DA_TABELA_MS = 1500;

const UM_DIA_MS = 86_400_000;

/** A virada, em Brasília, para o dia seguinte ao último. `NaN` quando a data não existe. */
export function venceEm(validoAte: string): number {
  const dia = Date.parse(`${validoAte}T00:00:00Z`);
  if (Number.isNaN(dia) || new Date(dia).toISOString().slice(0, 10) !== validoAte) return NaN;
  return Date.parse(`${validoAte}T00:00:00-03:00`) + UM_DIA_MS;
}

export const aindaVale = (validoAte: string, agora: number) => agora < venceEm(validoAte);

const texto = (valor: unknown): valor is string => typeof valor === "string" && valor.trim() !== "";
const positivo = (valor: unknown): valor is number => Number.isInteger(valor) && (valor as number) > 0;

/** O bloco aparece inteiro ou não aparece: faltou ou veio estranho um campo, a linha não serve. */
function inteira(linha: Partial<Record<keyof ValorParaComparar, unknown>> | null): linha is ValorParaComparar {
  return (
    texto(linha?.funcao_id) && texto(linha.titulo) &&
    positivo(linha.valor_no_estabelecimento_centavos) && positivo(linha.valor_fora_centavos) && positivo(linha.horas_limite) &&
    texto(linha.fonte_url) && linha.fonte_url.startsWith("https://") && URL.canParse(linha.fonte_url) &&
    texto(linha.valido_ate)
  );
}

async function lerTabela(api: Api): Promise<ValorParaComparar[]> {
  const leitura = await lerConfiguracaoDoApp(api, { prazoMs: PRAZO_DA_TABELA_MS });
  const recursos = leitura.estado === "ok" ? (leitura.configuracao.recursos as { valor_sugerido?: unknown } | null | undefined) : null;
  // Desligado ou ausente, a tabela nem é pedida.
  if (recursos?.valor_sugerido !== true) return [];
  const { data } = await (api as unknown as ApiComTabela).GET("/rpc/valores_para_comparar", { signal: AbortSignal.timeout(PRAZO_DA_TABELA_MS) });
  const agora = Date.now();
  return Array.isArray(data) ? data.filter(inteira).filter((linha) => aindaVale(linha.valido_ate, agora)) : [];
}

/**
 * Todas as funções da tabela, uma vez por abertura da página e sem parâmetro: a função escolhida e o valor não saem daqui.
 * Desligada, vencida, com erro ou demorando: vazia, e a casa publica do mesmo jeito.
 */
export async function lerValoresParaComparar(api: Api | null, ligado: boolean): Promise<ValorParaComparar[]> {
  if (!ligado || !api) return [];
  let prazo: ReturnType<typeof setTimeout> | undefined;
  const demorou = new Promise<ValorParaComparar[]>((seguir) => {
    prazo = setTimeout(() => seguir([]), PRAZO_DA_TABELA_MS);
  });
  try {
    return await Promise.race([lerTabela(api).catch(() => []), demorou]);
  } finally {
    clearTimeout(prazo);
  }
}
