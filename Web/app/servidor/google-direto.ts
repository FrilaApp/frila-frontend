/**
 * "Continuar com o Google" sem passar pelo endereço do Supabase: o navegador vai do nosso site ao Google e volta direto
 * a `/app/entrar/google/retorno`. Só existe onde o Worker tem `GOOGLE_DIRETO_CLIENT_ID` (ambiente de teste).
 *
 * Três passos:
 * 1. Ida (GET `/entrar/google`): sorteia `state` e `nonce`, guarda no cookie da transação e manda ao Google com
 *    `response_type=id_token` e `response_mode=form_post`: sem segredo de cliente, e nada volta no endereço.
 * 2. Volta (POST `/entrar/google/retorno`): vem de outro site, e cookie `Lax` não vai junto. Por isso SÓ o cookie da
 *    transação é `SameSite=None`. Confere cookie, `state` e token, guarda o token no cookie do recibo e manda ao passo 3.
 * 3. Conclusão (GET no mesmo endereço): agora os cookies `Lax` da sessão chegam. Se já há alguém dentro, NÃO troca a
 *    sessão (no passo 2 isso não dá para ver); senão, entrega o token à `autenticar-social`.
 *
 * - `state` prende a volta a este navegador: é a defesa contra envio forjado, já que o porteiro deixa este POST passar.
 * - `nonce` prende o token a este pedido. O Google recebe o SHA-256 em hexadecimal; a `autenticar-social` recebe o
 *   original, e o Supabase compara os dois.
 * - Uso único: cada passo apaga o cookie que leu, e o servidor recusa `id_token` repetido (cópia do cookie não serve).
 * - Aqui se confere `iss`, `aud`, `azp`, `exp` e `nonce`. A ASSINATURA do token quem confere é o Supabase, no passo 3:
 *   nada do que está no token vale antes disso.
 * - Nada de token, nonce, state ou e-mail em log, no nosso endereço ou em HTML.
 */
import type { RouterContextProvider } from "react-router";

import { contextoDaSessao, contextoDoAuth } from "../contexto";
import { authDesteAmbiente } from "./deste-ambiente";
import { BASE } from "./porteiro";
import { cookiesDaSessao, ehPedidoSeguro, lerClaimsDoToken, visitanteDoPedido } from "./sessao";
import { classificarErroCallbackSocial } from "./social";

const AUTORIZACAO_DO_GOOGLE = "https://accounts.google.com/o/oauth2/v2/auth";
/** O Google documenta as duas formas do emissor. */
const EMISSORES_DO_GOOGLE = new Set(["https://accounts.google.com", "accounts.google.com"]);
const COOKIE_DA_TRANSACAO = "__Host-frila-google-direto";
const COOKIE_DO_RECIBO = "__Host-frila-google-recibo";
const VIDA_DA_TRANSACAO_S = 60 * 10;
const VIDA_DO_RECIBO_S = 60;
const VALOR_ALEATORIO = /^[A-Za-z0-9_-]{43}$/;
/** Só estes caracteres: o token vai para um cookie. O limite é o do cookie (4 KB); o do Google tem perto de 1 KB. */
const FORMATO_DO_TOKEN = /^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/;
const TAMANHO_MAXIMO_DO_TOKEN = 3500;
const TAMANHO_MAXIMO_DO_ENVIO = 8 * 1024;

type Transacao = { state: string; nonce: string };
type Recibo = { nonce: string; idToken: string };

