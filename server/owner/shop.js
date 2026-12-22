"use strict";
function productRow(s,p) {
    return button(photo(p,true)+'<span class="grow"><b>'+esc(p.name)+'</b><small>'+cash(money(p.price))+
        ' · свободно '+free(s,p)+' шт.</small></span>'+icon("right"),"detail",p.id,"row");
}
function tagsOf(s,p) {return s.tags.filter(t=>p.tagIds?.includes(t.id)).map(t=>t.name);}
function tiles(s) {
    const sale=screen==="sell",m=sale&&mid?cur():null;
    const products=m?m.goods.map(r=>get(s.products,r.id)):visible(s.products);
    const pins=m?.pins||[];
    return products.filter(p=>(!low||free(s,p)<=(s.lowThreshold??5))&&(!zone||m?.zones?.[p.id]===zone)&&
        (!tags.length||(allTags?tags.every(t=>p.tagIds?.includes(t)):tags.some(t=>p.tagIds?.includes(t))))&&
        [p.name,p.shelfName,...tagsOf(s,p)].join(" ").toLowerCase().includes(search.toLowerCase()))
        .sort((a,b)=>Number(pins.includes(b.id))-Number(pins.includes(a.id)))
        .map(p=>{
            const r=m&&get(m.goods,p.id),n=r?left(r):free(s,p),pin=pins.includes(p.id);
            return '<article>'+button(photo(p)+'<b>'+esc(p.name)+'</b><small>'+cash(r?.priceKop??money(p.price))+
                ' · '+(n>0?n+" шт.":n<0?"Сверх резерва":"Нет в наличии")+'</small>',sale?"pick":"detail",p.id,"tile")+
                (m?button(icon("star"),"pin",p.id,"pin"+(pin?" active":"")):"")+
                (m&&n<=0?link("Спросили +1","ask",p.id):"")+'</article>';
        }).join("")||note("Ничего не найдено");
}
function catalog(s) {
    const sale=screen==="sell",m=sale&&mid?cur():null,ctx=m||s,cart=ctx.cart||Desk.cart();
    const tagsBar=chips((sale?"":chip("Мало","toggleLow","",low))+
        (tags.length?chip(allTags?"Все сразу":"Любой тег","match","",true):"")+
        s.tags.map(t=>chip(t.name,"tag",t.id,tags.includes(t.id))).join(""));
    const zones=[...new Set(Object.values(m?.zones||{}))];
    const q=Desk.quote(Book.register(s,m,cart));
    return (sale?head(m?.name||"Продажа",m?"currentMarket":"products",m?round("Команда","team","team"):round("Добавить","plus","newProduct")):
        head("Каталог","",round("Добавить товар","plus","newProduct")))+
        (m?liveHero(s,m)+chips(link("Остатки","inventory")+link("Чеки","checks")+link("Касса","results")+
            link("Скетчи","sketch")+link("Добавить","addGoods")):"")+
        '<input type="search" id="search" placeholder="Название или тег" value="'+esc(search)+'">'+
        (zones.length?chips(chip("Все зоны","zone","",!zone)+zones.map(z=>chip(z,"zone",z,z===zone)).join("")):"")+
        tagsBar+(!sale?pair(button("Теги","editTags"),button("Новая продажа","sell")):"")+
        (ctx.parked?.length&&sale?link("Отложено · "+ctx.parked.length,"parked"):"")+
        (s.products.length?'<div id="tiles" class="grid">'+tiles(s)+'</div>':box(row("plus","Первый товар","Фото, цена, остаток","newProduct")))+
        (sale&&matchMedia("(min-width:744px)").matches?receiptPanel(s,cart,q):"")+
        (cart.lines.length?'<div class="dock">'+cta("Чек · "+q.count+" шт. · "+cash(q.due),sale?"cart":"sell")+'</div>':"");
}
function detail(s) {
    const p=get(s.products,pid);
    return head("Товар","products",round("Изменить товар","edit","editProduct",pid))+
        '<div class="cover">'+photo(p)+'</div>'+section(p.name,button("Создать копию","copyProduct",pid))+
        note(tagsOf(s,p).join(" · "))+box(line("Цена",cash(money(p.price)))+line("Себестоимость",cash(money(p.cost)))+
        line("Статус",p.status)+line("На складе",p.stock)+line("В резерве",held(s,p.id))+line("На полках",Book.onShelf(s,p.id))+
        line("Свободно",free(s,p)))+cta("Оформить продажу","direct",p.id)+
        box(s.shelves.filter(h=>find(h.balances,pid)?.quantity).map(h=>row("shelves",h.name,find(h.balances,pid).quantity+" шт.","shelf",h.id)).join("")+
        s.markets.filter(m=>reserved(m)&&find(m.goods,pid)).map(m=>row("markets",m.name,left(find(m.goods,pid))+" шт.","market",m.id)).join("")+
        row("history","История продаж","","productHistory",p.id))+archiveButton("products",p.id);
}
async function preview(input) {
    try{const src=await Vault.compress(input.files[0]);if(el("preview"))el("preview").src=src;}
    catch{toast("Не удалось открыть фото");}
}
function photoField(p) {
    const src=p&&Vault.photo(p.id);
    return '<div class="photoField"><img id="preview" alt="" '+(src?'src="'+esc(src)+'"':"")+'>'+
        field("Фото · лучше 1200 × 1200","photo","","file",'accept="image/*"')+'</div>'+(src?mark("Убрать фото","removePhoto"):"");
}
function editProduct(original,copy=false) {
    const p=original||{},key=copy||!original?id():p.id;
    modal(copy?"Копия товара":original?"Изменить товар":"Новый товар",
        photoField(original)+nameField((p.name||"")+(copy?" (копия)":""))+
        field("Для полок и маркетов","shelfName",copy?"":p.shelfName,"text",'placeholder="Как название товара" maxlength="120"')+
        field("Теги через запятую","tags",tagsOf(store(),p).join(", "),"text",'placeholder="Значки, Зима"')+
        pair(amount("Цена, ₽","price",p.price??"",true),amount("Себестоимость, ₽","cost",p.cost??""))+
        field("На складе, шт.","stock",p.stock??"","number",'min="0" required inputmode="numeric"')+
        select("Статус","status",["В наличии","В производстве","Закончилось","Снято"].map(t=>[t,t]),p.status),async f=>{
            const src=f.photo?.size?await Vault.compress(f.photo):!f.removePhoto&&original?Vault.photo(p.id):null;
            await commit(s=>{
                const n=number(f.stock),hold=held(s,key);
                check(f.name.trim()&&n>=hold&&!(hold&&f.status==="Снято"),"Проверьте название и резерв · "+hold+" шт.");
                const tagIds=[];
                for(const name of f.tags.split(",").map(x=>x.trim()).filter(Boolean)){
                    let tag=s.tags.find(t=>t.name.toLowerCase()===name.toLowerCase());
                    if(!tag)s.tags.push(tag={id:id(),name});
                    if(!tagIds.includes(tag.id))tagIds.push(tag.id);
                }
                const target=find(s.products,key)||{id:key};
                Object.assign(target,{name:f.name.trim(),shelfName:f.shelfName.trim()||f.name.trim(),price:money(f.price)/100,
                    cost:money(f.cost)/100,status:f.status,tagIds});
                stock(target,n);
                if(!find(s.products,key))s.products.push(target);
            },null,{images:{[key]:src}});
            if(screen==="products"||screen==="detail")go("detail",key);
            else if(screen==="inventory")chooseGoods("add",cur());
            else if(screen==="home")go("products");
        });
}
function editTags() {
    modal("Теги",note("Переименуйте тег или очистите его название для удаления.")+
        store().tags.map(t=>field("Тег",t.id,t.name)).join("")+field("Новый тег","newTag"),f=>commit(s=>{
            for(const t of s.tags)t.name=f[t.id].trim();
            s.tags=s.tags.filter(t=>t.name);
            if(f.newTag.trim())s.tags.push({id:id(),name:f.newTag.trim()});
            check(new Set(s.tags.map(t=>t.name.toLowerCase())).size===s.tags.length,"Теги повторяются");
            for(const p of s.products)p.tagIds=(p.tagIds||[]).filter(k=>find(s.tags,k));
            tags=[];
        }));
}
function shelvesPage(s) {
    return head("Полки","",round("Добавить полку","plus","newShelf"))+
        stats([["На полках",sum(visible(s.shelves),balance)+" шт."],["К оплате",cash(sum(visible(s.shelves),
            h=>sum(h.payments||[],p=>p.paid||p.archived?0:money(p.amount))))]])+
        section("Магазины",link("Новая поставка","newSupply"))+
        box(visible(s.shelves).map(h=>row("shelves",h.name,[h.city,balance(h)+" шт.",(h.payments||[]).some(p=>!p.paid&&p.date<date())?"Есть просрочка":""].filter(Boolean).join(" · "),"shelf",h.id)).join("")||
        row("plus","Добавить полку","Контакты, комиссия и поставки","newShelf"));
}
const supplyStates={draft:"Черновик",reserved:"Сборка",transferred:"Передано",cancelled:"Отменено"};
function shelfPage(s) {
    const h=get(s.shelves,sid);
    return head(h.name,"shelves",round("Изменить","edit","editShelf",h.id))+note([h.city,h.contact,h.phone,"Комиссия "+h.commission+"%"].filter(Boolean).join(" · "))+
        cta("Новая поставка","supply",h.id)+section("Поставки",link("Шаблон таблицы","template"))+
        box(s.supplies.filter(t=>t.shelfId===h.id).reverse().map(t=>row("box","№ "+t.number+" · "+supplyStates[t.state],cash(t.totalKop),"shipment",t.id)).join("")||note("Поставок пока нет"))+
        section("Остатки на полке")+box((h.balances||[]).filter(r=>r.quantity).map(r=>row("bag",get(s.products,r.id).name,r.quantity+" шт. · "+cash(r.priceKop),"movement",r.id)).join("")||note("Здесь появятся принятые товары"))+
        section("Платежи",link("Добавить","newBill"))+box((h.payments||[]).map(p=>row("card",cash(money(p.amount)),day(p.date)+(p.paid?" · Оплачено":" · К оплате"),"bill",p.id)).join("")||note("Нет счетов"))+
        section("Продажи и возвраты")+box((h.movements||[]).slice().reverse().map(r=>line(day(r.time)+" · "+r.name+" × "+r.quantity,r.returned?"Возврат":cash(r.amountKop))).join("")||note("Пока нет операций"))+
        archiveButton("shelves",sid);
}
function editShelf(h={}) {
    modal(h.id?"Изменить полку":"Новая полка",nameField(h.name)+field("Город","city",h.city)+field("Контакт","contact",h.contact)+
        field("Телефон","phone",h.phone,"tel")+amount("Комиссия, %","commission",h.commission),async f=>{
            const key=h.id||id();
            await commit(s=>{
                check(money(f.commission)<=10000&&f.name.trim(),"Проверьте название и комиссию");
                const sh=h.id?get(s.shelves,key):{id:key,balances:[],payments:[]};
                Object.assign(sh,f,{commission:money(f.commission)/100});
                if(!h.id)s.shelves.push(sh);
            });
            go("shelf",key);
        });
}
function chooseGoods(mode,t) {
    const shipment=mode==="supply",adding=mode==="add";
    const currentRows=adding?[]:shipment?t?.lines:t.goods;
    const s=store(),items=visible(s.products).filter(p=>p.status!=="Снято");
    if(!items.length)return editProduct();
    modal(adding?"Добавить на маркет":shipment?"Состав поставки":"Собрать мерч",
        '<input type="search" id="chooseFilter" placeholder="Название или тег">'+items.map(p=>{
            const r=find(currentRows,p.id);
            const max=free(s,p,adding?null:t);
            return '<div class="choose" data-search="'+esc([p.name,...tagsOf(s,p)].join(" ").toLowerCase())+'">'+photo(p,true)+
                '<div class="grow"><b>'+esc(p.name)+'</b><small>Доступно '+max+'</small></div>'+
                field("Штук","n"+p.id,r?.quantity||"","number",'min="0" max="'+max+'" placeholder="0" inputmode="numeric"')+
                (shipment?amount("Цена, ₽","p"+p.id,(r?.priceKop??by("shelves",sid).prices?.[p.id]??money(p.price))/100):"")+'</div>';
        }).join("")+(adding?"":mark("Зарезервировать товары","reserve",true)),async f=>{
            const counts=new Map(items.map(p=>[p.id,number(f["n"+p.id])]));
            const key=t?.id||id();
            await commit(s=>{
                if(shipment){
                    let target=find(s.supplies,key);
                    if(!target) {
                        s.supplyNumber=Math.max(s.supplyNumber||0,s.supplies.length)+1;
                        s.supplies.push(target={id:key,shelfId:sid,number:s.supplyNumber,state:"draft",createdAt:Date.now()});
                    }
                    target.lines=items.map(p=>({...find(target.lines,p.id),id:p.id,priceKop:money(f["p"+p.id])}));
                    Book.select(s,target,counts,!!f.reserve,get(s.shelves,sid));
                }else if(adding)Book.restock(s,get(s.markets,mid),counts);
                else Book.select(s,get(s.markets,mid),counts,!!f.reserve);
            });
            render();
            if(shipment)shipmentModal(key);
            else if(adding&&cur().webTeam)Network.sync(mid).catch(warn);
        },adding?"Добавить":"Сохранить");
}
function shipmentModal(key) {
    const t=by("supplies",key),editable=["draft","reserved"].includes(t.state);
    modal("Поставка № "+t.number,note(supplyStates[t.state]+" · "+cash(t.totalKop))+
        t.lines.map(r=>button((r.packed?"✓ ":"")+esc(r.shelfName)+" × "+r.quantity+" · "+cash(r.priceKop),"packSupply",r.id,"full",key)).join("")+
        (editable?pair(button("Изменить","supplyEdit",key),button("Отменить","cancelSupply",key)):"")+
        pair(button("Excel","xlsx",key),button("CSV","csv",key))+
        (t.state==="reserved"?cta("Подтвердить передачу","sendSupply",key):""));
}
function template(h) {
    const keys=h.mapping||["shelfName","quantity","price"];
    const list=[...keys,...Object.keys(Sheet.columns).filter(k=>!keys.includes(k))];
    const labels=Array.isArray(h.columns)?h.columns:String(h.columns||"").split(",");
    modal("Шаблон поставки",note("Укажите номера и заголовки столбцов. Пустой номер исключает поле.")+
        list.map((k,i)=>pair(field(Sheet.columns[k],"pos"+k,i<keys.length?i+1:"","number",'min="1" max="30"'),field("Заголовок","key"+k,labels[i]||Sheet.columns[k]))).join(""),
        f=>commit(s=>{
            const sh=get(s.shelves,h.id);
            sh.mapping=list.filter(k=>f["pos"+k]).sort((a,b)=>+f["pos"+a]-f["pos"+b]);
            check(sh.mapping.length,"Выберите хотя бы одно поле");
            sh.columns=sh.mapping.map(k=>f["key"+k].replaceAll(","," ").trim()||Sheet.columns[k]).join(",");
        }));
}
async function shopAction(a,k,x) {
    const s=store();
    switch(a) {
    case "tag":tags=tags.includes(k)?tags.filter(v=>v!==k):tags.concat(k);render();break;
    case "match":allTags=!allTags;render();break;
    case "toggleLow":low=!low;render();break;
    case "zone":zone=k;render();break;
    case "newProduct":editProduct();break;
    case "editProduct":case "copyProduct":editProduct(by("products",k),a==="copyProduct");break;
    case "editTags":editTags();break;
    case "productHistory":modal("История продаж",s.receipts.filter(r=>!r.void&&r.lines.some(l=>l.productId===k)).map(r=>line(day(r.time),cash(sum(r.lines.filter(l=>l.productId===k),l=>l.quantity*l.priceKop-(l.discountKop||0))))).join("")||note("Продаж пока нет"));break;
    case "newShelf":editShelf();break;
    case "editShelf":editShelf(by("shelves",k));break;
    case "template":template(by("shelves",sid));break;
    case "newSupply":if(visible(s.shelves).length)modal("Куда отправить?",visible(s.shelves).map(h=>row("shelves",h.name,h.city,"supply",h.id)).join(""));else editShelf();break;
    case "supply":sid=k;go("shelf",sid);chooseGoods("supply");break;
    case "supplyEdit":chooseGoods("supply",by("supplies",k));break;
    case "shipment":shipmentModal(k);break;
    case "packSupply":
        if(by("supplies",x).state!=="reserved")break;
        await commit(s=>{const r=get(get(s.supplies,x).lines,k);r.packed=!r.packed;});
        shipmentModal(x);break;
    case "cancelSupply":ask("Отменить поставку?","Резерв освободится.",()=>commit(s=>{get(s.supplies,k).state="cancelled";}));break;
    case "sendSupply":ask("Полка приняла товар?","Товары спишутся со склада и поступят на полку.",()=>commit(s=>Book.transfer(s,get(s.supplies,k))));break;
    case "xlsx":case "csv":{
        const t=by("supplies",k),data=Sheet.table(t.template||by("shelves",sid),t);
        download("Поставка-"+t.number+"."+a,a==="xlsx"?Sheet.xlsx(data):new Blob([Sheet.csv(data)],{type:"text/csv;charset=utf-8"}));break;
    }
    case "bill":case "newBill":{
        const bill=k?get(by("shelves",sid).payments,k):{};
        modal("Платёж за полку",amount("Сумма, ₽","amount",bill.amount,true)+field("Срок оплаты","date",bill.date||date(),"date",'required')+mark("Оплачено","paid",bill.paid),
            f=>commit(s=>{const rows=get(s.shelves,sid).payments??=[];
                const r={id:k||id(),date:f.date,amount:money(f.amount)/100,paid:!!f.paid};
                if(k)Object.assign(get(rows,k),r);else rows.push(r);}));
        break;
    }
    case "movement":{
        const r=get(by("shelves",sid).balances,k);
        modal(by("products",k).name,select("Операция","action",[["sold","Продано на полке"],["back","Вернуть на склад"]])+
            field("Количество","n",1,"number",'min="1" max="'+r.quantity+'" required')+amount("Цена, ₽","price",r.priceKop/100),
            f=>commit(s=>Book.move(s,get(s.shelves,sid),k,number(f.n),money(f.price),f.action==="back")));
        break;
    }
    default:return false;
    }
    return true;
}

function receiptPanel(s,cart,q) {
    return '<aside class="counter"><div class="between"><h2>Текущий чек</h2>'+(cart.lines.length?link("Отложить","park"):"")+'</div>'+
        (cart.lines.length?'<div class="counter-lines">'+q.rows.map(({line:l,item,amount})=>
            '<div class="basket-row">'+photo(find(s.products,l.id)||item,true)+
            '<div class="grow">'+button(esc(item.name),"price",l.id,"link")+
            '<div class="between step">'+button("−","sideLess",l.id)+esc(l.quantity)+button("+","sidePlus",l.id)+
            '<b>'+cash(amount)+'</b></div></div></div>').join("")+'</div>'+
            (q.saving?line("Скидка",cash(q.saving)):"")+line(q.count+" шт.",cash(q.due))+
            cta("Перейти к оплате","cart"):
            note("Выберите товар слева. Он появится в этом чеке."))+'</aside>';
}
