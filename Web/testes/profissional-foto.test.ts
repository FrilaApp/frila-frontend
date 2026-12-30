import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createStaticHandler, createStaticRouter, RouterContextProvider, StaticRouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import { BYTES_MAXIMOS, conferirJpeg, limparMetadados, medidasFinais } from "../app/foto/jpeg";
import Tela, { action as enviar, loader as carregar } from "../app/rotas/profissional/foto-de-perfil";
import { clienteDaFoto, enviarFoto, lerFoto, removerFotos, temFoto } from "../app/servidor/profissional/foto";
import { profissionalFoto } from "../app/textos/profissional-foto";
import { telaDesatualizada } from "../app/textos/tela-desatualizada";
import textoDoWrangler from "../wrangler.jsonc?raw";

const t = profissionalFoto;

// ---- JPEG sintético: só a estrutura que o leitor olha, sem imagem de ninguém. ----
const segmento = (marcador: number, dados: number[]) => [0xff, marcador, (dados.length + 2) >> 8, (dados.length + 2) & 0xff, ...dados];
const ascii = (texto: string) => [...texto].map((c) => c.charCodeAt(0));
const JFIF = segmento(0xe0, ascii("JFIF\0\u0001\u0001"));
const EXIF = segmento(0xe1, ascii("Exif\0\0GPSLatitude=-15.79"));
const ICC = segmento(0xe2, ascii("ICC_PROFILE\0"));
const IPTC = segmento(0xed, ascii("Photoshop 3.0\0"));
const COMENTARIO = segmento(0xfe, ascii("feito no telefone"));
function jpeg({ largura = 800, altura = 600, extras = [] as number[][], depois = [] as number[] } = {}): Uint8Array<ArrayBuffer> {
  const sof = segmento(0xc0, [8, altura >> 8, altura & 0xff, largura >> 8, largura & 0xff, 1, 1, 0x11, 0]);
  const sos = segmento(0xda, [1, 1, 0, 0, 63, 0]);
  // Dados do scan com os casos que não são fim: FF00 (byte escapado) e FFD0 (reinício).
  const scan = [0x12, 0xff, 0x00, 0x34, 0xff, 0xd0, 0x56];
  return new Uint8Array([0xff, 0xd8, ...JFIF, ...extras.flat(), ...sof, ...sos, ...scan, 0xff, 0xd9, ...depois]);
}
const contem = (bytes: Uint8Array, texto: string) => Buffer.from(bytes).includes(texto);

describe("o JPEG que sobe", () => {
  it("limpo passa; com EXIF, IPTC, comentário ou sobra depois do fim não passa", () => {
    expect(conferirJpeg(jpeg())).toBeNull();
    for (const extra of [EXIF, IPTC, COMENTARIO]) expect(conferirJpeg(jpeg({ extras: [extra] }))).toBe("metadados");
    expect(conferirJpeg(jpeg({ depois: ascii("Exif\0\0sobra") }))).toBe("metadados");
  });

  it("a limpeza tira os metadados e a sobra, e mantém JFIF, perfil de cor e a imagem", () => {
    const limpo = limparMetadados(jpeg({ extras: [EXIF, ICC, IPTC, COMENTARIO], depois: ascii("GPS") }));
    expect(limpo).toEqual(jpeg({ extras: [ICC] }));
    expect(contem(limpo, "GPS")).toBe(false);
    expect(conferirJpeg(limpo)).toBeNull();
  });

  it("recusa o que não é JPEG inteiro, o grande demais e o lado acima de 1600 px", () => {
    const png = new Uint8Array([0x89, ...ascii("PNG\r\n\u001a\n")]);
    expect(conferirJpeg(png)).toBe("nao_e_jpeg");
    expect(conferirJpeg(new Uint8Array())).toBe("nao_e_jpeg");
    expect(conferirJpeg(new Uint8Array([0xff, 0xd8, 0xff]))).toBe("nao_e_jpeg");
    expect(conferirJpeg(jpeg().slice(0, -2))).toBe("nao_e_jpeg");
    expect(conferirJpeg(new Uint8Array(BYTES_MAXIMOS + 1))).toBe("grande");
    expect(conferirJpeg(jpeg({ largura: 1601 }))).toBe("dimensoes");
    expect(conferirJpeg(jpeg({ largura: 1600, altura: 1600 }))).toBeNull();
    expect(limparMetadados(png)).toEqual(png);
  });

  it("reduz mantendo a proporção e nunca amplia", () => {
    expect(medidasFinais(4000, 3000)).toEqual({ largura: 1600, altura: 1200 });
    expect(medidasFinais(900, 3200)).toEqual({ largura: 450, altura: 1600 });
    expect(medidasFinais(320, 240)).toEqual({ largura: 320, altura: 240 });
  });
});

