/** O lado do navegador da conferência da conta: o que cada envio leva e quando a aba carrega de novo. Dados sintéticos. */
import { act, createElement, useState } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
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
      { addEventListener: (tipo: string, ouvinte: unknown, captura: unknown) => void ouvidos.push([tipo, ouvinte, captura]) } as never,
      { querySelectorAll: (seletor: string) => (seletor === "input[data-de-conta]" ? [campo("um"), campo("dois")] : []) } as never,
    );
    expect(ouvidos).toEqual([["formdata", porAContaNoEnvio, true]]);
    expect(tirados).toEqual(["um", "dois"]);
    expect(marcaDoDocumento()).toBe("marca-a");
    expect(montar(porAContaNoEnvio, "post")).toEqual([["de_conta", "marca-a"]]);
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

it("na mesma aba: entrar só adota; sair e entrar com outra conta carrega tudo de novo", async () => {
  const { useContaDaAba } = await carregar();
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/", () => {});
  const recarregar = vi.fn();
  vi.stubGlobal("window", Object.assign(janela, { location: Object.assign(janela.location ?? {}, { reload: recarregar }) }));
  vi.stubGlobal("document", documento);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  vi.stubGlobal("BroadcastChannel", undefined);
  let daRaiz: (conta: string | undefined) => void = () => {};
  function Tela() {
    const [conta, mudar] = useState<string | undefined>(undefined);
    daRaiz = mudar;
    useContaDaAba(conta);
    return null;
  }
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: createMemoryRouter([{ path: "/", element: createElement(Tela) }]) })));
  for (const conta of ["marca-a", undefined, "marca-a"]) await act(async () => daRaiz(conta));
  expect(recarregar).not.toHaveBeenCalled();
  await act(async () => daRaiz("marca-b"));
  expect(recarregar).toHaveBeenCalledOnce();
  await act(async () => raiz.unmount());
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
