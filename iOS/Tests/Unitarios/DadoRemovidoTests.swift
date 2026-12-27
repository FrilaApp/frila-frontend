@testable import FrilaApresentacao
@testable import FrilaDados
import Foundation
import FrilaDominio
import Testing

/// D27: o servidor troca por uma marca o dado que saiu (conta excluída, moderação, fim do prazo). A tela diz isso em palavras.
@Suite("Endereço e nome removidos pelo servidor")
@MainActor
struct DadoRemovidoTests {
    private let marca = "[removido por exclusão de conta]"
    private let prazo = "Expurgado (LGPD)"

    @Test("Moderação: só o nome de quem recebe leva a marca, e ela vira frase")
    func moderacao() {
        #expect(DadoRemovido.nome("[removido pela moderação]") == "Nome removido pela moderação")
        #expect(DadoRemovido.nome(" [removido pela moderação]\n") == "Nome removido pela moderação")
    }

    @Test("Fim do prazo de guarda: endereço e nome têm frase própria, e o texto livre some")
    func fimDoPrazo() {
        #expect(DadoRemovido.endereco(prazo) == "Endereço removido pelo fim do prazo de guarda")
        #expect(DadoRemovido.nome(prazo) == "Nome removido pelo fim do prazo de guarda")
        #expect(DadoRemovido.semMarca(prazo) == nil)
        #expect(DadoRemovido.foiRemovido(prazo))
    }

    @Test("Só a marca exata vira frase; o resto passa como veio")
    func comparacaoExata() {
        #expect(DadoRemovido.endereco(marca) == "Endereço removido, por exclusão de conta")
        #expect(DadoRemovido.endereco(" \(marca)\n") == "Endereço removido, por exclusão de conta")
        #expect(DadoRemovido.nome(marca) == "Nome removido, por exclusão de conta")
        #expect(DadoRemovido.semMarca(marca) == nil)
        #expect(DadoRemovido.semMarca(nil) == nil)
        for texto in ["CLS 405, Asa Sul", "Rua [removido por exclusão de conta] 10", "", "removido por exclusão de conta",
                      "Expurgado", "Bar Expurgado (LGPD)", "Ana [removido pela moderação]"] {
            #expect(DadoRemovido.endereco(texto) == texto)
            #expect(DadoRemovido.nome(texto) == texto)
            #expect(DadoRemovido.semMarca(texto) == texto)
        }
    }

    private func turno(local: String) throws -> Turno {
        let inicio = Date.now.addingTimeInterval(3600)
        let vaga = VagaResumo(id: UUID(), funcao: "Garçom", local: local, regiaoAdministrativa: "Plano Piloto",
                              periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(3600)), valor: Dinheiro(centavos: 15000))
        let reputacao = Reputacao(positivas: 10, total: 10, taxaComparecimento: nil, turnosConsiderados: 0, turnosRealizados: 0)
        return Turno(id: UUID(), posicaoID: UUID(), vaga: vaga,
                     contraparte: PerfilPublico(id: UUID(), tipo: .estabelecimento, nome: "Bar da Quadra", reputacao: reputacao),
                     contatoVisivelAte: inicio, verificacao: .pendente, valorAcordado: vaga.valor, podeAvaliar: false, contato: nil)
    }

    @Test("O turno sem endereço não oferece mapa, e o pedido de ajuda leva a frase", arguments: [
        ("[removido por exclusão de conta]", "Endereço removido, por exclusão de conta"),
        ("Expurgado (LGPD)", "Endereço removido pelo fim do prazo de guarda"),
    ])
    func turnoSemEndereco(marcaNoLocal: String, frase: String) throws {
        let removido = try turno(local: marcaNoLocal)
        let api = ApiClienteEmMemoria()
        #expect(MeuTurnoViewModel(turno: removido, api: api).urlMapas == nil)
        #expect(ContextoSuporteTurno(turno: removido).endereco == frase)
        let normal = try turno(local: "CLS 405")
        #expect(MeuTurnoViewModel(turno: normal, api: api).urlMapas != nil)
        #expect(ContextoSuporteTurno(turno: normal).endereco == "CLS 405")
    }
}
