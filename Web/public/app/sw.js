// Service worker da web do Frila: mínimo e seguro (fase 4, itens 1.9, 1.10 e 6.1 de docs/paridade.md).
// - Guarda SÓ a página "sem conexão" e o texto neutro do push, iguais para todo mundo e sem dado pessoal.
// - Nunca guarda página, dado, sessão ou resposta da API: tudo vai à rede, como se não houvesse service worker.
// - Sem rede numa navegação dentro de /app, mostra a página guardada.
// O domínio é dividido com o site: só mexe nos caches com os prefixos abaixo.
const PREFIXOS = ["frila-casca-", "frila-aviso-"];
const CACHE = "frila-casca-v3";
const SEM_CONEXAO = "/app/sem-conexao";
const TEXTO_NEUTRO = "/app/avisos/texto-neutro";

self.addEventListener("install", (evento) => {
  evento.waitUntil(
    caches
      .open(CACHE)
      .then((cache) => cache.addAll([new Request(SEM_CONEXAO, { cache: "reload" }), new Request(TEXTO_NEUTRO, { cache: "reload" })]))
      .then(() => self.skipWaiting()),
  );
});

self.addEventListener("activate", (evento) => {
  evento.waitUntil(
    (async () => {
      const nomes = await caches.keys();
      const doFrila = (nome) => PREFIXOS.some((prefixo) => nome.startsWith(prefixo));
      await Promise.all(nomes.filter((nome) => doFrila(nome) && nome !== CACHE).map((nome) => caches.delete(nome)));
      // A navegação vai à rede enquanto o service worker acorda (não atrasa a página).
      await self.registration.navigationPreload?.enable();
      await self.clients.claim();
    })(),
  );
});

self.addEventListener("fetch", (evento) => {
  const pedido = evento.request;
  if (pedido.mode !== "navigate" || pedido.method !== "GET") return;
  evento.respondWith(
    (async () => {
      try {
        return (await evento.preloadResponse) ?? (await fetch(pedido));
      } catch {
        return (await caches.match(SEM_CONEXAO)) ?? Response.error();
      }
    })(),
  );
});

// Push (fase 4, item 6.1). Decisão do O2 (17/11): na web v1, toda notificação mostra SÓ o texto neutro guardado na
// instalação. O título e o corpo que chegam no push nunca são lidos: o conteúdo aparece ao abrir o Frila, com a sessão
// (RN15). Do push, só o tipo e os ids escolhem a página que o toque abre. Quem escolhe é /app/aviso, que exige sessão: o
// push não diz se quem recebe é casa ou profissional, e aqui não há como saber.
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const TIPO = /^[a-z0-9_]{1,40}$/;
const IDS_DO_AVISO = ["vaga_id", "turno_id", "posicao_id", "chamada_id"];

function destinoDoAviso(dados) {
  if (typeof dados.tipo !== "string" || !TIPO.test(dados.tipo)) return "/app/";
  const ids = IDS_DO_AVISO.filter((chave) => typeof dados[chave] === "string" && UUID.test(dados[chave])).map((chave) => `&${chave}=${dados[chave]}`);
  return `/app/aviso?tipo=${dados.tipo}${ids.join("")}`;
}

/**
 * A marca que junta avisos: um novo com a mesma marca esconde o anterior. Só os de vaga nova se juntam pelo tipo. Os outros
 * são um por item; sem saber o item, cada chegada tem a sua, porque esconder um é pior que mostrar dois.
 */
function assuntoDoAviso(dados) {
  const tipo = typeof dados.tipo === "string" && TIPO.test(dados.tipo) ? dados.tipo : null;
  if (tipo === "vaga" || tipo === "vagas_agrupadas") return tipo;
  const item = [dados.turno_id, dados.chamada_id, dados.posicao_id].find((id) => typeof id === "string" && UUID.test(id));
  return tipo && item ? `${tipo}:${item}` : crypto.randomUUID();
}

async function textoNeutro() {
  try {
    const resposta = await caches.match(TEXTO_NEUTRO);
    const texto = resposta ? await resposta.json() : null;
    if (typeof texto?.titulo === "string" && typeof texto?.corpo === "string") return texto;
  } catch {
    // Sem o texto guardado, vale só o nome do Frila.
  }
  return { titulo: "Frila", corpo: "" };
}

self.addEventListener("push", (evento) => {
  evento.waitUntil(
    (async () => {
      let dados;
      try {
        dados = (evento.data ? evento.data.json() : {}).data ?? {};
      } catch {
        dados = {};
      }
      const neutro = await textoNeutro();
      // Toda chegada mostra uma notificação (o iPhone corta o push de quem não mostra).
      await self.registration.showNotification(neutro.titulo, {
        body: neutro.corpo,
        icon: "/app/icone-192.png",
        lang: "pt-BR",
        data: { destino: destinoDoAviso(dados) },
        // `renotify`: juntar não é calar; a chegada continua avisando.
        tag: assuntoDoAviso(dados),
        renotify: true,
      });
    })(),
  );
});

self.addEventListener("notificationclick", (evento) => {
  evento.notification.close();
  const destino = evento.notification.data?.destino ?? "/app/";
  evento.waitUntil(
    (async () => {
      const abertas = await self.clients.matchAll({ type: "window", includeUncontrolled: true });
      const doFrila = abertas.find((cliente) => new URL(cliente.url).pathname.startsWith("/app"));
      if (doFrila && "navigate" in doFrila) {
        await doFrila.focus();
        return doFrila.navigate(destino);
      }
      return self.clients.openWindow(destino);
    })(),
  );
});
