import { act, createElement, useState } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import Preferencias, { action, loader as carregar } from "../app/rotas/profissional/preferencias";
import { criarApi } from "../app/servidor/api";
import { salvarPreferencias, VERSAO_DO_TEXTO_DA_BUSCA } from "../app/servidor/profissional/preferencias";
import { profissionalPreferencias } from "../app/textos/profissional-preferencias";
import { criarJanela } from "./dom-minimo";

const ambiente = { url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_teste" };

function apiQueResponde(resposta: () => Response | Promise<Response>) {
  const pedidos: Request[] = [];
  const api = criarApi(ambiente, {
    token: "t",
    fetch: async (entrada, inicio) => {
      pedidos.push(new Request(entrada, inicio));
      return resposta();
    },
  });
  return { api, pedidos };
}
const em = { aceita_de_quem_ja_trabalhou: true, antecedencia_minima_h: 6, aceita_de: "todos" };

describe("texto 'busca-1' (decisão da Bússola): as 2 frases exatas do iOS e a versão", () => {
  it("título, explicação e versão", () => {
    expect(profissionalPreferencias.aceitoChamadas).toBe("Aceito chamadas diretas");
    expect(profissionalPreferencias.aceitoChamadasExplicacao).toBe("Quem contrata pode te achar na busca e te chamar direto, sem publicar uma vaga.");
    expect(VERSAO_DO_TEXTO_DA_BUSCA).toBe("busca-1");
  });
});

describe("preferências (servidor)", () => {
  it("ligar manda aceita_chamadas com a versão do texto", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json(em));
    expect(await salvarPreferencias(api, { aceitaDeQuemJaTrabalhou: true, antecedenciaMinimaH: 24, pausadoAte: null, aceitaChamadas: true })).toEqual({ ok: true });
    expect(await pedidos[0]?.json()).toEqual({ aceita_de_quem_ja_trabalhou: true, antecedencia_minima_h: 24, pausado_ate: null, aceita_chamadas: true, versao_texto_busca: "busca-1" });
  });

  it("desligar não manda versão; sem mexer na chave, nem a chave vai", async () => {
    const desligar = apiQueResponde(() => Response.json(em));
    await salvarPreferencias(desligar.api, { aceitaDeQuemJaTrabalhou: false, antecedenciaMinimaH: 6, pausadoAte: "2026-11-30", aceitaChamadas: false });
    expect(await desligar.pedidos[0]?.json()).toEqual({ aceita_de_quem_ja_trabalhou: false, antecedencia_minima_h: 6, pausado_ate: "2026-11-30", aceita_chamadas: false });
    const intacta = apiQueResponde(() => Response.json(em));
    await salvarPreferencias(intacta.api, { aceitaDeQuemJaTrabalhou: true, antecedenciaMinimaH: 6, aceitaChamadas: null });
    expect(Object.keys((await intacta.pedidos[0]?.json()) as object).sort()).toEqual(["aceita_de_quem_ja_trabalhou", "antecedencia_minima_h"]);
  });

  it("pausa no passado e recurso desligado viram aviso", async () => {
    const passado = apiQueResponde(() => Response.json({ code: "campo_invalido", message: "x", details: "pausado_ate" }, { status: 422 }));
    expect(await salvarPreferencias(passado.api, { aceitaDeQuemJaTrabalhou: true, antecedenciaMinimaH: 6, pausadoAte: "2020-01-01", aceitaChamadas: null })).toEqual({ ok: false, motivo: "pausa_no_passado" });
    const desligado = apiQueResponde(() => Response.json({ code: "sem_permissao", message: "x", details: "recurso_desligado" }, { status: 403 }));
    expect(await salvarPreferencias(desligado.api, { aceitaDeQuemJaTrabalhou: true, antecedenciaMinimaH: 6, pausadoAte: null, aceitaChamadas: null })).toEqual({ ok: false, motivo: "recurso_desligado" });
  });
});

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

/** O sucesso sai por redirecionamento: aqui ele vira o retorno, e o resto segue como a ação devolve. */
const salvar = (args: Parameters<typeof action>[0]) =>
  action(args).catch((saida: unknown) => {
    if (saida instanceof Response && saida.status === 303) return saida;
    throw saida;
  });
const argumentos = (dados: Record<string, string> | null, logado = true) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, logado ? { acesso: "token-sintetico", usuarioId: "u1", email: "p@example.com", visitante: null } : null);
  const url = "https://frilabr.com/app/preferencias";
  const request = dados
    ? new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) })
    : new Request(url);
  return { request, context, params: {}, url: new URL(url), matches: [] } as never;
};

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset().mockResolvedValue({ data: em, response: new Response() });
});

