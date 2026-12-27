/**
 * "O caso voltou para a fila", "Caso separado" e "Caso encerrado", uma vez só: em cookie curto, lido e apagado na primeira leitura da fila. No endereço,
 * recarregar a página repetia o aviso, e um link forjado o daria a quem não passou nada.
 */
import { ehPedidoSeguro } from "../sessao";
import type { SituacaoDoEmail } from "./tipos-parte-2";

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
 * A dúvida do que não tem volta (separar, encerrar) vai no endereço, e não no cookie: ali o sucesso de outra aba a
 * trocaria por uma certeza. Não leva nada do caso, e um endereço forjado só mostra a dúvida.
 */
export const FILA_COM_SEPARACAO_EM_DUVIDA = "/equipe?aviso=separar-em-duvida";
export const FILA_COM_ENCERRAMENTO_EM_DUVIDA = "/equipe?aviso=encerrar-em-duvida";
export function duvidaNoEndereco(request: Request): "separar_em_duvida" | "encerrar_em_duvida" | null {
  const aviso = new URL(request.url).searchParams.get("aviso");
  return aviso === "separar-em-duvida" ? "separar_em_duvida" : aviso === "encerrar-em-duvida" ? "encerrar_em_duvida" : null;
}

/** O caso encerrado: a hora e como está o e-mail a quem denunciou. */
export type CasoEncerradoNaFila = { hora: string; situacao: SituacaoDoEmail | "sem_destinatario" | null };
export const cookieDeEncerrado = (encerrado: CasoEncerradoNaFila, request: Request): string => cookie(`E-${encerrado.situacao ?? "sem"}-${encerrado.hora.replace(":", "")}`, 120, request);

export function lerAvisoDaFila(request: Request): { passado: true } | { separado: CasoSeparado } | { encerrado: CasoEncerradoNaFila } | null {
  const lido = new RegExp(`(?:^|;\\s*)${nome(ehPedidoSeguro(request))}=(1|[23]-\\d{4}|E-[a-z_]+-\\d{4})(?:;|$)`).exec(request.headers.get("Cookie") ?? "")?.[1];
  if (!lido) return null;
  const horaDe = (digitos: string) => `${digitos.slice(0, 2)}:${digitos.slice(2)}`;
  const [, situacao, quando] = /^E-([a-z_]+)-(\d{4})$/.exec(lido) ?? [];
  if (situacao && quando) return { encerrado: { hora: horaDe(quando), situacao: situacao === "sem" ? null : (situacao as CasoEncerradoNaFila["situacao"]) } };
  return lido === "1" ? { passado: true } : { separado: { oculto: lido.startsWith("2"), hora: horaDe(lido.slice(2)) } };
}
