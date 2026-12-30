import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import BuscaDaCasa, { action } from "../app/rotas/contratante/busca";
import { contratanteBusca } from "../app/textos/contratante-busca";
import { argumentos, CASA, GARCOM, ok, recusa, redirecionamento, semResposta } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const tc = contratanteBusca.chamada;
const MARIA = "5d1c2b3a-4e5f-4a6b-8c7d-9e0f1a2b3c4d";
const JOAO = "6e2d3c4b-5f6a-4b7c-9d8e-0f1a2b3c4d5e";
const CHAVE_MARIA = "7b84c3e2-8e3b-4f9e-a0e2-1a2b3c4d5e6f";
const CHAVE_JOAO = "8c95d4f3-9f4c-4a0f-b1f3-2b3c4d5e6f7a";
const VAGA = "9da6e5a4-0a5d-4b1a-82a4-3c4d5e6f7a8b";
const cadastro = {
  id: CASA, nome: "Bar Sintético", tipo: "food_service", endereco: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto",
  ponto: { latitude: -15.7942, longitude: -47.8822 }, papel: "administrador",
};
const cartao = (id: string, chave: string, extra: Record<string, unknown> = {}) => ({
  id, nome: "Pessoa S.", servico: "Garçom", preco: "R$ 30,00 por hora", regioes: "Atende todo o DF", distancia: "Até 5 km da casa",
  reputacao: "Sem avaliações ainda", disponivel: false, chave, ...extra,
});
const termos = { dia: "2026-12-12", inicio: "18:00", fim: "23:00", valor: "180", responsavel_local: "Gerente Sintético", total: "sim", inclui_refeicao: "sim", recado: "" };
const formulario = (intencao: string, extra: Record<string, string> = {}) => ({
  casa: CASA, funcao_id: GARCOM, regiao_id: "", chave_pelo_conteudo: "1", intencao, proximo_cursor: "",
  cartoes: JSON.stringify([cartao(MARIA, CHAVE_MARIA), cartao(JOAO, CHAVE_JOAO)]),
  ...termos, ...extra,
});
/** A chave que foi no último pedido. */
const chaveEnviada = () => api.POST.mock.lastCall?.[1].body.chave as string;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-8[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const chamada = ok({ id: "c1", vaga_id: VAGA, profissional_id: MARIA, estabelecimento_id: CASA, estado: "aberta", expira_em: "x", criada_em: "x" });

function servidor(post: unknown = chamada, get: Record<string, unknown> = {}) {
  api.GET.mockImplementation(async (caminho: string) => ({ "/rpc/meu_estabelecimento": ok(cadastro), ...get })[caminho] ?? recusa(500));
  api.POST.mockResolvedValue(post);
}
async function lista(promessa: Promise<unknown>) {
  const retorno = (await promessa) as { estado: string; cartoes: Array<{ id: string; situacao?: { tipo: string; motivo?: string }; oferta?: { vagaId: string; termos: string } }>; errosDosTermos: Record<string, true> };
  if (retorno.estado !== "ok") throw new Error("esperava a lista");
  return retorno;
}

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

describe("chamar da busca", () => {
  it("chama com o trabalho completo no endereço da casa, a chave do cartão e a função da busca", async () => {
    servidor();
    const retorno = await lista(action(argumentos("/casa/busca", formulario(`chamar:${MARIA}`))));
    const [caminho, { body }] = api.POST.mock.calls[0] ?? [];
    expect(caminho).toBe("/rpc/chamar_profissional");
    expect(body).toEqual({
      chave: expect.stringMatching(UUID), profissional_id: MARIA, estabelecimento_id: CASA, funcao_id: GARCOM,
      local: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto", ponto: cadastro.ponto,
      inicio_em: "2026-12-12T21:00:00.000Z", fim_em: "2026-12-13T02:00:00.000Z", valor_centavos: 18000, responsavel_local: "Gerente Sintético",
      inclui_refeicao: true, inclui_transporte: false, exige_material_proprio: false,
    });
    expect(retorno.cartoes.find((c) => c.id === MARIA)?.situacao).toEqual({ tipo: "enviada" });
    expect(retorno.cartoes.find((c) => c.id === JOAO)?.situacao).toBeUndefined();
  });

  it("termos faltando não chegam ao servidor; o Enter (conferir) não chama ninguém", async () => {
    servidor();
    const retorno = await lista(action(argumentos("/casa/busca", formulario(`chamar:${MARIA}`, { valor: "", total: "", responsavel_local: "", recado: "x".repeat(301) }))));
    expect(retorno.errosDosTermos).toEqual({ valor: true, total: true, responsavel_local: true, recado: true });
    await lista(action(argumentos("/casa/busca", formulario("conferir"))));
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("trabalho já aberto: mostra os termos da vaga aberta e só repete pelo vaga_id quando a casa confirma", async () => {
    servidor(recusa(409, "trabalho_ja_aberto", VAGA), {
      "/rpc/minhas_chamadas": ok({ itens: [{ id: "c9", vaga_id: VAGA, funcao: { nome: "Garçom" }, inicio_em: "2026-12-12T21:00:00Z", fim_em: "2026-12-13T02:00:00Z", valor_centavos: 20000 }], proximo_cursor: null }),
      "/rpc/detalhe_chamada": ok({ inclui_refeicao: true, inclui_transporte: true, exige_material_proprio: false }),
    });
    const aviso = await lista(action(argumentos("/casa/busca", formulario(`chamar:${JOAO}`))));
    const oferecida = aviso.cartoes.find((c) => c.id === JOAO);
    expect(oferecida?.situacao).toEqual({ tipo: "vaga_aberta" });
    expect(oferecida?.oferta).toMatchObject({ vagaId: VAGA });
    expect(oferecida?.oferta?.termos).toContain("refeição e transporte inclusos");
    expect(api.POST).toHaveBeenCalledTimes(1);

    servidor();
    const confirmado = await lista(action(argumentos("/casa/busca", formulario(`usar_vaga:${JOAO}:${VAGA}`, { valor: "" }))));
    expect(api.POST.mock.lastCall?.[1].body).toEqual({ chave: expect.stringMatching(UUID), profissional_id: JOAO, estabelecimento_id: CASA, vaga_id: VAGA });
    expect(confirmado.cartoes.find((c) => c.id === JOAO)?.situacao).toEqual({ tipo: "enviada" });
  });

  it("sem achar os termos da vaga aberta, nada se repete", async () => {
    servidor(recusa(409, "trabalho_ja_aberto", VAGA), { "/rpc/minhas_chamadas": ok({ itens: [], proximo_cursor: null }) });
    const retorno = await lista(action(argumentos("/casa/busca", formulario(`chamar:${JOAO}`))));
    expect(retorno.cartoes.find((c) => c.id === JOAO)?.situacao).toEqual({ tipo: "vaga_aberta_sem_termos" });
    expect(api.POST).toHaveBeenCalledTimes(1);
  });

  it("recorrência (J7): pede o aviso e reenvia com a confirmação e a mesma chave", async () => {
    servidor(recusa(409, "recorrencia_nao_confirmada"));
    const aviso = await lista(action(argumentos("/casa/busca", formulario(`chamar:${MARIA}`))));
    expect(aviso.cartoes.find((c) => c.id === MARIA)?.situacao).toEqual({ tipo: "recorrencia" });
    const antes = chaveEnviada();
    servidor();
    await lista(action(argumentos("/casa/busca", formulario(`confirmar:${MARIA}`))));
    expect(api.POST.mock.lastCall?.[1].body).toMatchObject({ chave: antes, confirmo_recorrencia: true });
  });

  it("traduz cada recusa; rede ou 5xx sem código é envio incerto (a mesma chave conclui)", async () => {
    const com = async (resposta: unknown) => {
      servidor(resposta);
      const retorno = await lista(action(argumentos("/casa/busca", formulario(`chamar:${MARIA}`))));
      return retorno.cartoes.find((c) => c.id === MARIA)?.situacao;
    };
    expect(await com(recusa(409, "chamada_ja_aberta"))).toEqual({ tipo: "falha", motivo: "ja_aberta" });
    expect(await com(recusa(422, "profissional_indisponivel", "antecedencia_insuficiente"))).toEqual({ tipo: "falha", motivo: "antecedencia" });
    expect(await com(recusa(422, "profissional_indisponivel", "nao_aceita_chamadas"))).toEqual({ tipo: "falha", motivo: "indisponivel_para_chamada" });
    expect(await com(recusa(422, "limite_de_chamadas", "abertas"))).toEqual({ tipo: "falha", motivo: "limite" });
    expect(await com(recusa(403, "sem_permissao", "termos_pendentes"))).toEqual({ tipo: "falha", motivo: "termos_pendentes" });
    expect(await com(recusa(404, "nao_encontrado"))).toEqual({ tipo: "falha", motivo: "nao_encontrado" });
    expect(await com(recusa(422, "campo_invalido", "recado"))).toEqual({ tipo: "falha", motivo: "recado" });
    // Antes: "Este profissional não está disponível para esta chamada", por causa de um telefone no nome.
    expect(await com(recusa(422, "campo_invalido", "responsavel_local"))).toEqual({ tipo: "falha", motivo: "responsavel" });
    expect(tc.erros.responsavel).toMatch(/telefone/);
    expect(await com(semResposta(503))).toEqual({ tipo: "falha", motivo: "incerto" });
    expect(await com(ok(null))).toEqual({ tipo: "falha", motivo: "incerto" });
    // Só o código que a operação devolve é recusa. 5xx com código e código desconhecido não provam nada, e nenhum dos
    // dois diz que o profissional não está disponível.
    expect(await com(recusa(503, "XX000"))).toEqual({ tipo: "falha", motivo: "incerto" });
    expect(await com(recusa(422, "codigo_novo"))).toEqual({ tipo: "falha", motivo: "incerto" });
    expect(await com(recusa(422, "campo_invalido", "outro_campo"))).toEqual({ tipo: "falha", motivo: "recusada" });
    expect(tc.erros.recusada).toMatch(/não foi enviada/);
    expect(tc.erros.incerto).toContain("Chamar de novo");
    servidor(recusa(401));
    expect(await redirecionamento(action(argumentos("/casa/busca", formulario(`chamar:${MARIA}`))))).toBe("/entrar");
  });

  // Repetir nunca adianta, e a web não tem onde editar o endereço da casa: diz o que falta e leva a quem completa.
  it("casa sem endereço: não pede para tentar de novo, e o que foi digitado continua", async () => {
    servidor(recusa(422, "campo_obrigatorio", "local"));
    const retorno = await lista(action(argumentos("/casa/busca", formulario(`chamar:${MARIA}`, { recado: "Entrar pelos fundos" }))));
    expect(retorno.cartoes.find((c) => c.id === MARIA)?.situacao).toEqual({ tipo: "falha", motivo: "casa_sem_endereco" });
    const loaderData = { casa: { id: CASA, nome: "Bar Sintético" }, grupos: [], regioes: [], catalogoIndisponivel: false };
    const Stub = createRoutesStub([{ path: "/casa/busca", Component: () => createElement(BuscaDaCasa, { loaderData, actionData: retorno } as never) }]);
    const pagina = renderToStaticMarkup(createElement(Stub, { initialEntries: ["/casa/busca"] }));
    expect(pagina).toMatch(new RegExp(`<p>${tc.erros.casa_sem_endereco}</p><a href="mailto:suporte@frilabr.com"`));
    expect(pagina).not.toContain(tc.erros.recusada);
    for (const digitado of ['value="180"', 'value="Gerente Sintético"', ">Entrar pelos fundos</textarea>"]) expect(pagina).toContain(digitado);
  });

  it("os mesmos termos repetem a chave; mudou o que o servidor grava, a chave é outra", async () => {
    const chaveCom = async (extra: Record<string, string> = {}, quem = MARIA) => {
      // A resposta perdida: a chamada pode ter sido criada com o que foi.
      servidor(recusa(503, "XX000"));
      await lista(action(argumentos("/casa/busca", formulario(`chamar:${quem}`, extra))));
      return chaveEnviada();
    };
    const primeira = await chaveCom();
    expect(primeira).not.toBe(CHAVE_MARIA);
    expect(await chaveCom()).toBe(primeira);
    // O que é só jeito de digitar não muda o que o servidor grava.
    expect(await chaveCom({ valor: "180,00", recado: "  " })).toBe(primeira);
    const mudancas: Record<string, string>[] = [{ valor: "200" }, { dia: "2026-12-13" }, { inicio: "19:00" }, { fim: "23:30" }, { recado: "Chegar pela porta dos fundos" }, { responsavel_local: "Outra Pessoa" }, { inclui_transporte: "sim" }];
    const vistas = new Set([primeira]);
    for (const mudanca of mudancas) vistas.add(await chaveCom(mudanca));
    expect(vistas.size).toBe(mudancas.length + 1);
    // Voltar aos termos do primeiro envio volta à chave dele.
    expect(await chaveCom()).toBe(primeira);
    expect(await chaveCom({}, JOAO)).not.toBe(primeira);
  });

  it("pela vaga aberta, só o recado muda a chave", async () => {
    const chaveCom = async (extra: Record<string, string>) => {
      servidor(recusa(503, "XX000"));
      await lista(action(argumentos("/casa/busca", formulario(`usar_vaga:${MARIA}:${VAGA}`, extra))));
      return chaveEnviada();
    };
    const primeira = await chaveCom({ recado: "Chegar cedo" });
    // Os termos são os da vaga: o que está nos campos não vai.
    expect(await chaveCom({ recado: "Chegar cedo", valor: "999" })).toBe(primeira);
    expect(await chaveCom({ recado: "Chegar tarde" })).not.toBe(primeira);
  });

  it("lista adulterada (id ou chave que não é uuid) não chama ninguém", async () => {
    servidor();
    const adulterada = formulario(`chamar:${MARIA}`, { cartoes: JSON.stringify([cartao(MARIA, "nao-e-chave")]) });
    expect(await action(argumentos("/casa/busca", adulterada))).toMatchObject({ estado: "erro", falha: "cursor_invalido" });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("quem já recebeu a chamada não é chamado de novo pela tela", async () => {
    servidor();
    const enviada = formulario(`chamar:${MARIA}`, { cartoes: JSON.stringify([cartao(MARIA, CHAVE_MARIA, { situacao: { tipo: "enviada" } })]) });
    await lista(action(argumentos("/casa/busca", enviada)));
    expect(api.POST).not.toHaveBeenCalled();
  });
});

/**
 * O que o navegador enviaria do formulário de chamada desenhado depois de uma busca: todos os campos, na ordem da tela,
 * com o que a pessoa digitou nos visíveis. É a única forma de pegar campo repetido.
 */
async function daTela(horarioDaBusca: Record<string, string>, digitado: Record<string, string> = {}) {
  servidor(ok({ itens: [perfil], proximo_cursor: null }));
  const busca = await action(argumentos("/casa/busca", { casa: CASA, funcao_id: GARCOM, regiao_id: "", intencao: "buscar", ...horarioDaBusca }));
  const loaderData = { casa: { id: CASA, nome: "Bar Sintético" }, grupos: [], regioes: [], catalogoIndisponivel: false };
  const Stub = createRoutesStub([{ path: "/casa/busca", Component: () => createElement(BuscaDaCasa, { loaderData, actionData: busca } as never) }]);
  const pagina = renderToStaticMarkup(createElement(Stub, { initialEntries: ["/casa/busca"] }));
  const desenhado = pagina.match(/<form\b[\s\S]*?<\/form>/g)?.find((f) => f.includes('name="cartoes"')) ?? "";
  const semEntidades = (v: string) => v.replaceAll("&quot;", '"').replaceAll("&#x27;", "'").replaceAll("&amp;", "&");
  const nomes: string[] = [];
  const envio = new URLSearchParams();
  for (const [marca] of desenhado.matchAll(/<(input|textarea)\b[^>]*>/g)) {
    const atributo = (nome: string) => marca.match(new RegExp(`\\s${nome}="([^"]*)"`))?.[1];
    const nome = atributo("name");
    if (!nome) continue;
    nomes.push(nome);
    if (atributo("type") === "checkbox" && !(nome in digitado) && !/\schecked=""/.test(marca)) continue;
    envio.append(nome, digitado[nome] !== undefined && atributo("type") !== "hidden" ? digitado[nome] : semEntidades(atributo("value") ?? ""));
  }
  const quem = String((busca as { cartoes: { id: string }[] }).cartoes[0]?.id);
  envio.append("intencao", `chamar:${quem}`);
  return { envio, nomes };
}
const perfil = {
  id: MARIA, nome: "Maria S.", servico: { funcao: { id: GARCOM, nome: "Garçom", categoria: "Salão" }, unidade: "hora", valor_centavos: 3000, valor_max_centavos: null },
  regioes: [], atende_todo_df: true, distancia_faixa: "ate_5_km",
  reputacao: { positivas: 4, total: 5, taxa_comparecimento: 1, turnos_considerados: 5, turnos_realizados: 5 }, disponivel_no_horario: true,
};
const DIGITADO = { dia: "2026-12-30", inicio: "19:00", fim: "23:30", valor: "210", responsavel_local: "Gerente Sintético", total: "sim" };
const DA_BUSCA = { dia: "2026-12-29", inicio: "18:00", fim: "23:00" };
const enviar = (envio: URLSearchParams) => action(argumentos("/casa/busca", envio as unknown as Record<string, string>));
const corpoEnviado = async (envio: URLSearchParams) => {
  servidor();
  await enviar(envio);
  return api.POST.mock.lastCall?.[1].body as Record<string, unknown> | undefined;
};

describe("chamar da busca: vai o que está nos termos", () => {
  const DOS_TERMOS = { inicio_em: "2026-12-30T22:00:00.000Z", fim_em: "2026-12-31T02:30:00.000Z" };

  it("busca sem horário, termos preenchidos: chama", async () => {
    const { envio } = await daTela({ dia: "", inicio: "", fim: "" }, DIGITADO);
    expect(await corpoEnviado(envio)).toMatchObject(DOS_TERMOS);
  });

  it("busca com horário, termos mudados: sai o dos termos", async () => {
    const { envio } = await daTela(DA_BUSCA, DIGITADO);
    expect(await corpoEnviado(envio)).toMatchObject(DOS_TERMOS);
  });

  it("termos iguais à busca: sai o mesmo horário", async () => {
    const { envio } = await daTela(DA_BUSCA, { ...DIGITADO, ...DA_BUSCA });
    expect(await corpoEnviado(envio)).toMatchObject({ inicio_em: "2026-12-29T21:00:00.000Z", fim_em: "2026-12-30T02:00:00.000Z" });
  });

  it("valor, responsável e local são os do pedido na tela, e a função é a da busca", async () => {
    const { envio } = await daTela(DA_BUSCA, DIGITADO);
    expect(await corpoEnviado(envio)).toMatchObject({ valor_centavos: 21000, responsavel_local: "Gerente Sintético", local: cadastro.endereco, funcao_id: GARCOM });
  });

  it("o formulário não repete campo", async () => {
    const { nomes } = await daTela(DA_BUSCA);
    expect(nomes).toEqual([...new Set(nomes)]);
    expect(nomes).toEqual(expect.arrayContaining(["funcao_id", "dia", "inicio", "fim", "busca_dia", "busca_inicio", "busca_fim"]));
  });

  it("campo do pedido repetido é recusado: não vale o primeiro nem o último", async () => {
    for (const campo of ["dia", "inicio", "fim", "valor", "responsavel_local", "funcao_id"]) {
      const { envio } = await daTela(DA_BUSCA, DIGITADO);
      envio.append(campo, envio.get(campo) ?? "");
      servidor();
      api.POST.mockClear();
      expect(await enviar(envio)).toMatchObject({ estado: "ok", aviso: tc.erros.formularioVelho });
      expect(api.POST).not.toHaveBeenCalled();
    }
  });

  it("depois de chamar, o horário da busca continua para a página seguinte", async () => {
    const { envio } = await daTela(DA_BUSCA, DIGITADO);
    servidor();
    expect(await enviar(envio)).toMatchObject({ filtros: DA_BUSCA, termos: { dia: DIGITADO.dia, inicio: DIGITADO.inicio, fim: DIGITADO.fim } });
  });
});

describe("chamar da busca: aviso não bloqueante da faixa (B-124)", () => {
  const renderizar = (valor: string) => {
    const loaderData = { casa: { id: CASA, nome: "Bar Sintético" }, grupos: [], regioes: [], catalogoIndisponivel: false };
    const actionData = {
      estado: "ok" as const,
      filtros: { funcao_id: GARCOM, regiao_id: "", dia: "", inicio: "", fim: "" },
      cartoes: [cartao(MARIA, CHAVE_MARIA)],
      proximoCursor: null,
      termos: {
        dia: "2026-12-12", inicio: "18:00", fim: "23:00", valor, responsavel_local: "Gerente Sintético",
        recado: "", total: true, inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false,
      },
      errosDosTermos: {},
    };
    const Stub = createRoutesStub([{ path: "/casa/busca", Component: () => createElement(BuscaDaCasa, { loaderData, actionData } as never) }]);
    return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/casa/busca"] }));
  };

  it("chama com valor positivo fora da faixa de referência e continua recusando 0 e negativo", async () => {
    for (const valor of ["0,01", "49,99", "2000,01", "1000000"]) {
      api.POST.mockReset();
      servidor();
      const retorno = await lista(action(argumentos("/casa/busca", formulario(`chamar:${MARIA}`, { valor }))));
      expect(retorno.cartoes.find((c) => c.id === MARIA)?.situacao).toEqual({ tipo: "enviada" });
      expect(api.POST).toHaveBeenCalledTimes(1);
    }
    for (const valor of ["0", "-10"]) {
      api.POST.mockReset();
      servidor();
      const retorno = await lista(action(argumentos("/casa/busca", formulario(`chamar:${MARIA}`, { valor }))));
      expect(retorno.errosDosTermos).toEqual({ valor: true });
      expect(api.POST).not.toHaveBeenCalled();
    }
  });

  it("mostra o aviso exato para valor baixo/alto sem desabilitar o botão de chamar", () => {
    const botaoDeChamar = new RegExp(`<button[^>]*value="chamar:${MARIA}"[^>]*>Chamar Pessoa S\\.</button>`);
    for (const [valor, esperado] of [["49,99", "Valor muito baixo."], ["2000,01", "Valor muito alto, confira."]] as const) {
      const html = renderizar(valor);
      expect(html).toContain(esperado);
      const botao = html.match(botaoDeChamar)?.[0];
      expect(botao).toBeTruthy();
      expect(botao).not.toMatch(/\sdisabled(?=[\s=>])/);
    }
    for (const valor of ["50", "2000", "", "0"]) {
      const html = renderizar(valor);
      expect(html).not.toContain("Valor muito baixo.");
      expect(html).not.toContain("Valor muito alto, confira.");
    }
  });
});
