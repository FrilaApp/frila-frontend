import FrilaDominio
import SwiftUI

public enum RotaEntrada: Hashable, Sendable {
    case entrada
    case codigo(email: String)
    case senha(email: String)
    case desafioDispositivo(email: String, desafioID: String)
    case recuperacao(email: String)
    case codigoDeRecuperacao(email: String)
    case definirSenhaAposRecuperacao(manterDispositivoAtual: Bool = false)
    case cadastro(email: String)
}

public struct FluxoDeEntrada: View {
    private let api: any ApiCliente
    private let relogio: any Relogio
    private let verificadorDeIdade: any VerificadorDeIdade
    private let aoConcluir: (DestinoAposEntrada) -> Void

    @State private var rotaAtual: RotaEntrada = .senha(email: "")
    @State private var caminhoRecuperacao: [String] = []
    @State private var entradaVM: EntradaViewModel
    @State private var codigoVM: CodigoViewModel?
    @State private var entradaComSenhaVM: EntradaComSenhaViewModel?
    @State private var recuperacaoVM: RecuperacaoSenhaViewModel?
    @State private var destinoAposDefinirSenha: DestinoCodigo?
    @State private var cadastroVM: CadastroViewModel?
    @State private var esperaPadraoOTPSegundos: Int = ConfiguracaoApp.cooldownPadraoOTPSegundos
    @State private var estadoEntradaDaArte = EstadoEntradaDaArte()

