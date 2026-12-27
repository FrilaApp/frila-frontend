/**
 * O que as páginas públicas podem mostrar, pelas condições de exibição do marketing
 * (orquestracao/retornos/WEB-textos-publicos.md): texto de recurso só aparece com o recurso ligado na web.
 */
import type { LeituraDaConfiguracao } from "./configuracao";

export type CondicoesPublicas = {
  /** chamada_direta e busca_profissionais ligados para a plataforma web. */
  chamadaDireta: boolean;
  /** Equipe de confiança (paridade 3.9): ainda não existe na web. */
  equipe: false;
  /** O `url_da_loja` da linha "ios" da configuração; sem ela, o botão não aparece (nada fixo no código). */
  linkDaAppStore: string | null;
  /** A página de denúncia sem conta está ligada (`DENUNCIA_SEM_CONTA`): sem ela, o rodapé não leva a um 404. */
  denunciaSemConta: boolean;
};

export function condicoesPublicas(leitura: LeituraDaConfiguracao, linkDaAppStore: string | null = null, denunciaSemConta = false): CondicoesPublicas {
  const recursos = leitura.estado === "ok" ? leitura.configuracao.recursos : undefined;
  return {
    chamadaDireta: recursos?.chamada_direta === true && recursos.busca_profissionais === true,
    equipe: false,
    denunciaSemConta,
    linkDaAppStore: linkDaAppStore && /^https:\/\/apps\.apple\.com\//.test(linkDaAppStore) ? linkDaAppStore : null,
  };
}
