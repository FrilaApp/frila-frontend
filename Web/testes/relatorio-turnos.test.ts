import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import Relatorio, { loader } from "../app/rotas/conta/relatorio";
import { falhaAoLer } from "../app/textos/falha-ao-ler";
import { relatorioTurnos } from "../app/textos/relatorio-turnos";
import { action as baixar } from "../app/rotas/conta/relatorio-arquivo";
import { lerPedido } from "../app/servidor/conta/relatorio";
import { argumentos, CASA, ok, recusa, redirecionamento } from "./contratante-apoio";

const funcoes = vi.hoisted(() => ({ POST: vi.fn() }));
const api = vi.hoisted(() => ({ GET: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ funcoesDoUsuario: () => funcoes, apiDoUsuario: () => api }));

const arquivo = (conteudo: string, tipo: string) => ({
  data: new Response(conteudo).body,
  response: new Response(null, { status: 200, headers: { "Content-Type": tipo } }),
});

beforeEach(() => {
  funcoes.POST.mockReset();
  api.GET.mockReset();
});

describe("relatório dos turnos: a página", () => {
  it("quem tem casa escolhe a casa; o profissional baixa os próprios turnos; padrão de 15 dias", async () => {
    api.GET.mockResolvedValue(ok([{ id: CASA, nome: "Bar Sintético", papel: "operador" }]));
    const casa = await loader(argumentos("/conta/relatorio"));
    expect(casa.casas).toEqual([{ id: CASA, nome: "Bar Sintético" }]);
    expect(casa.casaEscolhida).toBe(CASA);
    const dias = (Date.parse(casa.ate) - Date.parse(casa.de)) / 86_400_000;
    expect(dias).toBe(14);
    api.GET.mockResolvedValue(recusa(422, "perfil_incompativel"));
    expect((await loader(argumentos("/conta/relatorio?erro=vazio"))).casas).toEqual([]);
    expect((await loader(argumentos("/conta/relatorio?erro=vazio"))).erro).toBe("Nenhum turno nesse período. Escolha outras datas.");
    expect((await loader(argumentos("/conta/relatorio?erro=<script>"))).erro).toBeNull();
  });
});

describe("relatório dos turnos: casas que não foram lidas", () => {
  async function pagina() {
    const loaderData = await loader(argumentos("/conta/relatorio"));
    const Stub = createRoutesStub([{ path: "*", Component: () => createElement(Relatorio as ComponentType<Record<string, unknown>>, { loaderData }) }]);
    return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/conta/relatorio"] }));
  }

  it.each([["o servidor falha", () => api.GET.mockResolvedValue(recusa(500))], ["a rede cai", () => api.GET.mockRejectedValue(new TypeError("fetch failed"))]])("%s: diz que não conferiu, sem afirmar que são os próprios turnos nem deixar baixar", async (_caso, preparar) => {
    preparar();
    const html = await pagina();
    expect(html).toContain(falhaAoLer.casasDoRelatorio);
    expect(html).toContain("Tentar de novo");
    expect(html).not.toContain(relatorioTurnos.meusTurnos);
    expect(html).not.toContain('type="submit"');
  });

  it("profissional, que não tem casas a ler: os próprios turnos, como antes", async () => {
    api.GET.mockResolvedValue(recusa(422, "perfil_incompativel"));
    const html = await pagina();
    expect(html).toContain(relatorioTurnos.meusTurnos);
    expect(html).not.toContain(falhaAoLer.casasDoRelatorio);
  });

  const servidor = (casas: unknown, conta: unknown = recusa(500)) => api.GET.mockImplementation(async (caminho: string) => (caminho === "/rpc/minha_conta" ? conta : casas));
  const suspensa = () => recusa(403, "sem_permissao", "conta_suspensa");
  const contaDe = (perfil: string) => ok({ nome: "Pessoa Sintética", perfil, termos_versao: "2099-01-01" });
  const BAIXA = 'type="submit"';

  it("contratante sem nenhuma casa: diz que não há casa, sem formulário", async () => {
    servidor(ok([]));
    const html = await pagina();
    expect(html).toContain(relatorioTurnos.semCasa);
    expect(html).not.toContain(relatorioTurnos.meusTurnos);
    expect(html).not.toContain(BAIXA);
  });

  it("conta suspensa de profissional: os próprios turnos continuam para baixar", async () => {
    servidor(suspensa(), contaDe("profissional"));
    const html = await pagina();
    expect(html).toContain(relatorioTurnos.meusTurnos);
    expect(html).toContain(BAIXA);
    expect(html).not.toContain(falhaAoLer.casasDoRelatorio);
  });

  it("conta suspensa de casa: diz que está suspensa, sem formulário", async () => {
    servidor(suspensa(), contaDe("contratante"));
    const html = await pagina();
    expect(html).toContain(relatorioTurnos.casaSuspensa);
    expect(html).not.toContain(relatorioTurnos.meusTurnos);
    expect(html).not.toContain(BAIXA);
  });

  it("conta suspensa sem saber o perfil: não afirma de quem é, e o download fica", async () => {
    servidor(suspensa());
    const html = await pagina();
    expect(html).toContain(relatorioTurnos.suspensa);
    expect(html).not.toContain(relatorioTurnos.meusTurnos);
    expect(html).toContain(BAIXA);
    expect(html).not.toContain("Tentar de novo");
  });

  it("sessão vencida: vai entrar", async () => {
    api.GET.mockResolvedValue(recusa(401));
    expect(await redirecionamento(loader(argumentos("/conta/relatorio")))).toBe("/entrar");
  });
});

