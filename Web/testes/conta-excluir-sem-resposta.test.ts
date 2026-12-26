/** Excluir a conta quando a resposta se perde: espera o servidor acabar, confere a conta e só então fala. Dados sintéticos. */
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { excluirContaDaSessao, type FuncoesDoUsuario } from "../app/servidor/conta/dados";
import { contaDados } from "../app/textos/conta-dados";

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

const conferir = vi.fn();
/** O pedido de exclusão termina assim, depois de `ms`. */
function funcoes(ms: number, fim: () => unknown) {
  return { POST: vi.fn(() => new Promise((ok, ruim) => setTimeout(() => { try { ok(fim()); } catch (erro) { ruim(erro as Error); } }, ms))) } as unknown as FuncoesDoUsuario;
}
const caiu = () => {
  throw new TypeError("Network connection lost.");
};
const respondeu = (status: number, code: string) => () => ({ error: { code }, response: new Response(null, { status }) });

/** O Auth não acha mais o usuário (`user_not_found`), e o Auth que só não acha a sessão (`session_not_found`). */
const contaApagada = { ok: false, motivo: "recusada", contaApagada: true };
const sessaoEncerrada = { ok: false, motivo: "recusada" };

/** Quanto tempo depois do pedido a conta foi conferida, e o que a exclusão respondeu. */
async function excluir(pedido: FuncoesDoUsuario, conferencia: unknown) {
  const inicio = Date.now();
  let conferidaEm: number | null = null;
  conferir.mockReset().mockImplementation(async () => {
    conferidaEm = Date.now() - inicio;
    return conferencia;
  });
  const promessa = excluirContaDaSessao(pedido, { conferir }, "acesso");
  await vi.runAllTimersAsync();
  return { resultado: await promessa, conferidaEm };
}

it("a conexão cai em 1 s: espera o servidor acabar (12 s, mais a rede) antes de conferir", async () => {
  expect(await excluir(funcoes(1000, caiu), contaApagada)).toEqual({ resultado: { ok: true }, conferidaEm: 13_500 });
  expect(await excluir(funcoes(1000, caiu), { ok: true })).toEqual({ resultado: { ok: false, motivo: "indisponivel" }, conferidaEm: 13_500 });
});

it("o prazo de 15 s venceu: o servidor já acabou, confere na hora", async () => {
  expect((await excluir(funcoes(15_000, caiu), { ok: true })).conferidaEm).toBe(15_000);
});

it("o servidor respondeu com erro: não há o que esperar", async () => {
  expect(await excluir(funcoes(300, respondeu(500, "erro_interno")), { ok: true })).toEqual({ resultado: { ok: false, motivo: "indisponivel" }, conferidaEm: 300 });
});

it("não deu para conferir: diz isso, e não que a exclusão falhou", async () => {
  const { resultado } = await excluir(funcoes(1000, caiu), { ok: false, motivo: "indisponivel" });
  expect(resultado).toEqual({ ok: false, motivo: "nao_confirmada" });
  const { erros, voltaDaApple } = contaDados.excluir;
  expect(erros.nao_confirmada).toMatch(/não deu para confirmar/i);
  // Pela volta da Apple a frase é a mesma: o motivo vai no endereço, e a tela só mostra o que conhece.
  expect(voltaDaApple.nao_confirmada).toBe(erros.nao_confirmada);
});

it("recusa conhecida não é conferida", async () => {
  expect(await excluir(funcoes(100, respondeu(409, "administrador_unico")), { ok: true })).toEqual({ resultado: { ok: false, motivo: "administrador_unico" }, conferidaEm: null });
});

it("401: só é conta excluída se o Auth confirmar; o servidor também responde assim quando o Auth dele falha", async () => {
  const com = async (conferencia: unknown) => excluir(funcoes(100, respondeu(401, "nao_autenticado")), conferencia);
  expect(await com(contaApagada)).toEqual({ resultado: { ok: true }, conferidaEm: 100 });
  expect(await com({ ok: true })).toEqual({ resultado: { ok: false, motivo: "indisponivel" }, conferidaEm: 100 });
  expect(await com({ ok: false, motivo: "indisponivel" })).toEqual({ resultado: { ok: false, motivo: "nao_confirmada" }, conferidaEm: 100 });
});

it("sessão derrubada em outra aba, conta de pé: não diz que excluiu, seja qual for a resposta do servidor", async () => {
  const naoConfirmada = { ok: false, motivo: "nao_confirmada" };
  for (const pedido of [funcoes(1000, caiu), funcoes(100, respondeu(401, "nao_autenticado")), funcoes(100, respondeu(502, "erro_interno"))]) {
    expect((await excluir(pedido, sessaoEncerrada)).resultado).toEqual(naoConfirmada);
  }
  expect((await excluir(funcoes(100, respondeu(502, "erro_interno")), contaApagada)).resultado).toEqual({ ok: true });
});
