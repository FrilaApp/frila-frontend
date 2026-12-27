/**
 * Ocultar, reexibir, separar, encerrar, pedir informação e decidir uma contestação, em dois passos, cada um numa página inteira: escrever e conferir. O passo vem na resposta
 * do envio; a tela só mostra. O botão final diz o que vai ser feito, e o que foi escrito não se perde numa recusa.
 */
import { type ReactNode, useEffect, useRef, useState } from "react";
import { Form, Link, useLocation } from "react-router";

import { ErroDoCampo, ErroGeral } from "../componentes/erro-de-formulario";
import type { AcaoNaTela, CampoDaAcao, Campos, NomeDaAcao, PreviaNaTela } from "../servidor/area/acoes";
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
export function Titulo({ children }: { children: ReactNode }) {
  const titulo = useRef<HTMLHeadingElement>(null);
  useEffect(() => titulo.current?.focus(), []);
  return (
    <h1 ref={titulo} tabIndex={-1} className="font-titulo text-3xl font-bold outline-none">
      {children}
    </h1>
  );
}

type PropsDaOpcao = { nome: string; valor: string; rotulo: string; ajuda?: string; marcado: boolean; erro: boolean; bloqueado?: boolean; aoMarcar?: () => void };

export function Opcao({ nome, valor, rotulo, ajuda, marcado, erro, bloqueado, aoMarcar }: PropsDaOpcao) {
  return (
    <label className={`${cartao} flex min-h-12 items-center gap-3`}>
      <input type="radio" name={nome} value={valor} defaultChecked={marcado} disabled={bloqueado} onChange={aoMarcar} aria-invalid={erro ? true : undefined} className="size-5 shrink-0" />
      <span className="min-w-0 break-words">
        <span className="block font-semibold">{rotulo}</span>
        {ajuda ? <span className="block text-sm text-tinta-suave">{ajuda}</span> : null}
      </span>
    </label>
  );
}

export function Grupo({ nome, titulo, ajuda, erro, children }: { nome: string; titulo: string; ajuda?: string; erro?: string; children: ReactNode }) {
  return (
    <fieldset className="flex flex-col gap-2" aria-describedby={erro ? `erro-${nome}` : undefined}>
      <legend className="mb-2 text-xl font-bold">{titulo}</legend>
      {ajuda ? <p className="text-sm text-tinta-suave">{ajuda}</p> : null}
      {children}
      {erro ? <ErroDoCampo id={`erro-${nome}`}>{erro}</ErroDoCampo> : null}
    </fieldset>
  );
}

/** Onde a frase comum não serve: o que falta, e o que a recusa do texto diz sobre quem vai ler. */
const FALTANDO: Partial<Record<NomeDaAcao, Partial<Record<CampoDaAcao, string>>>> = { encerrar: t.faltaAoEncerrar, reativar: t.faltaAoReativar, manter: t.faltaAoManter };
const RECUSADO: Partial<Record<NomeDaAcao, Record<string, string>>> = { encerrar: t.frase422AoEncerrar, informacao: t.frase422AoEncerrar, manter: t.frase422AoManter };

/** O erro de um campo do passo, em palavras. */
const erroDe = (acao: AcaoNaTela, campo: CampoDaAcao): string | undefined => {
  const qual = acao.erros?.[campo];
  if (!qual) return undefined;
  if (qual === "outra_conclusao") return t.motivoApagado;
  const faltando: Partial<Record<CampoDaAcao, string>> = { ...t.falta, ...FALTANDO[acao.nome] };
  const recusado: Record<string, string> = { ...t.frase422, ...RECUSADO[acao.nome] };
  return qual === "falta" ? faltando[campo] : recusado[qual];
};

/** O formulário de um passo: com erro, o foco vai ao primeiro campo marcado. */
export function Passo({ acao, semCampos, trocaNoHistorico, children }: { acao: { erros?: object }; semCampos?: boolean; trocaNoHistorico?: boolean; children: ReactNode }) {
  const { pathname } = useLocation();
  const formulario = useRef<HTMLFormElement>(null);
  useEffect(() => {
    if (acao.erros) formulario.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();
  }, [acao]);
  return (
    <Form method="post" action={pathname} replace={trocaNoHistorico} noValidate ref={formulario} data-sem-campos={semCampos || undefined} className="flex flex-col gap-6">
      {children}
    </Form>
  );
}

