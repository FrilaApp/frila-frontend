import { redirectDocument } from "react-router";

import { BASE } from "./porteiro";

/**
 * Volta ao início com um recado no endereço (`sair=falhou`). Três cuidados, um por armadilha:
 * - `/app/?…`, com a barra: a rota exata do Worker compara o endereço inteiro, e com parâmetro só `app/*` casa
 *   (`wrangler.jsonc`, env de produção). `/app?…` e `/app.data?…` não chegam ao Worker.
 * - A página é carregada inteira (`redirectDocument`): o início não é pedido por `.data`.
 * - Endereço completo: relativo, o React Router tira o `/app` no pedido de dados, e a carga inteira iria à raiz do site.
 *   Com um redirecionamento para "/?…", além disso, o navegador punha o `/app` duas vezes ("/app/app?…").
 */
export const voltarAoInicio = (request: Request, recado: string) => redirectDocument(new URL(`${BASE}/?${recado}`, request.url).toString());
