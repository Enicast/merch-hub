"use strict";

const $=id=>document.getElementById(id);
const sheet=$("sheet");
const h=value=>String(value??"").replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const money=kop=>Math.floor(kop/100).toLocaleString("ru-RU")+(kop%100?","+String(kop%100).padStart(2,"0"):"")+" ₽";
const clock=stamp=>new Date(stamp).toLocaleTimeString("ru-RU",{hour:"2-digit",minute:"2-digit"});
const paths={
    bag:"M4 8h16l1 13H3L4 8ZM8 9V6a4 4 0 0 1 8 0v3",
    chat:"M20 15a9 9 0 1 0-15 3l-1 4 5-2a9 9 0 0 0 11-5ZM8 11h.2M12 11h.2M16 11h.2",
    user:"M12 12a4.5 4.5 0 1 0 0-9 4.5 4.5 0 0 0 0 9ZM4 21a8 7 0 0 1 16 0Z",
    search:"M16 16l5 5M18 10.5a7.5 7.5 0 1 1-15 0 7.5 7.5 0 1 1 15 0Z",
    close:"M6 6l12 12M18 6 6 18",plus:"M5 12h14M12 5v14",minus:"M5 12h14",
    remove:"M4 6h16M9 6V3h6v3m-9 0 1 15h10l1-15m-8 4v7m4-7v7",
    pay:"M5 5h14q2 0 2 2v10q0 2-2 2H5q-2 0-2-2V7q0-2 2-2ZM3 10h18M7 15h3",
    cash:"M2 5h20v14H2zM15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0ZM5 12h.2M19 12h.2",
    qr:"M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h3m-3 0v3m3 0h4m-7 4h3m4-1v1",
    transfer:"M3 8h17l-5-5M21 16H4l5 5", check:"m4 12 5 5 11-11",
    share:"M12 14V2m-5 5 5-5 5 5M6 10H4v11h16V10h-2",
    right:"m9 6 6 6-6 6",up:"M12 20V4m-7 7 7-7 7 7",back:"m15 6-6 6 6 6",
    bookmark:"M6 4q0-1 1-1h10q1 0 1 1v17l-6-4-6 4z",edit:"M4 16 16 4l4 4L8 20l-5 1zM13 7l4 4"
};
function icon(key) {
    return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${paths[key]}"/></svg>`;
}
const button=(action,label,cls="",value="",name="",disabled=false)=>
    `<button type="button" class="${cls}" data-action="${action}" data-value="${h(value)}"${name?' aria-label="'+h(name)+'"':""}${disabled?" disabled":""}>${label}</button>`;
