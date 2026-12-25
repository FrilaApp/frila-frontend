import { useEffect, useRef, useState } from "react";
import { data, Form, Link, redirect, useNavigation } from "react-router";

import { avisandoIdaAApple, envioDaConta, vigiarIdaAApple } from "../../componentes/ida-a-apple";
import {
  apagarPedidoDaExclusao,
  cookieDaExclusao,
  stateDoPedido,
  temPedidoDaExclusao,
  urlDaAutorizacao,
  valorDoPedido,
} from "../../servidor/conta/apple";
import { PRIVACIDADE, SUPORTE, TERMOS } from "../../paginas-publicas";
import { cabecalhosDaContaExcluida, excluirContaDaSessao } from "../../servidor/conta/dados";
import { assinar, confere } from "../../servidor/conta/prova";
import { lerMinhaConta } from "../../servidor/conta";
import { appleServicesId, authDesteAmbiente, funcoesDoUsuario } from "../../servidor/deste-ambiente";
import * as desteAmbiente from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { cookieDoAparelho } from "../../servidor/push";
import { cookieDoDispositivo, cookiesDeSaida, ehPedidoSeguro } from "../../servidor/sessao";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/dados";

const t = textos.contaDados;
const DOCUMENTOS = [
  { rotulo: textos.publico.rodape.suporte, endereco: SUPORTE },
  { rotulo: textos.publico.rodape.termos, endereco: TERMOS },
  { rotulo: textos.publico.rodape.privacidade, endereco: PRIVACIDADE },
];

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const parametros = new URL(request.url).searchParams;
  const exportar = parametros.get("exportar");
  const servicesId = appleServicesId();
  // Pedido em aberto ao chegar aqui (botão Voltar, tela de erro da Apple, outra aba): ele morre agora. O aviso vai no
  // endereço, e só para quem fez o pedido.
  const lerApi = Object.keys(desteAmbiente).includes("apiDoUsuario")
    ? (desteAmbiente as { apiDoUsuario: typeof import("../../servidor/deste-ambiente").apiDoUsuario }).apiDoUsuario
    : null;
  const [daSessao, comApple, conta] = await Promise.all([
    servicesId && temPedidoDaExclusao(request) ? stateDoPedido(request, sessao) : Promise.resolve(null),
    servicesId ? authDesteAmbiente()?.temIdentidadeApple(sessao.acesso) : Promise.resolve(false),
    lerApi ? lerMinhaConta(lerApi(sessao)) : Promise.resolve(null),
  ]);
  if (servicesId && temPedidoDaExclusao(request)) {
    throw redirect(daSessao !== null ? "/conta?apple=falhou#excluir" : "/conta", { headers: apagarPedidoDaExclusao(request, new Headers()) });
  }
  const apple = servicesId ? parametros.get("apple") : null;
  return {
    exportar: exportar === "sem_conta" ? t.exportar.semConta : exportar === "falhou" ? t.exportar.falhou : null,
    // Como terminou a ida à Apple sem excluir (só valores conhecidos).
    voltaDaApple: apple && Object.hasOwn(t.excluir.voltaDaApple, apple) ? (apple as keyof typeof t.excluir.voltaDaApple) : null,
    // Um envio anterior foi barrado porque a tela era de outra conta ou sessão.
    sessaoMudou: parametros.get("sessao") === "mudou",
    // Vai escondida no formulário que exclui: diz para qual conta e sessão esta tela foi montada.
    tela: await assinar(sessao, "tela"),
    // Só para avisar, antes de confirmar, que a Apple vem no meio. Quem decide é a action.
    comApple: comApple === true,
    ehProfissional: conta?.estado === "ok" && conta.perfil === "profissional",
  };
}

