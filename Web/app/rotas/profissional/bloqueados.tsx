import { Form, Link, redirect, type ShouldRevalidateFunctionArgs, useNavigation } from "react-router";

import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { bloquearCasa, ehUuid } from "../../servidor/profissional/moderacao";
import { profissionalBloqueio } from "../../textos/profissional-bloqueio";
import { textos } from "../../textos/pt-BR";
import { carregarBloqueios } from "../moderacao";
import type { Route } from "./+types/bloqueados";

const t = { ...textos.profissional.moderacao, ...profissionalBloqueio };

export function meta() {
  return [{ title: t.tituloDosBloqueados }, { name: "robots", content: "noindex" }];
}

/** Só as casas (o lado do profissional bloqueia casas); `confirmar` abre a confirmação também sem JavaScript. */
export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const confirmar = new URL(request.url).searchParams.get("confirmar") ?? "";
  const leitura = await carregarBloqueios(apiDoUsuario(sessao), "estabelecimento");
  return { ...leitura, confirmar: ehUuid(confirmar) ? confirmar : null };
}

/**
 * Desbloqueia ou rebloqueia uma casa e relê a lista inteira do servidor: desbloquear uma casa pode desbloquear outras em
 * que as mesmas pessoas estejam. Sem `intencao`, mantém o desbloqueio direto para compatibilidade de envio POST.
 */
export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const formulario = await request.formData();
  const alvoId = String(formulario.get("alvo") ?? "");
  const nomeBruto = String(formulario.get("nome") ?? "").trim();
  const nome = nomeBruto || t.casaPadrao;
  const acao = formulario.get("intencao") === "bloquear_de_novo" ? ("bloquear" as const) : ("desbloquear" as const);
  const resultado = await bloquearCasa(api, alvoId, acao === "desbloquear", "estabelecimento");
  if (!resultado.ok) {
    if (resultado.motivo === "sem_sessao") throw redirect("/entrar");
    return { acao, erro: resultado.motivo, alvoId, nome, lista: null };
  }
  const lista = await carregarBloqueios(api, "estabelecimento");
  return { acao, erro: null, alvoId, nome, lista };
}

export function shouldRevalidate({ actionResult, defaultShouldRevalidate }: ShouldRevalidateFunctionArgs) {
  // A ação já relê a lista atualizada do servidor quando conclui.
  return actionResult && "lista" in actionResult && actionResult.lista ? false : defaultShouldRevalidate;
}

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoBotaoDestaque =
  "inline-flex min-h-12 w-full items-center justify-center rounded-controle bg-acao px-4 py-2 text-center text-xl font-bold text-sobre-acao";
const classeDoBotaoSecundario =
  "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 py-2 text-lg font-bold disabled:opacity-60";

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function Bloqueados({ loaderData, actionData }: Route.ComponentProps) {
  const enviando = useNavigation().state !== "idle";
  const lista = actionData?.lista ?? loaderData;
  const falhaAoReler = Boolean(
    actionData && !actionData.erro && (loaderData.estado !== "ok" || (actionData.lista !== null && actionData.lista.estado !== "ok")),
  );
  const bloqueios = !falhaAoReler && lista.estado === "ok" ? lista.bloqueios : [];
  const alvoConfirmado =
    !falhaAoReler && lista.estado === "ok" && loaderData.confirmar
      ? bloqueios.find((b) => b.alvoId === loaderData.confirmar) ?? null
      : null;

  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.bloqueados}</h1>

      {actionData?.erro ? <p role="alert">{t.resultado[actionData.erro]}</p> : null}

      {falhaAoReler && actionData ? (
        <p role="alert">
          {(actionData.acao === "bloquear" ? t.erroAoRelerBloqueio : t.erroAoReler).replace("{nome}", actionData.nome)}
        </p>
      ) : null}

      {!falhaAoReler && actionData && !actionData.erro && actionData.acao === "desbloquear" ? (
        <div role="status" className="flex flex-col gap-3 rounded-cartao border border-borda bg-superficie p-4">
          <p>{t.desbloqueada.replace("{nome}", actionData.nome)}</p>
          <Form method="post">
            <input type="hidden" name="alvo" value={actionData.alvoId} />
            <input type="hidden" name="nome" value={actionData.nome} />
            <input type="hidden" name="intencao" value="bloquear_de_novo" />
            <button type="submit" disabled={enviando} className={classeDoBotaoSecundario}>
              {enviando ? t.enviando : t.bloquearDeNovo.replace("{nome}", actionData.nome)}
            </button>
          </Form>
        </div>
      ) : null}

      {!falhaAoReler && actionData && !actionData.erro && actionData.acao === "bloquear" ? (
        <p role="status">{t.bloqueada}</p>
      ) : null}

      {!falhaAoReler && lista.estado !== "ok" ? <p role="alert">{t.resultado[lista.estado]}</p> : null}

      {!falhaAoReler && lista.estado === "ok" && bloqueios.length === 0 ? <p role="status">{t.nenhumBloqueio}</p> : null}

      {!falhaAoReler && lista.estado === "ok" && bloqueios.length > 0 ? (
        <>
          <p>{t.avisoBloqueados}</p>

          {alvoConfirmado ? (
            <section
              aria-labelledby="confirmar-desbloqueio"
              className="flex flex-col gap-3 rounded-cartao border border-borda bg-superficie p-4"
            >
              <p id="confirmar-desbloqueio">{t.confirmarDesbloqueio.replace("{nome}", alvoConfirmado.nome)}</p>
              <Link to="/bloqueados" className={classeDoBotaoDestaque}>
                {t.manterBloqueio}
              </Link>
              <Form method="post">
                <input type="hidden" name="alvo" value={alvoConfirmado.alvoId} />
                <input type="hidden" name="nome" value={alvoConfirmado.nome} />
                <input type="hidden" name="intencao" value="desbloquear" />
                <button type="submit" disabled={enviando} className={classeDoBotaoSecundario}>
                  {enviando ? t.enviando : t.desbloquear}
                </button>
              </Form>
            </section>
          ) : null}

          <ul className="flex flex-col gap-3">
            {bloqueios.map((b) => (
              <li
                key={b.alvoId}
                className="flex flex-wrap items-center justify-between gap-3 rounded-cartao border border-borda bg-superficie p-4"
              >
                <span className="font-semibold">{b.nome}</span>
                <Form method="get">
                  <input type="hidden" name="confirmar" value={b.alvoId} />
                  <button type="submit" className="min-h-11 px-3 font-semibold underline underline-offset-4">
                    {t.desbloquear}
                  </button>
                </Form>
              </li>
            ))}
          </ul>
        </>
      ) : null}

      <Link to="/" className={classeDoLink}>
        {t.voltar}
      </Link>
    </main>
  );
}
