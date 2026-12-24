import Foundation
import FrilaDominio
import Observation

@MainActor @Observable
public final class CadastroViewModel {
    private let api: any ApiCliente
    private let relogio: any Relogio
    private let verificadorDeIdade: any VerificadorDeIdade
    private let telemetria: RegistradorDeTelemetria?
    private let prazoVerificacaoIdade: Duration
    private var jaEmitiuCadastro = false
    public let email: String
    public var documentoProfissionalObrigatorio: Bool
    public var documento: String = ""

    public enum CampoCadastro: Hashable, Sendable {
        case nome
        case nascimento
        case documento
        case termos
    }

    public var perfil: PerfilConta = .profissional
    public var nome: String = ""
    public var nascimentoTexto: String = ""
    public var aceitouTermos: Bool = false
    public var carregando: Bool = false
    public var erro: String?
    public var campoComErro: CampoCadastro?

    public init(
        api: any ApiCliente,
        email: String,
        relogio: any Relogio = RelogioDoSistema(),
        verificadorDeIdade: any VerificadorDeIdade = VerificadorDeIdadeIndisponivel(),
        telemetria: RegistradorDeTelemetria? = nil,
        prazoVerificacaoIdade: Duration = .seconds(5),
        documentoProfissionalObrigatorio: Bool = false,
        nomeSugerido: String? = nil
    ) {
        self.api = api
        self.email = email
        self.nome = nomeSugerido ?? ""
        self.relogio = relogio
        self.verificadorDeIdade = verificadorDeIdade
        self.telemetria = telemetria ?? RegistradorDeTelemetria(api: api)
        self.prazoVerificacaoIdade = prazoVerificacaoIdade
        self.documentoProfissionalObrigatorio = documentoProfissionalObrigatorio
    }

    public var ehMenorDeIdade: Bool {
        guard let nascimento = normalizarDataNascimento(nascimentoTexto) else {
            return false
        }
        guard let hoje = DataCivil.deSaoPaulo(relogio.agora),
              let data18 = Self.aniversario18(nascimento: nascimento)
        else {
            return true
        }
        return data18 > hoje
    }

    /// Calcula a data civil em que o usuário completa 18 anos.
    /// Para nascidos em 29 de fevereiro quando o ano do 18º aniversário não é bissexto,
    /// adota 1º de março (regra conservadora: o menor nunca passa antes da hora).
    public static func aniversario18(nascimento: DataCivil) -> DataCivil? {
        if let exato = try? DataCivil(ano: nascimento.ano + 18, mes: nascimento.mes, dia: nascimento.dia) {
            return exato
        }
        if nascimento.mes == 2 && nascimento.dia == 29 {
            return try? DataCivil(ano: nascimento.ano + 18, mes: 3, dia: 1)
        }
        return nil
    }

    public static func formatarCPF(_ texto: String) -> String {
        let digitos = texto.unicodeScalars.filter { (48...57).contains($0.value) }.prefix(11).map { String($0) }
        let valor = digitos.joined()
        var resultado = ""
        for (indice, digito) in valor.enumerated() {
            if indice == 3 || indice == 6 { resultado.append(".") }
            if indice == 9 { resultado.append("-") }
            resultado.append(digito)
        }
        return resultado
    }

    public var formularioPreenchido: Bool {
        let nomeLimpo = nome.trimmingCharacters(in: .whitespacesAndNewlines)
        let nascimentoLimpo = nascimentoTexto.trimmingCharacters(in: .whitespacesAndNewlines)
        let cpfObrigatorio = perfil == .profissional && documentoProfissionalObrigatorio
        return !nomeLimpo.isEmpty && !nascimentoLimpo.isEmpty && aceitouTermos && !ehMenorDeIdade
            && (!cpfObrigatorio || cpfTemOnzeDigitos)
    }

    private var cpfTemOnzeDigitos: Bool {
        let digitos = documento.unicodeScalars.filter { (48...57).contains($0.value) }
        return digitos.count == 11 && documento.unicodeScalars.allSatisfy {
            (48...57).contains($0.value) || [32, 45, 46].contains($0.value)
        }
    }

