// Run with Node. Bank apps and the system clipboard are never contacted.
const assert = require("node:assert/strict");
const vm = require("node:vm");
const fs = require("node:fs");
const code = fs.readFileSync("server/pay.js","utf8");
const phone = "79" + "0".repeat(9);
const fixture = (bank,k) => "#"+new URLSearchParams({p:phone,k,b:bank,n:"Тест & Я"});
const context = {URLSearchParams};
vm.runInNewContext(code,context);

for (const bank of ["Т-Банк","Сбер","Другой"]) {
    for (const [k,rubles] of [[1,"0.01"],[10,"0.10"],[100,"1"],[25001,"250.01"],[99999999,"999999.99"]]) {
        const d = context.details(fixture(bank,k));
        assert.equal(d.amount,rubles);
        assert.equal(d.name,"Тест & Я");
        assert.equal(d.sber,"https://www.sberbank.com/sms/pbpn?requisiteNumber="+phone);
        const t = "tinkoffbank://Main/PayByMobileNumber?numberPhone="+phone+"&amount="+rubles;
        assert.equal(d.tbank,bank==="Другой" ? null : bank==="Сбер" ?
            t+"&workflowType=SBPTransfer&bankMemberId=100000000111" : t);
    }
}
for (const bad of ["","#p=7",fixture("Сбер",0),fixture("Сбер","1.01"),fixture("<html>",1),fixture("Сбер",1)+"&k=2"])
    assert.equal(context.details(bad),null);

async function check(blocked) {
    const calls = [], elements = {};
    const document = {getElementById(id) { return elements[id] ||= {}; }};
    const navigator = {clipboard:{ async writeText(value) {
        if (blocked) throw Error("not allowed");
        calls.push(value);
    }}};
    const window = {location:{hash:fixture("Сбер",30101),assign(url) {calls.push(url);}}};
    vm.runInNewContext(code,{URLSearchParams,window,document,navigator});
    assert.deepEqual(calls,[]);
    await elements.sber.onclick();
    assert.deepEqual(calls,blocked ? [] : ["301.01","https://www.sberbank.com/sms/pbpn?requisiteNumber="+phone]);
    assert.equal(elements.direct.hidden,false);
    assert.equal(elements.total.textContent,"301,01 ₽");
    await elements.number.onclick();
    if (!blocked) assert.equal(calls.at(-1),phone);
    else assert.match(elements.notice.textContent,/недоступно/);
}
Promise.all([check(false),check(true)]).then(()=>console.log("Bank link and clipboard scenarios passed"));
