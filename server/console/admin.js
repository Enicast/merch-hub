"use strict";
const main=document.querySelector("main"),modal=document.querySelector("dialog"),exit=document.querySelector("#exit");
const esc=v=>String(v??"").replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const button=(label,action,key="",cls="")=>'<button type="button" class="'+cls+'" data-action="'+action+'" data-key="'+esc(key)+'">'+label+'</button>';
const row=(label,note="",side="")=>'<span>'+esc(label)+'<small>'+esc(note)+'</small></span><span>'+side+'</span>';
const item=(...args)=>'<div class="row">'+row(...args)+'</div>';
const card=(title,body)=>'<section class="card"><h2>'+esc(title)+'</h2>'+(body||'<p>Нет записей</p>')+'</section>';
const stamp=n=>n?new Date(n*1000).toLocaleString("ru-RU",{dateStyle:"medium",timeStyle:"short"}):"—";
const badge=u=>u.blocked?'<span class="badge off">Заблокирован</span>':'<span class="badge">Активен</span>';
const labels={ban:"Заблокировать",unban:"Разблокировать",rescue:"Восстановить доступ",revoke:"Завершить сеансы",cancel:"Отозвать код",
    redeemed:"Вход восстановлен",profile:"Просмотр профиля",shop:"Просмотр магазина",snapshot:"Просмотр копии",photo:"Просмотр фото",team:"Просмотр смены",teamPhoto:"Просмотр фото смены"};
const errors={invalid_ticket:"Ссылка истекла или уже использована. Откройте новую с доверенного ПК.",sign_in:"Войдите заново.",
    invalid_credentials:"Проверьте пароль и код. Для следующего входа дождитесь нового кода.",invalid_field:"Проверьте заполненные поля.",
    too_many_attempts:"Слишком много попыток. Подождите пять минут.",confirm_login:"Введите логин выбранного пользователя.",
    state_changed:"Статус изменился. Откройте профиль заново.",verify_owner:"Проверьте владельца и статус аккаунта.",
    new_otp:"Введите новый код аутентификатора. Уже использованный код не подходит.",rate_limit:"Достигнут лимит. Повторите позже."};
