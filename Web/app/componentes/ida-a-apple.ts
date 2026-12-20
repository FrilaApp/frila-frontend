/**
 * Excluir a conta pela Apple sem deixar a página presa. No Safari a Apple abre numa janela POR CIMA da página. Se ela é
 * cancelada ou falha ali, o Safari ignora a navegação: a página continua viva, e o React Router fica para sempre em
 * "enviando", porque já tinha mandado o navegador embora.
 *
 * Não há aviso de "a janela fechou". O que se usa:
 * - `focus`: a janela da Apple é uma folha presa à do Safari e fica com o foco; ao fechar, ele volta à página;
 * - tempo, só com a página à vista e com foco: para quando a janela não toma o foco (iPhone) ou nem abre;
 * - `pageshow` guardado: a página que volta pelo botão Voltar.
 *
 * `beforeunload` NÃO serve: quando a pessoa confirma, o Safari carrega a volta sem disparar nada na página antiga
 * (medido no WebKit 27 em 20/12/2026). Nesses segundos a conta pode estar sendo excluída, por isso o texto diz "se a
 * janela fechou sem você confirmar", que vale nos dois casos.
 */
const FOI_A_APPLE = "frila:ida-a-apple";
/** Depois que o foco volta: dá tempo de a volta da Apple trocar de página, no caso de a pessoa ter confirmado. */
export const ESPERA_COM_FOCO_DE_VOLTA_MS = 3000;
/** Sem sinal nenhum: folga para uma rede lenta abrir a Apple (no Chrome e no Firefox ela abre na própria página). */
export const ESPERA_SEM_SINAL_MS = 20_000;

/** Repassa o resultado do servidor e avisa a tela quando ele manda para fora do site: na conta, só a Apple. */
export async function avisandoIdaAApple<T>(enviar: () => Promise<T>): Promise<T> {
  try {
    return await enviar();
  } catch (lancado) {
    const destino = lancado instanceof Response ? lancado.headers.get("Location") : null;
    if (destino && new URL(destino, window.location.href).origin !== window.location.origin) {
      window.dispatchEvent(new Event(FOI_A_APPLE));
    }
    throw lancado;
  }
}

/** Chama `aoFicar` uma vez a cada ida à Apple em que a página continuou aqui. Devolve como parar de olhar. */
export function vigiarIdaAApple(
  janela: Pick<Window, "addEventListener" | "removeEventListener">,
  documento: Pick<Document, "hasFocus" | "visibilityState">,
  aoFicar: () => void,
): () => void {
  let prazo: ReturnType<typeof setTimeout> | undefined;
  let naApple = false;
  const desarmar = () => {
    naApple = false;
    clearTimeout(prazo);
  };
  const ficou = () => {
    desarmar();
    aoFicar();
  };
  const esperar = (ms: number) => {
    clearTimeout(prazo);
    // Sem foco, a janela da Apple ainda pode estar aberta: quem decide é a volta do foco.
    prazo = setTimeout(() => {
      if (documento.visibilityState === "visible" && documento.hasFocus()) ficou();
    }, ms);
  };
  const aoIr = () => {
    naApple = true;
    esperar(ESPERA_SEM_SINAL_MS);
  };
  const aoFocar = () => {
    if (naApple) esperar(ESPERA_COM_FOCO_DE_VOLTA_MS);
  };
  const aoMostrar = (evento: PageTransitionEvent) => {
    if (naApple && evento.persisted) ficou();
  };
  janela.addEventListener(FOI_A_APPLE, aoIr);
  janela.addEventListener("focus", aoFocar);
  janela.addEventListener("pageshow", aoMostrar);
  return () => {
    desarmar();
    janela.removeEventListener(FOI_A_APPLE, aoIr);
    janela.removeEventListener("focus", aoFocar);
    janela.removeEventListener("pageshow", aoMostrar);
  };
}

/** Qual formulário da conta está sendo enviado. `parado` é o envio que foi à Apple e não saiu da página. */
export function envioDaConta(enviado: FormData | undefined, parado: FormData | null) {
  const andando = enviado !== parado ? enviado : undefined;
  return {
    excluindo: andando?.has("tela") === true,
    encerrando: andando?.get("intencao") === "revogar_dispositivos",
    ficouNaPagina: parado !== null && enviado === parado,
  };
}
