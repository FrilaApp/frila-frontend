/**
 * Denunciar e bloquear (denunciar, bloquear, listar_bloqueios, desbloquear), dos dois lados: o profissional denuncia
 * a casa, e a casa denuncia o profissional (`alvoTipo`). O alvo é o `id` do PerfilPublico que o servidor mostrou. A Equipe Frila responde à
 * denúncia por e-mail; o bloqueio vale na hora, nos dois sentidos.
 */
import type { components } from "../../contrato/tipos.gerado";
import type { Api } from "../api";

export type MotivoDaDenuncia = components["schemas"]["MotivoDenuncia"];
export type ItemBloqueio = components["schemas"]["ItemBloqueio"];
export type TipoDeAlvo = components["schemas"]["TipoDeAlvo"];
export const MOTIVOS_DA_DENUNCIA = ["assedio", "discriminacao", "risco_seguranca", "outro"] as const satisfies readonly MotivoDaDenuncia[];
export const MINIMO_DO_RELATO = 10;

/** Os dois motivos com prazo em lei (0.2.139), e o que se pergunta neles. Só com `recursos.denuncia_urgente`. */
export const MOTIVOS_URGENTES = ["conteudo_intimo", "violencia_mulher"] as const satisfies readonly MotivoDaDenuncia[];
// `motivo_cancelamento`, do contrato, fica de fora: nenhuma tela da web mostra esse texto.
export const CONTEUDOS = ["foto_perfil", "texto_perfil", "texto_vaga", "recado_chamada", "nome", "nenhum"] as const satisfies readonly components["schemas"]["ConteudoDenunciado"][];
export const PAPEIS = ["vitima", "representante", "outra_pessoa"] as const satisfies readonly components["schemas"]["PapelDeQuemAvisa"][];
export const REPRESENTACOES = ["advogado", "autoridade", "responsavel_legal", "pessoa_autorizada"] as const satisfies readonly components["schemas"]["RepresentacaoDeQuemAvisa"][];
export const IDADES = ["sim", "nao", "nao_sei"] as const satisfies readonly components["schemas"]["PareceMenor"][];
export type Conteudo = (typeof CONTEUDOS)[number];

export type DetalhesDaUrgente = {
  conteudo: Conteudo;
  /** Só vão com o conteúdo que apontam. */
  vagaId: string | null;
  chamadaId: string | null;
  papel: (typeof PAPEIS)[number] | null;
  representacao: (typeof REPRESENTACOES)[number] | null;
  pareceMenor: (typeof IDADES)[number] | null;
};
/** O que a tela de depois do envio diz: se saiu do ar, em quantas horas a equipe decide e se a resposta à idade foi "Sim". */
export type DepoisDaUrgente = { oculto: boolean; horas: number; menor: boolean };

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const ehUuid = (valor: string) => UUID.test(valor);
const prazo = () => AbortSignal.timeout(8000);

/** O protocolo que a pessoa vê e cita: os 8 primeiros hexadecimais do id da ocorrência, em maiúsculas (contrato). */
export function protocoloCurto(ocorrenciaId: string): string {
  return ocorrenciaId.replace(/-/g, "").slice(0, 8).toUpperCase();
}

export type Falha = "relato_curto" | "nao_encontrado" | "sem_sessao" | "conta_suspensa" | "indisponivel";
export type ResultadoDaDenuncia =
  | { ok: true; protocolo: string; prazoRespostaAte: string | null; urgente?: DepoisDaUrgente }
  /** `campo`: o servidor não aceitou o que foi apontado. */
  | { ok: false; motivo: Falha; campo?: "conteudo" };

/** Valida `prazo_resposta_ate` estrito em `AAAA-MM-DD` como data de calendário. */
export function prazoDaDenuncia(bruto: unknown): string | null {
  if (typeof bruto !== "string") return null;
  const limpo = bruto.trim();
  const achado = /^(\d{4})-(\d{2})-(\d{2})$/.exec(limpo);
  if (!achado) return null;
  const [, ano, mes, dia] = achado;
  const d = new Date(`${ano}-${mes}-${dia}T00:00:00Z`);
  if (Number.isNaN(d.getTime()) || d.getUTCFullYear() !== Number(ano) || d.getUTCMonth() + 1 !== Number(mes) || d.getUTCDate() !== Number(dia)) return null;
  return limpo;
}

/** O motivo sai do código da recusa, não só do número: um 404 de função que falta não quer dizer que o alvo deixou de existir. */
function falha(status: number, erro: { code?: string; details?: string | null } | undefined): Falha {
  if (status === 401) return "sem_sessao";
  if (status === 403 && erro?.details === "conta_suspensa") return "conta_suspensa";
  if (status === 404 && erro?.code === "nao_encontrado") return "nao_encontrado";
  if (status === 422 && erro?.details === "relato") return "relato_curto";
  return "indisponivel";
}

/** O que da resposta se pode afirmar na tela. Faltando algo, fica a frase de sempre. */
function depoisDaUrgente(data: { criada_em?: string; decidir_ate?: string; conteudo_oculto?: boolean }, menor: boolean): DepoisDaUrgente | undefined {
  if (typeof data.conteudo_oculto !== "boolean") return undefined;
  const horas = Math.round((Date.parse(data.decidir_ate ?? "") - Date.parse(data.criada_em ?? "")) / 3_600_000);
  const comPrazo = horas >= 1 && horas <= 48;
  return comPrazo || menor ? { oculto: data.conteudo_oculto, horas: comPrazo ? horas : 0, menor } : undefined;
}

