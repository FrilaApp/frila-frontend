import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import CadastroDaCasa, { action, loader } from "../app/rotas/contratante/cadastro-casa";
import { loader as carregarPainel } from "../app/rotas/contratante/painel";
import { avaliarLeitura, estadoDoErro } from "../app/rotas/contratante/ponto-da-casa";
import { contratanteCadastro } from "../app/textos/contratante-cadastro";
import { argumentos, ok, recusa, redirecionamento } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const semServidor = vi.hoisted(() => ({ valor: false }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => (semServidor.valor ? null : api), profissionaisDaCasaLigado: () => false }));

const t = contratanteCadastro.erros;
const CASA_NOVA = "c0ffee00-1111-4222-8333-444455556666";
const NO_DF = { latitude: "-15.794229", longitude: "-47.882166" };
const formulario = { nome: "Bar Sintético", documento: "12.345.678/0001-90", tipo: "food_service", endereco: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto", ...NO_DF };

function servidor(post: unknown = ok({ id: CASA_NOVA })) {
  api.GET.mockImplementation(async (caminho: string) =>
    caminho === "/regiao_administrativa" ? ok([{ id: 1, numero: "I", nome: "Plano Piloto" }]) : caminho === "/rpc/meus_estabelecimentos" ? ok([]) : recusa(500),
  );
  api.POST.mockResolvedValue(post);
}

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

describe("ponto da casa: a leitura do navegador no toque", () => {
  it("aceitar: a leitura precisa no Brasil vira o ponto, com seis casas decimais", () => {
    expect(avaliarLeitura({ latitude: -15.79422912345, longitude: -47.88216654321, accuracy: 25 })).toEqual({ estado: "marcado", ponto: { latitude: -15.794229, longitude: -47.882167 } });
  });
  it("negar a permissão e ficar sem sinal não marcam ponto", () => {
    expect(estadoDoErro(1)).toBe("negado");
    expect(estadoDoErro(2)).toBe("sem_sinal");
    expect(estadoDoErro(3)).toBe("sem_sinal");
  });
  it("fora do Brasil ou imprecisa demais (mais de 1 km) não vira ponto", () => {
    expect(avaliarLeitura({ latitude: 38.7223, longitude: -9.1393, accuracy: 20 })).toEqual({ estado: "fora_do_brasil", ponto: null });
    expect(avaliarLeitura({ latitude: -15.79, longitude: -47.88, accuracy: 5000 })).toEqual({ estado: "impreciso", ponto: null });
  });
});

describe("cadastro da casa: loader", () => {
  it("traz as regiões do catálogo; conta de profissional vê o aviso", async () => {
    servidor();
    expect(await loader(argumentos("/casa/cadastro"))).toEqual({ perfilProfissional: false, regioes: ["Plano Piloto"] });
    api.GET.mockImplementation(async (c: string) => (c === "/rpc/meus_estabelecimentos" ? recusa(422, "perfil_incompativel") : ok([])));
    expect((await loader(argumentos("/casa/cadastro"))).perfilProfissional).toBe(true);
  });
});

describe("cadastro da casa: action", () => {
  it("aceitar: cadastra com o ponto do toque e o documento só com os dígitos, e vai ao painel da casa nova", async () => {
    servidor();
    expect(await redirecionamento(action(argumentos("/casa/cadastro", formulario)))).toBe(`/painel?casa=${CASA_NOVA}`);
    expect(api.POST).toHaveBeenCalledWith("/rpc/cadastrar_estabelecimento", expect.objectContaining({
      body: { nome: "Bar Sintético", documento: "12345678000190", tipo: "food_service", endereco: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.794229, longitude: -47.882166 } },
    }));
  });

  it("CNPJ com letras: aceita com máscara e minúsculas, e manda em maiúsculas sem apagar letra", async () => {
    servidor();
    expect(await redirecionamento(action(argumentos("/casa/cadastro", { ...formulario, documento: "12.abc.345/01de-35" })))).toBe(`/painel?casa=${CASA_NOVA}`);
    expect(api.POST).toHaveBeenCalledWith("/rpc/cadastrar_estabelecimento", expect.objectContaining({ body: expect.objectContaining({ documento: "12ABC34501DE35" }) }));
  });

  it("CPF continua só número", async () => {
    servidor();
    expect((await action(argumentos("/casa/cadastro", { ...formulario, documento: "111.444.777-3A" }))).erros.documento).toBe(t.documento);
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("depois de um erro, o CNPJ volta em maiúsculas e com máscara, e o campo pede teclado com letras", async () => {
    servidor();
    const retorno = await action(argumentos("/casa/cadastro", { ...formulario, documento: "12abc34501de35", nome: "" }));
    const Tela = CadastroDaCasa as unknown as ComponentType<Record<string, unknown>>;
    const rota = createMemoryRouter([{ path: "/", element: createElement(Tela, { loaderData: { perfilProfissional: false, regioes: ["Plano Piloto"] }, actionData: retorno }), action: () => null }]);
    const campo = renderToStaticMarkup(createElement(RouterProvider, { router: rota })).match(/<input[^>]*name="documento"[^>]*>/)?.[0] ?? "";
    expect(campo).toContain('value="12.ABC.345/01DE-35"');
    expect(campo).not.toContain("numeric");
  });

  it("negou a permissão (sem ponto): não cadastra e diz para marcar o ponto", async () => {
    servidor();
    const retorno = await action(argumentos("/casa/cadastro", { ...formulario, latitude: "", longitude: "" }));
    expect(retorno.erros).toEqual({ geral: t.temErro, ponto: t.sem_ponto });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("ponto fora do Brasil não chega ao servidor; fora do DF, no Brasil, cadastra (a tela só avisa)", async () => {
    servidor();
    expect((await action(argumentos("/casa/cadastro", { ...formulario, latitude: "38.7223", longitude: "-9.1393" }))).erros).toEqual({ geral: t.temErro, ponto: t.fora_do_brasil });
    expect(api.POST).not.toHaveBeenCalled();
    expect(await redirecionamento(action(argumentos("/casa/cadastro", { ...formulario, latitude: "-23.5505", longitude: "-46.6333" })))).toBe(`/painel?casa=${CASA_NOVA}`);
  });

  it("campos faltando, documento com tamanho errado e região fora do catálogo não chegam ao servidor", async () => {
    servidor();
    const retorno = await action(argumentos("/casa/cadastro", { ...formulario, nome: "", documento: "123", tipo: "bar", regiao_administrativa: "Atlântida" }));
    expect(retorno.erros).toEqual({ geral: t.temErro, nome: t.nome, documento: t.documento, tipo: t.tipo, regiao_administrativa: t.regiao_administrativa });
    expect(retorno.valores.nome).toBe("");
    expect(api.POST).not.toHaveBeenCalled();
  });

});

/** A tela como fica depois da resposta da action. */
function tela(actionData: unknown): string {
  const loaderData = { perfilProfissional: false, regioes: ["Plano Piloto"] };
  const elemento = createElement(CadastroDaCasa as unknown as ComponentType<Record<string, unknown>>, { loaderData, actionData });
  const roteador = createMemoryRouter([{ path: "/", element: elemento }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return html;
}

/** A caixa do erro geral, até o primeiro campo do formulário. */
const caixa = (html: string) => /<div id="erro-geral" role="alert".*?(?=<label)/.exec(html)?.[0] ?? "";
const campo = (html: string, nome: string) => new RegExp(`<input[^>]*name="${nome}"[^>]*>`).exec(html)?.[0] ?? "";

describe("cadastro da casa: cada recusa aparece numa caixa que diz o que fazer", () => {
  const enviar = async (resposta: unknown) => {
    servidor(resposta);
    return action(argumentos("/casa/cadastro", formulario));
  };

  it("documento que o servidor não aceita (409): diz o que fazer, leva ao campo e dá o suporte", async () => {
    const retorno = await enviar(recusa(409, "documento_ja_cadastrado"));
    expect(retorno.erros).toEqual({ geral: t.documentoNaoAceito, documento: t.documentoNaoAceitoNoCampo });
    const html = tela(retorno);
    expect(caixa(html)).toContain("A casa não foi cadastrada");
    expect(caixa(html)).toContain("Não foi possível cadastrar este CNPJ ou CPF. Se o negócio já está no Frila e é seu, entre com o e-mail usado naquele cadastro ou peça um convite a quem administra. Se não conseguir, fale com o suporte.");
    expect(caixa(html)).toMatch(/<a href="mailto:suporte@frilabr\.com"[^>]*>Falar com o suporte<\/a>/);
    expect(campo(html, "documento")).toContain('aria-invalid="true"');
    expect(campo(html, "documento")).toContain('aria-describedby="erro-documento ajuda-documento"');
    // O foco vai ao primeiro campo marcado: é o do documento.
    expect(/<[^>]*aria-invalid="true"[^>]*>/.exec(html)?.[0]).toContain('name="documento"');
    // Nem no texto, nem em nome no HTML (a resposta vai junto na página sem JavaScript): não afirma que já existe.
    expect(html + JSON.stringify(retorno)).not.toMatch(/já (tem|existe|está cadastrad|foi cadastrad|em uso)|ja_cadastrad|repetid|duplicad/i);
  });

  it.each([
    ["campo_obrigatorio (o que o servidor responde hoje)", "campo_obrigatorio"],
    ["campo_invalido", "campo_invalido"],
    ["documento_invalido", "documento_invalido"],
  ])("documento com a quantidade certa de números, recusado com %s: diz que o número não vale", async (_caso, codigo) => {
    const retorno = await enviar(recusa(422, codigo, "documento"));
    expect(retorno.erros).toEqual({ geral: t.documentoRecusado, documento: t.documentoRecusadoNoCampo });
    expect(t.documentoRecusadoNoCampo).toBe("Confira os números.");
    expect(t.documentoRecusado).toBe("Este número não é válido. Confira os números do CNPJ ou CPF.");
    expect(caixa(tela(retorno))).toContain("A casa não foi cadastrada");
  });

  it("429, muitas tentativas: diz para esperar, sem perder o que foi preenchido, e o foco vai à caixa", async () => {
    const retorno = await enviar(recusa(429, "limite_excedido"));
    expect(retorno.erros).toEqual({ geral: "Você tentou muitas vezes. Espere uma hora e tente de novo." });
    expect(retorno.valores).toMatchObject({ nome: formulario.nome, endereco: formulario.endereco, latitude: formulario.latitude });
    const html = tela(retorno);
    expect(caixa(html)).toContain("A casa não foi cadastrada");
    expect(caixa(html)).toContain("Espere uma hora e tente de novo.");
    expect(campo(html, "nome")).toContain(`value="${formulario.nome}"`);
    expect(campo(html, "endereco")).toContain(`value="${formulario.endereco}"`);
    // Sem campo marcado e sem outro aviso, o foco de `useFocoNoErro` vai à caixa.
    expect(html).not.toContain('aria-invalid="true"');
    expect(html.match(/role="alert"/g)).toHaveLength(1);
  });

  it("campo recusado pelo servidor: caixa pede para conferir, e o campo é marcado", async () => {
    const retorno = await enviar(recusa(422, "campo_invalido", "endereco"));
    expect(retorno.erros).toEqual({ geral: t.temErro, endereco: t.enderecoNaoAceito });
    expect(t.temErro).toBe("Confira os campos marcados.");
    expect(campo(tela(retorno), "endereco")).toContain('aria-invalid="true"');
    expect((await enviar(recusa(422, "campo_invalido", "ponto"))).erros).toEqual({ geral: t.temErro, ponto: t.ponto });
  });

  // Quem preencheu e foi barrado pelo filtro de texto não pode ler "Informe o nome".
  it.each([
    ["nome", "campo_invalido", t.nomeNaoAceito],
    ["endereco", "campo_invalido", t.enderecoNaoAceito],
    ["nome", "campo_obrigatorio", t.nome],
    ["endereco", "campo_obrigatorio", t.endereco],
  ] as const)("%s com %s: a frase certa no campo", async (campoRecusado, codigo, frase) => {
    const retorno = await enviar(recusa(422, codigo, campoRecusado));
    expect(retorno.erros[campoRecusado]).toBe(frase);
    expect(tela(retorno)).toContain(frase);
    expect(t.nomeNaoAceito).not.toContain("Informe");
    expect(t.enderecoNaoAceito).not.toContain("Informe");
  });

  it("as regiões não carregam na hora do envio: a mesma frase de servidor fora, sem mandar recarregar", async () => {
    servidor();
    api.GET.mockImplementation(async () => recusa(500));
    const retorno = await action(argumentos("/casa/cadastro", formulario));
    expect(retorno.erros.geral).toBe(t.indisponivel);
    expect(api.POST).not.toHaveBeenCalled();
  });

  it.each([
    ["erro do servidor (500)", async () => recusa(500)],
    ["serviço fora (503)", async () => recusa(503)],
    ["recusa com código desconhecido", async () => recusa(422, "outra_coisa")],
    ["409 com código desconhecido", async () => recusa(409, "outra_coisa")],
    ["403 sem código do Frila", async () => ({ error: "<html>bloqueado</html>", response: new Response(null, { status: 403 }) })],
    ["sucesso sem corpo", async () => ({ response: new Response(null, { status: 200 }) })],
    ["prazo de 8 s esgotado", () => Promise.reject(new DOMException("prazo", "TimeoutError"))],
    ["conexão perdida depois do envio", () => Promise.reject(new TypeError("Network connection lost."))],
    ["prazo do servidor (504)", async () => recusa(504)],
    ["resposta perdida no caminho (502)", async () => recusa(502)],
  ])("%s: nada prova a recusa, então não diz que não foi cadastrada, e leva ao painel", async (_caso, falha) => {
    servidor();
    api.POST.mockImplementation(falha);
    const retorno = await action(argumentos("/casa/cadastro", formulario));
    expect(retorno.valores.latitude).toBe(NO_DF.latitude);
    const html = caixa(tela(retorno));
    expect(html).toContain("Não deu para confirmar o cadastro.");
    expect(html).toContain("Veja no painel se a casa já aparece antes de tentar de novo.");
    expect(html).toMatch(/<a[^>]*href="\/painel"[^>]*>Abrir o painel<\/a>/);
    expect(html).not.toContain("não foi cadastrada");
  });

  it("o pedido nem saiu (sem servidor configurado): aí sim diz que o Frila não respondeu", async () => {
    servidor();
    semServidor.valor = true;
    const retorno = await action(argumentos("/casa/cadastro", formulario));
    semServidor.valor = false;
    expect(retorno.erros.geral).toBe("O Frila não respondeu como devia. O que você preencheu continua aqui. Tente de novo em um minuto.");
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("conta suspensa e conta de profissional: mesma caixa, com o motivo", async () => {
    expect((await enviar(recusa(422, "perfil_incompativel"))).erros.geral).toBe(t.perfil_incompativel);
    const suspensa = await enviar(recusa(403, "sem_permissao", "conta_suspensa"));
    expect(suspensa.erros.geral).toBe(t.conta_suspensa);
    expect(caixa(tela(suspensa))).toContain("A casa não foi cadastrada");
  });

  it("sessão vencida manda entrar", async () => {
    servidor(recusa(401));
    expect(await redirecionamento(action(argumentos("/casa/cadastro", formulario)))).toBe("/entrar");
  });
});

describe("cadastro da casa que dá certo", () => {
  it("o painel abre com a casa, e voltar a ele sem o endereço dela também", async () => {
    servidor();
    const destino = await redirecionamento(action(argumentos("/casa/cadastro", formulario)));
    expect(destino).toBe(`/painel?casa=${CASA_NOVA}`);
    api.GET.mockImplementation(async (caminho: string) =>
      caminho === "/rpc/meus_estabelecimentos"
        ? ok([{ id: CASA_NOVA, nome: "Bar Sintético" }])
        : caminho === "/rpc/painel_estabelecimento"
          ? ok({ vagas: [], checkins_pendentes: [] })
          : recusa(500),
    );
    for (const endereco of [destino, "/painel"]) {
      expect(await carregarPainel(argumentos(endereco))).toMatchObject({ estado: "ok", casa: { id: CASA_NOVA, nome: "Bar Sintético" } });
    }
  });
});
