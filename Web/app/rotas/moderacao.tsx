import { useEffect, useRef, useState } from "react";
import { data, Form, Link, redirect, useLocation, useNavigation } from "react-router";

import { abreNaUrgente, AvisoDePoucaGente, type FaltaNaUrgente, frasesDaUrgente, PerguntasUrgentes } from "../componentes/denuncia-urgente";
import { emDuvida, EnvioEmDuvida, semDuvida, useUltimoEnvio } from "../componentes/envio-em-duvida";
import { ErroGeral } from "../componentes/erro-de-formulario";
import { focarNoMeioDaTela } from "../componentes/foco-no-erro";
import type { components } from "../contrato/tipos.gerado";
import type { Api } from "../servidor/api";
import type { PerguntasDaUrgente } from "../servidor/denuncia-urgente";
import { formatarPeriodo } from "../servidor/profissional/formato";
import {
  bloquearCasa,
  type Conteudo,
  CONTEUDOS,
  denunciarCasa,
  type DepoisDaUrgente,
  type DetalhesDaUrgente,
  ehUuid,
  IDADES,
  type Falha,
  listarBloqueios,
  MINIMO_DO_RELATO,
  MOTIVOS_DA_DENUNCIA,
  type MotivoDaDenuncia,
  MOTIVOS_URGENTES,
  PAPEIS,
  prazoDaDenuncia,
  REPRESENTACOES,
  type TipoDeAlvo,
} from "../servidor/profissional/moderacao";
import { dataCivil } from "../servidor/protocolo";
import { entrarEVoltar } from "../servidor/volta-para-bloquear";
import { denunciaUrgente } from "../textos/denuncia-urgente";
import { envioEmDuvida } from "../textos/envio-em-duvida";
import { duvidaNaDenuncia } from "../textos/envio-em-duvida-denuncia";
import { acompanharEnvio } from "../servidor/sem-resposta";
import { textos } from "../textos/pt-BR";

/**
 * Denunciar e bloquear, comum aos dois lados (o profissional denuncia a casa; a casa denuncia o profissional, 3.18).
 * Cada rota passa o tipo do alvo, os textos dela e os seus endereços; a regra e as chaves são as mesmas.
 */
export type TextosDaModeracao = {
  titulo: string;
  emergencia: string;
  violenciaContraAMulher: string;
  ligar190: string;
  ligar180: string;
  motivo: string;
  motivos: Record<(typeof MOTIVOS_DA_DENUNCIA)[number], string>;
  relato: string;
  ajudaDoRelato: string;
  relatoDeNovo: string;
  bloquearJunto: string;
  enviar: string;
  soBloquear: string;
  sobreBloquear: string;
  enviando: string;
  denunciaEnviada: string;
  denunciaNaoEnviada: string;
  escreverAoSuporte: string;
  denunciaEnviadaComPrazo: string;
  bloqueioFalhou: Record<Exclude<Falha, "relato_curto">, string>;
  bloquearDepois: string;
  bloqueada: string;
  alvoInvalido: string;
  resultado: Record<Exclude<Falha, "sem_sessao">, string>;
  bloqueados: string;
  nenhumBloqueio: string;
  desbloquear: string;
  desbloqueada: string;
  voltar: string;
  turnoMarcado: string;
  turnoEmAndamento: string;
  maisTurnos: string;
  comoCancelar: string;
  verTurno: string;
  talvezHajaTurno: string;
  verTurnos: string;
};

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

/** A vaga só vale sozinha: repetida no endereço ou no formulário, não se sabe qual é, e a denúncia vai sem vaga. */
const aVaga = (valores: readonly unknown[]) => (valores.length === 1 ? String(valores[0]) : "");

/**
 * O alvo vem do endereço (o `id` público que a vaga, o turno ou o perfil mostrou). A chave é uma por formulário.
 * `soBloquear`: a denúncia já foi, e a pessoa volta da entrada só para bloquear.
 */
