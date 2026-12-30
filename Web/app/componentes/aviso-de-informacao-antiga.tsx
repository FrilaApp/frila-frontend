import { useSyncExternalStore } from "react";
import { Link, useLocation } from "react-router";

import { assinarInformacaoAntiga, informacaoAntigaDesde } from "../pwa/se-atualiza";
import { textos } from "../textos/pt-BR";

const hora = new Intl.DateTimeFormat("pt-BR", { timeZone: "America/Sao_Paulo", hour: "2-digit", minute: "2-digit" });

/** Depois de uma leitura automática que não veio inteira: de quando é o que está na tela. Embaixo, sem empurrar nada. */
export function AvisoDeInformacaoAntiga() {
  const desde = useSyncExternalStore(assinarInformacaoAntiga, informacaoAntigaDesde, () => undefined);
  const { pathname, search } = useLocation();
  // A região fica sempre na página, para o leitor de tela anunciar o texto quando ele chega.
  return (
    <div role="status">
      {desde === undefined ? null : (
        <p className="fixed inset-x-0 bottom-0 z-10 border-t border-borda bg-superficie p-3 text-center text-sm font-semibold">
          {textos.pwa.informacaoAntiga}
          {desde === null ? null : ` ${textos.pwa.informacaoDas.replace("{hora}", hora.format(desde))}`}{" "}
          <Link to={{ pathname, search }} reloadDocument className="inline-flex min-h-11 items-center underline underline-offset-4">
            {textos.pwa.recarregar}
          </Link>
        </p>
      )}
    </div>
  );
}
