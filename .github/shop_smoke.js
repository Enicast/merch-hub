"use strict";
// Two independent owner profiles on an isolated local server. No production credentials.
const {webkit,chromium}=require("playwright"),assert=require("node:assert/strict");
const {spawn}=require("node:child_process"), {once}=require("node:events");
const {createInterface}=require("node:readline"),path=require("node:path");
const fixture=`
import sys
sys.path.insert(0,".")
from tempfile import TemporaryDirectory
from pathlib import Path
from wsgiref.simple_server import make_server, WSGIRequestHandler
import merch
class Quiet(WSGIRequestHandler):
    def log_message(self,*a): pass
with TemporaryDirectory() as tmp:
    app=merch.create_app(Path(tmp)/"test.sqlite")
    lose=[False]
    def handle(env,start):
        if env["PATH_INFO"]=="/drop":
            lose[0]=env["REQUEST_METHOD"]=="POST"
            start("200 OK",[])
            return [b""]
        if lose[0] and env["PATH_INFO"].endswith("/snapshots/auto"):
            app(env,lambda *a:None)
            start("503 Unavailable",[("Content-Type","application/json")])
            return [b"{}"]
        return app(env,start)
    with make_server("127.0.0.1",0,handle,handler_class=Quiet) as http:
        print(http.server_port,flush=True)
        http.serve_forever()
`;
const server=spawn(process.env.PYTHON||"python3",["-B","-u","-c",fixture],{cwd:"server",windowsHide:true,stdio:["ignore","pipe","inherit"]});
const browsers=[],errors=[];
async function run(){
    const [port]=await once(createInterface({input:server.stdout}),"line");
    const api="http://127.0.0.1:"+Number(port)+"/merch-hub/v1/";
    async function open(w,h,desktop=false){
        const browser=desktop?await chromium.launch({channel:"msedge",headless:true}):await webkit.launch();
        browsers.push(browser);
        const context=await browser.newContext({viewport:{width:w,height:h},isMobile:!desktop,hasTouch:!desktop});
        const p=await context.newPage();
        p.setDefaultTimeout(7500);
        p.on("pageerror",e=>errors.push(e.message));
        await p.goto(api+"app/");
        await p.waitForFunction(()=>cacheReady);
        const tap=async(a,k)=>{
            await p.waitForFunction(()=>!busy);
            await p.locator((await p.locator("dialog").isVisible()?"dialog ":"")+'[data-act="'+a+'"]:visible'+
                (k==null?"":'[data-k="'+k+'"]')).first().click();
            await p.waitForFunction(()=>!busy);
        };
        const fill=(k,v)=>p.locator('dialog [name="'+k+'"]').fill(String(v));
        const submit=async()=>{await p.locator("dialog button[type=submit]").click();await p.waitForFunction(()=>!busy);};
        const shot=async n=>{
            assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),n);
            if(process.env.SHOTS)await p.screenshot({path:path.join(process.env.SHOTS,n+".png")});
        };
        async function auth(login,code){
            await tap("more");await tap("account");await tap("auth",code?"login":"register");
            assert.ok(await p.isChecked('[name="sync"]'));
            assert.ok(await p.isChecked('[name="autoBackup"]'));
            await fill("login",login);
            if(code)await fill("code",code);else {await fill("name","Лист");await p.check('[name="saved"]');}
            await submit();
            await p.waitForFunction(()=>Vault.data.auth?.shop);
        }
        async function sync(){
            await p.evaluate(()=>document.activeElement?.blur());
            for(let i=0;i<5;i++){
                await p.evaluate(()=>syncAll());
                if(await p.evaluate(()=>Vault.data.exchange?.seen>0&&Vault.data.exchange.seq===Vault.data.exchange.seen&&!Vault.data.exchange.dirty))return;
                await p.waitForTimeout(300);
            }
            throw Error(await p.evaluate(()=>Exchange.status(Vault.data)));
        }
        async function sell(){
            await tap("products");await tap("sell");await tap("pick");
            await shot(desktop?"pc-sale":"ipad-sale");
            await tap("sidePlus");await tap("cart");await tap("method","1");await tap("billCash","500");await submit();
        }
        return {p,tap,fill,submit,auth,sync,context,sell,shot};
    }
    const a=await open(820,1180),b=await open(1440,900,true);
    await a.tap("newProduct");await a.fill("name","Кот");await a.fill("stock",10);await a.fill("price",150);
    await a.p.setInputFiles("dialog input[type=file]",path.join("server","helper","icon.png"));
    await a.submit();
    const copies=p=>p.evaluate(()=>Network.api(Network.snapshots(Vault.data)));
    // Connecting a new shop starts exchange without the manual sync button.
    await a.auth("cats");
    await a.p.waitForFunction(()=>Vault.data.exchange?.seen>0);
    await a.sync();
    await a.p.waitForFunction(()=>Vault.data.backed>0);
    assert.equal((await copies(a.p)).revision,1);
    await a.p.evaluate(()=>Vault.change(d=>{delete d.auth.shop;},{mark:false}));
    await a.p.evaluate(()=>syncAll());
    assert.ok(await a.p.evaluate(()=>Vault.data.auth.shop===Vault.data.exchange.shop));
    await a.tap("device");const code=await a.p.locator("#code").innerText();await a.tap("dismiss");
    await b.auth("cats",code);
    await b.p.waitForFunction(()=>Vault.data.exchange?.seen>0);
    await b.sync();
    await b.p.waitForFunction(()=>Vault.data.backed>0);
    assert.equal((await copies(b.p)).revision,1);
    assert.equal(await b.p.evaluate(()=>store().products[0]?.stock),10);
    const originalPhoto=await a.p.evaluate(()=>Vault.photo(store().products[0].id));
    assert.ok(originalPhoto.startsWith("data:image/jpeg;base64,"));
    assert.equal(await b.p.evaluate(()=>Vault.photo(store().products[0].id)),originalPhoto);
    await a.context.setOffline(true);await b.context.setOffline(true);
    await a.sell();await b.sell();
    await a.p.evaluate(()=>Vault.change((d,s)=>{s.products[0].price=175;}));
    await b.p.evaluate(()=>Vault.change((d,s)=>{s.products[0].price=180;s.products[0].name="Кот в листьях";}));
    await a.p.reload();await a.p.waitForFunction(()=>cacheReady);
    await a.context.setOffline(false);await a.sync();await b.context.setOffline(false);await b.sync();await a.sync();
    for(const {p} of [a,b])assert.deepEqual(await p.evaluate(()=>[store().products[0].stock,store().receipts.length,store().products[0].name]),[6,2,"Кот в листьях"]);
    await b.tap("more");await b.tap("account");await b.tap("resolve");await b.tap("chooseOther");await b.sync();await a.sync();
    assert.equal(await a.p.evaluate(()=>store().products[0].price),180);
    assert.deepEqual(await a.p.evaluate(()=>Vault.data.exchange.conflicts),{});
    await a.p.evaluate(()=>Vault.change(d=>{d.backed=Date.now()-70000;},{mark:false}));
    await a.sync();
    const snapshot=await a.p.evaluate(async()=>{
        const path=Network.snapshots(Vault.data);
        return Vault.validate((await Network.api(path+"/"+Vault.data.base)).snapshot).store;
    });
    assert.equal(snapshot.receipts.length,2);
    assert.equal(snapshot.products[0].stock,6);
    await a.tap("more");await a.tap("backups");await a.shot("ipad-autobackup");
    const previous=await a.p.evaluate(()=>Vault.data.exchange.replica);
    await a.tap("versions");await a.tap("restore");
    for(const k of ["sync","autoBackup"])assert.ok(await a.p.isChecked('[name="'+k+'"]'));
    await a.p.check('[name="confirm"]');await a.submit();
    await a.p.waitForFunction(old=>Vault.data.exchange?.replica!==old&&Vault.data.exchange?.seen>0,previous);
    assert.deepEqual(await a.p.evaluate(()=>[store().receipts.length,store().products[0].stock,Vault.data.autoBackup]),[2,6,true]);
    assert.equal(await a.p.evaluate(()=>Vault.photo(store().products[0].id)),originalPhoto);
    await a.tap("more");await a.tap("backups");await a.tap("auto");
    assert.equal(await a.p.evaluate(()=>Vault.data.autoBackup),false);
    await a.tap("more");await a.tap("account");await a.tap("newAccount");
    await a.p.locator("dialog button[type=submit]").click();
    await a.p.waitForFunction(()=>typeof Vault!=="undefined"&&Vault.data&&Vault.slot!=="main");
    assert.equal(await a.p.evaluate(()=>store().products.length),0);
    await a.auth("dogs");await a.sync();
    assert.equal(await a.p.evaluate(()=>store().receipts.length),0);
    assert.equal((await copies(a.p)).revision,0);
    await a.tap("exchange");await a.submit();
    // Lose the response after the server commits. A retry must reuse that copy.
    const drop=new URL("/drop",api).href;
    await a.context.request.post(drop);
    await a.p.evaluate(()=>Vault.change((d,s)=>{s.products.push({id:"badge",name:"Значок",stock:1,price:50});}));
    await a.p.evaluate(()=>syncAll());
    await a.p.waitForFunction(()=>Network.notice.includes("отложено"));
    assert.deepEqual(await a.p.evaluate(()=>[Vault.data.autoBackup,Vault.data.dirty]),[true,true]);
    assert.equal((await copies(a.p)).revision,1);
    await a.context.request.get(drop);
    await a.p.evaluate(()=>syncAll());
    await a.p.waitForFunction(()=>Vault.data.backed>0);
    assert.equal((await copies(a.p)).revision,1);
    await a.context.setOffline(true);
    await a.tap("accounts");await a.p.locator('[data-act="switchAccount"][data-k="main"]').click();
    await a.p.waitForFunction(()=>typeof Vault!=="undefined"&&Vault.data?.auth?.login==="cats");
    assert.equal(await a.p.evaluate(()=>store().receipts.length),2);
    assert.equal(await a.p.evaluate(()=>Vault.data.autoBackup),false);
    // Upgrade the two legacy forms of auto=false, without contacting the server.
    for(const [base,expected] of [[1,false],[null,true]]){
        await a.p.evaluate(base=>Vault.change(d=>{
            delete d.autoBackup;d.auto=false;d.base=base;d.backed=base?1:0;
        },{mark:false}),base);
        await a.p.reload();await a.p.waitForFunction(()=>cacheReady);
        assert.equal(await a.p.evaluate(()=>Vault.data.autoBackup),expected);
    }
    // Migrate profiles without a stored decision and retain both explicit off switches.
    for(const [state,expected] of [["missing",true],["disabled",false],["legacyLocal",false]]){
        await a.p.evaluate(state=>Vault.change(d=>{
            delete d.auto;
            if(state==="missing"){delete d.exchange;delete d.autoBackup;}
            else if(state==="disabled"){d.exchange.enabled=false;d.autoBackup=false;}
            else{delete d.exchange;d.autoBackup=false;}
        },{mark:false}),state);
        await a.p.reload();await a.p.waitForFunction(()=>cacheReady);
        assert.deepEqual(await a.p.evaluate(()=>[Vault.data.exchange.enabled,Vault.data.autoBackup]),[expected,expected]);
        await a.tap("more");await a.tap("account");await a.tap("auth","recover");
        for(const k of ["sync","autoBackup"])assert.equal(await a.p.isChecked('[name="'+k+'"]'),expected);
        await a.tap("dismiss");
    }
    // Declining the first upload must survive a restart and a later login form.
    await b.tap("more");await b.tap("account");await b.tap("newAccount");
    await b.p.locator("dialog button[type=submit]").click();
    await b.p.waitForFunction(()=>typeof Vault!=="undefined"&&Vault.data&&Vault.slot!=="main");
    await b.tap("more");await b.tap("account");await b.tap("auth","register");
    await b.fill("login","local_only");await b.fill("name","Локальный");
    await b.p.check('[name="saved"]');
    for(const k of ["sync","autoBackup"])await b.p.uncheck('[name="'+k+'"]');
    await b.submit();
    await b.p.waitForFunction(()=>Vault.data.auth?.shop);
    await b.p.evaluate(()=>Vault.change((d,s)=>{s.products.push({id:"personal",name:"Тест",price:30,stock:1});}));
    await b.p.reload();await b.p.waitForFunction(()=>cacheReady);
    await b.p.evaluate(()=>syncAll());
    assert.equal((await copies(b.p)).revision,0);
    assert.equal(await b.p.evaluate(async()=>(await Network.api("shops/"+Vault.data.auth.shop+"/sync")).revision),0);
    await b.tap("more");await b.tap("account");await b.tap("auth","login");
    for(const k of ["sync","autoBackup"])assert.equal(await b.p.isChecked('[name="'+k+'"]'),false);
    assert.deepEqual(errors,[]);
    console.log("iPad + desktop: device code, photos, two offline sales, price conflict, automatic backups, opt-out and offline account switch OK");
}
run().catch(e=>{console.error(e);console.error(errors);process.exitCode=1;}).finally(async()=>{for(const b of browsers)await b.close();server.kill();});