    public func criarConta() async -> DestinoAposEntrada? {
        guard !carregando else { return nil }
        let nomeLimpo = nome.trimmingCharacters(in: .whitespacesAndNewlines)
        guard nomeLimpo.count >= 2 else {
            campoComErro = .nome
            erro = String(localized: "Informe seu nome completo.", bundle: bundleApresentacao)
            return nil
        }

        guard let nascimento = normalizarDataNascimento(nascimentoTexto) else {
            campoComErro = .nascimento
            erro = String(localized: "Informe a data de nascimento no formato dd/mm/aaaa.", bundle: bundleApresentacao)
            return nil
        }

        // Validação preventiva da maioridade no cliente antes de enviar ao servidor
        if ehMenorDeIdade {
            campoComErro = .nascimento
            erro = String(localized: "O Frila é exclusivo para maiores de 18 anos.", bundle: bundleApresentacao)
            return nil
        }

        guard aceitouTermos else {
            campoComErro = .termos
            erro = String(localized: "É necessário aceitar os Termos de uso e a Política de privacidade para continuar.", bundle: bundleApresentacao)
            return nil
        }

        if perfil == .profissional, documentoProfissionalObrigatorio, !cpfTemOnzeDigitos {
            campoComErro = .documento
            erro = String(localized: "Informe um CPF com 11 dígitos.", bundle: bundleApresentacao)
            return nil
        }

        campoComErro = nil
        carregando = true
        erro = nil
        defer { carregando = false }

        // Verificação condicional de maioridade via Declared Age Range (iOS 26.2+, RN20 / Cartão #215)
        let resultadoIdade = await verificarMaioridadeComPrazo()
        if resultadoIdade == .abaixoDe18 {
            campoComErro = .nascimento
            erro = String(localized: "O Frila é exclusivo para maiores de 18 anos.", bundle: bundleApresentacao)
            return nil
        }

        let sinalIdade: SinalIdade?
        switch resultadoIdade {
        case .dezoitoOuMais:
            sinalIdade = .dezoitoOuMais
        case .recusou:
            sinalIdade = .recusou
        case .indisponivel:
            sinalIdade = .indisponivel
        case .abaixoDe18:
            sinalIdade = nil
        }

        let cadastro = CadastroConta(
            nome: nomeLimpo,
            nascimento: nascimento,
            perfil: perfil,
            // Termos de uso 1.2 e Política de privacidade 1.3, publicados em frilabr.com em 16/11/2026 (contrato 0.2.91).
            versaoTermos: "2026-11-16",
            sinalIdade: sinalIdade,
            documento: perfil == .profissional && documentoProfissionalObrigatorio ? documento : nil,
            documentoProfissionalObrigatorio: documentoProfissionalObrigatorio
        )

        do {
            let conta = try await api.criarConta(cadastro)
            if !jaEmitiuCadastro {
                jaEmitiuCadastro = true
                await telemetria?.registrar(.cadastroConcluido)
            }
            switch conta.perfil {
            case .profissional:
                DestinoGuardado.salvar(.funcoesEHorarios)
                return .funcoesEHorarios
            case .contratante:
                DestinoGuardado.salvar(.contratante)
                return .contratante
            }
        } catch let erroApi as ErroDaApi {
            tratarErroDeCriacao(erroApi)
            return nil
        } catch {
            erro = String(localized: "Não foi possível criar sua conta. Tente novamente.", bundle: bundleApresentacao)
            return nil
        }
    }

    private func tratarErroDeCriacao(_ erroApi: ErroDaApi) {
        if erroApi.codigo == .menorDeIdade {
            erro = String(localized: "O Frila é exclusivo para maiores de 18 anos.", bundle: bundleApresentacao)
        } else if erroApi.codigo == .contaExistente {
            erro = String(localized: "Esta conta já foi cadastrada.", bundle: bundleApresentacao)
        } else {
            erro = MensagemDoErroAPI.texto(erroApi)
        }
    }

