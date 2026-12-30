import { useState } from "react";
import { Form, Link, redirect, useLocation, useNavigation } from "react-router";

import { emDuvida, EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { faixaDeAvisoDoValor } from "../../servidor/contratante/publicar-vaga";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { definirServicos, LIMITE_DE_SERVICOS, UNIDADES } from "../../servidor/profissional/cadastro";
import { impedimento, impressao, lerCampos, montarLista, montarServico, type Campos, type ServicoSalvo } from "../../servidor/profissional/editar-servicos";
import { formatarValor } from "../../servidor/profissional/formato";
import { lerMeuPerfil, type PerfilDetalhado } from "../../servidor/profissional/perfil";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { semRepetir } from "../../servidor/sessao";
import { falhaAoLer } from "../../textos/falha-ao-ler";
import { profissionalCadastro } from "../../textos/profissional-cadastro";
import { profissionalEditar } from "../../textos/profissional-editar";
import { textos } from "../../textos/pt-BR";
import { TEXTO_RECUSADO_PUBLICAR } from "../../textos/texto-recusado";
import type { Route } from "./+types/servicos";

const t = profissionalEditar;
const ts = profissionalEditar.servicos;
const tv = textos.profissional.vagas;
const UNIDADE = profissionalCadastro.servicos.unidades;

export function meta() {
  return [{ title: ts.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** O serviço pode ter sido salvo sem a resposta chegar. */
export const handle = { duvidaSemResposta: true };

/** As funções do perfil, mais as de algum serviço cuja função já não está nele. */
function funcoesDe(perfil: PerfilDetalhado) {
  const funcoes = perfil.funcoes.map(({ id, nome }) => ({ id, nome }));
  const soNosServicos = perfil.servicos.filter((servico) => !funcoes.some(({ id }) => id === servico.funcao.id)).map(({ funcao }) => ({ id: funcao.id, nome: funcao.nome }));
  return [...funcoes, ...soNosServicos];
}

const reais = (centavos: number | undefined) => (centavos === undefined ? "" : `${Math.floor(centavos / 100)}${centavos % 100 ? `,${String(centavos % 100).padStart(2, "0")}` : ""}`);
const numero = (valor: number | undefined) => (valor === undefined ? "" : String(valor));

/** O salvo, como o formulário o mostra. */
function camposDe(servico: ServicoSalvo | undefined): Campos {
  const s = servico as Partial<Record<string, number | string>> | undefined;
  const n = (campo: string) => numero(s?.[campo] as number | undefined);
  return {
    unidade: servico?.unidade ?? "diaria",
    valor: reais(s?.valor_centavos as number | undefined),
    valor_max: reais(s?.valor_max_centavos as number | undefined),
    horas: n("horas_incluidas"),
    minimo_horas: n("minimo_horas"),
    duracao: n("duracao_tipica_h"),
    ate_pessoas: n("ate_pessoas"),
    pessoas: n("minimo_pessoas"),
    pacote: servico?.descricao_pacote ?? "",
  };
}

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const leitura = await lerMeuPerfil(apiDoUsuario(sessao));
  const salvo = new URL(request.url).searchParams.get("salvo");
  if (leitura.estado !== "ok") return { estado: leitura.estado, salvo: null, impedimento: null, funcoes: [], total: 0, ...semRepetir(sessao) };
  const { perfil } = leitura;
  return {
    estado: "ok" as const,
    salvo: salvo === "salvar" || salvo === "tirar" ? salvo : null,
    impedimento: impedimento(perfil.servicos),
    total: perfil.servicos.length,
    funcoes: await Promise.all(
      funcoesDe(perfil).map(async ({ id, nome }) => {
        const servico = perfil.servicos.find((item) => item.funcao.id === id);
        const centavos = (servico as { valor_centavos?: number } | undefined)?.valor_centavos;
        return {
          id,
          nome,
          lido: await impressao(servico),
          campos: camposDe(servico),
          resumo: servico ? [centavos === undefined ? null : formatarValor(centavos), UNIDADE[servico.unidade]].filter(Boolean).join(" · ") : null,
          // Só avisa: nada é impedido pela faixa.
          faixa: servico?.unidade === "diaria" ? faixaDeAvisoDoValor(centavos ?? null) : null,
        };
      }),
    ),
  };
}

type Campo = keyof typeof ts.campo | "pacoteRecusado";
type Falha = "mudou" | "confirmar_ultimo" | "impedido" | "muitos" | "campo" | "indisponivel" | "recurso_desligado";

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const formulario = await request.formData();
  const intencao = formulario.get("intencao") === "tirar" ? ("tirar" as const) : ("salvar" as const);
  const funcaoId = String(formulario.get("funcao_id") ?? "");
  const lido = String(formulario.get("lido") ?? "");
  const campos = lerCampos(formulario);
  const fica = (falha: Falha, mais: { lido?: string; campo?: Campo } = {}) => envio.comDuvida({ falha, funcaoId, intencao, campos, lido, ...mais });

  const leitura = await lerMeuPerfil(envio.api);
  if (leitura.estado !== "ok") return fica("indisponivel");
  const { servicos } = leitura.perfil;
  if (!funcoesDe(leitura.perfil).some(({ id }) => id === funcaoId)) return fica("indisponivel");
  if (impedimento(servicos)) return fica("impedido");
  const salvo = servicos.find((servico) => servico.funcao.id === funcaoId);
  const atual = await impressao(salvo);
  if (atual !== lido) return fica("mudou", { lido: atual });

  let lista;
  if (intencao === "tirar") {
    if (!salvo) return fica("indisponivel");
    // Lista vazia nunca sai por acidente.
    if (servicos.length === 1 && formulario.get("ultimo") !== "sim") return fica("confirmar_ultimo");
    lista = montarLista(servicos, funcaoId, null);
  } else {
    const montado = montarServico(funcaoId, campos, salvo);
    if (!montado.ok) return fica("campo", { campo: montado.campo });
    lista = montarLista(servicos, funcaoId, montado.servico);
    if (lista.length > LIMITE_DE_SERVICOS) return fica("muitos");
  }
  const salvos = await definirServicos(envio.api, lista);
  if (salvos.ok) throw redirect(`/perfil/servicos?salvo=${intencao}`, 303);
  if (salvos.motivo === "sem_sessao") throw redirect("/entrar");
  return salvos.motivo === "campo" ? fica("campo", { campo: salvos.campo }) : fica(salvos.motivo);
}

const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoSecundario = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-6 text-lg font-bold disabled:opacity-60";
const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoSumario = "flex min-h-11 cursor-pointer items-center font-semibold underline underline-offset-4";
const classeDoRotulo = "flex flex-col gap-2 font-semibold";
const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";

// Cada campo some quando a unidade escolhida no formulário não o usa. É só CSS (`:has`), como no cadastro: em navegador
// que não conhece `:has`, o campo fica à vista, com a unidade no rótulo, e o servidor ignora o que sobra.
const SO_COM_VALOR = "group-has-[option:is([value$=combinar]):checked]:hidden";
const SO_COM_MAXIMO = "group-has-[option:is([value=evento],[value^=por],[value$=combinar]):checked]:hidden";
const SO_NA_HORA = "group-has-[option:is([value=diaria],[value=evento],[value=pacote],[value^=por],[value$=combinar]):checked]:hidden";
const SO_NA_DIARIA = "group-has-[option:is([value=hora],[value=evento],[value=pacote],[value^=por],[value$=combinar]):checked]:hidden";
const SO_NO_EVENTO = "group-has-[option:is([value=hora],[value=diaria],[value=pacote],[value^=por],[value$=combinar]):checked]:hidden";
const SO_POR_PESSOA = "group-has-[option:is([value=hora],[value=diaria],[value=evento],[value=pacote],[value$=combinar]):checked]:hidden";
const SO_NO_PACOTE = "group-has-[option:is([value=hora],[value=diaria],[value=evento],[value^=por],[value$=combinar]):checked]:hidden";

const CAMPOS = [
  { campo: "valor", rotulo: ts.valor, so: SO_COM_VALOR, decimal: true },
  { campo: "valor_max", rotulo: ts.valorMaximo, so: SO_COM_MAXIMO, decimal: true },
  { campo: "horas", rotulo: ts.horas, so: SO_NA_DIARIA, padrao: "8" },
  { campo: "minimo_horas", rotulo: ts.minimoHoras, so: SO_NA_HORA },
  { campo: "duracao", rotulo: ts.duracao, so: SO_NO_EVENTO },
  { campo: "ate_pessoas", rotulo: ts.atePessoas, so: SO_NO_EVENTO },
  { campo: "pessoas", rotulo: ts.pessoas, so: SO_POR_PESSOA, padrao: "1" },
  { campo: "pacote", rotulo: ts.pacote, so: SO_NO_PACOTE, texto: true },
] as const;

type Funcao = Route.ComponentProps["loaderData"]["funcoes"][number];
type Retorno = Route.ComponentProps["actionData"];

function fraseDe(resposta: NonNullable<Retorno>): string {
  if (resposta.falha === "campo") {
    const campo = "campo" in resposta ? resposta.campo : undefined;
    return campo === "pacoteRecusado" ? TEXTO_RECUSADO_PUBLICAR : ts.campo[campo ?? "outro"];
  }
  if (resposta.falha === "confirmar_ultimo") return ts.confirmarUltimo;
  if (resposta.falha === "muitos") return ts.muitos;
  // A explicação do impedimento é a da própria tela, relida depois do envio.
  if (resposta.falha === "impedido") return t.indisponivel;
  return t[resposta.falha];
}

function CartaoDoServico({ funcao, unico, actionData }: { funcao: Funcao; unico: boolean; actionData: Retorno }) {
  const salvando = useNavigation().state !== "idle";
  // A marca é a de quando o cartão foi montado, ou a que a resposta trouxe: uma releitura não a troca por baixo.
  const [montado] = useState(funcao);
  const resposta = actionData?.funcaoId === funcao.id ? actionData : undefined;
  const certa = semDuvida(resposta);
  const lido = resposta?.lido ?? montado.lido;
  const campos = resposta?.intencao === "salvar" ? resposta.campos : montado.campos;
  const escondidos = (
    <>
      <input type="hidden" name="funcao_id" value={funcao.id} />
      <input type="hidden" name="lido" value={lido} />
    </>
  );
  return (
    <li className="flex flex-col gap-2 rounded-cartao border border-borda bg-superficie p-4">
      <h2 className="font-titulo text-xl font-bold">{funcao.nome}</h2>
      <p>{funcao.resumo ?? ts.semServico}</p>
      {funcao.faixa ? <p className="font-semibold">{funcao.faixa === "baixo" ? ts.valorBaixo : ts.valorAlto}</p> : null}
      {certa ? <ErroGeral focar={certa}>{fraseDe(certa)}</ErroGeral> : null}
      <details open={resposta?.intencao === "salvar" ? true : undefined}>
        <summary className={classeDoSumario}>{funcao.resumo ? ts.mudar : ts.oferecer}</summary>
        <Form method="post" action="/perfil/servicos" noValidate className="group flex flex-col gap-3 pt-2">
          <input type="hidden" name="intencao" value="salvar" />
          {escondidos}
          <label className={classeDoRotulo}>
            {ts.unidade}
            <select name="unidade" defaultValue={campos.unidade} className={classeDoCampo}>
              {UNIDADES.map((unidade) => (
                <option key={unidade} value={unidade}>
                  {UNIDADE[unidade]}
                </option>
              ))}
            </select>
          </label>
          {CAMPOS.map((item) => (
            <label key={item.campo} className={`${classeDoRotulo} ${item.so}`}>
              {item.rotulo}
              <input
                type="text"
                inputMode={"decimal" in item ? "decimal" : "texto" in item ? "text" : "numeric"}
                maxLength={"texto" in item ? 120 : undefined}
                autoComplete="off"
                name={item.campo}
                defaultValue={campos[item.campo] || ("padrao" in item ? item.padrao : "")}
                aria-invalid={certa && "campo" in certa && (certa.campo === item.campo || (certa.campo === "pacoteRecusado" && item.campo === "pacote")) ? true : undefined}
                className={classeDoCampo}
              />
            </label>
          ))}
          <p className="text-sm text-tinta-suave">{ts.faixa}</p>
          <button type="submit" disabled={salvando} className={classeDoBotao}>
            {salvando ? t.salvando : t.salvar}
          </button>
        </Form>
      </details>
      {funcao.resumo ? (
        <details open={resposta?.intencao === "tirar" ? true : undefined}>
          <summary className={classeDoSumario}>{ts.tirar}</summary>
          <Form method="post" action="/perfil/servicos" className="flex flex-col gap-3 pt-2">
            <input type="hidden" name="intencao" value="tirar" />
            {escondidos}
            <p>{unico ? ts.confirmarUltimo : ts.confirmarTirar}</p>
            {unico ? <input type="hidden" name="ultimo" value="sim" /> : null}
            <button type="submit" disabled={salvando} className={classeDoSecundario}>
              {ts.sim}
            </button>
          </Form>
        </details>
      ) : null}
    </li>
  );
}

const AVISO_DO_ESTADO = {
  sem_perfil: t.semPerfil,
  perfil_incompativel: tv.perfilIncompativel,
  conta_suspensa: tv.contaSuspensa,
  indisponivel: falhaAoLer.perfil,
} as const;

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function Servicos({ loaderData, actionData }: Route.ComponentProps) {
  const { estado, funcoes, total } = loaderData;
  const local = useLocation();
  // Depois de salvar, os cartões são montados de novo com o gravado.
  const [salvou, setSalvou] = useState("aberta");
  if (loaderData.salvo && salvou !== local.key) setSalvou(local.key);
  const impedido = loaderData.impedimento;
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <Link to="/perfil" className={classeDoLink}>
        {t.voltar}
      </Link>
      <h1 className="font-titulo text-3xl font-bold">{ts.titulo}</h1>
      {loaderData.salvo && !emDuvida(actionData) && !actionData?.falha ? (
        <p role="status" className="font-semibold">
          {loaderData.salvo === "tirar" ? ts.tirado : ts.salvo}
        </p>
      ) : null}
      <EnvioEmDuvida resposta={actionData} frase={t.duvida} para="tela" avisos={["salvo"]} />
      {estado !== "ok" ? (
        <>
          <p role="alert">{AVISO_DO_ESTADO[estado]}</p>
          {estado === "indisponivel" ? <TentarDeNovo /> : null}
        </>
      ) : impedido ? (
        <p role="alert">{(impedido.motivo === "desconhecido" ? ts.desconhecido : ts.pacoteSemDescricao).replace("{funcao}", impedido.funcao)}</p>
      ) : (
        <>
          <p className="text-tinta-suave">{ts.corpo}</p>
          <p className="text-sm text-tinta-suave">{ts.mantidos}</p>
          {funcoes.length === 0 ? <p>{ts.semFuncao}</p> : null}
          <ul className="flex flex-col gap-3">
            {funcoes.map((funcao) => (
              <CartaoDoServico key={`${salvou}:${funcao.id}`} funcao={funcao} unico={total === 1} actionData={actionData} />
            ))}
          </ul>
        </>
      )}
    </main>
  );
}