let tab="sales", zone="", view="", transfer=null, muted="", notice="", cartBusy=false;
let shellReady=false, working=false, leaving=false, syncing=false, refreshAgain=false, toastTimer, syncTimer;
let online=navigator.onLine, denied=false, joining=false, newCode=false;
const data=()=>Ledger.data;
const message=e=>e?.name==="Error" ? e.message : "Запись не сохранена. Проверьте свободное место.";
const photo=item=>item?.photo && Object.hasOwn(Ledger.photos,item.id) ? Ledger.photos[item.id] : "";
function picture(item) {
    const img=photo(item);
    return img ? `<img alt="" loading="lazy" src="data:image/jpeg;base64,${h(img)}">` :
        `<span class="placeholder">${icon("bag")}</span>`;
}
function say(text) {
    const toast=$("toast");
    (sheet.open ? sheet : document.body).append(toast);
    toast.textContent=text;
    toast.hidden=false;
    clearTimeout(toastTimer);
    toastTimer=setTimeout(()=>toast.hidden=true,3300);
}
function closeView() {
    if (sheet.contains($("toast"))) document.body.append($("toast"));
    sheet.close();
    sheet.replaceChildren();
    view="";
    transfer=null;
    document.body.classList.remove("modal");
}
function modal(title,body,foot="",action="",back="close") {
    const scroll=sheet.querySelector(".details")?.scrollTop||0;
    if (sheet.contains($("toast"))) document.body.append($("toast"));
    sheet.innerHTML=`<div class="top"><h2 class="grow">${h(title)}</h2>${action}
        ${button(back,icon(back==="close"?"close":"back"),"circle","",back==="close"?"Закрыть":"Назад")}</div>
        <div class="details">${body}</div>${foot?'<div class="bottom">'+foot+'</div>':""}`;
    if (!sheet.open) sheet.showModal();
    document.body.classList.add("modal");
    sheet.querySelector(".details").scrollTop=scroll;
}
function highlight(action,label) {return button(action,label,"primary");}
function how() {
    view="how";
    modal("Как подготовиться",`<ol class="guide">
        <li>Откройте ссылку в Safari. Нажмите «Поделиться» и «На экран Домой». Если есть переключатель «Открыть как веб-приложение», включите его.</li>
        <li>Запустите «Мерч-хаб» с новой иконки. Пока есть интернет, введите имя и код, который покажет автор.</li>
        <li>В разделе «Смена» дождитесь отметки «Готово без сети». Работайте через ту же иконку, не очищайте данные сайта.</li>
        <li>Когда появится связь, откройте кассу и дождитесь отправки всех чеков перед выходом.</li>
        </ol>`,highlight("close","Понятно"));
}
function schedule(delay=6000) {
    clearTimeout(syncTimer);
    if (data() && !data().blocked && !leaving) syncTimer=setTimeout(sync,delay);
}
function report(err) {
    if (!err.status) return "Нет связи · чеки остаются на телефоне";
    if (err.status===429) return "Пауза отправки. Повторим автоматически";
    if (err.status===507) return "На сервере нет места. Сообщите автору";
    if (err.status===400 || err.status===409) return "Чек не принят. Проверьте очередь с автором";
    return "Сервер недоступен · чеки сохранены на телефоне";
}
function onlineAgain() {
    online=true;
    notice="";
    muted="";
}
async function sync() {
    const start=data();
    if (!start || start.blocked || denied || leaving || document.hidden) return;
    if (syncing) {refreshAgain=true;return;}
    syncing=true;
    statusBar();
    try {
        const ack=[];
        for (const ticket of start.pending.slice(0,30)) {
            await Ledger.request(ticket.kind?"demand":"sale",ticket,start);
            ack.push(ticket.request);
        }
        const state=await Ledger.request("state/0",null,start);
        if (!Array.isArray(state.items) || !state.items.length || state.ended) throw new Error("Смена недоступна");
        if (data()?.token!==start.token) return;
        const changed=!!ack.length || JSON.stringify(start.state)!==JSON.stringify(state);
        if (changed || Date.now()-start.last>60000) {
            await Ledger.write(d=>{
                Desk.requireValue(d.token===start.token,"Смена изменилась");
                if (d.last!==start.last) {refreshAgain=true;return;}
                Desk.apply(d,state,ack);
            });
        }
        onlineAgain();
        if (changed) render();
        if (data()?.pending.length) refreshAgain=true;
        if (state.version===2) {
            const count=()=>state.items.filter(p=>photo(p)).length;
            const expected=state.items.filter(p=>p.photo).length;
            if (count()<expected && data()?.token===start.token) {
                try {
                    const {photos}=await Ledger.request("photos",null,start);
                    if (data()?.token!==start.token) return;
                    await Ledger.write(d=>Desk.requireValue(d.token===start.token,"Смена изменилась"),photos);
                    render();
                } catch {notice="Не все фото загружены. Продажи доступны";}
            }
            if (data()?.token===start.token && shellReady) {
                await Ledger.request("ready",{seen:state.items.length,images:count(),
                    deals:state.deals.length,pending:data().pending.length},start);
            }
        }
    } catch (e) {
        if (data()?.token!==start.token) return;
        if ([401,403,404,410].includes(e.status)) {
            denied=true;
            await Ledger.write(d=>{if (d.token===start.token) d.blocked=true;}).catch(()=>{});
            closeView();
            render();
        } else {
            online=false;
            notice=e.name==="Error" && !e.status ? e.message : report(e);
        }
    } finally {
        syncing=false;
        statusBar();
        schedule(refreshAgain?300:online?6000:10000);
        refreshAgain=false;
    }
}
async function enter(event) {
    event.preventDefault();
    if (joining || !shellReady) return;
    const name=$("name").value.trim();
    const code=$("code").value.toUpperCase().replace(/[\s-]/g,"");
    const error=$("joinError");
    error.hidden=true;
    try {
        Desk.requireValue(name && /^[2-9A-HJ-NP-Z]{12}$/.test(code),"Укажите имя и 12 знаков кода маркета.");
        joining=true;
        $("submitJoin").disabled=true;
        $("submitJoin").textContent="Подключаемся…";
        const last=data(), body={name,code,version:2};
        if (last) body.room=last.room;
        navigator.storage?.persist?.().catch(()=>{});
        const auth=await Ledger.request("assist",body,null);
        $("code").value="";
        await Ledger.write(d=>{
            Desk.requireValue(!d || d.room===auth.room,"Чеки другого маркета остались на этом телефоне");
            if (!d) return Desk.session(name,auth);
            d.name=name;
            d.token=auth.token;
            d.blocked=false;
        },last?undefined:{});
        denied=false;
        newCode=false;
        $("cancelRejoin").hidden=true;
        tab="sales";
        onlineAgain();
        render();
        await sync();
    } catch (e) {
        error.textContent=e.status===401?"Код истёк или уже использован. Попросите у автора новый.":
            e.message==="different_market"?"Нужен новый код того же маркета.":
            e.status===409?"На смене уже 12 помощников. Обратитесь к автору.":
            e.status===429?"Слишком много попыток. Подождите несколько минут.":
            e.name==="Error" && !e.status?e.message:"Не удалось подключиться. Для первого входа нужен интернет.";
        error.hidden=false;
    } finally {
        joining=false;
        $("submitJoin").disabled=false;
        $("submitJoin").textContent="Открыть кассу";
    }
}