// ---- O Supabase de mentira: um só fetch para REST, envio e leitura. ----
const BASE_DO_SUPABASE = "https://exemplo.supabase.co";
const ambiente = { url: BASE_DO_SUPABASE, chavePublicavel: "sb_publishable_teste" };
const sessao = { acesso: "token-sintetico-da-sessao", visitante: null };
const TOKEN_DO_ENVIO = "a".repeat(64);
const TOKEN_DA_LEITURA = "b".repeat(64);
const URL_DE_ENVIO = `${BASE_DO_SUPABASE}/functions/v1/enviar-midia?midia_id=0a1b2c3d-0000-4000-8000-000000000002`;
const URL_DE_LEITURA = `${BASE_DO_SUPABASE}/functions/v1/ler-midia?midia_id=0a1b2c3d-0000-4000-8000-000000000001&token=${TOKEN_DA_LEITURA}`;
const midia = (id: string, estado: string, extra: object = {}) => ({ id, tipo: "foto_perfil", estado, pode_pedir_nova_analise: false, enviada_em: "2026-12-01T10:00:00Z", ...extra });
const aprovada = midia("0a1b2c3d-0000-4000-8000-000000000001", "aprovada", { url: URL_DE_LEITURA });
const nova = midia("0a1b2c3d-0000-4000-8000-000000000002", "em_analise", { enviada_em: "2026-12-19T10:00:00Z" });
const daCasa = midia("c1", "aprovada", { estabelecimento_id: "e1" });

type Pedido = { metodo: string; caminho: string; url: string; autorizacao: string | null; tokenDeEnvio: string | null; tipo: string | null; corpo: Uint8Array };
const mundo = vi.hoisted(() => ({
  pedidos: [] as Pedido[],
  respostas: {} as Record<string, () => Response>,
  envioLigado: true,
}));
const falhaDeRede = () => {
  throw new TypeError("rede fora");
};
const recusa = (status: number, code: string, details: string | null = null) => () => Response.json({ code, message: code, details, hint: null }, { status });

const buscar: typeof fetch = async (entrada, inicio) => {
  const pedido = new Request(entrada, inicio);
  const url = new URL(pedido.url);
  const caminho = url.pathname.replace("/rest/v1/rpc/", "").replace("/functions/v1/", "");
  mundo.pedidos.push({ metodo: pedido.method, caminho, url: pedido.url, autorizacao: pedido.headers.get("authorization"), tokenDeEnvio: pedido.headers.get("x-upload-token"), tipo: pedido.headers.get("content-type"), corpo: new Uint8Array(await pedido.arrayBuffer()) });
  const resposta = mundo.respostas[caminho];
  if (!resposta) return new Response(null, { status: 500 });
  return resposta();
};
const cliente = () => clienteDaFoto(ambiente, sessao, { fetch: buscar });
const chamados = () => mundo.pedidos.map((p) => p.caminho);
const corpoDe = (caminho: string) => JSON.parse(new TextDecoder().decode(mundo.pedidos.find((p) => p.caminho === caminho)?.corpo)) as unknown;

beforeEach(() => {
  mundo.pedidos.length = 0;
  mundo.envioLigado = true;
  mundo.respostas = {
    minhas_midias: () => Response.json([daCasa, aprovada]),
    "ler-midia": () => new Response(new Uint8Array([0xff, 0xd8, 0xff, 0xd9]), { headers: { "Content-Type": "image/jpeg" } }),
    solicitar_upload_midia_v2: () => Response.json({ midia_id: "0a1b2c3d-0000-4000-8000-000000000002", upload_url: URL_DE_ENVIO, upload_token: TOKEN_DO_ENVIO, expira_em: "2026-12-19T10:15:00Z" }),
    "enviar-midia": () => Response.json({ ok: true }),
    confirmar_upload_midia: () => Response.json(nova),
    remover_midia: () => Response.json(midia("0a1b2c3d-0000-4000-8000-000000000001", "removida")),
    configuracao_do_app: () => Response.json({ plataforma: "web", versao_minima: "1.0", versao_recomendada: "1.0", url_da_loja: "https://exemplo.com", recursos: { foto_de_perfil: true } }),
    meu_perfil_detalhado: () => Response.json({ id: "p1", funcoes: [] }),
  };
});

