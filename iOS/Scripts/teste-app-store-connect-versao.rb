#!/usr/bin/env ruby
# Ações versao-* com uma App Store Connect de mentira, em memória. Sem rede e sem chave.
require 'minitest/autorun'
require 'stringio'
require 'tmpdir'
require_relative 'app-store-connect'

Net::HTTP.singleton_class.prepend(Module.new do
  def start(*) = raise('Teste offline tentou acessar a rede')
end)

# Guarda recursos por tipo e responde aos caminhos que as ações usam, inclusive o limite de 10 fotos.
class LojaDeMentira
  Resposta = Struct.new(:code, :body)
  attr_reader :bd, :escritas, :menor_total_de_inteiras
  attr_accessor :falhar, :host_de_envio

  def initialize
    @bd = Hash.new { |h, k| h[k] = {} }
    @n = 0
    @escritas = []
    @host_de_envio = 'envio.teste.apple.com'
    por('apps', 'app-1', {'bundleId'=>'com.frila.org.app', 'name'=>'Frila'})
    por('appStoreVersions', 'v-ant', {'versionString'=>'1.3.0', 'platform'=>'IOS', 'appStoreState'=>'READY_FOR_SALE', 'createdDate'=>'2026-12-19'})
    por('appStoreReviewDetails', 'det-ant', {'contactFirstName'=>'Nome', 'contactLastName'=>'Sobrenome', 'contactPhone'=>'+55 0000', 'contactEmail'=>'contato@example.invalid',
      'demoAccountName'=>'demo@example.invalid', 'demoAccountPassword'=>'424242', 'demoAccountRequired'=>true, 'notes'=>'antigas'}, 'v'=>'v-ant')
    por('appInfos', 'info-1', {'appStoreState'=>'PREPARE_FOR_SUBMISSION'})
    por('appInfoLocalizations', 'il-1', {'locale'=>'pt-BR', 'subtitle'=>'antigo'}, 'info'=>'info-1')
    por('ageRatingDeclarations', 'idade-1', {'messagingAndChat'=>false}, 'info'=>'info-1')
    por('builds', 'b-1', {'version'=>'20270101.1', 'processingState'=>'VALID', 'expired'=>false})
    por('betaBuildLocalizations', 'bbl-1', {'locale'=>'pt-BR', 'whatsNew'=>"Frila-Prod · frila-prod · LOJA\n\ntexto"}, 'build'=>'b-1')
  end

  def por(tipo, id, atributos, rel = {}) = @bd[tipo][id] = {'type'=>tipo, 'id'=>id, 'attributes'=>atributos, 'rel'=>rel}
  def onde(tipo, chave, valor) = @bd[tipo].values.select { |r| r['rel'][chave] == valor }

  def call(req)
    uri = req.uri
    metodo, caminho = req.method, uri.path
    if uri.host != 'api.appstoreconnect.apple.com'
      raise 'token enviado a outro servidor' if req['Authorization']
      return responder(503) if falhar&.call('PUT', uri.path)
      @escritas << ['PUT', uri.path]
      return Resposta.new('200', '')
    end
    corpo = req.body && JSON.parse(req.body)
    return responder(500) if falhar&.call(metodo, caminho, corpo)
    @escritas << [metodo, caminho, corpo] unless metodo == 'GET'
    tratar(metodo, caminho.delete_prefix('/v1/').split('/'), corpo, URI.decode_www_form(uri.query.to_s).to_h)
  end

  def responder(status, data = nil)
    Resposta.new(status.to_s, status == 204 ? '' : JSON.generate({'data'=>limpar(data)}))
  end

  def limpar(d)
    return d.map { |r| limpar(r) } if d.is_a?(Array)
    return d unless d
    saida = d.reject { |k, _| k == 'rel' }
    saida['relationships'] = {'appStoreVersion'=>{'data'=>{'id'=>d['rel']['v']}}} if d['type'] == 'reviewSubmissionItems'
    saida
  end

  RELACOES = {'app'=>'app', 'appStoreVersion'=>'v', 'appScreenshotSet'=>'set', 'appStoreVersionLocalization'=>'loc',
              'appStoreReviewDetail'=>'det', 'reviewSubmission'=>'sub'}.freeze

  def tratar(metodo, p, corpo, query)
    tipo, id, resto, mais = p
    case metodo
    when 'GET'
      return responder(200, lista(tipo, id, resto, mais, query)) if resto || !id
      recurso = @bd[tipo][id]
      recurso ? responder(200, recurso) : responder(404)
    when 'POST'
      dados = corpo['data']
      novo = "#{tipo}-#{@n += 1}"
      rel = dados.fetch('relationships', {}).to_h { |k, v| [RELACOES.fetch(k), v['data']['id']] }
      atributos = dados.fetch('attributes', {})
      case tipo
      when 'appScreenshots', 'appStoreReviewAttachments'
        return responder(409) if tipo == 'appScreenshots' && onde(tipo, 'set', rel['set']).size >= 10
        atributos = atributos.merge('assetDeliveryState'=>{'state'=>'AWAITING_UPLOAD'},
          'uploadOperations'=>[{'method'=>'PUT', 'url'=>"https://#{host_de_envio}/#{novo}", 'offset'=>0, 'length'=>atributos['fileSize'], 'requestHeaders'=>[]}])
      when 'appStoreVersions'
        atributos = atributos.merge('appStoreState'=>'PREPARE_FOR_SUBMISSION', 'createdDate'=>'2027-01-01')
      when 'reviewSubmissions'
        atributos = atributos.merge('state'=>'READY_FOR_REVIEW')
      end
      por(tipo, novo, atributos, rel)
      if tipo == 'reviewSubmissionItems'
        @bd['appStoreVersions'][rel['v']]['attributes']['appStoreState'] = 'READY_FOR_REVIEW'
        @bd['appInfos']['info-1']['attributes']['appStoreState'] = 'READY_FOR_REVIEW'
      end
      responder(201, @bd[tipo][novo])
    when 'PATCH'
      if resto == 'relationships'
        if mais == 'build'
          @bd['appStoreVersions'][id]['rel']['build'] = corpo['data']['id']
        else
          ordem = corpo['data'].map { |d| d['id'] }
          antes = @bd['appScreenshots'].dup
          raise 'ordem incompleta' unless onde('appScreenshots', 'set', id).map { |r| r['id'] }.sort == ordem.sort
          @bd['appScreenshots'] = antes.reject { |i, _| ordem.include?(i) }.merge(ordem.to_h { |i| [i, antes[i]] })
        end
        return responder(204)
      end
      recurso = @bd[tipo].fetch(id)
      atributos = corpo['data']['attributes']
      if atributos['uploaded']
        recurso['attributes'].merge!('sourceFileChecksum'=>atributos['sourceFileChecksum'], 'assetDeliveryState'=>{'state'=>'COMPLETE'})
      elsif atributos['submitted']
        recurso['attributes']['state'] = 'WAITING_FOR_REVIEW'
        onde('reviewSubmissionItems', 'sub', id).each { |i| @bd['appStoreVersions'][i['rel']['v']]['attributes']['appStoreState'] = 'WAITING_FOR_REVIEW' }
      else
        recurso['attributes'].merge!(atributos)
      end
      responder(200, recurso)
    when 'DELETE'
      @bd[tipo].delete(id) or return responder(404)
      @bd['appScreenshots'].delete_if { |_, f| f['rel']['set'] == id } if tipo == 'appScreenshotSets'
      responder(204)
    end
  end

  def lista(tipo, id, resto, mais, query)
    case [tipo, resto]
    when ['apps', nil] then @bd['apps'].values
    when ['apps', 'appStoreVersions'] then @bd['appStoreVersions'].values
    when ['apps', 'appInfos'] then @bd['appInfos'].values
    when ['appStoreVersions', 'appStoreVersionLocalizations'] then onde('appStoreVersionLocalizations', 'v', id)
    when ['appStoreVersions', 'appStoreVersionPhasedRelease'] then onde('appStoreVersionPhasedReleases', 'v', id).first
    when ['appStoreVersions', 'appStoreReviewDetail'] then onde('appStoreReviewDetails', 'v', id).first
    when ['appStoreVersions', 'build'] then @bd['builds'][@bd['appStoreVersions'][id]['rel']['build']]
    when ['appInfos', 'appInfoLocalizations'] then onde('appInfoLocalizations', 'info', id)
    when ['appInfos', 'ageRatingDeclaration'] then onde('ageRatingDeclarations', 'info', id).first
    when ['builds', nil] then @bd['builds'].values.select { |b| b['attributes']['version'] == query['filter[version]'] }
    when ['builds', 'preReleaseVersion'] then {'attributes'=>{'version'=>'1.4.0', 'platform'=>'IOS'}}
    when ['builds', 'betaBuildLocalizations'] then onde('betaBuildLocalizations', 'build', id)
    when ['appStoreVersionLocalizations', 'appScreenshotSets'] then onde('appScreenshotSets', 'loc', id) + onde('appScreenshotSets', 'tambem_em', id)
    when ['appScreenshotSets', 'appScreenshots'] then onde('appScreenshots', 'set', id)
    when ['appStoreReviewDetails', 'appStoreReviewAttachments'] then onde('appStoreReviewAttachments', 'det', id)
    when ['reviewSubmissions', nil] then @bd['reviewSubmissions'].values
    when ['reviewSubmissions', 'items'] then onde('reviewSubmissionItems', 'sub', id)
    else raise "GET inesperado: #{tipo}/#{id}/#{resto}/#{mais}"
    end
  end
