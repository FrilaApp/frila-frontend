/** A recarga que o React Router faz quando um pedaço some leva ao destino, uma vez, sem laço. Dados sintéticos. */
import { describe, expect, it } from "vitest";

import { destinoDaRecarga, semBase } from "../app/pwa/pedaco-sumido";

const AGORA = 1_000_000;
const guardado = (mudancas: object = {}) => JSON.stringify({ de: "/denunciar", para: "/bloqueados", quando: AGORA - 500, ...mudancas });
const decidir = (g: string | null, ida: string | null = null, aqui = "/denunciar", tipo: string | undefined = "reload") => destinoDaRecarga(g, ida, aqui, tipo, AGORA);

describe("ir ao destino depois da recarga", () => {
  it("recarregou no meio de uma troca de tela: vai ao destino", () => {
    expect(decidir(guardado())).toBe("/bloqueados");
  });

  it.each([
    ["abriu a tela, sem recarregar", guardado(), null, "/denunciar", "navigate"],
    ["está em outra tela", guardado(), null, "/vagas", "reload"],
    ["o destino é a própria tela", guardado({ para: "/denunciar" }), null, "/denunciar", "reload"],
    ["o que estava guardado é velho", guardado({ quando: AGORA - 31_000 }), null, "/denunciar", "reload"],
    ["já foi a esse destino agora há pouco: sem laço", guardado(), JSON.stringify({ para: "/bloqueados", quando: AGORA - 2_000 }), "/denunciar", "reload"],
    ["nada guardado", null, null, "/denunciar", "reload"],
    ["guardado que não é o formato", "não é json", null, "/denunciar", "reload"],
  ])("%s: fica onde está", (_caso, g, ida, aqui, tipo) => {
    expect(decidir(g, ida, aqui, tipo)).toBeNull();
  });

  it("tira a base do app do caminho, e só ela", () => {
    expect(semBase("/app/bloqueados")).toBe("/bloqueados");
    expect(semBase("/app")).toBe("/");
    expect(semBase("/apple")).toBe("/apple");
    expect(semBase("/bloqueados")).toBe("/bloqueados");
  });
});
