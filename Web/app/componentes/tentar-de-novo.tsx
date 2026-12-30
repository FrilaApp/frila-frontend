import { Link, useLocation } from "react-router";

import { textos } from "../textos/pt-BR";

/** Lê a tela de novo no servidor. É um link comum: funciona sem JavaScript. */
export function TentarDeNovo() {
  const local = useLocation();
  return (
    <Link to={`${local.pathname}${local.search}`} reloadDocument className="inline-flex min-h-11 items-center self-start font-semibold underline underline-offset-4">
      {textos.pwa.semConexao.tentarDeNovo}
    </Link>
  );
}

/** Uma leitura de que a tela depende falhou: diz o que não foi conferido e oferece ler de novo. */
export function NaoDeuParaConferir({ frase }: { frase: string }) {
  return (
    <div className="flex flex-col gap-1">
      <p role="alert" className="font-semibold">
        {frase}
      </p>
      <TentarDeNovo />
    </div>
  );
}
