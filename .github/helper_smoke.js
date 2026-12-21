"use strict";
// Disposable local market. Run from repo root with Playwright, pngjs and jsqr available.
const fs=require("node:fs"), path=require("node:path"), {spawn}=require("node:child_process");
const assert=require("node:assert/strict");
const {once}=require("node:events");
const {createInterface}=require("node:readline");
const {webkit,chromium}=require("playwright");
const jsQR=require("jsqr"), {PNG}=require("pngjs");
const dir=process.env.SHOTS;
const fixture=String.raw`
import sys
sys.path.insert(0,".")
from wsgiref.simple_server import make_server, WSGIRequestHandler
from tempfile import TemporaryDirectory
from pathlib import Path
import merch
class Quiet(WSGIRequestHandler):
    def log_message(self,*a): pass
with TemporaryDirectory() as tmp:
    app=merch.create_app(Path(tmp)/"test.sqlite")
    lose=[True]
    def run(env,start):
        if env["PATH_INFO"].endswith("/sale") and lose[0] and env.get("HTTP_X_LOCAL_OWNER")!="yes":
            lose[0]=False
            result=app(env,lambda *a:None)
            start("503 Unavailable",[("Content-Type","application/json")])
            return [b"{}"]
        return app(env,start)
    with make_server("127.0.0.1",0,run,handler_class=Quiet) as http:
        print(http.server_port,flush=True)
        http.serve_forever()
`;
const server=spawn(process.env.PYTHON || "python3",["-B","-u","-c",fixture],{cwd:"server",windowsHide:true,stdio:["ignore","pipe","inherit"]});
let browser;
async function run(){
    const lines=createInterface({input:server.stdout});
    const [port]=await Promise.race([once(lines,"line"),once(server,"exit").then(()=>{throw Error("Server failed")})]);
    const api="http://127.0.0.1:"+Number(port)+"/merch-hub/v1/";
    async function request(route,payload,token) {
        const res=await fetch(api+route,{method:payload?"POST":"GET",body:JSON.stringify(payload),
            headers:{"Content-Type":"application/json","X-Local-Owner":"yes",...(token?{Authorization:"Bearer "+token}:{})}});
        if(!res.ok) throw Error(route+" "+res.status);
        return res.json();
    }
    const owner=await request("register",{login:"demo",shop:"Тест",device:"A",recovery:"A".repeat(20)});
    const room="teams/"+"a".repeat(32)+"/";
    const team=(route,payload)=>request(room+route,payload,owner.token);
    const items=["Кот в листьях","Веточка","Облако","Полдень"].map((name,i)=>({name,id:"p"+i,quantity:3,priceKop:25000,zone:i%2?"Стол":"Стенд"}));
    const photos={};
    if(process.env.DEMO) for(const [i,p] of items.entries()) photos[p.id]=fs.readFileSync(path.join(process.env.DEMO,"demo"+i+".jpg")).toString("base64");
    const transfer={phone:"79"+"0".repeat(9),bank:"Сбер",name:"Тест"};
    await team("open",{name:"Летний маркет",items,version:2,photos,transfer,
        deals:[{id:"d",title:"Два за 400",ids:["p0","p1"],base:25000,units:2,amount:40000}]});
    await team("board",{board:[{id:"b".repeat(32),number:1,status:"pickup"}]});
    const engine=process.env.ENGINE||"webkit";
    browser=await (engine==="webkit"?webkit:chromium).launch({headless:true,...(engine==="edge"?{channel:"msedge"}:{})});
    const context=await browser.newContext({viewport:{width:390,height:844},isMobile:true,hasTouch:true,locale:"ru-RU",colorScheme:"light"});
    const errors=[];
    let page;
    function setup(p){
        page=p;
        p.setDefaultTimeout(7500);
        p.on("pageerror",err=>{errors.push(err.message);console.error("Page error",err.message.slice(0,200));});
        p.on("console",msg=>{if(msg.type()==="error") console.log("Console:",msg.text().slice(0,125));});
    }
    setup(await context.newPage());
    const shot=async n=>{if(dir) await page.screenshot({caret:"initial",path:path.join(dir,engine+"-"+n+".png")});};
    const tap=async(action,v)=>page.locator((await page.locator("dialog").isVisible()?"dialog ":"")+'[data-action="'+action+'"]'+(v===undefined?"":'[data-value="'+v+'"]')).first().click();
    const show=t=>page.getByText(t,{exact:false}).first().waitFor();
    const queue=n=>page.waitForFunction(n=>Ledger.data.pending.length===n,n);
    const add=()=>page.locator(".product").first().click();
    const url=api+"helper/";
    try {
        await page.goto(url);
        console.log("browser",engine,await page.evaluate(()=>[!!navigator.serviceWorker,!!window.indexedDB]));
        await page.waitForTimeout(900);
        await shot("login");
        await page.waitForFunction(()=>!document.getElementById("submitJoin").disabled,null,{timeout:20000});
        const invitation=await team("invite",{});
        await page.fill("#name","Саша"); // Temporary helper only.
        await page.fill("#code",invitation.code);
        await page.click("#submitJoin");
        await show("Кот в листьях");
        await tap("tab","shift");
        await show("Готово без сети");
        await tap("tab","sales");
        await page.waitForTimeout(300);
        await shot("catalog");
        console.log("Joined, worker ready");
        await tap("zone","Стенд");
        assert.equal(await page.locator(".tile").count(),2);
        await tap("zone","");
        await context.setOffline(true);
        await add();
        await tap("cart");
        await tap("quantity");
        await tap("preset");
        await page.click("#numberForm .primary");
        await tap("method","1");
        await page.locator(".bills button").first().waitFor({state:"visible"});
        assert.deepEqual(await page.locator(".bills button").allTextContents(),["50","100","500","1000","2000","5000"]);
        await tap("bill","50");
        await show("Не хватает 600");
        await tap("bill","100");
        await show("Не хватает 550");
        await tap("bill","500");
        await show("Не хватает 150");
        assert.equal(await page.locator("[data-action=pay]").isDisabled(),false);
        await shot("split");
        await tap("split","2");
        await show("Наличные 500");
        assert.equal(await page.locator("#qr").count(),0);
        await tap("cart");
        await tap("split","3");
        await page.waitForSelector("#qr");
        const split=PNG.sync.read(Buffer.from((await page.locator("#qr").evaluate(e=>e.toDataURL())).split(",")[1],"base64"));
        assert.ok(jsQR(new Uint8ClampedArray(split.data),split.width,split.height)?.data.includes("&k=15000&"));
        await tap("cart");
        await tap("bill","1000");
        await show("Сдача 350");
        await shot("cash");
        await tap("park");
        await show("Отложено");
        await add();
        await tap("cart");
        assert.equal(await page.getByText("Карта",{exact:true}).count(),0);
        await tap("pay");
        assert.equal(await page.locator("#qr").count(),0);
        await tap("received");
        await queue(1);
        await page.close();
        setup(await context.newPage());
        await page.goto(url);
        await show("Кот в листьях");
        await queue(1);
        assert.equal(await page.locator(".pic img").count(),Object.keys(photos).length);
        await tap("drafts");
        await tap("resume");
        await show("Проверьте остатки");
        await tap("minus");
        await show("Сдача 600");
        await page.locator("#sheet .primary:enabled").waitFor();
        await tap("pay");
        await queue(2);
        console.log("Offline reload, drafts and two queued receipts OK");
        await page.locator(".product").nth(1).click();
        await tap("cart");
        await tap("method","1");
        await tap("bill","100");
        await tap("split","3");
        await page.waitForSelector("#qr");
        const img=PNG.sync.read(Buffer.from((await page.locator("#qr").evaluate(e=>e.toDataURL())).split(",")[1],"base64"));
        assert.ok(jsQR(new Uint8ClampedArray(img.data),img.width,img.height)?.data.startsWith(api+"pay#p="+transfer.phone+"&k=15000&"));
        await tap("cart");
        await queue(2);
        await tap("split","3");
        await tap("received");
        await queue(3);
        await tap("demand");
        await queue(4);
        // Simulate an Android author selling the same last unit during the network outage.
        await team("sale",{request:"other",time:Date.now(),payment:"Карта",cart:[{id:"p0",priceKop:25000,quantity:1}],saving:0});
        await context.setOffline(false);
        await tap("sync");
        await page.waitForFunction(()=>!syncing);
        await tap("sync");
        await queue(0);
        const remote=await team("state/0");
        assert.ok(!JSON.stringify(await page.evaluate(async()=>{const out=[];for(const k of await caches.keys()) for(const req of await (await caches.open(k)).keys()) out.push(req.url);return out;})).includes('/teams/'));
        assert.equal(remote.sales.length,5);
        assert.equal(remote.sales.find(s=>s.payment==="QR").cashKop,10000);
        assert.equal(new Set(remote.sales.map(s=>s.request)).size,5);
        assert.equal(remote.items[0].quantity,-1);
        assert.equal(remote.items[1].quantity,2);
        assert.deepEqual(remote.sales.slice(1,4).map(s=>s.payment),["СБП","Наличные","QR"]);
        console.log("QR, resending after lost acknowledgement, reconciliation OK");
        await team("recipient",{});
        await tap("sync");
        await page.waitForFunction(()=>!syncing && !data().state.transfer);
        await context.setOffline(true);
        await page.locator(".product").nth(2).click();
        await tap("cart");
        assert.equal(await page.locator('[data-action="method"][data-value="3"]').count(),0);
        assert.equal(await page.locator(".methods button").count(),2);
        await tap("pay");
        await tap("received");
        await queue(1);
        await team("kick",{id:remote.helpers[0].id});
        await context.setOffline(false);
        await show("Попросите новый код");
        await queue(1);
        const replacement=await team("invite",{});
        await tap("rejoin");
        await page.fill("#code",replacement.code);
        await page.click("#submitJoin");
        await show("Кот в листьях");
        await queue(0);
        assert.equal((await team("state/0")).sales.length,6);
        console.log("New same-room invite restored pending receipt after access was revoked");
        await tap("tab","chat");
        await page.fill("#message","На месте");
        await page.click("#sendBtn");
        await show("На месте");
        await tap("tab","shift");
        await tap("pickup");
        await tap("give");
        await show("Выдан");
        await tap("tab","sales");
        await page.emulateMedia({colorScheme:"dark"});
        await page.setViewportSize({width:320,height:640});
        await page.locator(".product").nth(1).click();
        await tap("cart");
        await shot("compact");
        assert(await page.evaluate(()=>document.querySelector(".details").scrollWidth<=document.querySelector(".details").clientWidth+1));
        await tap("clear");
        await tap("clearNow");
        await page.locator("dialog").waitFor({state:"hidden"});
        await tap("tab","shift");
        await page.waitForFunction(()=>!syncing);
        await tap("leave");
        await tap("leaveNow");
        await page.waitForSelector("#submitJoin");
        assert.equal((await team("state/0")).helpers.length,0);
        assert.deepEqual(errors,[]);
        console.log("Chat, pickup, dark mode and end shift OK");
    } catch (e) {
        await shot("error").catch(()=>{});
        console.log(await page.locator("body").innerText({timeout:1000}).then(s=>s.slice(0,500)).catch(()=>"No page"));
        throw e;
    }
}
run().catch(e=>{console.error(e.message.slice(0,500),e.stack.split("\n").filter(l=>l.includes("smoke")).slice(-2));process.exitCode=1;})
    .finally(async()=>{if(browser) await browser.close();server.kill();});
