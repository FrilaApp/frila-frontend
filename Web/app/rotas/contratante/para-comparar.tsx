import { type FormEvent, type RefObject, useEffect, useState } from "react";

import { horarioEmUtc } from "../../servidor/contratante/publicar-vaga";
import { type ValorParaComparar, venceEm } from "../../servidor/contratante/valores-para-comparar";
import { textos } from "../../textos/pt-BR";
import { preencher } from "./comum";

const t = textos.contratante.publicar.paraComparar;

const CAMPOS = ["funcao_id", "inicio", "fim"] as const;
type TurnoEscolhido = Record<(typeof CAMPOS)[number], string>;

/**
 * A função e o horário que estão no formulário, e só eles: o valor digitado não entra aqui. `prefixo` é o da vaga na escala.
 * Ponha `aoMudar` no `onChange` do elemento de `raiz`.
 */
export function useTurnoEscolhido(raiz: RefObject<HTMLElement | null>, valores: TurnoEscolhido, prefixo = "") {
  const [turno, setTurno] = useState<TurnoEscolhido>({ funcao_id: valores.funcao_id, inicio: valores.inicio, fim: valores.fim });
  // O que a pessoa escolheu antes de a página ligar (internet lenta) não avisou ninguém.
  useEffect(() => {
    const noFormulario = CAMPOS.map((campo) => [campo, raiz.current?.querySelector<HTMLInputElement>(`[name="${prefixo}${campo}"]`)?.value] as const);
    const escolhidos = Object.fromEntries(noFormulario.filter(([, valor]) => valor));
    if (Object.keys(escolhidos).length > 0) setTurno((antes) => ({ ...antes, ...escolhidos }));
  }, [raiz, prefixo]);
  const aoMudar = (evento: FormEvent<HTMLElement>) => {
    const { name, value } = evento.target as HTMLInputElement;
    const campo = CAMPOS.find((nome) => name === prefixo + nome);
    if (campo) setTurno((antes) => ({ ...antes, [campo]: value }));
  };
  return { turno, aoMudar };
}

/** "R$ 178", "R$ 178,50", "R$ 1.250": sem centavos quando a conta é redonda. O espaço não quebra a linha. */
function reais(centavos: number): string {
  const casas = centavos % 100 === 0 ? 0 : 2;
  return `R$\u00a0${(centavos / 100).toLocaleString("pt-BR", { minimumFractionDigits: casas, maximumFractionDigits: casas })}`;
}

/** "9 horas", "7 horas e 1 minuto". */
function porExtenso(minutosAoTodo: number): string {
  const horas = Math.floor(minutosAoTodo / 60);
  const minutos = minutosAoTodo % 60;
  return [horas > 0 ? preencher(horas === 1 ? t.hora : t.horas, { n: horas }) : "", minutos > 0 ? preencher(minutos === 1 ? t.minuto : t.minutos, { n: minutos }) : ""].filter(Boolean).join(t.e);
}

/** Os minutos do turno que a tela vai publicar, com a mesma conta da virada da noite. O dia não muda a duração. */
function duracaoEmMinutos({ inicio, fim }: TurnoEscolhido): number | null {
  const horario = horarioEmUtc("2027-01-01", inicio, fim);
  return horario && (Date.parse(horario.fim_em) - Date.parse(horario.inicio_em)) / 60_000;
}

/** O maior tempo que o `setTimeout` aceita. */
const ESPERA_MAXIMA_MS = 2 ** 31 - 1;

/** A tabela venceu com a tela aberta? Confere ao abrir, ao voltar para a aba e na hora de vencer. */
function useVencida(validoAte: string | undefined): boolean {
  const [vencida, setVencida] = useState(false);
  useEffect(() => {
    if (!validoAte) return;
    let espera: ReturnType<typeof setTimeout> | undefined;
    const conferir = () => {
      clearTimeout(espera);
      const falta = venceEm(validoAte) - Date.now();
      setVencida(!(falta > 0));
      if (falta > 0) espera = setTimeout(conferir, Math.min(falta, ESPERA_MAXIMA_MS));
    };
    conferir();
    document.addEventListener("visibilitychange", conferir);
    return () => {
      clearTimeout(espera);
      document.removeEventListener("visibilitychange", conferir);
    };
  }, [validoAte]);
  return vencida;
}

/**
 * "Para comparar", logo depois do campo de valor: inteiro ou nada, sem deixar espaço. Não recebe o valor digitado, para o
 * texto e a cor nunca dependerem dele. Só o link responde ao toque.
 */
export function ParaComparar({ tabela, turno }: { tabela: ValorParaComparar[] | undefined; turno: TurnoEscolhido }) {
  const linha = tabela?.find(({ funcao_id }) => funcao_id === turno.funcao_id);
  const vencida = useVencida(linha?.valido_ate);
  const duracao = duracaoEmMinutos(turno);
  if (!linha || vencida || !duracao) return null;
  const limite = linha.horas_limite;
  const classe = "text-sm font-normal text-tinta-suave";
  return (
    <div className="flex flex-col gap-1">
      <p className="text-sm font-semibold">{linha.titulo}</p>
      <p className={classe}>{preencher(t.valores, { dentro: reais(linha.valor_no_estabelecimento_centavos), fora: reais(linha.valor_fora_centavos), limite })}</p>
      <p className={classe}>{t.paragrafo}</p>
      {duracao > limite * 60 ? <p className={classe}>{preencher(t.turnoLongo, { duracao: porExtenso(duracao), limite })}</p> : null}
      <a href={linha.fonte_url} target="_blank" rel="noopener noreferrer" className="inline-flex min-h-11 items-center self-start text-sm underline underline-offset-4">
        {t.verAFonte}
      </a>
    </div>
  );
}
