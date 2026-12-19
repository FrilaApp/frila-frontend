import { useEffect, useRef } from "react";
import { Form, Link, redirect, useNavigation } from "react-router";

import { cookieDaExclusao, lerCookieDaExclusao, urlDaAutorizacao } from "../../servidor/conta/apple";
import { cabecalhosDaContaExcluida, excluirConta } from "../../servidor/conta/dados";
import { appleServicesId, authDesteAmbiente, funcoesDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { cookieDoAparelho } from "../../servidor/push";
import { cookieDoDispositivo, cookiesDeSaida, ehPedidoSeguro } from "../../servidor/sessao";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/dados";

const t = textos.contaDados;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const parametros = new URL(request.url).searchParams;
  const exportar = parametros.get("exportar");
  const servicesId = appleServicesId();
  // Pedido ainda em aberto: a pessoa foi à Apple e voltou pelo botão do navegador (ou a Apple parou numa tela de erro).
  const semResposta = servicesId && lerCookieDaExclusao(request)?.usuarioId === sessao.usuarioId ? "falhou" : null;
  const apple = parametros.get("apple") ?? semResposta;
  return {
    exportar: exportar === "sem_conta" ? t.exportar.semConta : exportar === "falhou" ? t.exportar.falhou : null,
    // Como terminou a ida à Apple sem excluir (só valores conhecidos).
    voltaDaApple: apple && Object.hasOwn(t.excluir.voltaDaApple, apple) ? (apple as keyof typeof t.excluir.voltaDaApple) : null,
    // Só para avisar, antes de confirmar, que a Apple vem no meio. Quem decide é a action.
    comApple: servicesId ? (await authDesteAmbiente()?.temIdentidadeApple(sessao.acesso)) === true : false,
  };
}

/**
 * Excluir é definitivo: só com a caixa de ciência marcada. Deu certo (202, ou 401 de conta já excluída): a sessão
 * deixa de valer no servidor, os cookies (da sessão e do aparelho do push) saem e a pessoa vai para a entrada.
 * Quem tem "Entrar com a Apple" passa antes pela Apple (`apple-exclusao`); `apple=pular` exclui sem ela.
 */
