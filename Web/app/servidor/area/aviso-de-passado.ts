/**
 * "O caso voltou para a fila", "Caso separado", "Caso encerrado" e a decisão de uma contestação, uma vez só: em cookie curto, lido e apagado na primeira leitura da fila. No endereço,
 * recarregar a página repetia o aviso, e um link forjado o daria a quem não passou nada.
 */
import { ACOES_COM_DUVIDA, type TelaEmDuvida } from "../../area/duvida";
import { textosDaArea } from "../../area/textos";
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

/** As situações que a fila sabe dizer: a lista é a das frases. Outra, ou nenhuma, vai como `sem`, que é nulo. */
const escrita = (situacao: string | null | undefined, frases: object) => (situacao && Object.hasOwn(frases, situacao) ? situacao : "sem");

export type CasoSeparado = { hora: string; oculto: boolean };
/** Qual dúvida o endereço pede, das que `area/duvida.ts` monta. */
export function duvidaNoEndereco(request: Request): TelaEmDuvida | null {
  const aviso = new URL(request.url).searchParams.get("aviso");
  const acao = ACOES_COM_DUVIDA.find((acao) => aviso === `${acao}-em-duvida`);
  return acao ? `${acao}_em_duvida` : null;
}

/** O caso encerrado: a hora e como está o e-mail a quem denunciou. */
export type CasoEncerradoNaFila = { hora: string; situacao: SituacaoDoEmail | "sem_destinatario" | null };
export const cookieDeEncerrado = (encerrado: CasoEncerradoNaFila, request: Request): string => cookie(`E-${escrita(encerrado.situacao, textosDaArea.acoes.respostaDepois)}-${encerrado.hora.replace(":", "")}`, 120, request);

/** A contestação decidida: o que foi, a hora e como está o e-mail à pessoa suspensa. */
export type CasoDecidido = { tipo: "reativada" | "mantida"; hora: string; situacao: SituacaoDoEmail | "sem_destinatario" | null };
export const cookieDeDecidido = (decidido: CasoDecidido, request: Request): string => cookie(`C-${decidido.tipo}-${escrita(decidido.situacao, textosDaArea.acoes.decisaoDepois)}-${decidido.hora.replace(":", "")}`, 120, request);

export const cookieDeRespondido = (respondido: RespostaNaFila, request: Request): string => cookie(`R-${respondido.tipo}-${respondido.hora.replace(":", "")}`, 120, request);

type AvisoLido = { passado: true } | { separado: CasoSeparado } | { encerrado: CasoEncerradoNaFila } | { decidido: CasoDecidido } | { respondido: RespostaNaFila };
const RESPOSTAS: RespostaNaFila["tipo"][] = ["saindo", "guardada", "respondida", "baixa"];

/** `undefined`: nem `sem`, nem uma situação da lista. */
function situacaoLida<Frases extends object>(valor: string | undefined, frases: Frases): keyof Frases | null | undefined {
  if (valor === "sem") return null;
  return valor && Object.hasOwn(frases, valor) ? (valor as keyof Frases) : undefined;
}

/** O valor do cookie, conferido parte por parte: a fila não afirma o que não está inteiro e certo. */
function avisoDe(valor: string): AvisoLido | null {
  if (valor === "1") return { passado: true };
  // Todos os outros terminam na hora de relógio, sem os dois pontos.
  const [, antes, horas, minutos] = /^(.+)-([01]\d|2[0-3])([0-5]\d)$/.exec(valor) ?? [];
  if (!antes) return null;
  const hora = `${horas}:${minutos}`;
  if (antes === "2" || antes === "3") return { separado: { oculto: antes === "2", hora } };
  const [letra, primeira, segunda, sobra] = antes.split("-");
  if (letra === "C") {
    const situacao = situacaoLida(segunda, textosDaArea.acoes.decisaoDepois);
    return (primeira === "reativada" || primeira === "mantida") && situacao !== undefined && sobra === undefined ? { decidido: { tipo: primeira, hora, situacao } } : null;
  }
  if (segunda !== undefined) return null;
  if (letra === "E") {
    const situacao = situacaoLida(primeira, textosDaArea.acoes.respostaDepois);
    return situacao === undefined ? null : { encerrado: { hora, situacao } };
  }
  const tipo = RESPOSTAS.find((tipo) => tipo === primeira);
  return letra === "R" && tipo ? { respondido: { tipo, hora } } : null;
}

/** `"torto"`: há cookie e ele não vale. Não vira aviso, e se apaga do mesmo jeito. */
export function lerAvisoDaFila(request: Request): AvisoLido | "torto" | null {
  const valor = new RegExp(`(?:^|;\\s*)${nome(ehPedidoSeguro(request))}=([^;]*)`).exec(request.headers.get("Cookie") ?? "")?.[1];
  return valor === undefined ? null : (avisoDe(valor) ?? "torto");
}