export function carregarDenuncia(request: Request) {
  const url = new URL(request.url);
  const alvo = url.searchParams.get("alvo") ?? "";
  const turno = url.searchParams.get("turno") ?? "";
  const vaga = aVaga(url.searchParams.getAll("vaga"));
  return { alvo: ehUuid(alvo) ? alvo : null, turno: ehUuid(turno) ? turno : null, vaga: ehUuid(vaga) ? vaga : null, chave: crypto.randomUUID(), soBloquear: url.searchParams.get("so") === "bloquear" };
}

const ehUrgente = (motivo: string) => (MOTIVOS_URGENTES as readonly string[]).includes(motivo);
const umDe = <Valor extends string>(valores: readonly Valor[], lido: unknown): Valor | null => valores.find((valor) => valor === lido) ?? null;
/** O que se responde nos dois motivos com prazo em lei. Cada motivo tem o seu "quem é", e só o dele vai. */
const CAMPOS_DA_URGENTE = ["conteudo", "papel_intimo", "papel_violencia", "representacao_intimo", "representacao_violencia", "parece_menor"];

function lerUrgente(formulario: FormData, motivo: string): { detalhes: DetalhesDaUrgente; faltam: null } | { detalhes: null; faltam: FaltaNaUrgente[] } {
  const de = motivo === "conteudo_intimo" ? "intimo" : "violencia";
  const conteudo = umDe(CONTEUDOS, formulario.get("conteudo"));
  const papel = umDe(PAPEIS, formulario.get(`papel_${de}`));
  const representacao = papel === "representante" ? umDe(REPRESENTACOES, formulario.get(`representacao_${de}`)) : null;
  const faltam: FaltaNaUrgente[] = [];
  if (!conteudo) faltam.push("conteudo");
  if (motivo === "conteudo_intimo" && !papel) faltam.push("papel");
  if (papel === "representante" && !representacao) faltam.push("representacao");
  if (faltam.length > 0 || !conteudo) return { detalhes: null, faltam };
  const vagaId = String(formulario.get("vaga_do_conteudo") ?? "") || null;
  const chamadaId = String(formulario.get("chamada") ?? "") || null;
  return { detalhes: { conteudo, vagaId, chamadaId, papel, representacao, pareceMenor: umDe(IDADES, formulario.get("parece_menor")) }, faltam: null };
}

/** As opções que a tela mostrou voltam no envio: a pergunta recusada continua ali mesmo sem reler a configuração. */
function perguntasDoEnvio(formulario: FormData): PerguntasDaUrgente | null {
  const mostradas = String(formulario.get("opcoes") ?? "").split(",");
  const opcoes = CONTEUDOS.filter((conteudo): conteudo is Conteudo => mostradas.includes(conteudo));
  return opcoes.length > 0 ? { opcoes, vaga: String(formulario.get("vaga_do_conteudo") ?? "") || null, chamada: String(formulario.get("chamada") ?? "") || null } : null;
}

/** A tela do que foi denunciado sobrevive ao repetir do bloqueio: saiu do ar, horas e "Sim", num campo só. */
const escreverDepois = ({ oculto, horas, menor }: DepoisDaUrgente) => `${Number(oculto)}-${horas}-${Number(menor)}`;
function lerDepois(valor: unknown): DepoisDaUrgente | null {
  const [, oculto, horas, menor] = /^([01])-(\d{1,2})-([01])$/.exec(String(valor ?? "")) ?? [];
  return oculto && horas && menor ? { oculto: oculto === "1", horas: Number(horas), menor: menor === "1" } : null;
}

