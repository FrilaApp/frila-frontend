/**
 * "Para comparar", embaixo do campo de valor ao publicar (frila-docs, design/valor-para-comparar-ao-publicar-a-vaga.md).
 * É só texto de apoio: as palavras são fechadas, e nada lê, compara nem registra o valor que a casa digitou. Dados sintéticos.
 */
import { act, createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, createRoutesStub, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { loader as abrirBusca } from "../app/rotas/contratante/busca";
import PublicarEscala, { action as enviarEscala, loader as abrirEscala } from "../app/rotas/contratante/publicar-escala";
import PublicarVaga, { action as enviarVaga, loader as abrirVaga } from "../app/rotas/contratante/publicar-vaga";
import { ITEM_VAZIO } from "../app/servidor/contratante/escala";
import { aindaVale, lerValoresParaComparar } from "../app/servidor/contratante/valores-para-comparar";
import textoDoWrangler from "../wrangler.jsonc?raw";
import { argumentos, CASA, CHAVE, ok, recusa } from "./contratante-apoio";
import { criarJanela, No } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const chave = vi.hoisted(() => ({ ligada: true }));
const ambiente = vi.hoisted(() => ({}) as { VALOR_PARA_COMPARAR?: string });
vi.mock("cloudflare:workers", () => ({ env: ambiente }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, valorParaCompararLigado: () => chave.ligada }));

const FONTE = "https://exemplo.invalid/convencao.pdf";
const PARAGRAFO = "A tabela é da convenção coletiva 2026/2028 e vale para empregados. Não é piso nem preço para autônomo. Você e o profissional combinam o valor.";
const id = (n: number) => `7b0f3c52-2f5e-4a57-9a35-${String(n).padStart(12, "0")}`;
/** As dez funções da tabela, com os valores da especificação, em reais. */
const DEZ: Array<[string, number, number]> = [
  ["garçom", 178, 252], ["garçonete", 178, 252], ["chapeiro", 178, 252], ["bartender", 178, 252], ["auxiliar de cozinha", 146, 202],
  ["auxiliar de bar", 146, 202], ["copeiro", 146, 202], ["churrasqueiro", 220, 305], ["cozinheiro de festa", 220, 305], ["maître", 265, 375],
];
const linha = (n: number, extra: object = {}) => {
  const [nome, dentro, fora] = DEZ[n] as [string, number, number];
  return { funcao_id: id(n), titulo: `Para comparar: ${nome} em serviço de bufê no DF`, valor_no_estabelecimento_centavos: dentro * 100, valor_fora_centavos: fora * 100, horas_limite: 7, fonte_url: FONTE, valido_ate: "2027-04-30", ...extra };
};
const TABELA = DEZ.map((_, n) => linha(n));
const [GARCOM, MAITRE, HOSTESS] = [id(0), id(9), id(50)] as [string, string, string];
const FUNCOES = [...DEZ.map(([nome], n) => ({ id: id(n), nome, categoria: "Salão" })), { id: HOSTESS, nome: "hostess", categoria: "Salão" }];
const cadastro = { id: CASA, nome: "Bar Sintético", tipo: "food_service", endereco: "Rua Sintética, 1", regiao_administrativa: "Gama", ponto: { latitude: -15.7, longitude: -47.8 }, papel: "administrador" };
const ROTA = "/rpc/valores_para_comparar";

/** O servidor de mentira. `recursos` e `tabela` podem ser uma resposta pronta ou uma promessa que não volta. */
function servidor({ recursos = { valor_sugerido: true } as unknown, tabela = ok(TABELA) as unknown } = {}) {
  const respostas: Record<string, unknown> = {
    "/rpc/meus_estabelecimentos": ok([{ id: CASA, nome: "Bar Sintético", papel: "administrador" }]),
    "/rpc/meu_estabelecimento": ok(cadastro),
    "/rpc/configuracao_do_app": recursos instanceof Promise ? recursos : ok({ recursos }),
    "/funcao": ok(FUNCOES),
    [ROTA]: tabela,
  };
  api.GET.mockImplementation(async (rota: string) => (await respostas[rota]) ?? recusa(500));
}
const pedidas = () => api.GET.mock.calls.filter(([rota]) => rota === ROTA);

