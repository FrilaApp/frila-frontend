/**
 * Envio sem internet: a tela fica como está, com o que a pessoa escreveu, e um aviso diz o que houve. Antes, a falha da
 * rede trocava a página inteira por "Algo deu errado" e o formulário se perdia (D05).
 *
 * São dois casos. Sem internet nenhuma, o envio é barrado antes de sair: nada muda na tela. Com a rede caindo no meio,
 * o envio já saiu: a navegação é desfeita, e o aviso não promete que nada chegou ao servidor.
 */
import { useEffect, useState } from "react";
import { type DataStrategyResult, useLocation, useNavigate } from "react-router";

import { textos } from "../textos/pt-BR";

const REDE_CAIU = "frila:rede-caiu";
/** Se ninguém desfizer a navegação neste tempo (envio por fetcher, que não é navegação), segue a tela de erro de sempre. */
const PRAZO_PARA_DESFAZER_MS = 1000;

/**
 * O erro do `fetch` quando a rede falha. Cada navegador tem a sua frase; erro de programação também é TypeError.
 * No envio, o React Router entrega o erro embrulhado em `data(erro, status)`.
 */
export function ehQuedaDaRede(resultado: unknown): boolean {
  const erro = resultado !== null && typeof resultado === "object" && "data" in resultado ? resultado.data : resultado;
  return erro instanceof TypeError && /failed to fetch|load failed|networkerror|network connection|network error/i.test(erro.message);
}

/** Middleware do navegador (raiz): segura o erro de rede de um envio enquanto a tela desfaz a navegação. */
export async function segurarQuedaDaRede(
  { request }: { request: Request },
  next: () => Promise<Record<string, DataStrategyResult>>,
): Promise<Record<string, DataStrategyResult>> {
  const resultados = await next();
  if (request.method === "GET" || !Object.values(resultados).some((r) => r.type === "error" && ehQuedaDaRede(r.result))) return resultados;
  window.dispatchEvent(new Event(REDE_CAIU));
  // Desfeita a navegação, o roteador cancela este pedido e ignora o resultado; quem esperava o envio volta a responder.
  await new Promise<void>((seguir) => {
    if (request.signal.aborted) return seguir();
    request.signal.addEventListener("abort", () => seguir(), { once: true });
    setTimeout(seguir, PRAZO_PARA_DESFAZER_MS);
  });
  return resultados;
}

type Aviso = "sem_internet" | "rede_caiu";

/** Barra o envio sem internet antes de o React Router vê-lo. Devolve como desligar. */
export function barrarEnvioSemInternet(janela: Pick<Window, "addEventListener" | "removeEventListener">, temInternet: () => boolean, avisar: (aviso: Aviso | null) => void) {
  const aoEnviar = (evento: Event) => {
    if (temInternet()) return avisar(null);
    evento.preventDefault();
    evento.stopPropagation();
    avisar("sem_internet");
  };
  // Na captura da janela: chega antes dos ouvintes do React, que ficam no documento.
  janela.addEventListener("submit", aoEnviar, { capture: true });
  return () => janela.removeEventListener("submit", aoEnviar, { capture: true });
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export function AvisoSemInternet() {
  const [aviso, setAviso] = useState<Aviso | null>(null);
  const local = useLocation();
  const navegar = useNavigate();

  useEffect(() => barrarEnvioSemInternet(window, () => navigator.onLine, setAviso), []);
  useEffect(() => {
    const aoCair = () => {
      setAviso("rede_caiu");
      // Voltar ao mesmo endereço, sem buscar nada, desfaz o envio e deixa os campos como estão.
      void navegar(local, { replace: true, preventScrollReset: true, defaultShouldRevalidate: false, state: local.state as unknown });
    };
    const aoVoltar = () => setAviso((atual) => (atual === "sem_internet" ? null : atual));
    window.addEventListener(REDE_CAIU, aoCair);
    window.addEventListener("online", aoVoltar);
    return () => {
      window.removeEventListener(REDE_CAIU, aoCair);
      window.removeEventListener("online", aoVoltar);
    };
  }, [local, navegar]);
  // Outra tela: o aviso era da anterior.
  useEffect(() => setAviso(null), [local.pathname]);

  return aviso ? (
    <p role="alert" className="fixed inset-x-0 top-0 z-10 bg-tinta p-4 text-center font-semibold text-fundo">
      {textos.pwa.semInternet[aviso]}
    </p>
  ) : null;
}
