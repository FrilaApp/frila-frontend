/** O lado do navegador da conferência da conta: o que cada envio leva e quando a aba carrega de novo. Dados sintéticos. */
import { act, createElement } from "react";
import { createMemoryRouter, Outlet, redirect, RouterProvider, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { criarJanela } from "./dom-minimo";

const carregar = () => import("../app/pwa/conta-da-aba");
/** O evento `formdata` de um formulário com este método: devolve o envio como ficou. */
function montar(ouvinte: (evento: Event) => void, method: string) {
  const formData = new FormData();
  ouvinte({ target: { method }, formData } as unknown as Event);
  return [...formData];
}

beforeEach(() => vi.resetModules());
afterEach(() => vi.unstubAllGlobals());

describe("o envio leva a conta do documento", () => {
  it("antes de o React assumir: passa a ouvir os envios, guarda a conta e tira os campos que o servidor escreveu", async () => {
    const { prepararContaDaAba, porAContaNoEnvio, marcaDoDocumento } = await carregar();
    const tirados: string[] = [];
    const campo = (nome: string) => ({ value: "marca-a", remove: () => tirados.push(nome) });
    const ouvidos: Array<[string, unknown, unknown]> = [];
    prepararContaDaAba(
      { FormDataEvent: Event, addEventListener: (tipo: string, ouvinte: unknown, captura: unknown) => void ouvidos.push([tipo, ouvinte, captura]) } as never,
      { querySelectorAll: (seletor: string) => (seletor === "input[data-de-conta]" ? [campo("um"), campo("dois")] : []) } as never,
    );
    expect(ouvidos).toEqual([["formdata", porAContaNoEnvio, true]]);
    expect(tirados).toEqual(["um", "dois"]);
    expect(marcaDoDocumento()).toBe("marca-a");
    expect(montar(porAContaNoEnvio, "post")).toEqual([["de_conta", "marca-a"]]);
  });

  it("navegador sem o evento `formdata`: o campo entra no próprio formulário, na hora do envio", async () => {
    const { prepararContaDaAba } = await carregar();
    const ouvidos: Array<[string, (evento: Event) => void, unknown]> = [];
    const tirados = vi.fn();
    prepararContaDaAba(
      { addEventListener: (tipo: string, ouvinte: (evento: Event) => void, captura: unknown) => void ouvidos.push([tipo, ouvinte, captura]) } as never,
      { querySelectorAll: () => [{ value: "marca-a", remove: tirados }] } as never,
    );
    expect(ouvidos.map(([tipo, , captura]) => [tipo, captura])).toEqual([["submit", true]]);
    expect(tirados).toHaveBeenCalledOnce();
    const formulario = (method: string) => {
      const postos: Array<Record<string, string>> = [];
      return { method, action: "https://frilabr.com/app/perfil", postos, querySelector: () => postos[0] ?? null, ownerDocument: { createElement: () => ({}) as Record<string, string> }, appendChild: (campo: Record<string, string>) => void postos.push(campo) };
    };
    const [envio, busca] = [formulario("post"), formulario("get")];
    for (const alvo of [envio, envio, busca]) ouvidos[0]?.[1]({ target: alvo } as unknown as Event);
    expect(envio.postos).toEqual([{ type: "hidden", name: "de_conta", value: "marca-a" }]);
    expect(busca.postos).toEqual([]);
  });

  it("nunca num GET, que iria para o endereço; e sem conta, nada", async () => {
    const { fixarMarca, porAContaNoEnvio } = await carregar();
    expect(montar(porAContaNoEnvio, "post")).toEqual([]);
    fixarMarca("marca-a");
    expect(montar(porAContaNoEnvio, "get")).toEqual([]);
  });

  it("vale a primeira conta: outra não toma o lugar, nem depois de um tempo sem conta", async () => {
    const { fixarMarca, marcaDoDocumento } = await carregar();
    expect(fixarMarca(undefined)).toBe(true);
    expect(fixarMarca("marca-a")).toBe(true);
    expect(fixarMarca(undefined)).toBe(true);
    expect(fixarMarca("marca-b")).toBe(false);
    expect(marcaDoDocumento()).toBe("marca-a");
  });
});

const A = "aaaaaaaa-aaaa-8aaa-aaaa-aaaaaaaaaaaa";
const B = "bbbbbbbb-bbbb-8bbb-abbb-bbbbbbbbbbbb";

/** Uma web mínima em `/app`: a raiz lê a conta, como a de verdade, e cada endereço é uma tela. */
async function web(endereco = "/app/definir-senha", { semConta = false } = {}) {
  const { useContaDaAba, porAContaNoEnvio } = await carregar();
  const url = new URL(`https://frilabr.com${endereco}`);
  const { janela, documento, corpo } = criarJanela(url.href, () => {});
  const recarregar = vi.fn();
  const trocar = vi.fn();
  vi.stubGlobal("window", Object.assign(janela, { location: Object.assign(janela.location ?? {}, { pathname: url.pathname, hash: url.hash, reload: recarregar, replace: trocar }) }));
  vi.stubGlobal("document", documento);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  const canais: Canal[] = [];
  class Canal {
    onmessage: ((evento: { data: unknown }) => void) | null = null;
    enviado: unknown[] = [];
    constructor() {
      canais.push(this);
    }
    postMessage(dado: unknown) {
      this.enviado.push(dado);
    }
    close() {}
  }
  vi.stubGlobal("BroadcastChannel", Canal);
  let conta: string | undefined = semConta ? undefined : A;
  // A hora em que o servidor leu a sessão deste pedido.
  let relogio = 100;
  let leituras = 0;
  const perguntar = vi.fn();
  vi.stubGlobal("fetch", perguntar);
  let soltar: () => void = () => {};
  let pendencia = false;
  function Raiz() {
    const lido = useLoaderData() as { conta?: string; contaEm?: number };
    useContaDaAba(lido.conta, lido.contaEm);
    return createElement(Outlet);
  }
  const rota = createMemoryRouter(
    [
      {
        path: "/",
        loader: ({ request }) => {
          leituras++;
          if (!pendencia || request.url.endsWith("/definir-senha")) return conta ? { conta, contaEm: relogio } : {};
          return redirect("/definir-senha");
        },
        // Na web, cada troca de tela relê a raiz.
        shouldRevalidate: () => true,
        element: createElement(Raiz),
        children: [{ path: "*", action: () => new Promise<null>((ok) => (soltar = () => ok(null))), element: createElement("p", null, "tela") }],
      },
    ],
    { basename: "/app", initialEntries: [endereco.split("#")[0] ?? ""] },
  );
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: rota })));
  return {
    rota,
    recarregar,
    trocar,
    canais,
    perguntar,
    leituras: () => leituras,
    /** As próximas leituras de sessão acontecem nesta hora. */
    hora: (em: number) => (relogio = em),
    /** Uma mensagem qualquer pelo canal. */
    receber: (dado: unknown) => act(async () => void canais.at(-1)?.onmessage?.({ data: dado })),
    enviados: () => canais.flatMap((canal) => canal.enviado),
    soltar: () => act(async () => soltar()),
    /** A sessão do navegador passa a ser esta, e a tela relê por si (`ir`) ou porque outra aba avisou. */
    sessao: (nova: string | undefined) => (conta = nova),
    /** A conta aberta agora tem pendência: a guarda desvia a releitura para a tela de definir senha. */
    pendurar: () => (pendencia = true),
    reler: () => act(async () => void (await rota.revalidate())),
    /** Outra aba abriu depois, com a conta que está no navegador agora. */
    aviso: () => act(async () => void canais.at(-1)?.onmessage?.({ data: { conta: conta ?? B, em: (relogio += 10) } })),
    ir: (para: string | number) => act(async () => void (await rota.navigate(para as never))),
    entrarPorAqui: () => porAContaNoEnvio({ target: { method: "post", action: "https://frilabr.com/app/entrar" }, formData: new FormData() } as unknown as Event),
    fechar: () => act(async () => raiz.unmount()),
  };
}

