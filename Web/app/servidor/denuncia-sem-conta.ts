/**
 * Edge Function `notificar-conteudo` (contrato 0.2.155): o aviso de quem não tem conta, com a origem assinada. Sai só com a chave
 * publicável, também quando há sessão aberta. Nenhum aviso é recusado por limite; cada campo tem teto, com erro claro e
 * sem corte. A resposta do servidor é a mesma, ache ou não o conteúdo, e a tela não afirma mais do que ela.
 */
import type { AmbienteDoSupabase } from "./ambiente";
import { chaveDerivada } from "./chave-derivada";
import { caracteres, CONTEUDOS, IDADES, MOTIVOS_URGENTES, PAPEIS, protocoloCurto, REPRESENTACOES } from "./profissional/moderacao";
import { cabecalhosDoIpDoAviso, type ChavesDoIp } from "./saida-rest";

export const PERFIS = ["profissional", "estabelecimento"] as const;
/** Onde está o conteúdo. `nao_sei` só existe nesta operação (contrato 0.2.155): não quer dizer que está fora do Frila. */
export const ONDE_ESTA = [...CONTEUDOS, "nao_sei"] as const;
/** Mínimo e máximo de cada campo escrito. */
export const TAMANHOS = { nome: [2, 120], email: [3, 254], perfil_nome: [0, 120], regiao: [0, 60], link: [0, 300], relato: [10, 2000] } as const;
export const CAMPOS_DO_AVISO = ["motivo", "conteudo", "papel", "representacao", "parece_menor", "nome", "email", "perfil_tipo", "perfil_nome", "regiao", "link", "relato"] as const;
export type CampoDoAviso = (typeof CAMPOS_DO_AVISO)[number];
export type ErroDoAviso = "falta" | "escolha" | "curto" | "longo" | "email" | "invalido";
export type Valores = Partial<Record<CampoDoAviso, string>>;
export type ErrosDoAviso = Partial<Record<CampoDoAviso, ErroDoAviso>>;
export type ResultadoDoAviso = { tipo: "recebido"; protocolo: string; menor: boolean } | { tipo: "confira"; erros: ErrosDoAviso } | { tipo: "falha" };

const PRAZO_MS = 10_000;
const ESCOLHAS: Partial<Record<CampoDoAviso, readonly string[]>> = { motivo: MOTIVOS_URGENTES, conteudo: ONDE_ESTA, papel: PAPEIS, representacao: REPRESENTACOES, parece_menor: IDADES, perfil_tipo: PERFIS };

export function lerValores(formulario: FormData): Valores {
  return Object.fromEntries(CAMPOS_DO_AVISO.map((campo) => [campo, String(formulario.get(campo) ?? "").replace(/\r\n?/g, "\n").trim()]).filter(([, valor]) => valor));
}

export function conferirValores(valores: Valores): ErrosDoAviso {
  const erros: ErrosDoAviso = {};
  for (const [campo, permitidos] of Object.entries(ESCOLHAS) as [CampoDoAviso, readonly string[]][]) {
    const valor = valores[campo];
    if (valor && !permitidos.includes(valor)) erros[campo] = "escolha";
  }
  for (const campo of ["motivo", "papel"] as const) if (!valores[campo]) erros[campo] = "escolha";
  if (valores.papel === "representante" && !valores.representacao) erros.representacao = "escolha";
  for (const [campo, [minimo, maximo]] of Object.entries(TAMANHOS) as [keyof typeof TAMANHOS, readonly [number, number]][]) {
    const valor = valores[campo] ?? "";
    if (!valor && minimo > 0) erros[campo] = "falta";
    else if (valor && caracteres(valor) < minimo) erros[campo] = "curto";
    else if (caracteres(valor) > maximo) erros[campo] = "longo";
  }
  if (!erros.email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(valores.email ?? "")) erros.email = "email";
  return erros;
}

/**
 * O que vai ao servidor, sem a chave. É a única montagem: o envio usa este corpo e a chave sai dele. O que ficou vazio não
 * vai; a representação, só a de quem representa. Sem dizer onde está, vai `nao_sei`: ninguém precisa acertar o lugar.
 */
export function corpoDoAviso(valores: Valores) {
  const { representacao, conteudo = "nao_sei", ...resto } = valores;
  return { ...resto, conteudo, ...(resto.papel === "representante" ? { representacao } : {}) };
}

/** `visitante`: o `CF-Connecting-IP` como chegou. */
export type Origem = { visitante: string | null; chaves: ChavesDoIp };

/**
 * `envio` é o número sorteado para a página. A chave sai dele e do corpo: repetir o mesmo é a mesma chave, e um texto
 * mudado não se perde atrás do primeiro.
 */
export async function avisar(ambiente: AmbienteDoSupabase | null, origem: Origem, envio: string, valores: Valores): Promise<ResultadoDoAviso> {
  const erros = conferirValores(valores);
  if (Object.keys(erros).length > 0) return { tipo: "confira", erros };
  if (!ambiente) return { tipo: "falha" };
  const corpo = corpoDoAviso(valores);
  const chave = await chaveDerivada("aviso-sem-conta", envio, JSON.stringify(corpo));
  try {
    // A porta é a função, e não a RPC. Os tipos gerados ganham o caminho quando o contrato dela entrar.
    const resposta = await fetch(
      new Request(`${ambiente.url}/functions/v1/notificar-conteudo`, {
        method: "POST",
        headers: {
          apikey: ambiente.chavePublicavel,
          Authorization: `Bearer ${ambiente.chavePublicavel}`,
          "Content-Type": "application/json",
          ...(await cabecalhosDoIpDoAviso(origem.chaves, origem.visitante, chave)),
        },
        body: JSON.stringify({ ...corpo, chave }),
        signal: AbortSignal.timeout(PRAZO_MS),
      }),
    );
    const dados = (await resposta.json()) as { protocolo?: unknown; details?: unknown };
    if (resposta.ok && typeof dados.protocolo === "string" && dados.protocolo) {
      return { tipo: "recebido", protocolo: protocoloCurto(dados.protocolo), menor: valores.parece_menor === "sim" };
    }
    const recusado = CAMPOS_DO_AVISO.find((campo) => campo === dados.details);
    return resposta.status === 422 && recusado ? { tipo: "confira", erros: { [recusado]: "invalido" } } : { tipo: "falha" };
  } catch {
    return { tipo: "falha" };
  }
}