function Frase({ acao, campo, rotulo, ajuda }: { acao: AcaoNaTela; campo: CampoDaAcao; rotulo: string; ajuda: string }) {
  return <CampoDeTexto campo={campo} rotulo={rotulo} ajuda={ajuda} valor={acao.campos[campo]} erro={erroDe(acao, campo)} />;
}

export function CampoDeTexto({ campo, rotulo, ajuda, valor, erro }: { campo: string; rotulo: string; ajuda: string; valor?: string; erro?: string }) {
  return (
    <div className="flex flex-col gap-2">
      <label htmlFor={campo} className="text-xl font-bold">
        {rotulo}
      </label>
      <p id={`ajuda-${campo}`} className="text-sm text-tinta-suave">
        {ajuda}
      </p>
      <textarea id={campo} name={campo} rows={3} maxLength={500} defaultValue={valor} aria-invalid={erro ? true : undefined} aria-describedby={erro ? `ajuda-${campo} erro-${campo}` : `ajuda-${campo}`} className="rounded-controle border border-borda bg-superficie p-3" />
      {erro ? <ErroDoCampo id={`erro-${campo}`}>{erro}</ErroDoCampo> : null}
    </div>
  );
}

/** O botão laranja do passo, que diz o que está fazendo enquanto envia. */
export function Enviar({ envio, intencao, rotulo, enviando }: { envio: EnvioDoCaso; intencao: string; rotulo: string; enviando: string }) {
  return (
    <button type="submit" name="intencao" value={intencao} disabled={envio.enviando} className={botao}>
      {envio.enviando && envio.enviado === intencao ? enviando : rotulo}
    </button>
  );
}

function Mudar({ envio, nome }: { envio: EnvioDoCaso; nome: AcaoNaTela["nome"] }) {
  return (
    <button type="submit" name="intencao" value={`abrir_${nome}`} disabled={envio.enviando} className={link}>
      {t.mudar}
    </button>
  );
}

const Lista = ({ titulo, frases }: { titulo: string; frases: readonly string[] }) => (
  <section className="flex flex-col gap-3">
    <h2 className="text-xl font-bold">{titulo}</h2>
    <ul className="flex list-disc flex-col gap-2 pl-5">
      {frases.map((frase) => (
        <li key={frase}>{frase}</li>
      ))}
    </ul>
  </section>
);

/** O que será gravado, como foi escrito: a conferência mostra com ou sem e-mail, e também o que só a equipe lê. */
export const Gravado = ({ titulo, texto }: { titulo: string; texto?: string }) => (
  <section className="flex flex-col gap-1">
    <h2 className="text-xl font-bold">{titulo}</h2>
    <p className="whitespace-pre-line break-words text-lg">{texto}</p>
  </section>
);

export const Emails = ({ emails, para = t.emailParaACasa, nota = t.emailNota }: { emails: PreviaNaTela["emails"]; para?: string; nota?: string }) => (
  <>
    {emails.map((email) => (
      <div key={email.assunto} className={`${cartao} flex flex-col gap-2`}>
        <h3 className="font-bold">{para}</h3>
        <p className="text-sm text-tinta-suave">{nota}</p>
        <p>
          <span className="text-tinta-suave">{t.assunto}</span> {email.assunto}
        </p>
        <p className="whitespace-pre-line break-words border-t border-borda pt-3">{email.texto}</p>
      </div>
    ))}
  </>
);

function Escrever({ caso, acao, envio }: { caso: Aberto; acao: AcaoNaTela; envio: EnvioDoCaso }) {
  const erro = (campo: CampoDaAcao) => erroDe(acao, campo);
  const regras = Object.entries(textosDaArea.regras);
  const semLista = acao.qualVaga && !acao.vagas?.length;
  return (
    <Passo acao={acao}>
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
          <Frase acao={acao} campo="frase" rotulo={t.frase} ajuda={t.fraseAjuda} />
          <Enviar envio={envio} intencao="conferir_ocultar" rotulo={t.continuar} enviando={t.conferindo} />
        </>
      )}
    </Passo>
  );
}

