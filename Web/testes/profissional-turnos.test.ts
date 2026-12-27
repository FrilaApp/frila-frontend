import { readFileSync } from "node:fs";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub, RouterContextProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import DetalheDoTurno, { action as agirNoTurno, loader as carregarTurno } from "../app/rotas/profissional/turno";
import MeusTurnos, { loader as carregarTurnos } from "../app/rotas/profissional/turnos";
import { detalheDaVaga } from "../app/servidor/contratante/painel";
import { criarApi } from "../app/servidor/api";
import { avisarACaminho, desistirDoTurno, listarMeusTurnos } from "../app/servidor/profissional/turnos";
import { textos } from "../app/textos/pt-BR";

const ambiente = { url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_teste" };
const TURNO_ID = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const POSICAO_ID = "0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";

function apiQueResponde(resposta: () => Response | Promise<Response>) {
  const pedidos: Request[] = [];
  const api = criarApi(ambiente, {
    token: "token-do-usuario",
    fetch: async (entrada, inicio) => {
      pedidos.push(new Request(entrada, inicio));
      return resposta();
    },
  });
  return { api, pedidos };
}
const recusa = (status: number, code: string, details: string | null = null) => () =>
  Response.json({ code, message: code, details, hint: null }, { status });

const turno = {
  id: TURNO_ID,
  posicao_id: POSICAO_ID,
  vaga: { id: "v1", funcao: "Garçom", local: "Asa Norte", regiao_administrativa: "Plano Piloto", inicio_em: "2026-11-17T06:30:00Z", fim_em: "2026-11-17T07:30:00Z", valor_centavos: 15000 },
  contraparte: { id: "e1", tipo: "estabelecimento", nome: "Casa Sintética", reputacao: {} },
  a_caminho_em: null,
  checkin_em: null,
  checkin_tipo: null,
  checkin_distancia_m: null,
  checkin_confirmado_em: null,
  checkout_em: null,
  checkout_distancia_m: null,
  verificacao: "pendente",
  valor_acordado_centavos: 15000,
  pode_avaliar: false,
  estado: "confirmada",
};

describe("turnos do profissional (servidor)", () => {
  it("lista meus turnos com o token de quem entrou", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json([turno]));
    expect(await listarMeusTurnos(api)).toEqual({ estado: "ok", turnos: [turno] });
    expect(new URL(pedidos[0]?.url ?? "").pathname).toBe("/rest/v1/rpc/meus_turnos");
    expect((await listarMeusTurnos(apiQueResponde(recusa(500, "x")).api)).estado).toBe("indisponivel");
  });

  it("a caminho: manda o turno; fora da janela e sem permissão viram aviso", async () => {
    const ok = apiQueResponde(() => Response.json({ turno_id: TURNO_ID, a_caminho_em: "2026-11-17T05:00:00Z" }));
    expect(await avisarACaminho(ok.api, TURNO_ID)).toEqual({ ok: true });
    expect(await ok.pedidos[0]?.json()).toEqual({ turno_id: TURNO_ID });
    expect(await avisarACaminho(apiQueResponde(recusa(422, "a_caminho_fora_da_janela")).api, TURNO_ID)).toEqual({ ok: false, motivo: "fora_da_janela" });
    expect(await avisarACaminho(apiQueResponde(recusa(403, "sem_permissao")).api, TURNO_ID)).toEqual({ ok: false, motivo: "sem_permissao" });
  });

  it("desistir: manda posição e motivo; diz se contou falta", async () => {
    const ok = apiQueResponde(() => Response.json({ posicao_id: POSICAO_ID, falta: true, reaberta: true, nova_posicao_id: null }));
    expect(await desistirDoTurno(ok.api, POSICAO_ID, "  imprevisto em casa ")).toEqual({ ok: true, falta: true });
    expect(await ok.pedidos[0]?.json()).toEqual({ posicao_id: POSICAO_ID, motivo: "imprevisto em casa" });
  });

  it("desistir: motivo curto nem sai; recusas do contrato viram aviso", async () => {
    const curto = apiQueResponde(() => Response.json({}));
    expect(await desistirDoTurno(curto.api, POSICAO_ID, "ok")).toEqual({ ok: false, motivo: "motivo_curto" });
    expect(curto.pedidos).toHaveLength(0);
    const casos: Array<[() => Response, string]> = [
      [recusa(422, "campo_invalido", "motivo"), "motivo_recusado"],
      [recusa(422, "campo_obrigatorio", "motivo"), "motivo_curto"],
      [recusa(409, "posicao_nao_cancelavel"), "nao_cancelavel"],
      [recusa(409, "posicao_nao_cancelavel", "presenca_confirmada"), "presenca_confirmada"],
      [recusa(404, "nao_encontrado"), "nao_encontrada"],
      [recusa(503, "x"), "indisponivel"],
    ];
    for (const [resposta, motivo] of casos) {
      expect(await desistirDoTurno(apiQueResponde(resposta).api, POSICAO_ID, "imprevisto"), motivo).toEqual({ ok: false, motivo });
    }
  });
});

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));
const argumentos = (dados: Record<string, string> | null, logado = true, turnoId = TURNO_ID) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, logado ? { acesso: "token-sintetico", usuarioId: "u1", email: "p@example.com", visitante: null } : null);
  const url = `https://frilabr.com/app/turnos/${turnoId}`;
  const request = dados
    ? new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) })
    : new Request(url);
  return { request, context, params: { turnoId }, url: new URL(url), matches: [] } as never;
};
const ok = (corpo: unknown) => ({ data: corpo, response: new Response(null, { status: 200 }) });

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