describe("a conta passou a ser outra", () => {
  it("avisada por outra aba: vai à página da conta aberta, e não recarrega a mesma tela, nem a de definir senha", async () => {
    const w = await web("/app/definir-senha");
    expect(w.enviados()).toEqual([{ conta: A, em: 100 }]);
    w.sessao(B);
    await w.aviso();
    expect(w.trocar).toHaveBeenCalledExactlyOnceWith("/app/conta-mudou?outra=1");
    expect(w.recarregar).not.toHaveBeenCalled();
    await w.fechar();
  });

  it("no convite, a página diz para abrir o link de novo", async () => {
    const w = await web(`/app/convite#${"a".repeat(64)}`);
    w.sessao(B);
    await w.aviso();
    expect(w.trocar).toHaveBeenCalledExactlyOnceWith("/app/conta-mudou?outra=1&convite=1");
    await w.fechar();
  });

  it("no convite, com a guarda desviando uma releitura antes: o convite continua lembrado", async () => {
    const w = await web(`/app/convite#${"a".repeat(64)}`);
    w.sessao(B);
    w.pendurar();
    await w.reler();
    expect(w.trocar).toHaveBeenCalledExactlyOnceWith("/app/conta-mudou?outra=1&convite=1");
    await w.fechar();
  });

  it("saiu do convite antes: nada de convite na página", async () => {
    const w = await web("/app/convite");
    await w.ir("/perfil");
    w.sessao(B);
    await w.aviso();
    expect(w.trocar).toHaveBeenCalledExactlyOnceWith("/app/conta-mudou?outra=1");
    await w.fechar();
  });

  it("percebida no voltar ou numa releitura da própria tela: a mesma página", async () => {
    const w = await web("/app/perfil");
    await w.ir("/preferencias");
    w.sessao(B);
    await w.ir(-1);
    expect(w.trocar).toHaveBeenCalledExactlyOnceWith("/app/conta-mudou?outra=1");
    expect(w.recarregar).not.toHaveBeenCalled();
    await w.fechar();
  });

  it("quem entrou por esta aba segue para onde ia, com tudo carregado de novo", async () => {
    const w = await web("/app/entrar");
    w.sessao(undefined);
    await w.reler();
    w.entrarPorAqui();
    w.sessao(B);
    await w.ir("/painel");
    expect(w.recarregar).toHaveBeenCalledOnce();
    expect(w.trocar).not.toHaveBeenCalled();
    await w.fechar();
  });

  it("com envio no ar, espera ele terminar", async () => {
    const w = await web("/app/perfil");
    await act(async () => void w.rota.navigate("/perfil", { formMethod: "post", formData: new FormData() }));
    w.sessao(B);
    await w.aviso();
    expect(w.trocar).not.toHaveBeenCalled();
    await w.soltar();
    expect(w.trocar).toHaveBeenCalledExactlyOnceWith("/app/conta-mudou?outra=1");
    await w.fechar();
  });

  it("a mesma conta, e sair sem outra entrar, não mexem na tela", async () => {
    const w = await web("/app/perfil");
    await w.aviso();
    w.sessao(undefined);
    await w.reler();
    w.sessao(A);
    await w.reler();
    expect(w.trocar).not.toHaveBeenCalled();
    expect(w.recarregar).not.toHaveBeenCalled();
    await w.fechar();
  });
});

