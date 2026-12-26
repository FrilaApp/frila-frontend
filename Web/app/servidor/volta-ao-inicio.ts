import { redirect } from "react-router";

import { BASE } from "./porteiro";

/**
 * Volta ao início com um recado no endereço (`sair=falhou`). O endereço vai completo de propósito: com
 * um redirecionamento para "/?…", o React Router 8.5 responde ao pedido de dados com o `/app` já posto (a função que o tira não
 * reconhece o `?` logo depois), o navegador o põe de novo, e a pessoa cai em "/app/app?…", "Página não encontrada".
 */
export const voltarAoInicio = (request: Request, recado: string) => redirect(new URL(`${BASE}?${recado}`, request.url).toString());
