import { Form, Link, redirect } from "react-router";

import { ErroGeral } from "../../componentes/erro-de-formulario";
import { NaoDeuParaConferir } from "../../componentes/tentar-de-novo";
import { lerMinhaConta } from "../../servidor/conta";
import { lerMinhasCasas, type LeituraDasCasas } from "../../servidor/contratante/casa";
import type { Api } from "../../servidor/api";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { diaDeCalendario, ehFormato } from "../../servidor/conta/relatorio";
import { exigirSessao } from "../../servidor/guarda";
import { semRepetir } from "../../servidor/sessao";
import { falhaAoLer } from "../../textos/falha-ao-ler";
import { relatorioTurnos } from "../../textos/relatorio-turnos";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/relatorio";

const t = relatorioTurnos;
const ERROS = new Set(Object.keys(t.erros));
const diaDoDf = (data: Date) => new Date(data.getTime() - 3 * 60 * 60 * 1000).toISOString().slice(0, 10);

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/**
 * De quem é o relatório, e só se afirma com o que o servidor disse. Conta suspensa não lista as casas, mas a leitura da
 * conta ainda responde, e a exportação dos próprios turnos segue valendo para ela.
 */
async function deQuemE(api: Api | null, leitura: LeituraDasCasas) {
  if (leitura.estado === "ok") return leitura.casas.length > 0 ? ("casas" as const) : ("sem_casa" as const);
  if (leitura.estado === "perfil_profissional") return "proprios" as const;
  if (leitura.estado !== "conta_suspensa") return "nao_conferido" as const;
  const conta = await lerMinhaConta(api);
  if (conta.estado !== "ok") return "suspensa" as const;
  return conta.perfil === "profissional" ? ("proprios" as const) : ("casa_suspensa" as const);
}

/** Os dois lados: quem é membro de casas escolhe a casa; o profissional baixa os próprios turnos. */
export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const busca = new URL(request.url).searchParams;
  const api = apiDoUsuario(sessao);
  const leitura = await lerMinhasCasas(api);
  if (leitura.estado === "sem_sessao") throw redirect("/entrar");
  const casas = leitura.estado === "ok" ? leitura.casas.map((casa) => ({ id: casa.id, nome: casa.nome })) : [];
  const erro = busca.get("erro");
  // Depois de um aviso, o endereço traz o que a pessoa mandou; o que não for dia ou formato válido é ignorado.
  // Padrão: os últimos 15 dias, como o servidor.
  const hoje = new Date();
  const dia = (nome: "de" | "ate", padrao: Date) => {
    const pedido = busca.get(nome) ?? "";
    return diaDeCalendario(pedido) ? pedido : diaDoDf(padrao);
  };
  const formato = busca.get("formato") ?? "";
  // A primeira casa só vale quando o endereço não traz casa. Se traz uma que não está na lista lida agora, a pessoa
  // escolhe: trocar em silêncio baixaria o relatório de outra casa. Sem a lista, não há o que afirmar.
  const casaPedida = busca.get("casa");
  const casaFora = leitura.estado === "ok" && casaPedida !== null && !casas.some((casa) => casa.id === casaPedida);
  return {
    casas,
    deQuem: await deQuemE(api, leitura),
    semRepetir: semRepetir(sessao).semRepetir,
    casaEscolhida: casaFora ? "" : (casaPedida ?? casas[0]?.id ?? ""),
    casaFora,
    de: dia("de", new Date(hoje.getTime() - 14 * 24 * 60 * 60 * 1000)),
    ate: dia("ate", hoje),
    formato: ehFormato(formato) ? formato : "pdf",
    erro: erro && ERROS.has(erro) ? t.erros[erro as keyof typeof t.erros] : null,
  };
}

const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";
const classeDoRotulo = "flex flex-col gap-2 font-semibold";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao";

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function RelatorioDosTurnos({ loaderData }: Route.ComponentProps) {
  const { casas } = loaderData;
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      <p>{t.corpo}</p>
      <ErroGeral>{loaderData.erro}</ErroGeral>
      {loaderData.deQuem === "nao_conferido" ? (
        <NaoDeuParaConferir frase={falhaAoLer.casasDoRelatorio} />
      ) : loaderData.deQuem === "sem_casa" || loaderData.deQuem === "casa_suspensa" ? (
        <p role="status">{loaderData.deQuem === "sem_casa" ? t.semCasa : t.casaSuspensa}</p>
      ) : (
        /* Recarrega a página de propósito: o navegador baixa o arquivo que a resposta traz. */
        <Form
          // Os campos não são controlados: outro pedido no endereço refaz o formulário, e a edição de quem está nele não.
          key={[loaderData.casaEscolhida, loaderData.de, loaderData.ate, loaderData.formato].join()}
          method="post"
          action="/conta/relatorio/arquivo"
          reloadDocument
          className="flex flex-col gap-4"
        >
          {casas.length > 0 ? (
            <label className={classeDoRotulo}>
              {t.deQuem}
              <select name="casa" required={loaderData.casaFora} defaultValue={loaderData.casaEscolhida} className={classeDoCampo}>
                {loaderData.casaFora ? <option value="">{t.escolhaACasa}</option> : null}
                {casas.map((casa) => (
                  <option key={casa.id} value={casa.id}>
                    {casa.nome}
                  </option>
                ))}
              </select>
            </label>
          ) : loaderData.deQuem === "proprios" ? (
            <p>
              {t.deQuem}: <strong>{t.meusTurnos}</strong>
            </p>
          ) : (
            <p>{t.suspensa}</p>
          )}
          <p id="ajuda-periodo" className="text-sm text-tinta-suave">
            {t.ajudaDoPeriodo}
          </p>
          <div className="grid grid-cols-2 gap-3">
            <label className={classeDoRotulo}>
              {t.de}
              <input name="de" type="date" required defaultValue={loaderData.de} aria-describedby="ajuda-periodo" className={classeDoCampo} />
            </label>
            <label className={classeDoRotulo}>
              {t.ate}
              <input name="ate" type="date" required defaultValue={loaderData.ate} aria-describedby="ajuda-periodo" className={classeDoCampo} />
            </label>
          </div>
          <fieldset className="flex flex-col gap-2">
            <legend className="font-semibold">{t.formato}</legend>
            {(["pdf", "csv"] as const).map((formato) => (
              <label key={formato} className="flex min-h-12 items-center gap-3 rounded-controle border border-borda bg-superficie px-4">
                <input type="radio" name="formato" value={formato} defaultChecked={formato === loaderData.formato} className="size-5 shrink-0" />
                <span>{t.formatos[formato]}</span>
              </label>
            ))}
          </fieldset>
          <button type="submit" className={classeDoBotao}>
            {t.baixar}
          </button>
        </Form>
      )}
      <Link to="/conta" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {t.voltar}
      </Link>
    </main>
  );
}
