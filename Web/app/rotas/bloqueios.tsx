/**
 * O que é só do bloqueio, dos dois lados: o aviso dos turnos confirmados, o botão de só bloquear e a lista de bloqueados.
 * Fica fora de `moderacao.tsx` para a lista não baixar a tela de denúncia.
 */
import { Form, Link, redirect, useLocation, useNavigation } from "react-router";

import { TentarDeNovo } from "../componentes/tentar-de-novo";
import { FraseDeFalha } from "../componentes/frase-de-falha";
import { AceiteDoBloqueio } from "../componentes/aceite-do-bloqueio";
import { emDuvida, EnvioEmDuvida, semDuvida, useUltimoEnvio } from "../componentes/envio-em-duvida";
import { ErroGeral } from "../componentes/erro-de-formulario";
import type { components } from "../contrato/tipos.gerado";
import type { Api } from "../servidor/api";
import { formatarPeriodo } from "../servidor/profissional/formato";
import { bloquearCasa, type DepoisDaUrgente, listarBloqueios, type TipoDeAlvo } from "../servidor/profissional/moderacao";
import { acompanharEnvio } from "../servidor/sem-resposta";
import { duvidaNaDenuncia } from "../textos/envio-em-duvida-denuncia";
import { falhaAoLer } from "../textos/falha-ao-ler";
import { textos } from "../textos/pt-BR";
import type { TextosDaModeracao } from "./moderacao";

export const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoBotaoSecundario = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-6 text-lg font-bold disabled:opacity-60";

/**
 * Um turno confirmado com quem vai ser bloqueado. O bloqueio vale dali em diante e não mexe nele (decisão de 24/12/2026).
 * `daPraCancelar`: ainda não começou nem tem chegada registrada; depois disso a web não deixa cancelar nem desistir.
 */
export type TurnoMarcado = { periodo: string; inicioEm: string; daPraCancelar: boolean; endereco: string; casa?: string };
/** `completa: false`: alguma leitura falhou ou demorou, e pode haver turno que não está na lista. */
export type LeituraDosMarcados = { turnos: TurnoMarcado[]; completa: boolean };
export const SEM_AVISO: LeituraDosMarcados = { turnos: [], completa: true };
type Turno = components["schemas"]["Turno"];

/** Os turnos de pé com o alvo, do mais próximo ao mais distante. Só quem está bloqueando lê o aviso: a outra parte não fica sabendo do bloqueio. */
export function turnosDePeCom(turnos: Turno[], alvo: string, endereco: (turno: Turno, daPraCancelar: boolean) => string, agora = new Date()): TurnoMarcado[] {
  return turnos
    .filter((turno) => turno.estado === "confirmada" && turno.contraparte.id === alvo && turno.checkout_em === null && Date.parse(turno.vaga.fim_em) > agora.getTime())
    .sort((a, b) => a.vaga.inicio_em.localeCompare(b.vaga.inicio_em))
    .map((turno) => {
      const { inicio_em, fim_em } = turno.vaga;
      const daPraCancelar = turno.checkin_em === null && Date.parse(inicio_em) > agora.getTime();
      return { periodo: formatarPeriodo(inicio_em, fim_em), inicioEm: inicio_em, daPraCancelar, endereco: endereco(turno, daPraCancelar) };
    });
}

/** Quantos turnos o aviso mostra um a um; os demais viram uma contagem. */
const TURNOS_NO_AVISO = 3;

const ESPERA_PELO_AVISO_MS = 2000;

/** A tela traz os telefones de emergência: se os turnos demoram, ela abre com o aviso geral no lugar da lista. */
export function semAtrasar(leitura: Promise<LeituraDosMarcados>): Promise<LeituraDosMarcados> {
  return Promise.race([leitura, new Promise<LeituraDosMarcados>((seguir) => setTimeout(() => seguir({ turnos: [], completa: false }), ESPERA_PELO_AVISO_MS))]);
}

