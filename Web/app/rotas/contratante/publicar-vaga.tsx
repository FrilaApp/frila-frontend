import { type FormEvent, useState } from "react";
import { Form, Link, redirect, useNavigation } from "react-router";

import { emDuvida, EnvioEmDuvida, semDuvida, useUltimoEnvio } from "../../componentes/envio-em-duvida";
import { AvisoDeMudanca, useMudouDepoisDaDuvida } from "../../componentes/mudou-depois-da-duvida";
import { CAMPOS_DA_IDENTIDADE_DA_VAGA, identidadeDaVaga } from "../../identidade-da-vaga";
import { incertasDoFormulario } from "../../identidade-do-envio";
import { ComCaixa, ErroDoCampo, ErroGeral } from "../../componentes/erro-de-formulario";
import { EscreverAoSuporte } from "../../componentes/escrever-ao-suporte";
import { useFocoNoErro } from "../../componentes/foco-no-erro";
import { escolherCasa, lerCadastroDaCasa, lerMinhasCasas } from "../../servidor/contratante/casa";
import { lerFuncoes, porCategoria } from "../../servidor/contratante/catalogo";
import {
  type CampoDaVaga,
  dataMaximaInicioVaga,
  dataNoDf,
  ehUuid,
  lerFormularioDaVaga,
  montarNovaVaga,
  publicarVaga,
  type ValoresDaVaga,
  valoresDoFormulario,
} from "../../servidor/contratante/publicar-vaga";
import { lerValoresParaComparar } from "../../servidor/contratante/valores-para-comparar";
import { apiDoUsuario, valorParaCompararLigado } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { duvidaAoPublicar } from "../../textos/envio-em-duvida-publicar";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/publicar-vaga";
import { avisoDoValor, textoDoCampoRecusado } from "./comum";
import { ParaComparar, useTurnoEscolhido } from "./para-comparar";

const t = textos.contratante.publicar;
type Erros = Partial<Record<CampoDaVaga, string>> & { geral?: string };
type Retorno = { erros: Erros; valores: ValoresDaVaga; chave: string; incertas?: string[] };

/** O primeiro envio que cai também deixa dúvida: a vaga pode ter sido publicada. */
export const handle = { duvidaSemResposta: true, camposDaQueda: CAMPOS_DA_IDENTIDADE_DA_VAGA };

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
    // Uma chave por formulário: reenviar (clique duplo, rede que caiu) devolve a mesma vaga, sem criar outra.
    chave: crypto.randomUUID(),
    dataMinima: dataNoDf(),
    dataMaxima: dataMaximaInicioVaga(),
  };
}

