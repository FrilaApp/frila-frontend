import { env } from "cloudflare:workers";
import { useEffect, useRef, useState } from "react";
import { Link, useNavigate } from "react-router";

import { CANAL_DOS_AVISOS, conferir, desligar, lerAssinatura, ligar, type Situacao } from "../pwa/assinatura";
import { estadoDosAvisos, type EstadoDosAvisos, navegadorSuportaPush } from "../pwa/avisos";
import { usePlataforma } from "../pwa/navegador";
import { exigirSessao } from "../servidor/guarda";
import { lerConfigDoPush } from "../servidor/push";
import { textos } from "../textos/pt-BR";
import type { Route } from "./+types/avisos";

const t = textos.pwa.avisos;

/** Do toque (ou da permissão dada) até a resposta. Solta a tela; a operação continua na vez dela. */
const PRAZO_MS = 20_000;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ context }: Route.LoaderArgs) {
  exigirSessao(context);
  // A config do app web do Firebase é pública (o navegador precisa dela para tirar o token).
  return { config: lerConfigDoPush(env) };
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
/** Item 6.1: push no navegador. A tela mostra o que a assinatura e o servidor dizem (`pwa/assinatura.ts`). */
export default function Avisos({ loaderData }: Route.ComponentProps) {
  const { config } = loaderData;
  const plataforma = usePlataforma();
  const navigate = useNavigate();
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

  function mostrar(resposta: Situacao | null) {
    if (resposta === "sem_sessao") return void navigate("/entrar");
    // Sem resposta do servidor, o que já estava confirmado continua.
    setSituacao((antes) => resposta ?? (antes === "ligado" ? antes : "duvida"));
    // A falha some quando o que ela negava aconteceu (aqui ou em outra aba).
    setFalha((antes) => (antes && resposta === (antes.endsWith("Desligar") ? "desligado" : "ligado") ? null : antes));
  }

  async function pedir(qual: "ligar" | "conferir" | "desligar", operacao: () => Promise<Situacao | null>) {
    const esta = ++vez.current;
    let respondeu = false;
    setFazendo(qual);
    setFalha(null);
    const prazo = setTimeout(async () => {
      const sobrou = await lerAssinatura().catch(() => true);
      if (respondeu || esta !== vez.current) return;
      setFazendo(null);
      setSituacao(sobrou ? "duvida" : "desligado");
      if (qual !== "conferir") setFalha(qual === "ligar" ? "demorou" : "demorouDesligar");
    }, PRAZO_MS);
    const resposta = await operacao().catch(() => null);
    respondeu = true;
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
    await pedir("ligar", () => ligar(config!));
  }

  // Renova o registro uma vez por visita; ao voltar o foco ou mudar em outra aba, só confere.
  useEffect(() => {
    if (estado !== "pronto" || !config) return;
    void pedir("conferir", () => conferir(config, "registrar"));
    const reler = () => {
      const esta = vez.current;
      void conferir(config, "conferir").then((resposta) => {
        if (esta === vez.current) mostrar(resposta);
      });
    };
    const canal = new BroadcastChannel(CANAL_DOS_AVISOS);
    canal.onmessage = reler;
    window.addEventListener("focus", reler);
    return () => {
      vez.current++;
      canal.close();
      window.removeEventListener("focus", reler);
    };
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
      {estado === "pronto" && situacao === null ? <p role="status">{t.conferindo}</p> : null}
      {situacao === "desligado" ? (
        <>
          <p>{t.desligados}</p>
          <p>
            <button type="button" disabled={ocupado} onClick={() => void aoLigar()} className="min-h-12 rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao">
              {ocupado ? t.ligando : falha === "demorou" ? t.tentarDeNovo : t.ligar}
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
              <button type="button" disabled={ocupado} onClick={() => void pedir("conferir", () => conferir(config!, "registrar"))} className="min-h-12 rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao">
                {t.tentarDeNovo}
              </button>
            ) : null}
            <button type="button" disabled={ocupado} onClick={() => void pedir("desligar", desligar)} className="min-h-12 rounded-controle border border-borda bg-superficie px-4 text-lg font-bold">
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
