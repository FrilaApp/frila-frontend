import { useEffect, useRef, useState } from "react";
import { Form, Link, redirect, useNavigation } from "react-router";

import {
  buscarProfissionais,
  type CampoDaBusca,
  type CartaoProfissional,
  type FalhaDaBusca,
  type FiltrosDaBusca,
  filtrosDoFormulario,
  lerFiltros,
  lerRegioes,
} from "../../servidor/contratante/busca";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { FraseDeFalha } from "../../componentes/frase-de-falha";
import { semRepetir } from "../../servidor/sessao";
import { emDuvida, EnvioEmDuvida, semDuvida, useUltimoEnvio } from "../../componentes/envio-em-duvida";
import { AvisoDeMudanca, useMudouDepoisDaDuvida } from "../../componentes/mudou-depois-da-duvida";
import { CAMPOS_DA_CHAMADA, type ChamadaIncerta, identidadeDaChamada, lerChamadaIncerta, MAXIMO_DE_CHAMADAS_EM_DUVIDA, termosQueIriam } from "../../identidade-da-chamada";
import { incertasDoFormulario } from "../../identidade-do-envio";
import { ErroDoCampo, ErroGeral } from "../../componentes/erro-de-formulario";
import { useFocoNoErro } from "../../componentes/foco-no-erro";
import { escolherCasa, lerCadastroDaCasa, lerMinhasCasas } from "../../servidor/contratante/casa";
import { lerFuncoes, porCategoria } from "../../servidor/contratante/catalogo";
import {
  type CampoDosTermos,
  chamarProfissional,
  type FalhaDaChamada,
  lerTermos,
  lerTermosDaVagaAberta,
  mesmaQuantia,
  pedidoDoTrabalho,
  pedidoPelaVaga,
  RECADO_MAXIMO,
  type TermosDaVagaAberta,
  type TermosDigitados,
  termosDoFormulario,
} from "../../servidor/contratante/chamar";
import { aindaPodeChamar } from "../../servidor/contratante/chamadas";
import { detalheDaVaga, lerPainel } from "../../servidor/contratante/painel";
import { diaEHoraDoFormulario, ehUuid, valorEmCentavos } from "../../servidor/contratante/publicar-vaga";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { formatarPeriodo, formatarValor } from "../../servidor/profissional/formato";
import { dataCivil } from "../../servidor/protocolo";
import { duvidaNaCasa } from "../../textos/envio-em-duvida-casa";
import { contratanteBusca } from "../../textos/contratante-busca";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/busca";
import { avisoDoValor, enderecoDaVaga, enviandoEste, preencher } from "./comum";

const t = contratanteBusca;
const tc = t.chamada;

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
  const agora = new Date();
  const vagaId = new URL(request.url).searchParams.get("vaga");
  const [funcoes, regioes, painel] = await Promise.all([lerFuncoes(api), lerRegioes(api), vagaId ? lerPainel(api, casa.id, agora) : null]);
  if (painel?.estado === "sem_sessao") throw redirect("/entrar");
  // Chamar outra pessoa para a mesma vaga. Nunca vira a busca comum calada: chamar dali criaria uma segunda vaga.
  const vaga = vagaId && painel?.estado === "ok" ? detalheDaVaga(painel.painel, vagaId) : null;
  const funcaoDaVaga = funcoes.estado === "ok" ? funcoes.funcoes.find((funcao) => funcao.nome.toLowerCase() === vaga?.funcao.toLowerCase()) : undefined;
  const aceitaChamada = vaga !== null && vaga.soPorChamada && aindaPodeChamar(vaga.inicioEm, agora);
  return {
    casa: { id: casa.id, nome: casa.nome },
    // Pediram uma vaga: não deu para ler, ou ela já não aceita chamada.
    avisoDaVaga: !vagaId || aceitaChamada ? null : painel?.estado === "ok" ? ("nao_aceita" as const) : ("sem_ler" as const),
    vaga:
      aceitaChamada
        ? {
            id: vaga.id,
            inicioEm: vaga.inicioEm,
            resumo: [vaga.funcao, vaga.dia, vaga.horario, vaga.valor].join(" · "),
            filtros: { funcao_id: funcaoDaVaga?.id ?? "", regiao_id: "", dia: diaEHoraDoFormulario(vaga.inicioEm).dia, inicio: diaEHoraDoFormulario(vaga.inicioEm).hora, fim: diaEHoraDoFormulario(vaga.fimEm).hora },
          }
        : null,
    grupos: funcoes.estado === "ok" ? porCategoria(funcoes.funcoes) : [],
    regioes: regioes ?? [],
    catalogoIndisponivel: funcoes.estado !== "ok" || !regioes,
    ...semRepetir(sessao),
  };
}

/** O que a chamada deu para este profissional. */
type Situacao =
  | { tipo: "enviada" }
  | { tipo: "falha"; motivo: Exclude<FalhaDaChamada, "sem_sessao">; pelaVaga?: boolean }
  | { tipo: "vaga_aberta" }
  | { tipo: "vaga_aberta_sem_termos" }
  | { tipo: "recorrencia"; vagaId?: string };

