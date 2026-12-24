@testable import FrilaApresentacao
@testable import FrilaDados
import Foundation
import FrilaDominio
import Testing

/// D27: o servidor troca o endereço e quem recebe por uma marca quando eles deixam de existir. A tela diz isso em palavras.
@Suite("Endereço e nome removidos")
@MainActor
struct DadoRemovidoTests {
    private let marca = "[removido por exclusão de conta]"

    @Test("Cada marca do servidor vira a sua frase", arguments: [
        ("[removido por exclusão de conta]", "Endereço removido, por exclusão de conta", "Nome removido, por exclusão de conta"),
        ("Expurgado (LGPD)", "Endereço removido pelo fim do prazo de guarda", "Nome removido pelo fim do prazo de guarda"),
        // A moderação não mexe no endereço.
        ("[removido pela moderação]", "[removido pela moderação]", "Nome removido pela moderação"),
    ])
    func frases(marca: String, endereco: String, nome: String) {
        #expect(DadoRemovido.endereco(marca) == endereco)
        #expect(DadoRemovido.nome(marca) == nome)
        #expect(DadoRemovido.nome(" \(marca)\n") == nome)
        #expect(DadoRemovido.semMarca(marca) == nil)
        #expect(DadoRemovido.semEndereco(marca) == (endereco != marca))
    }

    @Test("Só a marca exata vira frase; o resto passa como veio")
    func comparacaoExata() {
        #expect(DadoRemovido.semMarca(nil) == nil)
        for texto in ["CLS 405, Asa Sul", "Rua [removido por exclusão de conta] 10", "", "removido por exclusão de conta", "Expurgado"] {
            #expect(DadoRemovido.endereco(texto) == texto)
            #expect(DadoRemovido.nome(texto) == texto)
            #expect(DadoRemovido.semMarca(texto) == texto)
            #expect(!DadoRemovido.semEndereco(texto))
        }
    }

    @Test("Sem região, a leitura do cartão da vaga também diz a frase, e não a marca")
    func leituraDoCartao() async throws {
        let base = try #require(try await ApiClienteEmMemoria().vagasAbertas(.todas).first)
        let vaga = VagaNaLista(
            id: base.id, funcao: base.funcao, estabelecimento: base.estabelecimento, periodo: base.periodo, local: marca,
            regiaoAdministrativa: "", distanciaKm: base.distanciaKm, valor: base.valor, posicoesAbertas: base.posicoesAbertas,
            inclusos: base.inclusos, modo: base.modo)
        let leitura = CartaoVaga(vaga).rotuloDeAcessibilidade
        #expect(leitura.contains("Endereço removido, por exclusão de conta"))
        #expect(!leitura.contains(marca))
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

    @Test("O turno sem endereço não oferece mapa, e o pedido de ajuda leva a frase")
    func turnoSemEndereco() throws {
        let removido = try turno(local: marca)
        let api = ApiClienteEmMemoria()
        #expect(MeuTurnoViewModel(turno: removido, api: api).urlMapas == nil)
        #expect(ContextoSuporteTurno(turno: removido).endereco == "Endereço removido, por exclusão de conta")
        #expect(MeuTurnoViewModel(turno: try turno(local: "Expurgado (LGPD)"), api: api).urlMapas == nil)
        let normal = try turno(local: "CLS 405")
        #expect(MeuTurnoViewModel(turno: normal, api: api).urlMapas != nil)
        #expect(ContextoSuporteTurno(turno: normal).endereco == "CLS 405")
    }
}
