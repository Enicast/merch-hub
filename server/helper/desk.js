"use strict";
// Monetary fields are integer kopecks, including the per-line distribution of a bundle.
const Desk = (() => {
    // Index zero belongs to card drafts made by older versions.
    const methods = [null,"Наличные","СБП","QR"];
    function method(data) {
        const value=data.cart.method;
        return value===1 || (value===3 && data.state?.transfer) ? value : 2;
    }
    function requireValue(ok, message) { if (!ok) throw new Error(message); }
    function id() {
        return Array.from(crypto.getRandomValues(new Uint8Array(16)), x => x.toString(16).padStart(2,"0")).join("");
    }
    function cart() {return {id:id(), lines:[], method:2, cash:null};}
    function session(name, auth) {
        return {name, room:auth.room, token:auth.token, pending:[], drafts:[], cart:cart(), state:null,
            last:0, blocked:false, seen:0};
    }
    function stock(data) {
        const counts = new Map(data.state.items.map(item => [item.id,item.quantity]));
        for (const ticket of data.pending) {
            for (const line of ticket.cart || []) {
                counts.set(line.id, counts.get(line.id) - line.quantity);
            }
        }
        return counts;
    }
    function quantity(data, key, n) {
        const lines = data.cart.lines;
        const line = lines.find(row => row.id === key);
        const item = data.state.items.find(p => p.id === key);
        requireValue(item && Number.isInteger(n) && n >= 0, "Проверьте товар и количество");
        if (!n) {
            data.cart.lines = lines.filter(row => row.id !== key);
            return;
        }
        requireValue(n <= stock(data).get(key) || (line && n < line.quantity), "Недостаточно товара");
        if (line) line.quantity = n;
        else {
            requireValue(lines.length < 200, "В одном чеке до 200 позиций");
            lines.push({id:key, priceKop:item.priceKop, quantity:n});
        }
    }
    function quote(data, check = data.cart) {
        const goods = new Map(data.state.items.map(x => [x.id,x]));
        const left = stock(data);
        let saving=0, total=0, count=0, valid=check.lines.length>0;
        const rows = check.lines.map(line => {
            const item = goods.get(line.id), amount = line.quantity * line.priceKop;
            const available = Math.max(0,left.get(line.id) || 0);
            const ok = item && line.priceKop === item.priceKop && line.quantity > 0 && line.quantity <= available;
            if (!ok) valid=false;
            total+=amount;
            count+=line.quantity;
            return {item, line, available, ok, amount, discount:0};
        });
        for (const deal of data.state.deals || []) {
            const keys = new Set(deal.ids);
            const eligible = rows.filter(r => keys.has(r.line.id) && r.line.priceKop === deal.base);
            const batches = Math.floor(eligible.reduce((n,r) => n+r.line.quantity,0)/deal.units);
            let remaining = batches*deal.units, extra = batches*(deal.amount % deal.units);
            for (const row of eligible) {
                const n = Math.min(row.line.quantity, remaining);
                const cents = Math.min(n,extra);
                row.discount = n*(deal.base-Math.floor(deal.amount/deal.units))-cents;
                remaining-=n;
                extra-=cents;
                row.amount-=row.discount;
                saving+=row.discount;
            }
        }
        const due = total-saving;
        requireValue(Number.isSafeInteger(due) && due>=0, "Проверьте сумму");
        const change = check.method===1 && check.cash!==null ? check.cash-due : 0;
        return {rows, count, due, saving, valid, change};
    }
    function park(data) {
        requireValue(data.cart.lines.length, "Чек пуст");
        data.drafts.push(data.cart);
        data.cart=cart();
    }
    function resume(data, key) {
        requireValue(!data.cart.lines.length,"Сначала завершите текущий чек");
        const pos=data.drafts.findIndex(c => c.id===key);
        requireValue(pos!==-1,"Чек уже открыт");
        data.cart=data.drafts.splice(pos,1)[0];
    }
    function prepare(data,rest=0) {
        requireValue(data && !data.blocked && !data.state.ended,"Смена недоступна");
        const offer=quote(data);
        requireValue(offer.valid, "Проверьте остатки и количество");
        const cashKop=rest ? data.cart.cash : 0;
        if (rest) requireValue(method(data)===1 && (rest===2 || (rest===3 && data.state.transfer)) &&
            Number.isSafeInteger(cashKop) && cashKop>0 && cashKop<offer.due, "Проверьте части оплаты");
        const selected=rest||method(data);
        return {snapshot:JSON.stringify(data.cart), due:offer.due, saving:offer.saving,
            cashKop, selected, balance:offer.due-cashKop,
            recipient:selected===3 ? JSON.stringify(data.state.transfer) : null};
    }
    function record(data, confirmed) {
        const {cart:check}=data;
        const partial=confirmed?.cashKop>0;
        const selected=partial ? confirmed.selected : method(data), transfer=selected!==1;
        if (partial) requireValue(method(data)===1 && (selected===2 || selected===3) &&
            confirmed.cashKop===check.cash && confirmed.balance===confirmed.due-check.cash && confirmed.balance>0,
            "Проверьте части оплаты");
        requireValue(!data.blocked && !data.state.ended, "Смена недоступна");
        // Stock may have changed on another phone while the customer was paying.
        // A confirmed transfer keeps the exact previously checked lines and price.
        if (transfer) requireValue(confirmed && selected===confirmed.selected && confirmed.snapshot===JSON.stringify(check) &&
            confirmed.recipient===(selected===3 ? JSON.stringify(data.state.transfer) : null) &&
            quote(data).due===confirmed.due, "Проверьте перевод заново");
        const offer=transfer ? confirmed : prepare(data);
        requireValue(!data.pending.some(x => x.request===check.id), "Чек уже записан");
        data.pending.push({request:check.id, time:Date.now(), payment:methods[selected],
            cart:check.lines, saving:offer.saving, ...(partial ? {cashKop:confirmed.cashKop} : {})});
        data.cart=cart();
    }
    function apply(data,state,ack) {
        // Only acknowledge the exact prefix covered by this server snapshot.
        requireValue(ack.every((id,i)=>data.pending[i]?.request===id), "Очередь уже обновлена");
        data.pending.splice(0,ack.length);
        data.state=state;
        data.last=Date.now();
    }
    function payLink(base,recipient,kop) {
        const url=new URL("pay",base);
        url.hash=new URLSearchParams({p:recipient.phone,k:String(kop),b:recipient.bank,n:recipient.name}).toString();
        return url.href;
    }
    return {methods, method, id, cart, session, stock, quantity, quote, park, resume, prepare, record, apply, payLink, requireValue};
})();
if (typeof module!=="undefined") module.exports=Desk;
