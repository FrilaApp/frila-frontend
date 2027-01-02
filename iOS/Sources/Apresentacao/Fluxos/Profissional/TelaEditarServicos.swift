import FrilaDominio
import SwiftUI
import UIKit

private struct CampoDeTextoDoServico: Hashable {
    let rascunho: ServicoEmEdicao.ID
    let campo: String
}

private enum CampoNumericoDeServico: Hashable {
    case valor(ServicoEmEdicao.ID)
    case valorMaximo(ServicoEmEdicao.ID)
    case horasIncluidas(ServicoEmEdicao.ID)
    case minimoHoras(ServicoEmEdicao.ID)
    case duracaoTipica(ServicoEmEdicao.ID)
    case atePessoas(ServicoEmEdicao.ID)
    case minimoPessoas(ServicoEmEdicao.ID)
}

public struct TelaEditarServicos: View {
    @State private var modelo: ServicosDoProfissionalViewModel
    @Environment(\.dynamicTypeSize) private var tamanhoDoTexto
    @FocusState private var focoNumerico: CampoNumericoDeServico?
    @FocusState private var focoNoTexto: CampoDeTextoDoServico?
    public init(modelo: ServicosDoProfissionalViewModel) { _modelo = State(initialValue: modelo) }

    public var body: some View {
        ScrollViewReader { leitor in
            ScrollView {
                VStack(alignment: .leading, spacing: FrilaEspaco.grupo) {
                    Text("Serviços são opcionais. Você recebe o valor integral; o Frila não desconta nada.", bundle: bundleApresentacao)
                        .font(FrilaTipo.apoio)
                        .foregroundStyle(FrilaCor.textoSecundario)
                        .fixedSize(horizontal: false, vertical: true)
                    if let salvo = modelo.conflito {
                        AvisoDeConflito(mensagem: TextosDoConflito.servicosMudaram, salvo: salvo,
                                        usar: modelo.usarOSalvo, manter: modelo.manterOQueEstaNaTela)
                    }
                    if modelo.carregando { EstadoCarregando() }
                    ForEach($modelo.rascunhos) { $rascunho in
                        EditorDeServico(rascunho: $rascunho, especialidades: modelo.especialidades[rascunho.id] ?? [],
                                        campoComErro: campoComErro(de: rascunho.id),
                                        recusadoPeloServidor: modelo.textoRecusado,
                                        focoNumerico: $focoNumerico, focoNoTexto: $focoNoTexto)
                    }
                    // Sem a lista carregada, o erro é da tela e o "tentar de novo" recarrega; com ela, o erro é do salvar e vai ao pé.
                    if let erro = modelo.erro, !modelo.carregou {
                        EstadoErro(verbatim: MensagemDoErroAPI.texto(erro)) { Task { await modelo.carregar() } }
                    }
                }
                .padding(.horizontal, FrilaEspaco.grupo)
                .padding(.top, FrilaEspaco.bloco)
                .padding(.bottom, FrilaEspaco.grupo)
                .frame(maxWidth: FrilaMetrica.larguraMaximaDeLeitura)
                .frame(maxWidth: .infinity)
            }
            .onChange(of: modelo.conflito) { _, conflito in
                if conflito != nil { leitor.scrollTo(AvisoDeConflito.ancora, anchor: .top) }
            }
            .onChange(of: modelo.recusasDeTexto) { _, _ in
                guard let id = modelo.rascunhosRecusados.first, let campo = modelo.erro?.detalhes else { return }
                let destino = CampoDeTextoDoServico(rascunho: id, campo: campo)
                // Na letra máxima o rótulo, o campo e o começo da frase não cabem juntos, e a frase ficava atrás do botão:
                // sobe o campo, sem o rótulo. A do pacote fica no fim do cartão, longe do campo.
                if tamanhoDoTexto.isAccessibilitySize, campo == "inclui" {
                    leitor.scrollTo(CaixaDoCampoDoServico(campo: destino), anchor: .top)
                } else {
                    leitor.scrollTo(destino, anchor: .top)
                }
            }
            // O identificador da tela fica na rolagem, antes do rodapé: posto depois, ele cobria o do botão "Salvar alterações".
            .accessibilityIdentifier("tela-editar-servicos")
            .rodapeAncorado { rodape }
            .frilaSegueAEscrita(leitor, escrevendo: escrevendo, texto: textoEmEdicao, alvo: FimDoCampoDoServico(campo: focoNoTexto))
        }
        .font(FrilaTipo.corpo).foregroundStyle(FrilaCor.texto).background(FrilaCor.fundo)
        .navigationTitle(Text("Editar serviços", bundle: bundleApresentacao))
        .modifier(BarraOkQuandoTecladoVisivel(numerico: focoNumerico != nil, texto: escrevendo) {
            focoNumerico = nil
            focoNoTexto = nil
        })
        .scrollDismissesKeyboard(.interactively).frilaKeyboardDismissScope()
        .disabled(modelo.salvando)
        .task { await modelo.carregar() }
        .onChange(of: modelo.rascunhos) { _, _ in modelo.limparSucesso() }
    }

