/**
 * Mudar os serviços de um perfil que já existe: o servidor web relê antes de gravar, não apaga o que mudou em outro
 * aparelho nem o que não sabe devolver, e lista vazia só sai confirmada. Dados sintéticos.
 */
import { act, createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import Servicos, { action as salvarServico, loader as lerServicosDaTela } from "../app/rotas/profissional/servicos";
import { profissionalEditar as textos } from "../app/textos/profissional-editar";
import { argumentos, ok, recusa } from "./contratante-apoio";
import { criarJanela } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const GARCOM = { id: "0a1b2c3d-0000-4000-8000-00000000f001", nome: "Garçom", categoria: "Salão" };
const BUFFET = { id: "0a1b2c3d-0000-4000-8000-00000000f002", nome: "Buffet", categoria: "Cozinha" };
const garcom = { funcao: GARCOM, unidade: "diaria", valor_centavos: 15000, horas_incluidas: 8, inclui: "Uniforme próprio", especialidades: [] };
const buffet = { funcao: BUFFET, unidade: "pacote", valor_centavos: 90000, descricao_pacote: "Buffet para 50 pessoas", especialidades: [] };
const catalogo = [
  { id: 1, numero: "I", nome: "Plano Piloto" },
  { id: 2, numero: "II", nome: "Gama" },
  { id: 3, numero: "III", nome: "Taguatinga" },
];
let perfil: Record<string, unknown>;

beforeEach(() => {
  perfil = { funcoes: [GARCOM, BUFFET], regioes: [catalogo[0]], atende_todo_df: false, servicos: [garcom, buffet] };
  api.GET.mockReset().mockImplementation(async (caminho: string) => ok(caminho === "/regiao_administrativa" ? catalogo : perfil));
  api.POST.mockReset().mockResolvedValue(ok({}));
});

type Carregar = typeof lerServicosDaTela;
const carregar = async <Lido,>(loader: Carregar, caminho: string) => (await (loader as (args: never) => Promise<unknown>)(argumentos(caminho))) as Lido;
/** O sucesso sai por redirecionamento 303; o resto é o retorno da ação. */
const enviar = async (action: typeof salvarServico, caminho: string, pares: Array<[string, string]>) => {
  try {
    return (await (action as (args: never) => Promise<unknown>)(argumentos(caminho, pares as never))) as Record<string, unknown>;
  } catch (saida) {
    if (saida instanceof Response) return { redirect: saida.headers.get("Location"), status: saida.status };
    throw saida;
  }
};
const enviados = () => api.POST.mock.calls.map(([caminho, { body }]) => [caminho, body]);

type LidoDosServicos = { funcoes: Array<{ id: string; lido: string }> };
const lidoDe = async (id: string) => (await carregar<LidoDosServicos>(lerServicosDaTela, "/perfil/servicos")).funcoes.find((f) => f.id === id)?.lido ?? "";

describe("serviços", () => {
  const salvar = (pares: Array<[string, string]>) => enviar(salvarServico, "/perfil/servicos", pares);
  const diaria = (funcao: string, lido: string, valor = "180"): Array<[string, string]> => [["intencao", "salvar"], ["funcao_id", funcao], ["lido", lido], ["unidade", "diaria"], ["valor", valor], ["valor_max", ""], ["horas", "8"]];
  const tirar = (funcao: string, lido: string): Array<[string, string]> => [["intencao", "tirar"], ["funcao_id", funcao], ["lido", lido]];

  const pacote = (lido: string, valor: string, texto: string): Array<[string, string]> => [["intencao", "salvar"], ["funcao_id", BUFFET.id], ["lido", lido], ["unidade", "pacote"], ["valor", valor], ["valor_max", ""], ["pacote", texto]];
  const desenharCom = async (actionData: unknown) => desenhar(Servicos, await carregar(lerServicosDaTela, "/perfil/servicos"), actionData);

  it("conflito: o salvo aparece ao lado do digitado, e só grava por cima do que foi mostrado", async () => {
    const lido = await lidoDe(BUFFET.id);
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: "Buffet para 80 pessoas" }];
    const primeira = await salvar(pacote(lido, "950", "Buffet para 50 pessoas"));
    expect(primeira).toMatchObject({ falha: "mudou", atual: { campos: { valor: "900", pacote: "Buffet para 80 pessoas" } } });
    const pagina = await desenharCom(primeira);
    for (const pedaco of [textos.salvoAgora, textos.noFormulario, "Buffet para 80 pessoas", "950", textos.gravarMinha, textos.ficar, `/perfil/servicos?funcao=${BUFFET.id}`]) expect(pagina).toContain(pedaco);
    // Mudou de novo antes da escolha: conflito outra vez.
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: "Buffet para 90 pessoas" }];
    const segunda = await salvar(pacote(primeira.lido as string, "950", "Buffet para 50 pessoas"));
    expect(segunda).toMatchObject({ falha: "mudou" });
    expect(enviados()).toEqual([]);
    expect(await salvar(pacote(segunda.lido as string, "950", "Buffet para 50 pessoas"))).toMatchObject({ status: 303 });
  });

  it("tirar em conflito: mostra o que está salvo, também o que a web não edita, antes de tirar", async () => {
    const lido = await lidoDe(GARCOM.id);
    perfil.servicos = [{ ...garcom, inclui: "Avental e abridor" }, buffet];
    const resposta = await salvar(tirar(GARCOM.id, lido));
    expect(resposta).toMatchObject({ falha: "mudou", intencao: "tirar" });
    expect(enviados()).toEqual([]);
    const pagina = await desenharCom(resposta);
    for (const pedaco of ["Avental e abridor", textos.servicos.tirarMesmo, textos.ficar]) expect(pagina).toContain(pedaco);
  });

  it("serviço que saiu em outro aparelho: diz que saiu, e oferecer de novo é escolha", async () => {
    const lido = await lidoDe(GARCOM.id);
    perfil.servicos = [buffet];
    const resposta = await salvar(diaria(GARCOM.id, lido));
    expect(resposta).toMatchObject({ falha: "mudou", atual: null, lido: "novo" });
    const pagina = await desenharCom(resposta);
    for (const pedaco of [textos.servicos.saiu, textos.servicos.oferecerDeNovo, textos.servicos.ficarSem]) expect(pagina).toContain(pedaco);
    expect(enviados()).toEqual([]);
  });

  it("descrição não mexida volta idêntica, com as quebras e os espaços das pontas; mexida, sem as sobras", async () => {
    const original = "\n Jantar\r\npara 50 pessoas ";
    perfil.servicos = [{ ...buffet, descricao_pacote: original }];
    await salvar(pacote(await lidoDe(BUFFET.id), "950", "\r\n Jantar\r\npara 50 pessoas "));
    await salvar(pacote(await lidoDe(BUFFET.id), "950", " Jantar\r\npara 80 pessoas  "));
    expect(enviados().map(([, corpo]) => (corpo as { servicos: Array<{ descricao_pacote: string }> }).servicos[0]?.descricao_pacote)).toEqual([original, "Jantar\npara 80 pessoas"]);
    // Várias linhas, e a quebra do começo não se perde ao desenhar.
    expect(await desenharCom(undefined)).toMatch(/<textarea[^>]*name="pacote"[^>]*>\n\n Jantar/);
  });

  it("a descrição é contada como o banco conta: por caractere, e não por unidade do navegador", async () => {
    const lido = await lidoDe(BUFFET.id);
    expect(await salvar(pacote(lido, "950", "🎉".repeat(121)))).toMatchObject({ falha: "campo", campo: "pacote" });
    expect(await salvar(pacote(lido, "950", "🎉".repeat(120)))).toMatchObject({ status: 303 });
  });

  it.each<[string, (envio: Array<[string, string]>) => Array<[string, string]>]>([
    ["sem o campo do máximo", (envio) => envio.filter(([nome]) => nome !== "valor_max")],
    ["sem a unidade", (envio) => envio.filter(([nome]) => nome !== "unidade")],
    ["sem a intenção", (envio) => envio.filter(([nome]) => nome !== "intencao")],
    ["com duas intenções", (envio) => [...envio, ["intencao", "tirar"]]],
    ["com um campo repetido", (envio) => [...envio, ["valor", "10"]]],
  ])("envio incompleto, %s: nada vai", async (_caso, estragar) => {
    expect(await salvar(estragar(diaria(GARCOM.id, await lidoDe(GARCOM.id))))).toMatchObject({ falha: "incompleto" });
    expect(enviados()).toEqual([]);
  });

  it("muda um e devolve o outro como está, com o que a web não mostra", async () => {
    expect(await salvar(diaria(GARCOM.id, await lidoDe(GARCOM.id)))).toEqual({ redirect: `/perfil/servicos?salvo=salvar&funcao=${GARCOM.id}`, status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_servicos", { servicos: [
      { funcao_id: GARCOM.id, unidade: "diaria", valor_centavos: 18000, horas_incluidas: 8, inclui: "Uniforme próprio" },
      { funcao_id: BUFFET.id, unidade: "pacote", valor_centavos: 90000, descricao_pacote: "Buffet para 50 pessoas" },
    ] }]]);
  });

  it("o serviço mudou em outro aparelho: nada vai, e o digitado volta", async () => {
    const lido = await lidoDe(GARCOM.id);
    perfil.servicos = [{ ...garcom, valor_centavos: 17000 }, buffet];
    expect(await salvar(diaria(GARCOM.id, lido))).toMatchObject({ falha: "mudou", funcaoId: GARCOM.id, campos: { valor: "180" } });
    expect(enviados()).toEqual([]);
  });

  it("pacote sem a descrição na leitura (em análise): a lista não é salva, e a tela não oferece", async () => {
    const lido = await lidoDe(GARCOM.id);
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: undefined }];
    expect(await salvar(diaria(GARCOM.id, lido))).toMatchObject({ falha: "impedido" });
    expect(await salvar(tirar(GARCOM.id, lido))).toMatchObject({ falha: "impedido" });
    expect(enviados()).toEqual([]);
    const tela = await carregar<{ impedimento: unknown }>(lerServicosDaTela, "/perfil/servicos");
    expect(tela.impedimento).toEqual({ funcao: "Buffet", motivo: "pacote_sem_descricao" });
    const pagina = desenhar(Servicos, tela);
    expect(pagina).toContain(textos.servicos.pacoteSemDescricao.replace("{funcao}", "Buffet"));
    expect(pagina).not.toContain("<form");
  });

  it("tirar um dos dois manda só o outro", async () => {
    expect(await salvar(tirar(GARCOM.id, await lidoDe(GARCOM.id)))).toEqual({ redirect: `/perfil/servicos?salvo=tirar&funcao=${GARCOM.id}`, status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_servicos", { servicos: [{ funcao_id: BUFFET.id, unidade: "pacote", valor_centavos: 90000, descricao_pacote: "Buffet para 50 pessoas" }] }]]);
  });

  it("o último só sai confirmado", async () => {
    perfil.servicos = [garcom];
    const lido = await lidoDe(GARCOM.id);
    expect(await salvar(tirar(GARCOM.id, lido))).toMatchObject({ falha: "confirmar_ultimo" });
    expect(enviados()).toEqual([]);
    expect(await salvar([...tirar(GARCOM.id, lido), ["ultimo", "sim"]])).toMatchObject({ status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_servicos", { servicos: [] }]]);
  });

  it("campo errado, função que não é da pessoa e leitura que falha: nada vai", async () => {
    const lido = await lidoDe(GARCOM.id);
    expect(await salvar(diaria(GARCOM.id, lido, "5"))).toMatchObject({ falha: "campo", campo: "valor", campos: { valor: "5" } });
    expect(await salvar(diaria("0a1b2c3d-0000-4000-8000-00000000f009", "novo"))).toMatchObject({ falha: "indisponivel" });
    api.GET.mockResolvedValue(recusa(500));
    expect(await salvar(diaria(GARCOM.id, lido))).toMatchObject({ falha: "indisponivel" });
    expect(enviados()).toEqual([]);
  });

  it("o décimo primeiro serviço não sai", async () => {
    const funcoes = Array.from({ length: 11 }, (_, i) => ({ id: `0a1b2c3d-0000-4000-8000-0000000001${String(i).padStart(2, "0")}`, nome: `Função ${i}`, categoria: "Salão" }));
    perfil = { ...perfil, funcoes, servicos: funcoes.slice(0, 10).map((funcao) => ({ ...garcom, funcao })) };
    expect(await salvar(diaria(funcoes[10]?.id ?? "", "novo"))).toMatchObject({ falha: "muitos" });
    expect(enviados()).toEqual([]);
  });

  it("texto do pacote recusado pelo servidor vira aviso no campo", async () => {
    api.POST.mockResolvedValue(recusa(422, "campo_invalido", "descricao_pacote"));
    expect(await salvar(pacote(await lidoDe(BUFFET.id), "900", "Buffet completo"))).toMatchObject({ falha: "campo", campo: "pacoteRecusado" });
  });

  it("a faixa da diária avisa e não impede", async () => {
    perfil.servicos = [{ ...garcom, valor_centavos: 3000 }];
    const tela = await carregar(lerServicosDaTela, "/perfil/servicos");
    expect(desenhar(Servicos, tela)).toContain(textos.servicos.valorBaixo);
    expect(await salvar(diaria(GARCOM.id, await lidoDe(GARCOM.id), "2500"))).toMatchObject({ status: 303 });
  });

  it("cada formulário funciona sem JavaScript: envia para a própria tela, com a marca do que leu", async () => {
    const pagina = desenhar(Servicos, await carregar(lerServicosDaTela, "/perfil/servicos"));
    expect(pagina).toContain(`<noscript><p class="text-sm font-semibold">${textos.servicos.umPorVez}</p></noscript>`);
    expect(pagina.match(/<form/g)).toHaveLength(4); // salvar e tirar, nas duas funções
    expect(pagina).toContain(`value="${await lidoDe(GARCOM.id)}"`);
  });
});

function desenhar(Tela: unknown, loaderData: unknown, actionData?: unknown): string {
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Tela as never, { loaderData, actionData } as never) }]);
  return renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
}