/** O cartão como a tela mostra: só o que ajuda a decidir quem chamar (CD-B07). Nunca contato nem sobrenome. */
type Cartao = {
  id: string;
  nome: string;
  servico: string;
  preco: string;
  regioes: string;
  distancia: string;
  reputacao: string;
  disponivel: boolean;
  /** Uma chave por profissional: o reenvio devolve a mesma chamada. */
  chave: string;
  /** A busca foi aberta por uma vaga: os termos são os dela, e a tela não mostra os da chamada. */
  vagaId?: string;
  /** A vaga aberta que este cartão oferece, com o resumo dela: só o botão ao lado do resumo chama por ela. */
  oferta?: { vagaId: string; termos: string };
  situacao?: Situacao;
};

function cartaoParaTela(cartao: CartaoProfissional): Cartao {
  const { servico, reputacao } = cartao;
  const unidade = t.unidade[servico.unidade];
  const preco =
    servico.unidade === "a_combinar" || servico.valor_centavos == null
      ? t.unidade.a_combinar
      : preencher(t.preco, {
          valor: servico.valor_max_centavos
            ? preencher(t.faixaDePreco, { min: formatarValor(servico.valor_centavos), max: formatarValor(servico.valor_max_centavos) })
            : formatarValor(servico.valor_centavos),
          unidade,
        });
  return {
    id: cartao.id,
    nome: cartao.nome,
    servico: servico.funcao.nome,
    preco,
    regioes: cartao.atende_todo_df ? t.atendeTodoDf : preencher(t.atende, { regioes: cartao.regioes.map((r) => r.nome).join(", ") }),
    distancia: t.distancia[cartao.distancia_faixa],
    reputacao: reputacao.total > 0 ? preencher(t.chamariamDeNovo, { positivas: reputacao.positivas, total: reputacao.total }) : t.semAvaliacoes,
    disponivel: cartao.disponivel_no_horario === true,
    chave: crypto.randomUUID(),
  };
}

/** A oferta volta com o cartão para o botão continuar ali depois de um envio sem resposta. É texto de tela e um id. */
function lerOferta(bruta: unknown): Pick<Cartao, "oferta"> {
  const { vagaId, termos } = (bruta ?? {}) as { vagaId?: unknown; termos?: unknown };
  return typeof vagaId === "string" && ehUuid(vagaId) && typeof termos === "string" ? { oferta: { vagaId, termos } } : {};
}

/**
 * A lista volta no formulário (campo `cartoes`), para chamar sem buscar de novo (a busca gasta o limite). É texto de
 * tela; o que vai ao servidor (o id e a chave) é conferido aqui e de novo pelo servidor.
 */
function cartoesDoFormulario(bruto: string): Cartao[] | null {
  try {
    const lista: unknown = JSON.parse(bruto);
    if (!Array.isArray(lista) || lista.length > 20) return null;
    const texto = (valor: unknown) => (typeof valor === "string" ? valor : "");
    const cartoes = lista.map((item: Record<string, unknown>): Cartao => ({
      id: texto(item.id), nome: texto(item.nome), servico: texto(item.servico), preco: texto(item.preco), regioes: texto(item.regioes),
      distancia: texto(item.distancia), reputacao: texto(item.reputacao), disponivel: item.disponivel === true, chave: texto(item.chave),
      ...(ehUuid(texto(item.vagaId)) ? { vagaId: texto(item.vagaId) } : {}),
      ...(item.situacao && typeof item.situacao === "object" && (item.situacao as Situacao).tipo === "enviada" ? { situacao: { tipo: "enviada" as const } } : {}),
      ...lerOferta(item.oferta),
    }));
    return cartoes.every((c) => ehUuid(c.id) && ehUuid(c.chave)) ? cartoes : null;
  } catch {
    return null;
  }
}

const INCLUSOS_VAZIOS = { inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false };
const TERMOS_VAZIOS: TermosDigitados = { dia: "", inicio: "", fim: "", valor: "", responsavel_local: "", recado: "", total: false, ...INCLUSOS_VAZIOS };

const CAMPOS_DO_PEDIDO = ["funcao_id", ...Object.keys(TERMOS_VAZIOS)];
const PREFIXO_NA_CHAMADA = "busca_";
/**
 * Só a tela desta versão manda este campo, e só com ele a chave acompanha o conteúdo. Uma aba aberta antes pode ter um
 * envio sem resposta que chegou com a chave do cartão: reenviar com ela devolve a mesma chamada, e outra chave criaria
 * a segunda, se o profissional já tivesse aceitado.
 */
const CHAVE_PELO_CONTEUDO = "chave_pelo_conteudo";

function resumoDosTermos(termos: TermosDaVagaAberta): string {
  const inclusos =
    termos.inclui_refeicao && termos.inclui_transporte
      ? tc.refeicaoETransporte
      : termos.inclui_refeicao
        ? tc.soRefeicao
        : termos.inclui_transporte
          ? tc.soTransporte
          : tc.semInclusos;
  const partes = [termos.funcao, formatarPeriodo(termos.inicioEm, termos.fimEm), formatarValor(termos.valorCentavos), inclusos];
  if (termos.exige_material_proprio) partes.push(tc.levaMaterial);
  return partes.join(" · ");
}

type Lista = {
  estado: "ok";
  filtros: FiltrosDaBusca;
  cartoes: Cartao[];
  proximoCursor: string | null;
  termos: TermosDigitados;
  errosDosTermos: Partial<Record<CampoDosTermos, true>>;
  aviso?: string;
  /** As chamadas que ficaram sem resposta (ver `identidade-da-chamada.ts`). */
  incertas?: string[];
};
type Retorno = Lista | { estado: "erro"; filtros: FiltrosDaBusca; campo?: CampoDaBusca; falha?: Exclude<FalhaDaBusca, "sem_sessao">; incertas?: string[] };

