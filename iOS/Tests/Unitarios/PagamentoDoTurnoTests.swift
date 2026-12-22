import Foundation
import FrilaDominio
import Testing

@Suite("Pagamento do turno: conferência do que o servidor manda")
struct PagamentoDoTurnoTests {
    private let agora = Date(timeIntervalSince1970: 1_800_000_000)
    private let codigo = "00020126-pix-sintetico"
    private var pix: PixDoPagamento { PixDoPagamento(copiaECola: codigo, segundosRestantes: 900, expiraEm: agora.addingTimeInterval(900)) }

    private func casa(_ estado: String?, diaria: Int? = 20_000, taxa: Int? = 2_000, total: Int? = 22_000,
                      pix: PixDoPagamento? = nil, devolvido: Int? = nil, em: Date? = Date(timeIntervalSince1970: 1)) -> PagamentoDaCasa? {
        PagamentoDaCasa(.init(estado: estado, diariaCentavos: diaria, taxaCentavos: taxa, totalCentavos: total,
                              pix: pix, valorDevolvidoCentavos: devolvido, atualizadoEm: em))
    }

    @Test func cadaEstadoDaCasaETodosOsValoresVemDoServidor() {
        for estado in EstadoDoPagamentoDaCasa.allCases {
            let lido = casa(estado.rawValue, pix: estado == .aguardandoPagamento ? pix : nil)
            #expect(lido?.estado == estado)
            #expect([lido?.diaria.centavos, lido?.taxa.centavos, lido?.total.centavos] == [20_000, 2_000, 22_000])
        }
    }

    @Test func cadaEstadoDoProfissional() {
        for estado in EstadoDoPagamentoDoProfissional.allCases {
            let lido = PagamentoDoProfissional(.init(estado: estado.rawValue, valorCentavos: 20_000, atualizadoEm: agora))
            #expect(lido?.estado == estado)
            #expect(lido?.valor.centavos == 20_000)
        }
    }

    @Test func estadoDesconhecidoOuInternoDoBancoNaoViraPagamento() {
        for estado in [nil, "", "PAGO", "revisao_manual", "expirada", "confirmado_retido"] {
            #expect(casa(estado) == nil, "\(estado ?? "ausente")")
        }
        for estado in [nil, "", "pago", "devolvido", "revisao_manual"] {
            #expect(PagamentoDoProfissional(.init(estado: estado, valorCentavos: 1, atualizadoEm: agora)) == nil, "\(estado ?? "ausente")")
        }
    }

    @Test func valorAusenteOuIncoerenteNaoViraPagamento() {
        #expect(casa("pago", diaria: nil) == nil)
        #expect(casa("pago", taxa: nil) == nil)
        #expect(casa("pago", total: nil) == nil)
        #expect(casa("pago", em: nil) == nil)
        #expect(casa("pago", diaria: 0) == nil)
        #expect(casa("pago", taxa: -1) == nil)
        #expect(casa("pago", total: 19_999) == nil, "total menor que a diária")
        #expect(casa("pago", taxa: 0, total: 20_000) != nil)
        for valor in [nil, 0, -1] {
            #expect(PagamentoDoProfissional(.init(estado: "recebido", valorCentavos: valor, atualizadoEm: agora)) == nil)
        }
        #expect(PagamentoDoProfissional(.init(estado: "recebido", valorCentavos: 1, atualizadoEm: nil)) == nil)
    }

    @Test func pixSoExisteAguardandoPagamento() {
        #expect(casa("aguardando_pagamento") == nil, "sem Pix não há o que pagar")
        #expect(casa("aguardando_pagamento", pix: .init(copiaECola: " \n", segundosRestantes: 900, expiraEm: agora)) == nil)
        #expect(casa("pago", pix: pix) == nil)
        #expect(casa("aguardando_pagamento", pix: .init(copiaECola: codigo, segundosRestantes: -1, expiraEm: agora)) == nil)
        #expect(casa("aguardando_pagamento", pix: .init(copiaECola: codigo, segundosRestantes: 0, expiraEm: agora)) != nil)
        #expect(casa("aguardando_pagamento", pix: pix)?.pix?.copiaECola == codigo)
    }

    @Test func valorDevolvidoEOQueOServidorInformar() {
        #expect(casa("devolvido")?.estado == .devolvido, "sem o valor, continua devolvido")
        #expect(casa("devolvido")?.valorDevolvido == nil)
        for valor in [1, 20_000, 22_000, 30_000] {
            #expect(casa("devolvido", devolvido: valor)?.valorDevolvido?.centavos == valor, "sem comparar com o total")
        }
        #expect(casa("devolvido", devolvido: 0) == nil)
        #expect(casa("devolvido", devolvido: -1) == nil)
        let emAndamento = casa("devolucao_em_andamento", devolvido: 22_000)
        #expect(emAndamento != nil)
        #expect(emAndamento?.valorDevolvido == nil, "em andamento ainda não voltou nada")
    }

    @Test func pixEValoresNaoAparecemEmTexto() throws {
        let resposta = RespostaDoPagamentoDaCasa(estado: "aguardando_pagamento", diariaCentavos: 20_000, taxaCentavos: 2_000,
                                                 totalCentavos: 22_000, pix: pix, atualizadoEm: agora)
        let doProfissional = RespostaDoPagamentoDoProfissional(estado: "recebido", valorCentavos: 20_000, atualizadoEm: agora)
        let itens: [Any] = [pix, resposta, try #require(PagamentoDaCasa(resposta)), doProfissional,
                            try #require(PagamentoDoProfissional(doProfissional))]
        for item in itens {
            var despejo = ""
            dump(item, to: &despejo)
            for texto in ["\(item)", String(reflecting: item), String(describing: [item]), despejo] {
                #expect(!(texto.contains(codigo) || texto.contains("000")), "\(type(of: item))")
            }
        }
    }
}
