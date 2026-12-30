import { env } from "cloudflare:workers";
import { useEffect, useRef, useState } from "react";
import { Link, useRevalidator } from "react-router";

import { CANAL_DOS_AVISOS, conferir, desligar, ligar, type Situacao } from "../pwa/assinatura";
import { estadoDosAvisos, type EstadoDosAvisos, navegadorSuportaPush } from "../pwa/avisos";
import { usePlataforma } from "../pwa/navegador";
import { exigirSessao } from "../servidor/guarda";
import { lerConfigDoPush, marcaDaConta } from "../servidor/push";
import { textos } from "../textos/pt-BR";
import type { Route } from "./+types/avisos";

const t = textos.pwa.avisos;

/** Do toque (ou da permissão dada) até a resposta. Solta a tela; a operação continua na vez dela. */
const PRAZO_MS = 20_000;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  // A config do app web do Firebase é pública. `marca`: a conta que a tela mostra, e que o pedido de registro leva.
  return { config: lerConfigDoPush(env), marca: await marcaDaConta(sessao.usuarioId ?? "") };
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
/** Item 6.1: push no navegador. A tela mostra o que a assinatura e o servidor dizem (`pwa/assinatura.ts`). */
export default function Avisos({ loaderData }: Route.ComponentProps) {
  const { config, marca } = loaderData;
  const plataforma = usePlataforma();
  const releitura = useRevalidator();
  const [estado, setEstado] = useState<EstadoDosAvisos | null>(null);
  const [situacao, setSituacao] = useState<Situacao | null>(null);
  const [falha, setFalha] = useState<"falhou" | "demorou" | "falhouDesligar" | "demorouDesligar" | null>(null);
  const [fazendo, setFazendo] = useState<"ligar" | "conferir" | "desligar" | null>(null);
  const ocupado = fazendo !== null;
  // Cada pedido tem um número: a resposta de um que já foi substituído não mexe na tela.
  const vez = useRef(0);

  useEffect(() => {
    if (!plataforma) return;
    const suporta = navegadorSuportaPush();
    setEstado(estadoDosAvisos({ temConfig: config !== null, suporta, plataforma, permissao: suporta ? Notification.permission : "default" }));
  }, [plataforma, config]);

  function mostrar(resposta: Situacao) {
    // Outra conta, ou ninguém na sessão: não se afirma nada, e a releitura mostra a conta que está lá ou leva a Entrar.
    setSituacao(resposta === "outra_conta" ? "duvida" : resposta);
    if (resposta === "outra_conta") return void releitura.revalidate();
    // A falha some quando o que ela negava aconteceu (aqui ou em outra aba).
    setFalha((antes) => (antes && resposta === (antes.endsWith("Desligar") ? "desligado" : "ligado") ? null : antes));
  }

  async function pedir(qual: "ligar" | "conferir" | "desligar", operacao: () => Promise<Situacao>) {
    const esta = ++vez.current;
    setFazendo(qual);
    setFalha(null);
    const prazo = setTimeout(() => {
      if (esta !== vez.current) return;
      setFazendo(null);
      // Com a operação ainda na trava, a assinatura pode nascer ou sair: não se afirma nem ligados nem desligados.
      setSituacao("duvida");
      if (qual !== "conferir") setFalha(qual === "ligar" ? "demorou" : "demorouDesligar");
    }, PRAZO_MS);
    const resposta = await operacao().catch((): Situacao => "duvida");
    clearTimeout(prazo);
    if (esta !== vez.current) return;
    setFazendo(null);
    mostrar(resposta);
    if (qual === "desligar" && resposta !== "desligado") setFalha("falhouDesligar");
    if (qual === "ligar" && resposta !== "ligado") setFalha("falhou");
  }

  async function aoLigar() {
    // O pedido de permissão tem de sair do toque (o iPhone recusa fora dele).
    if (Notification.permission !== "granted" && (await Notification.requestPermission()) !== "granted") {
      if (Notification.permission === "denied") setEstado("negado");
      return;
    }
    await pedir("ligar", async () => (config ? ligar(config, marca) : "duvida"));
  }

  // Renova o registro uma vez por visita; ao voltar o foco ou mudar em outra aba, só confere.
  useEffect(() => {
    if (estado !== "pronto" || !config) return;
    setSituacao(null);
    void pedir("conferir", () => conferir(config, "registrar", marca));
    const reler = () => {
      const esta = vez.current;
      void conferir(config, "conferir", marca)
        .catch((): Situacao => "duvida")
        .then((resposta) => {
          if (esta === vez.current) mostrar(resposta);
        });
    };
    const canal = new BroadcastChannel(CANAL_DOS_AVISOS);
    canal.onmessage = reler;
    const quando = ["focus", "online"];
    quando.forEach((evento) => window.addEventListener(evento, reler));
    return () => {
      vez.current++;
      canal.close();
      quando.forEach((evento) => window.removeEventListener(evento, reler));
    };
  }, [estado, marca]);

  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col justify-center gap-4 p-6">
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      <p className="text-tinta-suave">{t.corpo}</p>
      {situacao === "ligado" ? <p className="text-tinta-suave">{t.aoSair}</p> : null}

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
      {estado === "pronto" && situacao === null ? <p role="status">{t.conferindo}</p> : null}
      {situacao === "desligado" ? (
        <>
          {ocupado ? null : <p>{t.desligados}</p>}
          <p>
            <button type="button" disabled={ocupado} onClick={() => void aoLigar()} className="min-h-12 rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao">
              {ocupado ? t.ligando : t.ligar}
            </button>
          </p>
        </>
      ) : null}
      {situacao === "ligado" || situacao === "duvida" ? (
        <>
          <p role="status" className="font-semibold">
            {situacao === "ligado" ? t.ligados : t.duvida}
          </p>
          <p className="flex flex-wrap gap-3">
            {situacao === "duvida" ? (
              <button type="button" disabled={ocupado} onClick={() => void pedir("conferir", async () => (config ? conferir(config, "registrar", marca) : "duvida"))} className="min-h-12 rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao">
                {t.tentarDeNovo}
              </button>
            ) : null}
            <button type="button" disabled={ocupado} onClick={() => void pedir("desligar", () => desligar(marca))} className="min-h-12 rounded-controle border border-borda bg-superficie px-4 text-lg font-bold">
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
