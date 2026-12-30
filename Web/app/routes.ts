import { type RouteConfig, index, prefix, route } from "@react-router/dev/routes";

export default [
  index("rotas/inicio.tsx"),
  route("entrar", "rotas/entrar.tsx"),
  // Login social (OAuth PKCE via autenticar-social). Só funciona no DEV com APPLE_ENTRAR / GOOGLE_ENTRAR = "ligado".
  // Com GOOGLE_DIRETO_CLIENT_ID, o Google vai e volta direto, sem o endereço do Supabase (servidor/google-direto.ts).
  route("entrar/apple", "rotas/entrar-apple.ts"),
  route("entrar/apple/retorno", "rotas/entrar-apple-retorno.ts"),
  route("entrar/google", "rotas/entrar-google.ts"),
  route("entrar/google/retorno", "rotas/entrar-google-retorno.ts"),
  route("criar-conta", "rotas/criar-conta.tsx"),
  route("recuperar-senha", "rotas/recuperar-senha.tsx"),
  route("definir-senha", "rotas/definir-senha.tsx"),
  route("sair", "rotas/sair.ts"),
  route("cadastro", "rotas/cadastro.tsx"),
  route("aceitar-termos", "rotas/aceitar-termos.ts"),
  route("saude", "rotas/saude.ts"),
  // Instalar na tela de início e a página que o service worker mostra sem rede (fase 4)
  route("instalar", "rotas/instalar.tsx"),
  route("sem-conexao", "rotas/sem-conexao.ts"),
  route("avisos", "rotas/avisos.tsx"),
  route("avisos/texto-neutro", "rotas/avisos-texto-neutro.ts"),
  route("avisos/registro", "rotas/avisos-registro.ts"),
  // O toque num aviso: escolhe a tela pelo papel de quem está na sessão
  route("aviso", "rotas/aviso.ts"),
  // A vaga pelo link, sem login (para compartilhar)
  route("v/:vagaId", "rotas/publico/vaga.tsx"),
  // Denunciar imagem íntima sem ter conta. Só com DENUNCIA_SEM_CONTA = "ligado"; sem ela, 404.
  route("denunciar-imagem-intima", "rotas/denunciar-imagem-intima.tsx"),

  // Conta suspensa, contestação e suporte (os dois lados)
  route("conta/suspensa", "rotas/conta/suspensa.tsx"),
  // Qual conta está aberta: para onde vai o envio que não conferiu e a aba que percebeu a troca
  route("conta-mudou", "rotas/conta-mudou.tsx"),
  // Minha conta: exportar os dados e excluir a conta (2.11)
  route("conta/documento", "rotas/conta/documento.tsx"),
  route("conta", "rotas/conta/dados.tsx"),
  route("conta/aparencia", "rotas/conta/aparencia.tsx"),
  route("conta/meus-dados", "rotas/conta/meus-dados.ts"),
  // Volta da Apple na exclusão de quem tem "Entrar com a Apple": o endereço está cadastrado na Apple
  route("conta/apple-exclusao", "rotas/conta/apple-exclusao.ts"),
  // Relatório dos turnos para baixar (3.17)
  route("conta/relatorio", "rotas/conta/relatorio.tsx"),
  route("conta/relatorio/arquivo", "rotas/conta/relatorio-arquivo.ts"),
  route("suporte/:turnoId", "rotas/suporte.tsx"),

  // Páginas públicas (textos do marketing)
  route("como-funciona/casa", "rotas/publico/como-funciona-casa.tsx"),
  route("como-funciona/profissional", "rotas/publico/como-funciona-profissional.tsx"),
  route("perguntas", "rotas/publico/perguntas.tsx"),
  // Mapa do site para buscadores (5.4): só as páginas públicas acima
  route("sitemap.xml", "rotas/publico/sitemap.ts"),

  // Lado do profissional
  route("vagas", "rotas/profissional/vagas.tsx"),
  route("vagas/:vagaId", "rotas/profissional/vaga.tsx"),
  route("candidaturas", "rotas/profissional/candidaturas.tsx"),
  route("turnos", "rotas/profissional/turnos.tsx"),
  route("turnos/:turnoId", "rotas/profissional/turno.tsx"),
  route("perfil", "rotas/profissional/perfil.tsx"),
  // Mudar as regiões e os serviços de um perfil que já existe
  route("perfil/regioes", "rotas/profissional/regioes.tsx"),
  route("perfil/servicos", "rotas/profissional/servicos.tsx"),
  route("perfil/horarios", "rotas/profissional/horarios.tsx"),
  route("perfil/ponto", "rotas/profissional/ponto.tsx"),
  // A própria foto de perfil: ver, enviar, trocar e remover (RN37)
  route("perfil/foto", "rotas/profissional/foto-de-perfil.tsx"),
  route("chamadas", "rotas/profissional/chamadas.tsx"),
  route("chamadas/:chamadaId", "rotas/profissional/chamada.tsx"),
  route("denunciar", "rotas/profissional/denunciar.tsx"),
  route("bloqueados", "rotas/profissional/bloqueados.tsx"),
  route("preferencias", "rotas/profissional/preferencias.tsx"),
  // "Por que recebo vagas" com os critérios da conta e o pedido de revisão do despacho (RF27)
  route("por-que-recebo-vagas", "rotas/profissional/por-que-recebo-vagas.tsx"),
  // Cadastro do profissional em passos (2.8): funções, ponto base e regiões atendidas
  route("perfil/cadastro", "rotas/profissional/cadastro.tsx"),

  // Lado do contratante
  // Contratante (2C, Citrino): painel da casa e publicar vaga. Só se acrescenta neste bloco.
  ...prefix("painel", [
    index("rotas/contratante/painel.tsx"),
    route("publicar", "rotas/contratante/publicar-vaga.tsx"),
    route("escala", "rotas/contratante/publicar-escala.tsx"),
    route("vagas/:vagaId", "rotas/contratante/vaga.tsx"),
  ]),

  // Dia do turno da casa (C4 e C5): bloco próprio, fora do prefixo do painel e das vagas
  route("casa/turnos", "rotas/contratante/turno/lista.tsx"),
  route("casa/turnos/:turnoId", "rotas/contratante/turno/detalhe.tsx"),
  // Quem já trabalhou na casa, uma linha por pessoa. Só com PROFISSIONAIS_DA_CASA = "ligado"; sem ela, volta ao painel.
  route("casa/profissionais", "rotas/contratante/profissionais.tsx"),
  route("casa/profissionais/:profissionalId", "rotas/contratante/profissional.tsx"),
  route("casa/denunciar", "rotas/contratante/moderacao/denunciar.tsx"),
  route("casa/bloqueados", "rotas/contratante/moderacao/bloqueados.tsx"),

  // Busca de profissionais e chamada direta da casa (3.8)
  route("casa/busca", "rotas/contratante/busca.tsx"),
  // Cadastro da casa (2.9)
  route("casa/cadastro", "rotas/contratante/cadastro-casa.tsx"),
  route("casa/chamadas", "rotas/contratante/chamadas.tsx"),
  // Pessoas da casa e o link de convite (3.16 e 5.7)
  route("casa/membros", "rotas/contratante/membros.tsx"),
  route("convite", "rotas/convite.tsx"),

  // Equipe de confiança da casa (3.9)
  route("casa/equipe", "rotas/contratante/equipe.tsx"),

  // Sempre por último: o que não casa com nada acima.
  route("*", "rotas/outras.tsx"),
] satisfies RouteConfig;