const VAGA = { ...ITEM_VAZIO, funcao_id: GARCOM, dia: "2027-01-10", inicio: "18:00", fim: "23:00" };
const LADOS = {
  "Publicar vaga": {
    abrir: () => abrirVaga(argumentos(`/painel/publicar?casa=${CASA}`)),
    desenhar: (loaderData: object, valores?: object) => html(PublicarVaga, loaderData, valores && { erros: {}, valores: { ...VAGA, ...valores }, chave: CHAVE }),
  },
  "Publicar escala": {
    abrir: () => abrirEscala(argumentos(`/painel/escala?casa=${CASA}`)),
    desenhar: (loaderData: object, valores?: object) =>
      html(PublicarEscala, loaderData, valores && { erros: { evento: {}, itens: [{}] }, valores: { nome: "Festa", data: "2027-01-10", itens: [{ ...VAGA, ...valores }] }, chave: CHAVE, versao: "1" }),
  },
};
const html = (tela: unknown, loaderData: object, actionData?: object) =>
  renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(tela as never, { loaderData, actionData } as never) }]), { initialEntries: ["/"] }));
/** Só o bloco, do título ao link; `null` quando a tela não o tem. */
const bloco = (pagina: string) => /<div class="flex flex-col gap-1"><p class="text-sm font-semibold">Para comparar:.*?<\/a><\/div>/.exec(pagina)?.[0] ?? null;
const partes = (pagina: string) => [...(bloco(pagina) ?? "").matchAll(/<(?:p|a)[^>]*>([^<]*)</g)].map(([, texto]) => texto?.replaceAll("\u00a0", " "));

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
  chave.ligada = true;
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2027-01-05T15:00:00Z") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe.each(Object.entries(LADOS))("%s", (nomeDaTela, { abrir, desenhar }) => {
  const comTabela = async (valores?: object) => {
    servidor();
    return desenhar(await abrir(), valores);
  };

  it.each(DEZ.map(([nome, dentro, fora], n) => [nome, dentro, fora, n] as const))("%s: as palavras inteiras, na ordem, com o dinheiro sem centavos", async (nome, dentro, fora, n) => {
    expect(partes(await comTabela({ funcao_id: id(n) }))).toEqual([
      `Para comparar: ${nome} em serviço de bufê no DF`,
      `R$ ${dentro} no próprio estabelecimento ou R$ ${fora} fora dele, por até 7 horas, antes dos descontos.`,
      PARAGRAFO,
      "Ver a fonte",
    ]);
  });

  it.each([
    ["18:00", "01:00", null],
    ["18:00", "01:01", "Seu turno tem 7 horas e 1 minuto. A tabela vale para até 7."],
    ["10:00", "17:30", "Seu turno tem 7 horas e 30 minutos. A tabela vale para até 7."],
    ["18:00", "03:00", "Seu turno tem 9 horas. A tabela vale para até 7."],
    ["08:00", "20:15", "Seu turno tem 12 horas e 15 minutos. A tabela vale para até 7."],
  ])("turno das %s às %s: a linha do turno longo, por extenso, entre o parágrafo e o link", async (inicio, fim, frase) => {
    const [, , ...resto] = partes(await comTabela({ inicio, fim }));
    expect(resto).toEqual([PARAGRAFO, ...(frase ? [frase] : []), "Ver a fonte"]);
  });

  it("fica logo depois do campo do valor, fora do rótulo, e antes de 'Quantas pessoas'; o aviso do valor continua colado no campo", async () => {
    const pagina = await comTabela({ valor: "40" });
    const [antes = "", depois = ""] = pagina.split(bloco(pagina) as string);
    expect(antes).toMatch(/name="[^"]*valor"[^>]*\/><span id="aviso-[^"]*" role="status"[^>]*>Valor muito baixo\.<\/span><\/label>$/);
    expect(depois).toMatch(/^<label class="[^"]*">Quantas pessoas/);
  });

  it("é o mesmo para qualquer valor digitado, e o campo começa vazio e sem 'usar este valor'", async () => {
    const vazio = await comTabela({ valor: "" });
    expect(/<input[^>]*name="[^"]*valor"[^>]*>/.exec(vazio)?.[0]).toMatch(/ value=""/);
    for (const valor of ["40", "150", "178", "178,50", "400", "2.500", "abc"]) expect(bloco(await comTabela({ valor })), valor).toBe(bloco(vazio));
    expect(bloco(vazio)).not.toMatch(/<button|<input|<svg|<img|role=/);
    expect(vazio).not.toMatch(/usar este valor|preço justo|tabela do Frila/i);
    expect(vazio.match(/\bpiso\b/g)).toHaveLength(1);
  });

  it("'Ver a fonte' abre em outra aba, sem levar o endereço desta página nem mexer no formulário", async () => {
    expect(bloco(await comTabela({}))).toContain(`<a href="${FONTE}" target="_blank" rel="noopener noreferrer" class="inline-flex min-h-11 items-center self-start text-sm underline underline-offset-4">Ver a fonte</a>`);
  });

  it("falta a função, o início ou o fim, ou a função não tem linha: nada, e a página é a de sempre", async () => {
    // Cada abertura tem a sua chave de envio; o resto tem de ser igual.
    const semAChave = (pagina: string) => pagina.replace(/name="chave" value="[^"]*"/, "");
    for (const valores of [undefined, { funcao_id: "" }, { inicio: "" }, { fim: "" }, { inicio: "25:99" }, { funcao_id: HOSTESS }]) {
      chave.ligada = true;
      const pagina = await comTabela(valores);
      expect(bloco(pagina), JSON.stringify(valores)).toBeNull();
      chave.ligada = false;
      expect(semAChave(await comTabela(valores)), JSON.stringify(valores)).toBe(semAChave(pagina));
    }
  });

  it("uma leitura por abertura, sem parâmetro: a função e o valor não vão ao servidor", async () => {
    await comTabela({});
    expect(pedidas()).toHaveLength(1);
    expect(Object.keys(pedidas()[0]?.[1] as object)).toEqual(["signal"]);
  });

  it.each([
    ["a chave da web desligada", () => void (chave.ligada = false), {}],
    ["o recurso ausente no servidor", () => {}, { recursos: {} }],
    ["o recurso com outro valor que não `true`", () => {}, { recursos: { valor_sugerido: "true" } }],
    ["nenhum recurso na configuração", () => {}, { recursos: undefined }],
  ])("%s: a tabela nem é pedida, e nada dela vai à página", async (_caso, preparar, resposta) => {
    preparar();
    servidor("recursos" in resposta ? { recursos: resposta.recursos ?? null } : {});
    const dados = await abrir();
    expect(pedidas()).toHaveLength(0);
    expect(dados).not.toHaveProperty("paraComparar");
    expect(bloco(desenhar(dados, {}))).toBeNull();
  });

  it("com a chave da web desligada, nem a configuração é lida", async () => {
    chave.ligada = false;
    servidor();
    await abrir();
    expect(api.GET.mock.calls.map(([rota]) => rota).sort()).toEqual(["/funcao", "/rpc/meu_estabelecimento", "/rpc/meus_estabelecimentos"]);
  });

  it("tabela com erro, vazia ou fora do ar: nada, sem mensagem, e o resto da página abre", async () => {
    for (const tabela of [ok([]), recusa(403), recusa(500), ok({ codigo: "x" }), Promise.reject(new Error("rede"))]) {
      servidor({ tabela });
      const dados = await abrir();
      expect(dados.casa.id).toBe(CASA);
      expect(dados).not.toHaveProperty("paraComparar");
      expect(bloco(desenhar(dados, {}))).toBeNull();
    }
  });

  it("sem JavaScript: a página que volta do envio já traz o bloco da função e do horário escolhidos", async () => {
    servidor();
    const campos = { funcao_id: MAITRE, dia: "2027-01-10", inicio: "18:00", fim: "03:00", valor: "", posicoes: "1", modo: "urgencia", responsavel_local: "Gerente" };
    const daVaga = nomeDaTela === "Publicar vaga";
    const envio = daVaga ? campos : { nome: "Festa", data: "2027-01-10", itens: "1", intencao: "adicionar", ...Object.fromEntries(Object.entries(campos).map(([campo, valor]) => [`vagas.0.${campo}`, valor])) };
    const pedido = argumentos("/painel/publicar", { casa: CASA, chave: CHAVE, ...envio } as Record<string, string>);
    const resposta = await (daVaga ? enviarVaga(pedido) : enviarEscala(pedido));
    expect(pedidas()).toHaveLength(0);
    const pagina = html(daVaga ? PublicarVaga : PublicarEscala, await abrir(), resposta);
    expect(partes(pagina).slice(0, 2)).toEqual(["Para comparar: maître em serviço de bufê no DF", "R$ 265 no próprio estabelecimento ou R$ 375 fora dele, por até 7 horas, antes dos descontos."]);
    expect(partes(pagina)[3]).toBe("Seu turno tem 9 horas. A tabela vale para até 7.");
    // Na escala, a vaga recém-adicionada não tem função: só a primeira mostra o bloco.
    expect(pagina.split("Para comparar:")).toHaveLength(2);
  });

  it("com JavaScript: o bloco entra, troca e some conforme a função e o horário, sem nova leitura", async () => {
    servidor();
    const loaderData = await abrir();
    const tela = await montar(nomeDaTela === "Publicar vaga" ? PublicarVaga : PublicarEscala, loaderData);
    const lidas = api.GET.mock.calls.length;
    const [funcao, inicio, fim, valor] = ["funcao_id", "inicio", "fim", "valor"].map((campo) => (nomeDaTela === "Publicar vaga" ? campo : `vagas.0.${campo}`)) as [string, string, string, string];
    expect(tela.texto()).not.toContain("Para comparar");
    await tela.mudar(funcao, GARCOM);
    await tela.mudar(inicio, "18:00");
    expect(tela.texto()).not.toContain("Para comparar");
    await tela.mudar(fim, "23:00");
    expect(tela.texto()).toContain("Para comparar: garçom em serviço de bufê no DF");
    expect(tela.texto()).not.toContain("Seu turno tem");
    await tela.mudar(fim, "03:00");
    expect(tela.texto()).toContain("Seu turno tem 9 horas. A tabela vale para até 7.");
    await tela.mudar(funcao, MAITRE);
    expect(tela.texto()).toContain("Para comparar: maître em serviço de bufê no DF");
    expect(tela.texto()).not.toContain("garçom em serviço");
    const antes = tela.texto();
    await tela.mudar(valor, "178");
    expect(tela.texto()).toBe(antes);
    await tela.mudar(funcao, HOSTESS);
    expect(tela.texto()).not.toContain("Para comparar");
    expect(api.GET.mock.calls).toHaveLength(lidas);
    expect(api.POST).not.toHaveBeenCalled();
    tela.desmontar();
  });

  it("o que a pessoa escolheu antes de a página ligar conta: o bloco aparece sem ela mexer de novo", async () => {
    servidor();
    const loaderData = await abrir();
    const prefixo = nomeDaTela === "Publicar vaga" ? "" : "vagas.0.";
    const noFormulario: Record<string, string> = { [`[name="${prefixo}funcao_id"]`]: GARCOM, [`[name="${prefixo}inicio"]`]: "18:00", [`[name="${prefixo}fim"]`]: "03:00" };
    vi.spyOn(No.prototype, "querySelector").mockImplementation((seletor) => (seletor in noFormulario ? ({ value: noFormulario[seletor] } as unknown as No) : null));
    const tela = await montar(nomeDaTela === "Publicar vaga" ? PublicarVaga : PublicarEscala, loaderData);
    expect(tela.texto()).toContain("Para comparar: garçom em serviço de bufê no DF");
    expect(tela.texto()).toContain("Seu turno tem 9 horas. A tabela vale para até 7.");
    tela.desmontar();
  });

  it("o aparelho dormiu e a tabela venceu: ao voltar para a aba, o bloco some; ao sair da tela, nada fica ouvindo", async () => {
    vi.useFakeTimers({ toFake: ["Date", "setTimeout", "clearTimeout"], now: new Date("2027-04-30T20:00:00Z") });
    servidor();
    const prefixo = nomeDaTela === "Publicar vaga" ? "" : "vagas.0.";
    const tela = await montar(nomeDaTela === "Publicar vaga" ? PublicarVaga : PublicarEscala, await abrir());
    for (const [campo, valor] of [["funcao_id", GARCOM], ["inicio", "18:00"], ["fim", "23:00"]] as const) await tela.mudar(prefixo + campo, valor);
    const voltar = () => act(async () => tela.ouvintes.get("visibilitychange")?.());
    await voltar();
    expect(tela.texto()).toContain("Para comparar");
    // O relógio andou, e a espera não: é o que acontece com o aparelho dormindo.
    vi.setSystemTime(new Date("2027-05-01T12:00:00Z"));
    expect(tela.texto()).toContain("Para comparar");
    await voltar();
    expect(tela.texto()).not.toContain("Para comparar");
    tela.desmontar();
    expect(tela.ouvintes.has("visibilitychange")).toBe(false);
  });

  it("a tabela vence com a tela aberta: o bloco some sozinho", async () => {
    vi.useFakeTimers({ toFake: ["Date", "setTimeout", "clearTimeout"], now: new Date("2027-05-01T02:59:00Z") });
    servidor();
    const loaderData = await abrir();
    const tela = await montar(nomeDaTela === "Publicar vaga" ? PublicarVaga : PublicarEscala, loaderData, nomeDaTela === "Publicar vaga"
      ? { erros: {}, valores: VAGA, chave: CHAVE }
      : { erros: { evento: {}, itens: [{}] }, valores: { nome: "", data: "", itens: [VAGA] }, chave: CHAVE, versao: "1" });
    await act(async () => vi.advanceTimersByTime(59_000));
    expect(tela.texto()).toContain("Para comparar");
    await act(async () => vi.advanceTimersByTime(1_000));
    expect(tela.texto()).not.toContain("Para comparar");
    tela.desmontar();
  });
});