function Conferir({ caso, acao, previa, envio }: { caso: Aberto; acao: AcaoNaTela; previa: PreviaNaTela; envio: EnvioDoCaso }) {
  const { pathname } = useLocation();
  const soTexto = acao.campos.o_que === "texto";
  const vaga = previa.vaga ?? { funcao: "", quando: "", confirmados: 0, pendentes: 0 };
  const acontece = soTexto
    ? [t.ficaSemTextos, preencher(t.continuamValendo, { confirmados: vaga.confirmados, pendentes: vaga.pendentes }), t.deixamDeVer, t.daParaDevolver]
    : [t.vagaSai, quantos(t.confirmadas, vaga.confirmados), quantos(t.candidaturas, vaga.pendentes), t.daParaReexibir];
  return (
    <>
      <p className="text-lg font-bold">
        {preencher(soTexto ? t.oTexto : t.aVaga, { funcao: vaga.funcao, quando: vaga.quando })}
        {caso.casa ? `, ${caso.casa}` : ""}
      </p>
      <Gravado titulo={t.regraEscolhida} texto={textosDaArea.regras[acao.campos.regra as keyof typeof textosDaArea.regras]} />
      <Gravado titulo={t.voceViu} texto={acao.campos.frase} />
      <Lista titulo={t.vaiAcontecer} frases={acontece} />
      <section className="flex flex-col gap-3">
        <h2 className="text-xl font-bold">{t.quemAvisado}</h2>
        <p>{previa.envio === "automatico" ? t.casaPorEmail : t.semEnvio[previa.envio]}</p>
        <p>{t.quemDenunciouDepois}</p>
        <Emails emails={previa.emails} />
      </section>
      {/* Só os botões: o que foi escrito vai escondido. */}
      <Form method="post" action={pathname} replace data-sem-campos className="flex flex-col gap-3">
        <input type="hidden" name="versao" value={previa.versao} />
        <input type="hidden" name="confirmacao" value={previa.confirmacao} />
        <CamposEscondidos campos={acao.campos} qualVaga={acao.qualVaga} />
        <Enviar envio={envio} intencao="ocultar" rotulo={soTexto ? t.ocultarOTexto : t.ocultarAVaga} enviando={t.ocultando} />
        <Mudar envio={envio} nome="ocultar" />
      </Form>
    </>
  );
}

/** A vaga que vai voltar, como o caso a lista. */
const oculta = (caso: Aberto, campos: Campos) => caso.ocultado.find((item) => item.vaga === campos.vaga && item.oQue === campos.o_que)?.rotulo;

function EscreverReexibir({ caso, acao, envio }: { caso: Aberto; acao: AcaoNaTela; envio: EnvioDoCaso }) {
  const vaga = oculta(caso, acao.campos);
  return (
    <Passo acao={acao}>
      <input type="hidden" name="versao" value={caso.versao} />
      <input type="hidden" name="vaga" value={acao.campos.vaga} />
      <input type="hidden" name="o_que" value={acao.campos.o_que} />
      {vaga ? <p className="text-lg font-bold">{caso.casa ? `${vaga}, ${caso.casa}` : vaga}</p> : null}
      <Frase acao={acao} campo="por_que" rotulo={t.porQueReexibir} ajuda={t.soAEquipeLe} />
      <Enviar envio={envio} intencao="conferir_reexibir" rotulo={t.continuar} enviando={t.conferindo} />
    </Passo>
  );
}

