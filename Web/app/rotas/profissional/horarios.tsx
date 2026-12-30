import { useState } from "react";
import { Form, Link, redirect, useLocation, useNavigation } from "react-router";

import { emDuvida, EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { alterarPerfil } from "../../servidor/profissional/alterar-perfil";
import { adicionarHorario, textoDaJanela, type Janela, type ProblemaDoHorario, type Valores } from "../../servidor/profissional/cadastro";
import { gradeImpedida, janelaDe, lerEnvioDaGrade, lerNovoHorario, textosDaGrade } from "../../servidor/profissional/editar-horarios";
import { marcaDe } from "../../servidor/profissional/marca";
import { lerMeuPerfil } from "../../servidor/profissional/perfil";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { semRepetir } from "../../servidor/sessao";
import { falhaAoLer } from "../../textos/falha-ao-ler";
import { profissionalCadastro } from "../../textos/profissional-cadastro";
import { profissionalEditar } from "../../textos/profissional-editar";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/horarios";

const t = profissionalEditar;
const th = profissionalEditar.horarios;
const h = profissionalCadastro.horarios;
const tv = textos.profissional.vagas;

export function meta() {
  return [{ title: th.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** Os horários podem ter sido salvos sem a resposta chegar. */
export const handle = { duvidaSemResposta: true };

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const leitura = await lerMeuPerfil(apiDoUsuario(sessao));
  const busca = new URL(request.url).searchParams;
  const vazio = { salvo: false, ficar: false, impedido: false, janelas: [] as string[], lido: "" };
  if (leitura.estado !== "ok") return { ...vazio, estado: leitura.estado, ...semRepetir(sessao) };
  const salvas = leitura.perfil.disponibilidades;
  return {
    estado: "ok" as const,
    salvo: busca.has("salvo"),
    ficar: busca.has("ficar"),
    impedido: gradeImpedida(salvas),
    // Na ordem do servidor: sem mexer, a grade volta como veio.
    janelas: salvas.map(textoDaJanela),
    lido: await marcaDe(textosDaGrade(salvas)),
  };
}

type Falha = ProblemaDoHorario | "pendente" | "incompleto" | "mudou" | "confirmar_vazio" | "impedido" | "campo" | "indisponivel";

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const formulario = await request.formData();
  const pedido = lerEnvioDaGrade(formulario);
  const novo = lerNovoHorario(formulario);
  // O salvo que a tela mostrou num conflito segue com o formulário, para a escolha não sumir ao adicionar ou remover.
  const jaMostrado = formulario.get("conflito") === "sim" ? formulario.getAll("atual").map(String) : undefined;
  let janelas = pedido?.janelas ?? formulario.getAll("janelas").map(String);
  const lido = pedido?.lido ?? String(formulario.get("lido") ?? "");
  const fica = (falha: Falha | null, mais: { lido?: string; atual?: string[]; novo?: typeof novo; adicionou?: true } = {}) => envio.comDuvida({ falha, janelas, lido, atual: jaMostrado, novo, ...mais });
  if (!pedido) return fica("incompleto");
  if (pedido.tirar !== null) {
    janelas = janelas.filter((_janela, indice) => indice !== pedido.tirar);
    return fica(null);
  }
  if (!pedido.salvar) {
    const comNovo = adicionarHorario({ janelas: [], novo_horario: novo } as unknown as Valores);
    if (!comNovo.ok) return fica(comNovo.problema);
    janelas = [...janelas, ...comNovo.janelas.filter((janela) => !janelas.includes(janela))];
    // Só o que entrou na lista é desmarcado.
    return fica(null, { novo: { ...novo, dias: [] }, adicionou: true });
  }
  // Salvar não leva o que está marcado sem estar na lista, nem o deixa para trás calado.
  if (novo.dias.length > 0) return fica("pendente");
  const enviadas = janelas.map(janelaDe);
  if (enviadas.includes(null)) return fica("campo");

  const leitura = await lerMeuPerfil(envio.api);
  if (leitura.estado !== "ok") return fica("indisponivel");
  const salvas = leitura.perfil.disponibilidades;
  if (gradeImpedida(salvas)) return fica("impedido");
  const marca = await marcaDe(textosDaGrade(salvas));
  if (marca !== lido) return fica("mudou", { lido: marca, atual: salvas.map(textoDaJanela) });
  // Grade vazia nunca sai por acidente.
  if (janelas.length === 0 && formulario.get("sem_horario") !== "sim") return fica("confirmar_vazio");
  // A versão lida vai aqui, junto da grade, quando a gravação a aceitar.
  const gravada = await alterarPerfil(envio.api, { disponibilidades: enviadas as Janela[] });
  if (gravada.ok) throw redirect("/perfil/horarios?salvo=1", 303);
  if (gravada.motivo === "sem_sessao") throw redirect("/entrar");
  return fica(gravada.motivo);
}

const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoSecundario = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg font-bold disabled:opacity-60";
const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";
const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDaCaixa = "flex min-h-11 items-center gap-3";

const AVISO_DO_ESTADO = { sem_perfil: t.semPerfil, perfil_incompativel: tv.perfilIncompativel, conta_suspensa: tv.contaSuspensa, indisponivel: falhaAoLer.perfil } as const;
const FRASE: Record<Falha, string> = {
  pendente: th.pendente,
  sem_dia: profissionalCadastro.erros.horarioSemDia,
  invalido: profissionalCadastro.erros.horarioInvalido,
  igual: profissionalCadastro.erros.horarioIgual,
  incompleto: t.incompleto,
  mudou: t.mudou,
  confirmar_vazio: th.vazia,
  impedido: th.impedido,
  campo: profissionalCadastro.erros.horarioInvalido,
  indisponivel: t.indisponivel,
};

/** "Segunda-feira: 18:00 até 02:00 (dia seguinte)". */
function emPalavras(texto: string): string {
  const [dia = "", inicio = "", fim = ""] = texto.split("-");
  return `${h.nomesDosDias[Number(dia)]}: ${h.deAte.replace("{inicio}", inicio).replace("{fim}", fim)}${fim < inicio ? ` ${h.diaSeguinte}` : ""}`;
}

function Lista({ titulo, janelas }: { titulo: string; janelas: string[] }) {
  return (
    <div>
      <p className="font-semibold">{titulo}</p>
      {janelas.length === 0 ? <p>{h.nenhum}</p> : null}
      <ul>
        {janelas.map((janela, indice) => (
          <li key={indice}>{emPalavras(janela)}</li>
        ))}
      </ul>
    </div>
  );
}

type Lido = Route.ComponentProps["loaderData"];

function Formulario({ loaderData, actionData }: { loaderData: Lido; actionData: Route.ComponentProps["actionData"] }) {
  const salvando = useNavigation().state !== "idle";
  // A grade e a marca são as de quando o formulário foi montado, ou as que a resposta trouxe.
  const [montado] = useState(loaderData);
  // Depois de um envio que chegou pela metade, vale o que está salvo, e não a lista que veio nele.
  const incompleto = actionData?.falha === "incompleto";
  const janelas = incompleto ? loaderData.janelas : (actionData?.janelas ?? montado.janelas);
  const lido = incompleto ? loaderData.lido : (actionData?.lido ?? montado.lido);
  const atual = incompleto ? undefined : actionData?.atual;
  const novo = actionData?.novo;
  const certa = semDuvida(actionData);
  // Os dias marcados só se limpam quando o horário entra na lista; remover não mexe neles.
  const [limpeza, setLimpeza] = useState({ resposta: actionData, vez: 0 });
  if (limpeza.resposta !== actionData) setLimpeza({ resposta: actionData, vez: limpeza.vez + (actionData?.adicionou ? 1 : 0) });
  return (
    <Form method="post" action="/perfil/horarios" className="flex flex-col gap-4">
      {/* A tecla Enter aciona o primeiro botão: este, fora da vista e do teclado, a faz adicionar, e não remover. */}
      <button type="submit" name="intencao" value="adicionar" tabIndex={-1} aria-hidden="true" className="sr-only" />
      <EnvioEmDuvida resposta={actionData} frase={t.duvida} para="tela" avisos={["salvo", "ficar"]} />
      {certa?.falha ? <ErroGeral focar={certa}>{FRASE[certa.falha]}</ErroGeral> : null}
      <input type="hidden" name="lido" value={lido} />
      <input type="hidden" name="quantas" value={janelas.length} />
      {atual ? (
        <div className="flex flex-col gap-3 rounded-cartao border border-borda bg-superficie p-4">
          <input type="hidden" name="conflito" value="sim" />
          {atual.map((janela, indice) => (
            <input key={indice} type="hidden" name="atual" value={janela} />
          ))}
          <Lista titulo={t.salvoAgora} janelas={atual} />
          <Lista titulo={t.noFormulario} janelas={janelas} />
        </div>
      ) : null}
      <section className="flex flex-col gap-2">
        <h2 className="font-semibold">{h.marcados}</h2>
        {janelas.length === 0 ? <p>{h.nenhum}</p> : null}
        <ul className="flex flex-col gap-2">
          {janelas.map((janela, indice) => (
            <li key={`${indice}:${janela}`} className="flex items-center justify-between gap-3">
              <input type="hidden" name="janelas" value={janela} />
              <span>{emPalavras(janela)}</span>
              <button type="submit" name="remover" value={indice} disabled={salvando} aria-label={`${h.remover}: ${emPalavras(janela)}`} className="min-h-11 shrink-0 px-2 font-semibold underline underline-offset-4">
                {h.remover}
              </button>
            </li>
          ))}
        </ul>
      </section>
      <fieldset key={limpeza.vez} className="flex flex-col gap-3 rounded-cartao border border-borda p-4">
        <legend className="px-1 font-semibold">{h.novo}</legend>
        <fieldset className="flex flex-col">
          <legend className="font-semibold">{h.dias}</legend>
          {h.nomesDosDias.map((nome, dia) => (
            <label key={nome} className={classeDaCaixa}>
              <input type="checkbox" name="dias" value={dia} defaultChecked={novo?.dias.includes(String(dia))} className="size-5 shrink-0" />
              {nome}
            </label>
          ))}
        </fieldset>
        <label className="flex flex-col gap-2 font-semibold">
          {h.inicio}
          <input type="time" name="inicio" defaultValue={novo?.inicio || "18:00"} className={classeDoCampo} />
        </label>
        <label className="flex flex-col gap-2 font-semibold">
          {h.fim}
          <input type="time" name="fim" defaultValue={novo?.fim || "00:00"} aria-describedby="ajuda-do-fim" className={classeDoCampo} />
          <span id="ajuda-do-fim" className="text-sm font-normal text-tinta-suave">
            {h.ajudaDoFim}
          </span>
        </label>
        <button type="submit" name="intencao" value="adicionar" disabled={salvando} className={classeDoSecundario}>
          {h.adicionar}
        </button>
      </fieldset>
      {certa?.falha === "confirmar_vazio" ? (
        <label className={`${classeDaCaixa} font-semibold`}>
          <input type="checkbox" name="sem_horario" value="sim" className="size-5 shrink-0" />
          {th.semHorario}
        </label>
      ) : null}
      <button type="submit" name="intencao" value="salvar" disabled={salvando} className={classeDoBotao}>
        {salvando ? t.salvando : atual ? t.gravarMinha : t.salvar}
      </button>
      {atual ? (
        <Link to="/perfil/horarios?ficar=1" className={classeDoLink}>
          {t.ficar}
        </Link>
      ) : null}
    </Form>
  );
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function Horarios({ loaderData, actionData }: Route.ComponentProps) {
  const { estado } = loaderData;
  const local = useLocation();
  // Depois de salvar, ou de ficar com o salvo, o formulário é montado de novo com o gravado.
  const [salvou, setSalvou] = useState("aberta");
  if ((loaderData.salvo || loaderData.ficar) && salvou !== local.key) setSalvou(local.key);
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <Link to="/perfil" className={classeDoLink}>
        {t.voltar}
      </Link>
      <h1 className="font-titulo text-3xl font-bold">{h.titulo}</h1>
      {loaderData.salvo && !emDuvida(actionData) && !actionData?.falha ? (
        <p role="status" className="font-semibold">
          {th.salvos}
        </p>
      ) : null}
      {estado !== "ok" ? (
        <>
          <p role="alert">{AVISO_DO_ESTADO[estado]}</p>
          {estado === "indisponivel" ? <TentarDeNovo /> : null}
        </>
      ) : loaderData.impedido ? (
        <p role="alert">{th.impedido}</p>
      ) : (
        <>
          <p className="text-tinta-suave">{h.ajuda}</p>
          <Formulario key={salvou} loaderData={loaderData} actionData={actionData} />
        </>
      )}
    </main>
  );
}
