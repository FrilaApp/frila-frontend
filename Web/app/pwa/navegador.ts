/**
 * O lado do navegador da instalação (só roda no navegador, a partir da raiz):
 * registra o service worker e guarda o pedido de instalação do Chrome para o botão da tela /instalar.
 */
import { useSyncExternalStore } from "react";

import { lerPlataforma, type Plataforma } from "./plataforma";

/** O evento `beforeinstallprompt` (Chrome e afins; não existe no iPhone). */
type PedidoDeInstalacao = Event & { prompt: () => Promise<void>; userChoice: Promise<{ outcome: "accepted" | "dismissed" }> };

let pedidoGuardado: PedidoDeInstalacao | null = null;
let instalouAgora = false;
let comecou = false;
const ouvintes = new Set<() => void>();
const avisar = () => ouvintes.forEach((o) => o());
const assinar = (o: () => void) => {
  ouvintes.add(o);
  return () => ouvintes.delete(o);
};
const nada = () => () => undefined;
const falso = () => false;
const nulo = () => null;
const snap = <T,>(ler: () => T): T | null => useSyncExternalStore(nada, ler, nulo);

export function comecarNoNavegador(d?: { trocar?: string; avisosLegado?: boolean }): void {
  const sw = navigator?.serviceWorker;
  if (d?.trocar || d?.avisosLegado) sw?.ready.then((r) => r.active?.postMessage(d)).catch(nulo);
  if (comecou) return;
  comecou = true;
  addEventListener("beforeinstallprompt", (e) => {
    e.preventDefault();
    pedidoGuardado = e as PedidoDeInstalacao;
    avisar();
  });
  addEventListener("appinstalled", () => {
    pedidoGuardado = null;
    instalouAgora = true;
    avisar();
  });
  if (import.meta.env.PROD && sw) sw.register("/app/sw.js", { scope: "/app/" }).catch(nulo);
}

export async function pedirInstalacao(): Promise<boolean> {
  const pedido = pedidoGuardado;
  if (!pedido) return false;
  pedidoGuardado = null;
  avisar();
  await pedido.prompt();
  return (await pedido.userChoice).outcome === "accepted";
}

export const usePodeInstalar = () => useSyncExternalStore(assinar, () => pedidoGuardado !== null, falso);
export const useInstalouAgora = () => useSyncExternalStore(assinar, () => instalouAgora, falso);

export function usePlataforma(): Plataforma | null {
  return snap(() => {
    const s = navigator as Navigator & { standalone?: boolean };
    return lerPlataforma(s.userAgent, { instalada: matchMedia("(display-mode: standalone)").matches || Boolean(s.standalone), toque: s.maxTouchPoints > 1 });
  });
}

export const useAgente = () => snap(() => navigator.userAgent);
export const useOrigem = () => snap(() => location.origin);
