import { describe, expect, it } from "vitest";
import { criarApi } from "../app/servidor/api";
import { criarAuth } from "../app/servidor/auth";
import { informarDocumento, lerMinhaConta, criarConta } from "../app/servidor/conta";
import { normalizarDocumento, mascararDocumento, formatoDocumentoValido } from "../app/servidor/documento";
import { destinoDocumentoPendente, turnoAdiaDocumento } from "../app/servidor/pendencia-documento";
import type { Turno } from "../app/servidor/profissional/turnos";

const ambiente = { url: "https://sintetico.test", chavePublicavel: "sb_publishable_sintetica" };
const agora = Date.now();
const turno = (campos: Partial<Turno> = {}): Turno => ({ id: "t1", estado: "confirmada", checkin_em: null, checkout_em: null,
  vaga: { inicio_em: new Date(agora + 30 * 60_000).toISOString(), fim_em: new Date(agora + 90 * 60_000).toISOString() }, ...campos } as Turno);
const usuario = { perfil: "profissional", nome: "Pessoa Sintética", falta_documento: true };
function prepararApi(resposta: (caminho: string) => Response) {
  const pedidos: Request[] = [];
  return { pedidos, api: criarApi(ambiente, { token: "sessao-sintetica", fetch: async (input, init) => {
    const pedido = new Request(input, init); pedidos.push(pedido); return resposta(new URL(pedido.url).pathname);
  } }) };
}