    private var escrevendo: Bool { focoNoTexto != nil }

    private var textoEmEdicao: String {
        guard let foco = focoNoTexto, let rascunho = modelo.rascunhos.first(where: { $0.id == foco.rascunho }) else { return "" }
        return (foco.campo == "inclui" ? rascunho.dados.itensInclusos : rascunho.dados.descricaoPacote) ?? ""
    }

    /// O grupo do pé, preso embaixo.
    @ViewBuilder private var rodape: some View {
        // Texto recusado não se resolve tentando de novo: a orientação fica só junto do campo.
        if let erro = modelo.erro, modelo.carregou, !modelo.textoRecusado {
            MensagemJuntoAoBotao(verbatim: erro.codigo == .perfilMudou ? TextosDoConflito.servicosMudaram : MensagemDoErroAPI.texto(erro))
        }
        // V18: o sucesso é uma mensagem junto ao botão, e não um texto cinza solto.
        if modelo.sucesso {
            MensagemJuntoAoBotao(verbatim: String(localized: "Serviços salvos", bundle: bundleApresentacao))
                .accessibilityIdentifier("servicos-sucesso")
        }
        BotaoPrimario("Salvar alterações", carregando: modelo.salvando) {
            // V16: com o teclado aberto, o aviso de erro ficava escondido atrás dele.
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
            Task { await modelo.salvar() }
        }
        .disabled(!modelo.carregou || modelo.carregando || modelo.conflito != nil)
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
        .accessibilityIdentifier("salvar-servicos")
    }

    private func campoComErro(de id: ServicoEmEdicao.ID) -> String? {
        if modelo.textoRecusado { return modelo.rascunhosRecusados.contains(id) ? modelo.erro?.detalhes : nil }
        return modelo.funcaoComErro == nil || modelo.funcaoComErro == id ? modelo.erro?.detalhes : nil
    }
}

/// Onde a rolagem para para mostrar a última linha de um campo de texto de um serviço.
private struct FimDoCampoDoServico: Hashable { let campo: CampoDeTextoDoServico? }

/// A caixa de texto sem o rótulo, para a rolagem parar nela.
private struct CaixaDoCampoDoServico: Hashable { let campo: CampoDeTextoDoServico }

private struct BarraOkQuandoTecladoVisivel: ViewModifier {
    @Environment(\.frilaIsKeyboardVisible) private var tecladoVisivel
    let numerico: Bool
    /// Os campos de texto não passam pelo controle que diz se o teclado está aberto: o foco basta.
    let texto: Bool
    let fechar: () -> Void

    func body(content: Content) -> some View {
        content.frilaBarraOkNoTeclado(quando: numerico && tecladoVisivel || texto, fechar: fechar)
    }
}

private struct EditorDeServico: View {
    @Binding var rascunho: ServicoEmEdicao
    let especialidades: [Especialidade]
    let campoComErro: String?
    let recusadoPeloServidor: Bool
    var focoNumerico: FocusState<CampoNumericoDeServico?>.Binding
    var focoNoTexto: FocusState<CampoDeTextoDoServico?>.Binding

