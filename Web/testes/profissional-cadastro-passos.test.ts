import { RouterContextProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import { action, loader } from "../app/rotas/profissional/cadastro";
import { type Valores, VAZIO } from "../app/servidor/profissional/cadastro";
import { profissionalCadastro } from "../app/textos/profissional-cadastro";
import { argumentos, ok, recusa, redirecionamento } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const t = profissionalCadastro.erros;
const GARCOM = "365ace5a-c202-4969-ad70-7f3f4dfa57a3";
const COZINHEIRO = "365ace5a-c202-4969-ad70-7f3f4dfa57a4";
const FORA_DO_CATALOGO = "365ace5a-c202-4969-ad70-7f3f4dfa57ff";
// Centro de Taguatinga (RA III) na tabela da web: é o ponto base de quem escolhe a região 3.
const CENTRO_DE_TAGUATINGA = { latitude: -15.833333, longitude: -48.056944 };

type Respostas = { conta?: unknown; perfil?: unknown; criar?: unknown; regioes?: unknown; detalhado?: unknown; servicos?: unknown };

function servidor({ conta = ok({ nome: "Pessoa Sintética", perfil: "profissional" }), perfil = recusa(404, "nao_encontrado"), criar = ok({ id: "p1" }), regioes = ok({ id: "p1" }), detalhado = recusa(500), servicos = ok({ id: "p1" }) }: Respostas = {}) {
  api.GET.mockImplementation(async (caminho: string) => {
    if (caminho === "/funcao") return ok([{ id: GARCOM, nome: "Garçom", categoria: "Salão" }, { id: COZINHEIRO, nome: "Cozinheiro", categoria: "Cozinha" }]);
    // A 98 (de mentira) existe no catálogo, mas a tabela de centros ainda não a tem: não serve de ponto base.
    if (caminho === "/regiao_administrativa") return ok([{ id: 1, numero: "I", nome: "Plano Piloto" }, { id: 3, numero: "III", nome: "Taguatinga" }, { id: 98, numero: "XCVIII", nome: "Região Futura" }]);
    if (caminho === "/rpc/minha_conta") return conta;
    if (caminho === "/rpc/meu_perfil_profissional") return perfil;
    if (caminho === "/rpc/meu_perfil_detalhado") return detalhado;
    return recusa(500);
  });
  api.POST.mockImplementation(async (caminho: string) => (caminho === "/rpc/criar_perfil_profissional" ? criar : caminho === "/rpc/definir_regioes_atendidas" ? regioes : caminho === "/rpc/definir_servicos" ? servicos : recusa(500)));
}

/** Formulário com campo repetido (funções e regiões são caixas de marcar). */
function envio(pares: Array<[string, string]>) {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "sintetico", usuarioId: "u1", email: "pro@example.com", visitante: null });
  const request = new Request("https://frilabr.com/app/perfil/cadastro", { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(pares) });
  return { request, context, params: {}, url: new URL(request.url), matches: [] } as never;
}

const corpos = () => api.POST.mock.calls.map(([caminho, opcoes]) => [caminho, (opcoes as { body: unknown }).body]);
const comValores = (mudancas: Partial<Valores>): Valores => ({ ...VAZIO, ...mudancas });
// O último passo (serviços e preço) é o que cria o perfil; aqui, sem serviço oferecido.
const COMPLETO: Array<[string, string]> = [["passo", "servicos"], ["ir", "avancar"], ["funcoes", GARCOM], ["funcoes", COZINHEIRO], ["ponto_regiao", "3"], ["regioes", "1"], ["regioes", "3"]];

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