const vigiarLogs = () => (["log", "info", "warn", "error", "debug"] as const).map((metodo) => vi.spyOn(console, metodo).mockImplementation(() => {}));

/** Monta a tela com o React de verdade; `mudar` faz o que o navegador faz quando a pessoa mexe num campo. */
async function montar(tela: unknown, loaderData: object, actionData?: object) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/painel/publicar", vi.fn());
  // Sem `oninput`, o React acha que o navegador não tem o evento `input`.
  const ouvintes = new Map<string, () => void>();
  const addEventListener = (evento: string, ouvinte: () => void) => void ouvintes.set(evento, ouvinte);
  Object.assign(documento, { addEventListener, removeEventListener: (evento: string) => void ouvintes.delete(evento), oninput: null });
  for (const [nome, valor] of Object.entries({ window: janela, document: documento, HTMLIFrameElement: janela.HTMLIFrameElement, IS_REACT_ACT_ENVIRONMENT: true })) vi.stubGlobal(nome, valor);
  const { createRoot } = await import("react-dom/client");
  const roteador = createMemoryRouter([{ path: "/", element: createElement(tela as never, { loaderData, actionData } as never) }]);
  const raiz = createRoot(corpo as never);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  const nomeDe = (no: No) => (no as No & { name?: string }).name || no.getAttribute("name");
  return {
    ouvintes,
    texto: () => corpo.textContent.replaceAll("\u00a0", " "),
    mudar: (nome: string, value: string) =>
      act(async () => {
        const campo = [...corpo.todos("SELECT"), ...corpo.todos("INPUT")].find((no) => nomeDe(no) === nome) as No;
        const evento = new Event(campo.nodeName === "SELECT" ? "change" : "input", { bubbles: true });
        Object.defineProperty(evento, "target", { value: Object.assign(campo, { value, name: nome }) });
        corpo.dispatchEvent(evento);
      }),
    desmontar: () => {
      act(() => raiz.unmount());
      roteador.dispose();
    },
  };
}