describe("enviar a foto (servidor)", () => {
  it("pede a URL, faz o PUT do Worker sem o token da sessão e confirma", async () => {
    const foto = jpeg();
    expect(await enviarFoto(cliente(), foto)).toEqual({ ok: true });
    expect(chamados()).toEqual(["solicitar_upload_midia_v2", "enviar-midia", "confirmar_upload_midia"]);
    expect(corpoDe("solicitar_upload_midia_v2")).toEqual({ tipo: "foto_perfil", mime: "image/jpeg", bytes: foto.length });
    const put = mundo.pedidos[1] as Pedido;
    expect(put.metodo).toBe("PUT");
    expect(put.url).toBe(URL_DE_ENVIO);
    // v2: o token de envio vai só no cabeçalho; na URL (que o Supabase grava no log) não há token.
    expect(new URL(put.url).searchParams.has("token")).toBe(false);
    expect(put.url).not.toContain(TOKEN_DO_ENVIO);
    expect(put.tokenDeEnvio).toBe(TOKEN_DO_ENVIO);
    expect(put.tipo).toBe("image/jpeg");
    expect(put.autorizacao).toBeNull();
    expect(put.corpo).toEqual(foto);
    expect(corpoDe("confirmar_upload_midia")).toEqual({ midia_id: "0a1b2c3d-0000-4000-8000-000000000002" });
  });

  it("o que não passa na conferência não chega ao servidor", async () => {
    expect(await enviarFoto(cliente(), jpeg({ extras: [EXIF] }))).toEqual({ ok: false, motivo: "metadados" });
    expect(await enviarFoto(cliente(), new Uint8Array([1, 2, 3]))).toEqual({ ok: false, motivo: "nao_e_jpeg" });
    expect(mundo.pedidos).toHaveLength(0);
  });

  it.each([
    ["401", recusa(401, "nao_autenticado"), "sem_sessao"],
    ["403 recurso desligado", recusa(403, "sem_permissao", "recurso_desligado"), "recurso_desligado"],
    ["403 conta suspensa", recusa(403, "sem_permissao", "conta_suspensa"), "conta_suspensa"],
    ["422", recusa(422, "midia_invalida", "tamanho"), "recusada_pelo_servidor"],
    ["rede fora", falhaDeRede, "nao_gravada"],
  ])("%s ao pedir a URL: nada é enviado", async (_nome, resposta, motivo) => {
    mundo.respostas.solicitar_upload_midia_v2 = resposta;
    expect(await enviarFoto(cliente(), jpeg())).toEqual({ ok: false, motivo });
    expect(chamados()).toEqual(["solicitar_upload_midia_v2"]);
  });

  it.each([
    // O PUT que falha, de qualquer jeito, não grava foto: a confirmação nem sai.
    ["PUT recusado", "enviar-midia", () => Response.json({ code: "token_invalido" }, { status: 401 }), "nao_gravada"],
    ["PUT sem rede", "enviar-midia", falhaDeRede, "nao_gravada"],
    ["PUT redirecionado", "enviar-midia", () => new Response(null, { status: 302, headers: { Location: "https://outro.example" } }), "nao_gravada"],
    ["422 ao confirmar", "confirmar_upload_midia", recusa(422, "midia_invalida", "metadados"), "recusada_pelo_servidor"],
    ["rede fora ao confirmar", "confirmar_upload_midia", falhaDeRede, "indisponivel"],
  ])("%s: tira a mídia sem arquivo do caminho", async (nome, caminho, resposta, motivo) => {
    mundo.respostas[caminho] = resposta;
    // Só a confirmação sem resposta pode ter gravado.
    expect(await enviarFoto(cliente(), jpeg())).toEqual({ ok: false, motivo, ...(nome === "rede fora ao confirmar" ? { semResposta: true } : {}) });
    expect(chamados().at(-1)).toBe("remover_midia");
    expect(corpoDe("remover_midia")).toEqual({ midia_id: "0a1b2c3d-0000-4000-8000-000000000002" });
  });

  it("upload_url com token na query (formato da v1) não recebe a foto", async () => {
    mundo.respostas.solicitar_upload_midia_v2 = () => Response.json({ midia_id: "0a1b2c3d-0000-4000-8000-000000000002", upload_url: `${URL_DE_ENVIO}&token=${TOKEN_DO_ENVIO}`, upload_token: TOKEN_DO_ENVIO, expira_em: "2026-12-19T10:15:00Z" });
    expect(await enviarFoto(cliente(), jpeg())).toEqual({ ok: false, motivo: "nao_gravada" });
    expect(chamados()).toEqual(["solicitar_upload_midia_v2", "remover_midia"]);
  });

  it("upload_url de outro endereço não recebe a foto", async () => {
    mundo.respostas.solicitar_upload_midia_v2 = () => Response.json({ midia_id: "0a1b2c3d-0000-4000-8000-000000000002", upload_url: "https://outro.example/functions/v1/enviar-midia?token=x", expira_em: "2026-12-19T10:15:00Z" });
    expect(await enviarFoto(cliente(), jpeg())).toEqual({ ok: false, motivo: "nao_gravada" });
    expect(chamados()).toEqual(["solicitar_upload_midia_v2", "remover_midia"]);
  });
});

