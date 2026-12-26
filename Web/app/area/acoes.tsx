/**
 * Ocultar, em dois passos, cada um numa página inteira: escrever e conferir. O passo vem na resposta do envio; a tela
 * só mostra. O botão final diz o que sai do ar, e o que foi escrito não se perde numa recusa.
 */
import { type ReactNode, useEffect, useRef } from "react";
import { Form, Link, useLocation } from "react-router";

import { ErroDoCampo, ErroGeral } from "../componentes/erro-de-formulario";
import type { AcaoNaTela, CampoDaAcao, Campos, PreviaNaTela } from "../servidor/area/acoes";
import type { CasoNaTela } from "../servidor/area/caso";
import type { EnvioDoCaso } from "./caso";
import { botao, cartao, link } from "./pecas";
import { textosDaArea } from "./textos";

const t = textosDaArea.acoes;
type Aberto = Extract<CasoNaTela, { situacao: "comigo" }>;
export type Aviso = { titulo: string; corpo: string; saida?: ReactNode } | null;

const preencher = (texto: string, valores: Record<string, string | number>) => texto.replace(/\{(\w+)\}/g, (_, nome: string) => String(valores[nome] ?? ""));
/** Nenhum, um ou vários: cada caso tem a sua frase. */
const quantos = (frases: readonly string[], n: number) => preencher(frases[Math.min(n, 2)] ?? "", { n });

/** O que foi escrito vai escondido no formulário seguinte: conferir, confirmar e voltar partem do mesmo texto. */
export const CamposEscondidos = ({ campos, qualVaga }: { campos: Campos; qualVaga: boolean }) => (
  <>
    {qualVaga ? <input type="hidden" name="qual_vaga" value="1" /> : null}
    {Object.entries(campos).map(([nome, valor]) => (
      <input key={nome} type="hidden" name={nome} value={valor} />
    ))}
  </>
);

/**
 * Ao abrir o passo, o foco vai ao título, para o leitor de tela; a caixa e o campo com erro tomam o foco depois. Sem a
 * moldura: o título só recebe foco pelo código, e ela parecia um campo de texto.
 */
function Titulo({ children }: { children: ReactNode }) {
  const titulo = useRef<HTMLHeadingElement>(null);
  useEffect(() => titulo.current?.focus(), []);
  return (
    <h1 ref={titulo} tabIndex={-1} className="font-titulo text-3xl font-bold outline-none">
      {children}
    </h1>
  );
}

function Opcao({ nome, valor, rotulo, ajuda, marcado, erro }: { nome: CampoDaAcao; valor: string; rotulo: string; ajuda?: string; marcado: boolean; erro: boolean }) {
  return (
    <label className={`${cartao} flex min-h-12 items-center gap-3`}>
      <input type="radio" name={nome} value={valor} defaultChecked={marcado} aria-invalid={erro ? true : undefined} className="size-5 shrink-0" />
      <span className="min-w-0 break-words">
        <span className="block font-semibold">{rotulo}</span>
        {ajuda ? <span className="block text-sm text-tinta-suave">{ajuda}</span> : null}
      </span>
    </label>
  );
}

function Grupo({ nome, titulo, ajuda, erro, children }: { nome: CampoDaAcao; titulo: string; ajuda?: string; erro?: string; children: ReactNode }) {
  return (
    <fieldset className="flex flex-col gap-2" aria-describedby={erro ? `erro-${nome}` : undefined}>
      <legend className="mb-2 text-xl font-bold">{titulo}</legend>
      {ajuda ? <p className="text-sm text-tinta-suave">{ajuda}</p> : null}
      {children}
      {erro ? <ErroDoCampo id={`erro-${nome}`}>{erro}</ErroDoCampo> : null}
    </fieldset>
  );
}