let ticket=location.hash.slice(1),selected=null,shop="",room="",filters={query:"",filter:"all",page:0};
history.replaceState(null,"",location.pathname);
let idle,notice,expiry,busy=false,epoch=0;
function resetTimer(){
    clearTimeout(idle);
    idle=setTimeout(()=>lock("Сеанс завершён"),900000);
}
function closeModal(){clearTimeout(expiry);modal.close();modal.replaceChildren();}
function lock(message=""){
    ++epoch;closeModal();clearTimeout(idle);exit.hidden=true;
    selected=null;shop="";room="";filters={query:"",filter:"all",page:0};
    document.querySelector("#toast").hidden=true;
    document.querySelector("#toast").textContent="";
    login("",message);
}
async function api(action,fields={}){
    const version=epoch;
    const response=await fetch("./api",{method:"POST",credentials:"same-origin",cache:"no-store",redirect:"error",
        headers:{"Content-Type":"application/json","X-Merch-Admin":"1"},body:JSON.stringify({...fields,action})});
    const result=await response.json();
    if(version!==epoch)throw Error("Сеанс завершён");
    if(!response.ok){
        if(result.error==="sign_in")lock();
        throw Error(errors[result.error]||"Запрос не выполнен. Проверьте подключение и статус аккаунта.");
    }
    if(!["pair","logout"].includes(action))resetTimer();
    return result;
}
function say(message){
    const box=document.querySelector("#toast");
    clearTimeout(notice);box.textContent=message;box.hidden=false;
    notice=setTimeout(()=>{box.hidden=true;},5000);
}
function login(secret="",message=""){
    const first=!!secret;
    main.innerHTML='<form class="card login" id="login"><h1>'+(first?"Подключить панель":"Вход в поддержку")+'</h1>'+
        (first?'<p>Добавьте Мерч-хаб в аутентификатор. Отсканируйте QR или введите ключ вручную.</p><div id="qr"></div><code>'+esc(secret)+'</code>':
        '<p>Введите пароль администратора и текущий код из приложения-аутентификатора.</p>')+
        '<label>'+(first?"Новый пароль · от 11 символов":"Пароль")+'<input autocomplete="'+(first?"new-password":"current-password")+
        '" required type="password" minlength="11" maxlength="256" name="password"></label>'+
        (first?'<label>Повторите пароль<input required type="password" autocomplete="new-password" name="repeat"></label>':"")+
        otp()+'<p class="error" role="alert">'+esc(message)+'</p><button class="primary">'+(first?"Подключить и войти":"Войти")+'</button></form>';
    if(first){
        const qr=qrcode(0,"M");
        qr.addData("otpauth://totp/MerchHub:admin?secret="+secret+"&issuer=MerchHub&digits=6&period=30");
        qr.make();
        const img=new Image();img.alt="Код подключения аутентификатора";img.src=qr.createDataURL(5,16);
        document.getElementById("qr").append(img);
    }
}
function otp(){return '<label>Код аутентификатора<input name="otp" autocomplete="one-time-code" inputmode="numeric" pattern="[0-9]{6}" maxlength="6" required></label>';}
function show(title,html,back="",tools=""){
    exit.hidden=false;
    main.innerHTML=(back?'<div class="tools">'+button(back==="list"?"← Пользователи":"← Назад",back)+'</div>':"")+
        '<div class="heading"><h1>'+esc(title)+'</h1>'+tools+'</div>'+html;
    scrollTo(0,0);
}
function pages(page,action,more){
    return '<div class="tools">'+(page?button("← Назад",action,page-1):"")+
        (page||more?"Страница "+(page+1):"")+(more?button("Дальше →",action,page+1):"")+'</div>';
}
async function list(page=filters.page){
    const data=await api("users",{...filters,page}),t=data.totals;
    filters.page=page;selected=null;
    const stats=[["Пользователи",t.users],["Блокировки",t.blocked],["Магазины",t.shops],["Открытые смены",t.live]];
    show("Пользователи",'<div class="stats">'+stats.map(([k,n])=>'<div class="stat"><small>'+k+'</small><b>'+n+'</b></div>').join("")+'</div>'+
        '<form id="search" class="tools"><input type="search" maxlength="80" name="query" aria-label="Поиск" placeholder="Логин, магазин или ID" value="'+esc(filters.query)+'">'+
        '<select aria-label="Статус" name="filter"><option value="all">Все статусы</option><option value="active">Активные</option><option value="blocked">Заблокированные</option></select><button class="primary">Найти</button></form>'+
        card("Найдено · "+data.count,data.users.map(u=>button(row(u.login,u.shops,'<span class="extra">'+u.devices+' устр. · '+stamp(u.seen)+'　</span>'+badge(u)),"profile",u.id,"row")).join(""))+
        pages(page,"page",data.count>40*(page+1)),"",button("Журнал","history",0));
    document.querySelector("select").value=filters.filter;
}
const fields=parts=>'<dl>'+Object.entries(parts).map(([k,v])=>'<dt>'+esc(k)+'</dt><dd>'+esc(v??"—")+'</dd>').join("")+'</dl>';
const logs=rows=>rows.map(x=>item((x.login?x.login+" · ":"")+(labels[x.action]||x.action),x.reason,esc(stamp(x.created))+'<small>'+esc(x.actor)+'</small>')).join("");
async function profile(id){
    const d=await api("profile",{id}),u=d.user;selected=u;
    show(u.login,'<div class="columns">'+card("Аккаунт",fields({"ID":u.id,"Регистрация":stamp(u.created),
        "Резервный код":d.recovery?"Задан":"Не задан","Код поддержки":d.rescue?"До "+stamp(d.rescue):"Не выдавался или истёк",
        ...(u.blocked?{"Ограничен":stamp(u.blocked),"Причина":u.reason}:{})}))+
        card("Доступ",'<div class="tools">'+(u.blocked?button(labels.unban,"unban","","primary"):
        button(labels.rescue,"rescue","","primary")+button(labels.ban,"ban","","danger"))+
        (d.rescue?button(labels.cancel,"cancel"):"")+button(labels.revoke,"revoke")+
        '</div><p>Ключи устройств и личный резервный код недоступны для просмотра.</p>')+
        card("Магазины",d.shops.map(s=>button(row(s.name,s.id,s.copies+" коп. ›"),"shop",s.id,"row")).join(""))+
        card("Устройства",d.devices.map(v=>item(v.name,"Активность · "+stamp(v.seen)+" · "+v.id,"<small>До "+stamp(v.expires)+"</small>")).join(""))+
        card("Общие кассы",d.teams.map(t=>button(row(t.name,t.ended?"Завершена":"Открыта",t.seq+" зап. ›"),"team",t.id,"row")).join(""))+
        card("Последние действия",logs(d.log.slice(0,12)))+'</div>',"list",badge(u));
}
const titles={products:"Товары",tags:"Теги",markets:"Маркеты",receipts:"Чеки",shelves:"Полки",supplies:"Поставки",suppliers:"Поставщики",orders:"Коллекты",production:"Производство",
    request:"Номер операции",stamp:"Проверка готовности",seq:"№ операции",sender:"Отправитель",label:"Автор",body:"Текст",created:"Отправлено",
    replica:"Идентификатор устройства",login:"Логин",seen:"Последняя связь",pending:"К отправке",images:"Фотографии",title:"Название",units:"Штук",
    zone:"Зона",time:"Время",ended:"Завершена",priceKop:"Цена",costKop:"Себестоимость",cashKop:"Наличные",cart:"Корзина",seller:"Продавец",
    amount:"Сумма",base:"Базовая цена",kind:"Тип",product:"Товар",ids:"Позиции",balances:"Остатки",notes:"Заметки",city:"Город",
    members:"Участники",replicas:"Обмен устройств",conflicts:"Расхождения",name:"Название",price:"Цена",stock:"Остаток",cost:"Себестоимость",status:"Статус",lines:"Позиции",quantity:"Количество",
    store:"Магазин",messages:"Чат",helpers:"Помощники",tickets:"Чеки и операции",recipient:"Получатель перевода",deals:"Акции",items:"Товары",board:"Скетчи",photo:"Фото",imageKey:"Фотография",id:"ID",date:"Дата",totalKop:"Сумма",payment:"Оплата",phone:"Телефон",bank:"Банк"};
