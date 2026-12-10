import FrilaDominio
import ImageIO
import PhotosUI
import SwiftUI
import UIKit

// MARK: Ambiente

private struct FerramentasDaFotoKey: EnvironmentKey {
    static let defaultValue = FerramentasDaFoto.indisponivel
}

public extension EnvironmentValues {
    /// As peças do aparelho da foto de perfil. O app as monta na raiz; sem elas a foto não sobe.
    var ferramentasDaFoto: FerramentasDaFoto {
        get { self[FerramentasDaFotoKey.self] }
        set { self[FerramentasDaFotoKey.self] = newValue }
    }
}

// MARK: Seção

/// A foto de perfil dentro de Meu perfil: mostra a foto, em qual dos sete estados ela está e as ações
/// que cabem nesse estado. Some quando o servidor desliga o recurso e não há foto para remover.
public struct SecaoFotoDePerfil: View {
    @Environment(\.ferramentasDaFoto) private var ferramentas
    private let api: any ApiCliente

    public init(api: any ApiCliente) {
        self.api = api
    }

    public var body: some View {
        ConteudoDaFotoDePerfil(api: api, ferramentas: ferramentas)
    }
}

private struct ConteudoDaFotoDePerfil: View {
    @State private var model: FotoDePerfilViewModel
    @State private var escolhida: PhotosPickerItem?
    @State private var lendoEscolhida = false
    @State private var paraRecortar: FotoParaRecortar?
    @State private var pedirConfirmacaoDeRemocao = false
    @State private var mostrarAvisoPrevio = false
    @State private var seletorGaleriaAberto = false
    @State private var cameraAberta = false

    init(api: any ApiCliente, ferramentas: FerramentasDaFoto) {
        _model = State(initialValue: FotoDePerfilViewModel(api: api, ferramentas: ferramentas))
    }

    var body: some View {
        ZStack(alignment: .leading) {
            Color.clear.frame(height: 0)
            if model.secaoVisivel {
                cartao
            } else if model.recursoLigado && model.falhouAoCarregar {
                EstadoErro(verbatim: TextosFotoDePerfil.aviso(.indisponivelAgora)) { Task { await model.carregar() } }
            }
        }
        .task { await model.carregar() }
        .task(id: model.estaAcompanhando) { await model.acompanhar() }
        .photosPicker(isPresented: $seletorGaleriaAberto, selection: $escolhida, matching: .images, photoLibrary: .shared())
        .onChange(of: escolhida) { _, item in
            guard let item else { return }
            Task { await ler(item) }
        }
        .sheet(isPresented: $cameraAberta) {
            SeletorDeCamera { dados in
                cameraAberta = false
                paraRecortar = FotoParaRecortar(dados: dados)
            } aoCancelar: {
                cameraAberta = false
            }
            .ignoresSafeArea()
        }
        .fullScreenCover(item: $paraRecortar) { foto in
            TelaRecorteDeFoto(dados: foto.dados) { recorte in
                paraRecortar = nil
                Task { await model.enviar(original: foto.dados, recorte: recorte) }
            } aoCancelar: {
                paraRecortar = nil
            }
        }
        // V22: alerta, e não `confirmationDialog`. No iOS 26 o diálogo vira um balão translúcido preso
        // ao botão, e em AX3 o texto do cartão vazava por trás das opções. O alerta escurece o fundo.
        .alert(TextosFotoDePerfil.avisoPrevioTitulo, isPresented: $mostrarAvisoPrevio) {
            if SeletorDeCamera.cameraDisponivel {
                Button(TextosFotoDePerfil.tirarFoto) { cameraAberta = true }
            }
            Button(TextosFotoDePerfil.escolherDaGaleria) { seletorGaleriaAberto = true }
            Button(TextosFotoDePerfil.cancelar, role: .cancel) {}
        } message: {
            Text(verbatim: TextosFotoDePerfil.avisoPrevioMensagem)
        }
        .confirmationDialog(
            TextosFotoDePerfil.confirmarRemocaoTitulo, isPresented: $pedirConfirmacaoDeRemocao, titleVisibility: .visible
        ) {
            Button(TextosFotoDePerfil.remover, role: .destructive) { Task { await model.remover() } }
            Button(TextosFotoDePerfil.cancelar, role: .cancel) {}
        } message: {
            Text(verbatim: TextosFotoDePerfil.confirmarRemocaoMensagem)
        }
    }

