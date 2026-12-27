/**
 * Denunciar e bloquear (denunciar, bloquear, listar_bloqueios, desbloquear), dos dois lados: o profissional denuncia
 * a casa, e a casa denuncia o profissional (`alvoTipo`). O alvo é o `id` do PerfilPublico que o servidor mostrou. A Equipe Frila responde à
 * denúncia por e-mail; o bloqueio vale na hora, nos dois sentidos.
 */
import type { components } from "../../contrato/tipos.gerado";
import type { Api } from "../api";
import { comChaveDoConteudo } from "../chave-derivada";
import { VERSAO_DA_REGRA_DO_BLOQUEIO } from "../../textos/aceite-do-bloqueio";

export type MotivoDaDenuncia = components["schemas"]["MotivoDenuncia"];
export type ItemBloqueio = components["schemas"]["ItemBloqueio"];
export type TipoDeAlvo = components["schemas"]["TipoDeAlvo"];
export const MOTIVOS_DA_DENUNCIA = ["assedio", "discriminacao", "risco_seguranca", "outro"] as const satisfies readonly MotivoDaDenuncia[];
export const MINIMO_DO_RELATO = 10;
/** Como o contrato conta: pontos de código, e não as unidades do JavaScript (um emoji é um caractere). */
export const caracteres = (texto: string) => [...texto].length;

/** Os dois motivos com prazo em lei (0.2.139), e o que se pergunta neles. Só com `recursos.denuncia_urgente`. */
export const MOTIVOS_URGENTES = ["conteudo_intimo", "violencia_mulher"] as const satisfies readonly MotivoDaDenuncia[];
// `motivo_cancelamento`, do contrato, fica de fora: nenhuma tela da web mostra esse texto.
export const CONTEUDOS = ["foto_perfil", "texto_perfil", "texto_vaga", "recado_chamada", "nome", "nenhum"] as const satisfies readonly components["schemas"]["ConteudoDenunciado"][];
export const PAPEIS = ["vitima", "representante", "outra_pessoa"] as const satisfies readonly components["schemas"]["PapelDeQuemAvisa"][];
export const REPRESENTACOES = ["advogado", "autoridade", "responsavel_legal", "pessoa_autorizada"] as const satisfies readonly components["schemas"]["RepresentacaoDeQuemAvisa"][];
export const IDADES = ["sim", "nao", "nao_sei"] as const satisfies readonly components["schemas"]["PareceMenor"][];
export type Conteudo = (typeof CONTEUDOS)[number];