/** Só estes envios chamam alguém: buscar e conferir não gravam. */
const CHAMA = /^(chamar|usar_vaga|confirmar):/;
export const handle = { duvidaSemResposta: (envio: FormData | undefined) => CHAMA.test(String(envio?.get("intencao") ?? "")), camposDaQueda: CAMPOS_DA_CHAMADA };

export async function action({ request, context }: Route.ActionArgs): Promise<Retorno> {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const formulario = await request.formData();
  const casaId = String(formulario.get("casa") ?? "");
  const intencao = String(formulario.get("intencao") ?? "buscar");
  const filtros = filtrosDoFormulario(formulario, intencao === "buscar" ? "" : PREFIXO_NA_CHAMADA);
  // Campo do pedido repetido é página velha: ficar com o primeiro mandaria outra coisa que não a que está na tela.
  const repetido = CAMPOS_DO_PEDIDO.some((campo) => formulario.getAll(campo).length > 1);
  const vagaId = String(formulario.get("vaga") ?? "");
  let incertas = incertasDoFormulario(formulario, MAXIMO_DE_CHAMADAS_EM_DUVIDA);
  const comIncertas = incertas.length > 0 ? { incertas } : {};
  if (!ehUuid(casaId)) return { estado: "erro", filtros, falha: "sem_permissao", ...comIncertas };

  if (intencao === "buscar") {
    if (repetido) return { estado: "erro", filtros, falha: "cursor_invalido", ...comIncertas };
    const cursor = String(formulario.get("cursor") ?? "") || undefined;
    const lido = lerFiltros(filtros);
    if (!lido.ok) return { estado: "erro", filtros, campo: lido.campo, ...comIncertas };
    const resultado = await buscarProfissionais(api, casaId, lido.corpo, cursor);
    if (resultado.ok) {
      // O horário da busca já vem nos termos da chamada (a pessoa pode mudar).
      const termos = { ...TERMOS_VAZIOS, dia: filtros.dia, inicio: filtros.inicio, fim: filtros.fim };
      // Quem foi chamado sem resposta volta com a mesma chave: chamar de novo, nos mesmos termos, não cria outra chamada.
      const chaves = new Map(incertas.map(lerChamadaIncerta).flatMap((antes) => (antes ? [[antes.quem, antes.chave] as const] : [])));
      const cartoesDaBusca = resultado.itens.map((item) => {
        const cartao = cartaoParaTela(item);
        return { ...cartao, chave: chaves.get(cartao.id) ?? cartao.chave, ...(ehUuid(vagaId) ? { vagaId } : {}) };
      });
      return { estado: "ok", filtros, cartoes: cartoesDaBusca, proximoCursor: resultado.proximoCursor, termos, errosDosTermos: {}, ...comIncertas };
    }
    if (resultado.motivo === "sem_sessao") throw redirect("/entrar");
    if (resultado.motivo === "campo") return { estado: "erro", filtros, campo: resultado.campo, ...comIncertas };
    return { estado: "erro", filtros, falha: resultado.motivo, ...comIncertas };
  }

  // Daqui para baixo, a lista já está na tela: chamar, chamar pela vaga aberta, ou o Enter (só confere).
  const cartoes = cartoesDoFormulario(String(formulario.get("cartoes") ?? ""));
  const termos = termosDoFormulario(formulario);
  const proximoCursor = String(formulario.get("proximo_cursor") ?? "") || null;
  if (!cartoes) return { estado: "erro", filtros, falha: "cursor_invalido", ...comIncertas };
  // Sem quantia válida não há o que ficar confirmado: a caixa volta desmarcada.
  const naTela = valorEmCentavos(termos.valor) === null ? { ...termos, total: false } : termos;
  const lista = (mudancas: Partial<Lista> = {}): Lista => ({ estado: "ok", filtros, cartoes, proximoCursor, termos: naTela, errosDosTermos: {}, ...(incertas.length > 0 ? { incertas } : {}), ...mudancas });
  if (repetido) return lista({ aviso: tc.erros.formularioVelho });
  // O botão de cada cartão diz o gesto e de quem: `chamar:<id>`, `usar_vaga:<id>:<vaga>` ou `confirmar:<id>` (aviso J7).
  const [gesto = "", profissionalId = "", vagaAberta = ""] = intencao.split(":");
  const cartao = cartoes.find((c) => c.id === profissionalId);
  if (!["chamar", "usar_vaga", "confirmar"].includes(gesto) || !cartao || cartao.situacao?.tipo === "enviada") return lista();
  if (gesto === "usar_vaga" && !ehUuid(vagaAberta)) return lista();
  const confirmo = gesto === "confirmar";
  // "Chamar" manda o que está na tela. Pela vaga oferecida, só o botão que mostra os termos dela (e a confirmação dele).
  const vagaDoPedido = gesto !== "chamar" && ehUuid(vagaAberta) ? vagaAberta : cartao.vagaId;

  let corpo;
  if (vagaDoPedido) {
    // Pela vaga aberta, os termos são os dela: só o recado vai.
    if (termos.recado.length > RECADO_MAXIMO) return lista({ errosDosTermos: { recado: true } });
    corpo = pedidoPelaVaga(casaId, cartao.id, vagaDoPedido, cartao.chave, termos.recado, confirmo);
  } else {
    const lido = lerTermos(termos);
    if (!lido.ok) return lista({ errosDosTermos: lido.erros });
    if (!ehUuid(filtros.funcao_id)) return lista({ aviso: tc.erros.formularioVelho });
    const cadastro = await lerCadastroDaCasa(api, casaId);
    if (cadastro.estado === "sem_sessao") throw redirect("/entrar");
    if (cadastro.estado !== "ok") return lista({ aviso: cadastro.estado === "sem_permissao" ? tc.erros.sem_permissao : tc.erros.cadastroDaCasa });
    corpo = pedidoDoTrabalho(cadastro.casa, cartao.id, filtros.funcao_id, lido.termos, cartao.chave, confirmo);
  }

  let erroDosTermos: Partial<Record<CampoDosTermos, true>> = {};
  const identidade = identidadeDaChamada(formulario, cartao.id, vagaDoPedido);
  const resultado = await chamarProfissional(api, corpo, formulario.has(CHAVE_PELO_CONTEUDO) ? identidade : undefined);
  // Se a nova tentativa deu certo, a dúvida anterior sobre a mesma pessoa sai; sobre outra pessoa continua. Se falhou claro, sai só essa tentativa; se caiu de novo, volta abaixo.
  incertas = incertas.filter((bruta) => {
    const item = lerChamadaIncerta(bruta);
    return resultado.ok ? item?.quem !== cartao.id : item?.identidade !== identidade;
  });
  if (resultado.ok) {
    cartao.situacao = { tipo: "enviada" };
    delete cartao.oferta;
  } else if (resultado.motivo === "sem_sessao") {
    throw redirect("/entrar");
  } else if (resultado.motivo === "trabalho_ja_aberto") {
    // Nunca repete sozinho: mostra os termos da vaga aberta e espera a casa confirmar.
    const termosDaVaga = await lerTermosDaVagaAberta(api, resultado.vagaId);
    if (termosDaVaga) cartao.oferta = { vagaId: resultado.vagaId, termos: resumoDosTermos(termosDaVaga) };
    cartao.situacao = { tipo: termosDaVaga ? "vaga_aberta" : "vaga_aberta_sem_termos" };
  } else if (resultado.motivo === "recorrencia") {
    cartao.situacao = { tipo: "recorrencia", ...(vagaDoPedido && !cartao.vagaId ? { vagaId: vagaDoPedido } : {}) };
  } else {
    cartao.situacao = { tipo: "falha", motivo: resultado.motivo, ...(vagaDoPedido && !cartao.vagaId ? { pelaVaga: true } : {}) };
    // A vaga que acabou, ou a pessoa que já tem chamada aberta: o botão dela não serve mais.
    if (resultado.motivo === "vaga_encerrada" || resultado.motivo === "ja_aberta") delete cartao.oferta;
    if (resultado.motivo === "incerto") incertas.push(JSON.stringify({ quem: cartao.id, chave: cartao.chave, identidade } satisfies ChamadaIncerta));
    if (resultado.motivo === "recado") erroDosTermos = { recado: true };
    if (resultado.motivo === "responsavel" || resultado.motivo === "responsavel_local") erroDosTermos = { responsavel_local: true };
  }
  return lista(Object.keys(erroDosTermos).length > 0 ? { errosDosTermos: erroDosTermos } : {});
}