function ConferirReexibir({ caso, acao, previa, envio }: { caso: Aberto; acao: AcaoNaTela; previa: PreviaNaTela; envio: EnvioDoCaso }) {
  const { pathname } = useLocation();
  const soTexto = acao.campos.o_que === "texto";
  const vaga = previa.vaga ?? { funcao: "", quando: "" };
  const acontece = soTexto ? [t.textoVoltaIgual] : previa.oferece ? [t.voltaALista, t.ofereceDeNovo, t.textoVoltaIgual] : [t.continuaComoEsta, t.textoVoltaIgual];
  return (
    <>
      <p className="text-lg font-bold">
        {preencher(soTexto ? t.oTexto : t.aVaga, { funcao: vaga.funcao, quando: vaga.quando })}
        {caso.casa ? `, ${caso.casa}` : ""}
      </p>
      <Gravado titulo={t.seuMotivo} texto={acao.campos.por_que} />
      <Lista titulo={t.vaiAcontecer} frases={acontece} />
      <section className="flex flex-col gap-3">
        <h2 className="text-xl font-bold">{t.quemAvisado}</h2>
        <p>{previa.envio === "automatico" ? t.casaPorEmail : t.semEnvioAoReexibir[previa.envio]}</p>
        {previa.envio === "automatico" && previa.cancelaPrimeiro ? <p>{t.cancelaPrimeiro}</p> : null}
        <Emails emails={previa.emails} />
      </section>
      <Form method="post" action={pathname} replace data-sem-campos className="flex flex-col gap-3">
        <input type="hidden" name="versao" value={previa.versao} />
        <input type="hidden" name="confirmacao" value={previa.confirmacao} />
        {previa.oferece ? <input type="hidden" name="oferece" value="1" /> : null}
        <CamposEscondidos campos={acao.campos} qualVaga={false} />
        <Enviar envio={envio} intencao="reexibir" rotulo={soTexto ? t.devolverOTexto : t.reexibirAVaga} enviando={soTexto ? t.devolvendo : t.reexibindo} />
        <Mudar envio={envio} nome="reexibir" />
      </Form>
    </>
  );
}

function EscreverSeparar({ caso, acao, envio }: { caso: Aberto; acao: AcaoNaTela; envio: EnvioDoCaso }) {
  return (
    <Passo acao={acao}>
      <input type="hidden" name="versao" value={caso.versao} />
      <p>{t.quandoSeparar}</p>
      <p className="font-semibold">{t.naoCopie}</p>
      <Frase acao={acao} campo="o_que_viu" rotulo={t.oQueViu} ajuda={t.oQueViuAjuda} />
      <Enviar envio={envio} intencao="conferir_separar" rotulo={t.continuar} enviando={t.conferindo} />
    </Passo>
  );
}

function ConferirSeparar({ acao, previa, envio }: { acao: AcaoNaTela; previa: PreviaNaTela; envio: EnvioDoCaso }) {
  const erro = erroDe(acao, "palavra");
  return (
    // A palavra é o único campo: se a rede cai, não sobra texto nenhum na tela, e a faixa não fala dele.
    <Passo acao={acao} semCampos trocaNoHistorico>
      <input type="hidden" name="versao" value={previa.versao} />
      <input type="hidden" name="confirmacao" value={previa.confirmacao} />
      <CamposEscondidos campos={acao.campos} qualVaga={false} />
      <Gravado titulo={t.voceViu} texto={acao.campos.o_que_viu} />
      <Lista titulo={t.vaiAcontecer} frases={[previa.saiDoAr ? t.saiDoAr : t.nadaSaiDoAr, ...t.separarAcontece]} />
      <div className="flex flex-col gap-2">
        <label htmlFor="palavra" className="font-semibold">
          {t.paraConfirmar}
        </label>
        <input id="palavra" name="palavra" autoComplete="off" autoCapitalize="characters" aria-invalid={erro ? true : undefined} aria-describedby={erro ? "erro-palavra" : undefined} className="min-h-12 rounded-controle border border-borda bg-superficie px-4" />
        {erro ? <ErroDoCampo id="erro-palavra">{erro}</ErroDoCampo> : null}
      </div>
      <Enviar envio={envio} intencao="separar" rotulo={t.separarOCaso} enviando={t.separando} />
      <Mudar envio={envio} nome="separar" />
    </Passo>
  );
}

