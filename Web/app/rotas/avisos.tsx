import { env } from "cloudflare:workers";
import { useEffect, useRef, useState } from "react";
import { data, Link, redirect, useFetcher } from "react-router";

import { cancelarAssinatura, esperarRegistroSemResposta, estadoDosAvisos, type EstadoDosAvisos, marcarRegistro, navegadorSuportaPush } from "../pwa/avisos";
import { usePlataforma } from "../pwa/navegador";
import { apiDoUsuario } from "../servidor/deste-ambiente";
import { exigirSessao } from "../servidor/guarda";
import {
  cookieDaMarcaDoAparelho,
  cookieDoAparelho,
  cookieDoAparelhoCancelado,
  lerAparelhoCancelado,
  lerConfigDoPush,
  lerMarcaDoAparelho,
  lerTokenDoAparelho,
  novaMarcaDoAparelho,
  registrarAparelho,
  removerAparelho,
  tokenValido,
} from "../servidor/push";
import { ehPedidoSeguro } from "../servidor/sessao";
import { textos } from "../textos/pt-BR";
import type { Route } from "./+types/avisos";

const t = textos.pwa.avisos;

/** Do toque (ou da permissão dada) até o servidor confirmar. Sem isto, com o Firebase calado, "Ligando…" não acabava. */
const PRAZO_MS = 20_000;
/** Quanto tempo o "Ligar" seguinte espera uma limpeza pendente no Firebase quando a assinatura local já foi cancelada. */
const PRAZO_DA_LIMPEZA_MS = 5_000;

function comPrazo(promessa: Promise<unknown>, ms: number): Promise<void> {
  return new Promise((seguir) => {
    const fim = setTimeout(seguir, ms);
    void promessa.finally(() => {
      clearTimeout(fim);
      seguir();
    });
  });
}

// Só no navegador, e fora do componente: o que já saiu continua a caminho quando a pessoa sai da tela, e a visita seguinte precisa saber.
/** O registro que o servidor ainda não respondeu. A remoção espera por ele: se chegasse antes, o aparelho ficaria registrado. */
let registroPendente: Promise<unknown> = Promise.resolve();
/** O navegador e o Firebase desfazendo o token. Ligar espera por ele: senão, o token novo nasceria para ser apagado. */
let apagando: Promise<unknown> = Promise.resolve();
/** Quantos "desligar" estão a caminho: enquanto houver um, nada renova. */
let desligando = 0;

