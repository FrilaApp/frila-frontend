/** Recuperar senha dá uma resposta só, qualquer que seja o e-mail. Dados sintéticos. */
import { RouterContextProvider } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { action } from "../app/rotas/recuperar-senha";
import { criarAuth } from "../app/servidor/auth";

const mundo = vi.hoisted(() => ({ auth: null as unknown, emSegundoPlano: [] as Promise<unknown>[] }));
vi.mock("cloudflare:workers", () => ({ waitUntil: (promessa: Promise<unknown>) => void mundo.emSegundoPlano.push(promessa), env: {} }));
vi.mock("../app/servidor/deste-ambiente", () => ({
  authDesteAmbiente: () => mundo.auth,
  emailsDeDemonstracao: () => new Set<string>(),
  lerEsperaOtpDiretoDesteAmbiente: async () => 60,
}));

type Caso = { status: number; corpo?: object; demora: number };
const erro = (status: number, error_code: string, msg: string, demora: number): Caso => ({ status, corpo: { code: status, error_code, msg }, demora });
const REFERENCIA = erro(422, "otp_disabled", "Signups not allowed for otp", 120);
const CASOS: Record<string, Caso> = {
  "caso A": { status: 200, corpo: {}, demora: 900 },
  "caso B": { status: 200, corpo: {}, demora: 6000 },
  "caso C": erro(429, "over_email_send_rate_limit", "For security purposes, you can only request this after 53 seconds.", 80),
  "caso D": erro(429, "over_email_send_rate_limit", "email rate limit exceeded", 300),
  "caso E": erro(500, "unexpected_failure", "Error sending magic link email", 1400),
};

/** A resposta da tela, com o Auth respondendo como no caso. */
async function pedir(caso: Caso | "rede fora", reenvio = false) {
  let terminou = false;
  mundo.auth = criarAuth(
    { url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_teste" },
    {
      fetch: async () => {
        if (caso === "rede fora") throw new TypeError("fetch failed");
        await new Promise((seguir) => setTimeout(seguir, caso.demora));
        terminou = true;
        return Response.json(caso.corpo ?? null, { status: caso.status });
      },
    },
  );
  const url = "https://frilabr.com/app/recuperar-senha";
  const request = new Request(url, { method: "POST", body: new URLSearchParams({ email: "ana@frila.test", intencao: "pedir", ...(reenvio ? { reenvio: "1" } : {}) }) });
  const comeco = Date.now();
  let demorou = -1;
  const resposta = action({ request, context: new RouterContextProvider(), params: {}, url: new URL(url) } as never).then((passo) => {
    demorou = Date.now() - comeco;
    return passo;
  });
  await vi.advanceTimersByTimeAsync(10_000);
  return { passo: await resposta, demorou, terminou };
}

beforeEach(() => {
  mundo.emSegundoPlano = [];
  vi.useFakeTimers();
});
afterEach(() => void vi.useRealTimers());

it.each(Object.entries(CASOS))("%s: a mesma resposta, ao pedir e ao reenviar", async (_nome, caso) => {
  for (const reenvio of [false, true]) {
    const a = await pedir(REFERENCIA, reenvio);
    const b = await pedir(caso, reenvio);
    expect(b.passo).toEqual(a.passo);
    expect(b.demorou).toBe(a.demorou);
    expect(a.passo).toMatchObject({ passo: "codigo" });
    expect(a.passo).not.toHaveProperty("erro");
  }
});

it("a resposta não espera o envio, e o envio não é cortado por ela", async () => {
  const { demorou, terminou } = await pedir({ status: 200, corpo: {}, demora: 6000 });
  expect(demorou).toBeLessThan(3000);
  expect(terminou).toBe(true);
  expect(mundo.emSegundoPlano).toHaveLength(1);
});

it.each([
  ["rede fora", "rede fora" as const, "indisponivel"],
  ["servidor fora", { status: 503, demora: 50 }, "indisponivel"],
  ["limite sem código do Auth", { status: 429, demora: 50 }, "limite"],
  ["limite com corpo que não é do Auth", { status: 429, corpo: { message: "Too many requests" }, demora: 50 }, "limite"],
  ["muitos pedidos do mesmo endereço de rede", erro(429, "over_request_rate_limit", "Request rate limit reached", 50), "limite"],
])("%s: vale para qualquer e-mail, então a tela diz", async (_caso, caso, motivo) => {
  const { passo, demorou } = await pedir(caso);
  expect(passo).toEqual({ passo: "email", email: "ana@frila.test", erro: motivo });
  expect(demorou).toBe((await pedir(REFERENCIA)).demorou);
});
