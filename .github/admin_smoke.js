"use strict";
// Ephemeral local databases, loopback and an isolated browser context only.
const {webkit,chromium}=require("playwright"),assert=require("node:assert/strict");
const {spawn}=require("node:child_process"), {once}=require("node:events");
const {createInterface}=require("node:readline");
const fixture=`
import sys
sys.path.insert(0,".")
from tempfile import TemporaryDirectory
from pathlib import Path
from wsgiref.simple_server import make_server, WSGIRequestHandler
import admin,merch,time,json,base64
from contextlib import closing
class Quiet(WSGIRequestHandler):
    def log_message(self,*a): pass
with TemporaryDirectory() as tmp:
    db=Path(tmp)/"test.sqlite"
    control=Path(tmp)/"operator.sqlite"
    shop=merch.create_app(db)
    console=admin.create_app(db,control)
    now=int(time.time())
    def handle(env,start):
        if env["PATH_INFO"].startswith("/merch-admin/"):
            def local(s,h):
                start(s,[(k,v.replace("; Secure;",";") if k=="Set-Cookie" else v) for k,v in h])
            return console(env,local)
        return shop(env,start)
    with make_server("127.0.0.1",0,handle,handler_class=Quiet) as http:
        admin.ORIGIN="http://127.0.0.1:"+str(http.server_port)
        admin.COOKIE="local-admin"
        ticket=admin.enroll(control,now)
        with closing(merch.connect(control)) as db:
            secret=db.execute("SELECT factor FROM setup").fetchone()[0]
        print(json.dumps([admin.ORIGIN,ticket,admin.totp(secret,now//30)]),flush=True)
        http.serve_forever()
`;
async function test(mobile){
    const server=spawn(process.env.PYTHON||"python3",["-B","-u","-c",fixture],{cwd:"server",windowsHide:true,stdio:["ignore","pipe","inherit"]});
    let browser;
    try{
        const [line]=await once(createInterface({input:server.stdout}),"line");
        const [url,ticket,code]=JSON.parse(line),errors=[];
        browser=mobile?await webkit.launch():await chromium.launch({channel:"msedge",headless:true});
        const ctx=await browser.newContext({viewport:mobile?{width:360,height:780}:{width:1180,height:840}});
        const p=await ctx.newPage();
        const sales=await browser.newPage();
        for(const page of [p,sales]){
            page.setDefaultTimeout(7500);
            page.on("pageerror",e=>errors.push(e.message));
        }
        const check=async title=>{
            await p.waitForFunction(()=>!busy);
            assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),title);
            if(process.env.ADMIN_SHOTS)await p.screenshot({path:process.env.ADMIN_SHOTS+"/"+title+Number(mobile)+".png"});
        };
        await sales.goto(url+"/merch-hub/v1/app/");
        await sales.waitForFunction(()=>cacheReady);
        await sales.evaluate(async()=>{
            const info=await Network.api("register",{login:"operator1",shop:"Мастерская",device:"Тест",recovery:"C".repeat(20)});
            await Vault.change(d=>{d.auth=info;d.bound=info.login;d.name="Мастерская";d.autoBackup=false;});
            await Network.api("teams/"+"a".repeat(32)+"/open",{name:"Смена",version:2,
                items:[{id:"p",quantity:5,priceKop:15000,name:"Тестовый товар"}],photos:{p:"/9j/2Q=="}});
            await syncAll();
        });
        await sales.waitForFunction(()=>Vault.data.accessKey);
        await p.goto(url+"/merch-admin/#"+ticket);
        await p.waitForSelector("#qr img");
        assert.ok(!p.url().includes("#"));
        assert.equal(await p.getAttribute("[name=password]","minlength"),"11");
        const password=require("node:crypto").randomBytes(8).toString("hex").slice(0,11);
        for(const field of ["password","repeat"])await p.fill("[name="+field+"]",password);
        await p.fill("[name=otp]",code);
        await p.click("#login button");
        const tap=async action=>{await p.click("[data-action="+action+"]");await p.waitForFunction(()=>!busy);};
        await p.waitForSelector("[data-action=profile]");
        await check("users");
        await tap("profile");
        await check("profile");
        await tap("shop");await check("shop");await tap("back");
        await tap("team");
        await p.locator("summary").filter({hasText:"Товары"}).first().click();
        await p.locator("summary").filter({hasText:"Тестовый товар"}).first().click();
        await tap("teamPhoto");
        await p.locator("dialog img").waitFor();
        await tap("close");await tap("back");
        async function action(name){
            await tap(name);
            await p.fill("dialog [name=confirm]","operator1");
            await p.fill("dialog [name=reason]","Тестовая проверка");
            await p.click("dialog form button:not([type=button])");
            await p.waitForFunction(()=>!busy&&!modal.open);
        }
        await action("ban");
        await sales.evaluate(()=>checkAccess());
        await sales.waitForFunction(()=>locked&&Vault.data.accessBlocked);
        await sales.context().setOffline(true);
        await sales.reload();
        await sales.waitForSelector("[data-act=accessCheck]");
        assert.equal(await sales.locator("#nav button").count(),0);
        await action("unban");
        await sales.context().setOffline(false);
        await sales.evaluate(()=>checkAccess());
        await sales.waitForFunction(()=>!locked&&!Vault.data.accessBlocked);
        await sales.waitForSelector("#nav button");
        assert.equal(await sales.evaluate(()=>Vault.data.bound),"operator1");
        const other=await p.context().newPage();
        await other.goto(url+"/merch-admin/");
        await other.waitForSelector("#search");
        await tap("list");await tap("history");await check("history");
        await p.click("#exit");await p.waitForSelector("#login");
        await other.waitForSelector("#login");
        assert.equal(await other.getAttribute("[name=password]","minlength"),"11");
        await check("login");
        assert.deepEqual(errors,[]);
        console.log(mobile?"WebKit mobile OK":"Edge desktop OK");
    }finally{if(browser)await browser.close();server.kill();}
}
test(true).then(()=>test(false)).catch(e=>{console.error(e);process.exitCode=1;});