function valorAleatorio(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

/** O tempo não conta em que letra a diferença está. Só o tamanho escapa, e o do `state` é fixo e público. */
export function iguaisEmTempoConstante(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diferenca = 0;
  for (let i = 0; i < a.length; i++) diferenca |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diferenca === 0;
}

export async function resumoDoNonce(nonce: string): Promise<string> {
  const resumo = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(nonce));
  return Array.from(new Uint8Array(resumo), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

/**
 * Sempre `Secure`: sem ele o navegador recusa `SameSite=None` e o prefixo `__Host-`. O Chrome e o Firefox o aceitam em
 * http://localhost; o Safari, não (lá a entrada local pelo Google responde com a mensagem de erro).
 */
function cookie(nome: string, valor: string, vida: number, sameSite: "None" | "Lax"): string {
  return `${nome}=${valor}; Path=/; Max-Age=${vida}; HttpOnly; Secure; SameSite=${sameSite}`;
}
const gravarTransacao = ({ state, nonce }: Transacao) =>
  cookie(COOKIE_DA_TRANSACAO, `${state}.${nonce}`, VIDA_DA_TRANSACAO_S, "None");
const gravarRecibo = ({ nonce, idToken }: Recibo) => cookie(COOKIE_DO_RECIBO, `${nonce}.${idToken}`, VIDA_DO_RECIBO_S, "Lax");
const APAGAR_TRANSACAO = cookie(COOKIE_DA_TRANSACAO, "", 0, "None");
const APAGAR_RECIBO = cookie(COOKIE_DO_RECIBO, "", 0, "Lax");

function lerCookie(request: Request, nome: string): string | null {
  for (const par of (request.headers.get("Cookie") ?? "").split(";")) {
    const corte = par.indexOf("=");
    if (corte > 0 && par.slice(0, corte).trim() === nome) return par.slice(corte + 1).trim() || null;
  }
  return null;
}

function lerTransacao(request: Request): Transacao | null {
  const [state = "", nonce = "", ...resto] = (lerCookie(request, COOKIE_DA_TRANSACAO) ?? "").split(".");
  return resto.length === 0 && VALOR_ALEATORIO.test(state) && VALOR_ALEATORIO.test(nonce) ? { state, nonce } : null;
}

/** Há uma volta do Google conferida, esperando a conclusão? */
export function temReciboDoGoogle(request: Request): boolean {
  return lerCookie(request, COOKIE_DO_RECIBO) !== null;
}

/** Lê o corpo até o limite, contando os bytes que chegam (o `Content-Length` pode faltar ou mentir). */
async function lerEnvio(request: Request): Promise<URLSearchParams | null> {
  const tipo = request.headers.get("Content-Type")?.split(";")[0]?.trim().toLowerCase();
  if (tipo !== "application/x-www-form-urlencoded" || !request.body) return null;
  const leitor = request.body.getReader();
  const decodificador = new TextDecoder();
  let texto = "";
  for (let total = 0; ; ) {
    const { done, value } = await leitor.read();
    if (done) return new URLSearchParams(texto + decodificador.decode());
    total += value.byteLength;
    if (total > TAMANHO_MAXIMO_DO_ENVIO) {
      await leitor.cancel();
      return null;
    }
    texto += decodificador.decode(value, { stream: true });
  }
}

function ir(destino: string, status: 302 | 303, cookies: string[] = []): Response {
  const cabecalhos = new Headers({ Location: destino, "Cache-Control": "no-store", "Referrer-Policy": "no-referrer" });
  for (const linha of cookies) cabecalhos.append("Set-Cookie", linha);
  return new Response(null, { status, headers: cabecalhos });
}

/** O conteúdo do token é mesmo para nós, para este pedido e ainda vale? (A assinatura fica com o Supabase.) */
export function idTokenServe(
  idToken: string,
  esperado: { clientId: string; nonceResumido: string },
  agoraEmSegundos: number = Math.floor(Date.now() / 1000),
): boolean {
  if (idToken.length > TAMANHO_MAXIMO_DO_TOKEN || !FORMATO_DO_TOKEN.test(idToken)) return false;
  try {
    const bytes = Uint8Array.from(atob((idToken.split(".")[1] ?? "").replace(/-/g, "+").replace(/_/g, "/")), (letra) => letra.charCodeAt(0));
    const dados: unknown = JSON.parse(new TextDecoder().decode(bytes));
    if (typeof dados !== "object" || dados === null) return false;
    const { iss, aud, azp, exp, nonce } = dados as Record<string, unknown>;
    return (
      typeof iss === "string" &&
      EMISSORES_DO_GOOGLE.has(iss) &&
      aud === esperado.clientId &&
      (azp === undefined || azp === esperado.clientId) &&
      typeof exp === "number" &&
      exp > agoraEmSegundos &&
      nonce === esperado.nonceResumido
    );
  } catch {
    return false;
  }
}

/** Passo 1. Grava a transação no cookie e manda o navegador ao Google. Não fala com o Supabase. */
export async function iniciarGoogleDireto(
  clientId: string,
  request: Request,
  context: Readonly<RouterContextProvider>,
): Promise<Response> {
  if (context.get(contextoDaSessao)) return ir("/", 302);
  if (!authDesteAmbiente()) return ir("/entrar?erro=indisponivel", 302);

  const transacao = { state: valorAleatorio(), nonce: valorAleatorio() };
  const destino = new URL(AUTORIZACAO_DO_GOOGLE);
  destino.search = new URLSearchParams({
    client_id: clientId,
    redirect_uri: new URL(`${BASE}/entrar/google/retorno`, request.url).toString(),
    response_type: "id_token",
    response_mode: "form_post",
    // Sem `profile`: o Google não manda nome nem foto.
    scope: "openid email",
    state: transacao.state,
    nonce: await resumoDoNonce(transacao.nonce),
    // Sem isto o navegador reentra na última conta sem perguntar.
    prompt: "select_account",
  }).toString();
  return ir(destino.toString(), 302, [gravarTransacao(transacao)]);
}

const recusar = (motivo: string, cookies: string[] = []) => ir(`/entrar?erro=${motivo}`, 303, cookies);

/** Passo 2. O POST que o Google manda pelo navegador, com `id_token` ou `error`, e sempre com o `state`. */
export async function receberGoogleDireto(clientId: string, request: Request): Promise<Response> {
  // Cookie e `state` antes de tudo. Envio forjado por outro site cai aqui, sem apagar a transação de quem está entrando.
  const transacao = lerTransacao(request);
  if (!transacao) return recusar("google_recusado");
  const envio = await lerEnvio(request);
  if (!envio || !iguaisEmTempoConstante(envio.get("state") ?? "", transacao.state)) return recusar("google_recusado");

  const erro = envio.get("error");
  if (erro) return recusar(classificarErroCallbackSocial("google", erro, null, null), [APAGAR_TRANSACAO]);

  const { nonce } = transacao;
  const idToken = envio.get("id_token") ?? "";
  if (!idTokenServe(idToken, { clientId, nonceResumido: await resumoDoNonce(nonce) })) {
    return recusar("google_recusado", [APAGAR_TRANSACAO]);
  }
  return ir("/entrar/google/retorno", 303, [APAGAR_TRANSACAO, gravarRecibo({ nonce, idToken })]);
}

/** Passo 3. Com a sessão à vista, conclui a entrada com o recibo do passo 2. Dê no que der, o recibo acaba aqui. */
export async function concluirGoogleDireto(
  clientId: string,
  request: Request,
  context: Readonly<RouterContextProvider>,
): Promise<Response> {
  // Já há alguém dentro (por outra aba, por exemplo): a sessão aberta fica como está.
  if (context.get(contextoDaSessao)) return ir("/", 303, [APAGAR_RECIBO]);
  // Há cookie de sessão, mas o Auth não respondeu se ela vale: também não se troca às cegas.
  if (context.get(contextoDoAuth) === "indisponivel") return recusar("indisponivel", [APAGAR_RECIBO]);

  const [nonce = "", ...partes] = (lerCookie(request, COOKIE_DO_RECIBO) ?? "").split(".");
  const idToken = partes.join(".");
  if (!VALOR_ALEATORIO.test(nonce) || !idTokenServe(idToken, { clientId, nonceResumido: await resumoDoNonce(nonce) })) {
    return recusar("google_recusado", [APAGAR_RECIBO]);
  }

  const auth = authDesteAmbiente();
  if (!auth) return recusar("indisponivel", [APAGAR_RECIBO]);
  const entrada = await auth.concluirLoginSocialIdToken({
    provedor: "google",
    idToken,
    nonce,
    visitante: visitanteDoPedido(request),
  });
  if (!entrada.ok) return recusar(entrada.motivo, [APAGAR_RECIBO]);

  const precisaDefinirSenha = entrada.precisaDefinirSenha || lerClaimsDoToken(entrada.sessao.access_token).precisaDefinirSenha;
  return ir(precisaDefinirSenha ? "/definir-senha?origem=pendente" : "/", 303, [
    APAGAR_RECIBO,
    ...cookiesDaSessao(entrada.sessao, ehPedidoSeguro(request)),
  ]);
}
