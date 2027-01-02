import Foundation
import FrilaDominio

public enum TextosChamadaDireta {
    public static let titulo = String(localized: "Chamar de novo", bundle: bundleApresentacao)
    public static let tituloDaFolha = String(localized: "Chamar profissional", bundle: bundleApresentacao)
    public static let enviar = String(localized: "Enviar chamada", bundle: bundleApresentacao)
    public static let responsavel = String(localized: "Responsável no local", bundle: bundleApresentacao)
    public static let valor = String(localized: "Valor total", bundle: bundleApresentacao)
    public static let valorExemplo = String(localized: "0,00", bundle: bundleApresentacao)
    public static let moeda = String(localized: "R$", bundle: bundleApresentacao)
    public static let faltaValor = String(localized: "Para enviar, informe o valor total.", bundle: bundleApresentacao)
    public static let faltaConfirmarTotal = String(localized: "Para enviar, confirme que este é o valor total.", bundle: bundleApresentacao)
    public static let faltaResponsavel = String(localized: "Para enviar, informe o responsável no local.", bundle: bundleApresentacao)
    public static let faltaAntecedencia = String(localized: "Para enviar, o início precisa ser daqui a 2 horas ou mais.", bundle: bundleApresentacao)
    public static let faltaDuracao = String(localized: "Para enviar, o turno precisa ter de 2 a 16 horas.", bundle: bundleApresentacao)
    public static let preenchidoComUltimaVaga = String(localized: "Preenchido com a última vaga. Confira e ajuste o que quiser.", bundle: bundleApresentacao)
    public static let total = String(localized: "Confirmo que este é o valor total fechado que o profissional recebe pelo trabalho.", bundle: bundleApresentacao)
    public static let recado = String(localized: "Recado opcional (até 300 caracteres)", bundle: bundleApresentacao)
    public static let recadoLongo = String(localized: "O recado deve ter até 300 caracteres.", bundle: bundleApresentacao)
    public static let sucesso = String(localized: "Chamada enviada. Aguarde a resposta do profissional.", bundle: bundleApresentacao)
    // V11: o resumo da chamada enviada.
    public static let resumoDaChamada = String(localized: "Resumo da chamada", bundle: bundleApresentacao)
    public static let horario = String(localized: "Horário", bundle: bundleApresentacao)
    public static func prazoDeResposta(_ quando: String) -> String {
        String(localized: "O profissional tem até \(quando) para responder.", bundle: bundleApresentacao)
    }
    public static func intervalo(inicio: String, fim: String) -> String {
        String(localized: "\(inicio) até \(fim)", bundle: bundleApresentacao)
    }
    public static let j7Titulo = String(localized: "Confirme antes de chamar novamente", bundle: bundleApresentacao)
    public static let j7Mensagem = String(localized: "Esta é a terceira chamada à mesma pessoa em sete dias por uma casa de pessoa física. A contratação frequente pode caracterizar vínculo de emprego. O Frila não substitui as obrigações trabalhistas. Confirme que leu este aviso para continuar.", bundle: bundleApresentacao)
    public static let j7Confirmar = String(localized: "Li o aviso e confirmo a chamada", bundle: bundleApresentacao)
    public static let jaAberta = String(localized: "Você já tem uma chamada aberta para este profissional.", bundle: bundleApresentacao)
    /// `409 trabalho_ja_aberto` (0.2.95): a casa já tem vaga direta aberta com a mesma função e o mesmo horário. Texto
    /// provisório; a redação final é do Fabrício.
    public static let trabalhoJaAberto = String(localized: "Você já tem uma vaga aberta para este trabalho. Acompanhe as chamadas dela em Minhas vagas.", bundle: bundleApresentacao)
    public static let indisponivel = String(localized: "Este profissional não está disponível para esta chamada.", bundle: bundleApresentacao)
    public static let limite = String(localized: "Você atingiu o limite de chamadas. Aguarde antes de tentar novamente.", bundle: bundleApresentacao)
    public static let desligado = String(localized: "A chamada direta está indisponível no momento.", bundle: bundleApresentacao)
    /// Constante única para o `422 campo_invalido` do servidor em `valor_centavos` na chamada direta. Desde o B-124
    /// (contrato 0.2.116) o servidor só recusa valor zero ou negativo: a faixa de referência é só aviso
    /// (`ReferenciaDaDiaria`), não regra. Texto temporário do catálogo; a redação final é do Fabrício.
    public static let valorInvalido = String(localized: "Confira o valor informado.", bundle: bundleApresentacao)
    public static let erro = String(localized: "Não foi possível concluir a chamada. Verifique sua conexão e tente novamente.", bundle: bundleApresentacao)

