import base64
import io
import json
import secrets
import time
import unittest
from contextlib import closing
from unittest.mock import patch

import admin
import merch
import test_merch
import test_team


class ConsoleTest(unittest.TestCase):
    request = test_team.TeamTest.request
    invite = test_team.TeamTest.invite
    snapshot = test_merch.ApiTest.snapshot

    def call(self, action, status=200, headers=None, **data):
        raw = merch.encode(dict(data, action=action))
        env = {"REQUEST_METHOD":"POST", "PATH_INFO":admin.PREFIX+"api",
               "CONTENT_TYPE":"application/json", "CONTENT_LENGTH":str(len(raw)),
               "HTTP_HOST":"www.enicaster.ru", "HTTP_X_MERCH_ADMIN":"1",
               "HTTP_ORIGIN":admin.ORIGIN, "HTTP_COOKIE":self.cookie, "wsgi.input":io.BytesIO(raw)}
        env.update(headers or {})
        response = []
        with patch("admin.time.time", return_value=self.now):
            body = b"".join(self.console(env, lambda s,h:response.append((int(s[:3]),dict(h)))))
        code, h = response[0]
        self.assertEqual(status,code,body[:120])
        self.assertIn("no-store", h["Cache-Control"])
        if "Set-Cookie" in h:
            self.cookie = h["Set-Cookie"].split(";")[0]
            for flag in ("Secure","HttpOnly","SameSite=Strict","Path=/"):
                self.assertIn(flag,h["Set-Cookie"])
        return json.loads(body)

    def otp(self):
        return admin.totp(self.factor,self.now//30)

    def setUp(self):
        test_team.TeamTest.setUp(self)
        self.control = self.db.with_name("control.db")
        self.console = admin.create_app(self.db,self.control)
        self.now = int(time.time())-90
        self.ticket = admin.enroll(self.control,self.now)
        self.cookie = ""
        self.call("users",401)
        self.factor = base64.b32decode(self.call("pair",ticket=self.ticket)["factor"])
        self.password = secrets.token_urlsafe(27)
        self.call("setup",ticket=self.ticket,password=self.password,otp=self.otp())
        self.user = self.call("users",query="ЗНАЧКИ")["users"][0]["id"]
        self.target = dict(id=self.user,confirm="alice",reason="Запрос владельца")

    def test_operator_password_minimum(self):
        ticket = admin.enroll(self.control,self.now,reset=True)
        self.factor = base64.b32decode(self.call("pair",ticket=ticket)["factor"])
        password = secrets.token_hex(8)[:11]
        self.call("setup",401,ticket=ticket,password=password[:10],otp=self.otp())
        self.call("setup",ticket=ticket,password=password,otp=self.otp())
        self.call("logout")
        self.now += 60
        self.call("login",401,password=password)
        self.call("login",password=password,otp=self.otp())

    def test_authentication(self):
        self.assertEqual(admin.totp(b"12345678901234567890",1),"287082")
        self.call("pair",401,ticket=self.ticket)
        with self.assertRaises(merch.Problem):
            admin.enroll(self.control,self.now)
        self.call("session",404,headers={"HTTP_HOST":"enicaster.ru"})
        self.call("users",403,headers={"HTTP_ORIGIN":"https://else.invalid"})
        self.call("users",403,headers={"HTTP_X_MERCH_ADMIN":""})
        old = self.cookie
        self.call("logout")
        self.call("session",401,headers={"HTTP_COOKIE":old})
        self.call("login",401,password=self.password,otp=self.otp())
        self.now += 60
        self.call("login",401,password=self.password+"x",otp=self.otp())
        self.call("login",password=self.password,otp=self.otp())
        self.now += admin.IDLE+1
        self.call("session",401)
        for _ in range(8):
            self.call("pair",401,ticket=self.ticket)
        self.call("pair",429,ticket=self.ticket)

    def test_access_and_scoping(self):
        guest = self.invite()
        self.request("POST",self.url+"sale",self.cart,guest)
        self.assertEqual(1,len(self.call("team",id=self.user,room=self.room)["tickets"]))
        other = self.request("POST","/register",{**self.signup,"login":"bob"})["token"]
        self.call("ban",400,id=self.user,confirm="bob",reason="test")
        key = self.request("POST","/access",token=self.owner)["key"]
        self.request("GET","/me",token=key,status=401)
        self.call("ban",**self.target)
        self.call("ban",409,**self.target)
        self.assertEqual(self.call("users",filter="blocked")["count"],1)
        self.assertTrue(self.request("POST","/access",{"key":key})["blocked"])
        self.assertTrue(self.request("POST","/access",token=self.owner)["blocked"])
        self.assertFalse(self.request("POST","/access",token=other)["blocked"])
        self.request("GET","/me",token=self.owner,status=423)
        self.request("GET",self.url+"state/0",token=guest,status=401)
        self.request("GET",self.url+"state/0",token=self.owner,status=423)
        self.request("POST","/recover",{"login":"alice","device":"B","code":"A"*20,"recovery":"B"*20},status=423)
        self.call("unban",**self.target)
        self.assertFalse(self.request("POST","/access",{"key":key})["blocked"])
        self.request("GET","/me",token=self.owner)
        self.assertEqual(1,len(self.request("GET",self.url+"state/0",token=self.owner)["sales"]))
        self.call("revoke",**self.target)
        self.request("GET","/me",token=self.owner,status=401)

    def test_shift_details_and_photos_are_scoped(self):
        guest = test_team.TeamTest.modern(self)
        self.request("POST",self.url+"chat",{"text":"Заказ готов","request":"x"},guest)
        data = self.call("team",id=self.user,room=self.room)
        self.assertNotIn(guest,str(data))
        self.assertNotIn("/9j/2Q==",str(data))
        self.assertEqual(data["items"][0]["id"],"p")
        self.assertEqual(data["messages"][0]["body"],"Заказ готов")
        result = self.call("teamPhoto",id=self.user,room=self.room,key="p")
        self.assertEqual(result["jpeg"],"/9j/2Q==")
        self.call("teamPhoto",404,id=self.user,room=self.room,key="z")
        self.request("POST","/register",{**self.signup,"login":"bob"})
        other = self.call("users",query="bob")["users"][0]["id"]
        self.call("teamPhoto",404,id=other,room=self.room,key="p")

    def test_restore_and_log(self):
        profile = self.call("profile",id=self.user)
        self.assertNotIn(self.owner,str(profile))
        shop = profile["shops"][0]["id"]
        self.request("PUT","/shops/"+shop+"/snapshots",self.snapshot(),self.owner)
        self.assertEqual(1,len(self.call("shop",id=self.user,shop=shop)["copies"]))
        self.assertEqual(self.snapshot()["snapshot"],self.call("snapshot",id=self.user,shop=shop,revision=1)["snapshot"])
        self.call("shop",404,id=self.user,shop="x"*32)
        self.call("rescue",403,verified=True,otp=self.otp(),**self.target)
        self.now += 30
        self.call("rescue",403,verified=False,otp=self.otp(),**self.target)
        self.now += 30
        code = self.call("rescue",verified=True,otp=self.otp(),**self.target)["code"]
        copy = self.db.with_name("copy.db")
        merch.backup(self.db,copy)
        with closing(merch.connect(copy)) as db:
            self.assertFalse(db.execute("SELECT 1 FROM rescue").fetchone())
        data = {"login":"alice","device":"B","code":code,"recovery":"B"*20}
        self.call("cancel",**self.target)
        self.request("POST","/recover",data,status=401)
        self.now += 30
        data["code"] = self.call("rescue",verified=True,otp=self.otp(),**self.target)["code"]
        with patch("merch.time.time",return_value=self.now+601):
            self.request("POST","/recover",data,status=401)
        token = self.request("POST","/recover",data)["token"]
        self.request("GET","/me",token=self.owner,status=401)
        self.request("GET","/me",token=token)
        self.request("POST","/recover",data,status=401)
        self.request("POST","/recover",dict(data,code="A"*20),status=401)
        log = self.call("history")
        self.assertEqual("redeemed",log["log"][0]["action"])
        self.assertNotIn(data["code"],str(log))
        self.assertNotIn(data["code"],str(self.call("profile",id=self.user)))
