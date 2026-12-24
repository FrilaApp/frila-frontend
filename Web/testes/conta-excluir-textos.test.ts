/** As frases que dizem o que a exclusão apaga, o que fica e quando. São as mesmas do iPhone e do Android. */
import { expect, it } from "vitest";

import { textos } from "../app/textos/pt-BR";

const t = textos.contaDados.excluir;

it("diz o que sai, o que fica e o prazo de cada cópia", () => {
  const tudo = [t.anonimizacao, t.turnos, t.prazo].join(" ");
  expect(tudo).not.toMatch(/backup|até 15 dias|anonimizad/i);
  expect(t.prazo).toContain("armazenamento externo em 14 dias");
  expect(t.anonimizacao).toContain("veja a seção 6 da Política de Privacidade");
  expect(t.turnos).toContain("sem contar como falta");
});

it("o único administrador lê o que fazer, igual no envio direto e na volta da Apple", () => {
  expect(t.erros.administrador_unico).toMatch(/Torne outra pessoa administradora ou retire os outros membros.*suporte@frilabr\.com/);
  expect(t.voltaDaApple.administrador_unico).toBe(t.erros.administrador_unico);
});
