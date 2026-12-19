/**
 * Excluir a conta de quem tem "Entrar com a Apple" (App Review 5.1.1(v)): o servidor revoga o acesso, mas precisa de
 * uma autorização NOVA. O Worker manda a pessoa à Apple com um `state` de uso único, preso num cookie `HttpOnly` de
 * vida curta junto com a conta que confirmou; a volta (`/conta/apple-exclusao`) confere os dois antes de excluir.
 * O código da Apple não é guardado nem vai a log, cookie ou HTML.
 */
import { BASE } from "../porteiro";
import { ehPedidoSeguro } from "../sessao";

/** Registrado no Services ID da Apple e igual a `APPLE_WEB_REDIRECT_URI` no servidor: mudou aqui, muda lá. */
export const CAMINHO_DA_VOLTA = "/conta/apple-exclusao";
const NOME = "frila-apple-exclusao";
const VIDA_S = 60 * 10;
const CODIGO = /^[\x21-\x7e]{4,512}$/;

export type PedidoDeExclusao = { state: string; usuarioId: string };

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

export function cookieDaExclusao(pedido: PedidoDeExclusao | null, seguro: boolean): string {
  const valor = pedido ? `${pedido.state}.${encodeURIComponent(pedido.usuarioId)}` : "";
  const partes = [`${nome(seguro)}=${valor}`, "Path=/", `Max-Age=${pedido ? VIDA_S : 0}`, "HttpOnly", "SameSite=Lax"];
  if (seguro) partes.push("Secure");
  return partes.join("; ");
}

export function lerCookieDaExclusao(request: Request): PedidoDeExclusao | null {
  const procurado = `${nome(ehPedidoSeguro(request))}=`;
  const par = (request.headers.get("Cookie") ?? "").split(";").map((item) => item.trim()).find((item) => item.startsWith(procurado));
  const [state, usuario, resto] = par?.slice(procurado.length).split(".") ?? [];
  if (!state || !usuario || resto !== undefined) return null;
  try {
    return { state, usuarioId: decodeURIComponent(usuario) };
  } catch {
    return null;
  }
}

export function ehCodigoDaApple(valor: string | null): valor is string {
  return valor !== null && CODIGO.test(valor);
}