    private func verificarMaioridadeComPrazo() async -> ResultadoVerificacaoIdade {
        let verificador = self.verificadorDeIdade
        let prazo = self.prazoVerificacaoIdade

        return await withCheckedContinuation { continuation in
            let estado = EstadoVerificacaoComPrazo(continuation: continuation)

            let tarefaVerificacao: Task<Void, Never> = Task { [weak estado] in
                let resultado = await verificador.verificarMaioridade()
                estado?.resolver(com: resultado)
            }

            let tarefaTimer: Task<Void, Never> = Task { [estado] in
                do {
                    try await Task.sleep(for: prazo)
                } catch {
                    // Timer cancelado porque a verificação respondeu antes do prazo: não faz fallback
                    return
                }
                estado.resolver(com: .indisponivel)
            }

            estado.tarefaVerificacao = tarefaVerificacao
            estado.tarefaTimer = tarefaTimer
        }
    }

    public static func normalizarDataNascimento(_ texto: String) -> DataCivil? {
        let limpo = texto.trimmingCharacters(in: .whitespacesAndNewlines)

        // Tenta formato dd/mm/aaaa
        let partesBarra = limpo.split(separator: "/")
        if partesBarra.count == 3,
           let dia = Int(partesBarra[0]),
           let mes = Int(partesBarra[1]),
           let ano = Int(partesBarra[2]) {
            return try? DataCivil(ano: ano, mes: mes, dia: dia)
        }

        // Tenta formato aaaa-mm-dd
        let partesTraco = limpo.split(separator: "-")
        if partesTraco.count == 3,
           let ano = Int(partesTraco[0]),
           let mes = Int(partesTraco[1]),
           let dia = Int(partesTraco[2]) {
            return try? DataCivil(ano: ano, mes: mes, dia: dia)
        }

        return nil
    }

    public func normalizarDataNascimento(_ texto: String) -> DataCivil? {
        Self.normalizarDataNascimento(texto)
    }

    public static func formatarDataNascimento(_ novoTexto: String, textoAnterior: String = "") -> String {
        let digitosNovos = novoTexto.filter(\.isNumber)
        let digitosAnteriores = textoAnterior.filter(\.isNumber)

        var digitos = Array(digitosNovos.prefix(8))

        // Se o usuário apagou a barra de formatação (ex: estava em "17/" e ficou "17"),
        // remove também o dígito correspondente para não travar na barra.
        if textoAnterior.hasSuffix("/") && !novoTexto.hasSuffix("/") && digitosNovos.count == digitosAnteriores.count && !digitos.isEmpty {
            digitos.removeLast()
        }

        if digitos.isEmpty { return "" }

        var resultado = ""
        for (indice, digito) in digitos.enumerated() {
            if indice == 2 || indice == 4 {
                resultado.append("/")
            }
            resultado.append(digito)
        }

        if (digitos.count == 2 || digitos.count == 4) && novoTexto.count >= textoAnterior.count {
            resultado.append("/")
        }

        return resultado
    }
}

// MARK: - Estado de verificação de maioridade com limite de tempo

@MainActor
private final class EstadoVerificacaoComPrazo {
    private var continuation: CheckedContinuation<ResultadoVerificacaoIdade, Never>?
    var tarefaVerificacao: Task<Void, Never>?
    var tarefaTimer: Task<Void, Never>?

    init(continuation: CheckedContinuation<ResultadoVerificacaoIdade, Never>) {
        self.continuation = continuation
    }

    func resolver(com resultado: ResultadoVerificacaoIdade) {
        guard let continuationParaRetomar = self.continuation else { return }
        self.continuation = nil
        tarefaVerificacao?.cancel()
        tarefaTimer?.cancel()
        tarefaVerificacao = nil
        tarefaTimer = nil
        continuationParaRetomar.resume(returning: resultado)
    }
}
