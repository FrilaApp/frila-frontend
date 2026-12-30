import { data, Form, Link, redirect, useNavigation } from "react-router";

import { semRepetir } from "../../servidor/sessao";
import { falhaAoLer } from "../../textos/falha-ao-ler";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { NaoDeuParaConferir, TentarDeNovo } from "../../componentes/tentar-de-novo";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { registrarEvento } from "../../servidor/eventos";
import { exigirSessao } from "../../servidor/guarda";
import { candidatar, listarMinhasCandidaturas, retirarCandidatura, situacoesDasCandidaturas } from "../../servidor/profissional/candidaturas";
import { formatarDistanciaDaVaga, formatarPeriodo, formatarValor } from "../../servidor/profissional/formato";
import { listarMeusTurnos } from "../../servidor/profissional/turnos";
import { aceitaCandidatura, lerVaga } from "../../servidor/profissional/vagas";
import { enderecoNaTela, nomeNaTela, semMarca } from "../../servidor/removido";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { duvidaNaConta } from "../../textos/envio-em-duvida-pessoa";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/vaga";

const t = textos.profissional.vaga;
const tv = textos.profissional.vagas;

/**
 * A resposta desta tela é só uma mensagem: se a rede cai no envio seguinte, a antiga não volta (ver sem-internet.tsx). O
 * envio sem resposta, o primeiro também, mostra a caixa de onde conferir, e não só a faixa.
 */
export const handle = { respostaSoMensagem: true, duvidaSemResposta: true };

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** Detalhe da vaga. O que aparece (endereço incluso) é o que o servidor devolve para esta pessoa. */
export async function loader({ context, params }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const [leitura, minhas] = await Promise.all([lerVaga(api, params.vagaId), listarMinhasCandidaturas(api)]);
  if (leitura.estado === "nao_encontrada") {
    // O servidor pode deixar de mostrar a vaga a quem tem turno nela, e "não encontrada" faria a pessoa achar que o turno
    // caiu. O turno dela diz a situação de verdade.
    const meus = await listarMeusTurnos(api);
    // Sem a leitura dos turnos, também não dá para dizer que a vaga sumiu.
    if (meus.estado !== "ok") {
      return { estado: meus.estado === "conta_suspensa" ? meus.estado : ("nao_conferida" as const), vaga: null, candidatura: null };
    }
    const nesta = meus.turnos.filter((turno) => turno.vaga.id === params.vagaId);
    const turno = nesta.find(({ estado }) => estado === "confirmada") ?? nesta[0];
    if (turno) throw redirect(`/turnos/${turno.id}`);
    return data({ estado: "nao_encontrada" as const, vaga: null, candidatura: null }, { status: 404 });
  }
  if (leitura.estado !== "ok") {
    return { estado: leitura.estado, vaga: null, candidatura: null };
  }
  const vaga = leitura.vaga;
  registrarEvento(sessao, "vaga_detalhe_aberto", { vaga_id: vaga.id });
  const itens: Array<string | null> = [
    vaga.inclusos.inclui_refeicao ? t.refeicao : null,
    vaga.inclusos.inclui_transporte ? t.transporte : null,
    vaga.inclusos.exige_material_proprio ? t.materialProprio : null,
  ];
  const inclusos = itens.filter((item): item is string => item !== null);
  // A candidatura mais recente desta pessoa nesta vaga. Se a lista não vier, a tela diz que não conferiu e não oferece candidatar.
  const candidatura =
    minhas.estado === "ok"
      ? (minhas.candidaturas
          .filter((c) => c.vaga.id === vaga.id)
          .sort((a, b) => b.criada_em.localeCompare(a.criada_em))[0] ?? null)
      : null;
  // Aceita e os turnos sem leitura: a frase dela já diz que não deu para conferir; falta oferecer ler de novo.
  let aceitaSemLeitura = false;
  const situacoes = candidatura ? await situacoesDasCandidaturas(api, [candidatura], () => (aceitaSemLeitura = true)) : null;
  const situacao = candidatura ? situacoes?.get(candidatura.id) : undefined;
  const aberta = aceitaCandidatura(vaga);
  let turnoId: string | null = situacao === "aceita" ? (candidatura?.turno_id ?? null) : null;
  let turnoCanceladoId: string | null = situacao?.startsWith("cancelada") ? (candidatura?.turno_id ?? null) : null;
  let naoConferida = minhas.estado === "indisponivel";
  // Quando não há candidatura pendente nem aceita, confere se a pessoa já tem turno confirmado/cumprido nesta vaga
  // (ex.: urgência, chamada direta, ou candidatura anterior retirada seguida de chamada direta).
  if (candidatura?.estado !== "pendente" && candidatura?.estado !== "aceita") {
    const meus = await listarMeusTurnos(api);
    naoConferida ||= meus.estado === "indisponivel";
    const nesta = meus.estado === "ok" ? meus.turnos.filter((turno) => turno.vaga.id === vaga.id) : [];
    const turno = nesta.find(({ estado }) => estado === "confirmada") ?? nesta.find(({ estado }) => estado === "cumprida");
    if (turno) {
      if (!aberta || vaga.origem === "chamada_direta") throw redirect(`/turnos/${turno.id}`);
      turnoId = turno.id;
    } else if (!aberta) {
      turnoCanceladoId = nesta.find(({ estado }) => estado === "cancelada")?.id ?? null;
    }
  }
  return {
    estado: "ok" as const,
    vaga: {
      id: vaga.id,
      funcao: vaga.funcao.nome,
      casa: vaga.estabelecimento.nome,
      casaId: vaga.estabelecimento.id,
      periodo: formatarPeriodo(vaga.inicio_em, vaga.fim_em),
      valor: formatarValor(vaga.valor_centavos),
      local: enderecoNaTela(vaga.local),
      regiao: vaga.regiao_administrativa,
      distancia: vaga.distancia_km === null || vaga.distancia_km === undefined ? null : formatarDistanciaDaVaga(vaga.distancia_km, vaga.endereco_liberado),
      responsavel: nomeNaTela(vaga.responsavel_local),
      traje: semMarca(vaga.traje),
      observacoes: semMarca(vaga.observacoes),
      inclusos,
      modo: vaga.modo,
      posicoes: vaga.posicoes_abertas,
      oculta: vaga.oculta,
      aceitaCandidatura: aberta,
    },
    candidatura: candidatura ? { id: candidatura.id, estado: candidatura.estado, situacao: situacao ?? candidatura.estado } : null,
    turnoId,
    turnoCanceladoId,
    // Com o turno em mãos não falta nada a conferir.
    naoConferida: naoConferida && !turnoId,
    aceitaSemLeitura,
    ...semRepetir(sessao),
  };
}