it("escala: cada vaga tem o seu bloco, com a sua função e a sua duração", async () => {
  servidor();
  const itens = [VAGA, { ...VAGA, funcao_id: HOSTESS }, { ...VAGA, funcao_id: MAITRE, fim: "03:00" }];
  const pagina = html(PublicarEscala, await abrirEscala(argumentos(`/painel/escala?casa=${CASA}`)), { erros: { evento: {}, itens: [{}, {}, {}] }, valores: { nome: "", data: "", itens }, chave: CHAVE, versao: "1" });
  const [, primeira = "", segunda = "", terceira = ""] = pagina.split("<legend class=\"px-1");
  expect(partes(primeira)).toHaveLength(4);
  expect(bloco(segunda)).toBeNull();
  expect(partes(terceira)).toContain("Seu turno tem 9 horas. A tabela vale para até 7.");
});

it("escala, com JavaScript: mexer numa vaga não muda o bloco da outra", async () => {
  servidor();
  const loaderData = await abrirEscala(argumentos(`/painel/escala?casa=${CASA}`));
  const tela = await montar(PublicarEscala, loaderData, { erros: { evento: {}, itens: [{}, {}] }, valores: { nome: "", data: "", itens: [VAGA, VAGA] }, chave: CHAVE, versao: "1" });
  await tela.mudar("vagas.1.funcao_id", MAITRE);
  await tela.mudar("vagas.1.fim", "03:00");
  const [, primeira = "", segunda = ""] = tela.texto().split("Para comparar: ");
  expect(primeira).toMatch(/^garçom em serviço/);
  expect(primeira).not.toContain("Seu turno tem");
  expect(segunda).toMatch(/^maître em serviço.*Seu turno tem 9 horas\. A tabela vale para até 7\./);
  tela.desmontar();
});

