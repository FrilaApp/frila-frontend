/**
 * A página pública de denúncia de imagem íntima e de violência contra a mulher: sem conta e sem JavaScript. Desligada,
 * responde 404. Os grupos que dependem de uma marca abrem pelo CSS (`componentes/denuncia-urgente.tsx`).
 */
import { env } from "cloudflare:workers";
import { useEffect, useRef, useState } from "react";
import { data, Form, useNavigation } from "react-router";

import { CanaisDo180 } from "../componentes/canais-do-180";
import { Grupo } from "../componentes/denuncia-urgente";
import { emDuvida, EnvioEmDuvida, semDuvida } from "../componentes/envio-em-duvida";
import { ErroDoCampo, ErroGeral } from "../componentes/erro-de-formulario";
import { focarNoMeioDaTela } from "../componentes/foco-no-erro";
import { PRIVACIDADE } from "../paginas-publicas";
import { ambienteDoSupabase } from "../servidor/ambiente";
import { avisar, type CampoDoAviso, type ErrosDoAviso, lerValores, ONDE_ESTA, PERFIS, TAMANHOS, type Valores } from "../servidor/denuncia-sem-conta";
import { chavesDoIpDesteAmbiente, paginaSemContaLigada } from "../servidor/deste-ambiente";
import { IDADES, MOTIVOS_URGENTES, PAPEIS, REPRESENTACOES } from "../servidor/profissional/moderacao";
import { denunciaSemConta as t } from "../textos/denuncia-sem-conta";
import { denunciaUrgente as u } from "../textos/denuncia-urgente";
import { envioEmDuvida } from "../textos/envio-em-duvida";
import { textos } from "../textos/pt-BR";
import type { Route } from "./+types/denunciar-imagem-intima";

export const handle = { duvidaSemResposta: true };

/** Sem `noindex`: ligada, a página tem de ser achada; desligada, é 404. */
export function meta() {
  return [{ title: t.tituloDaAba }];
}

function soLigada() {
  if (!paginaSemContaLigada()) throw data(null, { status: 404 });
}

export function loader() {
  soLigada();
  return { envio: crypto.randomUUID() };
}

export async function action({ request }: Route.ActionArgs) {
  soLigada();
  const formulario = await request.formData();
  const lido = String(formulario.get("envio") ?? "");
  const envio = /^[0-9a-f-]{36}$/.test(lido) ? lido : crypto.randomUUID();
  const valores = lerValores(formulario);
  const origem = { visitante: request.headers.get("CF-Connecting-IP"), chaves: chavesDoIpDesteAmbiente() };
  const resultado = await avisar(ambienteDoSupabase(env), origem, envio, valores);
  if (resultado.tipo === "recebido") return { ...resultado, envio };
  // Sem JavaScript a página vem de novo com o que foi marcado e os campos curtos. O relato nunca volta.
  const semRelato = { ...valores };
  delete semRelato.relato;
  return { ...resultado, envio, ...(new URL(request.url).pathname.endsWith(".data") ? {} : { valores: semRelato }) };
}

const link = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const ESCONDE = "supports-[selector(:has(*))]:hidden";
const AUTOCOMPLETAR: Partial<Record<CampoDoAviso, string>> = { nome: "name", email: "email" };

/** `maxLength` não vai: ele corta o que se cola sem avisar. O teto é conferido no envio, com o erro no campo. */
function Campo({ nome, rotulo, ajuda, valor, erro, tipo = "text", linhas, obrigatorio }: { nome: keyof typeof TAMANHOS; rotulo: string; ajuda?: string; valor?: string; erro?: string; tipo?: string; linhas?: number; obrigatorio?: boolean }) {
  const comuns = {
    id: nome,
    name: nome,
    defaultValue: valor,
    required: obrigatorio,
    minLength: TAMANHOS[nome][0] || undefined,
    autoComplete: AUTOCOMPLETAR[nome],
    "aria-invalid": erro ? true : undefined,
    "aria-describedby": [ajuda ? `ajuda-${nome}` : "", erro ? `erro-${nome}` : ""].join(" ").trim() || undefined,
    className: "w-full rounded-controle border border-borda bg-superficie p-3 text-lg",
  };
  return (
    <div className="flex flex-col gap-2">
      <label htmlFor={nome} className="font-semibold">
        {rotulo}
      </label>
      {ajuda ? (
        <p id={`ajuda-${nome}`} className="text-sm text-tinta-suave">
          {ajuda}
        </p>
      ) : null}
      {linhas ? <textarea rows={linhas} {...comuns} /> : <input type={tipo} {...comuns} />}
      {erro ? <ErroDoCampo id={`erro-${nome}`}>{erro}</ErroDoCampo> : null}
    </div>
  );
}

function fraseDoErro(erros: ErrosDoAviso, campo: CampoDoAviso) {
  const erro = erros[campo];
  if (!erro) return undefined;
  const [minimo, maximo] = (TAMANHOS as Partial<Record<CampoDoAviso, readonly [number, number]>>)[campo] ?? [0, 0];
  return t.erros[erro].replace("{n}", String(erro === "curto" ? minimo : maximo));
}

/** O protocolo fica num trecho que um toque seleciona inteiro, para copiar. */
function Recibo({ frase, protocolo }: { frase: string; protocolo: string }) {
  const [antes, depois] = frase.split("{protocolo}");
  return (
    <>
      {antes}
      <span className="select-all font-bold">{protocolo}</span>
      {depois}
    </>
  );
}

