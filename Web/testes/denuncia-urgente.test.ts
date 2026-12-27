/**
 * Imagem íntima e violência contra a mulher na tela de denúncia (contratos 0.2.139 e 0.2.141), dos dois lados, atrás de
 * `recursos.denuncia_urgente`. Os textos são os aprovados em frila-docs. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import * as daCasa from "../app/rotas/contratante/moderacao/denunciar";
import * as doProfissional from "../app/rotas/profissional/denunciar";
import { denunciaUrgente as u } from "../app/textos/denuncia-urgente";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, avisoDoBloqueioLigado: () => false, vagaNaDenunciaLigada: () => false }));

const ALVO = "0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const VAGA = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const TURNO = "7a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const CHAMADA = "5a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const CASA = "3a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const CHAVE = "11111111-2222-4333-8444-555555555555";
/** A chave que vai ao servidor sai do formulário e do corpo: não é mais a do formulário. */
const DERIVADA = expect.stringMatching(/^[0-9a-f]{8}-[0-9a-f]{4}-8[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
const RELATO = "relato com detalhes suficientes";

/** O que o servidor de mentira responde em cada leitura. `recurso`: o valor de `recursos.denuncia_urgente`. */
let mundo: { recurso: unknown; semConfiguracao: boolean; turnos: unknown[] };
const ok = (data: unknown) => ({ data, response: new Response() });
const protocolo = (mais: Record<string, unknown> = {}) => ({ ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88", tipo: "denuncia", criada_em: "2026-12-26T12:00:00Z", prazo_resposta_ate: "2026-12-27", conteudo_oculto: true, decidir_ate: "2026-12-27T12:00:00Z", ...mais });

beforeEach(() => {
  mundo = { recurso: true, semConfiguracao: false, turnos: [] };
  api.GET.mockReset().mockImplementation(async (caminho: string) => {
    if (caminho === "/rpc/configuracao_do_app") {
      if (mundo.semConfiguracao) throw new TypeError("rede fora");
      return ok({ recursos: mundo.recurso === undefined ? {} : { denuncia_urgente: mundo.recurso } });
    }
    return ok(mundo.turnos);
  });
  api.POST.mockReset().mockResolvedValue(ok(protocolo()));
});

const ROTAS = { casa: doProfissional, profissional: daCasa } as const;
/** `casa`: a casa é a denunciada (tela do profissional). `profissional`: o profissional é o denunciado (tela da casa). */
type Denunciado = keyof typeof ROTAS;
const base = (quem: Denunciado) => (quem === "casa" ? "https://frilabr.com/app/denunciar" : "https://frilabr.com/app/casa/denunciar");
const argumentos = (url: string, dados: Record<string, string> | null) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "token-sintetico", usuarioId: "u1", email: "p@example.com", visitante: null });
  const request = dados ? new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) }) : new Request(url);
  return { request, context, params: {}, url: new URL(url), matches: [] } as never;
};

async function desenhar(quem: Denunciado, busca = "", resposta?: unknown) {
  const rota = ROTAS[quem];
  const url = `${base(quem)}?alvo=${ALVO}${busca}`;
  const loaderData = await rota.loader(argumentos(url, null));
  const elemento = createElement(rota.default as unknown as ComponentType<Record<string, unknown>>, { loaderData, actionData: resposta });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/denunciar"] });
  return renderToStaticMarkup(createElement(RouterProvider, { router: roteador })).replace(/&quot;/g, '"');
}
const valores = (pagina: string, nome: string) => [...pagina.matchAll(new RegExp(`<input[^>]*name="${nome}"[^>]*value="([^"]+)"|<input[^>]*value="([^"]+)"[^>]*name="${nome}"`, "g"))].map((achado) => achado[1] ?? achado[2]);
const enviar = (quem: Denunciado, campos: Record<string, string>) =>
  ROTAS[quem].action(argumentos(`${base(quem)}?alvo=${ALVO}`, { alvo: ALVO, chave: CHAVE, relato: RELATO, motivo: "violencia_mulher", conteudo: "foto_perfil", ...campos })) as unknown as Promise<Record<string, unknown>>;