describe("cadastro do profissional: loader", () => {
  it("traz as funções por categoria e as regiões, dizendo quais servem de ponto base, sem nenhuma coordenada", async () => {
    servidor();
    const dados = await loader(argumentos("/perfil/cadastro"));
    expect(dados).toEqual({
      situacao: "pode_criar",
      funcoes: [
        { categoria: "Cozinha", funcoes: [{ id: COZINHEIRO, nome: "Cozinheiro" }] },
        { categoria: "Salão", funcoes: [{ id: GARCOM, nome: "Garçom" }] },
      ],
      regioes: [{ id: 1, nome: "Plano Piloto", comCentro: true }, { id: 3, nome: "Taguatinga", comCentro: true }, { id: 98, nome: "Região Futura", comCentro: false }],
    });
    expect(JSON.stringify(dados)).not.toMatch(/-1[56]\.\d|-4[78]\.\d|latitude|longitude/);
  });

  it("quem já tem perfil e a conta de contratante veem o aviso, e não o formulário", async () => {
    servidor({ perfil: ok({ id: "p1" }) });
    expect((await loader(argumentos("/perfil/cadastro"))).situacao).toBe("ja_tem_perfil");
    servidor({ conta: ok({ nome: "Casa Sintética", perfil: "contratante" }) });
    expect((await loader(argumentos("/perfil/cadastro"))).situacao).toBe("perfil_incompativel");
  });

  it("sem sessão vai entrar; sem conta no produto vai criar a conta", async () => {
    await expect(loader(argumentos("/perfil/cadastro", undefined, false))).rejects.toHaveProperty("status", 302);
    servidor({ perfil: recusa(401) });
    expect(await redirecionamento(loader(argumentos("/perfil/cadastro")))).toBe("/entrar");
    servidor({ conta: recusa(404, "nao_encontrado") });
    expect(await redirecionamento(loader(argumentos("/perfil/cadastro")))).toBe("/cadastro");
  });

  it("leitura que falha (perfil ou listas) não vira formulário em branco", async () => {
    servidor({ perfil: recusa(500) });
    expect((await loader(argumentos("/perfil/cadastro"))).situacao).toBe("indisponivel");
    api.GET.mockImplementation(async (caminho: string) => (caminho === "/rpc/meu_perfil_profissional" ? recusa(404) : recusa(500)));
    expect(await loader(argumentos("/perfil/cadastro"))).toEqual({ situacao: "indisponivel", funcoes: [], regioes: [] });
  });
});