/** Com o endereço: a remoção pode sair depois de a pessoa ir para outra tela. */
const ENVIO = { method: "post", action: "/avisos" } as const;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ context, request }: Route.LoaderArgs) {
  exigirSessao(context);
  // A config do app web do Firebase é pública (o navegador precisa dela para tirar o token); o token não volta daqui.
  return { config: lerConfigDoPush(env), registrado: lerTokenDoAparelho(request) !== null };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const formulario = await request.formData();
  const token = formulario.get("token_fcm");
  const seguro = ehPedidoSeguro(request);
  if (formulario.get("intencao") === "desligar") {
    const guardado = lerTokenDoAparelho(request);
    // Sem a confirmação, o servidor seguiria mandando: o cookie fica, e a pessoa tenta de novo (como no Sair).
    const remocao = guardado ? await removerAparelho(apiDoUsuario(sessao), guardado) : "removido";
    if (remocao === null) return { ok: false as const };
    // O aparelho pode estar na conta anterior deste navegador, que esta não alcança: só com o token desfeito neste navegador.
    if (remocao === "sem_vinculo" && formulario.get("token_apagado") !== "sim") return { ok: false as const, motivo: "sem_vinculo" as const };
    const cabecalhos = new Headers();
    cabecalhos.append("Set-Cookie", cookieDoAparelho(null, seguro));
    if (lerMarcaDoAparelho(request) !== null) cabecalhos.append("Set-Cookie", cookieDaMarcaDoAparelho(null, seguro));
    if (lerAparelhoCancelado(request) !== null) cabecalhos.append("Set-Cookie", cookieDoAparelhoCancelado(null, seguro));
    return data({ ok: true as const }, { headers: cabecalhos });
  }
  if (!tokenValido(token)) return { ok: false as const };
  const resultado = await registrarAparelho(apiDoUsuario(sessao), token);
  if (!resultado.ok && resultado.motivo === "sem_sessao") throw redirect("/entrar");
  if (!resultado.ok) return { ok: false as const };
  const cabecalhos = new Headers();
  cabecalhos.append("Set-Cookie", cookieDoAparelho(token, seguro));
  cabecalhos.append("Set-Cookie", cookieDaMarcaDoAparelho(novaMarcaDoAparelho(), seguro));
  if (lerAparelhoCancelado(request) !== null) cabecalhos.append("Set-Cookie", cookieDoAparelhoCancelado(null, seguro));
  return data({ ok: true as const }, { headers: cabecalhos });
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
/** Item 6.1: push no navegador. Pede a permissão no toque, tira o token do FCM e registra com `plataforma: web`. */
export default function Avisos({ loaderData }: Route.ComponentProps) {
  const { config, registrado } = loaderData;
  const plataforma = usePlataforma();
  const fetcher = useFetcher<typeof action>();
  const [estado, setEstado] = useState<EstadoDosAvisos | null>(null);
  const [falha, setFalha] = useState<"falhou" | "demorou" | "falhouDesligar" | "demorouDesligar" | null>(null);
  const [fazendo, setFazendo] = useState<"ligar" | "renovar" | "desligar" | null>(null);
  const ocupado = fazendo !== null;
  // Só renova uma vez por visita.
  const renovou = useRef(false);
  // Cada tentativa tem um número: o token que chega depois do prazo é descartado. `enviada`: a que espera o servidor.
  const tentativa = useRef(0);
  const enviada = useRef<number | null>(null);
  const prazo = useRef<ReturnType<typeof setTimeout>>(undefined);
  // O último "desligar" pedido, e se o token foi desfeito nele.
  const pedidoDeDesligar = useRef(0);
  const apagou = useRef<Promise<boolean>>(Promise.resolve(false));
  // Ao sair da tela, o token que ainda não chegou é descartado: chegaria depois de um "desligar" da visita seguinte.
  useEffect(
    () => () => {
      tentativa.current++;
      clearTimeout(prazo.current);
    },
    [],
  );

  useEffect(() => {
    if (!plataforma) return;
    const suporta = navegadorSuportaPush();
    setEstado(
      estadoDosAvisos({ temConfig: config !== null, suporta, plataforma, permissao: suporta ? Notification.permission : "default", registrado }),
    );
  }, [plataforma, config, registrado]);

  useEffect(() => {
    if (fetcher.state !== "idle" || enviada.current === null) return;
    const esta = enviada.current;
    const velha = esta !== tentativa.current;
    enviada.current = null;
    // Só a resposta prova que o registro terminou: com a página fechada ou a rede caída, ele pode seguir no servidor.
    if (fetcher.data) marcarRegistro(false);
    // Quem respondeu foi o registro que o desligar esperava: a vez agora é da remoção.
    if (esta < pedidoDeDesligar.current) return;
    // A recusa de uma tentativa que já acabou não mexe na nova nem no prazo dela. A confirmação vale sempre: o servidor
    // ligou (ou desligou) de verdade, e não há mais o que tentar.
    if (velha && !fetcher.data?.ok) return;
    if (fetcher.data && "motivo" in fetcher.data) return void conferirToken(esta);
    tentativa.current++;
    clearTimeout(prazo.current);
    setFazendo(null);
    // Sem resposta: a rede caiu no meio do envio.
    setFalha(fetcher.data?.ok ? null : fazendo === "desligar" ? "falhouDesligar" : "falhou");
  }, [fetcher.state, fetcher.data]);

  async function registrar() {
    if (!config) return;
    renovou.current = true;
    const renovando = estado === "ligado";
    if (renovando && desligando > 0) return;
    const esta = ++tentativa.current;
    clearTimeout(prazo.current);
    setFalha(null);
    // A renovação espera o Firebase calada: não pode segurar o botão de desligar.
    if (!renovando) setFazendo("ligar");
    try {
      // O pedido de permissão tem de sair do toque (o iPhone recusa fora dele).
      if (Notification.permission !== "granted" && (await Notification.requestPermission()) !== "granted") {
        setFazendo(null);
        setEstado(Notification.permission === "denied" ? "negado" : "desligado");
        return;
      }
      prazo.current = setTimeout(() => {
        tentativa.current++;
        setFazendo(null);
        // Na renovação, os avisos já estão ligados: não há o que tentar de novo.
        if (!renovando) setFalha("demorou");
      }, PRAZO_MS);
      const { tirarToken } = await import("../pwa/token-do-push");
      await Promise.all([apagando, registroPendente]);
      if (esta !== tentativa.current) return;
      const token = await tirarToken(config);
      if (esta !== tentativa.current) return;
      enviada.current = esta;
      if (renovando) setFazendo("renovar");
      marcarRegistro(true);
      registroPendente = fetcher.submit({ intencao: "ligar", token_fcm: token }, ENVIO).catch(() => {});
    } catch {
      if (esta !== tentativa.current) return;
      clearTimeout(prazo.current);
      setFazendo(null);
      setFalha("falhou");
    }
  }

  function desligar() {
    if (!config) return;
    // Uma renovação que ainda espera o Firebase não pode ligar de novo depois.
    const esta = ++tentativa.current;
    pedidoDeDesligar.current = esta;
    clearTimeout(prazo.current);
    setFalha(null);
    setFazendo("desligar");
    prazo.current = setTimeout(() => {
      tentativa.current++;
      setFazendo(null);
      setFalha("demorouDesligar");
    }, PRAZO_MS);
    // Quem para de mandar é o servidor, pelo cookie deste navegador. O token é desfeito junto, e a remoção não espera por isso.
    void mandarRemover(esta, {});
    const noFirebase = import("../pwa/token-do-push").then(({ apagarToken }) => apagarToken(config)).catch(() => false);
    apagou.current = cancelarAssinatura().catch(() => false).then((cancelou) => cancelou || noFirebase);
    apagando = Promise.all([apagando, comPrazo(Promise.all([apagou.current, noFirebase]), PRAZO_DA_LIMPEZA_MS)]);
  }

  /** Vale mesmo depois do prazo ou de a pessoa sair da tela: ela pediu para parar. Só um pedido novo toma o lugar deste. */
  async function mandarRemover(esta: number, mais: { token_apagado?: "sim" }) {
    desligando++;
    try {
      await registroPendente;
      await esperarRegistroSemResposta();
      if (esta !== pedidoDeDesligar.current) return;
      enviada.current = esta;
      await fetcher.submit({ intencao: "desligar", ...mais }, ENVIO);
    } finally {
      desligando--;
    }
  }

  /** O servidor não achou este aparelho na conta: só está desligado se o token foi desfeito. O prazo continua correndo. */
  async function conferirToken(esta: number) {
    const morreu = await apagou.current;
    if (esta !== tentativa.current) return;
    if (morreu) return mandarRemover(esta, { token_apagado: "sim" });
    tentativa.current++;
    clearTimeout(prazo.current);
    setFazendo(null);
    setFalha("demorouDesligar");
  }

  // Com os avisos já ligados, renova o registro ao abrir a tela (o token do FCM pode mudar com o tempo).
  useEffect(() => {
    if (estado === "ligado" && !renovou.current) void registrar();
  }, [estado]);

  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col justify-center gap-4 p-6">
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      <p className="text-tinta-suave">{t.corpo}</p>

      {estado === "sem_config" ? <p>{t.semConfig}</p> : null}
      {estado === "sem_suporte" ? <p>{t.semSuporte}</p> : null}
      {estado === "embutido" ? <p>{textos.pwa.embutido.aviso}</p> : null}
      {estado === "negado" ? <p>{t.negado}</p> : null}
      {estado === "iphone_sem_instalar" ? (
        <>
          <p>{t.iphoneSemInstalar}</p>
          <p>
            <Link to="/instalar" className="inline-flex min-h-12 items-center rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao">
              {t.instalarPrimeiro}
            </Link>
          </p>
        </>
      ) : null}
      {estado === "desligado" ? (
        <>
          <p>{t.desligados}</p>
          <p>
            <button type="button" disabled={ocupado} onClick={() => void registrar()} className="min-h-12 rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao">
              {ocupado ? t.ligando : falha === "demorou" ? t.tentarDeNovo : t.ligar}
            </button>
          </p>
        </>
      ) : null}
      {estado === "ligado" ? (
        <>
          <p role="status" className="font-semibold">
            {t.ligados}
          </p>
          <p>
            <button type="button" disabled={ocupado} onClick={desligar} className="min-h-12 rounded-controle border border-borda bg-superficie px-4 text-lg font-bold">
              {fazendo === "desligar" ? t.desligando : t.desligar}
            </button>
          </p>
        </>
      ) : null}
      {falha ? <p role="alert">{t[falha]}</p> : null}

      <p>
        <Link to="/" className="inline-flex min-h-12 items-center font-semibold underline underline-offset-4">
          {textos.pwa.instalar.voltar}
        </Link>
      </p>
    </main>
  );
}