export async function denunciarCasa(
  api: Api | null,
  dados: { alvoId: string; turnoId: string | null; vagaId?: string | null; motivo: MotivoDaDenuncia; relato: string; chave: string; alvoTipo?: TipoDeAlvo; urgente?: DetalhesDaUrgente | null },
): Promise<ResultadoDaDenuncia> {
  const relato = dados.relato.trim();
  if (!ehUuid(dados.alvoId) || !ehUuid(dados.chave)) return { ok: false, motivo: "nao_encontrado" };
  if (relato.length < MINIMO_DO_RELATO) return { ok: false, motivo: "relato_curto" };
  if (!api) return { ok: false, motivo: "indisponivel" };
  const urgente = dados.urgente ?? null;
  // No texto da vaga, a vaga é o que se denuncia; fora dele, é só o vínculo de sempre.
  const daVaga = urgente?.conteudo === "texto_vaga" ? urgente.vagaId : dados.vagaId;
  const vaga = daVaga && ehUuid(daVaga) ? daVaga : null;
  const chamada = urgente?.conteudo === "recado_chamada" && urgente.chamadaId && ehUuid(urgente.chamadaId) ? urgente.chamadaId : null;
  const pedir = (vagaId: string | null) =>
    api.POST("/rpc/denunciar", {
      body: {
        alvo_tipo: dados.alvoTipo ?? "estabelecimento",
        alvo_id: dados.alvoId,
        turno_id: dados.turnoId && ehUuid(dados.turnoId) ? dados.turnoId : null,
        // Só com vaga: sem ela o campo nem vai no corpo, e o pedido é o de sempre.
        ...(vagaId ? { vaga_id: vagaId } : {}),
        ...(urgente
          ? {
              conteudo: urgente.conteudo,
              ...(chamada ? { chamada_id: chamada } : {}),
              ...(urgente.papel ? { papel: urgente.papel } : {}),
              ...(urgente.representacao ? { representacao: urgente.representacao } : {}),
              ...(urgente.pareceMenor ? { parece_menor: urgente.pareceMenor } : {}),
            }
          : {}),
        motivo: dados.motivo,
        relato,
        chave: dados.chave,
      },
      signal: prazo(),
    });
  try {
    let pedido = await pedir(vaga);
    // A denúncia vale mais que o vínculo: recusada só a vaga (não existe, ou não é desta casa), ela vai sem a vaga, com a
    // mesma chave. Só nesta recusa: nas outras, e sem resposta, nada é repetido sozinho.
    // Quando a vaga é o próprio conteúdo, não há denúncia sem ela.
    if (vaga && urgente?.conteudo !== "texto_vaga" && pedido.response.status === 422 && pedido.error?.code === "campo_invalido" && pedido.error.details === "vaga_id") pedido = await pedir(null);
    const { data, error, response } = pedido;
    if (data) {
      const depois = urgente ? depoisDaUrgente(data, urgente.pareceMenor === "sim") : undefined;
      return { ok: true, protocolo: protocoloCurto(data.ocorrencia_id), prazoRespostaAte: prazoDaDenuncia(data.prazo_resposta_ate), ...(depois ? { urgente: depois } : {}) };
    }
    const apontado = urgente && response.status === 422 && ["conteudo", "vaga_id", "chamada_id"].includes(error?.details ?? "");
    return { ok: false, motivo: falha(response.status, error), ...(apontado ? { campo: "conteudo" as const } : {}) };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

/** Bloquear e desbloquear são idempotentes no servidor. */
export async function bloquearCasa(
  api: Api | null,
  alvoId: string,
  desfazer = false,
  alvoTipo: TipoDeAlvo = "estabelecimento",
): Promise<{ ok: true } | { ok: false; motivo: Falha }> {
  if (!ehUuid(alvoId)) return { ok: false, motivo: "nao_encontrado" };
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const corpo = { body: { alvo_tipo: alvoTipo, alvo_id: alvoId }, signal: prazo() };
    const { data, error, response } = desfazer ? await api.POST("/rpc/desbloquear", corpo) : await api.POST("/rpc/bloquear", corpo);
    if (data) return { ok: true };
    return { ok: false, motivo: falha(response.status, error) };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

export type LeituraDosBloqueios = { estado: "ok"; bloqueios: ItemBloqueio[] } | { estado: "conta_suspensa" | "sem_sessao" | "indisponivel" };

export async function listarBloqueios(api: Api | null): Promise<LeituraDosBloqueios> {
  if (!api) return { estado: "indisponivel" };
  try {
    const { data, error, response } = await api.GET("/rpc/listar_bloqueios", { signal: AbortSignal.timeout(5000) });
    if (data) return { estado: "ok", bloqueios: data };
    const motivo = falha(response.status, error);
    return { estado: motivo === "conta_suspensa" || motivo === "sem_sessao" ? motivo : "indisponivel" };
  } catch {
    return { estado: "indisponivel" };
  }
}
