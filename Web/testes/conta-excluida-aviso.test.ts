/** Depois de excluir a conta, a entrada diz que ela foi excluída, uma vez só e só a quem excluiu. Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { expect, it, vi } from "vitest";

import Entrar, { loader } from "../app/rotas/entrar";
import { cabecalhosDaContaExcluida, criarFuncoesDoUsuario, excluirConta } from "../app/servidor/conta/dados";
import { textos } from "../app/textos/pt-BR";

vi.mock("cloudflare:workers", () => ({ env: { WEB_LIGADA: "1" } }));
const t = textos.entrar.contaExcluida;
const pedido = (cookie = "", endereco = "/entrar") => new Request(`https://frilabr.com/app${endereco}`, { headers: { Cookie: cookie } });

/** O que o navegador guarda das respostas da exclusão, na ordem em que chegam. */
const guardado = (...respostas: Array<number | undefined>) => {
  const potes = new Map<string, string>();
  for (const turnos of respostas) {
    for (const linha of cabecalhosDaContaExcluida(pedido(), turnos).getSetCookie().filter((cookie) => cookie.includes("frila-excluida"))) {
      expect(linha).toMatch(/^__Host-frila-excluida(-turnos)?=\d+; Path=\/; Max-Age=120; HttpOnly; SameSite=Lax; Secure$/);
      const [nome = "", valor = ""] = (linha.split(";")[0] ?? "").split("=");
      potes.set(nome, valor);
    }
  }
  return [...potes].map((par) => par.join("=")).join("; ");
};

async function entrada(request: Request, actionData?: unknown) {
  const resposta = (await loader({ request, context: new RouterContextProvider(), params: {}, url: new URL(request.url) } as never)) as { data?: unknown; init?: ResponseInit };
  const loaderData = resposta.init ? resposta.data : resposta;
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Entrar as never, { loaderData, actionData } as never) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return { html, grava: new Headers(resposta.init?.headers).get("Set-Cookie") };
}

it("diz que a conta foi excluída, quantos turnos caíram e o que fica; o aviso é lido uma vez", async () => {
  const { html, grava } = await entrada(pedido(guardado(3)));
  expect(html).toContain(t.titulo);
  expect(html).toContain(`Turnos cancelados: 3. ${t.corpo}`);
  // Os dois saem: quem excluir outra conta depois não pode ler a contagem desta.
  expect(grava).toMatch(/__Host-frila-excluida=; [^,]*Max-Age=0/);
  expect(grava).toMatch(/__Host-frila-excluida-turnos=; [^,]*Max-Age=0/);
  expect((await entrada(pedido(guardado(3)), { passo: "email", email: "", erro: "senha_invalida" })).html).not.toContain(t.titulo);
});

it("sem turno cancelado, ou sem o servidor dizer, não mostra número", async () => {
  for (const turnos of [0, undefined]) {
    const { html } = await entrada(pedido(guardado(turnos)));
    expect(html).toContain(t.corpo);
    expect(html).not.toContain("Turnos cancelados");
  }
});

it("envio duplo: a segunda resposta diz zero e não apaga a contagem da primeira", async () => {
  for (const respostas of [[3, 0], [3, undefined], [0, 3]]) {
    expect((await entrada(pedido(guardado(...respostas)))).html).toContain("Turnos cancelados: 3.");
  }
});

it("um link não consegue dizer que a conta foi excluída, nem um cookie torto", async () => {
  for (const request of [pedido("", "/entrar?excluida=3&sessao=excluida"), pedido("__Host-frila-excluida=<b>"), pedido("frila-excluida=3"), pedido("__Host-frila-excluida-turnos=3"), pedido("__Host-frila-excluida=")]) {
    const { html, grava } = await entrada(request);
    expect(html).not.toContain(t.titulo);
    expect(grava).toBeNull();
  }
});

it("o número vem da resposta do servidor", async () => {
  const com = (corpo: unknown) => excluirConta(criarFuncoesDoUsuario({ url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_teste" }, "token", { fetch: async () => Response.json(corpo, { status: 202 }) }));
  expect(await com({ turnos_cancelados: 2 })).toEqual({ ok: true, turnosCancelados: 2 });
  expect(await com({ turnos_cancelados: 0 })).toEqual({ ok: true });
});
