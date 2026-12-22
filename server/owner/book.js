"use strict";
// Shop data follows Android snapshot format 1. Amounts on receipts are integer kopecks.
const Book = ((D) => {
    const {id,requireValue:check}=D;
    const find=(rows,key)=>rows?.find(x=>x.id===key);
    function get(rows,key) {
        const row=find(rows,key);
        check(row,"Запись изменилась. Откройте её заново");
        return row;
    }
    const sum=(rows,fn)=>rows.reduce((s,x)=>s+fn(x),0);
    const date=(time=Date.now())=>{
        const dt=new Date(time);
        return new Date(time-dt.getTimezoneOffset()*60000).toISOString().slice(0,10);
    };
    function number(value,limit=1000000) {
        const n=Number(value);
        check(Number.isSafeInteger(n)&&n>=0&&n<=limit,"Проверьте количество");
        return n;
    }
    function money(value) {
        const raw=String(value??0).trim().replace(",",".")||"0";
        check(/^\d{1,11}(\.\d{0,2})?$/.test(raw),"Укажите сумму в рублях, до двух знаков после запятой");
        return number(Math.round(Number(raw)*100),1e12);
    }
    const sections=["products","markets","shelves","supplies","tags","receipts","production","orders","suppliers"];
    const blank=()=>Object.fromEntries(sections.map(k=>[k,[]]));
    const live=m=>m.marketState==="live";
    const closed=m=>m.salesDone||m.marketState==="closed";
    const reserved=m=>!closed(m)&&(live(m)||m.marketState==="reserved");
    const left=line=>line.quantity-(line.sold||0);
    const held=(s,key,except)=>sum(s.markets,m=>m!==except&&reserved(m)?
        Math.max(0,left(find(m.goods,key)||{quantity:0})):0)
        +sum(s.supplies,t=>t!==except&&t.state==="reserved"?(find(t.lines,key)?.quantity||0):0);
    const free=(s,p,except)=>Math.max(0,p.stock-held(s,p.id,except));
    const onShelf=(s,key)=>sum(s.shelves,h=>find(h.balances,key)?.quantity||0);
    function stock(p,n) {
        p.stock=number(n,2147483647);
        if (!n&&p.status==="В наличии") p.status="Закончилось";
        if (n&&p.status==="Закончилось") p.status="В наличии";
    }
    function select(s,target,selected,reserve,shelf=null) {
        check(shelf ? ["draft","reserved"].includes(target.state) : !live(target)&&!closed(target),"Состав уже закреплён");
        const rows=[];
        for (const [key,n] of selected) {
            if (!number(n)) continue;
            const p=get(s.products,key);
            check(!p.archived&&p.status!=="Снято"&&n<=free(s,p,target),"Недостаточно товара · "+p.name);
            const old=find(shelf?target.lines:target.goods,key);
            const row={id:key,name:p.name,quantity:n,packed:!!(reserve&&old?.packed&&old.quantity===n)};
            if (shelf) Object.assign(row,{priceKop:old?.priceKop??shelf.prices?.[key]??money(p.price),
                costKop:money(p.cost),shelfName:p.shelfName||p.name});
            else row.sold=0;
            rows.push(row);
        }
        check(rows.length||!reserve,"Выберите товары");
        if (shelf) {
            Object.assign(target,{lines:rows,state:reserve?"reserved":"draft",updatedAt:Date.now(),
                totalKop:sum(rows,r=>r.priceKop*r.quantity)});
            if (reserve) {
                shelf.prices={...shelf.prices,...Object.fromEntries(rows.map(r=>[r.id,r.priceKop]))};
                shelf.usual=rows.map(r=>r.id);
            }
        } else {
            for(const rule of target.deals||[]) check(rule.ids.every(key=>find(rows,key)),
                "Сначала удалите акцию, в которую входит этот товар");
            Object.assign(target,{goods:rows,marketState:reserve?"reserved":"draft"});
        }
    }
    function transfer(s,t) {
        check(t.state==="reserved"&&t.lines.length&&t.lines.every(r=>r.packed),"Проверьте упаковку и резерв");
        const h=get(s.shelves,t.shelfId);
        h.balances??=[];
        for (const r of t.lines) {
            const p=get(s.products,r.id);
            check(free(s,p,t)>=r.quantity,"Проверьте остаток · "+p.name);
            stock(p,p.stock-r.quantity);
            let b=find(h.balances,r.id);
            if(!b) h.balances.push(b={id:r.id,quantity:0});
            b.quantity+=r.quantity;
            b.priceKop=r.priceKop;
        }
        Object.assign(t,{state:"transferred",transferredAt:Date.now(),shelfName:h.name,
            template:{columns:h.columns,mapping:h.mapping}});
    }
    function move(s,h,key,n,price,returned) {
        const b=get(h.balances,key),p=get(s.products,key);
        check(number(n)>0&&n<=b.quantity,"Проверьте остаток на полке");
        if (returned) stock(p,p.stock+n);
        b.quantity-=n;
        (h.movements??=[]).push({id:id(),productId:key,name:p.name,time:Date.now(),quantity:n,returned,
            before:b.quantity+n,after:b.quantity,priceKop:price,amountKop:price*n,commission:h.commission||0});
    }
    function start(s,m,end) {
        check(m.marketState==="reserved"&&m.goods.length&&m.goods.every(x=>x.packed),"Зарезервируйте и упакуйте товары");
        for (const r of m.goods) {
            const p=get(s.products,r.id);
            check(free(s,p,m)>=r.quantity,"Проверьте остаток · "+p.name);
            r.priceKop=money(p.price);
        }
        for(const deal of m.deals||[]) check(deal.ids.every(key=>get(m.goods,key).priceKop===deal.base),"Изменилась цена акции");
        Object.assign(m,{marketState:"live",endsAt:end,startedAt:Date.now()});
    }
    function restock(s,m,selected) {
        check(live(m)&&!m.webTeam?.ending,"Маркет недоступен");
        for (const [key,n] of selected) {
            if(!number(n)) continue;
            const p=get(s.products,key);
            check(n<=free(s,p),"Недостаточно товара · "+p.name);
            let r=find(m.goods,key);
            if(!r) m.goods.push(r={id:key,name:p.name,priceKop:money(p.price),quantity:0,sold:0,packed:true});
            r.quantity=number(r.quantity+n);
            if(m.webTeam) {
                r.added=(r.added||0)+n;
                m.webTeam.stockDirty=true;
            }
        }
    }
    function items(s,m) {
        return m ? m.goods.map(r=>({id:r.id,name:r.name,priceKop:r.priceKop??money(get(s.products,r.id).price),
            quantity:Math.max(0,left(r)),...(m.zones?.[r.id]?{zone:m.zones[r.id]}:{})}))
            :s.products.filter(p=>!p.archived&&p.status!=="Снято").map(p=>({id:p.id,name:p.name,quantity:free(s,p),priceKop:money(p.price)}));
    }
    function register(s,m,cart,recipient) {
        const list=items(s,m);
        if(!m?.webTeam) for(const line of cart.lines) {
            const row=find(list,line.id);
            if(row)row.priceKop=line.priceKop;
        }
        return {state:{items:list,deals:m?.deals||[],transfer:recipient},cart,pending:[]};
    }
    const keyOf=(m,request)=>m?.teamId?"team:"+m.teamId+":"+request:request;
    function sale(s,m,ticket,shared=false) {
        const key=keyOf(m,ticket.request);
        if(find(s.receipts,key)) return;
        check(!m||live(m),"Маркет завершён");
        const cart={lines:ticket.cart},offer=D.quote(register(s,m,cart));
        check((shared||offer.valid)&&offer.saving===(ticket.saving??offer.saving),"Перепроверьте сумму и остатки");
        const lines=offer.rows.map(({line,discount})=>{
            const p=get(s.products,line.id),n=number(line.quantity);
            let taken=n;
            if(m) {
                const r=get(m.goods,p.id);
                // Count every offline sale, but never consume another market's reserve.
                if(shared)taken=Math.min(n,Math.max(0,left(r)));
                r.sold=(r.sold||0)+n;
            }
            stock(p,p.stock-taken);
            return {productId:p.id,name:p.name,quantity:n,priceKop:line.priceKop,costKop:money(p.cost),
                discountKop:discount};
        });
        s.receipts.push({id:key,marketId:m?.id||"",number:m?(m.lastNumber=(m.lastNumber||0)+1):s.receipts.length+1,
            date:date(ticket.time),time:ticket.time,payment:ticket.payment,seller:ticket.seller||"Автор",
            cashKop:ticket.cashKop||0,lines,totalKop:offer.due,discountKop:offer.saving});
    }
    function checkout(s,m,cart,recipient,confirmation,seller) {
        check(!m?.webTeam?.ending&&cart.lines.length,"Чек уже закрыт");
        const data=register(s,m,cart,recipient);
        D.record(data,confirmation);
        const ticket=data.pending[0];
        check(!find(s.receipts,keyOf(m,ticket.request)),"Чек уже записан");
        if(m?.webTeam) m.webTeam.pending.push(ticket);
        else ticket.seller=seller;
        sale(s,m,ticket,!!m?.webTeam);
        (m||s).cart=data.cart;
    }
    function reverse(s,m,receipt,edit) {
        check(m&&live(m)&&!m.teamId&&receipt.marketId===m.id&&!receipt.void&&!receipt.sketchId,
            "Исправления доступны после завершения совместной работы до закрытия маркета");
        if(edit) check(!m.cart?.lines.length,"Закончите текущий чек");
        for(const l of receipt.lines){
            const r=get(m.goods,l.productId),p=get(s.products,r.id);
            const restore=Math.max(0,l.quantity-Math.max(0,-left(r)));
            r.sold-=l.quantity;
            stock(p,p.stock+restore);
        }
        receipt.void=true;
        if(edit)m.cart={...D.cart(),lines:receipt.lines.map(l=>({id:l.productId,quantity:l.quantity,priceKop:l.priceKop}))};
    }
    function ask(m,product,undo="") {
        const event={request:id(),time:Date.now(),kind:undo?"undo":"ask",product,...(undo?{target:undo}:{})};
        demand(m,event);
        if(m.webTeam)m.webTeam.pending.push(event);
        return event.request;
    }
    function demand(m,e) {
        m.webDemand??={};
        if(e.kind==="ask")m.webDemand[e.request]=e.product;
        else delete m.webDemand[e.target];
    }
    function merge(s,m,state) {
        const team=m.webTeam;
        for(const e of state.sales) {
            if(e.seq<=m.teamSeq) continue;
            check(e.seq===m.teamSeq+1,"Пропущен чек. Повторите обмен");
            if(e.kind)demand(m,e);
            else sale(s,m,e,true);
            m.teamSeq=e.seq;
            team.pending=team.pending.filter(t=>t.request!==e.request);
        }
        for(const row of state.board||[]) if(row.status==="delivered") {
            const job=find(m.sketches,row.id);
            if(job) job.delivered=true;
        }
    }
    function status(j) {return j.delivered?"delivered":!j.ready?"drawing":j.paid===j.price?"pickup":"ready";}
    const board=m=>(m.sketches||[]).map(j=>({id:j.id,number:j.number,status:status(j)}));
    function pay(s,m,j,n,payment) {
        check(live(m)&&n>0&&n<=j.price-j.paid&&!j.delivered,"Проверьте сумму");
        j.paid+=n;
        s.receipts.push({id:id(),marketId:m.id,sketchId:j.id,sketchNumber:j.number,date:date(),time:Date.now(),
            payment,lines:[],totalKop:n});
    }
    function report(s,m) {
        const totals=new Map(),hours=new Map(),checks=s.receipts.filter(r=>!r.void&&r.marketId===m.id);
        let revenue=0,sketch=0,cost=0,units=0,cash=0,count=0,bank=0;
        for(const r of checks) {
            revenue+=r.totalKop;
            if(r.payment==="Наличные")cash+=r.totalKop;
            else {cash+=r.cashKop||0;bank+=r.totalKop-(r.cashKop||0);}
            const hr=String(new Date(r.time).getHours()).padStart(2,"0");
            hours.set(hr,(hours.get(hr)||0)+r.totalKop);
            if(r.sketchId){sketch+=r.totalKop;continue;}
            count++;
            for(const l of r.lines) {
                const t=totals.get(l.productId)||{name:l.name,quantity:0,amount:0};
                t.quantity+=l.quantity;
                t.amount+=l.quantity*l.priceKop-(l.discountKop||0);
                totals.set(l.productId,t);
                units+=l.quantity;
                cost+=l.quantity*(l.costKop||0);
            }
        }
        const table=m.tableKop??money(m.tableCost),extra=sum(m.expenses||[],x=>x.amountKop);
        return {revenue,sketch,cash,bank,cost,units,checks,count,average:count?Math.round((revenue-sketch)/count):0,
            table,extra,profit:revenue-cost-extra-table,top:[...totals.values()],hours:[...hours].sort()};
    }
    function close(s,m,actual,note) {
        check(live(m)&&!m.teamId&&!m.cart?.lines.length&&!m.parked?.length,"Завершите смены и закройте чеки");
        const sales=report(s,m);
        const sold=new Map();
        for(const receipt of sales.checks)for(const l of receipt.lines)sold.set(l.productId,(sold.get(l.productId)||0)+l.quantity);
        check([...sold.keys()].every(k=>find(m.goods,k)),"В чеке есть товар вне списка");
        for(const r of m.goods) {
            check((r.sold||0)===(sold.get(r.id)||0),"Проверьте продажи · "+r.name);
            const n=number(actual.get(r.id)),delta=n-Math.max(0,left(r)),p=get(s.products,r.id);
            check((!delta&&left(r)>=0)||note,"Укажите причину расхождения");
            check(p.stock+delta>=held(s,p.id,m),"Проверьте резервы · "+p.name);
            stock(p,p.stock+delta);
            r.returned=n;
        }
        m.adjustmentNote=note;
        m.marketState="closed";
        m.closedAt=Date.now();
        m.salesDone=true;
        m.revenue=sales.revenue/100;
        m.finalReport={revenueKop:sales.revenue,sketchKop:sales.sketch,costKop:sales.cost,tableKop:sales.table,
            extraKop:sales.extra,profitKop:sales.profit,quantity:sales.units,checks:sales.count,averageKop:sales.average};
    }
    return {get,find,sum,number,money,date,blank,sections,live,closed,reserved,left,held,free,onShelf,stock,select,
        transfer,move,start,restock,items,register,sale,checkout,reverse,ask,merge,status,board,pay,report,close};
})(typeof module==="undefined"?Desk:require("../helper/desk.js"));
if(typeof module!=="undefined") module.exports=Book;
