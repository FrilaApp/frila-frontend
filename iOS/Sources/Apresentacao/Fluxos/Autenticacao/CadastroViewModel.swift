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

    public enum CampoCadastro: Hashable, Sendable {
        case nome
        case telefone
        case nascimento
        case termos
    }

    public var perfil: PerfilConta = .profissional
    public var nome: String = ""
    public var telefone: String = ""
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
        prazoVerificacaoIdade: Duration = .seconds(5)
    ) {
        self.api = api
        self.email = email
        self.relogio = relogio
        self.verificadorDeIdade = verificadorDeIdade
        self.telemetria = telemetria ?? RegistradorDeTelemetria(api: api)
        self.prazoVerificacaoIdade = prazoVerificacaoIdade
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

    public var formularioPreenchido: Bool {
        let nomeLimpo = nome.trimmingCharacters(in: .whitespacesAndNewlines)
        let telefoneLimpo = telefone.trimmingCharacters(in: .whitespacesAndNewlines)
        let nascimentoLimpo = nascimentoTexto.trimmingCharacters(in: .whitespacesAndNewlines)
        return !nomeLimpo.isEmpty && !telefoneLimpo.isEmpty && !nascimentoLimpo.isEmpty && aceitouTermos && !ehMenorDeIdade
    }

    public func criarConta() async -> DestinoAposEntrada? {
        guard !carregando else { return nil }
        let nomeLimpo = nome.trimmingCharacters(in: .whitespacesAndNewlines)
        guard nomeLimpo.count >= 2 else {
            campoComErro = .nome
            erro = String(localized: "Informe seu nome completo.", bundle: bundleApresentacao)
            return nil
        }

        guard let telefoneE164 = normalizarTelefone(telefone) else {
            campoComErro = .telefone
            erro = String(localized: "Informe um telefone ou celular válido.", bundle: bundleApresentacao)
            return nil
        }

        guard let nascimento = normalizarDataNascimento(nascimentoTexto) else {
            campoComErro = .nascimento
            erro = nascimentoTexto.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                ? String(localized: "Informe a data de nascimento no formato dd/mm/aaaa.", bundle: bundleApresentacao)
                : String(localized: "Informe uma data de nascimento válida.", bundle: bundleApresentacao)
            return nil
        }

        guard let hoje = DataCivil.deSaoPaulo(relogio.agora), Self.nascimentoValido(nascimento, hoje: hoje) else {
            campoComErro = .nascimento
            erro = String(localized: "Informe uma data de nascimento válida.", bundle: bundleApresentacao)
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
            telefone: telefoneE164,
            nascimento: nascimento,
            perfil: perfil,
            // Termos de uso 1.2 e Política de privacidade 1.3, publicados em frilabr.com em 16/11/2026 (contrato 0.2.91).
            versaoTermos: "2026-11-16",
            sinalIdade: sinalIdade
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
        } else if erroApi.codigo == .campoInvalido, erroApi.detalhes == "nascimento" {
            campoComErro = .nascimento
            erro = String(localized: "Informe uma data de nascimento válida.", bundle: bundleApresentacao)
        } else if erroApi.codigo == .campoInvalido, erroApi.detalhes == "telefone" {
            campoComErro = .telefone
            erro = String(localized: "Informe um telefone ou celular válido.", bundle: bundleApresentacao)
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

    public static func normalizarTelefone(_ texto: String) -> String? {
        var digitos = texto.filter { $0 >= "0" && $0 <= "9" }
        if texto.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("+"), !digitos.hasPrefix("55") {
            guard (8...15).contains(digitos.count), digitos.first != "0", Set(digitos).count > 1 else { return nil }
            return "+\(digitos)"
        }
        if (11...12).contains(digitos.count), digitos.hasPrefix("0") { digitos.removeFirst() }
        if (12...13).contains(digitos.count), digitos.hasPrefix("55") { digitos.removeFirst(2) }
        guard (10...11).contains(digitos.count) else { return nil }
        // Códigos Nacionais, Anatel: https://www.anatel.gov.br/Portal/verificaDocumentos/documento.asp?documentoPath=telefonia_fixa%2Fstfc%2Fcod_prestadoras%2Flista_csp_codigos_nacionais.pdf&numeroPublicacao=141766&filtro=1
        let ddds: Set<Int> = [
            11, 12, 13, 14, 15, 16, 17, 18, 19, 21, 22, 24,
            27, 28, 31, 32, 33, 34, 35, 37, 38, 41, 42, 43,
            44, 45, 46, 47, 48, 49, 51, 53, 54, 55, 61, 62,
            63, 64, 65, 66, 67, 68, 69, 71, 73, 74, 75, 77,
            79, 81, 82, 83, 84, 85, 86, 87, 88, 89, 91, 92,
            93, 94, 95, 96, 97, 98, 99,
        ]
        guard let ddd = Int(digitos.prefix(2)), ddds.contains(ddd) else { return nil }
        let numero = digitos.dropFirst(2)
        guard Set(numero).count > 1, let inicial = numero.first,
              numero.count == 9 ? inicial == "9" : "2345".contains(inicial) else { return nil }
        return "+55\(digitos)"
    }

    /// Idade civil completa: o limite de 100 inclui a véspera do 101º aniversário.
    public static func nascimentoValido(_ nascimento: DataCivil, hoje: DataCivil) -> Bool {
        let aindaNaoFezAniversario = (hoje.mes, hoje.dia) < (nascimento.mes, nascimento.dia)
        let idade = hoje.ano - nascimento.ano - (aindaNaoFezAniversario ? 1 : 0)
        return nascimento <= hoje && idade <= 100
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

    public func normalizarTelefone(_ texto: String) -> String? {
        Self.normalizarTelefone(texto)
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

    public static func formatarTelefone(_ novoTexto: String, textoAnterior: String = "") -> String {
        let internacionais = novoTexto.filter { $0 >= "0" && $0 <= "9" }
        if novoTexto.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("+"),
           !((12...13).contains(internacionais.count) && internacionais.hasPrefix("55")) {
            return "+" + internacionais.prefix(15)
        }
        var digitosNovos = Array(novoTexto.filter(\.isNumber))
        let digitosAnteriores = Array(textoAnterior.filter(\.isNumber))

        if digitosNovos.count > 11 && digitosNovos.prefix(2) == ["5", "5"] {
            digitosNovos = Array(digitosNovos.dropFirst(2))
        }

        // Se o usuário apagou caractere de formatação (ex: estava em "(61) " e ficou "(61)", ou "(61) 9888-" e ficou "(61) 9888")
        if digitosNovos.count == digitosAnteriores.count && novoTexto.count < textoAnterior.count && !digitosNovos.isEmpty {
            digitosNovos.removeLast()
        }

        let digitos = Array(digitosNovos.prefix(11))
        if digitos.isEmpty { return "" }

        let count = digitos.count
        if count == 1 {
            return "(\(digitos[0])"
        }
        if count == 2 {
            if novoTexto.count >= textoAnterior.count {
                return "(\(digitos[0])\(digitos[1])) "
            } else {
                return "(\(digitos[0])\(digitos[1])"
            }
        }

        let ddd = String(digitos[0..<2])
        if count <= 6 {
            let resto = String(digitos[2..<count])
            return "(\(ddd)) \(resto)"
        }
        if count <= 10 {
            let parte1 = String(digitos[2..<6])
            let parte2 = String(digitos[6..<count])
            if parte2.isEmpty {
                return "(\(ddd)) \(parte1)"
            }
            return "(\(ddd)) \(parte1)-\(parte2)"
        }
        let parte1 = String(digitos[2..<7])
        let parte2 = String(digitos[7..<11])
        return "(\(ddd)) \(parte1)-\(parte2)"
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