const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";
const classeDoRotulo = "flex flex-col gap-2 font-semibold";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoSecundario = "min-h-11 rounded-controle border border-borda px-4 font-semibold disabled:opacity-60";
const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";

const SEM_FILTROS: FiltrosDaBusca = { funcao_id: "", regiao_id: "", dia: "", inicio: "", fim: "" };

/**
 * Os filtros da busca, escondidos, para a página seguinte e para a chamada (a função do trabalho). Na chamada, o horário
 * da busca vai com prefixo, para não repetir os campos dos termos.
 */
function FiltrosEscondidos({ filtros, naChamada }: { filtros: FiltrosDaBusca; naChamada?: boolean }) {
  return (Object.keys(filtros) as Array<keyof FiltrosDaBusca>).map((nome) => {
    const comPrefixo = naChamada && (nome === "dia" || nome === "inicio" || nome === "fim");
    return <input key={nome} type="hidden" name={comPrefixo ? `${PREFIXO_NA_CHAMADA}${nome}` : nome} value={filtros[nome]} />;
  });
}

/** O botão em andamento é deste cartão? (o valor do botão termina no gesto e no id dele). */
const enviandoPara = (navegacao: { formData?: FormData }, id: string) => String(navegacao.formData?.get("intencao") ?? "").split(":")[1] === id;

