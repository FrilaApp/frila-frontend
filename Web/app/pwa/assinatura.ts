/**
 * Os avisos neste navegador. A verdade é a assinatura (`PushSubscription`). O servidor diz de quem ela é, com três respostas:
 * é desta conta, não é, ou não sei. Só o "não é" tira uma assinatura que já existia; "não sei" nunca tira e nunca vira
 * "ligado" nem "desligado". O que a própria operação criou, ela desfaz; Desligar e Sair são pedido da pessoa e tiram sempre.
 * Tudo passa por uma trava única entre as abas, e só se cancela a assinatura lida dentro da vez.
 * Ao abrir a web logada e ao entrar, o registro de quem já ligou é renovado (`manter`), sem pedir permissão.
 */
import type { ConfigDoPush } from "../servidor/push";
import { navegadorSuportaPush } from "./avisos";

export type Situacao = "ligado" | "desligado" | "duvida" | "outra_conta";
export const CANAL_DOS_AVISOS = "frila-avisos";
const ENDERECO = "/app/avisos/registro";
const ESPERA_DO_SAIR_MS = 2000;

/** De quem é este navegador, para o servidor. `marca`: a conta na sessão. Sem resposta, é "não sei". */
type Leitura = { dono: "desta" | "nao" | "nao_sei"; marca?: string };

const naVez = async <T>(fazer: () => Promise<T>, opcoes: LockOptions = {}): Promise<T> => await navigator.locks.request(CANAL_DOS_AVISOS, opcoes, fazer);
/**
 * Quem ligou os avisos neste navegador, sem dizer quem é: um sorteio feito aqui e o resumo dele com a marca da conta.
 * Serve só para reconhecer a mesma conta quando ela voltar e refazer o registro dela. Sobrevive ao Sair; sai no Desligar
 * e na exclusão da conta. Sem armazenamento, só se renova a assinatura que existir.
 */
const CHAVE_DE_QUEM_LIGOU = "frila-avisos-de";
type QuemLigou = { sorteio: string; resumo: string };

