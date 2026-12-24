"use strict";
const {el,icon,esc,cash,day,clock,act,button,round,line,note,section,box,row,field,amount,mark,select,
    grid,pair,chip,chips,photo,head,cta,link,helper,stats,toast,hide,modal,download,formData}=UI;
const {id,requireValue:check}=Desk;
const {get,find,sum,number,money,date,live,closed,reserved,left,held,free,stock,report}=Book;
const store=()=>Vault.data.store;
const by=(kind,k)=>get(store()[kind],k);
const visible=rows=>rows.filter(r=>!r.archived);
const active=s=>visible(s.markets).filter(live);
const cur=()=>by("markets",mid);
const current=s=>mid?get(s.markets,mid):s;
const nameField=(value="",label="Название")=>field(label,"name",value,"text",'required maxlength="100"');
const balance=h=>sum(h.balances||[],r=>r.quantity);
const pages=[["home","Главная"],["products","Каталог"],["shelves","Полки"],["markets","Маркеты"],["more","Ещё"]];
let screen="home",mid="",sid="",pid="",low=false,search="",tags=[],allTags=false,zone="",mainDate=date(),
    offline=false,cacheReady=false,upgrade=false,busy=false,networkWarning=false,confirming=null;
const navFor=()=>({detail:"products",shelf:"shelves",supplies:"shelves",market:"markets",sell:mid?"markets":"products",
    team:"markets",results:"markets",sketch:"markets",inventory:"markets",checks:"markets",account:"more",backups:"more",
    history:"more",settings:"more",production:"more",archive:"more"})[screen]||screen;
