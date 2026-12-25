import { env } from "cloudflare:workers";
import { useEffect, useRef, useState } from "react";
import { data, Link, redirect, useFetcher } from "react-router";

import { estadoDosAvisos, type EstadoDosAvisos, navegadorSuportaPush } from "../pwa/avisos";
import type { EstadoLocalDosAvisos } from "../pwa/avisos-local";
import { usePlataforma } from "../pwa/navegador";
import { apiDoUsuario } from "../servidor/deste-ambiente";
import { exigirSessao } from "../servidor/guarda";
import {
  cookieDoAparelho,
  cookieDoAparelhoCancelado,
  cookiesDoRegistroDoAparelho,
  lerConfigDoPush,
  lerRegistroParaRemocao,
  marcaValida,
  registrarAparelho,
  removerAparelho,
  situacaoDoAparelho,
  tokenValido,
} from "../servidor/push";
import { ehPedidoSeguro } from "../servidor/sessao";
import { textos } from "../textos/pt-BR";
import type { Route } from "./+types/avisos";

const t = textos.pwa.avisos;
const PRAZO_MS = 20_000;
const ENVIO = { method: "post", action: "/avisos" } as const;
const carregarLocal = () => import("../pwa/avisos-local");

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const situacao = await situacaoDoAparelho(request, sessao.usuarioId);
  return {
    config: lerConfigDoPush(env),
    registrado: situacao.ativo,
    legado: situacao.legado,
    trocarConta: situacao.trocarConta ? situacao.marca : null,
  };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const formulario = await request.formData();
  const intencao = formulario.get("intencao");
  const seguro = ehPedidoSeguro(request);

  if (intencao === "soltar_conta") {
    const marca = formulario.get("marca");
    if (!marcaValida(marca)) return { ok: true as const };
    const situacao = await situacaoDoAparelho(request, sessao.usuarioId);
    if (situacao.trocarConta && situacao.marca === marca) {
      return data({ ok: true as const }, { headers: { "Set-Cookie": cookieDoAparelhoCancelado(marca, seguro) } });
    }
    return { ok: true as const };
  }

  if (intencao === "desligar" || intencao === "remover_pendente") {
    const registro = lerRegistroParaRemocao(request, formulario.get("marca"));
    if (!registro) return { ok: true as const };
    if ((await removerAparelho(apiDoUsuario(sessao), registro.token)) === null) return { ok: false as const };
    const cabecalho = registro.marca ? cookieDoAparelhoCancelado(registro.marca, seguro) : cookieDoAparelho(null, seguro);
    return data({ ok: true as const }, { headers: { "Set-Cookie": cabecalho } });
  }

  const token = formulario.get("token_fcm");
  if (!tokenValido(token)) return { ok: false as const };
  const brutoMarca = formulario.get("marca");
  const marca = marcaValida(brutoMarca) ? brutoMarca : null;
  const resultado = await registrarAparelho(apiDoUsuario(sessao), token);
  if (!resultado.ok && resultado.motivo === "sem_sessao") throw redirect("/entrar");
  if (!resultado.ok) return { ok: false as const };

  const cabecalhos = new Headers();
  for (const linha of await cookiesDoRegistroDoAparelho({ token, marca, usuarioId: sessao.usuarioId, seguro })) {
    cabecalhos.append("Set-Cookie", linha);
  }
  return data({ ok: true as const }, { headers: cabecalhos });
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
/** Item 6.1: push no navegador. O estado local (IndexedDB + SW) decide; o servidor acompanha por marca. */
export default function Avisos({ loaderData }: Route.ComponentProps) {
  const { config, legado, trocarConta } = loaderData;
  const plataforma = usePlataforma();
  const envioRegistro = useFetcher<typeof action>({ key: "avisos-registro" });
  const envioRemocao = useFetcher<typeof action>({ key: "avisos-remocao" });
  const [local, setLocal] = useState<EstadoLocalDosAvisos | null>(null);
  const [permissao, setPermissao] = useState<NotificationPermission>("default");
  const [falha, setFalha] = useState<"falhou" | "demorou" | "falhouDesligar" | "demorouDesligar" | null>(null);
  const [fazendo, setFazendo] = useState<"ligar" | "desligar" | null>(null);
  const emVooRegistro = useRef<{ geracao: number; marca: string; renovando: boolean } | null>(null);
  const emVooRemocao = useRef<string | null>(null);
  const ultimaGeracaoLocal = useRef(0);
  const renovou = useRef(false);
  const prazo = useRef<ReturnType<typeof setTimeout>>(undefined);
  const ativo = useRef(true);

  useEffect(() => {
    ativo.current = true;
    return () => {
      ativo.current = false;
      clearTimeout(prazo.current);
    };
  }, []);

  const suporta = plataforma ? navegadorSuportaPush() : false;
  const esperaLocal = Boolean(config && plataforma && plataforma !== "embutido" && plataforma !== "iphone" && suporta);
  const estado: EstadoDosAvisos | null =
    !plataforma || (esperaLocal && local === null)
      ? null
      : estadoDosAvisos({
          temConfig: config !== null,
          suporta,
          plataforma,
          permissao,
          registrado: local?.ligado === true,
          pendencia: local?.pendencia ?? null,
        });

  function enviarRemocao(marca: string) {
    emVooRemocao.current = marca;
    void envioRemocao.submit({ intencao: "remover_pendente", marca }, ENVIO);
  }

  async function concluirCancelamento(geracao: number, remocao: string | null) {
    clearTimeout(prazo.current);
    setFazendo("desligar");
    let expirou = false;
    prazo.current = setTimeout(() => {
      expirou = true;
      if (!ativo.current || ultimaGeracaoLocal.current !== geracao) return;
      setFazendo((atual) => (atual === "desligar" ? null : atual));
      setFalha("demorouDesligar");
    }, PRAZO_MS);

    const local = await carregarLocal();
    const cancelou = await local.cancelarAssinaturaLocal();
    if (!cancelou) {
      clearTimeout(prazo.current);
      if (ativo.current && !expirou && ultimaGeracaoLocal.current === geracao) {
        setFazendo(null);
        setFalha("falhouDesligar");
      }
      return;
    }

    const concluido = await local.concluirPendenciaDesligar(geracao);
    clearTimeout(prazo.current);
    if (!concluido) {
      const atual = await local.lerEstadoLocal();
      if (!ativo.current) return;
      ultimaGeracaoLocal.current = atual.geracao;
      setLocal(atual);
      if (atual.pendencia !== "desligar") setFazendo((f) => (f === "desligar" ? null : f));
      return;
    }
    local.avisarAbas();
    if (!ativo.current) return;
    ultimaGeracaoLocal.current = concluido.geracao;
    setLocal(concluido);
    setFazendo(null);
    setFalha(null);
    const marca = concluido.remocaoPendente ?? remocao;
    if (marca) enviarRemocao(marca);
  }

  async function sincronizarDaIdb() {
    if (!esperaLocal) return;
    const { lerEstadoLocal } = await carregarLocal();
    const lido = await lerEstadoLocal();
    if (!ativo.current) return;
    const geracaoMudou = lido.geracao !== ultimaGeracaoLocal.current;
    ultimaGeracaoLocal.current = lido.geracao;
    setLocal(lido);
    setPermissao(Notification.permission);
    if (lido.pendencia === "desligar") void concluirCancelamento(lido.geracao, lido.remocaoPendente);
    else {
      if (lido.ligado || geracaoMudou) setFazendo(null);
      else setFazendo((f) => (f === "desligar" ? null : f));
      if (lido.remocaoPendente && !emVooRemocao.current) enviarRemocao(lido.remocaoPendente);
    }
  }

  useEffect(() => {
    if (!esperaLocal) return;
    let cancelado = false;
    let canal: BroadcastChannel | null = null;
    setPermissao(Notification.permission);
    void carregarLocal().then(({ acertarAvisosNaEntrada, BANCO_AVISOS }) => {
      if (!cancelado && typeof BroadcastChannel === "function") {
        try {
          canal = new BroadcastChannel(BANCO_AVISOS);
          canal.onmessage = () => void sincronizarDaIdb();
        } catch {
          canal = null;
        }
      }
      return acertarAvisosNaEntrada({ trocarConta: trocarConta ?? undefined, migrarLegado: legado });
    }).then((lido) => {
      if (cancelado || !lido) return;
      ultimaGeracaoLocal.current = lido.geracao;
      setLocal(lido);
      setPermissao(Notification.permission);
      if (lido.pendencia === "desligar") return void concluirCancelamento(lido.geracao, lido.remocaoPendente);
      if (lido.remocaoPendente) enviarRemocao(lido.remocaoPendente);
      if (lido.ligado && Notification.permission === "granted" && !renovou.current) void renovar();
    });
    const aoFocar = () => {
      if (document.visibilityState !== "hidden") void sincronizarDaIdb();
    };
    window.addEventListener("focus", aoFocar);
    document.addEventListener("visibilitychange", aoFocar);
    return () => {
      cancelado = true;
      window.removeEventListener("focus", aoFocar);
      document.removeEventListener("visibilitychange", aoFocar);
      canal?.close();
    };
  }, [esperaLocal, legado, trocarConta]);

  useEffect(() => {
    if (envioRegistro.state !== "idle" || emVooRegistro.current === null) return;
    const envio = emVooRegistro.current;
    emVooRegistro.current = null;
    const resposta = envioRegistro.data;
    void (async () => {
      const local = await carregarLocal();
      if (resposta?.ok) {
        const confirmado = await local.confirmarLigado(envio.geracao, envio.marca);
        if (confirmado) {
          local.avisarAbas();
          if (!ativo.current) return;
          ultimaGeracaoLocal.current = confirmado.geracao;
          setLocal(confirmado);
          if (!envio.renovando) {
            clearTimeout(prazo.current);
            setFazendo(null);
            setFalha(null);
          }
          if (confirmado.remocaoPendente) enviarRemocao(confirmado.remocaoPendente);
          return;
        }
        // Geração mudou enquanto a rede respondia: limpa no servidor pela marca e mantém desligado no navegador.
        const marcado = await local.marcarRemocaoTardia(envio.marca);
        const lido = await local.lerEstadoLocal();
        if (!lido.ligado && lido.marca === null) void local.cancelarAssinaturaLocal();
        if (ativo.current && marcado) setLocal(marcado);
        enviarRemocao(envio.marca);
        return;
      }
      if (envio.renovando || !ativo.current || !(await local.geracaoAindaValida(envio.geracao))) return;
      clearTimeout(prazo.current);
      setFazendo((atual) => (atual === "ligar" ? null : atual));
      setFalha((atual) => (atual === "demorou" ? "demorou" : "falhou"));
    })();
  }, [envioRegistro.state, envioRegistro.data]);

  useEffect(() => {
    if (envioRemocao.state !== "idle" || emVooRemocao.current === null) return;
    const marca = emVooRemocao.current;
    emVooRemocao.current = null;
    if (!envioRemocao.data?.ok) return;
    void carregarLocal()
      .then(({ concluirRemocaoLocal }) => concluirRemocaoLocal(marca))
      .then((atualizado) => {
        if (ativo.current && atualizado) setLocal(atualizado);
      });
  }, [envioRemocao.state, envioRemocao.data]);

  async function ligar() {
    if (!config || !suporta) return;
    setFalha(null);
    if (Notification.permission !== "granted") {
      const escolha = await Notification.requestPermission();
      setPermissao(escolha);
      if (escolha !== "granted") return;
    }
    const local = await carregarLocal();
    const inicio = await local.iniciarGeracaoParaLigar();
    if (!inicio) return void sincronizarDaIdb();
    ultimaGeracaoLocal.current = inicio.geracao;
    setFazendo("ligar");
    clearTimeout(prazo.current);
    prazo.current = setTimeout(() => {
      if (!ativo.current || ultimaGeracaoLocal.current !== inicio.geracao) return;
      setFazendo((atual) => (atual === "ligar" ? null : atual));
      setFalha("demorou");
    }, PRAZO_MS);

    try {
      const { tirarToken } = await import("../pwa/token-do-push");
      const token = await tirarToken(config);
      if (!(await local.geracaoAindaValida(inicio.geracao))) {
        const lido = await local.lerEstadoLocal();
        if (!lido.ligado && lido.marca === null) void local.cancelarAssinaturaLocal();
        return;
      }
      emVooRegistro.current = { geracao: inicio.geracao, marca: inicio.marca, renovando: false };
      void envioRegistro.submit({ intencao: "ligar", token_fcm: token, marca: inicio.marca }, ENVIO);
    } catch {
      if (!ativo.current || ultimaGeracaoLocal.current !== inicio.geracao || !(await local.geracaoAindaValida(inicio.geracao))) return;
      clearTimeout(prazo.current);
      setFazendo(null);
      setFalha("falhou");
    }
  }

  async function renovar() {
    if (!config || !suporta || renovou.current) return;
    renovou.current = true;
    const local = await carregarLocal();
    const preparo = await local.prepararRenovacao();
    if (!preparo) return;
    try {
      const { tirarToken } = await import("../pwa/token-do-push");
      const token = await tirarToken(config);
      if (!(await local.geracaoAindaValida(preparo.geracao, true))) {
        const lido = await local.lerEstadoLocal();
        if (!lido.ligado && lido.marca === null) void local.cancelarAssinaturaLocal();
        return;
      }
      emVooRegistro.current = { geracao: preparo.geracao, marca: preparo.marca, renovando: true };
      void envioRegistro.submit({ intencao: "ligar", token_fcm: token, marca: preparo.marca }, ENVIO);
    } catch {
      // Na renovação silenciosa, os avisos já estão ligados.
    }
  }

  async function desligar() {
    if (!config || !suporta) return;
    setFalha(null);
    const { iniciarDesligar, avisarAbas } = await carregarLocal();
    const { geracao, remocao } = await iniciarDesligar(legado);
    ultimaGeracaoLocal.current = geracao;
    avisarAbas();
    setLocal((atual) => ({ ...(atual ?? { ligado: false, geracao, marca: null, pendencia: "desligar", remocaoPendente: remocao }), ligado: false, geracao, marca: null, pendencia: "desligar", remocaoPendente: remocao }));
    await concluirCancelamento(geracao, remocao);
  }

  const ocupado = fazendo !== null;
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
            <button type="button" disabled={ocupado} onClick={() => void ligar()} className="min-h-12 rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao">
              {fazendo === "ligar" ? t.ligando : falha === "demorou" ? t.tentarDeNovo : t.ligar}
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
            <button type="button" disabled={ocupado} onClick={() => void desligar()} className="min-h-12 rounded-controle border border-borda bg-superficie px-4 text-lg font-bold">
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