    // I5b: Receber, aceitar e recusar
    public static let chamadaRecebidaTitulo = String(localized: "Nova chamada", bundle: bundleApresentacao)
    public static let recadoContratanteSecao = String(localized: "Recado do contratante", bundle: bundleApresentacao)
    public static let inclusosSecao = String(localized: "Inclusos", bundle: bundleApresentacao)
    public static let aceitarChamada = String(localized: "Aceitar chamada", bundle: bundleApresentacao)
    public static let recusarChamada = String(localized: "Recusar chamada", bundle: bundleApresentacao)
    public static let recusarSemMotivo = String(localized: "Recusar sem informar motivo", bundle: bundleApresentacao)
    public static let chamadaRecusadaAviso = String(localized: "Chamada recusada. Nenhuma penalidade foi aplicada.", bundle: bundleApresentacao)
    public static let motivoRecusaTitulo = String(localized: "Motivo da recusa (opcional)", bundle: bundleApresentacao)
    /// Quem recusa lê isto antes de escolher (a mesma frase da web).
    public static let aCasaVeOMotivo = String(localized: "A casa vê o motivo que você escolher.", bundle: bundleApresentacao)
    public static let motivoRotulo = String(localized: "Motivo", bundle: bundleApresentacao)
    public static let motivoAgenda = String(localized: "Conflito de agenda", bundle: bundleApresentacao)
    public static let motivoDistancia = String(localized: "Distância ou transporte", bundle: bundleApresentacao)
    public static let motivoValor = String(localized: "Valor proposto", bundle: bundleApresentacao)
    public static let motivoTipoDeServico = String(localized: "Tipo de serviço", bundle: bundleApresentacao)
    public static let motivoOutro = String(localized: "Outro motivo", bundle: bundleApresentacao)

    /// O texto do motivo que o profissional escolheu ao recusar; nunca o código do contrato.
    public static func motivo(_ motivo: MotivoRecusaChamada) -> String {
        switch motivo {
        case .agenda: motivoAgenda
        case .distancia: motivoDistancia
        case .valor: motivoValor
        case .tipoDeServico: motivoTipoDeServico
        case .outro: motivoOutro
        }
    }
    public static let chamadaAceitaTitulo = String(localized: "Chamada aceita!", bundle: bundleApresentacao)
    public static let chamadaAceitaMensagem = String(localized: "Você aceitou a chamada. O local e o responsável já estão liberados.", bundle: bundleApresentacao)
    public static let verTurno = String(localized: "Ver meu turno", bundle: bundleApresentacao)
    // O pagamento é entre as partes (Termos de Uso, seção 6): o Frila não o processa.
    public static let avisoSeguranca = String(localized: "O pagamento é feito direto entre você e a casa, no valor combinado. O Frila não recebe, não repassa e não garante esse valor.", bundle: bundleApresentacao)
    public static let contaNovaBadge = String(localized: "Conta nova", bundle: bundleApresentacao)
    public static let contaNovaAviso = String(localized: "Este estabelecimento ainda não tem turnos concluídos no Frila.", bundle: bundleApresentacao)
    public static let responderAte = String(localized: "Responda até", bundle: bundleApresentacao)
    public static let chamadaEncerradaAviso = String(localized: "Esta vaga foi preenchida ou encerrada. Nada muda para você e não há nenhuma penalidade.", bundle: bundleApresentacao)
    public static let responderContaSuspensa = String(localized: "Sua conta está suspensa. Enquanto a suspensão durar, não é possível responder a chamadas.", bundle: bundleApresentacao)
    public static let chamadaJaAceitaAviso = String(localized: "Você já aceitou esta chamada. O turno está em Meus turnos.", bundle: bundleApresentacao)
    public static let chamadaExpiradaAviso = String(localized: "O prazo para aceitar esta chamada expirou.", bundle: bundleApresentacao)
    public static let chamadaCanceladaAviso = String(localized: "O contratante cancelou esta chamada. Nada muda para você.", bundle: bundleApresentacao)