type No = { todos: (nome: string) => No[]; getAttribute: (nome: string) => string | null; name?: string; value?: string };

/** A tela montada, com a ação de verdade: os formulários que ela mostra são os que continuam na página. */
async function montar(respostaDaPagina?: unknown) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/perfil/servicos", () => {});
  Object.assign(documento, { oninput: null });
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  const lida = await carregar<Record<string, unknown>>(lerServicosDaTela, "/perfil/servicos");
  function Tela() {
    return createElement(Servicos as never, { loaderData: useLoaderData(), actionData: useActionData() } as never);
  }
  const roteador = createMemoryRouter(
    [
      {
        path: "/perfil/servicos",
        element: createElement(Tela),
        loader: ({ request }) => ({ ...lida, salvo: new URL(request.url).searchParams.get("salvo"), funcao: new URL(request.url).searchParams.get("funcao") }),
        action: async ({ request }) => {
          const pares = [...(await request.formData())].map(([nome, valor]) => [nome, String(valor)] as [string, string]);
          return enviar(salvarServico, "/perfil/servicos", pares);
        },
      },
    ],
    // Com a resposta, a página nasce dela, como a que o servidor desenha ao envio e o navegador assume depois.
    { initialEntries: ["/perfil/servicos"], ...(respostaDaPagina ? { hydrationData: { loaderData: { "0": lida }, actionData: { "0": respostaDaPagina } } } : {}) },
  );
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  return {
    roteador,
    /** Na ordem da página: salvar e tirar de cada função. */
    formularios: () => (corpo as unknown as No).todos("FORM"),
    escondido: (formulario: No, nome: string) => {
      // O React grava `name` e `value` como propriedade ou como atributo, conforme o campo.
      const campo = formulario.todos("INPUT").find((input) => (input.name ?? input.getAttribute("name")) === nome);
      return campo?.value || campo?.getAttribute("value") || "";
    },
    fechar: async () => {
      await act(async () => raiz.unmount());
      roteador.dispose();
    },
  };
}