describe("tela do turno", () => {
  it("sem sessão, manda entrar sem consultar o servidor", async () => {
    await expect(carregarTurno(argumentos(null, false))).rejects.toHaveProperty("status", 302);
    await expect(agirNoTurno(argumentos({ intencao: "a_caminho", turno_id: TURNO_ID }, false))).rejects.toHaveProperty("status", 302);
    expect(api.GET).not.toHaveBeenCalled();
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("turno confirmado sem presença: oferece o aviso e a desistência; não devolve token", async () => {
    api.GET.mockResolvedValue(ok([turno]));
    const dados = (await carregarTurno(argumentos(null))) as { turno: { podeAvisar: boolean; podeDesistir: boolean; casa: string } };
    expect(dados.turno).toMatchObject({ podeAvisar: true, podeDesistir: true, casa: "Casa Sintética" });
    expect(JSON.stringify(dados)).not.toContain("token-sintetico");
  });

  it("turno com presença registrada: sem aviso e sem desistência", async () => {
    api.GET.mockResolvedValue(ok([{ ...turno, checkin_em: "2026-11-17T06:31:00Z" }]));
    const dados = (await carregarTurno(argumentos(null))) as { turno: { podeAvisar: boolean; podeDesistir: boolean } };
    expect(dados.turno).toMatchObject({ podeAvisar: false, podeDesistir: false });
  });

  it("turno que não é da pessoa responde 404", async () => {
    api.GET.mockResolvedValue(ok([turno]));
    const resposta = (await carregarTurno(argumentos(null, true, "00000000-0000-4000-8000-000000000000"))) as { init: ResponseInit | null };
    expect(resposta.init?.status).toBe(404);
  });

  it("a caminho e desistir pela action", async () => {
    api.POST.mockResolvedValueOnce(ok({ turno_id: TURNO_ID, a_caminho_em: "x" }));
    expect(await agirNoTurno(argumentos({ intencao: "a_caminho", turno_id: TURNO_ID }))).toEqual({ resultado: "a_caminho" });
    expect(api.POST.mock.calls[0]?.[0]).toBe("/rpc/avisar_a_caminho");
    api.POST.mockResolvedValueOnce(ok({ posicao_id: POSICAO_ID, falta: false, reaberta: true, nova_posicao_id: null }));
    expect(await agirNoTurno(argumentos({ intencao: "desistir", posicao_id: POSICAO_ID, motivo: "imprevisto" }))).toEqual({ resultado: "desistiu" });
    expect(api.POST.mock.calls[1]?.[0]).toBe("/rpc/cancelar_posicao");
  });
});

describe("turno cancelado: quem cancelou e se contou como falta", () => {
  /** O texto da tela, com o que o loader leu do servidor. */
  async function ler(Tela: unknown, carregar: (a: never) => unknown, mudancas: object) {
    api.GET.mockResolvedValue(ok([{ ...turno, ...mudancas }]));
    const loaderData = await carregar(argumentos(null));
    const Stub = createRoutesStub([{ path: "/", Component: () => createElement(Tela as never, { loaderData } as never) }]);
    return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/"] })).replace(/<!-- -->/g, "").replace(/<[^>]+>/g, "|").replace(/\|+/g, "|");
  }
  const nasDuas = async (mudancas: object) => [await ler(DetalheDoTurno, carregarTurno, mudancas), await ler(MeusTurnos, carregarTurnos, mudancas)] as const;
  const cancelado = (causa: string, falta: boolean) => ({ estado: "cancelada", cancelamento: { causa, falta, cancelada_em: "2026-11-16T10:00:00Z" } });

  it.each([
    ["estabelecimento", false, "Cancelado pela casa"],
    ["profissional", true, "Você desistiu"],
    ["profissional", false, "Você desistiu"],
    ["reabertura_por_atraso", true, "Cancelado pela casa por atraso"],
    ["reabertura_por_atraso", false, "Cancelado pela casa por atraso"],
    ["no_show_sem_checkin", true, "Turno encerrado sem check-in"],
    ["outro", false, "Turno cancelado"],
  ])("%s, falta %s", async (causa, falta, frase) => {
    const [detalhe, lista] = await nasDuas(cancelado(causa, falta));
    const contou = falta ? "Contou como falta." : "Não contou como falta.";
    expect(detalhe).toContain(`|${frase}. ${contou}|`);
    expect(lista).toContain(`|${frase}|${contou}|`);
  });

  it("sem o dado do servidor diz só 'Cancelado'; turno de pé não fala em falta", async () => {
    for (const tela of await nasDuas({ estado: "cancelada" })) {
      expect(tela).toContain("|Cancelado|");
      expect(tela).not.toContain("ontou como falta");
    }
    for (const tela of await nasDuas({ cancelamento: null })) {
      expect(tela).toContain("|Confirmado|");
      expect(tela).not.toContain("ontou como falta");
    }
  });
});

describe("tela do turno: o aviso do código e a ação principal", () => {
  async function html(mudancas: object, actionData?: object) {
    api.GET.mockResolvedValue(ok([{ ...turno, ...mudancas }]));
    const loaderData = await carregarTurno(argumentos(null));
    const Stub = createRoutesStub([{ path: "/", Component: () => createElement(DetalheDoTurno as never, { loaderData, actionData } as never) }]);
    return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/"] }));
  }
  const chegou = { checkin_em: "2026-11-17T06:31:00Z" };
  const botao = (tela: string, texto: string) => new RegExp(`<button[^>]*class="([^"]*)"[^>]*>${texto}</button>`).exec(tela)?.[1] ?? "";

  it.each(["codigo_invalido", "codigo_bloqueado"] as const)("%s: o aviso fica entre o campo e o botão, ligado ao campo, e não no topo", async (presenca) => {
    const tela = await html(chegou, { presenca });
    const aviso = textos.profissional.turno.presenca[presenca];
    expect(tela.split(aviso)).toHaveLength(2);
    expect(/<input[^>]*id="codigo"[^>]*>/.exec(tela)?.[0]).toMatch(/aria-invalid="true".*aria-describedby="erro-do-codigo ajuda-do-codigo"/);
    expect(tela).toMatch(new RegExp(`id="codigo".*<p id="erro-do-codigo" role="alert"[^>]*><svg.*</svg><span>${aviso}</span></p><button`));
  });

  it.each(["sem_localizacao", "fora_do_raio"] as const)("%s: recusa do código também fica junto do campo, sem marcar o código como errado", async (presenca) => {
    const tela = await html(chegou, { presenca });
    const aviso = textos.profissional.turno.presenca[presenca];
    expect(tela.split(aviso)).toHaveLength(2);
    const campo = /<input[^>]*id="codigo"[^>]*>/.exec(tela)?.[0];
    expect(campo).toContain('aria-describedby="erro-do-codigo ajuda-do-codigo"');
    expect(campo).not.toContain("aria-invalid");
    expect(tela).toMatch(new RegExp(`id="codigo".*<p id="erro-do-codigo" role="alert"[^>]*><svg.*</svg><span>${aviso}</span></p><button`));
  });

  it("sem JavaScript, a nova chegada recusada volta ao topo da página: o aviso dela fica lá", async () => {
    const tela = await html(chegou, { presenca: "sem_localizacao", deNovo: true });
    expect(tela.indexOf(textos.profissional.turno.presenca.sem_localizacao)).toBeLessThan(tela.indexOf("<dl"));
    expect(tela).not.toContain("erro-do-codigo");
  });

  it("chegada sem posição que voltou do servidor: o aviso e a escolha já vêm na página, sem depender de JavaScript", async () => {
    const t = textos.profissional.turno;
    const tela = await html({}, { semPosicao: "chegar", presenca: "indisponivel" });
    const formulario = tela.split("</form>").find((parte) => parte.includes('name="intencao" value="chegar"')) ?? "";
    expect(formulario).toContain(t.chegadaNaoEnviada.sem_sinal);
    // `presenca` vai para a tela da versão anterior; nesta, seria um segundo aviso, dizendo outra coisa.
    expect(tela).not.toContain(t.presenca.indisponivel);
    // O navegador leva a pessoa ao aviso, que no celular está abaixo do que aparece primeiro.
    expect(formulario).toMatch(/<div(?=[^>]*role="alert")(?=[^>]*tabindex="-1")(?=[^>]*autofocus="")[^>]*>/i);
    const escolher = new RegExp(`<button([^>]*)>${t.registrarSemLocalizacao}</button>`).exec(formulario)?.[1] ?? "";
    for (const atributo of ['type="submit"', 'name="sem_localizacao"', 'value="sim"']) expect(escolher).toContain(atributo);
    expect(await html({})).not.toContain("sem_localizacao");
  });

  it("saída sem posição que voltou do servidor: a confirmação já vem aberta, com o aviso dentro", async () => {
    const t = textos.profissional.turno;
    const comecou = { ...chegou, verificacao: "verificado", vaga: { ...turno.vaga, inicio_em: new Date(Date.now() - 3_600_000).toISOString(), fim_em: new Date(Date.now() + 3_600_000).toISOString() } };
    const tela = await html(comecou, { semPosicao: "encerrar", presenca: "indisponivel" });
    expect(tela).not.toContain(t.presenca.indisponivel);
    expect(tela).toMatch(/<details open=""/);
    expect(tela).toContain(t.registrarSaidaSemLocalizacao);
    expect(await html(comecou)).toMatch(/<details>/);
  });

  it("desistência recusada porque a presença foi confirmada: diz por quê, com a ajuda logo abaixo", async () => {
    const tela = await html(chegou, { resultado: "presenca_confirmada" });
    // Frases exatas, inteiras: não mudam sozinhas.
    const recusa =
      "Este turno não pode mais ser cancelado pelo aplicativo, porque a presença foi confirmada ou a saída foi registrada. Isso não obriga você a ficar no local. Em caso de perigo, saia e ligue 190.";
    expect(tela).toMatch(new RegExp(`role="alert"[^>]*><svg.*</svg><div[^>]*><p>${recusa}</p></div></div><p>Se houve um problema, toque em &quot;Ajuda no turno&quot;\\.</p><a[^>]*href="/suporte/[^"]*"[^>]*>Ajuda no turno</a>`));
  });

  it("no motivo da desistência: quem lê, o que não escrever e o campo, nessa ordem, ligados para o leitor de tela", async () => {
    const tela = await html({});
    const formulario = tela.slice(tela.indexOf('id="desistir"'));
    // Textos fechados: não mudam sozinhos.
    expect(formulario).toContain('A casa lê o que você escrever aqui. Se for assédio, ameaça ou medo, escreva só &quot;motivo pessoal&quot; e conte o caso em');
    expect(formulario).toMatch(/<p id="sem-dado-de-saude"[^>]*>Não escreva dados de saúde\.<\/p><textarea/);
    expect(formulario).toMatch(/<textarea[^>]*aria-describedby="regra-da-desistencia quem-le-o-motivo sem-dado-de-saude"/);
  });

  it("a casa não recebe dado de saúde no motivo antigo da desistência; o texto vira 'Imprevisto pessoal'", async () => {
    const posicao = { id: "p", estado: "cancelada", profissional: { nome: "Ana" }, turno_id: null, verificacao: null, em_atraso: false, a_caminho_em: null, cancelamento: { causa: "profissional", falta: false, motivo: "Problema de saúde: detalhe sintético", cancelada_em: "2026-11-17T06:31:00Z" } };
    const vaga = { id: "v", funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: "2099-11-21T21:00:00Z", fim_em: "2099-11-22T01:00:00Z", valor_centavos: 15000 };
    for (const origem of ["publicacao", "chamada_direta"]) {
      const painel = { estabelecimento_id: "c", checkins_pendentes: [], vagas: [{ vaga: { ...vaga, origem }, modo: "urgencia", estado: "publicada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [posicao] }] };
      const json = JSON.stringify(detalheDaVaga(painel as never, "v"));
      expect(json).not.toMatch(/saúde|sintético/);
      expect(json).toContain("Imprevisto pessoal");
    }
  });

  it("os outros avisos continuam no topo; sem o campo do código na tela, o erro dele também", async () => {
    const tela = await html(chegou, { presenca: "chegada" });
    expect(tela.indexOf(textos.profissional.turno.presenca.chegada)).toBeLessThan(tela.indexOf("<dl"));
    expect(tela).not.toContain("aria-invalid");
    expect(await html({ ...chegou, verificacao: "verificado" }, { presenca: "codigo_invalido" })).toContain(textos.profissional.turno.presenca.codigo_invalido);
  });

  it("desistir: antes do campo, diz que a casa lê o motivo e leva a Denunciar com esta casa e este turno", async () => {
    const tela = await html({});
    const ajuda = /<p id="quem-le-o-motivo">(.*?)<\/p>/.exec(tela)?.[1] ?? "";
    expect(ajuda.replace(/<!-- -->|<[^>]+>/g, "").replaceAll("&quot;", '"')).toBe('A casa lê o que você escrever aqui. Se for assédio, ameaça ou medo, escreva só "motivo pessoal" e conte o caso em Denunciar.');
    expect(ajuda).toContain(`href="/denunciar?alvo=e1&amp;turno=${TURNO_ID}"`);
    expect(tela.indexOf("quem-le-o-motivo")).toBeLessThan(tela.indexOf("<textarea"));
    expect(/<textarea[^>]*>/.exec(tela)?.[0]).toMatch(/aria-describedby="[^"]*quem-le-o-motivo/);
    expect(/<label[^>]*for="motivo"[^>]*>(.*?)<\/label>/.exec(tela)?.[1]).toBe(textos.profissional.turno.motivo);
  });

  it("com 'Cheguei' na tela, só ele é laranja", async () => {
    const { cheguei, aCaminho } = textos.profissional.turno;
    const tela = await html({});
    expect(botao(tela, cheguei)).toContain("bg-acao");
    expect(botao(tela, aCaminho)).not.toContain("bg-acao");
  });
});

it("o botão laranja desligado fica neutro e legível, no claro e no escuro", () => {
  const ler = (arquivo: string) => readFileSync(new URL(`../app/${arquivo}`, import.meta.url), "utf8");
  expect(ler("root.tsx")).toContain('import "./botao-desligado.css"');
  const [claro, app, css] = [ler("marca/tokens.css"), ler("app.css"), ler("botao-desligado.css")];
  const escuro = /html\[data-aparencia="escuro"\] \{([^}]*)\}/.exec(app)?.[1] ?? "";
  const cor = (nome: string, onde: string) => new RegExp(`--cor-${nome}:\\s*(#[0-9a-f]{6})`, "i").exec(onde)?.[1] ?? "";
  const luz = (hex: string) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255).map((c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)).reduce((soma, c, i) => soma + c * ([0.2126, 0.7152, 0.0722][i] ?? 0), 0);
  const contraste = (a: string, b: string) => (Math.max(luz(a), luz(b)) + 0.05) / (Math.min(luz(a), luz(b)) + 0.05);
  expect(css).toMatch(/^button\.bg-acao:disabled \{[^}]*--cor-borda[^}]*--cor-tinta-suave[^}]*opacity: 1/m);
  expect(css).toMatch(/escuro"\] button\.bg-acao:disabled \{[^}]*color: var\(--cor-tinta\)/);
  expect(contraste(cor("borda", claro), cor("tinta-suave", claro))).toBeGreaterThan(4.5);
  expect(contraste(cor("borda", escuro), cor("tinta", escuro))).toBeGreaterThan(4.5);
});