    // MARK: Cartão

    private var cartao: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.item) {
            Text(verbatim: TextosFotoDePerfil.titulo)
                .font(FrilaTipo.rotuloDeGrupo)
                .foregroundStyle(FrilaCor.textoSecundario)
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier("perfil-foto-titulo")
            VStack(alignment: .leading, spacing: FrilaEspaco.bloco) {
                HStack(alignment: .top, spacing: FrilaEspaco.bloco) {
                    AvatarDaFoto(url: model.urlDaFoto)
                    estado
                }
                if model.enviandoAgora { andamento }
                if let aviso = model.aviso { avisoDeErro(aviso) }
                acoes
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .cartaoFrila()
        }
    }

    // MARK: Estado

    private var estado: some View {
        VStack(alignment: .leading, spacing: FrilaEspaco.junto) {
            Text(verbatim: titulo)
                .font(FrilaTipo.nome)
                .foregroundStyle(FrilaCor.texto)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("perfil-foto-estado")
            Text(verbatim: texto)
                .font(FrilaTipo.apoio)
                .foregroundStyle(FrilaCor.textoSecundario)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("perfil-foto-texto")
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var titulo: String {
        guard let midia = model.midia else { return TextosFotoDePerfil.titulo }
        // O texto já diz que as fotos estão indisponíveis: o título não pode dizer "publicada".
        if !model.recursoLigado, midia.estado != .removida { return TextosFotoDePerfil.tituloRecursoDesligado }
        switch midia.estado {
        case .enviando: return TextosFotoDePerfil.tituloEnviando
        case .emAnalise: return TextosFotoDePerfil.tituloEmAnalise
        case .aprovada: return TextosFotoDePerfil.tituloAprovada
        case .recusada: return TextosFotoDePerfil.tituloRecusada
        case .naoPublicada: return TextosFotoDePerfil.tituloNaoPublicada
        case .ocultada: return TextosFotoDePerfil.tituloOcultada
        case .removida: return TextosFotoDePerfil.titulo
        }
    }

    private var texto: String {
        if !model.recursoLigado { return TextosFotoDePerfil.recursoDesligadoComFoto }
        guard let midia = model.midia else { return TextosFotoDePerfil.explicacao }
        switch midia.estado {
        case .enviando: return TextosFotoDePerfil.textoEnviando
        case .emAnalise: return TextosFotoDePerfil.textoEmAnalise
        case .aprovada: return TextosFotoDePerfil.textoAprovada
        case .recusada:
            return model.novaAnaliseJaPedida ? TextosFotoDePerfil.textoNovaAnaliseJaPedida : TextosFotoDePerfil.motivo(midia.motivoRecusa)
        case .naoPublicada:
            return model.novaAnaliseJaPedida ? TextosFotoDePerfil.textoNovaAnaliseJaPedida : TextosFotoDePerfil.textoNaoPublicada
        case .ocultada: return TextosFotoDePerfil.textoOcultada
        case .removida: return TextosFotoDePerfil.explicacao
        }
    }

    /// Os passos do envio ("Preparando a foto…", "Conferindo a foto…", "Enviando a foto…"): só texto, porque o progresso não é medido.
    private var andamento: some View {
        Text(verbatim: model.etapa == .preparando ? TextosFotoDePerfil.preparando
             : model.etapa == .verificando ? TextosFotoDePerfil.verificando : TextosFotoDePerfil.enviando)
            .font(FrilaTipo.apoio)
            .foregroundStyle(FrilaCor.textoSecundario)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
    }

    /// Problema não tem cor (D-DS-13): o aviso é um bloco neutro, com o tom no ícone e na fala.
    private func avisoDeErro(_ aviso: FotoDePerfilViewModel.Aviso) -> some View {
        AvisoFrila(verbatim: TextosFotoDePerfil.aviso(aviso), tom: .alerta)
            .accessibilityIdentifier("perfil-foto-aviso")
    }

    // MARK: Ações

    /// Nenhum laranja aqui: a raiz da Conta não tem botão primário, então escolher a foto é botão secundário.
    @ViewBuilder
    private var acoes: some View {
        VStack(spacing: FrilaEspaco.item) {
            if model.podeEscolherFoto {
                if model.midia == nil || model.midia?.estado == .aprovada {
                    BotaoSecundario(verbatim: model.midia == nil ? TextosFotoDePerfil.escolher : TextosFotoDePerfil.trocar) {
                        mostrarAvisoPrevio = true
                    }
                    .accessibilityIdentifier("perfil-foto-escolher")
                } else if model.midia?.estado == .recusada || model.midia?.estado == .naoPublicada || model.midia?.estado == .ocultada {
                    BotaoSecundario(verbatim: TextosFotoDePerfil.tentarOutra) { mostrarAvisoPrevio = true }
                        .accessibilityIdentifier("perfil-foto-tentar-outra")
                }
            }
            if model.podePedirNovaAnalise {
                BotaoSecundario(verbatim: TextosFotoDePerfil.pedirNovaAnalise) { Task { await model.pedirNovaAnalise() } }
                    .accessibilityIdentifier("perfil-foto-nova-analise")
            }
            if model.podeRemover {
                Button { pedirConfirmacaoDeRemocao = true } label: {
                    Text(verbatim: TextosFotoDePerfil.remover)
                }
                .buttonStyle(.frilaAcaoDiscreta)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityIdentifier("perfil-foto-remover")
            }
        }
        .disabled(lendoEscolhida)
    }

    // MARK: Foto escolhida

    /// Lê os bytes do seletor com prazo: a leitura é uma chamada do sistema e não pode girar sem fim.
    private func ler(_ item: PhotosPickerItem) async {
        lendoEscolhida = true
        defer { lendoEscolhida = false; escolhida = nil }
        let dados = await executarComPrazo(.seconds(30)) { try? await item.loadTransferable(type: Data.self) } ?? nil
        guard let dados, !dados.isEmpty else { return model.registrarImagemInvalida() }
        paraRecortar = FotoParaRecortar(dados: dados)
    }
}

private struct FotoParaRecortar: Identifiable {
    let id = UUID()
    let dados: Data
}

// MARK: Avatar

/// O círculo da foto. Sem foto (ou enquanto carrega) mostra a silhueta; não depende só de cor para dizer o estado.
struct AvatarDaFoto: View {
    let url: URL?
    private let lado: CGFloat = 72

    var body: some View {
        Group {
            if let url {
                AsyncImage(url: url) { fase in
                    switch fase {
                    case let .success(imagem): imagem.resizable().scaledToFill()
                    default: silhueta
                    }
                }
            } else {
                silhueta
            }
        }
        .frame(width: lado, height: lado)
        .clipShape(Circle())
        .overlay(Circle().strokeBorder(FrilaCor.divisoria, lineWidth: 1))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: url == nil ? TextosFotoDePerfil.semFotoAcessibilidade : TextosFotoDePerfil.fotoAcessibilidade))
        .accessibilityAddTraits(.isImage)
        .accessibilityIdentifier("perfil-foto-imagem")
    }

    private var silhueta: some View {
        ZStack {
            FrilaCor.controle
            Image(systemName: "person.fill")
                .font(.title)
                .foregroundStyle(FrilaCor.textoSecundario)
        }
    }
}

