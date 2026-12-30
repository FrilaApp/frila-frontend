/**
 * Chamada direta sem resposta: o aviso compara o que o botão do cartão mandaria, diz de quem é a dúvida no cartão da
 * pessoa, e a tentativa que ganhou resposta sai da lista. Dados sintéticos.
 */
import { act, createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { identidadeDaChamada, lerChamadaIncerta } from "../app/identidade-da-chamada";
import * as busca from "../app/rotas/contratante/busca";
import { duvidaNaCasa } from "../app/textos/envio-em-duvida-casa";
import { contratanteBusca } from "../app/textos/contratante-busca";
import { argumentos, CASA, GARCOM, ok, recusa, semResposta } from "./contratante-apoio";
import { No } from "./dom-minimo";
import { abrir, fecharTela } from "./queda-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));
vi.mock("cloudflare:workers", () => ({ env: {} }));

const tc = contratanteBusca.chamada;
const OUTRO_DIA = "e a busca é do dia";
const MARIA = "5d1c2b3a-4e5f-4a6b-8c7d-9e0f1a2b3c4d";
const JOAO = "6e2d3c4b-5f6a-4b7c-9d8e-0f1a2b3c4d5e";
const CHAVE_MARIA = "7b84c3e2-8e3b-4f9e-a0e2-1a2b3c4d5e6f";
const CHAVE_JOAO = "8c95d4f3-9f4c-4a0f-b1f3-2b3c4d5e6f7a";
const VAGA = "9da6e5a4-0a5d-4b1a-82a4-3c4d5e6f7a8b";
const casa = { id: CASA, nome: "Bar Sintético" };
const cadastro = { id: CASA, nome: "Bar Sintético", tipo: "food_service", endereco: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.7942, longitude: -47.8822 }, papel: "administrador" };
const cartao = (id: string, chave: string, nome: string, extra: Record<string, unknown> = {}) => ({ id, nome, servico: "Garçom", preco: "R$ 30,00 por hora", regioes: "Atende todo o DF", distancia: "Até 5 km da casa", reputacao: "Sem avaliações ainda", disponivel: false, chave, ...extra });
const CARTOES = [cartao(MARIA, CHAVE_MARIA, "Ana S."), cartao(JOAO, CHAVE_JOAO, "Bia S.")];
const termos = { dia: "2026-12-12", inicio: "18:00", fim: "23:00", valor: "100", responsavel_local: "Gerente Sintético", total: "sim", recado: "" };
const chamar = (quem: string, extra: Record<string, string> = {}, gesto = "chamar") => ({
  casa: CASA, funcao_id: GARCOM, regiao_id: "", chave_pelo_conteudo: "1", intencao: `${gesto}:${quem}`, proximo_cursor: "", cartoes: JSON.stringify(CARTOES), ...termos, ...extra,
});
type Lista = { estado: string; incertas?: string[]; cartoes: { id: string; chave: string; vagaId?: string }[] };
const acao = (campos: Record<string, string>) => busca.action(argumentos("/casa/busca", campos)) as unknown as Promise<Lista>;
const chaveEnviada = () => api.POST.mock.lastCall?.[1].body.chave as string;
const perfil = {
  id: MARIA, nome: "Ana S.", servico: { funcao: { id: GARCOM, nome: "Garçom", categoria: "Salão" }, unidade: "hora", valor_centavos: 3000, valor_max_centavos: null },
  regioes: [], atende_todo_df: true, distancia_faixa: "ate_5_km",
  reputacao: { positivas: 4, total: 5, taxa_comparecimento: 1, turnos_considerados: 5, turnos_realizados: 5 }, disponivel_no_horario: true,
};
const formData = (campos: Record<string, string>) => {
  const dados = new FormData();
  for (const [nome, valor] of Object.entries(campos)) dados.set(nome, valor);
  return dados;
};
const semRespostaPara = async (quem: string, extra: Record<string, string> = {}, gesto = "chamar") => {
  api.POST.mockResolvedValue(semResposta(504));
  const volta = await acao(chamar(quem, extra, gesto));
  // Sem a entrada na lista, o resto do teste não provaria nada.
  expect(volta.incertas?.length).toBeGreaterThan(0);
  return { volta, chave: chaveEnviada(), incertas: volta.incertas as string[] };
};

