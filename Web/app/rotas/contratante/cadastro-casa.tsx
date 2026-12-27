import { Form, Link, redirect, useNavigation } from "react-router";

import { EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ComCaixa, ErroDoCampo, ErroGeral } from "../../componentes/erro-de-formulario";
import { useFocoNoErro } from "../../componentes/foco-no-erro";
import { lerRegioes } from "../../servidor/contratante/busca";
import { type CampoDaCasa, cadastrarCasa, lerFormularioDaCasa, lerPonto, TIPOS, type ValoresDaCasa, valoresDoFormulario } from "../../servidor/contratante/cadastro-casa";
import { lerMinhasCasas } from "../../servidor/contratante/casa";
import { mascararDocumento } from "../../servidor/documento";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { duvidaNaCasa } from "../../textos/envio-em-duvida-casa";
import { contratanteCadastro } from "../../textos/contratante-cadastro";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/cadastro-casa";
import { PontoDaCasa } from "./ponto-da-casa";

const t = contratanteCadastro;
type Erros = Partial<Record<CampoDaCasa, string>> & { geral?: string };
/** As recusas cuja caixa leva algo além do texto: o suporte, ou o título próprio e o painel. */
/** Cadastrar grava: já no primeiro envio que cai, a tela diz para conferir no Painel. */
export const handle = { duvidaSemResposta: true };

type Recusa = "com_suporte" | "sem_confirmacao";

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const [casas, regioes] = await Promise.all([lerMinhasCasas(api), lerRegioes(api)]);
  if (casas.estado === "sem_sessao") throw redirect("/entrar");
  return {
    // Conta de profissional não cadastra casa (o servidor recusa com perfil_incompativel): a tela já avisa.
    perfilProfissional: casas.estado === "perfil_profissional",
    regioes: (regioes ?? []).map((regiao) => regiao.nome),
  };
}

const VAZIO: ValoresDaCasa = { nome: "", documento: "", tipo: "", endereco: "", regiao_administrativa: "", latitude: "", longitude: "" };

export async function action({ context, request }: Route.ActionArgs): Promise<{ erros: Erros; valores: ValoresDaCasa; recusa?: Recusa }> {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const valores = valoresDoFormulario(await request.formData());
  const volta = (erros: Erros, recusa?: Recusa) => ({ erros, valores, recusa });

  const regioes = await lerRegioes(api);
  if (!regioes) return volta({ geral: t.erros.indisponivel });
  const lido = lerFormularioDaCasa(valores, regioes.map((regiao) => regiao.nome));
  if (!lido.ok) {
    const erros: Erros = { geral: t.erros.temErro };
    for (const [campo, problema] of Object.entries(lido.erros) as Array<[CampoDaCasa, string]>) {
      erros[campo] = campo === "ponto" ? (problema === "fora_do_brasil" ? t.erros.fora_do_brasil : t.erros.sem_ponto) : t.erros[campo];
    }
    return volta(erros);
  }

  const resultado = await cadastrarCasa(api, lido.casa);
  if (resultado.ok) throw redirect(`/painel?casa=${resultado.casaId}`);
  if (resultado.motivo === "sem_sessao") throw redirect("/entrar");
  if (resultado.motivo === "documento_ja_cadastrado") {
    return volta({ geral: t.erros.documentoNaoAceito, documento: t.erros.documentoNaoAceitoNoCampo }, "com_suporte");
  }
  if (resultado.motivo === "limite_excedido") return volta({ geral: textos.documento.erros.limite_excedido });
  if (resultado.motivo === "sem_confirmacao") return volta({ geral: t.semConfirmacao.corpo }, "sem_confirmacao");
  if (resultado.motivo !== "campo") return volta({ geral: t.erros[resultado.motivo] });
  // Aqui o documento já passou pelo formato: recusado, o problema é o que foi digitado, e não o tamanho.
  if (resultado.campo === "documento") return volta({ geral: t.erros.documentoRecusado, documento: t.erros.documentoRecusadoNoCampo });
  const naoAceito = resultado.tipo === "invalido" ? { nome: t.erros.nomeNaoAceito, endereco: t.erros.enderecoNaoAceito }[resultado.campo as "nome" | "endereco"] : undefined;
  return volta({ geral: t.erros.temErro, [resultado.campo]: naoAceito ?? t.erros[resultado.campo] });
}

const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";
const classeDoRotulo = "flex flex-col gap-2 font-semibold";

const classeDoLinkNaCaixa = "inline-flex min-h-11 items-center self-start font-semibold underline underline-offset-4";

/** Toda recusa do envio diz que a casa não foi cadastrada, menos a que não dá para confirmar. */
function CaixaDaRecusa({ erro, recusa }: { erro?: string; recusa?: Recusa }) {
  if (!erro) return null;
  return (
    <ErroGeral id="erro-geral" titulo={recusa === "sem_confirmacao" ? t.semConfirmacao.titulo : t.naoCadastrada}>
      <p>{erro}</p>
      {recusa === "com_suporte" ? (
        <a href="mailto:suporte@frilabr.com" className={classeDoLinkNaCaixa}>
          {textos.documento.suporte}
        </a>
      ) : null}
      {recusa === "sem_confirmacao" ? (
        <Link to="/painel" className={classeDoLinkNaCaixa}>
          {t.semConfirmacao.abrirPainel}
        </Link>
      ) : null}
    </ErroGeral>
  );
}

