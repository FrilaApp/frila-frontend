/** A sessão acabou depois da denúncia: quem entra de novo volta para bloquear aquela casa ou aquele profissional, sem reenviar a denúncia. Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import DenunciarOProfissional, { action as enviarDaCasa, loader as abrirDaCasa } from "../app/rotas/contratante/moderacao/denunciar";
import Entrar, { action as entrar, loader as abrirEntrar } from "../app/rotas/entrar";
import DenunciarACasa, { action as enviarDoProfissional, loader as abrirDoProfissional } from "../app/rotas/profissional/denunciar";
import { argumentos, CASA, CHAVE, ok, recusa, redirecionamento } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const auth = vi.hoisted(() => ({ autenticarSenha: vi.fn(), confirmarDispositivoOtp: vi.fn() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/servidor/deste-ambiente", () => ({
  vagaNaDenunciaLigada: () => false,
  apiDoUsuario: () => api,
  avisoDoBloqueioLigado: () => false,
  authDesteAmbiente: () => auth,
  appleEntrarLigado: () => false,
  googleLigadoNesteAmbiente: () => false,
  emailsDeDemonstracao: () => new Set(),
  lerEsperaOtpDiretoDesteAmbiente: async () => undefined,
}));

const ALVO = "5a6b7c8d-9e0f-4a1b-8c2d-3e4f5a6b7c8d";
const RELATO = "Relato sintético que não pode sair da tela";
const sessao = { access_token: "a.b.c", refresh_token: "r", token_type: "bearer", expires_in: 3600 };
const LADOS = [
  ["o profissional", DenunciarACasa, abrirDoProfissional, enviarDoProfissional, `/denunciar?alvo=${ALVO}`, "Bloquear esta casa"],
  ["a casa", DenunciarOProfissional, abrirDaCasa, enviarDaCasa, `/casa/denunciar?alvo=${ALVO}&casa=${CASA}`, "Bloquear este profissional"],
] as const;

const desenhar = (tela: unknown, caminho: string, loaderData: unknown, actionData?: unknown) =>
  renderToStaticMarkup(createElement(createRoutesStub([{ path: "*", Component: () => createElement(tela as never, { loaderData, actionData } as never) }]), { initialEntries: [caminho] })).replaceAll("&amp;", "&");
const botoes = (html: string) => [...html.matchAll(/<button type="submit"[^>]*>([^<]*)<\/button>/g)].map(([, nome]) => nome);
const linkEntrar = (html: string) => /<a [^>]*href="(\/entrar[^"]*)"[^>]*>Entrar<\/a>/.exec(html)?.[1] ?? "";
const pedido = (caminho: string, dados?: Record<string, string>, comSessao = false) => argumentos(caminho, dados, comSessao) as never;
const destino = (volta: string) => `/entrar?volta=${encodeURIComponent(volta)}`;

beforeEach(() => {
  api.POST.mockReset();
  auth.autenticarSenha.mockReset().mockResolvedValue({ ok: true, status: "sessao", sessao, precisaDefinirSenha: false });
  auth.confirmarDispositivoOtp.mockReset().mockResolvedValue({ ok: true, sessao, precisaDefinirSenha: false });
});

describe.each(LADOS)("%s", (_lado, tela, abrir, enviar, caminho, botao) => {
  /** Denuncia com o bloqueio junto, e a sessão acaba no meio: devolve o link "Entrar" da tela. */
  async function linkDepoisDaDenuncia() {
    api.POST.mockResolvedValueOnce(ok({ ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88" })).mockResolvedValueOnce(recusa(401, "nao_autenticado"));
    const resposta = (await enviar(pedido(caminho, { alvo: ALVO, chave: CHAVE, motivo: "assedio", relato: RELATO, bloquear: "sim" }, true))) as unknown as { data: object };
    return linkEntrar(desenhar(tela, caminho, await abrir(pedido(caminho, undefined, true)), resposta.data));
  }

  it("o link Entrar leva o endereço de bloquear, sem o relato nem o protocolo, e a entrada devolve para lá", async () => {
    const link = await linkDepoisDaDenuncia();
    expect(link).toBe(destino(`${caminho}&so=bloquear`));
    expect(await redirecionamento(entrar(pedido(link, { intencao: "entrar", email: "ana@frila.test", senha: "x" })))).toBe(`${caminho}&so=bloquear`);
    expect(await redirecionamento(entrar(pedido(link, { intencao: "confirmar_desafio", email: "ana@frila.test", desafio_id: "d", codigo: "123456" })))).toBe(`${caminho}&so=bloquear`);
    // Já entrou em outra aba.
    expect(await redirecionamento(Promise.resolve().then(() => abrirEntrar(pedido(link, undefined, true))))).toBe(`${caminho}&so=bloquear`);
  });

  it("de volta, a tela só bloqueia: um botão, sem o formulário da denúncia, e o toque não denuncia de novo", async () => {
    const aqui = `${caminho}&so=bloquear`;
    const dados = await abrir(pedido(aqui, undefined, true));
    const pagina = desenhar(tela, aqui, dados);
    expect(botoes(pagina)).toEqual([botao]);
    expect(pagina).not.toMatch(/name="relato"|name="motivo"/);
    expect(pagina).toContain('href="tel:180"');
    api.POST.mockResolvedValueOnce(recusa(500)).mockResolvedValueOnce(ok({ alvo_id: ALVO }));
    const falhou = await enviar(pedido(aqui, { alvo: ALVO, intencao: "bloquear" }, true));
    expect(botoes(desenhar(tela, aqui, dados, falhou))).toEqual([botao]);
    expect(await enviar(pedido(aqui, { alvo: ALVO, intencao: "bloquear" }, true))).toMatchObject({ bloqueada: true, protocolo: null, erro: null });
    expect(api.POST.mock.calls.map(([rota]) => rota)).toEqual(["/rpc/bloquear", "/rpc/bloquear"]);
  });
});

it("a senha pede confirmar o aparelho: o formulário e o 'voltar' continuam no endereço que guarda a volta", async () => {
  const link = destino(`/denunciar?alvo=${ALVO}&so=bloquear`);
  const dados = abrirEntrar(pedido(link));
  expect(desenhar(Entrar, link, dados)).toContain(`action="${link}"`);
  const desafio = desenhar(Entrar, link, dados, { passo: "desafio", email: "ana@frila.test", desafioId: "d" });
  expect(desafio).toContain(`action="${link}"`);
  expect(desafio).toContain(`href="${link}"`);
});

it.each([
  "https://fora.test/",
  "//fora.test/denunciar",
  "/\\fora.test",
  "/denunciar/../sair",
  "/painel",
  `/denunciar?alvo=${ALVO}`,
  `/denunciar?alvo=${ALVO}&so=bloquear&relato=x`,
  `/denunciar?alvo=${ALVO}&so=bloquear\n//fora.test`,
  "/denunciar?alvo=//fora.test&so=bloquear",
  `https://fora.test/denunciar?alvo=${ALVO}&so=bloquear`,
])("%j não é a tela de bloquear: a entrada leva ao início e não repete o endereço", async (volta) => {
  const link = destino(volta);
  expect(await redirecionamento(entrar(pedido(link, { intencao: "entrar", email: "ana@frila.test", senha: "x" })))).toBe("/");
  expect(await redirecionamento(Promise.resolve().then(() => abrirEntrar(pedido(link, undefined, true))))).toBe("/");
  expect(abrirEntrar(pedido(link))).not.toHaveProperty("volta");
});

it("sem volta pedida, tudo como antes; quem ainda precisa criar a senha passa por ela primeiro", async () => {
  expect(await redirecionamento(entrar(pedido("/entrar", { intencao: "entrar", email: "ana@frila.test", senha: "x" })))).toBe("/");
  auth.autenticarSenha.mockResolvedValue({ ok: true, status: "sessao", sessao, precisaDefinirSenha: true });
  expect(await redirecionamento(entrar(pedido(destino(`/denunciar?alvo=${ALVO}&so=bloquear`), { intencao: "entrar", email: "ana@frila.test", senha: "x" })))).toBe("/definir-senha?origem=pendente");
});