beforeEach(() => {
  api.GET.mockReset().mockResolvedValue(ok(cadastro));
  api.POST.mockReset();
});
afterEach(async () => fecharTela());

describe("a tentativa e a chave", () => {
  it("chamar outra pessoa nos mesmos termos é outro pedido, e a primeira continua em dúvida", async () => {
    const ana = await semRespostaPara(MARIA);
    api.POST.mockResolvedValue(ok({}));
    const bia = await acao(chamar(JOAO, { incertas: JSON.stringify(ana.incertas) }));
    expect(chaveEnviada()).not.toBe(ana.chave);
    expect(bia.incertas).toEqual(ana.incertas);
  });

  it("repetir com sucesso ou receber recusa clara tira a chamada da lista", async () => {
    const ana = await semRespostaPara(MARIA);
    api.POST.mockResolvedValue(ok({}));
    const sucesso = await acao(chamar(MARIA, { incertas: JSON.stringify(ana.incertas) }));
    expect(chaveEnviada()).toBe(ana.chave);
    expect(sucesso.incertas).toBeUndefined();
    api.POST.mockResolvedValue(recusa(409, "chamada_ja_aberta"));
    expect((await acao(chamar(MARIA, { incertas: JSON.stringify(ana.incertas) }))).incertas).toBeUndefined();
  });

  it("D115: ao chamar a mesma pessoa com outro pedido e dar certo, a dúvida anterior sobre ela some, a de outra pessoa fica, e o segundo 504 preserva a primeira", async () => {
    const ana = await semRespostaPara(MARIA);
    const duas = await semRespostaPara(JOAO, { incertas: JSON.stringify(ana.incertas) });
    expect(duas.incertas).toHaveLength(2);

    // Nova chamada para a mesma Ana S., com outros termos, dá 504: nenhuma dúvida dela pode sumir.
    const duasParaAna = await semRespostaPara(MARIA, { valor: "200", incertas: JSON.stringify(duas.incertas) });
    expect(duasParaAna.incertas.map((b) => lerChamadaIncerta(b)?.quem)).toEqual([MARIA, JOAO, MARIA]);

    // Agora a chamada para Ana S. com outros termos sai com sucesso (200 OK): só a dúvida sobre Ana S. some.
    api.POST.mockResolvedValue(ok({}));
    const sucessoComOutra = await acao(chamar(MARIA, { valor: "200", incertas: JSON.stringify(duasParaAna.incertas) }));
    expect(sucessoComOutra.incertas?.map((b) => lerChamadaIncerta(b)?.quem)).toEqual([JOAO]);

    const soAna = await acao(chamar(MARIA, { valor: "200", incertas: JSON.stringify(ana.incertas) }));
    expect(sucessoComOutra).toBeTruthy();
    expect(soAna.incertas).toBeUndefined();
  });

  it("refazer a busca devolve ao cartão a chave da tentativa, e chamar de novo usa a mesma", async () => {
    const ana = await semRespostaPara(MARIA);
    api.POST.mockResolvedValue(ok({ itens: [perfil], proximo_cursor: null }));
    const refeita = await acao({ casa: CASA, funcao_id: GARCOM, regiao_id: "", intencao: "buscar", incertas: JSON.stringify(ana.incertas) });
    expect(refeita.cartoes[0]?.chave).toBe(CHAVE_MARIA);
    api.POST.mockResolvedValue(semResposta(504));
    await acao(chamar(MARIA, { cartoes: JSON.stringify(refeita.cartoes), incertas: JSON.stringify(refeita.incertas) }));
    expect(chaveEnviada()).toBe(ana.chave);
  });

  it("seis chamadas sem resposta e uma busca nova não perdem a primeira", async () => {
    let incertas: string[] = [];
    for (const valor of ["100", "110", "120", "130", "140", "150"]) {
      incertas = (await semRespostaPara(MARIA, { valor, incertas: JSON.stringify(incertas) })).incertas;
    }
    expect(incertas).toHaveLength(6);
    api.POST.mockResolvedValue(ok({ itens: [perfil], proximo_cursor: null }));
    const refeita = await acao({ casa: CASA, funcao_id: GARCOM, regiao_id: "", intencao: "buscar", incertas: JSON.stringify(incertas) });
    expect(refeita.incertas).toEqual(incertas);
  });

  it("100 e 100,0 são o mesmo pedido, e a confirmação do valor não muda a conta", async () => {
    const primeira = await semRespostaPara(MARIA);
    const segunda = await semRespostaPara(MARIA, { valor: "100,0", incertas: JSON.stringify(primeira.incertas) });
    expect(segunda.chave).toBe(primeira.chave);
    expect(segunda.incertas).toHaveLength(1);
    const semTotal = { ...termos, casa: CASA, funcao_id: GARCOM, total: "" };
    expect(identidadeDaChamada(formData(semTotal), MARIA, undefined)).toBe(identidadeDaChamada(formData({ ...semTotal, total: "sim" }), MARIA, undefined));
  });

  it("pela vaga aberta e avulso são pedidos diferentes", () => {
    const campos = formData({ ...termos, casa: CASA, funcao_id: GARCOM });
    expect(identidadeDaChamada(campos, MARIA, VAGA)).not.toBe(identidadeDaChamada(campos, MARIA, undefined));
  });
});