const corpos = () => api.POST.mock.calls.filter(([caminho]) => caminho === "/rpc/denunciar").map(([, pedido]) => pedido.body as Record<string, unknown>);
const doTurno = (causa: string | null) => ({ id: TURNO, vaga: { id: VAGA }, cancelamento: causa ? { causa } : null });

describe("com o recurso desligado, a tela é a de hoje", () => {
  it.each([
    ["ausente", () => (mundo.recurso = undefined)],
    ["falso", () => (mundo.recurso = false)],
    ["texto no lugar do booleano", () => (mundo.recurso = "true")],
    ["sem ler a configuração", () => (mundo.semConfiguracao = true)],
  ])("%s: nenhum motivo novo nem pergunta", async (_qual, desligar) => {
    desligar();
    for (const quem of ["casa", "profissional"] as const) {
      const pagina = await desenhar(quem, `&turno=${TURNO}&vaga=${VAGA}&chamada=${CHAMADA}&casa=${CASA}`);
      expect(valores(pagina, "motivo")).toEqual(["assedio", "discriminacao", "risco_seguranca", "outro"]);
      for (const nome of ["conteudo", "papel_intimo", "papel_violencia", "parece_menor", "chamada", "vaga_do_conteudo", "opcoes"]) expect(pagina).not.toContain(`name="${nome}"`);
      expect(pagina).not.toContain("data-abre");
      for (const trecho of [u.oQue, u.quemE, u.idade, u.poucaGente]) expect(pagina).not.toContain(trecho);
    }
  });

  it("o pedido de um motivo de hoje sai como sempre, mesmo com campos a mais no formulário", async () => {
    mundo.recurso = false;
    await enviar("casa", { motivo: "outro", turno: TURNO, papel_violencia: "vitima", parece_menor: "sim", chamada: CHAMADA, vaga_do_conteudo: VAGA });
    expect(corpos()).toEqual([{ alvo_tipo: "estabelecimento", alvo_id: ALVO, turno_id: TURNO, motivo: "outro", relato: RELATO, chave: DERIVADA }]);
  });
});

describe("leitura que não volta", () => {
  it.each([
    ["a configuração", "/rpc/configuracao_do_app"],
    ["os turnos", "/rpc/meus_turnos"],
  ])("sem %s no prazo, a tela abre assim mesmo", async (_qual, presa) => {
    const normal = api.GET.getMockImplementation() as (caminho: string) => Promise<unknown>;
    api.GET.mockImplementation((caminho: string) => (caminho === presa ? new Promise(() => {}) : normal(caminho)));
    vi.useFakeTimers();
    try {
      for (const quem of ["casa", "profissional"] as const) {
        const aberta = desenhar(quem, `&turno=${TURNO}&casa=${CASA}`);
        await vi.advanceTimersByTimeAsync(6000);
        const pagina = await aberta;
        expect(pagina).toContain('href="tel:190"');
        expect(pagina).toContain('name="relato"');
      }
    } finally {
      vi.useRealTimers();
    }
  });
});