/** "Há perigo no relato": a marca que a pessoa liga, ou o aviso de que já está ligada. */
export function MarcaDePerigo({ marcado, pedePerigo, perigoMarcado }: { marcado?: string; pedePerigo: boolean; perigoMarcado: boolean }) {
  if (perigoMarcado) return <p className="font-semibold">{t.perigoJaMarcado}</p>;
  if (!pedePerigo) return null;
  return (
    <label className={`${cartao} flex min-h-12 items-center gap-3`}>
      <input type="checkbox" name="perigo_no_relato" value="1" defaultChecked={Boolean(marcado)} className="size-5 shrink-0" />
      <span className="min-w-0">
        <span className="block font-semibold">{t.perigo}</span>
        <span className="block text-sm text-tinta-suave">{t.perigoAjuda}</span>
      </span>
    </label>
  );
}

/** Na conferência: se a marca vai, se já estava ou se ficou sem. `null`: o motivo não tem marca. */
export function perigoNaConferencia(marcado: string | undefined, perigo: false | { pedePerigo: boolean; perigoMarcado: boolean }): string | null {
  if (!perigo) return null;
  if (perigo.perigoMarcado) return t.perigoJaMarcado;
  return marcado ? t.perigoMarcadoAgora : perigo.pedePerigo ? t.perigoNaoMarcado : null;
}

function EscreverInformacao({ caso, acao, envio }: { caso: Aberto; acao: AcaoNaTela; envio: EnvioDoCaso }) {
  const { pedePerigo, perigoMarcado } = caso.informacao || { pedePerigo: false, perigoMarcado: false };
  return (
    <Passo acao={acao}>
      <input type="hidden" name="versao" value={caso.versao} />
      <p>{t.continuaAberto}</p>
      <p className="font-semibold">{caso.prazo.texto}.</p>
      <Frase acao={acao} campo="o_que_falta" rotulo={t.oQueFalta} ajuda={t.oQueFaltaAjuda} />
      <MarcaDePerigo marcado={acao.campos.perigo_no_relato} pedePerigo={pedePerigo} perigoMarcado={perigoMarcado} />
      <Enviar envio={envio} intencao="conferir_informacao" rotulo={t.continuar} enviando={t.conferindo} />
    </Passo>
  );
}

function ConferirInformacao({ caso, acao, previa, envio }: { caso: Aberto; acao: AcaoNaTela; previa: PreviaNaTela; envio: EnvioDoCaso }) {
  const { pathname } = useLocation();
  const perigo = perigoNaConferencia(acao.campos.perigo_no_relato, caso.informacao);
  const envia = previa.envio === "automatico";
  const semEnvio: Record<string, string> = { ...t.semEnvioAoEncerrar, ...t.semEnvioAoPedir };
  return (
    <>
      <Gravado titulo={t.seuPedido} texto={acao.campos.o_que_falta} />
      {perigo ? <p className="font-semibold">{perigo}</p> : null}
      <p>{previa.decidirAte}.</p>
      <section className="flex flex-col gap-3">
        <h2 className="text-xl font-bold">{t.quemAvisado}</h2>
        <p>{envia ? t.soQuemDenunciou : semEnvio[previa.envio]}</p>
        <Emails emails={previa.emails} para={t.emailParaQuemDenunciou} />
      </section>
      <Form method="post" action={pathname} replace data-sem-campos className="flex flex-col gap-3">
        <input type="hidden" name="versao" value={previa.versao} />
        <input type="hidden" name="confirmacao" value={previa.confirmacao} />
        <CamposEscondidos campos={acao.campos} qualVaga={false} />
        <Enviar envio={envio} intencao="informacao" rotulo={envia ? t.enviarPedido : t.registrarPedido} enviando={envia ? textosDaArea.enviando : t.registrando} />
        <Mudar envio={envio} nome="informacao" />
      </Form>
    </>
  );
}

/**
 * Trocar a conclusão limpa o motivo: ele tem de combinar com ela. E o motivo que o Worker recusou por ser de outra
 * conclusão sai também do que o navegador ainda mostrar no campo.
 */
export function useMotivoDaConclusao(inicial: string | undefined, resposta: { erros?: { frase?: string } } | undefined) {
  const marcada = useRef(inicial);
  const [apagou, setApagou] = useState(false);
  useEffect(() => {
    const motivo = document.getElementById("frase") as HTMLTextAreaElement | null;
    if (resposta?.erros?.frase === "outra_conclusao" && motivo) motivo.value = "";
  }, [resposta]);
  const aoMarcar = (valor: string) => () => {
    const motivo = document.getElementById("frase") as HTMLTextAreaElement | null;
    if (marcada.current && marcada.current !== valor && motivo?.value) {
      motivo.value = "";
      setApagou(true);
    }
    marcada.current = valor;
  };
  return { apagou, aoMarcar };
}