function SituacaoDoCartao({ cartao, enviando, duvida }: { cartao: Cartao; enviando: boolean; duvida: boolean }) {
  const s = cartao.situacao;
  // Em dúvida, as recusas somem. "Chamada enviada" é de um envio confirmado, e as perguntas guardam os seus botões.
  if (!s || (duvida && (s.tipo === "falha" || s.tipo === "vaga_aberta_sem_termos"))) return null;
  if (s.tipo === "enviada") return <p role="status" className="font-semibold">{tc.enviada}</p>;
  if (s.tipo === "falha" && s.motivo === "casa_sem_endereco") {
    return (
      <ErroGeral>
        <p>{tc.erros[s.motivo]}</p>
        <a href="mailto:suporte@frilabr.com" className={`${classeDoLink} self-start`}>
          {textos.contratanteModeracao.escreverAoSuporte}
        </a>
      </ErroGeral>
    );
  }
  if (s.tipo === "falha") return <ErroGeral>{s.pelaVaga && s.motivo === "incerto" ? tc.incertoPelaVaga : tc.erros[s.motivo]}</ErroGeral>;
  if (s.tipo === "vaga_aberta_sem_termos") return <ErroGeral>{tc.vagaAbertaSemTermos}</ErroGeral>;
  if (s.tipo === "vaga_aberta") return null;
  return (
    <div role="alert" className="flex flex-col gap-2">
      <p className="font-semibold">{tc.j7Titulo}</p>
      <p>{tc.j7Mensagem}</p>
      {s.vagaId && cartao.oferta ? <p>{preencher(tc.vagaDoAviso, { termos: cartao.oferta.termos })}</p> : null}
      <button type="submit" name="intencao" value={s.vagaId ? `confirmar:${cartao.id}:${s.vagaId}` : `confirmar:${cartao.id}`} formNoValidate disabled={enviando} className={classeDoSecundario}>
        {tc.j7Confirmar}
      </button>
    </div>
  );
}

/** A vaga aberta deste cartão: o resumo e o botão que chama por ela. */
function OfertaDaVaga({ cartao, enviando }: { cartao: Cartao; enviando: boolean }) {
  const { oferta, situacao } = cartao;
  // Com o aviso J7 à vista, fica só a ação dele.
  if (!oferta || situacao?.tipo === "recorrencia") return null;
  return (
    <ErroGeral>
      <p>{preencher(tc.vagaAberta, { termos: oferta.termos })}</p>
      <button type="submit" name="intencao" value={`usar_vaga:${cartao.id}:${oferta.vagaId}`} formNoValidate disabled={enviando} className={classeDoSecundario}>
        {preencher(tc.usarVaga, { nome: cartao.nome })}
      </button>
    </ErroGeral>
  );
}

function TermosDaChamada({ termos, erros, diaDaBusca }: { termos: TermosDigitados; erros: Partial<Record<CampoDosTermos, true>>; diaDaBusca: string }) {
  // O dia que está no campo: uma busca nova troca o da busca e não o que a pessoa já tinha escolhido aqui.
  const campoDoDia = useRef<HTMLInputElement>(null);
  const [dia, setDia] = useState(termos.dia);
  const lerODia = () => {
    if (campoDoDia.current) setDia(campoDoDia.current.value);
  };
  useEffect(lerODia);
  const [valorDigitado, setValorDigitado] = useState(termos.valor);
  const [valorAnterior, setValorAnterior] = useState(termos.valor);
  if (termos.valor !== valorAnterior) {
    setValorAnterior(termos.valor);
    setValorDigitado(termos.valor);
  }
  const avisoValor = avisoDoValor(valorDigitado);
  // Mudou o valor, a confirmação cai. A comparação é com o que estava no campo, que nem sempre é o da última resposta.
  const campoDoValor = useRef<HTMLInputElement>(null);
  const campoDoTotal = useRef<HTMLInputElement>(null);
  const valorNoCampo = useRef(termos.valor);
  const conferirOTotal = (agora: string) => {
    if (campoDoTotal.current && !mesmaQuantia(valorNoCampo.current, agora)) campoDoTotal.current.checked = false;
    valorNoCampo.current = agora;
  };
  // A quantia do momento da marca vai no formulário: o envio confere, mesmo se o campo mudar sem avisar a tela.
  const [valorDaMarca, setValorDaMarca] = useState(termos.total ? termos.valor : null);
  useEffect(() => {
    // O que a pessoa mudou antes de o JavaScript chegar não passou pelo `onChange`.
    if (campoDoValor.current) conferirOTotal(campoDoValor.current.value);
  }, []);
  // A resposta que recusa o valor ou pede a confirmação desmarca também a caixa que ficou marcada na tela.
  useEffect(() => {
    if ((erros.valor || erros.total) && campoDoTotal.current) campoDoTotal.current.checked = false;
  }, [erros]);
  const sobre = (campo: CampoDosTermos, ajuda?: string) => ({
    "aria-invalid": erros[campo] ? true : undefined,
    "aria-describedby": [erros[campo] ? `erro-${campo}` : null, ajuda].filter(Boolean).join(" ") || undefined,
  });
  const erro = (campo: CampoDosTermos) => {
    if (!erros[campo]) return undefined;
    if (campo === "responsavel_local" && termos.responsavel_local) return tc.erros.responsavel;
    return tc.erros[campo];
  };
  return (
    <fieldset className="flex flex-col gap-4 rounded-cartao border border-borda p-4">
      <legend className="px-1 font-titulo text-xl font-bold">{tc.titulo}</legend>
      <p>{tc.explicacao}</p>
      <label className={classeDoRotulo}>
        {t.dia}
        <input ref={campoDoDia} name="dia" type="date" defaultValue={termos.dia} onChange={lerODia} className={classeDoCampo} {...sobre("dia")} />
      </label>
      <div className="grid grid-cols-2 gap-3">
        <label className={classeDoRotulo}>
          {t.inicio}
          <input name="inicio" type="time" defaultValue={termos.inicio} className={classeDoCampo} {...sobre("dia")} />
        </label>
        <label className={classeDoRotulo}>
          {t.termino}
          <input name="fim" type="time" defaultValue={termos.fim} className={classeDoCampo} {...sobre("dia")} />
        </label>
      </div>
      <ErroDoCampo id="erro-dia">{erro("dia")}</ErroDoCampo>
      {diaDaBusca && dia && dia !== diaDaBusca ? (
        <p role="status" className="text-sm">
          {tc.outroDia.replace("{termos}", dataCivil(dia)).replace("{busca}", dataCivil(diaDaBusca))}
        </p>
      ) : null}
      <label className={classeDoRotulo}>
        {tc.valor}
        <span id="ajuda-valor-total" className="text-sm font-normal text-tinta-suave">
          {tc.ajudaDoValor}
        </span>
        <input
          name="valor"
          type="text"
          inputMode="decimal"
          ref={campoDoValor}
          defaultValue={termos.valor}
          onChange={(evento) => {
            conferirOTotal(evento.target.value);
            setValorDigitado(evento.target.value);
          }}
          className={classeDoCampo}
          {...sobre("valor", avisoValor ? "ajuda-valor-total aviso-valor" : "ajuda-valor-total")}
        />
        {avisoValor ? (
          <span id="aviso-valor" role="status" className="text-sm font-normal text-tinta-suave">
            {avisoValor}
          </span>
        ) : null}
        <ErroDoCampo id="erro-valor">{erro("valor")}</ErroDoCampo>
      </label>
      <label className="flex min-h-12 items-center gap-3">
        <input
          ref={campoDoTotal}
          type="checkbox"
          name="total"
          value="sim"
          defaultChecked={termos.total}
          onChange={(evento) => setValorDaMarca(evento.target.checked ? (campoDoValor.current?.value ?? "") : null)}
          className="size-5 shrink-0"
          {...sobre("total")}
        />
        <span>{tc.total}</span>
      </label>
      {valorDaMarca !== null ? <input type="hidden" name="valor_confirmado" value={valorDaMarca} /> : null}
      <ErroDoCampo id="erro-total">{erro("total")}</ErroDoCampo>
      <label className={classeDoRotulo}>
        {tc.responsavel}
        <input name="responsavel_local" type="text" defaultValue={termos.responsavel_local} className={classeDoCampo} {...sobre("responsavel_local")} />
        <ErroDoCampo id="erro-responsavel_local">{erro("responsavel_local")}</ErroDoCampo>
      </label>
      <div className="flex flex-col gap-1">
        {(
          [
            ["inclui_refeicao", tc.incluiRefeicao],
            ["inclui_transporte", tc.incluiTransporte],
            ["exige_material_proprio", tc.exigeMaterialProprio],
          ] as const
        ).map(([nome, rotulo]) => (
          <label key={nome} className="flex min-h-12 items-center gap-3">
            <input type="checkbox" name={nome} value="sim" defaultChecked={termos[nome]} className="size-5 shrink-0" />
            <span>{rotulo}</span>
          </label>
        ))}
      </div>
      <Recado valor={termos.recado} errado={erros.recado} />
    </fieldset>
  );
}