export default function DenunciarImagemIntima({ loaderData, actionData }: Route.ComponentProps) {
  const enviando = useNavigation().state !== "idle";
  const certa = semDuvida(actionData);
  // O número da página não muda enquanto ela está aberta: é o que faz o envio repetido ser o mesmo.
  const [envio] = useState(actionData?.envio ?? loaderData.envio);
  const valores: Valores = (actionData && "valores" in actionData ? actionData.valores : undefined) ?? {};
  const erros: ErrosDoAviso = certa?.tipo === "confira" ? certa.erros : {};
  const erro = (campo: CampoDoAviso) => fraseDoErro(erros, campo);
  const recebido = certa?.tipo === "recebido" ? certa : null;
  const semJavaScript = certa && "valores" in certa;
  // O botão fica lá embaixo e o recibo toma o lugar do formulário: o foco vai até ele.
  const recibo = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (recebido && recibo.current) focarNoMeioDaTela(recibo.current);
  }, [recebido]);
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="titulo-inteiro font-titulo text-3xl font-bold">{t.titulo}</h1>
      <section className="flex flex-col gap-2 rounded-cartao border border-borda bg-superficie p-4">
        <p className="font-semibold">{u.emPerigo}</p>
        <p className="flex flex-wrap gap-4">
          <a href="tel:190" className={link}>
            {textos.profissional.moderacao.ligar190}
          </a>
          <a href="tel:180" className={link}>
            {textos.profissional.moderacao.ligar180}
          </a>
          <CanaisDo180 className={link} />
        </p>
      </section>
      {recebido ? (
        <div ref={recibo} role="status" tabIndex={-1} autoFocus className="font-semibold">
          <p className="break-words">
            <Recibo frase={recebido.menor ? u.comSim.replace("{situacao} ", "") : t.recibo} protocolo={recebido.protocolo} />
          </p>
        </div>
      ) : (
        <>
          <p>{t.intro}</p>
          {certa?.tipo === "confira" ? (
            <ErroGeral focar={certa}>
              <p>{t.confira}</p>
              {semJavaScript ? <p>{textos.profissional.moderacao.relatoDeNovo}</p> : null}
            </ErroGeral>
          ) : null}
          {certa?.tipo === "falha" ? (
            <ErroGeral titulo={envioEmDuvida.titulo} focar={certa}>
              <p>{t.falha}</p>
              {semJavaScript ? <p>{textos.profissional.moderacao.relatoDeNovo}</p> : null}
            </ErroGeral>
          ) : null}
          <EnvioEmDuvida resposta={actionData} frase={t.falha} />
          {certa?.tipo === "falha" || emDuvida(actionData) ? (
            <a href="mailto:suporte@frilabr.com" className={link}>
              {textos.contratanteModeracao.escreverAoSuporte}
            </a>
          ) : null}
          <Form method="post" className="group/denuncia flex flex-col gap-5">
            <input type="hidden" name="envio" value={envio} />
            <Grupo nome="motivo" titulo={t.motivo} valores={MOTIVOS_URGENTES} rotulos={u.motivos} marcado={valores.motivo} obrigatorio erro={erro("motivo")} />
            <Grupo nome="conteudo" titulo={u.oQue} ajuda={t.ajudaDoConteudo} valores={ONDE_ESTA} rotulos={{ ...u.conteudos, nao_sei: t.naoSei }} marcado={valores.conteudo} erro={erro("conteudo")} />
            <Grupo nome="papel" titulo={u.quemE} valores={PAPEIS} rotulos={t.papeis} marcado={valores.papel} obrigatorio erro={erro("papel")} />
            <div className={`flex flex-col gap-2 ${ESCONDE} group-has-[[data-abre=quem]:checked]/denuncia:flex`}>
              <Grupo nome="representacao" titulo={u.comoRepresenta} valores={REPRESENTACOES} rotulos={u.representacoes} marcado={valores.representacao} erro={erro("representacao")} />
            </div>
            <Grupo nome="parece_menor" titulo={u.idade} ajuda={u.ajudaDaIdade} valores={IDADES} rotulos={u.idades} marcado={valores.parece_menor} erro={erro("parece_menor")} />
            <Campo nome="nome" rotulo={t.nome} ajuda={t.ajudaDoNome} valor={valores.nome} erro={erro("nome")} obrigatorio />
            <Campo nome="email" rotulo={t.email} ajuda={t.ajudaDoEmail} tipo="email" valor={valores.email} erro={erro("email")} obrigatorio />
            <Grupo nome="perfil_tipo" titulo={t.perfilTipo} valores={PERFIS} rotulos={t.perfis} marcado={valores.perfil_tipo} erro={erro("perfil_tipo")} />
            <Campo nome="perfil_nome" rotulo={t.perfilNome} ajuda={t.ajudaDoPerfilNome} valor={valores.perfil_nome} erro={erro("perfil_nome")} />
            <Campo nome="regiao" rotulo={t.regiao} valor={valores.regiao} erro={erro("regiao")} />
            <Campo nome="link" rotulo={t.link} valor={valores.link} erro={erro("link")} />
            <Campo nome="relato" rotulo={t.relato} ajuda={t.ajudaDoRelato} erro={erro("relato")} linhas={6} obrigatorio />
            <div className={`block ${ESCONDE} group-has-[[data-abre=recado]:checked]/denuncia:block`}>
              <p className="font-semibold">{u.poucaGente}</p>
            </div>
            <p className="text-sm text-tinta-suave">
              {t.usoDosDados}{" "}
              <a href={PRIVACIDADE} target="_blank" rel="noreferrer" className="underline underline-offset-4">
                {t.politica}
              </a>
              .
            </p>
            <button type="submit" disabled={enviando} className="min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60">
              {enviando ? t.enviando : t.enviar}
            </button>
          </Form>
        </>
      )}
    </main>
  );
}
