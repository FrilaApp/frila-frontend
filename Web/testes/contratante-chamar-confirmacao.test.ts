/**
 * "Confirmo que este é o valor total" vale para o valor que estava na tela quando a caixa foi marcada. Dados sintéticos.
 */
import { act, createElement, useState } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, createRoutesStub, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import BuscaDaCasa, { action } from "../app/rotas/contratante/busca";
import { contratanteBusca } from "../app/textos/contratante-busca";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, GARCOM, ok, recusa } from "./contratante-apoio";
import { criarJanela, FormDoDom, No } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const tc = contratanteBusca.chamada;
const { contratante } = textos;
const MARIA = "5d1c2b3a-4e5f-4a6b-8c7d-9e0f1a2b3c4d";
const VAGA = "9da6e5a4-0a5d-4b1a-82a4-3c4d5e6f7a8b";
const JOAO = "6e2d3c4b-5f6a-4b7c-9d8e-1f2a3b4c5d6e";
const cadastro = {
  id: CASA, nome: "Bar Sintético", tipo: "food_service", endereco: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto",
  ponto: { latitude: -15.7942, longitude: -47.8822 }, papel: "administrador",
};
const cartao = {
  id: MARIA, nome: "Maria S.", servico: "Garçom", preco: "R$ 30,00 por hora", regioes: "Atende todo o DF", distancia: "Até 5 km da casa",
  reputacao: "Sem avaliações ainda", disponivel: false, chave: "7b84c3e2-8e3b-4f9e-a0e2-1a2b3c4d5e6f",
};
const formulario = (extra: Record<string, string> = {}) => ({
  casa: CASA, funcao_id: GARCOM, regiao_id: "", chave_pelo_conteudo: "1", intencao: `chamar:${MARIA}`, proximo_cursor: "", cartoes: JSON.stringify([cartao]),
  dia: "2026-12-12", inicio: "18:00", fim: "23:00", valor: "200", responsavel_local: "Gerente Sintético", total: "sim", recado: "", ...extra,
});
const loaderData = { casa: { id: CASA, nome: "Bar Sintético" }, grupos: [], regioes: [], catalogoIndisponivel: false };
const chamada = ok({ id: "c1", vaga_id: VAGA, profissional_id: MARIA, estabelecimento_id: CASA, estado: "aberta", expira_em: "x", criada_em: "x" });

const responder = (envio: Record<string, string>) => action(argumentos("/casa/busca", envio));
const errosDe = (resposta: unknown) => (resposta as { errosDosTermos: Record<string, true> }).errosDosTermos;
const valorEnviado = () => api.POST.mock.lastCall?.[1].body.valor_centavos as number | undefined;

const outroCartao = { ...cartao, id: JOAO, nome: "João S.", chave: "8c95d4f3-9f4c-4a0f-b1f3-2b3c4d5e6f7a" };

/** A tela como o servidor a devolve depois de recusar a chamada: tudo preenchido e a caixa marcada. */
async function depoisDaRecusa() {
  api.POST.mockResolvedValue(recusa(422, "profissional_indisponivel", "antecedencia_insuficiente"));
  const resposta = await responder(formulario());
  api.POST.mockReset().mockResolvedValue(chamada);
  return resposta;
}

let desmontar = async () => {};
beforeEach(() => {
  api.GET.mockReset().mockImplementation(async (rota: string) => (rota === "/rpc/meu_estabelecimento" ? ok(cadastro) : recusa(500)));
  api.POST.mockReset().mockResolvedValue(chamada);
});
afterEach(async () => {
  await desmontar();
  desmontar = async () => {};
  vi.unstubAllGlobals();
});

type Campo = No & { value: string; checked: boolean };

