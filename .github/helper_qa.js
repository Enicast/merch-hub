"use strict";
// DOM-free tests for the same checkout model used in the installed web app.
const assert=require("node:assert/strict");
const desk=require("../server/helper/desk.js");
const snapshot=()=>({
    items:["a","b"].map(id=>({id,quantity:4,priceKop:25000})),
    deals:[{ids:["a","b"],base:25000,units:2,amount:40001}]
});
function open() {
    const data=desk.session("Помощник",{room:desk.id(),token:desk.id()});
    data.state=snapshot();
    return data;
}
const d=open();
desk.quantity(d,"a",1);
desk.quantity(d,"b",1);
assert.throws(()=>desk.quantity(d,"b",5));
assert.deepEqual(desk.quote(d).rows.map(r=>r.amount),[20001,20000]);
assert.equal(desk.quote(d).saving,9999);
d.cart.method=1;
d.cart.cash=40000;
assert.throws(()=>desk.record(d));
assert.equal(desk.quote(d).change,-1);
d.cart.cash=50000;
desk.park(d);
assert.equal(desk.stock(d).get("a"),4);
const draft=d.drafts[0].id;
desk.resume(d,draft);
assert.equal(desk.quote(d).change,9999);
desk.record(d);
assert.throws(()=>desk.record(d));
assert.equal(d.pending.length,1);
assert.equal(d.pending[0].saving,9999);
assert.equal(d.pending[0].payment,"Наличные");
assert.equal(d.pending[0].request,draft);
assert.equal(desk.stock(d).get("a"),3);
desk.quantity(d,"a",1);
desk.record(d);
const server=snapshot();
server.items[0].quantity=2;
desk.apply(d,server,[draft]);
assert.equal(d.pending.length,1);
assert.equal(desk.stock(d).get("a"),1);
assert.throws(()=>desk.apply(d,snapshot(),[draft]));
assert.equal(d.pending.length,1);
const qr=open();
desk.quantity(qr,"a",1);
qr.cart.method=2;
const old=desk.prepare(qr);
assert.throws(()=>desk.record(qr));
desk.quantity(qr,"a",2);
assert.throws(()=>desk.record(qr,old));
const paid=desk.prepare(qr);
qr.state.items[0].quantity=0;
assert.throws(()=>desk.prepare(qr));
desk.record(qr,paid);
assert.equal(qr.pending[0].payment,"СБП");
assert.equal(qr.pending[0].saving,9999);
assert.throws(()=>desk.record(qr,paid));
assert.equal(qr.pending.length,1);
const revoked=open();
desk.quantity(revoked,"a",1);
revoked.blocked=true;
assert.throws(()=>desk.record(revoked));
const url=new URL(desk.payLink("https://example.org/merch-hub/v1/",
        {phone:"79"+"0".repeat(9),name:"Тест",bank:"Сбер"},paid.due));
assert.equal(url.search,"");
assert.equal(url.pathname,"/merch-hub/v1/pay");
assert.equal(new URLSearchParams(url.hash.slice(1)).get("k"),"40001");
console.log("Web helper: stock, rounding, pending receipts, drafts, revoked access and QR OK");