// Pelo canal vão o resumo da conta e a hora em que o servidor leu a sessão que o deu. Nada se pergunta ao servidor.
describe("o aviso de outra aba", () => {
  async function parada() {
    const w = await web("/app/perfil");
    await act(async () => void w.rota.navigate("/perfil", { formMethod: "post", formData: new FormData() }));
    await w.soltar();
    return { w, antes: { leituras: w.leituras(), resposta: w.rota.state.actionData } };
  }
  function intacta({ w, antes }: Awaited<ReturnType<typeof parada>>) {
    expect(w.leituras()).toBe(antes.leituras);
    expect(w.rota.state.actionData).toBe(antes.resposta);
    expect(w.perguntar).not.toHaveBeenCalled();
    expect(w.trocar).not.toHaveBeenCalled();
    expect(w.recarregar).not.toHaveBeenCalled();
  }

  it("da mesma conta: nada é relido, perguntado ou recarregado, e a resposta do envio fica", async () => {
    const vista = await parada();
    await vista.w.receber({ conta: A, em: 500 });
    await vista.w.receber({ conta: A, em: 600 });
    intacta(vista);
    await vista.w.fechar();
  });

  it.each([
    ["vazia", ""], ["nula", null], ["sem nada", {}], ["a de antes", "entrou"], ["resumo vazio", { conta: "", em: 500 }], ["resumo de outro formato", { conta: "marca-b", em: 500 }],
    ["sem hora", { conta: B }], ["hora que não é número", { conta: B, em: "500" }], ["hora impossível", { conta: B, em: Number.NaN }], ["hora zero", { conta: B, em: 0 }], ["hora negativa", { conta: B, em: -1 }],
  ])("mensagem inválida (%s): ignorada", async (_caso, dado) => {
    const vista = await parada();
    await vista.w.receber(dado);
    intacta(vista);
    await vista.w.fechar();
  });

  it("de outra conta, lida depois: vai à página da conta, sem reler nem perguntar", async () => {
    const vista = await parada();
    await vista.w.receber({ conta: B, em: 500 });
    expect(vista.w.trocar).toHaveBeenCalledExactlyOnceWith("/app/conta-mudou?outra=1");
    expect(vista.w.leituras()).toBe(vista.antes.leituras);
    expect(vista.w.perguntar).not.toHaveBeenCalled();
    await vista.w.fechar();
  });

  // Uma aba da outra conta que demorou a carregar anuncia tarde: a leitura dela é mais velha.
  it("mais velha ou igual à leitura desta aba, ou ao último anúncio: ignorada", async () => {
    const vista = await parada();
    for (const dado of [{ conta: B, em: 99 }, { conta: B, em: 100 }, { conta: A, em: 300 }, { conta: B, em: 200 }, { conta: B, em: 300 }]) await vista.w.receber(dado);
    intacta(vista);
    await vista.w.receber({ conta: B, em: 301 });
    expect(vista.w.trocar).toHaveBeenCalledOnce();
    await vista.w.fechar();
  });

  it("a leitura da própria aba também conta: depois de reler, anúncio anterior a ela não vale", async () => {
    const w = await web("/app/perfil");
    w.hora(400);
    await w.reler();
    await w.receber({ conta: B, em: 300 });
    expect(w.trocar).not.toHaveBeenCalled();
    await w.fechar();
  });

  it("anuncia uma vez por documento: trocar de tela, reler e voltar a aparecer não anunciam de novo", async () => {
    const w = await web("/app/perfil");
    w.hora(900);
    await w.ir("/preferencias");
    await w.ir(-1);
    await w.reler();
    await w.receber({ conta: A, em: 950 });
    expect(w.enviados()).toEqual([{ conta: A, em: 100 }]);
    await w.fechar();
  });

  // A aba de entrada, aberta há muito, em que a pessoa entra sem recarregar: vale a hora da leitura, não a da abertura.
  it("quem entra numa aba já aberta sem conta anuncia a hora em que o servidor leu a sessão dela", async () => {
    const w = await web("/app/entrar", { semConta: true });
    expect(w.enviados()).toEqual([]);
    w.hora(900);
    w.sessao(B);
    await w.ir("/painel");
    expect(w.enviados()).toEqual([{ conta: B, em: 900 }]);
    await w.fechar();
  });

  // Sair não recarrega o documento: a entrada seguinte nele é uma leitura nova, que as outras abas precisam saber.
  it("quem sai e entra de novo na mesma aba, sem recarregar, anuncia a leitura nova, uma vez", async () => {
    const w = await web("/app/perfil");
    w.sessao(undefined);
    await w.ir("/entrar");
    w.entrarPorAqui();
    w.hora(900);
    w.sessao(A);
    await w.ir("/perfil");
    await w.ir("/preferencias");
    await w.reler();
    expect(w.enviados()).toEqual([{ conta: A, em: 100 }, { conta: A, em: 900 }]);
    expect(w.recarregar).not.toHaveBeenCalled();
    expect(w.trocar).not.toHaveBeenCalled();
    await w.fechar();
  });

  it.each([
    ["a conta voltou a ser a da tela", [[B, 500], [A, 600]], 0],
    ["chegou fora de ordem: a mais nova é a da tela", [[A, 600], [B, 500]], 0],
    ["a outra conta é a mais nova", [[A, 500], [B, 600]], 1],
  ] as const)("com envio no ar, vale a mais nova quando ele termina: %s", async (_caso, mensagens, vezes) => {
    const w = await web("/app/perfil");
    await act(async () => void w.rota.navigate("/perfil", { formMethod: "post", formData: new FormData() }));
    for (const [conta, em] of mensagens) await w.receber({ conta, em });
    expect(w.trocar).not.toHaveBeenCalled();
    await w.soltar();
    expect(w.trocar).toHaveBeenCalledTimes(vezes);
    await w.fechar();
  });
});

