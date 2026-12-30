import { useLocation } from "react-router";

import { fraseDaConta } from "../conta-da-tela";
import { contaDaTela as t } from "../textos/conta-da-tela";

/** Acima das telas que gravam na conta sem dizer qual. Vem no HTML do servidor: vale sem JavaScript, no voltar e no recarregar. */
export function ContaDaTelaQueGrava({ email }: { email: string | undefined }) {
  const frase = fraseDaConta(useLocation().pathname);
  if (!email || !frase) return null;
  return (
    <header className="border-b border-borda bg-superficie px-4 py-2 text-center">
      <p>
        {t[frase]} <strong className="wrap-anywhere">{email}</strong>
      </p>
    </header>
  );
}
