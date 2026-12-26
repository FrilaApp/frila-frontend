/**
 * Denúncia e bloqueio com o envio que cai. A pessoa nunca pode achar que bloqueou sem ter bloqueado, nem que a
 * denúncia não foi quando foi. As telas de verdade, com o middleware de verdade; dados sintéticos.
 */
import { act, createElement, Fragment, type ComponentType } from "react";
import { createMemoryRouter, Outlet, RouterProvider, useActionData } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { AvisoSemInternet, segurarQuedaDaRede } from "../app/pwa/sem-internet";
import * as bloqueadosDaCasa from "../app/rotas/contratante/moderacao/bloqueados";
import * as denunciarProfissional from "../app/rotas/contratante/moderacao/denunciar";
import * as casasBloqueadas from "../app/rotas/profissional/bloqueados";
import * as denunciarCasa from "../app/rotas/profissional/denunciar";
import { duvidaNaDenuncia as d } from "../app/textos/envio-em-duvida-denuncia";
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { profissionalBloqueio } from "../app/textos/profissional-bloqueio";
import { textos } from "../app/textos/pt-BR";
import { criarJanela, No } from "./dom-minimo";

vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null, avisoDoBloqueioLigado: () => false }));
vi.mock("cloudflare:workers", () => ({ env: {} }));

const A = "11111111-1111-4111-8111-111111111111";
const B = "22222222-2222-4222-8222-222222222222";
const tp = textos.profissional.moderacao;
const tc = textos.contratanteModeracao;
const SEM = { turnos: [], completa: true };

let desmontar = async () => {};
afterEach(async () => {
  await desmontar();
  desmontar = async () => {};
  vi.unstubAllGlobals();
});

type Rota = { default: unknown; handle?: unknown };

/** A tela aberta. Cada `mandar` envia os campos; `respostas` são as dos primeiros envios, e do seguinte em diante a rede cai. */
async function abrir(rota: Rota, loaderData: unknown, respostas: object[] = []) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/tela", () => {});
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  Object.assign(documento, { oninput: null });
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  const enviar = vi.fn<() => unknown>(() => {
    throw new TypeError("Failed to fetch");
  });
  for (const resposta of respostas) enviar.mockImplementationOnce(() => resposta);
  const Tela = rota.default as ComponentType<Record<string, unknown>>;
  const ComResposta = () => createElement(Tela, { loaderData, actionData: useActionData() });
  const roteador = createMemoryRouter([
    {
      path: "/",
      middleware: [segurarQuedaDaRede as never],
      errorElement: createElement("p", null, "A TELA CAIU"),
      element: createElement(Fragment, null, createElement(AvisoSemInternet), createElement(Outlet)),
      children: [
        {
          index: true,
          handle: rota.handle,
          loader: () => null,
          // Uma volta do laço: a tela desenha o envio no ar, como no navegador.
          action: async () => {
            await new Promise((seguir) => setTimeout(seguir, 5));
            return enviar();
          },
          element: createElement(ComResposta),
        },
      ],
    },
  ]);
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = async () => {
    await act(async () => raiz.unmount());
    roteador.dispose();
  };
  const mandar = async (campos: Record<string, string> = {}) => {
    const formData = new FormData();
    for (const [nome, valor] of Object.entries(campos)) formData.set(nome, valor);
    let fim: Promise<unknown> = Promise.resolve();
    await act(async () => {
      fim = roteador.navigate("/?index", { formMethod: "post", formData });
    });
    await act(async () => {
      await fim;
      await vi.waitFor(() => expect(roteador.state.navigation.state).toBe("idle"));
    });
  };
  const texto = () => corpo.textContent;
  const nomeDo = (el: No) => el.getAttribute("name") ?? (el as unknown as { name?: string }).name;
  return {
    mandar,
    texto,
    campo: (nome: string) => [...corpo.todos("INPUT"), ...corpo.todos("TEXTAREA")].find((el) => nomeDo(el) === nome) as (No & { value: string }) | undefined,
    botoes: () => corpo.todos("BUTTON").map((el) => el.textContent),
    links: () => corpo.todos("A").map((el) => [el.textContent, el.getAttribute("href")]),
    linhas: () => corpo.todos("LI").map((el) => el.textContent),
  };
}

