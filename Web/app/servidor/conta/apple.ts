/**
 * Excluir a conta de quem tem "Entrar com a Apple" (App Review 5.1.1(v)): o servidor revoga o acesso, mas precisa de
 * uma autorização NOVA. O Worker manda a pessoa à Apple com um `state` novo, preso num cookie `HttpOnly` assinado para
 * a conta e a sessão que confirmaram, com validade dentro da assinatura; a volta (`/conta/apple-exclusao`) confere tudo
 * antes de excluir e apaga o cookie. Sem banco no Worker, o uso único é o do navegador (cookie apagado) e o da Apple
 * (o código vale uma vez). O código da Apple não é guardado nem vai a log, cookie ou HTML.
 */
import { BASE } from "../porteiro";
import { ehPedidoSeguro, type SessaoAtual } from "../sessao";
import { assinar, confere } from "./prova";

/** Registrado no Services ID da Apple e igual a `APPLE_WEB_REDIRECT_URI` no servidor: mudou aqui, muda lá. */
export const CAMINHO_DA_VOLTA = "/conta/apple-exclusao";
const NOME = "frila-apple-exclusao";
const VIDA_S = 60 * 10;
const CODIGO = /^[\x21-\x7e]{4,512}$/;

export function urlDaAutorizacao({ servicesId, origem, state }: { servicesId: string; origem: string; state: string }): string {
  const url = new URL("https://appleid.apple.com/auth/authorize");
  url.search = new URLSearchParams({
    client_id: servicesId,
    redirect_uri: new URL(`${BASE}${CAMINHO_DA_VOLTA}`, origem).toString(),
    response_type: "code",
    // Sem `scope`, a Apple deixa voltar por GET: é o que leva os cookies `SameSite=Lax` junto.
    response_mode: "query",
    state,
  }).toString();
  return url.toString();
}

function nome(seguro: boolean): string {
  return `${seguro ? "__Host-" : ""}${NOME}`;
}

/** Grava (`valor` de `valorDoPedido`) ou apaga (`null`) o pedido em andamento. */
export function cookieDaExclusao(valor: string | null, seguro: boolean): string {
  const partes = [`${nome(seguro)}=${valor ?? ""}`, "Path=/", `Max-Age=${valor ? VIDA_S : 0}`, "HttpOnly", "SameSite=Lax"];
  if (seguro) partes.push("Secure");
  return partes.join("; ");
}

export async function valorDoPedido(sessao: SessaoAtual, state: string): Promise<string> {
  const validade = String(Math.floor(Date.now() / 1000) + VIDA_S);
  return `${state}.${validade}.${await assinar(sessao, "apple", state, validade)}`;
}

function cookieDoPedido(request: Request): string | null {
  const procurado = `${nome(ehPedidoSeguro(request))}=`;
  const par = (request.headers.get("Cookie") ?? "").split(";").map((item) => item.trim()).find((item) => item.startsWith(procurado));
  return par?.slice(procurado.length) || null;
}

export function temPedidoDaExclusao(request: Request): boolean {
  return cookieDoPedido(request) !== null;
}

/** Apaga o pedido em andamento, se o navegador mandou um. */
export function apagarPedidoDaExclusao(request: Request, cabecalhos: Headers): Headers {
  if (temPedidoDaExclusao(request)) cabecalhos.append("Set-Cookie", cookieDaExclusao(null, ehPedidoSeguro(request)));
  return cabecalhos;
}

/** O `state` do pedido, só se foi assinado para esta conta e sessão e ainda está no prazo. */
export async function stateDoPedido(request: Request, sessao: SessaoAtual): Promise<string | null> {
  const [state, validade, assinatura, resto] = cookieDoPedido(request)?.split(".") ?? [];
  if (!state || !validade || !assinatura || resto !== undefined) return null;
  if (!(Number(validade) > Date.now() / 1000)) return null;
  return (await confere(sessao, assinatura, "apple", state, validade)) ? state : null;
}

export function ehCodigoDaApple(valor: string | null): valor is string {
  return valor !== null && CODIGO.test(valor);
}
