/**
 * "O caso voltou para a fila", uma vez só: em cookie curto, lido e apagado na primeira leitura da fila. No endereço,
 * recarregar a página repetia o aviso, e um link forjado o daria a quem não passou nada.
 */
import { ehPedidoSeguro } from "../sessao";

const nome = (seguro: boolean) => (seguro ? "__Host-frila-passado" : "frila-passado");

function cookie(valor: string, segundos: number, request: Request): string {
  const seguro = ehPedidoSeguro(request);
  return `${nome(seguro)}=${valor}; Path=/; Max-Age=${segundos}; HttpOnly; SameSite=Lax${seguro ? "; Secure" : ""}`;
}

export const cookieDePassado = (request: Request): string => cookie("1", 120, request);
export const apagarCookieDePassado = (request: Request): string => cookie("", 0, request);
export const lerPassado = (request: Request): boolean => new RegExp(`(?:^|;\\s*)${nome(ehPedidoSeguro(request))}=1(?:;|$)`).test(request.headers.get("Cookie") ?? "");
