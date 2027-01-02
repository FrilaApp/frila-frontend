package br.com.frila.feature.estabelecimento

/** Textos do cadastro (paridade com `TextosCadastro` de `CadastroEstabelecimento.swift`). */
object TextosCadastroEstabelecimento {
    const val TITULO = "Dados do negócio"
    const val SUBTITULO = "Conta de contratante"
    const val ROTULO_VOLTAR = "Voltar"
    const val NOME = "Nome do estabelecimento"
    const val DOCUMENTO = "CNPJ ou CPF"
    const val DOCUMENTO_AJUDA = "Do jeito que está no documento. O CNPJ pode ter letras."
    const val TIPO = "Tipo do estabelecimento"
    const val ENDERECO = "Endereço"
    const val ENDERECO_AJUDA = "Logradouro, número e complemento."
    /** Com o endereço escolhido na busca: mudar outra parte do texto desmarca o ponto. */
    const val ENDERECO_COMPLEMENTO_AJUDA =
        "Loja, bloco ou sala: escreva no fim, depois de uma vírgula (%d de %d caracteres). " +
            "Se passar disso ou mudar o resto, o ponto no mapa sai e é preciso buscar de novo."
    const val COMPLEMENTO_PASSOU_DO_LIMITE =
        "O complemento passou de %d caracteres, e o ponto no mapa saiu. " +
            "Busque o endereço de novo e escreva um complemento mais curto."
    const val COMPLEMENTO_SEM_SEPARAR =
        "O texto acrescentado ficou grudado no endereço, e o ponto no mapa saiu. Busque o endereço de novo, " +
            "escolha o resultado e escreva o complemento depois de uma vírgula (até %d caracteres)."
    const val BUSCAR_ENDERECO = "Buscar endereço"
    const val BUSCANDO_ENDERECO = "Buscando…"
    const val ENDERECOS_ENCONTRADOS = "Endereços encontrados"
    const val ENDERECO_SEM_RESULTADO = "Não encontramos esse endereço. Confira o texto e busque de novo."
    const val ENDERECO_ERRO_DA_BUSCA = "Não foi possível buscar o endereço agora. Tente de novo em instantes."
    const val ENDERECO_BUSCA_INDISPONIVEL = "Este aparelho não faz busca de endereço. Informe a latitude e a longitude abaixo."
    const val ENDERECO_ESCOLHER_NA_BUSCA = "Toque em \"Buscar endereço\" e escolha o endereço na lista."
    const val ENDERECO_FORA_DA_BUSCA = "Meu endereço não aparece na busca"
    const val REGIAO = "Região Administrativa"
    const val REGIAO_SELECIONAR = "Selecione a Região Administrativa"
    const val REGIAO_AJUDA = "A Região Administrativa do DF onde o estabelecimento fica. Ex.: Plano Piloto, Águas Claras, Taguatinga."
    /** Igual a `TextosDeCobertura.estabelecimento` do iOS (`AvisoForaDoDF.swift`): cadastro fora do DF bloqueado. */
    const val AVISO_FORA_DO_DF =
        "Este endereço fica fora do Distrito Federal. Por enquanto, o Frila atende apenas o Distrito Federal, então não é possível concluir o cadastro fora do DF."
    /** Igual a `TextosDeCobertura.coberturaNaoConfirmada` do iOS (`AvisoForaDoDF.swift`): fail-closed sem UF confiável. */
    const val ERRO_COBERTURA_NAO_CONFIRMADA =
        "Não foi possível confirmar se este endereço fica no Distrito Federal. Busque o endereço pela lista ou tente novamente com conexão."
    const val PONTO = "Ponto do estabelecimento"
    const val PONTO_NAO_MARCADO = "Ponto ainda não marcado. Ele sai do endereço que você escolher na busca."
    const val PONTO_MARCADO = "Ponto marcado em: %s"
    const val PONTO_AJUDA = "Informe a coordenada em graus decimais. Ex.: latitude -15,7801 e longitude -47,9292."
    const val LATITUDE = "Latitude"
    const val LONGITUDE = "Longitude"
    const val CADASTRAR = "Cadastrar estabelecimento"
    const val CADASTRANDO = "Cadastrando…"
    const val CONCLUIDO = "Estabelecimento cadastrado."
    const val CANCELAR = "Cancelar"

    const val CAMPO_OBRIGATORIO = "Preencha este campo."
    const val DOCUMENTO_INVALIDO = "Informe um CNPJ (14 caracteres) ou CPF (11 números)."
    const val REGIAO_INVALIDA = "Escolha uma Região Administrativa do Distrito Federal."
    const val COORDENADA_INVALIDA = "Confira o valor informado."
    const val CAMPO_INVALIDO = "Confira o valor informado."

    const val ERRO_DOCUMENTO_DUPLICADO =
        "CNPJ ou CPF: este documento já tem um estabelecimento no Frila. Se o negócio é seu, entre com o e-mail usado nesse cadastro."
    const val ERRO_CONFIRA_CAMPOS = "Confira os campos indicados."
    const val ERRO_PERFIL_INCOMPATIVEL = "Esta conta é de profissional. O cadastro de estabelecimento é só para contratantes."
    const val ERRO_SEM_PERMISSAO = "Você não tem permissão para cadastrar um estabelecimento."
    const val ERRO_CONTA_SUSPENSA = "Sua conta está suspensa. Enquanto a suspensão durar, não é possível cadastrar."
    const val ERRO_SESSAO = "Sua sessão expirou. Entre de novo."
    const val ERRO_LIMITE_EXCEDIDO = "Você tentou muitas vezes. Espere uma hora e tente de novo."
    const val ERRO_SEM_REDE = "Sem conexão. Verifique sua internet e tente novamente."
    const val ERRO_GENERICO = "Não foi possível cadastrar o estabelecimento. Tente novamente."
}
