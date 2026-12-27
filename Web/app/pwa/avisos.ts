/** O que a tela /avisos mostra, decidido pelo navegador. Se um aviso mostra o conteúdo, quem decide é o servidor (sw.js). */
import type { Plataforma } from "./plataforma";

export type EstadoDosAvisos = "sem_config" | "sem_suporte" | "embutido" | "iphone_sem_instalar" | "negado" | "pronto";

export function estadoDosAvisos(entrada: {
  temConfig: boolean;
  suporta: boolean;
  plataforma: Plataforma;
  permissao: NotificationPermission;
}): EstadoDosAvisos {
  if (!entrada.temConfig) return "sem_config";
  if (entrada.plataforma === "embutido") return "embutido";
  // No iPhone, o navegador só ganha push depois de instalado: fora disso, a API nem existe.
  if (entrada.plataforma === "iphone") return "iphone_sem_instalar";
  if (!entrada.suporta) return "sem_suporte";
  // `pronto`: quem diz se estão ligados é a assinatura, com o servidor (assinatura.ts).
  return entrada.permissao === "denied" ? "negado" : "pronto";
}

/** O que o Sair manda quando este navegador conferiu que não ficou com assinatura. */
export const CAMPO_SEM_ASSINATURA = "sem_assinatura";

export function navegadorSuportaPush(): boolean {
  // Sem a trava entre abas (Web Locks), uma desfaria o que a outra fez.
  return "serviceWorker" in navigator && "locks" in navigator && "PushManager" in window && "Notification" in window;
}