function resetFilters(){low=false;tags=[];search="";zone="";allTags=false;}
function go(next,key="") {
    if(next==="sell"&&key&&find(store().markets,key)?.syncOwner&&!find(store().markets,key)?.teamId)next="market";
    hide();resetFilters();
    if(next==="detail")pid=key||pid;
    if(next==="shelf")sid=key||sid;
    if(next==="market"||next==="sell")mid=key;
    if(pages.some(x=>x[0]===next))mid="";
    screen=next;render();window.scrollTo(0,0);
}
function warn(e){toast(e?.message||"Не удалось сохранить. Проверьте данные");}
async function commit(fn,message,options) {
    await Vault.change((d,s)=>fn(s,d),options);
    if(message)toast(message);
}
function ask(title,body,save,ok="Подтвердить") {
    modal(title,note(body),save,ok);
}
function home(s,d) {
    const today=date(),checks=s.receipts.filter(r=>!r.void&&r.date===today);
    const products=visible(s.products),events=visible(s.markets).filter(m=>!closed(m)).sort((a,b)=>a.date.localeCompare(b.date));
    const todo=[];
    for(const m of events) {
        if(m.deadline&&!m.submitted)todo.push([m.deadline,row("clock","Заявка · "+m.name,"До "+day(m.deadline),"market",m.id)]);
        if(m.accepted&&!m.paid)todo.push([m.date,row("card","Оплатить стол · "+m.name,day(m.date),"market",m.id)]);
        for(const n of m.notes||[])if(!n.done)todo.push([m.date,row("check",n.text,m.name,"market",m.id)]);
    }
    for(const h of visible(s.shelves))for(const p of h.payments||[])if(!p.paid&&!p.archived)
        todo.push([p.date,row("card",h.name,day(p.date)+" · "+cash(money(p.amount)),"shelf",h.id)]);
    for(const o of visible(s.orders))if(o.status!=="Завершён")
        todo.push([o.deadline,row("box",o.name,o.deadline?day(o.deadline):o.status,"production")]);
    const few=products.filter(p=>p.status!=="Снято"&&free(s,p)<=(s.lowThreshold??5));
    const graph=d.graph==="always"||(!d.graph&&events.some(m=>live(m)||m.date===today&&m.accepted));
    return head(d.name,"",round("Профиль","team","account"))+
        (iosBrowser()?box(row("down","На экран «Домой»","Установите до первого ввода данных","install")):"")+
        (products.length||events.length?'<div class="hero"><small>Выручка сегодня</small><strong>'+cash(sum(checks,r=>r.totalKop))+
            '</strong><span>'+checks.length+' чек. · '+sum(checks,r=>sum(r.lines,x=>x.quantity))+' шт.</span>'+
            (graph?chart(checks):"")+'</div>':
            '<div class="hero welcome"><small>Мерч-хаб для авторов</small><h2>С чего начнём?</h2>'+
            '<p>Добавьте первый товар или перенесите магазин из резервной копии.</p>'+
            cta("Добавить товар","newProduct")+button("Восстановить магазин","backups","","full")+'</div>')+
        active(s).map(m=>cta("Открыть кассу · "+esc(m.name),"sell",m.id)).join("")+
        pair(button(icon("bag")+(s.cart?.lines.length?"В чек":"Продажа"),"sell"),button(icon("box")+"Поставка","newSupply"))+
        section("Ближайшие маркеты",link("Все","markets"))+box(events.length?events.slice(0,3).map(m=>marketRow(m)).join(""):
            row("plus","Добавить маркет","Сроки, список товаров и касса","newMarket"))+
        (todo.length?section("Ближайшие дела")+box(todo.sort((a,b)=>a[0].localeCompare(b[0])).map(x=>x[1]).join("")):"")+
        (few.length?section("Заканчиваются",link("Все · "+few.length,"low"))+box(few.slice(0,3).map(p=>productRow(s,p)).join("")):"")+
        (products.length&&!d.backed?box(row("cloud","Защитите данные","Сохраните копию на случай очистки памяти","backups")):"")+
        note(cacheReady?"Готово к работе без сети":"Загружаем файлы для работы без сети")+helper;
}
function chart(checks) {
    if(!checks.length)return "";
    let v=0;
    const points=checks.slice().sort((a,b)=>a.time-b.time).map(r=>v+=r.totalKop);
    const line=points.map((y,i)=>"L"+Math.round(300*(i+1)/points.length)+" "+(64-Math.round(60*y/(v||1)))).join("");
    return '<svg class="graph" aria-label="График выручки" viewBox="0 0 300 67" preserveAspectRatio="none"><path d="M0 64'+line+'"/></svg>';
}
const lockKey="mh-access-"+Vault.slot;
let checkingAccess=false,locked=false;
function accessScreen(){
    hide();confirming=null;
    el("toast").hidden=true;
    el("sheet").replaceChildren();
    el("sheet").inert=true;
    el("nav").hidden=true;
    el("nav").innerHTML="";
    el("main").innerHTML=head("Доступ ограничен","")+
        note("Магазин недоступен. Обратитесь в поддержку. Для проверки доступа подключитесь к интернету.")+
        cta("Проверить доступ","accessCheck")+
        Object.entries(Vault.accounts()).filter(([k])=>k!==Vault.slot).map(([k,name])=>
            button("Войти в "+esc(name),"switchAccount",k,"full")).join("");
}
async function checkAccess(){
    const d=Vault.data;
    if(checkingAccess||!navigator.onLine||(!d?.auth&&!d?.accessKey))return;
    checkingAccess=true;
    try{
        const result=await Network.api("access",d.accessKey?{key:d.accessKey}:{});
        if(typeof result.blocked!=="boolean"||!/^[a-f0-9]{48}$/.test(result.key)||
                (d.accessKey&&d.accessKey!==result.key)||Vault.data.bound!==d.bound)return;
        if(!d.accessKey||result.blocked!==locked||!!d.accessBlocked!==result.blocked){
            locked=result.blocked;
            if(locked)accessScreen();
            try{localStorage.setItem(lockKey,locked?"1":"0");}catch{}
            await Vault.change(x=>{
                x.accessKey=result.key;
                x.accessBlocked=locked;
            },{mark:false});
            if(!locked){el("sheet").inert=false;el("nav").hidden=false;render();}
        }
    }catch{ /* Keep the last server verdict offline. */ }
    finally{checkingAccess=false;}
}
function render() {
    if(locked){accessScreen();return;}
    const s=store(),d=Vault.data;
    if(screen==="sell"&&mid&&cur().syncOwner&&!cur().teamId)screen="market";
    document.body.dataset.view=screen;
    applyTheme(d);
    const views={home,products:catalog,detail,markets:marketsPage,market:marketPage,sell:catalog,team:teamPage,
        checks:receiptsPage,results:resultsPage,inventory,sketch:sketchPage,shelves:shelvesPage,shelf:shelfPage,
        history:receiptsPage,production:productionPage,archive:archivePage,more,account:accountPage,backups:backupPage,
        settings:settingsPage};
    const msg= offline||networkWarning?"Нет связи · продажи сохраняются на устройстве":"";
    el("main").innerHTML=(msg&&!dismissed?'<div class="warning">'+msg+round("Скрыть","close","dismissAlert")+'</div>':"")+
        (upgrade?note("Обновление готово. Применится после закрытия всех окон магазина."):"")+
        (d.exchange?.conflicts&&Object.keys(d.exchange.conflicts).length&&screen!=="account"?
            row("cloud","Нужна сверка · "+Object.keys(d.exchange.conflicts).length,"Сохранены оба варианта","account"):"")+
        views[screen](s,d);
    el("nav").innerHTML=pages.map(([k,label])=>button(icon(k)+esc(label),k,"",k===navFor()?"selected":"")).join("");
}
function refresh(){
    if(!el("sheet").open&&!busy&&document.activeElement?.tagName!=="INPUT")render();
}
let dismissed=false;
async function syncAll() {
    if(document.hidden||!Vault.data)return;
    if(locked){await checkAccess();return;}
    if(Vault.data.auth&&!Vault.data.accessKey)await checkAccess();
    else checkAccess();
    if(locked)return;
    const d=Vault.data,was=networkWarning;
    offline=!navigator.onLine;
    let failed=false,updated=false;
    if(!offline) {
        if(d.auth&&!d.auth.shop&&!busy&&!el("sheet").open){
            try{await connect();updated=true;}
            catch(e){if(!e.code)failed=true;}
        }
        if(d.auth)for(const m of active(d.store).filter(m=>m.webTeam)) {
            const rev=Vault.data.rev;
            try {await Network.sync(m.id,false);}
            catch(e){failed=true;}
            updated=updated||rev!==Vault.data.rev;
        }
        if(!busy&&!el("sheet").open)updated=await Exchange.run()||updated;
        if(!busy&&!el("sheet").open){
            try{updated=await Network.autoBackup()||updated;}
            catch(e){if(!e.code)failed=true;updated=true;}
        }
    }
    networkWarning=failed;
    if(!offline&&!failed) dismissed=false;
    if(updated||was!==failed||screen==="team"||screen==="sell"||screen==="market")refresh();
}
function iosBrowser(){
    return (/iPad|iPhone|iPod/.test(navigator.userAgent)||navigator.platform==="MacIntel"&&navigator.maxTouchPoints>1)&&!navigator.standalone&&!matchMedia("(display-mode: standalone)").matches;
}
async function shell() {
    if(!navigator.serviceWorker)return;
    const reg=await navigator.serviceWorker.register("./sw.js",{scope:"./",updateViaCache:"none"});
    function checkUpdate(){if(reg.active&&reg.waiting){upgrade=true;refresh();}}
    checkUpdate();
    reg.addEventListener("updatefound",()=>reg.installing?.addEventListener("statechange",checkUpdate));
    const update=()=>{if(navigator.onLine&&!document.hidden)reg.update().catch(()=>{});};
    document.addEventListener("visibilitychange",update);
    setInterval(update,3600000);
    const worker=(await navigator.serviceWorker.ready).active;
    const pipe=new MessageChannel();
    pipe.port1.onmessage=e=>{cacheReady=e.data===true;refresh();};
    worker.postMessage("check",[pipe.port2]);
}
async function dispatch(a,k,x) {
    if(locked){
        if(a==="accessCheck"){await checkAccess();if(locked)toast("Доступ пока не подтверждён");}
        else if(a==="switchAccount"&&k!==Vault.slot)await Vault.switchTo(k);
        return;
    }
    if(a==="dismiss"){hide();confirming=null;return;}
    if(a==="dismissAlert"){dismissed=true;render();return;}
    if(a==="low"){go("products");low=true;render();return;}
    if(["home","markets","market","products","detail","shelves","shelf","sell","team","checks","results","inventory",
        "sketch","more","account","backups","settings","production","archive","history"].includes(a)){go(a,k);return;}
    if(await Exchange.action(a,k,x)||await shopAction(a,k,x)||await marketAction(a,k,x)||await profileAction(a,k,x))return;
    throw Error("Обновите приложение");
}
async function guard(fn) {
    if(busy)return;
    busy=true;
    try{await fn();}catch(e){warn(e);}
    finally{busy=false;}
}
function listen() {
    matchMedia("(min-width:744px)").addEventListener("change",refresh);
    document.addEventListener("click",e=>{
        const node=e.target.closest("[data-act]");
        if(!node || busy)return;
        clearTimeout(typing);
        const {act,k,x}=node.dataset;
        guard(()=>dispatch(act,k,x));
    });
    document.addEventListener("submit",e=>{
        e.preventDefault();
        if(locked)return;
        const cb=UI.submit;
        if(!cb)return;
        guard(async()=>{
            const form=el("form"),result=await cb(formData(),form);
            if(result!==false&&form===el("form")){hide();render();if(typeof result==="string")toast(result);}
        });
    });
    document.addEventListener("input",e=>{
        if(e.target.id==="search"){search=e.target.value;el("tiles").innerHTML=tiles(store());}
        if(e.target.id==="chat")chatText=e.target.value;
        if(e.target.name==="cash"){cashHint(e.target.value);typedCash(e.target.value);}
        if(e.target.name==="photo"&&e.target.files?.[0])preview(e.target);
        if(e.target.id==="chooseFilter")for(const row of el("form").querySelectorAll("[data-search]"))
            row.hidden=!row.dataset.search.includes(e.target.value.toLowerCase());
    });
    el("sheet").addEventListener("cancel",e=>{if(busy)e.preventDefault();else confirming=null;});
    window.addEventListener("offline",()=>{offline=true;refresh();});
    window.addEventListener("storage",e=>{
        if(e.key===lockKey&&e.newValue==="1"){locked=true;accessScreen();}
        if(e.key===lockKey&&e.newValue==="0"&&locked)location.reload();
    });
    window.addEventListener("online",()=>{offline=false;dismissed=false;refresh();syncAll();});
    document.addEventListener("visibilitychange",()=>{if(!document.hidden)syncAll();});
    window.addEventListener("stale-shop",()=>toast("Другой экран изменил магазин. Откройте приложение заново"));
}
(async()=>{
    try {
        await Vault.read();listen();offline=!navigator.onLine;
        locked=!!Vault.data.accessBlocked||localStorage.getItem(lockKey)==="1";
        if(iosBrowser()&&!Vault.data.rev&&!sessionStorage.getItem("mh-add"))installInfo();
        if(sessionStorage.getItem("mh-add")){sessionStorage.removeItem("mh-add");go("account");}
        render();shell().catch(()=>toast("Не удалось сохранить приложение для работы без сети"));
        navigator.storage?.persist?.().catch(()=>{});
        setInterval(syncAll,10000);syncAll();
    }catch(e){el("main").innerHTML=note("Магазин не открыт. "+e.message+" Не очищайте данные сайта.");}
})();