/** Sem JavaScript o motivo não se apaga sozinho: vai junto a conclusão para a qual ele foi escrito. */
export const ParaOutraConclusao = ({ conclusao, frase }: { conclusao?: string | null; frase?: string | null }) =>
  conclusao && frase ? (
    <>
      <input type="hidden" name="conclusao_antes" value={conclusao} />
      <input type="hidden" name="frase_antes" value={frase} />
    </>
  ) : null;

function EscreverEncerrar({ caso, acao, envio }: { caso: Aberto; acao: AcaoNaTela; envio: EnvioDoCaso }) {
  const { faltaParada, houveMedida, pedePerigo, perigoMarcado } = caso.encerrar || { faltaParada: false, houveMedida: false, pedePerigo: false, perigoMarcado: false };
  const { apagou, aoMarcar } = useMotivoDaConclusao(acao.campos.conclusao, acao);
  const erro = (campo: CampoDaAcao) => erroDe(acao, campo);
  return (
    <Passo acao={acao}>
      <input type="hidden" name="versao" value={caso.versao} />
      <ParaOutraConclusao conclusao={acao.campos.conclusao} frase={acao.campos.frase} />
      {faltaParada ? (
        <Grupo nome="falta" titulo={t.faltaTitulo} ajuda={t.faltaAjuda} erro={erro("falta")}>
          <Opcao nome="falta" valor="anular" rotulo={t.anularAFalta} marcado={acao.campos.falta === "anular"} erro={Boolean(erro("falta"))} />
          <Opcao nome="falta" valor="voltar" rotulo={t.deixarVoltar} marcado={acao.campos.falta === "voltar"} erro={Boolean(erro("falta"))} />
        </Grupo>
      ) : null}
      <Grupo nome="conclusao" titulo={t.oQueConcluiu} erro={erro("conclusao")}>
        {Object.entries(t.conclusoes).map(([valor, rotulo]) => {
          const medida = valor === "descumpriu" && !houveMedida;
          return (
            <Opcao
              key={valor}
              nome="conclusao"
              valor={valor}
              rotulo={rotulo}
              ajuda={medida ? (faltaParada ? t.anularContaComoMedida : t.antesMedida) : undefined}
              bloqueado={medida && !faltaParada}
              marcado={acao.campos.conclusao === valor}
              erro={Boolean(erro("conclusao"))}
              aoMarcar={aoMarcar(valor)}
            />
          );
        })}
      </Grupo>
      <MarcaDePerigo marcado={acao.campos.perigo_no_relato} pedePerigo={pedePerigo} perigoMarcado={perigoMarcado} />
      <Frase acao={acao} campo="frase" rotulo={t.motivo} ajuda={t.motivoAjuda} />
      {apagou ? <p role="status">{t.motivoApagado}</p> : null}
      <Enviar envio={envio} intencao="conferir_encerrar" rotulo={t.continuar} enviando={t.conferindo} />
    </Passo>
  );
}

