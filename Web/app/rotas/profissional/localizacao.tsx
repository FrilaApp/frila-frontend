/**
 * Presença com a distância medida no navegador, SÓ no toque (nunca em segundo plano, nunca na lista de vagas).
 * Vai ao servidor só a distância em metros até o local da vaga, nunca a coordenada (minimização da LGPD).
 * Sem JavaScript o campo vai vazio, e o servidor decide. Com ele, a chegada sem posição só sai se a pessoa escolher.
 */
import { type ComponentProps, useRef, useState } from "react";
import { Form, useSubmit } from "react-router";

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
 * ler assim que responde.
 */
function lerDistanciaAte(destino: Ponto): Promise<number | SemPosicao> {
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
    const responder = (resultado: number | SemPosicao) => {
      if (respondeu) return;
      respondeu = true;
      clearTimeout(desistir);
      if (acompanhando !== null) geolocation.clearWatch(acompanhando);
      resolver(resultado);
    };
    const desistir = setTimeout(() => responder(semResposta), PRAZO_DA_LOCALIZACAO_MS);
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
 * (o código da casa), a falta de posição vai como campo vazio, e o servidor decide.
 */
export function FormularioDePresenca({
  destino,
  textoLendo,
  exigePosicao,
  children,
  ...props
}: ComponentProps<typeof Form> & { destino: Ponto | null; textoLendo: string; exigePosicao?: ExigePosicao }) {
  const enviar = useSubmit();
  const campo = useRef<HTMLInputElement>(null);
  // `true`: lendo ou enviando. Número (longe, em metros) ou motivo: nada saiu, e a tela diz por quê.
  const [leitura, setLeitura] = useState<boolean | number | SemPosicao>(false);
  const ocupado = leitura === true;
  const mandar = async (formulario: HTMLFormElement | null, metros: number | null) => {
    if (campo.current) campo.current.value = metros === null ? "" : String(metros);
    await enviar(formulario);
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
        setLeitura(true);
        let depois: boolean | number | SemPosicao = false;
        void lerDistanciaAte(destino)
          .then(async (resultado) => {
            const metros = typeof resultado === "number" ? resultado : null;
            if (exigePosicao && (metros === null || metros > (exigePosicao.longe?.limiteM ?? Infinity))) depois = resultado;
            else await mandar(formulario, metros);
          })
          .finally(() => setLeitura(depois));
      }}
    >
      <input ref={campo} type="hidden" name="distancia_m" defaultValue="" />
      {ocupado ? <p role="status">{textoLendo}</p> : null}
      {/* Antes do botão que a pessoa tocou, para não cair abaixo da dobra. */}
      {exigePosicao && typeof leitura !== "boolean" ? (
        <div role="alert" className="flex flex-col gap-3 font-semibold">
          <p>{typeof leitura === "number" ? exigePosicao.longe?.aviso.replace("{metros}", leitura.toLocaleString("pt-BR")) : exigePosicao.avisos[leitura]}</p>
          {exigePosicao.semLocalizacao ? (
            <button
              type="button"
              className="min-h-12 w-full rounded-controle border border-borda bg-superficie px-6 text-lg font-bold"
              onClick={(evento) => {
                setLeitura(true);
                // Sem a distância que a tela mostrou: ela é de uma leitura que pode já não valer, ou que errou.
                void mandar(evento.currentTarget.form, null).finally(() => setLeitura(false));
              }}
            >
              {exigePosicao.semLocalizacao}
            </button>
          ) : null}
        </div>
      ) : null}
      <div inert={ocupado} className="contents">
        {children}
      </div>
    </Form>
  );
}