const sobre = (erros: Erros, campo: CampoDaCasa, ajuda?: string) => ({
  "aria-invalid": erros[campo] ? true : undefined,
  "aria-describedby": [erros[campo] ? `erro-${campo}` : null, ajuda].filter(Boolean).join(" ") || undefined,
});

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function CadastroDaCasa({ loaderData, actionData }: Route.ComponentProps) {
  const salvando = useNavigation().state !== "idle";
  const formulario = useFocoNoErro(actionData);
  const certa = semDuvida(actionData);
  const erros: Erros = certa?.erros ?? {};
  const valores = actionData?.valores ?? VAZIO;
  // Depois de uma recusa, o ponto lido no toque volta ao formulário (é o mesmo, não uma leitura nova).
  const pontoLido = lerPonto(valores);
  // Se a lista não carregou (no envio e na releitura), a região enviada não some do formulário.
  const regioes = loaderData.regioes.length === 0 && valores.regiao_administrativa ? [valores.regiao_administrativa] : loaderData.regioes;

  if (loaderData.perfilProfissional) {
    return (
      <main className="mx-auto flex min-h-dvh max-w-md flex-col gap-6 p-6">
        <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
        <p role="status">{t.erros.perfil_incompativel}</p>
        <Link to="/" className="min-h-11 font-semibold underline underline-offset-4">
          {textos.contratante.painel.voltarAoInicio}
        </Link>
      </main>
    );
  }

  return (
    <main className="mx-auto flex min-h-dvh max-w-md flex-col gap-6 p-6">
      <Link to="/painel" className="min-h-11 font-semibold underline underline-offset-4">
        {t.voltar}
      </Link>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      {loaderData.regioes.length === 0 ? <p role="status">{t.erros.regioes}</p> : null}

      <ComCaixa value={Boolean(erros.geral)}>
        <Form ref={formulario} method="post" className="flex flex-col gap-5" noValidate>
          <EnvioEmDuvida resposta={actionData} frase={duvidaNaCasa.cadastro} para="painel" />
          <CaixaDaRecusa erro={erros.geral} recusa={certa?.recusa} />

          <label className={classeDoRotulo}>
            {t.nome}
            <input name="nome" type="text" required autoComplete="organization" defaultValue={valores.nome} className={classeDoCampo} {...sobre(erros, "nome")} />
            <ErroDoCampo id="erro-nome">{erros.nome}</ErroDoCampo>
          </label>

          <label className={classeDoRotulo}>
            {t.documento}
            <span id="ajuda-documento" className="text-sm font-normal text-tinta-suave">
              {t.ajudaDoDocumento}
            </span>
            <input name="documento" type="text" autoCapitalize="characters" spellCheck={false} required autoComplete="off" defaultValue={mascararDocumento(valores.documento)}
              onBlur={(evento) => { evento.currentTarget.value = mascararDocumento(evento.currentTarget.value); }} className={classeDoCampo} {...sobre(erros, "documento", "ajuda-documento")} />
            <ErroDoCampo id="erro-documento">{erros.documento}</ErroDoCampo>
          </label>

          <label className={classeDoRotulo}>
            {t.tipo}
            <select name="tipo" required defaultValue={valores.tipo} className={classeDoCampo} {...sobre(erros, "tipo")}>
              <option value="">{t.escolhaOTipo}</option>
              {TIPOS.map((tipo) => (
                <option key={tipo} value={tipo}>
                  {t.tipos[tipo]}
                </option>
              ))}
            </select>
            <ErroDoCampo id="erro-tipo">{erros.tipo}</ErroDoCampo>
          </label>

          <label className={classeDoRotulo}>
            {t.endereco}
            <span id="ajuda-endereco" className="text-sm font-normal text-tinta-suave">
              {t.ajudaDoEndereco}
            </span>
            <input name="endereco" type="text" required autoComplete="street-address" defaultValue={valores.endereco} className={classeDoCampo} {...sobre(erros, "endereco", "ajuda-endereco")} />
            <ErroDoCampo id="erro-endereco">{erros.endereco}</ErroDoCampo>
          </label>

          <label className={classeDoRotulo}>
            {t.regiao}
            <span id="ajuda-regiao" className="text-sm font-normal text-tinta-suave">
              {t.ajudaDaRegiao}
            </span>
            <select name="regiao_administrativa" required defaultValue={valores.regiao_administrativa} className={classeDoCampo} {...sobre(erros, "regiao_administrativa", "ajuda-regiao")}>
              <option value="">{t.escolhaARegiao}</option>
              {regioes.map((regiao) => (
                <option key={regiao} value={regiao}>
                  {regiao}
                </option>
              ))}
            </select>
            <ErroDoCampo id="erro-regiao_administrativa">{erros.regiao_administrativa}</ErroDoCampo>
          </label>

          <PontoDaCasa inicial={pontoLido.ok ? pontoLido.ponto : null} erro={erros.ponto} />

          <button type="submit" disabled={salvando} className="min-h-12 w-full rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao disabled:opacity-60">
            {salvando ? t.salvando : t.salvar}
          </button>
        </Form>
      </ComCaixa>
    </main>
  );
}