/** A tela do que foi denunciado sobrevive ao repetir do bloqueio: saiu do ar, horas e "Sim", num campo só. */
export const escreverDepois = ({ oculto, horas, menor }: DepoisDaUrgente) => `${Number(oculto)}-${horas}-${Number(menor)}`;
export function lerDepois(valor: unknown): DepoisDaUrgente | null {
  const [, oculto, horas, menor] = /^([01])-(\d{1,2})-([01])$/.exec(String(valor ?? "")) ?? [];
  return oculto && horas && menor ? { oculto: oculto === "1", horas: Number(horas), menor: menor === "1" } : null;
}

type TextosDoAvisoDeTurno = Pick<
  TextosDaModeracao,
  "turnoMarcado" | "turnoEmAndamento" | "verTurno" | "talvezHajaTurno" | "verTurnos" | "maisTurnos" | "comoCancelar"
>;

export function avisoDoTurno(marcados: LeituraDosMarcados, temAlvo: boolean): boolean {
  return marcados.turnos.slice(0, TURNOS_NO_AVISO).length > 0 || (!marcados.completa && temAlvo);
}

/** Aviso de turnos já confirmados antes de bloquear: o bloqueio vale daqui para frente e não desfaz turno marcado. */
export function AvisoDeTurnosConfirmados({
  marcados,
  temAlvo,
  turnosEm,
  t,
}: {
  marcados: LeituraDosMarcados;
  temAlvo: boolean;
  turnosEm: string;
  t: TextosDoAvisoDeTurno;
}) {
  if (!avisoDoTurno(marcados, temAlvo)) return null;
  const { turnos, completa } = marcados;
  const avisados = turnos.slice(0, TURNOS_NO_AVISO);
  return (
    <section className="flex flex-col gap-2 rounded-cartao border border-borda bg-superficie p-4">
      <div id="aviso-do-turno" className="flex flex-col gap-2">
        {avisados.map((marcado) => (
          <div key={marcado.endereco} className="flex flex-col">
            <p>{(marcado.daPraCancelar ? t.turnoMarcado : t.turnoEmAndamento).replace("{periodo}", marcado.periodo).replace("{casa}", marcado.casa ?? "")}</p>
            <Link to={marcado.endereco} className={classeDoLink}>
              {t.verTurno.replace("{periodo}", marcado.periodo)}
            </Link>
          </div>
        ))}
        {completa ? null : (
          <div className="flex flex-col">
            <p>{t.talvezHajaTurno}</p>
            <Link to={turnosEm} className={classeDoLink}>
              {t.verTurnos}
            </Link>
          </div>
        )}
      </div>
      {turnos.length > avisados.length ? <p>{t.maisTurnos.replace("{n}", String(turnos.length - avisados.length))}</p> : null}
      {avisados.some((marcado) => marcado.daPraCancelar) ? <p>{t.comoCancelar}</p> : null}
    </section>
  );
}

/** Bloco único de só bloquear (frase do alcance quando aplicável + envio + referência ao aviso de turnos). */
export function BlocoSoBloquear({
  alvo,
  sobreBloquear,
  rotulo,
  enviando,
  enviandoTexto,
  descricao,
  chave,
  protocolo,
  prazoRespostaAte,
  urgente,
  intencao = "bloquear",
  nome,
  aceite = false,
}: {
  alvo: string;
  sobreBloquear?: string;
  rotulo: string;
  enviando: boolean;
  enviandoTexto: string;
  descricao: string | undefined;
  chave?: string;
  protocolo?: string;
  prazoRespostaAte?: string | null;
  urgente?: DepoisDaUrgente | null;
  intencao?: string;
  nome?: string;
  /** O recurso `aceite_do_bloqueio` ligado. */
  aceite?: boolean;
}) {
  return (
    <Form method="post" className="flex flex-col gap-3 rounded-cartao border border-borda p-4">
      {sobreBloquear ? <p>{sobreBloquear}</p> : null}
      <input type="hidden" name="alvo" value={alvo} />
      {chave !== undefined ? <input type="hidden" name="chave" value={chave} /> : null}
      {protocolo !== undefined ? <input type="hidden" name="protocolo" value={protocolo} /> : null}
      {prazoRespostaAte ? <input type="hidden" name="prazo" value={prazoRespostaAte} /> : null}
      {urgente ? <input type="hidden" name="urgente" value={escreverDepois(urgente)} /> : null}
      {nome !== undefined ? <input type="hidden" name="nome" value={nome} /> : null}
      <input type="hidden" name="intencao" value={intencao} />
      {aceite ? <AceiteDoBloqueio /> : null}
      <button type="submit" disabled={enviando} aria-describedby={descricao} className={classeDoBotaoSecundario}>
        {enviando ? enviandoTexto : rotulo}
      </button>
    </Form>
  );
}

