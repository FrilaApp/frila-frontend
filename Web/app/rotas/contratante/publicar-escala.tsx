import { useRef, useState } from "react";
import { Form, Link, redirect, useNavigation } from "react-router";

import { emDuvida, EnvioEmDuvida, semDuvida, useUltimoEnvio } from "../../componentes/envio-em-duvida";
import { AvisoDeMudanca, useMudouDepoisDaDuvida } from "../../componentes/mudou-depois-da-duvida";
import { campoDaEscala, identidadeDaEscala } from "../../identidade-da-escala";
import { incertasDoFormulario } from "../../identidade-do-envio";
import { ComCaixa, ErroDoCampo, ErroGeral } from "../../componentes/erro-de-formulario";
import { EscreverAoSuporte } from "../../componentes/escrever-ao-suporte";
import { useFocoNoErro } from "../../componentes/foco-no-erro";
import { escolherCasa, lerCadastroDaCasa, lerMinhasCasas } from "../../servidor/contratante/casa";
import { lerFuncoes, porCategoria } from "../../servidor/contratante/catalogo";
import {
  type CampoDoEvento,
  type ErrosDaEscala,
  ITEM_VAZIO,
  lerFormularioDaEscala,
  MAXIMO_DE_POSICOES_POR_VAGA,
  MAXIMO_DE_VAGAS,
  montarNovaEscala,
  nomeDoCampo,
  publicarEscala,
  type ValoresDaEscala,
  valoresDaEscala,
} from "../../servidor/contratante/escala";
import {
  type CampoDaVaga,
  dataMaximaInicioVaga,
  dataNoDf,
  ehUuid,
  type ProblemaDoCampo,
  type ValoresDaVaga,
} from "../../servidor/contratante/publicar-vaga";
import { lerValoresParaComparar } from "../../servidor/contratante/valores-para-comparar";
import { apiDoUsuario, valorParaCompararLigado } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { duvidaAoPublicar } from "../../textos/envio-em-duvida-publicar";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { contratanteEscala } from "../../textos/contratante-escala";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/publicar-escala";
import { avisoDoValor, enviandoEste, preencher, textoDoCampoRecusado } from "./comum";
import { ParaComparar, useTurnoEscolhido } from "./para-comparar";

const t = contratanteEscala;
const tv = textos.contratante.publicar;

type ErrosDoItem = Partial<Record<CampoDaVaga, string>>;
type Erros = { geral?: string; evento: Partial<Record<CampoDoEvento, string>>; itens: ErrosDoItem[] };
type Retorno =
  | { publicada: number; casaId: string; conferir?: true }
  | { publicada?: undefined; erros: Erros; valores: ValoresDaEscala; chave: string; versao: string; incertas?: string[] };

/** O primeiro envio que cai também deixa dúvida, mas só o que publica: "adicionar" e "remover" não gravam. */
export const handle = { duvidaSemResposta: (envio: FormData | undefined) => (envio?.get("intencao") ?? "publicar") === "publicar", camposDaQueda: campoDaEscala };

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ request, context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const leitura = await lerMinhasCasas(api);
  if (leitura.estado === "sem_sessao") throw redirect("/entrar");
  // Sem casa, conta de profissional ou servidor fora: o painel explica cada caso.
  const casa = leitura.estado === "ok" ? escolherCasa(leitura.casas, new URL(request.url).searchParams.get("casa")) : null;
  if (!casa) throw redirect("/painel");

  const [cadastro, funcoes, paraComparar] = await Promise.all([lerCadastroDaCasa(api, casa.id), lerFuncoes(api), lerValoresParaComparar(api, valorParaCompararLigado())]);
  if (cadastro.estado === "sem_sessao") throw redirect("/entrar");
  if (cadastro.estado !== "ok") throw redirect(`/painel?casa=${casa.id}`);

  return {
    casa: { id: casa.id, nome: casa.nome, endereco: cadastro.casa.endereco, regiao: cadastro.casa.regiao_administrativa },
    grupos: funcoes.estado === "ok" ? porCategoria(funcoes.funcoes) : [],
    funcoesIndisponiveis: funcoes.estado !== "ok",
    // Sem tabela, a página é a mesma de sempre, sem nem o campo vazio.
    ...(paraComparar.length > 0 ? { paraComparar } : {}),
    // Uma chave para a escala inteira: reenviar devolve a mesma escala, sem publicar de novo.
    chave: crypto.randomUUID(),
    dataMinima: dataNoDf(),
    dataMaxima: dataMaximaInicioVaga(),
  };
}