    public init(
        api: any ApiCliente,
        relogio: any Relogio = RelogioDoSistema(),
        verificadorDeIdade: any VerificadorDeIdade = VerificadorDeIdadeIndisponivel(),
        rotaInicial: RotaEntrada = .senha(email: ""),
        aoConcluir: @escaping (DestinoAposEntrada) -> Void
    ) {
        self.api = api
        self.relogio = relogio
        self.verificadorDeIdade = verificadorDeIdade
        self.aoConcluir = aoConcluir
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_CODIGO") {
            let emailTeste = "teste@frila.app"
            _rotaAtual = State(initialValue: .codigo(email: emailTeste))
            _codigoVM = State(initialValue: CodigoViewModel(api: api, email: emailTeste))
        } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_CADASTRO") {
            let emailTeste = "novo@frila.app"
            _rotaAtual = State(initialValue: .cadastro(email: emailTeste))
            _cadastroVM = State(initialValue: CadastroViewModel(api: api, email: emailTeste, relogio: relogio, verificadorDeIdade: verificadorDeIdade))
        } else {
            _rotaAtual = State(initialValue: rotaInicial)
        }
        #else
        _rotaAtual = State(initialValue: rotaInicial)
        #endif
        _entradaVM = State(initialValue: EntradaViewModel(api: api))
    }

    public var body: some View {
        Group {
            switch rotaAtual {
            case .entrada:
                TelaEntrada(
                    viewModel: entradaVM,
                    aoAvancarParaCodigo: { email in
                        codigoVM = CodigoViewModel(api: api, email: email, esperaInicialSegundos: esperaPadraoOTPSegundos)
                        rotaAtual = .codigo(email: email)
                    },
                    aoEntrarComSenha: { email in
                        entradaComSenhaVM = EntradaComSenhaViewModel(api: api, emailInicial: email)
                        rotaAtual = .senha(email: email)
                    }
                )
            case let .codigo(email):
                if let codigoVM {
                    TelaCodigo(
                        viewModel: codigoVM,
                        aoVoltar: { rotaAtual = .entrada },
                        aoConcluir: { destino in
                            if DemonstracaoContas.ehEmailDeDemonstracao(email) {
                                encaminharDestino(destino)
                            } else {
                                destinoAposDefinirSenha = destino
                                rotaAtual = .definirSenhaAposRecuperacao(
                                    manterDispositivoAtual: codigoVM.dispositivoLembradoNaConfirmacao
                                )
                            }
                        }
                    )
                } else {
                    EstadoCarregando()
                        .onAppear {
                            codigoVM = CodigoViewModel(api: api, email: email, esperaInicialSegundos: esperaPadraoOTPSegundos)
                        }
                }
            case let .senha(email):
                NavigationStack(path: $caminhoRecuperacao) {
                    conteudoEntradaComSenha(email: email)
                        .navigationDestination(for: String.self) { emailRecuperacao in
                            conteudoRecuperacao(email: emailRecuperacao)
                        }
                }
            case let .desafioDispositivo(email, desafioID):
                if let codigoVM {
                    TelaCodigo(
                        viewModel: codigoVM,
                        aoVoltar: {
                            entradaComSenhaVM = EntradaComSenhaViewModel(api: api, emailInicial: email)
                            rotaAtual = .senha(email: email)
                        },
                        aoConcluir: { destino in
                            if codigoVM.precisaDefinirSenhaAposConfirmacao {
                                destinoAposDefinirSenha = destino
                                rotaAtual = .definirSenhaAposRecuperacao(
                                    manterDispositivoAtual: codigoVM.dispositivoLembradoNaConfirmacao
                                )
                            } else {
                                encaminharDestino(destino)
                            }
                        }
                    )
                } else {
                    EstadoCarregando()
                        .onAppear {
                            codigoVM = CodigoViewModel(api: api, email: email, modo: .loginDispositivo(desafioID: desafioID))
                        }
                }
            case let .recuperacao(email):
                NavigationStack {
                    conteudoRecuperacao(email: email)
                }
            case let .codigoDeRecuperacao(email):
                if let codigoVM {
                    TelaCodigo(
                        viewModel: codigoVM,
                        aoVoltar: {
                            recuperacaoVM = RecuperacaoSenhaViewModel(api: api, emailInicial: email)
                            caminhoRecuperacao = [email]
                            rotaAtual = .senha(email: email)
                        },
                        aoConcluir: { destino in
                            // Recuperação de senha nunca encaminha para criação de cadastro novo.
                            if case .cadastro = destino {
                                destinoAposDefinirSenha = nil
                                rotaAtual = .senha(email: email)
                                return
                            }
                            destinoAposDefinirSenha = destino
                            rotaAtual = .definirSenhaAposRecuperacao(
                                manterDispositivoAtual: codigoVM.dispositivoLembradoNaConfirmacao
                            )
                        }
                    )
                } else {
                    EstadoCarregando()
                        .onAppear {
                            codigoVM = CodigoViewModel(
                                api: api,
                                email: email,
                                modo: .recuperacao,
                                esperaInicialSegundos: esperaPadraoOTPSegundos
                            )
                        }
                }
            case let .definirSenhaAposRecuperacao(manterDispositivoAtual):
                NavigationStack {
                    TelaDefinirSenha(api: api, permitirPular: false, manterDispositivoAtual: manterDispositivoAtual) {
                        if let destino = destinoAposDefinirSenha {
                            destinoAposDefinirSenha = nil
                            encaminharDestino(destino)
                        } else {
                            rotaAtual = .senha(email: "")
                        }
                    }
                }
            case let .cadastro(email):
                if let cadastroVM {
                    TelaCadastro(
                        viewModel: cadastroVM,
                        aoConcluir: { destino in
                            aoConcluir(destino)
                        }
                    )
                } else {
                    EstadoCarregando()
                        .onAppear {
                            cadastroVM = CadastroViewModel(api: api, email: email, relogio: relogio, verificadorDeIdade: verificadorDeIdade)
                        }
                }
            }
        }
        .environment(\.estadoEntradaDaArte, estadoEntradaDaArte)
        .onChange(of: caminhoRecuperacao) { antigo, novo in
            // Ao voltar pelo botão ou gesto nativo de pop, sincroniza o e-mail editado na recuperação para o login.
            if !antigo.isEmpty, novo.isEmpty, case .senha = rotaAtual, let recuperacaoVM {
                entradaComSenhaVM?.email = recuperacaoVM.email
                rotaAtual = .senha(email: recuperacaoVM.email)
            }
        }
        .task {
            if let configuracao = try? await api.configuracaoDoApp() {
                esperaPadraoOTPSegundos = configuracao.reenviarOTPEmSegundos
            }
        }
    }

    @ViewBuilder
    private func conteudoEntradaComSenha(email: String) -> some View {
        if let entradaComSenhaVM {
            TelaEntradaComSenha(
                viewModel: entradaComSenhaVM,
                aoCriarConta: { emailAtual in
                    entradaVM.email = emailAtual
                    caminhoRecuperacao = []
                    rotaAtual = .entrada
                },
                aoEsqueciSenha: { emailAtual in
                    recuperacaoVM = RecuperacaoSenhaViewModel(api: api, emailInicial: emailAtual)
                    caminhoRecuperacao = [emailAtual]
                },
                aoConcluir: encaminharDestino
            )
        } else {
            EstadoCarregando()
                .onAppear {
                    entradaComSenhaVM = EntradaComSenhaViewModel(api: api, emailInicial: email)
                }
        }
    }

    @ViewBuilder
    private func conteudoRecuperacao(email: String) -> some View {
        if let recuperacaoVM {
            TelaRecuperacaoSenha(
                viewModel: recuperacaoVM,
                aoVoltar: { emailAtual in
                    entradaComSenhaVM = EntradaComSenhaViewModel(api: api, emailInicial: emailAtual)
                    caminhoRecuperacao = []
                    rotaAtual = .senha(email: emailAtual)
                },
                aoAvancarParaCodigo: { emailAtual in
                    codigoVM = CodigoViewModel(
                        api: api,
                        email: emailAtual,
                        modo: .recuperacao,
                        esperaInicialSegundos: esperaPadraoOTPSegundos
                    )
                    rotaAtual = .codigoDeRecuperacao(email: emailAtual)
                }
            )
        } else {
            EstadoCarregando()
                .onAppear {
                    recuperacaoVM = RecuperacaoSenhaViewModel(api: api, emailInicial: email)
                }
        }
    }

    private func encaminharDestino(_ destino: DestinoCodigo) {
        switch destino {
        case let .cadastro(email):
            cadastroVM = CadastroViewModel(api: api, email: email, relogio: relogio, verificadorDeIdade: verificadorDeIdade)
            rotaAtual = .cadastro(email: email)
        case let .destino(destinoFinal):
            aoConcluir(destinoFinal)
        case let .desafioOTP(email, desafioID, reenviarEmSegundos):
            codigoVM = CodigoViewModel(
                api: api,
                email: email,
                modo: .loginDispositivo(desafioID: desafioID),
                esperaInicialSegundos: reenviarEmSegundos
            )
            rotaAtual = .desafioDispositivo(email: email, desafioID: desafioID)
        case let .definirSenha(proximo):
            destinoAposDefinirSenha = proximo
            rotaAtual = .definirSenhaAposRecuperacao(manterDispositivoAtual: true)
        }
    }
}
