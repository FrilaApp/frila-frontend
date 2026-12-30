/**
 * A foto de perfil do próprio profissional (contrato 0.2.54, RN37 e RN46; modelo: FotoDePerfilViewModel do iPhone).
 * Envio pela v2: solicitar_upload_midia_v2 → PUT do JPEG na upload_url, com o upload_token no cabeçalho
 * X-Upload-Token (nunca na URL, que o Supabase grava no log) → confirmar_upload_midia. Tudo sai do Worker: a
 * upload_url, o upload_token e o link de leitura nunca vão ao navegador nem a log.
 */
import type { components } from "../../contrato/tipos.gerado";
import { BYTES_MAXIMOS, conferirJpeg, type ProblemaDoJpeg } from "../../foto/jpeg";
import type { AmbienteDoSupabase } from "../ambiente";
import type { Api } from "../api";
import { baixarMiniatura, lerAteOLimite, linkDaFuncao } from "../contratante/foto-do-perfil";
import { type ChavesDoIp, criarApiDoUsuario, type OrigemDaSaida, restDoUsuario } from "../saida-rest";
import { semConclusao } from "../sem-resposta";

export type Midia = components["schemas"]["Midia"];
/** O corpo do formulário é o JPEG mais as bordas do multipart. */
export const LIMITE_DO_PEDIDO = BYTES_MAXIMOS + 64 * 1024;

export type ClienteDaFoto = {
  ambiente: AmbienteDoSupabase;
  api: Api;
  rest: ReturnType<typeof restDoUsuario>;
  /** Para o que sai sem o token da sessão: o PUT do envio e a leitura da miniatura. */
  buscar: typeof fetch;
};

export function clienteDaFoto(ambiente: AmbienteDoSupabase, sessao: OrigemDaSaida, opcoes: { chaves?: ChavesDoIp; fetch?: typeof fetch } = {}): ClienteDaFoto {
  const chaves = opcoes.chaves ?? {};
  const buscar: typeof fetch = opcoes.fetch ?? ((entrada, inicio) => fetch(entrada, inicio));
  return {
    ambiente,
    api: criarApiDoUsuario(ambiente, sessao, { chaves, fetch: buscar }),
    rest: restDoUsuario(ambiente, sessao, { chaves, fetch: buscar }),
    buscar,
  };
}

/** As fotos do próprio profissional que ainda existem, da mais nova para a mais antiga (as da casa ficam de fora). */
export function minhasFotos(midias: unknown): Midia[] {
  if (!Array.isArray(midias)) return [];
  const quando = (midia: Midia) => Date.parse(midia.enviada_em ?? "") || 0;
  return (midias as Midia[])
    .filter((m) => m.tipo === "foto_perfil" && !m.estabelecimento_id && m.estado !== "removida")
    .reverse()
    .sort((a, b) => quando(b) - quando(a));
}

export type RecusaDaFoto = "conta_suspensa" | "sem_sessao" | "indisponivel";

function recusaComum(status: number, detalhes: unknown): RecusaDaFoto {
  if (status === 401) return "sem_sessao";
  return status === 403 && detalhes === "conta_suspensa" ? "conta_suspensa" : "indisponivel";
}

export type FotoAtual = {
  estado: "ok";
  /** A mídia mais recente; é o estado dela que a tela explica. */
  /** `novaAnalise`: a foto que a tela mostra com o botão. Volta no formulário só para comparar. */
  midia: { estado: Midia["estado"]; motivo: Midia["motivo_recusa"]; novaAnalise?: string } | null;
  /** Há uma foto aprovada valendo (pode ser anterior à que está em análise). */
  publicada: boolean;
  /** A miniatura da aprovada como `data:`. */
  foto: string | null;
  /** As fotos que existiam quando a tela foi lida. Voltam no "Remover", só para comparar. */
  mostradas: string[];
};
export type LeituraDaFoto = FotoAtual | { estado: RecusaDaFoto };

/** Quem diz se ainda cabe é o servidor (0.2.54): uma vez por foto, e só enquanto o arquivo existe. Sem o campo, não cabe. */
function cabeNovaAnalise(midia: Midia): boolean {
  return (midia.estado === "recusada" || midia.estado === "nao_publicada") && midia.pode_pedir_nova_analise === true;
}