const rubles=n=>(n/100).toLocaleString("ru-RU",{style:"currency",currency:"RUB"});
function tree(value,scope=""){
    const root=document.createElement("div");
    for(const [k,v] of Object.entries(value||{})){
        if(/^(token|secret|password|codes|sessions|accessKey|digest|invitation|recovery|webImages|webTeam|photoFile)$/i.test(k))continue;
        let name=Array.isArray(value)?(v?.name||v?.title||v?.label||v?.login||v?.date||"Запись")+" · "+(+k+1):(Object.hasOwn(titles,k)?titles[k]:k);
        if(scope==="tickets")name=(v.cart?"Чек":"Операция")+" № "+v.seq+" · "+stamp(v.time/1000)+(v.seller?" · "+v.seller:"");
        if(scope==="messages")name=v.label+" · "+stamp(v.created);
        if(scope==="items")name=v.name+" · "+v.quantity+" шт. · "+rubles(v.priceKop);
        if(v&&typeof v==="object"){
            const node=document.createElement("details"),summary=document.createElement("summary");
            summary.textContent=name+(Array.isArray(v)?" · "+v.length:"");
            node.append(summary);root.append(node);
            node.addEventListener("toggle",()=>{if(node.open&&node.children.length===1)node.append(tree(v,k));});
        }else{
            const field=document.createElement("dl"),dt=document.createElement("dt"),dd=document.createElement("dd");
            dt.textContent=name;
            if(k==="photo"&&v===true&&room&&value.id)dd.innerHTML=button("Посмотреть","teamPhoto",value.id);
            else if(k==="imageKey"&&shop&&/^[0-9a-f]{64}$/.test(v))dd.innerHTML=button("Посмотреть","photo",v);
            else if(["priceKop","totalKop","costKop","cashKop"].includes(k)&&Number.isSafeInteger(v))dd.textContent=rubles(v);
            else if(["created","time","stamp","seen"].includes(k)&&Number.isSafeInteger(v)&&v>1000000000)dd.textContent=stamp(v>1e11?v/1000:v);
            else dd.textContent=v===true?"Да":v===false?"Нет":v??"—";
            field.append(dt,dd);root.append(field);
        }
    }
    return root;
}
async function shopPage(key){
    const d=await api("shop",{id:selected.id,shop:key});shop=key;room="";
    show(d.state?.doc?.name||"Магазин",'<div class="columns">'+
        card("Данные магазина",'<p>'+(d.state?"Текущая версия · "+d.revision:"Нет синхронизированных записей. Проверьте копии.")+'</p><div id="doc"></div>')+
        card("Копии",d.copies.map(r=>button(row("№ "+r.revision+" · "+r.login,stamp(r.created),Math.ceil(r.bytes/1024)+" КБ ›"),"snapshot",r.revision,"row")).join(""))+
        card("Участники и устройства",'<div id="meta"></div>')+card("Фотографии",'<div class="tools">'+d.photos.map((v,i)=>button("№ "+(i+1),"photo",v.digest)).join("")+'</div>')+'</div>',"back");
    document.querySelector("#doc").append(tree(d.state?.doc?.store));
    document.querySelector("#meta").append(tree({members:d.members,replicas:d.replicas,conflicts:d.state?.conflicts||{}}));
}
async function teamPage(key,page=0){
    const d=await api("team",{id:selected.id,room:key,page});room=key;shop="";
    show(d.name,card("Смена",'<div id="doc"></div>')+pages(page,"teamPage",d.tickets.length===100||d.messages.length===100),"back");
    document.querySelector("#doc").append(tree(d));
}