    var body: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.bloco) {
            Toggle(isOn: $rascunho.habilitado) { Text(verbatim: rascunho.funcao.nome).font(FrilaTipo.nome) }
                .frame(minHeight: FrilaMetrica.alvo)
            if rascunho.habilitado {
                if let dica = rascunho.funcao.dicaPerfil { Text(verbatim: dica).font(FrilaTipo.apoio).foregroundStyle(FrilaCor.textoSecundario) }
                Picker(selection: $rascunho.dados.unidade) {
                    ForEach(UnidadePreco.allCases, id: \.self) { Text(verbatim: TextosDosServicos.unidade($0)).tag($0) }
                } label: { Text("Unidade de preço", bundle: bundleApresentacao) }
                    .labelsHidden()
                    .accessibilityIdentifier("unidade-servico")
                    .seletorDeServico("Unidade de preço")
                    .onChange(of: rascunho.dados.unidade) { _, _ in rascunho.trocarUnidade() }
                if rascunho.dados.unidade == .aCombinar {
                    Text("A combinar: o total será confirmado na chamada.", bundle: bundleApresentacao).font(FrilaTipo.apoio)
                } else {
                    TextField(text: $rascunho.valor, prompt: Text("0,00", bundle: bundleApresentacao)) { Text("Valor em reais", bundle: bundleApresentacao) }.keyboardType(.decimalPad).focused(focoNumerico, equals: .valor(rascunho.id)).accessibilityIdentifier("valor-servico").campoDeServico("Valor em reais")
                    if [.hora, .diaria, .pacote].contains(rascunho.dados.unidade) {
                        TextField(text: $rascunho.valorMaximo, prompt: Text("0,00", bundle: bundleApresentacao)) { Text("Valor máximo em reais (opcional)", bundle: bundleApresentacao) }.keyboardType(.decimalPad).focused(focoNumerico, equals: .valorMaximo(rascunho.id)).accessibilityIdentifier("valor-maximo-servico").campoDeServico("Valor máximo em reais (opcional)")
                    }
                    Text("De R$ 10 a R$ 10.000 por unidade.", bundle: bundleApresentacao).font(FrilaTipo.apoio).foregroundStyle(FrilaCor.textoSecundario)
                }
                if let resumo = TextosDosServicos.resumoDaDiaria(rascunho) { Text(verbatim: resumo).font(FrilaTipo.apoio).foregroundStyle(FrilaCor.textoSecundario) }
                camposDaUnidade
                Picker(selection: $rascunho.dados.levaMaterial) {
                    Text("Não informado", bundle: bundleApresentacao).tag(LevaMaterial?.none)
                    ForEach(LevaMaterial.allCases, id: \.self) { Text(verbatim: TextosDosServicos.material($0)).tag(Optional($0)) }
                } label: { Text("Leva material?", bundle: bundleApresentacao) }
                    .labelsHidden()
                    .accessibilityIdentifier("material-servico")
                    .seletorDeServico("Leva material?")
                TextField(text: $rascunho.dados.itensInclusos.valorOuVazio, prompt: Text(verbatim: ""), axis: .vertical) {
                    Text("O que está incluído (até 300 caracteres)", bundle: bundleApresentacao)
                }
                .focused(focoNoTexto, equals: CampoDeTextoDoServico(rascunho: rascunho.id, campo: "inclui"))
                .accessibilityIdentifier("inclui-servico")
                .id(CaixaDoCampoDoServico(campo: CampoDeTextoDoServico(rascunho: rascunho.id, campo: "inclui")))
                .campoDeServico("O que está incluído (até 300 caracteres)")
                .frilaAlvoDaUltimaLinha(FimDoCampoDoServico(campo: CampoDeTextoDoServico(rascunho: rascunho.id, campo: "inclui")))
                .id(CampoDeTextoDoServico(rascunho: rascunho.id, campo: "inclui"))
                if campoComErro == "inclui" { erroDoCampo("inclui") }
                ForEach(especialidades) { especialidade in
                    Toggle(isOn: selecionada(especialidade.id)) { Text(verbatim: especialidade.nome) }
                        .disabled(!(rascunho.dados.especialidadeIDs ?? []).contains(especialidade.id) && (rascunho.dados.especialidadeIDs?.count ?? 0) >= 8)
                        .frame(minHeight: FrilaMetrica.alvo)
                }
                if !especialidades.isEmpty { Text("Escolha até 8 especialidades.", bundle: bundleApresentacao).font(FrilaTipo.apoio).foregroundStyle(FrilaCor.textoSecundario) }
                if let campoComErro, campoComErro != "inclui" { erroDoCampo(campoComErro) }
            }
        }
        .cartaoFrila()
    }

    private func erroDoCampo(_ campo: String) -> some View {
        // Problema não tem cor: o texto vai em tinta e diz o que corrigir.
        Text(verbatim: recusadoPeloServidor ? TextosDeRecusa.publicar : TextosDosServicos.campo(campo)).font(FrilaTipo.corpo.weight(.semibold)).foregroundStyle(FrilaCor.texto)
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityIdentifier("erro-servico-\(campo)")
    }

    @ViewBuilder private var camposDaUnidade: some View {
        switch rascunho.dados.unidade {
        case .diaria:
            TextField(value: $rascunho.dados.horasIncluidas, format: .number, prompt: Text(verbatim: "")) { Text("Horas incluídas (4 a 12)", bundle: bundleApresentacao) }.keyboardType(.numberPad).focused(focoNumerico, equals: .horasIncluidas(rascunho.id)).accessibilityIdentifier("horas-servico").campoDeServico("Horas incluídas (4 a 12)")
        case .hora:
            TextField(value: $rascunho.dados.minimoHoras, format: .number, prompt: Text(verbatim: "")) { Text("Mínimo de horas (opcional, 1 a 12)", bundle: bundleApresentacao) }.keyboardType(.numberPad).focused(focoNumerico, equals: .minimoHoras(rascunho.id)).accessibilityIdentifier("minimo-horas-servico").campoDeServico("Mínimo de horas (opcional, 1 a 12)")
        case .evento:
            TextField(value: $rascunho.dados.duracaoTipicaH, format: .number, prompt: Text(verbatim: "")) { Text("Duração em horas (opcional, 1 a 24)", bundle: bundleApresentacao) }.keyboardType(.numberPad).focused(focoNumerico, equals: .duracaoTipica(rascunho.id)).campoDeServico("Duração em horas (opcional, 1 a 24)")
            TextField(value: $rascunho.dados.atePessoas, format: .number, prompt: Text(verbatim: "")) { Text("Até quantas pessoas (opcional, 1 a 2.000)", bundle: bundleApresentacao) }.keyboardType(.numberPad).focused(focoNumerico, equals: .atePessoas(rascunho.id)).campoDeServico("Até quantas pessoas (opcional, 1 a 2.000)")
        case .pacote:
            TextField(text: $rascunho.dados.descricaoPacote.valorOuVazio, prompt: Text(verbatim: ""), axis: .vertical) { Text("Descrição do pacote (até 120 caracteres)", bundle: bundleApresentacao) }
                .focused(focoNoTexto, equals: CampoDeTextoDoServico(rascunho: rascunho.id, campo: "descricao_pacote"))
                .campoDeServico("Descrição do pacote (até 120 caracteres)")
                .frilaAlvoDaUltimaLinha(FimDoCampoDoServico(campo: CampoDeTextoDoServico(rascunho: rascunho.id, campo: "descricao_pacote")))
                .id(CampoDeTextoDoServico(rascunho: rascunho.id, campo: "descricao_pacote"))
        case .porPessoa:
            TextField(value: $rascunho.dados.minimoPessoas, format: .number, prompt: Text(verbatim: "")) { Text("Mínimo de pessoas (1 a 2.000)", bundle: bundleApresentacao) }.keyboardType(.numberPad).focused(focoNumerico, equals: .minimoPessoas(rascunho.id)).campoDeServico("Mínimo de pessoas (1 a 2.000)")
        case .aCombinar: EmptyView()
        }
    }

    private func selecionada(_ id: UUID) -> Binding<Bool> {
        Binding(get: { (rascunho.dados.especialidadeIDs ?? []).contains(id) }, set: { selecionada in
            var ids = rascunho.dados.especialidadeIDs ?? []
            if selecionada, ids.count < 8, !ids.contains(id) { ids.append(id) }
            if !selecionada { ids.removeAll { $0 == id } }
            rascunho.dados.especialidadeIDs = ids
        })
    }
}

