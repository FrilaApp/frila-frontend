/**
 * Todo endereço que não é de outra rota. Quase sempre é um "não encontrado"; a área restrita entra por aqui para que,
 * para quem não pode vê-la, ela seja exatamente esse mesmo "não encontrado". O pedaço com as telas dela só é baixado por
 * quem o servidor deixa entrar, e não há link para ela em lugar nenhum.
 */
import { lazy, Suspense } from "react";
import { data, redirectDocument, replace, type ShouldRevalidateFunctionArgs } from "react-router";

import { apagarCookieDePassado, cookieDePassado, cookieDeSeparado, ehSeparacaoEmDuvida, FILA_COM_SEPARACAO_EM_DUVIDA, lerAvisoDaFila } from "../servidor/area/aviso-de-passado";
import { agirNaArea, carregarArea, type DadosDaArea, type RetornoDaArea } from "../servidor/area/rota";
import type { Route } from "./+types/outras";

const Tela = lazy(() => import("../area/tela"));

export const handle = {
  /** O envio que cai no navegador deixa a tela em dúvida, também no primeiro toque. */
  duvidaSemResposta: true,
  /** A tela só lê qual ação caiu. */
  camposDaQueda: ["intencao"],
  /** Sem releitura confirmada, nada do que o servidor mandou antes volta para a tela. */
  semDadosAntigos: (anterior: unknown) => ({ titulo: (anterior as DadosDaArea).titulo, tela: "sem_leitura" }),
};

export function meta({ loaderData }: Route.MetaArgs) {
  return loaderData ? [{ title: loaderData.titulo }, { name: "robots", content: "noindex" }] : [];
}

export async function loader({ context, params, request }: Route.LoaderArgs) {
  const area = await carregarArea(context, params["*"] ?? "");
  if (!area) throw data(null, { status: 404 });
  // O aviso do que aconteceu com o caso que saiu vale uma leitura.
  // A dúvida do separar vence o cookie, que se apaga. Não leva nem a fila: só o título da aba.
  if (area.tela === "fila" && ehSeparacaoEmDuvida(request)) return data({ titulo: area.titulo, tela: "separar_em_duvida" as const }, { headers: { "Set-Cookie": apagarCookieDePassado(request) } });
  const avisoDaFila = area.tela === "fila" ? lerAvisoDaFila(request) : null;
  if (avisoDaFila) return data({ ...area, ...avisoDaFila }, { headers: { "Set-Cookie": apagarCookieDePassado(request) } });
  return area;
}

export async function action({ context, params, request }: Route.ActionArgs) {
  const feito = await agirNaArea(context, params["*"] ?? "", await request.formData().catch(() => new FormData()));
  if (!feito) throw data(null, { status: 404 });
  // Sem o caso no histórico: "Voltar" não passa por ele.
  if (feito === "passado") throw replace("/equipe", { headers: { "Set-Cookie": cookieDePassado(request) } });
  // Depois de separar, documento novo: a página que abriu o caso leva o relato nos dados dela. O formulário pede a troca
  // no histórico.
  if (feito === "separar_em_duvida") throw redirectDocument(FILA_COM_SEPARACAO_EM_DUVIDA);
  if ("separado" in feito) throw redirectDocument("/equipe", { headers: { "Set-Cookie": cookieDeSeparado(feito.separado, request) } });
  return feito;
}

/** Quem denunciou vem na resposta do envio, e abrir ou conferir uma ação não grava nada: reler o caso só anotaria outra abertura. */
export function shouldRevalidate({ actionResult, defaultShouldRevalidate }: ShouldRevalidateFunctionArgs) {
  const feito = actionResult as RetornoDaArea | undefined;
  return feito?.quemDenunciou || (feito?.acao && !feito.erro) ? false : defaultShouldRevalidate;
}

export default function Outras({ loaderData, actionData }: Route.ComponentProps) {
  return (
    <Suspense fallback={null}>
      <Tela dados={loaderData} resposta={actionData} />
    </Suspense>
  );
}
