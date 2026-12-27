/**
 * "O caso voltou para a fila", "Caso separado" e a dúvida do separar, uma vez só: em cookie curto, lido e apagado na primeira leitura da fila. No endereço,
 * recarregar a página repetia o aviso, e um link forjado o daria a quem não passou nada.
 */
import { ehPedidoSeguro } from "../sessao";

const nome = (seguro: boolean) => (seguro ? "__Host-frila-passado" : "frila-passado");

function cookie(valor: string, segundos: number, request: Request): string {
  const seguro = ehPedidoSeguro(request);
  return `${nome(seguro)}=${valor}; Path=/; Max-Age=${segundos}; HttpOnly; SameSite=Lax${seguro ? "; Secure" : ""}`;
}

export const cookieDePassado = (request: Request): string => cookie("1", 120, request);
/** O caso separado também sai da tela e do histórico; a fila diz a hora e se algo saiu do ar. */
export const cookieDeSeparado = (separado: CasoSeparado, request: Request): string => cookie(`${separado.oculto ? 2 : 3}-${separado.hora.replace(":", "")}`, 120, request);
export const cookieDeSeparacaoEmDuvida = (request: Request): string => cookie("4", 120, request);
export const apagarCookieDePassado = (request: Request): string => cookie("", 0, request);

export type CasoSeparado = { hora: string; oculto: boolean };
export function lerAvisoDaFila(request: Request): { passado: true } | { separado: CasoSeparado } | { tela: "separar_em_duvida" } | null {
  const lido = new RegExp(`(?:^|;\\s*)${nome(ehPedidoSeguro(request))}=(1|4|[23]-\\d{4})(?:;|$)`).exec(request.headers.get("Cookie") ?? "")?.[1];
  if (!lido) return null;
  if (lido === "4") return { tela: "separar_em_duvida" };
  return lido === "1" ? { passado: true } : { separado: { oculto: lido.startsWith("2"), hora: `${lido.slice(2, 4)}:${lido.slice(4)}` } };
}