function ficouEmDuvida(texto: string, frase: string) {
  expect(texto).not.toContain("A TELA CAIU");
  expect(texto).toContain(textos.pwa.semInternet.rede_caiu);
  expect(texto).toContain(envioEmDuvida.titulo);
  expect(texto).toContain(frase);
}

describe("casas bloqueadas", () => {
  const loaderData = { estado: "ok", bloqueios: [{ alvoId: B, nome: "Bar B" }], confirmar: null };
  const desbloqueou = { acao: "desbloquear", envio: "sucesso", alvoId: A, nome: "Bar A", marcados: SEM };
  const desbloqueada = profissionalBloqueio.desbloqueada.replace("{nome}", "Bar A");

  it("desbloqueou, tocou em bloquear de novo e perdeu a resposta: não diz que está desbloqueada, e o botão fica", async () => {
    const tela = await abrir(casasBloqueadas, loaderData, [desbloqueou]);
    await tela.mandar({ intencao: "confirmar_desbloqueio", alvo: A });
    expect(tela.texto()).toContain(desbloqueada);
    await tela.mandar({ intencao: "bloquear_de_novo", alvo: A });
    ficouEmDuvida(tela.texto(), d.listaDepoisDeBloquear);
    expect(tela.texto()).not.toContain(desbloqueada);
    expect(tela.botoes()).toContain(profissionalBloqueio.bloquearDeNovo.replace("{nome}", "Bar A"));
    expect(tela.links()).toContainEqual([d.atualizarLista, "/bloqueados"]);
    expect(tela.texto()).toContain(profissionalBloqueio.avisoBloqueados);
  });

  it("já o primeiro desbloqueio que cai: a confirmação fecha, a linha fica sem confirmação e nada é afirmado", async () => {
    const tela = await abrir(casasBloqueadas, { ...loaderData, bloqueios: [{ alvoId: A, nome: "Bar A" }, ...loaderData.bloqueios], confirmar: A });
    expect(tela.texto()).toContain(profissionalBloqueio.confirmarDesbloqueio.replace("{nome}", "Bar A"));
    await tela.mandar({ intencao: "confirmar_desbloqueio", alvo: A });
    ficouEmDuvida(tela.texto(), d.listaDepoisDeDesbloquear);
    expect(tela.texto()).not.toContain(profissionalBloqueio.confirmarDesbloqueio.replace("{nome}", "Bar A"));
    expect(tela.linhas()).toEqual([`Bar A${d.naoConfirmado}${tp.desbloquear}`, `Bar B${tp.desbloquear}`]);
    for (const frase of [desbloqueada, profissionalBloqueio.erroAoConferir, tp.bloqueada]) expect(tela.texto()).not.toContain(frase);
  });

  it("lista vazia na tela: em dúvida, não diz que não há casa bloqueada", async () => {
    const tela = await abrir(casasBloqueadas, { estado: "ok", bloqueios: [], confirmar: null }, [desbloqueou]);
    await tela.mandar({ intencao: "confirmar_desbloqueio", alvo: A });
    expect(tela.texto()).toContain(tp.nenhumBloqueio);
    await tela.mandar({ intencao: "bloquear_de_novo", alvo: A });
    expect(tela.texto()).not.toContain(tp.nenhumBloqueio);
  });
});

describe("profissionais bloqueados (casa)", () => {
  const loaderData = { estado: "ok", bloqueios: [{ alvoId: B, nome: "Pessoa Sintética B" }] };

  it("desbloqueou um e o seguinte caiu: o sucesso do primeiro não se repete", async () => {
    const tela = await abrir(bloqueadosDaCasa, loaderData, [{ erro: null }]);
    await tela.mandar({ alvo: A });
    expect(tela.texto()).toContain(tc.desbloqueada);
    await tela.mandar({ alvo: B });
    ficouEmDuvida(tela.texto(), d.listaDepoisDeDesbloquear);
    expect(tela.texto()).not.toContain(tc.desbloqueada);
    expect(tela.linhas()).toEqual([`Pessoa Sintética B${d.naoConfirmado}${tc.desbloquear}`]);
  });

  it("já o primeiro que cai: nem desbloqueado, nem lista vazia afirmada", async () => {
    const tela = await abrir(bloqueadosDaCasa, { estado: "ok", bloqueios: [] });
    await tela.mandar({ alvo: A });
    ficouEmDuvida(tela.texto(), d.listaDepoisDeDesbloquear);
    expect(tela.texto()).not.toContain(tc.desbloqueada);
    expect(tela.texto()).not.toContain(tc.nenhumBloqueio);
  });
});

