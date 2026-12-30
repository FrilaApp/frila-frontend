import { useState } from "react";
import { Form, Link, redirect, useLocation, useNavigation } from "react-router";

import { emDuvida, EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { lerRegioes } from "../../servidor/contratante/busca";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { alterarPerfil } from "../../servidor/profissional/alterar-perfil";
import { centroDaRegiao } from "../../servidor/profissional/cadastro-centros";
import { descricaoDoPonto, type DescricaoDoPonto } from "../../servidor/profissional/editar-ponto";
import { marcaDe } from "../../servidor/profissional/marca";
import { lerMeuPerfil } from "../../servidor/profissional/perfil";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { semRepetir } from "../../servidor/sessao";
import { falhaAoLer } from "../../textos/falha-ao-ler";
import { profissionalCadastro } from "../../textos/profissional-cadastro";
import { profissionalEditar } from "../../textos/profissional-editar";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/ponto";

const t = profissionalEditar;
const tp = profissionalEditar.ponto;
const tv = textos.profissional.vagas;

export function meta() {
  return [{ title: tp.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** O ponto pode ter sido salvo sem a resposta chegar. */
export const handle = { duvidaSemResposta: true };

const emPalavras = (descricao: DescricaoDoPonto) =>
  descricao.tipo === "outro" ? tp.outro : (descricao.tipo === "centro" ? tp.centroDe : tp.pertoDe).replace("{regiao}", descricao.regiao);

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const [leitura, catalogo] = await Promise.all([lerMeuPerfil(api), lerRegioes(api)]);
  const busca = new URL(request.url).searchParams;
  const vazio = { salvo: false, ficar: false, atual: "", lido: "", regioes: [] as Array<{ id: number; nome: string }> };
  if (leitura.estado !== "ok") return { ...vazio, estado: leitura.estado, ...semRepetir(sessao) };
  if (!catalogo) return { ...vazio, estado: "sem_catalogo" as const, ...semRepetir(sessao) };
  const ponto = leitura.perfil.ponto_base;
  return {
    estado: "ok" as const,
    salvo: busca.has("salvo"),
    ficar: busca.has("ficar"),
    atual: emPalavras(descricaoDoPonto(ponto, catalogo)),
    lido: await marcaDe(ponto),
    regioes: catalogo.filter(({ id }) => centroDaRegiao(id) !== null).map(({ id, nome }) => ({ id, nome })),
  };
}

type Falha = "incompleto" | "escolha" | "foraDaLista" | "mudou" | "campo" | "indisponivel";

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const formulario = await request.formData();
  const um = (nome: string) => formulario.getAll(nome).length === 1;
  const regiao = String(formulario.get("ponto_regiao") ?? "");
  const lido = String(formulario.get("lido") ?? "");
  const fica = (falha: Falha, mais: { lido?: string; atual?: string } = {}) => envio.comDuvida({ falha, regiao, lido, ...mais });
  if (!um("intencao") || !um("lido") || !um("ponto_regiao")) return fica("incompleto");
  // "Manter o ponto salvo": nada a gravar.
  if (!regiao) return fica("escolha");

  const [leitura, catalogo] = await Promise.all([lerMeuPerfil(envio.api), lerRegioes(envio.api)]);
  if (leitura.estado !== "ok" || !catalogo) return fica("indisponivel");
  const centro = catalogo.some(({ id }) => String(id) === regiao) ? centroDaRegiao(Number(regiao)) : null;
  if (!centro) return fica("foraDaLista");
  const ponto = leitura.perfil.ponto_base;
  const marca = await marcaDe(ponto);
  if (marca !== lido) return fica("mudou", { lido: marca, atual: emPalavras(descricaoDoPonto(ponto, catalogo)) });
  // A versão lida vai aqui, junto do ponto, quando a gravação a aceitar.
  const gravado = await alterarPerfil(envio.api, { ponto_base: centro });
  if (gravado.ok) throw redirect("/perfil/ponto?salvo=1", 303);
  if (gravado.motivo === "sem_sessao") throw redirect("/entrar");
  return fica(gravado.motivo);
}

const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";
const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const AVISO_DO_ESTADO = { sem_perfil: t.semPerfil, perfil_incompativel: tv.perfilIncompativel, conta_suspensa: tv.contaSuspensa, indisponivel: falhaAoLer.perfil, sem_catalogo: t.regioes.semCatalogo } as const;
const FRASE: Record<Falha, string> = { incompleto: t.incompleto, escolha: tp.escolha, foraDaLista: tp.foraDaLista, mudou: t.mudou, campo: t.indisponivel, indisponivel: t.indisponivel };

type Lido = Route.ComponentProps["loaderData"];

function Formulario({ loaderData, actionData }: { loaderData: Lido; actionData: Route.ComponentProps["actionData"] }) {
  const salvando = useNavigation().state !== "idle";
  // A marca é a de quando o formulário foi montado, ou a que a resposta trouxe: uma releitura não a troca por baixo.
  const [montado] = useState(loaderData);
  const certa = semDuvida(actionData);
  const conflito = certa?.falha === "mudou";
  const escolhida = montado.regioes.find(({ id }) => String(id) === actionData?.regiao)?.nome;
  return (
    <Form method="post" action="/perfil/ponto" className="flex flex-col gap-4">
      <EnvioEmDuvida resposta={actionData} frase={t.duvida} para="tela" avisos={["salvo", "ficar"]} />
      {certa ? <ErroGeral focar={certa}>{FRASE[certa.falha]}</ErroGeral> : null}
      {conflito ? (
        <dl className="rounded-cartao border border-borda bg-superficie p-4">
          <dt className="font-semibold">{t.salvoAgora}</dt>
          <dd className="mb-2">{certa.atual}</dd>
          <dt className="font-semibold">{t.noFormulario}</dt>
          <dd>{escolhida ? tp.centroDe.replace("{regiao}", escolhida) : tp.manter}</dd>
        </dl>
      ) : null}
      <input type="hidden" name="intencao" value="salvar" />
      <input type="hidden" name="lido" value={actionData?.lido ?? montado.lido} />
      <label className="flex flex-col gap-2 font-semibold">
        {profissionalCadastro.ponto.regiao}
        <select name="ponto_regiao" defaultValue={actionData?.regiao ?? ""} aria-describedby="ajuda-do-ponto" className={classeDoCampo}>
          <option value="">{tp.manter}</option>
          {montado.regioes.map(({ id, nome }) => (
            <option key={id} value={id}>
              {nome}
            </option>
          ))}
        </select>
        <span id="ajuda-do-ponto" className="text-sm font-normal text-tinta-suave">
          {tp.trocar}
        </span>
      </label>
      <button type="submit" disabled={salvando} className={classeDoBotao}>
        {salvando ? t.salvando : conflito ? t.gravarMinha : t.salvar}
      </button>
      {conflito ? (
        <Link to="/perfil/ponto?ficar=1" className={classeDoLink}>
          {t.ficar}
        </Link>
      ) : null}
    </Form>
  );
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function Ponto({ loaderData, actionData }: Route.ComponentProps) {
  const { estado, atual } = loaderData;
  const local = useLocation();
  // Depois de salvar, ou de ficar com o salvo, o formulário é montado de novo com o gravado.
  const [salvou, setSalvou] = useState("aberta");
  if ((loaderData.salvo || loaderData.ficar) && salvou !== local.key) setSalvou(local.key);
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <Link to="/perfil" className={classeDoLink}>
        {t.voltar}
      </Link>
      <h1 className="font-titulo text-3xl font-bold">{profissionalCadastro.ponto.titulo}</h1>
      {loaderData.salvo && !emDuvida(actionData) && !actionData?.falha ? (
        <p role="status" className="font-semibold">
          {tp.salvo}
        </p>
      ) : null}
      {estado === "ok" ? (
        <>
          <p>
            <span className="font-semibold">{t.salvoAgora}: </span>
            {atual}
          </p>
          <Formulario key={salvou} loaderData={loaderData} actionData={actionData} />
        </>
      ) : (
        <>
          <p role="alert">{AVISO_DO_ESTADO[estado]}</p>
          {estado === "indisponivel" || estado === "sem_catalogo" ? <TentarDeNovo /> : null}
        </>
      )}
    </main>
  );
}