describe("ver e remover (servidor)", () => {
  it("lê por POST, ignora a foto da casa e entrega a miniatura como data:, sem o link", async () => {
    mundo.respostas.minhas_midias = () => Response.json([daCasa, aprovada, nova]);
    const leitura = await lerFoto(cliente());
    expect(leitura).toEqual({ estado: "ok", midia: { estado: "em_analise", motivo: null }, publicada: true, foto: "data:image/jpeg;base64,/9j/2Q==", mostradas: ["0a1b2c3d-0000-4000-8000-000000000002", "0a1b2c3d-0000-4000-8000-000000000001"] });
    expect(mundo.pedidos[0]?.metodo).toBe("POST");
    expect(mundo.pedidos[1]?.autorizacao).toBeNull();
    expect(JSON.stringify(leitura)).not.toContain(TOKEN_DA_LEITURA);
  });

  it("sem enviada_em, como o ambiente real responde hoje, vale a ordem da lista (da mais antiga para a mais nova)", async () => {
    // `undefined` some no JSON: o campo não chega, como no servidor real.
    const semData = [aprovada, nova].map((m) => ({ ...m, enviada_em: undefined }));
    mundo.respostas.minhas_midias = () => Response.json(semData);
    expect(await lerFoto(cliente())).toMatchObject({ estado: "ok", midia: { estado: "em_analise" }, publicada: true });
    expect(await html()).toContain(t.estado.em_analise.titulo);
  });

  it.each([
    ["401", recusa(401, "nao_autenticado"), "sem_sessao"],
    ["403", recusa(403, "sem_permissao", "conta_suspensa"), "conta_suspensa"],
    ["422", recusa(422, "campo_invalido"), "indisponivel"],
    ["rede fora", falhaDeRede, "indisponivel"],
  ])("%s ao ler ou remover", async (_nome, resposta, motivo) => {
    mundo.respostas.minhas_midias = resposta;
    expect(await lerFoto(cliente())).toEqual({ estado: motivo });
    expect(await removerFotos(cliente(), ["0a1b2c3d-0000-4000-8000-000000000001"])).toEqual({ ok: false, motivo });
    expect(chamados()).not.toContain("remover_midia");
  });

  it("remover tira todas as fotos do profissional, e a da casa fica", async () => {
    mundo.respostas.minhas_midias = () => Response.json([daCasa, aprovada, nova, midia("0a1b2c3d-0000-4000-8000-000000000000", "removida")]);
    expect(await removerFotos(cliente(), ["0a1b2c3d-0000-4000-8000-000000000001", "0a1b2c3d-0000-4000-8000-000000000002", "0a1b2c3d-0000-4000-8000-000000000000"])).toEqual({ ok: true });
    const removidas = mundo.pedidos.filter((p) => p.caminho === "remover_midia").map((p) => JSON.parse(new TextDecoder().decode(p.corpo)) as { midia_id: string });
    expect(removidas.map((r) => r.midia_id)).toEqual(["0a1b2c3d-0000-4000-8000-000000000002", "0a1b2c3d-0000-4000-8000-000000000001"]);
  });

  it("só sai o que a tela mostrou: a foto que chegou depois, de outro aparelho, fica", async () => {
    mundo.respostas.minhas_midias = () => Response.json([daCasa, aprovada, nova]);
    // "0a1b2c3d-0000-4000-8000-000000000001" era o que havia quando a tela abriu; "0a1b2c3d-0000-4000-8000-000000000002" veio depois, e "de-outra-conta" nem é desta.
    expect(await removerFotos(cliente(), ["0a1b2c3d-0000-4000-8000-000000000001", "de-outra-conta"])).toEqual({ ok: true });
    expect(mundo.pedidos.filter((p) => p.caminho === "remover_midia").map((p) => JSON.parse(new TextDecoder().decode(p.corpo)))).toEqual([{ midia_id: "0a1b2c3d-0000-4000-8000-000000000001" }]);
  });

  it("sem saber qual foto a tela mostrava, não remove nenhuma", async () => {
    mundo.respostas.minhas_midias = () => Response.json([daCasa, nova]);
    expect(await removerFotos(cliente(), [])).toEqual({ ok: true });
    expect(chamados()).not.toContain("remover_midia");
  });

  it("temFoto é falso sem foto própria, e nulo quando a leitura falha", async () => {
    expect(await temFoto(cliente().api)).toBe(true);
    mundo.respostas.minhas_midias = () => Response.json([daCasa]);
    expect(await temFoto(cliente().api)).toBe(false);
    mundo.respostas.minhas_midias = falhaDeRede;
    expect(await temFoto(cliente().api)).toBeNull();
  });
});

vi.mock("../app/servidor/deste-ambiente", () => ({
  fotoDesteAmbiente: () => cliente(),
  fotoEnviarLigado: () => mundo.envioLigado,
}));