/** O `FormData` de um formulário do DOM mínimo: o que o navegador faria com `new FormData(form)`, nos `input`. */
class FormDoDom extends FormData {
  constructor(formulario?: unknown) {
    super();
    if (!(formulario instanceof No)) return;
    for (const no of formulario.todos("INPUT")) {
      const campo = no as No & { value?: string; checked?: boolean; name?: string; type?: string };
      const nome = no.getAttribute("name") ?? campo.name;
      const tipo = no.getAttribute("type") ?? campo.type;
      if (nome && !((tipo === "radio" || tipo === "checkbox") && !campo.checked)) this.append(nome, String(campo.value ?? ""));
    }
  }
}

const loaderData = { casa, grupos: [], regioes: [], vaga: null, avisoDaVaga: null, catalogoIndisponivel: false, paraComparar: null, dataMinima: "2026-11-20", dataMaxima: "2027-02-01" };
const naTela = (mudancas: Record<string, unknown> = {}) => ({
  estado: "ok", filtros: { funcao_id: GARCOM, regiao_id: "", dia: "", inicio: "", fim: "" }, cartoes: CARTOES, proximoCursor: null,
  termos: { ...termos, total: false, inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false }, errosDosTermos: {}, ...mudancas,
});
const nomeDo = (no: No) => no.getAttribute("name") ?? (no as No & { name?: string }).name;
function desenhar(actionData: unknown) {
  const elemento = createElement(busca.default as unknown as ComponentType<Record<string, unknown>>, { loaderData, actionData });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/tela?casa=c1"] });
  const pagina = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return pagina;
}
async function abrirBusca(actionData: unknown) {
  const tela = await abrir(busca, loaderData, [actionData as object]);
  vi.stubGlobal("FormData", FormDoDom);
  await tela.mandar({ intencao: "conferir" });
  const formulario = tela.todos("FORM").find((no) => no.todos("INPUT").some((filho) => nomeDo(filho) === "cartoes")) as No;
  const campo = (nome: string) => formulario.todos("INPUT").find((no) => nomeDo(no) === nome) as No & { value: string };
  const digitar = async (nome: string, valor: string) => {
    const no = campo(nome);
    const doCampo = Object.entries(no).find(([chave]) => chave.startsWith("__reactProps"))?.[1] as { onChange?: (e: unknown) => void } | undefined;
    const doFormulario = Object.entries(formulario).find(([chave]) => chave.startsWith("__reactProps"))?.[1] as { onChange: () => void };
    no.value = valor;
    await act(async () => {
      doCampo?.onChange?.({ target: { value: valor } });
      doFormulario.onChange();
    });
  };
  const cartaoDe = (nome: string) => tela.linhas().find((linha) => linha.includes(nome)) ?? "";
  return { tela, digitar, cartaoDe };
}