/** `mandarVaga`: o Worker sabe dizer ao servidor de qual vaga é a denúncia (`vagaNaDenunciaLigada`). */
export async function agirNaDenuncia(cliente: Api | null, request: Request, alvoTipo: TipoDeAlvo, mandarVaga = false) {
  const envio = acompanharEnvio(cliente);
  const formulario = await request.formData();
  const alvoId = String(formulario.get("alvo") ?? "");
  // A chave desta submissão volta para a tela: um novo envio (depois de erro) usa a MESMA, e o servidor não duplica.
  const chave = String(formulario.get("chave") ?? "");
  const bloquear = formulario.get("intencao") === "bloquear" || formulario.get("bloquear") === "sim";
  // Repetir só o bloqueio: o protocolo já confirmado e o prazo (se veio) voltam do formulário e continuam na tela.
  const protocoloAnterior = String(formulario.get("protocolo") ?? "");
  let protocolo: string | null = /^[0-9A-F]{8}$/.test(protocoloAnterior) ? protocoloAnterior : null;
  let prazoRespostaAte: string | null = prazoDaDenuncia(formulario.get("prazo"));
  let urgente = lerDepois(formulario.get("urgente"));
  if (formulario.get("intencao") !== "bloquear") {
    const motivo = String(formulario.get("motivo") ?? "");
    // Com JavaScript (`.data`), o navegador ainda tem o que a pessoa preencheu. Sem ele, a página vem inteira de novo: voltam
    // o motivo, a caixa e as respostas marcadas. O relato nunca volta (revisão de segurança do #848).
    const deVolta = (recusada: Recusada) =>
      new URL(request.url).pathname.endsWith(".data")
        ? recusada
        : { ...recusada, campos: { motivo, bloquear, ...(ehUrgente(motivo) ? Object.fromEntries(CAMPOS_DA_URGENTE.map((campo) => [campo, String(formulario.get(campo) ?? "")])) : {}) } };
    const recusada = (erro: Falha | "faltam", faltam?: FaltaNaUrgente[]): Recusada => ({ protocolo: null, prazoRespostaAte: null, bloqueada: false, erro, chave, bloqueioPendente: false, ...(faltam ? { faltam, perguntas: perguntasDoEnvio(formulario) } : {}) });
    const lido = ehUrgente(motivo) ? lerUrgente(formulario, motivo) : null;
    if (lido?.faltam) return envio.comDuvida(deVolta(recusada("faltam", lido.faltam)));
    const denuncia = await denunciarCasa(envio.api, {
      alvoId,
      alvoTipo,
      turnoId: String(formulario.get("turno") ?? "") || null,
      vagaId: mandarVaga ? aVaga(formulario.getAll("vaga")) || null : null,
      motivo: (MOTIVOS_DA_DENUNCIA as readonly string[]).includes(motivo) || ehUrgente(motivo) ? (motivo as MotivoDaDenuncia) : "outro",
      relato: String(formulario.get("relato") ?? ""),
      chave,
      urgente: lido?.detalhes,
    });
    if (!denuncia.ok) {
      if (denuncia.motivo === "sem_sessao") throw redirect("/entrar");
      return envio.comDuvida(deVolta(denuncia.campo ? recusada("faltam", [denuncia.campo]) : recusada(denuncia.motivo)));
    }
    protocolo = denuncia.protocolo;
    prazoRespostaAte = denuncia.prazoRespostaAte;
    urgente = denuncia.urgente ?? null;
  }
  if (bloquear) {
    const bloqueio = await bloquearCasa(envio.api, alvoId, false, alvoTipo);
    if (!bloqueio.ok && bloqueio.motivo === "sem_sessao") {
      if (!protocolo) throw redirect("/entrar");
      // A denúncia foi: a pessoa lê o protocolo antes de entrar de novo. Com 401, a página não é relida; sem sessão, a releitura a levaria embora.
      return data({ protocolo, prazoRespostaAte, ...(urgente ? { urgente } : {}), bloqueada: false, erro: bloqueio.motivo, chave, bloqueioPendente: true }, { status: 401 });
    }
    if (!bloqueio.ok) {
      // A denúncia (se houve) já está salva: a tela mostra o protocolo e só oferece repetir o bloqueio. Com protocolo, a
      // frase do Design já não afirma nem nega o bloqueio; sem ele, a falta de resposta vira dúvida.
      const falhou = { protocolo, prazoRespostaAte, ...(urgente ? { urgente } : {}), bloqueada: false, erro: bloqueio.motivo, chave, bloqueioPendente: true };
      return protocolo ? falhou : envio.comDuvida(falhou);
    }
  }
  return { protocolo, prazoRespostaAte, ...(urgente ? { urgente } : {}), bloqueada: bloquear, erro: null, chave, bloqueioPendente: false };
}

