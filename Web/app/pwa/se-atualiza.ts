/**
 * A tela se atualiza sozinha, pela regra das listas do iPhone (`AtualizacaoAutomatica.swift`): quando a aba volta à vista
 * ou ao foco e quando a internet volta, com 30 s no mínimo desde a leitura anterior e uma leitura por vez; a que falha
 * deixa na tela o que estava. A web não recebe aviso que a acorde, então também lê de tempos em tempos, só com a aba à
 * vista e em uso. Sem JavaScript, a tela é a de sempre.
 */
import { useEffect, useRef } from "react";
import { type DataStrategyResult, useFetchers, useLocation, useMatches, useNavigation, useRevalidator } from "react-router";

export const MINIMO_MS = 30_000;
export const A_CADA_MS = 60_000;
/** Depois de falha a espera dobra, até aqui. */
export const TETO_MS = 300_000;
/** Sem toque, tecla, rolagem ou volta à aba por este tempo, a leitura periódica para: ninguém está olhando. */
export const PARADA_APOS_MS = 900_000;

type Campo = Element & { type: string; value: string; defaultValue: string; checked: boolean; defaultChecked: boolean; selectedIndex: number; options: Iterable<{ defaultSelected: boolean }> };

function mexido(campo: Campo): boolean {
  if (campo.type === "hidden") return false;
  if (campo.getAttribute("aria-invalid") === "true") return true;
  if (campo.type === "checkbox" || campo.type === "radio") return campo.checked !== campo.defaultChecked;
  // Sem opção marcada como padrão, o navegador mostra a primeira.
  if (campo.type.startsWith("select")) return campo.selectedIndex !== Math.max([...campo.options].findIndex((opcao) => opcao.defaultSelected), 0);
  return campo.value !== campo.defaultValue;
}

/**
 * A pessoa está a meio de alguma coisa: num campo, com algo escrito, marcado ou a corrigir, numa confirmação aberta, ou
 * num botão ou link em foco pelo teclado (o tocado com o dedo ou o mouse não fica com foco visível).
 */
export function emUso(documento: Document): boolean {
  const ativo = documento.activeElement;
  const nome = ativo?.tagName;
  if (nome === "INPUT" || nome === "TEXTAREA" || nome === "SELECT") return true;
  if ((nome === "BUTTON" || nome === "A" || nome === "SUMMARY") && ativo?.matches(":focus-visible")) return true;
  // Inerte: a localização está sendo lida para um envio.
  if (documento.querySelector("main details[open] form") || documento.querySelector("main [inert]")) return true;
  return [...documento.querySelectorAll<Campo>("main input, main textarea, main select")].some(mexido);
}

type Releitura = {
  antes: Record<string, unknown>;
  tela: string;
  /** Uma parte não veio. */
  falhou: boolean;
  /** Uma consulta foi negada (401, 403 ou 404): nada é aplicado, e a página abre de novo por inteiro. */
  recusada: boolean;
  /** Não veio inteira, e mesmo assim foi à tela. */
  pelaMetade: boolean;
  /** Veio inteira e ficou de fora, porque a pessoa estava a meio de alguma coisa. */
  deixada: boolean;
};
let emCurso: Releitura | null = null;

/** De quando é o que está na tela, se a última leitura não veio inteira (`null`: nunca foi lida inteira). `undefined`: sem aviso. */
let antigaDesde: number | null | undefined;
/** Esta tela abriu com uma consulta negada, e não se atualiza. */
let telaParada = false;
const ouvintes = new Set<() => void>();
function marcarAntiga(desde: number | null | undefined, parada = false) {
  if (desde === antigaDesde && parada === telaParada) return;
  antigaDesde = desde;
  telaParada = parada;
  ouvintes.forEach((ouvir) => ouvir());
}
export const informacaoAntigaDesde = () => antigaDesde;
export const atualizacaoParada = () => telaParada;
export function assinarInformacaoAntiga(ouvir: () => void) {
  ouvintes.add(ouvir);
  return () => void ouvintes.delete(ouvir);
}

/** A recarga foi pedida e a página nova ainda não chegou: a tela antiga não aceita mais nada. */
let recarregando = false;
export const paginaRecarregando = () => recarregando;
const barrarEnvio = (evento: Event) => evento.preventDefault();

/** Os envios retidos, até o pedido ser abortado ou a tela sair. */
const retidos = new Set<() => void>();
const ateSoltar = (sinal: AbortSignal) =>
  new Promise<void>((seguir) => {
    if (sinal.aborted) return seguir();
    const soltar = () => {
      retidos.delete(soltar);
      sinal.removeEventListener("abort", soltar);
      seguir();
    };
    retidos.add(soltar);
    sinal.addEventListener("abort", soltar);
  });