export async function lerFoto(cliente: ClienteDaFoto): Promise<LeituraDaFoto> {
  try {
    // Por POST: é só assim que a aprovada vem com o link de leitura (0.2.82), que o openapi-fetch não tipa.
    const resposta = await cliente.rest("/rpc/minhas_midias", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: "{}",
      signal: AbortSignal.timeout(5000),
    });
    const corpo: unknown = await resposta.json();
    if (!resposta.ok) return { estado: recusaComum(resposta.status, (corpo as { details?: unknown } | null)?.details) };
    const fotos = minhasFotos(corpo);
    const [atual] = fotos;
    const aprovada = fotos.find((m) => m.estado === "aprovada");
    return {
      estado: "ok",
      midia: atual ? { estado: atual.estado, motivo: atual.motivo_recusa ?? null, ...(cabeNovaAnalise(atual) ? { novaAnalise: atual.id } : {}) } : null,
      publicada: Boolean(aprovada),
      mostradas: fotos.map(({ id }) => id),
      foto: aprovada?.url ? await baixarMiniatura(cliente.ambiente, aprovada.url, cliente.buscar) : null,
    };
  } catch {
    return { estado: "indisponivel" };
  }
}

/** Há alguma foto para remover? Por GET: não cunha link de leitura. Qualquer falha vale "não". */
export async function temFoto(api: Api | null): Promise<boolean> {
  if (!api) return false;
  try {
    const { data } = await api.GET("/rpc/minhas_midias", { signal: AbortSignal.timeout(5000) });
    return minhasFotos(data).length > 0;
  } catch {
    return false;
  }
}

export type FalhaNoEnvio = ProblemaDoJpeg | "nao_gravada" | "recusada_pelo_servidor" | "recurso_desligado" | RecusaDaFoto;
/** `semResposta`: a confirmação saiu e ficou sem conclusão. Antes dela, nada é gravado, e a falha é certa. */
export type Envio = { ok: true } | { ok: false; motivo: FalhaNoEnvio; semResposta?: true };

function recusaDoEnvio(status: number, erro: { code?: string; details?: unknown } | undefined): FalhaNoEnvio {
  if (status === 403 && erro?.details === "recurso_desligado") return "recurso_desligado";
  if (status === 422 && (erro?.code === "midia_invalida" || erro?.code === "evidencia_incompleta")) return "recusada_pelo_servidor";
  return recusaComum(status, erro?.details);
}

/** A mídia que ficou sem arquivo sai do caminho. Se isto falhar também, a pessoa ainda pode remover pela tela. */
async function desfazer(api: Api, midiaId: string): Promise<void> {
  try {
    await api.POST("/rpc/remover_midia", { body: { midia_id: midiaId }, signal: AbortSignal.timeout(5000) });
  } catch {
    // Nada a fazer: o erro que interessa à pessoa é o do envio.
  }
}

export async function enviarFoto(cliente: ClienteDaFoto, jpeg: Uint8Array<ArrayBuffer>): Promise<Envio> {
  const problema = conferirJpeg(jpeg);
  if (problema) return { ok: false, motivo: problema };
  let midiaId: string | null = null;
  let confirmando = false;
  const falhar = async (motivo: FalhaNoEnvio, semResposta?: true): Promise<Envio> => {
    if (midiaId) await desfazer(cliente.api, midiaId);
    return { ok: false, motivo, ...(semResposta ? { semResposta } : {}) };
  };
  try {
    const pedido = await cliente.api.POST("/rpc/solicitar_upload_midia_v2", {
      body: { tipo: "foto_perfil", mime: "image/jpeg", bytes: jpeg.length },
      signal: AbortSignal.timeout(8000),
    });
    if (!pedido.data) return { ok: false, motivo: recusaDoEnvio(pedido.response.status, pedido.error) };
    midiaId = pedido.data.midia_id;
    const destino = linkDaFuncao(cliente.ambiente, pedido.data.upload_url, "enviar-midia");
    // URL com token na query é a da v1: não sai, porque o token iria para o log do Supabase.
    if (!destino || destino.searchParams.has("token")) return await falhar("nao_gravada");
    // Sem o token da sessão: quem autoriza é o token de envio. Redirecionamento não é seguido.
    const gravado = await cliente.buscar(destino, {
      method: "PUT",
      headers: { "Content-Type": "image/jpeg", "X-Upload-Token": pedido.data.upload_token },
      body: jpeg,
      redirect: "manual",
      signal: AbortSignal.timeout(20_000),
    });
    await gravado.body?.cancel();
    if (!gravado.ok) return await falhar("nao_gravada");
    confirmando = true;
    const feito = await cliente.api.POST("/rpc/confirmar_upload_midia", { body: { midia_id: midiaId }, signal: AbortSignal.timeout(8000) });
    if (!feito.data) return await falhar(recusaDoEnvio(feito.response.status, feito.error), semConclusao(feito.response, feito.data, feito.error) ? true : undefined);
    return { ok: true };
  } catch {
    return await (confirmando ? falhar("indisponivel", true) : falhar("nao_gravada"));
  }
}

