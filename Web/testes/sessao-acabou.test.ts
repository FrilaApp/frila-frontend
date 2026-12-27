/** Sair numa aba e enviar algo na outra: a entrada diz que a sessão acabou e que o envio não foi feito. Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";

import { action as agirNaConta } from "../app/rotas/conta/dados";
import { loader as voltaDaApple } from "../app/rotas/conta/apple-exclusao";
import Entrar, { loader as carregarEntrada } from "../app/rotas/entrar";
import { exigirSessao } from "../app/servidor/guarda";
import { middlewareDeSessao } from "../app/servidor/middleware-de-sessao";
import { resolverSessao } from "../app/servidor/sessao";
import { textos } from "../app/textos/pt-BR";

vi.mock("cloudflare:workers", () => ({ env: { WEB_LIGADA: "1", APPLE_SERVICES_ID: "br.com.frila.web.teste" } }));
vi.mock("../app/servidor/sessao", async (original) => ({ ...(await original<typeof import("../app/servidor/sessao")>()), resolverSessao: vi.fn() }));
const rede = vi.fn();
beforeEach(() => {
  vi.mocked(resolverSessao).mockResolvedValue({ sessao: null, cookies: [], auth: "sem_cookie" });
  rede.mockReset();
  vi.stubGlobal("fetch", rede);
});

/** Passa pelo middleware de verdade, sem cookie de sessão, e diz para onde a rota mandou. */
async function destino(rota: (args: never) => unknown, caminho: string, dados?: Record<string, string>) {
  const request = new Request(`https://frilabr.com/app${caminho}`, dados ? { method: "POST", body: new URLSearchParams(dados) } : {});
  const args = { request, context: new RouterContextProvider(), params: {}, url: new URL(request.url) } as never;
  const resposta = (await middlewareDeSessao(args, async () => {
    try {
      return (await rota(args)) as Response;
    } catch (jogado) {
      return jogado as Response;
    }
  })) as Response;
  return resposta.headers.get("Location");
}
const qualquerRota = ({ context }: { context: RouterContextProvider }) => exigirSessao(context);

async function entrada(endereco: string, actionData?: unknown) {
  const request = new Request(`https://frilabr.com/app${endereco}`);
  const loaderData = await carregarEntrada({ request, context: new RouterContextProvider(), params: {}, url: new URL(request.url) } as never);
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Entrar as never, { loaderData, actionData } as never) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return html;
}
const t = textos.entrar.sessaoAcabou;

it("envio sem sessão vai para a entrada com o motivo; abrir uma página, sem ele", async () => {
  expect(await destino(qualquerRota as never, "/turnos/1", { intencao: "a_caminho" })).toBe("/entrar?sessao=envio");
  expect(await destino(qualquerRota as never, "/turnos/1")).toBe("/entrar");
});

it("excluir a conta sem sessão: nada sai para o servidor, e a entrada não nega uma exclusão que pode já ter acontecido", async () => {
  expect(await destino(agirNaConta as never, "/conta", { ciente: "sim" })).toBe("/entrar?sessao=exclusao");
  expect(rede).not.toHaveBeenCalled();
  expect(await entrada("/entrar?sessao=exclusao")).toMatch(new RegExp(`role="status"[^>]*>${t.exclusao}`));
  // Outra aba, ou o mesmo envio repetido, chega sem sessão porque a conta acabou de ser excluída: nada pode negar.
  expect(t.exclusao).not.toMatch(/nada foi|não foi/i);
  expect(t.exclusao).toBe("Sua sessão acabou. Se você pediu para excluir a conta, ela pode já ter sido excluída. Entre de novo para conferir.");
});

it("a volta da Apple sem sessão não fala em exclusão: a primeira volta pode ter excluído", async () => {
  expect(await destino(voltaDaApple as never, "/conta/apple-exclusao?code=x&state=y")).not.toContain("sessao=");
});

it("sair de todos os dispositivos sem sessão não fala em exclusão", async () => {
  expect(await destino(agirNaConta as never, "/conta", { intencao: "revogar_dispositivos" })).toBe("/entrar?sessao=envio");
});

it("o aviso só aparece com um valor conhecido, e some quando a pessoa tenta entrar", async () => {
  expect(await entrada("/entrar?sessao=envio")).toContain(t.envio);
  for (const endereco of ["/entrar", "/entrar?sessao=toString", "/entrar?sessao=x"]) expect(await entrada(endereco)).not.toContain('role="status"');
  expect(await entrada("/entrar?sessao=envio", { passo: "email", email: "", erro: "senha_invalida" })).not.toContain(t.envio);
});

it("com o Auth fora do ar a sessão não acabou: a entrada fala da dificuldade", async () => {
  vi.mocked(resolverSessao).mockResolvedValue({ sessao: null, cookies: [], auth: "indisponivel" });
  expect(await destino(qualquerRota as never, "/turnos/1", { intencao: "a_caminho" })).toBe("/entrar?sessao=sem_resposta");
  expect(await destino(agirNaConta as never, "/conta", { intencao: "revogar_dispositivos" })).toBe("/entrar?sessao=sem_resposta");
  expect(await destino(qualquerRota as never, "/turnos/1")).toBe("/entrar");
  expect(t.sem_resposta).not.toMatch(/sessão/);
  expect(await entrada("/entrar?sessao=sem_resposta")).toContain(t.sem_resposta);
});

it("excluir a conta com o Auth fora do ar: a entrada não diz que o envio não foi feito", async () => {
  // O envio repetido chega assim depois de uma exclusão cuja resposta se perdeu.
  vi.mocked(resolverSessao).mockResolvedValue({ sessao: null, cookies: [], auth: "indisponivel" });
  expect(await destino(agirNaConta as never, "/conta", { ciente: "sim" })).toBe("/entrar?sessao=exclusao_sem_resposta");
  expect(rede).not.toHaveBeenCalled();
  const pagina = await entrada("/entrar?sessao=exclusao_sem_resposta");
  expect(pagina).toContain("O Frila está com dificuldade agora, e não deu para confirmar. Se você pediu para excluir a conta, ela pode já ter sido excluída. Espere um minuto e entre de novo para conferir.");
  expect(pagina).not.toMatch(/não foi feito/);
});

it("sessão recusada pelo Auth é sessão que acabou", async () => {
  vi.mocked(resolverSessao).mockResolvedValue({ sessao: null, cookies: [], auth: "recusou" });
  expect(await destino(qualquerRota as never, "/turnos/1", { intencao: "a_caminho" })).toBe("/entrar?sessao=envio");
});
