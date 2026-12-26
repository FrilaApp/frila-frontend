/**
 * Presença com a distância medida no navegador, SÓ no toque (nunca em segundo plano, nunca na lista de vagas).
 * Vai ao servidor só a distância em metros até o local da vaga, nunca a coordenada (minimização da LGPD).
 * Sem JavaScript o campo vai vazio. Com ele ou sem ele, a chegada e a saída sem posição só saem se a pessoa escolher.
 */
import { type ComponentProps, useEffect, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { Form, useNavigation, useSubmit } from "react-router";

import { ErroGeral } from "../../componentes/erro-de-formulario";
import { focarNoMeioDaTela } from "../../componentes/foco-no-erro";

export type Ponto = { latitude: number; longitude: number };

const PRAZO_DA_LOCALIZACAO_MS = 10_000;

/** Distância em metros entre dois pontos (fórmula de haversine). */
export function distanciaEmMetros(a: Ponto, b: Ponto): number {
  const raio = 6_371_000;
  const rad = (graus: number) => (graus * Math.PI) / 180;
  const dLat = rad(b.latitude - a.latitude);
  const dLon = rad(b.longitude - a.longitude);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(rad(a.latitude)) * Math.cos(rad(b.latitude)) * Math.sin(dLon / 2) ** 2;
  return Math.round(2 * raio * Math.asin(Math.sqrt(h)));
}

/** Leitura com erro maior que isto não prova onde a pessoa está (o mesmo limite dos apps). */
const PRECISAO_MAXIMA_M = 100;
/** `GeolocationPositionError.PERMISSION_DENIED`. */
const PERMISSAO_NEGADA = 1;

/** Por que não há distância confiável. `sem_sinal` inclui o pedido de permissão que ficou aberto além do prazo. */
export type SemPosicao = "permissao" | "sem_sinal" | "imprecisa" | "sem_endereco";

/**
 * Mede a distância neste toque. Prazo total de 10 s (o do navegador e o nosso são o mesmo): o que vier primeiro responde,
 * uma vez só. A primeira leitura do navegador costuma vir grosseira: enquanto houver prazo, espera uma melhor, e para de
 * ler assim que responde. `null`: a pessoa cancelou ou saiu da tela, e o que chegar depois não vale.
 */
function lerDistanciaAte(destino: Ponto, parar: AbortSignal): Promise<number | SemPosicao | null> {
  return new Promise((resolver) => {
    if (typeof navigator === "undefined" || !("geolocation" in navigator)) {
      resolver("sem_sinal");
      return;
    }
    const { geolocation } = navigator;
    const opcoes = { enableHighAccuracy: true, timeout: PRAZO_DA_LOCALIZACAO_MS, maximumAge: 0 };
    let respondeu = false;
    let acompanhando: number | null = null;
    let semResposta: SemPosicao = "sem_sinal";
    const responder = (resultado: number | SemPosicao | null) => {
      if (respondeu) return;
      respondeu = true;
      clearTimeout(desistir);
      if (acompanhando !== null) geolocation.clearWatch(acompanhando);
      resolver(resultado);
    };
    const desistir = setTimeout(() => responder(semResposta), PRAZO_DA_LOCALIZACAO_MS);
    parar.addEventListener("abort", () => responder(null), { once: true });
    const receber = ({ coords }: GeolocationPosition) => {
      if (respondeu) return;
      if (!(coords.accuracy > PRECISAO_MAXIMA_M)) {
        responder(distanciaEmMetros({ latitude: coords.latitude, longitude: coords.longitude }, destino));
        return;
      }
      semResposta = "imprecisa";
      // Uma falha no meio não encerra: o prazo encerra, dizendo que o sinal está fraco.
      acompanhando ??= geolocation.watchPosition(receber, () => {}, opcoes);
    };
    geolocation.getCurrentPosition(receber, (falha) => responder(falha?.code === PERMISSAO_NEGADA ? "permissao" : "sem_sinal"), opcoes);
  });
}

/**
 * Para a chegada e a saída: sem posição confiável nada sai, e a tela mostra o aviso. Com `longe`, também não sai de mais
 * longe que o limite ("{metros}" vira a distância). Com `semLocalizacao` (o texto do botão), a pessoa pode registrar assim
 * mesmo, sem distância nenhuma.
 */
export type ExigePosicao = { avisos: Record<SemPosicao, string>; longe?: { limiteM: number; aviso: string }; semLocalizacao?: string };

/**
 * Formulário de presença: no envio, mede a distância e preenche `distancia_m`. Um envio por vez: enquanto lê ou envia,
 * os botões ficam inertes e outro toque é ignorado (o envio nativo é sempre barrado). A distância é sempre a da
 * leitura deste toque: o campo é zerado antes de ler, então nada de metros de uma leitura anterior. Sem `exigePosicao`
 * (o código da casa), a falta de posição vai como campo vazio, e o servidor decide. Enquanto lê, dá para cancelar; quem
 * sai da tela no meio não registra nada sem ver. `focoNaRecusa`: a resposta que recusou o envio e o `id` do campo que
 * recebe o foco. `voltouSemPosicao`: sem JavaScript, ou com o toque antes de a página carregar, a pergunta vem do
 * servidor, já na página.
 */
export function FormularioDePresenca({
  destino,
  textoLendo,
  textoCancelar,
  exigePosicao,
  focoNaRecusa,
  voltouSemPosicao = false,
  children,
  ...props
}: ComponentProps<typeof Form> & { destino: Ponto | null; textoLendo: string; textoCancelar: string; exigePosicao?: ExigePosicao; focoNaRecusa?: { resposta: unknown; campo: string }; voltouSemPosicao?: boolean }) {
  const enviar = useSubmit();
  const campo = useRef<HTMLInputElement>(null);
  const emCurso = useRef<AbortController>(undefined);
  // `true`: lendo. Número (longe, em metros) ou motivo: nada saiu, e a tela diz por quê.
  const [leitura, setLeitura] = useState<boolean | "enviando" | number | SemPosicao>(voltouSemPosicao ? "sem_sinal" : false);
  const ocupado = leitura === true || leitura === "enviando";
  // Um link tocado, com a tela nova ainda carregando. Com `formData` é outro formulário desta tela, e a leitura segue.
  const navegacao = useNavigation();
  const saindo = navegacao.state === "loading" && !navegacao.formData;
  useEffect(() => {
    if (saindo) emCurso.current?.abort();
  }, [saindo]);
  useEffect(() => () => emCurso.current?.abort(), []);
  // A resposta chega com o formulário ainda inerte, e campo inerte não recebe foco. Uma vez por resposta: cancelar uma
  // leitura seguinte devolve o foco ao botão, e não ao campo.
  const jaFocada = useRef<unknown>(false);
  const recusa = focoNaRecusa?.resposta;
  const idDoCampo = focoNaRecusa?.campo;
  useEffect(() => {
    if (!recusa || !idDoCampo || ocupado || jaFocada.current === recusa) return;
    jaFocada.current = recusa;
    const alvo = document.getElementById(idDoCampo);
    if (alvo) focarNoMeioDaTela(alvo);
  }, [recusa, idDoCampo, ocupado]);
  const mandar = async (quemEnvia: HTMLFormElement | HTMLButtonElement, metros: number | null) => {
    setLeitura("enviando");
    if (campo.current) campo.current.value = metros === null ? "" : String(metros);
    await enviar(quemEnvia);
  };
  return (
    <Form
      method="post"
      {...props}
      onSubmit={(evento) => {
        if (!destino && !exigePosicao) return;
        evento.preventDefault();
        if (ocupado) return;
        if (!destino) {
          setLeitura("sem_endereco");
          return;
        }
        const formulario = evento.currentTarget;
        if (campo.current) campo.current.value = "";
        const controle = new AbortController();
        emCurso.current = controle;
        setLeitura(true);
        let depois: false | number | SemPosicao = false;
        void lerDistanciaAte(destino, controle.signal)
          .then(async (resultado) => {
            if (resultado === null) return;
            const metros = typeof resultado === "number" ? resultado : null;
            if (exigePosicao && (metros === null || metros > (exigePosicao.longe?.limiteM ?? Infinity))) depois = resultado;
            else await mandar(formulario, metros);
          })
          .finally(() => setLeitura(depois));
      }}
    >
      <input ref={campo} type="hidden" name="distancia_m" defaultValue="" />
      {leitura === true ? <p role="status">{textoLendo}</p> : null}
      {/* Antes do botão que a pessoa tocou, para não cair abaixo da dobra. */}
      {exigePosicao && typeof leitura !== "boolean" && leitura !== "enviando" ? (
        // O foco automático é do navegador, ao abrir a página: leva ao aviso quem voltou do servidor.
        <ErroGeral tabIndex={voltouSemPosicao ? -1 : undefined} autoFocus={voltouSemPosicao}>
          <p>{typeof leitura === "number" ? exigePosicao.longe?.aviso.replace("{metros}", leitura.toLocaleString("pt-BR")) : exigePosicao.avisos[leitura]}</p>
          {exigePosicao.semLocalizacao ? (
            <button
              type="submit"
              name="sem_localizacao"
              value="sim"
              className="min-h-12 w-full rounded-controle border border-borda bg-superficie px-6 text-lg font-bold"
              onClick={(evento) => {
                // Não passa pela leitura, que é a do envio comum.
                evento.preventDefault();
                // Sem a distância que a tela mostrou: ela é de uma leitura que pode já não valer, ou que errou.
                void mandar(evento.currentTarget, null).finally(() => setLeitura(false));
              }}
            >
              {exigePosicao.semLocalizacao}
            </button>
          ) : null}
        </ErroGeral>
      ) : null}
      <div inert={ocupado} className="contents">
        {children}
      </div>
      {/* Embaixo do botão tocado: em cima, um toque duplo com pressa cairia aqui e cancelaria. */}
      {leitura === true ? (
        <button
          type="button"
          className="min-h-11 self-center px-4 font-semibold underline underline-offset-4"
          onClick={(evento) => {
            const formulario = evento.currentTarget.form;
            emCurso.current?.abort();
            // Este botão some: o foco volta ao do envio, que só o aceita depois de a tela destravar.
            flushSync(() => setLeitura(false));
            formulario?.querySelector<HTMLButtonElement>("button[type=submit]:not([name])")?.focus();
          }}
        >
          {textoCancelar}
        </button>
      ) : null}
    </Form>
  );
}
