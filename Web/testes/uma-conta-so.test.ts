/**
 * Uma conta só para "é o mesmo pedido?": o aviso aparece se, e só se, há uma tentativa sem resposta diferente do que
 * seria enviado agora; a que ganhou resposta sai da lista. Dados sintéticos.
 */
import { act } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { identidadeDaEscala } from "../app/identidade-da-escala";
import { identidadeDaVaga } from "../app/identidade-da-vaga";
import { identidadeDoSuporte } from "../app/identidade-do-envio";
import * as telaDaEscala from "../app/rotas/contratante/publicar-escala";
import * as telaDaVaga from "../app/rotas/contratante/publicar-vaga";
import * as suporte from "../app/rotas/suporte";
import { ITEM_VAZIO } from "../app/servidor/contratante/escala";
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { duvidaNaConta } from "../app/textos/envio-em-duvida-pessoa";
import { duvidaAoPublicar } from "../app/textos/envio-em-duvida-publicar";
import { argumentos, CASA, CHAVE, GARCOM, ok, recusa, semResposta } from "./contratante-apoio";
import { No } from "./dom-minimo";
import { abrir, fecharTela } from "./queda-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, valorParaCompararLigado: () => false }));
vi.mock("cloudflare:workers", () => ({ env: {} }));

