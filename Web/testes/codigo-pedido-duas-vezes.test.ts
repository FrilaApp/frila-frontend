/**
 * O navegador pode mandar o pedido do código duas vezes. O segundo cai no limite de 1 por minuto com o código já a
 * caminho: a tela segue para o passo do código. Respostas do Auth como no código-fonte dele; dados sintéticos.
 */
import { RouterContextProvider } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";

import { action } from "../app/rotas/criar-conta";
import { criarAuth } from "../app/servidor/auth";

const auth = vi.hoisted(() => ({ atual: null as unknown }));
vi.mock("../app/servidor/deste-ambiente", () => ({
  authDesteAmbiente: () => auth.atual,
  emailsDeDemonstracao: () => new Set<string>(),
  lerEsperaOtpDiretoDesteAmbiente: async () => 60,
}));

const limite = (msg: string, error_code = "over_email_send_rate_limit") => Response.json({ code: 429, error_code, msg }, { status: 429 });
const JA_ENVIADO = "For security purposes, you can only request this after 53 seconds.";
function authQueResponde(...respostas: Response[]) {
  auth.atual = criarAuth({ url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_teste" }, { fetch: async () => respostas.shift() ?? new Response(null, { status: 500 }) });
}
const enviar = (dados: Record<string, string> = {}) => {
  const url = "https://frilabr.com/app/criar-conta";
  const request = new Request(url, { method: "POST", body: new URLSearchParams({ email: "ana@frila.test", intencao: "pedir", ...dados }) });
  return action({ request, context: new RouterContextProvider(), params: {}, url: new URL(url) } as never);
};
beforeEach(() => void (auth.atual = null));

it("pedido repetido: segue para o código, sem erro, contando o tempo que falta para pedir outro", async () => {
  authQueResponde(Response.json({}), limite(JA_ENVIADO));
  expect(await enviar()).toEqual({ passo: "codigo", email: "ana@frila.test", reenviarEmSegundos: 60 });
  expect(await enviar()).toEqual({ passo: "codigo", email: "ana@frila.test", reenviarEmSegundos: 53 });
});

it("faltando menos de 1 segundo, a contagem não fica em zero", async () => {
  authQueResponde(limite("For security purposes, you can only request this after 0 seconds."));
  expect(await enviar()).toMatchObject({ passo: "codigo", reenviarEmSegundos: 1 });
});

it.each([
  ["limite geral de e-mails", limite("email rate limit exceeded")],
  ["limite de pedidos do endereço de rede", limite("Request rate limit reached", "over_request_rate_limit")],
  ["a mesma frase em outro limite", limite(JA_ENVIADO, "over_sms_send_rate_limit")],
  ["sem corpo", new Response(null, { status: 429 })],
])("%s: nada foi enviado para este e-mail, e a tela continua dizendo que há um limite", async (_caso, resposta) => {
  authQueResponde(resposta);
  expect(await enviar()).toEqual({ passo: "email", email: "ana@frila.test", erro: "limite" });
});

it("no botão de mandar outro código, o limite continua sendo dito: nenhum código novo saiu", async () => {
  authQueResponde(limite(JA_ENVIADO));
  expect(await enviar({ reenvio: "1" })).toMatchObject({ passo: "codigo", erro: "limite" });
});
