import Foundation

public enum CodigoErroAPI: String, Codable, CaseIterable, Sendable {
    case naoAutenticado = "nao_autenticado"
    case semPermissao = "sem_permissao"
    case contatoExpirado = "contato_expirado"
    /// `contato_do_turno` desativada na 0.2.122 (`410`): o Frila não troca contato entre as partes.
    case contatoDescontinuado = "contato_descontinuado"
    case naoEncontrado = "nao_encontrado"
    case posicaoJaPreenchida = "posicao_ja_preenchida"
    case vagaEncerrada = "vaga_encerrada"
    case checkinPendente = "checkin_pendente"
    case checkinJaConfirmado = "checkin_ja_confirmado"
    case posicaoNaoCancelavel = "posicao_nao_cancelavel"
    case candidaturaIndisponivel = "candidatura_indisponivel"
    case avaliacaoJaRegistrada = "avaliacao_ja_registrada"
    case contaExistente = "conta_existente"
    case documentoJaCadastrado = "documento_ja_cadastrado"
    case documentoInvalido = "documento_invalido"
    case documentoJaEmUso = "documento_ja_em_uso"
    case documentoJaInformado = "documento_ja_informado"
    case indisponivel
    case administradorUnico = "administrador_unico"
    case perfilJaExiste = "perfil_ja_existe"
    case campoObrigatorio = "campo_obrigatorio"
    case funcaoNaoMarcada = "funcao_nao_marcada"
    case campoInvalido = "campo_invalido"
    case intervaloMaximoExcedido = "intervalo_maximo_excedido"
    case foraDaJanela = "fora_da_janela"
    case aCaminhoForaDaJanela = "a_caminho_fora_da_janela"
    case registroNoFuturo = "registro_no_futuro"
    case menorDeIdade = "menor_de_idade"
    case perfilIncompativel = "perfil_incompativel"
    case selecaoSemAntecedencia = "selecao_sem_antecedencia"
    case vagaOculta = "vaga_oculta"
    case horarioInvalido = "horario_invalido"
    case inelegivel
    case funcaoIncompativel = "funcao_incompativel"
    case avaliacaoIndisponivel = "avaliacao_indisponivel"
    case reaberturaAntesDaTolerancia = "reabertura_antes_da_tolerancia"
    case semSuspensaoAtiva = "sem_suspensao_ativa"
    case contestacaoJaAberta = "contestacao_ja_aberta"
    case limiteExcedido = "limite_excedido"
    case republicacaoIndisponivel = "republicacao_indisponivel"
    case contaSuspensa = "conta_suspensa"
    case verificacaoIndisponivel = "verificacao_indisponivel"
    case evidenciaIncompleta = "evidencia_incompleta"
    case midiaIndisponivel = "midia_indisponivel"
    case midiaInvalida = "midia_invalida"
    case chamadaJaAberta = "chamada_ja_aberta"
    case chamadaIndisponivel = "chamada_indisponivel"
    case recorrenciaNaoConfirmada = "recorrencia_nao_confirmada"
    case profissionalIndisponivel = "profissional_indisponivel"
    case limiteDeChamadas = "limite_de_chamadas"
    case recursoDesligado = "recurso_desligado"
    /// `403 sem_permissao` com `details: termos_pendentes` (0.2.90): a busca de profissionais exige os Termos 1.1 ou
    /// mais novos aceitos. O código solto também vale, como em `recurso_desligado`.
    case termosPendentes = "termos_pendentes"
    /// `409`, `chamar_profissional` (0.2.95): a casa já tem vaga direta com chamada aberta para o mesmo trabalho
    /// (mesma função, mesmo início e mesmo fim). `details` traz o `vaga_id` dela, um uuid em texto.
    case trabalhoJaAberto = "trabalho_ja_aberto"
    /// `422`, check-in por código (0.2.68): um código só, sem dizer se estava errado, vencido, de outro
    /// turno ou se a distância passou de 100 m. Cada recusa conta como tentativa errada.
    case codigoInvalido = "codigo_invalido"
    /// `409`, check-in por código (0.2.68): `details` `temporario` ou `encerrado`.
    case codigoBloqueado = "codigo_bloqueado"
    /// `422`, check-in por código (0.2.76): profissional fora do raio de proximidade.
    case foraDoRaio = "fora_do_raio"
    /// `422`, check-in por código (0.2.76): localização não informada ou indisponível.
    case semLocalizacao = "sem_localizacao"
    case cursorInvalido = "cursor_invalido"
    case semRede = "sem_rede"
    case respostaInvalida = "resposta_invalida"
    /// `401` (0.2.161): o aparelho ainda não foi confirmado. Nas Edge Functions, que respondem com o status, vira
    /// `nao_autenticado`, com este código em `codigoOriginal`; por RPC chega sem status e fica este.
    case dispositivoNaoVerificado = "dispositivo_nao_verificado"
    /// `403` (0.2.161): a senha precisa ser definida antes de qualquer função.
    case senhaPendente = "senha_pendente"
    /// `409` (0.2.164): os serviços ou as regiões mudaram depois da versão lida. O app ainda não manda a versão.
    case perfilMudou = "perfil_mudou"
    /// 0.2.152: recusas da área da equipe, que só a web tem. O app não as recebe; estão aqui para o catálogo ficar inteiro.
    case casoEncerrado = "caso_encerrado"
    case casoJaAssumido = "caso_ja_assumido"
    case casoMudou = "caso_mudou"
    case casoNaoEstaComVoce = "caso_nao_esta_com_voce"
    case precisaCodigo = "precisa_codigo"
    case suspensaoDecididaPorVoce = "suspensao_decidida_por_voce"
    case termoPendente = "termo_pendente"
    case desconhecido
}

