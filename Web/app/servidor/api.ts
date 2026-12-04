import createClient from "openapi-fetch";

import type { paths } from "../contrato/tipos.gerado";
import type { AmbienteDoSupabase } from "./ambiente";

// Compatibilidade local até o espelho 0.2.123: o cadastro deixa de enviar telefone.
// Mantém o restante da operação gerada, sem alterar o contrato versionado.
type OperacaoDeCadastro = paths["/rpc/criar_conta"]["post"];
type CorpoDeCadastro = OperacaoDeCadastro["requestBody"]["content"]["application/json"];
type Caminhos = Omit<paths, "/rpc/criar_conta"> & {
  "/rpc/criar_conta": Omit<paths["/rpc/criar_conta"], "post"> & {
    post: Omit<OperacaoDeCadastro, "requestBody"> & {
      requestBody: { content: { "application/json": Omit<CorpoDeCadastro, "telefone"> } };
    };
  };
};

/**
 * Cliente tipado pelo contrato para a API REST do Supabase (tabelas e RPCs).
 * Só roda no servidor. Sem token de usuário, vale só para o que o contrato abre com a chave publicável.
 */
export function criarApi(ambiente: AmbienteDoSupabase, opcoes: { token?: string; fetch?: typeof fetch } = {}) {
  return createClient<Caminhos>({
    baseUrl: `${ambiente.url}/rest/v1`,
    headers: {
      apikey: ambiente.chavePublicavel,
      Authorization: `Bearer ${opcoes.token ?? ambiente.chavePublicavel}`,
    },
    fetch: opcoes.fetch,
  });
}

export type Api = ReturnType<typeof criarApi>;