    // I5c: Acompanhar chamadas, cancelar e publicar para todos
    public static let acompanharTitulo = String(localized: "Acompanhar chamadas", bundle: bundleApresentacao)
    public static let chamadasEnviadas = String(localized: "Chamadas enviadas", bundle: bundleApresentacao)
    public static let cancelarChamada = String(localized: "Cancelar chamada", bundle: bundleApresentacao)
    public static let confirmarCancelamento = String(localized: "Deseja cancelar esta chamada? O profissional não poderá mais aceitá-la.", bundle: bundleApresentacao)
    public static let publicarParaTodos = String(localized: "Publicar para todos", bundle: bundleApresentacao)
    public static let chamarOutraPessoa = String(localized: "Chamar outra pessoa", bundle: bundleApresentacao)
    public static let confirmarPublicacaoTitulo = String(localized: "Publicar para todos?", bundle: bundleApresentacao)
    public static let confirmarPublicacaoMensagem = String(localized: "A vaga vai para todos os profissionais, e as chamadas abertas se encerram.", bundle: bundleApresentacao)
    /// A vaga de chamada direta sem ninguém (D30): o fato, e que ninguém mais a vê. Aqui só se fala da saída de quem
    /// aceitou; a web diz "A pessoa saiu do turno." e dá a causa também quando foi a casa ou o atraso.
    public static let quemAceitouSaiu = String(localized: "Quem aceitou a chamada saiu do turno", bundle: bundleApresentacao)
    public static let naoDeuParaConferirQuemAceitou = String(localized: "Não deu para conferir se quem aceitou continua no turno.", bundle: bundleApresentacao)
    public static let ninguemConfirmado = String(localized: "Ninguém confirmado", bundle: bundleApresentacao)
    public static let soQuemFoiChamadoVe = String(localized: "Os outros profissionais não veem esta vaga: ela só existe para quem você chama.", bundle: bundleApresentacao)
    public static let chamarOutraExplicacao = String(localized: "Escolha alguém da sua equipe de confiança. A chamada vai com o horário e o valor desta vaga.", bundle: bundleApresentacao)
    public static let chamarOutraVazioTitulo = String(localized: "Ninguém da equipe de confiança para esta vaga", bundle: bundleApresentacao)
    public static let chamarOutraVazioMensagem = String(localized: "Para outros profissionais verem a vaga, use Publicar para todos.", bundle: bundleApresentacao)
    public static let chamarOutraErro = String(localized: "Não foi possível carregar a equipe de confiança. Tente novamente.", bundle: bundleApresentacao)
    public static func confirmarChamada(_ nome: String) -> String {
        String(format: String(localized: "Chamar %@ para esta vaga?", bundle: bundleApresentacao), nome)
    }
    public static let chamadaCanceladaSucesso = String(localized: "Chamada cancelada com sucesso.", bundle: bundleApresentacao)
    /// `chamada_indisponivel` ao cancelar: a chamada já foi respondida (mesmo texto do Android). Texto provisório; a redação final é do Fabrício.
    public static let chamadaJaRespondida = String(localized: "A chamada já foi respondida ou não pode mais ser cancelada.", bundle: bundleApresentacao)
    public static let vagaPublicadaSucesso = String(localized: "Vaga aberta para todos os profissionais da região.", bundle: bundleApresentacao)
    /// `409 vaga_encerrada` ao publicar para todos (mesmo texto do Android, #1106). Texto provisório; a redação final é do Fabrício.
    public static let vagaEncerradaAoPublicar = String(localized: "Esta vaga já foi encerrada e não pode mais ser aberta para todos.", bundle: bundleApresentacao)
    public static let statusAberta = String(localized: "Aguardando resposta", bundle: bundleApresentacao)
    public static let statusAceita = String(localized: "Aceita", bundle: bundleApresentacao)
    public static let statusRecusada = String(localized: "Recusada", bundle: bundleApresentacao)
    public static let statusExpirada = String(localized: "Expirada", bundle: bundleApresentacao)
    public static let statusCancelada = String(localized: "Cancelada", bundle: bundleApresentacao)
    public static let statusEncerrada = String(localized: "Encerrada", bundle: bundleApresentacao)