/** Página inteira de novo, no mesmo endereço e sem entrada nova no histórico. Se ela abrir recusada, para ali. */
function abrirDeNovo() {
  recarregando = true;
  document.addEventListener("submit", barrarEnvio, { capture: true });
  marcarAntiga(undefined, true);
  const { pathname, search, hash } = window.location;
  // Com fragmento, trocar pelo mesmo endereço só rolaria a página.
  if (hash) window.location.reload();
  else window.location.replace(pathname + search);
}

/** A pessoa saiu da tela sem a recarga ter acontecido. */
function soltarPagina() {
  recarregando = false;
  document.removeEventListener("submit", barrarEnvio, { capture: true });
  retidos.forEach((soltar) => soltar());
  marcarAntiga(undefined);
}

/** O desvio para o painel que o servidor marca quando não deu para ler agora. Os outros dizem o que mudou. */
function desvioDeFalha(destino: string): boolean {
  const { pathname, searchParams } = new URL(destino, "http://local");
  return pathname.endsWith("/painel") && searchParams.get("falha") === "1";
}

/** O que o loader devolveu, também quando veio com um código (`data(...)`). */
const corpo = (resultado: unknown): unknown => {
  const embrulho = resultado as { type?: string; data?: unknown } | null;
  return embrulho?.type === "DataWithResponseInit" ? embrulho.data : resultado;
};
/** `incompleta` e `recusada` são o que o loader diz da própria leitura (`comoFoiALeitura`, no servidor). */
type Lido = { estado?: string; incompleta?: boolean; recusada?: boolean; semRepetir?: boolean; conta?: string; semSessao?: boolean; casaId?: string | null; casa?: { id?: string } | null } | null | undefined;
const inteira = (lido: Lido) => lido?.estado !== "indisponivel" && !lido?.incompleta;
const casaDe = (lido: Lido) => lido?.casaId ?? lido?.casa?.id;
const desvioDe = (resultado: unknown) => (resultado instanceof Response && resultado.status >= 300 && resultado.status < 400 ? (resultado.headers.get("Location") ?? resultado.headers.get("X-Remix-Redirect") ?? "") : null);

function naoVeio(releitura: Releitura, rota: string, { type, result }: DataStrategyResult): boolean {
  const desvio = desvioDe(result);
  if (desvio !== null) return desvioDeFalha(desvio);
  return type === "error" || (rota === releitura.tela && !inteira(corpo(result) as Lido));
}

/** A sessão, a conta ou o acesso mudou: o que veio vale, com ou sem a pessoa a meio de alguma coisa. */
function mudouOAcesso(releitura: Releitura, rota: string, { type, result }: DataStrategyResult): boolean {
  const desvio = desvioDe(result);
  if (desvio !== null) return !desvioDeFalha(desvio);
  if (type !== "data") return false;
  const antes = releitura.antes[rota] as Lido;
  const novo = corpo(result) as Lido;
  if (antes?.conta && (novo?.conta !== antes.conta || novo?.semSessao)) return true;
  if (rota !== releitura.tela || novo?.estado === "indisponivel") return false;
  if (novo?.estado && novo.estado !== "ok" && novo.estado !== antes?.estado) return true;
  return Boolean(casaDe(antes) && casaDe(novo) !== casaDe(antes));
}

/** Middleware do navegador (raiz): a releitura automática vale inteira ou não vale. */
export async function segurarReleitura({ request }: { request: Request }, next: () => Promise<Record<string, DataStrategyResult>>) {
  // Com a recarga pedida, nenhum envio sai desta página, nem o que não passa por um formulário.
  if (recarregando && request.method !== "GET") {
    await ateSoltar(request.signal);
    // Só voltar faria o roteador chamar `next` por conta própria, e o envio sairia.
    throw request.signal.reason ?? new DOMException("Envio barrado.", "AbortError");
  }
  const resultados = await next();
  const releitura = emCurso;
  if (!releitura || request.method !== "GET" || request.signal.aborted) return resultados;
  const lidos = Object.entries(resultados);
  releitura.falhou = lidos.some(([rota, resultado]) => naoVeio(releitura, rota, resultado));
  releitura.recusada = lidos.some(([, { type, result }]) => type === "data" && Boolean((corpo(result) as Lido)?.recusada));
  // Com recusa, o que o carregador montou não vai à tela: o que ele aproveitou de antes dela pode já não valer.
  if (!releitura.recusada) {
    if (lidos.some(([rota, resultado]) => mudouOAcesso(releitura, rota, resultado))) {
      releitura.pelaMetade = releitura.falhou;
      return resultados;
    }
    if (!releitura.falhou) {
      // Quem começou a escrever, ou pôs o foco num botão, com a leitura no ar também fica com a tela como estava.
      if (!emUso(document)) return resultados;
      releitura.deixada = true;
    }
  }
  const mantidos = lidos.filter(([rota]) => rota in releitura.antes).map(([rota]) => [rota, { type: "data" as const, result: releitura.antes[rota] }]);
  return { ...resultados, ...Object.fromEntries(mantidos) };
}

type Opcoes = {
  /** A resposta do envio que está na tela. Com um envio em dúvida, nada é relido. */
  envio?: unknown;
  aCada?: number;
};