describe("documento: contrato e estados APP", () => {
  it("normaliza apenas pontuação/espaço ASCII e letras ASCII; máscara aceita CNPJ com letras", () => {
    expect(normalizarDocumento(" 12.abc.345/01de-35 ")).toBe("12ABC34501DE35");
    expect(mascararDocumento("12abc34501de35")).toBe("12.ABC.345/01DE-35");
    expect(mascararDocumento("11144477735")).toBe("111.444.777-35");
    for (const valor of ["111_44477735", "11144477735\t", "11144477735\u00a0", "１２ABC34501DE35", "1114447773@5"]) expect(formatoDocumentoValido(valor)).toBe(false);
    expect(formatoDocumentoValido("12ABC34501DE35")).toBe(true);
    expect(formatoDocumentoValido("12ABC34501DE35", true)).toBe(false);
    expect(formatoDocumentoValido("111.444.777-35", true)).toBe(true);
  });

  it("flag default OFF recusa identificador sem fetch; e-mail legado mantém payload", async () => {
    const pedidos: Request[] = [];
    const auth = criarAuth(ambiente, { fetch: async (input, init) => { pedidos.push(new Request(input, init)); return Response.json({}, { status: 401 }); } });
    expect(auth.documentoLigado).toBe(false);
    expect((await auth.autenticarSenha({ identificador: "11144477735", senha: "sintetica" })).ok).toBe(false);
    expect(pedidos).toHaveLength(0);
    await auth.autenticarSenha({ email: "pessoa@example.test", senha: "sintetica" });
    expect(await pedidos[0]?.json()).toEqual({ email: "pessoa@example.test", senha: "sintetica", plataforma: "web", device_token: null });
  });

  it("flag ON envia identificador sem email; não aceita ambos e traduz 422", async () => {
    const pedidos: Request[] = [];
    const auth = criarAuth(ambiente, { documentoLigado: true, fetch: async (input, init) => { pedidos.push(new Request(input, init)); return Response.json({ code: "documento_invalido" }, { status: 422 }); } });
    expect(await auth.autenticarSenha({ identificador: "12ABC34501DE35", senha: "sintetica" })).toEqual({ ok: false, motivo: "documento_invalido" });
    expect(await pedidos[0]?.json()).toEqual({ identificador: "12ABC34501DE35", senha: "sintetica", plataforma: "web", device_token: null });
    await auth.autenticarSenha({ identificador: "11144477735", email: "pessoa@example.test", senha: "sintetica" });
    expect(pedidos).toHaveLength(1);
  });

  it.each([[409, "documento_ja_em_uso"], [409, "documento_ja_informado"], [422, "documento_invalido"], [422, "perfil_incompativel"], [404, "nao_encontrado"], [503, "indisponivel"], [401, "sem_sessao"], [403, "conta_suspensa"]])("informar_documento traduz %s/%s sem ecoar documento", async (status, motivo) => {
    const { api, pedidos } = prepararApi(() => Response.json(Number(status) === 403 ? { code: "sem_permissao", details: "conta_suspensa" } : { code: motivo }, { status: Number(status) }));
    expect(await informarDocumento(api, "11144477735")).toEqual({ ok: false, motivo });
    const pedido = pedidos[0];
    if (!pedido) throw new Error("esperava requisição de documento");
    expect(new URL(pedido.url).search).toBe("");
    expect(await pedidos[0]?.json()).toEqual({ documento: "11144477735" });
  });

  it("informar_documento traduz 429 limite_excedido para motivo próprio sem usar número de documento", async () => {
    const { api } = prepararApi(() => Response.json({ code: "limite_excedido" }, { status: 429 }));
    expect(await informarDocumento(api, "doc-sintetico")).toEqual({ ok: false, motivo: "limite_excedido" });
  });

  it("sucesso exige falta_documento=false; cadastro transmite documento e lê sinal autoritativo", async () => {
    const { api, pedidos } = prepararApi(() => Response.json({ ...usuario, falta_documento: false }));
    expect(await informarDocumento(api, "11144477735")).toEqual({ ok: true });
    expect(await lerMinhaConta(api)).toMatchObject({ faltaDocumento: false });
    await criarConta(api, { perfil: "profissional", nome: "Pessoa", nascimento: "1990-01-01", termos_versao: "2026-11-16", documento: "11144477735", plataforma: "web", versao_app: "1.0.0" });
    expect(await pedidos[2]?.json()).toMatchObject({ documento: "11144477735", plataforma: "web" });
  });

  it("APP-03: janela check-in/checkout, encerrados/cancelados e dados inválidos", () => {
    expect(turnoAdiaDocumento(turno(), agora)).toBe(true);
    expect(turnoAdiaDocumento(turno(), agora - 2 * 3600_000)).toBe(false);
    expect(turnoAdiaDocumento(turno({ checkin_em: "sintetico" }), agora + 100 * 60_000)).toBe(true);
    expect(turnoAdiaDocumento(turno({ checkin_em: "sintetico" }), agora + 151 * 60_000)).toBe(false);
    expect(turnoAdiaDocumento(turno({ checkout_em: "sintetico" }), agora)).toBe(false);
    expect(turnoAdiaDocumento(turno({ estado: "cancelada" }), agora)).toBe(false);
    expect(turnoAdiaDocumento(turno({ estado: undefined }), agora)).toBe(false);
  });

  it("APP-02/03: não pula documento; libera presença e cobra após checkout/janela", async () => {
    let turnos = [turno()];
    const { api } = prepararApi((caminho) => Response.json(caminho.endsWith("minha_conta") ? usuario : turnos));
    expect(await destinoDocumentoPendente(api, "/app/vagas")).toBe("/turnos");
    expect(await destinoDocumentoPendente(api, "/app/turnos/t1.data")).toBeNull();
    expect(await destinoDocumentoPendente(api, "/app/turnos/outra")).toBe("/turnos");
    turnos = [turno({ checkin_em: "sintetico", checkout_em: "sintetico" })];
    expect(await destinoDocumentoPendente(api, "/app/turnos/t1")).toBe("/conta/documento");
    turnos = [];
    expect(await destinoDocumentoPendente(api, "/app/")).toBe("/conta/documento");
  });

  it("APP-04: sair/excluir/exportar acessíveis; sinal ausente/false preserva app antigo", async () => {
    const { api, pedidos } = prepararApi(() => Response.json(usuario));
    for (const rota of ["/app/conta/suspensa", "/app/conta/suspensa.data", "/app/sair", "/app/conta", "/app/conta/documento", "/app/conta/meus-dados"]) expect(await destinoDocumentoPendente(api, rota)).toBeNull();
    expect(pedidos).toHaveLength(0);
    for (const falta of [undefined, false]) {
      const cliente = prepararApi(() => Response.json({ ...usuario, falta_documento: falta })).api;
      expect(await destinoDocumentoPendente(cliente, "/app/vagas")).toBeNull();
    }
  });

  it("leitura de turno falha: presença continua acessível, restante não ganha passe livre", async () => {
    const { api } = prepararApi((p) => p.endsWith("minha_conta") ? Response.json(usuario) : new Response(null, { status: 503 }));
    expect(await destinoDocumentoPendente(api, "/app/turnos/t1")).toBeNull();
    expect(await destinoDocumentoPendente(api, "/app/vagas")).toBe("/turnos");
  });
});


it("suporte só adia documento para o turno ativo da própria conta", async () => {
  let turnos = [turno()];
  const { api } = prepararApi((p) => Response.json(p.endsWith("minha_conta") ? usuario : turnos));
  expect(await destinoDocumentoPendente(api, "/app/suporte/t1")).toBeNull();
  expect(await destinoDocumentoPendente(api, "/app/suporte/t1.data")).toBeNull();
  expect(await destinoDocumentoPendente(api, "/app/suporte/outro")).toBe("/turnos");
  turnos = [];
  expect(await destinoDocumentoPendente(api, "/app/suporte/t1")).toBe("/conta/documento");
});


it.each([{ code: "sem_permissao" }, { code: "conta_suspensa" }, { code: "sem_permissao", details: "outro" }])("403 sem details de suspensão permanece indisponível: %j", async (corpo) => {
  const { api } = prepararApi(() => Response.json(corpo, { status: 403 }));
  expect(await informarDocumento(api, "11144477735")).toEqual({ ok: false, motivo: "indisponivel" });
});
