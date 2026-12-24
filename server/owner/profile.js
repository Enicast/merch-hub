"use strict";
const helperURL=new URL("helper/",Network.base).href;
function more(s,d) {
    return head("Ещё")+box(row("team",d.profile||"Мой аккаунт",d.auth?.login||"Создать аккаунт или войти","account")+
        (d.auth?row("cloud","Синхронизация",Exchange.status(d),"account"):"")+row("cloud","Резервные копии",d.dirty?"Есть изменения":"Сохранение и восстановление","backups"))+
        box(row("box","Производство","Тиражи, типографии, коллекты","production")+
        row("history","История продаж","Все чеки","history")+row("archive","Архив","Скрытые записи","archive")+
        row("settings","Настройки","Магазин, тема и оплата по QR","settings")+
        row("down","На экран «Домой»",cacheReady?"Готово без сети":"Проверить установку","install"))+helper;
}
function installInfo() {
    modal("Мерч-хаб на iPhone и iPad",note("1. Откройте эту страницу в Safari и нажмите «Поделиться».")+
        note("2. Выберите «На экран Домой». Если есть переключатель «Открывать как веб-приложение», включите его. Нажмите «Добавить».")+
        note("3. Запустите магазин с иконки при включённом интернете и дождитесь «Готово к работе без сети».")+
        note("Начинайте ввод данных с иконки. Вкладка Safari и установленное приложение могут хранить разные магазины.")+
        note("Обновления загружаются автоматически. После закрытия всех окон магазина откроется новая версия. Текущий чек хранится на этом устройстве.")+
        cta("Понятно","dismiss"));
}
function settingsPage(s,d) {
    return head("Настройки","more")+box(row("edit",d.name,"Название, профиль, тема и остатки","prefs")+
        row("settings","Своя тема",d.palette?.name||"Загрузить или сохранить JSON","customTheme")+
        row("card","Оплата по QR",d.transfer?"Включено · "+d.transfer.bank:"Экспериментальная функция","recipient")+
        row("down","Обновления",upgrade?"Закройте все окна магазина после смены":"Проверить обновления","update"))+
        note("Новую версию приложение получит при следующем запуске. Перед закрытием дождитесь отправки чеков и сделайте копию.")+
        note(cacheReady?"Готово к работе без сети":"Проверьте доступ к интернету перед началом смены.");
}
function accountPage(s,d) {
    return head("Мой аккаунт","more")+Exchange.panel(d)+(d.auth?
        box(line("Логин",d.auth.login)+
            (!d.auth.shop?row("store","Подключить магазин","Выбрать для обмена и копирования","chooseShop"):"")+
            row("plus","Добавить устройство","Выдать код на 5 минут","device")+
            row("team","Устройства","Просмотр и отключение","devices")+row("cloud","Резервные копии","","backups")+
            row("history","Войти заново","Если срок сеанса истёк","auth","login")+
            row("team","Восстановить доступ","По резервному коду","auth","recover"))+
            button("Выйти из аккаунта","logout","","full"):
        box(row("plus","Создать аккаунт","Подключить магазин","auth","register")+
            row("team","Войти","Логин и код с другого устройства","auth","login")+
            row("history","Восстановить доступ","По резервному коду","auth","recover")))+
        note("Для другого логина добавьте отдельный аккаунт. Переход между сохранёнными аккаунтами доступен без пароля на этом устройстве.");
}
function recovery() {
    const alphabet="23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    return Array.from(crypto.getRandomValues(new Uint8Array(20)),b=>alphabet[b%32]).join("");
}
function codeModal(title,value,market=false) {
    modal(title,'<div class="code" id="code">'+esc(value)+'</div>'+cta("Скопировать код","copyCode")+
        note("Одноразовый код действует пять минут. "+(market?"Передайте его одному помощнику.":"Введите на своём втором устройстве. Никому не передавайте."))+
        (market?button("Скопировать ссылку помощника","copyLink","","full"):button("Отозвать код","revoke","","full")));
}
function authForm(type) {
    const secret=type==="login"?null:recovery();
    const d=Vault.data;
    modal(({login:"Вход",register:"Создать аккаунт",recover:"Восстановить доступ"})[type],
        field("Логин","login",d.bound||"","text",'required minlength="3" maxlength="40" autocapitalize="none" autocorrect="off"')+
        (type==="register"?nameField(d.name,"Название магазина"):field(secret?"Резервный код или код поддержки":"Код устройства","code","","text",'required autocomplete="off"'))+
        mark("Синхронизировать магазин и фото с моими устройствами через сервер","sync",d.exchange?.enabled??true)+
        mark("Автоматически сохранять резервные копии на сервере","autoBackup",d.autoBackup)+note("Общие данные магазина, в том числе выручка и контакты, будут доступны его участникам. Профиль и реквизиты QR останутся здесь.")+
        (secret?(type==="recover"?note("Остальные устройства и помощники будут отключены. Старый код перестанет действовать."):"")+
            note("Запишите новый резервный код отдельно от телефона. Он нужен для восстановления доступа.")+
            '<div class="code" id="code">'+secret+'</div>'+link("Скопировать код","copyCode")+mark("Я сохранил код","saved"):""),async f=>{
            const login=f.login.trim().toLowerCase();
            check((!d.bound||d.bound===login)&&!Object.entries(Vault.accounts()).some(([k,v])=>k!==Vault.slot&&v===login),
                "Проверьте выбранный аккаунт. Для нового логина нажмите «Добавить аккаунт»");
            check(!secret||f.saved,"Сначала сохраните резервный код");
            if(type==="recover")check(!active(d.store).some(m=>m.teamId),"Завершите смены или войдите по коду устройства");
            const result=await Network.api(type,{login,device:iosBrowser()||navigator.standalone?"Мерч-хаб iOS":"Мерч-хаб Web",...(secret?{recovery:secret}:{}),
                ...(type==="register"?{shop:f.name.trim()}:{code:f.code.toUpperCase().replace(/\s/g,"")})},"POST",null);
            await Vault.change(d=>{
                d.backupShop=d.auth?.shop||d.backupShop||d.exchange?.shop;
                d.auth=result;d.accessKey=result.accessKey;d.autoBackup=!!f.autoBackup;
                d.exchange??=Exchange.initial();
                d.exchange.enabled=!!f.sync;
                if(d.bound!==login)d.base=null;
                d.bound=login;
                if(f.name)d.name=f.name.trim();
            },{mark:false});
            try{await connect();}catch(e){toast(e.message);}
            go("account");setTimeout(syncAll,100);
        },type==="register"?"Подтвердить регистрацию":"Войти");
}
async function connect(choice="") {
    const {auth,exchange,backupShop}=Vault.data;
    const me=await Network.api("me");
    const key=auth.shop||exchange?.shop||backupShop||choice;
    // Never pick a destination by list order when several shops are available.
    const shop=key?me.shops.find(x=>x.id===key):me.shops.length===1?me.shops[0]:null;
    check(shop,"Выберите магазин в разделе «Мой аккаунт»");
    if(auth.shop!==shop.id)await Vault.change(d=>{
        check(d.auth?.token===auth.token&&d.auth.login===me.login,"Изменился аккаунт");
        if(d.auth.shop)return false;
        d.auth.shop=shop.id;d.backupShop=shop.id;
    },{mark:false});
    return me;
}
function backupPage(s,d) {
    return head("Резервные копии","more")+
        box(row("down","Сохранить в файл","С фотографиями и очередью продаж","export")+
            row("history","Восстановить из файла","Копия магазина или JSON с Android","import"))+
        section("Сервер")+(d.auth?box(row("cloud","Сохранить на сервер","Без фото, реквизитов QR и профиля","upload")+
            row("history","Восстановить версию","До 20 последних копий","versions")+
            row("settings","Автокопирование на сервер",d.autoBackup?"Включено · отключить":"Выключено · включить","auto")+
            note(d.backed?"Сохранено "+day(d.backed)+" · "+clock(d.backed):"Копий с этого устройства пока нет")):
            box(row("team","Войти или зарегистрироваться","Устройства и облачные копии","account")))+
        (Network.notice?note(Network.notice):"")+
        note("iOS может удалить локальные данные. Храните свежую копию в «Файлах» или на другом устройстве. Файл содержит открытые данные магазина.")+
        note("Копии без фото доступны участникам магазина. При открытом приложении и наличии сети изменения сохраняются примерно раз в минуту. Если обмен приостановлен, копируется магазин с этого устройства.")+
        note("До завершения обмена не удаляйте приложение и не очищайте данные сайта.");
}
function confirmImport(copy,revision) {
    const d=Vault.data,rev=d.rev;
    const options=d.auth?
        note("Аккаунт "+d.auth.login+" · "+d.name+". При обмене копия объединится с данными на сервере. Изменения будут видны участникам магазина.")+
        mark("Синхронизировать магазин и фото после восстановления","sync",d.exchange?.enabled??true)+
        mark("Автоматически сохранять резервные копии на сервере","autoBackup",d.autoBackup):
        note("До входа в аккаунт копия сохранится только здесь.");
    modal("Заменить магазин?",note(copy.name+" · товаров "+copy.store.products.length+" · чеков "+copy.store.receipts.length)+
        note("Копия заменит данные на устройстве. Сначала сохраните неотправленные изменения в файл. Настройки оплаты по QR сбросятся.")+
        button("Сначала скачать текущий магазин","export","","full")+options+
        mark("Подтверждаю замену данных","confirm"),async f=>{
            check(f.confirm&&rev===Vault.data.rev,"Проверьте данные и подтвердите замену заново");
            await Vault.restore(copy,revision,d.auth?{sync:!!f.sync,autoBackup:!!f.autoBackup}:{});
            go("home");setTimeout(syncAll,100);
        },"Восстановить");
}
function productionPage(s) {
    return head("Производство","more")+cta("Записать тираж","run")+
        section("Тиражи")+box(visible(s.production).slice().reverse().map(r=>row("box",r.name+" × "+r.quantity,
            day(r.date)+" · "+cash(money(r.cost))+" · "+r.materials,"archiveItem","production",r.id)).join("")||note("Готовый тираж пополнит склад"))+
        section("Типографии",link("Добавить","supplier"))+box(visible(s.suppliers).map(r=>row("shelves",r.name,r.contact,"supplier",r.id)).join("")||note("Контакты и услуги"))+
        section("Коллекты",link("Добавить","order"))+box(visible(s.orders).map(r=>row("clock",r.name,r.status+" · "+day(r.deadline),"order",r.id)).join("")||note("Совместные заказы"));
}
const kinds={products:"Товар",markets:"Маркет",shelves:"Полка",production:"Тираж",suppliers:"Типография",orders:"Коллект"};
const archiveButton=(kind,k)=>button("Архивировать или удалить","archiveItem",kind,"link danger",k);
function archivePage(s) {
    return head("Архив","more")+box(Object.keys(kinds).map(key=>s[key].filter(r=>r.archived).map(r=>
        row("archive",r.name,kinds[key],"archiveItem",key,r.id)).join("")).join("")||note("Архив пуст"));
}
async function profileAction(a,k,x) {
    const d=Vault.data,s=d.store;
    switch(a) {
    case "install":installInfo();break;
    case "update":{
        const reg=await navigator.serviceWorker?.getRegistration();
        check(reg,"Сначала подключитесь к интернету");
        await reg.update();toast(reg.waiting||reg.installing?"Версия готовится к следующему запуску":"Обновлений нет");break;
    }
    case "customTheme":modal("Своя тема",field("Тема Android в формате JSON","palette","","file",'accept=".json,application/json" required')+
        link("Сохранить образец","savePalette"),async f=>{
            check(f.palette.size<=16384,"Файл больше 16 КБ");
            const {name,dark,accent,background,card}=JSON.parse(await f.palette.text());
            check(typeof name==="string"&&name.trim()&&name.length<=36&&typeof dark==="boolean"&&
                [accent,background,card].every(c=>typeof c==="string"&&/^#[a-f0-9]{6}$/i.test(c)),"Проверьте название и цвета");
            const ink=dark?"#f3f5fa":"#101319";
            for(const color of [card,background])check(contrast(color,ink)>=7&&contrast(color,accent)>=3.4,"Недостаточный контраст");
            await Vault.change(d=>{d.palette={name,dark,accent,background,card};d.theme="custom";},{mark:false});
        },"Применить");break;
    case "savePalette":download("merch-theme.json",new Blob([JSON.stringify(d.palette||
        {name:"Моя тема",dark:false,accent:"#215743",background:"#f4f5f0",card:"#ffffff"},null,2)],{type:"application/json"}));break;
    case "prefs":
        modal("Магазин",nameField(d.name)+field("Имя продавца","profile",d.profile)+
            field("Мало товара, шт.","low",s.lowThreshold??5,"number",'min="0"')+
            select("Тема","theme",[["auto","Как в системе"],["light","Светлая"],["dark","Тёмная"],["berry","Сливовая"],...(d.palette?[["custom",d.palette.name]]:[])],d.theme)+
            select("График на главной","graph",[["","В дни маркетов"],["always","Всегда"],["off","Не показывать"]],d.graph),
            f=>commit((s,d)=>{
                check(f.name.trim()&&f.name.trim().length<=64,"Укажите название до 64 символов");
                Object.assign(d,{name:f.name.trim(),theme:f.theme,profile:f.profile.trim(),graph:f.graph});
                s.lowThreshold=number(f.low);
            }));break;
    case "recipient":
        modal("Оплата по QR",mark("Включить экспериментальную функцию","active",d.transfer)+
            field("Телефон +7","phone",d.transfer?.phone?.slice(1),"tel",'placeholder="900 000 00 00"')+
            select("Банк получателя","bank",[["Т-Банк","Т-Банк"],["Сбер","Сбер"]],d.transfer?.bank)+field("Имя для сверки","name",d.transfer?.name)+
            note("Реквизиты будут видны покупателям и помощникам. Поступление проверяйте вручную. Отключение удалит реквизиты с телефона."),
            f=>commit((s,d)=>{
                const phone="7"+f.phone.replace(/\D/g,"").replace(/^[78](?=\d{10}$)/,"");
                check(!f.active||(/^79\d{9}$/.test(phone)&&f.name.trim()&&f.name.trim().length<=40),"Проверьте номер и имя");
                d.transfer=f.active?{phone,bank:f.bank,name:f.name.trim()}:null;
                for(const m of active(s))if(m.webTeam)m.webTeam.recipientDirty=true;
            }));break;
    case "auth":authForm(k);break;
    case "logout":ask("Выйти из аккаунта?","Данные на этом телефоне останутся. Автокопирование приостановится до входа.",async()=>{
        check(!active(s).some(m=>m.teamId),"Завершите совместную работу");
        try{await Network.api("devices/"+d.auth.device,null,"DELETE");}catch(e){if(e.code!=="login_required")throw e;}
        await Vault.change(x=>{x.auth=null;},{mark:false});
    });break;
    case "device":codeModal("Добавить устройство",(await Network.api("code",{})).code);break;
    case "copyCode":case "copyLink":await navigator.clipboard.writeText(a==="copyCode"?el("code").textContent:helperURL);toast("Скопировано");break;
    case "revoke":await Network.api("code",null,"DELETE");hide();toast("Код отозван");break;
    case "chooseShop":{
        const me=await Network.api("me");
        const key=d.exchange?.shop||d.backupShop;
        const shops=me.shops.filter(x=>!key||key===x.id);
        check(shops.length,"Нет доступа к магазину");
        modal("Подключить магазин",note("Участникам выбранного магазина будут доступны данные при синхронизации и копировании.")+
            box(shops.map(x=>row("store",x.name,"Подключить","bindShop",x.id)).join("")));
        break;
    }
    case "bindShop":await connect(k);hide();render();setTimeout(syncAll,100);break;
    case "devices":{
        const me=await connect();
        modal("Устройства",me.devices.map(r=>me.device===r.id?line(r.name,"Это устройство"):
            row("team",r.name,day(r.seen*1000)+" · отключить","disconnect",r.id)).join(""));break;
    }
    case "disconnect":ask("Отключить устройство?","Для нового входа понадобится код.",async()=>{await Network.api("devices/"+k,null,"DELETE");});break;
    case "export":download("merch-hub-"+date()+".json",new Blob([JSON.stringify(Vault.snapshot(true))],{type:"application/json"}));break;
    case "import":
        check(!Vault.outstanding(s),"Сначала завершите общую смену и закройте чеки");
        modal("Копия магазина",field("Выберите JSON","file","","file",'accept=".json,application/json" required'),async f=>{
            check(f.file.size<150*1024*1024,"Файл больше 150 МБ");
            const raw=JSON.parse(await f.file.text());
            confirmImport(Vault.validate(raw.snapshot||raw),null);
        },"Проверить");break;
    case "auto":{
        await Vault.change(x=>{x.autoBackup=!x.autoBackup;},{mark:false});
        render();
        if(Vault.data.autoBackup)setTimeout(syncAll,100);
        break;
    }
    case "upload":case "versions":{
        await connect();
        const known=await Network.api(Network.snapshots(Vault.data));
        if(a==="versions")modal("Версии магазина",known.versions.map(v=>row("cloud","№ "+v.revision+" · "+day(v.created*1000),
            clock(v.created*1000)+" · "+Math.ceil(v.bytes/1024)+" КБ","restore",String(v.revision))).join("")||note("Пока нет копий"));
        else ask("Сохранить копию?",(known.revision&&known.revision!==d.base?"На сервере есть другая версия. ":"")+
            "Копия № "+(known.revision+1)+" будет доступна участникам магазина. Фото, профиль и реквизиты QR останутся на устройстве.",
            async()=>{await Network.backup(known.revision);return "Копия сохранена";},"Сохранить");
        break;
    }
    case "restore":{
        const data=await Network.api(Network.snapshots(d)+"/"+k);
        confirmImport(Vault.validate(data.snapshot),data.revision);break;
    }
    case "supplier":case "order":{
        const kind=a==="supplier"?"suppliers":"orders";
        const r=k?by(kind,k):{};
        modal(kinds[kind],nameField(r.name)+(a==="supplier"?field("Что печатается","what",r.what)+field("Контакт","contact",r.contact)+field("Беседа ВК","vk",r.vk):
            field("Типография","supplier",r.supplier)+field("Участников","participants",r.participants||0,"number",'min="0"')+
            field("Дедлайн","deadline",r.deadline,"date")+field("Макеты или ссылки","layouts",r.layouts)+
            select("Статус","status",["Идёт набор","В производстве","Завершён"].map(t=>[t,t]),r.status))+(k?archiveButton(kind,k):""),
            f=>commit(s=>{if(k)Object.assign(get(s[kind],k),f);else s[kind].push({id:id(),...f});}));break;
    }
    case "run":modal("Готовый тираж",select("Товар","p",visible(s.products).map(p=>[p.id,p.name]))+
        field("Количество","qty",1,"number",'min="1" required')+amount("Себестоимость единицы, ₽","cost","",true)+
        field("Материалы","materials")+field("Дата","date",date(),"date","required"),f=>commit(s=>{
            const p=get(s.products,f.p),quantity=number(f.qty);
            stock(p,p.stock+quantity);p.cost=money(f.cost)/100;
            s.production.push({id:id(),productId:p.id,name:p.name,quantity,cost:p.cost,date:f.date,materials:f.materials});
        }),"Добавить на склад");break;
    case "archiveItem":modal(kinds[k],note(by(k,x).name)+button(by(k,x).archived?"Восстановить":"В архив","toggleArchive",k,"primary full",x)+
        button("Удалить навсегда","delete",k,"danger full",x));break;
    case "toggleArchive":case "delete":{
        const remove=async()=>{
            await commit(s=>{
                const r=get(s[k],x);
                if(k==="products")check(!held(s,x)&&!Book.onShelf(s,x)&&!s.markets.some(m=>!closed(m)&&find(m.goods,x))&&
                    !s.supplies.some(t=>t.state==="draft"&&find(t.lines,x))&&![s,...s.markets].some(c=>find(c.cart?.lines,x)||c.parked?.some(t=>find(t.cart,x))),
                    "Товар есть в сборке, чеке или на полке");
                if(k==="markets")check(!reserved(r),"Завершите маркет или снимите резерв");
                if(k==="shelves")check(!balance(r)&&!s.supplies.some(t=>t.shelfId===x&&["draft","reserved"].includes(t.state)),"Есть товары или открытая поставка");
                if(a==="delete")s[k]=s[k].filter(item=>item!==r);else r.archived=!r.archived;
            },null,k==="products"&&a==="delete"?{images:{[x]:null}}:{});
            go(screen==="archive"?"archive":Object.keys({products:1,shelves:1,markets:1}).includes(k)?k:"production");
        };
        if(a==="delete")ask("Удалить навсегда?","Запись нельзя будет восстановить. История продаж сохранится.",remove,"Удалить");
        else await remove();break;
    }
    default:return false;
    }
    return true;
}

function contrast(a,b) {
    const lum=color=>color.slice(1).match(/../g).reduce((total,hex,i)=>{
        const c=parseInt(hex,16)/255;
        return total+[.2126,.7152,.0722][i]*(c<=.04045?c/12.92:((c+.055)/1.055)**2.4);
    },.05);
    const ratio=lum(a)/lum(b);
    return Math.max(ratio,1/ratio);
}
function applyTheme(d) {
    const root=document.documentElement,p=d.theme==="custom"&&d.palette;
    root.dataset.theme=p?(p.dark?"dark":"light"):d.theme;
    for(const k of ["bg","card","brand","on"])root.style.removeProperty("--"+k);
    if(p){
        root.style.setProperty("--bg",p.background);
        root.style.setProperty("--card",p.card);
        root.style.setProperty("--brand",p.accent);
        root.style.setProperty("--on",contrast(p.accent,"#ffffff")>=4.5?"#fff":"#101319");
    }
}
