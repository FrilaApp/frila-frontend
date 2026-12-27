/**
 * O envio que cai fica guardado só nas telas que o leem, e só com os campos que elas leem: senha, documento e o resto
 * do formulário não ficam na memória. Dados sintéticos.
 */
import { readFileSync, readdirSync } from "node:fs";
import { afterEach, describe, expect, it, vi } from "vitest";

import { envioQueCaiu, soOsCampos } from "../app/envio-que-caiu";
import { identidadeDaChamada } from "../app/identidade-da-chamada";
import { identidadeDaEscala } from "../app/identidade-da-escala";
import { identidadeDaVaga } from "../app/identidade-da-vaga";
import * as documento from "../app/rotas/conta/documento";
import * as busca from "../app/rotas/contratante/busca";
import * as membros from "../app/rotas/contratante/membros";
import * as escala from "../app/rotas/contratante/publicar-escala";
import * as vaga from "../app/rotas/contratante/publicar-vaga";
import * as definirSenha from "../app/rotas/definir-senha";
import { abrir, fecharTela } from "./queda-apoio";

vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null, authDesteAmbiente: () => null, emailsDeDemonstracao: () => new Set(), valorParaCompararLigado: () => false, profissionaisDaCasaLigado: () => false }));
vi.mock("cloudflare:workers", () => ({ env: {} }));

afterEach(async () => {
  await fecharTela();
  vi.restoreAllMocks();
});

describe.each([
  ["definir a senha", definirSenha, { origem: "alteracao" }, { senha: "senha-sintetica-123", confirmacao: "senha-sintetica-123" }],
  ["informar o documento", documento, { profissional: false, indisponivel: false }, { documento: "sintetico" }],
])("%s", (_nome, modulo, loaderData, campos) => {
  it("a queda não guarda nada", async () => {
    const guardar = vi.spyOn(envioQueCaiu, "set");
    const tela = await abrir(modulo, loaderData, [], { naHora: true });
    await tela.mandar(campos);
    expect(tela.texto()).toContain("Não deu para confirmar");
    expect(guardar).not.toHaveBeenCalled();
  });
});

it("numa tela que lê o envio, fica só o campo que ela lê", async () => {
  const guardar = vi.spyOn(envioQueCaiu, "set");
  const tela = await abrir(membros, { casa: { id: "c1", nome: "Bar Sintético", administrador: true }, membros: [], estado: "ok", aviso: null });
  await tela.mandar({ intencao: "convidar", email: "pessoa@example.invalid", papel: "operador" }, { naHora: true });
  expect([...(guardar.mock.calls[0]?.[1] as FormData).keys()]).toEqual(["intencao"]);
});

const formulario = (campos: Record<string, string>) => {
  const dados = new FormData();
  for (const [nome, valor] of Object.entries(campos)) dados.set(nome, valor);
  return dados;
};
const campos = (modulo: unknown) => (modulo as { handle: { camposDaQueda: Parameters<typeof soOsCampos>[1] } }).handle.camposDaQueda;
const daVaga = { funcao_id: "f1", dia: "2027-01-10", inicio: "18:00", fim: "23:00", valor: "150", posicoes: "2", modo: "urgencia", responsavel_local: "Pessoa Sintética", traje: "Preto", observacoes: "Texto", inclui_refeicao: "sim", inclui_transporte: "sim", exige_material_proprio: "sim" };

// Se a tela lê um campo que ficou de fora, a identidade muda, e o aviso "você mudou" apareceria sem mudança nenhuma.
it.each([
  ["publicar vaga", vaga, { casa: "c1", ...daVaga }, identidadeDaVaga],
  ["publicar escala", escala, { casa: "c1", intencao: "publicar", itens: "2", nome: "Evento", data: "2027-01-10", ...Object.fromEntries([0, 1].flatMap((i) => Object.entries(daVaga).map(([campo, valor]) => [`vagas.${i}.${campo}`, valor]))) }, identidadeDaEscala],
  ["chamada pelos termos", busca, { casa: "c1", intencao: "chamar:p1", recado: "Oi", total: "sim", ...daVaga }, (f: FormData) => identidadeDaChamada(f, "p1", undefined)],
  ["chamada pela vaga", busca, { casa: "c1", intencao: "usar_vaga:p1:v1", recado: "Oi" }, (f: FormData) => identidadeDaChamada(f, "p1", "v1")],
] as const)("%s: o guardado conta como o envio inteiro, e o resto fica de fora", (_nome, modulo, enviado, identidade) => {
  const inteiro = formulario({ ...enviado, sobra: "não interessa", senha: "senha-sintetica-123" });
  const guardado = soOsCampos(inteiro, campos(modulo));
  expect(identidade(guardado)).toBe(identidade(inteiro));
  expect([...guardado.keys()]).not.toContain("sobra");
  expect([...guardado.keys()]).not.toContain("senha");
});

// Tela nova que use o envio guardado tem de dizer quais campos lê; sem isso, na queda na hora ela não o recebe.
it("toda tela que usa o último envio declara os campos que lê", () => {
  const rotas = new URL("../app/rotas/", import.meta.url);
  const ler = (arquivo: string) => readFileSync(new URL(arquivo, rotas), "utf8");
  // `moderacao.tsx` e `bloqueios.tsx` não são rotas: são as telas que as quatro rotas de denúncia e bloqueio desenham.
  const usam = (readdirSync(rotas, { recursive: true }) as string[]).filter((arquivo) => arquivo.endsWith(".tsx") && !["moderacao.tsx", "bloqueios.tsx"].includes(arquivo) && /useUltimoEnvio\(\)|<TelaDeDenuncia|<TelaDeBloqueados|area\/tela/.test(ler(arquivo)));
  expect(usam).toHaveLength(10);
  expect(usam.filter((arquivo) => !ler(arquivo).includes("camposDaQueda"))).toEqual([]);
});
