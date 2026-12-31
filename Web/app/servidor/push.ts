/**
 * Push no navegador (fase 4, item 6.1): o aparelho web registra o token do FCM com `plataforma: web`.
 *
 * O token fica num cookie `HttpOnly` deste navegador: diz de que conta é cada registro e serve ao `remover_dispositivo`
 * (o contrato pede no logout, RN15). A sessão continua nos cookies dela.
 */
import type { Api } from "./api";
import { chaveDerivada } from "./chave-derivada";
import { VERSAO_DA_WEB } from "../versao";

/**
 * Config pública do app web do Firebase (vai para o navegador, que tira o token). Fora do repositório: variáveis do Worker.
 * Sem `vapidKey`, o SDK usa a chave padrão do FCM (vale no dev); a chave própria entra antes do Prod.
 */
export type ConfigDoPush = { apiKey: string; projectId: string; messagingSenderId: string; appId: string; vapidKey?: string };

const NOMES = {
  apiKey: "FIREBASE_WEB_API_KEY",
  projectId: "FIREBASE_PROJECT_ID",
  messagingSenderId: "FIREBASE_MESSAGING_SENDER_ID",
  appId: "FIREBASE_WEB_APP_ID",
} as const;
const NOME_DA_VAPID = "FIREBASE_VAPID_CHAVE_PUBLICA";

/** Sem qualquer uma das quatro variáveis, o push fica desligado neste ambiente (a tela diz isso). A VAPID é opcional. */
export function lerConfigDoPush(variaveis: object): ConfigDoPush | null {
  const lidas = variaveis as Record<string, unknown>;
  const config: Partial<ConfigDoPush> = {};
  for (const [campo, nome] of Object.entries(NOMES) as Array<[keyof ConfigDoPush, string]>) {
    const valor = lidas[nome];
    if (typeof valor !== "string" || valor.trim() === "") return null;
    config[campo] = valor.trim();
  }
  const vapid = lidas[NOME_DA_VAPID];
  if (typeof vapid === "string" && vapid.trim() !== "") config.vapidKey = vapid.trim();
  return config as ConfigDoPush;
}

const COOKIE_DO_APARELHO = "frila_aparelho";
const VIDA_DO_COOKIE_S = 400 * 24 * 60 * 60;

/** O token do FCM tem letras, números e `-_:`; qualquer outra coisa é recusada antes de ir ao servidor ou ao cookie. */
export function tokenValido(token: unknown): token is string {
  // Até 3900: com o nome e a marca, o cookie fica abaixo dos 4096 bytes. Acima disso o navegador o descarta calado.
  return typeof token === "string" && token.length >= 20 && token.length <= 3900 && /^[A-Za-z0-9_:-]+$/.test(token);
}

function cookie(nome: string, valor: string, seguro: boolean): string {
  const partes = [`${nome}=${valor}`, "Path=/app", `Max-Age=${valor ? VIDA_DO_COOKIE_S : 0}`, "HttpOnly", "SameSite=Lax"];
  if (seguro) partes.push("Secure");
  return partes.join("; ");
}

/**
 * O cookie de nome fixo, sem conta: transição, só existiu no ambiente de teste. Só se apaga, ou se lê para o Sair remover o
 * aparelho. Deixa de ser lido até 30/01/2028 (os 400 dias de vida do último que pode ter sido gravado).
 */
export const cookieDoAparelho = (token: string | null, seguro: boolean) => cookie(COOKIE_DO_APARELHO, token ?? "", seguro);

/** Um cookie por registro: o nome leva um resumo do token, e o valor, a marca da conta e o token. */
export type Aparelho = { nome: string; marca: string; token: string };

export const marcaDaConta = (usuarioId: string) => chaveDerivada("conta", usuarioId);

export async function cookieDoRegistro(token: string, marca: string, seguro: boolean): Promise<string> {
  return cookie(`${COOKIE_DO_APARELHO}_${await chaveDerivada("aparelho", token)}`, `${marca}.${token}`, seguro);
}

/** Poucos por navegador: cookie plantado não vira muitas remoções. Os da conta (`marca`) e o de nome antigo vêm antes. */
export function lerAparelhos(request: Request, daConta?: string): Aparelho[] {
  const peso = ({ nome, marca }: Aparelho) => Number(marca === daConta) * 2 + Number(nome === COOKIE_DO_APARELHO);
  const todos = (request.headers.get("Cookie") ?? "").split(";").flatMap((par) => {
    const [nome = "", valor = ""] = par.trim().split("=");
    if (nome !== COOKIE_DO_APARELHO && !nome.startsWith(`${COOKIE_DO_APARELHO}_`)) return [];
    const [marca = "", token] = nome === COOKIE_DO_APARELHO ? ["", valor] : valor.split(".");
    return tokenValido(token) ? [{ nome, marca, token }] : [];
  });
  return todos.sort((a, b) => peso(b) - peso(a)).slice(0, 4);
}

export const apagarAparelhos = (aparelhos: Aparelho[], seguro: boolean): string[] => aparelhos.map(({ nome }) => cookie(nome, "", seguro));

/** A conta acabou neste navegador: saem todos os registros. */
export const esquecerAparelhos = (request: Request, seguro: boolean): string[] => [
  ...new Set([cookieDoAparelho(null, seguro), ...apagarAparelhos(lerAparelhos(request), seguro)]),
];

export type ResultadoDoRegistro = { ok: true; vinculoId: string | null } | { ok: false; motivo: "sem_sessao" | "indisponivel" };

export async function registrarAparelho(api: Api | null, token: string): Promise<ResultadoDoRegistro> {
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, response } = await api.POST("/rpc/registrar_dispositivo", {
      body: { token_fcm: token, plataforma: "web", versao_app: VERSAO_DA_WEB },
      signal: AbortSignal.timeout(8000),
    });
    if (data) return { ok: true, vinculoId: data.vinculo_id ?? null };
    return { ok: false, motivo: response.status === 401 ? "sem_sessao" : "indisponivel" };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

/** `sem_vinculo`: o token não estava nesta conta (pode estar na que usou este navegador antes). `sem_sessao`: sessão revogada (HTTP 401). `null`: o servidor não confirmou. */
export async function removerAparelho(api: Api | null, token: string): Promise<"removido" | "sem_vinculo" | "sem_sessao" | null> {
  if (!api) return null;
  try {
    const { data, response } = await api.POST("/rpc/remover_dispositivo", { body: { token_fcm: token }, signal: AbortSignal.timeout(5000) });
    if (data) return data.removido === false ? "sem_vinculo" : "removido";
    return response.status === 401 ? "sem_sessao" : null;
  } catch {
    return null;
  }
}

