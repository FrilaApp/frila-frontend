/**
 * O aviso "Sua conta foi excluída" na entrada, logo depois da exclusão. Vai num cookie curto, lido uma vez só: no
 * endereço, um link forjado diria isso a quem não excluiu nada. Leva só o número de turnos cancelados.
 */
import { ehPedidoSeguro } from "../sessao";

const nome = (seguro: boolean) => (seguro ? "__Host-frila-excluida" : "frila-excluida");

function cookie(valor: string, segundos: number, request: Request): string {
  const seguro = ehPedidoSeguro(request);
  return `${nome(seguro)}=${valor}; Path=/; Max-Age=${segundos}; HttpOnly; SameSite=Lax${seguro ? "; Secure" : ""}`;
}

export const cookieDeExcluida = (request: Request, turnosCancelados: number) => cookie(String(turnosCancelados), 120, request);
export const apagarCookieDeExcluida = (request: Request) => cookie("", 0, request);

/** Quantos turnos a exclusão cancelou (0: nenhum, ou o servidor não disse). `null`: ninguém acabou de excluir a conta aqui. */
export function lerExcluida(request: Request): number | null {
  const valor = new RegExp(`(?:^|;\\s*)${nome(ehPedidoSeguro(request))}=(\\d{1,6})(?:;|$)`).exec(request.headers.get("Cookie") ?? "")?.[1];
  return valor === undefined ? null : Number(valor);
}
