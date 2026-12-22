"use strict";
let calendar=false,rankMoney=true,chatText="";
const marketRow=m=>row("markets",m.name,[day(m.date),m.city,closed(m)?"Итоги":live(m)?"Идёт торговля":reserved(m)?"В сборке":m.accepted?"Принята":m.submitted?"Подана":"Заявка"].filter(Boolean).join(" · "),"market",m.id);
function marketsPage(s) {
    const all=visible(s.markets).sort((a,b)=>a.date.localeCompare(b.date));
    const [year,month]=mainDate.split("-").map(Number);
    const start=new Date(year,month-1,1);
    const days=new Date(year,month,0).getDate();
    let cal="";
    if(calendar) {
        const cells=Array((start.getDay()+6)%7).fill("<span></span>");
        for(let i=1;i<=days;i++) {
            const key=date(new Date(year,month-1,i));
            cells.push(button(i,"calDay",key,(key===mainDate?"active ":"")+(all.some(m=>m.date===key)?"marked":"")));
        }
        cal=box('<div class="between">'+round("Предыдущий месяц","back","prevMonth")+
            '<b>'+start.toLocaleDateString("ru-RU",{year:"numeric",month:"long"})+'</b>'+round("Следующий месяц","right","nextMonth")+
            '</div><div class="calendar">'+"Пн Вт Ср Чт Пт Сб Вс".split(" ").map(d=>'<small>'+d+'</small>').join("")+cells.join("")+'</div>');
    }
    const list=calendar?all.filter(m=>m.date===mainDate):all;
    return head("Маркеты","",round("Новый маркет","plus","newMarket"))+
        active(s).map(m=>cta("Открыть кассу · "+esc(m.name),"sell",m.id)).join("")+
        pair(chip("Список","cal","list",!calendar),chip("Календарь","cal","calendar",calendar))+cal+
        box(list.map(marketRow).join("")||note("Событий пока нет"))+cta("Добавить маркет","newMarket")+helper;
}
function editMarket(m={}) {
    modal(m.id?"Изменить маркет":"Новый маркет",nameField(m.name)+field("Город","city",m.city)+
        field("Дата маркета","date",m.date||mainDate,"date","required")+field("Заявка до","deadline",m.deadline,"date")+
        amount("Аренда стола, ₽","rent",m.tableCost)+mark("Заявка подана","submitted",m.submitted)+
        mark("Заявка принята","accepted",m.accepted)+mark("Стол оплачен","paid",m.paid),async f=>{
            const key=m.id||id();
            await commit(s=>{
                const target=m.id?get(s.markets,key):{id:key,goods:[],marketState:"draft",notes:[],deals:[]};
                check(f.name.trim()&&!closed(target),"Проверьте название и статус");
                Object.assign(target,{name:f.name.trim(),city:f.city,date:f.date,deadline:f.deadline,submitted:!!f.submitted,
                    accepted:!!f.accepted,paid:!!f.paid,tableCost:money(f.rent)/100,tableKop:money(f.rent)});
                if(!m.id)s.markets.push(target);
            });
            go("market",key);
        });
}
function liveHero(s,m) {
    const r=report(s,m),minutes=Math.max(0,Math.ceil((m.endsAt-Date.now())/60000)),w=m.webTeam;
    return '<div class="hero compact">'+button("До "+clock(m.endsAt)+" · "+Math.floor(minutes/60)+" ч "+minutes%60+" мин","timer","","link")+
        '<strong>'+cash(r.revenue)+'</strong><span>'+r.count+' чек. · '+r.units+' шт.</span>'+chart(r.checks)+'</div>'+
        (m.unmatched?.length?note("Смена закрылась на сервере. На телефоне сохранены неотправленные операции. Сверьте чеки и остатки."):"")+
        (w?link("Команда · "+(w.pending.length?"К отправке "+w.pending.length:w.stockDirty?"Передаём товары":"Чеки отправлены"),"team"):"");
}
function marketPage(s) {
    const m=cur();
    const meta=head(m.name,"markets",closed(m)?"":round("Изменить","edit","editMarket"))+note([m.city,day(m.date)].filter(Boolean).join(" · "));
    if(closed(m))return meta+cta("Итоги маркета","results")+button("Чеки","checks","","full")+archiveButton("markets",mid);
    if(live(m)&&m.syncOwner&&!m.teamId)return meta+liveHero(s,m)+note("Общая смена открыта на другом устройстве. Для работы за этим столом войдите помощником.")+helper+button("Чеки","checks","","full");
    if(live(m))return meta+liveHero(s,m)+cta("Открыть кассу маркета","sell",mid)+box(
        row("team","Код маркета","Помощники и чат","team")+row("edit","Скетчи","Очередь и оплата","sketch")+
        row("box","Остатки","Пополнить ассортимент","inventory")+row("history","Чеки","Продажи и исправления","checks")+
        row("chart","Касса","Сверка и отчёт","results"))+button("Завершить маркет","closeMarket","","full");
    const goods=m.goods||[];
    return meta+box(line("Заявка",m.accepted?"Принята":m.submitted?"Подана":m.deadline?"До "+day(m.deadline):"Не подана")+
        line("Стол",cash(money(m.tableCost))+(m.paid?" · Оплачен":"")))+section("Пометки",link("Добавить","addNote"))+
        box((m.notes||[]).map(n=>button((n.done?"✓ ":"○ ")+esc(n.text),"note",n.id,"row")).join("")||note("Добавьте дела для этого маркета"))+
        section("Сборка",link(goods.length?"Изменить состав":"Собрать мерч","pack"))+
        (goods.length?box(goods.map(r=>button(photo(get(s.products,r.id),true)+'<span class="grow">'+esc(r.name)+' × '+r.quantity+
            '</span>'+(r.packed?icon("check"):"○"),"packed",r.id,"row")).join("")):cta("Собрать мерч","pack"))+
        (reserved(m)?note("Упаковано "+goods.filter(r=>r.packed).length+" из "+goods.length)+
            pair(button("Зоны","zones"),button("Акции","deals"))+cta("Начать маркет","start")+link("Снять резерв","release"):
            goods.length?cta("Зарезервировать","pack"):"")+archiveButton("markets",mid);
}
function inventory(s) {
    const m=cur();
    return head("Остатки","currentMarket",round("Создать товар","plus","newProduct"))+cta("Добавить товары","addGoods")+
        box(m.goods.map(r=>line(r.name+" · взяли "+r.quantity,"Продано "+(r.sold||0)+" · осталось "+left(r))).join(""))+
        note("Отрицательное значение означает продажу сверх резерва. Сверьте остаток при закрытии.")+
        button("Завершить маркет","closeMarket","","full");
}
const marketChange=fn=>commit((s,d)=>fn(get(s.markets,mid),s,d));
function deals(m) {
    modal("Акции",(m.deals||[]).map(t=>row("close",t.title,t.units+" за "+cash(t.amount)+" · удалить","removeDeal",t.id)).join("")+
        note("Выберите тег товаров одной цены. Каждая позиция участвует только в одной акции.")+
        select("Тег","tag",store().tags.map(t=>[t.id,t.name]))+field("Штук в наборе","n","3","number",'min="2" max="100" required')+
        amount("Цена набора, ₽","value","",true),f=>marketChange((m,s)=>{
            const ids=m.goods.filter(g=>get(s.products,g.id).tagIds?.includes(f.tag)).map(r=>r.id);
            check(ids.length,"Нет товаров с этим тегом");
            const base=money(get(s.products,ids[0]).price),n=number(f.n),total=money(f.value);
            check(ids.every(k=>money(get(s.products,k).price)===base&&!m.deals?.some(t=>t.ids.includes(k)))&&total<base*n,
                "Проверьте цены, скидку и пересечение акций");
            (m.deals??=[]).push({id:id(),title:get(s.tags,f.tag).name,ids,units:n,base,amount:total});
        }),"Добавить акцию");
}
function receiptsPage(s) {
    const list=s.receipts.filter(r=>screen==="history"||r.marketId===mid);
    return head(screen==="history"?"История продаж":"Чеки",screen==="history"?"more":"currentMarket")+
        box(list.slice().reverse().map(r=>row("history",(r.void?"Возврат · ":"")+(r.sketchId?"Скетч № "+r.sketchNumber:"Чек № "+(r.number||"–"))+
            " · "+cash(r.totalKop),day(r.time)+" · "+clock(r.time)+" · "+(r.seller||"Автор"),"receipt",r.id)).join("")||note("Пока нет чеков"));
}
function receipt(r) {
    const m=find(store().markets,r.marketId),correct=screen==="checks"&&m&&live(m)&&!m.teamId&&!r.void&&!r.sketchId;
    modal("Продажа · "+cash(r.totalKop),note(day(r.time)+" · "+clock(r.time)+" · "+(r.seller||"Автор"))+
        r.lines.map(l=>line(l.name+" × "+l.quantity,cash(l.priceKop*l.quantity-(l.discountKop||0)))).join("")+
        (r.discountKop ?line("Скидка",cash(r.discountKop)):"")+(r.cashKop?line("Наличные",cash(r.cashKop)):"")+
        line(r.payment==="СБП"?"Перевод":r.payment||"Итого",cash(r.totalKop-(r.cashKop||0)))+
        (r.void?note("Возвращено"):"")+(correct?pair(button("Исправить чек","correct",r.id),button("Вернуть чек","reverse",r.id)):""));
}
function resultsPage(s) {
    const m=cur(),r=report(s,m),metric=rankMoney?"amount":"quantity";
    const demand=Object.values(m.webDemand||{});
    for(const [key,events] of Object.entries(m.demand||{}))
        for(const asked of Object.values(events))if(asked)demand.push(key);
    return head(closed(m)?"Итоги маркета":"Касса","currentMarket")+note(m.name)+
        '<div class="hero"><small>Прибыль</small><strong>'+cash(r.profit)+'</strong>'+chart(r.checks)+'</div>'+
        stats([["Выручка",cash(r.revenue)],["Средний чек",cash(r.average)],["Чеков",r.count],["Продано",r.units+" шт."]])+
        section("Выручка")+box(line("Товары",cash(r.revenue-r.sketch))+line("Скетчи",cash(r.sketch))+line("Наличные",cash(r.cash))+
        line("Безналичные",cash(r.bank))+(m.counted!=null?line("Расхождение",cash(m.counted-(m.float||0)-r.cash)):"")+
        (live(m)?link("Сверить кассу","countCash"):""))+section("Расходы",live(m)?link("Добавить","expense"):"")+
        box(line("Себестоимость",cash(r.cost))+line("Аренда стола",cash(r.table))+(m.expenses||[]).map((e,i)=>
            live(m)?row("edit",e.name,cash(e.amountKop),"expense",String(i)):line(e.name,cash(e.amountKop))).join(""))+
        section("Лидеры продаж")+pair(chip("По выручке","rank","money",rankMoney),chip("По количеству","rank","n",!rankMoney))+
        box(r.top.sort((a,b)=>b[metric]-a[metric]).map(t=>line(t.name+" × "+t.quantity,cash(t.amount))).join("")||note("Продаж пока нет"))+
        (r.hours.length?section("Продажи по часам")+box(r.hours.map(([hr,amount])=>line(hr+":00",cash(amount))).join("")):"")+
        (demand.length?section("Спросили после распродажи")+box([...new Set(demand)].map(k=>line(find(m.goods,k)?.name,demand.filter(v=>v===k).length)).join("")):"")+
        (closed(m)?box(m.goods.map(g=>line(g.name,"Вернули "+g.returned)).join("")+note(m.adjustmentNote||"")):"")+
        cta("Поделиться отчётом","shareReport")+(live(m)?button("Завершить маркет","closeMarket","","full"):"");
}
function sketchPage() {
    const m=cur(),jobs=m.sketches||[];
    return head("Скетчи","currentMarket",round("Новый скетч","plus","newSketch"))+
        stats([["Получено",cash(sum(jobs,j=>j.paid))],["Осталось выдать",jobs.filter(j=>!j.delivered).length]])+
        box(jobs.map(j=>row("edit","№ "+j.number+" · "+j.brief,[j.due,({pickup:"Можно выдать",drawing:"В работе",ready:"Ожидает оплаты",delivered:"Выдан"})[Book.status(j)],
            cash(j.paid)+" из "+cash(j.price)].filter(Boolean).join(" · "),"job",j.id)).join("")||note("Добавьте пожелания и примите предоплату"))+
        cta("Новый скетч","newSketch");
}
function jobForm(j) {
    const locked=j?.delivered;
    const methods=select("Способ оплаты","method",[["Наличные","Наличные"],["СБП","Перевод"]]);
    modal(j?"Скетч № "+j.number:"Новый скетч",
        (j?note(j.brief+" · "+j.due)+line("Осталось оплатить",cash(j.price-j.paid)):
            nameField("","Что нарисовать")+field("К какому времени","due")+amount("Стоимость, ₽","price","",true))+
        (!j||j.price>j.paid?amount("Получено сейчас, ₽","pay")+methods+note("Укажите фактически полученные деньги."):"")+
        (!locked?mark("Готов к выдаче","ready",j?.ready):note("Выдан"))+
        (j&&Book.status(j)==="pickup"?cta("Выдать скетч","give",j.id):""),locked?null:f=>marketChange((m,s)=>{
            const jobs=m.sketches??=[];
            const r=j?get(jobs,j.id):{id:id(),number:jobs.length+1,brief:f.name.trim(),due:f.due,price:money(f.price),paid:0};
            check(r.number<=500&&r.brief&&!r.delivered,"Проверьте заказ");
            if(!j)jobs.push(r);
            if(money(f.pay))Book.pay(s,m,r,money(f.pay),f.method);
            r.ready=!!f.ready;
            if(m.webTeam)m.webTeam.boardDirty=true;
        }));
}
function teamPage() {
    const m=cur(),w=m.webTeam,state=Network.rooms.get(m.teamId);
    if(!Vault.data.auth)return head("Команда","currentMarket")+note("Войдите или создайте аккаунт, чтобы получить код маркета.")+cta("Мой аккаунт","account");
    return head("Команда","currentMarket",round("Обновить","history","sync"))+
        (w?box(line("К отправке",w.pending.length)+line("Последний обмен",state?.lastSync?clock(state.lastSync):"Ожидание")+
            note(state?.error||"Дождитесь отправки всех чеков перед выходом.")):note("Помощнику будут доступны товары маркета, цены, миниатюры, акции, статусы скетчей и реквизиты QR при включённой функции."))+
        cta("Создать код","invite")+(w?section("Помощники")+box((state?.helpers||[]).map(h=>
            row("team",h.name,"Очередь · "+(h.ready?.pending??"нет данных")+" · отключить","kick",h.id)).join("")||note("Никто не подключён"))+
            section("Чат")+box((state?.messages||[]).slice(-50).map(msg=>'<p><b>'+esc(msg.name)+'</b><br>'+esc(msg.text)+'</p>').join("")+
            field("Сообщение","chat",chatText,"text",'id="chat" maxlength="400"')+link("Отправить","message"))+
            button("Завершить совместную работу","endTeam","","full"):"");
}

