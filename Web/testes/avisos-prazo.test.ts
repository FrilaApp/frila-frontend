/** A tela de avisos montada de verdade, com o Firebase ou o servidor sem responder: ligar e desligar têm fim, e dá para tentar de novo. Dados sintéticos. */
import { act, createElement } from "react";
import { createMemoryRouter, Outlet, RouterProvider, useLoaderData } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { criarJanela, type No } from "./dom-minimo";

const firebase = vi.hoisted(() => ({ tirarToken: vi.fn<() => Promise<string>>(), apagarToken: vi.fn<() => Promise<boolean>>() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/pwa/token-do-push", () => firebase);
vi.mock("../app/pwa/navegador", () => ({ usePlataforma: () => "outro" }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null }));

// Frase final do Design, inteira: não muda sozinha.
const DEMOROU = "Não deu para ligar os avisos a tempo. Tente de novo. Se não resolver, confira a internet ou tente mais tarde.";
const nunca = () => new Promise<never>(() => {});
const enviados: string[] = [];
/** O que fica no navegador entre uma página e outra. */
const guardado = new Map<string, string>();
const armazenamento = { getItem: (nome: string) => guardado.get(nome) ?? null, setItem: (nome: string, valor: string) => void guardado.set(nome, valor), removeItem: (nome: string) => void guardado.delete(nome) };
let responder: () => Promise<unknown> = async () => ({ ok: true });
let desmontar = () => {};

let Avisos: unknown;

beforeEach(async () => {
  // A tela guarda, fora do componente, o que ainda está a caminho: cada teste começa com a página recém-aberta.
  vi.resetModules();
  Avisos = (await import("../app/rotas/avisos")).default;
  vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "Date"] });
  firebase.tirarToken.mockReset();
  firebase.apagarToken.mockReset().mockResolvedValue(true);
  enviados.length = 0;
  guardado.clear();
  responder = async () => ({ ok: true });
});
afterEach(() => {
  desmontar();
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

async function montar({ registrado = false, permissao = "granted" as NotificationPermission, pedir = async () => "granted", serviceWorker = {} } = {}) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/avisos", vi.fn());
  const Notification = { permission: permissao, requestPermission: async () => ((Notification.permission = (await pedir()) as NotificationPermission), Notification.permission) };
  Object.assign(janela, { PushManager: {}, Notification });
  for (const [nome, valor] of Object.entries({ window: janela, document: documento, navigator: { serviceWorker, userAgent: "Chrome" }, localStorage: armazenamento, Notification, HTMLIFrameElement: janela.HTMLIFrameElement, IS_REACT_ACT_ENVIRONMENT: true })) vi.stubGlobal(nome, valor);
  const { createRoot } = await import("react-dom/client");
  // O que o servidor sabe deste navegador: a tela relê depois de cada envio.
  let noServidor = registrado;
  const loader = () => ({ config: { apiKey: "a", projectId: "b", messagingSenderId: "c", appId: "d" }, registrado: noServidor });
  const action = async ({ request }: { request: Request }) => {
    const formulario = await request.formData();
    const desligar = formulario.get("intencao") === "desligar";
    enviados.push(desligar ? (formulario.get("token_apagado") === "sim" ? "desligar com o token apagado" : "desligar") : String(formulario.get("token_fcm")));
    const resposta = await responder();
    if ((resposta as { ok: boolean }).ok) noServidor = !desligar;
    return resposta;
  };
  const Tela = () => createElement(Avisos as never, { loaderData: useLoaderData() } as never);
  const roteador = createMemoryRouter(
    [{ path: "/", Component: Outlet, HydrateFallback: () => null, children: [{ index: true, Component: () => "Início" }, { path: "avisos", Component: Tela, loader, action }] }],
    { initialEntries: ["/avisos"] },
  );
  const raiz = createRoot(corpo as never);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = () => {
    act(() => raiz.unmount());
    roteador.dispose();
    desmontar = () => {};
  };
  const botao = () => corpo.todos("BUTTON")[0] as No & { disabled?: boolean };
  const avisos = () => {
    const comAlerta = (no: No): string[] => [...(no.getAttribute("role") === "alert" ? [no.textContent] : []), ...no.childNodes.flatMap(comAlerta)];
    return comAlerta(corpo);
  };
  return {
    texto: () => corpo.textContent,
    ir: (caminho: string) => act(async () => roteador.navigate(caminho)),
    noServidor: () => noServidor,
    botao: () => ({ nome: botao().textContent, apagado: botao().hasAttribute("disabled") || botao().disabled === true }),
    avisos,
    tocar: () =>
      act(async () => {
        const evento = new Event("click", { bubbles: true });
        Object.defineProperty(evento, "target", { value: botao() });
        corpo.dispatchEvent(evento);
      }),
    passar: (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms))),
  };
}