describe("documento que volta do histórico", () => {
  async function abrir(tipo: string, descartado: boolean, temConta = true, caminho = "/perfil") {
    const { AvisoDaContaAberta } = await import("../app/componentes/aviso-da-conta-aberta");
    const { janela, documento, corpo } = criarJanela(`https://frilabr.com/app${caminho}`, () => {});
    vi.stubGlobal("window", janela);
    vi.stubGlobal("document", Object.assign(documento, descartado ? { wasDiscarded: true } : {}));
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
    vi.stubGlobal("performance", Object.assign(Object.create(performance), { getEntriesByType: () => [{ type: tipo }], now: () => 0 }));
    const rota = createMemoryRouter([{ path: "*", element: createElement(AvisoDaContaAberta, { temConta }) }], { initialEntries: [caminho] });
    const { createRoot } = await import("react-dom/client");
    const raiz = createRoot(corpo as unknown as Element);
    await act(async () => raiz.render(createElement(RouterProvider, { router: rota })));
    return { texto: () => corpo.textContent, ir: (para: string) => act(async () => void (await rota.navigate(para))), fechar: () => act(async () => raiz.unmount()) };
  }
  const CONFIRA = "Confira qual conta está aberta.";

  it.each([["pelo voltar ou avançar", "back_forward", false], ["reaberto depois de a aba ser descartada", "navigate", true]] as const)("%s: pede para conferir, até a troca de tela", async (_caso, tipo, descartado) => {
    const tela = await abrir(tipo, descartado);
    expect(tela.texto()).toContain(CONFIRA);
    await tela.ir("/preferencias");
    expect(tela.texto()).not.toContain(CONFIRA);
    await tela.ir("/perfil");
    expect(tela.texto()).not.toContain(CONFIRA);
    await tela.fechar();
  });

  it.each([["navegação comum", "navigate", true, "/perfil"], ["recarga", "reload", true, "/perfil"], ["sem sessão", "back_forward", false, "/perfil"], ["a própria página da conta", "back_forward", true, "/conta-mudou"]] as const)("nada em %s", async (_caso, tipo, temConta, caminho) => {
    const tela = await abrir(tipo, false, temConta, caminho);
    expect(tela.texto()).not.toContain(CONFIRA);
    await tela.fechar();
  });
});