function statusBar() {
    const d=data();
    if (!d || d.blocked || denied || newCode) return;
    if (!online && !notice) notice=report({});
    const pending=d.pending.length;
    const net=$("network");
    net.className=!online || pending ? "warn":"";
    net.innerHTML=`<i></i>${pending?"К отправке · "+pending:!online?"Без сети":syncing && !d.state?"Загрузка…":"В сети"}`;
    net.setAttribute("aria-label",net.textContent+". Синхронизировать");
    const warning=notice || (!shellReady?"Проверяем файлы для работы без сети":"");
    $("alert").hidden=!warning || muted===warning;
    $("alert").innerHTML=`<span class="grow">${h(warning)}</span>${button("mute",icon("close"),"circle",warning,"Скрыть предупреждение")}`;
    if (tab==="shift") showShift();
    if (view==="queue") queue();
    $("sendBtn").disabled=!online || working || !d.state;
    $("message").placeholder=online?"Сообщение":"Для чата нужен интернет";
    if (!d.state) $("grid").innerHTML=`<p class="empty">Загружаем товары…<br>Для начала смены нужна связь.</p>${button("sync","Повторить","secondary")}`;
}

const tabs=[["sales","bag","Касса"],["chat","chat","Чат"],["shift","user","Смена"]];
function render() {
    const d=data();
    const blocked=d && (d.blocked || denied);
    $("join").hidden=!!d && !newCode;
    $("desk").hidden=!$("join").hidden;
    if (!$("join").hidden) {
        $("boot").textContent=newCode?"Введите новый код того же маркета. Чеки останутся на этом телефоне.":
            !shellReady?"Подготовка кассы…":"Первый вход требует интернета";
        if (!d) {
            for (const id of ["market","who","zones","grid","messages","shift","receipt","alert"]) $(id).replaceChildren();
            $("name").value=$("code").value=$("message").value=$("query").value="";
        }
        return;
    }
    $("market").textContent=blocked?"Доступ закрыт":d.state?.name || "Подключение";
    $("who").textContent="Помощник · "+d.name;
    $("network").hidden=!!blocked;
    $("dock").hidden=!!blocked;
    for (const [id] of tabs) $(id).hidden=tab!==id || !!blocked;
    if (blocked) {
        if (sheet.open && view!=="queue" && view!=="confirm") closeView();
        $("alert").hidden=true;
        $("shift").hidden=false;
        $("shift").innerHTML=`<section class="panel"><h2>Попросите новый код</h2>
            <p>Для продолжения нужен код этого же маркета. На телефоне осталось записей к отправке: ${d.pending.length}.</p>
            ${highlight("rejoin","Ввести новый код")}
            ${d.pending.length?button("queue","Проверить очередь","link"):button("forget","Забыть смену","link danger")}</section>`;
        return;
    }
    $("send").hidden=tab!=="chat";
    $("receipt").hidden=tab!=="sales" || !d.state;
    const messages=d.state?.messages||[];
    const unread=messages.at(-1)?.id>d.seen && tab!=="chat";
    document.querySelector("nav").innerHTML=tabs.map(([id,glyph,label])=>
        button("tab",icon(glyph)+label+(id==="chat"&&unread?"<i></i>":""),tab===id?"selected":"",id)).join("");
    if (d.state) {
        if (tab==="sales") catalog();
        if (tab==="chat") {
            $("messages").innerHTML=messages.length ? messages.map(m=>`<article><b>${h(m.name)}</b>
                <time>${clock(m.time*1000)}</time><p>${h(m.text)}</p></article>`).join("") :
                '<p class="empty">Здесь можно написать автору и другим помощникам.</p>';
            if (messages.at(-1)?.id>d.seen) {
                Ledger.write(v=>{v.seen=messages.at(-1).id;}).catch(e=>say(message(e)));
                window.scrollTo(0,document.documentElement.scrollHeight);
            }
        }
        if (view==="transfer" && transfer?.recipient && transfer.recipient!==JSON.stringify(d.state.transfer)) {
            transfer=null;
            view="cart";
            say("Автор изменил настройки QR. Проверьте способ оплаты.");
        }
        if (view==="cart") showCart();
    }
    statusBar();
}
function catalog() {
    const d=data(), items=d.state.items, left=Desk.stock(d);
    const query=$("query").value.toLocaleLowerCase("ru").trim();
    const zones=[...new Set(items.map(x=>x.zone).filter(Boolean))];
    const chips=$("zones");
    chips.hidden=!zones.length;
    const x=chips.scrollLeft;
    chips.innerHTML=["",...zones].map(key=>button("zone",h(key||"Все"),zone===key?"selected":"",key)).join("");
    chips.scrollLeft=x;
    const inCart=new Map(d.cart.lines.map(l=>[l.id,l.quantity]));
    const bin=$("grid"), fragment=document.createDocumentFragment();
    for (const item of items) {
        const {id,name,priceKop}=item;
        if ((zone && zone!==item.zone) || (query && !name.toLocaleLowerCase("ru").includes(query))) continue;
        const n=inCart.get(id)||0, count=left.get(id), exhausted=count<=0;
        const card=document.createElement("article");
        card.className="tile"+(n?" picked":"");
        const old=document.getElementById("p-"+id)?.querySelector(".pic img");
        const details=`<span class="pic">${old?"":picture(item)}${n?'<b>× '+n+'</b>':""}</span>
            <span class="desc"><strong>${h(name)}</strong><b>${money(priceKop)}</b>
            <small class="${count<=2?"low":""}">${exhausted?"Закончился":"Осталось "+count+" шт."}</small></span>`;
        card.innerHTML=button("plus",details,"product",id,"Добавить · "+name,n>=count)+
            (n?stepper(id,n,count,true):exhausted?(
                d.state.version===2?button("demand","Спросили +1","want",id):""):
                button("plus",icon("plus"),"quick",id,"В чек · "+name));
        card.id="p-"+id;
        if (old) card.querySelector(".pic").prepend(old);
        fragment.append(card);
    }
    bin.replaceChildren(fragment);
    if (!bin.childElementCount) bin.innerHTML='<p class="empty">Товаров не найдено</p>';
    const total=Desk.quote(d);
    $("receipt").innerHTML=total.count?button("cart",`<span>${icon("bag")} Чек · ${total.count} шт.</span><span>${money(total.due)} ${icon("right")}</span>`,"primary check"):
        d.drafts.length?button("drafts",icon("bookmark")+"Отложено · "+d.drafts.length,"secondary"):"";
}
function stepper(id,n,max,grid=false) {
    return `<div class="step">${button("minus",icon("minus"),"",id,"Уменьшить количество",!grid && n<=1)}
        ${button("quantity",n,"unit",id,"Количество · "+n)}
        ${button("plus",icon("plus"),"",id,"Увеличить количество",n>=max)}</div>`;
}
function showShift() {
    const d=data(), s=d.state, count=s?.items.length||0;
    const photos=s?.items.filter(p=>p.photo)||[];
    const missing=photos.filter(p=>!photo(p)).length;
    const ready=shellReady && count && !missing;
    const orders=s?.board||[];
    const labels={drawing:"В работе",ready:"Готов",pickup:"Можно выдать",delivered:"Выдан"};
    $("shift").innerHTML=`<h2>Моя смена</h2><section class="panel">
        <h3>${ready?"Готово без сети":!count?"Нужна загрузка товаров":missing?"Загружаем фото":"Проверьте подключение"}</h3>
        <p>Товаров — ${count} · Фото — ${photos.length-missing} из ${photos.length}<br>
        Последний обмен — ${d.last?clock(d.last):"ожидается"}</p>
        ${d.pending.length?button("queue","К отправке · "+d.pending.length+icon("right"),"link"):"<p>Все чеки отправлены</p>"}
        ${button("sync",syncing?"Идёт обмен…":"Обновить сейчас","secondary","","",syncing)}
        <p class="hint">Для отправки чеков откройте кассу с интернетом. Не очищайте данные сайта и не меняйте браузер до конца смены.</p></section>
        ${orders.length?`<h2>Скетчи</h2><section class="panel">${orders.map(r=>`<div class="order"><b>№ ${r.number}</b><span class="grow">${labels[r.status]}</span>
            ${r.status==="pickup"?button("pickup","Выдать","pill",r.id,"",!online):""}</div>`).join("")}</section>`:""}
        ${d.drafts.length?button("drafts","Отложено · "+d.drafts.length,"link"):""}
        ${button("leave","Завершить смену","link danger")}`;
}
function showCart() {
    const d=data(), c=d.cart, q=Desk.quote(d);
    if (!q.count) {closeView();return;}
    view="cart";
    const selected=Desk.method(d), payment=d.state.transfer ? [2,3,1] : [2,1];
    const labels=["","Наличные","Перевод","QR"];
    const rows=q.rows.map(({line,item,available,amount,ok,discount})=>`<section class="line">
        <div class="row"><div class="thumb">${picture(item)}</div>
        <div class="grow"><strong>${h(item?.name||"Товар недоступен")}</strong>
        <small class="${ok?"":"low"}">Доступно ${available} шт.</small></div>
        <div class="subtotal"><b>${money(amount)}</b>${discount?'<small class="saving">−'+money(discount)+'</small>':""}</div></div>
        <div class="row"><span class="price grow">${money(line.priceKop)} / шт.</span>
        ${stepper(line.id,line.quantity,available)}
        ${button("remove",icon("remove"),"circle",line.id,"Убрать · "+item?.name)}</div></section>`).join("");
    const cash=c.method===1?`<div class="cash">
        ${button("cashEdit",(c.cash===null?"Указать полученную сумму":"Получено "+money(c.cash))+icon("edit"),"cashEdit")}
        <div class="bills">${[50,100,500,1000,2000,5000].map(v=>button("bill",v,c.cash===v*100?"selected":"",v)).join("")}</div>
        ${q.change<0 && c.cash>0?`<div class="row actions">
            ${button("split","Остаток переводом","link","2")}
            ${d.state.transfer?button("split","QR на остаток","link","3"):""}</div>`:""}
        ${q.change>=0?`<b class="saving">${q.change===0?"Без сдачи":"Сдача "+money(q.change)}</b>`:""}</div>`:"";
    const controls=`<div class="row actions">${button("close",icon("plus")+"Добавить товар","link")}
        ${button("clear","Очистить","link quiet")}</div>
        <div class="row"><h3>Оплата</h3><span class="operator">${icon("user")}${h(d.name)}</span></div>
        <div class="methods">${payment.map(i=>button("method",icon(["","cash","transfer","qr"][i])+labels[i],selected===i?"selected":"",i)).join("")}</div>${cash}`;
    const pay=selected===3?"Показать QR":selected===2?"Подтвердить перевод":"Записать продажу";
    const foot=`${q.saving?'<b class="saving">Скидка по акции −'+money(q.saving)+'</b>':""}
        ${!q.valid?'<b class="low">Проверьте остатки и количество</b>':q.change<0?
            '<b class="low">Не хватает '+money(-q.change)+' · в выручку '+money(q.due)+'</b>':""}
        <div class="row total"><strong>Итого</strong><span class="grow">${q.count} шт.</span><b>${money(q.due)}</b></div>
        ${button("pay",pay,"primary","","",!q.valid || cartBusy)}`;
    modal("Новая продажа",rows+controls,foot,button("park","Отложить","pill"));
}

