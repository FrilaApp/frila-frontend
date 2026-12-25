/** O estado local compartilhado dos avisos (IndexedDB + Web Locks). O navegador decide; o servidor só obedece. */
import type { Plataforma } from "./plataforma";

export type EstadoDosAvisos = "sem_config" | "sem_suporte" | "embutido" | "iphone_sem_instalar" | "negado" | "desligado" | "ligado";

export type EstadoLocalDosAvisos = {
  ligado: boolean;
  geracao: number;
  marca: string | null;
  pendencia: "desligar" | null;
  remocaoPendente: string | null;
  legadoInicializado?: true;
};

export const BANCO_AVISOS = "frila-avisos";
export const LOJA_AVISOS = "estado";
export const CHAVE_AVISOS = "atual";

export const ESTADO_LOCAL_INICIAL: EstadoLocalDosAvisos = {
  ligado: false,
  geracao: 0,
  marca: null,
  pendencia: null,
  remocaoPendente: null,
};

export function estadoDosAvisos(entrada: {
  temConfig: boolean;
  suporta: boolean;
  plataforma: Plataforma;
  permissao: NotificationPermission;
  registrado: boolean;
  pendencia?: "desligar" | null;
}): EstadoDosAvisos {
  if (!entrada.temConfig) return "sem_config";
  if (entrada.plataforma === "embutido") return "embutido";
  // No iPhone, o navegador só ganha push depois de instalado: fora disso, a API nem existe.
  if (entrada.plataforma === "iphone") return "iphone_sem_instalar";
  if (!entrada.suporta) return "sem_suporte";
  if (entrada.permissao === "denied") return "negado";
  if (entrada.pendencia === "desligar") return "ligado";
  return entrada.permissao === "granted" && entrada.registrado ? "ligado" : "desligado";
}

export function navegadorSuportaPush(): boolean {
  return (
    "serviceWorker" in navigator &&
    "PushManager" in window &&
    "Notification" in window &&
    "locks" in navigator &&
    typeof indexedDB !== "undefined"
  );
}

function novaMarca(): string {
  return crypto.randomUUID();
}

async function abrirBanco(): Promise<IDBDatabase> {
  return new Promise((resolver, rejeitar) => {
    const pedido = indexedDB.open(BANCO_AVISOS, 1);
    pedido.onupgradeneeded = () => {
      const banco = pedido.result;
      if (!banco.objectStoreNames.contains(LOJA_AVISOS)) banco.createObjectStore(LOJA_AVISOS);
    };
    pedido.onsuccess = () => resolver(pedido.result);
    pedido.onerror = () => rejeitar(pedido.error ?? new Error("idb"));
  });
}

async function lerCru(): Promise<EstadoLocalDosAvisos | null> {
  const banco = await abrirBanco();
  try {
    return await new Promise((resolver, rejeitar) => {
      const req = banco.transaction(LOJA_AVISOS, "readonly").objectStore(LOJA_AVISOS).get(CHAVE_AVISOS);
      req.onsuccess = () => resolver((req.result as EstadoLocalDosAvisos | undefined) ?? null);
      req.onerror = () => rejeitar(req.error ?? new Error("idb-get"));
    });
  } finally {
    banco.close();
  }
}

async function gravarEstado(estado: EstadoLocalDosAvisos): Promise<void> {
  const banco = await abrirBanco();
  try {
    await new Promise<void>((resolver, rejeitar) => {
      const tx = banco.transaction(LOJA_AVISOS, "readwrite");
      tx.objectStore(LOJA_AVISOS).put(estado, CHAVE_AVISOS);
      tx.oncomplete = () => resolver();
      tx.onerror = () => rejeitar(tx.error ?? new Error("idb-put"));
    });
  } finally {
    banco.close();
  }
}

/** Trava curta entre abas só para leitura e gravação local (nenhuma espera de rede dentro dela). */
export async function comTrava<T>(acao: () => Promise<T>): Promise<T> {
  return (await navigator.locks.request(BANCO_AVISOS, () => acao())) as T;
}