end

class AcoesDaVersaoTest < Minitest::Test
  NOTAS = "Notas privadas do teste.\nSegunda linha.".freeze

  def setup
    @loja = LojaDeMentira.new
    @pasta = Dir.mktmpdir
    escrever_pacote
    @saida = StringIO.new
  end

  def teardown = FileUtils.remove_entry(@pasta)

  def escrever_pacote(extra = {})
    fotos = (1..6).map { |i| "0#{i}.png" }
    fotos61 = fotos.map { |f| "61-#{f}" }
    (fotos + fotos61).each { |f| File.binwrite(File.join(@pasta, f), "png #{f}") }
    File.binwrite(File.join(@pasta, 'anexo.pdf'), 'pdf')
    File.write(File.join(@pasta, 'pacote.json'), JSON.generate({'versao'=>'1.4.0', 'description'=>'Descrição', 'whatsNew'=>'Novidades',
      'keywords'=>'a,b', 'promotionalText'=>'Promo', 'supportUrl'=>'https://example.invalid/s', 'marketingUrl'=>'https://example.invalid',
      'subtitle'=>'Subtítulo', 'notas'=>NOTAS, 'copyright'=>'© teste', 'demoUsuario'=>'demo@example.invalid',
      'fotos'=>fotos, 'fotos61'=>fotos61, 'anexo'=>'anexo.pdf'}.merge(extra)))
  end

  def rodar(acao, aplicar: true, confirmacao: nil, alcool: true, numero: '20270101.1')
    log = AppStoreConnect::Log.new(@saida, github: false)
    client = AppStoreConnect::Client.new(token: -> { 'jwt' }, aplicar: aplicar, transport: @loja.method(:call))
    AppStoreConnect::Job.new(client: client, log: log, acao: "versao-#{acao}", aplicar: aplicar, emails: '', grupo: '',
      sem_referencias_alcool: alcool, verificacao_idade: true, versao: '1.4.0', numero_build: numero,
      espera: 1, intervalo: 1, dormir: ->(_) {})
      .run(pacote: AppStoreConnect::Pacote.new(@pasta, '1.4.0'), confirmacao: confirmacao)
  end

  TODAS = %w[textos build fotos revisao idade].freeze
  def montar = TODAS.each { |a| rodar(a) }
  def versao_nova = @loja.bd['appStoreVersions'].values.find { |v| v['attributes']['versionString'] == '1.4.0' }
  def fotos(tipo = 'APP_IPHONE_67')
    conjunto = @loja.bd['appScreenshotSets'].values.find { |c| c['attributes']['screenshotDisplayType'] == tipo && c['rel']['loc'] != 'loc-ant' }
    conjunto ? @loja.onde('appScreenshots', 'set', conjunto['id']) : []
  end

  def loc_nova = @loja.bd['appStoreVersionLocalizations'].keys.find { |k| k != 'loc-ant' }

  def conjunto_de(tipo, id, nomes, loc: loc_nova)
    @loja.por('appScreenshotSets', id, {'screenshotDisplayType'=>tipo}, 'loc'=>loc)
    nomes.each_with_index { |n, i| @loja.por('appScreenshots', "#{id}-#{i}", {'fileName'=>n, 'sourceFileChecksum'=>"#{id}-#{i}", 'assetDeliveryState'=>{'state'=>'COMPLETE'}}, 'set'=>id) }
  end

  # Como na loja: a 1.3.0 à venda e a versão nova, que herdou as fotos, só em 6,1".
  def heranca
    @loja.por('appStoreVersionLocalizations', 'loc-ant', {'locale'=>'pt-BR'}, 'v'=>'v-ant')
    conjunto_de('APP_IPHONE_61', 'venda', %w[01-lista.png 02-detalhe.png], loc: 'loc-ant')
    rodar('textos')
    conjunto_de('APP_IPHONE_61', 'herdado', (1..6).map { |i| "antiga61-#{i}.png" })
    conjunto_de('APP_IPHONE_65', 'set-65', %w[antiga65.png])
    conjunto_de('APP_IPAD_PRO_3GEN_129', 'ipad', %w[ipad.png])
  end

  def existe?(id) = @loja.bd['appScreenshotSets'].key?(id)
  def nomes(tipo) = fotos(tipo).map { |f| f['attributes']['fileName'] }
  def da_venda = @loja.onde('appScreenshots', 'set', 'venda').map { |f| f['id'] }

  def test_troca_o_6_1_tira_o_outro_tamanho_e_nao_toca_no_ipad_nem_na_venda
    heranca
    venda = da_venda
    rodar('fotos')
    assert_equal (1..6).map { |i| "0#{i}.png" }, nomes('APP_IPHONE_67')
    assert_equal (1..6).map { |i| "61-0#{i}.png" }, nomes('APP_IPHONE_61')
    refute existe?('set-65')
    assert existe?('ipad') && existe?('venda')
    assert_equal venda, da_venda
    n = @loja.escritas.size
    rodar('fotos')
    assert_equal n, @loja.escritas.size
  end

  def test_plano_lista_o_que_sai_sem_escrever
    heranca
    n = @loja.escritas.size
    rodar('fotos', aplicar: false)
    assert_equal n, @loja.escritas.size
    assert_includes @saida.string, 'APP_IPHONE_65: antiga65.png'
    assert_includes @saida.string, 'antiga61-6.png'
  end

  def test_outro_tamanho_so_sai_com_as_novas_inteiras_e_repetir_conclui
    heranca
    envios = 0
    @loja.falhar = ->(metodo, *_) { metodo == 'PUT' && (envios += 1) == 8 }
    assert_raises(AppStoreConnect::Erro) { rodar('fotos') }
    assert existe?('set-65')
    @loja.falhar = ->(metodo, caminho, *_) { metodo == 'DELETE' && caminho.include?('appScreenshotSets') }
    assert_raises(AppStoreConnect::Erro) { rodar('fotos') }
    assert existe?('set-65')
    @loja.falhar = nil
    rodar('fotos')
    refute existe?('set-65')
    assert_equal 6, fotos('APP_IPHONE_61').size
  end

  def test_para_se_a_versao_a_venda_mudar
    heranca
    @loja.falhar = lambda do |metodo, caminho, *_|
      @loja.bd['appScreenshots'].delete('venda-0') if metodo == 'DELETE' && caminho.include?('appScreenshotSets')
      false
    end
    erro = assert_raises(AppStoreConnect::Erro) { rodar('fotos') }
    assert_match(/à venda mudaram/, erro.message)
  end

  def test_nao_apaga_conjunto_que_a_versao_a_venda_tambem_usa
    heranca
    @loja.bd['appScreenshotSets']['set-65']['rel']['tambem_em'] = 'loc-ant'
    assert_raises(AppStoreConnect::Erro) { rodar('fotos') }
    assert existe?('set-65')
  end

  def test_fora_de_preparacao_nao_tira_nada
    heranca
    versao_nova['attributes']['appStoreState'] = 'DEVELOPER_REJECTED'
    n = @loja.escritas.size
    assert_raises(AppStoreConnect::Erro) { rodar('fotos') }
    assert_equal n, @loja.escritas.size
  end

  def test_pacote_sem_as_fotos_de_6_1_e_recusado
    escrever_pacote('fotos61'=>nil)
    assert_raises(AppStoreConnect::Erro) { AppStoreConnect::Pacote.new(@pasta, '1.4.0') }
  end

  def antigas(n = 6)
    rodar('textos')
    loc = @loja.bd['appStoreVersionLocalizations'].keys.first
    @loja.por('appScreenshotSets', 'set-1', {'screenshotDisplayType'=>'APP_IPHONE_67'}, 'loc'=>loc)
    n.times { |i| @loja.por('appScreenshots', "velha-#{i}", {'fileName'=>"velha#{i}.png", 'sourceFileChecksum'=>"v#{i}", 'assetDeliveryState'=>{'state'=>'COMPLETE'}}, 'set'=>'set-1') }
  end

  def test_sem_aplicar_nenhuma_acao_escreve
    TODAS.each do |acao|
      rodar(acao, aplicar: false) if acao == 'textos'
    end
    assert_empty @loja.escritas
    rodar('textos')
    antes = @loja.escritas.size
    (TODAS + %w[conferir]).each { |a| rodar(a, aplicar: false) }
    assert_equal antes, @loja.escritas.size
  end

  def test_caminho_inteiro_e_repeticao_sem_escrita
    montar
    rodar('enviar', confirmacao: 'ENVIAR 1.4.0 20270101.1')
    assert_equal 'WAITING_FOR_REVIEW', versao_nova['attributes']['appStoreState']
    assert_equal (1..6).map { |i| "0#{i}.png" }, fotos.map { |f| f['attributes']['fileName'] }
    n = @loja.escritas.size
    rodar('enviar', confirmacao: 'ENVIAR 1.4.0 20270101.1')
    assert_equal n, @loja.escritas.size
  end

  def test_repetir_cada_acao_nao_escreve_de_novo
    montar
    n = @loja.escritas.size
    montar
    assert_equal n, @loja.escritas.size
  end

  def test_log_nunca_mostra_notas_senha_nem_contato
    montar
    rodar('conferir', aplicar: false)
    ['424242', 'contato@example.invalid', '+55 0000', 'Sobrenome', 'Notas privadas', 'Segunda linha'].each { |s| refute_includes @saida.string, s }
  end

  def test_senha_e_contato_sao_copiados_da_versao_anterior
    montar
    det = @loja.onde('appStoreReviewDetails', 'v', versao_nova['id']).first['attributes']
    assert_equal '424242', det['demoAccountPassword']
    assert_equal 'contato@example.invalid', det['contactEmail']
  end

  def test_sem_de_onde_copiar_a_senha_nao_grava
    @loja.bd['appStoreReviewDetails'].clear
    rodar('textos')
    n = @loja.escritas.size
    assert_raises(AppStoreConnect::Erro) { rodar('revisao') }
    assert_equal n, @loja.escritas.size
  end

  def test_troca_de_fotos_respeita_o_limite_e_so_tira_antiga_com_nova_inteira
    antigas
    apagadas_cedo = []
    @loja.falhar = lambda do |metodo, caminho, *_|
      apagadas_cedo << caminho if metodo == 'DELETE' && fotos.none? { |f| f['attributes']['fileName'].start_with?('0') && f['attributes']['assetDeliveryState']['state'] == 'COMPLETE' }
      false
    end
    rodar('fotos')
    assert_empty apagadas_cedo
    assert_equal 6, fotos.size
  end

  def test_falha_no_meio_das_fotos_mantem_antigas_e_repetir_completa
    antigas
    envios = 0
    @loja.falhar = ->(metodo, *_) { metodo == 'PUT' && (envios += 1) == 3 }
    assert_raises(AppStoreConnect::Erro) { rodar('fotos') }
    assert_equal 6, fotos.count { |f| f['id'].start_with?('velha') }, 'nenhuma antiga saiu'
    @loja.falhar = nil
    rodar('fotos')
    assert_equal (1..6).map { |i| "0#{i}.png" }, fotos.map { |f| f['attributes']['fileName'] }
  end

  def test_falha_depois_de_tirar_parte_das_antigas_e_repetir_completa
    antigas
    envios = 0
    @loja.falhar = ->(metodo, *_) { metodo == 'PUT' && (envios += 1) == 6 }
    assert_raises(AppStoreConnect::Erro) { rodar('fotos') }
    assert_operator fotos.count { |f| f['attributes']['assetDeliveryState']['state'] == 'COMPLETE' }, :>=, 6
    @loja.falhar = nil
    rodar('fotos')
    assert_equal 6, fotos.size
  end

  def test_nao_envia_arquivo_para_endereco_fora_da_apple
    @loja.host_de_envio = 'apple.com.exemplo.invalid'
    rodar('textos')
    assert_raises(AppStoreConnect::Erro) { rodar('fotos') }
    assert_empty @loja.escritas.select { |m, *_| m == 'PUT' }
  end

  def test_enviar_exige_confirmacao_exata
    montar
    n = @loja.escritas.size
    ['', 'ENVIAR 1.4.0', 'enviar 1.4.0 20270101.1'].each do |texto|
      assert_raises(AppStoreConnect::Erro) { rodar('enviar', confirmacao: texto) }
    end
    assert_equal n, @loja.escritas.size
  end

  def test_enviar_para_se_algo_nao_bate
    montar
    casos = {
      'notas' => -> { @loja.onde('appStoreReviewDetails', 'v', versao_nova['id']).first['attributes']['notes'] = 'outra' },
      'foto' => -> { fotos.first['attributes']['sourceFileChecksum'] = 'x' },
      'idade' => -> { @loja.bd['ageRatingDeclarations']['idade-1']['attributes']['sharedLocation'] = false },
      'texto' => -> { @loja.bd['appStoreVersionLocalizations'].values.first['attributes']['whatsNew'] = 'x' },
      'build' => -> { versao_nova['rel'].delete('build') },
      'rotulo' => -> { @loja.bd['betaBuildLocalizations']['bbl-1']['attributes']['whatsNew'] = 'Frila-Beta · frila-dev' },
      'senha' => -> { @loja.onde('appStoreReviewDetails', 'v', versao_nova['id']).first['attributes']['demoAccountPassword'] = '' }
    }
    original = Marshal.dump(@loja.bd.transform_values(&:to_h))
    casos.each do |nome, estragar|
      Marshal.load(original).each { |tipo, itens| @loja.bd[tipo].replace(itens) }
      estragar.call
      n = @loja.escritas.size
      assert_raises(AppStoreConnect::Erro, nome) { rodar('enviar', confirmacao: 'ENVIAR 1.4.0 20270101.1') }
      assert_equal n, @loja.escritas.size, nome
    end
  end

  def test_falha_no_pedido_de_revisao_e_repetir_reaproveita_o_rascunho
    montar
    @loja.falhar = ->(metodo, caminho, corpo = nil) { metodo == 'PATCH' && caminho.include?('reviewSubmissions') }
    assert_raises(AppStoreConnect::Erro) { rodar('enviar', confirmacao: 'ENVIAR 1.4.0 20270101.1') }
    @loja.falhar = nil
    rodar('enviar', confirmacao: 'ENVIAR 1.4.0 20270101.1')
    assert_equal 1, @loja.bd['reviewSubmissions'].size
    assert_equal 1, @loja.bd['reviewSubmissionItems'].size
  end

  CONFIRMA = 'ENVIAR 1.4.0 20270101.1'.freeze

  def parar_no_ultimo_passo
    montar
    @loja.falhar = ->(metodo, caminho, _corpo = nil) { metodo == 'PATCH' && caminho.include?('reviewSubmissions') }
    assert_raises(AppStoreConnect::Erro) { rodar('enviar', confirmacao: CONFIRMA) }
    @loja.falhar = nil
    assert_equal 'READY_FOR_REVIEW', versao_nova['attributes']['appStoreState']
  end

  def test_retomada_para_com_outra_coisa_no_rascunho_ou_outro_build
    parar_no_ultimo_passo
    n = @loja.escritas.size
    assert_raises(AppStoreConnect::Erro) { rodar('enviar', confirmacao: CONFIRMA, numero: '20270101.2') }
    sub = @loja.bd['reviewSubmissions'].keys.first
    @loja.por('reviewSubmissionItems', 'intruso', {}, {'sub'=>sub, 'v'=>'v-ant'})
    erro = assert_raises(AppStoreConnect::Erro) { rodar('enviar', confirmacao: CONFIRMA) }
    assert_match(/rascunho/, erro.message)
    @loja.bd['reviewSubmissionItems'].clear
    assert_raises(AppStoreConnect::Erro) { rodar('enviar', confirmacao: CONFIRMA) }
    assert_equal n, @loja.escritas.size
  end

  def test_no_rascunho_as_outras_acoes_nao_escrevem_e_conferir_ainda_confere
    parar_no_ultimo_passo
    n = @loja.escritas.size
    %w[textos fotos revisao idade build].each { |a| assert_raises(AppStoreConnect::Erro, a) { rodar(a) } }
    rodar('conferir', aplicar: false)
    assert_includes @saida.string, 'Tudo bate com o pacote.'
    assert_equal n, @loja.escritas.size
  end

  def test_foto_antiga_de_outro_tamanho_impede_o_envio_e_o_plano_mostra
    montar
    loc = @loja.bd['appStoreVersionLocalizations'].keys.first
    @loja.por('appScreenshotSets', 'set-65', {'screenshotDisplayType'=>'APP_IPHONE_65'}, 'loc'=>loc)
    @loja.por('appScreenshots', 'velha-65', {'fileName'=>'antiga65.png', 'assetDeliveryState'=>{'state'=>'COMPLETE'}}, 'set'=>'set-65')
    rodar('fotos', aplicar: false)
    assert_includes @saida.string, 'APP_IPHONE_65: antiga65.png'
    n = @loja.escritas.size
    assert_raises(AppStoreConnect::Erro) { rodar('enviar', confirmacao: CONFIRMA) }
    assert_equal n, @loja.escritas.size
  end

  def test_anexo_antigo_que_nao_saiu_e_percebido_e_repetir_conserta
    rodar('textos')
    @loja.por('appStoreReviewDetails', 'det-novo', {'contactFirstName'=>'N', 'contactLastName'=>'S', 'contactPhone'=>'1', 'contactEmail'=>'c@example.invalid',
      'demoAccountPassword'=>'424242'}, 'v'=>versao_nova['id'])
    @loja.por('appStoreReviewAttachments', 'velho', {'fileName'=>'velho.pdf', 'sourceFileChecksum'=>'v', 'assetDeliveryState'=>{'state'=>'COMPLETE'}}, 'det'=>'det-novo')
    @loja.falhar = ->(metodo, caminho, _corpo = nil) { metodo == 'DELETE' && caminho.include?('Attachments') }
    assert_raises(AppStoreConnect::Erro) { rodar('revisao') }
    @loja.falhar = nil
    %w[build fotos idade].each { |a| rodar(a) }
    assert_equal 2, @loja.bd['appStoreReviewAttachments'].size
    assert_raises(AppStoreConnect::Erro) { rodar('enviar', confirmacao: CONFIRMA) }
    rodar('revisao')
    assert_equal ['anexo.pdf'], @loja.bd['appStoreReviewAttachments'].values.map { |a| a['attributes']['fileName'] }
    rodar('enviar', confirmacao: CONFIRMA)
  end

  def test_enviar_mostra_a_conferencia_de_gente_no_plano
    montar
    rodar('enviar', aplicar: false)
    assert_equal 3, @saida.string.scan('CONFIRA VOCÊ').size
  end

  def test_pacote_sem_anexo_ou_com_arquivo_faltando_e_recusado
    escrever_pacote('anexo'=>nil)
    assert_raises(AppStoreConnect::Erro) { AppStoreConnect::Pacote.new(@pasta, '1.4.0') }
    %w[anexo.pdf 03.png].each do |nome|
      escrever_pacote
      File.delete(File.join(@pasta, nome))
      assert_raises(AppStoreConnect::Erro, nome) { AppStoreConnect::Pacote.new(@pasta, '1.4.0') }
    end
  end

  def test_idade_exige_confirmacao_e_grava_as_respostas_da_versao
    rodar('textos')
    assert_raises(AppStoreConnect::Erro) { rodar('idade', alcool: false) }
    rodar('idade')
    a = @loja.bd['ageRatingDeclarations']['idade-1']['attributes']
    assert_equal [true, true, false, 'EIGHTEEN_PLUS'], a.values_at('messagingAndChat', 'sharedLocation', 'datingAndRelationships', 'ageRatingOverrideV2')
  end

  def test_versao_fora_de_edicao_nao_e_alterada
    montar
    versao_nova['attributes']['appStoreState'] = 'READY_FOR_SALE'
    n = @loja.escritas.size
    %w[textos fotos revisao idade build].each { |a| assert_raises(AppStoreConnect::Erro) { rodar(a) } }
    assert_equal n, @loja.escritas.size
  end

  def test_pacote_invalido_para_antes_de_tudo
    [{'versao'=>'1.3.0'}, {'notas'=>'x' * 4001}, {'fotos'=>['../a.png']}, {'subtitle'=>''}].each do |ruim|
      escrever_pacote(ruim)
      assert_raises(AppStoreConnect::Erro) { AppStoreConnect::Pacote.new(@pasta, '1.4.0') }
    end
  end
end