describe("com o recurso ligado, o que a tela oferece", () => {
  it("os dois motivos no alto, com os textos do desenho", async () => {
    const pagina = await desenhar("casa");
    expect(valores(pagina, "motivo")).toEqual(["conteudo_intimo", "violencia_mulher", "assedio", "discriminacao", "risco_seguranca", "outro"]);
    for (const trecho of [u.motivos.conteudo_intimo, u.motivos.violencia_mulher, u.oQue, u.quemE, u.sobreVoce, u.comoRepresenta, u.idade, u.ajudaDaIdade]) expect(pagina).toContain(trecho);
    expect(valores(pagina, "papel_violencia")).toEqual(["vitima", "representante", "outra_pessoa"]);
    expect(valores(pagina, "parece_menor")).toEqual(["sim", "nao", "nao_sei"]);
  });

  it.each([
    ["casa", "", [], ["foto_perfil", "nome", "nenhum"]],
    ["casa", `&vaga=${VAGA}`, [], ["foto_perfil", "texto_vaga", "nome", "nenhum"]],
    ["casa", `&turno=${TURNO}`, [doTurno(null)], ["foto_perfil", "texto_vaga", "nome", "nenhum"]],
    ["casa", `&chamada=${CHAMADA}`, [], ["foto_perfil", "recado_chamada", "nome", "nenhum"]],
    ["casa", `&turno=${TURNO}`, [doTurno("profissional")], ["foto_perfil", "texto_vaga", "nome", "nenhum"]],
    ["profissional", "", [], ["foto_perfil", "texto_perfil", "nome", "nenhum"]],
    // Nenhuma tela da web mostra o texto de quem desistiu do turno: a opção não existe nem no turno que ele cancelou.
    ["profissional", `&turno=${TURNO}&casa=${CASA}`, [doTurno("profissional")], ["foto_perfil", "texto_perfil", "nome", "nenhum"]],
    ["profissional", `&chamada=${CHAMADA}&vaga=${VAGA}`, [], ["foto_perfil", "texto_perfil", "nome", "nenhum"]],
  ] as const)("%s denunciado(a) %s: só o que existe ali", async (quem, busca, turnos, esperado) => {
    mundo.turnos = [...turnos];
    expect(valores(await desenhar(quem, busca), "conteudo")).toEqual(esperado);
  });

  it("o aviso de que pouca gente leu só existe onde há recado, e antes do botão", async () => {
    mundo.turnos = [doTurno("profissional")];
    for (const quem of ["casa", "profissional"] as const) expect(await desenhar(quem, `&turno=${TURNO}&casa=${CASA}`)).not.toContain(u.poucaGente);
    const comRecado = await desenhar("casa", `&chamada=${CHAMADA}`);
    expect(comRecado.indexOf(u.poucaGente)).toBeGreaterThan(comRecado.indexOf(u.idade));
    expect(comRecado.indexOf(u.poucaGente)).toBeLessThan(comRecado.indexOf('type="submit"'));
  });

  // O CSS é quem mostra e esconde. Cada classe tem de apontar uma marca que exista, e sem `_`, que o Tailwind troca por espaço.
  it("cada grupo se abre pelo botão marcado, e a marca existe na tela", async () => {
    const pagina = await desenhar("casa", `&chamada=${CHAMADA}`);
    const pedidas = new Set([...pagina.matchAll(/group-has-\[([^ "]+):checked\]\/denuncia/g)].map((achado) => achado[1] as string));
    expect([...pedidas].sort()).toEqual(["intimo", "quem-intimo", "quem-violencia", "recado", "violencia"].map((marca) => `[data-abre=${marca}]`));
    for (const marca of ["intimo", "quem-intimo", "quem-violencia", "recado", "violencia"]) expect(pagina).toContain(`data-abre="${marca}"`);
  });

  it("os 190 e 180 continuam antes do envio", async () => {
    const pagina = await desenhar("casa");
    expect(pagina.indexOf('href="tel:190"')).toBeGreaterThan(-1);
    expect(pagina.indexOf('href="tel:180"')).toBeLessThan(pagina.indexOf("<form"));
  });
});

describe("o envio", () => {
  it.each([
    ["sem dizer o conteúdo", { conteudo: "" }, ["conteudo"]],
    ["conteúdo fora da lista", { conteudo: "inventado" }, ["conteudo"]],
    ["íntimo sem dizer quem é", { motivo: "conteudo_intimo" }, ["papel"]],
    ["representante sem dizer como", { motivo: "conteudo_intimo", papel_intimo: "representante" }, ["representacao"]],
    ["representante, na violência, sem dizer como", { papel_violencia: "representante" }, ["representacao"]],
  ] as const)("%s: nada é enviado, e a tela pede a resposta sem perder as outras", async (_qual, campos, faltam) => {
    const resposta = await enviar("casa", { parece_menor: "nao", ...campos });
    expect(resposta).toMatchObject({ erro: "faltam", faltam, campos: { parece_menor: "nao" } });
    expect(corpos()).toHaveLength(0);
    expect(JSON.stringify(resposta)).not.toContain(RELATO);
  });

  it("violência sem responder se é sobre a pessoa nem a idade: envia, sem os campos", async () => {
    await enviar("casa", {});
    expect(corpos()).toEqual([{ alvo_tipo: "estabelecimento", alvo_id: ALVO, turno_id: null, motivo: "violencia_mulher", relato: RELATO, chave: DERIVADA, conteudo: "foto_perfil" }]);
  });

  it("íntimo completo: manda o que foi respondido, do grupo daquele motivo", async () => {
    await enviar("profissional", { motivo: "conteudo_intimo", conteudo: "texto_perfil", papel_intimo: "representante", representacao_intimo: "advogado", papel_violencia: "vitima", representacao_violencia: "autoridade", parece_menor: "nao_sei" });
    expect(corpos()[0]).toEqual({ alvo_tipo: "profissional", alvo_id: ALVO, turno_id: null, motivo: "conteudo_intimo", relato: RELATO, chave: DERIVADA, conteudo: "texto_perfil", papel: "representante", representacao: "advogado", parece_menor: "nao_sei" });
  });

  it("quem não é representante não leva a representação", async () => {
    await enviar("casa", { papel_violencia: "outra_pessoa", representacao_violencia: "advogado" });
    expect(corpos()[0]).toMatchObject({ papel: "outra_pessoa" });
    expect(corpos()[0]).not.toHaveProperty("representacao");
  });

  it.each([
    ["texto_vaga", { vaga_do_conteudo: VAGA }, { vaga_id: VAGA }],
    ["recado_chamada", { chamada: CHAMADA }, { chamada_id: CHAMADA }],
  ] as const)("%s leva o número do que foi apontado", async (conteudo, campos, esperado) => {
    await enviar("casa", { conteudo, ...campos });
    expect(corpos()[0]).toMatchObject({ conteudo, ...esperado });
  });

  it("o número de outro conteúdo não vai junto", async () => {
    await enviar("casa", { conteudo: "nome", chamada: CHAMADA, vaga_do_conteudo: VAGA });
    expect(corpos()[0]).not.toHaveProperty("chamada_id");
    expect(corpos()[0]).not.toHaveProperty("vaga_id");
  });

  it.each([
    ["vaga_id", "texto_vaga", { vaga_do_conteudo: VAGA }],
    ["conteudo", "foto_perfil", {}],
    ["chamada_id", "recado_chamada", { chamada: CHAMADA }],
  ])("o servidor recusa %s: não repete sem o que foi apontado, e pede outra escolha", async (detalhe, conteudo, campos) => {
    api.POST.mockResolvedValue({ error: { code: "campo_invalido", details: detalhe }, response: new Response(null, { status: 422 }) });
    const resposta = await enviar("casa", { conteudo, ...campos });
    expect(corpos()).toHaveLength(1);
    expect(resposta).toMatchObject({ erro: "faltam", faltam: ["conteudo"] });
  });

  it("a pergunta que falta aparece junto do grupo, e o que já foi respondido fica marcado", async () => {
    const resposta = await enviar("casa", { motivo: "conteudo_intimo", conteudo: "nome", opcoes: "foto_perfil,nome,nenhum" });
    const pagina = await desenhar("casa", "", resposta);
    expect(pagina).toContain(u.faltam.papel);
    expect(pagina).toContain(u.faltamTitulo);
    expect(pagina).toMatch(/<input[^>]*value="nome"[^>]*checked|<input[^>]*checked[^>]*value="nome"/);
    // Sem ler a configuração na volta, as perguntas continuam: o envio disse quais eram as opções.
    mundo.semConfiguracao = true;
    expect(valores(await desenhar("casa", "", resposta), "conteudo")).toEqual(["foto_perfil", "nome", "nenhum"]);
  });
});

describe("depois de enviar", () => {
  const feito = async (mais: Record<string, unknown> = {}, campos: Record<string, string> = {}) => {
    api.POST.mockResolvedValue(ok(protocolo(mais)));
    return desenhar("casa", "", await enviar("casa", campos));
  };

  it("saiu do ar: as frases aprovadas, sem acompanhar", async () => {
    const pagina = await feito();
    expect(pagina).toContain("Recebemos a sua denúncia, protocolo 6F1C2A4E. O conteúdo já saiu do ar, e uma pessoa da equipe decide em até 24 horas. Não contamos a quem publicou quem fez a denúncia.");
    expect(pagina).toContain("Em perigo, ligue 190. Para violência contra a mulher, ligue 180, a qualquer hora.");
    expect(pagina).not.toContain("Acompanh");
  });

  it.each([
    ["2026-12-26T14:00:00Z", "2"],
    ["2026-12-26T18:00:00Z", "6"],
    ["2026-12-27T12:00:00Z", "24"],
  ])("não saiu do ar (decidir até %s): diz até quantas horas a equipe responde", async (decidirAte, horas) => {
    const pagina = await feito({ conteudo_oculto: false, decidir_ate: decidirAte });
    expect(pagina).toContain(`Recebemos a sua denúncia, protocolo 6F1C2A4E. A equipe já foi avisada e responde em até ${horas} horas.`);
    expect(pagina).not.toContain("já saiu do ar");
  });

  it.each([
    [true, "O conteúdo já saiu do ar."],
    [false, "A equipe já foi avisada."],
  ])("com Sim na idade (oculto: %s): a tela própria, palavra por palavra", async (oculto, frase) => {
    const pagina = await feito({ conteudo_oculto: oculto }, { parece_menor: "sim" });
    expect(pagina).toContain(`Recebemos o seu aviso, protocolo 6F1C2A4E. ${frase} Uma pessoa da equipe vai olhar com prioridade. Não salve, não copie e não envie a imagem a ninguém, nem a nós. Se houver perigo agora, ligue 190. Para denunciar às autoridades, ligue 100 (Disque 100), grátis, a qualquer hora. Guarde o número do protocolo.`);
    expect(pagina).not.toContain("Não contamos");
  });

  it.each([
    ["sem dizer se saiu do ar", { conteudo_oculto: undefined }],
    ["sem o prazo", { decidir_ate: undefined }],
  ])("resposta %s: cai na frase de hoje, sem afirmar o que não veio", async (_qual, mais) => {
    const pagina = await feito(mais);
    expect(pagina).toContain("Protocolo 6F1C2A4E");
    expect(pagina).not.toContain("saiu do ar");
    expect(pagina).not.toContain("horas.");
  });

  it("com o bloqueio para repetir, a tela do que foi denunciado continua", async () => {
    api.POST.mockImplementation(async (caminho: string) => (caminho === "/rpc/denunciar" ? ok(protocolo()) : { error: {}, response: new Response(null, { status: 500 }) }));
    const primeira = await enviar("casa", { bloquear: "sim" });
    const pagina = await desenhar("casa", "", primeira);
    expect(pagina).toContain("O conteúdo já saiu do ar");
    const urgente = valores(pagina, "urgente")[0] as string;
    expect(urgente).toBeTruthy();
    const segunda = await enviar("casa", { intencao: "bloquear", protocolo: "6F1C2A4E", urgente });
    expect(await desenhar("casa", "", segunda)).toContain("O conteúdo já saiu do ar, e uma pessoa da equipe decide em até 24 horas.");
  });
});