function amountEditor(key) {
    const d=data(), cash=!key;
    const line=d.cart.lines.find(l=>l.id===key);
    const max=cash?0:Desk.stock(d).get(key);
    if (!cash && max<1) return say("Товар закончился. Уберите его из чека.");
    const back=view==="cart"?"cart":"close";
    view=cash?"cashEdit":"quantity";
    modal(cash?"Наличные":"Количество",
        `<form id="numberForm"><label for="number">${cash?"Получено от покупателя, ₽":h(d.state.items.find(p=>p.id===key).name)}</label>
        <input id="number" inputmode="${cash?"decimal":"numeric"}" maxlength="16" enterkeyhint="done"
            value="${cash?(d.cart.cash===null?"":d.cart.cash/100):line.quantity}">
        ${button("preset",cash?"Без сдачи":"Весь остаток · "+max+" шт.","link",cash?"":max)}
        <button class="primary">Готово</button></form>`,"","",back);
    $("number").focus();
    $("number").select();
    $("numberForm").onsubmit=async e=>{
        e.preventDefault();
        const value=$("number").value.trim().replace(",",".");
        try {
            await change(c=>{
                if (cash) {
                    Desk.requireValue(!value || /^\d{1,14}(\.\d{1,2})?$/.test(value),"Укажите сумму в рублях");
                    const [rub,cents=""]=value.split(".");
                    c.cart.cash=value?Number(rub)*100+Number(cents.padEnd(2,"0")):null;
                    Desk.requireValue(c.cart.cash<=1e15,"Укажите меньшую сумму");
                } else {
                    Desk.requireValue(/^\d+$/.test(value) && Number(value)>0,"Введите целое число больше нуля");
                    Desk.quantity(c,key,Number(value));
                }
            });
            if (back==="cart") showCart();
            else closeView();
        } catch (e) {say(message(e));}
    };
}
function showTransfer(rest=0) {
    const d=data();
    transfer=Desk.prepare(d,rest);
    const recipient=transfer.selected===3 ? d.state.transfer : null;
    view="transfer";
    modal("Перевод",`<div class="transfer"><h1>${money(transfer.balance)}</h1>
        ${transfer.cashKop?`<b>Наличные ${money(transfer.cashKop)} · всего ${money(transfer.due)}</b>`:""}
        ${recipient ? `<canvas id="qr" hidden aria-label="QR для перевода автору"></canvas>
        <b>${h(recipient.bank)} · ${h(recipient.name)}</b><p>${h(recipient.phone.replace(/^7(...)(...)(..)(..)$/, "+7 $1 $2 $3 $4"))}</p>`:
        "<p>Перевод по реквизитам автора</p>"}
        <p>Попросите автора проверить поступление денег.</p></div>`,
        highlight("received","Деньги получены"),"","cart");
    if (recipient && transfer.balance) {
        try {
            const code=qrcode(0,"M");
            code.addData(Desk.payLink(Ledger.base,recipient,transfer.balance),"Byte");
            code.make();
            const n=code.getModuleCount(), canvas=$("qr"), ctx=canvas.getContext("2d");
            canvas.width=canvas.height=(n+8)*6;
            ctx.fillStyle="#fff";ctx.fillRect(0,0,canvas.width,canvas.height);
            ctx.fillStyle="#000";
            for(let y=0;y<n;y++) for(let x=0;x<n;x++) if(code.isDark(y,x)) ctx.fillRect((x+4)*6,(y+4)*6,6,6);
            canvas.hidden=false;
        } catch {say("QR недоступен. Используйте номер телефона.");}
    }
}
async function change(fn) {
    const d=data();
    Desk.requireValue(!cartBusy && d && !d.blocked && !denied && !leaving,"Проверьте смену");
    await Ledger.write(v=>{
        Desk.requireValue(v?.token===d.token && v.cart.id===d.cart.id && !v.blocked,"Проверьте текущий чек");
        fn(v);
    });
    render();
}
async function complete() {
    if (cartBusy) return;
    const d=data(), snapshot=JSON.stringify(d.cart), paid=transfer;
    cartBusy=true;
    try {
        await Ledger.write(v=>{
            Desk.requireValue(v?.token===d.token && !denied && JSON.stringify(v.cart)===snapshot,"Чек изменился");
            Desk.record(v,paid);
        });
        closeView();
        render();
        say(online?"Продажа записана":"Продажа сохранена на телефоне");
        schedule(150);
    } finally {cartBusy=false;}
}
function confirmView(title,detail,label,action,key="",back="close") {
    view="confirm";
    modal(title,"<p>"+h(detail)+"</p>",button(action,label,"primary",key),"",back);
}
async function forget(leavingToken=null) {
    await Ledger.write(d=>{
        Desk.requireValue(d && !d.pending.length,"В очереди остались чеки");
        Desk.requireValue(leavingToken ? d.token===leavingToken && !d.cart.lines.length && !d.drafts.length :
            d.blocked || denied, "Смена изменилась в другой вкладке");
        return null;
    });
    reset();
}
function reset() {
    zone=muted=notice="";
    tab="sales";
    denied=newCode=false;
    $("cancelRejoin").hidden=true;
    closeView();
    render();
}
async function leave() {
    const d=data();
    if (leaving || !d) return;
    Desk.requireValue(!d.pending.length && !d.drafts.length && !d.cart.lines.length,"Сначала завершите чеки");
    if (syncing) return say("Идёт обмен. Повторите через несколько секунд.");
    leaving=true;
    try {
        await Ledger.request("leave",{},d);
        await forget(d.token);
    } catch {say("Для выхода проверьте соединение и повторите попытку.");}
    finally {leaving=false;schedule();}
}
function drafts() {
    Desk.requireValue(!data().cart.lines.length,"Сначала завершите или отложите текущий чек");
    view="drafts";
    modal("Отложенные чеки",`<p>Только на этом телефоне. Товар ещё не списан.</p>`+
        data().drafts.map(c=>{
            const q=Desk.quote(data(),c);
            const summary=q.rows.map(r=>h(r.item?.name)+" × "+r.line.quantity).join(", ");
            return `<div class="row line">${button("resume",`<strong>${money(q.due)}</strong><small>${summary}</small>`,"grow draft",c.id)}
                ${button("deleteDraft",icon("remove"),"circle",c.id,"Удалить чек")}</div>`;
        }).join(""));
}
function queue() {
    view="queue";
    const d=data();
    modal("К отправке",d.pending.map(t=>{
        const q=t.cart?Desk.quote(d,{lines:t.cart}):null;
        const rows=q?q.rows.map(r=>h(r.item?.name)+" × "+r.line.quantity).join(", "):"Спросили товар";
        return `<article class="line"><strong>${clock(t.time)} · ${q?money(q.due)+" · "+(t.cashKop?"Наличные "+money(t.cashKop)+" + ":"")+h(t.payment==="СБП"?"Перевод":t.payment)+(t.cashKop?" "+money(q.due-t.cashKop):""):"Спрос"}</strong>
            <small>${rows}</small></article>`;
    }).join("")||"<p>Все чеки отправлены</p>",highlight("close","Готово"));
}
async function sendChat(event) {
    event.preventDefault();
    const text=$("message").value.trim();
    if (working || !text || !online || !data()?.state) return;
    working=true;
    statusBar();
    try {
        await Ledger.request("chat",{text,request:Desk.id()});
        if ($("message").value.trim()===text) $("message").value="";
        await sync();
    } catch {say("Сообщение не отправлено. Проверьте связь.");}
    finally {working=false;statusBar();}
}
async function action(key,value) {
    const d=data();
    switch(key) {
        case "how": return how();
        case "close": return closeView();
        case "sync": return sync();
        case "mute": muted=value;return statusBar();
        case "rejoin":
            newCode=true;
            $("name").value=d.name;
            $("joinError").hidden=true;
            $("cancelRejoin").hidden=false;
            return render();
        case "cancelRejoin":
            newCode=false;
            $("cancelRejoin").hidden=true;
            $("code").value="";
            return render();
        case "forget":
            return confirmView("Забыть смену?","Корзина и отложенные чеки на этом телефоне будут удалены.","Забыть","forgetNow");
        case "forgetNow": return forget();
        case "queue": return queue();
        case "tab":
            tab=value;
            window.scrollTo(0,0);
            return render();
        case "zone": zone=value;return catalog();
        case "cart":
            transfer=null;
            return showCart();
        case "plus":
        case "minus":
        case "remove":
            return change(v=>{
                const n=v.cart.lines.find(l=>l.id===value)?.quantity||0;
                Desk.quantity(v,value,key==="remove"?0:n+(key==="plus"?1:-1));
                if (!v.cart.lines.length) v.cart=Desk.cart();
            });
        case "quantity": return amountEditor(value);
        case "cashEdit": return amountEditor("");
        case "preset": $("number").value=value;return;
        case "bill": return change(v=>{v.cart.cash=Number(value)*100;});
        case "method":
            await change(v=>{if (v.cart.method!==Number(value)) v.cart.cash=null;v.cart.method=Number(value);});
            if (value==="3" && data().state.transfer && Desk.quote(data()).valid) showTransfer();
            if (value==="1") sheet.querySelector(".cash")?.scrollIntoView({block:"nearest"});
            return;
        case "split": return showTransfer(Number(value));
        case "pay":
            if (Desk.method(d)!==1) return showTransfer();
            return complete();
        case "received": return complete();
        case "park":
            await change(Desk.park);
            return say("Чек отложен на этом телефоне");
        case "drafts": return drafts();
        case "resume":
            await change(v=>Desk.resume(v,value));
            tab="sales";
            render();
            return showCart();
        case "deleteDraft": return confirmView("Удалить чек?","Товары не будут списаны.","Удалить","deleteNow",value,"drafts");
        case "deleteNow":
            await change(v=>{v.drafts=v.drafts.filter(c=>c.id!==value);});
            return data().drafts.length?drafts():closeView();
        case "clear": return confirmView("Очистить чек?","Все позиции будут убраны из чека.","Очистить","clearNow","","cart");
        case "clearNow":
            await change(v=>{v.cart=Desk.cart();});
            return closeView();
        case "demand":
            await change(v=>{v.pending.push({kind:"ask",product:value,time:Date.now(),request:Desk.id()});});
            schedule(200);
            return say("Спрос записан");
        case "pickup":
            return confirmView("Выдать скетч № "+d.state.board.find(x=>x.id===value).number+"?",
                "Передайте работу после подтверждения сервера.","Подтвердить выдачу","give",value);
        case "give":
            if (working) return;
            working=true;
            try {
                await Ledger.request("give",{id:value});
                closeView();
                say("Выдача подтверждена");
                await sync();
            } catch {say("Проверьте статус выдачи у автора.");}
            finally {working=false;}
            return;
        case "leave":
            Desk.requireValue(!d.pending.length,"Дождитесь отправки всех чеков");
            Desk.requireValue(!d.drafts.length && !d.cart.lines.length,"Сначала завершите или удалите все чеки");
            return confirmView("Завершить смену?","Для нового подключения понадобится код автора.","Завершить","leaveNow");
        case "leaveNow": return leave();
    }
}

