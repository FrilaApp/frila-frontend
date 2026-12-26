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

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const ehUuid = (valor: string) => UUID.test(valor);
const prazo = () => AbortSignal.timeout(8000);

/** O protocolo que a pessoa vê e cita: os 8 primeiros hexadecimais do id da ocorrência, em maiúsculas (contrato). */
export function protocoloCurto(ocorrenciaId: string): string {
  return ocorrenciaId.replace(/-/g, "").slice(0, 8).toUpperCase();
}

export type Falha = "relato_curto" | "nao_encontrado" | "sem_sessao" | "conta_suspensa" | "indisponivel";
export type ResultadoDaDenuncia = { ok: true; protocolo: string; prazoRespostaAte: string | null } | { ok: false; motivo: Falha };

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

export async function denunciarCasa(
  api: Api | null,
  dados: { alvoId: string; turnoId: string | null; vagaId?: string | null; motivo: MotivoDaDenuncia; relato: string; chave: string; alvoTipo?: TipoDeAlvo },
): Promise<ResultadoDaDenuncia> {
  const relato = dados.relato.trim();
  if (!ehUuid(dados.alvoId) || !ehUuid(dados.chave)) return { ok: false, motivo: "nao_encontrado" };
  if (relato.length < MINIMO_DO_RELATO) return { ok: false, motivo: "relato_curto" };
  if (!api) return { ok: false, motivo: "indisponivel" };
  const vaga = dados.vagaId && ehUuid(dados.vagaId) ? dados.vagaId : null;
  const pedir = (vagaId: string | null) =>
    api.POST("/rpc/denunciar", {
      body: {
        alvo_tipo: dados.alvoTipo ?? "estabelecimento",
        alvo_id: dados.alvoId,
        turno_id: dados.turnoId && ehUuid(dados.turnoId) ? dados.turnoId : null,
        // Só com vaga: sem ela o campo nem vai no corpo, e o pedido é o de sempre.
        ...(vagaId ? { vaga_id: vagaId } : {}),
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
    if (vaga && pedido.response.status === 422 && pedido.error?.code === "campo_invalido" && pedido.error.details === "vaga_id") pedido = await pedir(null);
    const { data, error, response } = pedido;
    if (data) return { ok: true, protocolo: protocoloCurto(data.ocorrencia_id), prazoRespostaAte: prazoDaDenuncia(data.prazo_resposta_ate) };
    return { ok: false, motivo: falha(response.status, error) };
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
