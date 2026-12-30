// A confirmação de retirada vale para as regiões que a tela mostra: pela rota, com o roteador e um servidor de mentira
// cujo catálogo muda entre um envio e outro. Dados sintéticos.
import { act, createElement } from "react";
import { createMemoryRouter, RouterContextProvider, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import Regioes, { action as salvar, loader as carregar } from "../app/rotas/profissional/regioes";
import { criarJanela, FormDoDom, No } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const catalogo = [
  { id: 1, numero: "I", nome: "Plano Piloto" },
  { id: 2, numero: "II", nome: "Gama" },
  { id: 3, numero: "III", nome: "Taguatinga" },
];
let foraDaLista: number[];
/** O servidor de mentira não responde na hora: a tela só aparece depois, como numa máquina lenta. */
const demora = () => new Promise<object>((pronto) => setTimeout(() => pronto({}), 20));
beforeEach(() => {
  foraDaLista = [];
  api.GET.mockReset().mockImplementation(async (caminho: string) => ({ ...(await demora()), data: caminho === "/regiao_administrativa" ? catalogo.filter(({ id }) => !foraDaLista.includes(id)) : { funcoes: [], regioes: [catalogo[0], catalogo[1]], atende_todo_df: false, servicos: [] }, response: new Response() }));
  api.POST.mockReset().mockResolvedValue({ data: {}, response: new Response() });
});
afterEach(() => vi.unstubAllGlobals());

const argumentos = (request: Request) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "sintetico", usuarioId: "u1", email: "p@example.com", visitante: null });
  return { request, context, params: {}, url: new URL(request.url), matches: [] } as never;
};

type Campo = No & { name?: string; checked?: boolean; value?: string };

async function abrirPagina() {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/perfil/regioes", () => {});
  Object.assign(documento, { oninput: null });
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  const Tela = () => createElement(Regioes as never, { loaderData: useLoaderData(), actionData: useActionData() });
  const router = createMemoryRouter(
    [{ path: "/perfil/regioes", loader: ({ request }) => carregar(argumentos(new Request(`https://frilabr.com/app/perfil/regioes${new URL(request.url).search}`))), action: ({ request }) => salvar(argumentos(request)), Component: Tela, HydrateFallback: () => null }],
    { initialEntries: ["/perfil/regioes"] },
  );
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router })));
  // Um `act` por volta: o React só aplica o que chegou quando o `act` termina, e esperar dentro dele travaria.
  for (let volta = 0; volta < 500 && corpo.todos("FORM").length === 0; volta += 1) await act(async () => void (await new Promise((pronto) => setTimeout(pronto, 10))));
  expect(corpo.todos("FORM")).toHaveLength(1);

  const campos = (nome: string) => corpo.todos("INPUT").filter((no) => (no.getAttribute("name") ?? (no as Campo).name) === nome) as Campo[];
  const enviar = async () => {
    const dados = new FormDoDom(corpo.todos("FORM")[0]);
    await act(async () => router.navigate("/perfil/regioes", { formMethod: "post", formData: dados }));
  };
  const fechar = async () => {
    await act(async () => raiz.unmount());
    router.dispose();
  };
  return { corpo, campos, enviar, fechar };
}

const caixa = (tela: { campos: (nome: string) => Campo[] }) => tela.campos("tirar_indisponiveis")[0] as Campo;

describe("regiões: a caixa da confirmação", () => {
  it("volta desmarcada quando as regiões fora da lista passam a ser outras", async () => {
    foraDaLista = [1];
    const tela = await abrirPagina();
    expect(tela.corpo.textContent).toContain("Plano Piloto: não disponível mais");
    caixa(tela).checked = true;
    foraDaLista = [2];
    // A segunda saiu da lista e ainda está marcada no formulário: a pessoa a desmarca.
    for (const campo of tela.campos("regioes")) if (String(campo.value) === "2") campo.checked = false;
    await tela.enviar();
    expect(tela.corpo.textContent).toContain("Gama: não disponível mais");
    expect(Boolean(caixa(tela).checked)).toBe(false);
    expect(api.POST).not.toHaveBeenCalled();
    await tela.fechar();
  });
});
