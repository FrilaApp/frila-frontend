/**
 * Só nega o que tem resposta do servidor. Fica sem ela, e só então vira dúvida (`componentes/envio-em-duvida.tsx`), o
 * envio que estourou o prazo, perdeu a conexão, voltou 5xx sem código ou deu certo sem corpo. Resposta com código é
 * recusa, mesmo que a tela não conheça o código; e pedido que nem chegou a sair também não é dúvida.
 */
import type { Api } from "./api";

export function semConclusao(response: Response, data: unknown, error: unknown): boolean {
  if (response.ok) return data === undefined || data === null;
  return response.status >= 500 && !(error as { code?: unknown } | null | undefined)?.code;
}

type Envio = (...pedido: never[]) => Promise<{ data?: unknown; error?: unknown; response: Response }>;

/**
 * Acompanha os `POST` de uma ação: `api` é o cliente a usar nela, e `comDuvida` marca a resposta quando o último envio
 * ficou sem conclusão. Sem envio nenhum, nunca marca.
 */
export function acompanharEnvio<Cliente extends Pick<Api, "POST"> | null>(api: Cliente) {
  let pendente = false;
  // Só é chamado por quem recebeu o cliente: sem cliente, `api` abaixo é nulo e ninguém envia.
  const original = api?.POST as unknown as Envio;
  const enviar = async (...pedido: never[]) => {
    // Vale já na saída: o `POST` que lança (prazo, conexão) fica sem conclusão.
    pendente = true;
    const resposta = await original(...pedido);
    pendente = semConclusao(resposta.response, resposta.data, resposta.error);
    return resposta;
  };
  return {
    api: (api && { ...api, POST: enviar }) as Cliente,
    semResposta: () => pendente,
    comDuvida: <Resposta extends object>(resposta: Resposta): Resposta & { duvida?: true } => (pendente ? { ...resposta, duvida: true } : resposta),
  };
}