/**
 * Excluir é definitivo: só com a caixa de ciência marcada e enviado pela mesma conta e sessão que abriram a tela (outra
 * aba pode ter trocado de conta). Deu certo (202, ou 401 de conta já excluída): a sessão
 * deixa de valer no servidor, os cookies (da sessão e do aparelho do push) saem e a pessoa vai para a entrada.
 * Quem tem "Entrar com a Apple" passa antes pela Apple (`apple-exclusao`); `apple=pular` exclui sem ela.
 */
export async function action({ context, request }: Route.ActionArgs) {
  const formulario = await request.formData();
  const intencao = String(formulario.get("intencao") ?? "");
  const sessao = exigirSessao(context, intencao === "revogar_dispositivos" ? "envio" : "exclusao");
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
    throw redirect("/entrar", { headers: apagarPedidoDaExclusao(request, cabecalhos) });
  }

  // Um envio novo acaba com o pedido à Apple que estivesse em andamento, mesmo quando não exclui.
  const falhou = <Motivo extends string>(falha: Motivo) =>
    temPedidoDaExclusao(request) ? data({ falha }, { headers: apagarPedidoDaExclusao(request, new Headers()) }) : { falha };

  if (formulario.get("ciente") !== "sim") return falhou("sem_confirmacao");
  if (!(await confere(sessao, String(formulario.get("tela") ?? ""), "tela"))) {
    throw redirect("/conta?sessao=mudou#excluir", { headers: apagarPedidoDaExclusao(request, new Headers()) });
  }

  const servicesId = appleServicesId();
  if (servicesId && formulario.get("apple") !== "pular") {
    const comApple = await authDesteAmbiente()?.temIdentidadeApple(sessao.acesso);
    if (comApple === undefined || comApple === null) return falhou("indisponivel");
    if (comApple) {
      const state = crypto.randomUUID();
      throw redirect(urlDaAutorizacao({ servicesId, origem: new URL(request.url).origin, state }), {
        headers: { "Set-Cookie": cookieDaExclusao(await valorDoPedido(sessao, state), seguro) },
      });
    }
  }

  const exclusao = await excluirContaDaSessao(funcoesDoUsuario(sessao.acesso), authDesteAmbiente(), sessao.acesso);
  if (!exclusao.ok) return falhou(exclusao.motivo);
  throw redirect("/entrar", { headers: cabecalhosDaContaExcluida(request, exclusao.turnosCancelados) });
}

/** Só com JavaScript: o envio é o mesmo, e a tela fica sabendo quando o servidor mandou a pessoa à Apple. */
export function clientAction({ serverAction }: Route.ClientActionArgs) {
  return avisandoIdaAApple(serverAction);
}

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoSecundario = "min-h-12 w-full rounded-controle border border-borda px-4 text-lg font-semibold disabled:opacity-60";