const ENDERECO = "https://frilabr.com/app/perfil/foto";
function argumentos(corpo: FormData | URLSearchParams | null, { logado = true, busca = "", cabecalhos = {} as Record<string, string> } = {}) {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, logado ? { ...sessao, usuarioId: "u1", email: "p@example.com" } : null);
  const url = `${ENDERECO}${busca}`;
  const request = corpo ? new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com", ...cabecalhos }, body: corpo }) : new Request(url);
  return { request, context, params: {}, url: new URL(url), matches: [] } as never;
}
function formularioComFoto(bytes: Uint8Array<ArrayBuffer> = jpeg()): FormData {
  const dados = new FormData();
  dados.set("intencao", "enviar");
  dados.set("foto", new Blob([bytes], { type: "image/jpeg" }), "foto.jpg");
  return dados;
}
/** O que a tela manda: os identificadores das fotos que ela mostrou. */
const remover = (...mostradas: string[]) => new URLSearchParams([["intencao", "remover"], ...(mostradas.length ? mostradas : ["0a1b2c3d-0000-4000-8000-000000000001"]).map((id) => ["mostradas", id])]);
/** O que a action devolve ou lança: o destino do redirecionamento ou os dados. */
async function resultado(promessa: Promise<unknown>) {
  try {
    return await promessa;
  } catch (lancada) {
    return (lancada as Response).headers.get("Location");
  }
}
const SEGREDOS = [TOKEN_DO_ENVIO, TOKEN_DA_LEITURA, "enviar-midia", "ler-midia", "upload_url", "upload_token", sessao.acesso];
const semSegredo = (texto: string) => {
  for (const segredo of SEGREDOS) expect(texto).not.toContain(segredo);
};
async function html(busca = "") {
  const dados = await carregar(argumentos(null, { busca }));
  const handler = createStaticHandler([{ id: "foto", path: "/", loader: () => dados, Component: () => createElement(Tela, { loaderData: dados } as never) }]);
  const contexto = await handler.query(new Request("https://frilabr.com/"));
  if (contexto instanceof Response) throw contexto;
  const roteador = createStaticRouter(handler.dataRoutes, contexto);
  return renderToStaticMarkup(createElement(StaticRouterProvider, { router: roteador, context: contexto, hydrate: false }));
}

