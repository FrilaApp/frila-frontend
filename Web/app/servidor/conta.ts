import type { components } from "../contrato/tipos.gerado";
import type { Api } from "./api";

/** O servidor manda `telefone: ""` só pelos apps já instalados; a web não lê o campo e aceita ausente, nulo ou vazio. */
export type Usuario = Omit<components["schemas"]["Usuario"], "telefone"> & { telefone?: string | null };
export type Perfil = Usuario["perfil"];

export type LeituraDaConta =
  | { estado: "ok"; nome: string; perfil: Perfil; termosVersao: string | null; faltaDocumento?: boolean }
  /** Há sessão, mas a pessoa ainda não criou a conta no produto (o 404 do contrato). */
  | { estado: "sem_conta" }
  | { estado: "indisponivel" };

const PRAZO_MS = 5000;
const prazo = () => AbortSignal.timeout(PRAZO_MS);

export async function lerMinhaConta(api: Api | null): Promise<LeituraDaConta> {
  if (!api) return { estado: "indisponivel" };
  try {
    const { data, response } = await api.GET("/rpc/minha_conta", { signal: prazo() });
    if (data) return { estado: "ok", nome: data.nome, perfil: data.perfil, termosVersao: data.termos_versao ?? null, ...(typeof data.falta_documento === "boolean" ? { faltaDocumento: data.falta_documento } : {}) };
    return { estado: response.status === 404 ? "sem_conta" : "indisponivel" };
  } catch {
    return { estado: "indisponivel" };
  }
}

export const CAMPOS_DO_CADASTRO = ["perfil", "nome", "nascimento", "termos_versao", "documento"] as const;
export type CampoDoCadastro = (typeof CAMPOS_DO_CADASTRO)[number];

export type DadosDoCadastro = { perfil: Perfil; nome: string; nascimento: string; termos_versao: string; documento?: string; plataforma?: "web"; versao_app?: string };

export type ResultadoDoCadastro =
  | { ok: true }
  /** O servidor recusou um campo: faltou (`obrigatorio`) ou não serve (`invalido`). */
  | { ok: false; motivo: "campo"; campo: CampoDoCadastro; tipo: "obrigatorio" | "invalido" }
  | { ok: false; motivo: "menor_de_idade" | "documento_ja_em_uso" | "documento_invalido" | "ja_existe" | "sem_sessao" | "indisponivel" };

/** Cria a conta. Toda regra (maioridade, nome, versão dos termos) é do servidor: aqui só se traduz a recusa. */
export async function criarConta(api: Api | null, dados: DadosDoCadastro): Promise<ResultadoDoCadastro> {
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, error, response } = await api.POST("/rpc/criar_conta", { body: dados, signal: prazo() });
    if (data) return { ok: true };
    if (response.status === 401) return { ok: false, motivo: "sem_sessao" };
    if (response.status === 409) return { ok: false, motivo: error?.code === "documento_ja_em_uso" ? "documento_ja_em_uso" : "ja_existe" };
    if (response.status === 422 && error) {
      if (error.code === "documento_invalido") return { ok: false, motivo: "documento_invalido" };
      if (error.code === "menor_de_idade") return { ok: false, motivo: "menor_de_idade" };
      const campo = CAMPOS_DO_CADASTRO.find((nome) => nome === error.details);
      if (campo && (error.code === "campo_obrigatorio" || error.code === "campo_invalido")) {
        return { ok: false, motivo: "campo", campo, tipo: error.code === "campo_obrigatorio" ? "obrigatorio" : "invalido" };
      }
    }
    return { ok: false, motivo: "indisponivel" };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

/** Registra o aceite da versão dos Termos que a tela mostrou. O instante é do servidor. */
export async function aceitarTermos(api: Api | null, versao: string): Promise<{ ok: boolean }> {
  if (!api) return { ok: false };
  try {
    const { data } = await api.POST("/rpc/aceitar_termos", { body: { termos_versao: versao }, signal: prazo() });
    return { ok: Boolean(data) };
  } catch {
    return { ok: false };
  }
}

export async function informarDocumento(
  api: Api | null,
  documento: string,
): Promise<
  | { ok: true }
  | {
      ok: false;
      motivo:
        | "documento_invalido"
        | "documento_ja_em_uso"
        | "documento_ja_informado"
        | "perfil_incompativel"
        | "nao_encontrado"
        | "sem_sessao"
        | "conta_suspensa"
        | "limite_excedido"
        | "indisponivel";
    }
> {
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, error, response } = await api.POST("/rpc/informar_documento", { body: { documento }, signal: prazo() });
    if (data && data.falta_documento === false) return { ok: true };
    if (response.status === 401) return { ok: false, motivo: "sem_sessao" };
    if (response.status === 403 && error?.details === "conta_suspensa") return { ok: false, motivo: "conta_suspensa" };
    if (response.status === 404) return { ok: false, motivo: "nao_encontrado" };
    if (response.status === 409 && (error?.code === "documento_ja_em_uso" || error?.code === "documento_ja_informado")) return { ok: false, motivo: error.code };
    if (response.status === 422 && (error?.code === "documento_invalido" || error?.code === "perfil_incompativel")) return { ok: false, motivo: error.code };
    if (response.status === 429) return { ok: false, motivo: "limite_excedido" };
    return { ok: false, motivo: "indisponivel" };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}
