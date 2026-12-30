import Foundation
import FrilaDominio
import Observation

@MainActor @Observable
public final class PreferenciasChamadaViewModel {
    public var aceitaDeQuemJaTrabalhou: Bool = true
    public var pausarChamadas: Bool = false
    public var pausadoAte: Date
    public var antecedenciaMinimaH: Int = 6
    public var aceitaDe: QuemPodeChamar = .todos
    /// "Aceito chamadas diretas" (0.2.88): põe o profissional na busca.
    public var aceitaChamadas: Bool = false
    /// O que ainda impede de aparecer na busca, como o servidor devolveu na última resposta.
    public private(set) var pendenciasParaBusca: [PendenciaParaBusca] = []
    /// A chave `busca_profissionais` do servidor: desligada, a tela não mostra "Aceito chamadas diretas".
    public private(set) var buscaHabilitada = false

    public private(set) var carregando = false
    /// A leitura das preferências deu certo ao menos uma vez. Sem ela a tela mostra os padrões, e salvar gravaria
    /// esses padrões por cima do que o servidor tem (tiraria a pausa, voltaria a 6 h e a "todos").
    public private(set) var leituraFeita = false
    public private(set) var salvando = false
    public private(set) var erro: String?
    public private(set) var sucesso: Bool = false

    /// A versão do texto da busca que a tela mostra ao profissional (1 a 20 caracteres, contrato 0.2.88).
    // TODO texto do Fabrício: troca a versão quando o texto da busca mudar.
    public static let versaoDoTextoDaBusca = "busca-1"

    /// O que o servidor tinha na última leitura ou gravação que deu certo (sem preferências salvas, os padrões do
    /// contrato). Cada campo só vai quando a tela termina diferente disto: reenviar o que não mudou desfaz o que foi
    /// posto em outro aparelho.
    private var pausaNoServidor: Date?
    private var aceitaNoServidor = false
    private var quemJaTrabalhouNoServidor = true
    private var antecedenciaNoServidor = 6
    private var aceitaDeNoServidor: QuemPodeChamar = .todos
    private let api: any ApiCliente
    private let agora: @Sendable () -> Date
    private let formatador = FormatadorFrila()

    public init(api: any ApiCliente, agora: @escaping @Sendable () -> Date = Date.init) {
        self.api = api
        self.agora = agora
        self.pausadoAte = agora().addingTimeInterval(24 * 3600)
    }

    /// O Salvar só liga depois de uma leitura que deu certo (o erro da leitura oferece "Tentar de novo").
    public var podeSalvar: Bool { leituraFeita && !carregando && !salvando }

    /// Ligou "Aceito chamadas diretas" e nada falta: aparece na busca.
    public var apareceNaBusca: Bool { aceitaChamadas && pendenciasParaBusca.isEmpty }

    /// A pausa vai ao servidor como o dia de Brasília; a hora não conta.
    private var calendarioDeBrasilia: Calendar {
        var calendario = Calendar(identifier: .gregorian)
        calendario.timeZone = TimeZone(identifier: "America/Sao_Paulo")!
        return calendario
    }

    private var pausaMudou: Bool {
        guard pausarChamadas, let pausaNoServidor else { return pausarChamadas != (pausaNoServidor != nil) }
        return !calendarioDeBrasilia.isDate(pausadoAte, inSameDayAs: pausaNoServidor)
    }

    public var textoRetomadaPausa: String {
        let diaSeguinte = calendarioDeBrasilia.date(byAdding: .day, value: 1, to: pausadoAte) ?? pausadoAte
        let dataTexto = formatador.data(diaSeguinte)
        return "A retomada ocorre às 00:00 (horário de Brasília) de \(dataTexto)."
    }

    public func carregar() async {
        guard !carregando else { return }
        carregando = true
        erro = nil
        defer { carregando = false }

        let api = api
        buscaHabilitada = (try? await PrazoDaAbertura.esperar(.seconds(15)) {
            try await api.configuracaoDoApp()
        })?.recursos.buscaProfissionais == true

        do {
            // O servidor guarda as preferências e as devolve em `meu_perfil_detalhado` (contrato 0.2.56).
            // Prazo explícito: sem ele a tela ficaria em "carregando" com a rede presa.
            let perfil = try await PrazoDaAbertura.esperar(.seconds(15)) {
                try await api.meuPerfilDetalhado()
            }
            if let salvas = perfil.preferenciaChamadas { aplicar(salvas) }
            leituraFeita = true
            sucesso = false
        } catch {
            erro = TextosChamadaDireta.erro
        }
    }