describe("na tela", () => {
  it("a dúvida e o aviso ficam no cartão da pessoa, com o nome dela", async () => {
    const ana = await semRespostaPara(MARIA);
    expect(lerChamadaIncerta(ana.incertas[0] as string)?.quem).toBe(MARIA);
    const { tela, digitar, cartaoDe } = await abrirBusca(naTela({ incertas: ana.incertas }));
    const semResp = duvidaNaCasa.chamadaSemResposta.replace("{nome}", "Ana S.");
    const mudou = duvidaNaCasa.chamadaMudou.replace("{nome}", "Ana S.");
    expect(tela.texto()).toContain(duvidaNaCasa.busca);
    expect(cartaoDe("Ana S.")).toContain(semResp);
    expect(cartaoDe("Bia S.")).not.toContain("Ana S.");
    await digitar("valor", "100,0");
    expect(cartaoDe("Ana S.")).not.toContain(mudou);
    await digitar("valor", "200");
    expect(cartaoDe("Ana S.")).toContain(mudou);
    expect(cartaoDe("Bia S.")).not.toContain("Ana S.");
    await digitar("valor", "100");
    expect(cartaoDe("Ana S.")).not.toContain(mudou);
  });

  it("D115 na tela: chamada nova enviada com sucesso tira 'Não deu para confirmar' e 'chamadaMudou' da mesma pessoa, mantendo dúvida de outra", async () => {
    const ana = await semRespostaPara(MARIA);
    api.POST.mockResolvedValue(ok({}));
    const soAna = await acao(chamar(MARIA, { valor: "200", incertas: JSON.stringify(ana.incertas) }));
    const { tela: telaSolo, cartaoDe: cartaoSolo } = await abrirBusca(soAna);
    expect(telaSolo.texto()).not.toContain("Não deu para confirmar");
    expect(cartaoSolo("Ana S.")).toContain(tc.enviada);
    expect(cartaoSolo("Ana S.")).not.toContain(duvidaNaCasa.chamadaMudou.replace("{nome}", "Ana S."));
    expect(cartaoSolo("Ana S.")).not.toContain(duvidaNaCasa.chamadaSemResposta.replace("{nome}", "Ana S."));

    await fecharTela();
    const duas = await semRespostaPara(JOAO, { incertas: JSON.stringify(ana.incertas) });
    api.POST.mockResolvedValue(ok({}));
    const comBia = await acao(chamar(MARIA, { valor: "200", incertas: JSON.stringify(duas.incertas) }));
    const { tela: telaDuas, cartaoDe: cartaoDuas } = await abrirBusca(comBia);
    expect(telaDuas.texto()).toContain("Não deu para confirmar");
    expect(cartaoDuas("Ana S.")).toContain(tc.enviada);
    expect(cartaoDuas("Ana S.")).not.toContain(duvidaNaCasa.chamadaMudou.replace("{nome}", "Ana S."));
    expect(cartaoDuas("Bia S.")).toContain(duvidaNaCasa.chamadaMudou.replace("{nome}", "Bia S."));
  });

  it("usar a vaga fica sem resposta, e o Chamar avulso depois é outro pedido", async () => {
    api.POST.mockResolvedValue(semResposta(504));
    const pelaVaga = await acao(chamar(`${MARIA}:${VAGA}`, {}, "usar_vaga"));
    expect(pelaVaga.incertas).toHaveLength(1);
    // Cartão de uma busca refeita, sem a vaga: o botão é o Chamar avulso.
    const { cartaoDe } = await abrirBusca(naTela({ incertas: pelaVaga.incertas }));
    expect(cartaoDe("Ana S.")).toContain(duvidaNaCasa.chamadaMudou.replace("{nome}", "Ana S."));
  });

  it("página velha: o aviso leva o foco, como os outros erros", async () => {
    const { tela } = await abrirBusca(naTela({ aviso: tc.erros.formularioVelho }));
    expect(tela.texto()).toContain(tc.erros.formularioVelho);
    const caixa = tela.todos("DIV").find((no) => no.textContent === tc.erros.formularioVelho) as No & { focado?: boolean };
    expect(caixa.getAttribute("tabindex") ?? String((caixa as { tabIndex?: number }).tabIndex)).toBe("-1");
  });

  it("lista vencida no 'Ver mais': o aviso leva o foco, como as outras recusas", () => {
    const pagina = desenhar({ estado: "erro", filtros: { funcao_id: GARCOM, regiao_id: "", dia: "", inicio: "", fim: "" }, falha: "cursor_invalido" });
    const caixa = pagina.match(/<div[^>]*tabindex="-1"[^>]*>(?:(?!<\/div>).)*/)?.[0] ?? "";
    expect(caixa).toContain(contratanteBusca.erros.cursor_invalido);
  });

  it("avisa junto dos termos quando o dia deles é diferente do da busca", async () => {
    const outra = { funcao_id: GARCOM, regiao_id: "", dia: "2026-12-13", inicio: "18:00", fim: "23:00" };
    // Diz de que dia são os termos: são eles que saem.
    expect(desenhar(naTela({ filtros: outra }))).toContain("Os termos da chamada são do dia 12/12/2026, e a busca é do dia 13/12/2026.");
    expect(desenhar(naTela({ filtros: { ...outra, dia: termos.dia } }))).not.toContain(OUTRO_DIA);
    expect(desenhar(naTela())).not.toContain(OUTRO_DIA);
    const { tela, digitar } = await abrirBusca(naTela({ filtros: { ...outra, dia: termos.dia } }));
    await digitar("dia", "2026-12-14");
    expect(tela.texto()).toContain(OUTRO_DIA);
    await digitar("dia", termos.dia);
    expect(tela.texto()).not.toContain(OUTRO_DIA);
  });

  it("a conexão cai ao buscar de novo, e ninguém manda conferir chamada", async () => {
    const filtros = { casa: CASA, funcao_id: GARCOM, regiao_id: "", dia: "", inicio: "", fim: "" };
    const tela = await abrir(busca, loaderData, [{ estado: "erro", filtros, falha: "indisponivel" }]);
    await tela.mandar({ intencao: "buscar" });
    await tela.mandar({ intencao: "buscar" });
    expect(tela.texto()).not.toContain(duvidaNaCasa.busca);
  });
});

