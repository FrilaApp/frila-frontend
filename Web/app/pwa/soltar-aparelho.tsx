import { useEffect } from "react";
import { useFetcher } from "react-router";

/**
 * Cancela a assinatura de push deste navegador: sem ela, nenhum aviso chega, seja de que conta for. Não usa o Firebase:
 * fora da tela /avisos, o apagar dele procura um service worker que o Frila não tem, e falha. `true`: nada mais chega.
 */
export async function cancelarAssinatura(): Promise<boolean> {
  if (!("serviceWorker" in navigator)) return true;
  const registro = await navigator.serviceWorker.getRegistration();
  const assinatura = await registro?.pushManager?.getSubscription();
  return assinatura ? assinatura.unsubscribe() : true;
}

/** Depois de um Sair em que o servidor não achou o aparelho na conta. Não mostra nada; se não der, o registro local fica. */
export function SoltarAparelho() {
  const { submit } = useFetcher();
  useEffect(() => {
    cancelarAssinatura()
      .then((cancelou) => (cancelou ? submit(null, { method: "post", action: "/sair?aparelho=solto", defaultShouldRevalidate: false }) : undefined))
      .catch(() => {});
  }, []);
  return null;
}
