import { useEffect } from "react";
import { useFetcher } from "react-router";

import { cancelarAssinatura } from "./avisos";

/** Depois de um Sair em que o servidor não achou o aparelho na conta. Não mostra nada; se não der, o registro local fica. */
export function SoltarAparelho({ marca }: { marca: string }) {
  const { submit } = useFetcher();
  useEffect(() => {
    cancelarAssinatura()
      .then((cancelou) => (cancelou ? submit({ marca }, { method: "post", action: "/sair?aparelho=solto", defaultShouldRevalidate: false }) : undefined))
      .catch(() => {});
  }, [marca]);
  return null;
}