it("o Firebase não responde: aos 20 segundos, diz o que houve e oferece tentar de novo", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar();
  expect(tela.botao()).toEqual({ nome: "Ligar avisos", apagado: false });
  await tela.tocar();
  await tela.passar(19_900);
  expect(tela.botao()).toEqual({ nome: "Ligando…", apagado: true });
  expect(tela.avisos()).toEqual([]);
  await tela.passar(100);
  expect(tela.botao()).toEqual({ nome: "Tentar de novo", apagado: false });
  expect(tela.avisos()).toEqual([DEMOROU]);
  // De novo: o aviso some enquanto tenta, e agora dá certo.
  firebase.tirarToken.mockResolvedValue("token-novo");
  await tela.tocar();
  expect(enviados).toEqual(["token-novo"]);
  expect(tela.avisos()).toEqual([]);
});

it("a resposta que chega depois do prazo não liga nada por conta própria", async () => {
  let chegar: (token: string) => void = () => {};
  firebase.tirarToken.mockImplementation(() => new Promise((ok) => (chegar = ok)));
  const tela = await montar();
  await tela.tocar();
  await tela.passar(20_000);
  await act(async () => chegar("token-atrasado"));
  expect(enviados).toEqual([]);
  expect(tela.avisos()).toEqual([DEMOROU]);
});

it("o servidor do Frila não responde ao registro: o mesmo prazo vale", async () => {
  firebase.tirarToken.mockResolvedValue("token");
  responder = nunca;
  const tela = await montar();
  await tela.tocar();
  expect(enviados).toEqual(["token"]);
  await tela.passar(20_000);
  expect(tela.botao()).toEqual({ nome: "Tentar de novo", apagado: false });
  expect(tela.avisos()).toEqual([DEMOROU]);
});

/** Passa do prazo com o servidor ainda sem responder ao primeiro envio; devolve como responder a ele. */
async function primeiroEnvioPendente() {
  let chegar: (resposta: { ok: boolean }) => void = () => {};
  firebase.tirarToken.mockResolvedValue("primeiro");
  responder = () => new Promise((ok) => (chegar = ok));
  const tela = await montar();
  await tela.tocar();
  await tela.passar(20_000);
  expect(tela.avisos()).toEqual([DEMOROU]);
  return { tela, chegar: (resposta: { ok: boolean }) => act(async () => chegar(resposta)) };
}

it("o servidor confirma depois do prazo: os avisos estão ligados de verdade, e a frase do prazo some", async () => {
  const { tela, chegar } = await primeiroEnvioPendente();
  await chegar({ ok: true });
  expect(tela.texto()).toContain("Os avisos estão ligados neste aparelho.");
  expect(tela.avisos()).toEqual([]);
  expect(tela.botao()).toEqual({ nome: "Desligar avisos neste aparelho", apagado: false });
});

it("o servidor recusa depois do prazo: continua a frase do prazo", async () => {
  const { tela, chegar } = await primeiroEnvioPendente();
  await chegar({ ok: false });
  expect(tela.avisos()).toEqual([DEMOROU]);
  expect(tela.botao()).toEqual({ nome: "Tentar de novo", apagado: false });
});

it("tentar de novo com o primeiro envio pendente: a recusa do primeiro não mexe na segunda tentativa nem no prazo dela", async () => {
  const { tela, chegar } = await primeiroEnvioPendente();
  firebase.tirarToken.mockImplementation(nunca);
  await tela.tocar();
  await tela.passar(5_000);
  await chegar({ ok: false });
  expect(tela.botao()).toEqual({ nome: "Ligando…", apagado: true });
  expect(tela.avisos()).toEqual([]);
  await tela.passar(14_900);
  expect(tela.botao().nome).toBe("Ligando…");
  await tela.passar(100);
  expect(tela.botao()).toEqual({ nome: "Tentar de novo", apagado: false });
  expect(tela.avisos()).toEqual([DEMOROU]);
});

