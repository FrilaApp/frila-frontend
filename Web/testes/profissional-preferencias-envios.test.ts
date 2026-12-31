// Uma intenção vale para um envio: dois envios de verdade, pelo roteador, com o loader e a action da rota e um servidor
// de mentira que guarda o que recebe.
import { act, createElement } from "react";
import { createMemoryRouter, RouterContextProvider, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import Preferencias, { action as salvar, loader as carregar } from "../app/rotas/profissional/preferencias";
import { profissionalPreferencias } from "../app/textos/profissional-preferencias";
import { criarJanela, FormDoDom, No } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));
const t = profissionalPreferencias;

type Gravado = { aceita_chamadas: boolean; aceita_de_quem_ja_trabalhou: boolean; antecedencia_minima_h: number };
let gravado: Gravado;
let pedidos: Array<Record<string, unknown>>;
/** Como o próximo envio termina: gravado, recusado pela pausa, ou gravado com a resposta perdida no caminho. */
let fim: "ok" | "recusa_a_pausa" | "perde_a_resposta" | "504_depois_de_gravar" | "grava_e_o_telefone_desliga";

beforeEach(() => {
  gravado = { aceita_chamadas: false, aceita_de_quem_ja_trabalhou: true, antecedencia_minima_h: 6 };
  pedidos = [];
  fim = "ok";
  api.GET.mockReset().mockImplementation(async () => ({ data: { funcoes: [], reputacao: {}, regioes: [], atende_todo_df: true, cursos: [], idiomas: [], servicos: [], preferencia_chamadas: { ...gravado, aceita_de: "todos" } }, response: new Response() }));
  api.POST.mockReset().mockImplementation(async (_caminho: string, { body }: { body: Record<string, unknown> }) => {
    pedidos.push(body);
    if (fim === "recusa_a_pausa") return { error: { code: "campo_invalido", details: "pausado_ate" }, response: new Response(null, { status: 422 }) };
    const mudou = Object.fromEntries(Object.entries(body).filter(([campo]) => campo !== "versao_texto_busca" && campo !== "pausado_ate"));
    gravado = { ...gravado, ...(mudou as Partial<Gravado>) };
    if (fim === "perde_a_resposta") throw new Error("conexão");
    // Gravou, e antes da releitura o telefone voltou ao que era: a página lida é igual à de antes do envio.
    if (fim === "grava_e_o_telefone_desliga") gravado = { ...gravado, aceita_chamadas: false };
    // O intermediário desiste de esperar e responde com um corpo que tem código, depois de o banco já ter gravado.
    if (fim === "504_depois_de_gravar") return { error: { code: "PGRST003", message: "timeout" }, response: new Response(null, { status: 504 }) };
    return { data: { ...gravado, aceita_de: "todos" }, response: new Response() };
  });
});
afterEach(() => vi.unstubAllGlobals());

const argumentos = (request: Request) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "sintetico", usuarioId: "u1", email: "p@example.com", visitante: null });
  return { request, context, params: {}, url: new URL(request.url), matches: [] } as never;
};

/** Uma página aberta agora, com o que o servidor tem. */
async function abrirPagina() {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/preferencias", () => {});
  Object.assign(documento, { oninput: null });
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  const Tela = () => createElement(Preferencias as never, { loaderData: useLoaderData(), actionData: useActionData() });
  const router = createMemoryRouter(
    [{ path: "/preferencias", loader: ({ request }) => carregar(argumentos(new Request(`https://frilabr.com/app/preferencias${new URL(request.url).search}`))), action: ({ request }) => salvar(argumentos(request)), Component: Tela, HydrateFallback: () => null }],
    { initialEntries: ["/preferencias"] },
  );
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router })));
  // Um `act` por volta: o React só aplica o que chegou quando o `act` termina, e esperar dentro dele travaria.
  for (let volta = 0; volta < 500 && corpo.todos("FORM").length === 0; volta += 1) await act(async () => void (await new Promise((pronto) => setTimeout(pronto, 10))));
  expect(corpo.todos("FORM")).toHaveLength(1);

  type Campo = No & { name?: string; checked?: boolean; value?: string; disabled?: boolean };
  const campo = (nome: string) => corpo.todos("INPUT").find((no) => (no.getAttribute("name") ?? (no as Campo).name) === nome) as Campo;
  const botao = () => corpo.todos("BUTTON")[0] as Campo;
  /** Envia o formulário como está na tela; `antecedencia` é a escolha no seletor (sem ela, o que a tela mostrava). */
  const enviar = async (antecedencia?: string) => {
    const dados = new FormDoDom(corpo.todos("FORM")[0]);
    dados.append("antecedencia", antecedencia ?? String(campo("antecedencia_antes")?.value ?? "6"));
    await act(async () => router.navigate("/preferencias", { formMethod: "post", formData: dados }));
  };
  const fechar = async () => {
    await act(async () => raiz.unmount());
    router.dispose();
  };
  return { janela, corpo, campo, botao, enviar, fechar, desligado: () => Boolean(botao().disabled) || botao().hasAttribute("disabled") };
}

