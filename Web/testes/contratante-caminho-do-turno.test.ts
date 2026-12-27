/**
 * A casa chega à tela do turno só por link, a partir do início: é lá que ela mostra o código de chegada, confirma a
 * presença, reabre por atraso e avalia. As telas já existiam, mas nenhum link levava a elas. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, matchPath, RouterProvider } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";

import * as inicio from "../app/rotas/inicio";
import * as painel from "../app/rotas/contratante/painel";
import * as detalhe from "../app/rotas/contratante/turno/detalhe";
import * as lista from "../app/rotas/contratante/turno/lista";
import * as vaga from "../app/rotas/contratante/vaga";
import { contratanteTurno } from "../app/textos/contratante-turno";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok, redirecionamento } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("cloudflare:workers", () => ({ env: { WEB_LIGADA: "1" } }));
vi.mock("../app/servidor/abertura", () => ({ lerConfiguracaoDesteAmbiente: async () => ({ estado: "indisponivel" }), lerLinkDaAppStore: async () => null }));
vi.mock("../app/servidor/conta", () => ({ lerMinhaConta: async () => ({ estado: "ok", nome: "Casa Sintética", perfil: "contratante", termosVersao: "9999-12-31" }) }));
vi.mock("../app/servidor/deste-ambiente", () => ({ pararDeProcurarLigado: () => false, apiDoUsuario: () => api, profissionaisDaCasaLigado: () => true, avisoDoBloqueioLigado: () => false, paginaSemContaLigada: () => false }));

const VAGA = "1665487f-92ca-4bd6-b0cb-d7f9f0ca9f6e";
const TURNO = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const CANDIDATURA = "c0000000-0000-4000-8000-000000000001";
const daquiA = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();
const resumo = { id: VAGA, funcao: "garçom", local: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto", inicio_em: daquiA(1), fim_em: daquiA(5), valor_centavos: 13000 };
const pessoa = { id: "d0000000-0000-4000-8000-000000000001", tipo: "profissional", nome: "Ana Sintética", reputacao: { positivas: 0, total: 0, taxa_comparecimento: null, turnos_considerados: 0, turnos_realizados: 0 } };
const confirmada = { id: "e1", estado: "confirmada", profissional: pessoa, turno_id: TURNO, verificacao: "pendente", em_atraso: false, a_caminho_em: null };
const aberta = { id: "e2", estado: "aberta", profissional: null, turno_id: null, verificacao: null, em_atraso: false, a_caminho_em: null };
const turno = { id: TURNO, posicao_id: "e1", vaga: resumo, contraparte: pessoa, a_caminho_em: null, checkin_em: daquiA(0), checkout_em: null, verificacao: "pendente", valor_acordado_centavos: 13000, pode_avaliar: false, estado: "confirmada" };

const TELAS = [
  ["/", inicio],
  ["/painel", painel],
  ["/painel/vagas/:vagaId", vaga],
  ["/casa/turnos", lista],
  ["/casa/turnos/:turnoId", detalhe],
] as unknown as Array<[string, { default: ComponentType<never>; loader: (args: never) => Promise<unknown> }]>;

/** Abre a tela com o que o loader dela devolve, como o navegador. `null` se o endereço não é destas telas. */
async function abrir(endereco: string): Promise<string | null> {
  const [caminho = "/"] = endereco.split("?");
  for (const [padrao, tela] of TELAS) {
    const achado = matchPath(padrao, caminho);
    if (!achado) continue;
    const dados = await tela.loader({ ...(argumentos(endereco) as object), params: achado.params } as never);
    const roteador = createMemoryRouter([{ path: "*", element: createElement(tela.default, { loaderData: dados } as never) }], { initialEntries: [endereco] });
    const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
    roteador.dispose();
    return html;
  }
  return null;
}
const linksDe = (html: string) => [...html.matchAll(/<a [^>]*href="([^"]+)"/g)].map((achado) => (achado[1] ?? "").replaceAll("&amp;", "&"));

