/** Telas do bloqueio do lado do profissional (parte 4 e T13 de o-que-nao-pode-sumir-das-telas.md). Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import DenunciarDaCasa from "../app/rotas/contratante/moderacao/denunciar";
import { createRequestHandler, createStaticHandler, createStaticRouter, Outlet, RouterContextProvider, StaticRouterProvider, UNSAFE_withComponentProps } from "react-router";
import Bloqueados, {
  action as agirNosBloqueados,
  decidirRecadoDeBloqueio,
  loader as carregarBloqueados,
  type AcaoDeBloqueio,
  type EnvioDeBloqueio,
  type PresencaNaLista,
} from "../app/rotas/profissional/bloqueados";
import * as moduloBloqueados from "../app/rotas/profissional/bloqueados";
import * as entry from "../app/entry.server";
import Denunciar, { loader as carregarDenuncia } from "../app/rotas/profissional/denunciar";
import { contratanteModeracao } from "../app/textos/contratante-moderacao";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok, OUTRA_CASA } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const avisoLigado = vi.hoisted(() => ({ valor: false }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, appleServicesId: () => null }));
// O recurso do servidor que liga a frase e o aviso do turno marcado (testes/aceite-do-bloqueio.test.ts lê a resposta).
vi.mock("../app/servidor/configuracao", async (original) => ({ ...(await original<object>()), aceiteDoBloqueioLigado: async () => avisoLigado.valor }));

async function enviarSemJs(dados: Record<string, string>, caminho = "/bloqueados") {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "t", usuarioId: "u1", email: "p@example.com", visitante: null });
  const handler = createStaticHandler(
    [
      {
        id: "bloqueados",
        path: "/bloqueados",
        loader: ({ request }) => carregarBloqueados({ request, context, params: {}, url: new URL(request.url) } as never),
        action: ({ request }) => agirNosBloqueados({ request, context, params: {}, url: new URL(request.url) } as never),
        Component: UNSAFE_withComponentProps(Bloqueados as never),
      },
    ],
    { basename: "/app" },
  );
  const req = new Request(`https://frilabr.com/app${caminho}`, {
    method: "POST",
    headers: { Origin: "https://frilabr.com" },
    body: new URLSearchParams(dados),
  });
  const resultado = await handler.query(req);
  if (resultado instanceof Response) return resultado.headers.get("Location") ?? "";
  const roteador = createStaticRouter(handler.dataRoutes, resultado);
  return renderToStaticMarkup(createElement(StaticRouterProvider, { router: roteador, context: resultado, hydrate: false }));
}

async function enviarDados(dados: Record<string, string> | null, caminho = "/bloqueados.data") {
  const rotaBloqueados: Record<string, unknown> = {
    ...moduloBloqueados,
    default: UNSAFE_withComponentProps(moduloBloqueados.default as never),
  };
  const routes: Record<string, unknown> = {
    root: {
      id: "root",
      path: "",
      module: {
        middleware: [({ context }: { context: RouterContextProvider }) => context.set(contextoDaSessao, { acesso: "t", usuarioId: "u1", email: "p@example.com", visitante: null })],
        default: () => createElement(Outlet),
      },
    },
    bloqueados: { id: "bloqueados", parentId: "root", path: "bloqueados", module: rotaBloqueados },
  };
  const manifest = {
    root: { id: "root", path: "", module: "/app/root.js", imports: [], css: [], hasLoader: false, hasAction: false, hasErrorBoundary: false },
    bloqueados: {
      id: "bloqueados",
      parentId: "root",
      path: "bloqueados",
      module: "/app/bloqueados.js",
      imports: [],
      css: [],
      hasLoader: true,
      hasAction: true,
      hasErrorBoundary: false,
    },
  };
  const handler = createRequestHandler(
    {
      entry: { module: entry },
      routes,
      assets: { version: "teste", url: "/app/manifest.js", routes: manifest, entry: { module: "/app/entry.js", imports: [] } },
      basename: "/app",
      publicPath: "/app/",
      assetsBuildDirectory: "",
      future: {},
      ssr: true,
      isSpaMode: false,
      prerender: [],
      routeDiscovery: { mode: "initial", manifestPath: "/__manifest" },
    } as never,
    "test",
  );
  const req = new Request(`https://frilabr.com/app${caminho}`, {
    method: dados ? "POST" : "GET",
    headers: { Origin: "https://frilabr.com" },
    ...(dados ? { body: new URLSearchParams(dados) } : {}),
  });
  return handler(req);
}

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
  avisoLigado.valor = false;
});

describe("telas do bloqueio (profissional)", () => {
  it("item 1: frase exata T13 ao bloquear estabelecimento (separada da casa) aparece junto à caixa na denúncia", async () => {
    const esperado =
      "Bloquear vale na hora e nos dois sentidos: enquanto durar, as vagas da casa não aparecem na sua conta, e você não aparece para ela em novas buscas, candidaturas e chamadas. Vale para a equipe de hoje da casa e, se houver, para outras casas em que essas pessoas estejam. Você pode desfazer quando quiser.";
    const loaderData = await carregarDenuncia(argumentos(`/denunciar?alvo=${CASA}`));
    const html = renderizar(Denunciar, `/denunciar?alvo=${CASA}`, loaderData);
    // Aparece junto da caixa "Bloquear esta casa também" no formulário da denúncia E no bloco "Só bloquear, sem denunciar".
    expect(html.split(esperado)).toHaveLength(3);
    // O lado da casa segue separado, sem a frase de estabelecimento e sem mexer na altura da caixa nem no reenvio após denúncia.
    const htmlCasa = renderizar(
      DenunciarDaCasa,
      `/casa/denunciar?alvo=${CASA}`,
      { alvo: CASA, turno: null, casa: null, volta: null, chave: CHAVE, marcados: { turnos: [], completa: true } },
    );
    expect(htmlCasa).not.toContain(esperado);
    expect(htmlCasa).toContain(contratanteModeracao.sobreBloquear);
    expect(htmlCasa).toContain('<label class="flex min-h-12 items-center gap-3"><input type="checkbox" class="size-5" name="bloquear" value="sim"/><span>Bloquear este profissional também</span></label>');
    expect(htmlCasa).not.toContain("sobre-bloquear");

    const htmlCasaReenvio = renderizar(
      DenunciarDaCasa,
      `/casa/denunciar?alvo=${CASA}`,
      { alvo: CASA, turno: null, casa: null, volta: null, chave: CHAVE, marcados: { turnos: [], completa: true } },
      { protocolo: "", bloqueada: false, erro: "indisponivel", chave: CHAVE, bloqueioPendente: true },
    );
    expect(htmlCasaReenvio).not.toContain(contratanteModeracao.sobreBloquear);
    expect(htmlCasaReenvio).toContain('<input type="hidden" name="protocolo" value=""/>');
  });

  it("a casa lê o alcance novo do bloqueio só com o aceite ligado; desligado, a frase de antes", () => {
    const aprovada =
      "Enquanto o bloqueio durar, vocês não se cruzam em novas vagas, buscas, candidaturas e chamadas. O bloqueio vale para todos os estabelecimentos em que você está na equipe, enquanto você estiver nela. Outra pessoa da equipe também pode desfazer.";
    const antes = "Vocês não voltam a se cruzar em notificações, listas ou candidaturas. O bloqueio vale para todo o estabelecimento e você pode desfazer quando quiser.";
    const casa = (aceite: boolean, soBloquear: boolean) =>
      renderizar(DenunciarDaCasa, `/casa/denunciar?alvo=${CASA}`, {
        alvo: CASA, turno: null, casa: null, volta: null, chave: CHAVE, marcados: { turnos: [], completa: true }, aceite, soBloquear,
      });
    for (const soBloquear of [false, true]) {
      expect(casa(true, soBloquear)).toContain(aprovada);
      expect(casa(true, soBloquear)).not.toContain(antes);
      expect(casa(false, soBloquear)).toContain(antes);
      expect(casa(false, soBloquear)).not.toContain(aprovada);
    }
    // Ligado, quem marca a caixa lê a frase antes de enviar (e o botão de só bloquear tem a dele). Desligado, a caixa fica como era.
    const ligado = casa(true, false);
    expect(ligado.split(aprovada)).toHaveLength(3);
    expect(ligado.indexOf('id="sobre-bloquear"')).toBeGreaterThan(ligado.indexOf("Bloquear este profissional também"));
    expect(ligado.indexOf(aprovada)).toBeLessThan(ligado.indexOf(contratanteModeracao.enviar));
    expect(casa(false, false)).not.toContain("sobre-bloquear");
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

  it("item 4: duas casas da mesma pessoa — desbloquear uma confere sessão, relê servidor, tira as duas, mostra recado, aviso e botão de rebloquear", async () => {
    const lista = [
      { alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Bar Alfa", criado_em: "x" },
      { alvo_tipo: "estabelecimento", alvo_id: OUTRA_CASA, nome: "Buffet Beta", criado_em: "x" },
    ];
    api.GET.mockResolvedValueOnce(ok(lista));
    await carregarBloqueados(argumentos("/bloqueados"));

    // Confirmar desbloqueio lê lista da sessão e chama /rpc/desbloquear com o ID exato; a lista nova vem só do loader depois.
    api.GET.mockResolvedValueOnce(ok(lista));
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    const context = new (await import("react-router")).RouterContextProvider();
    context.set(contextoDaSessao, { acesso: "t", usuarioId: "u1", email: "p@example.com", visitante: null });
    const req = new Request("https://frilabr.com/app/bloqueados", {
      method: "POST",
      headers: { Origin: "https://frilabr.com" },
      body: new URLSearchParams({ alvo: CASA, nome: "Bar Alfa", intencao: "confirmar_desbloqueio" }),
    });
    const actionData = await agirNosBloqueados({ request: req, context, params: {}, url: new URL(req.url), matches: [] } as never);
    expect(api.POST).toHaveBeenCalledTimes(1);
    expect(api.POST.mock.calls[0]?.[0]).toBe("/rpc/desbloquear");
    expect(api.POST.mock.calls[0]?.[1]).toMatchObject({ body: { alvo_tipo: "estabelecimento", alvo_id: CASA } });
    expect(api.GET.mock.calls.map((c) => c[0])).toEqual(["/rpc/listar_bloqueios", "/rpc/listar_bloqueios"]);

    api.GET.mockResolvedValueOnce(ok([]));
    const loaderDepois = await carregarBloqueados(argumentos("/bloqueados"));
    const htmlDepois = renderizar(Bloqueados, "/bloqueados", loaderDepois, actionData);
    expect(htmlDepois).not.toContain("Buffet Beta");
    expect(htmlDepois).toContain("Bar Alfa foi desbloqueado. Confira a lista: outros estabelecimentos podem ter sido desbloqueados junto.");
    expect(htmlDepois).toContain("Bloquear Bar Alfa de novo");

    // Tocar em "Bloquear Bar Alfa de novo" chama /rpc/bloquear com o ID exato; loader relê depois.
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    const reqRebloquear = new Request("https://frilabr.com/app/bloqueados", {
      method: "POST",
      headers: { Origin: "https://frilabr.com" },
      body: new URLSearchParams({ alvo: CASA, nome: "Bar Alfa", intencao: "bloquear_de_novo" }),
    });
    const acaoRebloquear = await agirNosBloqueados({ request: reqRebloquear, context, params: {}, url: new URL(reqRebloquear.url), matches: [] } as never);
    expect(api.POST.mock.calls[1]?.[0]).toBe("/rpc/bloquear");
    expect(api.POST.mock.calls[1]?.[1]).toMatchObject({ body: { alvo_tipo: "estabelecimento", alvo_id: CASA } });
    api.GET.mockResolvedValueOnce(ok([lista[0]]));
    const htmlRebloqueado = renderizar(Bloqueados, "/bloqueados", await carregarBloqueados(argumentos("/bloqueados")), acaoRebloquear);
    expect(htmlRebloqueado).toContain("Bar Alfa");
  });

  it("mensagem (b): pedido enviado e resposta perdida ou falha ao reler no loader fecha a confirmação, mantém o nome na lista e mostra a frase (b)", async () => {
    const req = () =>
      new Request(`https://frilabr.com/app/bloqueados?confirmar=${CASA}`, {
        method: "POST",
        headers: { Origin: "https://frilabr.com" },
        body: new URLSearchParams({ alvo: CASA, nome: "Bar Alfa", intencao: "confirmar_desbloqueio" }),
      });
    const context = new (await import("react-router")).RouterContextProvider();
    context.set(contextoDaSessao, { acesso: "t", usuarioId: "u1", email: "p@example.com", visitante: null });

    // 1) POST concluído e falha na releitura do loader: frase prudente (b).
    api.GET.mockResolvedValueOnce(ok([{ alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Bar Alfa", criado_em: "x" }]));
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    const actionData = await agirNosBloqueados({ request: req(), context, params: {}, url: new URL(req().url), matches: [] } as never);

    api.GET.mockRejectedValueOnce(new TypeError("rede"));
    const loaderFalho = await carregarBloqueados(argumentos(`/bloqueados?confirmar=${CASA}`));
    const html = renderizar(Bloqueados, `/bloqueados?confirmar=${CASA}`, loaderFalho, actionData);
    expect(html).not.toContain("foi desbloqueado");
    expect(html).not.toContain("Manter bloqueio");
    expect(html).not.toContain("bloqueio continua valendo");
    expect(html).toContain("Não deu para confirmar se o desbloqueio foi feito. Atualize a lista para conferir.");

    // 2) Resposta perdida do próprio POST (/rpc/desbloquear falhou): mostra (b) junto da lista, com confirmação fechada e o nome ainda na lista.
    api.GET.mockResolvedValueOnce(ok([{ alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Bar Alfa", criado_em: "x" }]));
    api.POST.mockRejectedValueOnce(new TypeError("rede"));
    const envioPerdido = await agirNosBloqueados({ request: req(), context, params: {}, url: new URL(req().url), matches: [] } as never);
    api.GET.mockResolvedValueOnce(ok([{ alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Bar Alfa", criado_em: "x" }]));
    const htmlPerdido = renderizar(Bloqueados, `/bloqueados?confirmar=${CASA}`, await carregarBloqueados(argumentos(`/bloqueados?confirmar=${CASA}`)), envioPerdido);
    expect(htmlPerdido).not.toContain("foi desbloqueado");
    expect(htmlPerdido).not.toContain("Manter bloqueio");
    expect(htmlPerdido).not.toContain("bloqueio continua valendo");
    expect(htmlPerdido).toContain("Não deu para confirmar se o desbloqueio foi feito. Atualize a lista para conferir.");
    expect(htmlPerdido).toContain("Bar Alfa");
  });

  it("item 1 (revisão): formulário antigo só com alvo e confirmação fora da lista da sessão não desbloqueiam", async () => {
    // 1) Envio antigo (sem intenção): redireciona para confirmação e não chama /rpc/desbloquear.
    const redirecionado = await agirNosBloqueados(argumentos("/bloqueados", { alvo: CASA })).catch((r: Response) => r);
    expect(redirecionado).toBeInstanceOf(Response);
    expect((redirecionado as Response).status).toBe(302);
    expect((redirecionado as Response).headers.get("Location")).toBe(`/bloqueados?confirmar=${CASA}`);
    expect(api.POST).not.toHaveBeenCalled();

    // 2) Alvo não está na lista da sessão: recusa sem chamar /rpc/desbloquear e devolve alvoId vazio (sigilo do #848).
    api.GET.mockResolvedValueOnce(ok([{ alvo_tipo: "estabelecimento", alvo_id: OUTRA_CASA, nome: "Outra", criado_em: "x" }]));
    const foraDaLista = await agirNosBloqueados(argumentos("/bloqueados", { alvo: CASA, intencao: "confirmar_desbloqueio" }));
    expect(foraDaLista).toMatchObject({ acao: "desbloquear", envio: "nada_enviado", alvoId: "" });
    expect(api.POST).not.toHaveBeenCalled();

    // 3) Nome adulterado frente ao nome da sessão: reabre confirmação em vez de desfazer.
    api.GET.mockResolvedValueOnce(ok([{ alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Nome Real", criado_em: "x" }]));
    const nomeTrocado = await agirNosBloqueados(
      argumentos("/bloqueados", { alvo: CASA, nome: "Nome Adulterado", intencao: "confirmar_desbloqueio" }),
    ).catch((r: Response) => r);
    expect((nomeTrocado as Response).status).toBe(302);
    expect((nomeTrocado as Response).headers.get("Location")).toBe(`/bloqueados?confirmar=${CASA}`);
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("item 2 (revisão): os três caminhos de só bloquear compartilham a frase do alcance e o aviso de turno confirmado", async () => {
    avisoLigado.valor = true;
    const alcance =
      "Bloquear vale na hora e nos dois sentidos: enquanto durar, as vagas da casa não aparecem na sua conta, e você não aparece para ela em novas buscas, candidaturas e chamadas. Vale para a equipe de hoje da casa e, se houver, para outras casas em que essas pessoas estejam. Você pode desfazer quando quiser.";
    const turnoFuturo = {
      id: "44444444-4444-4444-8444-444444444444",
      estado: "confirmada",
      checkout_em: null,
      checkin_em: null,
      contraparte: { id: CASA, nome: "Bar Alfa" },
      vaga: { inicio_em: new Date(Date.now() + 86_400_000).toISOString(), fim_em: new Date(Date.now() + 90_000_000).toISOString() },
    };

    // Caminho 1 (só bloquear na denúncia) e caminho 2 (repetir bloqueio depois da denúncia salva).
    api.GET.mockResolvedValueOnce(ok([turnoFuturo]));
    const dadosDenuncia = await carregarDenuncia(argumentos(`/denunciar?alvo=${CASA}&so=bloquear`));
    const htmlRepetir = renderizar(
      Denunciar,
      `/denunciar?alvo=${CASA}&so=bloquear`,
      dadosDenuncia,
      { protocolo: "6F1C2A4E", bloqueada: false, erro: "indisponivel", chave: CHAVE, bloqueioPendente: true },
    );
    expect(htmlRepetir).toContain(alcance);
    expect(htmlRepetir).toContain('id="aviso-do-turno"');
    expect(htmlRepetir).toContain('aria-describedby="aviso-do-turno"');

    // Caminho 3 ("Bloquear {nome} de novo" depois de desbloquear).
    api.GET.mockResolvedValueOnce(ok([{ alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Bar Alfa", criado_em: "x" }]));
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    api.GET.mockResolvedValueOnce(ok([turnoFuturo]));
    const acao = await agirNosBloqueados(argumentos("/bloqueados", { alvo: CASA, nome: "Bar Alfa", intencao: "confirmar_desbloqueio" }));
    api.GET.mockResolvedValueOnce(ok([]));
    const htmlRebloquear = renderizar(Bloqueados, "/bloqueados", await carregarBloqueados(argumentos("/bloqueados")), acao);
    expect(htmlRebloquear).toContain(alcance);
    expect(htmlRebloquear).toContain('id="aviso-do-turno"');
    expect(htmlRebloquear).toContain('aria-describedby="aviso-do-turno"');
  });

  it("ação e loader em instâncias separadas do módulo (workers distintos): só o loader decide a lista final", async () => {
    const { RouterContextProvider } = await import("react-router");
    const casa = { alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Bar Alfa", criado_em: "x" };
    const argsDaInstancia = async (dados: Record<string, string> | null) => {
      const { contextoDaSessao: ctxSessao } = await import("../app/contexto");
      const context = new RouterContextProvider();
      context.set(ctxSessao, { acesso: "t", usuarioId: "u1", email: "p@example.com", visitante: null });
      const request = dados
        ? new Request("https://frilabr.com/app/bloqueados", { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) })
        : new Request("https://frilabr.com/app/bloqueados");
      return { request, context, params: {}, url: new URL(request.url), matches: [] } as never;
    };

    // Instância 1 carrega a lista antes do envio.
    vi.resetModules();
    const mLoaderAntes = await import("../app/rotas/profissional/bloqueados");
    api.GET.mockResolvedValueOnce(ok([casa]));
    await mLoaderAntes.loader(await argsDaInstancia(null));

    // Instância 2 (outro Worker) executa a action.
    vi.resetModules();
    const mAction = await import("../app/rotas/profissional/bloqueados");
    api.GET.mockResolvedValueOnce(ok([casa]));
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    const actionData = await mAction.action(await argsDaInstancia({ alvo: CASA, nome: "Bar Alfa", intencao: "confirmar_desbloqueio" }));

    // Instância 3 executa o loader depois da ação e renderiza a tela: lista vazia => desbloqueado; sem contador local.
    vi.resetModules();
    const mTela = await import("../app/rotas/profissional/bloqueados");
    api.GET.mockResolvedValueOnce(ok([]));
    const loaderDepois = await mTela.loader(await argsDaInstancia(null));
    const htmlDepois = renderizar(mTela.default, "/bloqueados", loaderDepois, actionData);
    expect(htmlDepois).toContain("Bar Alfa foi desbloqueado. Confira a lista: outros estabelecimentos podem ter sido desbloqueados junto.");
    expect("shouldRevalidate" in mTela).toBe(false);
    expect(loaderDepois).not.toHaveProperty("seq");
  });

  it("item 3 (revisão): usa a leitura do loader depois da ação e não diz que desbloqueou se outra aba rebloqueou antes dela", async () => {
    const casa = { alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Bar Alfa", criado_em: "x" };
    api.GET.mockResolvedValueOnce(ok([casa]));
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    const actionData = await agirNosBloqueados(argumentos("/bloqueados", { alvo: CASA, nome: "Bar Alfa", intencao: "confirmar_desbloqueio" }));

    // O loader roda DEPOIS da action; outra aba rebloqueou no meio.
    api.GET.mockResolvedValueOnce(ok([casa]));
    const ultimaLeitura = await carregarBloqueados(argumentos("/bloqueados"));
    const html = renderizar(Bloqueados, "/bloqueados", ultimaLeitura, actionData);
    expect(html).not.toContain("foi desbloqueado");
    expect(html).not.toContain("Bloquear Bar Alfa de novo");
    expect(html).toContain("Bar Alfa");
  });

  it("mensagem (a): nada foi enviado ao falhar antes de confirmar => fecha confirmação, mantém nome na lista e diz que o bloqueio continua", async () => {
    api.GET.mockRejectedValueOnce(new TypeError("rede"));
    const acao = await agirNosBloqueados(argumentos(`/bloqueados?confirmar=${CASA}`, { alvo: CASA, nome: "Bar Alfa", intencao: "confirmar_desbloqueio" }));
    expect(acao).toMatchObject({ acao: "desbloquear", envio: "nada_enviado", alvoId: CASA });
    expect(api.POST).not.toHaveBeenCalled();

    api.GET.mockResolvedValueOnce(ok([{ alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Bar Alfa", criado_em: "x" }]));
    const html = renderizar(Bloqueados, `/bloqueados?confirmar=${CASA}`, await carregarBloqueados(argumentos(`/bloqueados?confirmar=${CASA}`)), acao);
    expect(html).toContain("O bloqueio continua valendo. Não deu para desbloquear agora. Tente de novo em instantes.");
    expect(html).not.toContain("Manter bloqueio");
    expect(html).not.toContain("Atualize a lista para conferir");
    expect(html).not.toContain("foi desbloqueado");
    expect(html).toContain("Bar Alfa");
  });

  it("tabela inteira da função pura decidirRecadoDeBloqueio (todos os 30 casos)", () => {
    const DUVIDA = "Não deu para confirmar se o desbloqueio foi feito. Atualize a lista para conferir.";
    const DUVIDA_BLOQ = "Não deu para confirmar se o bloqueio foi feito. Atualize a lista para conferir.";
    const CONTINUA = "O bloqueio continua valendo. Não deu para desbloquear agora. Tente de novo em instantes.";
    const DESBLOQUEADA = "Bar Alfa foi desbloqueado. Confira a lista: outros estabelecimentos podem ter sido desbloqueados junto.";
    const casos: [AcaoDeBloqueio, EnvioDeBloqueio, PresencaNaLista, string, "status" | "alerta", boolean][] = [
      // DESBLOQUEAR: 5 envios x 3 presenças = 15 casos
      ["desbloquear", "nada_enviado", "presente", CONTINUA, "alerta", false],
      ["desbloquear", "nada_enviado", "ausente", DUVIDA, "alerta", false],
      ["desbloquear", "nada_enviado", "indisponivel", DUVIDA, "alerta", false],
      ["desbloquear", "sucesso", "presente", DUVIDA, "alerta", false],
      ["desbloquear", "sucesso", "ausente", DESBLOQUEADA, "status", true],
      ["desbloquear", "sucesso", "indisponivel", DUVIDA, "alerta", false],
      ["desbloquear", "falha_incerta", "presente", DUVIDA, "alerta", false],
      ["desbloquear", "falha_incerta", "ausente", DUVIDA, "alerta", false],
      ["desbloquear", "falha_incerta", "indisponivel", DUVIDA, "alerta", false],
      ["desbloquear", "conta_suspensa", "presente", textos.profissional.moderacao.resultado.conta_suspensa, "alerta", false],
      ["desbloquear", "conta_suspensa", "ausente", DUVIDA, "alerta", false],
      ["desbloquear", "conta_suspensa", "indisponivel", DUVIDA, "alerta", false],
      ["desbloquear", "nao_encontrado", "presente", textos.profissional.moderacao.resultado.nao_encontrado, "alerta", false],
      ["desbloquear", "nao_encontrado", "ausente", DUVIDA, "alerta", false],
      ["desbloquear", "nao_encontrado", "indisponivel", DUVIDA, "alerta", false],
      // BLOQUEAR DE NOVO: 5 envios x 3 presenças = 15 casos
      ["bloquear", "nada_enviado", "presente", "Casa bloqueada.", "status", false],
      ["bloquear", "nada_enviado", "ausente", DUVIDA_BLOQ, "alerta", false],
      ["bloquear", "nada_enviado", "indisponivel", DUVIDA_BLOQ, "alerta", false],
      ["bloquear", "sucesso", "presente", "Casa bloqueada.", "status", false],
      ["bloquear", "sucesso", "ausente", DUVIDA_BLOQ, "alerta", false],
      ["bloquear", "sucesso", "indisponivel", DUVIDA_BLOQ, "alerta", false],
      ["bloquear", "falha_incerta", "presente", "Casa bloqueada.", "status", false],
      ["bloquear", "falha_incerta", "ausente", DUVIDA_BLOQ, "alerta", false],
      ["bloquear", "falha_incerta", "indisponivel", DUVIDA_BLOQ, "alerta", false],
      ["bloquear", "conta_suspensa", "presente", "Casa bloqueada.", "status", false],
      ["bloquear", "conta_suspensa", "ausente", DUVIDA_BLOQ, "alerta", false],
      ["bloquear", "conta_suspensa", "indisponivel", DUVIDA_BLOQ, "alerta", false],
      ["bloquear", "nao_encontrado", "presente", "Casa bloqueada.", "status", false],
      ["bloquear", "nao_encontrado", "ausente", DUVIDA_BLOQ, "alerta", false],
      ["bloquear", "nao_encontrado", "indisponivel", DUVIDA_BLOQ, "alerta", false],
    ];
    for (const [acao, envio, naLista, texto, tom, desbloqueada] of casos) {
      expect(decidirRecadoDeBloqueio(acao, envio, naLista, "Bar Alfa")).toEqual({ texto, tom, desbloqueada });
    }
  });

  it("cena 1 do Revisor (com e sem JS): consulta anterior falha e outra aba desbloqueia antes do loader => lista vazia + dúvida, nunca 'bloqueio continua valendo'", async () => {
    // Sem JS: POST /bloqueados -> antes falha (503) -> loader relê [] (outra aba desbloqueou) -> HTML mostra dúvida + lista vazia.
    api.GET.mockRejectedValueOnce(new TypeError("rede")).mockResolvedValueOnce(ok([]));
    const htmlSemJs = await enviarSemJs({ alvo: CASA, nome: "Bar Alfa", intencao: "confirmar_desbloqueio" });
    expect(api.POST).not.toHaveBeenCalled();
    expect(htmlSemJs).toContain("Não deu para confirmar se o desbloqueio foi feito. Atualize a lista para conferir.");
    expect(htmlSemJs).toContain("Você não bloqueou nenhuma casa.");
    expect(htmlSemJs).not.toContain("O bloqueio continua valendo");

    // Com JS (.data + revalidação GET .data + renderização do componente): retorna alvoId recebido + envio nada_enviado; loader relê [].
    api.GET.mockReset();
    api.GET.mockRejectedValueOnce(new TypeError("rede")).mockResolvedValueOnce(ok([]));
    const respData = await enviarDados({ alvo: CASA, nome: "Bar Alfa", intencao: "confirmar_desbloqueio" }, "/bloqueados.data");
    const dadosData = await respData.text();
    expect(dadosData).toContain(CASA);
    expect(dadosData).toContain("nada_enviado");
    const relidoData = await (await enviarDados(null, "/bloqueados.data")).text();
    expect(relidoData).toContain("confirmar");
    expect(api.GET).toHaveBeenCalledTimes(2);
    api.GET.mockReset();
    api.GET.mockRejectedValueOnce(new TypeError("rede"));
    const acao = await agirNosBloqueados(argumentos("/bloqueados", { alvo: CASA, nome: "Bar Alfa", intencao: "confirmar_desbloqueio" }));
    api.GET.mockResolvedValueOnce(ok([]));
    const htmlComJs = renderizar(Bloqueados, "/bloqueados", await carregarBloqueados(argumentos("/bloqueados")), acao);
    expect(htmlComJs).toContain("Não deu para confirmar se o desbloqueio foi feito. Atualize a lista para conferir.");
    expect(htmlComJs).toContain("Você não bloqueou nenhuma casa.");
    expect(htmlComJs).not.toContain("O bloqueio continua valendo");
  });

  it("cena 2 do Revisor (com e sem JS): bloquear de novo envia e outra aba desbloqueia antes do loader => lista vazia + dúvida, nunca 'Casa bloqueada.'", async () => {
    // Sem JS: POST /bloqueados -> POST /rpc/bloquear OK -> loader relê [] (outra aba desbloqueou) -> HTML nunca diz "Casa bloqueada.".
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    api.GET.mockResolvedValueOnce(ok([]));
    const htmlSemJs = await enviarSemJs({ alvo: CASA, nome: "Bar Alfa", intencao: "bloquear_de_novo" });
    expect(htmlSemJs).toContain("Não deu para confirmar se o bloqueio foi feito. Atualize a lista para conferir.");
    expect(htmlSemJs).toContain("Você não bloqueou nenhuma casa.");
    expect(htmlSemJs).not.toContain("Casa bloqueada.");

    // Com JS (.data + revalidação GET .data + renderização do componente): retorna ação bloquear + loader relê [].
    api.GET.mockReset();
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    api.GET.mockResolvedValueOnce(ok([]));
    const respData = await enviarDados({ alvo: CASA, nome: "Bar Alfa", intencao: "bloquear_de_novo" }, "/bloqueados.data");
    const dadosData = await respData.text();
    expect(dadosData).toContain("bloquear");
    const relidoData = await (await enviarDados(null, "/bloqueados.data")).text();
    expect(relidoData).toContain("confirmar");
    expect(api.GET).toHaveBeenCalledTimes(1);
    api.POST.mockResolvedValueOnce(ok({ alvo_tipo: "estabelecimento", alvo_id: CASA }));
    const acao = await agirNosBloqueados(argumentos("/bloqueados", { alvo: CASA, nome: "Bar Alfa", intencao: "bloquear_de_novo" }));
    api.GET.mockResolvedValueOnce(ok([]));
    const htmlComJs = renderizar(Bloqueados, "/bloqueados", await carregarBloqueados(argumentos("/bloqueados")), acao);
    expect(htmlComJs).toContain("Não deu para confirmar se o bloqueio foi feito. Atualize a lista para conferir.");
    expect(htmlComJs).toContain("Você não bloqueou nenhuma casa.");
    expect(htmlComJs).not.toContain("Casa bloqueada.");
  });

  it("401 na consulta anterior da confirmação leva a entrar (/entrar) como no envio", async () => {
    api.GET.mockResolvedValueOnce({ error: { code: "jwt" }, response: new Response(null, { status: 401 }) });
    const redir = await agirNosBloqueados(argumentos("/bloqueados", { alvo: CASA, nome: "Bar Alfa", intencao: "confirmar_desbloqueio" })).catch(
      (r: Response) => r,
    );
    expect(redir).toBeInstanceOf(Response);
    expect((redir as Response).status).toBe(302);
    expect((redir as Response).headers.get("Location")).toBe("/entrar");
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("página antiga pelo Voltar: nova ação relê a lista do servidor antes de decidir", async () => {
    // Outra aba já desbloqueou CASA antes desta aba enviar o formulário antigo em cache.
    api.GET.mockResolvedValueOnce(ok([])).mockResolvedValueOnce(ok([]));
    const html = await enviarSemJs({ alvo: CASA, nome: "Bar Alfa", intencao: "confirmar_desbloqueio" });
    expect(api.POST).not.toHaveBeenCalled();
    expect(html).toContain("Não deu para confirmar se o desbloqueio foi feito. Atualize a lista para conferir.");
    expect(html).not.toContain("foi desbloqueado");
    expect(html).not.toContain("O bloqueio continua valendo");
  });

  it("letra grande: botões e linhas permitem quebra sem altura fixa ou whitespace-nowrap", async () => {
    api.GET.mockResolvedValue(ok([{ alvo_tipo: "estabelecimento", alvo_id: CASA, nome: "Estabelecimento Muito Comprido Para Quebrar", criado_em: "x" }]));
    const html = renderizar(Bloqueados, `/bloqueados?confirmar=${CASA}`, await carregarBloqueados(argumentos(`/bloqueados?confirmar=${CASA}`)));
    expect(html).not.toMatch(/whitespace-nowrap|(?<![\w-])h-(?:10|11|12)\b/);
    expect(html).toContain("flex-wrap");
  });
});