/** Os bloqueios de quem chama, só do tipo que esta tela desfaz (o servidor guarda os dois sentidos). */
export async function carregarBloqueios(api: Api | null, alvoTipo: TipoDeAlvo) {
  const leitura = await listarBloqueios(api);
  if (leitura.estado === "sem_sessao") throw redirect("/entrar");
  if (leitura.estado !== "ok") {
    return { estado: leitura.estado === "conta_suspensa" ? ("conta_suspensa" as const) : ("indisponivel" as const), bloqueios: [] };
  }
  return {
    estado: "ok" as const,
    bloqueios: leitura.bloqueios.filter((b) => b.alvo_tipo === alvoTipo).map((b) => ({ alvoId: b.alvo_id, nome: b.nome })),
  };
}

export async function desbloquear(api: Api | null, formulario: FormData, alvoTipo: TipoDeAlvo) {
  const envio = acompanharEnvio(api);
  const resultado = await bloquearCasa(envio.api, String(formulario.get("alvo") ?? ""), true, alvoTipo);
  if (!resultado.ok && resultado.motivo === "sem_sessao") throw redirect("/entrar");
  const erro = resultado.ok ? null : resultado.motivo === "sem_sessao" ? ("indisponivel" as const) : resultado.motivo;
  return envio.comDuvida({ erro });
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export function TelaDeBloqueados({
  dados,
  resposta,
  t,
  voltarPara,
}: {
  dados: Awaited<ReturnType<typeof carregarBloqueios>>;
  resposta: Awaited<ReturnType<typeof desbloquear>> | undefined;
  t: TextosDaModeracao;
  voltarPara: string;
}) {
  const { estado, bloqueios } = dados;
  const enviando = useNavigation().state !== "idle";
  const ultimo = useUltimoEnvio();
  const local = useLocation();
  // Envio que caiu: nem "desbloqueado", nem "não há ninguém", e a linha enviada fica marcada como não confirmada.
  const certa = semDuvida(resposta);
  const emDuvidaSobre = emDuvida(resposta) ? ultimo?.get("alvo") : null;
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.bloqueados}</h1>
      {certa?.erro ? <ErroGeral focar={certa}>{t.resultado[certa.erro]}</ErroGeral> : certa ? <p role="status">{t.desbloqueada}</p> : null}
      <EnvioEmDuvida resposta={resposta} frase={duvidaNaDenuncia.listaDepoisDeDesbloquear} para={{ endereco: local.pathname + local.search, rotulo: duvidaNaDenuncia.atualizarLista, semAviso: true }} />
      {estado !== "ok" ? <p role="alert"><FraseDeFalha frase={estado === "indisponivel" ? falhaAoLer.bloqueios : t.resultado[estado]} /></p> : null}
      {estado === "indisponivel" ? <TentarDeNovo /> : null}
      {estado === "ok" && bloqueios.length === 0 && !emDuvida(resposta) ? <p role="status">{t.nenhumBloqueio}</p> : null}
      <ul className="flex flex-col gap-3">
        {bloqueios.map((b) => (
          <li key={b.alvoId} className="flex items-center justify-between gap-3 rounded-cartao border border-borda bg-superficie p-4">
            <span className="font-semibold">{b.nome}</span>
            {b.alvoId === emDuvidaSobre ? <span className="font-semibold text-erro">{duvidaNaDenuncia.naoConfirmado}</span> : null}
            <Form method="post">
              <input type="hidden" name="alvo" value={b.alvoId} />
              <button type="submit" disabled={enviando} className="min-h-11 px-3 font-semibold underline underline-offset-4">
                {t.desbloquear}
              </button>
            </Form>
          </li>
        ))}
      </ul>
      <Link to={voltarPara} className={classeDoLink}>
        {t.voltar}
      </Link>
    </main>
  );
}