describe("rota perfil/foto", () => {
  it("sem sessão, manda entrar; 401 na leitura também", async () => {
    expect(await resultado(carregar(argumentos(null, { logado: false })))).toBe("/entrar");
    expect(await resultado(enviar(argumentos(formularioComFoto(), { logado: false })))).toBe("/entrar");
    expect(mundo.pedidos).toHaveLength(0);
    mundo.respostas.minhas_midias = recusa(401, "nao_autenticado");
    expect(await resultado(carregar(argumentos(null)))).toBe("/entrar");
  });

  it("enviar redireciona com o aviso, sem URL nem token no que volta ao navegador", async () => {
    const logs = [vi.spyOn(console, "log"), vi.spyOn(console, "warn"), vi.spyOn(console, "error")];
    const destino = await resultado(enviar(argumentos(formularioComFoto())));
    expect(destino).toBe("/perfil/foto?feito=enviada");
    expect(chamados()).toContain("enviar-midia");
    mundo.respostas.minhas_midias = () => Response.json([aprovada, nova]);
    const dados = await carregar(argumentos(null, { busca: "?feito=enviada" }));
    expect(dados).toMatchObject({ estado: "ok", podeEnviar: true, aviso: t.enviada });
    semSegredo(JSON.stringify(dados));
    semSegredo(await html());
    for (const log of logs) {
      expect(log).not.toHaveBeenCalled();
      log.mockRestore();
    }
  });

  it("recarregar ?feito=enviada após sair de análise não mostra o aviso velho", async () => {
    for (
      const lista of [
        [aprovada],
        [midia("0a1b2c3d-0000-4000-8000-000000000003", "recusada", { motivo_recusa: "foto_inadequada" })],
        [midia("0a1b2c3d-0000-4000-8000-000000000004", "nao_publicada")],
        [],
      ]
    ) {
      mundo.respostas.minhas_midias = () => Response.json(lista);
      const dados = await carregar(argumentos(null, { busca: "?feito=enviada" }));
      expect(dados).toMatchObject({ estado: "ok", aviso: null });
      expect(await html("?feito=enviada")).not.toContain(t.enviada);
    }

    // ?feito=removida com foto ainda lá: ela chegou depois de a tela ser aberta, e o aviso diz isso.
    mundo.respostas.minhas_midias = () => Response.json([aprovada]);
    expect(await carregar(argumentos(null, { busca: "?feito=removida" }))).toMatchObject({ estado: "ok", aviso: t.removidaComOutra });
    mundo.respostas.minhas_midias = () => Response.json([]);
    expect(await carregar(argumentos(null, { busca: "?feito=removida" }))).toMatchObject({ estado: "ok", aviso: t.removida });
  });

  it("falha no envio volta só o motivo", async () => {
    mundo.respostas["enviar-midia"] = falhaDeRede;
    const falha = await resultado(enviar(argumentos(formularioComFoto())));
    expect(falha).toEqual({ de: "enviar", falha: "nao_gravada" });
    semSegredo(JSON.stringify(falha));
  });

  it("o envio do arquivo recusado (401 token_invalido): a foto não foi gravada, e a confirmação nem sai", async () => {
    mundo.respostas["enviar-midia"] = recusa(401, "token_invalido");
    expect(await resultado(enviar(argumentos(formularioComFoto())))).toEqual({ de: "enviar", falha: "nao_gravada" });
    expect(chamados()).not.toContain("confirmar_upload_midia");
  });

  it("a confirmação sem resposta deixa em dúvida; a recusada com código, não", async () => {
    mundo.respostas.confirmar_upload_midia = () => new Response("gateway", { status: 502 });
    expect(await resultado(enviar(argumentos(formularioComFoto())))).toEqual({ de: "enviar", falha: "indisponivel", duvida: true });
    mundo.respostas.confirmar_upload_midia = recusa(409, "conta_ja_ativa");
    expect(await resultado(enviar(argumentos(formularioComFoto())))).toEqual({ de: "enviar", falha: "indisponivel" });
  });

  it("corpo grande demais nem é lido; sem arquivo não chama o envio", async () => {
    expect(await enviar(argumentos(formularioComFoto(), { cabecalhos: { "Content-Length": String(BYTES_MAXIMOS * 2) } }))).toEqual({ de: "enviar", falha: "grande" });
    expect(await enviar(argumentos(formularioComFoto(new Uint8Array(BYTES_MAXIMOS + 70_000))))).toEqual({ de: "enviar", falha: "grande" });
    expect(await enviar(argumentos(new URLSearchParams({ intencao: "enviar", foto: "texto" })))).toEqual({ de: "enviar", falha: "sem_arquivo" });
    expect(chamados()).not.toContain("solicitar_upload_midia_v2");
  });

  it("sem a chave FOTO_ENVIAR: o botão some e a action recusa; ver e remover continuam", async () => {
    mundo.envioLigado = false;
    const comFoto = argumentos(formularioComFoto());
    expect(await enviar(comFoto)).toEqual({ de: "enviar", falha: "envio_indisponivel" });
    expect((comFoto as { request: Request }).request.bodyUsed).toBe(false);
    expect(await enviar(argumentos(new URLSearchParams({ intencao: "enviar" })))).toEqual({ de: "enviar", falha: "envio_indisponivel" });
    expect(mundo.pedidos).toHaveLength(0);
    expect(await carregar(argumentos(null))).toMatchObject({ ligado: true, podeEnviar: false, foto: expect.stringContaining("data:image/jpeg") });
    const tela = await html();
    expect(tela).not.toContain('type="file"');
    expect(tela).toContain(t.envioIndisponivel);
    expect(tela).toContain(t.estado.aprovada.titulo);
    expect(tela).toContain(t.remover);
    expect(await resultado(enviar(argumentos(remover())))).toBe("/perfil/foto?feito=removida");
  });

  it("com a chave e o recurso ligados, o campo de arquivo aparece", async () => {
    const tela = await html();
    expect(tela).toContain('type="file"');
    expect(tela).toContain(t.trocar);
    expect(tela).toContain(t.semJavaScript);
  });

  it("recurso desligado para a web: não envia, e remover funciona", async () => {
    mundo.respostas.configuracao_do_app = () => Response.json({ recursos: { foto_de_perfil: false } });
    expect(await enviar(argumentos(formularioComFoto()))).toEqual({ de: "enviar", falha: "recurso_desligado" });
    expect(chamados()).not.toContain("solicitar_upload_midia_v2");
    const tela = await html();
    expect(tela).not.toContain('type="file"');
    expect(tela).toContain(t.recursoDesligadoComFoto);
    expect(await resultado(enviar(argumentos(remover())))).toBe("/perfil/foto?feito=removida");
  });

  it("configuração fora do ar: falha fechada no envio", async () => {
    mundo.respostas.configuracao_do_app = falhaDeRede;
    expect(await enviar(argumentos(formularioComFoto()))).toEqual({ de: "enviar", falha: "indisponivel" });
    expect(await carregar(argumentos(null))).toMatchObject({ estado: "ok", ligado: false, podeEnviar: false });
  });

  it("conta suspensa e leitura fora viram aviso", async () => {
    mundo.respostas.minhas_midias = recusa(403, "sem_permissao", "conta_suspensa");
    expect(await carregar(argumentos(null))).toMatchObject({ estado: "conta_suspensa" });
    mundo.respostas.minhas_midias = falhaDeRede;
    expect(await carregar(argumentos(null))).toMatchObject({ estado: "indisponivel" });
  });
});

