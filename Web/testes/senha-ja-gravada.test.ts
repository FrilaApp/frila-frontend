/**
 * P01: a senha foi gravada, mas a pessoa voltava à mesma tela e, ao tocar de novo, lia "Escolha uma senha diferente da
 * atual". Aqui o porteiro da sessão e a action rodam de verdade; só o Auth e a conta são de mentira. Dados sintéticos.
 */
import { RouterContextProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { action } from "../app/rotas/definir-senha";
import { middlewareDeSessao } from "../app/servidor/middleware-de-sessao";
import { textos } from "../app/textos/pt-BR";

import { marcaDaConta } from "../app/servidor/push";
const auth = vi.hoisted(() => ({ definirSenha: vi.fn(), renovar: vi.fn(), conferir: vi.fn(), documentoLigado: false }));
const conta = vi.hoisted(() => ({ lerMinhaConta: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ authDesteAmbiente: () => auth, apiDoUsuario: () => ({}), emailsDeDemonstracao: () => new Set<string>() }));
vi.mock("../app/servidor/conta", () => conta);

const b64 = (o: unknown) => btoa(JSON.stringify(o)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const jwt = (pendente: boolean, n = 0) => `${b64({ alg: "x" })}.${b64({ sub: "u1", email: "ana@frila.test", exp: Math.floor(Date.now() / 1000) + 3600, n, app_metadata: { precisa_definir_senha: pendente } })}.x`;
const sessao = (pendente: boolean) => ({ access_token: jwt(pendente, 1), refresh_token: "novo", token_type: "bearer", expires_in: 3600 });
const cookiesCom = (acesso: string) => `__Host-frila-acesso=${acesso}; __Host-frila-renovacao=velho; __Host-frila-dispositivo=lembrado`;

/** Um pedido inteiro, do porteiro até a rota. Devolve onde a pessoa foi parar, o erro da tela e os cookies gravados. */
async function pedir(caminho: string, cookies: string, campos?: Record<string, string>) {
  const context = new RouterContextProvider();
  const request = new Request(`https://frilabr.com/app${caminho}`, { method: campos ? "POST" : "GET", headers: { Cookie: cookies }, body: campos ? new URLSearchParams({ ...campos, de_conta: await marcaDaConta("u1") }) : undefined });
  let erro: string | undefined;
  const resposta = (await middlewareDeSessao({ request, context, params: {}, url: new URL(request.url) } as never, async () => {
    if (!campos) return new Response("tela");
    try {
      const r = (await action({ request, context, params: {} } as never)) as { erro?: string; data?: { erro?: string }; init?: ResponseInit };
      erro = r.data?.erro ?? r.erro;
      return new Response("tela", r.init ?? undefined);
    } catch (saida) {
      if (saida instanceof Response) return saida;
      throw saida;
    }
  })) as Response;
  return { para: resposta.headers.get("Location")?.replace("https://frilabr.com/app", "") ?? null, erro, gravados: resposta.headers.getSetCookie() };
}
const salvar = (acesso: string, origem = "cadastro") => pedir(`/definir-senha?origem=${origem}`, cookiesCom(acesso), { senha: "novaSenha123", confirmacao: "novaSenha123", origem });
/** O cookie de acesso que o navegador passa a mandar. */
const acessoGravado = (gravados: string[]) => gravados.find((c) => c.startsWith("__Host-frila-acesso="))?.split(";")[0]?.split("=")[1] ?? "";

beforeEach(() => {
  // Só o relógio, parado: dois tokens iguais montados na virada do segundo saíam diferentes. Os prazos seguem de verdade.
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.resetAllMocks();
  auth.conferir.mockResolvedValue({ ok: true });
  conta.lerMinhaConta.mockResolvedValue({ estado: "sem_conta" });
});

afterEach(() => void vi.useRealTimers());

describe("senha gravada sem sessão nova na resposta", () => {
  it("renova a sessão e a pessoa segue para o cadastro, sem voltar à tela da senha", async () => {
    auth.definirSenha.mockResolvedValue({ ok: true, sessao: null });
    auth.renovar.mockResolvedValue({ ok: true, sessao: sessao(false) });
    const salva = await salvar(jwt(true));
    expect(salva).toMatchObject({ para: "/cadastro", erro: undefined });
    // O pedido seguinte do navegador: antes, o porteiro mandava de volta a /definir-senha.
    expect((await pedir("/cadastro", cookiesCom(acessoGravado(salva.gravados) || jwt(true)))).para).toBeNull();
  });

  it("sem conseguir renovar, sai para a entrada em vez de prender a pessoa na tela", async () => {
    auth.definirSenha.mockResolvedValue({ ok: true, sessao: null });
    auth.renovar.mockResolvedValue({ ok: false, motivo: "recusada" });
    const salva = await salvar(jwt(true));
    expect(salva.para).toBe("/entrar");
    expect(salva.gravados.some((c) => c.startsWith("__Host-frila-acesso=;") && c.includes("Max-Age=0"))).toBe(true);
  });

  it("com o Auth fora do ar, mantém a sessão, diz que a senha foi gravada, e o segundo toque segue", async () => {
    for (const origem of ["cadastro", "pendente", "recuperacao"]) {
      auth.definirSenha.mockResolvedValue({ ok: true, sessao: null });
      auth.renovar.mockResolvedValue({ ok: false, motivo: "indisponivel" });
      expect(await salvar(jwt(true), origem), origem).toEqual({ para: null, erro: "gravada_sem_resposta", gravados: [] });
      auth.definirSenha.mockResolvedValue({ ok: false, motivo: "senha_igual" });
      expect(await salvar(jwt(true), origem), origem).toEqual({ para: null, erro: "gravada_sem_resposta", gravados: [] });
      auth.renovar.mockResolvedValue({ ok: true, sessao: sessao(false) });
      expect(await salvar(jwt(true), origem), origem).toMatchObject({ para: "/cadastro", erro: undefined });
    }
  });

  it("na troca de senha comum, sem pendência, nada muda", async () => {
    auth.definirSenha.mockResolvedValue({ ok: true, sessao: null });
    conta.lerMinhaConta.mockResolvedValue({ estado: "ok" });
    expect((await salvar(jwt(false), "alteracao")).para).toBe("/");
    expect(auth.renovar).not.toHaveBeenCalled();
  });
});

describe("segundo envio da mesma senha, na primeira definição", () => {
  beforeEach(() => auth.definirSenha.mockResolvedValue({ ok: false, motivo: "senha_igual" }));

  it("a sessão já está livre: segue, sem erro e sem esquecer o aparelho", async () => {
    const salva = await salvar(jwt(false));
    expect(salva).toMatchObject({ para: "/cadastro", erro: undefined });
    expect(salva.gravados.some((c) => c.includes("dispositivo"))).toBe(false);
  });

  it("a sessão ainda diz que falta a senha: renova, e segue se o servidor já liberou", async () => {
    auth.renovar.mockResolvedValue({ ok: true, sessao: sessao(false) });
    const salva = await salvar(jwt(true));
    expect(salva).toMatchObject({ para: "/cadastro", erro: undefined });
    expect(acessoGravado(salva.gravados)).toBe(jwt(false, 1));
  });

  it("o servidor ainda não liberou: pede uma senha diferente, sem dizer que deu certo, e guarda a sessão renovada", async () => {
    auth.renovar.mockResolvedValue({ ok: true, sessao: sessao(true) });
    // Na recuperação, acontece com quem digita a senha antiga.
    for (const origem of ["cadastro", "pendente", "recuperacao"]) {
      const salva = await salvar(jwt(true), origem);
      expect(salva, origem).toMatchObject({ para: null, erro: "igual_e_pendente" });
      expect(salva.gravados.some((c) => c.startsWith("__Host-frila-renovacao=novo")), origem).toBe(true);
    }
    const { igual_e_pendente, senha_igual } = textos.definirSenha.erros;
    expect(igual_e_pendente).toMatch(/diferente para continuar/);
    expect(igual_e_pendente).not.toMatch(/deu certo/);
    expect(senha_igual).toMatch(/deu certo/);
  });

  it("quem está trocando a senha continua lendo que ela precisa ser diferente", async () => {
    expect(await salvar(jwt(false), "alteracao")).toMatchObject({ para: null, erro: "senha_igual" });
    expect(await salvar(jwt(false), "recuperacao")).toMatchObject({ para: null, erro: "senha_igual" });
  });
});