let hold, held=false;
function stopHold() {clearTimeout(hold);}
document.addEventListener("pointerdown",e=>{
    stopHold();
    held=false;
    const b=e.target.closest(".step button");
    if (!b || !["plus","minus"].includes(b.dataset.action) || b.disabled) return;
    const {action:key,value}=b.dataset;
    const id=data()?.cart.id;
    function repeat() {
        const c=data()?.cart;
        const n=c?.lines.find(l=>l.id===value)?.quantity||0;
        if (!c || c.id!==id || n<=0 || (key==="minus" && n<=1) ||
            (key==="plus" && n>=Desk.stock(data()).get(value))) return;
        held=true;
        action(key,value).catch(()=>stopHold());
        hold=setTimeout(repeat,115);
    }
    hold=setTimeout(repeat,440);
});
for (const event of ["pointerup","pointercancel","scroll","blur"]) window.addEventListener(event,stopHold,true);
document.addEventListener("click",e=>{
    const button=e.target.closest("button[data-action]");
    if (!button || button.disabled) return;
    if (held && ["plus","minus"].includes(button.dataset.action)) {held=false;return;}
    action(button.dataset.action,button.dataset.value).catch(err=>say(message(err)));
});
sheet.addEventListener("cancel",e=>{e.preventDefault();closeView();});
sheet.addEventListener("click",e=>{if (e.target===sheet && e.clientY<sheet.getBoundingClientRect().top) closeView();});
$("glass").innerHTML=icon("search");
$("query").oninput=catalog;
$("how").innerHTML=icon("share")+'<span class="grow"><b>Как добавить на iPhone</b><small>Для работы без сети сделайте это до входа</small></span>'+icon("right");
$("how").hidden=!!navigator.standalone || matchMedia("(display-mode: standalone)").matches;
if (navigator.standalone===false) $("enter").before($("how"));
$("enter").insertAdjacentHTML("afterend",'<button id="cancelRejoin" class="link" data-action="cancelRejoin" hidden>Назад</button>');
$("sendBtn").innerHTML=icon("up");
$("enter").onsubmit=enter;
$("send").onsubmit=sendChat;
$("code").oninput=e=>{
    const el=e.target;
    if (el.selectionStart===el.value.length) el.value=el.value.toUpperCase().replace(/[\s-]/g,"").slice(0,12).replace(/(.{4})(?=.)/g,"$1 ");
};
window.addEventListener("online",()=>schedule(0));
window.addEventListener("offline",()=>{online=false;notice=report({});statusBar();});
async function reload() {
    const prev=data();
    try {
        await Ledger.read();
        if (prev?.rev!==data()?.rev) {
            if (prev?.token!==data()?.token || prev?.cart.id!==data()?.cart.id) closeView();
            if (!data()) reset(); else {denied=!!data().blocked;render();}
        }
        schedule(0);
    } catch(e) {say(message(e));}
}
if (Ledger.channel) Ledger.channel.onmessage=reload;
document.addEventListener("visibilitychange",()=>{stopHold();if (!document.hidden) reload();});
window.addEventListener("pageshow",e=>{if (e.persisted) reload();});
async function boot() {
    try {
        await Ledger.read();
        if (data()) {render();schedule(0);}
        await Promise.race([Ledger.install(),new Promise((_,reject)=>setTimeout(()=>reject(new Error("Касса не загружена полностью.")),18000))]);
        shellReady=true;
        if (data()) schedule(0);
        $("submitJoin").disabled=false;
        $("boot").textContent="Первый вход требует интернета";
        statusBar();
    } catch {
        notice="Для автономной работы откройте ссылку с интернетом в обычной вкладке Safari и обновите страницу.";
        $("boot").textContent=notice;
        statusBar();
    }
}
boot();