export function lerEstadoLocal(): Promise<EstadoLocalDosAvisos> {
  if (!navegadorSuportaPush()) return Promise.resolve({ ...ESTADO_LOCAL_INICIAL });
  return comTrava(async () => (await lerCru()) ?? { ...ESTADO_LOCAL_INICIAL });
}

export async function registroDoSw(): Promise<ServiceWorkerRegistration | undefined> {
  if (!("serviceWorker" in navigator)) return undefined;
  return (await navigator.serviceWorker.getRegistration?.("/app/")) ?? (await navigator.serviceWorker.getRegistration?.());
}

export async function assinaturaDoPush(): Promise<PushSubscription | null> {
  const registro = await registroDoSw();
  return (await registro?.pushManager?.getSubscription?.()) ?? null;
}

export async function fecharNotificacoesDoFrila(): Promise<void> {
  try {
    const registro = await registroDoSw();
    const abertas = (await registro?.getNotifications?.()) ?? [];
    for (const aviso of abertas) aviso.close();
  } catch {
    // Seguir o desligamento mesmo se o navegador não listar notificações.
  }
}

export function iniciarGeracaoParaLigar(): Promise<{ geracao: number; marca: string } | null> {
  return comTrava(async () => {
    const atual = (await lerCru()) ?? { ...ESTADO_LOCAL_INICIAL };
    if (atual.pendencia === "desligar") return null;
    const marca = novaMarca();
    const geracao = atual.geracao + 1;
    await gravarEstado({ ...atual, ligado: false, geracao, marca });
    return { geracao, marca };
  });
}

export function prepararRenovacao(): Promise<{ geracao: number; marca: string } | null> {
  return comTrava(async () => {
    const atual = await lerCru();
    if (!atual || !atual.ligado || atual.pendencia === "desligar" || atual.geracao <= 0) return null;
    const marca = atual.marca ?? novaMarca();
    if (!atual.marca) await gravarEstado({ ...atual, marca });
    return { geracao: atual.geracao, marca };
  });
}

export function geracaoAindaValida(geracao: number, exigirLigado = false): Promise<boolean> {
  return comTrava(async () => {
    const atual = await lerCru();
    return Boolean(atual && atual.geracao === geracao && (!exigirLigado || atual.ligado));
  });
}

export function confirmarLigado(geracao: number, marca: string): Promise<EstadoLocalDosAvisos | null> {
  return comTrava(async () => {
    const atual = (await lerCru()) ?? { ...ESTADO_LOCAL_INICIAL };
    if (atual.geracao !== geracao) return null;
    const proximo: EstadoLocalDosAvisos = { ...atual, ligado: true, marca, pendencia: null };
    await gravarEstado(proximo);
    return proximo;
  });
}

export function iniciarDesligar(remocaoLegada = false): Promise<{ geracao: number; remocao: string | null }> {
  return comTrava(async () => {
    const atual = (await lerCru()) ?? { ...ESTADO_LOCAL_INICIAL };
    const remocao = atual.marca ?? atual.remocaoPendente ?? (remocaoLegada ? "legado" : null);
    const proximo: EstadoLocalDosAvisos = {
      ...atual,
      ligado: false,
      geracao: atual.geracao + 1,
      marca: null,
      pendencia: "desligar",
      remocaoPendente: remocao,
    };
    await gravarEstado(proximo);
    return { geracao: proximo.geracao, remocao };
  });
}

/** Captura a assinatura antes de cancelar e confere que nenhuma assinatura ficou ativa no navegador. */
export async function cancelarAssinaturaLocal(): Promise<boolean> {
  await fecharNotificacoesDoFrila();
  try {
    const capturada = await assinaturaDoPush();
    if (capturada) {
      const cancelou = await capturada.unsubscribe();
      if (!cancelou) return false;
    }
    return (await assinaturaDoPush()) === null;
  } catch {
    return false;
  }
}

export function concluirPendenciaDesligar(geracao: number): Promise<EstadoLocalDosAvisos | null> {
  return comTrava(async () => {
    const atual = await lerCru();
    if (!atual || atual.geracao !== geracao || atual.pendencia !== "desligar") return null;
    const proximo: EstadoLocalDosAvisos = { ...atual, ligado: false, pendencia: null };
    await gravarEstado(proximo);
    return proximo;
  });
}