/** Texto de cada campo recusado. Na escala, o limite de pessoas por vaga é 100, e não 200. */
function textoDoItem(campo: CampoDaVaga, problema: ProblemaDoCampo): string {
  if (campo === "posicoes") return t.erros.posicoes;
  return textoDoCampoRecusado(campo, problema);
}

function errosDaTela(lidos: ErrosDaEscala): Erros {
  return {
    geral: t.erros.temErro,
    evento: Object.fromEntries(
      (Object.entries(lidos.evento) as Array<[CampoDoEvento, ProblemaDoCampo]>).map(([campo, problema]) => [
        campo,
        campo === "data" && problema === "alem_do_limite" ? tv.erros.diaAlemDoLimite : t.erros[campo],
      ]),
    ),
    itens: lidos.itens.map((item) =>
      Object.fromEntries((Object.entries(item) as Array<[CampoDaVaga, ProblemaDoCampo]>).map(([campo, problema]) => [campo, textoDoItem(campo, problema)])),
    ),
  };
}

export async function action({ request, context }: Route.ActionArgs): Promise<Retorno> {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const api = envio.api;
  const formulario = await request.formData();
  const valores = valoresDaEscala(formulario);
  const casaId = String(formulario.get("casa") ?? "");
  const chave = String(formulario.get("chave") ?? "");
  const intencao = String(formulario.get("intencao") ?? "publicar");
  const semErro = (): Erros => ({ evento: {}, itens: valores.itens.map(() => ({})) });
  // `versao` nova a cada resposta: a tela remonta os campos com os valores devolvidos (depois de remover uma vaga).
  let incertas = incertasDoFormulario(formulario);
  // Toda saída passa pela marca: ela só aparece se o envio ficou sem prova do que aconteceu.
  const volta = (erros: Erros, v: ValoresDaEscala = valores): Retorno => envio.comDuvida({ erros, valores: v, chave, versao: crypto.randomUUID(), ...(incertas.length > 0 ? { incertas } : {}) });

  if (intencao === "adicionar") {
    if (valores.itens.length >= MAXIMO_DE_VAGAS) return volta(semErro());
    const itens = [...valores.itens, { ...ITEM_VAZIO, dia: valores.data }];
    return volta({ evento: {}, itens: itens.map(() => ({})) }, { ...valores, itens });
  }
  if (intencao.startsWith("remover:")) {
    const indice = Number(intencao.slice("remover:".length));
    if (valores.itens.length <= 1 || !Number.isInteger(indice)) return volta(semErro());
    const itens = valores.itens.filter((_, i) => i !== indice);
    return volta({ evento: {}, itens: itens.map(() => ({})) }, { ...valores, itens });
  }

  if (!ehUuid(casaId) || !ehUuid(chave)) return volta({ ...semErro(), geral: tv.erros.formularioVelho });
  const lido = lerFormularioDaEscala(valores, { limitarDataInicioEm: new Date() });
  if (!lido.ok) return volta(errosDaTela(lido.erros));

  const cadastro = await lerCadastroDaCasa(api, casaId);
  if (cadastro.estado === "sem_sessao") throw redirect("/entrar");
  if (cadastro.estado === "sem_permissao") return volta({ ...semErro(), geral: tv.erros.semPermissao });
  if (cadastro.estado !== "ok") return volta({ ...semErro(), geral: tv.erros.indisponivel });

  const identidade = identidadeDaEscala(formulario);
  const resultado = await publicarEscala(api, montarNovaEscala(lido, cadastro.casa, chave), identidade);
  // Depois de um envio sem resposta, publicar outra coisa pode deixar as duas no ar: o sucesso repete que vale conferir.
  // Esta tentativa sai da lista se agora ganhou resposta, sucesso ou recusa, e volta se continuar sem.
  const outras = incertas.filter((antes) => antes !== identidade);
  incertas = envio.semResposta() ? [...outras, identidade] : outras;
  if (resultado.ok) return { publicada: resultado.vagas, casaId, ...(outras.length > 0 ? { conferir: true as const } : {}) };
  const erros = semErro();
  switch (resultado.motivo) {
    case "sem_sessao":
      throw redirect("/entrar");
    case "evento":
      erros.evento[resultado.campo] =
        resultado.campo === "nome" && resultado.tipo === "invalido" && valores.nome.length >= 3 && valores.nome.length <= 100
          ? t.erros.nomeRecusado
          : t.erros[resultado.campo];
      return volta({ ...erros, geral: t.erros.temErro });
    case "item":
      erros.itens[resultado.indice] = { [resultado.campo]: textoDoItem(resultado.campo, resultado.tipo) };
      return volta({ ...erros, geral: t.erros.temErro });
    case "horario_invalido":
      erros.itens[resultado.indice] = { dia: tv.erros.horarioInvalido };
      return volta({ ...erros, geral: t.erros.temErro });
    case "selecao_sem_antecedencia":
      erros.itens[resultado.indice] = { modo: tv.erros.selecaoSemAntecedencia };
      return volta({ ...erros, geral: t.erros.temErro });
    case "quantidade":
      return volta({ ...erros, geral: t.erros.quantidade });
    case "soma_de_posicoes":
      return volta({ ...erros, geral: t.erros.somaDePosicoes });
    case "cadastro_da_casa":
      return volta({ ...erros, geral: tv.erros.cadastroDaCasa });
    case "perfil_incompativel":
      return volta({ ...erros, geral: tv.erros.perfilIncompativel });
    case "sem_permissao":
      return volta({ ...erros, geral: tv.erros.semPermissao });
    case "conta_suspensa":
      return volta({ ...erros, geral: tv.erros.contaSuspensa });
    default:
      return volta({ ...erros, geral: tv.erros.indisponivel });
  }
}

