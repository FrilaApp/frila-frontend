import { type MouseEvent, useEffect, useRef } from "react";
import { Form, Link, redirect, useNavigation, useSearchParams } from "react-router";

import { FraseDeFalha } from "../../componentes/frase-de-falha";
import { semRepetir } from "../../servidor/sessao";
import { escolherCasa, lerMinhasCasas } from "../../servidor/contratante/casa";
import { lerEquipe } from "../../servidor/contratante/equipe";
import { type ProfissionalDaCasa, somarPorProfissional } from "../../servidor/contratante/profissionais";
import { ehUuid } from "../../servidor/contratante/publicar-vaga";
import { listarTurnosDaCasa } from "../../servidor/contratante/turno/turnos";
import { apiDoUsuario, profissionaisDaCasaLigado } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { listarBloqueios } from "../../servidor/profissional/moderacao";
import { contratanteProfissionais } from "../../textos/contratante-profissionais";
import type { Route } from "./+types/profissionais";
import { preencher } from "./comum";
import { type ColunaQueOrdena, enderecoDosFiltros, type Filtros, filtrarEOrdenar, lerFiltros, outroSentido } from "./profissionais-filtros";

const t = contratanteProfissionais;
/** O histórico inteiro da casa pode demorar mais que uma leitura comum. */
const PRAZO_DO_HISTORICO_MS = 10_000;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ request, context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const pedida = new URL(request.url).searchParams.get("casa");
  // Chave desligada (Prod): a tela não existe, e o endereço volta ao painel.
  if (!profissionaisDaCasaLigado()) throw redirect(pedida && ehUuid(pedida) ? `/painel?casa=${pedida}` : "/painel");

  const api = apiDoUsuario(sessao);
  const casas = await lerMinhasCasas(api);
  if (casas.estado === "sem_sessao") throw redirect("/entrar");
  // Sem casa, conta de profissional ou servidor fora: o painel explica cada caso.
  const casa = casas.estado === "ok" ? escolherCasa(casas.casas, pedida) : null;
  if (casas.estado !== "ok" || !casa) throw redirect("/painel");

  const [turnos, equipe, bloqueios] = await Promise.all([
    listarTurnosDaCasa(api, casa.id, PRAZO_DO_HISTORICO_MS),
    lerEquipe(api, casa.id),
    listarBloqueios(api),
  ]);
  if (equipe.estado === "sem_sessao") throw redirect("/entrar");
  const daEquipe = equipe.estado === "ok" ? new Set(equipe.membros.map((membro) => membro.id)) : null;
  const bloqueados = bloqueios.estado === "ok" ? new Set(bloqueios.bloqueios.map((bloqueio) => bloqueio.alvo_id)) : null;
  return {
    // Só o histórico estourou o prazo: ele é grande. Se a equipe também não veio, é o servidor ou a rede, e vale repetir.
    estado: turnos.estado !== "ok" && turnos.demorou && equipe.estado === "ok" ? ("demorou" as const) : turnos.estado,
    casa: { id: casa.id, nome: casa.nome },
    // O endereço pediu uma casa que não é da conta: a tela mostra a primeira, e avisa.
    casaNaoEncontrada: pedida !== null && pedida !== casa.id,
    outrasCasas: casas.casas.filter((outra) => outra.id !== casa.id).map(({ id, nome }) => ({ id, nome })),
    profissionais: turnos.estado === "ok" ? somarPorProfissional(turnos.turnos, daEquipe, bloqueados, new Date()) : [],
    semEquipe: daEquipe === null,
    semPerfis: bloqueados === null,
    ...semRepetir(sessao),
  };
}

/**
 * Filtrar e ordenar mexem só no endereço: a lista já está na tela, então nada volta ao servidor (nem o nome procurado).
 * Sem JavaScript, o mesmo formulário e os mesmos links carregam a página já filtrada.
 */
const SO_O_ENDERECO = { replace: true, preventScrollReset: true, defaultShouldRevalidate: false } as const;

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-3";
const classeDoBotao = "inline-flex min-h-12 items-center justify-center rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao";

