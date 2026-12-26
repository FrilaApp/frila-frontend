/** A fila como a tela a escreve: grupos, prazo em palavras e quem está com cada caso. Horário de Brasília. */
import { textosDaArea } from "../../area/textos";
import type { CasoNaFila, Fila } from "./chamar";

const t = textosDaArea.fila;
const FUSO = "America/Sao_Paulo";
export const hora = new Intl.DateTimeFormat("pt-BR", { timeZone: FUSO, hour: "2-digit", minute: "2-digit" });
export const diaCivil = new Intl.DateTimeFormat("en-CA", { timeZone: FUSO, year: "numeric", month: "2-digit", day: "2-digit" });
const diaNaTela = new Intl.DateTimeFormat("pt-BR", { timeZone: "UTC", weekday: "long", day: "2-digit", month: "2-digit" });

/** "hoje", "amanhã", "ontem" ou "segunda, 28/12". `dia` é AAAA-MM-DD. */
function nomeDoDia(dia: string, agora: Date): string {
  const passados = Math.round((Date.parse(diaCivil.format(agora)) - Date.parse(dia)) / 86_400_000);
  const perto = { 0: "hoje", 1: "ontem", "-1": "amanhã" }[passados];
  return perto ?? diaNaTela.format(new Date(`${dia}T12:00:00Z`)).replace("-feira", "");
}

/** "hoje, 18:40". */
export function quando(instante: string, agora: Date): string {
  const data = new Date(instante);
  return `${nomeDoDia(diaCivil.format(data), agora)}, ${hora.format(data)}`;
}

/** "5 h 10", "50 min", "12 h". */
function duracao(ms: number): { texto: string; um: boolean } {
  const minutos = Math.max(1, Math.round(ms / 60_000));
  const h = Math.floor(minutos / 60);
  const m = minutos % 60;
  return { texto: h === 0 ? `${m} min` : m === 0 ? `${h} h` : `${h} h ${String(m).padStart(2, "0")}`, um: minutos === 1 || minutos === 60 };
}

export type PrazoNaTela = { texto: string; venceu: boolean; resto: string | null; porLei: string | null };

export function prazoNaTela(caso: Pick<CasoNaFila, "decidir_ate" | "vencido" | "tipo" | "prazo_por_lei_horas">, agora: Date): PrazoNaTela {
  // Só o dia: o prazo é contado em dias.
  const comHora = caso.decidir_ate.includes("T");
  const escrito = comHora ? quando(caso.decidir_ate, agora) : nomeDoDia(caso.decidir_ate, agora);
  const falta = comHora ? Date.parse(caso.decidir_ate) - agora.getTime() : Number.NaN;
  const porLei = caso.prazo_por_lei_horas === null ? null : t.porLei.replace("{horas}", String(caso.prazo_por_lei_horas));
  if (caso.vencido) return { texto: t.venceu.replace("{quando}", escrito), venceu: true, resto: falta < 0 ? t.ha.replace("{tempo}", duracao(-falta).texto) : null, porLei };
  const verbo = caso.tipo === "contestacao" ? t.responderAte : t.decidirAte;
  const curta = falta > 0 && falta < 86_400_000 ? duracao(falta) : null;
  return { texto: verbo.replace("{quando}", escrito), venceu: false, resto: curta ? (curta.um ? t.faltam.replace("faltam", "falta") : t.faltam).replace("{tempo}", curta.texto) : null, porLei };
}

export type LinhaDaFila = {
  id: string;
  protocolo: string;
  motivo: string;
  urgente: boolean;
  prazo: PrazoNaTela;
  quem: string | null;
  foto: boolean;
  ultimaHora: boolean;
};

export type FilaNaTela = { atualizadoAs: string; roteiroProprio: boolean; grupos: { nome: string; linhas: LinhaDaFila[] }[] };

export function motivoNaTela(caso: Pick<CasoNaFila, "tipo" | "motivo">): string {
  if (caso.tipo === "foto") return t.foto_de_perfil;
  if (caso.tipo === "contestacao") return t.contestacao;
  return t.motivos[caso.motivo ?? "outro"] ?? t.motivos.outro;
}

function quemEstaComEle(caso: CasoNaFila, agora: Date): string | null {
  if (caso.decidido_por_mim) return t.voceDecidiu;
  if (!caso.assumido_por) return caso.vencido ? t.semNinguem : null;
  const desde = caso.assumido_em ? quando(caso.assumido_em, agora).replace(/^hoje, /, "") : "";
  return (caso.com_voce ? t.comVoce : t.com.replace("{nome}", caso.assumido_por)).replace("{hora}", desde);
}

function linha(caso: CasoNaFila, agora: Date): LinhaDaFila {
  return {
    id: caso.id,
    protocolo: caso.protocolo_curto,
    motivo: motivoNaTela(caso),
    // Urgente é o prazo contado em horas; o contado em dias vem só com o dia.
    urgente: caso.decidir_ate.includes("T"),
    prazo: prazoNaTela(caso, agora),
    quem: quemEstaComEle(caso, agora),
    foto: caso.tipo === "foto",
    ultimaHora: caso.ultima_hora && !caso.com_voce && caso.assumido_por !== null,
  };
}

export function filaNaTela(fila: Fila, agora: Date): FilaNaTela {
  const noFim = (c: CasoNaFila) => c.ultima_hora && !c.com_voce;
  const grupos: [string, (c: CasoNaFila) => boolean][] = [
    [t.grupos.prazo, noFim],
    [t.grupos.comVoce, (c) => c.com_voce],
    [t.grupos.semNinguem, (c) => !noFim(c) && !c.com_voce && c.assumido_por === null],
    [t.grupos.comOutra, (c) => !noFim(c) && !c.com_voce && c.assumido_por !== null],
  ];
  return {
    atualizadoAs: hora.format(new Date(fila.atualizado_em)),
    roteiroProprio: fila.existe_caso_com_roteiro_proprio,
    // O servidor já manda na ordem do prazo, e sem os casos em que a pessoa é parte.
    grupos: grupos.map(([nome, cabe]) => ({ nome, linhas: fila.casos.filter(cabe).map((caso) => linha(caso, agora)) })).filter((grupo) => grupo.linhas.length > 0),
  };
}
