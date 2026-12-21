"use strict";
// The server derives the version from the full bundle. Never store API responses here.
const prefix = "merch-hub-helper-";
const version = prefix + "__ASSET_VERSION__";
const files = ["./", "icon.png", "manifest.webmanifest", "style.css", "qr.js", "desk.js", "store.js", "app.js"]
    .map(path => new URL(path, self.registration.scope).href);

self.addEventListener("install", event => {
    event.waitUntil(caches.open(version).then(cache =>
        cache.addAll(files.map(url => new Request(url, {cache:"reload", credentials:"omit"})))));
});
self.addEventListener("activate", event => {
    event.waitUntil((async () => {
        for (const key of await caches.keys()) {
            if (key.startsWith(prefix) && key !== version) await caches.delete(key);
        }
        await self.clients.claim();
    })());
});
self.addEventListener("fetch", event => {
    if (event.request.method !== "GET") return;
    const url = new URL(event.request.url);
    url.search = "";
    url.hash = "";
    if (!files.includes(url.href)) return;
    event.respondWith((async () => {
        const cache = await caches.open(version);
        const hit = await cache.match(url.href);
        if (hit) return hit;
        const response = await fetch(url.href, {credentials:"omit"});
        if (response.ok && !response.redirected) await cache.put(url.href, response.clone());
        return response;
    })());
});
self.addEventListener("message", event => {
    if (event.data !== "check" || !event.ports[0]) return;
    event.waitUntil(caches.open(version).then(async cache => {
        const complete = (await Promise.all(files.map(file => cache.match(file)))).every(Boolean);
        event.ports[0].postMessage(complete);
    }));
});