const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";
const classeDoRotulo = "flex flex-col gap-2 font-semibold";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoSecundario = "min-h-11 self-start font-semibold underline underline-offset-4";

/** Atributos de acessibilidade do campo com erro. */
const sobre = (id: string, erro?: string, ajuda?: string) => ({
  "aria-invalid": erro ? true : undefined,
  "aria-describedby": [erro ? `erro-${id}` : null, ajuda].filter(Boolean).join(" ") || undefined,
});

type Grupos = Route.ComponentProps["loaderData"]["grupos"];
type Tabela = Route.ComponentProps["loaderData"]["paraComparar"];

function Ajuda({ id, texto }: { id: string; texto: string }) {
  return (
    <span id={id} className="text-sm font-normal text-tinta-suave">
      {texto}
    </span>
  );
}

function ItemDaEscala(props: {
  i: number;
  total: number;
  valores: ValoresDaVaga;
  erros: ErrosDoItem;
  grupos: Grupos;
  paraComparar: Tabela;
  podeRemover: boolean;
  dataMinima: string;
  dataMaxima: string;
}) {
  const { i, total, valores, erros, grupos, dataMinima, dataMaxima } = props;
  const nome = (campo: string) => nomeDoCampo(i, campo);
  const id = (campo: string) => `v${i}-${campo}`;
  // A ajuda se repete em cada vaga, junto do campo: cada uma com o seu `id`.
  const ajuda = (campo: string) => `ajuda-${id(campo)}`;
  const [valorDigitado, setValorDigitado] = useState(valores.valor);
  const avisoValor = avisoDoValor(valorDigitado);
  const vaga = useRef<HTMLFieldSetElement>(null);
  const { turno, aoMudar } = useTurnoEscolhido(vaga, valores, nome(""));
  return (
    <fieldset ref={vaga} onChange={aoMudar} className="flex flex-col gap-4 rounded-cartao border border-borda p-4">
      <legend className="px-1 font-titulo text-xl font-bold">{preencher(t.vaga, { n: i + 1, total })}</legend>

      <label className={classeDoRotulo} htmlFor={id("funcao_id")}>
        {tv.funcao}
        <select id={id("funcao_id")} name={nome("funcao_id")} required defaultValue={valores.funcao_id} className={classeDoCampo} {...sobre(id("funcao_id"), erros.funcao_id)}>
          <option value="">{tv.escolhaAFuncao}</option>
          {grupos.map((grupo) => (
            <optgroup key={grupo.categoria} label={grupo.categoria}>
              {grupo.funcoes.map((funcao) => (
                <option key={funcao.id} value={funcao.id}>
                  {funcao.nome}
                </option>
              ))}
            </optgroup>
          ))}
        </select>
        <ErroDoCampo id={`erro-${id("funcao_id")}`}>{erros.funcao_id}</ErroDoCampo>
      </label>

      <div className="flex flex-col gap-3">
        <label className={classeDoRotulo}>
          {tv.dia}
          <Ajuda id={ajuda("horario")} texto={tv.ajudaDoHorario} />
          <input name={nome("dia")} type="date" min={dataMinima} max={dataMaxima} required defaultValue={valores.dia} className={classeDoCampo} {...sobre(id("dia"), erros.dia, ajuda("horario"))} />
        </label>
        <ErroDoCampo id={`erro-${id("dia")}`}>{erros.dia}</ErroDoCampo>
        <div className="grid grid-cols-2 gap-3">
          <label className={classeDoRotulo}>
            {tv.inicio}
            <input name={nome("inicio")} type="time" required defaultValue={valores.inicio} className={classeDoCampo} {...sobre(id("inicio"), erros.inicio)} />
          </label>
          <label className={classeDoRotulo}>
            {tv.fim}
            <input name={nome("fim")} type="time" required defaultValue={valores.fim} className={classeDoCampo} {...sobre(id("fim"), erros.fim)} />
          </label>
        </div>
        <ErroDoCampo id={`erro-${id("inicio")}`}>{erros.inicio}</ErroDoCampo>
        <ErroDoCampo id={`erro-${id("fim")}`}>{erros.fim}</ErroDoCampo>
      </div>

      <label className={classeDoRotulo}>
        {tv.valor}
        <Ajuda id={ajuda("valor")} texto={tv.ajudaDoValor} />
        <input
          name={nome("valor")}
          type="text"
          inputMode="decimal"
          required
          defaultValue={valores.valor}
          onChange={(evento) => setValorDigitado(evento.target.value)}
          className={classeDoCampo}
          {...sobre(id("valor"), erros.valor, avisoValor ? `${ajuda("valor")} aviso-${id("valor")}` : ajuda("valor"))}
        />
        {avisoValor ? (
          <span id={`aviso-${id("valor")}`} role="status" className="text-sm font-normal text-tinta-suave">
            {avisoValor}
          </span>
        ) : null}
        <ErroDoCampo id={`erro-${id("valor")}`}>{erros.valor}</ErroDoCampo>
      </label>
      <ParaComparar tabela={props.paraComparar} turno={turno} />

      <label className={classeDoRotulo}>
        {tv.posicoes}
        <Ajuda id={ajuda("posicoes")} texto={t.posicoesNaEscala} />
        <input
          name={nome("posicoes")}
          type="number"
          min={1}
          max={MAXIMO_DE_POSICOES_POR_VAGA}
          required
          defaultValue={valores.posicoes}
          className={classeDoCampo}
          {...sobre(id("posicoes"), erros.posicoes, ajuda("posicoes"))}
        />
        <ErroDoCampo id={`erro-${id("posicoes")}`}>{erros.posicoes}</ErroDoCampo>
      </label>

      <fieldset className="flex flex-col gap-2" aria-describedby={erros.modo ? `erro-${id("modo")}` : undefined}>
        <legend className="font-semibold">{tv.modo}</legend>
        {(["urgencia", "selecao"] as const).map((modo) => (
          <label key={modo} className="flex min-h-12 items-center gap-3 rounded-controle border border-borda bg-superficie px-4 py-2">
            <input type="radio" name={nome("modo")} value={modo} defaultChecked={valores.modo === modo} className="size-5 shrink-0" />
            <span>{tv.modos[modo]}</span>
          </label>
        ))}
        <ErroDoCampo id={`erro-${id("modo")}`}>{erros.modo}</ErroDoCampo>
      </fieldset>

      <label className={classeDoRotulo}>
        {tv.responsavelLocal}
        <input name={nome("responsavel_local")} type="text" required defaultValue={valores.responsavel_local} className={classeDoCampo} {...sobre(id("responsavel_local"), erros.responsavel_local)} />
        <ErroDoCampo id={`erro-${id("responsavel_local")}`}>{erros.responsavel_local}</ErroDoCampo>
      </label>

      <div className="flex flex-col gap-1">
        {(
          [
            ["inclui_refeicao", tv.incluiRefeicao],
            ["inclui_transporte", tv.incluiTransporte],
            ["exige_material_proprio", tv.exigeMaterialProprio],
          ] as const
        ).map(([campo, rotulo]) => (
          <label key={campo} className="flex min-h-12 items-center gap-3">
            <input type="checkbox" name={nome(campo)} value="sim" defaultChecked={valores[campo]} className="size-5 shrink-0" />
            <span>{rotulo}</span>
          </label>
        ))}
      </div>

      <label className={classeDoRotulo}>
        {tv.traje}
        <input name={nome("traje")} type="text" defaultValue={valores.traje} className={classeDoCampo} {...sobre(id("traje"), erros.traje)} />
        <ErroDoCampo id={`erro-${id("traje")}`}>{erros.traje}</ErroDoCampo>
      </label>

      <label className={classeDoRotulo}>
        {tv.observacoes}
        <Ajuda id={ajuda("observacoes")} texto={tv.ajudaDasObservacoes} />
        <textarea name={nome("observacoes")} rows={3} defaultValue={valores.observacoes} className={`${classeDoCampo} py-3`} {...sobre(id("observacoes"), erros.observacoes, ajuda("observacoes"))} />
        <ErroDoCampo id={`erro-${id("observacoes")}`}>{erros.observacoes}</ErroDoCampo>
      </label>

      {props.podeRemover ? (
        <button type="submit" name="intencao" value={`remover:${i}`} formNoValidate className={classeDoSecundario}>
          {t.remover}
        </button>
      ) : null}
    </fieldset>
  );
}

