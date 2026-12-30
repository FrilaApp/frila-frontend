import { startTransition, StrictMode } from "react";
import { hydrateRoot } from "react-dom/client";
import { HydratedRouter } from "react-router/dom";

import { prepararContaDaAba } from "./pwa/conta-da-aba";

// O padrão do React Router, mais a conta da aba: os campos que o servidor escreveu saem antes de o React conferir a página.
prepararContaDaAba(window, document);

startTransition(() => {
  hydrateRoot(
    document,
    <StrictMode>
      <HydratedRouter />
    </StrictMode>,
  );
});
