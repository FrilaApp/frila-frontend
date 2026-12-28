/**
 * Envio sem internet: a tela fica como está, com o que a pessoa escreveu, e um aviso diz o que houve. Antes, a falha da
 * rede trocava a página inteira por "Algo deu errado" e o formulário se perdia (D05).
 *
 * - Sem internet nenhuma, o envio é barrado antes de sair: nada muda na tela.
 * - Com a rede caindo no meio, o envio já saiu. A tela recebe de volta o último resultado que ela já tinha: nele moram o
 *   passo do código, a lista da busca, o código do turno e a chave contra envio repetido. Vai marcado com `duvida`, para
 *   a tela guardar esses dados sem repetir o resultado de antes (`componentes/envio-em-duvida.tsx`).
 * - Se a rede cai depois, na releitura da página, ficam os dados de antes.
 * - A rota com `semDadosAntigos` é a exceção: nela, o que o servidor mandou antes não volta, nem a página nem a resposta.
 */
import { type ContextType, useCallback, useContext, useEffect, useState } from "react";
import { createPath, data, type DataStrategyResult, isRouteErrorResponse, UNSAFE_DataRouterContext, useLocation } from "react-router";

import { textos } from "../textos/pt-BR";
import { type CamposDaQueda, envioQueCaiu, soOsCampos } from "../envio-que-caiu";

type Resultados = Record<string, DataStrategyResult>;
type Aviso = keyof typeof textos.pwa.semInternet;
/**
 * Do formulário que acabou de ser enviado: `data-sem-campos` é só um botão, e a faixa não fala do que foi escrito. O envio
 * leva a marca uma vez; o de `fetcher.submit` não tem formulário e conta como com campo.
 */
let soBotao = false;
type Roteador = NonNullable<ContextType<typeof UNSAFE_DataRouterContext>>["router"];

/** A tela aberta: o middleware lê dela o que já estava na página. Só existe no navegador, depois de a página ganhar vida. */
let tela: { roteador: Roteador; avisar: (aviso: Aviso | null, semCampos?: boolean) => void } | null = null;
/** O que a página atual recebe de volta quando o envio que caiu era para outra página. */
let devolucao: Resultados | null = null;

/**
 * O erro do `fetch` quando a rede falha. Cada navegador tem a sua frase; erro de programação também é TypeError.
 * No envio, o React Router entrega o erro embrulhado em `data(erro, status)`.
 */
export function ehQuedaDaRede(resultado: unknown): boolean {
  const erro = resultado !== null && typeof resultado === "object" && "data" in resultado ? resultado.data : resultado;
  return erro instanceof TypeError && /failed to fetch|load failed|networkerror|network connection|network error/i.test(erro.message);
}

/**
 * 5xx que não veio do app (a borda, o caminho): sem o cabeçalho do app, o React Router lança a resposta com o corpo em
 * texto. Num envio, não se sabe se o pedido chegou: a tela fica, como na queda da rede.
 */
export function ehRespostaDeFora(resultado: unknown): boolean {
  return isRouteErrorResponse(resultado) && resultado.status >= 500 && typeof resultado.data === "string";
}

/** 503: o React Router não relê a página depois de um envio que falhou. */
const semResposta = (rota: string, anterior: unknown): Resultados => ({ [rota]: { type: "data", result: data(anterior, { status: 503 }) } });

/** A marca da queda. Se a rota lê o envio que caiu, os campos que ela lê ficam guardados à parte. */
function marcada(marca: object, envio: FormData | undefined, campos: CamposDaQueda | undefined) {
  if (envio && campos) envioQueCaiu.set(marca, soOsCampos(envio, campos));
  return marca;
}

