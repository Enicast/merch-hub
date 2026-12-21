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


del _Fixture