/**
 * Remove as fotos do profissional que a tela mostrou: a publicada e a que ainda está em análise. A que chegou depois,
 * de outro aparelho, fica. `mostradas` vem do navegador e só serve para comparar: o identificador que vai ao servidor é o
 * da leitura. Vazio (tela de antes desta versão): todas, como ela dizia. Funciona com o recurso desligado.
 */
export async function removerFotos(cliente: ClienteDaFoto, mostradas: readonly string[] = []): Promise<{ ok: true } | { ok: false; motivo: RecusaDaFoto }> {
  try {
    const lidas = await cliente.api.GET("/rpc/minhas_midias", { signal: AbortSignal.timeout(5000) });
    if (!lidas.data) return { ok: false, motivo: recusaComum(lidas.response.status, lidas.error?.details) };
    for (const midia of minhasFotos(lidas.data).filter(({ id }) => mostradas.length === 0 || mostradas.includes(id))) {
      const { data, error, response } = await cliente.api.POST("/rpc/remover_midia", { body: { midia_id: midia.id }, signal: AbortSignal.timeout(8000) });
      if (!data && response.status !== 404) return { ok: false, motivo: recusaComum(response.status, error?.details) };
    }
    return { ok: true };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

export type NovaAnalise = { ok: true } | { ok: false; motivo: "mudou" | "nao_cabe" | "recurso_desligado" | RecusaDaFoto };

/**
 * Pede a nova análise da foto que a tela mostrou, e só se ela ainda for a mais recente de quem está na sessão: a aba antiga,
 * ou aberta antes de trocar de conta, não gasta o pedido de outra foto. O `mostrada` vem do navegador e só serve para
 * comparar; o identificador que vai ao servidor é o da leitura. Repetir o pedido não abre outra análise.
 */
export async function pedirNovaAnalise(cliente: ClienteDaFoto, mostrada: string): Promise<NovaAnalise> {
  try {
    const lidas = await cliente.api.GET("/rpc/minhas_midias", { signal: AbortSignal.timeout(5000) });
    if (!lidas.data) return { ok: false, motivo: recusaComum(lidas.response.status, lidas.error?.details) };
    const [atual] = minhasFotos(lidas.data);
    if (!atual || atual.id !== mostrada) return { ok: false, motivo: "mudou" };
    if (!cabeNovaAnalise(atual)) return { ok: false, motivo: "nao_cabe" };
    const { data, error, response } = await cliente.api.POST("/rpc/pedir_nova_analise_midia", { body: { midia_id: atual.id }, signal: AbortSignal.timeout(8000) });
    if (data) return { ok: true };
    // A operação não existe neste servidor: é falha dele, e não da foto.
    if (response.status === 404 && (error as { code?: string } | undefined)?.code === "PGRST202") return { ok: false, motivo: "indisponivel" };
    // 404 e 409: a foto saiu, ou o arquivo já foi apagado.
    if (response.status === 404 || response.status === 409) return { ok: false, motivo: "nao_cabe" };
    if (response.status === 403 && error?.details === "recurso_desligado") return { ok: false, motivo: "recurso_desligado" };
    return { ok: false, motivo: recusaComum(response.status, error?.details) };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

/** O formulário com a foto, sem deixar o Worker guardar um corpo maior que o permitido. */
export async function lerFormularioDaFoto(request: Request): Promise<FormData | "grande" | "ilegivel"> {
  if (Number(request.headers.get("Content-Length") ?? 0) > LIMITE_DO_PEDIDO) return "grande";
  try {
    const corpo = await lerAteOLimite(request, LIMITE_DO_PEDIDO);
    if (!corpo) return "grande";
    return await new Response(corpo, { headers: { "Content-Type": request.headers.get("Content-Type") ?? "" } }).formData();
  } catch {
    return "ilegivel";
  }
}