export async function action({ request, context }: Route.ActionArgs): Promise<Retorno> {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const api = envio.api;
  const formulario = await request.formData();
  const valores = valoresDoFormulario(formulario);
  const casaId = String(formulario.get("casa") ?? "");
  const chave = String(formulario.get("chave") ?? "");
  let incertas = incertasDoFormulario(formulario);
  // Toda saída passa pela marca: ela só aparece se o envio ficou sem prova do que aconteceu.
  const volta = (erros: Erros): Retorno => envio.comDuvida({ erros, valores, chave, ...(incertas.length > 0 ? { incertas } : {}) });

  if (!ehUuid(casaId) || !ehUuid(chave)) return volta({ geral: t.erros.formularioVelho });
  const lido = lerFormularioDaVaga(valores, { limitarDataInicioEm: new Date() });
  if (!lido.ok) {
    const erros: Erros = {};
    for (const [campo, problema] of Object.entries(lido.erros) as Array<[CampoDaVaga, string]>) {
      if (campo === "dia" && problema === "alem_do_limite") erros[campo] = t.erros.diaAlemDoLimite;
      else erros[campo] = campo === "dia" && problema === "obrigatorio" ? t.erros.dia : t.erros[campo];
    }
    return volta(erros);
  }

  const cadastro = await lerCadastroDaCasa(api, casaId);
  if (cadastro.estado === "sem_sessao") throw redirect("/entrar");
  if (cadastro.estado === "sem_permissao") return volta({ geral: t.erros.semPermissao });
  if (cadastro.estado !== "ok") return volta({ geral: t.erros.indisponivel });

  const identidade = identidadeDaVaga(formulario);
  const resultado = await publicarVaga(api, montarNovaVaga(lido.vaga, cadastro.casa, chave), identidade);
  // Depois de um envio sem resposta, publicar outra coisa pode deixar as duas no ar: o Painel repete que vale conferir.
  // Esta tentativa sai da lista se agora ganhou resposta, sucesso ou recusa, e volta se continuar sem.
  const outras = incertas.filter((antes) => antes !== identidade);
  incertas = envio.semResposta() ? [...outras, identidade] : outras;
  if (resultado.ok) throw redirect(`/painel?casa=${casaId}&publicada=1${outras.length > 0 ? "&conferir=1" : ""}`);
  switch (resultado.motivo) {
    case "sem_sessao":
      throw redirect("/entrar");
    case "campo":
      return volta({ [resultado.campo]: textoDoCampoRecusado(resultado.campo, resultado.tipo) });
    case "horario_invalido":
      return volta({ dia: t.erros.horarioInvalido });
    case "selecao_sem_antecedencia":
      return volta({ modo: t.erros.selecaoSemAntecedencia });
    case "cadastro_da_casa":
      return volta({ geral: t.erros.cadastroDaCasa });
    case "perfil_incompativel":
      return volta({ geral: t.erros.perfilIncompativel });
    case "sem_permissao":
      return volta({ geral: t.erros.semPermissao });
    case "conta_suspensa":
      return volta({ geral: t.erros.contaSuspensa });
    default:
      return volta({ geral: t.erros.indisponivel });
  }
}

const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";
const classeDoRotulo = "flex flex-col gap-2 font-semibold";
const classeDaCaixa = "flex min-h-12 items-center gap-3";

/** Atributos de acessibilidade do campo com erro. */
const sobre = (erros: Erros, campo: CampoDaVaga, ajuda?: string) => ({
  "aria-invalid": erros[campo] ? true : undefined,
  "aria-describedby": [erros[campo] ? `erro-${campo}` : null, ajuda].filter(Boolean).join(" ") || undefined,
});

