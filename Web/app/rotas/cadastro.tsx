import { useState } from "react";
import { FraseDeFalha } from "../componentes/frase-de-falha";
import { TentarDeNovo } from "../componentes/tentar-de-novo";
import { EnvioEmDuvida, semDuvida } from "../componentes/envio-em-duvida";
import { ErroDoCampo, ErroGeral } from "../componentes/erro-de-formulario";
import { useFocoNoErro } from "../componentes/foco-no-erro";
import { FormDeSair } from "../componentes/form-de-sair";
import { PRIVACIDADE, TERMOS } from "../paginas-publicas";
import { semRepetir } from "../servidor/sessao";
import { formatoDocumentoValido, normalizarDocumento, mascararDocumento } from "../servidor/documento";
import { Form, Link, redirect, useNavigation } from "react-router";

import { type CampoDoCadastro, criarConta, lerMinhaConta, type Perfil } from "../servidor/conta";
import { apiDoUsuario, authDesteAmbiente } from "../servidor/deste-ambiente";
import { registrarEvento } from "../servidor/eventos";
import { exigirSessao } from "../servidor/guarda";
import { acompanharEnvio } from "../servidor/sem-resposta";
import { duvidaNaConta } from "../textos/envio-em-duvida-pessoa";
import { textos } from "../textos/pt-BR";
import { VERSAO_DA_WEB, VERSAO_DOS_TERMOS } from "../versao";
import type { Route } from "./+types/cadastro";

type Campo = Exclude<CampoDoCadastro, "termos_versao"> | "aceite";
type Erros = Partial<Record<Campo, string>> & { geral?: string };
type Valores = { perfil: string; nome: string; nascimento: string };
type Retorno = { erros: Erros; valores: Valores };

const t = textos.cadastro;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** A conta pode ter sido criada sem a resposta chegar. */
export const handle = { duvidaSemResposta: true };