/** Põe a tela na atualização automática. Uma por tela. */
export function useSeAtualiza({ envio, aCada = A_CADA_MS }: Opcoes = {}): void {
  const releitura = useRevalidator();
  const navegando = useNavigation().state !== "idle";
  const enviando = useFetchers().some((fetcher) => fetcher.state !== "idle");
  const telas = useMatches();
  const { key: endereco } = useLocation();
  const agora = useRef({ releitura, ocupada: false, telas, aCada });
  useEffect(() => {
    // Em dúvida (`emDuvida`, em `componentes/envio-em-duvida.tsx`, que a raiz não carrega): a chave contra repetição é a da tela.
    const duvida = Boolean((envio as { duvida?: boolean } | undefined)?.duvida);
    agora.current = { releitura, ocupada: navegando || enviando || releitura.state !== "idle" || duvida, telas, aCada };
    // Uma troca de tela ou um envio interrompem a releitura: o que vier é deles.
    if (navegando) emCurso = null;
  });

  useEffect(() => {
    let relogio: ReturnType<typeof setTimeout> | undefined;
    let lida = Date.now();
    let tocada = lida;
    let falhas = 0;
    let lendo = false;
    let fim = false;
    // A abertura que já veio com recusa não se atualiza: abrir de novo daria na mesma, e quem decide é a pessoa.
    let parada = Boolean((agora.current.telas.at(-1)?.loaderData as Lido)?.recusada);
    if (parada) marcarAntiga(undefined, true);
    /** A última vez em que a tela foi lida inteira; `null`: ainda não foi. */
    let completa = inteira(agora.current.telas.at(-1)?.loaderData as Lido) ? lida : null;
    const aVista = () => document.visibilityState === "visible";
    const parar = () => {
      clearTimeout(relogio);
      relogio = undefined;
    };
    const agendar = () => {
      parar();
      if (fim || parada || lendo || !aVista() || Date.now() - tocada >= PARADA_APOS_MS) return;
      relogio = setTimeout(() => void ler(), Math.min(agora.current.aCada * 2 ** falhas, TETO_MS));
    };
    const ler = async () => {
      parar();
      // O limite sem toque vale aqui também: com falhas, o relógio foi posto antes de ele passar.
      if (fim || parada || lendo || !aVista() || Date.now() - tocada >= PARADA_APOS_MS) return;
      if (!navigator.onLine) return marcarAntiga(completa);
      const { releitura, ocupada, telas } = agora.current;
      const tela = telas.at(-1);
      // Sem a leitura principal, e com o servidor dizendo que repetir não muda.
      const lido = tela?.loaderData as Lido;
      if (!tela || (lido?.semRepetir && lido.estado !== "ok")) return;
      if (ocupada || emUso(document)) return agendar();
      lendo = true;
      const esta: Releitura = { antes: Object.fromEntries(telas.map((t) => [t.id, t.loaderData])), tela: tela.id, falhou: false, recusada: false, pelaMetade: false, deixada: false };
      emCurso = esta;
      try {
        await releitura.revalidate();
      } finally {
        if (emCurso === esta) emCurso = null;
        lendo = false;
        lida = Date.now();
        falhas = esta.falhou ? falhas + 1 : 0;
        if (!fim && esta.recusada) {
          parada = true;
          abrirDeNovo();
        } else if (!fim && !esta.deixada) {
          // Deixada de lado, a pessoa estava a meio de algo: nem falhou, nem chegou à tela.
          if (!esta.falhou) completa = lida;
          else if (esta.pelaMetade) completa = null;
          // Só uma leitura inteira tira o aviso.
          marcarAntiga(esta.falhou ? completa : undefined);
        }
        agendar();
      }
    };
    /** A aba voltou, ou a internet: lê já se a leitura anterior tem 30 s. */
    const voltar = () => {
      tocada = Date.now();
      if (!aVista()) return parar();
      if (Date.now() - lida >= MINIMO_MS) void ler();
      else if (relogio === undefined) agendar();
    };
    const tocar = () => {
      tocada = Date.now();
      if (relogio === undefined && !lendo) voltar();
    };
    /** A internet que volta não é um toque: quem saiu há muito continua sem leitura. */
    const naRede = () => {
      if (Date.now() - lida >= MINIMO_MS) void ler();
      else if (relogio === undefined) agendar();
    };
    const toques = ["pointerdown", "keydown", "scroll"];
    toques.forEach((evento) => window.addEventListener(evento, tocar, { passive: true }));
    window.addEventListener("focus", voltar);
    window.addEventListener("online", naRede);
    document.addEventListener("visibilitychange", voltar);
    agendar();
    return () => {
      fim = true;
      parar();
      soltarPagina();
      toques.forEach((evento) => window.removeEventListener(evento, tocar));
      window.removeEventListener("focus", voltar);
      window.removeEventListener("online", naRede);
      document.removeEventListener("visibilitychange", voltar);
    };
  }, [endereco]);
}