describe("o que está na tela é o que sai: oferta de vaga aberta", () => {
  const vagaAberta = () => {
    api.GET.mockImplementation(async (rota: string) => {
      if (rota === "/rpc/minhas_chamadas") return ok({ itens: [{ id: "c9", vaga_id: VAGA, funcao: { nome: "Garçom" }, inicio_em: "2026-12-12T21:00:00Z", fim_em: "2026-12-13T02:00:00Z", valor_centavos: 20000 }], proximo_cursor: null });
      if (rota === "/rpc/detalhe_chamada") return ok({ inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false });
      return ok(cadastro);
    });
  };
  const corpo = () => api.POST.mock.lastCall?.[1].body as Record<string, unknown>;
  /** Busca avulsa, "já há chamada aberta", e o botão da vaga fica sem resposta. */
  async function usarVagaSemResposta() {
    vagaAberta();
    api.POST.mockResolvedValue(recusa(409, "trabalho_ja_aberto", VAGA));
    const oferta = await acao(chamar(MARIA));
    api.POST.mockResolvedValue(semResposta(504));
    const depois = await acao(chamar(`${MARIA}:${VAGA}`, { cartoes: JSON.stringify(oferta.cartoes) }, "usar_vaga"));
    expect(corpo()).toMatchObject({ vaga_id: VAGA });
    return depois;
  }

  it("depois do 504 o botão da vaga continua, com o resumo, ao lado do Chamar", async () => {
    const depois = await usarVagaSemResposta();
    const pagina = desenhar(depois);
    expect(pagina).toContain(`value="usar_vaga:${MARIA}:${VAGA}"`);
    expect(pagina).toContain("com os termos da vaga já aberta");
    expect(pagina).toContain(`value="chamar:${MARIA}"`);
    expect(pagina).toContain(tc.incertoPelaVaga);
    expect(pagina).not.toContain(tc.erros.incerto);
  });

  it("a casa muda o dia e toca em Chamar na mesma pessoa: sai o que ela digitou, sem a vaga", async () => {
    const depois = await usarVagaSemResposta();
    api.POST.mockResolvedValue(ok({}));
    await acao(chamar(MARIA, { dia: "2026-12-14", inicio: "20:00", cartoes: JSON.stringify(depois.cartoes), incertas: JSON.stringify(depois.incertas) }));
    expect(corpo()).toMatchObject({ inicio_em: "2026-12-14T23:00:00.000Z", valor_centavos: 10000 });
    expect(corpo()).not.toHaveProperty("vaga_id");
  });

  it("o botão da vaga, tocado de novo, repete o mesmo pedido com a mesma chave", async () => {
    const depois = await usarVagaSemResposta();
    const chave = chaveEnviada();
    await acao(chamar(`${MARIA}:${VAGA}`, { dia: "2026-12-14", cartoes: JSON.stringify(depois.cartoes), incertas: JSON.stringify(depois.incertas) }, "usar_vaga"));
    expect(chaveEnviada()).toBe(chave);
    expect(corpo()).toMatchObject({ vaga_id: VAGA });
  });

  it("aviso J7 pela vaga: mostra os termos dela, e a confirmação vai pela vaga", async () => {
    vagaAberta();
    api.POST.mockResolvedValue(recusa(409, "trabalho_ja_aberto", VAGA));
    const oferta = await acao(chamar(MARIA));
    api.POST.mockResolvedValue(recusa(409, "recorrencia_nao_confirmada"));
    const j7 = await acao(chamar(`${MARIA}:${VAGA}`, { cartoes: JSON.stringify(oferta.cartoes) }, "usar_vaga"));
    const pagina = desenhar(j7);
    expect(pagina).toContain(`value="confirmar:${MARIA}:${VAGA}"`);
    expect(pagina).toContain("A confirmação vai com os termos da vaga já aberta");
    expect(pagina).not.toContain(`value="chamar:${MARIA}"`);
    api.POST.mockResolvedValue(ok({}));
    await acao(chamar(`${MARIA}:${VAGA}`, { cartoes: JSON.stringify(j7.cartoes) }, "confirmar"));
    expect(corpo()).toMatchObject({ vaga_id: VAGA, confirmo_recorrencia: true });
  });

  it("a conexão cai no botão da vaga: o Chamar aparece, e a oferta continua", async () => {
    vagaAberta();
    api.POST.mockResolvedValue(recusa(409, "trabalho_ja_aberto", VAGA));
    const oferta = await acao(chamar(MARIA));
    const tela = await abrir(busca, loaderData, [oferta]);
    vi.stubGlobal("FormData", FormDoDom);
    await tela.mandar(chamar(MARIA));
    expect(tela.botoes()).not.toContain("Chamar Ana S.");
    await tela.mandar(chamar(`${MARIA}:${VAGA}`, {}, "usar_vaga"));
    expect(tela.botoes()).toContain("Chamar Ana S.");
    expect(tela.botoes()).toContain("Chamar Ana S. com estes termos");
  });

  it("busca com campo repetido não descarta o que ficou sem resposta", async () => {
    const ana = await semRespostaPara(MARIA);
    const envio = new URLSearchParams({ casa: CASA, funcao_id: GARCOM, regiao_id: "", intencao: "buscar", dia: "", inicio: "", fim: "", incertas: JSON.stringify(ana.incertas) });
    envio.append("dia", "2026-12-12");
    const volta = await busca.action(argumentos("/casa/busca", envio as unknown as Record<string, string>));
    expect(volta).toMatchObject({ estado: "erro", falha: "cursor_invalido", incertas: ana.incertas });
  });
});

