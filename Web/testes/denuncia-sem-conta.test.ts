/**
 * A página pública de quem não tem conta (função `notificar-conteudo`): chave do Worker, envio sem sessão, teto por campo,
 * origem assinada, repetição e recibo. Dados sintéticos.
 */
import { createHmac } from "node:crypto";
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import * as rota from "../app/rotas/denunciar-imagem-intima";
import { denunciaSemConta as t } from "../app/textos/denuncia-sem-conta";
import { denunciaUrgente as u } from "../app/textos/denuncia-urgente";
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { abrir, fecharTela } from "./queda-apoio";
import textoDoWrangler from "../wrangler.jsonc?raw";

const env = vi.hoisted(() => ({}) as Record<string, string | undefined>);
vi.mock("cloudflare:workers", () => ({ env }));

const URL_DA_PAGINA = "https://frilabr.com/app/denunciar-imagem-intima";
const ENVIO = "11111111-2222-4333-8444-555555555555";
const PROTOCOLO = "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88";
const RELATO = "relato com detalhes suficientes";
const PREENCHIDO = { envio: ENVIO, motivo: "conteudo_intimo", conteudo: "foto_perfil", papel: "vitima", nome: "Pessoa Sintética", email: "p@example.com", perfil_nome: "Perfil Sintético", relato: RELATO };

const servidor = vi.fn<(pedido: Request) => Promise<Response>>();
const json = (corpo: unknown, status = 200) => new Response(JSON.stringify(corpo), { status, headers: { "Content-Type": "application/json" } });
const enviados: { corpo: Record<string, unknown>; cabecalhos: Headers; endereco: string }[] = [];