export async function loader({ context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const conta = await lerMinhaConta(apiDoUsuario(sessao));
  if (conta.estado === "ok") {
    throw redirect("/");
  }
  // A versão dos termos vai no formulário: o aceite grava a versão que a pessoa viu, não a deste deploy.
  return { documentoLigado: authDesteAmbiente()?.documentoLigado === true, email: sessao.email, indisponivel: conta.estado === "indisponivel", termosVersao: VERSAO_DOS_TERMOS, ...semRepetir(sessao) };
}

export async function action({ request, context }: Route.ActionArgs): Promise<Retorno> {
  const sessao = exigirSessao(context);
  const formulario = await request.formData();
  const valores: Valores = {
    perfil: String(formulario.get("perfil") ?? ""),
    nome: String(formulario.get("nome") ?? "").trim().replace(/\s+/g, " "),
    nascimento: String(formulario.get("nascimento") ?? ""),
  };

  // Aqui só se confere se dá para montar o pedido. A regra (idade, nome aceito, versão dos termos) é do servidor.
  const erros: Erros = {};
  const documentoLigado = authDesteAmbiente()?.documentoLigado === true;
  const documento = String(formulario.get("documento") ?? "");
  const perfil = valores.perfil === "profissional" || valores.perfil === "contratante" ? (valores.perfil as Perfil) : null;
  if (documentoLigado && valores.perfil === "profissional" && !formatoDocumentoValido(documento, true)) erros.documento = textos.documento.erros.documento_invalido;
  if (!perfil) erros.perfil = t.erros.perfil;
  if (valores.nome.length < 2) erros.nome = t.erros.nomeObrigatorio;
  if (!/^\d{4}-\d{2}-\d{2}$/.test(valores.nascimento)) erros.nascimento = t.erros.nascimentoObrigatorio;
  if (formulario.get("aceite") !== "sim") erros.aceite = t.erros.aceite;
  // Termos mudaram depois que a página abriu (ou a versão não veio): não grava; a tela volta com os atuais.
  else if (formulario.get("termos_versao") !== VERSAO_DOS_TERMOS) erros.aceite = t.erros.termosMudaramNaTela;
  if (!perfil || Object.keys(erros).length > 0) {
    return { erros, valores };
  }

  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const resultado = await criarConta(envio.api, {
    perfil,
    nome: valores.nome,
    nascimento: valores.nascimento,
    termos_versao: VERSAO_DOS_TERMOS,
    ...(documentoLigado && perfil === "profissional" ? { documento: normalizarDocumento(documento), plataforma: "web" as const, versao_app: VERSAO_DA_WEB } : {}),
  });
  if (resultado.ok || resultado.motivo === "ja_existe") {
    if (resultado.ok) registrarEvento(sessao, "cadastro_concluido");
    throw redirect("/");
  }
  if (resultado.motivo === "sem_sessao") {
    throw redirect("/entrar");
  }
  if (resultado.motivo === "documento_ja_em_uso" || resultado.motivo === "documento_invalido") {
    return envio.comDuvida({ erros: { documento: textos.documento.erros[resultado.motivo] }, valores });
  }
  if (resultado.motivo === "menor_de_idade") {
    return envio.comDuvida({ erros: { nascimento: t.erros.menorDeIdade }, valores });
  }
  if (resultado.motivo === "campo") {
    const doServidor: Record<CampoDoCadastro, Erros> = {
      documento: { documento: textos.documento.erros.documento_invalido },
      perfil: { perfil: t.erros.perfil },
      nome: { nome: resultado.tipo === "obrigatorio" ? t.erros.nomeObrigatorio : t.erros.nomeInvalido },
      nascimento: { nascimento: resultado.tipo === "obrigatorio" ? t.erros.nascimentoObrigatorio : t.erros.nascimentoInvalido },
      termos_versao: { geral: t.erros.termosDesatualizados },
    };
    return envio.comDuvida({ erros: doServidor[resultado.campo], valores });
  }
  return envio.comDuvida({ erros: { geral: t.erros.indisponivel }, valores });
}

const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoRotulo = "flex flex-col gap-2 font-semibold";

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function Cadastro({ loaderData, actionData }: Route.ComponentProps) {
  const enviando = useNavigation().state !== "idle";
  const erros = semDuvida(actionData)?.erros ?? {};
  const valores = actionData?.valores ?? { perfil: "", nome: "", nascimento: "" };

  const formulario = useFocoNoErro(actionData);
  const [perfilEscolhido, escolherPerfil] = useState(valores.perfil);

  return (
    <main className="mx-auto flex min-h-dvh max-w-md flex-col justify-center gap-6 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      <p className="text-tinta-suave">
        {t.corpo} <strong className="wrap-anywhere text-tinta">{loaderData.email ?? textos.conta.semEmail}</strong>.
      </p>
      {loaderData.indisponivel ? <p role="status"><FraseDeFalha frase={t.contaIndisponivel} /></p> : null}
      {loaderData.indisponivel ? <TentarDeNovo /> : null}

      <Form ref={formulario} method="post" className="flex flex-col gap-5" noValidate>
        <input type="hidden" name="termos_versao" value={loaderData.termosVersao} />
        <EnvioEmDuvida resposta={actionData} frase={duvidaNaConta.cadastro} para="tela" />
        <ErroGeral id="erro-geral">{erros.geral}</ErroGeral>

        <fieldset className="flex flex-col gap-2" aria-describedby={erros.perfil ? "erro-perfil" : "ajuda-perfil"}>
          <legend className="font-semibold">{t.perfil}</legend>
          <p id="ajuda-perfil" className="text-sm text-tinta-suave">
            {t.ajudaDoPerfil}
          </p>
          {(["contratante", "profissional"] as const).map((opcao) => (
            <label key={opcao} className="flex min-h-12 items-center gap-3 rounded-controle border border-borda bg-superficie px-4">
              <input type="radio" name="perfil" value={opcao} defaultChecked={valores.perfil === opcao} onChange={() => escolherPerfil(opcao)} className="size-5" required />
              <span>
                <strong>{textos.conta.perfil[opcao]}</strong>: {t.opcoesDoPerfil[opcao]}
              </span>
            </label>
          ))}
          <ErroDoCampo id="erro-perfil">{erros.perfil}</ErroDoCampo>
        </fieldset>

        {loaderData.documentoLigado && perfilEscolhido === "profissional" ? (
          <label className={classeDoRotulo} htmlFor="documento">
            {textos.documento.cpf}
            <input id="documento" name="documento" type="text" inputMode="numeric" autoComplete="off" required className={classeDoCampo}
              onBlur={(evento) => { evento.currentTarget.value = mascararDocumento(evento.currentTarget.value); }} aria-invalid={Boolean(erros.documento)} aria-describedby={erros.documento ? "erro-documento" : undefined} />
            <ErroDoCampo id="erro-documento">{erros.documento}</ErroDoCampo>
            {erros.documento === textos.documento.erros.documento_ja_em_uso ? <a href="mailto:suporte@frilabr.com" className="underline">{textos.documento.suporte}</a> : null}
          </label>
        ) : null}

        <label className={classeDoRotulo} htmlFor="nome">
          {t.nome}
          <input
            id="nome"
            name="nome"
            type="text"
            autoComplete="name"
            required
            defaultValue={valores.nome}
            aria-invalid={erros.nome ? true : undefined}
            aria-describedby={erros.nome ? "erro-nome" : undefined}
            className={classeDoCampo}
          />
          <ErroDoCampo id="erro-nome">{erros.nome}</ErroDoCampo>
        </label>

        <label className={classeDoRotulo} htmlFor="nascimento">
          {t.nascimento}
          <span id="ajuda-nascimento" className="text-sm font-normal text-tinta-suave">
            {t.ajudaDoNascimento}
          </span>
          <input
            id="nascimento"
            name="nascimento"
            type="date"
            autoComplete="bday"
            required
            defaultValue={valores.nascimento}
            aria-invalid={erros.nascimento ? true : undefined}
            aria-describedby={erros.nascimento ? "erro-nascimento ajuda-nascimento" : "ajuda-nascimento"}
            className={classeDoCampo}
          />
          <ErroDoCampo id="erro-nascimento">{erros.nascimento}</ErroDoCampo>
        </label>

        <div className="flex flex-col gap-2">
          <label className="flex min-h-12 items-start gap-3">
            <input
              // Versão nova dos termos: o aceite volta desmarcado.
              key={loaderData.termosVersao}
              type="checkbox"
              name="aceite"
              value="sim"
              required
              className="mt-1 size-5 shrink-0"
              aria-describedby={erros.aceite ? "erro-aceite links-dos-termos" : "links-dos-termos"}
            />
            <span>{t.aceite}</span>
          </label>
          <p id="links-dos-termos" className="text-sm text-tinta-suave">
            <a href={TERMOS} target="_blank" rel="noreferrer" className="underline underline-offset-4">
              {textos.entrar.linkDosTermos}
            </a>{" "}
            ·{" "}
            <a href={PRIVACIDADE} target="_blank" rel="noreferrer" className="underline underline-offset-4">
              {textos.entrar.linkDaPrivacidade}
            </a>{" "}
            {t.abreEmOutraAba}
          </p>
          <ErroDoCampo id="erro-aceite">{erros.aceite}</ErroDoCampo>
        </div>

        <button type="submit" disabled={enviando} className={classeDoBotao}>
          {enviando ? t.enviando : t.criar}
        </button>
      </Form>

      <FormDeSair>
        <button type="submit" className="min-h-11 font-semibold underline underline-offset-4">
          {t.sairEUsarOutroEmail}
        </button>
      </FormDeSair>
      {/* Quem para aqui também precisa poder excluir a conta, que já existe desde a entrada. */}
      <Link to="/conta#excluir" className="min-h-11 font-semibold underline underline-offset-4">
        {t.excluirConta}
      </Link>
    </main>
  );
}
