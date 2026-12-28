package br.com.frila.feature.vagas.publicacao

/** Textos da publicação de vaga (paridade com `TextosPublicarVaga` de `PublicarVaga.swift`). */
object TextosPublicarVaga {
    const val NA_FILA = "A vaga vai publicar quando a conexão voltar."
    const val RECUSADA_NA_FILA = "Não foi possível publicar a vaga que ficou na fila. Preencha de novo e tente novamente."
    const val TITULO = "Nova vaga"
    const val ROTULO_VOLTAR = "Voltar"
    const val FUNCAO = "Função"
    const val FUNCAO_SELECIONAR = "Selecione uma função"
    const val FUNCAO_ESCOLHA = "Escolha a função"
    const val FUNCOES_CARREGANDO = "Carregando funções…"
    const val FUNCOES_FALHA = "Não foi possível carregar as funções."
    const val QUANDO = "Quando"
    const val INICIO = "Início"
    const val FIM = "Fim"
    const val DATA_DO_INICIO = "Data do início"
    const val HORA_DO_INICIO = "Hora do início"
    const val DATA_DO_FIM = "Data do fim"
    const val HORA_DO_FIM = "Hora do fim"
    const val CONFIRMAR = "Confirmar"
    const val CANCELAR = "Cancelar"
    const val DURACAO = "Duração: %s"
    const val MODO = "Como preencher a vaga"
    const val MODO_URGENCIA = "Urgência"
    const val MODO_SELECAO = "Seleção"
    const val MODO_URGENCIA_EXPLICACAO = "O primeiro profissional que aceitar é confirmado na hora."
    const val MODO_SELECAO_EXPLICACAO =
        "Você escolhe entre os candidatos. O início precisa estar a mais de 24 horas, e a vaga fecha sozinha 24 horas antes se ninguém for escolhido."
    const val MODO_SELECAO_SO_COM_ANTECEDENCIA = "A seleção fica disponível para vagas que começam em mais de 24 horas."

    /** D2 (0.2.38): o prazo exato de escolha, mostrado na publicação (textos do iOS). */
    fun modoSelecaoPrazo(dataEHora: String) = "Você terá até $dataEHora para escolher. Depois disso a vaga fecha sozinha."
    const val MODO_SELECAO_PRAZO_CURTO = "Prazo curto: você terá menos de 12 horas para escolher antes de a vaga fechar."
    const val LOCAL = "Endereço do turno"
    const val LOCAL_AJUDA = "Vem preenchido com o endereço do estabelecimento. O check-in dos profissionais usa o ponto do cadastro."
    const val VALOR = "Valor por pessoa (R$)"
    const val VALOR_AJUDA = "O profissional recebe o valor integral. Ex.: 140 ou 140,50."
    const val VALOR_MUITO_BAIXO = "Valor muito baixo."
    const val VALOR_MUITO_ALTO = "Valor muito alto, confira."
    const val POSICOES = "Posições"
    const val POSICOES_AJUDA = "De 1 a 200."
    const val MAIS_UMA_POSICAO = "Mais uma posição"
    const val MENOS_UMA_POSICAO = "Menos uma posição"
    const val TOTAL_DA_VAGA = "Total da vaga: %s"
    const val TOTAL_SINGULAR = "Valor de 1 pessoa, pago direto a ela"
    const val TOTAL_PLURAL = "Soma de %d pessoas, pago direto a cada uma"
    const val VALOR_POR_HORA = "Cerca de %s por hora"
    const val INCLUSOS = "Inclusos e o que levar"
    const val REFEICAO = "Refeição inclusa"
    const val TRANSPORTE = "Transporte incluso"
    const val MATERIAL = "Precisa levar material"
    const val RESPONSAVEL = "Quem recebe o profissional no local"
    const val MAIS_OPCOES = "Mais opções"
    const val MAIS_OPCOES_AJUDA = "Traje, rateio dos 10%, observações e aviso se a vaga seguir vazia"
    /** O estado que o leitor de tela anuncia na linha "Mais opções" (iOS `maisOpcoesAberto`/`maisOpcoesFechado`, `PublicarVaga.swift:47-48`). */
    const val MAIS_OPCOES_ABERTO = "Aberto"
    const val MAIS_OPCOES_FECHADO = "Fechado"
    const val TRAJE = "Traje"
    const val ALERTA = "Avisar se a vaga seguir vazia"
    const val ALERTA_2_HORAS = "2 horas antes"
    const val ALERTA_3_HORAS = "3 horas antes"
    const val ALERTA_6_HORAS = "6 horas antes"