describe("pedir nova análise da foto", () => {
  const recusada = (extra: object = {}) => midia("0a1b2c3d-0000-4000-8000-000000000005", "recusada", { motivo_recusa: "foto_inadequada", enviada_em: "2026-12-20T10:00:00Z", pode_pedir_nova_analise: true, ...extra });
  const pedir = (mostrada = "0a1b2c3d-0000-4000-8000-000000000005") => new URLSearchParams({ intencao: "nova_analise", mostrada });
  const pedidos = () => chamados().filter((c) => c === "pedir_nova_analise_midia").length;
  beforeEach(() => {
    mundo.respostas.minhas_midias = () => Response.json([aprovada, recusada()]);
    mundo.respostas.pedir_nova_analise_midia = () => Response.json(midia("0a1b2c3d-0000-4000-8000-000000000005", "em_analise"));
  });

  /** O campo que o formulário de agora leva, lido do HTML como o navegador sem JavaScript enviaria. */
  const mostradaNaTela = async () => /name="mostrada" value="([^"]*)"/.exec(await html())?.[1] ?? "";

  it.each(["recusada", "nao_publicada"])("%s e o servidor diz que cabe: o botão aparece, com a foto que a tela mostra", async (estado) => {
    mundo.respostas.minhas_midias = () => Response.json([recusada({ estado })]);
    const tela = await html();
    expect(tela).toContain(t.pedirNovaAnalise);
    expect(tela).toContain('name="intencao" value="nova_analise"');
    expect(tela).toContain('name="mostrada" value="0a1b2c3d-0000-4000-8000-000000000005"');
    expect(tela).not.toContain(t.falarComSuporte);
    expect(tela.includes(t.naoPublicadaComNovaAnalise)).toBe(estado === "nao_publicada");
  });

  it.each([
    ["já pedida ou arquivo apagado", { pode_pedir_nova_analise: false }],
    ["servidor sem o campo, como onde o pedido não existe", { pode_pedir_nova_analise: undefined }],
  ])("%s: sem botão, com o caminho do suporte", async (_qual, extra) => {
    mundo.respostas.minhas_midias = () => Response.json([recusada(extra)]);
    const tela = await html();
    expect(tela).not.toContain(t.pedirNovaAnalise);
    expect(tela).toContain(t.falarComSuporte);
    expect(await enviar(argumentos(pedir()))).toEqual({ de: "nova_analise", falha: "nao_cabe" });
    expect(pedidos()).toBe(0);
  });

  it("foto aprovada ou em análise não tem botão nem a linha do suporte", async () => {
    for (const lista of [[aprovada], [nova], []]) {
      mundo.respostas.minhas_midias = () => Response.json(lista);
      const tela = await html();
      expect(tela).not.toContain(t.pedirNovaAnalise);
      expect(tela).not.toContain(t.falarComSuporte);
    }
  });

  it("recurso desligado para a web: sem botão, e o pedido não sai", async () => {
    mundo.respostas.configuracao_do_app = () => Response.json({ recursos: { foto_de_perfil: false } });
    expect(await html()).not.toContain(t.pedirNovaAnalise);
    expect(await enviar(argumentos(pedir()))).toEqual({ de: "nova_analise", falha: "recurso_desligado" });
    expect(pedidos()).toBe(0);
  });

  it.each([
    ["outra foto enviada de outro aparelho", () => [aprovada, recusada({ id: "0a1b2c3d-0000-4000-8000-000000000006", enviada_em: "2026-12-21T10:00:00Z" }), recusada()]],
    ["outra conta entrou no mesmo navegador", () => [recusada({ id: "outra" })]],
    ["a foto foi removida", () => []],
  ])("%s entre abrir a tela e pedir: nada é gasto", async (_qual, lista) => {
    const daTelaAntiga = await mostradaNaTela();
    expect(daTelaAntiga).toBe("0a1b2c3d-0000-4000-8000-000000000005");
    mundo.respostas.minhas_midias = () => Response.json(lista());
    expect(await enviar(argumentos(pedir(daTelaAntiga)))).toEqual({ de: "nova_analise", falha: "mudou" });
    expect(pedidos()).toBe(0);
    // A tela volta com a foto de agora, e o novo pedido é sobre ela.
    if (lista().length > 0) expect(await mostradaNaTela()).not.toBe(daTelaAntiga);
  });

  it("formulário sem o campo, ou com um identificador inventado, não pede nada", async () => {
    for (const corpo of [new URLSearchParams({ intencao: "nova_analise" }), pedir("inventado")]) {
      expect(await enviar(argumentos(corpo))).toEqual({ de: "nova_analise", falha: "mudou" });
    }
    expect(pedidos()).toBe(0);
  });

  it("o servidor sem a operação (404 PGRST202) é indisponibilidade, e não perda do direito", async () => {
    mundo.respostas.pedir_nova_analise_midia = recusa(404, "PGRST202");
    expect(await enviar(argumentos(pedir()))).toEqual({ de: "nova_analise", falha: "indisponivel" });
  });

  it("o fluxo inteiro: pede a da foto mostrada, volta com o aviso e a foto em análise", async () => {
    expect(await resultado(enviar(argumentos(pedir())))).toBe("/perfil/foto?feito=analise");
    expect(corpoDe("pedir_nova_analise_midia")).toEqual({ midia_id: "0a1b2c3d-0000-4000-8000-000000000005" });
    mundo.respostas.minhas_midias = () => Response.json([aprovada, recusada({ estado: "em_analise", pode_pedir_nova_analise: false })]);
    expect(await carregar(argumentos(null, { busca: "?feito=analise" }))).toMatchObject({ aviso: t.novaAnalisePedida });
    const tela = await html("?feito=analise");
    expect(tela).toContain(t.estado.em_analise.titulo);
    expect(tela).not.toContain(t.pedirNovaAnalise);
    // Fora de análise, o aviso velho não volta.
    mundo.respostas.minhas_midias = () => Response.json([aprovada]);
    expect(await carregar(argumentos(null, { busca: "?feito=analise" }))).toMatchObject({ aviso: null });
  });

  it.each([
    ["409 arquivo apagado", recusa(409, "midia_indisponivel", "expurgada"), "nao_cabe"],
    ["404", recusa(404, "nao_encontrado"), "nao_cabe"],
    ["403 desligado", recusa(403, "sem_permissao", "recurso_desligado"), "recurso_desligado"],
    ["403 suspensa", recusa(403, "sem_permissao", "conta_suspensa"), "conta_suspensa"],
  ])("%s ao pedir", async (_qual, resposta, falha) => {
    mundo.respostas.pedir_nova_analise_midia = resposta;
    expect(await enviar(argumentos(pedir()))).toEqual({ de: "nova_analise", falha });
  });

  it("sem resposta fica em dúvida, e 401 manda entrar", async () => {
    mundo.respostas.pedir_nova_analise_midia = () => new Response("gateway", { status: 502 });
    expect(await enviar(argumentos(pedir()))).toEqual({ de: "nova_analise", falha: "indisponivel", duvida: true });
    mundo.respostas.pedir_nova_analise_midia = recusa(401, "nao_autenticado");
    expect(await resultado(enviar(argumentos(pedir())))).toBe("/entrar");
  });
});

