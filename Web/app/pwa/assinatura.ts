/**
 * Os avisos neste navegador. A verdade é a assinatura (`PushSubscription`): sem ela, desligados; com ela, ligados só depois
 * de o servidor confirmar o registro para esta conta. Tudo o que mexe nela passa por uma trava única entre as abas, e só se
 * cancela a assinatura lida dentro da vez.
 */
import type { ConfigDoPush } from "../servidor/push";
import { navegadorSuportaPush } from "./avisos";

export type Situacao = "ligado" | "desligado" | "duvida" | "sem_sessao";
export const CANAL_DOS_AVISOS = "frila-avisos";
const ENDERECO = "/app/avisos/registro";
const ESPERA_DO_SAIR_MS = 2000;

type Dono = { sessao: "sim" | "nao" | "nao_sei"; meu?: boolean };

const naVez = async <T>(fazer: () => Promise<T>, opcoes: LockOptions = {}): Promise<T> => await navigator.locks.request(CANAL_DOS_AVISOS, opcoes, fazer);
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

/** Tira o token da assinatura (criando-a, se não houver) e leva ao servidor. */
async function registrar(config: ConfigDoPush, intencao: "registrar" | "conferir"): Promise<Situacao | null> {
  try {
    const { tirarToken } = await import("./token-do-push");
    return (await perguntar<{ estado: Situacao }>({ intencao, token_fcm: await tirarToken(config) }))?.estado ?? null;
  } catch {
    return null;
  }
}

export const ligar = (config: ConfigDoPush) =>
  naVez(async (): Promise<Situacao> => {
    const estado = await registrar(config, "registrar");
    if (estado === "ligado") {
      avisarAsAbas();
      return estado;
    }
    const saiu = await cancelar(await lerAssinatura());
    return estado === "sem_sessao" ? estado : saiu ? "desligado" : "duvida";
  });

/** O que há de verdade. Assinatura que não é desta conta é cancelada. `null`: o servidor não respondeu. */
export const conferir = (config: ConfigDoPush, intencao: "registrar" | "conferir") =>
  naVez(async (): Promise<Situacao | null> => {
    const assinatura = await lerAssinatura();
    if (!assinatura) return "desligado";
    const dono = await perguntar<Dono>();
    if (!dono || dono.sessao === "nao_sei") return null;
    if (dono.sessao === "nao") return "sem_sessao";
    if (!dono.meu) return (await cancelar(assinatura)) ? "desligado" : "duvida";
    return Notification.permission === "granted" ? registrar(config, intencao) : "duvida";
  });

/** `null`: o navegador não cancelou. O servidor é avisado depois, e a resposta dele não muda a tela. */
export const desligar = () =>
  naVez(async (): Promise<"desligado" | null> => {
    if (!(await cancelar(await lerAssinatura()))) return null;
    void perguntar({ intencao: "desligar" });
    return "desligado";
  });

/** Na tela de Entrar, cancela o que sobrou sem sessão; na web aberta com sessão, o que é de outra conta. */
export async function limpar(quando: "entrar" | "abrir"): Promise<void> {
  if (!navegadorSuportaPush()) return;
  await naVez(async () => {
    const assinatura = await lerAssinatura();
    if (!assinatura) return;
    const dono = await perguntar<Dono>();
    if (quando === "entrar" ? dono?.sessao === "nao" : dono?.sessao === "sim" && !dono.meu) await cancelar(assinatura);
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
