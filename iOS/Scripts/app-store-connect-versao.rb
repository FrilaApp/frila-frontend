# Página da versão na loja (App Store) pela API. Carregado por app-store-connect.rb.
#
# Os textos, as notas da revisão, as fotos e o anexo NÃO ficam no repositório: vêm de um pacote numa
# pasta local (ASC_PACOTE), baixado de um release em rascunho, que só quem escreve no repositório lê.
# O log nunca mostra o conteúdo dele, nem contato ou senha: só tamanhos e o começo do SHA-256.
require 'digest'

module AppStoreConnect
  # Lê e valida o pacote antes de qualquer chamada de escrita.
  class Pacote
    TEXTOS = {'description'=>4000, 'whatsNew'=>4000, 'keywords'=>100, 'promotionalText'=>170,
              'supportUrl'=>255, 'marketingUrl'=>255, 'subtitle'=>30, 'notas'=>4000,
              'copyright'=>200, 'demoUsuario'=>100}.freeze
    # 6,9" e 6,1". A Apple lista o de 6,1" (Dynamic Island, médio) como obrigatório para enviar.
    TAMANHOS = {'APP_IPHONE_67'=>'fotos', 'APP_IPHONE_61'=>'fotos61'}.freeze
    attr_reader :dados, :fotos_por_tamanho, :anexo

    def initialize(pasta, versao)
      raise Erro, 'Pacote da versão ausente (ASC_PACOTE).' if pasta.to_s.empty? || !File.directory?(pasta)
      @pasta = pasta
      @dados = JSON.parse(ler('pacote.json').force_encoding('UTF-8'))
      raise Erro, 'pacote.json é de outra versão.' unless @dados['versao'] == versao
      TEXTOS.each do |campo, limite|
        valor = @dados[campo]
        raise Erro, "pacote.json: falta #{campo}." unless valor.is_a?(String) && !valor.strip.empty?
        raise Erro, "pacote.json: #{campo} passa de #{limite} caracteres." if valor.length > limite
      end
      @fotos_por_tamanho = TAMANHOS.to_h do |tipo, chave|
        nomes = @dados[chave]
        raise Erro, "pacote.json: #{chave} deve listar de 1 a 10 arquivos PNG, sem repetir." unless nomes.is_a?(Array) && (1..10).cover?(nomes.size) && nomes.uniq == nomes && nomes.all? { |n| n.to_s.match?(/\A[A-Za-z0-9._-]+\.png\z/) }
        arquivos = nomes.map { |n| arquivo(n) }
        raise Erro, "pacote.json: há fotos com conteúdo idêntico em #{chave}." unless arquivos.map { |f| f[:md5] }.uniq.size == arquivos.size
        [tipo, arquivos]
      end
      nome = @dados['anexo']
      raise Erro, 'pacote.json: falta anexo (nome de um arquivo PDF do pacote).' unless nome.to_s.match?(/\A[A-Za-z0-9._-]+\.pdf\z/)
      @anexo = arquivo(nome)
    rescue JSON::ParserError
      raise Erro, 'pacote.json não é JSON válido.'
    end

    def [](campo) = @dados.fetch(campo)

    private

    def ler(nome)
      File.binread(File.join(@pasta, nome))
    rescue SystemCallError
      raise Erro, "Pacote incompleto: falta #{nome}."
    end

    def arquivo(nome)
      bytes = ler(nome)
      raise Erro, "Pacote: #{nome} está vazio." if bytes.empty?
      {nome: nome, bytes: bytes, md5: Digest::MD5.hexdigest(bytes)}
    end
  end

  class Job
    ACOES_DA_VERSAO = %w[versao-conferir versao-textos versao-build versao-fotos versao-revisao versao-idade versao-enviar].freeze
    ESTADOS_EDITAVEIS = %w[PREPARE_FOR_SUBMISSION DEVELOPER_REJECTED REJECTED METADATA_REJECTED].freeze
    # "Ready for Review": a versão já está num envio em rascunho, ainda não enviado. Só conferir e pedir a revisão.
    NO_RASCUNHO = 'READY_FOR_REVIEW'.freeze
    # O que o script não enxerga. Aparece no plano do envio, antes de alguém escrever a confirmação.
    CONFERENCIA_DE_GENTE = [
      'o que as notas da revisão prometem está ligado no servidor para esta versão',
      'Termos de Uso e Política publicados com o que a versão mostra',
      'a frase das notas sobre as contas de demonstração continua verdadeira'
    ].freeze
    IDIOMA = 'pt-BR'.freeze
    CAMPOS_DA_VERSAO = %w[description whatsNew keywords promotionalText supportUrl marketingUrl].freeze
    CAMPOS_DE_CONTATO = %w[contactFirstName contactLastName contactPhone contactEmail].freeze
    ROTULO_DA_LOJA = 'Frila-Prod · frila-prod · LOJA'.freeze
    # As respostas da 1.4.0 (conferir a cada versão). Diferem das da ação `classificacao`, antiga.
    IDADE_DA_VERSAO = ITENS_NAO.to_h { |i| [i, false] }
      .merge(ITENS_NENHUM.to_h { |i| [i, 'NONE'] })
      .merge('messagingAndChat'=>true, 'sharedLocation'=>true, 'datingAndRelationships'=>false,
             'userGeneratedContent'=>true, 'ageAssurance'=>true,
             'ageRatingOverrideV2'=>'EIGHTEEN_PLUS', 'kidsAgeBand'=>nil).freeze

    def rodar_versao(pacote:, confirmacao: nil)
      raise Erro, 'Informe uma versão no formato 1.4.0.' unless @versao.match?(/\A\d+\.\d+\.\d+\z/)
      @pacote = pacote
      case @acao
      when 'versao-conferir' then versao_conferir
      when 'versao-textos' then versao_textos
      when 'versao-build' then versao_build
      when 'versao-fotos' then versao_fotos
      when 'versao-revisao' then versao_revisao
      when 'versao-idade' then versao_idade
      when 'versao-enviar' then versao_enviar(confirmacao)
      end
    end

    private

    def marca(texto) = texto.nil? || texto.to_s.empty? ? 'vazio' : "#{texto.to_s.length} caracteres, sha #{Digest::SHA256.hexdigest(texto.to_s)[0, 8]}"

    def comparar(rotulo, atual, desejado)
      igual = normal(atual) == normal(desejado)
      @log.info("#{igual ? 'OK' : 'DIFERE'}: #{rotulo}; na loja: #{marca(atual)}; no pacote: #{marca(desejado)}")
      igual
    end

    def normal(v) = v.to_s.gsub("\r\n", "\n").strip

    def versoes
      @client.list("/v1/apps/#{id(@app)}/appStoreVersions", 'filter[platform]'=>'IOS')
    end

    def versao_da_loja
      achadas = versoes.select { |v| v.dig('attributes', 'versionString') == @versao }
      raise Erro, "Há mais de uma versão #{@versao}; nenhuma escrita." if achadas.size > 1
      achadas.first
    end

    def estado(versao) = versao.dig('attributes', 'appStoreState')

    def versao_editavel
      versao = versao_da_loja
      raise Erro, "A versão #{@versao} não existe; rode versao-textos primeiro." unless versao
      raise Erro, "A versão #{@versao} está em #{estado(versao)} e não pode ser alterada." unless ESTADOS_EDITAVEIS.include?(estado(versao))
      versao
    end

    # Relação "para um": a API responde data nulo (ou 404) quando ainda não existe.
    def um(path)
      @client.request('GET', path)['data']
    rescue ErroAPI => error
      raise unless error.status == 404
      nil
    end

    def criar(tipo, atributos, relacoes)
      dados = {'type'=>tipo}
      dados['attributes'] = atributos unless atributos.empty?
      dados['relationships'] = relacoes.to_h { |nome, (t, i)| [nome, {'data'=>{'type'=>t, 'id'=>i}}] }
      @client.request('POST', "/v1/#{tipo}", {'data'=>dados})['data']
    end

    def mudar(tipo, recurso_id, atributos)
      @client.request('PATCH', "/v1/#{tipo}/#{recurso_id}", {'data'=>{'type'=>tipo, 'id'=>recurso_id, 'attributes'=>atributos}})
    end

    def localizacao(versao)
      todas = @client.list("/v1/appStoreVersions/#{id(versao)}/appStoreVersionLocalizations")
      outras = todas.map { |l| l.dig('attributes', 'locale') } - [IDIOMA]
      @log.info("ATENÇÃO: a versão também tem #{outras.join(', ')}; este script só escreve #{IDIOMA}.") unless outras.empty?
      todas.find { |l| l.dig('attributes', 'locale') == IDIOMA }
    end

    def app_info_editavel(estados = ESTADOS_EDITAVEIS)
      editaveis = infos.select { |i| estados.include?(i.dig('attributes', 'appStoreState')) }
      raise Erro, "É preciso um único appInfo editável (há #{editaveis.size})." unless editaveis.size == 1
      editaveis.first
    end

    def info_localizacao(info)
      @client.list("/v1/appInfos/#{id(info)}/appInfoLocalizations").find { |l| l.dig('attributes', 'locale') == IDIOMA }
    end

    def fases(versao) = um("/v1/appStoreVersions/#{id(versao)}/appStoreVersionPhasedRelease")

    # Versão, textos, subtítulo, endereços, lançamento automático e em fases.
    def versao_textos
      versao = versao_da_loja
      desejada = {'releaseType'=>'AFTER_APPROVAL', 'copyright'=>@pacote['copyright']}
      if versao.nil?
        @log.info("Plano: criar a versão #{@versao}, lançamento automático; depois textos, subtítulo e fases")
        return unless @aplicar
        versao = criar('appStoreVersions', desejada.merge('platform'=>'IOS', 'versionString'=>@versao), 'app'=>['apps', id(@app)])
      end
      versao = versao_editavel
      mudancas = desejada.reject { |k, v| versao.dig('attributes', k) == v }
      @log.info("Versão #{@versao}: estado=#{estado(versao)}; lançamento=#{versao.dig('attributes', 'releaseType')}; a mudar: #{mudancas.keys.join(', ').then { |s| s.empty? ? 'nada' : s }}")

      local = localizacao(versao)
      textos = CAMPOS_DA_VERSAO.to_h { |c| [c, @pacote[c]] }
      diferentes = textos.reject { |campo, valor| comparar(campo, local&.dig('attributes', campo), valor) }
      info = app_info_editavel
      local_info = info_localizacao(info)
      raise Erro, "O appInfo não tem a localização #{IDIOMA}." unless local_info
      subtitulo_igual = comparar('subtitle', local_info.dig('attributes', 'subtitle'), @pacote['subtitle'])
      fase = fases(versao)
      @log.info("Fases de 7 dias: #{fase ? fase.dig('attributes', 'phasedReleaseState') : 'não ligadas'}")
      return unless @aplicar

      mudar('appStoreVersions', id(versao), mudancas) unless mudancas.empty?
      if local.nil?
        criar('appStoreVersionLocalizations', textos.merge('locale'=>IDIOMA), 'appStoreVersion'=>['appStoreVersions', id(versao)])
      elsif !diferentes.empty?
        mudar('appStoreVersionLocalizations', id(local), diferentes)
      end
      mudar('appInfoLocalizations', id(local_info), {'subtitle'=>@pacote['subtitle']}) unless subtitulo_igual
      criar('appStoreVersionPhasedReleases', {'phasedReleaseState'=>'INACTIVE'}, 'appStoreVersion'=>['appStoreVersions', id(versao)]) unless fase

      depois = versao_editavel
      local = localizacao(depois)
      certo = desejada.all? { |k, v| depois.dig('attributes', k) == v } &&
        textos.all? { |c, v| normal(local&.dig('attributes', c)) == normal(v) } &&
        normal(info_localizacao(info)&.dig('attributes', 'subtitle')) == normal(@pacote['subtitle']) && fases(depois)
      raise Erro, 'A releitura não confirmou os textos; confira antes de seguir.' unless certo
      @log.info('Conferido pela API: versão, textos, subtítulo, lançamento automático e fases.')
    end

    def build_da_versao(versao) = um("/v1/appStoreVersions/#{id(versao)}/build")

    # O build pedido, processado, desta versão e com o rótulo da loja em "O que testar".
    def build_para_a_loja
      raise Erro, 'Informe o número do build (ASC_NUMERO_DO_BUILD).' unless @numero_build.to_s.match?(/\A\d+(?:\.\d+){0,2}\z/)
      build = buscar_build_por_numero
      raise Erro, "Build #{@numero_build} da versão #{@versao} não encontrado." unless build
      raise Erro, 'O build não está processado (VALID) ou expirou.' unless build.dig('attributes', 'processingState') == 'VALID' && build.dig('attributes', 'expired') == false
      conferir_pre_release(build)
      notas = @client.list("/v1/builds/#{id(build)}/betaBuildLocalizations")
      raise Erro, "\"O que testar\" do build não começa com \"#{ROTULO_DA_LOJA}\"; não é o build da loja." unless notas.any? { |n| n.dig('attributes', 'whatsNew').to_s.start_with?(ROTULO_DA_LOJA) }
      build
    end

    def versao_build
      versao = versao_editavel
      build = build_para_a_loja
      atual = build_da_versao(versao)
      @log.info("Build na versão: #{atual ? atual.dig('attributes', 'version') : 'nenhum'}; pedido: #{@numero_build}")
      return @log.info('Nada a mudar.') if atual && id(atual) == id(build)
      @log.info('Plano: ligar o build pedido à versão')
      return unless @aplicar
      @client.request('PATCH', "/v1/appStoreVersions/#{id(versao)}/relationships/build", {'data'=>{'type'=>'builds', 'id'=>id(build)}})
      depois = build_da_versao(versao)
      raise Erro, 'A releitura não confirmou o build.' unless depois && id(depois) == id(build)
      @log.info('Conferido pela API: build ligado.')
    end

    def conjuntos(local) = @client.list("/v1/appStoreVersionLocalizations/#{id(local)}/appScreenshotSets")

    def tipo_de(conjunto) = conjunto.dig('attributes', 'screenshotDisplayType').to_s

    def conjunto_de_fotos(local, tipo) = conjuntos(local).find { |c| tipo_de(c) == tipo }

    def fotos_do_conjunto(conjunto)
      conjunto ? @client.list("/v1/appScreenshotSets/#{id(conjunto)}/appScreenshots") : []
    end

    def nomes_de(fotos) = fotos.map { |f| f.dig('attributes', 'fileName') }.join(', ')

    # Conjuntos de iPhone em tamanho que o pacote não traz, com foto: são antigos. iPad, relógio e os
    # outros tipos não começam com APP_IPHONE e ficam de fora.
    def outros_tamanhos(local)
      conjuntos(local).filter_map do |conjunto|
        tipo = tipo_de(conjunto)
        next unless tipo.start_with?('APP_IPHONE') && !Pacote::TAMANHOS.key?(tipo)
        fotos = fotos_do_conjunto(conjunto)
        next if fotos.empty?
        @log.info("DIFERE: fotos antigas em outro tamanho (versao-fotos tira). #{tipo}: #{nomes_de(fotos)}")
        conjunto
      end
    end

    def inteira?(foto) = foto.dig('attributes', 'assetDeliveryState', 'state') == 'COMPLETE'

    def nova?(foto, arquivos) = inteira?(foto) && arquivos.any? { |f| f[:md5] == foto.dig('attributes', 'sourceFileChecksum') }

    def fotos_certas?(fotos, arquivos)
      fotos.all? { |f| inteira?(f) } && fotos.map { |f| f.dig('attributes', 'sourceFileChecksum') } == arquivos.map { |f| f[:md5] }
    end

    def tamanhos_certos?(local)
      @pacote.fotos_por_tamanho.all? { |tipo, arquivos| fotos_certas?(fotos_do_conjunto(conjunto_de_fotos(local, tipo)), arquivos) }
    end

    def a_venda = versoes.select { |v| estado(v) == 'READY_FOR_SALE' }

    # Retrato das fotos da versão à venda: conjuntos, fotos e somas. Serve para provar que nada nela mudou.
    def retrato_a_venda
      a_venda.flat_map do |versao|
        @client.list("/v1/appStoreVersions/#{id(versao)}/appStoreVersionLocalizations").flat_map do |local|
          conjuntos(local).map { |c| [id(c), tipo_de(c), fotos_do_conjunto(c).map { |f| [id(f), f.dig('attributes', 'sourceFileChecksum')] }.sort_by(&:first)] }
        end
      end.sort_by(&:first)
    end

    # Troca as fotos de 6,9" e de 6,1" e tira os outros tamanhos de iPhone, só na versão pedida.
    def versao_fotos
      versao = versao_editavel
      raise Erro, "As fotos só mudam com a versão em PREPARE_FOR_SUBMISSION (está em #{estado(versao)})." unless estado(versao) == 'PREPARE_FOR_SUBMISSION'
      local = localizacao(versao)
      raise Erro, 'A versão ainda não tem textos; rode versao-textos primeiro.' unless local
      pendente = @pacote.fotos_por_tamanho.reject do |tipo, arquivos|
        atuais = fotos_do_conjunto(conjunto_de_fotos(local, tipo))
        atuais.each { |f| @log.info("Na loja #{tipo}: #{f.dig('attributes', 'fileName')}; #{f.dig('attributes', 'assetDeliveryState', 'state')}; md5 #{f.dig('attributes', 'sourceFileChecksum').to_s[0, 8]}") }
        certas = fotos_certas?(atuais, arquivos)
        antigas = atuais.reject { |f| nova?(f, arquivos) }
        @log.info(certas ? "OK: #{tipo} já tem as fotos do pacote, na ordem." :
          "Plano #{tipo}: subir #{arquivos.size - (atuais.size - antigas.size)} foto(s) e ordenar; sai: #{antigas.empty? ? 'nada' : nomes_de(antigas)}")
        certas
      end
      outros = outros_tamanhos(local)
      outros.each { |c| @log.info("Plano: depois das novas inteiras, tirar o conjunto #{tipo_de(c)}") }
      return @log.info('Nada a mudar nas fotos.') if pendente.empty? && outros.empty?
      return unless @aplicar

      # Tirar conjunto só com a versão à venda achada, para provar depois que nada nela mudou.
      raise Erro, 'Não achei a versão à venda para comparar; nenhum conjunto sai.' if !outros.empty? && a_venda.empty?
      antes = retrato_a_venda
      @intocaveis = antes.flat_map { |conjunto, _, fotos| [conjunto] + fotos.map(&:first) }.to_set
      begin
        pendente.each { |tipo, arquivos| trocar_fotos(local, tipo, arquivos) }
        raise Erro, 'A releitura não confirmou as fotos e a ordem.' unless tamanhos_certos?(local)
        # Só aqui, com as novas inteiras e conferidas nos dois tamanhos.
        outros.each { |conjunto| apagar('appScreenshotSets', conjunto) }
        raise Erro, 'A releitura ainda mostra conjunto de outro tamanho.' unless outros_tamanhos(local).empty?
      ensure
        raise Erro, 'ATENÇÃO: as fotos da versão à venda mudaram. Pare e confira no portal.' unless retrato_a_venda == antes
      end
      @log.info('Conferido pela API: fotos de 6,9" e 6,1" inteiras, na ordem; a versão à venda não mudou.')
    end

    # Sem passar do limite de 10 por conjunto. Uma antiga só sai depois de uma nova estar inteira (COMPLETE).
    def trocar_fotos(local, tipo, arquivos)
      conjunto = conjunto_de_fotos(local, tipo) ||
        criar('appScreenshotSets', {'screenshotDisplayType'=>tipo}, 'appStoreVersionLocalization'=>['appStoreVersionLocalizations', id(local)])
      atuais = fotos_do_conjunto(conjunto)
      presentes = atuais.select { |f| nova?(f, arquivos) }.map { |f| f.dig('attributes', 'sourceFileChecksum') }
      faltam = arquivos.reject { |f| presentes.include?(f[:md5]) }
      antigas = atuais.reject { |f| nova?(f, arquivos) }
      # Restos de um envio interrompido (nossos, nunca ficaram inteiros) saem antes: não são foto de ninguém.
      nomes = arquivos.map { |f| f[:nome] }
      restos, antigas = antigas.partition { |f| !inteira?(f) && nomes.include?(f.dig('attributes', 'fileName')) }
      restos.each { |f| apagar('appScreenshots', f) }

      until faltam.empty?
        na_loja = fotos_do_conjunto(conjunto)
        vagas = 10 - na_loja.size
        if vagas <= 0
          inteiras = na_loja.count { |f| nova?(f, arquivos) }
          raise Erro, 'Conjunto cheio e sem foto antiga para tirar; confira no portal.' if antigas.empty?
          raise Erro, 'Conjunto cheio de fotos antigas e nenhuma nova inteira; tire uma no portal e repita.' if inteiras.zero?
          # Só quando já há novas inteiras: abre espaço tirando no máximo essa quantidade de antigas.
          antigas.shift(inteiras).each { |f| apagar('appScreenshots', f) }
          next
        end
        faltam.shift(vagas).each { |arquivo| subir('appScreenshots', arquivo, 'appScreenshotSet'=>['appScreenshotSets', id(conjunto)]) }
      end
      # Aqui todas as novas deste tamanho estão inteiras.
      antigas.each { |f| apagar('appScreenshots', f) }
      por_md5 = fotos_do_conjunto(conjunto).to_h { |f| [f.dig('attributes', 'sourceFileChecksum'), id(f)] }
      ordem = arquivos.map { |f| {'type'=>'appScreenshots', 'id'=>por_md5.fetch(f[:md5])} }
      @client.request('PATCH', "/v1/appScreenshotSets/#{id(conjunto)}/relationships/appScreenshots", {'data'=>ordem})
    end

    def apagar(tipo, recurso)
      raise Erro, 'Recurso que a versão à venda também usa; não apago.' if @intocaveis&.include?(id(recurso))
      @client.request('DELETE', "/v1/#{tipo}/#{id(recurso)}")
    end

    # Reserva, envia as partes, confirma e espera a Apple processar.
    def subir(tipo, arquivo, relacoes)
      reserva = criar(tipo, {'fileName'=>arquivo[:nome], 'fileSize'=>arquivo[:bytes].bytesize}, relacoes)
      operacoes = reserva.dig('attributes', 'uploadOperations')
      raise Erro, "A API não informou como enviar #{arquivo[:nome]}." unless operacoes.is_a?(Array) && !operacoes.empty?
      operacoes.each { |op| @client.enviar_parte(op, arquivo[:bytes]) }
      mudar(tipo, id(reserva), {'uploaded'=>true, 'sourceFileChecksum'=>arquivo[:md5]})
      (@espera / @intervalo + 1).times do
        estado = @client.request('GET', "/v1/#{tipo}/#{id(reserva)}")['data'].dig('attributes', 'assetDeliveryState', 'state')
        return @log.info("Enviado: #{arquivo[:nome]}") if estado == 'COMPLETE'
        raise Erro, "A Apple recusou #{arquivo[:nome]}." if estado == 'FAILED'
        @dormir.call(@intervalo)
      end
      raise Erro, "#{arquivo[:nome]} não terminou de processar; rode a ação de novo."
    end

    def detalhe(versao) = um("/v1/appStoreVersions/#{id(versao)}/appStoreReviewDetail")

    def anexos(det)
      det ? @client.list("/v1/appStoreReviewDetails/#{id(det)}/appStoreReviewAttachments") : []
    end

    def segredar(det)
      return unless det
      # Nenhum deles é impresso; a máscara é reserva. As notas ficam de fora: mascarar linha a linha apagaria o log.
      (CAMPOS_DE_CONTATO + %w[demoAccountPassword]).each { |c| @log.mask(det.dig('attributes', c).to_s) }
    end

    # Detalhe de revisão da versão anterior mais recente, para levar contato e senha sem ninguém vê-los.
    def detalhe_anterior(atual)
      anterior = versoes.reject { |v| id(v) == id(atual) }.sort_by { |v| v.dig('attributes', 'createdDate').to_s }.reverse.first
      det = anterior && detalhe(anterior)
      segredar(det)
      det
    end

    def nosso_anexo?(anexo) = anexo.dig('attributes', 'sourceFileChecksum') == @pacote.anexo[:md5] && inteira?(anexo)

    # Tudo o que não é o anexo do pacote (um só) sobra.
    def anexos_sobrando(lista)
      nosso = lista.find { |a| nosso_anexo?(a) }
      lista.reject { |a| a.equal?(nosso) }
    end

    def versao_revisao
      versao = versao_editavel
      det = detalhe(versao)
      segredar(det)
      atual = det ? det.fetch('attributes') : {}
      desejado = {'notes'=>@pacote['notas'], 'demoAccountRequired'=>true}
      desejado['demoAccountName'] = @pacote['demoUsuario']
      faltam = (CAMPOS_DE_CONTATO + ['demoAccountPassword']).select { |c| atual[c].to_s.empty? }
      unless faltam.empty?
        antes = detalhe_anterior(versao)&.fetch('attributes') || {}
        faltam.each { |c| desejado[c] = antes[c] unless antes[c].to_s.empty? }
      end
      comparar('notas da revisão', atual['notes'], @pacote['notas'])
      (CAMPOS_DE_CONTATO + ['demoAccountPassword']).each do |campo|
        origem = !atual[campo].to_s.empty? ? 'já está' : desejado[campo] ? 'será copiado da versão anterior' : 'FALTA'
        @log.info("#{campo}: #{origem}")
      end
      lista = anexos(det)
      anexo = @pacote.anexo
      tem_anexo = lista.any? { |a| nosso_anexo?(a) }
      sobra = anexos_sobrando(lista).size
      @log.info("Anexos na loja: #{lista.size}; o do pacote #{tem_anexo ? 'já está' : 'será enviado'}; a tirar depois: #{sobra}")
      return unless @aplicar
      # A senha nunca vem do pacote nem do disparo: ou já está na versão, ou é copiada da anterior.
      sem = (CAMPOS_DE_CONTATO + ['demoAccountPassword']).select { |c| atual[c].to_s.empty? && desejado[c].to_s.empty? }
      raise Erro, "Faltam #{sem.join(', ')} e não há de onde copiar; preencha uma vez no portal. Nenhuma escrita." unless sem.empty?
      mudancas = desejado.reject { |k, v| k == 'notes' ? normal(atual[k]) == normal(v) : atual[k] == v }
      if det.nil?
        det = criar('appStoreReviewDetails', mudancas, 'appStoreVersion'=>['appStoreVersions', id(versao)])
      elsif !mudancas.empty?
        mudar('appStoreReviewDetails', id(det), mudancas)
      end
      unless tem_anexo
        # Restos do nosso envio interrompido saem antes; o anexo antigo só depois de o novo estar inteiro.
        restos, lista = lista.partition { |a| !inteira?(a) && a.dig('attributes', 'fileName') == anexo[:nome] }
        restos.each { |a| apagar('appStoreReviewAttachments', a) }
        subir('appStoreReviewAttachments', anexo, 'appStoreReviewDetail'=>['appStoreReviewDetails', id(det)])
      end
      anexos_sobrando(anexos(det)).each { |a| apagar('appStoreReviewAttachments', a) }
      depois = detalhe(versao)
      segredar(depois)
      certo = depois && normal(depois.dig('attributes', 'notes')) == normal(@pacote['notas']) &&
        depois.dig('attributes', 'demoAccountRequired') == true && depois.dig('attributes', 'demoAccountName') == @pacote['demoUsuario'] &&
        anexos(depois).size == 1 && nosso_anexo?(anexos(depois).first)
      raise Erro, 'A releitura não confirmou as informações da revisão.' unless certo
      @log.info('Conferido pela API: notas, conta de demonstração e anexo.')
    end

    def idade_difere(info)
      resource = declaration(info)
      raise Erro, 'Declaração de idade indisponível.' unless resource
      atributos = resource.fetch('attributes')
      [resource, IDADE_DA_VERSAO.reject { |k, v| atributos.key?(k) && atributos[k] == v }]
    end

    def versao_idade
      versao_editavel
      info = app_info_editavel
      resource, mudancas = idade_difere(info)
      show_declaration('Antes', resource)
      @log.info("Plano: #{mudancas.empty? ? 'nada a mudar' : JSON.generate(mudancas)}")
      return unless @aplicar && !mudancas.empty?
      raise Erro, 'Marque sem_referencias_alcool depois de confirmar pessoalmente.' unless @alcool
      mudar('ageRatingDeclarations', id(resource), mudancas)
      _, resta = idade_difere(info)
      raise Erro, "A releitura da idade diverge em: #{resta.keys.join(', ')}." unless resta.empty?
      show_info(infos.find { |i| id(i) == id(info) })
      @log.info('Conferido pela API: classificação de idade.')
    end

    # Tudo o que o roteiro do portal manda olhar antes de enviar. Devolve a lista do que não bate.
    def pendencias(versao)
      lista = []
      lista << 'lançamento automático' unless versao.dig('attributes', 'releaseType') == 'AFTER_APPROVAL'
      lista << 'copyright' unless versao.dig('attributes', 'copyright') == @pacote['copyright']
      local = localizacao(versao)
      CAMPOS_DA_VERSAO.each { |c| lista << c unless comparar(c, local&.dig('attributes', c), @pacote[c]) }
      info = app_info_editavel(ESTADOS_EDITAVEIS + [NO_RASCUNHO])
      lista << 'subtitle' unless comparar('subtitle', info_localizacao(info)&.dig('attributes', 'subtitle'), @pacote['subtitle'])
      lista << 'fases de 7 dias' unless fases(versao)
      lista << 'fotos' unless local && tamanhos_certos?(local)
      lista << 'fotos de outro tamanho de iPhone' unless local.nil? || outros_tamanhos(local).empty?
      det = detalhe(versao)
      segredar(det)
      atual = det ? det.fetch('attributes') : {}
      lista << 'notas da revisão' unless comparar('notas da revisão', atual['notes'], @pacote['notas'])
      lista << 'conta de demonstração' unless atual['demoAccountRequired'] == true && atual['demoAccountName'] == @pacote['demoUsuario'] && !atual['demoAccountPassword'].to_s.empty?
      lista << 'contato da revisão' if CAMPOS_DE_CONTATO.any? { |c| atual[c].to_s.empty? }
      presentes = anexos(det)
      lista << 'anexo' if presentes.none? { |a| nosso_anexo?(a) }
      lista << 'anexo sobrando' unless anexos_sobrando(presentes).empty? || presentes.none? { |a| nosso_anexo?(a) }
      lista << 'classificação de idade' unless idade_difere(info).last.empty?
      lista << 'build' unless @numero_build.to_s != '' && build_da_versao(versao)&.dig('attributes', 'version') == @numero_build
      lista
    end

    def versao_conferir
      versao = versao_da_loja
      return @log.info("A versão #{@versao} ainda não existe na loja.") unless versao
      @log.info("Versão #{@versao}: estado=#{estado(versao)}; build=#{build_da_versao(versao)&.dig('attributes', 'version') || 'nenhum'}")
      return unless (ESTADOS_EDITAVEIS + [NO_RASCUNHO]).include?(estado(versao))
      falta = pendencias(versao)
      @log.info(falta.empty? ? 'Tudo bate com o pacote.' : "Não bate: #{falta.uniq.join(', ')}")
    end

    def submissoes
      @client.list('/v1/reviewSubmissions', 'filter[app]'=>id(@app), 'filter[platform]'=>'IOS')
    end

    def itens(submissao)
      @client.list("/v1/reviewSubmissions/#{id(submissao)}/items", 'include'=>'appStoreVersion')
    end

    def versao_enviar(confirmacao)
      versao = versao_da_loja
      raise Erro, "A versão #{@versao} não existe." unless versao
      if %w[WAITING_FOR_REVIEW IN_REVIEW].include?(estado(versao))
        return @log.info("A versão #{@versao} já está em #{estado(versao)}; nada a enviar.")
      end
      versao = versao_editavel unless estado(versao) == NO_RASCUNHO
      retomada = estado(versao) == NO_RASCUNHO
      build_para_a_loja
      falta = pendencias(versao)
      raise Erro, "Não envio: não bate com o pacote: #{falta.uniq.join(', ')}." unless falta.empty?
      abertas = submissoes.reject { |s| %w[COMPLETE CANCELING].include?(s.dig('attributes', 'state')) }
      ocupada = abertas.reject { |s| s.dig('attributes', 'state') == NO_RASCUNHO }
      raise Erro, "Há um envio em #{ocupada.map { |s| s.dig('attributes', 'state') }.join(', ')}; resolva antes." unless ocupada.empty?
      raise Erro, 'Há mais de um envio em rascunho; resolva no portal.' if abertas.size > 1
      submissao = abertas.first
      presentes = submissao ? itens(submissao) : []
      nossa = presentes.any? { |i| i.dig('relationships', 'appStoreVersion', 'data', 'id') == id(versao) }
      raise Erro, 'O envio em rascunho tem outros itens; resolva no portal.' if presentes.size > (nossa ? 1 : 0)
      raise Erro, 'A versão está em "Ready for Review", mas não no rascunho de envio; resolva no portal.' if retomada && !nossa
      CONFERENCIA_DE_GENTE.each { |item| @log.info("CONFIRA VOCÊ (o script não vê): #{item}") }
      @log.info('Retomada: a versão já está no rascunho; só falta pedir a revisão.') if retomada
      @log.info("Plano: pedir a revisão da #{@versao}, build #{@numero_build}")
      return unless @aplicar
      esperado = "ENVIAR #{@versao} #{@numero_build}"
      raise Erro, "Para enviar, escreva exatamente \"#{esperado}\" no campo confirmacao. Nenhuma escrita." unless confirmacao == esperado
      submissao ||= criar('reviewSubmissions', {'platform'=>'IOS'}, 'app'=>['apps', id(@app)])
      criar('reviewSubmissionItems', {}, 'reviewSubmission'=>['reviewSubmissions', id(submissao)], 'appStoreVersion'=>['appStoreVersions', id(versao)]) unless nossa
      mudar('reviewSubmissions', id(submissao), {'submitted'=>true})
      depois = estado(versao_da_loja)
      raise Erro, "A API aceitou o envio, mas a versão está em #{depois}; confira." unless %w[WAITING_FOR_REVIEW IN_REVIEW].include?(depois)
      @log.info("Conferido pela API: #{@versao} em #{depois}.")
    end
  end
end