export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const formulario = await request.formData();
  const intencao = String(formulario.get("intencao") ?? "");
  const seguro = ehPedidoSeguro(request);

  if (intencao === "revogar_dispositivos") {
    const auth = authDesteAmbiente();
    if (!auth) return { falhaDispositivos: "indisponivel" as const };
    const revogacao = await auth.revogarDispositivos({ acesso: sessao.acesso, visitante: sessao.visitante });
    if (!revogacao.ok && revogacao.motivo !== "sessao_invalida") {
      return { falhaDispositivos: revogacao.motivo };
    }
    const cabecalhos = new Headers();
    for (const linha of cookiesDeSaida(seguro)) cabecalhos.append("Set-Cookie", linha);
    cabecalhos.append("Set-Cookie", cookieDoDispositivo(null, seguro));
    cabecalhos.append("Set-Cookie", cookieDoAparelho(null, seguro));
    throw redirect("/entrar", { headers: cabecalhos });
  }

  if (formulario.get("ciente") !== "sim") return { falha: "sem_confirmacao" as const };

  const servicesId = appleServicesId();
  if (servicesId && formulario.get("apple") !== "pular") {
    const comApple = await authDesteAmbiente()?.temIdentidadeApple(sessao.acesso);
    if (comApple === undefined || comApple === null || !sessao.usuarioId) return { falha: "indisponivel" as const };
    if (comApple) {
      const state = crypto.randomUUID();
      throw redirect(urlDaAutorizacao({ servicesId, origem: new URL(request.url).origin, state }), {
        headers: { "Set-Cookie": cookieDaExclusao({ state, usuarioId: sessao.usuarioId }, seguro) },
      });
    }
  }

  const exclusao = await excluirConta(funcoesDoUsuario(sessao.acesso));
  if (!exclusao.ok && exclusao.motivo !== "sem_sessao") return { falha: exclusao.motivo };
  throw redirect("/entrar", { headers: cabecalhosDaContaExcluida(request) });
}

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoSecundario = "min-h-12 w-full rounded-controle border border-borda px-4 text-lg font-semibold disabled:opacity-60";

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function MinhaConta({ loaderData, actionData }: Route.ComponentProps) {
  const excluindo = useNavigation().state !== "idle";
  const { voltaDaApple, comApple } = loaderData;
  // O administrador único não exclui nem sem a Apple: aí fica só o erro, com o botão de sempre.
  const semApple = Boolean(voltaDaApple) && voltaDaApple !== "administrador_unico";
  const falha = actionData && "falha" in actionData ? actionData.falha : null;
  const avisoDaApple = useRef<HTMLParagraphElement>(null);
  useEffect(() => {
    avisoDaApple.current?.focus();
  }, [voltaDaApple]);
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-6 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>

      <Link to="/conta/aparencia" className={classeDoLink}>
        {textos.aparencia.titulo}
      </Link>

      <Link to="/definir-senha" className={classeDoLink}>
        {textos.definirSenha.alterarSenha}
      </Link>

      <section className="flex flex-col gap-3 rounded-cartao border border-borda bg-superficie p-4" aria-labelledby="titulo-exportar">
        <h2 id="titulo-exportar" className="font-titulo text-xl font-bold">
          {t.exportar.titulo}
        </h2>
        <p>{t.exportar.corpo}</p>
        {loaderData.exportar ? <p role="alert" className="font-semibold">{loaderData.exportar}</p> : null}
        {/* Recarrega a página de propósito: o navegador baixa o arquivo que a resposta traz. */}
        <Form method="post" action="/conta/meus-dados" reloadDocument>
          <button type="submit" className={classeDoSecundario}>
            {t.exportar.botao}
          </button>
        </Form>
      </section>

      <Link to="/conta/relatorio" className={classeDoLink}>
        {textos.relatorioTurnos.abrir}
      </Link>

      <section id="excluir" className="flex flex-col gap-3 rounded-cartao border border-borda p-4" aria-labelledby="titulo-excluir">
        <h2 id="titulo-excluir" className="font-titulo text-xl font-bold">
          {t.excluir.titulo}
        </h2>
        <p className="font-semibold">{t.excluir.aviso}</p>
        <p>{t.excluir.oQueAcontece}</p>
        <ul className="list-disc pl-6">
          <li>{t.excluir.anonimizacao}</li>
          <li>{t.excluir.turnos}</li>
          <li>{t.excluir.prazo}</li>
        </ul>
        {voltaDaApple && !falha ? (
          <p ref={avisoDaApple} tabIndex={-1} role="alert" className="font-semibold">
            {t.excluir.voltaDaApple[voltaDaApple]}
          </p>
        ) : null}
        {semApple ? <p>{t.excluir.semApple}</p> : null}
        {falha ? (
          <p role="alert" className="font-semibold">
            {t.excluir.erros[falha]}
          </p>
        ) : null}
        <Form method="post" className="flex flex-col gap-3">
          <label className="flex min-h-12 items-center gap-3">
            <input type="checkbox" name="ciente" value="sim" required className="size-5 shrink-0" />
            <span>{t.excluir.confirmacao}</span>
          </label>
          {comApple && !semApple ? <p>{t.excluir.passaPelaApple}</p> : null}
          {!semApple || comApple ? (
            <button type="submit" disabled={excluindo} className={classeDoSecundario}>
              {excluindo ? t.excluir.excluindo : semApple ? t.excluir.tentarComApple : t.excluir.botao}
            </button>
          ) : null}
          {semApple ? (
            <button type="submit" name="apple" value="pular" disabled={excluindo} className={classeDoSecundario}>
              {excluindo ? t.excluir.excluindo : t.excluir.excluirMesmoAssim}
            </button>
          ) : null}
        </Form>
      </section>

      <section className="flex flex-col gap-3 rounded-cartao border border-borda bg-superficie p-4" aria-labelledby="titulo-dispositivos">
        <h2 id="titulo-dispositivos" className="font-titulo text-xl font-bold">
          {t.dispositivos.titulo}
        </h2>
        <p>{t.dispositivos.corpo}</p>
        {actionData && "falhaDispositivos" in actionData && actionData.falhaDispositivos ? (
          <p role="alert" className="font-semibold">
            {t.dispositivos.erros[actionData.falhaDispositivos]}
          </p>
        ) : null}
        <Form method="post">
          <input type="hidden" name="intencao" value="revogar_dispositivos" />
          <button type="submit" disabled={excluindo} className={classeDoSecundario}>
            {excluindo ? t.dispositivos.encerrando : t.dispositivos.botao}
          </button>
        </Form>
      </section>

      {/* O mesmo Sair do início: se falhar, o /sair leva a /?sair=falhou, que mostra o aviso e oferece tentar de novo. */}
      <Form method="post" action="/sair">
        <button type="submit" className={classeDoSecundario}>
          {textos.conta.sair}
        </button>
      </Form>

      <Link to="/" className={classeDoLink}>
        {t.voltar}
      </Link>
    </main>
  );
}