/** O link "Limpar filtros" some ao ser usado: os campos esvaziam e o foco vai para o nome, em vez de se perder. */
function esvaziarCampos(evento: MouseEvent<HTMLAnchorElement>) {
  const campos = evento.currentTarget.closest("form")?.querySelectorAll<HTMLInputElement>("[name=nome], [name=funcao]") ?? [];
  for (const campo of campos) campo.value = "";
  campos[0]?.focus();
}

function Nome({ linha, volta }: { linha: ProfissionalDaCasa; volta: string }) {
  if (!linha.temPerfil) return <span>{linha.nome}</span>;
  return (
    <Link to={`/casa/profissionais/${linha.id}?volta=${encodeURIComponent(volta)}`} className={classeDoLink}>
      {linha.nome}
    </Link>
  );
}

/** O texto de cada coluna, igual na tabela e no cartão. */
function textosDa(linha: ProfissionalDaCasa) {
  const { ultimo, chamaria, proximos, naEquipe } = linha;
  const depois = !proximos ? null : proximos.total === 1 ? preencher(t.umProximo, { periodo: proximos.periodo }) : preencher(t.variosProximos, { n: proximos.total, periodo: proximos.periodo });
  const agora = linha.emAndamento ? preencher(linha.emAndamento.chegou ? t.emAndamento : t.semChegada, { periodo: linha.emAndamento.periodo }) : null;
  return {
    funcoes: linha.funcoes.join(", "),
    cumpridos: String(linha.cumpridos),
    // Embaixo do número: o que acabou e não conta (ainda) como cumprido, para nenhum turno sumir da conta.
    semConfirmar: [linha.aguardando ? preencher(t.aguardando, { n: linha.aguardando }) : null, linha.semPresenca ? preencher(t.semPresenca, { n: linha.semPresenca }) : null].filter(Boolean).join(" · "),
    ultimo: ultimo ? preencher(t.ultimo, { dia: ultimo.dia, funcao: ultimo.funcao }) : t.semUltimo,
    faltas: String(linha.faltas),
    chamaria: chamaria ? (chamaria.resposta ? t.sim : t.nao) : t.semResposta,
    respostas: chamaria && chamaria.total > 1 ? preencher(t.simEmVarios, { positivas: chamaria.positivas, total: chamaria.total }) : null,
    proximos: [agora, depois].filter(Boolean).join(" · ") || t.semProximos,
    equipe: naEquipe === null ? t.equipeDesconhecida : naEquipe ? t.naEquipe : t.foraDaEquipe,
  };
}

function Titulo({ coluna, casaId, filtros }: { coluna: ColunaQueOrdena; casaId: string; filtros: Filtros }) {
  const ativa = filtros.ordem === coluna;
  return (
    <th scope="col" aria-sort={ativa ? (filtros.sentido === "asc" ? "ascending" : "descending") : undefined} className="p-2 align-bottom">
      <Link {...SO_O_ENDERECO} to={enderecoDosFiltros(casaId, { ...filtros, ordem: coluna, sentido: outroSentido(filtros, coluna) })} className={classeDoLink}>
        {t.colunas[coluna]}
        {ativa ? (
          <span aria-hidden="true" className="ml-1">
            {filtros.sentido === "asc" ? "↑" : "↓"}
          </span>
        ) : null}
      </Link>
    </th>
  );
}

