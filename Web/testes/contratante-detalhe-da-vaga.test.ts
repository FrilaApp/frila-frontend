/** O detalhe lê do painel só o instante em que a vaga começa, dito pelo link. Sem data, ou com a data errada, lê o painel inteiro. Dados sintéticos. */
import { beforeEach, describe, expect, it, vi } from "vitest";

import { enderecoDaVaga } from "../app/rotas/contratante/comum";
import { action, loader } from "../app/rotas/contratante/vaga";
import { argumentos, CASA, ok, recusa, redirecionamento } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, pararDeProcurarLigado: () => true }));

const VAGA = "b027f000-0000-4000-8000-0000000000d1";
const daqui = (dias: number) => new Date(Date.now() + dias * 86_400_000).toISOString();
const INICIO = daqui(20);
type Periodo = { de: string; ate: string };
let leituras: Periodo[] = [];
/** Uma vaga por dia, de amanhã a 40 dias; a do dia 20 é a da tela. Corta pelo período, como o servidor de verdade. */
function servidor(responder?: (periodo: Periodo) => unknown) {
  const vagas = Array.from({ length: 40 }, (_, i) => {
    const inicio = i === 19 ? INICIO : daqui(i + 1);
    const vaga = { id: i === 19 ? VAGA : crypto.randomUUID(), funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: inicio, fim_em: new Date(Date.parse(inicio) + 4 * 3_600_000).toISOString(), valor_centavos: 15000 };
    return { vaga, modo: "urgencia", estado: "publicada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [], posicoes_abertas: 1 };
  });
  api.GET.mockImplementation(async (rota: string, { params }: { params?: { query?: Periodo } } = {}) => {
    if (rota === "/rpc/meus_estabelecimentos") return ok([{ id: CASA, nome: "Bar", papel: "administrador" }]);
    if (rota !== "/rpc/painel_estabelecimento") return ok({ itens: [], proximo_cursor: null });
    const { de, ate } = params?.query as Periodo;
    leituras.push({ de, ate });
    const cabem = vagas.filter(({ vaga }) => Date.parse(vaga.inicio_em) < Date.parse(ate) && Date.parse(vaga.fim_em) > Date.parse(de));
    return responder?.({ de, ate }) ?? ok({ estabelecimento_id: CASA, vagas: cabem, checkins_pendentes: [] });
  });
}
const comVaga = (caminho: string, dados?: Record<string, string>) => ({ ...(argumentos(caminho, dados) as object), params: { vagaId: VAGA } }) as never;
const SEM_DATA = `/painel/vagas/${VAGA}?casa=${CASA}`;
const COM_DATA = enderecoDaVaga(CASA, { id: VAGA, inicioEm: INICIO });
const curta = ({ de, ate }: Periodo) => Date.parse(ate) - Date.parse(de) <= 60_000;

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
  leituras = [];
});

describe("a leitura", () => {
  it("pelo link do painel: uma leitura só, do instante da vaga", async () => {
    servidor();
    expect(await loader(comVaga(COM_DATA))).toMatchObject({ estado: "ok", vaga: { id: VAGA } });
    expect(leituras.map(curta)).toEqual([true]);
  });

  it.each([
    ["sem data (link antigo)", SEM_DATA, [false]],
    ["data que não é data", `${SEM_DATA}&inicio=ontem`, [false]],
    // O maior instante que o JavaScript aceita: somar 1 segundo a ele quebrava a tela (erro 500).
    ["hora no fim do calendário", `${SEM_DATA}&inicio=${encodeURIComponent("+275760-09-13T00:00:00Z")}`, [false]],
    ["ano que o banco não lê", `${SEM_DATA}&inicio=${encodeURIComponent("-000001-01-01T00:00:00Z")}`, [false]],
    // O JavaScript lê como 2 de março.
    ["dia que não existe", `${SEM_DATA}&inicio=2026-02-30T10:00:00Z`, [false]],
    ["depois do fim do painel", `${SEM_DATA}&inicio=9999-12-31T23:59:59Z`, [false]],
    ["data de outra hora", `${SEM_DATA}&inicio=${encodeURIComponent(daqui(3))}`, [true, false]],
  ])("%s: a vaga abre do mesmo jeito, com a leitura inteira", async (_caso, endereco, esperadas) => {
    servidor();
    expect(await loader(comVaga(endereco))).toMatchObject({ estado: "ok", vaga: { id: VAGA } });
    expect(leituras.map(curta)).toEqual(esperadas);
  });

  it("a leitura curta falhou: a tela diz que não deu, sem somar a espera da longa; sessão vencida manda entrar", async () => {
    servidor(() => recusa(500));
    expect(await loader(comVaga(COM_DATA))).toEqual({ estado: "indisponivel", casaId: CASA });
    expect(leituras).toHaveLength(1);
    servidor(() => recusa(401));
    expect(await redirecionamento(loader(comVaga(COM_DATA)))).toBe("/entrar");
  });
});

it("o endereço normaliza a hora, e quem cancela ou para de procurar volta para ele com a data", async () => {
  expect(enderecoDaVaga(CASA, { id: VAGA, inicioEm: "2027-01-14T00:26:00-03:00" })).toBe(`${SEM_DATA}&inicio=2027-01-14T03%3A26%3A00Z`);
  api.POST.mockResolvedValue(ok({}));
  expect(await redirecionamento(action(comVaga(COM_DATA, { casa: CASA, intencao: "cancelar", motivo: "imprevisto" })))).toBe(`${COM_DATA}&cancelada=1`);
  expect(await redirecionamento(action(comVaga(COM_DATA, { casa: CASA, intencao: "parar" })))).toBe(COM_DATA);
  // Dia que o mês não tem não vira o mês seguinte; 29 de fevereiro só em ano bissexto.
  for (const inicioEm of ["2026-02-30", "2026-04-31T23:00:00-03:00", "2027-02-29T10:00:00Z"]) expect(enderecoDaVaga(CASA, { id: VAGA, inicioEm })).toBe(SEM_DATA);
  expect(enderecoDaVaga(CASA, { id: VAGA, inicioEm: "2028-02-29T23:00:00-03:00" })).toBe(`${SEM_DATA}&inicio=2028-03-01T02%3A00%3A00Z`);
  // O que vier escrito à mão no lugar da data não volta no endereço.
  expect(await redirecionamento(action(comVaga(`${SEM_DATA}&inicio=//fora`, { casa: CASA, intencao: "parar" })))).toBe(SEM_DATA);
});