async function resumir(sorteio: string, marca: string): Promise<string> {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(`${sorteio}|${marca}`));
  return Array.from(new Uint8Array(bytes), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

function lerQuemLigou(): QuemLigou | null {
  try {
    const lido = JSON.parse(localStorage.getItem(CHAVE_DE_QUEM_LIGOU) ?? "null") as Partial<QuemLigou> | null;
    return typeof lido?.sorteio === "string" && typeof lido.resumo === "string" ? { sorteio: lido.sorteio, resumo: lido.resumo } : null;
  } catch {
    return null;
  }
}

async function guardarQuemLigou(marca: string): Promise<void> {
  try {
    const sorteio = crypto.randomUUID();
    localStorage.setItem(CHAVE_DE_QUEM_LIGOU, JSON.stringify({ sorteio, resumo: await resumir(sorteio, marca) }));
  } catch {
    // Navegador sem armazenamento: nada a guardar.
  }
}

export function esquecerQuemLigou(): void {
  try {
    localStorage.removeItem(CHAVE_DE_QUEM_LIGOU);
  } catch {
    // Navegador sem armazenamento: nada a apagar.
  }
}

const registroDoSw = () => navigator.serviceWorker.getRegistration("/app/");
const lerAssinatura = async () => (await (await registroDoSw())?.pushManager.getSubscription()) ?? null;

function avisarAsAbas() {
  const canal = new BroadcastChannel(CANAL_DOS_AVISOS);
  canal.postMessage("mudou");
  canal.close();
}

/** Cancela e fecha os avisos à vista. `false`: o navegador não cancelou. */
async function cancelar(assinatura: PushSubscription | null): Promise<boolean> {
  await assinatura?.unsubscribe().catch(() => false);
  for (const aviso of (await (await registroDoSw())?.getNotifications().catch(() => [])) ?? []) aviso.close();
  const sobrou = await lerAssinatura();
  // Só quando mudou: avisar uma falha faria as abas tentarem cancelar uma à outra sem fim.
  if (assinatura && !sobrou) avisarAsAbas();
  return !sobrou;
}

/** `null`: o servidor não respondeu. Com `campos`, é um envio. */
async function perguntar<Resposta>(campos?: Record<string, string>): Promise<Resposta | null> {
  try {
    const envio = campos ? { method: "POST", body: new URLSearchParams(campos), keepalive: true } : undefined;
    return (await (await fetch(ENDERECO, envio)).json()) as Resposta;
  } catch {
    return null;
  }
}

/** Leva o token ao servidor. `marca`: a conta da tela, conferida de novo antes do envio, porque o token pode demorar. */
async function registrar(config: ConfigDoPush, intencao: "registrar" | "conferir", marca: string): Promise<Situacao> {
  try {
    const { tirarToken } = await import("./token-do-push");
    const token = await tirarToken(config);
    const leitura = await perguntar<Leitura>();
    if (!leitura || leitura.dono === "nao_sei") return "duvida";
    if (leitura.marca !== marca) return "outra_conta";
    const estado = (await perguntar<{ estado: Situacao }>({ intencao, marca, token_fcm: token }))?.estado ?? "duvida";
    if (estado === "ligado") await guardarQuemLigou(marca);
    return estado;
  } catch {
    return "duvida";
  }
}

export const ligar = (config: ConfigDoPush, marca: string) =>
  naVez(async (): Promise<Situacao> => {
    const jaHavia = await lerAssinatura();
    const estado = await registrar(config, "registrar", marca);
    if (estado === "ligado") {
      avisarAsAbas();
      return estado;
    }
    // A que já existia só sai se o servidor disser que não é de quem está na sessão; a criada agora, este toque desfaz.
    if (jaHavia && (await perguntar<Leitura>())?.dono !== "nao") return estado;
    const saiu = await cancelar(await lerAssinatura());
    return estado === "outra_conta" ? estado : saiu ? "desligado" : "duvida";
  });

/**
 * Ao abrir a web logada e ao entrar: o registro deste navegador é renovado, porque o servidor só avisa aparelho com sessão
 * aberta. Nunca pede permissão, e nada nasce para quem não ligou aqui: renova a assinatura que já é da conta, ou refaz a da
 * conta que ligou e saiu.
 */
export const manter = async (): Promise<void> => {
  if (!navegadorSuportaPush() || Notification.permission !== "granted") return;
  await naVez(async () => {
    const havia = await lerAssinatura();
    const guardado = lerQuemLigou();
    if (!havia && !guardado) return;
    const leitura = await perguntar<Leitura & { config?: ConfigDoPush }>();
    if (!leitura?.marca || leitura.dono === "nao_sei" || !leitura.config) return;
    const deOutra = havia !== null && leitura.dono === "nao";
    if (deOutra && !(await cancelar(havia))) return;
    const ligouAqui = guardado !== null && (await resumir(guardado.sorteio, leitura.marca)) === guardado.resumo;
    if (!ligouAqui && !(havia && !deOutra)) return;
    if ((await registrar(leitura.config, "registrar", leitura.marca)) === "ligado") return avisarAsAbas();
    // A que nasceu agora e não ficou registrada não fica no navegador.
    if (!havia || deOutra) await cancelar(await lerAssinatura());
  });
};

/** A releitura que espera a vez: foco atrás de foco não empilha consultas. */
let releitura: Promise<Situacao> | null = null;

/** O que há de verdade. Com `conferir`, só lê: uma em curso e no máximo uma esperando. */
export const conferir = (config: ConfigDoPush, intencao: "registrar" | "conferir", marca: string): Promise<Situacao> => {
  if (intencao === "conferir" && releitura) return releitura;
  const pedida = naVez(async (): Promise<Situacao> => {
    if (intencao === "conferir") releitura = null;
    const assinatura = await lerAssinatura();
    if (!assinatura) return "desligado";
    const leitura = await perguntar<Leitura>();
    if (!leitura || leitura.dono === "nao_sei") return "duvida";
    const saiu = leitura.dono === "nao" && (await cancelar(assinatura));
    if (leitura.marca !== marca) return "outra_conta";
    if (leitura.dono === "nao") return saiu ? "desligado" : "duvida";
    return Notification.permission === "granted" ? registrar(config, intencao, marca) : "duvida";
  });
  if (intencao === "conferir") releitura = pedida;
  return pedida;
};

/** `duvida`: o navegador não cancelou. O servidor é avisado depois, e a resposta dele não muda a tela. */
export const desligar = (marca: string) =>
  naVez(async (): Promise<Situacao> => {
    // Primeiro a escolha: mesmo que o resto falhe, nada religa sozinho.
    esquecerQuemLigou();
    if (!(await cancelar(await lerAssinatura()))) return "duvida";
    void perguntar({ intencao: "desligar", marca });
    return "desligado";
  });

let limpezaNaFila = false;

/** Tira a assinatura que o servidor diz não ser de quem está na sessão (ou não há ninguém). Uma esperando a vez, no máximo. */
export async function limpar(): Promise<void> {
  if (!navegadorSuportaPush() || limpezaNaFila) return;
  limpezaNaFila = true;
  await naVez(async () => {
    limpezaNaFila = false;
    const assinatura = await lerAssinatura();
    if (assinatura && (await perguntar<Leitura>())?.dono === "nao") await cancelar(assinatura);
  });
}

/**
 * A parte do Sair que é do navegador. `true`: conferido que não há assinatura. Trava demorada não segura o Sair: ele vai
 * com `false`, e a tela de Entrar limpa depois.
 */
export async function limparAoSair(): Promise<boolean> {
  // Sem service worker ou push, não há como existir assinatura.
  if (!("serviceWorker" in navigator && "PushManager" in window)) return true;
  const limpeza =
    "locks" in navigator
      ? naVez(async () => cancelar(await lerAssinatura()), { signal: AbortSignal.timeout(ESPERA_DO_SAIR_MS) })
      : lerAssinatura().then((assinatura) => !assinatura);
  return Promise.race([limpeza.catch(() => false), new Promise<boolean>((ok) => setTimeout(ok, ESPERA_DO_SAIR_MS, false))]);
}
