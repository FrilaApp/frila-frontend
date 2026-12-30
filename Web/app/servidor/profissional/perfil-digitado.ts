/**
 * O que a pessoa tinha digitado numa aba aberta antes desta versão. Essa aba não diz o que a tela mostrava, então nada é
 * gravado e a página vem de novo; o texto atravessa a recarga num cookie que vence em um minuto e só vale para quem o
 * digitou. `HttpOnly`: o JavaScript da página não o lê.
 */
import { cookiesDoPedido, ehPedidoSeguro } from "../sessao";

export type Digitado = { apresentacao: string; ondeTrabalhei: string };

/** Um cookie por texto: cada um, no limite da tela e com letra de três bytes, cabe nos 4 KB que o navegador aceita. */
const COOKIES = [
  ["apresentacao", "frila-digitado-sobre"],
  ["ondeTrabalhei", "frila-digitado-onde"],
] as const;
const MAXIMO_DO_VALOR = 3900;

const nomeNoPedido = (base: string, request: Request) => (ehPedidoSeguro(request) ? `__Host-${base}` : base);
const linha = (nome: string, valor: string, segundos: number, request: Request) =>
  `${nome}=${valor}; Path=/; Max-Age=${segundos}; HttpOnly; SameSite=Lax${ehPedidoSeguro(request) ? "; Secure" : ""}`;

const escrever = (valor: unknown) =>
  btoa(String.fromCharCode(...new TextEncoder().encode(JSON.stringify(valor))))
    .replaceAll("+", "-")
    .replaceAll("/", "_")
    .replace(/=+$/, "");

function ler(valor: string): unknown {
  try {
    const binario = atob(valor.replaceAll("-", "+").replaceAll("_", "/"));
    return JSON.parse(new TextDecoder().decode(Uint8Array.from(binario, (c) => c.charCodeAt(0)))) as unknown;
  } catch {
    return null;
  }
}

/** As linhas `Set-Cookie` que levam o texto até a próxima página. Texto maior do que a tela aceita não vai. */
export function guardarDigitado(request: Request, usuarioId: string | null, digitado: Digitado): string[] {
  if (!usuarioId) return [];
  return COOKIES.flatMap(([campo, base]) => {
    const valor = escrever([usuarioId, digitado[campo].replace(/\r\n?/g, "\n")]);
    return valor.length > MAXIMO_DO_VALOR ? [] : [linha(nomeNoPedido(base, request), valor, 60, request)];
  });
}

export function lerDigitado(request: Request, usuarioId: string | null): Partial<Digitado> | undefined {
  if (!usuarioId) return undefined;
  const cookies = cookiesDoPedido(request);
  const lidos = COOKIES.flatMap(([campo, base]) => {
    const guardado = ler(cookies.get(nomeNoPedido(base, request)) ?? "");
    return Array.isArray(guardado) && guardado[0] === usuarioId && typeof guardado[1] === "string" ? [[campo, guardado[1]] as const] : [];
  });
  return lidos.length > 0 ? Object.fromEntries(lidos) : undefined;
}