const warnings={
    ban:"Аккаунт потеряет доступ к серверу. Приложения закроют данные при следующей проверке. Подключения помощников будут отозваны.",
    unban:"Аккаунт снова получит доступ к данным при следующей проверке. Помощников нужно пригласить заново.",
    rescue:"Сначала установите личность владельца. Предыдущий временный код перестанет работать. После восстановления старые сеансы будут закрыты.",
    revoke:"Устройства и помощники потеряют соединение с аккаунтом. Для входа понадобится восстановление доступа.",
    cancel:"Пользователь не сможет воспользоваться временным кодом. Личный резервный код сохранится."
};
function confirmAction(action){
    modal.innerHTML='<form id="confirm" data-mode="'+action+'"><h2 id="modal-heading">'+labels[action]+'</h2><p>'+warnings[action]+'</p>'+
        '<label>Введите логин · '+esc(selected.login)+'<input autocomplete="off" name="confirm" required></label>'+
        '<label>Причина<input autocomplete="off" required maxlength="240" name="reason" placeholder="Без паролей и кодов"></label>'+
        (action==="rescue"?'<label><input type="checkbox" name="verified" required> Личность владельца проверена</label>'+otp()+'<small>Дождитесь следующего кода, если текущий уже использовали.</small>':"")+
        '<p class="error" role="alert"></p><div class="tools">'+button("Отмена","close")+'<button class="'+(action==="ban"?"danger":"primary")+'">'+labels[action]+'</button></div></form>';
    modal.showModal();
}
function displayCode(d){
    modal.innerHTML='<h2 id="modal-heading">Код восстановления</h2><p>Передайте только владельцу. Код действует один раз до '+stamp(d.expires)+
        '. Закрыв окно, вы больше его не увидите.</p><div class="code">'+esc(d.code)+'</div><p>В разделе восстановления нужно указать логин и этот код. Затем сохранить новый резервный код.</p>'+
        '<div class="tools">'+button("Скопировать","copy","","primary")+button("Закрыть","close")+'</div>';
    modal.showModal();
    clearTimeout(expiry);
    expiry=setTimeout(closeModal,Math.min(600000,Math.max(0,d.expires*1000-Date.now())));
}
async function act(action,key){
    if(Object.hasOwn(warnings,action))return confirmAction(action);
    switch(action){
    case "list":return list();
    case "page":return list(+key);
    case "profile":return profile(key);
    case "shop":return shopPage(key);
    case "backShop":return shopPage(shop);
    case "back":return profile(selected.id);
    case "team":return teamPage(key);
    case "teamPage":return teamPage(room,+key);
    case "history":{
        const d=await api("history",{page:+key});
        return show("Журнал",card("Действия",logs(d.log))+pages(+key,"history",d.log.length===100),"list");
    }
    case "snapshot":{
        const d=await api("snapshot",{id:selected.id,shop,revision:+key});
        show("Копия № "+key,card("Содержимое",'<div id="doc"></div>'),"backShop");
        document.querySelector("#doc").append(tree(d.snapshot));break;
    }
    case "teamPhoto":
    case "photo":{
        const d=await api(action,{id:selected.id,...(action==="photo"?{shop}:{room}),key});
        modal.innerHTML='<h2 id="modal-heading">Фото</h2><img class="image" alt="Фото товара">'+button("Закрыть","close");
        modal.querySelector("img").src="data:image/jpeg;base64,"+d.jpeg;
        modal.showModal();break;
    }
    case "copy":{
        const b=modal.querySelector("[data-action=copy]");
        try{await navigator.clipboard.writeText(modal.querySelector(".code").textContent);b.textContent="Скопировано";}
        catch{b.textContent="Выделите код вручную";}break;
    }
    case "close":closeModal();break;
    }
}
async function submit(form){
    const data=Object.fromEntries(new FormData(form));
    if(form.id==="login"){
        if(ticket&&data.repeat!==data.password)throw Error("Пароли не совпадают");
        await api(ticket?"setup":"login",{ticket,password:data.password,otp:data.otp});
        ticket="";form.reset();main.replaceChildren();clearTimeout(expiry);
        try{await list(0);}catch(e){lock();throw e;}
    }else if(form.id==="search"){
        filters={...data,page:0};await list(0);
    }else if(form.id==="confirm"){
        if(data.confirm!==selected.login)throw Error(errors.confirm_login);
        if(!data.reason.trim())throw Error("Укажите причину.");
        const id=selected.id,action=form.dataset.mode;
        const d=await api(action,{...data,id,verified:!!data.verified});
        closeModal();
        if(d.code)displayCode(d);else say("Готово");
        await profile(id);
    }
}
async function run(task,form){
    if(busy)return;
    busy=true;
    const message=form?.querySelector(".error");
    if(message)message.textContent="";
    try{await task();}
    catch(error){
        const note=error instanceof TypeError?"Не удалось подключиться. Проверьте сеть.":error.message;
        if(message?.isConnected)message.textContent=note;else say(note);
    }finally{busy=false;}
}
document.addEventListener("submit",event=>{event.preventDefault();run(()=>submit(event.target),event.target);});
document.addEventListener("click",event=>{
    const b=event.target.closest("[data-action]");
    if(b)run(()=>act(b.dataset.action,b.dataset.key));
});
modal.oncancel=e=>{e.preventDefault();if(!busy)closeModal();};
const sessions=typeof BroadcastChannel==="function"?new BroadcastChannel("mh-support-session"):null;
if(sessions)sessions.onmessage=event=>{if(event.data==="logout")lock();};
exit.onclick=async()=>{
    lock();sessions?.postMessage("logout");
    try{await api("logout");}catch{say("Сервер не подтвердил выход. Закройте браузер.");}
};
window.addEventListener("pagehide",()=>{ticket="";lock();});
window.addEventListener("pageshow",e=>{if(e.persisted)location.reload();});
async function start(){
    if(ticket){
        try{
            const data=await api("pair",{ticket});
            login(data.factor);
            expiry=setTimeout(()=>{ticket="";lock(errors.invalid_ticket);},Math.max(0,Math.min(data.expires*1000-Date.now(),600000)));
        }catch(e){ticket="";login("",e.message);}
    }else{
        try{await api("session");await list();}
        catch{login();}
    }
}
start();
