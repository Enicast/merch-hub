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
import sys, hashlib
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
    pause=[False]
    live=[app]
    def run(env,start):
        if env["PATH_INFO"].endswith("/upgrade"):
            pause[0]=True
            old=merch.web_bundle
            def bundle(owner=False):
                assets=old(owner)
                if owner:
                    before=hashlib.sha256(assets[""]).hexdigest().encode()
                    assets[""]=assets[""].replace(b"<body>",b"<body data-build='2'>")
                    assets["sw.js"]=assets["sw.js"].replace(b"merch-hub-owner-",b"merch-hub-owner-alt-").replace(
                        before,hashlib.sha256(assets[""]).hexdigest().encode())
                return assets
            merch.web_bundle=bundle
            live[0]=merch.create_app(Path(tmp)/"test.sqlite")
            start("200 OK",[])
            return [b"ok"]
        if env["PATH_INFO"].endswith("/resume"):
            pause[0]=False
            start("200 OK",[])
            return [b"ok"]
        if pause[0] and "/teams/" in env["PATH_INFO"]:
            start("503 Unavailable",[("Content-Type","application/json")])
            return [b"{}"]
        if env["PATH_INFO"].endswith("/sale") and lose[0] and env.get("HTTP_X_LOCAL_OWNER")!="yes":
            lose[0]=False
            result=app(env,lambda *a:None)
            start("503 Unavailable",[("Content-Type","application/json")])
            return [b"{}"]
        return live[0](env,start)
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
    const engine=process.env.ENGINE||"webkit";
    browser=await (engine==="webkit"?webkit:chromium).launch({headless:true,...(engine==="edge"?{channel:"msedge"}:{})});
    let context=await browser.newContext({viewport:{width:390,height:844},isMobile:true,hasTouch:true,acceptDownloads:true});
    let page;
    const errors=[];
    const setup=async()=>{
        page=await context.newPage();
        page.setDefaultTimeout(7500);
        page.on("pageerror",e=>{errors.push(e.message);console.error("Page error",e.message);});
        page.on("console",msg=>{if(msg.type()==="error"&&!msg.text().includes("stylesheet")) console.log(msg.text().slice(0,120));});
        await page.goto(api+"app/");
        await page.waitForSelector("#nav button");
    };
    const tap=async(a,k)=>{await page.waitForFunction(()=>!busy);await page.locator((await page.locator("dialog").isVisible()?"dialog ":"")+'[data-act="'+a+'"]'+
        (k==null?"":'[data-k="'+k+'"]')).first().click();await page.waitForFunction(()=>!busy);};
    const fill=(k,v)=>page.locator('dialog [name="'+k+'"]').fill(String(v));
    const submit=async()=>{
        await page.locator("dialog button[type=submit]").click();
        await page.waitForFunction(()=>!busy);
    };
    const shot=async n=>{
        assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth+1),"Overflow · "+n);
        if(dir)await page.screenshot({path:path.join(dir,engine+"-"+n+".png")});
    };
    try {
        await setup();
        await page.waitForFunction(()=>cacheReady,null,{timeout:18000});
        await shot("home");await tap("newProduct");
        await fill("name","Кот в листьях");await fill("stock",15);
        await fill("price",250);await fill("cost",50);await fill("tags","Стикеры, Лето");
        if(process.env.DEMO)await page.setInputFiles("dialog input[type=file]",path.join(process.env.DEMO,"demo0.jpg"));
        await submit();
        await tap("detail");await tap("copyProduct");await fill("name","Веточка");
        if(process.env.DEMO)await page.setInputFiles("dialog input[type=file]",path.join(process.env.DEMO,"demo1.jpg"));
        await submit();await tap("products");await shot("products");
        await tap("shelves");await tap("newShelf");await fill("name","Кофейня");await submit();
        await tap("supply");await page.locator("dialog .choose input").first().fill("3");await submit();
        await tap("packSupply");await tap("sendSupply");await submit();await tap("movement");await submit();
        assert.equal(await page.evaluate(()=>store().shelves[0].balances[0].quantity),2);
        await shot("shelf");
        await tap("more");await tap("account");await tap("auth","register");
        await fill("login","paper_shop");await fill("name","Лист");
        await page.check('[name="saved"]');await submit();
        await tap("more");await tap("settings");await tap("recipient");
        await page.check('[name="active"]');await fill("phone","9000000000");await fill("name","Тест");await submit();
        await tap("markets");await tap("newMarket");await fill("name","Летний маркет");await fill("rent",100);await submit();
        await tap("pack");await page.locator(".choose input").first().fill("10");await page.locator(".choose input").last().fill("5");await submit();
        await tap("packed");await page.locator('[data-act="packed"]').last().click();
        await tap("deals");await fill("value","650");await submit();await tap("start");await submit();
        await shot("market");
        await tap("team");await tap("invite");
        const code=await page.locator("#code").innerText();
        const guest=await request("assist",{code,name:"Android",version:2});
        const peer=(op,data)=>request("teams/"+guest.room+"/"+op,data,guest.token);
        const remote=await peer("state/0");
        assert.equal(remote.items.length,2);
        assert.equal(remote.transfer.bank,"Т-Банк");
        assert.ok(!JSON.stringify(remote).includes("cost"));
        await tap("dismiss");await tap("currentMarket");await tap("sell");
        await context.setOffline(true);
        await tap("pick");await tap("pick");await tap("pick");await tap("cart");await tap("method","1");
        await tap("billCash","500");await shot("split");await tap("split","3");
        const png=PNG.sync.read(await page.locator("#qr").screenshot());
        const qr=jsQR(png.data,png.width,png.height);
        assert.equal(new URLSearchParams(new URL(qr.data).hash.slice(1)).get("k"),"15000");
        await submit();
        await page.waitForFunction(()=>cur().webTeam.pending.length===1);
        await tap("pick");await tap("cart");await tap("park");
        await page.close();await setup();
        assert.deepEqual(await page.evaluate(()=>[store().receipts.length,active(store())[0].parked.length,active(store())[0].webTeam.pending.length]),[1,1,1]);
        const cat=remote.items.find(p=>p.name==="Кот в листьях");
        const ticket={request:"android-1",time:Date.now(),payment:"Наличные",cart:[{id:cat.id,quantity:1,priceKop:25000}]};
        await peer("sale",ticket);await peer("sale",ticket);
        await tap("sell");await tap("parked");await tap("resume");
        await fetch(api+"upgrade");
        await context.setOffline(false);
        await page.evaluate(async()=>{const r=await navigator.serviceWorker.getRegistration();await r.update();});
        await page.waitForFunction(()=>upgrade);
        assert.equal(await page.locator("dialog[open]").count(),1);
        await page.close();await pagePause();await setup();
        assert.equal(await page.getAttribute("body","data-build"),"2");
        assert.equal(await page.evaluate(()=>active(store())[0].cart.lines.length),1);
        assert.equal(await page.evaluate(()=>active(store())[0].webTeam.pending.length),1);
        await fetch(api+"resume");
        await page.evaluate(async()=>{for(let i=0;i<3;i++)try{await Network.sync(active(store())[0].id);}catch{}});
        await page.waitForFunction(()=>store().receipts.length===2&&!active(store())[0].webTeam.pending.length);
        assert.deepEqual(await page.evaluate(()=>[store().products[0].stock,active(store())[0].goods[0].sold]),[8,4]);
        await tap("sell");await tap("cart");await tap("clearCart");await submit();
        await tap("sketch");await tap("newSketch");await fill("name","Портрет");await fill("price",200);
        await fill("pay",200);await page.check('[name="ready"]');await submit();
        await page.evaluate(()=>Network.sync(cur().id));
        const board=(await peer("state/0")).board;
        await peer("give",{id:board[0].id});await peer("leave",{});
        await tap("currentMarket");await tap("team");await tap("endTeam");await submit();
        await tap("results");await shot("report");
        assert.equal(await page.evaluate(()=>report(store(),cur()).profit),80000);
        await tap("closeMarket");await submit();
        const local=await page.evaluate(()=>JSON.stringify(Vault.snapshot(true)));
        assert.ok(!local.includes("token")&&!local.includes("9000000000"));
        await tap("more");await tap("backups");await tap("upload");await submit();
        await tap("versions");await tap("restore");await page.check('[name="confirm"]');await submit();
        assert.equal(await page.evaluate(()=>store().receipts.length),3);
        // A fresh device has neither the previous IndexedDB database nor a session.
        await page.close();
        context=await browser.newContext({viewport:{width:320,height:680},colorScheme:"dark",isMobile:true,hasTouch:true});
        await setup();
        await tap("backups");await tap("import");
        const upload=payload=>page.setInputFiles("dialog input[type=file]",{name:"shop.json",mimeType:"application/json",buffer:Buffer.from(payload)});
        await upload(local);await submit();await page.check('[name="confirm"]');await submit();
        assert.equal(await page.evaluate(()=>store().receipts.length),3);
        assert.equal(await page.evaluate(()=>Vault.data.auth),undefined);
        if(process.env.DEMO)assert.ok(await page.evaluate(()=>Vault.photo(store().products[0].id).startsWith("data:image/")));
        await tap("products");await shot("restored");
        await tap("more");await tap("backups");await tap("import");
        const bad=JSON.parse(local);
        bad.store.products[0].stock=-1;
        await upload(JSON.stringify(bad));await submit();
        assert.equal(await page.evaluate(()=>store().receipts.length),3);
        await tap("dismiss");
        await tap("import");
        await upload(JSON.stringify({format:1,name:"Android",store:{
            products:[{id:"p1",name:"Кот",price:99,cost:45,stock:24,status:"В наличии",photoFile:"demo:0"}],
            markets:[{id:"m1",name:"Маркет",city:"Москва",date:"2026-12-01",salesDone:false}],
            shelves:[{id:"s1",name:"Кофейня",prices:{p1:15000},columns:"Название,Количество,Цена",mapping:["shelfName","quantity","price"]}]
        }}));
        await submit();await page.check('[name="confirm"]');await submit();
        assert.equal(await page.evaluate(()=>store().products[0].stock),24);
        assert.deepEqual(errors,[]);
        console.log(engine+" owner: stock, shelves, team, offline queue, deduplication, QR, safe upgrade, sketches, report and restore OK");
    }catch(err){
        if(page&&!page.isClosed()){
            console.log("Location",await page.evaluate(()=>[document.title,document.querySelector("h1")?.textContent,
                document.querySelector("dialog[open] h2")?.textContent,document.getElementById("toast")?.textContent]));
            if(dir)await page.screenshot({path:path.join(dir,engine+"-error.png")});
        }
        throw err;
    }
}
const pagePause=()=>new Promise(resolve=>setTimeout(resolve,700));
run().catch(e=>{console.error(e);process.exitCode=1;}).finally(async()=>{if(browser)await browser.close();server.kill();});