it("tentar de novo e o primeiro envio dá certo: ligou, e a segunda tentativa acaba sem frase nem novo envio", async () => {
  const { tela, chegar } = await primeiroEnvioPendente();
  let token: (valor: string) => void = () => {};
  firebase.tirarToken.mockImplementation(() => new Promise((ok) => (token = ok)));
  await tela.tocar();
  await chegar({ ok: true });
  expect(tela.botao()).toEqual({ nome: "Desligar avisos neste aparelho", apagado: false });
  await act(async () => token("segundo"));
  await tela.passar(60_000);
  expect(tela.avisos()).toEqual([]);
  expect(enviados).toEqual(["primeiro"]);
});

it("tentar de novo não manda um segundo registro com o primeiro ainda no servidor", async () => {
  const { tela, chegar } = await primeiroEnvioPendente();
  firebase.tirarToken.mockResolvedValue("segundo");
  await tela.tocar();
  expect(enviados).toEqual(["primeiro"]);
  responder = async () => ({ ok: true });
  await chegar({ ok: false });
  expect(enviados).toEqual(["primeiro", "segundo"]);
  expect(tela.botao()).toEqual({ nome: "Desligar avisos neste aparelho", apagado: false });
});

it("o tempo que a pessoa leva para responder à permissão não conta no prazo", async () => {
  let permitir: (resposta: string) => void = () => {};
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar({ permissao: "default", pedir: () => new Promise((ok) => (permitir = ok)) });
  await tela.tocar();
  await tela.passar(60_000);
  expect(tela.avisos()).toEqual([]);
  await act(async () => permitir("granted"));
  await tela.passar(19_900);
  expect(tela.avisos()).toEqual([]);
  await tela.passar(100);
  expect(tela.avisos()).toEqual([DEMOROU]);
});

it("deu certo a tempo: nenhum aviso depois", async () => {
  firebase.tirarToken.mockResolvedValue("token");
  const tela = await montar();
  await tela.tocar();
  await tela.passar(60_000);
  expect(tela.avisos()).toEqual([]);
});

it("com os avisos já ligados, a renovação que não responde não segura o botão de desligar nem diz que não ligou", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  expect(tela.botao()).toEqual({ nome: "Desligar avisos neste aparelho", apagado: false });
  await tela.passar(20_000);
  expect(tela.botao()).toEqual({ nome: "Desligar avisos neste aparelho", apagado: false });
  expect(tela.avisos()).toEqual([]);
});

// Frases finais do Design, inteiras: dizem que os avisos ainda podem chegar e dão uma saída que não depende do Frila.
const DEMOROU_A_DESLIGAR = "Não deu para confirmar que os avisos foram desligados, e eles ainda podem chegar. Tente de novo. Se não resolver, bloqueie as notificações do Frila nos ajustes do navegador ou do aparelho.";
const FALHOU_AO_DESLIGAR = "Não deu para desligar os avisos, e eles ainda podem chegar. Tente de novo em instantes. Se não resolver, bloqueie as notificações do Frila nos ajustes do navegador ou do aparelho.";
/** Depois da falha, o botão guarda o nome: "Tentar de novo", embaixo de "Os avisos estão ligados", não diz tentar o quê. */
const DESLIGAR = { nome: "Desligar avisos neste aparelho", apagado: false };

it("desligar vale com o Firebase calado: o servidor é avisado na hora, sem esperar por ele", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  firebase.apagarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  await tela.tocar();
  expect(enviados).toEqual(["desligar"]);
  expect(firebase.apagarToken).toHaveBeenCalledTimes(1);
  expect(tela.texto()).toContain("Os avisos estão desligados neste aparelho.");
  expect(tela.botao()).toEqual({ nome: "Ligar avisos", apagado: false });
  await tela.passar(60_000);
  expect(tela.avisos()).toEqual([]);
});

it("a renovação que responde depois de desligar não liga de novo", async () => {
  let chegar: (token: string) => void = () => {};
  firebase.tirarToken.mockImplementation(() => new Promise((ok) => (chegar = ok)));
  const tela = await montar({ registrado: true });
  await tela.tocar();
  await act(async () => chegar("token-atrasado"));
  expect(enviados).toEqual(["desligar"]);
});

it("a renovação que responde com o desligar ainda a caminho não passa por cima dele", async () => {
  let chegar: (token: string) => void = () => {};
  firebase.tirarToken.mockImplementation(() => new Promise((ok) => (chegar = ok)));
  const tela = await montar({ registrado: true });
  responder = nunca;
  await tela.tocar();
  await act(async () => chegar("token-atrasado"));
  expect(enviados).toEqual(["desligar"]);
  expect(tela.botao()).toEqual({ nome: "Desligando…", apagado: true });
});

