import { createElement, type ComponentType, type ReactNode } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter } from "react-router";
import { describe, expect, it, vi } from "vitest";

import ComoFuncionaCasa from "../app/rotas/publico/como-funciona-casa";
import ComoFuncionaProfissional from "../app/rotas/publico/como-funciona-profissional";
import { carregarCondicoes } from "../app/rotas/publico/carregar";
import { InicioPublico } from "../app/rotas/publico/inicio-publico";
import Perguntas from "../app/rotas/publico/perguntas";
import { condicoesPublicas } from "../app/servidor/publico";
import { publico } from "../app/textos/publico";

const env = vi.hoisted(() => ({}) as Record<string, string>);
vi.mock("cloudflare:workers", () => ({ env }));

const p = publico;
const configuracao = (recursos: Record<string, boolean>) =>
  ({ estado: "ok", configuracao: { plataforma: "web", versao_minima: "1.0.0", versao_recomendada: "1.0.0", url_da_loja: "x", recursos } }) as const;
const desligado = condicoesPublicas({ estado: "sem_configuracao" });
const ligado = condicoesPublicas(configuracao({ chamada_direta: true, busca_profissionais: true }));
// React escapa aspas e apóstrofos no HTML: compara com o texto escapado.
const html = (no: ReactNode) => renderToStaticMarkup(createElement(MemoryRouter, null, no)).replace(/&quot;/g, '"').replace(/&#x27;/g, "'");
const telas = (c: typeof desligado) =>
  [
    html(createElement(ComoFuncionaCasa as ComponentType<{ loaderData: typeof c }>, { loaderData: c })),
    html(createElement(ComoFuncionaProfissional as ComponentType<{ loaderData: typeof c }>, { loaderData: c })),
    html(createElement(Perguntas as ComponentType<{ loaderData: typeof c }>, { loaderData: c })),
    html(createElement(InicioPublico, { condicoes: c })),
  ].join("\n");

describe("condições de exibição do marketing", () => {
  it("chamada direta só com chamada_direta E busca_profissionais ligados na web", () => {
    expect(desligado.chamadaDireta).toBe(false);
    expect(condicoesPublicas(configuracao({ chamada_direta: true })).chamadaDireta).toBe(false);
    expect(ligado.chamadaDireta).toBe(true);
  });

  it("sem os recursos: nada de chamada direta nem equipe", () => {
    const tudo = telas(desligado);
    for (const escondido of [p.comoFuncionaCasa.passo6Titulo, p.comoFuncionaCasa.passo6CorpoChamada, p.comoFuncionaCasa.passo6CorpoEquipe, p.comoFuncionaProfissional.passo6Titulo, p.perguntas.chamadaDiretaPergunta]) {
      expect(tudo, escondido).not.toContain(escondido);
    }
    expect(tudo).toContain(p.perguntas.dadosResposta);
    expect(tudo).toContain(p.comoFuncionaCasa.passo5Titulo);
  });

  it("com a chamada direta ligada: o passo 6 e a pergunta aparecem; a equipe segue escondida", () => {
    const tudo = telas(ligado);
    expect(tudo).toContain(p.comoFuncionaCasa.passo6CorpoChamada);
    expect(tudo).toContain(p.comoFuncionaProfissional.passo6Corpo);
    expect(tudo).toContain(p.perguntas.chamadaDiretaPergunta);
    expect(tudo).not.toContain(p.comoFuncionaCasa.passo6CorpoEquipe);
  });

  it("a resposta sobre os dados leva à página da exclusão; as Regras da Comunidade seguem fora", () => {
    const tudo = telas(desligado);
    expect(tudo).toMatch(/com os turnos em <a href="https:\/\/frilabr\.com\/excluir-conta"[^>]*>frilabr\.com\/excluir-conta<\/a>\./);
    expect(tudo).not.toContain(p.rodape.comunidade);
    expect(tudo).not.toMatch(/anonimizad|\{link\}/);
  });

  it("denúncia sem conta: o rodapé das quatro páginas leva à página só com DENUNCIA_SEM_CONTA ligado", async () => {
    const link = /<a [^>]*href="\/denunciar-imagem-intima"[^>]*>Denunciar imagem íntima ou violência contra a mulher<\/a>/g;
    expect(telas(desligado)).not.toContain("denunciar-imagem-intima");
    expect(telas(condicoesPublicas({ estado: "sem_configuracao" }, null, true)).match(link)).toHaveLength(4);

    for (const valor of ["", "desligado", "sim"]) {
      env.DENUNCIA_SEM_CONTA = valor;
      expect((await carregarCondicoes()).denunciaSemConta, valor).toBe(false);
    }
    env.DENUNCIA_SEM_CONTA = "ligado";
    expect((await carregarCondicoes()).denunciaSemConta).toBe(true);
    delete env.DENUNCIA_SEM_CONTA;
  });

  it("App Store: só com link da apple vindo da configuração; nunca link inventado", () => {
    expect(telas(desligado)).not.toContain(p.inicio.iphoneAcao);
    expect(condicoesPublicas({ estado: "sem_configuracao" }, "https://outro.example/app").linkDaAppStore).toBeNull();
    const comLink = condicoesPublicas({ estado: "sem_configuracao" }, "https://apps.apple.com/br/app/frila/id1");
    expect(html(createElement(InicioPublico, { condicoes: comLink }))).toContain('href="https://apps.apple.com/br/app/frila/id1"');
  });
});

describe("as páginas públicas só prometem o que o Frila faz", () => {
  const tudo = telas(ligado);

  it("endereço: os textos não dizem quando ele aparece; a vaga mostra a região", () => {
    expect(p.comoFuncionaProfissional.passo3Corpo).toBe("Cada vaga mostra a casa, a função, a região, a data, o horário e o valor do turno.");
    expect(tudo).not.toMatch(/depois que o turno é confirmado/i);
    expect(tudo).not.toMatch(/endereço completo antes de se candidatar/i);
    expect(tudo).not.toMatch(/endereço aparece/i);
  });

  it("entrada: e-mail e senha, com código em aparelho não lembrado; nunca sem senha", () => {
    expect(tudo).not.toMatch(/sem senha/i);
    expect(p.perguntas.entrarResposta).toMatch(/e-mail e senha.*aparelho que o Frila ainda não lembra.*código de 6 dígitos/);
    for (const passo1 of [p.comoFuncionaCasa.passo1Corpo, p.comoFuncionaProfissional.passo1Corpo]) expect(passo1).toMatch(/e-mail e senha/);
  });

  it("funções: só as que estão no catálogo do servidor (não há caixa)", () => {
    expect(tudo).not.toMatch(/\bcaixa\b/i);
  });

  it("sem prioridade da equipe, sem presença por localização e sem promessa de pagamento", () => {
    expect(JSON.stringify(p)).not.toMatch(/prioridade|geolocaliz|aproximação|garant|pagamento/i);
  });

  it("aviso de vaga: função, 15 km e horário; a lista mostra todas as vagas abertas", () => {
    expect(p.perguntas.vagaResposta).toMatch(/função.*15 km.*horário.*lista/s);
  });

  it("localização: também é lida no cadastro da casa", () => {
    expect(p.perguntas.localizacaoResposta).toMatch(/presença ou a saída.*cadastro da casa/);
  });

  it("denúncia: pelos detalhes do turno (a web não tem denúncia no perfil)", () => {
    expect(p.perguntas.problemaResposta).not.toMatch(/perfil/);
    expect(tudo).not.toMatch(/nos detalhes do turno ou no perfil/i);
  });

  it("imprevisto: reabrir a vaga depois de 15 minutos, faltando mais de 1 hora para o fim", () => {
    expect(p.comoFuncionaCasa.imprevistoCorpo).toMatch(/15 minutos.*mais de 1 hora para o fim/);
    expect(tudo).not.toMatch(/Se alguém faltar ou atrasar, você libera o lugar/i);
  });

  it("seleção: só para turnos que começam daqui a mais de 24 horas", () => {
    for (const texto of [p.comoFuncionaCasa.passo3Corpo, p.perguntas.modosResposta]) expect(texto).toMatch(/mais de 24 horas/);
  });

  it("ponto base não é chamado de endereço", () => {
    expect(p.comoFuncionaProfissional.passo2Corpo).toMatch(/ponto base/);
    expect(tudo).not.toMatch(/o endereço de onde/i);
  });

  it("chamada direta: não vem só das casas onde a pessoa já trabalhou", () => {
    expect(tudo).not.toMatch(/Receba chamadas das casas onde você já trabalhou/i);
  });

  it("avaliação: só com a presença confirmada", () => {
    expect(p.perguntas.avaliacaoResposta).toMatch(/presença confirmada/);
  });
});
