"use strict";
const Network = (() => {
    const base=new URL("../",location.href), rooms=new Map(),jobs=new Map();
    const errors={account_suspended:"Доступ к аккаунту ограничен. Обратитесь в поддержку.",changed_choice:"Запись уже изменилась. Снова откройте сверку",invalid_sync:"Нужно проверить данные магазина",outdated_replica:"Обмен приостановлен. Проверьте копию на устройстве",invalid_login:"Проверьте логин",invalid_code:"Проверьте одноразовый код и логин",login_required:"Войдите заново",
        login_taken:"Логин занят",invalid_recovery:"Проверьте резервный код",stale_revision:"Версия на сервере изменилась. Обновите список копий",
        helpers_active:"Попросите помощников отправить чеки и завершить смены",ended:"Общая смена закрыта",
        too_large:"Копия больше 8 МБ. Сохраните файл",invalid_market:"Проверьте состав маркета",invalid_image:"Проверьте фотографии",
        not_found:"Маркет недоступен этому аккаунту",invalid_text:"Проверьте заполненные поля",rate_limit:"Повторите позже"};
    async function api(path,body,method=body?"POST":"GET",token=Vault.data.auth?.token) {
        const c=new AbortController(),timer=setTimeout(()=>c.abort(),18000);
        const headers={"Content-Type":"application/json"};
        if(token)headers.Authorization="Bearer "+token;
        try {
            const res=await fetch(new URL(path,base),{method,headers,cache:"no-store",redirect:"error",credentials:"omit",
                body:body?JSON.stringify(body):undefined,signal:c.signal});
            const data=await res.json();
            if(!res.ok) throw Object.assign(Error(errors[data.error]||"Сервер отклонил запрос · "+res.status),{code:data.error||"error"});
            return data;
        }catch(e){if(e.code&&typeof e.code==="string")throw e;throw Error("Нет связи с сервером");}
        finally{clearTimeout(timer);}
    }
    const route=(room,action)=>"teams/"+room+"/"+action;
    const team=(m,action,body)=>{
        Desk.requireValue(m.webTeam?.login===Vault.data.auth?.login&&/^[a-f0-9]{32}$/.test(m.teamId),"Войдите в аккаунт автора");
        return api(route(m.teamId,action),body);
    };
    async function pictures(items) {
        const photos={};let bytes=0;
        for(const row of items) {
            const src=Vault.photo(row.id);
            if(!src) continue;
            try {
                const image=await Vault.compress(await (await fetchPhoto(src)).blob(),200,23900);
                const jpeg=image.split(",")[1];
                if((bytes+=jpeg.length+120)>5900000)break;
                photos[row.id]=jpeg;
            }catch{/* Photos are optional. Never delay sending a receipt for a broken photo. */}
        }
        return photos;
    }
    function fetchPhoto(src) {
        const raw=atob(src.split(",")[1]);
        return new Response(Uint8Array.from(raw,c=>c.charCodeAt(0)),{headers:{"Content-Type":"image/jpeg"}});
    }
    const find=key=>Book.get(Vault.data.store.markets,key);
    async function open(key) {
        const login=Vault.data.auth?.login;
        Desk.requireValue(login,"Войдите в аккаунт, чтобы пригласить помощника");
        // No local team is created if authentication/connectivity already failed.
        await api("me");
        await Vault.change((d,s)=>{
            const m=Book.get(s.markets,key);
            Desk.requireValue(Book.live(m)&&!m.teamId&&!m.cart?.lines.length,"Закончите текущий чек");
            Desk.requireValue(m.goods.length<=1000&&!m.goods.some(g=>g.quantity>1000000),"Для общей смены доступно до 1000 позиций");
            m.teamId=Desk.id();m.teamSeq=0;
            // Keep the original open payload stable across timeout/retry and later offline sales.
            m.webTeam={login,pending:[],opening:Book.items(s,m)};
        });
        return sync(key);
    }
    async function run(key) {
        const room=find(key).teamId;
        const current=()=>{
            const m=find(key);
            Desk.requireValue(m.teamId===room&&m.webTeam,"Смена изменилась");
            return m;
        };
        function patch(fn) {
            return Vault.change((d,s)=>{
                const m=Book.get(s.markets,key);
                Desk.requireValue(m.teamId===room,"Смена изменилась");
                return fn(m,s);
            });
        }
        let m=current(),w=m.webTeam;
        if(w.opening) {
            await team(m,"open",{version:2,name:m.name,items:w.opening,deals:m.deals||[],photos:await pictures(w.opening),
                ...(Vault.data.transfer?{transfer:Vault.data.transfer}:{})});
            await patch(m=>{delete m.webTeam.opening;});
        }
        let state=await pull();
        if(!state.ended) {
            m=current();w=m.webTeam;
            if(w.stockDirty) {
                const additions=m.goods.filter(g=>g.added).map(g=>({id:g.id,name:g.name,priceKop:g.priceKop,quantity:g.added}));
                await team(m,"restock",{items:additions,photos:await pictures(additions)});
                await patch(m=>{m.webTeam.stockDirty=m.goods.some(g=>g.added&&Book.find(additions,g.id)?.quantity!==g.added);});
            }
            m=current();w=m.webTeam;
            if(w.recipientDirty) {
                const info=Vault.data.transfer;
                await team(m,"recipient",info?{transfer:info}:{});
                await patch(m=>{if(JSON.stringify(info)===JSON.stringify(Vault.data.transfer))delete m.webTeam.recipientDirty;});
            }
            if(w.boardDirty) {
                const board=Book.board(m);
                await team(m,"board",{board});
                await patch(m=>{if(JSON.stringify(board)===JSON.stringify(Book.board(m)))delete m.webTeam.boardDirty;});
            }
        }
        // Keep the prefix in IndexedDB until the authoritative sequence includes its IDs.
        // Pull first on recovery in case a write succeeded but the response was lost.
        async function pull() {
            let state;
            do {
                const cursor=current().teamSeq;
                state=await team(current(),"state/"+cursor);
                if(state.sales.length||state.board?.some(x=>x.status==="delivered"&&!Book.find(current().sketches,x.id)?.delivered))
                    await patch((m,s)=>Book.merge(s,m,state));
                if(state.last>current().teamSeq&&!state.sales.length)throw Error("Обновите данные смены");
            }while(state.last>current().teamSeq);
            rooms.set(room,{...state,lastSync:Date.now()});
            return state;
        }
        if(!state.ended&&!current().webTeam.stockDirty) {
            const pending=current().webTeam.pending.slice(0,40);
            for(const r of pending)await team(current(),r.kind?"demand":"sale",r);
            if(pending.length)state=await pull();
        }
        if(current().webTeam.ending&&!state.ended) {
            Desk.requireValue(!current().webTeam.pending.length,"Ещё есть неотправленные чеки");
            if(state.helpers.length) {
                await patch(m=>{delete m.webTeam.ending;});
                throw Error(errors.helpers_active);
            }
            await team(current(),"end",{});
            state=await pull();
        }
        if(state.ended) {
            await patch(m=>{
                // Account recovery can close a room remotely. Keep local-only sales for
                // reconciliation even if the server no longer accepts new requests.
                if(m.webTeam.pending.length||m.webTeam.stockDirty) {
                    (m.unmatched??=[]).push({room,pending:m.webTeam.pending,restock:!!m.webTeam.stockDirty});
                }
                delete m.teamId;delete m.teamSeq;delete m.webTeam;
            });
            rooms.delete(room);
        }
        return state;
    }
    function sync(key,fresh=true) {
        // Explicit actions (invite, delivery, close) require a round trip after the last edit.
        if(jobs.has(key))return fresh?jobs.get(key).then(()=>find(key).teamId?sync(key,false):null):jobs.get(key);
        const room=find(key).teamId;
        const job=run(key).catch(e=>{
            rooms.set(room,{...rooms.get(room),error:e.message});throw e;
        }).finally(()=>jobs.delete(key));
        jobs.set(key,job);
        return job;
    }
    async function end(key) {
        await sync(key);
        if(!find(key).teamId)return;
        Desk.requireValue(!rooms.get(find(key).teamId).helpers.length,errors.helpers_active);
        await Vault.change((d,s)=>{
            const m=Book.get(s.markets,key);
            Desk.requireValue(!m.webTeam.pending.length&&!m.cart?.lines.length&&!m.parked?.length,
                "Сначала отправьте и закройте чеки");
            m.webTeam.ending=true;
        });
        await sync(key);
    }
    const snapshots=d=>"shops/"+d.auth.shop+"/snapshots";
    let uploading=false,notice="";
    async function backup(baseVersion) {
        Desk.requireValue(!uploading,"Копия уже отправляется");
        const d=Vault.data;
        Desk.requireValue(d.auth&&d.auth.shop&&d.bound===d.auth.login,"Подключите магазин к аккаунту");
        uploading=true;
        try {
            const result=await api(snapshots(d),{base:baseVersion,requestId:Desk.id(),snapshot:Vault.snapshot()},"PUT");
            await Vault.change(next=>{
                if(next.auth?.shop!==d.auth.shop)return false;
                next.base=result.revision;next.backed=Date.now();
                if(next.rev===d.rev)next.dirty=false;
            },{mark:false});
            notice="";
        }catch(e){
            notice=e.message;
            throw e;
        }finally{uploading=false;}
    }
    async function autoBackup() {
        const d=Vault.data,e=d.exchange;
        if(uploading||!d.autoBackup||!d.auth?.shop||d.bound!==d.auth.login)return false;
        const now=Date.now(),elapsed=now-(d.backed||0);
        if(elapsed>=0&&elapsed<65000)return false;
        const revision=e?.enabled?e.revision:0;
        if(e?.enabled&&(!revision||e.dirty||e.seq!==e.seen||e.shop!==d.auth.shop))return false;
        if(d.autoRevision===revision&&(revision||!d.dirty))return false;
        uploading=true;
        try {
            const result=await api(snapshots(d)+"/auto",revision?{revision}:{doc:Exchange.backupDoc(d)});
            const saved=await Vault.change(next=>{
                // A late response cannot clear newer edits, a restore or a different login.
                if(next.rev!==d.rev||!next.autoBackup||next.auth?.shop!==d.auth.shop)return false;
                next.autoRevision=revision;
                if(!result.empty){
                    next.base=result.revision;next.backed=Date.now();
                }
                next.dirty=false;
            },{mark:false});
            notice="";
            return saved;
        }catch(e){
            notice="Автокопирование отложено. "+e.message;
            throw e;
        }finally{uploading=false;}
    }
    return {api,team,open,sync,end,rooms,snapshots,base,backup,autoBackup,get notice(){return notice;}};
})();
