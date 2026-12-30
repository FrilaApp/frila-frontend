/**
 * As páginas que não podem esperar a conta ficar em dia.
 *
 * A denúncia de quem não tem conta não depende de sessão, e senha ou documento pendente não podem barrar o aviso: ela sai
 * antes de a sessão ser resolvida, sem ler, renovar ou apagar cookie, e os contextos ficam como os de quem não entrou.
 *
 * As outras que abrem sem conta continuam sabendo quem entrou (a vaga pelo link muda o botão); só não mandam à etapa da
 * conta. Quem manda são as telas que pedem conta, e é lá que a pessoa termina o cadastro.
 */
import { BASE } from "./porteiro";

/** A rota do pedido, no HTML e no `.data`, com ou sem a barra no fim, e com as maiúsculas que vierem (o roteador aceita). */
export const rotaDe = (request: Request) => new URL(request.url).pathname.toLowerCase().replace(/(\/_)?\.data$/, "").replace(/\/+$/, "");

const ABREM_SEM_CONTA = /^\/(v\/[^/]+|como-funciona\/(casa|profissional)|perguntas|sitemap\.xml|instalar|avisos\/texto-neutro)$/;

export const abreSemConta = (request: Request): boolean => ABREM_SEM_CONTA.test(rotaDe(request).slice(BASE.length));

export const paginaForaDaSessao = (request: Request): boolean => rotaDe(request) === `${BASE}/denunciar-imagem-intima`;