function Escrever({ caso, acao, envio }: { caso: Aberto; acao: AcaoNaTela; envio: EnvioDoCaso }) {
  const { pathname } = useLocation();
  const formulario = useRef<HTMLFormElement>(null);
  useEffect(() => {
    if (acao.erros) formulario.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();
  }, [acao]);
  const erro = (campo: CampoDaAcao) => {
    const qual = acao.erros?.[campo];
    return qual && (qual === "falta" ? t.falta[campo] : t.frase422[qual]);
  };
  const regras = Object.entries(textosDaArea.regras);
  const semLista = acao.qualVaga && !acao.vagas?.length;
  return (
    <Form method="post" action={pathname} noValidate ref={formulario} className="flex flex-col gap-6">
      <input type="hidden" name="versao" value={caso.versao} />
      {acao.qualVaga ? <input type="hidden" name="qual_vaga" value="1" /> : null}
      {semLista ? (
        <>
          <p>{acao.vagas ? t.semVagas : t.vagasNaoVieram}</p>
          {acao.vagas ? null : (
            <button type="submit" name="intencao" value="abrir_ocultar" className={botao}>
              {t.tentarDeNovo}
            </button>
          )}
        </>
      ) : (
        <>
          {acao.vagas ? (
            <Grupo nome="vaga" titulo={t.qualVaga} ajuda={t.qualVagaAjuda} erro={erro("vaga")}>
              {acao.vagas.map((vaga) => (
                <Opcao key={vaga.id} nome="vaga" valor={vaga.id} rotulo={vaga.rotulo} ajuda={vaga.observacoes ? `“${vaga.observacoes}”` : t.semObservacoes} marcado={acao.campos.vaga === vaga.id} erro={Boolean(erro("vaga"))} />
              ))}
            </Grupo>
          ) : null}
          <Grupo nome="o_que" titulo={t.oQueSai} erro={erro("o_que")}>
            <Opcao nome="o_que" valor="texto" rotulo={t.soTexto} ajuda={t.soTextoAjuda} marcado={acao.campos.o_que === "texto"} erro={Boolean(erro("o_que"))} />
            <Opcao nome="o_que" valor="vaga" rotulo={t.vagaInteira} ajuda={t.vagaInteiraAjuda} marcado={acao.campos.o_que === "vaga"} erro={Boolean(erro("o_que"))} />
          </Grupo>
          <Grupo nome="regra" titulo={t.qualRegra} ajuda={t.qualRegraAjuda} erro={erro("regra")}>
            {[false, true].map((dosTermos) => (
              <div key={String(dosTermos)} className="flex flex-col gap-2">
                <p className="text-sm text-tinta-suave">{dosTermos ? t.termosDeUso : t.regrasDaComunidade}</p>
                {regras
                  .filter(([chave]) => chave.startsWith("termos_") === dosTermos)
                  .map(([chave, rotulo]) => (
                    <Opcao key={chave} nome="regra" valor={chave} rotulo={rotulo} marcado={acao.campos.regra === chave} erro={Boolean(erro("regra"))} />
                  ))}
              </div>
            ))}
          </Grupo>
          <div className="flex flex-col gap-2">
            <label htmlFor="frase" className="text-xl font-bold">
              {t.frase}
            </label>
            <p id="ajuda-frase" className="text-sm text-tinta-suave">
              {t.fraseAjuda}
            </p>
            <textarea id="frase" name="frase" rows={3} maxLength={500} defaultValue={acao.campos.frase} aria-invalid={erro("frase") ? true : undefined} aria-describedby={erro("frase") ? "ajuda-frase erro-frase" : "ajuda-frase"} className="rounded-controle border border-borda bg-superficie p-3" />
            {erro("frase") ? <ErroDoCampo id="erro-frase">{erro("frase")}</ErroDoCampo> : null}
          </div>
          <button type="submit" name="intencao" value="conferir_ocultar" disabled={envio.enviando} className={botao}>
            {envio.enviando && envio.enviado === "conferir_ocultar" ? t.conferindo : t.continuar}
          </button>
        </>
      )}
    </Form>
  );
}