const lados = [
  ["a casa (quem trabalha denuncia)", denunciarCasa, tp, { alvo: A, turno: null, chave: "chave-da-tela", soBloquear: false, marcados: SEM }, "/bloqueados"],
  ["o profissional (a casa denuncia)", denunciarProfissional, tc, { alvo: A, turno: null, chave: "chave-da-tela", soBloquear: false, marcados: SEM, casa: null, volta: null }, "/casa/bloqueados"],
] as const;

describe.each(lados)("denunciar %s", (_nome, rota, t, loaderData, lista) => {
  const recusada = { protocolo: null, prazoRespostaAte: null, bloqueada: false, erro: "indisponivel", chave: "chave-do-envio", bloqueioPendente: false };
  const foiSemBloqueio = { protocolo: "ABCD1234", prazoRespostaAte: null, bloqueada: false, erro: "conta_suspensa", chave: "chave-do-envio", bloqueioPendente: true };
  const protocolo = t.denunciaEnviada.replace("{protocolo}", "ABCD1234");

  it("depois de 'não deu para enviar', o envio cai: a negativa não volta, o relato e a chave ficam", async () => {
    const tela = await abrir(rota, loaderData, [recusada]);
    await tela.mandar({ motivo: "outro" });
    expect(tela.texto()).toContain(t.resultado.indisponivel);
    const relato = tela.campo("relato");
    if (!relato) throw new Error("sem o campo do relato");
    relato.value = "Relato sintético escrito à mão";
    await tela.mandar({ motivo: "outro" });
    ficouEmDuvida(tela.texto(), d.denuncia);
    expect(tela.texto()).not.toContain(t.resultado.indisponivel);
    expect(tela.campo("relato")).toBe(relato);
    expect(relato.value).toBe("Relato sintético escrito à mão");
    expect(tela.campo("chave")?.value).toBe("chave-do-envio");
  });

  it("já o primeiro envio que cai: diz para enviar de novo, com a mesma chave", async () => {
    const tela = await abrir(rota, loaderData);
    await tela.mandar({ motivo: "outro", chave: "chave-da-tela" });
    ficouEmDuvida(tela.texto(), d.denuncia);
    expect(tela.botoes()).toContain(t.enviar);
    expect(tela.campo("chave")?.value).toBe("chave-da-tela");
    expect(tela.texto()).not.toContain(t.bloqueada);
  });

  it("denúncia com bloqueio marcado que cai: as duas ficam em dúvida, com a lista para conferir", async () => {
    const tela = await abrir(rota, loaderData);
    await tela.mandar({ motivo: "outro", bloquear: "sim" });
    ficouEmDuvida(tela.texto(), d.denunciaEBloqueio.replace("{lista}", t.bloqueados));
    expect(tela.links()).toContainEqual([t.bloqueados, lista]);
  });

  it("só bloquear que cai: não diz que bloqueou, manda conferir na lista", async () => {
    const tela = await abrir(rota, loaderData);
    await tela.mandar({ intencao: "bloquear" });
    ficouEmDuvida(tela.texto(), d.bloqueio.replace("{lista}", t.bloqueados));
    expect(tela.texto()).not.toContain(t.bloqueada);
    expect(tela.botoes()).toContain(t.soBloquear);
  });

  it("protocolo na tela e o bloqueio repetido cai: o protocolo fica, e 'não foi feito' sai", async () => {
    const tela = await abrir(rota, loaderData, [foiSemBloqueio]);
    await tela.mandar({ motivo: "outro", bloquear: "sim" });
    expect(tela.texto()).toContain(t.bloqueioFalhou.conta_suspensa);
    await tela.mandar({ intencao: "bloquear" });
    ficouEmDuvida(tela.texto(), d.bloqueio.replace("{lista}", t.bloqueados));
    expect(tela.texto()).toContain(protocolo);
    expect(tela.texto()).not.toContain(t.bloqueioFalhou.conta_suspensa);
    expect(tela.texto()).not.toContain(t.bloqueada);
    // Só o bloqueio volta a ser oferecido: a denúncia já foi.
    expect(tela.botoes()).toEqual([t.bloquearDepois]);
    expect(tela.campo("protocolo")?.value).toBe("ABCD1234");
    expect(tela.campo("chave")?.value).toBe("chave-do-envio");
  });
});