describe("a chave do envio no wrangler.jsonc", () => {
  // Só o bloco do topo e as linhas de comentário: há "/*" dentro de texto nas rotas.
  const semComentarios = textoDoWrangler.replace(/^\/\*[\s\S]*?\*\//, "").replace(/^\s*\/\/.*$/gm, "");
  const config = JSON.parse(semComentarios) as { vars: Record<string, string>; env: { producao: { vars: Record<string, string> } } };

  it("ligada no dev e ausente em producao", () => {
    expect(config.vars.FOTO_ENVIAR).toBe("ligado");
    expect(config.env.producao.vars).not.toHaveProperty("FOTO_ENVIAR");
  });
});

/** A aba aberta antes da publicação confirma "Remover" sem dizer qual foto mostrava: a que está lá pode ser outra. */
describe("remover sem saber o que a tela mostrava", () => {
  const antiga = () => new URLSearchParams({ intencao: "remover" });
  const lancada = (corpo: URLSearchParams) => enviar(argumentos(corpo)).then(
    () => null,
    (erro: unknown) => erro,
  ) as Promise<Response | null>;

  it.each<[string, () => URLSearchParams]>([
    ["o envio antigo", antiga],
    ["identificador vazio", () => new URLSearchParams([["intencao", "remover"], ["mostradas", ""]])],
    ["identificador repetido", () => new URLSearchParams([["intencao", "remover"], ["mostradas", "0a1b2c3d-0000-4000-8000-000000000002"], ["mostradas", "0a1b2c3d-0000-4000-8000-000000000002"]])],
    ["um bom e um vazio", () => new URLSearchParams([["intencao", "remover"], ["mostradas", "0a1b2c3d-0000-4000-8000-000000000002"], ["mostradas", ""]])],
    ["um bom e um fora do formato", () => new URLSearchParams([["intencao", "remover"], ["mostradas", "0a1b2c3d-0000-4000-8000-000000000002"], ["mostradas", "de-outra"]])],
  ])("%s, com a foto nova já no servidor: nada sai, e a página é carregada de novo", async (_caso, corpo) => {
    mundo.respostas.minhas_midias = () => Response.json([daCasa, nova]);
    const volta = await lancada(corpo());
    expect(volta?.status).toBe(302);
    expect(volta?.headers.get("Location")).toBe(`${ENDERECO}?velha=1`);
    expect(volta?.headers.get("X-Remix-Reload-Document")).toBe("true");
    expect(chamados()).not.toContain("remover_midia");
  });

  it("a página recarregada pede para conferir a foto de agora, e o formulário dela já diz qual é", async () => {
    mundo.respostas.minhas_midias = () => Response.json([daCasa, nova]);
    const tela = await html("?velha=1");
    expect(tela).toContain(telaDesatualizada.foto);
    expect(tela).toContain('name="mostradas" value="0a1b2c3d-0000-4000-8000-000000000002"');
    expect(tela).not.toContain(t.removida);
    expect(await html()).not.toContain(telaDesatualizada.foto);
  });
});
