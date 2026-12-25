/** O que a tela /avisos mostra, decidido pelo navegador. Se um aviso mostra o conteúdo, quem decide é o servidor (sw.js). */
import type { Plataforma } from "./plataforma";

export type EstadoDosAvisos = "sem_config" | "sem_suporte" | "embutido" | "iphone_sem_instalar" | "negado" | "desligado" | "ligado";

export function estadoDosAvisos(entrada: {
  temConfig: boolean;
  suporta: boolean;
  plataforma: Plataforma;
  permissao: NotificationPermission;
  registrado: boolean;
}): EstadoDosAvisos {
  if (!entrada.temConfig) return "sem_config";
  if (entrada.plataforma === "embutido") return "embutido";
  // No iPhone, o navegador só ganha push depois de instalado: fora disso, a API nem existe.
  if (entrada.plataforma === "iphone") return "iphone_sem_instalar";
  if (!entrada.suporta) return "sem_suporte";
  if (entrada.permissao === "denied") return "negado";
  return entrada.permissao === "granted" && entrada.registrado ? "ligado" : "desligado";
}

export function navegadorSuportaPush(): boolean {
  return "serviceWorker" in navigator && "PushManager" in window && "Notification" in window;
}

/**
 * Cancela a assinatura de push no service worker do Frila: sem ela, nenhum aviso chega, seja de que conta for. O apagar do
 * Firebase não serve sozinho: antes de tirar um token nesta página, ele procura o service worker padrão dele, que o Frila
 * não tem, e falha. `true`: nada mais chega.
 */
export async function cancelarAssinatura(): Promise<boolean> {
  if (!("serviceWorker" in navigator)) return true;
  const registro = await navigator.serviceWorker.getRegistration();
  const assinatura = await registro?.pushManager?.getSubscription();
  return assinatura ? assinatura.unsubscribe() : true;
}

/** Até quando um registro sem resposta ainda pode terminar no servidor (o limite dele é 8 s). Só a hora: nada da conta. */
const REGISTRO_ATE = "frila-registro-ate";
const LIMITE_DO_REGISTRO_MS = 10_000;

export function marcarRegistro(aCaminho: boolean): void {
  try {
    if (aCaminho) localStorage.setItem(REGISTRO_ATE, String(Date.now() + LIMITE_DO_REGISTRO_MS));
    else localStorage.removeItem(REGISTRO_ATE);
  } catch {
    // Sem armazenamento, vale só a espera desta página.
  }
}

/** Recarregar a página ou perder a rede corta a resposta do registro, não o registro: espera o tempo de ele terminar. */
export async function esperarRegistroSemResposta(): Promise<void> {
  let falta = 0;
  try {
    falta = Number(localStorage.getItem(REGISTRO_ATE)) - Date.now();
  } catch {
    return;
  }
  if (falta > 0) await new Promise((seguir) => setTimeout(seguir, Math.min(falta, LIMITE_DO_REGISTRO_MS)));
}