describe("o cartão montado", () => {
  afterEach(() => vi.unstubAllGlobals());

  it("salvar um serviço monta de novo só o cartão dele", async () => {
    const tela = await montar();
    const [doGarcom, , doBuffet] = tela.formularios();
    await act(async () => void (await tela.roteador.navigate(`/perfil/servicos?salvo=salvar&funcao=${GARCOM.id}`)));
    const depois = tela.formularios();
    expect([depois[0] === doGarcom, depois[2] === doBuffet]).toEqual([false, true]);
    await tela.fechar();
  });

  it.each<[string, () => unknown]>([
    ["a descrição mudou", () => (perfil.servicos = [garcom, { ...buffet, descricao_pacote: "Buffet para 80 pessoas" }])],
    ["o serviço foi tirado", () => (perfil.servicos = [garcom])],
  ])("conflito ao tirar (%s), e depois salvar no mesmo cartão: nada vai", async (_caso, emOutroAparelho) => {
    const tela = await montar();
    const lidoNaAbertura = await lidoDe(BUFFET.id);
    const tirarDoBuffet = () => tela.formularios()[3] as No;
    const salvarDoBuffet = () => tela.formularios()[2] as No;
    expect(tela.escondido(salvarDoBuffet(), "lido")).toBe(lidoNaAbertura);
    emOutroAparelho();
    const envio = new FormData();
    for (const nome of ["intencao", "funcao_id", "lido"]) envio.set(nome, tela.escondido(tirarDoBuffet(), nome));
    await act(async () => void (await tela.roteador.navigate("/perfil/servicos", { formMethod: "post", formData: envio })));
    expect(Object.values(tela.roteador.state.actionData ?? {})[0]).toMatchObject({ falha: "mudou", intencao: "tirar" });
    // O formulário de salvar segue com o que foi lido na abertura, e por isso com a marca dela.
    const marca = tela.escondido(salvarDoBuffet(), "lido");
    expect(marca).toBe(lidoNaAbertura);
    expect(await enviar(salvarServico, "/perfil/servicos", [["intencao", "salvar"], ["funcao_id", BUFFET.id], ["lido", marca], ["unidade", "pacote"], ["valor", "950"], ["valor_max", ""], ["pacote", "Buffet para 50 pessoas"]])).toMatchObject({ falha: "mudou" });
    expect(enviados()).toEqual([]);
    await tela.fechar();
  });

  /** Envia o formulário que está na página, com a marca que ele tem, e devolve a resposta. */
  const enviarDaPagina = async (tela: Awaited<ReturnType<typeof montar>>, formulario: No, digitado: Record<string, string> = {}) => {
    const envio = new FormData();
    for (const nome of ["intencao", "funcao_id", "lido"]) envio.set(nome, tela.escondido(formulario, nome));
    for (const [nome, valor] of Object.entries(digitado)) envio.set(nome, valor);
    await act(async () => void (await tela.roteador.navigate("/perfil/servicos", { formMethod: "post", formData: envio })));
    return Object.values(tela.roteador.state.actionData ?? {})[0] as { falha?: string; status?: number } | undefined;
  };
  const digitado = { unidade: "pacote", valor: "950", valor_max: "", pacote: "Buffet para 50 pessoas" };

  it("a ordem inversa: conflito ao salvar, e depois tirar no mesmo cartão: nada vai", async () => {
    const tela = await montar();
    const lidoNaAbertura = await lidoDe(BUFFET.id);
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: "Buffet para 80 pessoas" }];
    expect(await enviarDaPagina(tela, tela.formularios()[2] as No, digitado)).toMatchObject({ falha: "mudou" });
    const tirar = tela.formularios()[3] as No;
    expect(tela.escondido(tirar, "lido")).toBe(lidoNaAbertura);
    expect(await enviarDaPagina(tela, tirar)).toMatchObject({ falha: "mudou" });
    expect(enviados()).toEqual([]);
    await tela.fechar();
  });

  it("página que nasceu do conflito: um envio em outro cartão não troca a marca de tirar pela da releitura", async () => {
    const lido = await lidoDe(BUFFET.id);
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: "Buffet para 80 pessoas" }];
    const comparada = await lidoDe(BUFFET.id);
    const recusada = await enviar(salvarServico, "/perfil/servicos", [["intencao", "salvar"], ["funcao_id", BUFFET.id], ["lido", lido], ["unidade", "pacote"], ["valor", "950"], ["valor_max", ""], ["pacote", "Buffet para 50 pessoas"]]);
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: "Buffet para 100 pessoas" }];
    const tela = await montar(recusada);
    expect(tela.escondido(tela.formularios()[3] as No, "lido")).toBe(comparada);
    await enviarDaPagina(tela, tela.formularios()[0] as No, { unidade: "diaria", valor: "180", valor_max: "", horas: "8" });
    const tirar = tela.formularios()[3] as No;
    expect(tela.escondido(tirar, "lido")).toBe(comparada);
    expect(await enviarDaPagina(tela, tirar)).toMatchObject({ falha: "mudou" });
    await tela.fechar();
  });

  it("depois do conflito, gravar o que está no formulário grava, com o cartão montado", async () => {
    const tela = await montar();
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: "Buffet para 80 pessoas" }];
    await enviarDaPagina(tela, tela.formularios()[2] as No, digitado);
    expect(enviados()).toEqual([]);
    const salvar = tela.formularios()[2] as No;
    expect(salvar.todos("BUTTON").map((botao) => (botao as unknown as { textContent: string }).textContent)).toEqual([textos.gravarMinha]);
    expect(await enviarDaPagina(tela, salvar, digitado)).toMatchObject({ status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_servicos", { servicos: [expect.objectContaining({ funcao_id: GARCOM.id }), { funcao_id: BUFFET.id, unidade: "pacote", valor_centavos: 95000, descricao_pacote: "Buffet para 50 pessoas" }] }]]);
    await tela.fechar();
  });
});