function Tabela({ linhas, casaId, filtros, volta }: { linhas: ProfissionalDaCasa[]; casaId: string; filtros: Filtros; volta: string }) {
  const titulo = (coluna: ColunaQueOrdena) => <Titulo coluna={coluna} casaId={casaId} filtros={filtros} />;
  return (
    <table className="hidden w-full border-collapse text-left text-sm lg:table">
      <caption className="sr-only">{t.legendaDaTabela}</caption>
      <thead>
        <tr className="border-b border-borda">
          {titulo("nome")}
          <th scope="col" className="p-2 align-bottom">
            <span className="inline-flex min-h-11 items-center">{t.colunas.funcoes}</span>
          </th>
          {titulo("cumpridos")}
          {titulo("ultimo")}
          {titulo("faltas")}
          {titulo("chamaria")}
          {titulo("proximos")}
          {titulo("equipe")}
        </tr>
      </thead>
      <tbody>
        {linhas.map((linha) => {
          const texto = textosDa(linha);
          return (
            <tr key={linha.id} className="border-b border-borda align-middle">
              <th scope="row" className="p-2 text-base font-semibold">
                <Nome linha={linha} volta={volta} />
              </th>
              <td className="p-2">{texto.funcoes}</td>
              <td className="p-2">
                {texto.cumpridos}
                {texto.semConfirmar ? <span className="block text-tinta-suave">{texto.semConfirmar}</span> : null}
              </td>
              <td className="p-2">{texto.ultimo}</td>
              <td className="p-2">{texto.faltas}</td>
              <td className="p-2">
                {texto.chamaria}
                {texto.respostas ? <span className="block text-tinta-suave">{texto.respostas}</span> : null}
              </td>
              <td className="p-2">{texto.proximos}</td>
              <td className="p-2">{texto.equipe}</td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}

function Cartoes({ linhas, volta }: { linhas: ProfissionalDaCasa[]; volta: string }) {
  return (
    <ul className="flex flex-col gap-3 lg:hidden">
      {linhas.map((linha) => {
        const texto = textosDa(linha);
        const campos = [
          [t.colunas.cumpridos, texto.semConfirmar ? `${texto.cumpridos} · ${texto.semConfirmar}` : texto.cumpridos],
          [t.colunas.ultimo, texto.ultimo],
          [t.colunas.faltas, texto.faltas],
          [t.colunas.chamaria, texto.respostas ? `${texto.chamaria} · ${texto.respostas}` : texto.chamaria],
          [t.colunas.proximos, texto.proximos],
          [t.colunas.equipe, texto.equipe],
        ] as const;
        return (
          <li key={linha.id} className="flex flex-col gap-2 rounded-cartao border border-borda bg-superficie p-4">
            <h2 className="text-lg font-semibold">
              <Nome linha={linha} volta={volta} />
            </h2>
            {texto.funcoes ? <p className="text-tinta-suave">{texto.funcoes}</p> : null}
            <dl className="flex flex-col gap-1">
              {campos.map(([rotulo, valor]) => (
                <div key={rotulo} className="flex flex-wrap justify-between gap-x-4">
                  <dt className="text-tinta-suave">{rotulo}</dt>
                  <dd className="font-semibold">{valor}</dd>
                </div>
              ))}
            </dl>
          </li>
        );
      })}
    </ul>
  );
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function ProfissionaisDaCasa({ loaderData }: Route.ComponentProps) {
  const { estado, casa, outrasCasas, profissionais } = loaderData;
  const navegacao = useNavigation();
  const busca = useSearchParams()[0];
  const filtros = lerFiltros(busca);
  const campoDoNome = useRef<HTMLInputElement>(null);
  const campoDaFuncao = useRef<HTMLSelectElement>(null);
  // A tela é a mesma ao trocar de casa, no Voltar e ao ordenar: sem isto os campos guardavam o texto velho, e a lista
  // mostrava outra coisa. O endereço manda nos dois.
  const endereco = busca.toString();
  useEffect(() => {
    const doEndereco = lerFiltros(new URLSearchParams(endereco));
    if (campoDoNome.current) campoDoNome.current.value = doEndereco.nome;
    if (campoDaFuncao.current) campoDaFuncao.current.value = doEndereco.funcao;
  }, [endereco]);
  const linhas = filtrarEOrdenar(profissionais, filtros);
  const funcoes = [...new Set(profissionais.flatMap((linha) => linha.funcoes))].sort((a, b) => a.localeCompare(b, "pt-BR"));
  const filtrando = filtros.nome !== "" || filtros.funcao !== "";
  const semFiltro = enderecoDosFiltros(casa.id, { ...filtros, nome: "", funcao: "" });
  // O nome procurado não vai no "voltar" do perfil: é dado de pessoa, e não precisa passear por outro endereço.
  const volta = enderecoDosFiltros(casa.id, { ...filtros, nome: "" });
  const total = profissionais.length;
  const contagem = filtrando ? preencher(t.filtros.parte, { n: linhas.length, total }) : total === 1 ? t.filtros.um : preencher(t.filtros.varios, { n: total });

  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6 lg:max-w-7xl" aria-busy={navegacao.state !== "idle"}>
      <p className="font-titulo text-xl font-bold">{casa.nome}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      {loaderData.casaNaoEncontrada ? (
        <p role="status" className="font-semibold">
          {preencher(t.casaNaoEncontrada, { casa: casa.nome })}
        </p>
      ) : null}
      <p>{t.explicacao}</p>
      {navegacao.state !== "idle" ? <p role="status">{t.carregando}</p> : null}

      {estado !== "ok" ? (
        <>
          <p role="alert"><FraseDeFalha frase={t.erros[estado]} /></p>
          {estado === "indisponivel" && !loaderData.semRepetir ? (
            <Link to={enderecoDosFiltros(casa.id, filtros)} reloadDocument className={classeDoLink}>
              {t.tentarDeNovo}
            </Link>
          ) : null}
        </>
      ) : total === 0 ? (
        <section className="flex flex-col gap-3">
          <h2 className="text-lg font-semibold">{t.vazioTitulo}</h2>
          <p>{t.vazioMensagem}</p>
          <Link to={`/painel/publicar?casa=${casa.id}`} className={classeDoBotao}>
            {t.publicarVaga}
          </Link>
          <Link to={`/casa/busca?casa=${casa.id}`} className={classeDoLink}>
            {t.buscarProfissionais}
          </Link>
        </section>
      ) : (
        <>
          {loaderData.semEquipe ? <p role="status"><FraseDeFalha frase={t.avisoDaEquipe} /></p> : null}
          {loaderData.semPerfis ? <p role="status"><FraseDeFalha frase={t.avisoDosPerfis} /></p> : null}
          <Form
            {...SO_O_ENDERECO}
            method="get"
            role="search"
            aria-label={t.filtros.rotulo}
            className="flex flex-col gap-3 lg:flex-row lg:items-end"
          >
            <input type="hidden" name="casa" value={casa.id} />
            <input type="hidden" name="ordem" value={filtros.ordem} />
            <input type="hidden" name="sentido" value={filtros.sentido} />
            <label className="flex flex-col gap-1 font-semibold lg:w-72">
              {t.filtros.nome}
              <input ref={campoDoNome} type="search" name="nome" defaultValue={filtros.nome} autoComplete="off" maxLength={80} className={classeDoCampo} />
            </label>
            <label className="flex flex-col gap-1 font-semibold lg:w-64">
              {t.filtros.funcao}
              <select ref={campoDaFuncao} name="funcao" defaultValue={filtros.funcao} className={classeDoCampo}>
                <option value="">{t.filtros.todas}</option>
                {funcoes.map((funcao) => (
                  <option key={funcao}>{funcao}</option>
                ))}
              </select>
            </label>
            <button type="submit" className="min-h-12 rounded-controle border border-borda px-4 font-semibold">
              {t.filtros.filtrar}
            </button>
            {filtrando ? (
              <Link {...SO_O_ENDERECO} to={semFiltro} onClick={esvaziarCampos} className={classeDoLink}>
                {t.filtros.limpar}
              </Link>
            ) : null}
          </Form>
          <p role="status" className="text-tinta-suave">
            {contagem}
          </p>
          {linhas.length === 0 ? (
            <p>{t.filtros.semResultado}</p>
          ) : (
            <>
              <Tabela linhas={linhas} casaId={casa.id} filtros={filtros} volta={volta} />
              <Cartoes linhas={linhas} volta={volta} />
            </>
          )}
        </>
      )}

      {outrasCasas.map((outra) => (
        <Link key={outra.id} to={`/casa/profissionais?casa=${outra.id}`} className={classeDoLink}>
          {t.trocarDeCasa} {outra.nome}
        </Link>
      ))}
      <Link to={`/painel?casa=${casa.id}`} className={classeDoLink}>
        {t.voltar}
      </Link>
    </main>
  );
}