describe("preferências: a intenção vale para um envio", () => {
  it("erro na pausa, mudança no telefone e novo salvar: a chave marcada antes não vai de carona", async () => {
    const tela = await abrirPagina();
    tela.campo("aceita_chamadas").checked = true;
    tela.campo("pausar").checked = true;
    tela.campo("pausado_ate").value = "2020-01-01";
    fim = "recusa_a_pausa";
    await tela.enviar();
    expect(pedidos.at(-1)).toMatchObject({ aceita_chamadas: true });
    expect(tela.corpo.textContent).toContain(t.resultado.pausa_no_passado);
    const depoisDaRecusa = { texto: tela.corpo.textContent, marcada: tela.campo("aceita_chamadas").checked };
    // No telefone a pessoa liga e desliga: o gravado volta a ser o mesmo, e a aba não fica sabendo.
    fim = "ok";
    await tela.enviar("48");
    expect(pedidos.at(-1)).toEqual({ antecedencia_minima_h: 48 });
    expect(gravado.aceita_chamadas).toBe(false);
    expect(depoisDaRecusa.marcada).toBe(false);
    expect(depoisDaRecusa.texto).toContain(t.nadaFoiSalvo);
    await tela.fechar();
  });

  it("resposta perdida: não deixa salvar de novo, e a página lida de novo não religa", async () => {
    const tela = await abrirPagina();
    tela.campo("aceita_chamadas").checked = true;
    fim = "perde_a_resposta";
    await tela.enviar();
    expect(gravado.aceita_chamadas).toBe(true); // o servidor gravou; só a resposta se perdeu
    expect(tela.desligado()).toBe(true);
    expect(tela.corpo.textContent).not.toContain(t.nadaFoiSalvo);
    expect(tela.corpo.textContent).not.toContain(t.salvas);
    await tela.fechar();

    gravado.aceita_chamadas = false; // desligou no telefone
    fim = "ok";
    const nova = await abrirPagina();
    expect(nova.desligado()).toBe(false);
    await nova.enviar("48");
    expect(pedidos.at(-1)).toEqual({ antecedencia_minima_h: 48 });
    expect(gravado.aceita_chamadas).toBe(false);
    await nova.fechar();
  });

  it("504 com código depois de gravar: não afirma que nada foi salvo, e só salva de novo depois de ler a tela", async () => {
    const tela = await abrirPagina();
    tela.campo("aceita_chamadas").checked = true;
    fim = "504_depois_de_gravar";
    await tela.enviar();
    expect(gravado.aceita_chamadas).toBe(true);
    expect(tela.corpo.textContent).not.toContain(t.nadaFoiSalvo);
    expect(tela.corpo.textContent).not.toContain(t.salvas);
    expect(tela.desligado()).toBe(true);
    // A releitura mostra o que ficou gravado.
    expect(tela.campo("aceita_chamadas").checked).toBe(true);
    await tela.fechar();
  });

  it("sucesso com o telefone voltando atrás antes da releitura: a caixa é refeita, e o sim não vai de novo", async () => {
    const tela = await abrirPagina();
    for (let vez = 0; vez < 2; vez++) {
      tela.campo("aceita_chamadas").checked = true;
      fim = "grava_e_o_telefone_desliga";
      await tela.enviar();
      expect(tela.corpo.textContent).toContain(t.salvas);
      expect(tela.campo("aceita_chamadas").checked).toBe(false);
    }
    fim = "ok";
    await tela.enviar("48");
    expect(pedidos.at(-1)).toEqual({ antecedencia_minima_h: 48 });
    await tela.fechar();
  });

  // Quem sai antes da resposta e volta com o Voltar recebe do navegador a página como estava, com a caixa marcada.
  it("página restaurada pelo navegador é escondida e lida de novo, uma vez", async () => {
    const tela = await abrirPagina();
    const recarregar = vi.fn();
    Object.assign(tela.janela.location, { reload: recarregar });
    const evento = (nome: string, persisted: boolean) => Object.assign(new Event(nome), { persisted });
    tela.janela.dispatchEvent(evento("pageshow", false));
    expect(recarregar).not.toHaveBeenCalled();
    tela.janela.dispatchEvent(evento("pagehide", true));
    expect((tela.corpo as No & { hidden?: boolean }).hidden).toBe(true);
    tela.janela.dispatchEvent(evento("pageshow", true));
    expect(recarregar).toHaveBeenCalledOnce();
    // O navegador não repõe o que foi marcado numa página lida de novo.
    // O React escreve o atributo como no código; no HTML, maiúscula não conta.
    expect(tela.corpo.todos("FORM")[0]?.getAttribute("autoComplete")).toBe("off");
    await tela.fechar();
  });

  it("antecedência e “quem já trabalhou” mudados no telefone: salvar sem tocar não os repõe", async () => {
    const tela = await abrirPagina();
    gravado.antecedencia_minima_h = 24;
    gravado.aceita_de_quem_ja_trabalhou = false;
    await tela.enviar();
    expect(pedidos).toEqual([]); // nada mexido, nada enviado: o servidor recusa pedido sem campo
    expect(gravado).toEqual({ aceita_chamadas: false, aceita_de_quem_ja_trabalhou: false, antecedencia_minima_h: 24 });
    // A tela passa a mostrar o que está gravado, e daí em diante compara com isso.
    expect(tela.campo("de_quem_ja_trabalhou").checked).toBe(false);
    expect(tela.campo("antecedencia_antes").value).toBe("24");
    tela.campo("de_quem_ja_trabalhou").checked = true;
    await tela.enviar();
    expect(pedidos).toEqual([{ aceita_de_quem_ja_trabalhou: true }]);
    await tela.fechar();
  });
});
