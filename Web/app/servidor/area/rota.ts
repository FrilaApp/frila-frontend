/**
 * A área restrita, do lado do Worker. Devolve `null` para tudo que deve parecer um endereço que não existe: área
 * desligada, ninguém entrou, caminho que não é dela, ou o servidor não confirmou que a pessoa é da lista (inclusive
 * quando ele não responde: sem confirmação, não se conta que a área existe).
 */
import { env } from "cloudflare:workers";
import type { RouterContextProvider } from "react-router";

import { textosDaArea } from "../../area/textos";
import { contextoDaSessao } from "../../contexto";
import { type AmbienteDoSupabase, ambienteDoSupabase } from "../ambiente";
import { areaDaEquipeLigada } from "../deste-ambiente";
import { chamarArea, type Entrada, type Fila, type Resposta } from "./chamar";
import { filaNaTela, type FilaNaTela } from "./fila";

export type DadosDaArea = { titulo: string } & (
  | { tela: "codigo"; reenviar: number }
  | { tela: "termo"; versao: string }
  | { tela: "fila"; fila: FilaNaTela | null }
);

export type RetornoDaArea = {
  passo?: "digitar";
  saiu?: true;
  erro?: "nao_saiu" | "limite" | "codigo_errado" | "marque" | "mudou" | "sem_resposta" | "sair_sem_resposta";
};

type Porta = { ambiente: AmbienteDoSupabase; acesso: string; entrada: Entrada };

/** Só passa quem o servidor confirma. A chamada conta como atividade, e só acontece por um toque ou uma página aberta. */
async function passarPelaPorta(context: Readonly<RouterContextProvider>, caminho: string): Promise<Porta | null> {
  const sessao = context.get(contextoDaSessao);
  if (!areaDaEquipeLigada() || caminho !== "equipe" || !sessao) return null;
  const ambiente = ambienteDoSupabase(env);
  if (!ambiente) return null;
  const entrada = await chamarArea<Entrada>(ambiente, sessao.acesso, "entrada");
  return entrada.tipo === "ok" ? { ambiente, acesso: sessao.acesso, entrada: entrada.dados } : null;
}

const foraDaArea = (resposta: Resposta<unknown>) => resposta.tipo === "recusa" && resposta.status === 404 && resposta.codigo === "NOT_FOUND";

export async function carregarArea(context: Readonly<RouterContextProvider>, caminho: string): Promise<DadosDaArea | null> {
  const porta = await passarPelaPorta(context, caminho);
  if (!porta) return null;
  const titulo = textosDaArea.tituloDaAba;
  const { entrada } = porta;
  if (entrada.precisa_codigo) return { titulo, tela: "codigo", reenviar: entrada.reenviar_em_segundos };
  if (!entrada.termo_aceito) return { titulo, tela: "termo", versao: entrada.termo_versao };
  const fila = await chamarArea<Fila>(porta.ambiente, porta.acesso, "fila");
  if (foraDaArea(fila)) return null;
  // A entrada pode ter vencido entre uma chamada e outra.
  if (fila.tipo === "recusa" && fila.detalhe === "precisa_codigo") return { titulo, tela: "codigo", reenviar: 0 };
  if (fila.tipo === "recusa" && fila.detalhe === "termo_pendente") return { titulo, tela: "termo", versao: entrada.termo_versao };
  return { titulo, tela: "fila", fila: fila.tipo === "ok" ? filaNaTela(fila.dados, new Date()) : null };
}

export async function agirNaArea(context: Readonly<RouterContextProvider>, caminho: string, formulario: FormData): Promise<RetornoDaArea | null> {
  const porta = await passarPelaPorta(context, caminho);
  if (!porta) return null;
  const { ambiente, acesso } = porta;
  const intencao = String(formulario.get("intencao") ?? "");

  if (intencao === "pedir_codigo") {
    const pedido = await chamarArea(ambiente, acesso, "codigo");
    if (foraDaArea(pedido)) return null;
    if (pedido.tipo === "ok") return { passo: "digitar" };
    if (pedido.tipo === "sem_resposta") return { erro: "sem_resposta" };
    return { erro: pedido.status === 429 ? "limite" : "nao_saiu" };
  }
  if (intencao === "confirmar_codigo") {
    const codigo = String(formulario.get("codigo") ?? "").replace(/\D/g, "");
    if (codigo.length !== 6) return { passo: "digitar", erro: "codigo_errado" };
    const feito = await chamarArea(ambiente, acesso, "codigo/confirmar", { codigo });
    if (foraDaArea(feito)) return null;
    if (feito.tipo === "ok") return {};
    if (feito.tipo === "sem_resposta") return { passo: "digitar", erro: "sem_resposta" };
    return { passo: "digitar", erro: feito.status === 429 ? "limite" : "codigo_errado" };
  }
  if (intencao === "aceitar_termo") {
    if (formulario.get("li") !== "sim") return { erro: "marque" };
    const feito = await chamarArea(ambiente, acesso, "termo", { termo_versao: String(formulario.get("versao") ?? "") });
    if (foraDaArea(feito)) return null;
    if (feito.tipo === "ok") return {};
    return { erro: feito.tipo === "sem_resposta" ? "sem_resposta" : "mudou" };
  }
  if (intencao === "sair") {
    const feito = await chamarArea(ambiente, acesso, "sair");
    if (foraDaArea(feito)) return null;
    return feito.tipo === "ok" ? { saiu: true } : { erro: "sair_sem_resposta" };
  }
  // "Continuar aqui": a chamada da porta já contou como atividade.
  return {};
}
