// O envio confere a conta da tela, de ponta a ponta: o Worker compilado, com o HTML que ele mesmo escreve, e o formulário
// enviado como o navegador o enviaria. Supabase de mentira, dado sintético. Roda depois de `npm run build`.
import { Buffer } from "node:buffer";
import { spawn } from "node:child_process";
import { existsSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import http from "node:http";

const PORTA = 4392;
const PORTA_DO_SERVIDOR = 8797;
const BASE = `http://localhost:${PORTA}`;
// Vale sobre o que o build copiou do `.dev.vars` de quem roda: o teste nunca fala com um projeto de verdade.
const VARIAVEIS = "build/server/.dev.vars";

const falhas = [];
const confere = (nome, condicao, detalhe = "") => {
  console.log(`${condicao ? "ok  " : "ERRO"} ${nome}${condicao ? "" : ` ${detalhe}`}`);
  if (!condicao) falhas.push(nome);
};

const tokenDe = (sub) => `x.${Buffer.from(JSON.stringify({ sub, email: `${sub}@exemplo.com.br`, exp: Math.floor(Date.now() / 1000) + 3600 })).toString("base64url")}.x`;
const quem = (pedido) => {
  try {
    return JSON.parse(Buffer.from((pedido.headers.authorization ?? "").split(".")[1] ?? "", "base64url")).sub;
  } catch {
    return undefined;
  }
};
const escritas = [];
const RESPOSTAS = {
  minha_conta: { nome: "Pessoa Sintética", perfil: "profissional", termos_versao: "2099-01-01" },
  configuracao_do_app: { recursos: {} },
  meu_perfil_detalhado: { funcoes: [], regioes: [], atende_todo_df: true, reputacao: { positivas: 0, total: 0, turnos_realizados: 0, turnos_considerados: 0 }, apresentacao: "Texto sintético.", onde_trabalhei: "", preferencia_chamadas: { aceita_chamadas: true, aceita_de_quem_ja_trabalhou: true, antecedencia_minima_h: 6, pendencias_para_busca: [] } },
};
const falso = http.createServer((pedido, resposta) => {
  const caminho = new URL(pedido.url, "http://x").pathname;
  pedido.resume();
  pedido.on("end", () => {
    const manda = (status, corpo) => resposta.writeHead(status, { "Content-Type": "application/json" }).end(JSON.stringify(corpo));
    const sub = quem(pedido);
    if (caminho === "/auth/v1/user") return manda(200, { id: sub, email: `${sub}@exemplo.com.br`, app_metadata: {} });
    const funcao = caminho.replace("/rest/v1/rpc/", "");
    if (funcao === "atualizar_apresentacao_profissional") escritas.push(sub);
    return manda(200, RESPOSTAS[funcao] ?? {});
  });
});

const guardado = existsSync(VARIAVEIS) ? readFileSync(VARIAVEIS) : null;
let servidor;

const semEntidades = (texto) => texto.replaceAll("&quot;", '"').replaceAll("&#x27;", "'").replaceAll("&lt;", "<").replaceAll("&gt;", ">").replaceAll("&amp;", "&");
const atributo = (marca, nome) => semEntidades(new RegExp(`\\s${nome}="([^"]*)"`).exec(marca)?.[1] ?? "");
const formulariosDeEnvio = (html) => [...html.matchAll(/<form\b[^>]*>[\s\S]*?<\/form>/g)].map(([formulario]) => formulario).filter((formulario) => /^<form\b[^>]*\smethod="post"/.test(formulario));
/** O que o navegador mandaria deste formulário sem ninguém mexer. */
function camposDe(formulario) {
  const campos = new URLSearchParams();
  for (const [marca] of formulario.matchAll(/<input\b[^>]*>/g)) {
    const [nome, tipo] = [atributo(marca, "name"), atributo(marca, "type")];
    if (nome && tipo !== "submit" && ((tipo !== "checkbox" && tipo !== "radio") || /\schecked[=\s>/]/.test(marca))) campos.append(nome, atributo(marca, "value"));
  }
  for (const [, marca, texto] of formulario.matchAll(/(<textarea\b[^>]*>)([\s\S]*?)<\/textarea>/g)) campos.append(atributo(marca, "name"), semEntidades(texto));
  return campos;
}

try {
  // Daqui em diante qualquer falha devolve as variáveis, inclusive a porta ocupada.
  writeFileSync(VARIAVEIS, `SUPABASE_URL=http://localhost:${PORTA_DO_SERVIDOR}\nSUPABASE_CHAVE_PUBLICAVEL=sb_publishable_fumaca\n`);
  await new Promise((resolver, recusar) => {
    falso.once("error", recusar);
    falso.listen(PORTA_DO_SERVIDOR, resolver);
  });
  servidor = spawn("npx", ["vite", "preview", "--port", String(PORTA), "--strictPort"], { stdio: "ignore" });
  for (let tentativa = 0; ; tentativa++) {
    if (servidor.exitCode !== null || tentativa > 120) throw new Error("o servidor local não subiu");
    if (await fetch(`${BASE}/app/saude`).then(() => true).catch(() => false)) break;
    await new Promise((resolver) => setTimeout(resolver, 250));
  }
  const cookie = (sub) => ({ Cookie: `frila-acesso=${tokenDe(sub)}` });
  const abrir = async (caminho, sub) => fetch(`${BASE}${caminho}`, { headers: cookie(sub), redirect: "manual" });

  let doPerfil;
  for (const caminho of ["/app/", "/app/perfil", "/app/preferencias", "/app/conta"]) {
    const formularios = formulariosDeEnvio(await (await abrir(caminho, "conta-a")).text());
    confere(
      `${caminho}: cada formulário de envio traz o campo da conta, uma vez`,
      formularios.length > 0 && formularios.every((formulario) => [...formulario.matchAll(/name="de_conta" value="[0-9a-f-]{36}"/g)].length === 1),
      `${formularios.length} formulários`,
    );
    if (caminho === "/app/perfil") doPerfil = formularios.find((formulario) => formulario.includes("<textarea"));
  }
  if (!doPerfil) throw new Error("o formulário do perfil não apareceu");

  const enviar = async (sub, campos) => {
    escritas.length = 0;
    const resposta = await fetch(new URL(atributo(/^<form\b[^>]*>/.exec(doPerfil)[0], "action"), BASE), { method: "POST", headers: { ...cookie(sub), Origin: BASE }, body: campos, redirect: "manual" });
    return { status: resposta.status, para: (resposta.headers.get("location") ?? "").replace(BASE, ""), escritas: escritas.join() };
  };
  const campos = camposDe(doPerfil);
  campos.set("apresentacao", "Texto novo, sintético.");

  const mesma = await enviar("conta-a", campos);
  confere("o formulário como veio grava, na conta que o abriu", mesma.status === 303 && mesma.para.endsWith("/app/perfil?salvo=1") && mesma.escritas === "conta-a", JSON.stringify(mesma));
  const outra = await enviar("conta-b", campos);
  confere("o mesmo formulário com outra conta na sessão não grava nada", outra.status === 303 && outra.para.endsWith("/app/conta-mudou?envio=1&outra=1") && outra.escritas === "", JSON.stringify(outra));
  campos.delete("de_conta");
  const semCampo = await enviar("conta-a", campos);
  confere("sem o campo, não grava nada", semCampo.status === 303 && semCampo.para.endsWith("/app/conta-mudou?envio=1") && semCampo.escritas === "", JSON.stringify(semCampo));

  const pagina = await abrir("/app/conta-mudou?envio=1&outra=1", "conta-b");
  confere("a página da conta diz de quem ela é e não fica em cache", pagina.status === 200 && (await pagina.text()).includes("conta-b@exemplo.com.br") && (pagina.headers.get("cache-control") ?? "").includes("no-store"), pagina.headers.get("cache-control"));

  // As telas que gravam na conta sem dizer qual: o HTML do servidor já diz, antes de qualquer JavaScript. O mesmo endereço
  // pedido de novo com outra conta, como faz o voltar do navegador, diz a outra.
  for (const [caminho, frase] of [["/app/definir-senha", "Você está definindo a senha da conta"], ["/app/convite", "Você está aceitando o convite com a conta"]]) {
    for (const sub of ["conta-a", "conta-b"]) {
      const resposta = await abrir(caminho, sub);
      const html = await resposta.text();
      const linha = new RegExp(`${frase}(?:<!-- -->| )*<strong[^>]*>${sub}@exemplo\\.com\\.br</strong>`).exec(html);
      confere(`${caminho} com ${sub}: o HTML já diz a conta, acima da tela`, linha !== null && linha.index < html.indexOf("<main") && (resposta.headers.get("cache-control") ?? "").includes("no-store"), resposta.status);
    }
  }
  confere("as outras telas não levam o e-mail", !(await (await abrir("/app/preferencias", "conta-a")).text()).includes("conta-a@exemplo.com.br"));
} catch (erro) {
  falhas.push(String(erro));
  console.error("ERRO", erro);
} finally {
  servidor?.kill();
  falso.closeAllConnections();
  falso.close();
  if (guardado) writeFileSync(VARIAVEIS, guardado);
  else rmSync(VARIAVEIS, { force: true });
}

if (falhas.length > 0) process.exit(1);
