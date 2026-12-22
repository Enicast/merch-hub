"use strict";
// The server derives the version from the full bundle. Never store API responses here.
const prefix = "merch-hub-owner-";
const version = prefix + "__ASSET_VERSION__";
const expected = __CHECKSUMS__;
const files = Object.keys(expected).map(name=>new URL(name||"./",self.registration.scope).href);

async function checked(url) {
    const response=await fetch(url,{cache:"reload",credentials:"omit",redirect:"error"});
    if(!response.ok)throw Error("Missing file");
    const digest=await crypto.subtle.digest("SHA-256",await response.clone().arrayBuffer());
    const hex=Array.from(new Uint8Array(digest),n=>n.toString(16).padStart(2,"0")).join("");
    if(hex!==expected[url.slice(self.registration.scope.length)])throw Error("Bundle changed during download");
    return response;
}
self.addEventListener("install",event=>{
    event.waitUntil((async()=>{
        // A deployment may happen between requests. Never activate a mixed shell.
        const responses=await Promise.all(files.map(checked));
        const cache=await caches.open(version);
        await Promise.all(files.map((file,i)=>cache.put(file,responses[i])));
    })());
});
// No skipWaiting. Active windows keep their complete version until all are closed.
// IndexedDB is separate from shell caches and is never reset on activation.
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
    if (url.search && url.href.split("?")[0] !== files[0]) return;
    url.search = "";
    url.hash = "";
    if (!files.includes(url.href)) return;
    event.respondWith((async () => {
        const cache = await caches.open(version);
        const hit = await cache.match(url.href);
        if (hit) return hit;
        const response = await checked(url.href);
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
