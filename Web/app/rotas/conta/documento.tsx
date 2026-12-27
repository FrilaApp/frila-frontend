import { Form, Link, redirect, useNavigation } from "react-router";

import { EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroDoCampo } from "../../componentes/erro-de-formulario";
import { FormDeSair } from "../../componentes/form-de-sair";
import { informarDocumento, lerMinhaConta } from "../../servidor/conta";
import { apiDoUsuario, authDesteAmbiente } from "../../servidor/deste-ambiente";
import { formatoDocumentoValido, normalizarDocumento, mascararDocumento } from "../../servidor/documento";
import { exigirSessao } from "../../servidor/guarda";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { duvidaNaConta } from "../../textos/envio-em-duvida-pessoa";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/documento";

const t = textos.documento;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** O documento pode ter entrado sem a resposta chegar. */
export const handle = { duvidaSemResposta: true };

export async function loader({ context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  if (authDesteAmbiente()?.documentoLigado !== true) throw redirect("/");
  const conta = await lerMinhaConta(apiDoUsuario(sessao));
  if (conta.estado === "sem_conta") throw redirect("/cadastro");
  if (conta.estado === "ok" && conta.faltaDocumento !== true) throw redirect("/");
  return { profissional: conta.estado === "ok" && conta.perfil === "profissional", indisponivel: conta.estado !== "ok" };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  if (authDesteAmbiente()?.documentoLigado !== true) throw redirect("/");
  const conta = await lerMinhaConta(apiDoUsuario(sessao));
  if (conta.estado !== "ok") return { erro: "indisponivel" as const };
  const documento = String((await request.formData()).get("documento") ?? "");
  if (!formatoDocumentoValido(documento, conta.perfil === "profissional")) return { erro: "documento_invalido" as const };
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const resultado = await informarDocumento(envio.api, normalizarDocumento(documento));
  if (resultado.ok) throw redirect("/");
  if (resultado.motivo === "sem_sessao") throw redirect("/entrar");
  if (resultado.motivo === "conta_suspensa") throw redirect("/conta/suspensa");
  return envio.comDuvida({ erro: resultado.motivo });
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício. Fabrício revisa depois.
export default function Documento({ loaderData, actionData }: Route.ComponentProps) {
  const enviando = useNavigation().state !== "idle";
  const erro = semDuvida(actionData)?.erro ?? (loaderData.indisponivel ? "indisponivel" : null);
  const mensagem = erro === "documento_ja_em_uso" ? (loaderData.profissional ? t.emUso.profissional : t.emUso.contratante) : erro ? t.erros[erro] : null;
  return (
    <main className="mx-auto flex min-h-dvh max-w-md flex-col justify-center gap-6 p-6">
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      <p>{loaderData.profissional || loaderData.indisponivel ? t.corpo : t.corpoContratante}</p>
      <EnvioEmDuvida resposta={actionData} frase={duvidaNaConta.documento} para="tela" />
      <Form method="post" className="flex flex-col gap-4" noValidate>
        <label className="flex flex-col gap-2 font-semibold" htmlFor="documento">
          {loaderData.profissional ? t.cpf : t.campo}
          <input id="documento" name="documento" type="text" autoComplete="off" inputMode={loaderData.profissional ? "numeric" : "text"}
            required maxLength={32} aria-invalid={Boolean(erro)} aria-describedby={erro ? "erro-documento" : undefined}
            onBlur={(evento) => { evento.currentTarget.value = mascararDocumento(evento.currentTarget.value); }}
            className="min-h-12 rounded-controle border border-borda bg-superficie px-4 text-lg" />
        </label>
        <ErroDoCampo id="erro-documento">{mensagem}</ErroDoCampo>
        {erro ? <a href="mailto:suporte@frilabr.com" className="min-h-11 font-semibold underline">{t.suporte}</a> : null}
        <button type="submit" disabled={enviando} className="min-h-12 rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao disabled:opacity-60">
          {enviando ? t.salvando : t.salvar}
        </button>
      </Form>
      <FormDeSair><button type="submit" className="min-h-11 font-semibold underline">{t.sair}</button></FormDeSair>
      <Link to="/conta" className="min-h-11 font-semibold underline">{t.excluir}</Link>
    </main>
  );
}
