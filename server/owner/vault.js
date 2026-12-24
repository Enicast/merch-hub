"use strict";
// One durable commit covers the basket, receipts, stock and outbound requests.
// Pictures are in a second store so recording a sale never rewrites the photos.
const Vault = (() => {
    const {requireValue:check}=Desk;
    // Each tab is pinned to one account for its entire lifetime, including requests in flight.
    const slot=localStorage.getItem("mh-active")||"main";
    const dbName="merch-hub-owner"+(slot==="main"?"":"-"+slot);
    const accounts=()=>Object.fromEntries(["main",...Object.keys(localStorage)
        .filter(k=>/^mh-user-[a-f0-9]{32}$/.test(k)).map(k=>k.slice(8))].map(k=>[k,localStorage.getItem("mh-user-"+k)||"Локальный магазин"]));
    function describe(){
        try{localStorage.setItem("mh-user-"+slot,data.bound||data.name||"Локальный магазин");}catch{}
    }
    async function switchTo(key){
        await serial;
        check(!key||Object.hasOwn(accounts(),key),"Аккаунт не найден");
        key=key||Desk.id();
        localStorage.setItem("mh-active",key);
        location.reload();
    }
    let data,photos={},serial=Promise.resolve(),stale=false;
    const channel=typeof BroadcastChannel==="function"?new BroadcastChannel(dbName):null;
    function open() {
        return new Promise((resolve,reject)=>{
            const r=indexedDB.open(dbName,1);
            r.onupgradeneeded=()=>{
                r.result.createObjectStore("ledger");
                r.result.createObjectStore("photos");
            };
            r.onerror=r.onblocked=()=>reject(Error("Закройте другие окна и разрешите хранение данных сайта"));
            r.onsuccess=()=>resolve(r.result);
        });
    }
    function initial() {
        return {schema:1,rev:0,name:"Мой магазин",store:Book.blank(),theme:"auto",profile:"",dirty:false,autoBackup:true,exchange:Exchange.initial()};
    }
    function tx(db,mode) {
        try{return db.transaction(["ledger","photos"],mode,{durability:"strict"});}
        catch{return db.transaction(["ledger","photos"],mode);}
    }
    async function read() {
        const db=await open();
        try {
            await new Promise((resolve,reject)=>{
                const t=tx(db,"readonly"),head=t.objectStore("ledger").get("current"),files=t.objectStore("photos");
                const keys=files.getAllKeys(),values=files.getAll();
                t.onabort=()=>reject(Error("Хранилище недоступно"));
                t.oncomplete=()=>{
                    if(head.result&&head.result.schema!==1)return reject(Error("Обновите приложение для чтения магазина"));
                    data=head.result||initial();
                    // An unchecked first sign-in used to store backup preferences but
                    // no exchange object. Preserve that choice, including after logout.
                    if(!data.exchange){
                        const localOnly=!!data.bound&&(data.autoBackup!==undefined||data.auto!==undefined);
                        data.exchange=Exchange.initial(!localOnly);
                    }else data.exchange.enabled??=true;
                    if(data.autoBackup===undefined){
                        // Legacy auto=false was also written on sign-in before the
                        // first backup. A saved base distinguishes a later opt-out.
                        data.autoBackup=data.auto===true||(!data.bound&&!data.auth)||
                            (data.exchange.enabled&&(data.auto===undefined||(data.base==null&&!data.backed)));
                        delete data.auto;
                    }
                    photos=Object.fromEntries(keys.result.map((key,i)=>[key,values.result[i]]));
                    resolve();
                };
            });
        } finally {db.close();}
        describe();
        if(channel) channel.onmessage=e=>{
            if(e.data>data.rev) {
                stale=true;
                window.dispatchEvent(new Event("stale-shop"));
            }
        };
    }
    function change(fn,{mark=true,images={},replace=false}={}) {
        const job=serial.then(async()=>{
            check(!stale,"Магазин изменился в другом окне. Откройте приложение заново");
            const next=JSON.parse(JSON.stringify(data));
            const result=fn(next,next.store);
            if(result===false)return false;
            if(mark){if(next.exchange)next.exchange.dirty=true;next.dirty=true;next.modified=Date.now();}
            next.rev++;
            const db=await open();
            try {
                await new Promise((resolve,reject)=>{
                    const t=tx(db,"readwrite"),ledger=t.objectStore("ledger"),r=ledger.get("current");
                    t.onabort=()=>reject(Error(stale?"Данные изменились. Откройте приложение заново":
                        "Запись не сохранена. Проверьте свободное место и сделайте копию"));
                    t.oncomplete=resolve;
                    r.onsuccess=()=>{
                        if((r.result?.rev||0)!==data.rev) {stale=true;t.abort();return;}
                        const files=t.objectStore("photos");
                        if(replace)files.clear();
                        for(const [key,value] of Object.entries(images)) value?files.put(value,key):files.delete(key);
                        ledger.put(next,"current");
                    };
                });
            } finally {db.close();}
            if(replace)photos={};
            for(const [key,value] of Object.entries(images)) value?photos[key]=value:delete photos[key];
            data=next;describe();
            channel?.postMessage(next.rev);
            return true;
        });
        serial=job.catch(()=>{});
        return job;
    }
    const outstanding=s=>s.markets.some(m=>m.teamId||m.webTeam||m.cart?.lines?.length||m.parked?.length)
        ||s.cart?.lines?.length||s.parked?.length;
    // Do not export server sessions, codes, chat, profile, or QR recipient.
    function snapshot(local=false) {
        const store=JSON.parse(JSON.stringify(data.store));
        if(local)store.webImages=photos;
        return {format:1,name:data.name,store};
    }
    function validate(input) {
        check(input&&input.format===1&&typeof input.name==="string"&&input.name.length<=64&&input.store,"Нужна копия Мерч-хаба");
        const s=JSON.parse(JSON.stringify(input.store),(k,v)=>{
            check(!["__proto__","prototype","constructor","token","sessions","devices","accounts","codes","members","profile","recipient"].includes(k),
                "Недопустимое поле в копии");
            return v;
        });
        const images=s.webImages||{};
        delete s.webImages;
        const key=k=>typeof k==="string"&&/^[\w:.-]{1,160}$/.test(k)&&!Object.hasOwn(Object.prototype,k);
        for(const [k,v] of Object.entries(images))check(key(k)&&typeof v==="string"&&/^data:image\/jpeg;base64,[a-zA-Z0-9+/=]+$/.test(v),"Фото повреждено");
        for (const k of Book.sections) {
            if(!["products","markets","shelves"].includes(k))s[k]??=[];
            check(Array.isArray(s[k])&&s[k].every(x=>x&&key(x.id))&&new Set(s[k].map(x=>x.id)).size===s[k].length,"Проверьте раздел "+k);
        }
        function array(value) {check(value==null||Array.isArray(value)&&value.every(r=>r&&typeof r==="object"),"Повреждён список записей");}
        function carts(ctx) {
            array(ctx.parked);
            if(ctx.cart)check(key(ctx.cart.id)&&Array.isArray(ctx.cart.lines),"Ошибка корзины");
            for(const lines of [ctx.cart?.lines||[],...(ctx.parked||[]).map(r=>r.cart)]) {
                check(Array.isArray(lines),"Ошибка отложенного чека");
                for(const r of lines) {
                    check(key(r.id)&&Number.isSafeInteger(r.quantity)&&Number.isSafeInteger(r.priceKop),"Ошибка в чеке");
                    Book.get(s.products,r.id);
                }
            }
        }
        carts(s);
        for(const p of s.products) {
            Book.number(p.stock,2147483647);Book.money(p.price);Book.money(p.cost);
            check(typeof p.name==="string"&&(!p.tagIds||Array.isArray(p.tagIds)),"Ошибка в каталоге");
        }
        for(const t of s.supplies)check(Array.isArray(t.lines)&&t.lines.every(r=>key(r.id)&&Number.isSafeInteger(r.quantity)),"Ошибка в поставке");
        for(const r of s.receipts)check(Array.isArray(r.lines)&&Number.isSafeInteger(r.totalKop),"Ошибка в чеке");
        for(const h of s.shelves) {
            for(const k of ["balances","payments","movements"])array(h[k]);
            for(const b of h.balances||[]) {
                Book.number(b.quantity,2147483647);
                if(b.quantity)Book.get(s.products,b.id);
            }
            for(const p of h.payments||[])Book.money(p.amount);
            if(!Array.isArray(h.mapping))delete h.mapping;
        }
        for(const m of s.markets) {
            check(typeof m.name==="string"&&typeof m.date==="string","У маркета нет названия или даты");
            for(const k of ["goods","deals","sketches","expenses","notes"])array(m[k]);
            if(m.pins)check(Array.isArray(m.pins),"Ошибка закреплённых товаров");
            carts(m);
            if(m.webTeam) {
                check(Number.isSafeInteger(m.teamSeq)&&m.teamSeq>=0&&Array.isArray(m.webTeam.pending),"Ошибка очереди");
                for(const t of m.webTeam.pending) {
                    check(key(t.request)&&Number.isSafeInteger(t.time),"Повреждена очередь");
                    if(!t.kind)Book.get(s.receipts,"team:"+m.teamId+":"+t.request);
                }
            }
            for(const deal of m.deals||[])check(Array.isArray(deal.ids)&&deal.ids.every(key)&&deal.units>=2,"Ошибка акции");
            if(m.teamId||m.webTeam)check(Book.live(m)&&/^[a-f0-9]{32}$/.test(m.teamId)&&m.webTeam?.login&&
                Array.isArray(m.webTeam.pending),"Завершите общую смену Android перед переносом магазина");
            for(const r of m.goods||[]) {
                check(key(r.id)&&Number.isSafeInteger(r.quantity),"Ошибка в списке маркета");
                if(Book.reserved(m))Book.get(s.products,r.id);
            }
            if(Book.live(m)||Book.closed(m))Book.report(s,m);
        }
        return {store:s,name:input.name,images};
    }
    function restore(copy,base,options={}) {
        return change(d=>{
            check(!outstanding(d.store),"Есть открытая смена или чек. Сначала завершите работу");
            for(const m of copy.store.markets) if(m.webTeam)check(d.auth?.login===m.webTeam.login,
                "Для восстановления общей кассы войдите в аккаунт автора");
            // A restored copy has no common cursor with the previous local store.
            // Rejoin as an independent device, keeping the account's selected shop.
            d.backupShop=d.auth?.shop||d.exchange?.shop||d.backupShop;
            d.exchange=Exchange.initial(options.sync??d.exchange?.enabled??true);
            d.autoBackup=options.autoBackup??d.autoBackup??true;
            delete d.autoRevision;
            d.name=copy.name;d.store=copy.store;
            d.dirty=base==null;d.base=base??null;
            d.transfer=null;d.backed=0;
            for(const m of d.store.markets)if(m.webTeam)m.webTeam.recipientDirty=true;
        },{images:copy.images,replace:true,mark:false});
    }
    async function compress(file,limit=800,budget=360000) {
        check(file.size<=35*1024*1024,"Выберите фото до 35 МБ");
        const img=new Image(),url=URL.createObjectURL(file);
        try {
            img.src=url;
            await img.decode();
            const c=document.createElement("canvas");
            for(let size=limit;size>=48;size=Math.floor(size*.75)) {
                const f=Math.min(1,size/Math.max(img.naturalWidth,img.naturalHeight));
                c.width=Math.max(1,Math.round(img.naturalWidth*f));
                c.height=Math.max(1,Math.round(img.naturalHeight*f));
                const ctx=c.getContext("2d");
                ctx.fillStyle="#fff";ctx.fillRect(0,0,c.width,c.height);
                ctx.drawImage(img,0,0,c.width,c.height);
                const jpeg=c.toDataURL("image/jpeg",.8);
                if(jpeg.startsWith("data:image/jpeg;base64,")&&jpeg.length<budget)return jpeg;
            }
            throw Error("Слишком большое фото");
        } finally { URL.revokeObjectURL(url); }
    }
    return {read,change,initial,accounts,switchTo,slot,snapshot,validate,restore,compress,outstanding,
        get data(){return data;},photo:key=>photos[key]};
})();