const ESCALA_VAZIA: ValoresDaEscala = { nome: "", data: "", itens: [ITEM_VAZIO] };

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function PublicarEscala({ loaderData, actionData }: Route.ComponentProps) {
  const navegacao = useNavigation();
  const publicando = enviandoEste(navegacao, "publicar");
  const formulario = useFocoNoErro(actionData);
  const { casa, grupos } = loaderData;
  const ultimo = useUltimoEnvio();
  // Só o envio que publica grava: "adicionar" e "remover" não entram na comparação.
  const publicou = ultimo?.get("intencao") === "publicar" ? ultimo : undefined;
  const caida = emDuvida(actionData) && publicou ? identidadeDaEscala(publicou) : undefined;
  const mudanca = useMudouDepoisDaDuvida(formulario, actionData, caida, (atual, incerta) => identidadeDaEscala(atual) !== incerta);

  if (actionData?.publicada !== undefined) {
    return (
      <main className="mx-auto flex min-h-dvh max-w-md flex-col gap-6 p-6">
        <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
        <p role="status" className="font-semibold">
          {actionData.publicada === 1 ? t.publicadaUma : preencher(t.publicada, { n: actionData.publicada })}
        </p>
        {"conferir" in actionData ? <p role="status">{duvidaAoPublicar.confiraEscala}</p> : null}
        <Link to={`/painel?casa=${actionData.casaId}`} className={classeDoBotao + " inline-flex items-center justify-center"}>
          {t.irAoPainel}
        </Link>
      </main>
    );
  }

  const valores = actionData?.valores ?? ESCALA_VAZIA;
  const erros: Erros = semDuvida(actionData)?.erros ?? { evento: {}, itens: [] };
  const total = valores.itens.length;

  return (
    <main className="mx-auto flex min-h-dvh max-w-md flex-col gap-6 p-6">
      <Link to={`/painel?casa=${casa.id}`} className="min-h-11 font-semibold underline underline-offset-4">
        {t.voltar}
      </Link>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      <p>{t.subtitulo}</p>
      <p>
        <strong>{casa.nome}</strong>. {t.endereco} {casa.endereco}, {casa.regiao}.
      </p>

      <ComCaixa value={Boolean(erros.geral)}>
        <Form ref={formulario} key={actionData?.versao ?? "inicio"} method="post" className="flex flex-col gap-5" noValidate onChange={mudanca.ler}>
          <input type="hidden" name="casa" value={casa.id} />
          <input type="hidden" name="chave" value={actionData?.chave ?? loaderData.chave} />
          <input type="hidden" name="itens" value={total} />
          {mudanca.incertas.length > 0 ? <input type="hidden" name="incertas" value={JSON.stringify(mudanca.incertas)} /> : null}
          {/* O Enter num campo envia pelo primeiro botão do formulário: este publica, e não "Remover" nem "Adicionar". */}
          <button type="submit" name="intencao" value="publicar" tabIndex={-1} aria-hidden="true" className="sr-only">
            {t.publicar}
          </button>
          <EnvioEmDuvida resposta={actionData} pendente={mudanca.pendente} frase={duvidaAoPublicar.escala} para="painel" casa={casa.id} />
          <ErroGeral id="erro-geral">
            {erros.geral === tv.erros.cadastroDaCasa ? (
              <>
                <p>{erros.geral}</p>
                <EscreverAoSuporte />
              </>
            ) : (
              erros.geral
            )}
          </ErroGeral>

          <label className={classeDoRotulo}>
            {t.nome}
            <span id="ajuda-nome" className="text-sm font-normal text-tinta-suave">
              {t.ajudaDoNome}
            </span>
            <input name="nome" type="text" required minLength={3} maxLength={100} defaultValue={valores.nome} className={classeDoCampo} {...sobre("nome", erros.evento.nome, "ajuda-nome")} />
            <ErroDoCampo id="erro-nome">{erros.evento.nome}</ErroDoCampo>
          </label>

          <label className={classeDoRotulo}>
            {t.data}
            <input name="data" type="date" min={loaderData.dataMinima} max={loaderData.dataMaxima} required defaultValue={valores.data} className={classeDoCampo} {...sobre("data", erros.evento.data)} />
            <ErroDoCampo id="erro-data">{erros.evento.data}</ErroDoCampo>
          </label>

          {loaderData.funcoesIndisponiveis ? <p role="status">{tv.funcoesIndisponiveis}</p> : null}

          {valores.itens.map((item, i) => (
            <ItemDaEscala key={i} i={i} total={total} valores={item} erros={erros.itens[i] ?? {}} grupos={grupos} paraComparar={loaderData.paraComparar} podeRemover={total > 1} dataMinima={loaderData.dataMinima} dataMaxima={loaderData.dataMaxima} />
          ))}

          {total < MAXIMO_DE_VAGAS ? (
            <button type="submit" name="intencao" value="adicionar" formNoValidate className={classeDoSecundario}>
              {t.adicionar}
            </button>
          ) : (
            <p>{preencher(t.limite, { n: MAXIMO_DE_VAGAS })}</p>
          )}

          {mudanca.mudou ? <AvisoDeMudanca texto={duvidaAoPublicar.escalaMudou} para={`/painel?casa=${casa.id}`} rotulo={duvidaAoPublicar.abrirPainel} /> : null}
          <button type="submit" name="intencao" value="publicar" disabled={publicando} className={classeDoBotao}>
            {publicando ? t.publicando : t.publicar}
          </button>
        </Form>
      </ComCaixa>
    </main>
  );
}
