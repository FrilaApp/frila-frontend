import { useEffect, useRef } from "react";
import { data, Form, Link, redirect, useNavigation } from "react-router";

import { FraseDeFalha } from "../../../componentes/frase-de-falha";
import { NaoDeuParaConferir, TentarDeNovo } from "../../../componentes/tentar-de-novo";
import { EnvioEmDuvida, semDuvida } from "../../../componentes/envio-em-duvida";
import { ErroDoCampo, ErroGeral } from "../../../componentes/erro-de-formulario";
import { focarNoMeioDaTela } from "../../../componentes/foco-no-erro";
import { semRepetir } from "../../../servidor/sessao";
import { avaliarOProfissional } from "../../../servidor/contratante/turno/avaliacao";
import { confirmarPresenca, gerarCodigo, reabrirPorAtraso } from "../../../servidor/contratante/turno/presenca";
import { buscaEncerradaNaVaga } from "../../../servidor/contratante/painel";
import { casaDaTela, chegadaDo, listarMinhasCasas, listarTurnosDaCasa, reaberturaPorAtraso } from "../../../servidor/contratante/turno/turnos";
import { aceiteDoBloqueioLigado } from "../../../servidor/configuracao";
import { apiDoUsuario, pararDeProcurarLigado } from "../../../servidor/deste-ambiente";
import { registrarEvento } from "../../../servidor/eventos";
import { exigirSessao } from "../../../servidor/guarda";
import { formatarPeriodo, formatarValor } from "../../../servidor/profissional/formato";
import { desistirDoTurno } from "../../../servidor/profissional/turnos";
import { duvidaNaCasa } from "../../../textos/envio-em-duvida-casa";
import { acompanharEnvio } from "../../../servidor/sem-resposta";
import { contratanteTurno } from "../../../textos/contratante-turno";
import { falhaAoLer } from "../../../textos/falha-ao-ler";
import { textos } from "../../../textos/pt-BR";
import { FormularioDaAvaliacao } from "../../avaliacao-do-turno";
import { useSeAtualiza } from "../../../pwa/se-atualiza";
import type { Route } from "./+types/detalhe";

const t = contratanteTurno;

