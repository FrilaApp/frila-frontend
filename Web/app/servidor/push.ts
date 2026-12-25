/**
 * Push no navegador (fase 4, item 6.1): o aparelho web registra o token do FCM com `plataforma: web`.
 *
 * O token fica num cookie `HttpOnly` deste navegador, só para o sair chamar `remover_dispositivo` (o contrato pede no
 * logout: sem isso o aparelho seguiria recebendo aviso da conta anterior, RN15). A sessão continua nos cookies dela.
 */
import type { Api } from "./api";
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

export const COOKIE_DO_APARELHO = "frila_aparelho";
const MARCA_DO_APARELHO = "frila_aparelho_marca";
const APARELHO_CANCELADO = "frila_aparelho_cancelado";
const APARELHO_SOLTO = "frila_aparelho_solto";
const VIDA_DO_COOKIE_S = 400 * 24 * 60 * 60;
const VIDA_DO_SOLTO_S = 120;
const FORMATO_DA_MARCA = /^[A-Za-z0-9_-]{8,64}$/;

/** O token do FCM tem letras, números e `-_:`; qualquer outra coisa é recusada antes de ir ao servidor ou ao cookie. */
export function tokenValido(token: unknown): token is string {
  return typeof token === "string" && token.length >= 20 && token.length <= 4096 && /^[A-Za-z0-9_:-]+$/.test(token);
}

/** Marca opaca de um registro específico neste navegador, sem dado da conta nem token. */
export function marcaValida(marca: unknown): marca is string {
  return typeof marca === "string" && FORMATO_DA_MARCA.test(marca);
}

export const novaMarcaDoAparelho = (): string => crypto.randomUUID();

function cookieDeApp(nome: string, valor: string | null, vidaEmSegundos: number, seguro: boolean): string {
  const partes = [`${nome}=${valor ?? ""}`, "Path=/app", `Max-Age=${valor ? vidaEmSegundos : 0}`, "HttpOnly", "SameSite=Lax"];
  if (seguro) partes.push("Secure");
  return partes.join("; ");
}

export function cookieDoAparelho(token: string | null, seguro: boolean): string {
  return cookieDeApp(COOKIE_DO_APARELHO, token, VIDA_DO_COOKIE_S, seguro);
}

export function cookieDaMarcaDoAparelho(marca: string | null, seguro: boolean): string {
  return cookieDeApp(MARCA_DO_APARELHO, marca, VIDA_DO_COOKIE_S, seguro);
}

export function cookieDoAparelhoCancelado(marca: string | null, seguro: boolean): string {
  return cookieDeApp(APARELHO_CANCELADO, marca, VIDA_DO_COOKIE_S, seguro);
}

function lerCookie(request: Request, nome: string): string | null {
  for (const par of (request.headers.get("Cookie") ?? "").split(";")) {
    const corte = par.indexOf("=");
    if (corte > 0 && par.slice(0, corte).trim() === nome) return par.slice(corte + 1).trim();
  }
  return null;
}

export function lerMarcaDoAparelho(request: Request): string | null {
  const valor = lerCookie(request, MARCA_DO_APARELHO);
  return marcaValida(valor) ? valor : null;
}

export function lerAparelhoCancelado(request: Request): string | null {
  const valor = lerCookie(request, APARELHO_CANCELADO);
  return marcaValida(valor) ? valor : null;
}

export function lerTokenDoAparelho(request: Request): string | null {
  const valor = lerCookie(request, COOKIE_DO_APARELHO);
  if (!tokenValido(valor)) return null;
  const marca = lerMarcaDoAparelho(request);
  const cancelado = lerAparelhoCancelado(request);
  if (marca && cancelado === marca) return null;
  return valor;
}

/** Recado do Sair para a entrada, lido uma vez só: leva a marca daquele registro para cancelar só ele. */
export function lerAparelhoSolto(request: Request): string | null {
  const valor = lerCookie(request, APARELHO_SOLTO);
  return marcaValida(valor) ? valor : null;
}
export function cookieDoAparelhoSolto(marca: string | null, seguro: boolean): string {
  return cookieDeApp(APARELHO_SOLTO, marca, VIDA_DO_SOLTO_S, seguro);
}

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

/** `sem_vinculo`: o token não estava nesta conta (pode estar na que usou este navegador antes). `null`: o servidor não confirmou. */
export async function removerAparelho(api: Api | null, token: string): Promise<"removido" | "sem_vinculo" | null> {
  if (!api) return null;
  try {
    const { data } = await api.POST("/rpc/remover_dispositivo", { body: { token_fcm: token }, signal: AbortSignal.timeout(5000) });
    if (!data) return null;
    return data.removido === false ? "sem_vinculo" : "removido";
  } catch {
    return null;
  }
}

