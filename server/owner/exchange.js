"use strict";
// Server merges three branches per replica. Commit the new cursor with the store, never in advance.
const Exchange=(()=>{
    let running=false,error="",last=0;
    const initial=(enabled=true)=>({enabled,replica:Desk.id(),seq:0,seen:0,dirty:true});
    const route=d=>"shops/"+d.auth.shop+"/sync";
    const local=["cart","teamId","teamSeq","webTeam","unmatched"];
    async function digest(jpeg) {
        const bytes=Uint8Array.from(atob(jpeg),c=>c.charCodeAt(0));
        return Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",bytes)),x=>x.toString(16).padStart(2,"0")).join("");
    }
    const known=new Map();
    function documentForServer(d,withImages) {
        const s=JSON.parse(JSON.stringify(d.store,(key,value)=>key==="photoFile"?undefined:value));
        delete s.cart;
        for(const m of s.markets){
            if(!withImages)delete m.syncOwner;
            else if(m.teamId)m.syncOwner=d.exchange.replica;
            else if(m.syncOwner===d.exchange.replica)delete m.syncOwner;
            for(const k of local)delete m[k];
        }
        for(const p of s.products)delete p.imageKey;
        return {name:d.name,store:s};
    }
    async function prepare(d,url) {
        const doc=documentForServer(d,true),keys={};
        for(const p of doc.store.products) {
            const src=Vault.photo(p.id);
            if(!src)continue;
            const prev=known.get(p.id);
            const jpeg=src.split(",")[1];
            const key=prev?.src===src?prev.key:await digest(jpeg);
            if(key!==d.exchange.photos?.[p.id])await Network.api(url+"/photos/"+key,{jpeg},"PUT");
            known.set(p.id,{src,key});
            p.imageKey=keys[p.id]=key;
        }
        return {doc,keys};
    }
    async function receive(result,d,keys,url) {
        const copy=Vault.validate({format:1,...result.doc});
        const s=copy.store,images={},photos={};
        for(const p of s.products){
            const key=p.imageKey;
            if(key) {
                check(/^[0-9a-f]{64}$/.test(key),"Ошибка фото");
                if(key===keys[p.id])images[p.id]=Vault.photo(p.id);
                else {
                    const {jpeg}=await Network.api(url+"/photos/"+key);
                    check(await digest(jpeg)===key,"Повторите загрузку фотографии");
                    images[p.id]="data:image/jpeg;base64,"+jpeg;
                }
                photos[p.id]=key;
            }
            delete p.imageKey;
        }
        const keep=(before,after)=>{
            if(before.cart?.lines?.length) {
                check(after&&before.cart.lines.every(l=>find(s.products,l.id))&&(!before.id||live(after)),
                    "Закончите локальный чек для получения изменений");
            }
            if(after)for(const k of local)if(before[k]!=null)after[k]=before[k];
        };
        keep(d.store,s);
        for(const old of d.store.markets) {
            const m=find(s.markets,old.id);
            if(old.teamId)check(m&&live(m),"Сначала завершите общую смену");
            keep(old,m);
        }
        return {copy,images,photos};
    }
    function available() {
        return !document.hidden&&!busy&&!el("sheet").open&&document.activeElement?.tagName!=="INPUT";
    }
    async function run() {
        let d=Vault.data;
        if(!d.auth?.shop||d.bound!==d.auth.login||!d.exchange?.enabled||running||!available()||!navigator.onLine)return false;
        running=true;
        const url=route(d),e=d.exchange;
        try{
            check(!e.shop||e.shop===d.auth.shop,"Магазин аккаунта изменился");
            if(!e.dirty&&e.seq===e.seen&&(await Network.api(url)).revision===e.revision){
                const changed=!!error;
                last=Date.now();error="";return changed;
            }
            if(d!==Vault.data||!available())return false;
            const n=e.seq+1;
            if(!await Vault.change(x=>{
                if(x.rev!==d.rev)return false;
                x.exchange.seq=n;x.exchange.shop=d.auth.shop;
            },{mark:false}))return false;
            d=Vault.data;
            const {doc,keys}=await prepare(d,url);
            if(Vault.data!==d)return false;
            const result=await Network.api(url,{replica:e.replica,seq:n,seen:e.seen,doc,resolve:e.resolve||[]});
            check(result.seq===n,"Ответ для другой версии магазина");
            if(Vault.data!==d||!available())return false;
            const {copy,images,photos}=await receive(result,d,keys,url);
            if(Vault.data!==d||!available())return false;
            const changed=JSON.stringify(copy.store)!==JSON.stringify(d.store)||copy.name!==d.name;
            const applied=await Vault.change(x=>{
                if(x.rev!==d.rev||!available())return false;
                x.name=copy.name;x.store=copy.store;
                if(changed)x.dirty=true;
                Object.assign(x.exchange,{revision:result.revision,seen:n,dirty:false,time:Date.now(),photos,
                    conflicts:result.conflicts,resolve:[]});
            },{mark:false,replace:true,images});
            if(!applied)return false;
            last=Date.now();error="";
            if((mid&&!find(store().markets,mid))||(screen==="detail"&&!find(store().products,pid))||
                (screen==="shelf"&&!find(store().shelves,sid)))go("home");
            return true;
        }catch(e){
            if(e.code==="changed_choice")await Vault.change(x=>{x.exchange.resolve=[];},{mark:false});
            error=e.message;
            return true;
        }finally{running=false;}
    }
    const when=d=>last||d.exchange?.time;
    const status=d=>!d.exchange?.enabled?"Выключена":!d.auth?"Войдите заново":!d.auth.shop?"Подключите магазин":
        error||(!navigator.onLine?"Без сети · изменения на устройстве":d.exchange.dirty||d.exchange.seq!==d.exchange.seen?
            "Есть изменения · отправим автоматически":when(d)?"Синхронизировано · "+day(when(d))+" "+clock(when(d)):"Подключение");
    function panel(d) {
        const e=d.exchange;
        return box(row("team","Сменить аккаунт",d.bound||d.name,"accounts")+row("plus","Добавить аккаунт","Отдельный магазин на устройстве","newAccount"))+
            (d.auth?section("Синхронизация")+box(row("cloud",status(d),e?.enabled?"Открыть настройки":"Объединить данные магазина","exchange")+
            (e?.enabled?link("Синхронизировать сейчас","syncNow"):"")):"")+
            (e?.enabled?Object.entries(e.conflicts||{}).map(([k,c])=>box(row("history",c.title,c.reason||"Выберите значение","resolve",k))).join(""):"");
    }
    async function action(a,k,x){
        const d=Vault.data;
        switch(a){
        case "accounts":modal("Мои аккаунты",box(Object.entries(Vault.accounts()).map(([key,v])=>
            row("team",v,key===Vault.slot?"Текущий":"Переключиться","switchAccount",key)).join(""))+
            cta("Добавить аккаунт","newAccount")+note("Доступ к сохранённым аккаунтам есть у всех, кто может разблокировать это устройство."));break;
        case "newAccount":ask("Добавить аккаунт?","Откроется пустой магазин. В нём можно войти или зарегистрироваться. Данные текущего аккаунта останутся на устройстве.",
            async()=>{sessionStorage.setItem("mh-add","1");await Vault.switchTo("");},"Продолжить");break;
        case "switchAccount":if(k!==Vault.slot)await Vault.switchTo(k);else hide();break;
        case "syncNow":toast("Проверяем изменения…");setTimeout(syncAll,50);break;
        case "exchange":{
            const enabled=d.exchange?.enabled;
            ask(enabled?"Приостановить обмен?":"Синхронизировать магазин?",
                "Товары, фото, остатки, продажи, расходы и контакты доступны участникам этого магазина. Открытый чек и реквизиты остаются здесь. Обмен идёт при открытом приложении. "+
                (enabled?(d.autoBackup?"Автокопирование на сервер продолжится. Его можно выключить в резервных копиях.":"Изменения накопятся на этом устройстве."):"Изменения разных устройств объединятся. При расхождениях вы увидите оба значения."),
                async()=>{await Vault.change(x=>{x.exchange??=initial();x.exchange.enabled=!enabled;},{mark:false});
                    error="";setTimeout(syncAll,100);},enabled?"Приостановить":"Включить");
            break;
        }
        case "resolve":{
            const c=d.exchange.conflicts[k];
            const value=v=>typeof v==="object"?JSON.stringify(v):String(v);
            if(c.path.at(-1)==="imageKey"&&c.pick) {
                const variants=await Promise.all([c.current,c.other].map(async key=>{
                    check(/^[0-9a-f]{64}$/.test(key),"Ошибка фото");
                    const {jpeg}=await Network.api(route(d)+"/photos/"+key);
                    check(await digest(jpeg)===key,"Повторите загрузку фотографии");
                    return '<span class="photo"><img alt="" src="data:image/jpeg;base64,'+esc(jpeg)+'"></span>';
                }));
                modal(c.title,pair(button(variants[0]+"Оставить текущее","chooseCurrent",k,"tile"),
                    button(variants[1]+"Применить второе","chooseOther",k,"tile")));
                break;
            }
            modal(c.title,note(c.reason||"Значения изменили на двух устройствах.")+line("В магазине",value(c.current))+
                line("Второй вариант",value(c.other))+cta(c.pick?"Оставить текущее":"Сверено","chooseCurrent",k)+
                (c.pick?button("Применить второй вариант","chooseOther",k,"full"):""));
            break;
        }
        case "chooseCurrent":case "chooseOther":
            await Vault.change(x=>{x.exchange.resolve=[...(x.exchange.resolve||[]).filter(r=>r.id!==k),{id:k,other:a==="chooseOther"}];
                x.exchange.dirty=true;},{mark:false});
            hide();render();toast("Решение сохранено");setTimeout(syncAll,50);break;
        default:return false;
        }
        return true;
    }
    return {action,panel,status,initial,run,backupDoc:d=>documentForServer(d,false)};
})();