export function meta() {
  return [{ title: t.turno.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** Não há leitura de um turno só: ele sai da lista da casa; o que não é da casa responde 404. */
/** Presença, cancelamento, reabertura ou avaliação podem ter entrado sem a resposta chegar. */
export const handle = { duvidaSemResposta: true };

export async function loader({ context, params, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const casas = await listarMinhasCasas(api);
  if (casas.estado !== "ok") return { estado: casas.estado, casaId: null, turno: null, ...semRepetir(sessao) };
  const casa = casaDaTela(casas.casas, new URL(request.url).searchParams.get("casa"));
  const leitura = casa ? await listarTurnosDaCasa(api, casa.id) : ({ estado: "ok", turnos: [] } as const);
  if (leitura.estado !== "ok") return { estado: leitura.estado, casaId: casa?.id ?? null, turno: null, ...semRepetir(sessao) };
  const turno = leitura.turnos.find((item) => item.id === params.turnoId);
  if (!casa || !turno) return data({ estado: "nao_encontrado" as const, casaId: casa?.id ?? null, turno: null }, { status: 404 });
  const presencaPendente = turno.estado !== "cancelada" && turno.checkin_em !== null && turno.verificacao === "pendente";
  // A tolerância é do servidor (422 antes dela); a tela só não oferece o botão antes da hora.
  const atraso = reaberturaPorAtraso(turno, new Date());
  // Nasce junto com o aviso do bloqueio, que leva para cá, e atrás do mesmo recurso.
  const cancelavel = turno.estado === "confirmada" && turno.checkin_em === null && Date.now() < Date.parse(turno.vaga.inicio_em);
  const aceite = cancelavel ? await aceiteDoBloqueioLigado(api) : false;
  const podeCancelar = aceite === true;
  // Só para não prometer que o lugar reabre: quem não vai ver essas frases não paga a leitura.
  const buscaEncerrada = !pararDeProcurarLigado() || !(podeCancelar || atraso.pode) ? false : await buscaEncerradaNaVaga(api, casa.id, turno.vaga);
  // Não deu para saber se a busca parou: a tela não promete que o lugar reabre.
  const reaberturaIncerta = buscaEncerrada === null && (podeCancelar || atraso.reabre);
  return {
    estado: "ok" as const,
    casaId: casa.id,
    turno: {
      id: turno.id,
      posicaoId: turno.posicao_id,
      funcao: turno.vaga.funcao,
      // Ausente vale publicacao (contrato 0.2.55).
      vagaDireta: turno.vaga.origem === "chamada_direta",
      profissional: turno.contraparte.nome,
      periodo: formatarPeriodo(turno.vaga.inicio_em, turno.vaga.fim_em),
      valor: formatarValor(turno.valor_acordado_centavos),
      estado: turno.estado ?? null,
      chegada: chegadaDo(turno),
      // O código e a confirmação manual só fazem sentido com a chegada registrada e a presença em aberto.
      podeVerCodigo: presencaPendente,
      podeConfirmar: presencaPendente,
      atraso: { ...atraso, reabre: atraso.reabre && buscaEncerrada === false },
      buscaEncerrada: buscaEncerrada === true,
      reaberturaIncerta,
      podeCancelar,
      // Sem a configuração lida, não se sabe se dá: a tela avisa em vez de sumir com o cancelar.
      cancelamentoNaoConferido: aceite === null,
      // Avaliar abre depois do fim, com presença verificada (o servidor diz em pode_avaliar). Ausente não é nulo.
      podeAvaliar: turno.pode_avaliar,
      respostaDada: turno.avaliacao ? turno.avaliacao.resposta : null,
      // Equipe de confiança (3.9): só quem cumpriu o turno com presença verificada (UC11); o servidor confere de novo.
      profissionalId: turno.contraparte.id,
      podeIncluirNaEquipe: turno.verificacao === "verificado",
    },
    // Depois das leituras: se a da configuração foi recusada, a tela não oferece repetir.
    semRepetir: semRepetir(sessao).semRepetir,
  };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const api = envio.api;
  const formulario = await request.formData();
  const intencao = formulario.get("intencao");
  const turnoId = String(formulario.get("turno_id") ?? "");
  if (intencao === "avaliar") {
    const resposta = formulario.get("resposta");
    const resultado =
      resposta === "sim" || resposta === "nao"
        ? await avaliarOProfissional(api, turnoId, resposta === "sim")
        : ({ ok: false, motivo: "indisponivel" } as const);
    const avaliacao = resultado.ok ? ("registrada" as const) : resultado.motivo;
    if (avaliacao === "sem_sessao") throw redirect("/entrar");
    if (resultado.ok) registrarEvento(sessao, "avaliacao_enviada", { turno_id: turnoId });
    return envio.comDuvida({ avaliacao });
  }
  if (intencao === "codigo") {
    const gerado = await gerarCodigo(api, turnoId);
    if (!gerado.ok && gerado.motivo === "sem_sessao") throw redirect("/entrar");
    // O código vai só no corpo desta resposta: nada de URL, cookie ou log.
    return gerado.ok
      ? { codigo: gerado.codigo, minutos: Math.max(1, Math.ceil(gerado.segundosRestantes / 60)) }
      : { resultado: gerado.motivo };
  }
  if (intencao === "cancelar") {
    const motivo = String(formulario.get("motivo") ?? "");
    // Esconder o botão não basta: sem o recurso, o envio feito à mão também não cancela.
    if (!(await aceiteDoBloqueioLigado(api))) return { cancelamento: "indisponivel" as const };
    // A mesma operação do profissional que desiste: o servidor sabe quem chama, e cancelamento da casa não conta falta.
    const cancelamento = await desistirDoTurno(api, String(formulario.get("posicao_id") ?? ""), motivo);
    const resultado = cancelamento.ok ? ("cancelado" as const) : cancelamento.motivo;
    if (resultado === "sem_sessao") throw redirect("/entrar");
    return envio.comDuvida(resultado === "motivo_curto" || resultado === "motivo_recusado" ? { cancelamento: resultado, motivo } : { cancelamento: resultado });
  }
  if (intencao === "reabrir") {
    const feito = await reabrirPorAtraso(api, String(formulario.get("posicao_id") ?? ""));
    if (!feito.ok && feito.motivo === "sem_sessao") throw redirect("/entrar");
    if (!feito.ok) return envio.comDuvida({ resultado: feito.motivo });
    // A origem vem no próprio envio: o aviso não depende de a releitura dos turnos dar certo.
    const reaberta = formulario.get("vaga_direta") === "sim" ? ("reaberta_direta" as const) : ("reaberta" as const);
    const semReabrir = formulario.get("busca_encerrada") === "sim" ? ("busca_encerrada" as const) : formulario.get("reabria") === "sim" ? ("nao_reabriu" as const) : ("sem_reabertura" as const);
    // A falta é a que o servidor registrou, não a que a tela previa.
    if (!feito.falta) return { resultado: feito.reaberta ? (`sem_falta_${reaberta}` as const) : (`sem_falta_${semReabrir}` as const) };
    return { resultado: feito.reaberta ? reaberta : (`falta_${semReabrir}` as const) };
  }
  const feito = intencao === "confirmar" ? await confirmarPresenca(api, turnoId) : ({ ok: false, motivo: "indisponivel" } as const);
  if (!feito.ok && feito.motivo === "sem_sessao") throw redirect("/entrar");
  return feito.ok ? { resultado: "confirmada" as const } : envio.comDuvida({ resultado: feito.motivo });
}

/** As respostas que são recusa; as outras contam o que foi feito. */
const RECUSAS = new Set<string>(["sem_codigo", "aguardando_chegada", "codigo_encerrado", "fora_da_janela", "antes_da_tolerancia", "situacao_mudou", "nao_encontrado", "sem_permissao", "sem_sessao", "indisponivel"]);

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoBotaoSecundario = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-6 text-lg font-bold disabled:opacity-60";

type Atraso = { atraso: { semFalta: boolean; reabre: boolean }; vagaDireta: boolean; buscaEncerrada: boolean; reaberturaIncerta: boolean };
/** O que acontece se a casa tocar: se conta como falta e para onde vai a vaga. */
function regraDoAtraso({ atraso, vagaDireta, buscaEncerrada, reaberturaIncerta }: Atraso): string {
  if (reaberturaIncerta) return atraso.semFalta ? t.atraso.encerrar.regra_incerta_sem_falta : t.atraso.encerrar.regra_incerta;
  if (buscaEncerrada) return atraso.semFalta ? t.atraso.encerrar.regra_busca_sem_falta : t.atraso.encerrar.regra_busca;
  if (!atraso.reabre) return atraso.semFalta ? t.atraso.encerrar.regra_sem_falta : t.atraso.encerrar.regra;
  if (vagaDireta) return atraso.semFalta ? t.atraso.regra_direta_sem_falta : t.atraso.regra_direta;
  return atraso.semFalta ? t.atraso.regra_sem_falta : t.atraso.regra;
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
/** Quem espera na porta: a chegada e a presença aparecem em meio minuto, o intervalo mínimo do iPhone. */
const NO_TURNO_DA_CASA_MS = 30_000;
type Conferido = { podeCancelar?: boolean; cancelamentoNaoConferido?: boolean; reaberturaIncerta?: boolean; buscaEncerrada?: boolean; atraso?: { reabre: boolean } };
/** O que não deu para conferir do cancelamento e da reabertura fica como estava; a chegada e a presença atualizam. */
function comOQueJaSeSabia(novo: unknown, antes: unknown) {
  const lido = novo as { turno?: Conferido | null } | undefined;
  const [turno, ja] = [lido?.turno, (antes as { turno?: Conferido | null } | undefined)?.turno];
  if (!turno || !ja) return null;
  const cancelar = turno.cancelamentoNaoConferido && !ja.cancelamentoNaoConferido ? { podeCancelar: ja.podeCancelar, cancelamentoNaoConferido: false } : null;
  const reabertura = turno.reaberturaIncerta && !ja.reaberturaIncerta ? { reaberturaIncerta: false, buscaEncerrada: ja.buscaEncerrada, atraso: { ...turno.atraso, reabre: Boolean(ja.atraso?.reabre) } } : null;
  return cancelar || reabertura ? { ...lido, turno: { ...turno, ...cancelar, ...reabertura } } : null;
}

export default function TurnoDaCasa({ loaderData, actionData }: Route.ComponentProps) {
  useSeAtualiza({ envio: actionData, aCada: NO_TURNO_DA_CASA_MS, remendar: comOQueJaSeSabia });
  const { estado, casaId, turno } = loaderData;
  const doAtraso = turno?.atraso.reabre === false ? t.atraso.encerrar : t.atraso;
  const enviando = useNavigation().state !== "idle";
  const codigo = actionData && "codigo" in actionData && actionData.codigo ? { codigo: actionData.codigo, minutos: actionData.minutos ?? 1 } : null;
  // O código e o motivo escrito são dados e ficam; o resultado só vale sem dúvida.
  const certa = semDuvida(actionData);
  const resultado = certa && "resultado" in certa ? certa.resultado : null;
  const cancelamento = certa && "cancelamento" in certa ? certa.cancelamento : null;
  const erroDoMotivo = cancelamento === "motivo_recusado";
  const mostrarMotivoNoCampo = erroDoMotivo && Boolean(turno?.podeCancelar);
  const motivoDigitado = actionData && "motivo" in actionData ? actionData.motivo : "";
  const avaliacao = certa && "avaliacao" in certa ? certa.avaliacao : null;
  // O botão de cancelar fica embaixo e a resposta sai no topo: leva a pessoa até ela (ou ao campo quando o formulário ainda existe).
  const avisoDoCancelamento = useRef<HTMLParagraphElement & HTMLDivElement>(null);
  const campoMotivo = useRef<HTMLInputElement>(null);
  useEffect(() => {
    if (mostrarMotivoNoCampo && campoMotivo.current) {
      focarNoMeioDaTela(campoMotivo.current);
      return;
    }
    if (cancelamento && avisoDoCancelamento.current) focarNoMeioDaTela(avisoDoCancelamento.current);
  }, [actionData, cancelamento, mostrarMotivoNoCampo]);
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold first-letter:uppercase">{turno ? turno.funcao : t.turno.titulo}</h1>
      {estado === "nao_encontrado" ? <p>{t.turno.naoEncontrado}</p> : estado !== "ok" ? <p role="alert"><FraseDeFalha frase={t.avisos[estado]} /></p> : null}
      {estado === "indisponivel" ? <TentarDeNovo /> : null}
      <EnvioEmDuvida resposta={actionData} frase={duvidaNaCasa.turno} para="turnos" casa={casaId} />
      {resultado && !RECUSAS.has(resultado) ? (
        <p role="status" className="font-semibold">
          {t.resultado[resultado]}
        </p>
      ) : resultado ? (
        <ErroGeral focar={actionData}>{t.resultado[resultado]}</ErroGeral>
      ) : null}
      {cancelamento === "cancelado" ? (
        <p ref={avisoDoCancelamento} tabIndex={-1} role="status" className="font-semibold">
          {t.cancelar.resultado[cancelamento]}
        </p>
      ) : cancelamento && !mostrarMotivoNoCampo ? (
        <ErroGeral ref={avisoDoCancelamento} tabIndex={-1}>
          {t.cancelar.resultado[cancelamento]}
        </ErroGeral>
      ) : null}
      {cancelamento === "presenca_confirmada" && turno ? (
        <>
          <p>{textos.suporte.depoisDaRecusa}</p>
          <Link to={`/suporte/${turno.id}?casa=${casaId ?? ""}`} className={classeDoLink}>
            {t.turno.ajuda}
          </Link>
        </>
      ) : null}
      {avaliacao === "registrada" ? (
        <p role="status" className="font-semibold">
          {t.avaliacao.resultado[avaliacao]}
        </p>
      ) : avaliacao ? (
        <ErroGeral focar={actionData}>{t.avaliacao.resultado[avaliacao]}</ErroGeral>
      ) : null}
      {turno ? (
        <>
          <dl className="rounded-cartao border border-borda bg-superficie p-4">
            <dt className="font-semibold">{turno.estado === "cancelada" ? t.turno.profissionalDoCancelado : t.turno.profissional}</dt>
            <dd className="mb-2">
              <Link
                to={`/casa/profissionais/${turno.profissionalId}?volta=${encodeURIComponent(`/casa/turnos/${turno.id}?casa=${casaId ?? ""}`)}`}
                className="font-semibold underline underline-offset-4"
              >
                {turno.profissional}
              </Link>
            </dd>
            <dt className="font-semibold">{t.turno.quando}</dt>
            <dd className="mb-2">{turno.periodo}</dd>
            <dt className="font-semibold">{t.turno.valor}</dt>
            <dd className="mb-2">{turno.valor}</dd>
            {turno.estado ? (
              <>
                <dt className="font-semibold">{t.turno.situacao}</dt>
                <dd className="mb-2">{t.estado[turno.estado]}</dd>
              </>
            ) : null}
            {turno.chegada ? (
              <>
                <dt className="font-semibold">{t.turno.chegada}</dt>
                <dd>{t.chegada[turno.chegada]}</dd>
              </>
            ) : null}
          </dl>
          {turno.podeVerCodigo ? (
            <Form method="post" className="flex flex-col gap-3 rounded-cartao border border-borda p-4">
              <h2 className="font-semibold">{t.codigo.titulo}</h2>
              <p>{t.codigo.explicacao}</p>
              {codigo ? (
                <>
                  {/* 3rem, ou menos quando não cabe: 82 px são as margens da tela e do cartão, e os 6 números pedem até 5,8 letras. */}
                  <p
                    className="font-titulo text-[min(3rem,calc((100vw-82px)/5.8))] leading-none font-bold tracking-[0.3em]"
                    aria-label={t.codigo.porExtenso.replace("{digitos}", codigo.codigo.split("").join(" "))}
                  >
                    {codigo.codigo}
                  </p>
                  <p>{t.codigo.validade.replace("{minutos}", String(codigo.minutos))}</p>
                </>
              ) : null}
              <input type="hidden" name="intencao" value="codigo" />
              <input type="hidden" name="turno_id" value={turno.id} />
              <button type="submit" disabled={enviando} className={codigo ? classeDoBotaoSecundario : classeDoBotao}>
                {enviando ? t.turno.enviando : codigo ? t.codigo.deNovo : t.codigo.mostrar}
              </button>
            </Form>
          ) : null}
          {turno.podeConfirmar ? (
            <Form method="post" className="flex flex-col gap-3 rounded-cartao border border-borda p-4">
              <p>{t.manual.explicacao}</p>
              <input type="hidden" name="intencao" value="confirmar" />
              <input type="hidden" name="turno_id" value={turno.id} />
              <button type="submit" disabled={enviando} className={classeDoBotaoSecundario}>
                {enviando ? t.turno.enviando : t.manual.confirmar}
              </button>
            </Form>
          ) : null}
          {turno.cancelamentoNaoConferido ? <NaoDeuParaConferir frase={falhaAoLer.cancelarTurno} /> : null}
          {turno.podeCancelar ? (
            <Form id="cancelar" method="post" className="flex flex-col gap-3 rounded-cartao border border-borda p-4">
              <h2 className="font-semibold">{t.cancelar.titulo}</h2>
              <p id="efeito-do-cancelar">{turno.reaberturaIncerta ? t.cancelar.explicacaoIncerta : turno.buscaEncerrada ? t.cancelar.explicacaoSemReabrir : t.cancelar.explicacao}</p>
              <input type="hidden" name="intencao" value="cancelar" />
              <input type="hidden" name="posicao_id" value={turno.posicaoId} />
              <label className="font-semibold" htmlFor="motivo">
                {t.cancelar.motivo}
              </label>
              <p id="ajuda-do-motivo" className="text-sm text-tinta-suave">
                {t.cancelar.ajudaDoMotivo}
              </p>
              <p id="sem-dado-de-saude" className="font-semibold">
                {t.cancelar.semDadoDeSaude}
              </p>
              <input
                ref={campoMotivo}
                id="motivo"
                name="motivo"
                type="text"
                required
                minLength={3}
                defaultValue={motivoDigitado}
                aria-invalid={mostrarMotivoNoCampo ? true : undefined}
                aria-describedby="ajuda-do-motivo sem-dado-de-saude"
                className="min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg"
              />
              {mostrarMotivoNoCampo && cancelamento ? (
                <ErroDoCampo id="erro-cancelar">
                  {t.cancelar.resultado[cancelamento]}
                </ErroDoCampo>
              ) : null}
              <button type="submit" disabled={enviando} aria-describedby="efeito-do-cancelar" className={classeDoBotaoSecundario}>
                {enviando ? t.turno.enviando : t.cancelar.botao}
              </button>
            </Form>
          ) : null}
          {turno.atraso.pode ? (
            <Form method="post" className="flex flex-col gap-3 rounded-cartao border border-borda p-4">
              <p>{doAtraso[turno.atraso.desdeOAceite ? "avisoDesdeOAceite" : "aviso"]}</p>
              <h2 className="font-semibold">{doAtraso.pergunta}</h2>
              <p id="regra-da-reabertura">{regraDoAtraso(turno).replace("{nome}", turno.profissional)}</p>
              <input type="hidden" name="intencao" value="reabrir" />
              <input type="hidden" name="posicao_id" value={turno.posicaoId} />
              {turno.vagaDireta ? <input type="hidden" name="vaga_direta" value="sim" /> : null}
              {/* O que a tela disse antes do toque: o aviso de depois não pode dar outro motivo. */}
              {turno.buscaEncerrada ? <input type="hidden" name="busca_encerrada" value="sim" /> : turno.atraso.reabre || turno.reaberturaIncerta ? <input type="hidden" name="reabria" value="sim" /> : null}
              <button type="submit" disabled={enviando} aria-describedby="regra-da-reabertura" className={classeDoBotaoSecundario}>
                {enviando ? t.turno.enviando : turno.atraso.reabre ? t.atraso.reabrir : t.atraso.encerrar.botao}
              </button>
            </Form>
          ) : null}
          {turno.respostaDada !== null ? (
            <p>
              {t.avaliacao.respondeu} <strong>{turno.respostaDada ? t.avaliacao.sim : t.avaliacao.nao}</strong>
            </p>
          ) : turno.podeAvaliar ? (
            <FormularioDaAvaliacao turnoId={turno.id} enviando={enviando} textos={{ ...t.avaliacao, enviando: t.turno.enviando }} />
          ) : null}
        </>
      ) : null}
      {turno?.podeIncluirNaEquipe && casaId ? (
        <Form method="post" action="/casa/equipe">
          <input type="hidden" name="casa" value={casaId} />
          <input type="hidden" name="profissional_id" value={turno.profissionalId} />
          <button type="submit" name="intencao" value="incluir" disabled={enviando} className="min-h-11 rounded-controle border border-borda px-4 font-semibold disabled:opacity-60">
            {textos.contratanteEquipe.incluir}
          </button>
        </Form>
      ) : null}
      {turno && casaId ? (
        // O suporte (#861) lê o turno pela lista da casa: por isso leva o ?casa=.
        <Link to={`/suporte/${turno.id}?casa=${casaId}`} className={classeDoLink}>
          {t.turno.ajuda}
        </Link>
      ) : null}
      {turno && casaId ? (
        <Link to={`/casa/denunciar?alvo=${turno.profissionalId}&turno=${turno.id}&casa=${casaId}`} className={classeDoLink}>
          {textos.contratanteModeracao.link}
        </Link>
      ) : null}
      <Link to={casaId ? `/casa/turnos?casa=${casaId}` : "/casa/turnos"} className={classeDoLink}>
        {t.turno.voltar}
      </Link>
    </main>
  );
}