it("o servidor não confirma o desligar: aos 20 segundos diz o que houve, e tentar de novo desliga", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  responder = nunca;
  await tela.tocar();
  await tela.passar(19_900);
  expect(tela.botao()).toEqual({ nome: "Desligando…", apagado: true });
  expect(tela.avisos()).toEqual([]);
  await tela.passar(100);
  expect(tela.botao()).toEqual(DESLIGAR);
  expect(tela.avisos()).toEqual([DEMOROU_A_DESLIGAR]);
  responder = async () => ({ ok: true });
  await tela.tocar();
  expect(enviados).toEqual(["desligar", "desligar"]);
  expect(tela.avisos()).toEqual([]);
});

it("o servidor confirma o desligar depois do prazo: desligado, sem a frase; se recusa, a frase fica", async () => {
  for (const ok of [true, false]) {
    firebase.tirarToken.mockImplementation(nunca);
    const tela = await montar({ registrado: true });
    let chegar: (resposta: { ok: boolean }) => void = () => {};
    responder = () => new Promise((seguir) => (chegar = seguir));
    await tela.tocar();
    await tela.passar(20_000);
    await act(async () => chegar({ ok }));
    expect(tela.avisos()).toEqual(ok ? [] : [DEMOROU_A_DESLIGAR]);
    expect(tela.botao()).toEqual(ok ? { nome: "Ligar avisos", apagado: false } : DESLIGAR);
    desmontar();
  }
});

it("o servidor recusa o desligar: a tela diz, e não fala em ligar", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  responder = async () => ({ ok: false });
  await tela.tocar();
  expect(tela.avisos()).toEqual([FALHOU_AO_DESLIGAR]);
  expect(tela.botao()).toEqual(DESLIGAR);
});

it("o Firebase recusa apagar o token: desligar vale do mesmo jeito", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  firebase.apagarToken.mockRejectedValue(new Error("fora do ar"));
  const tela = await montar({ registrado: true });
  await tela.tocar();
  expect(enviados).toEqual(["desligar"]);
  expect(tela.avisos()).toEqual([]);
});

/** Uma resposta que o teste solta quando quer. */
function depois<T>() {
  let soltar: (valor: T) => void = () => {};
  const promessa = new Promise<T>((ok) => (soltar = ok));
  return { promessa, soltar: (valor: T) => act(async () => soltar(valor)) };
}
const DESLIGADOS = "Os avisos estão desligados neste aparelho.";

it("a renovação de uma visita que já acabou não registra o aparelho de novo depois do desligar", async () => {
  const daPrimeira = depois<string>();
  firebase.tirarToken.mockReturnValueOnce(daPrimeira.promessa).mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  await tela.ir("/");
  await tela.ir("/avisos");
  await tela.tocar();
  expect(tela.texto()).toContain(DESLIGADOS);
  await daPrimeira.soltar("token-orfao");
  expect(enviados).toEqual(["desligar"]);
  expect(tela.texto()).toContain(DESLIGADOS);
});

/** Com os avisos ligados, a renovação já saiu para o servidor, que ainda não respondeu. */
async function renovacaoNoServidor() {
  const registro = depois<{ ok: boolean }>();
  firebase.tirarToken.mockResolvedValueOnce("renovado").mockImplementation(nunca);
  responder = () => {
    responder = async () => ({ ok: true });
    return registro.promessa;
  };
  const tela = await montar({ registrado: true });
  expect(enviados).toEqual(["renovado"]);
  return { tela, registro };
}

it("desligar com a renovação ainda no servidor: a remoção só sai depois dela, e o aparelho termina fora", async () => {
  for (const ok of [true, false]) {
    enviados.length = 0;
    const { tela, registro } = await renovacaoNoServidor();
    await tela.passar(20_000);
    await tela.tocar();
    expect(enviados).toEqual(["renovado"]);
    expect(tela.botao()).toEqual({ nome: "Desligando…", apagado: true });
    await registro.soltar({ ok });
    expect(enviados).toEqual(["renovado", "desligar"]);
    expect(tela.texto()).toContain(DESLIGADOS);
    expect(tela.avisos()).toEqual([]);
    expect(tela.noServidor()).toBe(false);
    desmontar();
  }
});

