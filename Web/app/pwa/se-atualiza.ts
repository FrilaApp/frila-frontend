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
  if (documento.querySelector("main details[open] form")) return true;
  return [...documento.querySelectorAll<Campo>("main input, main textarea, main select")].some(mexido);
}

/** Junta o que veio com o que já estava, quando uma parte não veio. `null`: veio tudo, ou não há o que aproveitar. */
export type Remendar = (novo: unknown, antes: unknown) => object | null;
type Releitura = { antes: Record<string, unknown>; tela: string; remendar?: Remendar; falhou: boolean; deixada: boolean };
let emCurso: Releitura | null = null;

/** Desde quando é o que está na tela, se a última leitura não veio inteira. */
let antigaDesde: number | null = null;
const ouvintes = new Set<() => void>();
function marcarAntiga(desde: number | null) {
  if (desde === antigaDesde) return;
  antigaDesde = desde;
  ouvintes.forEach((ouvir) => ouvir());
}
export const informacaoAntigaDesde = () => antigaDesde;
export function assinarInformacaoAntiga(ouvir: () => void) {
  ouvintes.add(ouvir);
  return () => void ouvintes.delete(ouvir);
}

/** O desvio que o servidor marca quando não deu para ler agora (`?falha=1`). Os outros dizem o que mudou. */
const DESVIO_DE_FALHA = /[?&]falha=1(&|$)/;

/** O que o loader devolveu, também quando veio com um código (`data(...)`). */
const corpo = (resultado: unknown): unknown => {
  const embrulho = resultado as { type?: string; data?: unknown } | null;
  return embrulho?.type === "DataWithResponseInit" ? embrulho.data : resultado;
};
type Lido = { estado?: string; conta?: string; semSessao?: boolean; casaId?: string | null; casa?: { id?: string } | null } | null | undefined;
const casaDe = (lido: Lido) => lido?.casaId ?? lido?.casa?.id;
const desvioDe = (resultado: unknown) => (resultado instanceof Response && resultado.status >= 300 && resultado.status < 400 ? (resultado.headers.get("Location") ?? resultado.headers.get("X-Remix-Redirect") ?? "") : null);

/** A sessão, a conta ou o acesso mudou: o que veio vale, com ou sem a pessoa a meio de alguma coisa. */
function mudouOAcesso(releitura: Releitura, rota: string, { type, result }: DataStrategyResult): boolean {
  const desvio = desvioDe(result);
  if (desvio !== null) return !DESVIO_DE_FALHA.test(desvio);
  if (type !== "data") return false;
  const antes = releitura.antes[rota] as Lido;
  const novo = corpo(result) as Lido;
  if (antes?.conta && (novo?.conta !== antes.conta || novo?.semSessao)) return true;
  if (rota !== releitura.tela || novo?.estado === "indisponivel") return false;
  if (novo?.estado && novo.estado !== "ok" && novo.estado !== antes?.estado) return true;
  return Boolean(casaDe(antes) && casaDe(novo) !== casaDe(antes));
}

/** Middleware do navegador (raiz): numa releitura automática, o que não veio não toma o lugar do que está na tela. */
export async function segurarReleitura({ request }: { request: Request }, next: () => Promise<Record<string, DataStrategyResult>>) {
  const resultados = await next();
  const releitura = emCurso;
  if (!releitura || request.method !== "GET" || request.signal.aborted) return resultados;
  const lidos = Object.entries(resultados);
  if (lidos.some(([rota, resultado]) => mudouOAcesso(releitura, rota, resultado))) return resultados;
  const trocas = new Map<string, unknown>();
  for (const [rota, { type, result }] of lidos) {
    const daTela = rota === releitura.tela;
    if (type === "error" || desvioDe(result) !== null || (daTela && (corpo(result) as Lido)?.estado === "indisponivel")) {
      releitura.falhou = true;
      trocas.set(rota, releitura.antes[rota]);
    } else if (daTela) {
      const junto = releitura.remendar?.(corpo(result), releitura.antes[rota]);
      if (junto) {
        releitura.falhou = true;
        trocas.set(rota, junto);
      }
    }
  }
  // Quem começou a escrever, ou pôs o foco num botão, com a leitura no ar também fica com a tela como estava.
  if (emUso(document)) {
    releitura.deixada = true;
    for (const [rota] of lidos) trocas.set(rota, releitura.antes[rota]);
  }
  if (trocas.size === 0) return resultados;
  return { ...resultados, ...Object.fromEntries([...trocas].filter(([rota]) => rota in releitura.antes).map(([rota, result]) => [rota, { type: "data" as const, result }])) };
}

