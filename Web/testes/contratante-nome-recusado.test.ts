/** O servidor recusa estes textos com a mesma frase única do Jurídico ("publicado" ou "enviado"). */
import { expect, it } from "vitest";

import { contratanteTurno } from "../app/textos/contratante-turno";
import { profissionalCadastro } from "../app/textos/profissional-cadastro";
import { profissionalTurno } from "../app/textos/profissional-turno";
import { contratanteBusca } from "../app/textos/contratante-busca";
import { textos } from "../app/textos/pt-BR";
import { TEXTO_RECUSADO_ENVIAR, TEXTO_RECUSADO_PUBLICAR } from "../app/textos/texto-recusado";

it.each([
  ["publicar vaga (responsável)", textos.contratante.publicar.erros.responsavelRecusado, TEXTO_RECUSADO_PUBLICAR],
  ["publicar vaga (traje)", textos.contratante.publicar.erros.traje, TEXTO_RECUSADO_PUBLICAR],
  ["publicar vaga (observações)", textos.contratante.publicar.erros.observacoes, TEXTO_RECUSADO_PUBLICAR],
  ["chamar profissional (responsável)", contratanteBusca.chamada.erros.responsavel, TEXTO_RECUSADO_PUBLICAR],
  ["serviços do profissional (pacote)", profissionalCadastro.erros.servico.pacoteRecusado, TEXTO_RECUSADO_PUBLICAR],
  ["texto do perfil do profissional", textos.profissional.perfil.resultado.campo_recusado, TEXTO_RECUSADO_PUBLICAR],
  ["chamar profissional (recado)", contratanteBusca.chamada.erros.recado, TEXTO_RECUSADO_ENVIAR],
  ["cancelar vaga (motivo)", textos.contratante.acoes.erros.motivo_recusado, TEXTO_RECUSADO_ENVIAR],
  ["cancelar turno da casa (motivo)", contratanteTurno.cancelar.resultado.motivo_recusado, TEXTO_RECUSADO_ENVIAR],
  ["desistir do turno (motivo)", profissionalTurno.resultado.motivo_recusado, TEXTO_RECUSADO_ENVIAR],
])("%s", (_tela, frase, esperado) => {
  expect(frase).toBe(esperado);
  for (const termo of ["telefone", "e-mail", "link", "Pix", "suporte@frilabr.com"]) expect(frase).toContain(termo);
});