/** O que cada rota diz sobre a queda, no `handle` dela. */
type Alca = {
  respostaSoMensagem?: boolean;
  /** Na queda, marca a dúvida mesmo sem resposta anterior. Como função, só para os envios que gravam alguma coisa. */
  duvidaSemResposta?: boolean | ((envio: FormData | undefined) => boolean);
  /**
   * Campos a mais na marca da queda, tirados do envio que caiu: a tela pode nem ter chegado a desenhá-lo, e a resposta
   * que ela guarda pode ser a de outra ação.
   */
  marcaDaQueda?: (envio: FormData | undefined) => object;
  /** O que entra no lugar dos dados da página quando a releitura cai. Para a tela que não pode mostrar nada antigo. */
  semDadosAntigos?: (anterior: unknown) => unknown;
  /** Na queda da releitura, os dados de antes continuam, com o que a rota acrescentar para dizer que são de antes. */
  marcaDaReleitura?: (anterior: unknown) => unknown;
  /** A tela lê o envio que caiu (`useUltimoEnvio`): quais campos. Sem isto, nada dele é guardado. */
  camposDaQueda?: CamposDaQueda;
};
const alcaDe = (roteador: Roteador, rota: string) => roteador.state.matches.find((match) => match.route.id === rota)?.route.handle as Alca | undefined;

/** Middleware do navegador (raiz): troca o erro de rede pelo que a tela já tinha. */
export async function segurarQuedaDaRede({ request }: { request: Request }, next: () => Promise<Resultados>): Promise<Resultados> {
  const envio = request.method !== "GET";
  if (envio && devolucao) {
    const resultados = devolucao;
    devolucao = null;
    return resultados;
  }
  const semCampos = soBotao;
  if (envio) soBotao = false;
  const resultados = await next();
  if (!tela || request.signal.aborted) return resultados;
  const { roteador, avisar } = tela;
  const rotas = Object.keys(resultados).filter((id) => resultados[id]?.type === "error" && (ehQuedaDaRede(resultados[id].result) || ehRespostaDeFora(resultados[id].result)));
  const [rota] = rotas;
  if (rota === undefined) {
    if (envio) avisar(null);
    return resultados;
  }
  const { navigation, location, loaderData, actionData } = roteador.state;
  // A faixa não culpa a internet da pessoa quando quem respondeu mal foi o caminho até o app.
  const deFora = ehRespostaDeFora(resultados[rota]?.result);
  const mesmaPagina = navigation.state === "idle" || navigation.location.pathname === location.pathname;

  if (!envio) {
    // Só a releitura depois de um envio. Abrir outra página sem internet segue para a tela de erro.
    const releitura = navigation.state === "idle" || (navigation.formMethod !== undefined && navigation.formMethod !== "GET");
    if (!releitura || !mesmaPagina || rotas.some((id) => loaderData[id] === undefined)) return resultados;
    avisar(deFora ? "releitura_sem_resposta" : "releitura");
    const noLugar = (id: string) => {
      const alca = alcaDe(roteador, id);
      const troca = alca?.semDadosAntigos ?? alca?.marcaDaReleitura;
      return troca ? troca(loaderData[id]) : loaderData[id];
    };
    return { ...resultados, ...Object.fromEntries(rotas.map((id) => [id, { type: "data" as const, result: noLugar(id) }])) };
  }

  avisar(deFora ? "sem_resposta" : "rede_caiu", semCampos);
  // Envio por fetcher: não é navegação, e a tela trata a falta de resposta.
  if (navigation.state !== "submitting") return semResposta(rota, undefined);
  if (mesmaPagina) {
    // Onde a resposta é só uma mensagem ("Candidatura enviada"), a do envio anterior confundiria ao lado do aviso.
    // Sem resposta anterior, a tela fica só com a faixa; a que pede `duvidaSemResposta` mostra também a caixa.
    const tela = alcaDe(roteador, rota);
    const pede = tela?.duvidaSemResposta;
    const querCaixa = typeof pede === "function" ? pede(navigation.formData) : pede;
    // Quem pede a caixa continua sem a resposta anterior: só a marca de dúvida.
    if (tela?.respostaSoMensagem) return semResposta(rota, querCaixa ? marcada({ duvida: true }, navigation.formData, tela.camposDaQueda) : undefined);
    const anterior = tela?.semDadosAntigos ? undefined : (actionData?.[rota] as object | undefined);
    // A dúvida é da intenção que caiu: a que não grava não ganha a marca por causa da resposta que já estava na tela.
    if (typeof pede === "function" && !querCaixa) return semResposta(rota, anterior);
    return semResposta(rota, anterior || querCaixa ? marcada({ ...anterior, duvida: true, ...tela?.marcaDaQueda?.(navigation.formData) }, navigation.formData, tela?.camposDaQueda) : undefined);
  }

  // O envio era para outra página (sair, pôr na equipe): volta para a atual, sem buscar nada, com o que ela já tinha.
  // O endereço do roteador já traz a base (`/app`), e o `navigate` a põe de novo: sem tirar, ia para "/app/app/…".
  const semBase = location.pathname.slice(roteador.basename?.replace(/\/$/, "").length ?? 0) || "/";
  const aqui = createPath({ ...location, pathname: semBase });
  const [dona] = Object.keys(actionData ?? {});
  const opcoes = { replace: true, preventScrollReset: true, state: location.state as unknown };
  if (dona !== undefined) {
    devolucao = semResposta(dona, alcaDe(roteador, dona)?.semDadosAntigos ? { duvida: true } : actionData?.[dona]);
    void roteador.navigate(aqui, { ...opcoes, formMethod: "post", formData: new FormData() });
  } else {
    void roteador.navigate(aqui, { ...opcoes, defaultShouldRevalidate: false });
  }
  // Desfeito este envio, o roteador ignora o resultado dele.
  return resultados;
}

