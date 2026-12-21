from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import merch
from test_merch import ApiTest as _Fixture


class TeamTest(unittest.TestCase):
    request = _Fixture.request

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.db = Path(tmp.name) / "market.db"
        self.app = merch.create_app(self.db)
        self.signup = {"login":"Alice","shop":"Значки","device":"A","recovery":"A"*20}
        self.owner = self.request("POST","/register",self.signup)["token"]
        self.room = "a"*32
        self.url = "/teams/"+self.room+"/"
        self.item = {"name":"Луна","id":"p","priceKop":9999,"quantity":1}
        self.start = {"name":"Маркет","items":[self.item]}
        self.cart = {"request":"first","time":1795000000000,"payment":"Карта","cart":[{"id":"p","priceKop":9999,"quantity":1}]}

    def invite(self):
        self.request("POST",self.url+"open",self.start,self.owner)
        code = self.request("POST",self.url+"invite",{},self.owner)["code"]
        info = {"code":code,"name":"Катя"}
        guest = self.request("POST","/assist",info)["token"]
        self.request("POST","/assist",info,status=401)
        return guest

    def test_rejoin_preserves_drafts_and_does_not_consume_another_invite(self):
        self.request("POST",self.url+"open",self.start,self.owner)
        code=self.request("POST",self.url+"invite",{},self.owner)["code"]
        info={"code":code,"version":2,"name":"Кира","room":"b"*32}
        self.request("POST","/assist",info,status=409)
        info["room"]=self.room
        helper=self.request("POST","/assist",info)["token"]
        for _ in range(2):
            self.request("POST",self.url+"sale",self.cart,helper)
        state=self.request("GET",self.url+"state/0",token=self.owner)
        self.assertEqual(len(state["sales"]),1)
        self.assertEqual(state["items"][0]["quantity"],0)

    def test_self_registration_isolated_and_no_privileges(self):
        self.request("POST","/register",{**self.signup,"login":"alice"},status=409)
        self.request("POST","/register",{**self.signup,"login":"bob","admin":True},status=400)
        me = self.request("GET","/me",token=self.owner)
        self.assertEqual("alice",me["login"])
        self.assertEqual(1,len(me["devices"]))
        bob = self.request("POST","/register",{**self.signup,"login":"Боб"})["token"]
        self.request("GET","/shops/"+me["shops"][0]["id"]+"/snapshots",token=bob,status=404)
        self.request("POST","/register",{**self.signup,"login":"test","existing":me["shops"][0]["id"]},status=400)
        self.request("POST","/admin",{},self.owner,404)

    def test_recovery_rotates_revokes_and_limits_attempts(self):
        guest = self.invite()
        old = self.request("POST","/code",{},self.owner)
        body = {"login":"alice","device":"B","code":"A"*20,"recovery":"B"*20}
        self.request("POST","/recover",{**body,"code":"C"*20},status=401)
        token = self.request("POST","/recover",body)["token"]
        self.request("GET","/me",token=self.owner,status=401)
        self.request("GET",self.url+"state/0",token=guest,status=401)
        self.request("POST","/login",{"login":"alice","device":"D","code":old["code"]},status=401)
        self.request("POST","/recover",body,status=401)
        self.request("GET","/me",token=token)
        for _ in range(5):
            self.request("POST","/recover",body,status=401)
        self.request("POST","/recover",body,status=429)

    def test_guest_visibility_and_scope(self):
        self.request("POST",self.url+"open",{"name":"test","items":[{**self.item,"cost":2}]},self.owner,400)
        guest = self.invite()
        result = self.request("GET",self.url+"state/0",token=guest)
        self.assertEqual({"items","name","messages","ended"},set(result))
        self.assertEqual([self.item],result["items"])
        self.request("GET","/me",token=guest,status=401)
        self.request("GET","/teams/"+"b"*32+"/state/0",token=guest,status=401)
        self.request("POST","/code",{},guest,401)
        for action in ("end","open","invite","kick"):
            self.request("POST",self.url+action,{},guest,403)
        other = self.request("POST","/register",{**self.signup,"login":"ted"})["token"]
        self.request("GET",self.url+"state/0",token=other,status=404)
        self.request("POST",self.url+"open",self.start,other,404)

    def test_chat_and_expiration(self):
        guest = self.invite()
        for key in range(2):
            for who in (self.owner,guest):
                self.request("POST",self.url+"chat",{"request":str(key)+who[:4],"text":"Привет"},who)
        state = self.request("GET",self.url+"state/0",token=guest)
        self.assertEqual(4,len(state["messages"]))
        self.assertEqual("Помощник · Катя",state["messages"][1]["name"])
        self.request("POST",self.url+"chat",{"request":"x","text":" "},guest,400)
        self.request("POST",self.url+"end",{},self.owner,409)
        self.request("POST",self.url+"leave",{},guest)
        self.request("POST",self.url+"end",{},self.owner)
        self.request("GET",self.url+"state/0",token=guest,status=401)
        self.assertTrue(self.request("GET",self.url+"state/0",token=self.owner)["ended"])

    def test_concurrent_offline_sales_and_retry(self):
        guest = self.invite()
        self.request("POST",self.url+"sale",{**self.cart,"cart":[{"id":"p","quantity":1,"priceKop":1}]},guest,409)
        def buy(pair):
            who,nonce = pair
            try:
                self.request("POST",self.url+"sale",{**self.cart,"request":nonce},who)
                return True
            except AssertionError as error:
                if "409" not in str(error):
                    raise
                return False
        contenders = [(guest,"guest"),(self.owner,"owner")]
        with ThreadPoolExecutor(max_workers=2) as pool:
            outcomes = list(pool.map(buy, contenders))
        self.assertEqual(2,sum(outcomes))
        self.assertTrue(buy(contenders[outcomes.index(True)]))
        self.request("POST",self.url+"open",self.start,self.owner)
        state = self.request("GET",self.url+"state/0",token=self.owner)
        self.assertEqual(2,len(state["sales"]))
        self.assertEqual(self.cart["time"],state["sales"][0]["time"])
        self.assertEqual(-1,state["items"][0]["quantity"])
        self.assertEqual([],self.request("GET",self.url+"state/2",token=self.owner)["sales"])
        self.request("POST",self.url+"leave",{},guest)
        self.request("POST",self.url+"end",{},self.owner)
        self.request("POST",self.url+"sale",self.cart,guest,401)
        self.request("POST",self.url+"sale",self.cart,self.owner,410)
        self.assertEqual(state["sales"],self.request("GET",self.url+"state/0",token=self.owner)["sales"])

    def test_invite_expires_and_disconnect(self):
        guest = self.invite()
        invite = self.request("POST",self.url+"invite",{},self.owner)
        with patch("merch.time.time",return_value=invite["expires"]):
            self.request("POST","/assist",{"code":invite["code"],"name":"Q"},status=401)
        helper = self.request("GET",self.url+"state/0",token=self.owner)["helpers"][0]
        self.request("POST",self.url+"kick",{"id":helper["id"]},self.owner)
        self.request("GET",self.url+"state/0",token=guest,status=401)

    def test_backup_cannot_resurrect_helper_access(self):
        guest = self.invite()
        self.request("POST",self.url+"sale",self.cart,guest)
        self.request("POST",self.url+"chat",{"text":"private","request":"x"},guest)
        backup = self.db.with_name("copy.db")
        merch.backup(self.db,backup)
        with closing(merch.connect(backup)) as db:
            for table in ("helpers","messages","devices","codes","throttle"):
                self.assertEqual(0,db.execute("SELECT COUNT(*) FROM "+table).fetchone()[0])
            self.assertEqual(1,db.execute("SELECT COUNT(*) FROM tickets").fetchone()[0])

    def modern(self,**settings):
        plan={**settings,"name":"Ярмарка","version":2,
              "items":[{**self.item,"zone":"Папка","quantity":6}],
              "deals":[{"id":"d","title":"Стикеры","base":9999,"ids":["p"],"amount":25000,"units":3}],
              "photos":{"p":"/9j/2Q=="}}
        self.request("POST",self.url+"open",plan,self.owner)
        pin=self.request("POST",self.url+"invite",{},self.owner)["code"]
        body={"code":pin,"name":"Катя"}
        self.request("POST","/assist",body,status=426)
        return self.request("POST","/assist",{**body,"version":2})["token"]

    def test_recipient_belongs_to_author_only_and_is_temporary(self):
        recipient={"bank":"Т-Банк","name":"Тест","phone":"79"+"0"*9}
        guest=self.modern(transfer=recipient)
        self.request("POST",self.url+"open",{"transfer":{}},guest,403)
        self.request("GET",self.url+"state/0",status=401)
        self.assertEqual(recipient,self.request("GET",self.url+"state/0",token=guest)["transfer"])
        ticket={**self.cart,"payment":"СБП"}
        for _ in range(2):
            self.request("POST",self.url+"sale",ticket,guest)
        state=self.request("GET",self.url+"state/0",token=self.owner)
        self.assertEqual(1,len(state["sales"]))
        self.assertNotIn("transfer",state["sales"][0])
        copy=self.db.with_name("clean.db")
        merch.backup(self.db,copy)
        with closing(merch.connect(copy)) as db:
            self.assertEqual(0,db.execute("SELECT COUNT(*) FROM recipients").fetchone()[0])
        self.request("POST",self.url+"leave",{},guest)
        self.request("POST",self.url+"end",{},self.owner)
        self.assertNotIn("transfer",self.request("GET",self.url+"state/0",token=self.owner))

    def test_split_is_one_discounted_ticket_and_retries_cannot_change_cash(self):
        guest=self.modern()
        mixed={**self.cart,"payment":"QR","saving":4997,"cashKop":10000}
        mixed["cart"][0]["quantity"]=3
        for bad in (-1,True,25000,29996):
            self.request("POST",self.url+"sale",{**mixed,"cashKop":bad},guest,400)
        self.request("POST",self.url+"sale",{**mixed,"payment":"Наличные"},guest,400)
        for _ in range(2):
            self.request("POST",self.url+"sale",mixed,guest)
        self.request("POST",self.url+"sale",{**mixed,"cashKop":1},guest,409)
        result=self.request("GET",self.url+"state/0",token=self.owner)
        self.assertEqual(1,result["last"])
        self.assertEqual(10000,result["sales"][0]["cashKop"])
        self.assertEqual(3,result["items"][0]["quantity"])

    def test_owner_toggles_qr_without_losing_offline_payments(self):
        guest=self.modern()
        url=self.url+"recipient"
        setting={"transfer":{"phone":"79"+"0"*9,"bank":"Сбер","name":"Тест"}}
        self.request("POST",url,setting,guest,403)
        self.request("POST",url,{"transfer":{}},self.owner,400)
        self.request("POST",url,setting,self.owner)
        self.assertEqual(setting["transfer"],self.request("GET",self.url+"state/0",token=guest)["transfer"])
        self.request("POST",url,{},guest,403)
        self.request("POST",url,{},self.owner)
        self.assertNotIn("transfer",self.request("GET",self.url+"state/0",token=guest))
        for mode in ("Карта","СБП","QR","Наличные"):
            self.request("POST",self.url+"sale",{**self.cart,"payment":mode,"request":"test"+mode},guest)
        sales=self.request("GET",self.url+"state/0",token=self.owner)["sales"]
        self.assertEqual([s["payment"] for s in sales],["Карта","СБП","QR","Наличные"])

    def test_recipient_rejects_unknown_fields(self):
        plan={**self.start,"version":2,
              "transfer":{"bank":"Сбер","name":"Тест","phone":"79"+"0"*9,"url":"invalid"}}
        self.request("POST",self.url+"open",plan,self.owner,400)
        self.request("POST",self.url+"open",{**plan,"transfer":{}},self.owner,400)
        guest=self.modern()
        self.assertNotIn("transfer",self.request("GET",self.url+"state/0",token=guest))

    def test_android_photo_flag_needs_matching_image(self):
        self.item["photo"]=True
        self.start["version"]=2
        self.request("POST",self.url+"open",self.start,self.owner,400)
        self.start["photos"]={"p":"not an image"}
        self.request("POST",self.url+"open",self.start,self.owner,400)
        self.start["photos"]={"p":"/9j/2Q=="}
        self.item["cost"]=12
        self.request("POST",self.url+"open",self.start,self.owner,400)
        del self.item["cost"]
        self.request("POST",self.url+"open",self.start,self.owner)
        self.assertTrue(self.request("GET",self.url+"state/0",token=self.owner)["items"][0]["photo"])

    def test_owner_restock_keeps_photo_order_sales_and_retries(self):
        guest=self.modern()
        path=self.url+"restock"
        new={"id":"a","priceKop":50,"name":"Значок","quantity":2}
        batch={"items":[self.item,new],"photos":{"a":"/9j/2Q=="}}
        self.request("POST",path,batch,guest,403)
        self.request("POST",path,{"items":[new,new]},self.owner,400)
        self.request("POST",path,{"items":[new,{**self.item,"priceKop":99}]},self.owner,409)
        self.assertEqual(1,len(self.request("GET",self.url+"state/0",token=guest)["items"]))
        self.request("POST",self.url+"sale",self.cart,guest)
        self.request("POST",path,batch,self.owner)
        self.request("POST",self.url+"sale",{**self.cart,"request":"second",
                     "cart":[{"id":"a","priceKop":50,"quantity":2}]},self.owner)
        self.request("POST",path,batch,self.owner)
        self.request("POST",path,{"items":[{**new,"quantity":4}]},self.owner)
        self.request("POST",path,batch,self.owner)
        state=self.request("GET",self.url+"state/0",token=guest)
        self.assertEqual([("p",6),("a",2)],[(p["id"],p["quantity"]) for p in state["items"]])
        self.assertTrue(state["items"][1]["photo"])
        self.assertTrue(all(not set(p).intersection({"added","initial","position"}) for p in state["items"]))
        self.assertEqual(1,len(state["deals"]))
        owner=self.request("GET",self.url+"state/0",token=self.owner)
        self.assertEqual(4,owner["items"][1]["added"])
        self.assertEqual(2,owner["last"])

    def test_scoped_photos_and_discount_enforced(self):
        guest=self.modern()
        state=self.request("GET",self.url+"state/0",token=guest)
        self.assertNotIn("photos",state)
        self.assertTrue(state["items"][0]["photo"])
        self.assertEqual("Папка",state["items"][0]["zone"])
        self.assertEqual({"p":"/9j/2Q=="},self.request("GET",self.url+"photos",token=guest)["photos"])
        self.cart["cart"][0]["quantity"]=4
        self.request("POST",self.url+"sale",self.cart,guest,409)
        self.cart["saving"]=4997
        for i in range(2):
            self.request("POST",self.url+"sale",self.cart,guest)
        self.request("POST",self.url+"ready",{"seen":1,"images":1,"pending":0,"deals":1},guest)
        result=self.request("GET",self.url+"state/0",token=self.owner)
        self.assertEqual(2,result["items"][0]["quantity"])
        self.assertEqual(1,result["last"])
        self.assertEqual(1,result["helpers"][0]["ready"]["images"])

    def test_sketch_privacy_handover_and_replay(self):
        guest=self.modern()
        key="f"*32
        row={"id":key,"number":1,"status":"ready"}
        self.request("POST",self.url+"board",{"board":[{**row,"brief":"private"}]},self.owner,400)
        self.request("POST",self.url+"board",{"board":[row]},guest,403)
        self.request("POST",self.url+"board",{"board":[row]},self.owner)
        self.request("POST",self.url+"give",{"id":key},guest,409)
        row["status"]="pickup"
        self.request("POST",self.url+"board",{"board":[row]},self.owner)
        self.request("POST",self.url+"give",{"id":key},guest)
        self.request("POST",self.url+"board",{"board":[row]},self.owner)
        self.request("POST",self.url+"give",{"id":key},guest,409)
        row["status"]="delivered"
        self.assertEqual([row],self.request("GET",self.url+"state/0",token=guest)["board"])

    def test_demand_does_not_change_stock(self):
        guest=self.modern()
        ask={"request":"n","time":100,"product":"p","kind":"ask"}
        for i in range(2):
            self.request("POST",self.url+"demand",ask,guest)
        self.request("POST",self.url+"demand",{**ask,"request":"u","kind":"undo","target":"n"},guest)
        result=self.request("GET",self.url+"state/0",token=self.owner)
        self.assertEqual(["ask","undo"],[e["kind"] for e in result["sales"]])
        self.assertEqual(6,result["items"][0]["quantity"])


del _Fixture