describe("a leitura da tabela", () => {
  const ler = () => lerValoresParaComparar(api as never, true);

  it("linha incompleta não chega à tela; as outras chegam", async () => {
    const quebradas = [
      { titulo: " " }, { titulo: undefined }, { valor_no_estabelecimento_centavos: 0 }, { valor_fora_centavos: -1 }, { valor_fora_centavos: "25200" }, { horas_limite: 0 }, { horas_limite: null },
      { fonte_url: "http://exemplo.invalid/x.pdf" }, { fonte_url: "javascript:alert(1)" }, { fonte_url: "https://" }, { fonte_url: undefined },
      { valido_ate: undefined }, { valido_ate: "sem data" }, { valido_ate: "2027-02-30" }, { funcao_id: "" },
    ];
    for (const extra of quebradas) {
      servidor({ tabela: ok([linha(0, extra), linha(9)]) });
      expect((await ler()).map(({ funcao_id }) => funcao_id), JSON.stringify(extra)).toEqual([MAITRE]);
    }
  });

  it("dinheiro quebrado sai com centavos, e o milhar com ponto; o 'R$' não se separa do número", async () => {
    servidor({ tabela: ok([linha(0, { valor_no_estabelecimento_centavos: 17850, valor_fora_centavos: 125000 })]) });
    const pagina = LADOS["Publicar vaga"].desenhar(await LADOS["Publicar vaga"].abrir(), {});
    expect(pagina).toContain("R$\u00a0178,50 no próprio estabelecimento ou R$\u00a01.250 fora dele");
  });

  it("30/04/2027 é o último dia, no horário de Brasília", async () => {
    expect(aindaVale("2027-04-30", Date.parse("2027-05-01T02:59:59Z"))).toBe(true);
    expect(aindaVale("2027-04-30", Date.parse("2027-05-01T03:00:00Z"))).toBe(false);
    servidor();
    vi.setSystemTime(new Date("2027-05-01T02:59:59Z"));
    expect(await ler()).toHaveLength(10);
    vi.setSystemTime(new Date("2027-05-01T03:00:00Z"));
    expect(await ler()).toEqual([]);
  });

  it("servidor que demora, na configuração ou na tabela, não segura a página", async () => {
    vi.useRealTimers();
    const nunca = () => new Promise<never>(() => {});
    for (const resposta of [{ recursos: nunca() }, { tabela: nunca() }]) {
      servidor(resposta);
      const inicio = performance.now();
      expect(await ler()).toEqual([]);
      // 1,5 segundo, com folga para a máquina ocupada. O número fica aqui: pela constante, aumentar o prazo passaria.
      expect(performance.now() - inicio).toBeLessThan(2_400);
    }
  });
});

