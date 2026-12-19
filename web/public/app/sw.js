const name = "smartpark-static-v1";
self.addEventListener("activate", (e) => e.waitUntil(self.clients.claim()));
self.addEventListener("fetch", (e) => {
  const url = new URL(e.request.url);
  if (
    url.origin !== location.origin ||
    e.request.method !== "GET" ||
    !/^\/assets\/[\w.-]+\.(css|js)$/.test(url.pathname)
  )
    return;
  e.respondWith(
    caches.open(name).then(async (cache) => {
      const hit = await cache.match(e.request);
      if (hit) return hit;
      const r = await fetch(e.request);
      if (r.ok) await cache.put(e.request, r.clone());
      return r;
    }),
  );
});
