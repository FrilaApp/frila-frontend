/**
 * Os profissionais que já trabalharam na casa, uma linha por pessoa. O servidor do Frila não tem essa conta pronta:
 * a web soma os turnos da casa (`meus_turnos` com `estabelecimento_id` e sem período devolve o histórico inteiro) e
 * cruza com `equipe_de_confianca` e `listar_bloqueios`. Nada de contato nem de texto livre sai daqui.
 */
import { formatarPeriodo } from "../profissional/formato";
import { emAndamento, type TurnoDaCasa } from "./turno/turnos";

/** O nome que o servidor dá a quem encerrou a conta (RF25). É o único sinal de conta encerrada no contrato. */
export const NOME_DE_CONTA_ENCERRADA = "Conta encerrada";

export type ProfissionalDaCasa = {
  id: string;
  nome: string;
  /** As do perfil e as que a pessoa já fez nesta casa, sem repetir. */
  funcoes: string[];
  cumpridos: number;
  /** O turno cumprido mais recente. `em` é o instante, só para ordenar. */
  ultimo: { em: string; dia: string; funcao: string } | null;
  faltas: number;
  /** A resposta mais recente da casa a "Chamaria de novo?", e a soma de todas. */
  chamaria: { resposta: boolean; positivas: number; total: number } | null;
  /** O período do turno que está acontecendo agora. */
  emAndamento: string | null;
  /** Os confirmados que ainda não começaram. */
  proximos: { total: number; periodo: string } | null;
  /** `null`: a equipe não carregou, e a tela não afirma nem que sim nem que não. */
  naEquipe: boolean | null;
  temPerfil: boolean;
};

const diaCompleto = new Intl.DateTimeFormat("pt-BR", { timeZone: "America/Sao_Paulo", day: "2-digit", month: "2-digit", year: "numeric" });
const instante = (texto: string) => Date.parse(texto);

/**
 * Entra quem tem turno de pé (confirmado ou cumprido) ou falta. Quem só teve turno cancelado sem falta não trabalhou
 * aqui e fica de fora. `equipe` ou `bloqueados` nulos: a leitura falhou; sem os bloqueios, ninguém ganha link.
 */
export function somarPorProfissional(
  turnos: TurnoDaCasa[],
  equipe: ReadonlySet<string> | null,
  bloqueados: ReadonlySet<string> | null,
  agora: Date,
): ProfissionalDaCasa[] {
  const porPessoa = new Map<string, TurnoDaCasa[]>();
  for (const turno of turnos) {
    // O contrato diz que a outra parte vem sempre; se um dia faltar, o turno não derruba a tela.
    const id = (turno.contraparte as TurnoDaCasa["contraparte"] | null)?.id;
    if (!id) continue;
    const dela = porPessoa.get(id);
    if (dela) dela.push(turno);
    else porPessoa.set(id, [turno]);
  }

  const linhas: ProfissionalDaCasa[] = [];
  for (const [id, dela] of porPessoa) {
    const faltas = dela.filter((turno) => turno.cancelamento?.falta === true).length;
    const dePe = dela.filter((turno) => turno.estado !== "cancelada");
    if (dePe.length === 0 && faltas === 0) continue;

    const cumpridos = dela.filter((turno) => turno.estado === "cumprida").sort((a, b) => instante(b.vaga.inicio_em) - instante(a.vaga.inicio_em));
    const proximos = dela
      .filter((turno) => turno.estado === "confirmada" && instante(turno.vaga.inicio_em) > agora.getTime())
      .sort((a, b) => instante(a.vaga.inicio_em) - instante(b.vaga.inicio_em));
    const respostas = dela.flatMap((turno) => (turno.avaliacao ? [turno.avaliacao] : [])).sort((a, b) => instante(b.criada_em) - instante(a.criada_em));

    const pessoa = (dela[0] as TurnoDaCasa).contraparte;
    const [ultimo] = cumpridos;
    const [proximo] = proximos;
    const agoraMesmo = dela.find((turno) => emAndamento(turno, agora));
    const [resposta] = respostas;
    linhas.push({
      id,
      nome: pessoa.nome,
      funcoes: [...new Set([...(pessoa.funcoes ?? []), ...dePe.map((turno) => turno.vaga.funcao)])].sort((a, b) => a.localeCompare(b, "pt-BR")),
      cumpridos: cumpridos.length,
      ultimo: ultimo ? { em: ultimo.vaga.inicio_em, dia: diaCompleto.format(new Date(ultimo.vaga.inicio_em)), funcao: ultimo.vaga.funcao } : null,
      faltas,
      chamaria: resposta ? { resposta: resposta.resposta, positivas: respostas.filter((r) => r.resposta).length, total: respostas.length } : null,
      emAndamento: agoraMesmo ? formatarPeriodo(agoraMesmo.vaga.inicio_em, agoraMesmo.vaga.fim_em) : null,
      proximos: proximo ? { total: proximos.length, periodo: formatarPeriodo(proximo.vaga.inicio_em, proximo.vaga.fim_em) } : null,
      naEquipe: equipe ? equipe.has(id) : null,
      temPerfil: bloqueados !== null && !bloqueados.has(id) && pessoa.nome !== NOME_DE_CONTA_ENCERRADA,
    });
  }
  return linhas;
}