beforeEach(() => {
  Object.assign(env, { DENUNCIA_SEM_CONTA: "ligado", SUPABASE_URL: "https://exemplo.supabase.co", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica", IP_VISITANTE_HMAC: "segredo-sintetico", IP_VISITANTE_HMAC_ID: "a1" });
  enviados.length = 0;
  servidor.mockReset().mockImplementation(async () => json({ protocolo: PROTOCOLO, criada_em: "2026-12-27T12:00:00Z" }));
  vi.stubGlobal("fetch", async (pedido: Request) => {
    enviados.push({ corpo: (await pedido.clone().json()) as Record<string, unknown>, cabecalhos: pedido.headers, endereco: pedido.url });
    return servidor(pedido);
  });
});
afterEach(fecharTela);

const argumentos = (url: string, campos: Record<string, string> | null, cabecalhos: Record<string, string> = {}) => {
  const request = campos ? new Request(url, { method: "POST", headers: cabecalhos, body: new URLSearchParams(campos) }) : new Request(url);
  return { request, context: {}, params: {}, url: new URL(url), matches: [] } as never;
};
type Resposta = { tipo: string; envio: string; protocolo?: string; erros?: Record<string, string>; valores?: Record<string, string> };
const enviar = (campos: Record<string, string> = {}, { sufixo = "", cabecalhos = {} as Record<string, string> } = {}) =>
  rota.action(argumentos(`${URL_DA_PAGINA}${sufixo}`, { ...PREENCHIDO, ...campos }, cabecalhos)) as unknown as Promise<Resposta>;

function desenhar(actionData?: unknown) {
  const elemento = createElement(rota.default as unknown as ComponentType<Record<string, unknown>>, { loaderData: rota.loader(), actionData });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/denunciar-imagem-intima"] });
  return renderToStaticMarkup(createElement(RouterProvider, { router: roteador })).replace(/&quot;/g, '"');
}
const opcoes = (pagina: string, nome: string) => [...pagina.matchAll(new RegExp(`<input[^>]*name="${nome}"[^>]*value="([^"]+)"`, "g"))].map((achado) => achado[1]);

describe("a chave do Worker", () => {
  it.each([undefined, "", "sim", "desligado"])("DENUNCIA_SEM_CONTA = %s: a página não existe, nem por envio", async (valor) => {
    env.DENUNCIA_SEM_CONTA = valor;
    expect(() => rota.loader()).toThrow(expect.objectContaining({ init: { status: 404 } }));
    await expect(enviar()).rejects.toMatchObject({ init: { status: 404 } });
    expect(enviados).toHaveLength(0);
  });
});

describe("a página", () => {
  it("abre sem sessão, com os dois motivos, 190 e 180, sem o motivo do cancelamento e sem corte calado", () => {
    const pagina = desenhar();
    expect(opcoes(pagina, "motivo")).toEqual(["conteudo_intimo", "violencia_mulher"]);
    expect(opcoes(pagina, "conteudo")).toEqual(["foto_perfil", "texto_perfil", "texto_vaga", "recado_chamada", "nome", "nenhum", "nao_sei"]);
    expect(opcoes(pagina, "papel")).toEqual(["vitima", "representante", "outra_pessoa"]);
    for (const trecho of ['href="tel:190"', 'href="tel:180"', t.titulo, t.intro, u.ajudaDaIdade]) expect(pagina).toContain(trecho);
    expect(pagina).not.toMatch(/maxlength/i);
    expect(pagina).not.toContain("cancelamento");
    // Quem não sabe onde está não é obrigado a marcar.
    expect(pagina).not.toMatch(/<input(?=[^>]*name="conteudo")[^>]*required/);
    for (const campo of ["perfil_nome", "link"]) expect(pagina).not.toMatch(new RegExp(`<input(?=[^>]*name="${campo}")[^>]*required`));
  });

  it("diz os textos aprovados", () => {
    const pagina = desenhar();
    for (const trecho of [
      ">É sobre mim<",
      ">Represento a pessoa<",
      ">Outra pessoa<",
      ">Não sei<",
      "Se não souber, marque \"Não sei\" ou deixe em branco.",
      "Nome do perfil no Frila (opcional)",
      "Como aparece no perfil. Se não souber o nome nem tiver o link, conte abaixo o que lembrar.",
      "De 10 a 2.000 caracteres. Se não tiver o nome nem o link, diga onde e quando viu e de quem é o conteúdo.",
      "Não contamos a quem publicou quem fez a denúncia.",
      "Usamos o seu nome, e-mail, relato e endereço de internet (IP) para analisar o aviso, responder a você e evitar abuso. O IP fica guardado por 6 meses. O nome, o e-mail e o relato, por 12 meses depois da decisão. Esses prazos só aumentam em três casos: até a equipe analisar a suspeita de que o conteúdo mostra alguém com menos de 18 anos e, quando for o caso, comunicar à autoridade; por 6 meses depois dessa comunicação, ou até a autoridade validar o que recebeu, o que acontecer por último; ou se a lei ou uma autoridade exigir. Quem publicou não fica sabendo quem avisou, salvo se a lei ou uma autoridade obrigar. Veja os seus direitos na ",
    ]) expect(pagina.replace(/&#x27;/g, "'")).toContain(trecho);
    expect(pagina).not.toContain("pessoa exposta");
  });

  it("os outros canais do 180 e a Política abrem em outra aba, para não se perder o que foi escrito", () => {
    const pagina = desenhar();
    expect(pagina).toMatch(/<a href="https:\/\/www\.gov\.br\/mulheres\/pt-br\/ligue180" target="_blank" rel="noreferrer"[^>]*>Outros canais do Ligue 180<\/a>/);
    expect(pagina).toMatch(/<a href="https:\/\/frilabr\.com\/privacidade" target="_blank" rel="noreferrer"[^>]*>Política de Privacidade<\/a>\./);
  });

  it("ligada, a página pode ser achada pelos buscadores; desligada, ela nem existe", () => {
    expect(rota.meta()).toEqual([{ title: t.tituloDaAba }]);
  });

  it("cada grupo que o CSS abre aponta uma marca que existe", () => {
    const pagina = desenhar();
    for (const marca of ["quem", "recado"]) {
      expect(pagina).toContain(`group-has-[[data-abre=${marca}]:checked]/denuncia`);
      expect(pagina).toContain(`data-abre="${marca}"`);
    }
  });
});

describe("o envio", () => {
  it.each(["conteudo_intimo", "violencia_mulher"])("%s: vai o que foi respondido, só com a chave publicável, mesmo com sessão aberta", async (motivo) => {
    await enviar({ motivo, parece_menor: "nao_sei", perfil_tipo: "profissional", regiao: "Plano Piloto" }, { cabecalhos: { Cookie: "frila-acesso=token-de-quem-entrou" } });
    const [{ corpo, cabecalhos, endereco }] = enviados as [(typeof enviados)[number]];
    expect(endereco).toBe("https://exemplo.supabase.co/functions/v1/notificar-conteudo");
    expect(cabecalhos.get("apikey")).toBe("sb_publishable_sintetica");
    expect(cabecalhos.get("Authorization")).toBe("Bearer sb_publishable_sintetica");
    expect([...cabecalhos.values()].join()).not.toContain("token-de-quem-entrou");
    const { chave, ...resto } = corpo;
    expect(chave).toMatch(/^[0-9a-f-]{36}$/);
    expect(resto).toEqual({ motivo, conteudo: "foto_perfil", papel: "vitima", parece_menor: "nao_sei", nome: "Pessoa Sintética", email: "p@example.com", perfil_tipo: "profissional", perfil_nome: "Perfil Sintético", regiao: "Plano Piloto", relato: RELATO });
  });

  it("sem dizer onde está, vai `nao_sei`; o que ficou vazio não vai; a representação de quem não representa não vai", async () => {
    await enviar({ conteudo: "", representacao: "advogado", regiao: "   ", link: "" });
    expect(enviados[0]?.corpo).toMatchObject({ conteudo: "nao_sei" });
    for (const campo of ["representacao", "regiao", "link", "parece_menor", "perfil_tipo"]) expect(enviados[0]?.corpo).not.toHaveProperty(campo);
  });

  it.each(["nao_sei", "nenhum"])("marcado %s, vai como foi marcado", async (conteudo) => {
    await enviar({ conteudo });
    expect(enviados[0]?.corpo.conteudo).toBe(conteudo);
  });

  it("sem o nome do perfil e sem o link, o relato basta", async () => {
    expect(await enviar({ perfil_nome: "", link: "" })).toMatchObject({ tipo: "recebido" });
    for (const campo of ["perfil_nome", "link"]) expect(enviados[0]?.corpo).not.toHaveProperty(campo);
  });

  // O contrato conta caracteres (pontos de código), e um emoji é um só, embora ocupe dois no JavaScript.
  it.each([
    ["relato", `${"a".repeat(1999)}\u{1F600}`],
    ["nome", `${"a".repeat(119)}\u{1F600}`],
    ["regiao", `${"a".repeat(59)}\u{1F600}`],
    ["perfil_nome", `${"a".repeat(119)}\u{1F600}`],
    ["link", `${"a".repeat(299)}\u{1F600}`],
  ])("%s no teto com um emoji passa, inteiro", async (campo, valor) => {
    expect(await enviar({ [campo]: valor })).toMatchObject({ tipo: "recebido" });
    expect(enviados[0]?.corpo[campo]).toBe(valor);
  });

  it.each([
    ["relato", `${"a".repeat(8)}\u{1F600}`, "curto"],
    ["relato", `${"a".repeat(2000)}\u{1F600}`, "longo"],
    ["nome", "\u{1F600}", "curto"],
    ["nome", `${"a".repeat(120)}\u{1F600}`, "longo"],
  ])("%s com emoji, fora do limite (%s): %s", async (campo, valor, erro) => {
    expect(await enviar({ [campo]: valor })).toMatchObject({ tipo: "confira", erros: { [campo]: erro } });
    expect(enviados).toHaveLength(0);
  });

  it.each([
    ["motivo", { motivo: "" }, "escolha"],
    ["motivo", { motivo: "outro" }, "escolha"],
    ["conteudo", { conteudo: "motivo_cancelamento_inventado" }, "escolha"],
    ["papel", { papel: "" }, "escolha"],
    ["representacao", { papel: "representante" }, "escolha"],
    ["nome", { nome: "" }, "falta"],
    ["nome", { nome: "P" }, "curto"],
    ["email", { email: "" }, "falta"],
    ["email", { email: "sem-arroba" }, "email"],
    ["relato", { relato: "curto" }, "curto"],
    ["relato", { relato: "a".repeat(2001) }, "longo"],
    ["nome", { nome: "a".repeat(121) }, "longo"],
    ["email", { email: `${"a".repeat(250)}@example.com` }, "longo"],
    ["perfil_nome", { perfil_nome: "a".repeat(121) }, "longo"],
    ["regiao", { regiao: "a".repeat(61) }, "longo"],
    ["link", { link: "a".repeat(301) }, "longo"],
  ])("%s %o: nada é enviado, e o erro é do campo", async (campo, mais, erro) => {
    const resposta = await enviar(mais);
    expect(resposta).toMatchObject({ tipo: "confira", erros: { [campo]: erro } });
    expect(enviados).toHaveLength(0);
  });

  it("no teto, o texto vai inteiro", async () => {
    const relato = `${"a".repeat(1999)}z`;
    await enviar({ relato });
    expect(enviados[0]?.corpo.relato).toBe(relato);
  });

  it("o erro diz o tamanho, junto do campo, e o que foi marcado fica", async () => {
    const pagina = desenhar(await enviar({ relato: "a".repeat(2001), regiao: "a".repeat(61) }));
    expect(pagina).toContain("Use no máximo 2000 caracteres.");
    expect(pagina).toContain("Use no máximo 60 caracteres.");
    expect(pagina).toContain(t.confira);
    expect(pagina).toMatch(/<input(?=[^>]*value="conteudo_intimo")[^>]*checked/);
  });

  it("recusa do servidor com o campo: o erro vai para ele", async () => {
    servidor.mockResolvedValue(json({ code: "campo_invalido", details: "email" }, 422));
    expect(await enviar()).toMatchObject({ tipo: "confira", erros: { email: "invalido" } });
  });
});

describe("a origem assinada (0.2.155)", () => {
  it("vai o IP como chegou, assinado para esta operação e esta chave", async () => {
    await enviar({}, { cabecalhos: { "CF-Connecting-IP": "203.0.113.7" } });
    const [{ corpo, cabecalhos }] = enviados as [(typeof enviados)[number]];
    const carimbo = cabecalhos.get("x-frila-ip-carimbo");
    const hex = createHmac("sha256", "segredo-sintetico").update(`v1|203.0.113.7|${carimbo}|notificar_conteudo|${corpo.chave as string}`).digest("hex");
    expect(cabecalhos.get("x-frila-ip-visitante")).toBe("203.0.113.7");
    expect(cabecalhos.get("x-frila-ip-assinatura")).toBe(`v1;k=a1;${hex}`);
    expect(Math.abs(Number(carimbo) - Date.now() / 1000)).toBeLessThan(5);
  });

  it.each([
    ["sem o segredo", () => delete env.IP_VISITANTE_HMAC, { "CF-Connecting-IP": "203.0.113.7" }],
    ["sem o IP", () => {}, {}],
  ])("%s: o aviso vai assim mesmo, sem nenhum dos três", async (_qual, preparar, cabecalhos) => {
    preparar();
    expect(await enviar({}, { cabecalhos })).toMatchObject({ tipo: "recebido" });
    for (const nome of ["x-frila-ip-visitante", "x-frila-ip-carimbo", "x-frila-ip-assinatura"]) expect(enviados[0]?.cabecalhos.get(nome)).toBeNull();
  });
});

describe("a chave contra envio repetido", () => {
  const chaveDe = async (mais: Record<string, string> = {}) => {
    enviados.length = 0;
    await enviar(mais);
    return enviados[0]?.corpo.chave;
  };

  it("o mesmo corpo é a mesma chave, também com o que está escondido mudado", async () => {
    const primeira = await chaveDe();
    const iguais: Record<string, string>[] = [{}, { representacao: "autoridade" }, { regiao: "  " }, { relato: `  ${RELATO}  ` }];
    for (const mais of iguais) expect(await chaveDe(mais), JSON.stringify(mais)).toBe(primeira);
  });

  it("cada campo que vai e muda, e outra página, é outra chave", async () => {
    const primeira = await chaveDe();
    const mudancas: Record<string, string>[] = [{ motivo: "violencia_mulher" }, { conteudo: "nome" }, { papel: "outra_pessoa" }, { parece_menor: "sim" }, { nome: "Outra Sintética" }, { email: "q@example.com" }, { perfil_tipo: "profissional" }, { perfil_nome: "Outro Perfil" }, { regiao: "Guará" }, { link: "x" }, { relato: `${RELATO}!` }, { envio: "99999999-2222-4333-8444-555555555555" }];
    for (const mais of mudancas) expect(await chaveDe(mais), JSON.stringify(mais)).not.toBe(primeira);
    const representando = await chaveDe({ papel: "representante", representacao: "advogado" });
    expect(await chaveDe({ papel: "representante", representacao: "autoridade" })).not.toBe(representando);
  });
});

describe("o recibo", () => {
  it("protocolo e o que fazer, sem dizer se achou ou se saiu do ar, nem com resposta a mais", async () => {
    servidor.mockResolvedValue(json({ protocolo: PROTOCOLO, criada_em: "2026-12-27T12:00:00Z", conteudo_oculto: true }));
    const pagina = desenhar(await enviar());
    // O protocolo vai num trecho próprio, que se seleciona inteiro num toque; a frase continua uma só.
    expect(pagina).toMatch(/<span class="[^"]*select-all[^"]*">6F1C2A4E<\/span>/);
    expect(pagina.replace(/<\/?span[^>]*>/g, "")).toContain("Recebemos o seu aviso, protocolo 6F1C2A4E. Anote este número agora, porque o recibo por e-mail pode não chegar. Uma pessoa da equipe vai olhar com prioridade, nos prazos das Regras da Comunidade. A resposta, ou o pedido de algum dado que faltar, vai para o seu e-mail. Para saber do caso, escreva para suporte@frilabr.com com este número, sem mandar a imagem.");
    expect(pagina).toMatch(/<div role="status" tabindex="-1" autofocus=""/i);
    expect(pagina).toContain(u.emPerigo);
    expect(pagina).not.toContain("saiu do ar");
    // Sem conta o aviso pode esperar num alerta junto: a tela não afirma que a equipe já sabe.
    expect(pagina).not.toContain("já foi avisada");
    expect(pagina).not.toContain("<form");
    expect(pagina).not.toContain(RELATO);
  });

  it.each([true, false])("com Sim na idade, o texto de quem não tem conta, o mesmo com o conteúdo achado ou não (%s)", async (oculto) => {
    servidor.mockResolvedValue(json({ protocolo: PROTOCOLO, criada_em: "2026-12-27T12:00:00Z", conteudo_oculto: oculto }));
    const pagina = desenhar(await enviar({ parece_menor: "sim" }));
    expect(pagina.replace(/<\/?span[^>]*>/g, "")).toContain("Recebemos o seu aviso, protocolo 6F1C2A4E. Anote este número agora, porque o recibo por e-mail pode não chegar. Não salve, não copie e não envie a imagem a ninguém, nem a nós. Se houver perigo agora, ligue 190. Para denunciar às autoridades, ligue 100 (Disque 100), grátis, a qualquer hora. Uma pessoa da equipe vai olhar com prioridade, nos prazos das Regras da Comunidade. Se faltar algum dado, pedimos pelo seu e-mail. Para saber do caso, escreva para suporte@frilabr.com com este número, sem mandar a imagem.");
    // Caso separado segura o e-mail da decisão: a tela não promete resposta.
    expect(pagina).not.toContain("A resposta");
    expect(pagina).not.toContain("saiu do ar");
    expect(pagina).not.toContain("já foi avisada");
  });
});

describe("servidor fora do ar ou sem resposta", () => {
  it.each([
    ["sem rede", async () => Promise.reject(new TypeError("rede fora"))],
    ["500", async () => json({}, 500)],
    ["503", async () => new Response("fora", { status: 503 })],
    ["405", async () => json({ code: "metodo_nao_permitido" }, 405)],
    ["a função ainda não existe", async () => json({ code: "PGRST202" }, 404)],
    ["200 sem protocolo", async () => json({ criada_em: "2026-12-27T12:00:00Z" })],
  ] as const)("%s: não deu para confirmar, com 180, 190 e o suporte, nunca recebemos", async (_qual, resposta) => {
    servidor.mockImplementation(resposta);
    const falha = await enviar();
    const pagina = desenhar(falha);
    for (const trecho of [envioEmDuvida.titulo, "Tente de novo. Se não der, escreva para suporte@frilabr.com, sem mandar a imagem. Em perigo, ligue 190. Para violência contra a mulher, ligue 180, a qualquer hora.", 'href="tel:180"', 'href="tel:190"', 'href="mailto:suporte@frilabr.com"']) expect(pagina).toContain(trecho);
    expect(pagina).not.toContain("Recebemos");
    // Sem JavaScript: volta o que é curto, com o número da página; o relato não.
    expect(falha.valores).toMatchObject({ nome: "Pessoa Sintética", perfil_nome: "Perfil Sintético" });
    expect(pagina).toContain(`name="envio" value="${ENVIO}"`);
    expect(JSON.stringify(falha)).not.toContain(RELATO);
    expect(pagina).not.toContain(RELATO);
  });

  it("repetir o mesmo depois da falha leva a mesma chave", async () => {
    servidor.mockRejectedValueOnce(new TypeError("rede fora"));
    await enviar();
    expect(await enviar()).toMatchObject({ tipo: "recebido" });
    expect(enviados[1]?.corpo).toEqual(enviados[0]?.corpo);
  });

  it("com JavaScript, a resposta não devolve o que foi escrito", async () => {
    servidor.mockRejectedValue(new TypeError("rede fora"));
    const casos: Record<string, string>[] = [{}, { nome: "" }];
    for (const campos of casos) {
      const resposta = await enviar(campos, { sufixo: ".data" });
      expect(resposta.tipo).not.toBe("recebido");
      expect(resposta.valores).toBeUndefined();
    }
  });

  it("a conexão do navegador cai: a tela fica, com o mesmo número de página e sem dizer que recebemos", async () => {
    const tela = await abrir(rota, { envio: ENVIO });
    await tela.mandar(PREENCHIDO);
    expect(tela.texto()).toContain(envioEmDuvida.titulo);
    expect(tela.texto()).toContain(t.falha);
    expect(tela.texto()).not.toContain("Recebemos");
    expect(tela.campo("envio")?.value).toBe(ENVIO);
    expect(tela.links()).toContainEqual(["Escrever para suporte@frilabr.com", "mailto:suporte@frilabr.com"]);
    expect(tela.botoes()).toContain(t.enviar);
  });
});

describe("a chave DENUNCIA_SEM_CONTA no wrangler.jsonc", () => {
  const semComentarios = textoDoWrangler.replace(/^\/\*[\s\S]*?\*\//, "").replace(/^\s*\/\/.*$/gm, "");
  const config = JSON.parse(semComentarios) as { env: { producao: { vars: Record<string, string> } } };

  it("ligada em producao", () => {
    expect(config.env.producao.vars.DENUNCIA_SEM_CONTA).toBe("ligado");
  });
});