describe("cadastro do profissional: passo das funções", () => {
  it("sem função marcada, fica no passo e avisa; nada é enviado", async () => {
    servidor();
    expect(await action(envio([["passo", "funcoes"], ["ir", "avancar"]]))).toEqual({
      passo: "funcoes",
      erro: t.semFuncao,
      valores: VAZIO,
    });
    expect((await action(envio([["passo", "funcoes"], ["ir", "avancar"], ["funcoes", FORA_DO_CATALOGO]]))).erro).toBe(t.semFuncao);
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("com função do catálogo, vai ao ponto base levando só as funções que existem, sem repetir", async () => {
    servidor();
    const retorno = await action(envio([["passo", "funcoes"], ["ir", "avancar"], ["funcoes", GARCOM], ["funcoes", GARCOM], ["funcoes", FORA_DO_CATALOGO]]));
    expect(retorno).toEqual({ passo: "ponto", erro: null, valores: comValores({ funcoes: [GARCOM] }) });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("catálogo fora do ar: avisa para recarregar, sem avançar", async () => {
    api.GET.mockImplementation(async () => recusa(500));
    expect(await action(envio([["passo", "funcoes"], ["ir", "avancar"], ["funcoes", GARCOM]]))).toMatchObject({ passo: "funcoes", erro: t.catalogo });
  });
});

describe("cadastro do profissional: passo do ponto base", () => {
  const noPonto = (regiao: string): Array<[string, string]> => [["passo", "ponto"], ["ir", "avancar"], ["funcoes", GARCOM], ["ponto_regiao", regiao]];

  it("sem região, região fora do catálogo ou sem centro conhecido: fica no passo e avisa", async () => {
    servidor();
    for (const regiao of ["", "abc", "99", "98", "3.5", "-3"]) {
      expect(await action(envio(noPonto(regiao))), regiao).toMatchObject({ passo: "ponto", erro: t.semPontoBase });
    }
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("com a região escolhida, vai aos horários, ainda sem enviar nada", async () => {
    servidor();
    expect(await action(envio(noPonto("3")))).toEqual({ passo: "horarios", erro: null, valores: comValores({ funcoes: [GARCOM], ponto_regiao: "3" }) });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("voltar leva ao passo anterior com tudo o que foi marcado, sem conferir nem chamar o servidor", async () => {
    servidor();
    expect(await action(envio([["passo", "ponto"], ["ir", "voltar"], ["funcoes", GARCOM], ["ponto_regiao", "abc"]]))).toEqual({
      passo: "funcoes",
      erro: null,
      valores: comValores({ funcoes: [GARCOM], ponto_regiao: "abc" }),
    });
    expect((await action(envio([...COMPLETO.filter(([campo]) => campo !== "ir"), ["ir", "voltar"]]))).passo).toBe("regioes");
    expect((await action(envio([["passo", "regioes"], ["ir", "voltar"]]))).passo).toBe("horarios");
    expect((await action(envio([["passo", "horarios"], ["ir", "voltar"]]))).passo).toBe("ponto");
    expect(api.GET).not.toHaveBeenCalled();
    expect(api.POST).not.toHaveBeenCalled();
  });
});

describe("cadastro do profissional: passo das regiões e a criação", () => {
  it("no passo das regiões, continuar confere a lista e vai aos serviços, sem enviar nada", async () => {
    servidor();
    const nasRegioes: Array<[string, string]> = [["passo", "regioes"], ["ir", "avancar"], ["funcoes", GARCOM], ["ponto_regiao", "3"], ["regioes", "1"]];
    expect(await action(envio(nasRegioes))).toEqual({ passo: "servicos", erro: null, valores: comValores({ funcoes: [GARCOM], ponto_regiao: "3", regioes: ["1"] }) });
    expect(await action(envio([...nasRegioes, ["regioes", "99"]]))).toMatchObject({ passo: "regioes", erro: t.regioes });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("cria o perfil com as funções, o centro da região como ponto base e a grade vazia; depois grava as regiões e vai às vagas", async () => {
    servidor();
    expect(await redirecionamento(action(envio(COMPLETO)))).toBe("/vagas");
    expect(corpos()).toEqual([
      ["/rpc/criar_perfil_profissional", { funcoes: [GARCOM, COZINHEIRO], ponto_base: CENTRO_DE_TAGUATINGA, disponibilidades: [] }],
      ["/rpc/definir_regioes_atendidas", { regioes: [1, 3], atende_todo_df: false }],
    ]);
  });

  it("\"todo o DF\" manda a lista vazia; sem nada marcado, o perfil é criado do mesmo jeito (como no app)", async () => {
    servidor();
    await redirecionamento(action(envio([...COMPLETO, ["atende_todo_df", "sim"]])));
    expect(corpos()[1]).toEqual(["/rpc/definir_regioes_atendidas", { regioes: [], atende_todo_df: true }]);
    api.POST.mockClear();
    expect(await redirecionamento(action(envio(COMPLETO.filter(([campo]) => campo !== "regioes"))))).toBe("/vagas");
    expect(corpos()[1]).toEqual(["/rpc/definir_regioes_atendidas", { regioes: [], atende_todo_df: false }]);
  });

  it("região atendida fora do catálogo não chega ao servidor", async () => {
    servidor();
    expect(await action(envio([...COMPLETO, ["regioes", "99"]]))).toMatchObject({ passo: "regioes", erro: t.regioes });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("no envio final, o que veio dos passos anteriores é conferido de novo: volta ao passo com o problema", async () => {
    servidor();
    expect(await action(envio(COMPLETO.filter(([campo]) => campo !== "funcoes")))).toMatchObject({ passo: "funcoes", erro: t.semFuncao });
    expect(await action(envio(COMPLETO.map(([campo, valor]) => [campo, campo === "ponto_regiao" ? "98" : valor])))).toMatchObject({ passo: "ponto", erro: t.semPontoBase });
    expect(api.POST).not.toHaveBeenCalled();
  });
});

describe("cadastro do profissional: recusas do contrato viram texto do Frila", () => {
  const com = async (respostas: Respostas) => {
    servidor(respostas);
    api.POST.mockClear();
    return action(envio(COMPLETO));
  };

  it("recusas ao criar o perfil", async () => {
    expect(await com({ criar: recusa(422, "perfil_incompativel") })).toMatchObject({ passo: "servicos", erro: t.perfil_incompativel });
    expect(await com({ criar: recusa(403, "sem_permissao", "conta_suspensa") })).toMatchObject({ passo: "servicos", erro: t.conta_suspensa });
    expect(await com({ criar: recusa(422, "campo_invalido", "funcoes") })).toMatchObject({ passo: "funcoes", erro: t.funcoes });
    expect(await com({ criar: recusa(422, "campo_obrigatorio", "funcoes") })).toMatchObject({ passo: "funcoes", erro: t.funcoes });
    expect(await com({ criar: recusa(422, "campo_invalido", "ponto_base") })).toMatchObject({ passo: "ponto", erro: t.pontoBase });
    const caiu = await com({ criar: recusa(500) });
    expect(caiu).toMatchObject({ passo: "servicos", erro: t.indisponivel });
    expect(caiu.valores).toEqual(comValores({ funcoes: [GARCOM, COZINHEIRO], ponto_regiao: "3", regioes: ["1", "3"] }));
    // Perfil não criado: as regiões nem são tentadas.
    expect(api.POST).toHaveBeenCalledTimes(1);
    servidor({ criar: recusa(401) });
    expect(await redirecionamento(action(envio(COMPLETO)))).toBe("/entrar");
  });

  it("recusas ao gravar as regiões: o perfil já existe, e a tela diz isso", async () => {
    expect(await com({ regioes: recusa(422, "campo_invalido", "regioes") })).toMatchObject({ passo: "servicos", erro: t.regioesNaoSalvas });
    expect(await com({ regioes: recusa(500) })).toMatchObject({ passo: "servicos", erro: t.regioesNaoSalvas });
    expect(await com({ regioes: recusa(403, "sem_permissao", "conta_suspensa") })).toMatchObject({ passo: "servicos", erro: t.regioesNaoSalvas });
    servidor({ regioes: recusa(401) });
    expect(await redirecionamento(action(envio(COMPLETO)))).toBe("/entrar");
  });

  it("regiões desligadas no servidor (recurso_desligado): o perfil foi criado, e a pessoa segue para as vagas", async () => {
    servidor({ regioes: recusa(403, "sem_permissao", "recurso_desligado") });
    expect(await redirecionamento(action(envio(COMPLETO)))).toBe("/vagas");
  });

  it("o servidor cair no meio (exceção de rede) não derruba a tela", async () => {
    servidor();
    api.POST.mockRejectedValue(new Error("rede"));
    expect(await action(envio(COMPLETO))).toMatchObject({ passo: "servicos", erro: t.indisponivel });
  });
});

describe("cadastro do profissional: o perfil já existe no envio final", () => {
  const COM_SERVICO: Array<[string, string]> = [...COMPLETO, [`unidade:${GARCOM}`, "hora"], [`valor:${GARCOM}`, "30"]];
  const SERVICO = { funcao_id: GARCOM, unidade: "hora", valor_centavos: 3000 };
  const salvo = (mudancas: Record<string, unknown> = {}) =>
    ok({ funcoes: [{ id: COZINHEIRO }, { id: GARCOM }], ponto_base: CENTRO_DE_TAGUATINGA, disponibilidades: [], regioes: [], atende_todo_df: false, servicos: [], ...mudancas });
  const comRegioes = { regioes: [{ id: 3 }, { id: 1 }] };
  const comServico = { servicos: [{ funcao: { id: GARCOM }, unidade: "hora", valor_centavos: 3000, especialidades: [] }] };
  const enviar = async (detalhado: unknown, pares = COM_SERVICO, respostas: Respostas = {}) => {
    servidor({ ...respostas, criar: recusa(409, "perfil_ja_existe"), detalhado });
    api.POST.mockClear();
    return redirecionamento(action(envio(pares)));
  };
  const gravados = () => corpos().slice(1);

  it("reenvio depois de resposta perdida: grava o que o perfil ainda não tem e vai às vagas", async () => {
    expect(await enviar(salvo())).toBe("/vagas");
    expect(gravados()).toEqual([["/rpc/definir_regioes_atendidas", { regioes: [1, 3], atende_todo_df: false }], ["/rpc/definir_servicos", { servicos: [SERVICO] }]]);
    expect(await enviar(salvo(comRegioes))).toBe("/vagas");
    expect(gravados()).toEqual([["/rpc/definir_servicos", { servicos: [SERVICO] }]]);
    expect(await enviar(salvo({ ...comRegioes, ...comServico }))).toBe("/vagas");
    expect(gravados()).toEqual([]);
  });

  it("o que já está salvo e é diferente não é substituído, e a pessoa vê que já tem perfil", async () => {
    const outro = { atende_todo_df: true, servicos: [{ funcao: { id: GARCOM }, unidade: "hora", valor_centavos: 9000 }] };
    expect(await enviar(salvo(outro))).toBe("/perfil/cadastro");
    expect(gravados()).toEqual([]);
    // Só as regiões diferem: os serviços, que faltavam, entram.
    expect(await enviar(salvo({ regioes: [{ id: 1 }] }))).toBe("/perfil/cadastro");
    expect(gravados()).toEqual([["/rpc/definir_servicos", { servicos: [SERVICO] }]]);
    // Sem nada marcado neste envio, o que está salvo continua.
    expect(await enviar(salvo(comRegioes), COMPLETO.filter(([campo]) => campo !== "regioes"))).toBe("/perfil/cadastro");
    expect(gravados()).toEqual([]);
  });

  it("perfil com outras funções, horários ou ponto não é o deste cadastro: nada é gravado", async () => {
    for (const diferente of [{ funcoes: [{ id: GARCOM }] }, { disponibilidades: [{ dia_semana: 5, hora_inicio: "18:00", hora_fim: "02:00" }] }, { ponto_base: { latitude: -15.7942, longitude: -47.8822 } }]) {
      expect(await enviar(salvo(diferente))).toBe("/perfil/cadastro");
      expect(gravados(), JSON.stringify(diferente)).toEqual([]);
    }
  });

  it("sem conseguir ler o que está salvo, nada é gravado e a tela pede para tentar de novo", async () => {
    for (const detalhado of [recusa(500), recusa(404, "nao_encontrado")]) {
      servidor({ criar: recusa(409, "perfil_ja_existe"), detalhado });
      api.POST.mockClear();
      expect(await action(envio(COM_SERVICO))).toMatchObject({ passo: "servicos", erro: t.naoDeuParaConferir });
      expect(gravados()).toEqual([]);
    }
    expect(await enviar(recusa(401))).toBe("/entrar");
  });

  // Duas gravações do mesmo cadastro: entre uma escrita e outra, outra aba grava. A leitura é refeita antes de cada uma.
  it("o que outra aba gravou depois das regiões não é substituído pelos serviços", async () => {
    const deOutra = { ...comRegioes, servicos: [{ funcao: { id: GARCOM }, unidade: "hora", valor_centavos: 9000 }] };
    servidor({ criar: recusa(409, "perfil_ja_existe") });
    const outras = api.GET.getMockImplementation();
    const leituras = [salvo(), salvo(deOutra)];
    api.GET.mockImplementation(async (caminho: string) => (caminho === "/rpc/meu_perfil_detalhado" ? leituras.shift() : outras?.(caminho)));
    expect(await redirecionamento(action(envio(COM_SERVICO)))).toBe("/perfil/cadastro");
    expect(gravados()).toEqual([["/rpc/definir_regioes_atendidas", { regioes: [1, 3], atende_todo_df: false }]]);
    expect(leituras).toEqual([]);
  });

  it("se a segunda leitura falha, os serviços não são gravados", async () => {
    servidor({ criar: recusa(409, "perfil_ja_existe") });
    const outras = api.GET.getMockImplementation();
    const leituras = [salvo(), recusa(500)];
    api.GET.mockImplementation(async (caminho: string) => (caminho === "/rpc/meu_perfil_detalhado" ? leituras.shift() : outras?.(caminho)));
    const retorno = await action(envio(COM_SERVICO));
    // As regiões foram: o aviso diz, e os campos continuam preenchidos.
    expect(retorno).toMatchObject({ passo: "servicos", erro: t.regioesSalvasSemConferir });
    expect(retorno.valores).toEqual(comValores({ funcoes: [GARCOM, COZINHEIRO], ponto_regiao: "3", regioes: ["1", "3"], servicos: { [GARCOM]: { unidade: "hora", valor: "30", horas: "", pessoas: "", pacote: "" } } }));
    expect(gravados().map(([caminho]) => caminho)).toEqual(["/rpc/definir_regioes_atendidas"]);
  });

  it("com as regiões já salvas antes, a segunda leitura que falha não diz que acabou de salvar", async () => {
    servidor({ criar: recusa(409, "perfil_ja_existe") });
    const outras = api.GET.getMockImplementation();
    const leituras = [salvo(comRegioes), recusa(500)];
    api.GET.mockImplementation(async (caminho: string) => (caminho === "/rpc/meu_perfil_detalhado" ? leituras.shift() : outras?.(caminho)));
    expect(await action(envio(COM_SERVICO))).toMatchObject({ erro: t.naoDeuParaConferir });
    expect(gravados()).toEqual([]);
  });

  it("perfil completo desligado no servidor: não há região nem serviço a gravar", async () => {
    expect(await enviar(recusa(403, "sem_permissao", "recurso_desligado"))).toBe("/vagas");
    expect(gravados()).toEqual([]);
  });
});