type Recusada = { protocolo: null; prazoRespostaAte: null; bloqueada: false; erro: Falha | "faltam"; chave: string; bloqueioPendente: false; faltam?: FaltaNaUrgente[]; perguntas?: PerguntasDaUrgente | null };
type DadosDaDenuncia = ReturnType<typeof carregarDenuncia> & { marcados: LeituraDosMarcados; perguntas?: PerguntasDaUrgente | null };
/** O que a tela recebe: o React Router tira o que veio dentro de `data()`. */
type SemStatus<T> = T extends { data: infer D; init: ResponseInit | null } ? D : T;
type RespostaDaDenuncia = SemStatus<Awaited<ReturnType<typeof agirNaDenuncia>>> & {
  campos?: { motivo: string; bloquear: boolean } & Partial<Record<string, string | boolean>>;
  urgente?: DepoisDaUrgente | null;
  faltam?: FaltaNaUrgente[];
  perguntas?: PerguntasDaUrgente | null;
};

const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoBotaoSecundario = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-6 text-lg font-bold disabled:opacity-60";
const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";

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
      <button type="submit" disabled={enviando} aria-describedby={descricao} className={classeDoBotaoSecundario}>
        {enviando ? enviandoTexto : rotulo}
      </button>
    </Form>
  );
}

function textoDaDenunciaEnviada(t: TextosDaModeracao, protocolo: string, prazoRespostaAte?: string | null): string {
  const prazo = prazoDaDenuncia(prazoRespostaAte);
  return prazo
    ? t.denunciaEnviadaComPrazo.replace("{protocolo}", protocolo).replace("{prazo}", dataCivil(prazo))
    : t.denunciaEnviada.replace("{protocolo}", protocolo);
}

/** O que se diz da denúncia que foi: a urgente tem as suas frases, e as outras, a de sempre. */
function frasesDoEnvio(t: TextosDaModeracao, protocolo: string, prazoRespostaAte: string | null | undefined, urgente: DepoisDaUrgente | null | undefined) {
  return (urgente ? frasesDaUrgente(protocolo, urgente) : [textoDaDenunciaEnviada(t, protocolo, prazoRespostaAte)]).map((frase) => <p key={frase}>{frase}</p>);
}

/** O que a tela de denúncia lê do envio que caiu. */
export const CAMPOS_DA_DENUNCIA: readonly string[] = ["intencao", "bloquear", "motivo", "relato", "chave", ...CAMPOS_DA_URGENTE];

/** `detalhes`: o que foi respondido num motivo urgente; vazio nos outros. */
type Escrito = { motivo: string; relato: string; detalhes: string };
const detalhesDe = (envio: FormData) => (ehUrgente(String(envio.get("motivo") ?? "")) ? JSON.stringify(CAMPOS_DA_URGENTE.map((campo) => String(envio.get(campo) ?? ""))) : "");
/** O que o servidor grava de uma denúncia: com o mesmo, é a mesma denúncia. */
const conteudo = (alvo: string, turno: string, vaga: string, { motivo, relato, detalhes }: Escrito) => JSON.stringify([alvo, turno, vaga, motivo, relato.replace(/\r\n?/g, "\n").trim(), ...(detalhes ? [detalhes] : [])]);
const doEnvio = (envio: FormData): Escrito => ({ motivo: String(envio.get("motivo") ?? ""), relato: String(envio.get("relato") ?? ""), detalhes: detalhesDe(envio) });