/// Os 6 motivos de recusa da operação republicar_posicoes_restantes (contrato 0.2.41, RR-RN01/03/05).
public enum MotivoRepublicacaoIndisponivel: String, Codable, CaseIterable, Sendable {
    case naoESelecao = "nao_e_selecao"
    case selecaoEmCurso = "selecao_em_curso"
    case vagaCancelada = "vaga_cancelada"
    case jaComecou = "ja_comecou"
    case semPosicoesRestantes = "sem_posicoes_restantes"
    case jaRepublicada = "ja_republicada"
}

/// Quanto o caminho do código está fechado no turno (`409 codigo_bloqueado`, 0.2.68).
public enum BloqueioDoCodigo: String, Equatable, Sendable {
    /// 3 erradas: espere o tempo configurado (hoje 5 minutos).
    case temporario
    /// A sexta errada: o código fecha para o turno, sem nova espera, e vale a confirmação manual.
    case encerrado
}

public extension ErroDaApi {
    /// O bloqueio do `409 codigo_bloqueado`; `nil` em outro erro. Sem `details` conhecido, vale o mais
    /// restritivo (`encerrado`), para o app não prometer uma nova tentativa que o servidor não dá.
    var bloqueioDoCodigo: BloqueioDoCodigo? {
        guard codigo == .codigoBloqueado else { return nil }
        return detalhes.flatMap(BloqueioDoCodigo.init(rawValue:)) ?? .encerrado
    }

    /// `403 sem_permissao` com `details: recurso_desligado` (contrato 0.2.54, RN46): o recurso está
    /// desligado no servidor. O código solto `recurso_desligado` vale o mesmo.
    var recursoDesligado: Bool {
        codigo == .recursoDesligado || (codigo == .semPermissao && detalhes == CodigoErroAPI.recursoDesligado.rawValue)
    }

    /// `403 sem_permissao` com `details: termos_pendentes` (0.2.90): o app mostra os Termos, chama `aceitarTermos` e
    /// repete a busca.
    var termosPendentes: Bool {
        codigo == .termosPendentes || (codigo == .semPermissao && detalhes == CodigoErroAPI.termosPendentes.rawValue)
    }

    /// O `vaga_id` do trabalho que a casa já tem aberto, no `409 trabalho_ja_aberto` (0.2.95); `nil` em outro erro
    /// ou quando `details` não traz um uuid.
    var vagaDoTrabalhoAberto: UUID? {
        guard codigo == .trabalhoJaAberto else { return nil }
        return detalhes.flatMap(UUID.init(uuidString:))
    }
}

public extension CodigoErroAPI {
    /// Uma publicação com esses erros foi recusada antes de ser criada; repetir a chave não pode
    /// transformar a mesma solicitação em sucesso.
    var recusaDefinitivaDePublicacao: Bool {
        switch self {
        case .campoObrigatorio, .campoInvalido, .horarioInvalido, .funcaoIncompativel,
             .perfilIncompativel, .selecaoSemAntecedencia, .semPermissao, .contaSuspensa,
             .naoEncontrado:
            true
        default:
            false
        }
    }

    /// Esses erros recusam o cancelamento definitivamente e exigem aviso na fila.
    /// Reenvio pelo autor do cancelamento original é sucesso, não 409 (contrato 0.2.35).
    var recusaDefinitivaDeCancelamento: Bool {
        switch self {
        case .posicaoNaoCancelavel, .vagaEncerrada, .naoEncontrado, .campoObrigatorio, .campoInvalido,
             .semPermissao, .perfilIncompativel, .contaSuspensa:
            true
        default:
            false
        }
    }
}

public struct ErroDaApi: Error, Equatable, Sendable {
    public let codigo: CodigoErroAPI
    public let codigoOriginal: String
    public let detalhes: String?
    /// Só `true` quando é certo que o pedido não saiu do aparelho (sem internet, servidor que não se alcança). Conexão que
    /// cai no meio e tempo esgotado ficam `false`: o pedido pode ter chegado.
    public let nadaFoiEnviado: Bool

    public init(codigo: CodigoErroAPI, codigoOriginal: String? = nil, detalhes: String? = nil, nadaFoiEnviado: Bool = false) {
        self.codigo = codigo
        self.codigoOriginal = codigoOriginal ?? codigo.rawValue
        self.detalhes = detalhes
        self.nadaFoiEnviado = nadaFoiEnviado
    }
}

public struct EnvelopeErroAPI: Codable, Equatable, Sendable {
    public let code: String
    public let message: String
    public let details: String?
    public let hint: String?

    public init(code: String, message: String, details: String?, hint: String?) {
        self.code = code
        self.message = message
        self.details = details
        self.hint = hint
    }
}
