/**
 * Só nega o que tem recusa comprovada: um código que a própria operação devolve, abaixo de 500. Todo o resto vira dúvida
 * (`componentes/envio-em-duvida.tsx`): prazo, conexão, 5xx mesmo com código (o intermediário pode responder depois de o
 * banco gravar), código desconhecido, corpo de intermediário e sucesso sem corpo.
 */
import type { Api } from "./api";
import { RECUSAS_DA_GUARDA } from "./recusa-da-guarda";

// Os do catálogo do contrato (`contrato/openapi.yaml`). O teste confere que nenhum dele ficou de fora.
const DO_CONTRATO = `
  NOT_FOUND PGRST301 a_caminho_fora_da_janela administrador_unico avaliacao_indisponivel avaliacao_ja_registrada campo_invalido campo_obrigatorio
  candidatura_indisponivel caso_encerrado caso_ja_assumido caso_mudou caso_nao_esta_com_voce chamada_indisponivel chamada_ja_aberta
  checkin_ja_confirmado checkin_pendente codigo_bloqueado codigo_invalido conta_existente contato_descontinuado contestacao_ja_aberta
  convite_de_outro_email cursor_invalido documento_invalido documento_ja_cadastrado documento_ja_em_uso documento_ja_informado evidencia_incompleta
  fora_da_janela fora_do_raio funcao_nao_marcada horario_invalido indisponivel inelegivel intervalo_maximo_excedido limite_de_chamadas limite_excedido
  menor_de_idade metodo_nao_permitido midia_indisponivel midia_invalida nao_autenticado nao_encontrado perfil_incompativel perfil_ja_existe perfil_mudou
  posicao_ja_preenchida posicao_nao_cancelavel profissional_indisponivel reabertura_antes_da_tolerancia recorrencia_nao_confirmada registro_no_futuro
  republicacao_indisponivel selecao_sem_antecedencia sem_localizacao sem_permissao sem_suspensao_ativa suspensao_decidida_por_voce trabalho_ja_aberto
  vaga_encerrada vaga_oculta verificacao_indisponivel
`;
// Os que o servidor devolve e a tabela do contrato não lista: convites e equipe da casa, área da equipe, e a função que
// o banco não tem (nada chegou a rodar).
const DE_FORA_DA_TABELA = `
  PGRST202 acao_nao_cabe automatico_pendente conta_ativa conta_excluida conta_ja_ativa conteudo_em_denuncia convite_expirado convite_invalido
  convite_ja_aceito falta_exige_medida ja_oculto ja_respondida justificativa_insuficiente motivo_revela nao_oculto previa_mudou sem_medida
  ultimo_administrador vaga_nao_se_oculta
`;
// Os da guarda que roda antes de toda função (`requisicao.conferir_limite`) e não estão no catálogo. Recusados ali, a
// função nem começa; para onde a pessoa vai está em `recusa-da-guarda.ts`.
const RECUSAS = new Set(`${DO_CONTRATO} ${DE_FORA_DA_TABELA} ${RECUSAS_DA_GUARDA.join(" ")}`.trim().split(/\s+/));

export function semConclusao(response: Response, data: unknown, error: unknown): boolean {
  if (response.ok) return data === undefined || data === null;
  const codigo = (error as { code?: unknown } | null | undefined)?.code;
  if (response.status >= 500 || typeof codigo !== "string") return true;
  // PGRST3xx: o token foi recusado antes de a função rodar.
  return !RECUSAS.has(codigo) && !/^PGRST3\d\d$/.test(codigo);
}

type Envio = (...pedido: never[]) => Promise<{ data?: unknown; error?: unknown; response: Response }>;

/**
 * Acompanha os `POST` de uma ação: `api` é o cliente a usar nela, e `comDuvida` marca a resposta quando o último envio
 * ficou sem conclusão. Sem envio nenhum, nunca marca.
 */
export function acompanharEnvio<Cliente extends Pick<Api, "POST"> | null>(api: Cliente) {
  let pendente = false;
  // Só é chamado por quem recebeu o cliente: sem cliente, `api` abaixo é nulo e ninguém envia.
  const original = api?.POST as unknown as Envio;
  const enviar = async (...pedido: never[]) => {
    // Vale já na saída: o `POST` que lança (prazo, conexão) fica sem conclusão.
    pendente = true;
    const resposta = await original(...pedido);
    pendente = semConclusao(resposta.response, resposta.data, resposta.error);
    return resposta;
  };
  return {
    api: (api && { ...api, POST: enviar }) as Cliente,
    semResposta: () => pendente,
    comDuvida: <Resposta extends object>(resposta: Resposta): Resposta & { duvida?: true } => (pendente ? { ...resposta, duvida: true } : resposta),
  };
}