describe("relatório dos turnos: o arquivo", () => {
  it("os dias do DF viram instantes do começo ao fim; casa e formato conferidos", () => {
    expect(lerPedido({ de: "2026-11-01", ate: "2026-11-15", formato: "pdf", casa: CASA })).toEqual({
      de: "2026-11-01T03:00:00.000Z", ate: "2026-11-16T02:59:59.000Z", formato: "pdf", estabelecimento_id: CASA,
    });
    expect(lerPedido({ de: "2026-11-01", ate: "2026-11-15", formato: "csv", casa: "" })).not.toHaveProperty("estabelecimento_id");
    expect(lerPedido({ de: "01/11", ate: "2026-11-15", formato: "csv", casa: "" })).toBeNull();
    expect(lerPedido({ de: "2026-11-01", ate: "2026-11-15", formato: "xls", casa: "" })).toBeNull();
    expect(lerPedido({ de: "2026-11-01", ate: "2026-11-15", formato: "csv", casa: "x" })).toBeNull();
  });

  it("dezembro inteiro, no horário de Brasília, sai no pedido com no máximo 31 dias", async () => {
    funcoes.POST.mockResolvedValue(arquivo("data;funcao\n", "text/csv; charset=utf-8"));
    await baixar(argumentos("/conta/relatorio/arquivo", { de: "2026-12-01", ate: "2026-12-31", formato: "csv", casa: CASA }));
    const corpo = funcoes.POST.mock.lastCall?.[1].body as { de: string; ate: string };
    expect(corpo).toMatchObject({ de: "2026-12-01T03:00:00.000Z", ate: "2027-01-01T02:59:59.000Z" });
    const dias = (Date.parse(corpo.ate) - Date.parse(corpo.de)) / 86_400_000;
    expect(dias).toBeGreaterThan(30);
    expect(dias).toBeLessThanOrEqual(31);
  });

  it("a página e a recusa do intervalo falam em 31 dias", async () => {
    api.GET.mockResolvedValue(recusa(422, "perfil_incompativel"));
    const loaderData = await loader(argumentos("/conta/relatorio?erro=intervalo"));
    const Stub = createRoutesStub([{ path: "*", Component: () => createElement(Relatorio as ComponentType<Record<string, unknown>>, { loaderData }) }]);
    const html = renderToStaticMarkup(createElement(Stub, { initialEntries: ["/conta/relatorio"] }));
    expect(html).toContain("Até 31 dias por relatório.");
    expect(html).toContain("O período passou de 31 dias. Escolha um intervalo menor.");
  });

  it("baixa o arquivo do servidor como anexo no-store", async () => {
    funcoes.POST.mockResolvedValue(arquivo("data;funcao\n", "text/csv; charset=utf-8"));
    const resposta = (await baixar(argumentos("/conta/relatorio/arquivo", { de: "2026-11-01", ate: "2026-11-15", formato: "csv", casa: CASA }))) as Response;
    expect(funcoes.POST).toHaveBeenCalledWith("/exportar-turnos", expect.objectContaining({ parseAs: "stream", body: expect.objectContaining({ formato: "csv", estabelecimento_id: CASA }) }));
    expect(resposta.headers.get("Content-Disposition")).toBe('attachment; filename="frila-turnos-2026-11-01-a-2026-11-15.csv"');
    expect(resposta.headers.get("Content-Type")).toBe("text/csv; charset=utf-8");
    expect(resposta.headers.get("Cache-Control")).toBe("no-store");
    expect(await resposta.text()).toBe("data;funcao\n");
  });

  it("período sem turnos (204), intervalo grande demais e datas ruins voltam com o aviso", async () => {
    const pedido = { de: "2026-11-01", ate: "2026-11-15", formato: "pdf", casa: CASA };
    const mandado = "&de=2026-11-01&ate=2026-11-15&formato=pdf";
    funcoes.POST.mockResolvedValue({ data: undefined, response: new Response(null, { status: 204 }) });
    expect(await redirecionamento(baixar(argumentos("/conta/relatorio/arquivo", pedido)))).toBe(`/conta/relatorio?erro=vazio&casa=${CASA}${mandado}`);
    funcoes.POST.mockResolvedValue(recusa(422, "intervalo_maximo_excedido"));
    expect(await redirecionamento(baixar(argumentos("/conta/relatorio/arquivo", pedido)))).toBe(`/conta/relatorio?erro=intervalo&casa=${CASA}${mandado}`);
    funcoes.POST.mockResolvedValue(recusa(403, "sem_permissao"));
    expect(await redirecionamento(baixar(argumentos("/conta/relatorio/arquivo", pedido)))).toBe(`/conta/relatorio?erro=sem_permissao&casa=${CASA}${mandado}`);
    funcoes.POST.mockResolvedValue(recusa(401));
    expect(await redirecionamento(baixar(argumentos("/conta/relatorio/arquivo", pedido)))).toBe("/entrar");
    funcoes.POST.mockReset();
    expect(await redirecionamento(baixar(argumentos("/conta/relatorio/arquivo", { ...pedido, de: "" })))).toBe(`/conta/relatorio?erro=datas&casa=${CASA}&ate=2026-11-15&formato=pdf`);
    expect(funcoes.POST).not.toHaveBeenCalled();
  });
});
