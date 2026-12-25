// Service worker da web do Frila: mínimo e seguro (fase 4, itens 1.9, 1.10 e 6.1 de docs/paridade.md).
// - Guarda SÓ a página "sem conexão" e o texto neutro do push, iguais para todo mundo e sem dado pessoal.
// - Nunca guarda página, dado, sessão ou resposta da API: tudo vai à rede, como se não houvesse service worker.
// - Sem rede numa navegação dentro de /app, mostra a página guardada.
// O domínio é dividido com o site: só mexe nos caches com os prefixos abaixo.
const PREFIXOS = ["frila-casca-", "frila-aviso-"];
const CACHE = "frila-casca-v2";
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

const BANCO_AVISOS = "frila-avisos";
const LOJA_AVISOS = "estado";
const CHAVE_AVISOS = "atual";

function lerEstadoLocalDosAvisos() {
  const idb = self.indexedDB ?? null;
  if (!idb) return Promise.resolve(null);
  return new Promise((resolver) => {
    try {
      const pedido = idb.open(BANCO_AVISOS, 1);
      pedido.onupgradeneeded = () => {
        const banco = pedido.result;
        if (!banco.objectStoreNames.contains(LOJA_AVISOS)) banco.createObjectStore(LOJA_AVISOS);
      };
      pedido.onerror = () => resolver({ ligado: false, geracao: 0 });
      pedido.onsuccess = () => {
        const banco = pedido.result;
        try {
          const req = banco.transaction(LOJA_AVISOS, "readonly").objectStore(LOJA_AVISOS).get(CHAVE_AVISOS);
          req.onsuccess = () => {
            banco.close();
            resolver(req.result ?? { ligado: false, geracao: 0 });
          };
          req.onerror = () => {
            banco.close();
            resolver({ ligado: false, geracao: 0 });
          };
        } catch {
          banco.close();
          resolver({ ligado: false, geracao: 0 });
        }
      };
    } catch {
      resolver({ ligado: false, geracao: 0 });
    }
  });
}

function gravarEstadoLocalDosAvisos(estado) {
  const idb = self.indexedDB ?? null;
  if (!idb) return Promise.resolve();
  return new Promise((resolver) => {
    try {
      const pedido = idb.open(BANCO_AVISOS, 1);
      pedido.onupgradeneeded = () => {
        const banco = pedido.result;
        if (!banco.objectStoreNames.contains(LOJA_AVISOS)) banco.createObjectStore(LOJA_AVISOS);
      };
      pedido.onerror = () => resolver();
      pedido.onsuccess = () => {
        const banco = pedido.result;
        try {
          const tx = banco.transaction(LOJA_AVISOS, "readwrite");
          tx.objectStore(LOJA_AVISOS).put(estado, CHAVE_AVISOS);
          tx.oncomplete = () => {
            banco.close();
            resolver();
          };
          tx.onerror = () => {
            banco.close();
            resolver();
          };
        } catch {
          banco.close();
          resolver();
        }
      };
    } catch {
      resolver();
    }
  });
}

function comTravaSw(fn) {
  if (self.navigator?.locks?.request) return self.navigator.locks.request(BANCO_AVISOS, fn);
  return fn();
}

self.addEventListener("message", (evento) => {
  if (evento.origin && self.location?.origin && evento.origin !== self.location.origin) return;
  const dados = evento.data;
  if (!dados || (dados.tipo !== "frila-avisos" && !dados.trocar && !dados.avisosLegado)) return;
  const trocar = dados.trocar ?? dados.trocarConta;
  const migrar = dados.avisosLegado ?? dados.migrarLegado;
  evento.waitUntil(
    (async () => {
      if (dados.soltar || trocar) {
        const alvo = trocar || dados.soltar;
        const geracao = await comTravaSw(async () => {
          const atual = await lerEstadoLocalDosAvisos();
          if (!atual) return null;
          if (!trocar && atual.marca && atual.marca !== alvo) return null;
          const proximo = {
            ligado: false,
            geracao: (atual.geracao || 0) + 1,
            marca: null,
            pendencia: "desligar",
            remocaoPendente: null,
          };
          await gravarEstadoLocalDosAvisos(proximo);
          return proximo.geracao;
        });
        if (geracao === null) return;
        if (trocar) {
          fetch("/app/avisos", {
            method: "POST",
            headers: { "content-type": "application/x-www-form-urlencoded" },
            body: `intencao=soltar_conta&marca=${encodeURIComponent(trocar)}`,
          }).catch(() => {});
        }
        try {
          const abertas = (await self.registration.getNotifications?.()) ?? [];
          for (const aviso of abertas) aviso.close();
          const sub = await self.registration.pushManager?.getSubscription?.();
          if (sub && !(await sub.unsubscribe())) return;
          if ((await self.registration.pushManager?.getSubscription?.()) !== null) return;
          await comTravaSw(async () => {
            const atual = await lerEstadoLocalDosAvisos();
            if (atual && atual.geracao === geracao && atual.pendencia === "desligar") {
              await gravarEstadoLocalDosAvisos({ ...atual, ligado: false, pendencia: null });
            }
          });
        } catch {
          // Fica pendencia="desligar" para retomar na tela /avisos.
        }
        return;
      }
      if (migrar && self.Notification?.permission === "granted") {
        const sub = await self.registration.pushManager?.getSubscription?.();
        if (!sub) return;
        await comTravaSw(async () => {
          const idb = self.indexedDB ?? null;
          if (!idb) return;
          const jaTem = await new Promise((resolver) => {
            const pedido = idb.open(BANCO_AVISOS, 1);
            pedido.onupgradeneeded = () => {
              const banco = pedido.result;
              if (!banco.objectStoreNames.contains(LOJA_AVISOS)) banco.createObjectStore(LOJA_AVISOS);
            };
            pedido.onerror = () => resolver(true);
            pedido.onsuccess = () => {
              const banco = pedido.result;
              const req = banco.transaction(LOJA_AVISOS, "readonly").objectStore(LOJA_AVISOS).get(CHAVE_AVISOS);
              req.onsuccess = () => {
                banco.close();
                resolver(req.result != null);
              };
              req.onerror = () => {
                banco.close();
                resolver(true);
              };
            };
          });
          if (!jaTem) {
            await gravarEstadoLocalDosAvisos({
              ligado: true,
              geracao: 1,
              marca: null,
              pendencia: null,
              remocaoPendente: null,
              legadoInicializado: true,
            });
          }
        });
      }
    })(),
  );
});

self.addEventListener("push", (evento) => {
  evento.waitUntil(
    (async () => {
      const estadoLocal = await lerEstadoLocalDosAvisos();
      if (estadoLocal !== null && (estadoLocal.ligado !== true || typeof estadoLocal.geracao !== "number" || estadoLocal.geracao <= 0)) {
        return;
      }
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
