/**
 * A conta deste documento, no navegador. Vale a primeira: o que está na tela, e o que a pessoa digitou, é dela. Cada
 * envio a leva (o servidor confere). Se a conta passar a ser outra, a tela não fica: quem entrou por esta aba segue para
 * onde ia, com tudo carregado de novo; vinda de fora dela, vai à página que diz qual conta está aberta.
 */
import { useEffect, useRef, useState } from "react";
import { useHref, useLocation, useNavigation } from "react-router";

import { CAMPO_DA_CONTA, DO_SERVIDOR, TELA_DA_CONTA } from "../conta-da-tela";

let marca: string | null = null;
/** O último envio desta aba foi um de entrada (`entrar`, criar conta, recuperar a senha). */
let entrandoAqui = false;
const ENTRADA = /\/(entrar|criar-conta|recuperar-senha)(\.data)?\/?$/;

export const marcaDoDocumento = () => marca ?? "";

/** `false`: veio a marca de outra conta. */
export function fixarMarca(nova: string | undefined): boolean {
  if (!nova) return true;
  marca ??= nova;
  return marca === nova;
}

/** O evento `formdata`: todo envio montado a partir de um formulário, com ou sem o React Router. */
export function porAContaNoEnvio(evento: Event): void {
  const formulario = envioDe(evento);
  if (formulario && marca) (evento as FormDataEvent).formData.set(CAMPO_DA_CONTA, marca);
}

/** Navegador sem o `formdata`: o campo entra no próprio formulário, antes de o envio ser montado. */
export function porAContaNoFormulario(evento: Event): void {
  const formulario = envioDe(evento);
  if (!formulario || !marca) return;
  let campo = formulario.querySelector<HTMLInputElement>(`input[name="${CAMPO_DA_CONTA}"]`);
  if (!campo) {
    campo = formulario.ownerDocument.createElement("input");
    campo.type = "hidden";
    campo.name = CAMPO_DA_CONTA;
    formulario.appendChild(campo);
  }
  campo.value = marca;
}

/** O formulário do evento, se ele envia. Num `GET` o campo iria para o endereço. */
function envioDe(evento: Event): HTMLFormElement | null {
  const formulario = evento.target as HTMLFormElement | null;
  if (formulario?.method !== "post") return null;
  entrandoAqui = ENTRADA.test(new URL(formulario.action, "https://frilabr.com").pathname);
  return formulario;
}

/** Antes de o React assumir a página: o envio já passa a levar a conta, e os campos que o servidor escreveu saem. */
export function prepararContaDaAba(janela: Pick<Window, "addEventListener">, documento: Pick<Document, "querySelectorAll">): void {
  if ("FormDataEvent" in janela) janela.addEventListener("formdata", porAContaNoEnvio, true);
  else (janela as Pick<Window, "addEventListener">).addEventListener("submit", porAContaNoFormulario, true);
  const campos = [...documento.querySelectorAll<HTMLInputElement>(`input[${DO_SERVIDOR}]`)];
  fixarMarca(campos[0]?.value);
  for (const campo of campos) campo.remove();
}

/**
 * O que passa pelo canal entre abas: o resumo da conta, o mesmo que cada página já traz, e a hora em que o servidor leu a
 * sessão que o deu. Fica entre as abas do Frila neste navegador, e não é guardado. A aba compara com a própria conta: igual,
 * nada acontece, e o que está na tela fica; diferente, a tela não fica. Não há pedido ao servidor.
 */
type Leitura = { conta: string; em: number };
const CANAL = "frila-conta";
const RESUMO = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const horaValida = (em: unknown): em is number => typeof em === "number" && Number.isFinite(em) && em > 0;
let anunciou = false;

function lerAnuncio(dado: unknown): Leitura | null {
  const { conta, em } = (dado ?? {}) as Partial<Record<keyof Leitura, unknown>>;
  return typeof conta === "string" && RESUMO.test(conta) && horaValida(em) ? { conta, em } : null;
}

export function useContaDaAba(daRaiz: string | undefined, em: number | undefined): void {
  const parada = useNavigation().state === "idle";
  const temConta = daRaiz !== undefined;
  const telaDaConta = useHref(TELA_DA_CONTA);
  /** A última tela em que a conta conferiu: a guarda pode tirar a aba do convite antes da conferência. */
  const telaConferida = useRef("");
  const { pathname } = useLocation();
  /** A leitura de sessão mais nova que esta aba conhece: a dela ou a de uma aba que anunciou depois. */
  const maisNova = useRef<Leitura | null>(null);
  const [anuncios, contarAnuncio] = useState(0);
  /** `false`: mais velha ou igual à que já se conhece. */
  const anotar = (leitura: Leitura) => {
    if (leitura.em <= (maisNova.current?.em ?? 0)) return false;
    maisNova.current = leitura;
    return true;
  };
  useEffect(() => {
    // A leitura da própria aba vale desde já: um anúncio anterior a ela não a desmente.
    if (daRaiz && horaValida(em)) anotar({ conta: daRaiz, em });
    // Com um envio no ar, espera ele terminar, e vale o que for o mais novo então.
    if (!parada) return;
    const entrou = entrandoAqui;
    entrandoAqui = false;
    const destaTela = fixarMarca(daRaiz);
    const outraDepois = maisNova.current !== null && maisNova.current.conta !== marca;
    if (destaTela && !outraDepois) return void (telaConferida.current = pathname);
    if (entrou) return window.location.reload();
    const noConvite = pathname === "/convite" || telaConferida.current === "/convite";
    window.location.replace(`${telaDaConta}?outra=1${noConvite ? "&convite=1" : ""}`);
  }, [daRaiz, em, parada, telaDaConta, pathname, anuncios]);
  useEffect(() => {
    // Sem conta (saiu, ou a sessão acabou), a próxima entrada neste documento volta a anunciar: ela não o recarrega.
    if (!temConta) return void (anunciou = false);
    if (typeof BroadcastChannel === "undefined") return;
    const canal = new BroadcastChannel(CANAL);
    canal.onmessage = ({ data }) => {
      const anuncio = lerAnuncio(data);
      if (anuncio && anotar(anuncio)) contarAnuncio((antes) => antes + 1);
    };
    // Só quem recebeu a conta do servidor anuncia, uma vez a cada entrada: a aba antiga que volta a aparecer, não.
    if (!anunciou && daRaiz && fixarMarca(daRaiz) && horaValida(em)) {
      canal.postMessage({ conta: daRaiz, em });
      anunciou = true;
    }
    return () => canal.close();
  }, [temConta]);
}