function Recado({ valor, errado }: { valor: string; errado?: true }) {
  return (
    <label className={classeDoRotulo}>
      {tc.recado}
      <textarea
        name="recado"
        rows={3}
        maxLength={RECADO_MAXIMO}
        defaultValue={valor}
        className={`${classeDoCampo} py-3`}
        aria-invalid={errado}
        aria-describedby={errado ? "erro-recado" : undefined}
      />
      <ErroDoCampo id="erro-recado">{errado ? (valor.length > RECADO_MAXIMO ? tc.erros.recadoLongo : tc.erros.recado) : undefined}</ErroDoCampo>
    </label>
  );
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function BuscaDaCasa({ loaderData, actionData }: Route.ComponentProps) {
  const navegacao = useNavigation();
  const ocupado = navegacao.state !== "idle";
  const buscando = enviandoEste(navegacao, "buscar");
  const { casa, grupos, regioes, vaga } = loaderData;
  const filtros = actionData?.filtros ?? vaga?.filtros ?? SEM_FILTROS;
  const semLerAVaga = loaderData.avisoDaVaga === "sem_ler";
  const vagaNoFormulario = vaga ? <input type="hidden" name="vaga" value={vaga.id} /> : null;
  // A lista, os filtros e os termos são dados e ficam; recusa e aviso só valem sem dúvida.
  const certa = semDuvida(actionData);
  const duvida = emDuvida(actionData);
  const campo = certa?.estado === "erro" ? certa.campo : undefined;
  const falha = certa?.estado === "erro" ? certa.falha : undefined;
  const erroDoCampo = (nome: CampoDaBusca) => (campo === nome ? t.erros[nome] : undefined);
  const invalido = (nome: CampoDaBusca) => (campo === nome ? { "aria-invalid": true, "aria-describedby": `erro-${nome}` } : {});
  const lista = actionData?.estado === "ok" ? actionData : null;
  const formularioDaBusca = useFocoNoErro(actionData);
  // Só os erros dos termos puxam o foco: o aviso de um cartão já aparece embaixo do botão que a pessoa tocou.
  const errosDosTermos = (duvida ? null : lista?.errosDosTermos) ?? {};
  const formularioDaChamada = useFocoNoErro(Object.keys(errosDosTermos).length > 0 ? lista : null);
  const ultimo = useUltimoEnvio();
  // Só o que chama grava: buscar, conferir e trocar de página não entram na comparação.
  const chamou = CHAMA.test(String(ultimo?.get("intencao") ?? "")) ? ultimo : undefined;
  const caida = ((): string | undefined => {
    if (!duvida || !chamou) return undefined;
    const [, quem = "", vagaAberta = ""] = String(chamou.get("intencao")).split(":");
    const cartao = lista?.cartoes.find((c) => c.id === quem);
    if (!cartao) return undefined;
    return JSON.stringify({ quem, chave: cartao.chave, identidade: identidadeDaChamada(chamou, quem, vagaAberta || cartao.vagaId) } satisfies ChamadaIncerta);
  })();
  // Só repetir a chamada de quem ficou sem resposta pode duplicar: chamar outra pessoa nunca é o mesmo pedido.
  const mudanca = useMudouDepoisDaDuvida(formularioDaChamada, actionData, caida, (atual, bruta) => {
    const antes = lerChamadaIncerta(bruta);
    const cartao = antes && lista?.cartoes.find((c) => c.id === antes.quem);
    if (!antes || !cartao) return false;
    // O que o "Chamar" do cartão mandaria agora.
    if (!cartao.vagaId && !termosQueIriam(atual)) return false;
    return identidadeDaChamada(atual, antes.quem, cartao.vagaId) !== antes.identidade;
  });
  const quemEsta = (brutas: readonly string[]) => new Set(brutas.map((bruta) => lerChamadaIncerta(bruta)?.quem));
  const semResposta = quemEsta(mudanca.incertas);
  const comOutroPedido = quemEsta(mudanca.mudaram);

  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <Link to={`/painel?casa=${casa.id}`} className={classeDoLink}>
        {t.voltar}
      </Link>
      <p className="font-titulo text-xl font-bold">{casa.nome}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      <EnvioEmDuvida resposta={actionData} pendente={mudanca.pendente} frase={duvidaNaCasa.busca} para="chamadas" casa={casa.id} />
      <p>{vaga ? preencher(tc.paraAVaga, { vaga: vaga.resumo }) : t.explicacao}</p>
      <Link to={`/casa/chamadas?casa=${casa.id}`} className={classeDoLink}>
        {textos.contratanteChamadas.abrir}
      </Link>
      {loaderData.catalogoIndisponivel ? <p role="status">{t.erros.catalogo}</p> : null}

      {loaderData.avisoDaVaga === "nao_aceita" ? (
        <p role="status" className="font-semibold">
          {tc.vagaNaoAceita}
        </p>
      ) : null}
      {semLerAVaga ? (
        <div role="alert" className="flex flex-col gap-2 font-semibold">
          <p><FraseDeFalha frase={tc.vagaSemLer} /></p>
          <TentarDeNovo />
        </div>
      ) : (
        <Form ref={formularioDaBusca} method="post" className="flex flex-col gap-4" noValidate>
          <input type="hidden" name="casa" value={casa.id} />
          <input type="hidden" name="intencao" value="buscar" />
          {vagaNoFormulario}
          {mudanca.incertas.length > 0 ? <input type="hidden" name="incertas" value={JSON.stringify(mudanca.incertas)} /> : null}
          <label className={classeDoRotulo}>
            {t.servico}
            <select name="funcao_id" required defaultValue={filtros.funcao_id} className={classeDoCampo} {...invalido("funcao_id")}>
              <option value="">{t.escolhaOServico}</option>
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
            <ErroDoCampo id="erro-funcao_id">{erroDoCampo("funcao_id")}</ErroDoCampo>
          </label>

          <label className={classeDoRotulo}>
            {t.regiao}
            <select name="regiao_id" defaultValue={filtros.regiao_id} className={classeDoCampo} {...invalido("regiao_id")}>
              <option value="">{t.regiaoDaCasa}</option>
              {regioes.map((regiao) => (
                <option key={regiao.id} value={regiao.id}>
                  {regiao.nome}
                </option>
              ))}
            </select>
            <ErroDoCampo id="erro-regiao_id">{erroDoCampo("regiao_id")}</ErroDoCampo>
          </label>

          <fieldset className="flex flex-col gap-3" aria-describedby="ajuda-horario">
            <legend className="font-semibold">{t.horario}</legend>
            <p id="ajuda-horario" className="text-sm text-tinta-suave">
              {t.ajudaDoHorario}
            </p>
            <label className={classeDoRotulo}>
              {t.dia}
              <input name="dia" type="date" defaultValue={filtros.dia} className={classeDoCampo} {...invalido("horario")} />
            </label>
            <div className="grid grid-cols-2 gap-3">
              <label className={classeDoRotulo}>
                {t.inicio}
                <input name="inicio" type="time" defaultValue={filtros.inicio} className={classeDoCampo} {...invalido("horario")} />
              </label>
              <label className={classeDoRotulo}>
                {t.termino}
                <input name="fim" type="time" defaultValue={filtros.fim} className={classeDoCampo} {...invalido("horario")} />
              </label>
            </div>
            <ErroDoCampo id="erro-horario">{erroDoCampo("horario")}</ErroDoCampo>
          </fieldset>

          <button type="submit" disabled={ocupado} className={classeDoBotao}>
            {buscando ? t.buscando : t.buscar}
          </button>
        </Form>
      )}

      {falha ? (
        // Também a do "Ver mais", tocado lá embaixo: a pessoa é levada ao aviso.
        <ErroGeral focar={actionData}>
          <p>{t.erros[falha]}</p>
          {falha === "termos_pendentes" ? (
            <Link to="/" className={classeDoLink}>
              {t.erros.irAosTermos}
            </Link>
          ) : null}
        </ErroGeral>
      ) : null}

      {lista ? (
        <section className="flex flex-col gap-3" aria-labelledby="titulo-profissionais">
          <h2 id="titulo-profissionais" className="font-titulo text-xl font-bold">
            {t.profissionais}
          </h2>
          {lista.cartoes.length === 0 ? (
            <>
              <p role="status">{t.nenhumEncontrado}</p>
              <Link to={vaga ? enderecoDaVaga(casa.id, vaga) : `/painel/publicar?casa=${casa.id}`} className={classeDoLink}>
                {t.publicarParaTodos}
              </Link>
            </>
          ) : (
            // Um formulário com os termos e um botão por profissional. A lista volta no campo `cartoes`.
            <Form ref={formularioDaChamada} method="post" className="flex flex-col gap-4" noValidate onChange={mudanca.ler}>
              {mudanca.incertas.length > 0 ? <input type="hidden" name="incertas" value={JSON.stringify(mudanca.incertas)} /> : null}
              <input type="hidden" name="casa" value={casa.id} />
              <input type="hidden" name={CHAVE_PELO_CONTEUDO} value="1" />
              <FiltrosEscondidos filtros={lista.filtros} naChamada />
              <input type="hidden" name="cartoes" value={JSON.stringify(lista.cartoes)} />
              <input type="hidden" name="proximo_cursor" value={lista.proximoCursor ?? ""} />
              {/* O Enter num campo envia pelo primeiro botão: este só confere, e não chama ninguém. */}
              <button type="submit" name="intencao" value="conferir" tabIndex={-1} aria-hidden="true" className="sr-only">
                {t.buscar}
              </button>
              <ErroGeral focar={actionData}>{duvida ? null : lista.aviso}</ErroGeral>
              {vaga || semLerAVaga ? <Recado valor={lista.termos.recado} errado={errosDosTermos.recado} /> : <TermosDaChamada termos={lista.termos} erros={errosDosTermos} diaDaBusca={lista.filtros.dia} />}
              <ul className="flex flex-col gap-3">
                {lista.cartoes.map((cartao) => {
                  const enviandoEle = enviandoPara(navegacao, cartao.id);
                  // Com um aviso pedindo outra ação (termos da vaga aberta, J7), o "Chamar" sai: fica só a ação do aviso.
                  // Se o envio pela vaga ficou sem resposta, os dois ficam, cada um com o que mostra.
                  const s = cartao.situacao?.tipo;
                  const emDuvidaNoCartao = s !== "enviada";
                  const podeChamar = !s || s === "falha" || s === "vaga_aberta_sem_termos" || (s === "vaga_aberta" && semResposta.has(cartao.id));
                  return (
                    <li key={cartao.id} className="flex flex-col gap-1 rounded-cartao border border-borda bg-superficie p-4">
                      <p className="text-lg font-semibold">{cartao.nome}</p>
                      <p>
                        {cartao.servico} · {cartao.preco}
                      </p>
                      {cartao.disponivel ? <p className="font-semibold">{t.disponivelNesseHorario}</p> : null}
                      <p className="text-tinta-suave">{cartao.distancia}</p>
                      <p className="text-tinta-suave">{cartao.regioes}</p>
                      <p className="text-tinta-suave">{cartao.reputacao}</p>
                      {emDuvidaNoCartao && comOutroPedido.has(cartao.id) ? (
                        <AvisoDeMudanca texto={preencher(duvidaNaCasa.chamadaMudou, { nome: cartao.nome })} para={`/casa/chamadas?casa=${casa.id}`} rotulo={duvidaNaCasa.abrirChamadas} />
                      ) : emDuvidaNoCartao && semResposta.has(cartao.id) ? (
                        <p role="status" className="font-semibold">{preencher(duvidaNaCasa.chamadaSemResposta, { nome: cartao.nome })}</p>
                      ) : null}
                      {podeChamar ? (
                        <button type="submit" name="intencao" value={`chamar:${cartao.id}`} disabled={ocupado} className={`${classeDoBotao} mt-2`}>
                          {enviandoEle ? tc.enviando : preencher(tc.chamar, { nome: cartao.nome })}
                        </button>
                      ) : null}
                      <SituacaoDoCartao cartao={cartao} enviando={ocupado} duvida={duvida} />
                      <OfertaDaVaga cartao={cartao} enviando={ocupado} />
                      <Link to={`/casa/denunciar?alvo=${cartao.id}&casa=${casa.id}&volta=${encodeURIComponent(`/casa/busca?casa=${casa.id}${cartao.vagaId ? `&vaga=${cartao.vagaId}` : ""}`)}`} className={classeDoLink}>
                        {textos.contratanteModeracao.link}
                      </Link>
                    </li>
                  );
                })}
              </ul>
            </Form>
          )}
          {lista.proximoCursor && !semLerAVaga ? (
            // A página seguinte vai com os mesmos filtros e o cursor; ela não conta como busca nova.
            <Form method="post">
              <input type="hidden" name="casa" value={casa.id} />
              <input type="hidden" name="intencao" value="buscar" />
              {vagaNoFormulario}
              <FiltrosEscondidos filtros={lista.filtros} />
              {mudanca.incertas.length > 0 ? <input type="hidden" name="incertas" value={JSON.stringify(mudanca.incertas)} /> : null}
              <input type="hidden" name="cursor" value={lista.proximoCursor} />
              <button type="submit" disabled={ocupado} className={classeDoSecundario}>
                {t.proximaPagina}
              </button>
            </Form>
          ) : null}
        </section>
      ) : null}
    </main>
  );
}