export function concluirRemocaoLocal(marca: string): Promise<EstadoLocalDosAvisos | null> {
  return comTrava(async () => {
    const atual = await lerCru();
    if (!atual || atual.remocaoPendente !== marca) return atual;
    const proximo: EstadoLocalDosAvisos = { ...atual, remocaoPendente: null };
    await gravarEstado(proximo);
    return proximo;
  });
}

export function marcarRemocaoTardia(marca: string): Promise<EstadoLocalDosAvisos | null> {
  return comTrava(async () => {
    const atual = await lerCru();
    if (!atual || atual.marca === marca) return atual;
    const proximo: EstadoLocalDosAvisos = { ...atual, remocaoPendente: marca };
    await gravarEstado(proximo);
    return proximo;
  });
}

export function avisarAbas(): void {
  if (typeof BroadcastChannel !== "function") return;
  try {
    const canal = new BroadcastChannel(BANCO_AVISOS);
    canal.postMessage("mudou");
    canal.close();
  } catch {
    // Sem suporte ao canal entre abas; cada aba relê ao ganhar foco.
  }
}

/** Acerta o estado local ao entrar, sair ou migrar de conta que tinha cookie legado sem marca local. */
export async function acertarAvisosNaEntrada(entrada: {
  soltar?: string;
  trocarConta?: string;
  migrarLegado?: boolean;
}): Promise<EstadoLocalDosAvisos | null> {
  if (!navegadorSuportaPush()) return null;

  if (entrada.soltar || entrada.trocarConta) {
    const alvo = entrada.trocarConta ?? entrada.soltar ?? "";
    const geracaoParaCancelar = await comTrava(async () => {
      const atual = await lerCru();
      if (!atual) {
        if (!entrada.trocarConta) return null;
        const limpo: EstadoLocalDosAvisos = { ...ESTADO_LOCAL_INICIAL, geracao: 1, pendencia: "desligar" };
        await gravarEstado(limpo);
        return limpo.geracao;
      }
      const mesmaMarca = alvo === "legado" ? !atual.marca : atual.marca === alvo;
      if (!mesmaMarca && !atual.ligado && atual.pendencia !== "desligar" && !entrada.trocarConta) return null;
      if (atual.marca && !mesmaMarca && entrada.soltar) return null;
      const proximo: EstadoLocalDosAvisos = {
        ...atual,
        ligado: false,
        geracao: atual.geracao + 1,
        marca: null,
        pendencia: "desligar",
        remocaoPendente: null,
      };
      await gravarEstado(proximo);
      return proximo.geracao;
    });
    if (geracaoParaCancelar !== null && (await cancelarAssinaturaLocal())) {
      await concluirPendenciaDesligar(geracaoParaCancelar);
      avisarAbas();
    }
    if (entrada.trocarConta && typeof fetch === "function") {
      void fetch("/app/avisos", {
        method: "POST",
        body: new URLSearchParams({ intencao: "soltar_conta", marca: entrada.trocarConta }),
      }).catch(() => {});
    }
    return (await comTrava(lerCru)) ?? { ...ESTADO_LOCAL_INICIAL };
  }

  if (entrada.migrarLegado && Notification.permission === "granted") {
    const temAssinatura = (await assinaturaDoPush()) !== null;
    if (!temAssinatura) return (await comTrava(lerCru)) ?? { ...ESTADO_LOCAL_INICIAL };
    return comTrava(async () => {
      const cru = await lerCru();
      if (cru !== null) return cru;
      const migrado: EstadoLocalDosAvisos = {
        ligado: true,
        geracao: 1,
        marca: null,
        pendencia: null,
        remocaoPendente: null,
        legadoInicializado: true,
      };
      await gravarEstado(migrado);
      return migrado;
    });
  }

  return (await comTrava(lerCru)) ?? { ...ESTADO_LOCAL_INICIAL };
}