    /// Mostra o que o servidor tem e guarda a pausa e o aceite para comparar na hora de gravar.
    private func aplicar(_ preferencias: PreferenciaChamadas) {
        aceitaDeQuemJaTrabalhou = preferencias.aceitaDeQuemJaTrabalhou
        if let pausa = preferencias.pausadoAte {
            pausarChamadas = true
            pausadoAte = pausa
        } else {
            pausarChamadas = false
        }
        pausaNoServidor = preferencias.pausadoAte
        antecedenciaMinimaH = preferencias.antecedenciaMinimaH
        aceitaDe = preferencias.aceitaDe
        aceitaChamadas = preferencias.aceitaChamadas
        aceitaNoServidor = preferencias.aceitaChamadas
        quemJaTrabalhouNoServidor = preferencias.aceitaDeQuemJaTrabalhou
        antecedenciaNoServidor = preferencias.antecedenciaMinimaH
        aceitaDeNoServidor = preferencias.aceitaDe
        pendenciasParaBusca = preferencias.pendenciasParaBusca
    }

    /// O que a tela mostra, para saber o que a pessoa mexeu enquanto a gravação corria.
    private struct NaTela: Equatable {
        let aceitaDeQuemJaTrabalhou: Bool
        let pausarChamadas: Bool
        let pausadoAte: Date
        let antecedenciaMinimaH: Int
        let aceitaDe: QuemPodeChamar
        let aceitaChamadas: Bool
    }

    private var naTela: NaTela {
        NaTela(
            aceitaDeQuemJaTrabalhou: aceitaDeQuemJaTrabalhou, pausarChamadas: pausarChamadas, pausadoAte: pausadoAte,
            antecedenciaMinimaH: antecedenciaMinimaH, aceitaDe: aceitaDe, aceitaChamadas: aceitaChamadas
        )
    }

    /// Depois de gravar, tela e base passam a ser o que o servidor devolveu, juntas. O que a pessoa mexeu enquanto a
    /// gravação corria fica.
    private func adotar(_ preferencias: PreferenciaChamadas, depoisDe enviado: NaTela) {
        let agora = naTela
        aplicar(preferencias)
        if agora.aceitaDeQuemJaTrabalhou != enviado.aceitaDeQuemJaTrabalhou { aceitaDeQuemJaTrabalhou = agora.aceitaDeQuemJaTrabalhou }
        if agora.pausarChamadas != enviado.pausarChamadas || agora.pausadoAte != enviado.pausadoAte {
            pausarChamadas = agora.pausarChamadas
            pausadoAte = agora.pausadoAte
        }
        if agora.antecedenciaMinimaH != enviado.antecedenciaMinimaH { antecedenciaMinimaH = agora.antecedenciaMinimaH }
        if agora.aceitaDe != enviado.aceitaDe { aceitaDe = agora.aceitaDe }
        if agora.aceitaChamadas != enviado.aceitaChamadas { aceitaChamadas = agora.aceitaChamadas }
    }

    public func salvar() async {
        guard podeSalvar else { return }
        salvando = true
        erro = nil
        sucesso = false
        defer { salvando = false }

        do {
            let mandaPausa = pausaMudou
            let mandaAceite = aceitaChamadas != aceitaNoServidor
            let alteracao = AlteracaoPreferenciaChamadas(
                aceitaDeQuemJaTrabalhou: aceitaDeQuemJaTrabalhou == quemJaTrabalhouNoServidor ? nil : aceitaDeQuemJaTrabalhou,
                pausadoAte: mandaPausa && pausarChamadas ? pausadoAte : nil,
                removerPausa: mandaPausa && !pausarChamadas,
                antecedenciaMinimaH: antecedenciaMinimaH == antecedenciaNoServidor ? nil : antecedenciaMinimaH,
                aceitaDe: aceitaDe == aceitaDeNoServidor ? nil : aceitaDe,
                aceitaChamadas: mandaAceite ? aceitaChamadas : nil,
                versaoTextoBusca: mandaAceite && aceitaChamadas ? Self.versaoDoTextoDaBusca : nil
            )
            // Nada mudou: não há o que gravar (o servidor recusa o corpo vazio).
            guard alteracao != AlteracaoPreferenciaChamadas() else {
                sucesso = true
                return
            }
            let enviado = naTela
            let atualizado = try await api.definirPreferenciaChamadas(alteracao)
            adotar(atualizado, depoisDe: enviado)
            sucesso = true
        } catch let apiErro as ErroDaApi {
            if apiErro.recursoDesligado {
                erro = TextosChamadaDireta.desligado
            } else {
                erro = TextosChamadaDireta.erro
            }
        } catch {
            erro = TextosChamadaDireta.erro
        }
    }
}
