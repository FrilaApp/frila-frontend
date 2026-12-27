/**
 * "O caso voltou para a fila" e "Caso separado", uma vez só: em cookie curto, lido e apagado na primeira leitura da fila. No endereço,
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
export const apagarCookieDePassado = (request: Request): string => cookie("", 0, request);

export type CasoSeparado = { hora: string; oculto: boolean };
/**
 * A dúvida do separar vai no endereço, e não no cookie: ali o sucesso de outra aba a trocaria por uma certeza. Não leva
 * nada do caso, e um endereço forjado só mostra a dúvida.
 */
export const FILA_COM_SEPARACAO_EM_DUVIDA = "/equipe?aviso=separar-em-duvida";
export const ehSeparacaoEmDuvida = (request: Request): boolean => new URL(request.url).searchParams.get("aviso") === "separar-em-duvida";

export function lerAvisoDaFila(request: Request): { passado: true } | { separado: CasoSeparado } | null {
  const lido = new RegExp(`(?:^|;\\s*)${nome(ehPedidoSeguro(request))}=(1|[23]-\\d{4})(?:;|$)`).exec(request.headers.get("Cookie") ?? "")?.[1];
  if (!lido) return null;
  return lido === "1" ? { passado: true } : { separado: { oculto: lido.startsWith("2"), hora: `${lido.slice(2, 4)}:${lido.slice(4)}` } };
}
