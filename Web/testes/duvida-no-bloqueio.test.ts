/**
 * Denúncia e bloqueio com o envio que cai. A pessoa nunca pode achar que bloqueou sem ter bloqueado, nem que a
 * denúncia não foi quando foi. As telas de verdade, com o middleware de verdade; dados sintéticos.
 */
import { readFileSync } from "node:fs";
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
async function abrir(rota: Rota, loaderData: unknown, respostas: (object | null)[] = []) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/tela", () => {});
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  Object.assign(documento, { oninput: null });
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  const enviar = vi.fn<() => unknown>(() => {
    throw new TypeError("Failed to fetch");
  });
  // `null` numa posição: aquele envio também cai.
  for (const resposta of respostas) {
    enviar.mockImplementationOnce(() => {
      if (resposta === null) throw new TypeError("Failed to fetch");
      return resposta;
    });
  }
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
  /** Digita no campo como a pessoa: o DOM mínimo não dispara eventos, então chama o `onChange` que o React pôs nele. */
  const digitar = async (no: No, valor: string) => {
    const props = Object.entries(no).find(([nome]) => nome.startsWith("__reactProps"))?.[1] as { onChange?: (evento: unknown) => void } | undefined;
    if (!props?.onChange) throw new Error("o campo não acompanha o que é digitado");
    (no as No & { value: string }).value = valor;
    await act(async () => props.onChange?.({ target: { value: valor } }));
  };
  return {
    mandar,
    digitar,
    radio: (valor: string) => corpo.todos("INPUT").find((el) => nomeDo(el) === "motivo" && (el as No & { value: string }).value === valor),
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
    // Como o navegador: vai o que está no formulário, com a chave dele.
    await tela.mandar({ motivo: "outro", relato: relato.value, chave: tela.campo("chave")?.value ?? "" });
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

describe.each(lados)("mudar a denúncia depois da queda: %s", (_nome, rota, t, loaderData) => {
  const relato = "Relato sintético do que houve";
  const outro = `${relato}, e mais uma coisa`;

  /** A tela depois de um primeiro envio que caiu. Cada `enviar` manda o que está no formulário, com a chave dele. */
  async function caiuUmaVez(extra: Record<string, string> = {}) {
    const tela = await abrir(rota, loaderData);
    const campos = () => ({ alvo: A, turno: "", motivo: "outro", relato: tela.campo("relato")?.value ?? "", chave: tela.campo("chave")?.value ?? "", ...extra });
    const chave = () => tela.campo("chave")?.value;
    const digitar = async (valor: string) => {
      const campo = tela.campo("relato");
      if (!campo) throw new Error("sem o campo do relato");
      await tela.digitar(campo, valor);
    };
    await tela.mandar({ ...campos(), relato });
    await digitar(relato);
    return { tela, chave, digitar, enviar: () => tela.mandar(campos()) };
  }

  it("sem mudar nada: a mesma chave, e a denúncia não duplica", async () => {
    const { tela, chave } = await caiuUmaVez();
    expect(chave()).toBe("chave-da-tela");
    expect(tela.texto()).toContain(d.denuncia);
    expect(tela.texto()).not.toContain(d.mudou);
  });

  it("mudou o relato: chave nova, e a tela diz que vai como outra; voltou ao texto enviado, volta a chave", async () => {
    const { tela, chave, digitar } = await caiuUmaVez();
    await digitar(outro);
    const nova = chave();
    expect(nova).not.toBe("chave-da-tela");
    expect(nova).toMatch(/^[0-9a-f-]{36}$/);
    expect(tela.texto()).toContain(d.mudou);
    expect(tela.texto()).not.toContain(d.denuncia);
    await digitar(`${outro} ainda`);
    expect(chave()).toBe(nova);
    await digitar(`  ${relato}  `);
    expect(chave()).toBe("chave-da-tela");
    expect(tela.texto()).toContain(d.denuncia);
    expect(tela.texto()).not.toContain(d.mudou);
  });

  it("mudou só o motivo: também é outra denúncia", async () => {
    const { tela, chave } = await caiuUmaVez();
    const assedio = tela.radio("assedio");
    if (!assedio) throw new Error("sem o motivo");
    await tela.digitar(assedio, "assedio");
    expect(chave()).not.toBe("chave-da-tela");
    expect(tela.texto()).toContain(d.mudou);
  });

  it("enviou a nova e caiu de novo: cada texto fica com a sua chave, e um terceiro ganha outra", async () => {
    const { tela, chave, digitar, enviar } = await caiuUmaVez();
    await digitar(outro);
    const segunda = chave();
    await enviar();
    expect(chave()).toBe(segunda);
    expect(tela.texto()).toContain(d.denuncia);
    await digitar(relato);
    expect(chave()).toBe("chave-da-tela");
    await digitar(outro);
    expect(chave()).toBe(segunda);
    await digitar("Um terceiro relato sintético");
    expect([segunda, "chave-da-tela"]).not.toContain(chave());
  });

  it("com o bloqueio marcado: avisa que a denúncia é nova e ainda manda conferir o bloqueio", async () => {
    const { tela, digitar } = await caiuUmaVez({ bloquear: "sim" });
    await digitar(outro);
    expect(tela.texto()).toContain(`${d.mudou} ${d.confiraOBloqueio.replace("{lista}", t.bloqueados)}`);
  });

  it("se o que caiu foi só o bloqueio, escrever uma denúncia não é mudar nada", async () => {
    const tela = await abrir(rota, loaderData);
    await tela.mandar({ intencao: "bloquear" });
    const campo = tela.campo("relato");
    if (!campo) throw new Error("sem o campo do relato");
    await tela.digitar(campo, outro);
    expect(tela.texto()).not.toContain(d.mudou);
    expect(tela.campo("chave")?.value).toBe("chave-da-tela");
  });
});

// A chave nasce com a tela: em outra aba, ou saindo e voltando, é outra. A frase não pode prometer mais que isso.
it("a promessa de não duplicar vale só para o formulário aberto, na denúncia e no suporte, e nada fica guardado no navegador", async () => {
  const tela = await abrir(denunciarCasa, lados[0][3]);
  await tela.mandar({ motivo: "outro" });
  expect(tela.texto()).toContain(
    "Envie de novo por esta tela, sem sair nem recarregar: assim a denúncia não duplica. Se você já saiu, pode enviar outra vez mesmo assim: a equipe junta as duas.",
  );
  const ler = (arquivo: string) => readFileSync(new URL(`../app/${arquivo}`, import.meta.url), "utf8");
  expect(ler("textos/envio-em-duvida-pessoa.ts")).toContain("Envie de novo por esta tela, sem sair nem recarregar: assim não abre dois chamados.");
  for (const arquivo of ["rotas/moderacao.tsx", "rotas/suporte.tsx", "componentes/envio-em-duvida.tsx"]) expect(ler(arquivo), arquivo).not.toMatch(/localStorage|sessionStorage|indexedDB/);
});

describe.each(lados)("a dúvida do bloqueio não se perde: %s", (_nome, rota, t, loaderData, lista) => {
  const frase = d.bloqueio.replace("{lista}", t.bloqueados);
  const semBloqueio = { protocolo: "ABCD1234", prazoRespostaAte: null, bloqueada: false, erro: null, chave: "chave-do-envio", bloqueioPendente: false };

  it("desmarcou o bloqueio, repetiu e caiu de novo: continua mandando conferir na lista", async () => {
    const tela = await abrir(rota, loaderData);
    await tela.mandar({ motivo: "outro", bloquear: "sim" });
    await tela.mandar({ motivo: "outro" });
    expect(tela.texto()).toContain(d.denunciaEBloqueio.replace("{lista}", t.bloqueados));
    expect(tela.links()).toContainEqual([t.bloqueados, lista]);
  });

  it("a denúncia repetida sem o bloqueio deu certo: o caminho para conferir o bloqueio continua", async () => {
    const tela = await abrir(rota, loaderData, [null, semBloqueio]);
    await tela.mandar({ motivo: "outro", bloquear: "sim" });
    await tela.mandar({ motivo: "outro" });
    expect(tela.texto()).toContain(t.denunciaEnviada.replace("{protocolo}", "ABCD1234"));
    expect(tela.texto()).toContain(frase);
    // Um na caixa e o de sempre, no fim da tela.
    expect(tela.links().filter(([rotulo]) => rotulo === t.bloqueados)).toHaveLength(2);
    expect(tela.texto()).not.toContain(t.bloqueada);
  });

  it.each([
    ["bloqueou", { ...semBloqueio, bloqueada: true }],
    ["recusou com motivo", { ...semBloqueio, erro: "conta_suspensa", bloqueioPendente: true }],
  ])("o servidor respondeu sobre o bloqueio (%s): a dúvida sai", async (_caso, resposta) => {
    const tela = await abrir(rota, loaderData, [null, resposta]);
    await tela.mandar({ motivo: "outro", bloquear: "sim" });
    await tela.mandar({ motivo: "outro", bloquear: "sim" });
    expect(tela.texto()).not.toContain(frase);
  });
});
