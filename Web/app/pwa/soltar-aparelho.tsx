import { useEffect } from "react";
import { useFetcher } from "react-router";

import { cancelarAssinatura } from "./avisos";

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
