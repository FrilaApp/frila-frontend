/**
 * O aviso "Sua conta foi excluída" na entrada, logo depois da exclusão. Vai em cookies curtos, lidos uma vez só: no
 * endereço, um link forjado diria isso a quem não excluiu nada. A contagem de turnos cancelados tem o seu, gravado só
 * quando há o que contar: num envio duplo, a segunda resposta diz zero e apagaria o número da primeira.
 */
import { ehPedidoSeguro } from "../sessao";

const EXCLUIDA = "frila-excluida";
const TURNOS = "frila-excluida-turnos";
const nome = (base: string, seguro: boolean) => (seguro ? `__Host-${base}` : base);

function cookie(base: string, valor: string, segundos: number, request: Request): string {
  const seguro = ehPedidoSeguro(request);
  return `${nome(base, seguro)}=${valor}; Path=/; Max-Age=${segundos}; HttpOnly; SameSite=Lax${seguro ? "; Secure" : ""}`;
}

function ler(base: string, request: Request): number | null {
  const valor = new RegExp(`(?:^|;\\s*)${nome(base, ehPedidoSeguro(request))}=(\\d{1,6})(?:;|$)`).exec(request.headers.get("Cookie") ?? "")?.[1];
  return valor === undefined ? null : Number(valor);
}

export const cookiesDeExcluida = (request: Request, turnosCancelados: number): string[] => [
  cookie(EXCLUIDA, "1", 120, request),
  ...(turnosCancelados > 0 ? [cookie(TURNOS, String(turnosCancelados), 120, request)] : []),
];
export const apagarCookiesDeExcluida = (request: Request): string[] => [EXCLUIDA, TURNOS].map((base) => cookie(base, "", 0, request));

/** Quantos turnos a exclusão cancelou (0: nenhum, ou o servidor não disse). `null`: ninguém acabou de excluir a conta aqui. */
export const lerExcluida = (request: Request): number | null => (ler(EXCLUIDA, request) === null ? null : (ler(TURNOS, request) ?? 0));