// The cart ID survives restart. Payment confirmation must refer to this exact cart.
const context=()=>mid?cur():store();
function cartData() {
    return Book.register(store(),mid?cur():null,context().cart,Vault.data.transfer);
}
function changeCart(fn) {
    return commit((s,d)=>{
        const ctx=current(s);
        ctx.cart??=Desk.cart();
        const data=Book.register(s,mid?ctx:null,ctx.cart,d.transfer);
        fn(ctx.cart,data,ctx);
    });
}
async function pick(k) {
    await changeCart((c,data)=>{
        Desk.quantity(data,k,(find(c.lines,k)?.quantity||0)+1);
    });
    render();
}
function cartModal() {
    const data=cartData(),c=data.cart;
    if(!c?.lines.length){hide();render();return;}
    const offer=Desk.quote(data),active=Desk.method(data);
    const choice=(n,t)=>chip(t,"method",String(n),active===n);
    modal("Чек · "+cash(offer.due),offer.rows.map(({line:l,item,amount,ok,discount})=>
        box('<div class="between"><b>'+esc(item.name)+'</b><b>'+cash(amount)+'</b></div>'+
            '<div class="between">'+link(cash(l.priceKop)+" / шт.","price",l.id)+
            '<div class="step">'+button("−","less",l.id)+link(l.quantity,"price",l.id)+button("+","plus",l.id)+'</div></div>'+
            (discount?note("Скидка "+cash(discount)):"")+(!ok?note("Проверьте количество"):""))).join("")+
        pair(button("Добавить товар","dismiss"),button("Отложить","park"))+
        section("Оплата")+chips(choice(2,"Перевод")+choice(1,"Наличные")+(data.state.transfer?choice(3,"QR"):""))+
        (active===1?amount("Получено, ₽","cash",c.cash==null?"":c.cash/100)+
            '<div class="bills">'+[50,100,500,1000,2000,5000].map(n=>chip(n,"billCash",String(n),n*100===c.cash)).join("")+
            '</div><div id="change"></div>':"")+
        (offer.saving?line("Скидка по акции",cash(offer.saving)):"")+line("Итого · "+offer.count+" шт.",cash(offer.due))+
        link("Очистить чек","clearCart"),async f=>{
            if(active===1){await cashInput(f.cash);return finishSale(null,c.id);}
            bankModal(0);
        },active===1?"Записать продажу":active===3?"Показать QR":"Подтвердить перевод");
    if(active===1)cashHint(c.cash==null?"":c.cash/100);
}
let typing;
function typedCash(value) {
    clearTimeout(typing);
    const key=context().cart.id;
    typing=setTimeout(()=>{
        if(!el("sheet").open||!el("change")||context().cart?.id!==key)return;
        cashInput(value).catch(warn);
    },280);
}
function cashInput(v) {
    clearTimeout(typing);
    return changeCart(c=>{c.cash=v===""?null:money(v);});
}
function cashHint(v) {
    const data=cartData(),q=Desk.quote(data),area=el("change");
    if(!area)return;
    try {
        const n=v===""?q.due:money(v);
        area.innerHTML=n>=q.due?line("Сдача",cash(n-q.due)):
            note("Не хватает "+cash(q.due-n)+" · при записи наличными в выручку "+cash(q.due))+
            (n>0?button("Остаток переводом","split","2","full")+(data.state.transfer?button("QR на остаток","split","3","full"):""):"");
    }catch{area.textContent="Проверьте сумму";}
}
function bankModal(rest) {
    const data=cartData(),proof=Desk.prepare(data,rest),key=data.cart.id;
    confirming=proof;
    const r=proof.selected===3&&data.state.transfer;
    modal("Перевод · "+cash(proof.balance),(proof.cashKop?line("Наличные",cash(proof.cashKop)):"")+
        (r?'<canvas id="qr"></canvas>'+line(r.bank,r.phone)+note(r.name):"")+
        note("Проверьте поступление в банке. Сканирование не означает оплату.")+
        button("Назад к чеку","cart","","full"),()=>finishSale(proof,key),"Деньги получены");
    if(r) {
        const code=qrcode(0,"M");
        code.addData(Desk.payLink(Network.base,r,proof.balance),"Byte");code.make();
        const n=code.getModuleCount(),canvas=el("qr"),ctx=canvas.getContext("2d");
        canvas.width=canvas.height=(n+8)*6;
        ctx.fillStyle="white";ctx.fillRect(0,0,canvas.width,canvas.height);ctx.fillStyle="black";
        for(let y=0;y<n;y++)for(let x=0;x<n;x++)if(code.isDark(y,x))ctx.fillRect((x+4)*6,(y+4)*6,6,6);
    }
}
async function finishSale(proof,key) {
    await commit((s,d)=>{
        const ctx=current(s);
        check(ctx.cart.id===key&&(!proof||proof===confirming),"Чек изменился");
        Book.checkout(s,mid?ctx:null,ctx.cart,d.transfer,proof,d.profile||"Автор");
    });
    confirming=null;
    if(mid&&cur().webTeam)Network.sync(mid).then(refresh).catch(()=>{networkWarning=true;refresh();});
    return "Продажа записана";
}
function parked() {
    modal("Отложенные чеки",(context().parked||[]).map(r=>'<div class="between">'+
        link(r.cart.map(l=>by("products",l.id).name+" × "+l.quantity).join(", "),"resume",r.id)+round("Удалить","close","drop",r.id)+'</div>').join(""));
}
function closeForm(m) {
    check(!m.teamId,"Сначала завершите совместную работу в команде");
    check(!m.cart?.lines.length&&!m.parked?.length,"Завершите или удалите отложенные и открытые чеки");
    modal("Завершение маркета",note("Проверьте фактический возврат на склад и расходы. После закрытия изменить продажи нельзя.")+
        (m.sketches?.some(j=>!j.delivered)?note("Есть невыданные скетчи. После закрытия очередь станет недоступна."):"")+
        m.goods.map(g=>field(g.name+" · по учёту "+left(g),"r"+g.id,Math.max(0,left(g)),"number",'min="0" required')).join("")+
        field("Причина расхождения","reason")+amount("Аренда, ₽","rent",m.tableCost??0,true)+
        line("Прибыль с текущими расходами",cash(report(store(),m).profit))+link("Проверить расходы","results"),
        async f=>{
            await marketChange((m,s)=>{
                m.tableKop=money(f.rent);m.tableCost=m.tableKop/100;
                Book.close(s,m,new Map(m.goods.map(g=>[g.id,f["r"+g.id]])),f.reason.trim());
            });
            go("results");
        },"Подтвердить и закрыть");
}
async function marketAction(a,k,x) {
    const m=mid?cur():null;
    switch(a) {
    case "cal":calendar=k==="calendar";render();break;
    case "calDay":mainDate=k;render();break;
    case "nextMonth":case "prevMonth":{
        const t=new Date(mainDate+"T12:00:00");t.setDate(1);t.setMonth(t.getMonth()+(a==="nextMonth"?1:-1));mainDate=date(t);render();break;
    }
    case "currentMarket":go("market",mid);break;
    case "newMarket":editMarket();break;
    case "editMarket":editMarket(m);break;
    case "addNote":modal("Дело",nameField(),f=>marketChange(m=>{(m.notes??=[]).push({text:f.name,id:id(),done:false});}));break;
    case "note":await marketChange(m=>{const n=get(m.notes,k);n.done=!n.done;});render();break;
    case "pack":chooseGoods("pack",m);break;
    case "addGoods":chooseGoods("add",m);break;
    case "packed":check(reserved(m),"Сначала зарезервируйте товары");await marketChange(m=>{
        const r=get(m.goods,k);r.packed=!r.packed;
    });render();break;
    case "release":await marketChange(m=>{m.marketState="draft";m.goods.forEach(r=>r.packed=false);});render();break;
    case "zones":modal("Зоны",note("Назовите зоны для фильтрации кассы, например «Стол» и «Стенд».")+
        m.goods.map(r=>field(r.name,r.id,m.zones?.[r.id],"text",'maxlength="32"')).join(""),f=>marketChange(m=>{
            m.zones=Object.fromEntries(m.goods.map(g=>[g.id,f[g.id].trim()]).filter(p=>p[1]));
        }));break;
    case "deals":deals(m);break;
    case "removeDeal":await marketChange(m=>{m.deals=m.deals.filter(t=>t.id!==k);});deals(cur());break;
    case "start":case "timer":
        modal(a==="timer"?"Изменить время":"Начать маркет",field("До какого времени","end",live(m)?clock(m.endsAt):"19:00","time","required")+
            note("Цены и акции закрепляются на время продаж. Таймер не закрывает кассу."),async f=>{
                const end=new Date(date()+"T"+f.end).getTime();
                await marketChange((m,s)=>{if(live(m))m.endsAt=end;else Book.start(s,m,end);});
                go("sell",mid);
            },live(m)?"Сохранить":"Открыть кассу");
        break;
    case "pin":await marketChange(m=>{m.pins=m.pins?.includes(k)?m.pins.filter(v=>v!==k):[...(m.pins||[]),k];});render();break;
    case "ask":await marketChange(m=>Book.ask(m,k));toast("Запрос учтён");break;
    case "direct":go("sell");await pick(k);cartModal();break;
    case "pick":await pick(k);break;
    case "cart":cartModal();break;
    case "method":await changeCart(c=>{c.method=+k;});cartModal();break;
    case "billCash":await cashInput(k);cartModal();break;
    case "split":await cashInput(formData().cash);bankModal(+k);break;
    case "sideLess":case "sidePlus":
        await changeCart((c,data)=>Desk.quantity(data,k,get(c.lines,k).quantity+(a==="sidePlus"?1:-1)));
        render();break;
    case "less":case "plus":
        await changeCart((c,data)=>Desk.quantity(data,k,get(c.lines,k).quantity+(a==="plus"?1:-1)));
        render();cartModal();break;
    case "price":{
        const l=get(context().cart.lines,k),max=Desk.stock(cartData()).get(k);
        modal(by("products",k).name,field("Количество","n",l.quantity,"number",'min="0" max="'+Math.max(0,max)+'" required')+
            link("Весь остаток · "+max,"max",String(max))+(m?.teamId?note("Цена общей кассы закреплена"):amount("Цена за штуку, ₽","price",l.priceKop/100,true)),
            async f=>{await changeCart((c,d)=>{
                Desk.quantity(d,k,number(f.n));
                if(+f.n&&!m?.teamId)get(c.lines,k).priceKop=money(f.price);
            });render();cartModal();});break;
    }
    case "max":el("form").elements.n.value=k;break;
    case "clearCart":ask("Очистить чек?","Продажа не будет записана.",()=>changeCart((c,d,ctx)=>{ctx.cart=Desk.cart();}));break;
    case "park":await changeCart((c,d,ctx)=>{
        (ctx.parked??=[]).push({id:c.id,cart:c.lines,method:c.method,cash:c.cash,totalKop:Desk.quote(d).due});
        ctx.cart=Desk.cart();
    });hide();render();break;
    case "parked":parked();break;
    case "drop":ask("Удалить отложенный чек?","Остатки не изменятся.",()=>changeCart((c,d,ctx)=>{ctx.parked=ctx.parked.filter(r=>r.id!==k);}));break;
    case "resume":await changeCart((c,d,ctx)=>{
        check(!c.lines.length,"Сначала завершите текущую продажу");
        const r=get(ctx.parked,k);ctx.cart={id:r.id,lines:r.cart,method:r.method,cash:r.cash??null};ctx.parked=ctx.parked.filter(t=>t.id!==k);
    });render();cartModal();break;
    case "receipt":receipt(by("receipts",k));break;
    case "correct":case "reverse":
        ask(a==="correct"?"Перенести в новый чек?":"Вернуть чек?",
            "Исходная продажа будет отменена, товар вернётся в остаток. Движение денег оформите отдельно.",async()=>{
                await marketChange((m,s)=>Book.reverse(s,m,get(s.receipts,k),a==="correct"));
                if(a==="correct"){go("sell",mid);cartModal();}
            });break;
    case "rank":rankMoney=k==="money";render();break;
    case "countCash":modal("Сверка наличных",amount("Размен, ₽","float",(m.float||0)/100)+amount("В кассе вместе с разменом, ₽","counted",m.counted==null?"":m.counted/100,true)+
        line("Продано за наличные",cash(report(store(),m).cash)),f=>marketChange(m=>{m.float=money(f.float);m.counted=money(f.counted);}));break;
    case "expense":{
        const e=k!==""?m.expenses[+k]:null;
        modal("Расход",nameField(e?.name)+amount("Сумма, ₽","amount",e?e.amountKop/100:"",true)+(e?mark("Удалить расход","delete"):""),
            f=>marketChange(m=>{
                const r={id:e?.id||id(),name:f.name.trim(),amountKop:money(f.amount)};
                if(f.delete)m.expenses.splice(+k,1);
                else if(e)m.expenses[+k]=r;
                else(m.expenses??=[]).push(r);
            }));break;
    }
    case "closeMarket":closeForm(m);break;
    case "shareReport":{
        const r=report(store(),m);
        const text=[m.name,day(m.date),"Прибыль "+cash(r.profit),"Выручка "+cash(r.revenue),"Скетчи "+cash(r.sketch),
            "Себестоимость "+cash(r.cost),"Стол "+cash(r.table),"Расходы "+cash(r.extra),"Средний чек "+cash(r.average),
            ...r.top.sort((a,b)=>b.amount-a.amount).map(t=>t.name+" × "+t.quantity+" · "+cash(t.amount))].join("\n");
        if(navigator.share)await navigator.share({text});else download("Маркет.txt",new Blob([text],{type:"text/plain"}));
        break;
    }
    case "newSketch":jobForm();break;
    case "job":jobForm(get(m.sketches,k));break;
    case "give":
        if(m.teamId){await Network.sync(mid);await Network.team(cur(),"give",{id:k});}
        await marketChange(m=>{get(m.sketches,k).delivered=true;});hide();render();break;
    case "sync":if(m.teamId)await Network.sync(mid);render();break;
    case "invite":{
        if(!m.teamId)await Network.open(mid);else await Network.sync(mid);
        const info=await Network.team(cur(),"invite",{});
        render();codeModal("Код маркета",info.code,true);break;
    }
    case "kick":ask("Отключить помощника?","Сначала проверьте, что очередь на его телефоне пуста.",async()=>{
        await Network.team(m,"kick",{id:k});await Network.sync(mid);
    });break;
    case "message":
        check(el("chat").value.trim(),"Напишите сообщение");
        await Network.team(m,"chat",{text:el("chat").value.trim(),request:id()});chatText="";
        await Network.sync(mid);render();break;
    case "endTeam":ask("Завершить совместную работу?","Помощники должны отправить все чеки и завершить смены. Чат будет удалён.",async()=>{
        await Network.end(mid);go("market",mid);
    });break;
    default:return false;
    }
    return true;
}