/** A tela montada, com os efeitos e o `onChange` de verdade. */
async function abrir(actionData: unknown) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/casa/busca", () => {});
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  const { createRoot } = await import("react-dom/client");
  let chegar: (resposta: unknown) => void = () => {};
  function Tela() {
    const [dados, setDados] = useState(actionData);
    chegar = setDados;
    return createElement(BuscaDaCasa, { loaderData, actionData: dados } as never);
  }
  const roteador = createMemoryRouter([{ path: "*", Component: Tela }], { initialEntries: ["/casa/busca"] });
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = async () => {
    await act(async () => raiz.unmount());
    roteador.dispose();
  };
  const daChamada = () => corpo.todos("FORM").find((f) => f.todos("INPUT").some((no) => no.getAttribute("name") === "cartoes" || (no as No & { name?: string }).name === "cartoes")) as No;
  const campo = (nome: string) => daChamada().todos("INPUT").find((no) => (no.getAttribute("name") ?? (no as No & { name?: string }).name) === nome) as Campo;
  const aoMudar = async (alvo: Campo) => {
    const props = Object.entries(alvo).find(([nome]) => nome.startsWith("__reactProps"))?.[1] as { onChange?: (evento: unknown) => void };
    await act(async () => props.onChange?.({ target: alvo }));
  };
  /** O que o navegador faz a cada tecla e a cada toque: muda o campo e chama o `onChange` da tela (o DOM mínimo não tem eventos). */
  const digitar = async (valor: string) => {
    campo("valor").value = valor;
    await aoMudar(campo("valor"));
  };
  const marcar = async () => {
    campo("total").checked = true;
    await aoMudar(campo("total"));
  };
  /** O navegador preenche ou restaura o campo sem avisar a tela. */
  const preencherSemAvisar = (valor: string) => (campo("valor").value = valor);
  const responderNaTela = (resposta: unknown) => act(async () => chegar(resposta));
  /** O que o "Chamar" do cartão mandaria agora. */
  const enviar = async (quem = MARIA) => {
    const envio = Object.fromEntries(new FormDoDom(daChamada()) as unknown as Iterable<[string, string]>);
    return responder({ ...envio, intencao: `chamar:${quem}` });
  };
  return { digitar, enviar, marcar, preencherSemAvisar, responderNaTela, marcada: () => campo("total").checked, texto: () => corpo.textContent };
}

/** A mesma tela como página, sem JavaScript: os campos que vão no envio, com o que a pessoa mudou. */
function semScript(actionData: unknown, mudado: Record<string, string>) {
  const Stub = createRoutesStub([{ path: "/casa/busca", Component: () => createElement(BuscaDaCasa, { loaderData, actionData } as never) }]);
  const pagina = renderToStaticMarkup(createElement(Stub, { initialEntries: ["/casa/busca"] }));
  const desenhado = pagina.match(/<form\b[\s\S]*?<\/form>/g)?.find((f) => f.includes('name="cartoes"')) ?? "";
  const envio: Record<string, string> = {};
  for (const [marca] of desenhado.matchAll(/<input\b[^>]*>/g)) {
    const atributo = (nome: string) => marca.match(new RegExp(`\\s${nome}="([^"]*)"`))?.[1];
    const nome = atributo("name");
    if (!nome || (atributo("type") === "checkbox" && !/\schecked=""/.test(marca))) continue;
    envio[nome] = (atributo("value") ?? "").replaceAll("&quot;", '"').replaceAll("&amp;", "&");
  }
  const enviado: Record<string, string> = { ...envio, ...mudado, intencao: `chamar:${MARIA}` };
  return { pagina, envio: enviado };
}