const VAZIO: ValoresDaVaga = {
  funcao_id: "", dia: "", inicio: "", fim: "", valor: "", posicoes: "1", modo: "urgencia", responsavel_local: "",
  traje: "", observacoes: "", inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false,
};

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function PublicarVaga({ loaderData, actionData }: Route.ComponentProps) {
  const enviando = useNavigation().state !== "idle";
  const formulario = useFocoNoErro(actionData);
  const [acaoDosErros, setAcaoDosErros] = useState(actionData);
  const [errosLimpos, setErrosLimpos] = useState<ReadonlySet<string>>(() => new Set());
  if (actionData !== acaoDosErros) {
    setAcaoDosErros(actionData);
    setErrosLimpos(new Set());
  }
  const erros: Erros = Object.fromEntries(
    Object.entries(semDuvida(actionData)?.erros ?? {}).filter(([campo]) => !errosLimpos.has(campo)),
  );
  const valores = actionData?.valores ?? VAZIO;
  const { casa, grupos } = loaderData;
  const [valorDigitado, setValorDigitado] = useState(valores.valor);
  const [valorAnterior, setValorAnterior] = useState(valores.valor);
  if (valores.valor !== valorAnterior) {
    setValorAnterior(valores.valor);
    setValorDigitado(valores.valor);
  }
  const avisoValor = avisoDoValor(valorDigitado);
  const { turno, aoMudar } = useTurnoEscolhido(formulario, valores);
  const ultimo = useUltimoEnvio();
  const caida = emDuvida(actionData) && ultimo ? identidadeDaVaga(ultimo) : undefined;
  const mudanca = useMudouDepoisDaDuvida(formulario, actionData, caida, (atual, incerta) => identidadeDaVaga(atual) !== incerta);
  const aoAlterarFormulario = (evento: FormEvent<HTMLFormElement>) => {
    aoMudar(evento);
    mudanca.ler();
    const alvo = evento.target as { name?: string; getAttribute?: (k: string) => string | null } | null;
    const nome = alvo?.getAttribute?.("name") ?? alvo?.name ?? null;
    if (!nome) return;
    const limpar = nome === "dia" || nome === "inicio" || nome === "fim"
      ? [nome, "dia", "inicio", "fim", "geral"]
      : [nome, "geral"];
    if (limpar.some((campo) => campo in erros)) {
      setErrosLimpos((anterior) => new Set([...anterior, ...limpar]));
    }
  };

  return (
    <main className="mx-auto flex min-h-dvh max-w-md flex-col gap-6 p-6">
      <Link to={`/painel?casa=${casa.id}`} className="min-h-11 font-semibold underline underline-offset-4">
        {t.voltar}
      </Link>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      <p>
        <strong>{casa.nome}</strong>. {t.endereco} {casa.endereco}, {casa.regiao}.
      </p>

      <ComCaixa value={Boolean(semDuvida(actionData)?.erros?.geral)}>
        <Form ref={formulario} method="post" className="flex flex-col gap-5" noValidate onChange={aoAlterarFormulario}>
          <input type="hidden" name="casa" value={casa.id} />
          <input type="hidden" name="chave" value={actionData?.chave ?? loaderData.chave} />
          {mudanca.incertas.length > 0 ? <input type="hidden" name="incertas" value={JSON.stringify(mudanca.incertas)} /> : null}
          <EnvioEmDuvida resposta={actionData} pendente={mudanca.pendente} frase={duvidaAoPublicar.vaga} para="painel" casa={casa.id} />
          <ErroGeral id="erro-geral">
            {erros.geral === t.erros.cadastroDaCasa ? (
              <>
                <p>{erros.geral}</p>
                <EscreverAoSuporte />
              </>
            ) : (
              erros.geral
            )}
          </ErroGeral>

          <label className={classeDoRotulo} htmlFor="funcao_id">
            {t.funcao}
            <select id="funcao_id" name="funcao_id" required defaultValue={valores.funcao_id} className={classeDoCampo} {...sobre(erros, "funcao_id")}>
              <option value="">{t.escolhaAFuncao}</option>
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
            {loaderData.funcoesIndisponiveis ? <span role="status">{t.funcoesIndisponiveis}</span> : null}
            <ErroDoCampo id="erro-funcao_id">{erros.funcao_id}</ErroDoCampo>
          </label>

          <fieldset className="flex flex-col gap-3" aria-describedby="ajuda-horario">
            <legend className="font-semibold">{t.dia}</legend>
            <p id="ajuda-horario" className="text-sm text-tinta-suave">
              {t.ajudaDoHorario}
            </p>
            <input name="dia" type="date" min={loaderData.dataMinima} max={loaderData.dataMaxima} aria-label={t.dia} required defaultValue={valores.dia} className={classeDoCampo} {...sobre(erros, "dia")} />
            <ErroDoCampo id="erro-dia">{erros.dia}</ErroDoCampo>
            <div className="grid grid-cols-2 gap-3">
              <label className={classeDoRotulo}>
                {t.inicio}
                <input name="inicio" type="time" required defaultValue={valores.inicio} className={classeDoCampo} {...sobre(erros, "inicio")} />
              </label>
              <label className={classeDoRotulo}>
                {t.fim}
                <input name="fim" type="time" required defaultValue={valores.fim} className={classeDoCampo} {...sobre(erros, "fim")} />
              </label>
            </div>
            <ErroDoCampo id="erro-inicio">{erros.inicio}</ErroDoCampo>
            <ErroDoCampo id="erro-fim">{erros.fim}</ErroDoCampo>
          </fieldset>

          <label className={classeDoRotulo}>
            {t.valor}
            <span id="ajuda-valor" className="text-sm font-normal text-tinta-suave">
              {t.ajudaDoValor}
            </span>
            <input
              name="valor"
              type="text"
              inputMode="decimal"
              required
              defaultValue={valores.valor}
              onChange={(evento) => setValorDigitado(evento.target.value)}
              className={classeDoCampo}
              {...sobre(erros, "valor", avisoValor ? "ajuda-valor aviso-valor" : "ajuda-valor")}
            />
            {avisoValor ? (
              <span id="aviso-valor" role="status" className="text-sm font-normal text-tinta-suave">
                {avisoValor}
              </span>
            ) : null}
            <ErroDoCampo id="erro-valor">{erros.valor}</ErroDoCampo>
          </label>
          <ParaComparar tabela={loaderData.paraComparar} turno={turno} />

          <label className={classeDoRotulo}>
            {t.posicoes}
            <input name="posicoes" type="number" min={1} max={200} required defaultValue={valores.posicoes} className={classeDoCampo} {...sobre(erros, "posicoes")} />
            <ErroDoCampo id="erro-posicoes">{erros.posicoes}</ErroDoCampo>
          </label>

          <fieldset className="flex flex-col gap-2" aria-describedby={erros.modo ? "erro-modo" : undefined}>
            <legend className="font-semibold">{t.modo}</legend>
            {(["urgencia", "selecao"] as const).map((modo) => (
              <label key={modo} className="flex min-h-12 items-center gap-3 rounded-controle border border-borda bg-superficie px-4 py-2">
                <input type="radio" name="modo" value={modo} defaultChecked={valores.modo === modo} className="size-5 shrink-0" />
                <span>{t.modos[modo]}</span>
              </label>
            ))}
            <ErroDoCampo id="erro-modo">{erros.modo}</ErroDoCampo>
          </fieldset>

          <label className={classeDoRotulo}>
            {t.responsavelLocal}
            <input name="responsavel_local" type="text" required defaultValue={valores.responsavel_local} className={classeDoCampo} {...sobre(erros, "responsavel_local")} />
            <ErroDoCampo id="erro-responsavel_local">{erros.responsavel_local}</ErroDoCampo>
          </label>

          <div className="flex flex-col gap-1">
            {(
              [
                ["inclui_refeicao", t.incluiRefeicao],
                ["inclui_transporte", t.incluiTransporte],
                ["exige_material_proprio", t.exigeMaterialProprio],
              ] as const
            ).map(([nome, rotulo]) => (
              <label key={nome} className={classeDaCaixa}>
                <input type="checkbox" name={nome} value="sim" defaultChecked={valores[nome]} className="size-5 shrink-0" />
                <span>{rotulo}</span>
              </label>
            ))}
          </div>

          <label className={classeDoRotulo}>
            {t.traje}
            <input name="traje" type="text" defaultValue={valores.traje} className={classeDoCampo} {...sobre(erros, "traje")} />
            <ErroDoCampo id="erro-traje">{erros.traje}</ErroDoCampo>
          </label>

          <label className={classeDoRotulo}>
            {t.observacoes}
            <span id="ajuda-observacoes" className="text-sm font-normal text-tinta-suave">
              {t.ajudaDasObservacoes}
            </span>
            <textarea name="observacoes" rows={3} defaultValue={valores.observacoes} className={`${classeDoCampo} py-3`} {...sobre(erros, "observacoes", "ajuda-observacoes")} />
            <ErroDoCampo id="erro-observacoes">{erros.observacoes}</ErroDoCampo>
          </label>

          {mudanca.mudou ? <AvisoDeMudanca texto={duvidaAoPublicar.vagaMudou} para={`/painel?casa=${casa.id}`} rotulo={duvidaAoPublicar.abrirPainel} /> : null}
          <button type="submit" disabled={enviando} className="min-h-12 w-full rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao disabled:opacity-60">
            {enviando ? t.publicando : t.publicar}
          </button>
        </Form>
      </ComCaixa>
    </main>
  );
}