/** Candidatar-se ou retirar. Sempre um envio; a regra (corrida, elegibilidade) é do servidor. */
export async function action({ context, params, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const api = envio.api;
  const formulario = await request.formData();
  if (formulario.get("intencao") === "retirar") {
    const retirada = await retirarCandidatura(api, String(formulario.get("candidatura_id") ?? ""));
    const motivo = retirada.ok ? ("retirada" as const) : retirada.motivo;
    if (retirada.ok) registrarEvento(sessao, "candidatura_retirada", { vaga_id: params.vagaId });
    if (motivo === "sem_sessao") throw redirect("/entrar");
    return envio.comDuvida({ resultado: motivo });
  }
  const candidatura = await candidatar(api, params.vagaId);
  const resultado = candidatura.ok ? candidatura.estado : candidatura.motivo;
  if (candidatura.ok) registrarEvento(sessao, "candidatura_enviada", { vaga_id: params.vagaId });
  if (resultado === "sem_sessao") throw redirect("/entrar");
  return envio.comDuvida({ resultado });
}

/** As respostas que não são recusa: o resto aparece como erro. */
const DEU_CERTO = new Set<string>(["confirmada", "pendente", "retirada"]);

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoBotaoSecundario = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-6 text-lg font-bold disabled:opacity-60";

const AVISO_DO_ESTADO = {
  perfil_incompativel: tv.perfilIncompativel,
  conta_suspensa: tv.contaSuspensa,
  indisponivel: falhaAoLer.vaga,
} as const;

function Linha({ rotulo, valor, ajuda }: { rotulo: string; valor: string; ajuda?: string }) {
  return (
    <>
      <dt className="font-semibold">{rotulo}</dt>
      <dd className="mb-2">
        {valor}
        {ajuda ? <span className="block text-sm text-tinta-suave">{ajuda}</span> : null}
      </dd>
    </>
  );
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function DetalheDaVaga({ loaderData, actionData }: Route.ComponentProps) {
  const { estado, vaga, candidatura } = loaderData;
  const turnoId = "turnoId" in loaderData ? loaderData.turnoId : null;
  const turnoCanceladoId = "turnoCanceladoId" in loaderData ? loaderData.turnoCanceladoId : null;
  const naoConferida = "naoConferida" in loaderData && loaderData.naoConferida;
  const aceitaSemLeitura = "aceitaSemLeitura" in loaderData && loaderData.aceitaSemLeitura;
  const enviando = useNavigation().state !== "idle";
  const certa = semDuvida(actionData);
  const pendente = candidatura?.estado === "pendente";
  // Pode se candidatar: a vaga aceita e não há candidatura de pé nem turno confirmado (retirada pode voltar, como diz o contrato).
  const podeCandidatar =
    !naoConferida && !turnoId && vaga?.aceitaCandidatura === true && (!candidatura || candidatura.estado === "retirada" || candidatura.estado === "expirada");

  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      {estado === "nao_encontrada" ? (
        <>
          <h1 className="font-titulo text-3xl font-bold">{t.naoEncontradaTitulo}</h1>
          <p>{t.naoEncontradaCorpo}</p>
        </>
      ) : estado === "nao_conferida" ? (
        <>
          <h1 className="font-titulo text-3xl font-bold">{t.naoConferidaTitulo}</h1>
          <p role="alert">{t.naoConferidaCorpo}</p>
          <TentarDeNovo />
        </>
      ) : estado !== "ok" || !vaga ? (
        <>
          <p role="alert">{AVISO_DO_ESTADO[estado]}</p>
          {estado === "indisponivel" ? <TentarDeNovo /> : null}
        </>
      ) : (
        <>
          <h1 className="font-titulo text-3xl font-bold first-letter:uppercase">
            {vaga.funcao} · {vaga.valor}
          </h1>
          {vaga.oculta ? <p role="status">{t.oculta}</p> : null}
          <dl className="rounded-cartao border border-borda bg-superficie p-4">
            <Linha rotulo={t.quando} valor={vaga.periodo} />
            <Linha rotulo={t.casa} valor={vaga.casa} />
            <Linha
              rotulo={t.onde}
              valor={[vaga.local, vaga.regiao, vaga.distancia]
                .filter(Boolean)
                .join(" · ")}
            />
            <Linha rotulo={t.valor} valor={vaga.valor} ajuda={t.valorIntegral} />
            <Linha rotulo={t.inclusos} valor={vaga.inclusos.length > 0 ? vaga.inclusos.join(", ") : t.nadaIncluso} />
            <Linha rotulo={t.responsavel} valor={vaga.responsavel} />
            {vaga.traje ? <Linha rotulo={t.traje} valor={vaga.traje} /> : null}
            {vaga.observacoes ? <Linha rotulo={t.observacoes} valor={vaga.observacoes} /> : null}
            <Linha
              rotulo={t.modo}
              valor={[vaga.modo === "urgencia" ? tv.urgencia : tv.selecao, vaga.posicoes === 1 ? tv.posicoesUm : vaga.posicoes > 1 ? tv.posicoes.replace("{n}", String(vaga.posicoes)) : ""].filter(Boolean).join(" · ")}
            />
          </dl>
          <EnvioEmDuvida resposta={actionData} frase={duvidaNaConta.vaga} para="tela" />
          {certa && DEU_CERTO.has(certa.resultado) ? (
            <p role="status" className="font-semibold">
              {t.resultado[certa.resultado]}
            </p>
          ) : certa ? (
            <ErroGeral focar={certa}>{t.resultado[certa.resultado]}</ErroGeral>
          ) : null}
          {turnoId ? (
            <>
              <p>{t.suaCandidatura.aceita}</p>
              <Link to={`/turnos/${turnoId}`} className={classeDoLink}>
                {textos.profissional.chamadas.verTurno}
              </Link>
            </>
          ) : candidatura ? (
            <>
              <p>{t.suaCandidatura[candidatura.situacao]}</p>
              {aceitaSemLeitura ? <TentarDeNovo /> : null}
              {turnoCanceladoId ? (
                <Link to={`/turnos/${turnoCanceladoId}`} className={classeDoLink}>
                  {textos.profissional.chamadas.verTurno}
                </Link>
              ) : null}
            </>
          ) : null}
          {naoConferida ? <NaoDeuParaConferir frase={t.situacaoNaoConferida} /> : null}
          {podeCandidatar ? (
            <Form method="post">
              <input type="hidden" name="intencao" value="candidatar" />
              <button type="submit" disabled={enviando} className={classeDoBotao}>
                {enviando ? t.enviando : vaga.modo === "urgencia" ? t.candidatarUrgencia : t.candidatarSelecao}
              </button>
            </Form>
          ) : null}
          {pendente ? (
            <Form method="post">
              <input type="hidden" name="intencao" value="retirar" />
              <input type="hidden" name="candidatura_id" value={candidatura.id} />
              <button type="submit" disabled={enviando} className={classeDoBotaoSecundario}>
                {enviando ? t.enviando : t.retirar}
              </button>
            </Form>
          ) : null}
          {vaga.aceitaCandidatura || candidatura ? null : (
            <>
              <p role="status">{t.fechada}</p>
              {turnoCanceladoId ? (
                <Link to={`/turnos/${turnoCanceladoId}`} className={classeDoLink}>
                  {textos.profissional.chamadas.verTurno}
                </Link>
              ) : null}
            </>
          )}
          <Link to={`/denunciar?alvo=${vaga.casaId}&vaga=${vaga.id}`} className={classeDoLink}>
            {textos.profissional.moderacao.link}
          </Link>
          <Link to="/candidaturas" className={classeDoLink}>
            {t.verCandidaturas}
          </Link>
        </>
      )}
      <Link to="/vagas" className={classeDoLink}>
        {t.voltar}
      </Link>
    </main>
  );
}
