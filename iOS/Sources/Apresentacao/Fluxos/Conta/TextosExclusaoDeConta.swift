import Foundation

public enum TextosExclusaoDeConta {
    public static let titulo = String(localized: "Excluir conta", bundle: bundleApresentacao)
    public static let avisoConsequencias = String(localized: "Atenção: a exclusão da sua conta é permanente e não poderá ser desfeita.", bundle: bundleApresentacao)
    public static let secaoOQueAcontece = String(localized: "O que acontece ao excluir sua conta:", bundle: bundleApresentacao)
    public static let consequenciaDados = String(localized: "Seu acesso e seu e-mail são apagados na hora, e seu nome vira \"Conta encerrada\". Depois de 15 dias, na rotina diária seguinte, saem a foto e o resto do perfil. Turnos, avaliações, dados do estabelecimento e alguns registros ficam: veja a seção 6 da Política de Privacidade.", bundle: bundleApresentacao)
    public static let consequenciaTurnos = String(localized: "Os turnos futuros do profissional são cancelados, sem contar como falta. Para quem contrata, as vagas abertas e os turnos futuros são cancelados quando a conta é a única com acesso ao estabelecimento. Turnos em andamento seguem até o fim.", bundle: bundleApresentacao)
    public static let consequenciaPrazo = String(localized: "As cópias de segurança são cifradas. Seus dados saem do armazenamento externo em 14 dias e, do computador da equipe, quando as cópias que ainda os têm forem trocadas pelas mais novas.", bundle: bundleApresentacao)
    public static let tituloTurnosFuturos = String(localized: "Turnos futuros vinculados à conta", bundle: bundleApresentacao)
    public static let semTurnosFuturos = String(localized: "Nenhum turno futuro encontrado na consulta.", bundle: bundleApresentacao)
    public static let listaLimitada = String(localized: "A lista pode estar incompleta: consultamos os próximos 12 meses dos estabelecimentos. Você pode continuar com a exclusão.", bundle: bundleApresentacao)
    public static let listaIndisponivel = String(localized: "A lista de turnos está indisponível ou desatualizada. Você pode continuar com a exclusão.", bundle: bundleApresentacao)
    public static let carregandoTurnos = String(localized: "Verificando turnos futuros…", bundle: bundleApresentacao)
    public static let confirmacaoCheck = String(localized: "Estou ciente das consequências e confirmo a exclusão definitiva da minha conta", bundle: bundleApresentacao)
    public static let botaoExcluir = String(localized: "Excluir minha conta definitivamente", bundle: bundleApresentacao)
    public static let excluindo = String(localized: "Excluindo conta…", bundle: bundleApresentacao)
    public static let dialogoTitulo = String(localized: "Excluir conta definitivamente?", bundle: bundleApresentacao)
    public static let dialogoMensagem = String(localized: "Esta ação é irreversível. O que é apagado, o que fica e o cancelamento de turnos seguem as condições informadas antes desta confirmação.", bundle: bundleApresentacao)
    public static let dialogoConfirmar = String(localized: "Sim, excluir minha conta", bundle: bundleApresentacao)
    /// Na entrada, depois de excluir. Texto do jurídico; os turnos só entram quando houve algum.
    public static func contaExcluida(turnosCancelados: Int?) -> String {
        let turnos = turnosCancelados.flatMap { $0 > 0 ? String(localized: "Turnos cancelados: \($0).", bundle: bundleApresentacao) : nil }
        return [String(localized: "Sua conta foi excluída.", bundle: bundleApresentacao), turnos,
                String(localized: "Seu acesso foi apagado. Os outros dados saem ou ficam conforme a seção 6 da Política de Privacidade.", bundle: bundleApresentacao)]
            .compactMap { $0 }.joined(separator: " ")
    }
    public static let cancelar = String(localized: "Cancelar", bundle: bundleApresentacao)
    public static let erroAdminUnico = String(localized: "Você é o único administrador de um estabelecimento com outros membros. Torne outra pessoa administradora ou retire os outros membros e tente de novo. Se não conseguir, escreva para \(EnderecosOficiais.padrao.emailSuporte).", bundle: bundleApresentacao)
    public static let erroSemRede = String(localized: "A conta não foi excluída por falta de conexão. Verifique sua internet e tente novamente.", bundle: bundleApresentacao)
    public static let erroGenerico = String(localized: "Não foi possível concluir a exclusão da conta. Tente novamente.", bundle: bundleApresentacao)
    /// A mesma frase do Android e da web.
    public static let naoConfirmada = String(localized: "Não deu para confirmar se a sua conta foi excluída. Espere um minuto e tente de novo: se ela já tiver sido excluída, você volta para a tela de entrada.", bundle: bundleApresentacao)
    public static let avisoDaApple = String(localized: "A Apple vai pedir sua confirmação para o Frila retirar o acesso à sua conta Apple.", bundle: bundleApresentacao)
    public static let erroDaApple = String(localized: "A Apple não confirmou o pedido e a sua conta não foi excluída. Tente de novo para desligar o Frila da sua Conta Apple. Se excluir mesmo assim, o Frila pode continuar na lista do Iniciar sessão com a Apple. Para tirar: Ajustes, seu nome, Iniciar sessão com a Apple.", bundle: bundleApresentacao)
    public static let janelaDaAppleFechada = String(localized: "A janela da Apple foi fechada e a sua conta não foi excluída. Tente de novo para desligar o Frila da sua Conta Apple. Se excluir mesmo assim, o Frila pode continuar na lista do Iniciar sessão com a Apple. Para tirar: Ajustes, seu nome, Iniciar sessão com a Apple.", bundle: bundleApresentacao)
    public static let tentarDeNovo = String(localized: "Tentar de novo", bundle: bundleApresentacao)
    public static let excluirMesmoAssim = String(localized: "Excluir mesmo assim", bundle: bundleApresentacao)
    public static let avisoSessaoMudou = String(localized: "A conta deste aparelho mudou ou a sessão terminou. Nada foi excluído. Entre na conta que quer excluir e tente de novo.", bundle: bundleApresentacao)
    public static let exclusaoEmAndamento = String(localized: "A exclusão desta conta já está em andamento. Aguarde.", bundle: bundleApresentacao)
    public static let excluidaComOutraConta = String(localized: "A conta foi excluída. O aparelho já está em outra conta, e nada dela foi apagado.", bundle: bundleApresentacao)
    public static let tentarNovamente = String(localized: "Tentar novamente", bundle: bundleApresentacao)
}
