/** A casa denuncia ou bloqueia pela busca e pelo perfil, sem depender de um turno, e volta de onde veio. Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { expect, it, vi } from "vitest";

import BuscaDaCasa from "../app/rotas/contratante/busca";
import Denunciar, { loader as carregarDenuncia } from "../app/rotas/contratante/moderacao/denunciar";
import Perfil, { loader as carregarPerfil } from "../app/rotas/contratante/profissional";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, fotoDoProfissional: async () => null }));

const PESSOA = "5d1c2b3a-4e5f-4a6b-8c7d-000000000001";
const { link, voltar } = textos.contratanteModeracao;

function html(tela: unknown, props: unknown) {
  const roteador = createMemoryRouter([{ path: "/", element: createElement(tela as never, props as never) }]);
  const pronto = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return pronto;
}
/** O endereço do link com este texto. */
const destino = (pagina: string, texto: string) => new RegExp(`<a [^>]*href="([^"]+)"[^>]*>${texto}</a>`).exec(pagina)?.[1]?.replaceAll("&amp;", "&") ?? "";
/** Abre a denúncia pelo link e diz quem é o alvo e para onde o "voltar" leva. */
async function abrirDenuncia(endereco: string) {
  const dados = (await carregarDenuncia(argumentos(endereco))) as { alvo: string | null; turno: string | null };
  const pagina = html(Denunciar, { loaderData: dados });
  return { alvo: dados.alvo, turno: dados.turno, pagina };
}

it("pelo cartão da busca", async () => {
  const termos = { dia: "", inicio: "", fim: "", valor: "", total: false, responsavel_local: "", inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false, recado: "" };
  const cartoes = [{ id: PESSOA, chave: PESSOA, nome: "Ana T.", servico: "garçom", preco: "R$ 1", disponivel: false, distancia: "", regioes: "", reputacao: "" }];
  const actionData = { estado: "ok", filtros: { funcao_id: "", regiao_id: "", dia: "", inicio: "", fim: "" }, cartoes, proximoCursor: null, termos, errosDosTermos: {} };
  const pagina = html(BuscaDaCasa, { loaderData: { casa: { id: CASA, nome: "Bar" }, grupos: [], regioes: [], catalogoIndisponivel: false }, actionData });
  const denuncia = await abrirDenuncia(destino(pagina, link));
  expect(denuncia).toMatchObject({ alvo: PESSOA, turno: null });
  expect(destino(denuncia.pagina, textos.contratantePerfil.voltar)).toBe(`/casa/busca?casa=${CASA}`);
});

it("pelo perfil, e o voltar devolve ao perfil com o caminho de antes", async () => {
  const perfil = ok({ id: PESSOA, tipo: "profissional", nome: "Ana Sintética", reputacao: { total: 0, turnos_realizados: 0, turnos_considerados: 0, taxa_comparecimento: null } });
  api.GET.mockImplementation(async (rota: string) => (rota === "/rpc/perfil_publico" ? perfil : ok([])));
  const equipe = `/casa/equipe?casa=${CASA}`;
  const pedido = { ...(argumentos(`/casa/profissionais/${PESSOA}?volta=${encodeURIComponent(equipe)}`) as object), params: { profissionalId: PESSOA } };
  const denuncia = await abrirDenuncia(destino(html(Perfil, { loaderData: await carregarPerfil(pedido as never) }), link));
  expect(denuncia).toMatchObject({ alvo: PESSOA, turno: null });
  expect(destino(denuncia.pagina, textos.contratantePerfil.voltar)).toBe(`/casa/profissionais/${PESSOA}?volta=${encodeURIComponent(equipe)}`);
});

it("pelo turno segue como era; endereço de volta de fora não vira link", async () => {
  api.GET.mockResolvedValue(ok([]));
  expect(destino((await abrirDenuncia(`/casa/denunciar?alvo=${PESSOA}&casa=${CASA}`)).pagina, voltar)).toBe(`/casa/turnos?casa=${CASA}`);
  expect((await abrirDenuncia(`/casa/denunciar?alvo=${PESSOA}&volta=${encodeURIComponent("https://exemplo.com")}`)).pagina).not.toContain("exemplo.com");
});
