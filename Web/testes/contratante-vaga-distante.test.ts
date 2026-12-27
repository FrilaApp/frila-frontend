/** D52: a casa publica para quando quiser, então vê e cancela toda vaga futura dela. O servidor daqui corta pelo período pedido, como o de verdade. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";

import Painel, { loader as carregarPainel } from "../app/rotas/contratante/painel";
import { loader as carregarProfissionais } from "../app/rotas/contratante/profissionais";
import VagaDaCasa, { action as agirNaVaga, loader as carregarVaga } from "../app/rotas/contratante/vaga";
import { argumentos, CASA, ok, redirecionamento } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, profissionaisDaCasaLigado: () => true, pararDeProcurarLigado: () => false }));

const VAGA = "b027f000-0000-4000-8000-0000000000d1";
const PESSOA = "b027f000-0000-4000-8000-0000000000a1";
const daqui = (dias: number, horas = 0) => new Date(Date.now() + dias * 86_400_000 + horas * 3_600_000).toISOString();

type Periodo = { de?: string; ate?: string };
/** Uma vaga confirmada que começa daqui a `dias` e dura 5 horas. */
function servidor(dias: number) {
  const vaga = { id: VAGA, funcao: "garçom", local: "Rua Sintética, 1", regiao_administrativa: "Gama", inicio_em: daqui(dias), fim_em: daqui(dias, 5), valor_centavos: 15000 };
  const pessoa = { id: PESSOA, tipo: "profissional", nome: "Ana Fictícia", funcoes: ["garçom"], reputacao: {} };
  const posicao = { id: "p", estado: "confirmada", profissional: pessoa, turno_id: "t", verificacao: "pendente", em_atraso: false, a_caminho_em: null, cancelamento: null };
  const noPainel = { vaga, modo: "urgencia", estado: "preenchida", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [posicao] };
  const turno = { id: "t", posicao_id: "p", vaga, contraparte: pessoa, valor_acordado_centavos: 15000, estado: "confirmada", checkin_em: null, checkout_em: null, verificacao: "pendente", avaliacao: null, cancelamento: null };
  api.GET.mockImplementation(async (rota: string, { params }: { params?: { query?: Periodo } } = {}) => {
    const { de, ate } = params?.query ?? {};
    const cabe = (!ate || Date.parse(vaga.inicio_em) < Date.parse(ate)) && (!de || Date.parse(vaga.fim_em) > Date.parse(de));
    if (rota === "/rpc/meus_estabelecimentos") return ok([{ id: CASA, nome: "Bar Sintético", papel: "administrador" }]);
    if (rota === "/rpc/painel_estabelecimento") return ok({ estabelecimento_id: CASA, vagas: cabe ? [noPainel] : [], checkins_pendentes: [] });
    if (rota === "/rpc/meus_turnos") return ok(cabe ? [turno] : []);
    if (rota === "/rpc/minhas_chamadas") return ok({ itens: [], proximo_cursor: null });
    return ok([]);
  });
}
const daVaga = (dados?: Record<string, string>, endereco = `/painel/vagas/${VAGA}?casa=${CASA}`) => ({ ...(argumentos(endereco, dados) as object), params: { vagaId: VAGA } }) as never;
const abrir = (tela: unknown, loaderData: unknown) =>
  renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(tela as never, { loaderData } as never) }]), { initialEntries: ["/"] }));

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

// 13 dias já aparecia; 15 e 45 são o defeito; 800 porque o servidor não limita com que antecedência se publica.
it.each([13, 15, 45, 800])("vaga para daqui a %i dias: está no painel, abre e pode ser cancelada", async (dias) => {
  servidor(dias);
  const painel = abrir(Painel, await carregarPainel(argumentos("/painel")));
  // Pelo link que o painel dá, com a hora da vaga.
  const link = new RegExp(`href="(/painel/vagas/${VAGA}\\?casa=${CASA}&amp;inicio=[^"]+)"`).exec(painel)?.[1]?.replaceAll("&amp;", "&") ?? "";
  const vaga = abrir(VagaDaCasa, await carregarVaga(daVaga(undefined, link)));
  expect(vaga).toContain("Ana Fictícia");
  expect(vaga).toContain('name="intencao" value="cancelar"');
  api.POST.mockResolvedValue(ok({ vaga_id: VAGA, estado: "cancelada" }));
  expect(await redirecionamento(agirNaVaga(daVaga({ intencao: "cancelar", casa: CASA, motivo: "imprevisto" })))).toContain("cancelada=1");
  expect(api.POST.mock.calls[0]?.[0]).toBe("/rpc/cancelar_vaga");
});

it("a tela Profissionais conta o próximo turno confirmado, por mais longe que esteja", async () => {
  servidor(45);
  const { profissionais } = (await carregarProfissionais(argumentos(`/casa/profissionais?casa=${CASA}`))) as { profissionais: Array<{ proximos: unknown }> };
  expect(profissionais.map(({ proximos }) => proximos)).toEqual([expect.objectContaining({ total: 1 })]);
});

it("vaga que acabou há mais de 12 horas não está no painel: a tela não culpa um prazo", async () => {
  servidor(-2);
  const vaga = abrir(VagaDaCasa, await carregarVaga(daVaga()));
  expect(vaga).toContain("Esta vaga não está no painel. Ela pode já ter acabado ou ser de outra casa.");
});
