/**
 * As perguntas dos dois motivos com prazo em lei, atrás de `recursos.denuncia_urgente` (0.2.139). Ausente, falso ou sem
 * leitura no prazo, a tela de denúncia é a de sempre. As opções de "O que você está denunciando?" são só as que existem
 * no caminho por onde a pessoa chegou.
 */
import type { Api } from "./api";
import { lerConfiguracaoDoApp } from "./configuracao";
import { type Conteudo, CONTEUDOS, ehUuid } from "./profissional/moderacao";
import { listarMeusTurnos } from "./profissional/turnos";

export type PerguntasDaUrgente = { opcoes: Conteudo[]; vaga: string | null; chamada: string | null };

/** A tela traz os telefones de emergência: não espera a configuração além disto. */
const PRAZO_MS = 2000;

/** Uma leitura que não volta vale como recurso desligado: a corrida não depende de o pedido respeitar o cancelamento. */
function noPrazo<Valor>(leitura: Promise<Valor>, seNaoVier: Valor): Promise<Valor> {
  return Promise.race([leitura, new Promise<Valor>((seguir) => setTimeout(() => seguir(seNaoVier), PRAZO_MS))]);
}

const ligada = (api: Api | null): Promise<boolean> =>
  noPrazo(
    lerConfiguracaoDoApp(api, { prazoMs: PRAZO_MS }).then((leitura) => leitura.estado === "ok" && leitura.configuracao.recursos?.denuncia_urgente === true),
    false,
  );

const opcoes = (...existem: (Conteudo | false)[]): Conteudo[] => CONTEUDOS.filter((conteudo) => existem.includes(conteudo));

/** A casa denunciada: a vaga vem do endereço ou do turno; o recado, só de quem veio da chamada. */
export async function perguntasSobreACasa(api: Api | null, endereco: URL, { turno, vaga }: { turno: string | null; vaga: string | null }): Promise<PerguntasDaUrgente | null> {
  if (!(await ligada(api))) return null;
  const chamada = endereco.searchParams.get("chamada") ?? "";
  let daVaga = vaga;
  if (!daVaga && turno) {
    daVaga = await noPrazo(
      listarMeusTurnos(api).then((leitura) => (leitura.estado === "ok" ? (leitura.turnos.find(({ id }) => id === turno)?.vaga.id ?? null) : null)),
      null,
    );
  }
  const comChamada = ehUuid(chamada) ? chamada : null;
  return { opcoes: opcoes("foto_perfil", daVaga !== null && "texto_vaga", comChamada !== null && "recado_chamada", "nome", "nenhum"), vaga: daVaga, chamada: comChamada };
}

/** O profissional denunciado: o que é do perfil. O texto de quem desistiu de um turno não aparece em tela nenhuma daqui. */
export async function perguntasSobreOProfissional(api: Api | null): Promise<PerguntasDaUrgente | null> {
  if (!(await ligada(api))) return null;
  return { opcoes: opcoes("foto_perfil", "texto_perfil", "nome", "nenhum"), vaga: null, chamada: null };
}