describe("tela de preferências", () => {
  it("sem sessão, manda entrar", async () => {
    await expect(carregar(argumentos(null, false))).rejects.toHaveProperty("status", 302);
    await expect(salvar(argumentos({ antecedencia: "6" }, false))).rejects.toHaveProperty("status", 302);
  });

  it("depois do sucesso vem outra página (303), e é ela que diz que salvou", async () => {
    const saida = (await salvar(argumentos({ pausa_antes: "", chamadas_antes: "nao", de_quem_antes: "sim", antecedencia_antes: "6", antecedencia: "48", de_quem_ja_trabalhou: "sim" }))) as Response;
    expect([saida.status, saida.headers.get("Location")]).toEqual([303, "/preferencias?salvas=1"]);
  });

  it("sem preferência gravada, valem os padrões do contrato", async () => {
    api.GET.mockResolvedValue({ data: { funcoes: [], reputacao: {}, regioes: [], atende_todo_df: true, cursos: [], idiomas: [], servicos: [] }, response: new Response() });
    expect((await carregar(argumentos(null))).preferencias).toEqual({ aceitaChamadas: false, deQuemJaTrabalhou: true, antecedencia: 6, pausadoAte: null, semAparelho: false, semServicoComPreco: false, semRegiao: false });
  });

  it("o servidor tem 12 h, que a tela não oferece: mostra 6, e salvar outra coisa não troca as 12", async () => {
    api.GET.mockResolvedValue({ data: { funcoes: [], reputacao: {}, regioes: [], atende_todo_df: true, cursos: [], idiomas: [], servicos: [], preferencia_chamadas: { aceita_chamadas: false, aceita_de_quem_ja_trabalhou: true, antecedencia_minima_h: 12, pendencias_para_busca: [] } }, response: new Response() });
    const { preferencias } = await carregar(argumentos(null));
    expect(preferencias?.antecedencia).toBe(6);
    // A tela manda de volta o que mostrou; a pessoa só desmarca "quem já trabalhou".
    await salvar(argumentos({ pausa_antes: "", chamadas_antes: "nao", de_quem_antes: "sim", antecedencia_antes: String(preferencias?.antecedencia), antecedencia: "6" }));
    expect(api.POST.mock.calls[0]?.[1].body).toEqual({ aceita_de_quem_ja_trabalhou: false });
  });

  it("cada campo só vai quando mudou; ligar leva a versão", async () => {
    const mostrava = { pausa_antes: "", de_quem_antes: "sim", antecedencia_antes: "6" };
    await salvar(argumentos({ ...mostrava, chamadas_antes: "nao", aceita_chamadas: "sim", de_quem_ja_trabalhou: "sim", antecedencia: "48" }));
    expect(api.POST.mock.calls[0]?.[1].body).toEqual({ aceita_chamadas: true, versao_texto_busca: "busca-1", antecedencia_minima_h: 48 });
    // Desmarcar "quem já trabalhou" vai; antecedência fora da lista não vai.
    await salvar(argumentos({ ...mostrava, chamadas_antes: "sim", aceita_chamadas: "sim", antecedencia: "999" }));
    expect(api.POST.mock.calls[1]?.[1].body).toEqual({ aceita_de_quem_ja_trabalhou: false });
  });

  // `null` tira a pausa no servidor: uma aba velha, salva por outro motivo, não pode tirar a que foi posta no telefone.
  it.each<[string, Record<string, string>, string | null | undefined]>([
    ["sem pausa na tela e sem marcar", { pausa_antes: "" }, undefined],
    ["data digitada sem marcar a caixa", { pausa_antes: "", pausado_ate: "2030-01-10" }, undefined],
    ["pausa que já estava, sem mexer", { pausa_antes: "2030-01-10", pausar: "sim", pausado_ate: "2030-01-10" }, undefined],
    ["marcar a pausa", { pausa_antes: "", pausar: "sim", pausado_ate: "2030-01-10" }, "2030-01-10"],
    ["mudar o dia", { pausa_antes: "2030-01-10", pausar: "sim", pausado_ate: "2030-02-01" }, "2030-02-01"],
    ["desmarcar a pausa", { pausa_antes: "2030-01-10", pausado_ate: "2030-01-10" }, null],
  ])("pausa: %s", async (_caso, campos, enviado) => {
    await salvar(argumentos({ antecedencia: "6", antecedencia_antes: "24", chamadas_antes: "nao", de_quem_antes: "nao", ...campos }));
    const corpo = api.POST.mock.calls[0]?.[1].body as Record<string, unknown>;
    expect("pausado_ate" in corpo).toBe(enviado !== undefined);
    expect(corpo.pausado_ate).toBe(enviado);
  });

  it.each<[string, Record<string, string>]>([
    ["com pausa na tela, mudando só a antecedência", { pausar: "sim", pausado_ate: "2030-01-10", antecedencia: "48" }],
    ["desmarcando a pausa", { pausado_ate: "2030-01-10", antecedencia: "6" }],
    ["sem nada de pausa", { antecedencia: "6", aceita_chamadas: "sim", aceita_chamadas_antes: "nao" }],
    ["a tela que mandava a chave pelo campo antigo", { antecedencia: "6", pausa_antes: "", aceita_chamadas: "sim", aceita_chamadas_antes: "nao" }],
    ["a tela que ainda não dizia a antecedência mostrada", { antecedencia: "6", pausa_antes: "", chamadas_antes: "nao", de_quem_antes: "sim" }],
    ["referência que não é sim nem não", { antecedencia: "6", pausa_antes: "", chamadas_antes: "talvez", de_quem_antes: "sim", antecedencia_antes: "6" }],
    ["antecedência mostrada que não é número", { antecedencia: "6", pausa_antes: "", chamadas_antes: "nao", de_quem_antes: "sim", antecedencia_antes: "" }],
    ["pausa mostrada que não é data", { antecedencia: "6", pausa_antes: "amanhã", chamadas_antes: "nao", de_quem_antes: "sim", antecedencia_antes: "6" }],
    ["antecedência mostrada que a tela não oferece", { antecedencia: "6", pausa_antes: "", chamadas_antes: "nao", de_quem_antes: "sim", antecedencia_antes: "999" }],
    ["pausa mostrada num dia que não existe", { antecedencia: "6", pausa_antes: "2026-02-31", chamadas_antes: "nao", de_quem_antes: "sim", antecedencia_antes: "6" }],
  ])("tela aberta antes desta versão, %s: não grava, e a página é carregada de novo", async (_caso, campos) => {
    const volta = (await salvar(argumentos(campos)).then(
      () => null,
      (lancado: unknown) => lancado,
    )) as Response | null;
    expect(volta?.status).toBe(302);
    expect(volta?.headers.get("Location")).toBe("https://frilabr.com/app/preferencias?velha=1");
    expect(volta?.headers.get("X-Remix-Reload-Document")).toBe("true");
    expect(api.POST).not.toHaveBeenCalled();
  });

  it.each(["pausa_antes", "chamadas_antes", "de_quem_antes", "antecedencia_antes"])("referência repetida (%s): não grava", async (campo) => {
    const certos = [["pausa_antes", ""], ["chamadas_antes", "nao"], ["de_quem_antes", "sim"], ["antecedencia_antes", "6"], ["antecedencia", "48"]];
    const repetidos = [...certos, certos.find(([nome]) => nome === campo) as string[]];
    const volta = (await salvar(argumentos(repetidos as never)).then(
      () => null,
      (lancado: unknown) => lancado,
    )) as Response | null;
    expect(volta?.headers.get("Location")).toBe("https://frilabr.com/app/preferencias?velha=1");
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("pausa num dia que não existe não é gravada: diz o erro da pausa", async () => {
    const saida = await salvar(argumentos({ pausa_antes: "", chamadas_antes: "nao", de_quem_antes: "sim", antecedencia_antes: "6", antecedencia: "6", de_quem_ja_trabalhou: "sim", pausar: "sim", pausado_ate: "2030-02-31" }));
    expect(saida).toEqual({ erro: "pausa_no_passado" });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("antecedência que o servidor guardasse fora das quatro opções não prende a tela", async () => {
    api.GET.mockResolvedValue({ data: { funcoes: [], reputacao: {}, regioes: [], atende_todo_df: true, cursos: [], idiomas: [], servicos: [], preferencia_chamadas: { ...em, antecedencia_minima_h: 12 } }, response: new Response() });
    const loaderData = (await carregar(argumentos(null))) as { preferencias: { antecedencia: number } };
    expect(loaderData.preferencias.antecedencia).toBe(6);
  });

  it("a página recarregada diz que ficou velha e não diz que salvou", async () => {
    const t = profissionalPreferencias;
    api.GET.mockResolvedValue({ data: { funcoes: [], reputacao: {}, regioes: [], atende_todo_df: true, cursos: [], idiomas: [], servicos: [], preferencia_chamadas: em }, response: new Response() });
    const loaderData = await carregar({ ...(argumentos(null) as object), request: new Request("https://frilabr.com/app/preferencias?velha=1") } as never);
    const router = createMemoryRouter([{ path: "/", element: createElement(Preferencias as never, { loaderData }) }]);
    const pagina = renderToStaticMarkup(createElement(RouterProvider, { router }));
    expect(pagina).toContain(t.paginaVelha);
    expect(t.paginaVelha).toContain("A página ficou velha");
    expect(pagina).not.toContain(t.salvas);
    expect((await carregar(argumentos(null))).velha).toBe(false);
  });

  // Sem isso, salvar e recarregar voltaria a dizer "nada foi salvo", com o dado novo na tela.
  it("o aviso de página velha sai do endereço ao ser mostrado, e o formulário envia sem a consulta", async () => {
    const preferencias = { aceitaChamadas: false, deQuemJaTrabalhou: true, antecedencia: 6, pausadoAte: null, semAparelho: false, semServicoComPreco: false, semRegiao: false };
    for (const velha of [true, false]) {
      const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/preferencias?velha=1", () => {});
      const replaceState = vi.fn();
      Object.assign(janela, { history: { state: { idx: 3 }, replaceState } });
      Object.assign(documento, { oninput: null });
      vi.stubGlobal("window", janela);
      vi.stubGlobal("document", documento);
      vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
      vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
      const router = createMemoryRouter([{ path: "/preferencias", element: createElement(Preferencias as never, { loaderData: { estado: "ok", velha, preferencias } }) }], { initialEntries: ["/preferencias?velha=1"] });
      const { createRoot } = await import("react-dom/client");
      const raiz = createRoot(corpo as unknown as Element);
      await act(async () => raiz.render(createElement(RouterProvider, { router })));
      expect(replaceState.mock.calls).toEqual(velha ? [[{ idx: 3 }, "", "/app/preferencias"]] : []);
      // O aviso continua na tela: quem sai é só o pedaço do endereço.
      expect(corpo.textContent.includes(profissionalPreferencias.paginaVelha)).toBe(velha);
      await act(async () => raiz.unmount());
      router.dispose();
      vi.unstubAllGlobals();
      const pagina = renderToStaticMarkup(createElement(RouterProvider, { router: createMemoryRouter([{ path: "/preferencias", element: createElement(Preferencias as never, { loaderData: { estado: "ok", velha, preferencias } }) }], { initialEntries: ["/preferencias?velha=1"] }) }));
      expect(pagina).toContain('action="/preferencias"');
    }
  });

  // Caixa não controlada não acompanha `defaultChecked` depois de montada: sem ser refeita, o segundo salvar de uma aba
  // velha desfazia o que a pessoa mudou no telefone, e podia religar as chamadas sem ela tocar em nada.
  it("a chave que mudou no servidor refaz a caixa junto do campo que diz o que ela mostrava", async () => {
    const preferencias = { aceitaChamadas: true, deQuemJaTrabalhou: true, antecedencia: 6, pausadoAte: null, semAparelho: false, semServicoComPreco: false, semRegiao: false };
    const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/preferencias", () => {});
    Object.assign(documento, { oninput: null });
    vi.stubGlobal("window", janela);
    vi.stubGlobal("document", documento);
    vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    let trocar: (gravada: boolean) => void = () => {};
    const Tela = () => {
      const [aceitaChamadas, setAceita] = useState(true);
      trocar = setAceita;
      return createElement(Preferencias as never, { loaderData: { estado: "ok", velha: false, preferencias: { ...preferencias, aceitaChamadas } } });
    };
    const router = createMemoryRouter([{ path: "/preferencias", element: createElement(Tela) }], { initialEntries: ["/preferencias"] });
    const { createRoot } = await import("react-dom/client");
    const raiz = createRoot(corpo as unknown as Element);
    await act(async () => raiz.render(createElement(RouterProvider, { router })));
    const campo = (nome: string, no: typeof corpo = corpo): typeof corpo | undefined =>
      (no.atributos.get("name") ?? (no as unknown as { name?: string }).name) === nome && no.nodeName === "INPUT" ? no : (no.childNodes as (typeof corpo)[]).map((filho) => campo(nome, filho)).find(Boolean);
    const caixa = campo("aceita_chamadas");
    expect(caixa).toBeDefined();
    for (const [gravada, mostrada] of [[false, "nao"], [true, "sim"]] as const) {
      const anterior = campo("aceita_chamadas");
      await act(async () => trocar(gravada));
      expect(campo("aceita_chamadas")).not.toBe(anterior);
      expect((campo("chamadas_antes") as unknown as { value: string }).value).toBe(mostrada);
    }
    // Sem mudança no servidor, a caixa fica como está: o que a pessoa marcou não se perde.
    const parada = campo("aceita_chamadas");
    await act(async () => trocar(true));
    expect(campo("aceita_chamadas")).toBe(parada);
    await act(async () => raiz.unmount());
    router.dispose();
    vi.unstubAllGlobals();
  });

  it("marcar a pausa sem escolher o dia segue avisando, sem gravar", async () => {
    expect(await salvar(argumentos({ antecedencia: "6", antecedencia_antes: "6", pausa_antes: "", chamadas_antes: "nao", de_quem_antes: "sim", pausar: "sim", pausado_ate: "" }))).toMatchObject({ erro: "pausa_no_passado" });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("a tela diz qual pausa mostrou, e a pausa vencida conta como nenhuma", async () => {
    for (const [pausado_ate, mostrada] of [["2030-01-10", "2030-01-10"], ["2020-01-01", ""], [null, ""]] as const) {
      api.GET.mockResolvedValue({ data: { funcoes: [], reputacao: {}, regioes: [], atende_todo_df: true, cursos: [], idiomas: [], servicos: [], preferencia_chamadas: { ...em, pausado_ate } }, response: new Response() });
      const loaderData = await carregar(argumentos(null));
      const router = createMemoryRouter([{ path: "/", element: createElement(Preferencias as never, { loaderData }) }]);
      expect(renderToStaticMarkup(createElement(RouterProvider, { router }))).toContain(`name="pausa_antes" value="${mostrada}"`);
    }
  });
});

describe("aparecer na busca", () => {
  const aviso = profissionalPreferencias.semAparelho;
  async function tela(preferencia: object | undefined) {
    api.GET.mockResolvedValue({ data: { funcoes: [], reputacao: {}, regioes: [], atende_todo_df: true, cursos: [], idiomas: [], servicos: [], preferencia_chamadas: preferencia }, response: new Response() });
    const loaderData = await carregar(argumentos(null));
    const roteador = createMemoryRouter([{ path: "/", element: createElement(Preferencias as never, { loaderData } as never) }]);
    const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
    roteador.dispose();
    return html;
  }
  const ligada = (pendencias_para_busca?: string[]) => ({ aceita_de_quem_ja_trabalhou: true, antecedencia_minima_h: 6, aceita_de: "todos", aceita_chamadas: true, pendencias_para_busca });

  it("sem aparelho que conte, diz por que a pessoa ainda não aparece, sem mudar a frase que tem versão (busca-1)", async () => {
    const html = await tela(ligada(["sem_regiao", "sem_aparelho_atualizado"]));
    expect(html).toContain(aviso);
    expect(html).toContain("Quem contrata pode te achar na busca e te chamar direto, sem publicar uma vaga.");
  });

  it("quem já aparece, quem tem outra pendência e quem não ligou as chamadas não leem o aviso", async () => {
    for (const preferencia of [ligada([]), ligada(["pausado", "sem_regiao"]), ligada(), undefined]) expect(await tela(preferencia)).not.toContain(aviso);
  });
});

it.each([
  [["sem_aparelho_atualizado", "sem_servico_com_preco"], true, true, false],
  [["sem_servico_com_preco"], false, true, false],
  [["sem_aparelho_atualizado"], true, false, false],
  [["sem_servico_com_preco", "sem_regiao"], false, true, true],
  [[], false, false, false],
])("o que falta para aparecer na busca (%j): a tela diz cada pendência que a pessoa tem", async (pendencias_para_busca, aparelho, servico, regiao) => {
  api.GET.mockResolvedValue({ data: { funcoes: [], preferencia_chamadas: { ...em, aceita_chamadas: true, pendencias_para_busca } }, response: new Response() });
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Preferencias as never, { loaderData: await carregar(argumentos(null)) } as never) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  expect(html.includes(profissionalPreferencias.semAparelho)).toBe(aparelho);
  expect(html.includes(profissionalPreferencias.semServicoComPreco)).toBe(servico);
  expect(html.includes("falta marcar as regiões onde você atende")).toBe(regiao);
});