function ConferirEncerrar({ caso, acao, previa, envio }: { caso: Aberto; acao: AcaoNaTela; previa: PreviaNaTela; envio: EnvioDoCaso }) {
  const resumo = previa.encerrar;
  const erro = erroDe(acao, "palavra");
  if (!resumo) return null;
  const perigo = perigoNaConferencia(acao.campos.perigo_no_relato, caso.encerrar);
  const itens: (string | false)[] = [
    t.saiDaFila,
    resumo.falta === "anular" && t.faltaAnulada,
    resumo.falta === "voltar" && t.faltaVolta,
    resumo.vagaOculta && t.vagaContinuaOculta,
    resumo.textoOculto && t.textoContinuaFora,
    resumo.contaSuspensa && t.contaContinuaSuspensa,
  ];
  const acontece = itens.filter((frase): frase is string => Boolean(frase));
  const envia = previa.envio === "automatico";
  return (
    // A palavra é o único campo: se a rede cai, a faixa não fala do que foi escrito.
    <Passo acao={acao} semCampos trocaNoHistorico>
      <input type="hidden" name="versao" value={previa.versao} />
      <input type="hidden" name="confirmacao" value={previa.confirmacao} />
      <CamposEscondidos campos={acao.campos} qualVaga={false} />
      <section className="flex flex-col gap-1">
        <h2 className="text-xl font-bold">{t.suaConclusao}</h2>
        <p className="text-lg">{t.conclusoes[acao.campos.conclusao as keyof typeof t.conclusoes]}</p>
      </section>
      <Gravado titulo={t.seuMotivo} texto={acao.campos.frase} />
      {perigo ? <p className="font-semibold">{perigo}</p> : null}
      {resumo.passou24h ? <ErroGeral titulo={t.passou24h} /> : null}
      {resumo.sugereInformacao ? <p className="font-semibold">{t.sugereInformacao}</p> : null}
      <Lista titulo={t.vaiAcontecer} frases={acontece} />
      <section className="flex flex-col gap-3">
        <h2 className="text-xl font-bold">{t.quemAvisado}</h2>
        <p>{previa.envio === "automatico" ? t.soQuemDenunciou : t.semEnvioAoEncerrar[previa.envio]}</p>
        {previa.envio === "sem_destinatario" ? null : <p>{resumo.responderAte}.</p>}
        <Emails emails={previa.emails} para={t.emailParaQuemDenunciou} />
      </section>
      <div className="flex flex-col gap-2">
        <label htmlFor="palavra" className="font-semibold">
          {t.paraConfirmarEncerrar}
        </label>
        <input id="palavra" name="palavra" autoComplete="off" autoCapitalize="characters" aria-invalid={erro ? true : undefined} aria-describedby={erro ? "erro-palavra" : undefined} className="min-h-12 rounded-controle border border-borda bg-superficie px-4" />
        {erro ? <ErroDoCampo id="erro-palavra">{erro}</ErroDoCampo> : null}
      </div>
      <Enviar envio={envio} intencao="encerrar" rotulo={envia ? t.encerrarEEnviar : t.encerrarOCaso} enviando={t.encerrando} />
      <Mudar envio={envio} nome="encerrar" />
      {/* Depois do botão final: o "Enter" na palavra não pode abrir o pedido. */}
      {resumo.sugereInformacao && caso.informacao ? (
        <button type="submit" name="intencao" value="abrir_informacao" disabled={envio.enviando} className={link}>
          {t.pedirAntes}
        </button>
      ) : null}
    </Passo>
  );
}

/** Reativar e manter: o motivo, num campo só. O de reativar, só a equipe lê; o de manter, a pessoa suspensa. */
function EscreverDecisao({ caso, acao, envio }: { caso: Aberto; acao: AcaoNaTela; envio: EnvioDoCaso }) {
  return (
    <Passo acao={acao}>
      <input type="hidden" name="versao" value={caso.versao} />
      {acao.nome === "manter" ? <Frase acao={acao} campo="frase" rotulo={t.motivoDeManter} ajuda={t.motivoDeManterAjuda} /> : <Frase acao={acao} campo="por_que" rotulo={t.porQueReativar} ajuda={t.soAEquipeLe} />}
      <Enviar envio={envio} intencao={`conferir_${acao.nome}`} rotulo={t.continuar} enviando={t.conferindo} />
    </Passo>
  );
}