private extension Optional where Wrapped == String {
    var valorOuVazio: String {
        get { self ?? "" }
        set { self = newValue.isEmpty ? nil : newValue }
    }
}

private extension View {
    /// Campo de texto: rótulo visível acima, em rótulo de grupo, e a caixa do sistema (48 pt, fio em `bordaDoCampo`).
    func campoDeServico(_ titulo: LocalizedStringKey) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            // O campo já tem o mesmo rótulo para o leitor de tela: o texto visível não é lido duas vezes.
            Text(titulo, bundle: bundleApresentacao).font(FrilaTipo.rotuloDeGrupo).foregroundStyle(FrilaCor.textoSecundario).accessibilityHidden(true)
            self.textFieldStyle(.plain).font(FrilaTipo.corpo).foregroundStyle(FrilaCor.texto).caixaDoCampoFrila()
        }
    }

    /// Seletor em menu (controle nativo): o mesmo rótulo visível acima e o alvo de 48 pt.
    func seletorDeServico(_ titulo: LocalizedStringKey) -> some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text(titulo, bundle: bundleApresentacao).font(FrilaTipo.rotuloDeGrupo).foregroundStyle(FrilaCor.textoSecundario).accessibilityHidden(true)
            self.frame(minHeight: FrilaMetrica.alvo, alignment: .leading)
        }
    }
}
