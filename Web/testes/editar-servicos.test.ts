/**
 * Mudar um serviço sem apagar o resto: a lista que vai ao servidor sai da leitura de agora, só o serviço editado muda, e o
 * que a web não mostra segue junto. Dados sintéticos.
 */
import { describe, expect, it } from "vitest";

import { impedimento, impressao, lerCampos, montarLista, montarServico, paraEnviar, type ServicoSalvo } from "../app/servidor/profissional/editar-servicos";

const garcom: ServicoSalvo = {
  funcao: { id: "0a1b2c3d-0000-4000-8000-00000000f001", nome: "Garçom", categoria: "Salão" },
  unidade: "diaria",
  valor_centavos: 15000,
  valor_max_centavos: 20000,
  horas_incluidas: 8,
  inclui: "Uniforme próprio",
  leva_material: "sim",
  especialidades: [
    { id: "0a1b2c3d-0000-4000-8000-00000000e002", funcao_id: "0a1b2c3d-0000-4000-8000-00000000f001", nome: "Eventos", ativo: true },
    { id: "0a1b2c3d-0000-4000-8000-00000000e001", funcao_id: "0a1b2c3d-0000-4000-8000-00000000f001", nome: "Bandeja", ativo: true },
  ],
} as ServicoSalvo;
const buffet = {
  funcao: { id: "0a1b2c3d-0000-4000-8000-00000000f002", nome: "Buffet", categoria: "Cozinha" },
  unidade: "pacote",
  valor_centavos: 90000,
  descricao_pacote: "Buffet para 50 pessoas",
  especialidades: [],
} as unknown as ServicoSalvo;
const ID_G = garcom.funcao.id;
const ID_B = buffet.funcao.id;
const campos = (valores: Record<string, string>) => {
  const formulario = new FormData();
  for (const [nome, valor] of Object.entries(valores)) formulario.set(nome, valor);
  return lerCampos(formulario);
};

describe("o que vai ao servidor", () => {
  it("o serviço salvo vai inteiro, com o que a web não mostra", () => {
    expect(paraEnviar(garcom)).toEqual({
      funcao_id: ID_G,
      unidade: "diaria",
      valor_centavos: 15000,
      valor_max_centavos: 20000,
      horas_incluidas: 8,
      inclui: "Uniforme próprio",
      leva_material: "sim",
      especialidade_ids: ["0a1b2c3d-0000-4000-8000-00000000e001", "0a1b2c3d-0000-4000-8000-00000000e002"],
    });
  });

  it("editar um: muda só ele, e os outros vão como estão gravados", () => {
    const feito = montarServico(ID_G, campos({ unidade: "diaria", valor: "180", valor_max: "200", horas: "6" }), garcom);
    expect(feito).toEqual({ ok: true, servico: { ...paraEnviar(garcom), valor_centavos: 18000, horas_incluidas: 6 } });
    if (!feito.ok) return;
    expect(montarLista([garcom, buffet], ID_G, feito.servico)).toEqual([feito.servico, paraEnviar(buffet)]);
  });

  it("serviço novo entra no fim; remover tira só o escolhido", () => {
    const novo = { funcao_id: ID_B, unidade: "a_combinar" as const };
    expect(montarLista([garcom], ID_B, novo)).toEqual([paraEnviar(garcom), novo]);
    expect(montarLista([garcom, buffet], ID_B, null)).toEqual([paraEnviar(garcom)]);
    expect(montarLista([garcom], ID_G, null)).toEqual([]);
  });

  it("trocar a unidade leva só o que vale para a nova, sem perder o que vale para todas", () => {
    const feito = montarServico(ID_G, campos({ unidade: "hora", valor: "25", valor_max: "", minimo_horas: "4", horas: "8" }), garcom);
    expect(feito).toEqual({ ok: true, servico: { funcao_id: ID_G, unidade: "hora", valor_centavos: 2500, minimo_horas: 4, inclui: "Uniforme próprio", leva_material: "sim", especialidade_ids: paraEnviar(garcom).especialidade_ids } });
  });

  it("a combinar não leva valor", () => {
    expect(montarServico(ID_B, campos({ unidade: "a_combinar", valor: "200" }))).toEqual({ ok: true, servico: { funcao_id: ID_B, unidade: "a_combinar" } });
  });

  it.each<[string, Record<string, string>, string]>([
    ["sem valor", { unidade: "hora", valor: "" }, "valor"],
    ["valor fora do contrato", { unidade: "hora", valor: "5" }, "valor"],
    ["máximo menor que o valor", { unidade: "hora", valor: "50", valor_max: "40" }, "valor_max"],
    ["diária sem horas", { unidade: "diaria", valor: "150", horas: "" }, "horas"],
    ["mínimo de horas fora da faixa", { unidade: "hora", valor: "50", minimo_horas: "13" }, "minimo_horas"],
    ["duração fora da faixa", { unidade: "evento", valor: "500", duracao: "25" }, "duracao"],
    ["pessoas do evento torto", { unidade: "evento", valor: "500", ate_pessoas: "x" }, "ate_pessoas"],
    ["por pessoa sem mínimo", { unidade: "por_pessoa", valor: "50" }, "pessoas"],
    ["pacote sem descrição", { unidade: "pacote", valor: "500", pacote: "  " }, "pacote"],
    ["unidade que não existe", { unidade: "semana", valor: "50" }, "unidade"],
  ])("%s: não monta, e diz o campo", (_caso, valores, campo) => {
    expect(montarServico(ID_G, campos(valores))).toEqual({ ok: false, campo });
  });
});

describe("quando a web não consegue preservar", () => {
  it("serviços comuns: nada impede", () => expect(impedimento([garcom, buffet])).toBeNull());

  it.each<[string, Partial<ServicoSalvo> & Record<string, unknown>, string]>([
    ["um campo que a web não conhece", { campo_novo: 1 }, "desconhecido"],
    ["uma unidade que a web não conhece", { unidade: "semana" as never }, "desconhecido"],
    ["um campo que não é da unidade dele", { duracao_tipica_h: 3 }, "desconhecido"],
    ["um pacote sem a descrição, que pode estar em análise", { unidade: "pacote", horas_incluidas: undefined, descricao_pacote: undefined }, "pacote_sem_descricao"],
  ])("com %s: diz de quem é e por quê", (_caso, mudanca, motivo) => {
    const torto = JSON.parse(JSON.stringify({ ...garcom, ...mudanca })) as ServicoSalvo;
    expect(impedimento([buffet, torto])).toEqual({ funcao: "Garçom", motivo });
  });
});

describe("saber se mudou em outro aparelho", () => {
  it("a mesma leitura dá a mesma marca, na ordem que vier", async () => {
    const invertido = { ...garcom, especialidades: [...(garcom.especialidades ?? [])].reverse() };
    expect(await impressao(invertido)).toBe(await impressao(garcom));
  });

  it("qualquer mudança no serviço muda a marca, também no que a web não mostra", async () => {
    const antes = await impressao(garcom);
    for (const mudanca of [{ valor_centavos: 15001 }, { inclui: "Outro" }, { especialidades: [] }, { leva_material: "nao" as const }]) {
      expect(await impressao({ ...garcom, ...mudanca }), JSON.stringify(mudanca)).not.toBe(antes);
    }
    expect(await impressao(undefined)).toBe("novo");
  });
});