function ConferirDecisao({ acao, previa, envio }: { acao: AcaoNaTela; previa: PreviaNaTela; envio: EnvioDoCaso }) {
  const manter = acao.nome === "manter";
  const erro = erroDe(acao, "palavra");
  const { naoVolta, cancelaAviso } = previa.reativar ?? {};
  const acontece = manter ? t.manterAcontece : [...t.reativarAcontece, ...(naoVolta ? [t.naoVolta] : []), ...(cancelaAviso ? [t.avisoNaoSai] : [])];
  return (
    // Se a rede cai, não sobra texto nenhum na tela, e a faixa não fala dele.
    <Passo acao={acao} semCampos trocaNoHistorico>
      <input type="hidden" name="versao" value={previa.versao} />
      <input type="hidden" name="confirmacao" value={previa.confirmacao} />
      <CamposEscondidos campos={acao.campos} qualVaga={false} />
      <Gravado titulo={t.seuMotivo} texto={manter ? acao.campos.frase : acao.campos.por_que} />
      <Lista titulo={t.vaiAcontecer} frases={acontece} />
      <section className="flex flex-col gap-3">
        <h2 className="text-xl font-bold">{t.quemAvisado}</h2>
        <p>{previa.envio === "automatico" ? t.aPessoaPorEmail : (manter ? t.semEnvioAoManter : t.semEnvioAoReativar)[previa.envio]}</p>
        <Emails emails={previa.emails} para={t.emailParaASuspensa} />
      </section>
      {manter ? (
        <div className="flex flex-col gap-2">
          <label htmlFor="palavra" className="font-semibold">
            {t.paraConfirmarManter}
          </label>
          <input id="palavra" name="palavra" autoComplete="off" autoCapitalize="characters" aria-invalid={erro ? true : undefined} aria-describedby={erro ? "erro-palavra" : undefined} className="min-h-12 rounded-controle border border-borda bg-superficie px-4" />
          {erro ? <ErroDoCampo id="erro-palavra">{erro}</ErroDoCampo> : null}
        </div>
      ) : null}
      {cancelaAviso ? <p className="font-semibold">{t.lembreteDoAviso}</p> : null}
      <Enviar envio={envio} intencao={acao.nome} rotulo={manter ? t.manterSuspensao : t.reativarAConta} enviando={manter ? t.mantendo : t.reativando} />
      <Mudar envio={envio} nome={acao.nome} />
    </Passo>
  );
}

/** O título de cada passo: o que se vai escrever, ou o que se vai conferir. */
function tituloDoPasso({ nome, campos, previa }: AcaoNaTela): string {
  if (nome === "encerrar") return previa ? t.confiraEncerrar : t.encerrar;
  if (nome === "reativar") return previa ? t.confiraReativar : t.reativarTitulo;
  if (nome === "manter") return previa ? t.confiraManter : t.manterSuspensao;
  if (nome === "informacao") return previa ? t.confiraPedido : t.pedirInformacao;
  const texto = campos.o_que === "texto";
  if (nome === "separar") return previa ? t.confiraSeparar : t.crianca;
  if (nome === "ocultar") return previa ? t.confiraOcultar : t.ocultar;
  if (previa) return texto ? t.confiraDevolver : t.confiraReexibir;
  return texto ? t.devolverOTexto : t.reexibirAVaga;
}

function Conteudo({ caso, acao, envio }: { caso: Aberto; acao: AcaoNaTela; envio: EnvioDoCaso }) {
  const { previa, nome } = acao;
  const Escrita = { ocultar: Escrever, reexibir: EscreverReexibir, separar: EscreverSeparar, encerrar: EscreverEncerrar, informacao: EscreverInformacao, reativar: EscreverDecisao, manter: EscreverDecisao }[nome];
  if (!previa) return <Escrita caso={caso} acao={acao} envio={envio} />;
  if (nome === "encerrar") return <ConferirEncerrar caso={caso} acao={acao} previa={previa} envio={envio} />;
  if (nome === "separar") return <ConferirSeparar acao={acao} previa={previa} envio={envio} />;
  if (nome === "reativar" || nome === "manter") return <ConferirDecisao acao={acao} previa={previa} envio={envio} />;
  const Conferencia = nome === "ocultar" ? Conferir : nome === "informacao" ? ConferirInformacao : ConferirReexibir;
  return <Conferencia caso={caso} acao={acao} previa={previa} envio={envio} />;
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
        <Titulo>{tituloDoPasso(acao)}</Titulo>
      </div>
      {aviso ? (
        <ErroGeral titulo={aviso.titulo} focar={envio.resposta}>
          <p>{aviso.corpo}</p>
          {aviso.saida}
        </ErroGeral>
      ) : null}
      <Conteudo caso={caso} acao={acao} envio={envio} />
    </>
  );
}