describe("nada depende da tabela", () => {
  const campos = { funcao_id: GARCOM, dia: "2027-01-10", inicio: "18:00", fim: "03:00", posicoes: "2", modo: "urgencia", responsavel_local: "Gerente" };

  it("publicar manda o mesmo pedido com o recurso ligado e desligado, para qualquer valor, e nada é escrito em log", async () => {
    const logs = vigiarLogs();
    api.POST.mockImplementation(async (rota: string) => (rota === "/rpc/publicar_escala" ? ok({ evento_id: "e", vagas: ["v"] }) : ok({ vaga_id: "v", posicoes: ["p"] })));
    const pedidosCom = async (ligada: boolean) => {
      chave.ligada = ligada;
      servidor();
      api.POST.mockClear();
      api.GET.mockClear();
      for (const valor of ["40", "178", "178,50", "2.500"]) {
        await enviarVaga(argumentos("/painel/publicar", { casa: CASA, chave: CHAVE, ...campos, valor })).catch(() => {});
        await enviarEscala(argumentos("/painel/escala", { casa: CASA, chave: CHAVE, nome: "Festa", data: "2027-01-10", itens: "1", ...Object.fromEntries(Object.entries({ ...campos, valor }).map(([campo, v]) => [`vagas.0.${campo}`, v])) }));
      }
      expect(pedidas()).toHaveLength(0);
      return JSON.stringify([api.POST.mock.calls.map(([rota, pedido]) => [rota, pedido.body]), api.GET.mock.calls.map(([rota]) => rota)]);
    };
    const ligado = await pedidosCom(true);
    expect(JSON.parse(ligado)[0]).toHaveLength(8);
    expect(await pedidosCom(false)).toBe(ligado);
    for (const log of logs) expect(log).not.toHaveBeenCalled();
  });

  it("ler a tabela, desenhar a tela, digitar o valor e falhar a leitura também não escrevem nada em log", async () => {
    const logs = vigiarLogs();
    for (const [nome, { abrir, desenhar }] of Object.entries(LADOS)) {
      for (const resposta of [{}, { tabela: ok([linha(0, { titulo: "" })]) }, { tabela: recusa(500) }, { tabela: Promise.reject(new Error("rede")) }]) {
        servidor(resposta);
        desenhar(await abrir(), { valor: "40" });
      }
      servidor();
      const tela = await montar(nome === "Publicar vaga" ? PublicarVaga : PublicarEscala, await abrir());
      const prefixo = nome === "Publicar vaga" ? "" : "vagas.0.";
      for (const [campo, valor] of [["funcao_id", GARCOM], ["inicio", "18:00"], ["fim", "03:00"], ["valor", "40"]] as const) await tela.mudar(prefixo + campo, valor);
      expect(tela.texto()).toContain("Seu turno tem 9 horas.");
      tela.desmontar();
    }
    for (const log of logs) expect(log).not.toHaveBeenCalled();
  });

  it("só as duas telas de publicar usam o bloco: a busca e a chamada direta não pedem a tabela", async () => {
    servidor();
    await abrirBusca(argumentos(`/casa/busca?casa=${CASA}`)).catch(() => {});
    expect(pedidas()).toHaveLength(0);
    const fontes = import.meta.glob("../app/**/*.{ts,tsx}", { query: "?raw", import: "default", eager: true }) as Record<string, string>;
    const usam = (trecho: RegExp) => Object.entries(fontes).filter(([arquivo, codigo]) => !/gerado/.test(arquivo) && trecho.test(codigo)).map(([arquivo]) => arquivo.replace("../app/", "")).sort();
    expect(usam(/from "\.\/para-comparar"/)).toEqual(["rotas/contratante/publicar-escala.tsx", "rotas/contratante/publicar-vaga.tsx"]);
    expect(usam(/lerValoresParaComparar\(/)).toEqual(["rotas/contratante/publicar-escala.tsx", "rotas/contratante/publicar-vaga.tsx", "servidor/contratante/valores-para-comparar.ts"]);
  });
});

describe("a chave VALOR_PARA_COMPARAR", () => {
  it("só 'ligado' liga; ausente é desligada", async () => {
    const { valorParaCompararLigado } = await vi.importActual<typeof import("../app/servidor/deste-ambiente")>("../app/servidor/deste-ambiente");
    expect(valorParaCompararLigado()).toBe(false);
    for (const [valor, liga] of [["ligado", true], ["", false], ["1", false], ["desligado", false]] as const) {
      ambiente.VALOR_PARA_COMPARAR = valor;
      expect(valorParaCompararLigado(), valor).toBe(liga);
    }
    delete ambiente.VALOR_PARA_COMPARAR;
  });

  it("no wrangler.jsonc: ligada no dev e na produção", () => {
    const config = JSON.parse(textoDoWrangler.replace(/^\/\*[\s\S]*?\*\//, "").replace(/^\s*\/\/.*$/gm, "")) as { vars: Record<string, string>; env: { producao: { vars: Record<string, string> } } };
    expect(config.vars.VALOR_PARA_COMPARAR).toBe("ligado");
    expect(config.env.producao.vars.VALOR_PARA_COMPARAR).toBe("ligado");
  });
});
