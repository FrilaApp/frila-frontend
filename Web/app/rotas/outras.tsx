/**
 * Todo endereço que não é de outra rota. Quase sempre é um "não encontrado"; a área restrita entra por aqui para que,
 * para quem não pode vê-la, ela seja exatamente esse mesmo "não encontrado". O pedaço com as telas dela só é baixado por
 * quem o servidor deixa entrar, e não há link para ela em lugar nenhum.
 */
import { lazy, Suspense } from "react";
import { data, Link, redirectDocument, replace, type ShouldRevalidateFunctionArgs, useLocation } from "react-router";

import { enderecoDaDuvida } from "../area/duvida";
import { apagarCookieDePassado, cookieDeDecidido, cookieDeEncerrado, cookieDePassado, cookieDeRespondido, cookieDeSeparado, duvidaNoEndereco, lerAvisoDaFila } from "../servidor/area/aviso-de-passado";
import { ErroGeral } from "../componentes/erro-de-formulario";
import { textos } from "../textos/pt-BR";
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
  // A dúvida vence o cookie, que se apaga, e o pedido de código ou de termo, que vem depois dela. Só o título da aba.
  const duvida = area.tela === "caso" || area.tela === "resposta" ? null : duvidaNoEndereco(request);
  if (duvida) return data({ titulo: area.titulo, tela: duvida }, { headers: { "Set-Cookie": apagarCookieDePassado(request) } });
  // Cada aviso é da sua aba: o do Responder não se gasta na fila, nem o contrário.
  const lido = area.tela === "fila" || area.tela === "responder" ? lerAvisoDaFila(request) : null;
  // O que não vale sai do navegador sem virar aviso, na aba que o ler primeiro.
  if (lido === "torto") return data(area, { headers: { "Set-Cookie": apagarCookieDePassado(request) } });
  const avisoDaFila = lido && "respondido" in lido === (area.tela === "responder") ? lido : null;
  if (avisoDaFila) return data({ ...area, ...avisoDaFila }, { headers: { "Set-Cookie": apagarCookieDePassado(request) } });
  return area;
}

export async function action({ context, params, request }: Route.ActionArgs) {
  const feito = await agirNaArea(context, params["*"] ?? "", await request.formData().catch(() => new FormData()));
  if (!feito) throw data(null, { status: 404 });
  // Sem o caso no histórico: "Voltar" não passa por ele.
  if (feito === "passado") throw replace("/equipe", { headers: { "Set-Cookie": cookieDePassado(request) } });
  // Depois de separar, encerrar ou decidir uma contestação, e de qualquer dúvida, documento novo: a página que abriu o caso leva o relato nos
  // dados dela. O formulário pede a troca no histórico.
  if ("duvida" in feito) throw redirectDocument(enderecoDaDuvida(feito.duvida));
  if ("respondido" in feito) throw redirectDocument("/equipe/responder", { headers: { "Set-Cookie": cookieDeRespondido(feito.respondido, request) } });
  if ("separado" in feito) throw redirectDocument("/equipe", { headers: { "Set-Cookie": cookieDeSeparado(feito.separado, request) } });
  if ("encerrado" in feito) throw redirectDocument("/equipe", { headers: { "Set-Cookie": cookieDeEncerrado(feito.encerrado, request) } });
  if ("decidido" in feito) throw redirectDocument("/equipe", { headers: { "Set-Cookie": cookieDeDecidido(feito.decidido, request) } });
  return feito;
}

/** Quem denunciou vem na resposta do envio, e abrir ou conferir uma ação não grava nada: reler o caso só anotaria outra abertura. */
export function shouldRevalidate({ actionResult, defaultShouldRevalidate }: ShouldRevalidateFunctionArgs) {
  const feito = actionResult as RetornoDaArea | undefined;
  return feito?.quemDenunciou || ((feito?.acao ?? feito?.passoDaResposta) && !feito?.erro) ? false : defaultShouldRevalidate;
}

/**
 * O que sai se o pedaço da área não carregar no Worker (status 500): sem isto, a página vinha em branco. O nome da área
 * vem dos dados, para não ir ao pacote público; nada do caso entra aqui.
 */
function NaoAbriu({ titulo }: { titulo: string }) {
  const { pathname, search } = useLocation();
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{titulo}</p>
      <ErroGeral titulo={textos.erro.paginaNaoAbriu} />
      {/* O endereço inteiro: a dúvida de um envio vai nele. */}
      <Link to={{ pathname, search }} reloadDocument className="inline-flex min-h-11 items-center self-start font-semibold underline underline-offset-4">
        {textos.erro.recarregar}
      </Link>
    </main>
  );
}

export default function Outras({ loaderData, actionData }: Route.ComponentProps) {
  return (
    // Só na resposta do servidor: no navegador o pedaço chega logo, e a frase piscaria na carga normal.
    <Suspense fallback={typeof window === "undefined" ? <NaoAbriu titulo={loaderData.titulo} /> : null}>
      <Tela dados={loaderData} resposta={actionData} />
    </Suspense>
  );
}
