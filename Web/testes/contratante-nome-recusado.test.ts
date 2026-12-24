/** O servidor recusa estes textos com a mesma resposta para contato e para termo proibido: a frase cobre os dois. */
import { expect, it } from "vitest";

import { textos } from "../app/textos/pt-BR";

it.each([
  ["publicar vaga", textos.contratante.publicar.erros.responsavelRecusado],
  ["chamar profissional", textos.contratanteBusca.chamada.erros.responsavel],
  ["texto do perfil do profissional", textos.profissional.perfil.resultado.campo_recusado],
])("%s", (_tela, frase) => {
  for (const motivo of ["telefone", "e-mail", "link", "@", "Pix", "termos que não podem ser publicados"]) expect(frase).toContain(motivo);
});
