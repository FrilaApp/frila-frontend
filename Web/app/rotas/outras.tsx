/**
 * Todo endereço que não é de outra rota. Quase sempre é um "não encontrado"; a área restrita entra por aqui para que,
 * para quem não pode vê-la, ela seja exatamente esse mesmo "não encontrado". O pedaço com as telas dela só é baixado por
 * quem o servidor deixa entrar, e não há link para ela em lugar nenhum.
 */
import { lazy, Suspense } from "react";
import { data } from "react-router";

import { agirNaArea, carregarArea } from "../servidor/area/rota";
import type { Route } from "./+types/outras";

const Tela = lazy(() => import("../area/tela"));

/** O envio que cai no navegador deixa a tela em dúvida, também no primeiro toque. */
export const handle = { duvidaSemResposta: true };

export function meta({ loaderData }: Route.MetaArgs) {
  return loaderData ? [{ title: loaderData.titulo }, { name: "robots", content: "noindex" }] : [];
}

export async function loader({ context, params }: Route.LoaderArgs) {
  const area = await carregarArea(context, params["*"] ?? "");
  if (!area) throw data(null, { status: 404 });
  return area;
}

export async function action({ context, params, request }: Route.ActionArgs) {
  const feito = await agirNaArea(context, params["*"] ?? "", await request.formData().catch(() => new FormData()));
  if (!feito) throw data(null, { status: 404 });
  return feito;
}

export default function Outras({ loaderData, actionData }: Route.ComponentProps) {
  return (
    <Suspense fallback={null}>
      <Tela dados={loaderData} resposta={actionData} />
    </Suspense>
  );
}
