import { useState } from "react";
import { Form, Link, redirect, useLocation, useNavigation } from "react-router";

import { emDuvida, EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { lerRegioes } from "../../servidor/contratante/busca";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { definirRegioes, lerRegioesAtendidas } from "../../servidor/profissional/cadastro";
import { marcaDe } from "../../servidor/profissional/marca";
import { lerMeuPerfil, type PerfilDetalhado } from "../../servidor/profissional/perfil";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { semRepetir } from "../../servidor/sessao";
import { falhaAoLer } from "../../textos/falha-ao-ler";
import { profissionalEditar } from "../../textos/profissional-editar";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/regioes";

const t = profissionalEditar;
const tr = profissionalEditar.regioes;
const tv = textos.profissional.vagas;

export function meta() {
  return [{ title: tr.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** As regiões podem ter sido salvas sem a resposta chegar. */
export const handle = { duvidaSemResposta: true };

type Marcado = { todoDF: boolean; ids: number[] };
const salvasDe = (perfil: PerfilDetalhado): Marcado => ({ todoDF: perfil.atende_todo_df, ids: perfil.atende_todo_df ? [] : perfil.regioes.map(({ id }) => id).sort((a, b) => a - b) });

/** As regiões salvas que a lista de hoje não tem: gravar qualquer marcação as tira. */
const foraDoCatalogo = (perfil: PerfilDetalhado, catalogo: readonly { id: number }[]) =>
  perfil.atende_todo_df ? [] : perfil.regioes.filter(({ id }) => !catalogo.some((regiao) => regiao.id === id)).sort((a, b) => a.id - b.id);

/** O que o formulário leu: a marca do salvo e, à parte, quais regiões ele mostrou como fora da lista. */
const lidoDe = (marca: string, fora: readonly { id: number }[]) => `${marca}:${fora.map(({ id }) => id).join(",")}`;

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const [leitura, catalogo] = await Promise.all([lerMeuPerfil(api), lerRegioes(api)]);
  const falhou = { salvo: false, ficar: false, catalogo: [], indisponiveis: [], salvas: { todoDF: false, ids: [] } as Marcado, lido: "" };
  if (leitura.estado !== "ok") return { ...falhou, estado: leitura.estado, ...semRepetir(sessao) };
  if (!catalogo) return { ...falhou, estado: "sem_catalogo" as const, ...semRepetir(sessao) };
  const salvas = salvasDe(leitura.perfil);
  const fora = foraDoCatalogo(leitura.perfil, catalogo);
  const busca = new URL(request.url).searchParams;
  return {
    estado: "ok" as const,
    salvo: busca.has("salvo"),
    ficar: busca.has("ficar"),
    indisponiveis: fora.map(({ nome }) => nome),
    catalogo: catalogo.map(({ id, nome }) => ({ id, nome })),
    salvas,
    // A marca do que este formulário leu: é contra ela que se vê se mudou em outro aparelho.
    lido: lidoDe(await marcaDe(salvas), fora),
  };
}

type Falha = "mudou" | "confirmar_vazio" | "confirmar_indisponiveis" | "listaMudou" | "foraDaLista" | "incompleto" | "indisponivel" | "recurso_desligado";

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const formulario = await request.formData();
  const todoDF = formulario.get("atende_todo_df") === "sim";
  const texto = formulario.getAll("regioes").map(String);
  const lido = String(formulario.get("lido") ?? "");
  // O que foi marcado volta para a tela em toda falha.
  const fica = (falha: Falha, mais: { lido?: string; atual?: string; indisponiveis?: string[]; marcado?: Marcado; catalogo?: { id: number; nome: string }[] } = {}) => envio.comDuvida({ falha, lido, marcado: { todoDF, ids: texto.map(Number) }, ...mais });
  if (formulario.getAll("lido").length !== 1) return fica("incompleto");

  const [leitura, catalogo] = await Promise.all([lerMeuPerfil(envio.api), lerRegioes(envio.api)]);
  if (leitura.estado !== "ok" || !catalogo) return fica("indisponivel");
  const atendidas = lerRegioesAtendidas({ atende_todo_df: todoDF, regioes: texto } as Parameters<typeof lerRegioesAtendidas>[0], catalogo.map(({ id }) => id));
  if (!atendidas) return fica("foraDaLista");
  const salvas = salvasDe(leitura.perfil);
  const marca = await marcaDe(salvas);
  const fora = foraDoCatalogo(leitura.perfil, catalogo);
  const [marcaLida, vistas = ""] = lido.split(":");
  const lidoAgora = lidoDe(marca, fora);
  // Região que a tela deu por fora da lista e voltou: o formulário não tinha caixa para ela. Volta marcada, na lista nova.
  const voltaram = vistas.split(",").map(Number).filter((id) => salvas.ids.includes(id) && catalogo.some((regiao) => regiao.id === id) && !texto.includes(String(id)));
  const relido = {
    lido: lidoAgora,
    indisponiveis: fora.map(({ nome }) => nome),
    ...(voltaram.length > 0 ? { marcado: { todoDF, ids: [...texto.map(Number), ...voltaram] }, catalogo: catalogo.map(({ id, nome }) => ({ id, nome })) } : {}),
  };
  if (marca !== marcaLida) {
    const { atende_todo_df, regioes } = leitura.perfil;
    return fica("mudou", { ...relido, atual: atende_todo_df ? tr.todoDF : regioes.map(({ nome }) => nome).join(", ") });
  }
  // O sim vale para as regiões que a tela mostrou: se hoje são outras, ou nenhuma, a escolha é de novo.
  const mudouALista = lidoAgora !== lido;
  if (fora.length > 0 && (mudouALista || formulario.get("tirar_indisponiveis") !== "sim")) return fica("confirmar_indisponiveis", relido);
  if (mudouALista) return fica("listaMudou", relido);
  // Lista vazia nunca sai por acidente.
  if (!atendidas.atende_todo_df && atendidas.regioes.length === 0 && formulario.get("sem_regiao") !== "sim") return fica("confirmar_vazio");
  // A versão lida vai aqui, junto da lista, quando a gravação a aceitar.
  const gravadas = await definirRegioes(envio.api, atendidas);
  if (gravadas.ok) throw redirect("/perfil/regioes?salvo=1", 303);
  if (gravadas.motivo === "sem_sessao") throw redirect("/entrar");
  return fica(gravadas.motivo);
}

const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDaCaixa = "flex min-h-11 items-center gap-3";
const AVISO_DO_ESTADO = {
  sem_perfil: t.semPerfil,
  perfil_incompativel: tv.perfilIncompativel,
  conta_suspensa: tv.contaSuspensa,
  indisponivel: falhaAoLer.perfil,
  sem_catalogo: tr.semCatalogo,
} as const;
const FRASE = { mudou: t.mudou, confirmar_vazio: tr.confirmarVazio, confirmar_indisponiveis: tr.faltaConfirmar, listaMudou: tr.listaMudou, foraDaLista: tr.foraDaLista, incompleto: t.incompleto, indisponivel: t.indisponivel, recurso_desligado: t.recurso_desligado } as const;

type Lido = Route.ComponentProps["loaderData"];

function Formulario({ loaderData, actionData }: { loaderData: Lido; actionData: Route.ComponentProps["actionData"] }) {
  const salvando = useNavigation().state !== "idle";
  // A marca é a de quando o formulário foi montado, ou a que a resposta trouxe: uma releitura não a troca por baixo.
  const [montado] = useState(loaderData);
  const marcado = actionData?.marcado ?? montado.salvas;
  const certa = semDuvida(actionData);
  const lido = actionData?.lido ?? montado.lido;
  // A lista e as regiões fora dela: as de quando o formulário foi montado, ou as da última resposta que as releu.
  const [mostrado, setMostrado] = useState({ catalogo: montado.catalogo, indisponiveis: montado.indisponiveis, vez: 0, resposta: undefined as typeof actionData });
  if (actionData?.indisponiveis && actionData !== mostrado.resposta) {
    setMostrado({ catalogo: actionData.catalogo ?? mostrado.catalogo, indisponiveis: actionData.indisponiveis, vez: mostrado.vez + (actionData.catalogo ? 1 : 0), resposta: actionData });
  }
  const { catalogo, indisponiveis } = mostrado;
  const conflito = certa?.falha === "mudou";
  return (
    <Form method="post" action="/perfil/regioes" className="flex flex-col gap-4">
      <EnvioEmDuvida resposta={actionData} frase={t.duvida} para="tela" avisos={["salvo", "ficar"]} />
      {certa ? <ErroGeral focar={certa}>{FRASE[certa.falha]}</ErroGeral> : null}
      {conflito ? (
        <dl className="rounded-cartao border border-borda bg-superficie p-4">
          <dt className="font-semibold">{t.salvoAgora}</dt>
          <dd className="mb-2">{certa.atual || tr.nenhuma}</dd>
          <dt className="font-semibold">{tr.marcacao}</dt>
          <dd>{(marcado.todoDF ? tr.todoDF : catalogo.filter(({ id }) => marcado.ids.includes(id)).map(({ nome }) => nome).join(", ")) || tr.nenhuma}</dd>
        </dl>
      ) : null}
      <input type="hidden" name="lido" value={lido} />
      <label className={`${classeDaCaixa} font-semibold`}>
        <input type="checkbox" name="atende_todo_df" value="sim" defaultChecked={marcado.todoDF} className="size-5 shrink-0" />
        {tr.todoDF}
      </label>
      {/* Lista nova: as caixas são montadas de novo, com o que a resposta marcou. */}
      <fieldset key={mostrado.vez} className="flex flex-col">
        <legend className="font-semibold">{tr.lista}</legend>
        {catalogo.map(({ id, nome }) => (
          <label key={id} className={classeDaCaixa}>
            <input type="checkbox" name="regioes" value={id} defaultChecked={marcado.ids.includes(id)} className="size-5 shrink-0" />
            {nome}
          </label>
        ))}
      </fieldset>
      {certa?.falha === "confirmar_vazio" ? (
        <label className={`${classeDaCaixa} font-semibold`}>
          <input type="checkbox" name="sem_regiao" value="sim" className="size-5 shrink-0" />
          {tr.semRegiao}
        </label>
      ) : null}
      {indisponiveis.length > 0 ? (
        <div className="flex flex-col gap-1">
          <p>
            {indisponiveis.join(", ")}: {tr.indisponivel}.
          </p>
          <label className={`${classeDaCaixa} font-semibold`}>
            {/* Outras regiões fora da lista: a caixa é outra, e vem desmarcada. */}
            <input key={lido.split(":")[1]} type="checkbox" name="tirar_indisponiveis" value="sim" className="size-5 shrink-0" />
            {tr.confirmarIndisponiveis}
          </label>
        </div>
      ) : null}
      <button type="submit" disabled={salvando} className={classeDoBotao}>
        {salvando ? t.salvando : conflito ? t.gravarMinha : t.salvar}
      </button>
      {conflito ? (
        <Link to="/perfil/regioes?ficar=1" className={classeDoLink}>
          {t.ficar}
        </Link>
      ) : null}
    </Form>
  );
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function Regioes({ loaderData, actionData }: Route.ComponentProps) {
  const { estado, salvas, catalogo } = loaderData;
  const local = useLocation();
  // Depois de salvar, ou de ficar com o salvo, o formulário é montado de novo com o gravado.
  const [salvou, setSalvou] = useState("aberta");
  if ((loaderData.salvo || loaderData.ficar) && salvou !== local.key) setSalvou(local.key);
  const nomes = salvas.todoDF ? tr.todoDF : catalogo.filter(({ id }) => salvas.ids.includes(id)).map(({ nome }) => nome).join(", ");
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <Link to="/perfil" className={classeDoLink}>
        {t.voltar}
      </Link>
      <h1 className="font-titulo text-3xl font-bold">{tr.titulo}</h1>
      {loaderData.salvo && !emDuvida(actionData) && !actionData?.falha ? (
        <p role="status" className="font-semibold">
          {tr.salvas}
        </p>
      ) : null}
      {estado === "ok" ? (
        <>
          <p>
            <span className="font-semibold">{t.salvoAgora}: </span>
            {nomes || tr.nenhuma}
          </p>
          <Formulario key={salvou} loaderData={loaderData} actionData={actionData} />
        </>
      ) : (
        <>
          <p role="alert">{AVISO_DO_ESTADO[estado]}</p>
          {estado === "indisponivel" || estado === "sem_catalogo" ? <TentarDeNovo /> : null}
          {estado === "sem_perfil" ? (
            <Link to="/perfil/cadastro" className={classeDoLink}>
              {textos.profissional.perfil.titulo}
            </Link>
          ) : null}
        </>
      )}
    </main>
  );
}