export type DetalhesDaUrgente = {
  /** Sem ele o envio não sai (`faltaNaDenuncia`). */
  conteudo: Conteudo | null;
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

export type DadosDaDenuncia = { alvoId: string; turnoId: string | null; vagaId?: string | null; motivo: MotivoDaDenuncia; relato: string; alvoTipo?: TipoDeAlvo; urgente?: DetalhesDaUrgente | null };

export const ehUrgente = (motivo: string) => (MOTIVOS_URGENTES as readonly string[]).includes(motivo);
const umDe = <Valor extends string>(valores: readonly Valor[], lido: unknown): Valor | null => valores.find((valor) => valor === lido) ?? null;
/** A vaga só vale sozinha: repetida no endereço ou no formulário, não se sabe qual é, e a denúncia vai sem vaga. */
export const aVaga = (valores: readonly unknown[]) => (valores.length === 1 ? String(valores[0]) : "");

/**
 * O que o formulário diz. Cada motivo urgente tem o seu "quem é", e só o dele vale; a representação, só a de quem
 * representa; num motivo comum, nenhuma resposta. `mandarVaga`: o Worker sabe dizer ao servidor de qual vaga é a denúncia.
 */
export function dadosDoFormulario(formulario: Pick<FormData, "get" | "getAll">, alvoTipo: TipoDeAlvo, mandarVaga: boolean): DadosDaDenuncia {
  const texto = (campo: string) => String(formulario.get(campo) ?? "");
  const motivo = umDe([...MOTIVOS_DA_DENUNCIA, ...MOTIVOS_URGENTES], texto("motivo")) ?? "outro";
  const de = motivo === "conteudo_intimo" ? "intimo" : "violencia";
  const papel = umDe(PAPEIS, texto(`papel_${de}`));
  return {
    alvoId: texto("alvo"),
    alvoTipo,
    turnoId: texto("turno") || null,
    vagaId: mandarVaga ? aVaga(formulario.getAll("vaga")) || null : null,
    motivo,
    relato: texto("relato"),
    urgente: ehUrgente(motivo)
      ? {
          conteudo: umDe(CONTEUDOS, texto("conteudo")),
          vagaId: texto("vaga_do_conteudo") || null,
          chamadaId: texto("chamada") || null,
          papel,
          representacao: papel === "representante" ? umDe(REPRESENTACOES, texto(`representacao_${de}`)) : null,
          pareceMenor: umDe(IDADES, texto("parece_menor")),
        }
      : null,
  };
}

/** As perguntas obrigatórias sem resposta: com alguma, nada é enviado. */
export function faltaNaDenuncia({ motivo, urgente }: DadosDaDenuncia): ("conteudo" | "papel" | "representacao")[] {
  if (!urgente) return [];
  return [
    ...(urgente.conteudo ? [] : ["conteudo" as const]),
    ...(motivo === "conteudo_intimo" && !urgente.papel ? ["papel" as const] : []),
    ...(urgente.papel === "representante" && !urgente.representacao ? ["representacao" as const] : []),
  ];
}

/**
 * O que vai ao servidor, sem a chave. É a única montagem: o envio usa este corpo, e a tela calcula a chave com ele, para os
 * dois nunca divergirem.
 */
export function corpoDaDenuncia(dados: DadosDaDenuncia) {
  const urgente = dados.urgente ?? null;
  // No texto da vaga, a vaga é o que se denuncia; fora dele, é só o vínculo de sempre.
  const daVaga = urgente?.conteudo === "texto_vaga" ? urgente.vagaId : dados.vagaId;
  const chamada = urgente?.conteudo === "recado_chamada" && urgente.chamadaId && ehUuid(urgente.chamadaId) ? urgente.chamadaId : null;
  return {
    alvo_tipo: dados.alvoTipo ?? "estabelecimento",
    alvo_id: dados.alvoId,
    turno_id: dados.turnoId && ehUuid(dados.turnoId) ? dados.turnoId : null,
    // Só com vaga: sem ela o campo nem vai no corpo, e o pedido é o de sempre.
    ...(daVaga && ehUuid(daVaga) ? { vaga_id: daVaga } : {}),
    ...(urgente
      ? {
          ...(urgente.conteudo ? { conteudo: urgente.conteudo } : {}),
          ...(chamada ? { chamada_id: chamada } : {}),
          ...(urgente.papel ? { papel: urgente.papel } : {}),
          ...(urgente.representacao ? { representacao: urgente.representacao } : {}),
          ...(urgente.pareceMenor ? { parece_menor: urgente.pareceMenor } : {}),
        }
      : {}),
    motivo: dados.motivo,
    relato: dados.relato.replace(/\r\n?/g, "\n").trim(),
  };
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

/** `chaveDoCorpo`: o formulário é desta versão (leva a marca), e a chave sai dele e do que vai ser gravado. */
export async function denunciarCasa(api: Api | null, dados: DadosDaDenuncia & { chave: string; chaveDoCorpo?: boolean }): Promise<ResultadoDaDenuncia> {
  const { vaga_id: vaga = null, ...corpo } = corpoDaDenuncia(dados);
  if (!ehUuid(dados.alvoId) || !ehUuid(dados.chave)) return { ok: false, motivo: "nao_encontrado" };
  if (caracteres(corpo.relato) < MINIMO_DO_RELATO) return { ok: false, motivo: "relato_curto" };
  if (!api) return { ok: false, motivo: "indisponivel" };
  const urgente = dados.urgente ?? null;
  // Sem JavaScript, a tela repete a chave do formulário mesmo com o texto reescrito, e o servidor devolveria o primeiro
  // protocolo, perdendo o texto novo: por isso ela sai também do corpo. O formulário sem a marca (aberto antes desta versão)
  // manda a chave dele, como já mandou: outra criaria uma segunda denúncia. O reenvio sem a vaga usa a mesma.
  const chave = dados.chaveDoCorpo ? (await comChaveDoConteudo({ ...corpo, ...(vaga ? { vaga_id: vaga } : {}), chave: dados.chave })).chave : dados.chave;
  const pedir = (vagaId: string | null) => api.POST("/rpc/denunciar", { body: { ...corpo, ...(vagaId ? { vaga_id: vagaId } : {}), chave }, signal: prazo() });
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
  /** O campo do formulário: a versão da frase que a tela mostrou (contrato 0.2.156). */
  regra: FormDataEntryValue | null = null,
): Promise<{ ok: true } | { ok: false; motivo: Falha }> {
  if (!ehUuid(alvoId)) return { ok: false, motivo: "nao_encontrado" };
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const corpo = { body: { alvo_tipo: alvoTipo, alvo_id: alvoId }, signal: prazo() };
    const aceite = regra === VERSAO_DA_REGRA_DO_BLOQUEIO ? { regra_do_bloqueio: VERSAO_DA_REGRA_DO_BLOQUEIO } : null;
    let { data, error, response } = desfazer
      ? await api.POST("/rpc/desbloquear", corpo)
      : await api.POST("/rpc/bloquear", { ...corpo, body: { ...corpo.body, ...aceite } });
    // Servidor sem o parâmetro: o aceite não pode impedir o bloqueio.
    if (!desfazer && aceite && response.status === 404 && (error as { code?: string } | undefined)?.code === "PGRST202") {
      ({ data, error, response } = await api.POST("/rpc/bloquear", { ...corpo, signal: prazo() }));
    }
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