// MARK: Recorte

/// Recorte quadrado 1:1: a imagem se arrasta e se aproxima por trás de um quadrado fixo. O resultado
/// é só `zoom` e deslocamento normalizados (`RecorteQuadrado`); quem corta de verdade é o preparador.
public struct TelaRecorteDeFoto: View {
    private let dados: Data
    private let aoUsar: (RecorteQuadrado) -> Void
    private let aoCancelar: () -> Void

    public init(dados: Data, aoUsar: @escaping (RecorteQuadrado) -> Void, aoCancelar: @escaping () -> Void) {
        self.dados = dados
        self.aoUsar = aoUsar
        self.aoCancelar = aoCancelar
    }

    @Environment(\.colorScheme) private var colorScheme
    @State private var imagem: UIImage?
    @State private var zoom: Double = 1
    @State private var base: Double = 1
    @State private var deslocamento: CGSize = .zero
    @State private var deslocamentoBase: CGSize = .zero
    /// O lado do quadrado como a tela o desenhou: o deslocamento só vira fração com este lado.
    @State private var ladoDoQuadro: CGFloat = 0

    private let ladoMaximo: CGFloat = 360

    public var body: some View {
        NavigationStack {
            GeometryReader { geometria in
                let lado = Self.ladoDoQuadro(larguraDisponivel: geometria.size.width)
                ScrollView {
                    VStack(spacing: FrilaEspaco.grupo) {
                        Text(verbatim: TextosFotoDePerfil.recorteInstrucao)
                            .font(FrilaTipo.corpo)
                            .foregroundStyle(FrilaCor.texto)
                            .multilineTextAlignment(.center)
                            .fixedSize(horizontal: false, vertical: true)

                        quadro(lado: lado)
                            .frame(width: lado, height: lado)
                            .onAppear { ladoDoQuadro = lado }
                            .onChange(of: lado) { _, novo in ladoDoQuadro = novo }

                        controlesDeZoom

                        BotaoPrimario(verbatim: TextosFotoDePerfil.recorteUsar) { aoUsar(recorteAtual) }
                            .disabled(imagem == nil)
                            .accessibilityIdentifier("perfil-foto-recorte-usar")
                    }
                    .padding(FrilaEspaco.grupo)
                    .frame(maxWidth: .infinity, minHeight: geometria.size.height, alignment: .top)
                }
                .scrollBounceBehavior(.basedOnSize)
            }
            .background(FrilaCor.fundo)
            .navigationTitle(Text(verbatim: TextosFotoDePerfil.recorteTitulo))
            .navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(FrilaCor.fundo, for: .navigationBar)
            .toolbarBackground(.visible, for: .navigationBar)
            .toolbarColorScheme(colorScheme, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    Text(verbatim: TextosFotoDePerfil.recorteTitulo)
                        .font(.headline)
                        .foregroundStyle(FrilaCor.texto)
                }
                ToolbarItem(placement: .cancellationAction) {
                    Button(action: aoCancelar) { Text(verbatim: TextosFotoDePerfil.cancelar) }
                        .foregroundStyle(FrilaCor.texto)
                        .accessibilityIdentifier("perfil-foto-recorte-cancelar")
                }
            }
        }
        .task { imagem = await Self.imagemParaExibir(dados) }
    }

    static func ladoDoQuadro(larguraDisponivel: CGFloat) -> CGFloat {
        min(max(larguraDisponivel - (FrilaEspaco.grupo * 2), 0), 360)
    }

    private func quadro(lado: CGFloat) -> some View {
        ZStack {
            FrilaCor.controle
            if let imagem {
                let escala = Self.escalaBase(imagem: imagem, lado: lado) * zoom
                let limite = Self.limites(imagem: imagem, lado: lado, zoom: zoom)
                Image(uiImage: imagem)
                    .resizable()
                    .frame(width: imagem.size.width * escala, height: imagem.size.height * escala)
                    .offset(x: min(max(deslocamento.width, -limite.width), limite.width),
                            y: min(max(deslocamento.height, -limite.height), limite.height))
            } else {
                ProgressView()
            }
        }
        .frame(width: lado, height: lado)
        .clipped()
        .overlay { mascaraCircular }
        .clipShape(RoundedRectangle(cornerRadius: FrilaRaio.pequeno, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: FrilaRaio.pequeno, style: .continuous).strokeBorder(FrilaCor.borda, lineWidth: 2))
        .contentShape(Rectangle())
        .highPriorityGesture(arrastar(lado: lado).simultaneously(with: aproximar(lado: lado)))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: TextosFotoDePerfil.recorteArea))
        .accessibilityHint(Text(verbatim: TextosFotoDePerfil.recorteInstrucao))
        .accessibilityAdjustableAction { direcao in
            switch direcao {
            case .increment: mudarZoom(0.25)
            case .decrement: mudarZoom(-0.25)
            @unknown default: break
            }
        }
        .accessibilityIdentifier("perfil-foto-recorte-area")
    }

    /// Máscara circular estilo WhatsApp sobre o quadrado `lado x lado`: escurece os cantos externos e mantém
    /// borda dupla (escura + clara) para contraste em fotos claras e pretas, nos modos claro e escuro.
    private var mascaraCircular: some View {
        ZStack {
            ZStack {
                Color.black.opacity(0.55)
                Circle()
                    .blendMode(.destinationOut)
            }
            .compositingGroup()

            Circle()
                .strokeBorder(Color.black.opacity(0.35), lineWidth: 3)
            Circle()
                .strokeBorder(Color.white.opacity(0.95), lineWidth: 1.5)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    /// Lado a lado no tamanho padrão; um embaixo do outro quando o texto é grande, para o rótulo não ser cortado.
    private var controlesDeZoom: some View {
        let afastar = BotaoSecundario(verbatim: TextosFotoDePerfil.recorteAfastar) { mudarZoom(-0.25) }
            .disabled(zoom <= 1)
        let aproximar = BotaoSecundario(verbatim: TextosFotoDePerfil.recorteAproximar) { mudarZoom(0.25) }
            .disabled(zoom >= 4)
        return ViewThatFits(in: .horizontal) {
            HStack(spacing: FrilaEspaco.bloco) { afastar; aproximar }
            VStack(spacing: FrilaEspaco.item) { afastar; aproximar }
        }
    }

    private func mudarZoom(_ passo: Double) {
        zoom = min(max(zoom + passo, 1), 4)
        base = zoom
    }

    private func arrastar(lado: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 0)
            .onChanged { valor in
                deslocamento = CGSize(
                    width: deslocamentoBase.width + valor.translation.width,
                    height: deslocamentoBase.height + valor.translation.height
                )
            }
            .onEnded { _ in
                guard let imagem else { return }
                let limite = Self.limites(imagem: imagem, lado: lado, zoom: zoom)
                deslocamento = CGSize(
                    width: min(max(deslocamento.width, -limite.width), limite.width),
                    height: min(max(deslocamento.height, -limite.height), limite.height)
                )
                deslocamentoBase = deslocamento
            }
    }

    private func aproximar(lado: CGFloat) -> some Gesture {
        MagnifyGesture()
            .onChanged { valor in zoom = min(max(base * valor.magnification, 1), 4) }
            .onEnded { _ in base = zoom }
    }

    /// O recorte em frações: a imagem arrastada para a esquerda mostra a direita (deslocamento do recorte é o oposto).
    private var recorteAtual: RecorteQuadrado {
        guard let imagem, ladoDoQuadro > 0 else { return .centralizado }
        let lado = ladoDoQuadro
        let limite = Self.limites(imagem: imagem, lado: lado, zoom: zoom)
        let dx = limite.width > 0 ? -Double(min(max(deslocamento.width, -limite.width), limite.width) / limite.width) : 0
        let dy = limite.height > 0 ? -Double(min(max(deslocamento.height, -limite.height), limite.height) / limite.height) : 0
        return RecorteQuadrado(zoom: zoom, deslocamentoX: dx, deslocamentoY: dy)
    }

    /// Escala em que o lado menor da imagem preenche o quadrado.
    static func escalaBase(imagem: UIImage, lado: CGFloat) -> CGFloat {
        let menor = min(imagem.size.width, imagem.size.height)
        return menor > 0 ? lado / menor : 1
    }

    /// Quanto a imagem pode andar para cada lado sem deixar o quadrado vazio.
    static func limites(imagem: UIImage, lado: CGFloat, zoom: Double) -> CGSize {
        let escala = escalaBase(imagem: imagem, lado: lado) * zoom
        return CGSize(
            width: max(0, (imagem.size.width * escala - lado) / 2),
            height: max(0, (imagem.size.height * escala - lado) / 2)
        )
    }

    /// Versão reduzida e já girada para mostrar na tela, sem segurar a foto inteira (até 48 MP) na memória.
    private static func imagemParaExibir(_ dados: Data) async -> UIImage? {
        await Task.detached(priority: .userInitiated) {
            guard let fonte = CGImageSourceCreateWithData(dados as CFData, nil) else { return nil }
            let opcoes: [CFString: Any] = [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceShouldCacheImmediately: true,
                kCGImageSourceThumbnailMaxPixelSize: 1600,
            ]
            return CGImageSourceCreateThumbnailAtIndex(fonte, 0, opcoes as CFDictionary).map { UIImage(cgImage: $0) }
        }.value
    }
}