// Um envio montado por fora de um formulário não passa pelo evento `formdata`: quem criar um novo cai aqui.
const fontes = import.meta.glob<string>(["../app/**/*.{ts,tsx}", "!../app/contrato/**", "!../app/servidor/**"], { eager: true, query: "?raw", import: "default" });
const onde = (padrao: RegExp) => Object.entries(fontes).filter(([, codigo]) => padrao.test(codigo)).map(([arquivo]) => arquivo.replace("../app/", "")).sort();

describe("nenhum envio novo escapa sem a conta", () => {
  it("FormData montado à mão", () => {
    // `envio-que-caiu` e `sem-internet` não vão ao servidor, `outras` é do servidor, e a foto põe o campo ela mesma.
    expect(onde(/new FormData\(\)/)).toEqual(["envio-que-caiu.ts", "pwa/sem-internet.tsx", "rotas/outras.tsx", "rotas/profissional/foto-de-perfil.tsx"]);
    expect(fontes["../app/rotas/profissional/foto-de-perfil.tsx"]).toContain("dados.set(CAMPO_DA_CONTA, marcaDoDocumento())");
  });

  it("formulário cru, envio por código e fetch com POST", () => {
    expect(onde(/<form[\s>]/)).toEqual([]);
    // Os três partem do próprio formulário, ou (a foto) levam o campo à mão.
    expect(onde(/useSubmit\(|useFetcher\(/)).toEqual(["componentes/form-de-sair.tsx", "rotas/profissional/foto-de-perfil.tsx", "rotas/profissional/localizacao.tsx"]);
    // O registro dos avisos manda a conta no próprio corpo, e o servidor confere.
    expect(onde(/method: "POST", body/)).toEqual(["pwa/assinatura.ts"]);
  });
});
