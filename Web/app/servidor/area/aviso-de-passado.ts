/**
 * "O caso voltou para a fila", "Caso separado", "Caso encerrado" e a decisão de uma contestação, uma vez só: em cookie curto, lido e apagado na primeira leitura da fila. No endereço,
 * recarregar a página repetia o aviso, e um link forjado o daria a quem não passou nada.
 */
import { ACOES_COM_DUVIDA, type TelaEmDuvida } from "../../area/duvida";
import { ehPedidoSeguro } from "../sessao";
import type { RespostaNaFila } from "./responder";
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
/** Qual dúvida o endereço pede, das que `area/duvida.ts` monta. */
export function duvidaNoEndereco(request: Request): TelaEmDuvida | null {
  const aviso = new URL(request.url).searchParams.get("aviso");
  const acao = ACOES_COM_DUVIDA.find((acao) => aviso === `${acao}-em-duvida`);
  return acao ? `${acao}_em_duvida` : null;
}

/** O caso encerrado: a hora e como está o e-mail a quem denunciou. */
export type CasoEncerradoNaFila = { hora: string; situacao: SituacaoDoEmail | "sem_destinatario" | null };
export const cookieDeEncerrado = (encerrado: CasoEncerradoNaFila, request: Request): string => cookie(`E-${encerrado.situacao ?? "sem"}-${encerrado.hora.replace(":", "")}`, 120, request);

/** A contestação decidida: o que foi, a hora e como está o e-mail à pessoa suspensa. */
export type CasoDecidido = { tipo: "reativada" | "mantida"; hora: string; situacao: SituacaoDoEmail | "sem_destinatario" | null };
export const cookieDeDecidido = (decidido: CasoDecidido, request: Request): string => cookie(`C-${decidido.tipo}-${decidido.situacao ?? "sem"}-${decidido.hora.replace(":", "")}`, 120, request);

export const cookieDeRespondido = (respondido: RespostaNaFila, request: Request): string => cookie(`R-${respondido.tipo}-${respondido.hora.replace(":", "")}`, 120, request);

export function lerAvisoDaFila(request: Request): { passado: true } | { separado: CasoSeparado } | { encerrado: CasoEncerradoNaFila } | { decidido: CasoDecidido } | { respondido: RespostaNaFila } | null {
  const lido = new RegExp(`(?:^|;\\s*)${nome(ehPedidoSeguro(request))}=(1|[23]-\\d{4}|E-[a-z_]+-\\d{4}|R-(?:saindo|guardada|respondida|baixa)-\\d{4}|C-(?:reativada|mantida)-[a-z_]+-\\d{4})(?:;|$)`).exec(request.headers.get("Cookie") ?? "")?.[1];
  if (!lido) return null;
  const horaDe = (digitos: string) => `${digitos.slice(0, 2)}:${digitos.slice(2)}`;
  const [, situacao, quando] = /^E-([a-z_]+)-(\d{4})$/.exec(lido) ?? [];
  const [, tipo, em] = /^R-([a-z]+)-(\d{4})$/.exec(lido) ?? [];
  const [, decisao, email, decididoAs] = /^C-([a-z]+)-([a-z_]+)-(\d{4})$/.exec(lido) ?? [];
  if (decisao && email && decididoAs) return { decidido: { tipo: decisao as CasoDecidido["tipo"], hora: horaDe(decididoAs), situacao: email === "sem" ? null : (email as CasoDecidido["situacao"]) } };
  if (tipo && em) return { respondido: { tipo: tipo as RespostaNaFila["tipo"], hora: horaDe(em) } };
  if (situacao && quando) return { encerrado: { hora: horaDe(quando), situacao: situacao === "sem" ? null : (situacao as CasoEncerradoNaFila["situacao"]) } };
  return lido === "1" ? { passado: true } : { separado: { oculto: lido.startsWith("2"), hora: horaDe(lido.slice(2)) } };
}
