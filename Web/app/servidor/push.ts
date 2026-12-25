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
export const COOKIE_DA_MARCA = "frila_aparelho_marca";
export const COOKIE_DA_CONTA = "frila_aparelho_conta";
export const COOKIE_DO_CANCELADO = "frila_aparelho_cancelado";
export const COOKIE_DO_SOLTO = "frila_aparelho_solto";
const VIDA_DO_COOKIE_S = 400 * 24 * 60 * 60;

/** O token do FCM tem letras, números e `-_:`; qualquer outra coisa é recusada antes de ir ao servidor ou ao cookie. */
export function tokenValido(token: unknown): token is string {
  return typeof token === "string" && token.length >= 20 && token.length <= 4096 && /^[A-Za-z0-9_:-]+$/.test(token);
}

/** A marca identifica um registro local neste navegador; não traz dado pessoal nem token. */
export function marcaValida(marca: unknown): marca is string {
  return typeof marca === "string" && marca.length >= 8 && marca.length <= 128 && /^[A-Za-z0-9_-]+$/.test(marca);
}

function cookieComNome(nome: string, valor: string | null, caminho: "/app" | "/", maxAge: number, seguro: boolean): string {
  const partes = [`${nome}=${valor ?? ""}`, `Path=${caminho}`, `Max-Age=${valor ? maxAge : 0}`, "HttpOnly", "SameSite=Lax"];
  if (seguro) partes.push("Secure");
  return partes.join("; ");
}

export function cookieDoAparelho(token: string | null, seguro: boolean): string {
  return cookieComNome(COOKIE_DO_APARELHO, token, "/app", token ? VIDA_DO_COOKIE_S : 0, seguro);
}

export function cookieDoAparelhoCancelado(marca: string, seguro: boolean): string {
  return cookieComNome(COOKIE_DO_CANCELADO, marca, "/", VIDA_DO_COOKIE_S, seguro);
}

export function cookieDoAparelhoSolto(marca: string | null, seguro: boolean): string {
  return cookieComNome(COOKIE_DO_SOLTO, marca, "/", marca ? 300 : 0, seguro);
}

function lerCookie(request: Request, nome: string): string | null {
  for (const par of (request.headers.get("Cookie") ?? "").split(";")) {
    const corte = par.indexOf("=");
    if (corte > 0 && par.slice(0, corte).trim() === nome) {
      return par.slice(corte + 1).trim() || null;
    }
  }
  return null;
}

/** Impressão unidirecional da conta dona desta marca (`marca` aleatória serve de sal). Sem dado pessoal. */
export async function marcaDaConta(marca: string, usuarioId: string | null): Promise<string | null> {
  if (!usuarioId || !marcaValida(marca)) return null;
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(`${marca}:${usuarioId}`));
  return Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, "0"))
    .join("")
    .slice(0, 32);
}

export async function cookiesDoRegistroDoAparelho(entrada: {
  token: string;
  marca: string | null;
  usuarioId: string | null;
  seguro: boolean;
}): Promise<string[]> {
  const cookies = [cookieDoAparelho(entrada.token, entrada.seguro)];
  if (!marcaValida(entrada.marca)) return cookies;
  cookies.push(cookieComNome(COOKIE_DA_MARCA, entrada.marca, "/", VIDA_DO_COOKIE_S, entrada.seguro));
  const conta = await marcaDaConta(entrada.marca, entrada.usuarioId);
  if (conta) cookies.push(cookieComNome(COOKIE_DA_CONTA, conta, "/", VIDA_DO_COOKIE_S, entrada.seguro));
  return cookies;
}

export function lerTokenDoAparelho(request: Request): string | null {
  const bruto = lerCookie(request, COOKIE_DO_APARELHO);
  if (!tokenValido(bruto)) return null;
  const marca = lerCookie(request, COOKIE_DA_MARCA);
  const cancelado = lerCookie(request, COOKIE_DO_CANCELADO);
  if (marcaValida(marca) && marcaValida(cancelado) && marca === cancelado) return null;
  return bruto;
}

export function lerSoltoDoAparelho(request: Request): string | null {
  const valor = lerCookie(request, COOKIE_DO_SOLTO);
  if (valor === "legado") return valor;
  return marcaValida(valor) ? valor : null;
}

/** Evita tornar o loader da raiz assíncrono quando não há cookie de push para conferir. */
export function lerChecagemDoAparelho(request: Request): "legado" | "marca" | null {
  const brutoMarca = lerCookie(request, COOKIE_DA_MARCA);
  if (marcaValida(brutoMarca)) {
    const cancelado = lerCookie(request, COOKIE_DO_CANCELADO);
    if (marcaValida(cancelado) && cancelado === brutoMarca) return null;
    return lerCookie(request, COOKIE_DA_CONTA) ? "marca" : null;
  }
  const brutoToken = lerCookie(request, COOKIE_DO_APARELHO);
  return tokenValido(brutoToken) ? "legado" : null;
}

export type SituacaoDoAparelho = {
  ativo: boolean;
  legado: boolean;
  trocarConta: boolean;
  marca: string | null;
  token: string | null;
};

export async function situacaoDoAparelho(request: Request, usuarioId: string | null): Promise<SituacaoDoAparelho> {
  const brutoToken = lerCookie(request, COOKIE_DO_APARELHO);
  const token = tokenValido(brutoToken) ? brutoToken : null;
  const brutoMarca = lerCookie(request, COOKIE_DA_MARCA);
  const marca = marcaValida(brutoMarca) ? brutoMarca : null;
  const brutoCancelado = lerCookie(request, COOKIE_DO_CANCELADO);
  const cancelado = marcaValida(brutoCancelado) ? brutoCancelado : null;
  const conta = lerCookie(request, COOKIE_DA_CONTA);
  if (marca) {
    if (marca === cancelado) return { ativo: false, legado: false, trocarConta: false, marca: null, token: null };
    if (usuarioId && conta && conta !== (await marcaDaConta(marca, usuarioId))) {
      return { ativo: false, legado: false, trocarConta: true, marca, token };
    }
    return { ativo: token !== null, legado: false, trocarConta: false, marca, token };
  }
  if (token) return { ativo: true, legado: true, trocarConta: false, marca: null, token };
  return { ativo: false, legado: false, trocarConta: false, marca: null, token: null };
}

/**
 * Lê o registro apenas se ele ainda corresponder à `marca` que se quer limpar (ou ao legado sem marca), sem tocar num
 * registro novo que outra aba já tenha gravado por cima.
 */
export function lerRegistroParaRemocao(request: Request, marcaPedido: unknown): { token: string; marca: string | null } | null {
  const brutoToken = lerCookie(request, COOKIE_DO_APARELHO);
  if (!tokenValido(brutoToken)) return null;
  const brutoMarca = lerCookie(request, COOKIE_DA_MARCA);
  const marcaCookie = marcaValida(brutoMarca) ? brutoMarca : null;
  if (marcaValida(marcaPedido)) {
    return marcaCookie === marcaPedido ? { token: brutoToken, marca: marcaPedido } : null;
  }
  if (marcaPedido === "legado" || marcaPedido == null) {
    return marcaCookie === null ? { token: brutoToken, marca: null } : null;
  }
  return null;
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

