import { useState } from "react";
import { Form, Link, redirect, useLocation, useNavigation } from "react-router";

import { emDuvida, EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { faixaDeAvisoDoValor } from "../../servidor/contratante/publicar-vaga";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { definirServicos, LIMITE_DE_SERVICOS, UNIDADES } from "../../servidor/profissional/cadastro";
import { camposDaUnidade, envioInteiro, impedimento, impressao, lerCampos, montarLista, montarServico, type Campos, type ServicoSalvo } from "../../servidor/profissional/editar-servicos";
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
  const busca = new URL(request.url).searchParams;
  const salvo = busca.get("salvo");
  if (leitura.estado !== "ok") return { estado: leitura.estado, funcao: null, salvo: null, impedimento: null, funcoes: [], total: 0, ...semRepetir(sessao) };
  const { perfil } = leitura;
  return {
    estado: "ok" as const,
    salvo: salvo === "salvar" || salvo === "tirar" ? salvo : null,
    // O cartão que a pessoa acabou de salvar, ou em que escolheu ficar com o salvo: só ele é montado de novo.
    funcao: busca.get("funcao"),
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
type Falha = "mudou" | "confirmar_ultimo" | "impedido" | "muitos" | "campo" | "incompleto" | "indisponivel" | "recurso_desligado";
/** O serviço salvo agora, para comparar no conflito: também o que a web não edita. */
const oSalvo = (servico: ServicoSalvo | undefined) =>
  servico
    ? { campos: camposDe(servico), inclui: servico.inclui ?? "", material: servico.leva_material ?? null, especialidades: (servico.especialidades ?? []).map(({ nome }) => nome).join(", ") }
    : null;

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const formulario = await request.formData();
  const inteiro = envioInteiro(formulario);
  const intencao = inteiro ?? ("salvar" as const);
  const funcaoId = String(formulario.get("funcao_id") ?? "");
  const lido = String(formulario.get("lido") ?? "");
  const campos = lerCampos(formulario);
  const fica = (falha: Falha, mais: { lido?: string; campo?: Campo; atual?: ReturnType<typeof oSalvo> } = {}) => envio.comDuvida({ falha, funcaoId, intencao, campos, lido, ...mais });
  if (!inteiro) return fica("incompleto");

  const leitura = await lerMeuPerfil(envio.api);
  if (leitura.estado !== "ok") return fica("indisponivel");
  const { servicos } = leitura.perfil;
  if (!funcoesDe(leitura.perfil).some(({ id }) => id === funcaoId)) return fica("indisponivel");
  if (impedimento(servicos)) return fica("impedido");
  const salvo = servicos.find((servico) => servico.funcao.id === funcaoId);
  const atual = await impressao(salvo);
  if (atual !== lido) return fica("mudou", { lido: atual, atual: oSalvo(salvo) });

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
  // A versão lida vai aqui, junto da lista, quando a gravação a aceitar.
  const salvos = await definirServicos(envio.api, lista);
  if (salvos.ok) throw redirect(`/perfil/servicos?salvo=${intencao}&funcao=${funcaoId}`, 303);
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
  { campo: "pacote", rotulo: ts.pacote, so: SO_NO_PACOTE, linhas: true },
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

/** O salvo ao lado do que está no formulário, campo a campo. */
function Comparacao({ atual, meus }: { atual: NonNullable<ReturnType<typeof oSalvo>>; meus: Campos | undefined }) {
  const daUnidade = new Set([atual.campos.unidade, meus?.unidade ?? ""].flatMap(camposDaUnidade));
  const linhas = [
    { rotulo: ts.unidade, salvo: UNIDADE[atual.campos.unidade as keyof typeof UNIDADE], meu: meus && UNIDADE[meus.unidade as keyof typeof UNIDADE] },
    ...CAMPOS.filter(({ campo }) => daUnidade.has(campo)).map(({ campo, rotulo }) => ({ rotulo, salvo: atual.campos[campo], meu: meus?.[campo] })),
    { rotulo: ts.inclui, salvo: atual.inclui, meu: undefined },
    { rotulo: ts.material, salvo: atual.material ? ts.materiais[atual.material] : "", meu: undefined },
    { rotulo: ts.especialidades, salvo: atual.especialidades, meu: undefined },
  ].filter(({ salvo, meu }) => salvo || meu);
  return (
    <dl className="flex flex-col gap-2 rounded-controle border border-borda p-3">
      {linhas.map(({ rotulo, salvo, meu }) => (
        <div key={rotulo}>
          <dt className="font-semibold">{rotulo}</dt>
          <dd className="whitespace-pre-wrap">
            {t.salvoAgora}: {salvo || "—"}
          </dd>
          {meu === undefined ? null : (
            <dd className="whitespace-pre-wrap">
              {t.noFormulario}: {meu || "—"}
            </dd>
          )}
        </div>
      ))}
    </dl>
  );
}

/**
 * A versão à vista no cartão: a marca que cada formulário manda de volta e os campos do Salvar. Começa no que a página
 * mostrou ao nascer (a resposta, se nasceu de uma; senão, a leitura). Depois, só uma comparação nova troca a marca, e só
 * a da intenção enviada; o cartão montado de novo começa do zero. Resposta que some, envio em outro cartão e releitura
 * não mexem: assim nada é gravado por cima, nem tirado, sem ter sido visto.
 */
function useVersaoAVista(funcao: Funcao, resposta: Retorno) {
  const [vista, setVista] = useState(() => ({
    resposta,
    salvar: resposta?.intencao === "salvar" ? resposta.lido : funcao.lido,
    tirar: resposta?.lido ?? funcao.lido,
    campos: resposta?.intencao === "salvar" ? resposta.campos : funcao.campos,
  }));
  if (resposta && resposta !== vista.resposta) {
    const comparou = resposta.falha === "mudou";
    setVista({
      resposta,
      salvar: comparou && resposta.intencao === "salvar" ? resposta.lido : vista.salvar,
      tirar: comparou && resposta.intencao === "tirar" ? resposta.lido : vista.tirar,
      // O que foi digitado no envio é o que o campo já mostra.
      campos: resposta.intencao === "salvar" ? resposta.campos : vista.campos,
    });
  }
  return vista;
}

function CartaoDoServico({ funcao, unico, actionData }: { funcao: Funcao; unico: boolean; actionData: Retorno }) {
  const salvando = useNavigation().state !== "idle";
  const resposta = actionData?.funcaoId === funcao.id ? actionData : undefined;
  const certa = semDuvida(resposta);
  const vista = useVersaoAVista(funcao, resposta);
  const conflito = certa?.falha === "mudou" ? certa : undefined;
  // "Mesmo assim" é quando um toque tira o que a comparação mostra.
  const tiraMesmoAssim = Boolean(conflito?.atual) && conflito?.lido === vista.tirar;
  const ficar = (
    <Link to={`/perfil/servicos?funcao=${funcao.id}`} className={classeDoLink}>
      {conflito && !conflito.atual ? ts.ficarSem : t.ficar}
    </Link>
  );
  const escondidos = (intencao: "salvar" | "tirar") => (
    <>
      <input type="hidden" name="intencao" value={intencao} />
      <input type="hidden" name="funcao_id" value={funcao.id} />
      <input type="hidden" name="lido" value={vista[intencao]} />
    </>
  );
  return (
    <li className="flex flex-col gap-2 rounded-cartao border border-borda bg-superficie p-4">
      <h2 className="font-titulo text-xl font-bold">{funcao.nome}</h2>
      <p>{funcao.resumo ?? ts.semServico}</p>
      {funcao.faixa ? <p className="font-semibold">{funcao.faixa === "baixo" ? ts.valorBaixo : ts.valorAlto}</p> : null}
      {certa ? <ErroGeral focar={certa}>{fraseDe(certa)}</ErroGeral> : null}
      {conflito ? conflito.atual ? <Comparacao atual={conflito.atual} meus={conflito.intencao === "salvar" ? conflito.campos : undefined} /> : <p className="font-semibold">{ts.saiu}</p> : null}
      <details open={resposta?.intencao === "salvar" ? true : undefined}>
        <summary className={classeDoSumario}>{funcao.resumo ? ts.mudar : ts.oferecer}</summary>
        <Form method="post" action="/perfil/servicos" noValidate className="group flex flex-col gap-3 pt-2">
          {escondidos("salvar")}
          <label className={classeDoRotulo}>
            {ts.unidade}
            <select name="unidade" defaultValue={vista.campos.unidade} className={classeDoCampo}>
              {UNIDADES.map((unidade) => (
                <option key={unidade} value={unidade}>
                  {UNIDADE[unidade]}
                </option>
              ))}
            </select>
          </label>
          {CAMPOS.map((item) => {
            const comum = {
              autoComplete: "off",
              name: item.campo,
              defaultValue: vista.campos[item.campo] || ("padrao" in item ? item.padrao : ""),
              "aria-invalid": certa && "campo" in certa && (certa.campo === item.campo || (certa.campo === "pacoteRecusado" && item.campo === "pacote")) ? true : undefined,
              className: classeDoCampo,
            };
            return (
              <label key={item.campo} className={`${classeDoRotulo} ${item.so}`}>
                {item.rotulo}
                {"linhas" in item ? <textarea {...comum} rows={3} /> : <input {...comum} type="text" inputMode={"decimal" in item ? "decimal" : "numeric"} />}
              </label>
            );
          })}
          <p className="text-sm text-tinta-suave">{ts.faixa}</p>
          <button type="submit" disabled={salvando} className={classeDoBotao}>
            {salvando ? t.salvando : conflito?.intencao === "salvar" ? (conflito.atual ? t.gravarMinha : ts.oferecerDeNovo) : t.salvar}
          </button>
          {conflito?.intencao === "salvar" ? ficar : null}
        </Form>
      </details>
      {funcao.resumo || conflito?.intencao === "tirar" ? (
        <details open={resposta?.intencao === "tirar" ? true : undefined}>
          <summary className={classeDoSumario}>{ts.tirar}</summary>
          <Form method="post" action="/perfil/servicos" className="flex flex-col gap-3 pt-2">
            {escondidos("tirar")}
            {funcao.resumo ? (
              <>
                <p>{unico ? ts.confirmarUltimo : ts.confirmarTirar}</p>
                {unico ? <input type="hidden" name="ultimo" value="sim" /> : null}
                <button type="submit" disabled={salvando} className={classeDoSecundario}>
                  {tiraMesmoAssim ? ts.tirarMesmo : ts.sim}
                </button>
              </>
            ) : null}
            {conflito?.intencao === "tirar" ? ficar : null}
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
  // Só o cartão salvo (ou o que ficou com o salvo) é montado de novo: o que está digitado nos outros fica.
  const [versoes, setVersoes] = useState<Record<string, string>>({});
  const daVolta = loaderData.funcao;
  if (daVolta && versoes[daVolta] !== local.key) setVersoes({ ...versoes, [daVolta]: local.key });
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
      <EnvioEmDuvida resposta={actionData} frase={t.duvida} para="tela" avisos={["salvo", "funcao"]} />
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
          {funcoes.length > 1 ? (
            <noscript>
              <p className="text-sm font-semibold">{ts.umPorVez}</p>
            </noscript>
          ) : null}
          <ul className="flex flex-col gap-3">
            {funcoes.map((funcao) => (
              <CartaoDoServico key={`${funcao.id}:${versoes[funcao.id] ?? ""}`} funcao={funcao} unico={total === 1} actionData={actionData} />
            ))}
          </ul>
        </>
      )}
    </main>
  );
}
