"use strict";

const Ledger = (() => {
    const base = new URL("../", location.href);
    const channel = typeof BroadcastChannel==="function" ? new BroadcastChannel("merch.helper.change") : null;
    let data=null, photos={}, work=Promise.resolve();
    function open() {
        return new Promise((resolve,reject) => {
            const req=indexedDB.open("merch-hub-helper",1);
            req.onupgradeneeded=()=>req.result.createObjectStore("journal");
            req.onsuccess=()=>resolve(req.result);
            req.onblocked=req.onerror=()=>reject(new Error("Хранилище недоступно. Закройте другие вкладки кассы."));
        });
    }
    function serial(fn) {
        const job=work.then(fn);
        work=job.catch(()=>{});
        return job;
    }
    function read() {
        return serial(async () => {
            const db=await open();
            try {
                await new Promise((resolve,reject)=>{
                    const tx=db.transaction("journal","readonly"), store=tx.objectStore("journal");
                    const meta=store.get("session"), images=store.get("photos");
                    tx.oncomplete=()=>{
                        data=meta.result||null;
                        photos=images.result||{};
                        resolve();
                    };
                    tx.onabort=()=>reject(new Error("Не удалось открыть данные смены"));
                });
            } finally {db.close();}
        });
    }
    // Read, validate the revision, edit a private copy and persist as one transaction.
    // In particular a receipt cannot leave the cart without also entering the outbox.
    function write(edit,images) {
        return serial(async ()=>{
            const db=await open();
            let conflict=false;
            try {
                await new Promise((resolve,reject)=>{
                    let tx;
                    try {tx=db.transaction("journal","readwrite",{durability:"strict"});}
                    catch {tx=db.transaction("journal","readwrite");}
                    const store=tx.objectStore("journal"), req=store.get("session");
                    let next,problem;
                    req.onsuccess=()=>{
                        try {
                            const prev=req.result||null;
                            if (prev?.rev!==data?.rev) {
                                conflict=true;
                                throw new Error("Смена изменена в другой вкладке. Проверьте чек.");
                            }
                            const result=edit(prev);
                            next=result===undefined ? prev : result;
                            if (!next) store.clear();
                            else {
                                next.rev=Desk.id();
                                store.put(next,"session");
                                if (images!==undefined) store.put(images,"photos");
                            }
                        } catch (e) {problem=e;tx.abort();}
                    };
                    tx.oncomplete=()=>{
                        data=next;
                        if (!next) photos={};
                        else if (images!==undefined) photos=images;
                        channel?.postMessage("updated");
                        resolve();
                    };
                    tx.onabort=()=>reject(problem||new Error("Не удалось сохранить данные. Проверьте свободное место."));
                });
            } finally {
                db.close();
                if (conflict) channel?.dispatchEvent(new MessageEvent("message"));
            }
        });
    }
    async function request(path,body,session=data) {
        const abort=new AbortController();
        const timer=setTimeout(()=>abort.abort(),path==="photos"?25000:9000);
        const headers={"Accept":"application/json"};
        if (body) headers["Content-Type"]="application/json";
        if (session) headers.Authorization="Bearer "+session.token;
        try {
            const res=await fetch(new URL(session ? "teams/"+session.room+"/"+path : path,base),{
                method:body?"POST":"GET", headers, body:body ? JSON.stringify(body):undefined,
                cache:"no-store", credentials:"omit", redirect:"error", signal:abort.signal
            });
            if (!res.ok) {
                let reason="";
                try {reason=(await res.json()).error;} catch {}
                const err=new Error(reason||"Ошибка сервера");
                err.status=res.status;
                throw err;
            }
            return await res.json();
        } finally { clearTimeout(timer); }
    }
    async function install() {
        if (!navigator.serviceWorker || !window.indexedDB) throw new Error("Откройте ссылку в обычной вкладке Safari.");
        const sw=navigator.serviceWorker, scope=new URL("./",location.href).href;
        let reg=await sw.getRegistration(scope);
        if (!reg?.active || reg.scope!==scope) {
            reg=await sw.register("./sw.js",{scope:"./",updateViaCache:"none"});
            await sw.ready;
        } else if (navigator.onLine) reg.update().catch(()=>{});
        const worker=reg.active;
        return new Promise((resolve,reject)=>{
            const ch=new MessageChannel();
            ch.port1.onmessage=e=>e.data ? resolve() : reject(new Error("Файлы кассы загружены не полностью"));
            worker.postMessage("check",[ch.port2]);
        });
    }
    return {get data(){return data;},get photos(){return photos;},base,read,write,request,install,channel};
})();