    // Chamadas recebidas (profissional). Textos provisórios; a redação final é do Fabrício.
    public static let recebidasTitulo = String(localized: "Chamadas recebidas", bundle: bundleApresentacao)
    public static let recebidasVazioTitulo = String(localized: "Nenhuma chamada recebida", bundle: bundleApresentacao)
    public static let recebidasVazioMensagem = String(localized: "Quando um estabelecimento chamar você direto, a chamada aparece aqui.", bundle: bundleApresentacao)
    public static let recebidasSemRede = String(localized: "Sem conexão. Verifique sua internet e tente novamente.", bundle: bundleApresentacao)
    public static let recebidasErro = String(localized: "Não foi possível carregar suas chamadas. Tente novamente.", bundle: bundleApresentacao)
    public static let recebidasContaSuspensa = String(localized: "Sua conta está suspensa. Enquanto a suspensão durar, não é possível ver as chamadas.", bundle: bundleApresentacao)
    public static let recebidasDesatualizada = String(localized: "Não foi possível atualizar. A lista de chamadas pode estar desatualizada.", bundle: bundleApresentacao)
    public static let recebidasCarregarMais = String(localized: "Carregar mais chamadas", bundle: bundleApresentacao)
    public static let recebidasErroAoCarregarMais = String(localized: "Não foi possível carregar mais chamadas.", bundle: bundleApresentacao)

    // I5d: Preferências
    public static let preferenciasTitulo = String(localized: "Preferências de chamadas", bundle: bundleApresentacao)
    public static let receberDeQuemJaTrabalhou = String(localized: "Receber de quem já trabalhou comigo", bundle: bundleApresentacao)
    public static let receberDeQuemJaTrabalhouSubtitulo = String(localized: "Permite que contratantes onde você já realizou turnos te chamem diretamente.", bundle: bundleApresentacao)
    public static let pausarChamadas = String(localized: "Pausar novas chamadas", bundle: bundleApresentacao)
    public static let pausarAteData = String(localized: "Pausar até", bundle: bundleApresentacao)
    public static let pausaExplicacao = String(localized: "A retomada ocorre automaticamente às 00:00 (horário de Brasília) do dia seguinte à data escolhida.", bundle: bundleApresentacao)
    public static let antecedenciaMinima = String(localized: "Antecedência mínima", bundle: bundleApresentacao)
    public static let antecedencia2h = String(localized: "2 horas antes", bundle: bundleApresentacao)
    public static let antecedencia6h = String(localized: "6 horas antes (padrão)", bundle: bundleApresentacao)
    public static let antecedencia24h = String(localized: "24 horas antes", bundle: bundleApresentacao)
    public static let antecedencia48h = String(localized: "48 horas antes", bundle: bundleApresentacao)
    public static let quemPodeChamar = String(localized: "Quem pode me chamar", bundle: bundleApresentacao)
    public static let quemTodos = String(localized: "Todos os estabelecimentos", bundle: bundleApresentacao)
    public static let quemSoCnpj = String(localized: "Apenas estabelecimentos com CNPJ", bundle: bundleApresentacao)
    public static let avisoChamadasExistentes = String(localized: "Alterações nas preferências não afetam chamadas que você já recebeu; elas continuam disponíveis até o prazo limite.", bundle: bundleApresentacao)
    public static let salvarPreferencias = String(localized: "Salvar preferências", bundle: bundleApresentacao)
    /// A leitura das preferências falhou: lê de novo (o Salvar só liga depois dela).
    public static let tentarDeNovo = String(localized: "Tentar de novo", bundle: bundleApresentacao)
    public static let preferenciasSalvas = String(localized: "Preferências atualizadas com sucesso.", bundle: bundleApresentacao)
}