const casa = { id: CASA, nome: "Bar Sintético", endereco: "Rua 1", regiao: "Plano Piloto" };
const cadastro = { id: CASA, nome: "Bar Sintético", tipo: "food_service", endereco: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.7942, longitude: -47.8822 }, papel: "administrador" };
const vaga = { casa: CASA, chave: CHAVE, funcao_id: GARCOM, dia: "2026-11-23", inicio: "18:00", fim: "23:00", valor: "150", posicoes: "1", modo: "urgencia", responsavel_local: "Pessoa Sintética" };

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-11-20T12:00:00.000Z"));
  api.GET.mockReset().mockResolvedValue(ok(cadastro));
  api.POST.mockReset();
});
afterEach(async () => {
  vi.useRealTimers();
  await fecharTela();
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
const formData = (campos: Record<string, string>) => {
  const dados = new FormData();
  for (const [nome, valor] of Object.entries(campos)) dados.set(nome, valor);
  return dados;
};
describe("1: a dúvida é da intenção que caiu, não da resposta anterior", () => {
  const publicacao = { casa, grupos: [], funcoesIndisponiveis: false, chave: CHAVE, paraComparar: null, dataMinima: "2026-11-20", dataMaxima: "2027-02-01" };
  const adicionou = { erros: { evento: {}, itens: [{}, {}] }, valores: { nome: "", data: "", itens: [ITEM_VAZIO, ITEM_VAZIO] }, chave: CHAVE, versao: "v1" };

  it("escala: adicionar respondeu, a conexão cai ao remover, e ninguém manda conferir publicação", async () => {
    const tela = await abrir(telaDaEscala, publicacao, [adicionou]);
    await tela.mandar({ intencao: "adicionar" });
    await tela.mandar({ intencao: "remover:0" });
    expect(tela.texto()).not.toContain(duvidaAoPublicar.escala);
    expect(tela.texto()).not.toContain(envioEmDuvida.titulo);
  });

});

describe("2: a tentativa que ganhou resposta sai da lista", () => {
  const publicar = (campos: Record<string, string>) => telaDaVaga.action(argumentos("/painel/publicar", { ...vaga, ...campos })) as Promise<{ incertas?: string[] }>;

  it("vaga: A sem resposta, A de novo recusada com clareza, e a lista esvazia", async () => {
    api.POST.mockResolvedValue(semResposta(504));
    const primeira = await publicar({});
    expect(primeira.incertas).toHaveLength(1);
    api.POST.mockResolvedValue(recusa(422, "campo_invalido", "valor_centavos"));
    const segunda = await publicar({ incertas: JSON.stringify(primeira.incertas) });
    expect(segunda.incertas).toBeUndefined();
  });

  it("vaga: outra recusada com clareza não tira a que segue sem resposta", async () => {
    api.POST.mockResolvedValue(semResposta(504));
    const primeira = await publicar({});
    api.POST.mockResolvedValue(recusa(422, "campo_invalido", "valor_centavos"));
    const outra = await publicar({ incertas: JSON.stringify(primeira.incertas), valor: "200" });
    expect(outra.incertas).toEqual(primeira.incertas);
  });

  it("na tela, depois da resposta, mudar o formulário não acusa mais duplicação", async () => {
    const loaderData = { estado: "ok", turno: { id: "t1", funcao: "Garçom", outraParte: "Bar Sintético", horario: "domingo", local: "Rua 1" }, casa: null, chave: CHAVE };
    const incerta = identidadeDoSuporte("t1", formData({ categoria: "atraso" }));
    const tela = await abrir(suporte, loaderData, [
      { resultado: "indisponivel", chave: CHAVE, incertas: [incerta], duvida: true },
      { resultado: "limite", chave: CHAVE },
    ]);
    vi.stubGlobal("FormData", FormDoDom);
    await tela.mandar({ categoria: "atraso" });
    await tela.mandar({ categoria: "atraso" });
    const props = Object.entries(tela.todos("FORM")[0] as No).find(([nome]) => nome.startsWith("__reactProps"))?.[1] as { onChange: () => void };
    for (const no of tela.todos("INPUT")) if ((no as No & { value: string }).value === "endereco") Object.assign(no, { checked: true });
    await act(async () => props.onChange());
    expect(tela.texto()).not.toContain(duvidaNaConta.suporteMudou);
  });

  it("no suporte, o turno faz parte do pedido", () => {
    const campos = formData({ categoria: "atraso" });
    expect(identidadeDoSuporte("t1", campos)).not.toBe(identidadeDoSuporte("t2", campos));
  });
});

it("4: a promessa de não abrir dois chamados vale só sem mudar nada", () => {
  expect(duvidaNaConta.suporte).toContain("sem mudar nada");
});

describe("5: a identidade usa a mesma leitura do validador", () => {
  const publicar = (campos: Record<string, string>) => telaDaVaga.action(argumentos("/painel/publicar", { ...vaga, ...campos })) as Promise<{ incertas?: string[] }>;
  const chaveEnviada = () => api.POST.mock.lastCall?.[1].body.chave as string;

  it.each([
    ["posicoes", "1.0"],
    ["posicoes", "01"],
    ["valor", "150,0"],
    ["valor", "R$ 150"],
    ["responsavel_local", " Pessoa Sintética "],
  ])("vaga: %s digitado como %j é o mesmo pedido, com a mesma chave", async (campo, digitado) => {
    api.POST.mockResolvedValue(semResposta(504));
    const primeira = await publicar({});
    const chave = chaveEnviada();
    const segunda = await publicar({ incertas: JSON.stringify(primeira.incertas), [campo]: digitado });
    expect(chaveEnviada()).toBe(chave);
    expect(segunda.incertas).toEqual(primeira.incertas);
    expect(identidadeDaVaga(formData({ ...vaga, [campo]: digitado }))).toBe(identidadeDaVaga(formData(vaga)));
  });

  it("vaga: o que muda o pedido muda a identidade", () => {
    expect(identidadeDaVaga(formData({ ...vaga, posicoes: "2" }))).not.toBe(identidadeDaVaga(formData(vaga)));
  });

  it("escala: as posições também são lidas como no pedido", () => {
    const itens = Object.fromEntries(Object.entries(vaga).filter(([campo]) => !["casa", "chave"].includes(campo)).map(([campo, valor]) => [`vagas.0.${campo}`, valor]));
    const escala = { casa: CASA, itens: "1", nome: "Evento sintético", data: "2026-11-23", ...itens };
    expect(identidadeDaEscala(formData({ ...escala, "vagas.0.posicoes": "1.0" }))).toBe(identidadeDaEscala(formData(escala)));
    expect(identidadeDaEscala(formData({ ...escala, "vagas.0.posicoes": "2" }))).not.toBe(identidadeDaEscala(formData(escala)));
  });
});

describe("6: a caixa fica à vista enquanto houver publicação sem resposta", () => {
  const publicacao = { casa, grupos: [], funcoesIndisponiveis: false, chave: CHAVE, paraComparar: null, dataMinima: "2026-11-20", dataMaxima: "2027-02-01" };
  const resposta = { erros: { evento: {}, itens: [{}, {}] }, valores: { nome: "", data: "", itens: [ITEM_VAZIO, ITEM_VAZIO] }, chave: CHAVE };
  const incertas = [JSON.stringify(["escala", CASA, "outra"])];

  it("escala: Adicionar responde depois, e a caixa continua, também quando a conexão cai ao Remover", async () => {
    const tela = await abrir(telaDaEscala, publicacao, [
      { ...resposta, versao: "v1", incertas, duvida: true },
      { ...resposta, versao: "v2", incertas },
    ]);
    vi.stubGlobal("FormData", FormDoDom);
    await tela.mandar({ intencao: "publicar" });
    await tela.mandar({ intencao: "adicionar" });
    expect(tela.texto()).toContain(duvidaAoPublicar.escala);
    await tela.mandar({ intencao: "remover:0" });
    expect(tela.texto()).toContain(duvidaAoPublicar.escala);
  });

  it("escala: o envio que caiu no navegador também segue à vista depois de o Adicionar responder", async () => {
    const tela = await abrir(telaDaEscala, publicacao, [null, { ...resposta, versao: "v2", incertas }]);
    vi.stubGlobal("FormData", FormDoDom);
    await tela.mandar({ intencao: "publicar" });
    await tela.mandar({ intencao: "adicionar" });
    expect(tela.texto()).toContain(duvidaAoPublicar.escala);
  });
});