type Opcoes = {
  /** A resposta do envio que está na tela. Com um envio em dúvida, nada é relido. */
  envio?: unknown;
  aCada?: number;
  /** Quando uma parte da leitura não vem: a que já estava na tela fica, e o resto atualiza. */
  remendar?: Remendar;
};

/** Põe a tela na atualização automática. Uma por tela. */
export function useSeAtualiza({ envio, aCada = A_CADA_MS, remendar }: Opcoes = {}): void {
  const releitura = useRevalidator();
  const navegando = useNavigation().state !== "idle";
  const enviando = useFetchers().some((fetcher) => fetcher.state !== "idle");
  const telas = useMatches();
  const { key: endereco } = useLocation();
  const agora = useRef({ releitura, ocupada: false, telas, aCada, remendar });
  useEffect(() => {
    // Em dúvida (`emDuvida`, em `componentes/envio-em-duvida.tsx`, que a raiz não carrega): a chave contra repetição é a da tela.
    const duvida = Boolean((envio as { duvida?: boolean } | undefined)?.duvida);
    agora.current = { releitura, ocupada: navegando || enviando || releitura.state !== "idle" || duvida, telas, aCada, remendar };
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
    /** A última vez em que a tela veio inteira: a abertura conta. */
    let completa = lida;
    const aVista = () => document.visibilityState === "visible";
    const parar = () => {
      clearTimeout(relogio);
      relogio = undefined;
    };
    const agendar = () => {
      parar();
      if (fim || lendo || !aVista() || Date.now() - tocada >= PARADA_APOS_MS) return;
      relogio = setTimeout(() => void ler(), Math.min(agora.current.aCada * 2 ** falhas, TETO_MS));
    };
    const ler = async () => {
      parar();
      // O limite sem toque vale aqui também: com falhas, o relógio foi posto antes de ele passar.
      if (fim || lendo || !aVista() || Date.now() - tocada >= PARADA_APOS_MS) return;
      if (!navigator.onLine) return marcarAntiga(completa);
      const { releitura, ocupada, telas, remendar } = agora.current;
      const tela = telas.at(-1);
      // Sem a leitura principal, e com o servidor dizendo que repetir não muda.
      const lido = tela?.loaderData as { estado?: string; semRepetir?: boolean } | undefined;
      if (!tela || (lido?.semRepetir && lido.estado !== "ok")) return;
      if (ocupada || emUso(document)) return agendar();
      lendo = true;
      const esta: Releitura = { antes: Object.fromEntries(telas.map((t) => [t.id, t.loaderData])), tela: tela.id, remendar, falhou: false, deixada: false };
      emCurso = esta;
      try {
        await releitura.revalidate();
      } finally {
        if (emCurso === esta) emCurso = null;
        lendo = false;
        lida = Date.now();
        falhas = esta.falhou ? falhas + 1 : 0;
        // Deixada de lado porque a pessoa estava a meio de algo: nem falhou, nem chegou à tela.
        if (!fim && !esta.deixada) {
          if (!esta.falhou) completa = lida;
          marcarAntiga(esta.falhou ? completa : null);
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
      marcarAntiga(null);
      toques.forEach((evento) => window.removeEventListener(evento, tocar));
      window.removeEventListener("focus", voltar);
      window.removeEventListener("online", naRede);
      document.removeEventListener("visibilitychange", voltar);
    };
  }, [endereco]);
}