describe("sem JavaScript, depois do conflito no outro formulário do cartão", () => {
  /** Os campos de um formulário da página desenhada no servidor, como o navegador os enviaria sem mexer em nada. */
  const camposDoForm = (form: string) => ({
    lido: /name="lido" value="([^"]*)"/.exec(form)?.[1] ?? "",
    pacote: /<textarea[^>]*name="pacote"[^>]*>\n?([^<]*)<\/textarea>/.exec(form)?.[1] ?? "",
    valor: /<input[^>]*name="valor" value="([^"]*)"/.exec(form)?.[1] ?? "",
  });
  /** A página que o servidor devolve ao envio: relê o perfil e desenha com a resposta. */
  const paginaDa = async (resposta: unknown) => desenhar(Servicos, await carregar(lerServicosDaTela, "/perfil/servicos"), resposta).split("<form");

  it("conflito ao tirar, e mudar só o preço: a descrição do outro aparelho fica", async () => {
    const lido = await lidoDe(BUFFET.id);
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: "Buffet para 80 pessoas" }];
    const recusada = await enviar(salvarServico, "/perfil/servicos", [["intencao", "tirar"], ["funcao_id", BUFFET.id], ["lido", lido]]);
    expect(recusada).toMatchObject({ falha: "mudou", intencao: "tirar" });
    // Depois do `split`, o pedaço 0 é o começo da página; salvar e tirar do segundo cartão são o 3 e o 4.
    const salvar = camposDoForm((await paginaDa(recusada))[3] ?? "");
    expect(salvar).toEqual({ lido: await lidoDe(BUFFET.id), pacote: "Buffet para 80 pessoas", valor: "900" });
    expect(await enviar(salvarServico, "/perfil/servicos", [["intencao", "salvar"], ["funcao_id", BUFFET.id], ["lido", salvar.lido], ["unidade", "pacote"], ["valor", "950"], ["valor_max", ""], ["pacote", salvar.pacote]])).toMatchObject({ status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_servicos", { servicos: [expect.anything(), expect.objectContaining({ valor_centavos: 95000, descricao_pacote: "Buffet para 80 pessoas" })] }]]);
  });

  it("conflito ao salvar: o formulário de tirar leva a marca do que a mesma página mostra", async () => {
    const lido = await lidoDe(BUFFET.id);
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: "Buffet para 80 pessoas" }];
    const recusada = await enviar(salvarServico, "/perfil/servicos", [["intencao", "salvar"], ["funcao_id", BUFFET.id], ["lido", lido], ["unidade", "pacote"], ["valor", "950"], ["valor_max", ""], ["pacote", "Buffet para 50 pessoas"]]);
    const pedacos = await paginaDa(recusada);
    expect(pedacos.join("<form")).toContain("Buffet para 80 pessoas");
    expect(camposDoForm(pedacos[4] ?? "").lido).toBe(await lidoDe(BUFFET.id));
  });

  const emOutroAparelho = (descricao_pacote: string) => (perfil.servicos = [garcom, { ...buffet, descricao_pacote }]);
  const salvarBuffet = (lido: string, valor = "950") => enviar(salvarServico, "/perfil/servicos", [["intencao", "salvar"], ["funcao_id", BUFFET.id], ["lido", lido], ["unidade", "pacote"], ["valor", valor], ["valor_max", ""], ["pacote", "Buffet para 50 pessoas"]]);
  const tirarBuffet = (lido: string) => enviar(salvarServico, "/perfil/servicos", [["intencao", "tirar"], ["funcao_id", BUFFET.id], ["lido", lido]]);

  it("conflito ao salvar, e a descrição muda de novo antes de a página ser desenhada: tirar dá conflito", async () => {
    const lido = await lidoDe(BUFFET.id);
    emOutroAparelho("Buffet para 80 pessoas");
    const recusada = await salvarBuffet(lido);
    expect(recusada).toMatchObject({ falha: "mudou", atual: { campos: { pacote: "Buffet para 80 pessoas" } } });
    emOutroAparelho("Buffet para 100 pessoas");
    const tirar = (await paginaDa(recusada))[4] ?? "";
    const segunda = await tirarBuffet(camposDoForm(tirar).lido);
    expect(segunda).toMatchObject({ falha: "mudou", intencao: "tirar", atual: { campos: { pacote: "Buffet para 100 pessoas" } } });
    expect(enviados()).toEqual([]);
    // Agora a versão nova está na tela, e a escolha tira.
    expect(await tirarBuffet(camposDoForm((await paginaDa(segunda))[4] ?? "").lido)).toMatchObject({ status: 303 });
  });

  it("conflito ao salvar: tirar o que a comparação mostra diz que é mesmo assim, e tira", async () => {
    const lido = await lidoDe(BUFFET.id);
    emOutroAparelho("Buffet para 80 pessoas");
    const recusada = await salvarBuffet(lido);
    const tirar = (await paginaDa(recusada))[4] ?? "";
    expect(tirar).toContain(`>${textos.servicos.tirarMesmo}</button>`);
    expect(await tirarBuffet(camposDoForm(tirar).lido)).toMatchObject({ status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_servicos", { servicos: [expect.objectContaining({ funcao_id: GARCOM.id })] }]]);
  });

  it("o serviço não estava na comparação e apareceu depois: tirar pede uma comparação nova", async () => {
    const lido = await lidoDe(BUFFET.id);
    perfil.servicos = [garcom];
    const recusada = await salvarBuffet(lido);
    expect(recusada).toMatchObject({ falha: "mudou", atual: null });
    emOutroAparelho("Buffet para 100 pessoas");
    const tirar = (await paginaDa(recusada))[4] ?? "";
    expect(tirar).toContain(`>${textos.servicos.sim}</button>`);
    expect(await tirarBuffet(camposDoForm(tirar).lido)).toMatchObject({ falha: "mudou", atual: { campos: { pacote: "Buffet para 100 pessoas" } } });
    expect(enviados()).toEqual([]);
  });

  it("salvar recusado por um campo, e o serviço muda antes de a página ser desenhada: tirar dá conflito", async () => {
    const recusada = await salvarBuffet(await lidoDe(BUFFET.id), "5");
    expect(recusada).toMatchObject({ falha: "campo" });
    emOutroAparelho("Buffet para 100 pessoas");
    expect(await tirarBuffet(camposDoForm((await paginaDa(recusada))[4] ?? "").lido)).toMatchObject({ falha: "mudou" });
    expect(enviados()).toEqual([]);
  });
});
