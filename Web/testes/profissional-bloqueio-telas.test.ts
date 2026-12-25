/** Telas do bloqueio do lado do profissional (parte 4 e T13 de o-que-nao-pode-sumir-das-telas.md). Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import DenunciarDaCasa from "../app/rotas/contratante/moderacao/denunciar";
import Bloqueados, { action as agirNosBloqueados, loader as carregarBloqueados } from "../app/rotas/profissional/bloqueados";
import Denunciar, { loader as carregarDenuncia } from "../app/rotas/profissional/denunciar";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok, OUTRA_CASA } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, avisoDoBloqueioLigado: () => false }));

const CHAVE = "3f2e1d0c-9b8a-4765-8432-10fedcba9876";
const renderizar = (Tela: unknown, caminho: string, loaderData: unknown, actionData?: unknown) =>
  renderToStaticMarkup(
    createElement(
      createRoutesStub([{ path: "*", Component: () => createElement(Tela as never, { loaderData, actionData } as never) }]),
      { initialEntries: [caminho] },
    ),
  );

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

describe("telas do bloqueio (profissional)", () => {
  it("item 1: frase exata T13 ao bloquear estabelecimento (separada da casa) aparece junto à caixa na denúncia", async () => {
    const esperado =
      "Bloquear vale na hora e nos dois sentidos: enquanto durar, as vagas da casa não aparecem na sua conta, e você não aparece para ela em novas buscas, candidaturas e chamadas. Vale para a equipe de hoje da casa e, se houver, para outras casas em que essas pessoas estejam. Você pode desfazer quando quiser.";
    const loaderData = await carregarDenuncia(argumentos(`/denunciar?alvo=${CASA}`));
    const html = renderizar(Denunciar, `/denunciar?alvo=${CASA}`, loaderData);
    // Aparece junto da caixa "Bloquear esta casa também" no formulário da denúncia E no bloco "Só bloquear, sem denunciar".
    expect(html.split(esperado)).toHaveLength(3);
    // O lado da casa segue separado e não usa a frase de estabelecimento do profissional.
    const htmlCasa = renderizar(
      DenunciarDaCasa,
      `/casa/denunciar?alvo=${CASA}`,
      { alvo: CASA, turno: null, casa: null, volta: null, chave: CHAVE, marcados: { turnos: [], completa: true } },
    );
    expect(htmlCasa).not.toContain(esperado);
    expect(htmlCasa).toContain(textos.contratanteModeracao.sobreBloquear);
  });

  it("item 2: frase exata T13 no alto da lista de bloqueados aparece só quando a lista não está vazia", async () => {
    const fraseTopo =
      "Se você bloqueou uma casa, outras em que as mesmas pessoas estejam também podem aparecer aqui. Desbloquear uma pode desbloquear as outras.";
    api.GET.mockResolvedValueOnce(ok([{ alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Bar Alfa", criado_em: "x" }]));
    const cheia = renderizar(Bloqueados, "/bloqueados", await carregarBloqueados(argumentos("/bloqueados")));
    expect(cheia).toContain(fraseTopo);
    expect(cheia.indexOf(fraseTopo)).toBeLessThan(cheia.indexOf("Bar Alfa"));

    api.GET.mockResolvedValueOnce(ok([]));
    const vazia = renderizar(Bloqueados, "/bloqueados", await carregarBloqueados(argumentos("/bloqueados")));
    expect(vazia).not.toContain(fraseTopo);
  });

  it("item 3: sem JavaScript, Desbloquear pede confirmação (GET) com 'Manter bloqueio' em destaque e 'Desbloquear'", async () => {
    api.GET.mockResolvedValue(ok([{ alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Bar Alfa", criado_em: "x" }]));
    const lista = renderizar(Bloqueados, "/bloqueados", await carregarBloqueados(argumentos("/bloqueados")));
    // Na lista, Desbloquear não dispara POST direto: abre a confirmação via GET.
    expect(lista).toMatch(/<form[^>]*method="get"[^>]*>.*name="confirmar" value="[^"]+".*>Desbloquear<\/button>/i);
    expect(lista).not.toMatch(/<form[^>]*method="post"/i);

    const dadosConfirmacao = await carregarBloqueados(argumentos(`/bloqueados?confirmar=${CASA}`));
    const confirmacao = renderizar(Bloqueados, `/bloqueados?confirmar=${CASA}`, dadosConfirmacao);
    expect(confirmacao).toContain(
      "Ao desbloquear Bar Alfa, vocês podem voltar a se cruzar em vagas, buscas, candidaturas e chamadas. Outros estabelecimentos em que as mesmas pessoas estejam também podem ser desbloqueados. Se você bloqueou por segurança e tem dúvida, mantenha o bloqueio.",
    );
    // "Manter bloqueio" em destaque (bg-acao) e "Desbloquear" como envio POST.
    expect(confirmacao).toMatch(/<a[^>]*class="[^"]*bg-acao[^"]*"[^>]*href="\/bloqueados"[^>]*>Manter bloqueio<\/a>/);
    expect(confirmacao).toMatch(/<form[^>]*method="post"[^>]*>.*name="alvo" value="[^"]+".*>Desbloquear<\/button>/);
  });

  it("item 4: duas casas da mesma pessoa — desbloquear uma relê a lista do servidor, tira as duas, mostra o recado e permite 'Bloquear {nome} de novo'", async () => {
    const lista = [
      { alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Bar Alfa", criado_em: "x" },
      { alvo_tipo: "estabelecimento", alvo_id: OUTRA_CASA, nome: "Buffet Beta", criado_em: "x" },
    ];
    api.GET.mockResolvedValueOnce(ok(lista));
    await carregarBloqueados(argumentos("/bloqueados"));

    // Desbloquear Bar Alfa faz o servidor tirar as duas casas (mesma pessoa).
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    api.GET.mockResolvedValueOnce(ok([]));
    const context = new (await import("react-router")).RouterContextProvider();
    context.set(contextoDaSessao, { acesso: "t", usuarioId: "u1", email: "p@example.com", visitante: null });
    const req = new Request("https://frilabr.com/app/bloqueados", {
      method: "POST",
      headers: { Origin: "https://frilabr.com" },
      body: new URLSearchParams({ alvo: CASA, nome: "Bar Alfa", intencao: "desbloquear" }),
    });
    const actionData = await agirNosBloqueados({ request: req, context, params: {}, url: new URL(req.url), matches: [] } as never);
    // A ação leu a lista de novo do servidor depois do desbloqueio.
    expect(api.POST).toHaveBeenCalledTimes(1);
    expect(api.GET).toHaveBeenCalledTimes(2);
    expect(api.GET.mock.calls[1]?.[0]).toBe("/rpc/listar_bloqueios");

    api.GET.mockResolvedValueOnce(ok([]));
    const loaderDepois = await carregarBloqueados(argumentos("/bloqueados"));
    const htmlDepois = renderizar(Bloqueados, "/bloqueados", loaderDepois, actionData);
    expect(htmlDepois).not.toContain("Buffet Beta");
    expect(htmlDepois).toContain("Bar Alfa foi desbloqueado. Confira a lista: outros estabelecimentos podem ter sido desbloqueados junto.");
    expect(htmlDepois).toContain("Bloquear Bar Alfa de novo");

    // Tocar em "Bloquear Bar Alfa de novo" chama /rpc/bloquear e relê a lista.
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    api.GET.mockResolvedValueOnce(ok([lista[0]]));
    const reqRebloquear = new Request("https://frilabr.com/app/bloqueados", {
      method: "POST",
      headers: { Origin: "https://frilabr.com" },
      body: new URLSearchParams({ alvo: CASA, nome: "Bar Alfa", intencao: "bloquear_de_novo" }),
    });
    const acaoRebloquear = await agirNosBloqueados({ request: reqRebloquear, context, params: {}, url: new URL(reqRebloquear.url), matches: [] } as never);
    expect(api.POST.mock.calls[1]?.[0]).toBe("/rpc/bloquear");
    api.GET.mockResolvedValueOnce(ok([lista[0]]));
    const htmlRebloqueado = renderizar(Bloqueados, "/bloqueados", await carregarBloqueados(argumentos("/bloqueados")), acaoRebloquear);
    expect(htmlRebloqueado).toContain("Bar Alfa");
  });

  it("falha de rede ao reler depois de desbloquear não diz que desbloqueou o que não sabe", async () => {
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    api.GET.mockRejectedValueOnce(new TypeError("rede"));
    const req = new Request("https://frilabr.com/app/bloqueados", {
      method: "POST",
      headers: { Origin: "https://frilabr.com" },
      body: new URLSearchParams({ alvo: CASA, nome: "Bar Alfa", intencao: "desbloquear" }),
    });
    const context = new (await import("react-router")).RouterContextProvider();
    context.set(contextoDaSessao, { acesso: "t", usuarioId: "u1", email: "p@example.com", visitante: null });
    const actionData = await agirNosBloqueados({ request: req, context, params: {}, url: new URL(req.url), matches: [] } as never);

    api.GET.mockRejectedValueOnce(new TypeError("rede"));
    const loaderFalho = await carregarBloqueados(argumentos("/bloqueados"));
    const html = renderizar(Bloqueados, "/bloqueados", loaderFalho, actionData);
    expect(html).not.toContain("foi desbloqueado");
    expect(html).not.toContain("outros estabelecimentos podem ter sido desbloqueados junto");
    expect(html).not.toContain("Casa desbloqueada.");
    expect(html).toMatch(/role="alert"[^>]*>.*lista atualizada/i);
  });

  it("letra grande: botões e linhas permitem quebra sem altura fixa ou whitespace-nowrap", async () => {
    api.GET.mockResolvedValue(ok([{ alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Estabelecimento Muito Comprido Para Quebrar", criado_em: "x" }]));
    const html = renderizar(Bloqueados, `/bloqueados?confirmar=${CASA}`, await carregarBloqueados(argumentos(`/bloqueados?confirmar=${CASA}`)));
    expect(html).not.toMatch(/whitespace-nowrap|(?<![\w-])h-(?:10|11|12)\b/);
    expect(html).toContain("flex-wrap");
  });
});