it("a renovação não responde: o desligar também tem fim, tentar de novo não manda dois, e a remoção sai quando ela responder", async () => {
  const { tela, registro } = await renovacaoNoServidor();
  await tela.passar(20_000);
  await tela.tocar();
  await tela.passar(20_000);
  expect(tela.botao()).toEqual(DESLIGAR);
  expect(tela.avisos()).toEqual([DEMOROU_A_DESLIGAR]);
  await tela.tocar();
  await tela.passar(20_000);
  expect(tela.avisos()).toEqual([DEMOROU_A_DESLIGAR]);
  await registro.soltar({ ok: true });
  expect(enviados).toEqual(["renovado", "desligar"]);
  expect(tela.texto()).toContain(DESLIGADOS);
  expect(tela.avisos()).toEqual([]);
});

it("a renovação ainda no servidor é de outra visita: o desligar também espera por ela", async () => {
  const { tela, registro } = await renovacaoNoServidor();
  await tela.ir("/");
  await tela.ir("/avisos");
  await tela.tocar();
  await tela.passar(15_000);
  expect(enviados).toEqual(["renovado"]);
  await registro.soltar({ ok: true });
  expect(enviados).toEqual(["renovado", "desligar"]);
  expect(tela.texto()).toContain(DESLIGADOS);
  expect(tela.noServidor()).toBe(false);
});

it("sair da tela com o desligar esperando a renovação: a remoção vai do mesmo jeito", async () => {
  const { tela, registro } = await renovacaoNoServidor();
  await tela.passar(20_000);
  await tela.tocar();
  await tela.ir("/");
  await registro.soltar({ ok: true });
  expect(enviados).toEqual(["renovado", "desligar"]);
  expect(tela.noServidor()).toBe(false);
});

it("reabrir a tela com o desligar a caminho: a visita nova não renova por cima dele", async () => {
  firebase.tirarToken.mockImplementationOnce(nunca).mockResolvedValue("token-da-segunda");
  const tela = await montar({ registrado: true });
  const remocao = depois<{ ok: boolean }>();
  responder = () => remocao.promessa;
  await tela.tocar();
  await tela.ir("/");
  await tela.ir("/avisos");
  await remocao.soltar({ ok: true });
  expect(enviados).toEqual(["desligar"]);
  expect(tela.texto()).toContain(DESLIGADOS);
});

/** O aparelho está registrado na conta que usou este navegador antes: o servidor não acha o que remover nesta. */
async function registroDeOutraConta() {
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  let vez = 0;
  responder = async () => (vez++ === 0 ? { ok: false, motivo: "sem_vinculo" } : { ok: true });
  return tela;
}

it("o registro é de outra conta e o Firebase apaga o token: aí sim, desligado", async () => {
  const apagar = depois<boolean>();
  firebase.apagarToken.mockReturnValue(apagar.promessa);
  const tela = await registroDeOutraConta();
  await tela.tocar();
  expect(tela.botao()).toEqual({ nome: "Desligando…", apagado: true });
  await apagar.soltar(true);
  expect(enviados).toEqual(["desligar", "desligar com o token apagado"]);
  expect(tela.texto()).toContain(DESLIGADOS);
  expect(tela.avisos()).toEqual([]);
});

it("o registro é de outra conta e o Firebase não apaga, recusa ou se cala: a tela não diz que desligou", async () => {
  for (const apagar of [async () => false, () => Promise.reject(new Error("fora do ar")), nunca]) {
    enviados.length = 0;
    firebase.apagarToken.mockImplementation(apagar);
    const tela = await registroDeOutraConta();
    await tela.tocar();
    if (apagar === nunca) await tela.passar(20_000);
    expect(tela.avisos()).toEqual([DEMOROU_A_DESLIGAR]);
    expect(tela.botao()).toEqual(DESLIGAR);
    expect(enviados).toEqual(["desligar"]);
    desmontar();
  }
});

it("ligar logo depois de desligar espera o Firebase acabar de apagar: o token novo não nasce para ser apagado", async () => {
  const apagar = depois<boolean>();
  firebase.tirarToken.mockImplementationOnce(nunca).mockResolvedValue("token-novo");
  firebase.apagarToken.mockReturnValue(apagar.promessa);
  const tela = await montar({ registrado: true });
  await tela.tocar();
  await tela.tocar();
  expect(tela.botao()).toEqual({ nome: "Ligando…", apagado: true });
  expect(firebase.tirarToken).toHaveBeenCalledTimes(1);
  await apagar.soltar(true);
  expect(enviados).toEqual(["desligar", "token-novo"]);
  expect(tela.texto()).toContain("Os avisos estão ligados neste aparelho.");
});