function Conferir({ caso, acao, previa, envio }: { caso: Aberto; acao: AcaoNaTela; previa: PreviaNaTela; envio: EnvioDoCaso }) {
  const { pathname } = useLocation();
  const soTexto = acao.campos.o_que === "texto";
  const acontece = soTexto
    ? [t.ficaSemTextos, preencher(t.continuamValendo, { confirmados: previa.confirmados, pendentes: previa.pendentes }), t.deixamDeVer, t.daParaDevolver]
    : [t.vagaSai, quantos(t.confirmadas, previa.confirmados), quantos(t.candidaturas, previa.pendentes), t.daParaReexibir];
  return (
    <>
      <p className="text-lg font-bold">
        {preencher(soTexto ? t.oTexto : t.aVaga, { funcao: previa.funcao, quando: previa.quando })}
        {caso.casa ? `, ${caso.casa}` : ""}
      </p>
      <section className="flex flex-col gap-3">
        <h2 className="text-xl font-bold">{t.vaiAcontecer}</h2>
        <ul className="flex list-disc flex-col gap-2 pl-5">
          {acontece.map((frase) => (
            <li key={frase}>{frase}</li>
          ))}
        </ul>
      </section>
      <section className="flex flex-col gap-3">
        <h2 className="text-xl font-bold">{t.quemAvisado}</h2>
        <p>{previa.envio === "automatico" ? t.casaPorEmail : t.semEnvio[previa.envio]}</p>
        <p>{t.quemDenunciouDepois}</p>
        {previa.emails.map((email) => (
          <div key={email.assunto} className={`${cartao} flex flex-col gap-2`}>
            <h3 className="font-bold">{t.emailParaACasa}</h3>
            <p className="text-sm text-tinta-suave">{t.emailNota}</p>
            <p>
              <span className="text-tinta-suave">{t.assunto}</span> {email.assunto}
            </p>
            <p className="whitespace-pre-line break-words border-t border-borda pt-3">{email.texto}</p>
          </div>
        ))}
      </section>
      {/* Só os botões: o que foi escrito vai escondido. */}
      <Form method="post" action={pathname} data-sem-campos className="flex flex-col gap-3">
        <input type="hidden" name="versao" value={previa.versao} />
        <input type="hidden" name="confirmacao" value={previa.confirmacao} />
        <CamposEscondidos campos={acao.campos} qualVaga={acao.qualVaga} />
        <button type="submit" name="intencao" value="ocultar" disabled={envio.enviando} className={botao}>
          {envio.enviando && envio.enviado === "ocultar" ? t.ocultando : soTexto ? t.ocultarOTexto : t.ocultarAVaga}
        </button>
        <button type="submit" name="intencao" value="abrir_ocultar" disabled={envio.enviando} className={link}>
          {t.mudar}
        </button>
      </Form>
    </>
  );
}

export function TelaDaAcao({ caso, acao, envio, aviso }: { caso: Aberto; acao: AcaoNaTela; envio: EnvioDoCaso; aviso: Aviso }) {
  const { pathname } = useLocation();
  return (
    <>
      <Link to={pathname} className={link}>
        {t.voltarAoCaso}
      </Link>
      <div key={acao.previa ? "conferir" : "escrever"} className="flex flex-col gap-1">
        <p className="text-sm text-tinta-suave">{`${caso.motivo} · ${caso.protocolo}`}</p>
        <Titulo>{acao.previa ? t.confiraOcultar : t.ocultar}</Titulo>
      </div>
      {aviso ? (
        <ErroGeral titulo={aviso.titulo} focar={envio.resposta}>
          <p>{aviso.corpo}</p>
          {aviso.saida}
        </ErroGeral>
      ) : null}
      {acao.previa ? <Conferir caso={caso} acao={acao} previa={acao.previa} envio={envio} /> : <Escrever caso={caso} acao={acao} envio={envio} />}
    </>
  );
}