beforeEach(() => {
  api.GET.mockReset().mockImplementation(async (rota: string) =>
    ok(
      rota === "/rpc/meus_estabelecimentos"
        ? [{ id: CASA, nome: "Bar Sintético", papel: "administrador" }]
        : rota === "/rpc/painel_estabelecimento"
          ? { estabelecimento_id: CASA, checkins_pendentes: [], vagas: [{ vaga: resumo, modo: "selecao", estado: "publicada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [confirmada, aberta] }] }
          : rota === "/rpc/meus_turnos"
            ? [turno]
            : [],
    ),
  );
  api.POST.mockReset();
});

it("do início da casa, só por links, dá para chegar à tela do turno e ao código de chegada", async () => {
  const visitados = new Set<string>();
  const fila = ["/"];
  let telaDoTurno: string | null = null;
  for (let endereco = fila.shift(); endereco && !telaDoTurno; endereco = fila.shift()) {
    if (visitados.has(endereco)) continue;
    visitados.add(endereco);
    const html = await abrir(endereco);
    if (html && endereco.startsWith(`/casa/turnos/${TURNO}`)) telaDoTurno = html;
    if (html) fila.push(...linksDe(html));
  }
  expect(telaDoTurno, `telas alcançadas: ${[...visitados].join(" ")}`).toContain(contratanteTurno.codigo.mostrar);
});

it("o painel leva aos turnos da casa, e os turnos voltam ao painel", async () => {
  expect(linksDe((await abrir(`/painel?casa=${CASA}`)) ?? "")).toContain(`/casa/turnos?casa=${CASA}`);
  expect(linksDe((await abrir(`/casa/turnos?casa=${CASA}`)) ?? "")).toContain(`/painel?casa=${CASA}`);
});

it("na vaga, o nome do confirmado leva ao turno dele; lugar vazio não vira link", async () => {
  const html = (await abrir(`/painel/vagas/${VAGA}?casa=${CASA}`)) ?? "";
  expect(html).toMatch(new RegExp(`<a [^>]*href="/casa/turnos/${TURNO}\\?casa=${CASA}"[^>]*>Ana Sintética</a>`));
  expect(html).toMatch(/<a class="[^"]*min-h-11[^"]*"[^>]*>Ana Sintética<|<a [^>]*class="[^"]*min-h-11[^"]*"[^>]*>Ana Sintética</);
  expect(linksDe(html).filter((link) => link.startsWith("/casa/turnos/"))).toHaveLength(1);
  expect(html).toContain(`<strong>${textos.contratante.vaga.vazia}</strong>`);
});

it("depois de escolher um candidato, o aviso traz o link para acompanhar o turno que nasceu", async () => {
  api.POST.mockResolvedValue(ok({ estado: "confirmada", posicao_id: "e1", turno_id: TURNO }));
  const pedido = argumentos(`/painel/vagas/${VAGA}`, { intencao: "escolher", casa: CASA, candidatura_id: CANDIDATURA });
  const destino = await redirecionamento(vaga.action({ ...(pedido as object), params: { vagaId: VAGA } } as never));
  expect(destino).toBe(`/painel/vagas/${VAGA}?casa=${CASA}&escolhido=1&turno=${TURNO}`);
  const acompanhar = new RegExp(`<a [^>]*href="/casa/turnos/${TURNO}\\?casa=${CASA}"[^>]*>${contratanteTurno.turno.titulo}</a>`);
  expect(await abrir(destino)).toMatch(acompanhar);
  // Um turno que não é desta vaga, posto no endereço à mão, não vira link.
  expect(await abrir(destino.replace(TURNO, CANDIDATURA))).not.toMatch(new RegExp(`>${contratanteTurno.turno.titulo}<`));
});

it("no painel, o nome da vaga tem 44 px para o toque: 28 da linha e 8 em cima e embaixo", async () => {
  const link = new RegExp(`<a [^>]*href="/painel/vagas/${VAGA}[^>]*>`).exec((await abrir(`/painel?casa=${CASA}`)) ?? "")?.[0] ?? "";
  expect(link).toMatch(/class="[^"]*\bpy-2\b[^"]*\btext-lg\b/);
  // `flex` no link tiraria a maiúscula do nome (first-letter não vale em flex).
  expect(link).not.toMatch(/flex/);
});