it("a renovação responde depois do prazo do desligar, e a remoção falha: a frase do prazo fica", async () => {
  for (const ok of [true, false]) {
    enviados.length = 0;
    const { tela, registro } = await renovacaoNoServidor();
    await tela.passar(20_000);
    await tela.tocar();
    await tela.passar(20_000);
    responder = async () => ({ ok: false });
    await registro.soltar({ ok });
    expect(enviados).toEqual(["renovado", "desligar"]);
    expect(tela.avisos()).toEqual([DEMOROU_A_DESLIGAR]);
    expect(tela.botao()).toEqual(DESLIGAR);
    desmontar();
  }
});

it("a renovação responde no meio do desligar: ele continua, e termina pela remoção", async () => {
  const token = depois<string>();
  const registro = depois<{ ok: boolean }>();
  firebase.tirarToken.mockReturnValueOnce(token.promessa).mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  await tela.passar(15_000);
  responder = () => registro.promessa;
  await token.soltar("renovado");
  await tela.passar(5_000);
  await tela.tocar();
  responder = async () => ({ ok: false });
  await registro.soltar({ ok: true });
  expect(tela.botao()).toEqual({ nome: "Desligando…", apagado: true });
  await tela.passar(5_000);
  expect(enviados).toEqual(["renovado", "desligar"]);
  expect(tela.avisos()).toEqual([FALHOU_AO_DESLIGAR]);
  expect(tela.botao()).toEqual(DESLIGAR);
});

it("recarregar a página com a renovação no servidor: a remoção espera o tempo de ela terminar", async () => {
  await renovacaoNoServidor();
  desmontar();
  vi.resetModules();
  Avisos = (await import("../app/rotas/avisos")).default;
  const tela = await montar({ registrado: true });
  await tela.tocar();
  await tela.passar(9_900);
  expect(enviados).toEqual(["renovado"]);
  expect(tela.botao()).toEqual({ nome: "Desligando…", apagado: true });
  await tela.passar(100);
  expect(enviados).toEqual(["renovado", "desligar"]);
  expect(tela.texto()).toContain(DESLIGADOS);
});

it("com a renovação já respondida, a página seguinte não espera nada; e sem armazenamento a tela funciona igual", async () => {
  firebase.tirarToken.mockResolvedValueOnce("renovado").mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  expect(enviados).toEqual(["renovado"]);
  expect(guardado.size).toBe(0);
  const proibido = () => {
    throw new Error("bloqueado");
  };
  vi.stubGlobal("localStorage", { getItem: proibido, setItem: proibido, removeItem: proibido });
  await tela.tocar();
  expect(enviados).toEqual(["renovado", "desligar"]);
  expect(tela.texto()).toContain(DESLIGADOS);
});

it("o registro é de outra conta e o navegador cancela a assinatura: desligado, mesmo com o Firebase calado", async () => {
  firebase.apagarToken.mockImplementation(nunca);
  const unsubscribe = vi.fn(async () => true);
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true, serviceWorker: { getRegistration: async () => ({ pushManager: { getSubscription: async () => ({ unsubscribe }) } }) } });
  let vez = 0;
  responder = async () => (vez++ === 0 ? { ok: false, motivo: "sem_vinculo" } : { ok: true });
  await tela.tocar();
  expect(unsubscribe).toHaveBeenCalledTimes(1);
  expect(enviados).toEqual(["desligar", "desligar com o token apagado"]);
  expect(tela.texto()).toContain(DESLIGADOS);
});

it("com o Firebase calado no desligar, o Ligar seguinte não trava para sempre e religa sem recarregar", async () => {
  firebase.apagarToken.mockImplementation(nunca);
  const unsubscribe = vi.fn(async () => true);
  firebase.tirarToken.mockImplementationOnce(nunca).mockResolvedValue("token-novo");
  const tela = await montar({ registrado: true, serviceWorker: { getRegistration: async () => ({ pushManager: { getSubscription: async () => ({ unsubscribe }) } }) } });
  let vez = 0;
  responder = async () => (vez++ === 0 ? { ok: false, motivo: "sem_vinculo" } : { ok: true });
  await tela.tocar();
  expect(tela.texto()).toContain(DESLIGADOS);
  expect(tela.botao()).toEqual({ nome: "Ligar avisos", apagado: false });

  await tela.tocar();
  await tela.passar(5_000);
  expect(enviados).toEqual(["desligar", "desligar com o token apagado", "token-novo"]);
  expect(tela.avisos()).toEqual([]);
  expect(tela.texto()).toContain("Os avisos estão ligados neste aparelho.");
});