/** Barra o envio sem internet antes de o React Router vê-lo. Devolve como desligar. */
export function barrarEnvioSemInternet(janela: Pick<Window, "addEventListener" | "removeEventListener">, temInternet: () => boolean, avisar: (aviso: Aviso | null) => void) {
  const aoEnviar = (evento: Event) => {
    soBotao = (evento.target as Partial<Element> | null)?.hasAttribute?.("data-sem-campos") ?? false;
    // A foto de perfil já diz, ao lado do campo, que não há internet.
    const avisaSozinho = (evento.target as Partial<Element> | null)?.hasAttribute?.("data-avisa-sem-internet");
    if (temInternet() || avisaSozinho) return avisar(null);
    evento.preventDefault();
    evento.stopPropagation();
    avisar("sem_internet");
    // Barrado: não há envio para levar a marca.
    soBotao = false;
  };
  // Na captura da janela: chega antes dos ouvintes do React, que ficam no documento.
  janela.addEventListener("submit", aoEnviar, { capture: true });
  return () => janela.removeEventListener("submit", aoEnviar, { capture: true });
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export function AvisoSemInternet() {
  // O aviso e a marca ficam juntos no estado: o mesmo aviso com outra marca é outra frase.
  const [faixa, setFaixa] = useState<{ aviso: Aviso; semCampos: boolean } | null>(null);
  const avisar = useCallback((aviso: Aviso | null, semCampos = soBotao) => setFaixa(aviso && { aviso, semCampos }), []);
  const local = useLocation();
  const roteador = useContext(UNSAFE_DataRouterContext)?.router;

  useEffect(() => barrarEnvioSemInternet(window, () => navigator.onLine, avisar), [avisar]);
  useEffect(() => {
    if (!roteador) return;
    tela = { roteador, avisar };
    return () => {
      tela = null;
    };
  }, [roteador, avisar]);
  useEffect(() => {
    const aoVoltar = () => setFaixa((atual) => (atual?.aviso === "sem_internet" ? null : atual));
    window.addEventListener("online", aoVoltar);
    return () => window.removeEventListener("online", aoVoltar);
  }, []);
  // Outra tela: o aviso era da anterior.
  useEffect(() => setFaixa(null), [local.pathname]);

  return faixa ? (
    <p role="alert" className="fixed inset-x-0 top-0 z-10 bg-tinta p-4 text-center font-semibold text-fundo">
      {(faixa.semCampos && (textos.pwa.semCampos as Partial<Record<Aviso, string>>)[faixa.aviso]) || textos.pwa.semInternet[faixa.aviso]}
    </p>
  ) : null;
}