describe("chamar da busca: a confirmação vale para o valor que a pessoa viu", () => {
  const semTermos = { estado: "ok", filtros: { funcao_id: GARCOM, regiao_id: "", dia: "", inicio: "", fim: "" }, cartoes: [cartao], proximoCursor: null, errosDosTermos: {},
    termos: { dia: "2026-12-12", inicio: "18:00", fim: "23:00", valor: "", responsavel_local: "Gerente Sintético", recado: "", total: false } };

  it("marcou com 200 e trocou para 2000: a caixa desmarca e a chamada é recusada com o aviso", async () => {
    const { digitar, marcar, marcada, enviar } = await abrir(semTermos);
    await digitar("200");
    await marcar();
    await digitar("2000");
    expect(marcada()).toBe(false);
    const resposta = await enviar();
    expect(errosDe(resposta)).toEqual({ total: true });
    expect(api.POST).not.toHaveBeenCalled();
    await desmontar();
    const depois = await abrir(resposta);
    expect(depois.texto()).toContain(tc.erros.total);
    expect(depois.marcada()).toBe(false);
  });

  it("confirmando de novo, vai o valor novo", async () => {
    const { digitar, marcar, enviar } = await abrir(semTermos);
    await digitar("200");
    await marcar();
    await digitar("2000");
    await marcar();
    await enviar();
    expect(valorEnviado()).toBe(200_000);
  });

  it("o mesmo valor escrito de outro jeito mantém a confirmação, tecla a tecla", async () => {
    const { digitar, marcada, enviar } = await abrir(await depoisDaRecusa());
    expect(marcada()).toBe(true);
    for (const escrita of ["200,", "200,0", "200,00", "R$ 200,00", "200"]) {
      await digitar(escrita);
      expect(marcada(), escrita).toBe(true);
    }
    await enviar();
    expect(valorEnviado()).toBe(20_000);
  });

  it("voltou da recusa com a caixa marcada: mudar o valor desmarca, e voltar ao de antes não marca sozinho", async () => {
    const { digitar, marcada } = await abrir(await depoisDaRecusa());
    await digitar("2000");
    expect(marcada()).toBe(false);
    await digitar("200");
    expect(marcada()).toBe(false);
  });

  // Cada uma é uma mudança: apagar um dígito, pôr centavos, ponto de milhar no lugar errado, apagar tudo.
  for (const outro of ["20", "200,5", "200,50", "2.000", "20.0", ""]) {
    it(`200 para "${outro}" desmarca`, async () => {
      const { digitar, marcada } = await abrir(await depoisDaRecusa());
      await digitar(outro);
      expect(marcada()).toBe(false);
    });
  }

  it("1.000 e 1000,00 são o mesmo valor", async () => {
    const { digitar, marcar, marcada, enviar } = await abrir(semTermos);
    await digitar("1.000");
    await marcar();
    await digitar("1000,00");
    expect(marcada()).toBe(true);
    await enviar();
    expect(valorEnviado()).toBe(100_000);
  });

  it("o valor trocado sem aviso à tela não leva a confirmação de antes", async () => {
    const { digitar, marcar, preencherSemAvisar, enviar, responderNaTela, marcada } = await abrir(semTermos);
    await digitar("200");
    await marcar();
    preencherSemAvisar("2000");
    const resposta = await enviar();
    expect(errosDe(resposta)).toEqual({ total: true });
    expect(api.POST).not.toHaveBeenCalled();
    await responderNaTela(resposta);
    expect(marcada()).toBe(false);
    await marcar();
    await enviar();
    expect(valorEnviado()).toBe(200_000);
  });

  it("duas chamadas que dão certo, em cartões diferentes: o segundo preço é confirmado de novo", async () => {
    const { digitar, marcar, marcada, enviar, responderNaTela, texto } = await abrir({ ...semTermos, cartoes: [cartao, outroCartao] });
    await digitar("200");
    await marcar();
    await responderNaTela(await enviar(MARIA));
    expect(valorEnviado()).toBe(20_000);
    expect(texto()).toContain(tc.enviada);
    await digitar("250");
    expect(marcada()).toBe(false);
    const semMarcar = await enviar(JOAO);
    expect(errosDe(semMarcar)).toEqual({ total: true });
    expect(api.POST).toHaveBeenCalledTimes(1);
    await responderNaTela(semMarcar);
    await marcar();
    await responderNaTela(await enviar(JOAO));
    expect(api.POST).toHaveBeenCalledTimes(2);
    expect(api.POST.mock.lastCall?.[1].body).toMatchObject({ profissional_id: JOAO, valor_centavos: 25_000 });
  });

  it("recusado por valor vazio, a caixa que estava marcada na tela desmarca", async () => {
    const { marcar, enviar, responderNaTela, marcada } = await abrir(semTermos);
    await marcar();
    const resposta = await enviar();
    expect(errosDe(resposta)).toEqual({ valor: true, total: true });
    await responderNaTela(resposta);
    expect(marcada()).toBe(false);
  });

  it("o aviso de valor fora da faixa continua acompanhando o que é digitado", async () => {
    const { digitar, texto } = await abrir(semTermos);
    expect(texto()).not.toContain(contratante.publicar.avisos.valorAlto);
    await digitar("2000,01");
    expect(texto()).toContain(contratante.publicar.avisos.valorAlto);
  });

  it("sem JavaScript, a marca que volta da recusa não vale para outro valor", async () => {
    const recusada = await depoisDaRecusa();
    const { envio } = semScript(recusada, { valor: "2000" });
    expect(envio.total).toBe("sim");
    const resposta = await responder(envio);
    expect(errosDe(resposta)).toEqual({ total: true });
    expect(api.POST).not.toHaveBeenCalled();
    // A página volta com o valor novo e a caixa desmarcada; marcando, a chamada vai.
    const { pagina, envio: deNovo } = semScript(resposta, {});
    expect(pagina).toContain(tc.erros.total);
    expect(deNovo.total).toBeUndefined();
    await responder({ ...deNovo, total: "sim" });
    expect(valorEnviado()).toBe(200_000);
  });

  for (const [nome, invalido] of [["vazio", ""], ["só com espaços", "   "], ["que não é quantia", "duzentos"]] as const) {
    it(`sem JavaScript, marcar com o valor ${nome} não confirma o preço digitado depois`, async () => {
      const marcada = await responder(semScript(semTermos, { total: "sim", valor: invalido }).envio);
      expect(errosDe(marcada)).toEqual({ valor: true });
      // A página volta desmarcada; preenchendo 200 sem tocar na caixa, nada sai.
      const volta = semScript(marcada, { valor: "200" });
      expect(volta.envio.total).toBeUndefined();
      const semMarcar = await responder(volta.envio);
      expect(errosDe(semMarcar)).toEqual({ total: true });
      expect(api.POST).not.toHaveBeenCalled();
      await responder({ ...semScript(semMarcar, {}).envio, total: "sim" });
      expect(api.POST).toHaveBeenCalledTimes(1);
      expect(valorEnviado()).toBe(20_000);
    });
  }

  it("a marca herdada presente e vazia não vale como se não houvesse marca", async () => {
    for (const valor_confirmado of ["", "   ", "duzentos"]) {
      expect(errosDe(await responder(formulario({ valor_confirmado }))), valor_confirmado).toEqual({ total: true });
    }
    expect(api.POST).not.toHaveBeenCalled();
    await responder(formulario());
    expect(valorEnviado()).toBe(20_000);
  });

  it("sem JavaScript, o mesmo valor segue confirmado", async () => {
    const recusada = await depoisDaRecusa();
    for (const valor of ["200", "200,00"]) {
      await responder(semScript(recusada, { valor }).envio);
      expect(valorEnviado(), valor).toBe(20_000);
    }
    api.POST.mockResolvedValue(recusa(422, "profissional_indisponivel", "antecedencia_insuficiente"));
    const demil = await responder(formulario({ valor: "1.000" }));
    api.POST.mockReset().mockResolvedValue(chamada);
    await responder(semScript(demil, { valor: "1000,00" }).envio);
    expect(valorEnviado()).toBe(100_000);
  });
});
