/** Textos do cadastro da casa na web (2.9). As frases dos campos seguem as do app (TextosCadastro). */
export const contratanteCadastro = {
  tituloDaAba: "Cadastrar a casa · Frila",
  titulo: "Dados do negócio",
  abrir: "Cadastrar uma casa",
  nome: "Nome do estabelecimento",
  documento: "CNPJ ou CPF",
  ajudaDoDocumento: "Do jeito que está no documento. O CNPJ pode ter letras.",
  tipo: "Tipo do estabelecimento",
  escolhaOTipo: "Escolha o tipo",
  tipos: {
    food_service: "Alimentação",
    evento: "Evento",
    varejo: "Varejo",
    logistica: "Logística",
    servico_domestico: "Serviço doméstico",
    outro: "Outro",
  },
  endereco: "Endereço",
  ajudaDoEndereco: "Logradouro, número e complemento.",
  regiao: "Região Administrativa",
  escolhaARegiao: "Selecione a Região Administrativa",
  ajudaDaRegiao: "A Região Administrativa do DF onde o estabelecimento fica. Ex.: Plano Piloto, Águas Claras, Taguatinga.",
  salvar: "Cadastrar a casa",
  salvando: "Cadastrando…",
  voltar: "Voltar ao painel",
  // Título da caixa em toda recusa do cadastro.
  naoCadastrada: "A casa não foi cadastrada",
  // Sem a resposta do servidor, a casa pode ter sido cadastrada: aqui não se diz que não foi.
  semConfirmacao: {
    titulo: "Não deu para confirmar o cadastro.",
    corpo: "Veja no painel se a casa já aparece antes de tentar de novo.",
    abrirPainel: "Abrir o painel",
  },
  ponto: {
    titulo: "Ponto do estabelecimento",
    ajuda: "Esteja no endereço da casa e toque no botão: o navegador pede a sua localização uma vez, e ela vira o ponto da casa, que mede a distância até os profissionais. Nada mais é guardado.",
    botao: "Estou no endereço agora",
    marcarDeNovo: "Marcar o ponto de novo",
    lendo: "Lendo a localização…",
    marcado: "Ponto marcado.",
    marcadoForaDoDF: "Ponto marcado. Ele parece fora do Distrito Federal: por ora, o Frila atende só o DF.",
    avisos: {
      negado: "Sem a permissão de localização não dá para marcar o ponto, e sem o ponto a casa não é cadastrada. Permita a localização para este site no navegador e toque de novo.",
      sem_sinal: "Não deu para ler a localização agora. Confira se ela está ligada no aparelho e toque de novo.",
      impreciso: "A localização veio imprecisa demais (mais de 1 km). Tente pelo celular, no endereço da casa.",
      fora_do_brasil: "A localização lida está fora do Brasil. Desligue VPN ou localização simulada e toque de novo, no endereço da casa.",
      sem_suporte: "Este navegador não lê a localização. Abra esta página pelo celular, no endereço da casa.",
    },
  },
  erros: {
    nome: "Informe o nome do estabelecimento.",
    documento: "Informe um CNPJ (14 caracteres) ou CPF (11 números).",
    tipo: "Escolha o tipo do estabelecimento.",
    endereco: "Informe o endereço.",
    // Preenchido e recusado pelo servidor (filtro de texto): pedir para "informar" diria que o campo está vazio.
    nomeNaoAceito: "Este nome não foi aceito. Confira o texto e escreva de outro jeito.",
    enderecoNaoAceito: "Este endereço não foi aceito. Confira o texto e escreva de outro jeito.",
    regiao_administrativa: "Escolha a Região Administrativa na lista.",
    sem_ponto: "Marque o ponto: toque em \"Estou no endereço agora\" quando estiver na casa.",
    fora_do_brasil: "O ponto marcado está fora do Brasil. Marque de novo, no endereço da casa.",
    ponto: "O ponto não pôde ser usado. Marque de novo, no endereço da casa.",
    temErro: "Confira os campos marcados.",
    // Recusa do documento pelo servidor (409). A tela não afirma que o documento já existe (Jurídico): nem no texto,
    // nem em nome que vá para o HTML.
    documentoNaoAceito:
      "Não foi possível cadastrar este CNPJ ou CPF. Se o negócio já está no Frila e é seu, entre com o e-mail usado naquele cadastro ou peça um convite a quem administra. Se não conseguir, fale com o suporte.",
    // Marca no próprio campo, curta: o que fazer está na caixa.
    documentoNaoAceitoNoCampo: "Não foi possível cadastrar este CNPJ ou CPF.",
    // Quantidade certa de números, recusada pelo servidor.
    documentoRecusado: "Este número não é válido. Confira os números do CNPJ ou CPF.",
    documentoRecusadoNoCampo: "Confira os números.",
    perfil_incompativel: "Esta área é de quem contrata. A sua conta é de profissional.",
    conta_suspensa: "A sua conta está suspensa e não pode cadastrar uma casa.",
    indisponivel: "O Frila não respondeu como devia. O que você preencheu continua aqui. Tente de novo em um minuto.",
    regioes: "Não deu para carregar as Regiões Administrativas agora. Recarregue a página.",
  },
} as const;