    /** O rótulo de cada antecedência do aviso (mesmos textos do iOS, `TextosPublicarVaga.alerta*Horas`). */
    fun alertaAntecedencia(minutos: Int): String = when (minutos) {
        120 -> ALERTA_2_HORAS
        360 -> ALERTA_6_HORAS
        else -> ALERTA_3_HORAS
    }
    const val RATEIO = "Participa do rateio dos 10%"
    const val OBSERVACOES = "Observações"
    /** Texto exato aprovado pelo Jurídico (pedido 20). */
    const val OBSERVACOES_AVISO = "Não escreva endereço, nome ou telefone aqui. Todo profissional que abrir a vaga vê este texto."
    /** Texto exato aprovado pelo Jurídico (pedido 22). */
    const val OBSERVACOES_AJUDA = "Ex.: o que levar e como é o serviço."
    const val PUBLICAR = "Publicar vaga"
    const val PREVIA = "Prévia"
    const val PREVIA_TITULO = "Prévia da vaga"
    const val PREVIA_EXPLICACAO = "É assim que o profissional vai ver a vaga antes de ser confirmado. Nada foi publicado ainda."
    /** A mesma frase que o servidor manda no lugar do nome a quem ainda não foi confirmado. */
    const val PREVIA_QUEM_RECEBE = "Informado após a confirmação"
    const val PREVIA_ENDERECO_COM_CPF = "Se a sua casa foi cadastrada com CPF, o profissional vê só a região até ser confirmado."
    const val PREVIA_VOLTAR = "Voltar e corrigir"
    const val PUBLICANDO = "Publicando…"
    const val TENTAR_NOVAMENTE = "Tentar novamente"
    const val PENDENTE =
        "A publicação não foi concluída. Toque em tentar novamente: a mesma vaga é reenviada, sem criar outra."
    const val CONCLUIDA = "Vaga publicada."

    const val CAMPO_OBRIGATORIO = "Preencha este campo."
    const val CAMPO_INVALIDO = "Confira o valor informado."

    /** `422 campo_invalido` em `observacoes`: o filtro de contato (diretriz 1.2). Paridade com `TextosPublicarVaga.erroAntiContato` do iOS. */
    const val ERRO_ANTI_CONTATO = "Tire telefone, e-mail, link ou Pix das observações. Combine tudo pelo Frila."
    const val FUNCAO_CAMPO = "Escolha uma função."
    const val LOCAL_CAMPO = "Informe o endereço."
    const val VALOR_CAMPO = "Informe um valor maior que zero."
    const val POSICOES_CAMPO = "Informe de 1 a 200 posições."
    const val HORARIO_INICIO_CAMPO = "O início precisa estar no futuro."
    const val HORARIO_INICIO_LIMITE_DIAS_CAMPO = "Escolha uma data em até 60 dias."
    const val HORARIO_FIM_CAMPO = "O fim precisa ser depois do início."
    const val SELECAO_SEM_ANTECEDENCIA_CAMPO = "A seleção exige início a mais de 24 horas."
    const val RESPONSAVEL_CAMPO = "Informe quem recebe o profissional no local."
    const val ESTABELECIMENTO_CAMPO = "Não encontramos o estabelecimento cadastrado."

    const val ERRO_CONFIRA_CAMPOS = "Confira os campos indicados."
    const val ERRO_SELECAO_SEM_ANTECEDENCIA =
        "O modo seleção exige início a mais de 24 horas. Escolha outro horário ou publique como urgência."
    const val ERRO_PERFIL_INCOMPATIVEL = "Esta conta é de profissional. Só contratantes publicam vagas."
    const val ERRO_SEM_PERMISSAO = "Você não tem permissão para publicar vagas neste estabelecimento."
    const val ERRO_CONTA_SUSPENSA = "Sua conta está suspensa. Enquanto a suspensão durar, não é possível publicar."
    const val ERRO_SESSAO = "Sua sessão expirou. Entre de novo."
    const val ERRO_SEM_REDE = "Sem conexão. Verifique sua internet e tente novamente."
    const val ERRO_GENERICO = "Não foi possível publicar a vaga. Tente novamente."
}
