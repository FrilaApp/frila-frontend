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

/** A pessoa está num campo, ou há algo escrito, marcado ou a corrigir: a tela não se mexe. */
export function emUso(documento: Document): boolean {
  const ativo = documento.activeElement?.tagName;
  if (ativo === "INPUT" || ativo === "TEXTAREA" || ativo === "SELECT") return true;
  return [...documento.querySelectorAll<Campo>("main input, main textarea, main select")].some(mexido);
}

type Incompleta = (dados: unknown) => boolean;
type Releitura = { antes: Record<string, unknown>; tela: string; incompleta?: Incompleta; falhou: boolean };
let emCurso: Releitura | null = null;

/** Os desvios que dizem o estado da sessão ou da conta. Os outros, numa releitura, são a falha de uma leitura. */
const DESVIO_DA_SESSAO = /\/(entrar|definir-senha|aceitar-termos|conta-mudou|conta\/suspensa|conta\/documento)(\.data)?([?#]|$)/;

/** O que o loader devolveu, também quando veio com um código (`data(...)`). */
const corpo = (resultado: unknown): unknown => {
  const embrulho = resultado as { type?: string; data?: unknown } | null;
  return embrulho?.type === "DataWithResponseInit" ? embrulho.data : resultado;
};

function falhou(releitura: Releitura, rota: string, { type, result }: DataStrategyResult): boolean {
  if (result instanceof Response && result.status >= 300 && result.status < 400) return !DESVIO_DA_SESSAO.test(result.headers.get("Location") ?? result.headers.get("X-Remix-Redirect") ?? "");
  if (type === "error") return true;
  if (rota !== releitura.tela) return false;
  const novo = corpo(result) as { estado?: string } | null;
  return novo?.estado === "indisponivel" || Boolean(releitura.incompleta?.(novo) && !releitura.incompleta(releitura.antes[rota]));
}

/** Middleware do navegador (raiz): numa releitura automática, o que falhou não toma o lugar do que está na tela. */
export async function segurarReleitura({ request }: { request: Request }, next: () => Promise<Record<string, DataStrategyResult>>) {
  const resultados = await next();
  const releitura = emCurso;
  if (!releitura || request.method !== "GET" || request.signal.aborted) return resultados;
  const falhas = Object.entries(resultados).filter(([rota, resultado]) => falhou(releitura, rota, resultado));
  releitura.falhou = falhas.length > 0;
  // Quem começou a escrever com a leitura no ar também fica com a tela como estava.
  const manter = emUso(document) ? Object.keys(resultados) : falhas.map(([rota]) => rota);
  if (manter.length === 0) return resultados;
  return { ...resultados, ...Object.fromEntries(manter.filter((rota) => rota in releitura.antes).map((rota) => [rota, { type: "data" as const, result: releitura.antes[rota] }])) };
}

type Opcoes = {
  /** A resposta do envio que está na tela. Com um envio em dúvida, nada é relido. */
  envio?: unknown;
  aCada?: number;
  /** Uma parte da leitura não veio: se antes vinha inteira, a tela fica como estava. */
  incompleta?: Incompleta;
};

/** Põe a tela na atualização automática. Uma por tela. */
export function useSeAtualiza({ envio, aCada = A_CADA_MS, incompleta }: Opcoes = {}): void {
  const releitura = useRevalidator();
  const navegando = useNavigation().state !== "idle";
  const enviando = useFetchers().some((fetcher) => fetcher.state !== "idle");
  const telas = useMatches();
  const { key: endereco } = useLocation();
  const agora = useRef({ releitura, ocupada: false, telas, aCada, incompleta });
  useEffect(() => {
    // Em dúvida (`emDuvida`, em `componentes/envio-em-duvida.tsx`, que a raiz não carrega): a chave contra repetição é a da tela.
    const duvida = Boolean((envio as { duvida?: boolean } | undefined)?.duvida);
    agora.current = { releitura, ocupada: navegando || enviando || releitura.state !== "idle" || duvida, telas, aCada, incompleta };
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
      if (fim || lendo || !aVista() || !navigator.onLine) return;
      const { releitura, ocupada, telas, incompleta } = agora.current;
      const tela = telas.at(-1);
      // Sem a leitura principal, e com o servidor dizendo que repetir não muda.
      const lido = tela?.loaderData as { estado?: string; semRepetir?: boolean } | undefined;
      if (!tela || (lido?.semRepetir && lido.estado !== "ok")) return;
      if (ocupada || emUso(document)) return agendar();
      lendo = true;
      const esta: Releitura = { antes: Object.fromEntries(telas.map((t) => [t.id, t.loaderData])), tela: tela.id, incompleta, falhou: false };
      emCurso = esta;
      try {
        await releitura.revalidate();
      } finally {
        if (emCurso === esta) emCurso = null;
        lendo = false;
        lida = Date.now();
        falhas = esta.falhou ? falhas + 1 : 0;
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
    const toques = ["pointerdown", "keydown", "scroll"];
    const voltas = ["focus", "online"];
    toques.forEach((evento) => window.addEventListener(evento, tocar, { passive: true }));
    voltas.forEach((evento) => window.addEventListener(evento, voltar));
    document.addEventListener("visibilitychange", voltar);
    agendar();
    return () => {
      fim = true;
      parar();
      toques.forEach((evento) => window.removeEventListener(evento, tocar));
      voltas.forEach((evento) => window.removeEventListener(evento, voltar));
      document.removeEventListener("visibilitychange", voltar);
    };
  }, [endereco]);
}