describe("aba aberta antes desta versão", () => {
  /** Como o servidor: a mesma chave devolve a chamada que já existe, aceita ou não; outra chave cria outra. */
  const servidorQueGrava = () => {
    const criadas = new Set<string>();
    api.POST.mockImplementation(async (_rota: string, opcoes: { body: { chave: string } }) => {
      criadas.add(opcoes.body.chave);
      return ok({});
    });
    return criadas;
  };

  it("reenviar depois do aceite leva a chave do cartão e recebe a mesma chamada, sem criar outra", async () => {
    const criadas = servidorQueGrava();
    // O envio de antes chegou com a chave do cartão, e a resposta se perdeu; o profissional já aceitou.
    criadas.add(CHAVE_MARIA);
    const semMarca = Object.fromEntries(Object.entries(chamar(MARIA)).filter(([campo]) => campo !== "chave_pelo_conteudo"));
    await acao(semMarca);
    expect(chaveEnviada()).toBe(CHAVE_MARIA);
    expect([...criadas]).toEqual([CHAVE_MARIA]);
  });

  it("a tela de agora manda a marca, e a chave acompanha o conteúdo", async () => {
    servidorQueGrava();
    await acao(chamar(MARIA));
    expect(chaveEnviada()).not.toBe(CHAVE_MARIA);
    expect(desenhar(naTela())).toContain('name="chave_pelo_conteudo" value="1"');
  });
});