/**
 * Depois de um envio que caiu, o que foi mandado pode ter chegado, e o servidor devolve o primeiro protocolo para a mesma
 * chave: com o texto mudado, o que a pessoa acrescentou se perderia em silêncio. Por isso cada conteúdo enviado guarda a
 * sua chave, e um conteúdo novo ganha uma chave nova. `chave: null`: nada caiu, vale a de sempre.
 */
function useChaveDaDenuncia(envio: FormData | undefined, duvida: boolean, alvo: string, turno: string, vaga: string) {
  const [escrito, escrever] = useState<Escrito>({ motivo: "", relato: "", detalhes: "" });
  const [memoria, guardar] = useState(() => ({ visto: undefined as FormData | undefined, guardado: undefined as FormData | undefined, chaves: new Map<string, string>(), reserva: crypto.randomUUID() }));
  const denuncia = envio && envio.get("intencao") !== "bloquear" ? envio : undefined;
  let atual = memoria;
  // No envio, o formulário tem o que foi mandado, também o que foi digitado antes de a página ganhar vida.
  if (denuncia && denuncia !== atual.visto) {
    atual = { ...atual, visto: denuncia };
    escrever(doEnvio(denuncia));
  }
  // Podem ter chegado: o que caiu e todo envio depois dele.
  if (denuncia && denuncia !== atual.guardado && (duvida || atual.chaves.size > 0)) {
    const chaves = new Map(atual.chaves).set(conteudo(alvo, turno, vaga, doEnvio(denuncia)), String(denuncia.get("chave") ?? ""));
    atual = { ...atual, guardado: denuncia, chaves, reserva: crypto.randomUUID() };
  }
  if (atual !== memoria) guardar(atual);
  const sabida = atual.chaves.get(conteudo(alvo, turno, vaga, escrito));
  const caiu = atual.chaves.size > 0;
  return { chave: caiu ? (sabida ?? atual.reserva) : null, mudou: caiu && sabida === undefined, escrever, motivo: escrito.motivo };
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export function TelaDeDenuncia({
  dados,
  resposta,
  t,
  bloqueadosEm,
  turnosEm,
  voltarPara,
  bloquearEm,
  sobreBloquearNaCaixa = false,
}: {
  dados: DadosDaDenuncia;
  resposta: RespostaDaDenuncia | undefined;
  t: TextosDaModeracao;
  bloqueadosEm: string;
  turnosEm: string;
  voltarPara: string;
  /** Para onde a entrada devolve quem denunciou e ficou sem sessão antes do bloqueio. */
  bloquearEm: string | null;
  /** Mostra a frase do bloqueio junto à caixa "Bloquear esta casa também" (lado do profissional, T13). */
  sobreBloquearNaCaixa?: boolean;
}) {
  const { alvo, turno, marcados } = dados;
  const enviando = useNavigation().state !== "idle";
  // Envio que caiu: da resposta ficam os dados (protocolo, chave, etapa), e nenhum resultado. Sem isto, uma resposta
  // marcada e sem `erro` passaria por sucesso.
  const duvida = emDuvida(resposta);
  const certa = semDuvida(resposta);
  const ultimo = useUltimoEnvio();
  const guardada = useChaveDaDenuncia(ultimo, duvida, alvo ?? "", turno ?? "", dados.vaga ?? "");
  // Depois de um envio, vale a chave daquele envio (a do loader é nova a cada leitura).
  const chave = guardada.chave ?? (resposta?.chave || dados.chave);
  const concluiu = certa && !certa.erro;
  const campos = resposta?.campos;
  const perguntas = dados.perguntas ?? resposta?.perguntas ?? null;
  const motivos = perguntas ? [...MOTIVOS_URGENTES, ...MOTIVOS_DA_DENUNCIA] : MOTIVOS_DA_DENUNCIA;
  const rotulos: Record<string, string> = { ...t.motivos, ...denunciaUrgente.motivos };
  // Vale também em dúvida: é o passo em que a pessoa está, e não um resultado.
  const soFaltaBloquear = Boolean(resposta?.bloqueioPendente);
  // A denúncia já foi, e só o bloqueio falhou. O servidor não recusa bloqueio por tamanho de relato: esse caso conta como falha comum.
  const falhaDoBloqueio = certa?.erro && certa.protocolo ? (certa.erro === "relato_curto" ? "indisponivel" : certa.erro) : null;
  // A dúvida do bloqueio não some porque a pessoa desmarcou a caixa e repetiu: fica até o servidor responder sobre ele
  // (bloqueou, ou recusou com motivo) ou até ela sair daqui para conferir.
  const [bloqueioEmAberto, abrirBloqueio] = useState(false);
  const respondeuDoBloqueio = Boolean(certa && (certa.bloqueada || (certa.bloqueioPendente && certa.erro !== "indisponivel")));
  const aberto = !respondeuDoBloqueio && (bloqueioEmAberto || (duvida && (ultimo?.get("intencao") === "bloquear" || ultimo?.get("bloquear") === "sim")));
  if (aberto !== bloqueioEmAberto) abrirBloqueio(aberto);
  // O que pode ter sido gravado no envio que caiu. Sem saber o que foi enviado, vale o mais cauteloso.
  const soBloqueio = Boolean(resposta?.protocolo || resposta?.bloqueioPendente) || ultimo?.get("intencao") === "bloquear";
  // Sem JavaScript não há último envio: os campos devolvidos dizem se a caixa do bloqueio ia marcada.
  const comBloqueio = aberto || (ultimo ? ultimo.get("bloquear") === "sim" : campos?.bloquear !== false);
  const emJogo = soBloqueio ? "bloqueio" : comBloqueio ? "denunciaEBloqueio" : "denuncia";
  // Conta suspensa, sessão que acabou ou alvo que não existe mais: repetir não adianta. O botão sai, e o formulário da denúncia não volta.
  const semMaisNadaAFazer = falhaDoBloqueio !== null && falhaDoBloqueio !== "indisponivel";
  // A denúncia recusada porque o alvo saiu do ar: não adianta repetir, e o que foi escrito fica para levar ao suporte.
  const semAlvo = certa?.erro === "nao_encontrado" && !certa.bloqueioPendente;
  // Antes de bloquear e logo depois; quem só denunciou não precisa.
  const marcadosDoAviso = !concluiu || certa.bloqueada ? marcados : SEM_AVISO;
  const descricao = avisoDoTurno(marcadosDoAviso, alvo !== null) ? "aviso-do-turno" : undefined;
  // Duas falhas iguais seguidas: com o mesmo elemento na tela, o leitor de tela fica mudo na segunda.
  const [envios, setEnvios] = useState({ ultimo: resposta, vez: 0 });
  if (envios.ultimo !== resposta) setEnvios({ ultimo: resposta, vez: envios.vez + 1 });
  // O botão fica embaixo e o aviso sai no topo: sem isto, quem denuncia não vê que o envio falhou.
  const aviso = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (certa?.erro && aviso.current) focarNoMeioDaTela(aviso.current);
  }, [resposta]);
  const formularioDeBloqueio = (
    <BlocoSoBloquear
      alvo={alvo ?? ""}
      sobreBloquear={t.sobreBloquear}
      rotulo={dados.soBloquear ? t.bloquearDepois : t.soBloquear}
      enviando={enviando}
      enviandoTexto={t.enviando}
      descricao={descricao}
    />
  );
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      <section className="flex flex-col gap-3 rounded-cartao border border-borda bg-superficie p-4">
        <p className="font-semibold">{t.emergencia}</p>
        <p className="font-semibold">{t.violenciaContraAMulher}</p>
        <p className="flex flex-wrap gap-4">
          <a href="tel:190" className={classeDoLink}>
            {t.ligar190}
          </a>
          <a href="tel:180" className={classeDoLink}>
            {t.ligar180}
          </a>
        </p>
      </section>
      {certa?.erro ? (
        // Se a denúncia foi e só o bloqueio falhou, as duas frases vão no mesmo aviso: quem só ouve não acha que não denunciou.
        <ErroGeral key={envios.vez} ref={aviso} tabIndex={-1}>
          {certa.protocolo ? frasesDoEnvio(t, certa.protocolo, certa.prazoRespostaAte, certa.urgente) : null}
          <p>{semAlvo ? t.denunciaNaoEnviada : falhaDoBloqueio ? t.bloqueioFalhou[falhaDoBloqueio] : certa.erro === "sem_sessao" ? null : certa.erro === "faltam" ? denunciaUrgente.faltamTitulo : t.resultado[certa.erro]}</p>
          {semAlvo ? (
            <a href="mailto:suporte@frilabr.com" className={classeDoLink}>
              {t.escreverAoSuporte}
            </a>
          ) : campos ? (
            <p>{t.relatoDeNovo}</p>
          ) : null}
        </ErroGeral>
      ) : null}
      {/* O protocolo confirmado é fato: continua à vista, e só o bloqueio fica em dúvida. */}
      {duvida && resposta?.protocolo ? (
        <div role="status" className="flex flex-col gap-2 font-semibold">
          {frasesDoEnvio(t, resposta.protocolo, resposta.prazoRespostaAte, resposta.urgente)}
        </div>
      ) : null}
      {/* Sem JavaScript a página vem de novo: que o relato não volta vale também na dúvida. */}
      {duvida && campos ? <p role="status">{t.relatoDeNovo}</p> : null}
      <EnvioEmDuvida
        resposta={resposta}
        frase={(guardada.mudou && emJogo !== "bloqueio"
          ? [duvidaNaDenuncia.mudou, emJogo === "denunciaEBloqueio" ? duvidaNaDenuncia.confiraOBloqueio : ""].join(" ").trim()
          : duvidaNaDenuncia[emJogo]
        ).replace("{lista}", t.bloqueados)}
        para={emJogo === "denuncia" ? undefined : { endereco: bloqueadosEm, rotulo: t.bloqueados }}
      />
      {/* Veio outra resposta, que não fala do bloqueio: o caminho para conferir continua. */}
      {aberto && !duvida ? (
        <ErroGeral titulo={envioEmDuvida.titulo}>
          <p>{duvidaNaDenuncia.bloqueio.replace("{lista}", t.bloqueados)}</p>
          <Link to={bloqueadosEm} reloadDocument className={classeDoLink}>
            {t.bloqueados}
          </Link>
        </ErroGeral>
      ) : null}
      <AvisoDeTurnosConfirmados marcados={marcadosDoAviso} temAlvo={alvo !== null} turnosEm={turnosEm} t={t} />
      {falhaDoBloqueio === "sem_sessao" ? (
        <Link to={entrarEVoltar(bloquearEm)} className={classeDoLink}>
          {textos.entrar.titulo}
        </Link>
      ) : null}
      {semMaisNadaAFazer ? null : soFaltaBloquear && alvo ? (
        <BlocoSoBloquear
          alvo={alvo}
          chave={chave}
          protocolo={resposta?.protocolo ?? ""}
          prazoRespostaAte={resposta?.prazoRespostaAte}
          urgente={resposta?.urgente}
          sobreBloquear={sobreBloquearNaCaixa ? t.sobreBloquear : undefined}
          rotulo={resposta?.protocolo || dados.soBloquear ? t.bloquearDepois : t.soBloquear}
          enviando={enviando}
          enviandoTexto={t.enviando}
          descricao={descricao}
        />
      ) : concluiu ? (
        <div role="status" className="flex flex-col gap-2 font-semibold">
          {certa.protocolo ? frasesDoEnvio(t, certa.protocolo, certa.prazoRespostaAte, certa.urgente) : null}
          {certa.bloqueada ? <p>{t.bloqueada}</p> : null}
        </div>
      ) : !alvo ? (
        <p role="alert">{t.alvoInvalido}</p>
      ) : dados.soBloquear ? (
        formularioDeBloqueio
      ) : (
        <>
          <Form
            method="post"
            className="group/denuncia flex flex-col gap-4"
            onChange={perguntas ? (evento) => {
              const detalhes = detalhesDe(new FormData(evento.currentTarget));
              guardada.escrever((antes) => ({ ...antes, detalhes }));
            } : undefined}
          >
            <input type="hidden" name="alvo" value={alvo} />
            <input type="hidden" name="turno" value={turno ?? ""} />
            {dados.vaga ? <input type="hidden" name="vaga" value={dados.vaga} /> : null}
            <input type="hidden" name="chave" value={chave} />
            {perguntas ? <input type="hidden" name="opcoes" value={perguntas.opcoes.join(",")} /> : null}
            {perguntas?.vaga ? <input type="hidden" name="vaga_do_conteudo" value={perguntas.vaga} /> : null}
            {perguntas?.chamada ? <input type="hidden" name="chamada" value={perguntas.chamada} /> : null}
            <fieldset className="flex flex-col gap-2">
              <legend className="font-semibold">{t.motivo}</legend>
              {motivos.map((motivo) => (
                <label key={motivo} className="flex min-h-12 items-center gap-3 rounded-controle border border-borda bg-superficie px-4">
                  <input type="radio" name="motivo" value={motivo} data-abre={perguntas ? abreNaUrgente("motivo", motivo) : undefined} required defaultChecked={campos?.motivo === motivo} onChange={() => guardada.escrever((antes) => ({ ...antes, motivo }))} className="size-5" />
                  <span>{rotulos[motivo]}</span>
                </label>
              ))}
            </fieldset>
            {perguntas ? <PerguntasUrgentes perguntas={perguntas} motivo={guardada.motivo} campos={campos as Partial<Record<string, string>> | undefined} faltam={certa?.faltam} /> : null}
            <label className="flex flex-col gap-2 font-semibold" htmlFor="relato">
              {t.relato}
              <span id="ajuda-do-relato" className="text-sm font-normal text-tinta-suave">
                {t.ajudaDoRelato}
              </span>
              <textarea
                id="relato"
                name="relato"
                required
                minLength={MINIMO_DO_RELATO}
                rows={5}
                onChange={(evento) => {
                  const relato = evento.target.value;
                  guardada.escrever((antes) => ({ ...antes, relato }));
                }}
                aria-describedby="ajuda-do-relato"
                className="w-full rounded-controle border border-borda bg-superficie p-3 text-lg"
              />
            </label>
            <label className="flex min-h-12 items-center gap-3">
              <input type="checkbox" name="bloquear" value="sim" defaultChecked={campos?.bloquear} aria-describedby={descricao} className="size-5" />
              <span>{t.bloquearJunto}</span>
            </label>
            {sobreBloquearNaCaixa ? (
              <p id="sobre-bloquear" className="text-sm text-tinta-suave">
                {t.sobreBloquear}
              </p>
            ) : null}
            {/* Fora da dúvida (veio outra resposta), o aviso de que vai como denúncia nova continua junto do botão. */}
            {guardada.mudou && !duvida ? <p role="status">{duvidaNaDenuncia.mudou}</p> : null}
            {perguntas ? <AvisoDePoucaGente perguntas={perguntas} /> : null}
            {semAlvo ? null : (
              <button type="submit" disabled={enviando} className={classeDoBotao}>
                {enviando ? t.enviando : t.enviar}
              </button>
            )}
          </Form>
          {formularioDeBloqueio}
        </>
      )}
      <Link to={bloqueadosEm} className={classeDoLink}>
        {t.bloqueados}
      </Link>
      <Link to={voltarPara} className={classeDoLink}>
        {t.voltar}
      </Link>
    </main>
  );
}

/** Os bloqueios de quem chama, só do tipo que esta tela desfaz (o servidor guarda os dois sentidos). */
export async function carregarBloqueios(api: Api | null, alvoTipo: TipoDeAlvo) {
  const leitura = await listarBloqueios(api);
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
      {estado !== "ok" ? <p role="alert">{t.resultado[estado]}</p> : null}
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