/** O texto como está, com o nome da Política virando link: quem é mandado à seção 6 precisa chegar nela. */
function ComLinkDaPolitica({ texto }: { texto: string }) {
  const nome = textos.publico.rodape.privacidade;
  const [antes, ...depois] = texto.split(nome);
  return depois.length === 0 ? texto : (
    <>
      {antes}
      <a href={PRIVACIDADE} target="_blank" rel="noreferrer" aria-label={`${nome} (${t.abreEmOutraAba})`} className="font-semibold underline underline-offset-4">
        {nome}
      </a>
      {depois.join(nome)}
    </>
  );
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function MinhaConta({ loaderData, actionData }: Route.ComponentProps) {
  const enviado = useNavigation().formData;
  const [parado, setParado] = useState<FormData | null>(null);
  const [vezesParado, setVezesParado] = useState(0);
  // A vigia é uma só enquanto a tela existe: refeita a cada envio, perderia uma resposta que chega antes do redesenho.
  const ultimoEnvio = useRef(enviado);
  useEffect(() => {
    ultimoEnvio.current = enviado;
  }, [enviado]);
  useEffect(
    () =>
      vigiarIdaAApple(window, document, () => {
        setParado(ultimoEnvio.current ?? null);
        setVezesParado((vezes) => vezes + 1);
      }),
    [],
  );
  const { excluindo, encerrando, ficouNaPagina } = envioDaConta(enviado, parado);
  const { voltaDaApple, comApple, sessaoMudou, tela } = loaderData;
  // O administrador único não exclui nem sem a Apple: aí fica só o erro, com o botão de sempre.
  // Se a página só ficou aqui (janela da Apple fechada), "mesmo assim" espera a segunda vez: na primeira pode ser engano.
  const semApple = vezesParado >= 2 || (Boolean(voltaDaApple) && voltaDaApple !== "administrador_unico");
  const falha = !ficouNaPagina && actionData && "falha" in actionData ? actionData.falha : null;
  const aviso = ficouNaPagina
    ? t.excluir.janelaDaAppleFechou
    : sessaoMudou
      ? t.excluir.sessaoMudou
      : voltaDaApple
        ? t.excluir.voltaDaApple[voltaDaApple]
        : null;
  const paragrafoDoAviso = useRef<HTMLParagraphElement>(null);
  useEffect(() => {
    paragrafoDoAviso.current?.focus();
  }, [aviso, tela]);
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

      {loaderData.ehProfissional ? (
        <Link to="/bloqueados" className={classeDoLink}>
          {textos.profissional.moderacao.bloqueados}
        </Link>
      ) : null}

      <section className="flex flex-col gap-1" aria-labelledby="titulo-ajuda">
        <h2 id="titulo-ajuda" className="font-titulo text-xl font-bold">
          {t.ajuda}
        </h2>
        {DOCUMENTOS.map(({ rotulo, endereco }) => (
          <a key={endereco} href={endereco} target="_blank" rel="noreferrer" aria-label={`${rotulo} (${t.abreEmOutraAba})`} className={`${classeDoLink} self-start`}>
            {rotulo}
          </a>
        ))}
      </section>

      <section id="excluir" className="flex flex-col gap-3 rounded-cartao border border-borda p-4" aria-labelledby="titulo-excluir">
        <h2 id="titulo-excluir" className="font-titulo text-xl font-bold">
          {t.excluir.titulo}
        </h2>
        <p className="font-semibold">{t.excluir.aviso}</p>
        <p>{t.excluir.oQueAcontece}</p>
        <ul className="list-disc pl-6">
          <li>
            <ComLinkDaPolitica texto={t.excluir.anonimizacao} />
          </li>
          <li>{t.excluir.turnos}</li>
          <li>{t.excluir.prazo}</li>
        </ul>
        {aviso && !falha ? (
          <p ref={paragrafoDoAviso} tabIndex={-1} role="alert" className="font-semibold">
            {aviso}
          </p>
        ) : null}
        {semApple ? <p>{t.excluir.semApple}</p> : null}
        {falha ? (
          <p role="alert" className="font-semibold">
            {t.excluir.erros[falha]}
          </p>
        ) : null}
        {/* A chave desmarca a caixa quando a tela passa a ser de outra conta ou sessão. */}
        <Form key={tela} method="post" className="flex flex-col gap-3">
          <input type="hidden" name="tela" value={tela} />
          <label className="flex min-h-12 items-center gap-3">
            <input type="checkbox" name="ciente" value="sim" required className="size-5 shrink-0" />
            <span>{t.excluir.confirmacao}</span>
          </label>
          {comApple && !semApple ? <p>{t.excluir.passaPelaApple}</p> : null}
          {!semApple || comApple || ficouNaPagina ? (
            <button type="submit" disabled={excluindo} className={classeDoSecundario}>
              {excluindo ? t.excluir.excluindo : semApple || ficouNaPagina ? t.excluir.tentarComApple : t.excluir.botao}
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
          <button type="submit" disabled={encerrando} className={classeDoSecundario}>
            {encerrando ? t.dispositivos.encerrando : t.dispositivos.botao}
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
