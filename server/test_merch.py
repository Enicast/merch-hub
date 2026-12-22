import io
import json
import tempfile
import unittest
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from pathlib import Path
from unittest.mock import patch

import merch


def provision(path, name, shop_name=None, existing=None):
    """Fixture for accounts and shop memberships created before self-registration."""
    from merch import login, connect, text, Problem, issue, uuid, time
    name = login(name)
    if bool(shop_name) == bool(existing):
        raise Problem(400, "choose_shop")
    with closing(connect(path)) as db, db:
        db.execute("BEGIN IMMEDIATE")
        user, shop, now = uuid.uuid4().hex, existing or uuid.uuid4().hex, int(time.time())
        if db.execute("SELECT 1 FROM accounts WHERE login=?", (name,)).fetchone():
            raise Problem(409, "login_taken")
        if existing and not db.execute("SELECT 1 FROM shops WHERE id=?", (shop,)).fetchone():
            raise Problem(404, "shop_not_found")
        db.execute("INSERT INTO accounts VALUES(?,?,?)", (user, name, now))
        if not existing:
            db.execute("INSERT INTO shops VALUES(?,?)", (shop, text(shop_name)))
        db.execute("INSERT INTO members VALUES(?,?)", (shop, user))
        return {"login": name, "shop": shop, **issue(db, user, None, now)}


class ApiTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.db = Path(tmp.name) / "shop.db"
        self.app = merch.create_app(self.db)
        self.first = provision(self.db, "alex", "Значки")
        self.shop = self.first["shop"]
        self.path = "/shops/" + self.shop + "/snapshots"

    def request(self, method, path, data=None, token="", status=200):
        raw = merch.encode(data or {})
        response = []
        env = {"REQUEST_METHOD": method, "PATH_INFO": merch.BASE + path,
               "CONTENT_TYPE": "application/json", "CONTENT_LENGTH": str(len(raw)),
               "wsgi.input": io.BytesIO(raw), "HTTP_AUTHORIZATION": "Bearer " + token}
        body = b"".join(self.app(env, lambda s, h: response.append(s)))
        self.assertEqual(status, int(response[0][:3]))
        return json.loads(body)

    def signin(self, info, status=200):
        return self.request("POST", "/login", {"device": "Pixel", "login": info["login"],
                                                  "code": info["code"]}, status=status)

    def snapshot(self, base=0, key="a"):
        return {"base": base, "requestId": key, "snapshot": {"format": 1, "name": "Кот",
                "store": {"products": [{"id":"p"}], "shelves": [], "markets": []}}}

    def test_offline_helper_is_static_and_scoped(self):
        for name, mime in merch.HELPER_ASSETS.items():
            reply=[]
            env={"REQUEST_METHOD":"GET","PATH_INFO":merch.BASE+"/helper/"+name,"QUERY_STRING":"secret=notreflected"}
            body=b"".join(self.app(env,lambda status,h:reply.append((status,dict(h)))))
            status,headers=reply[0]
            self.assertEqual(status,"200 OK")
            self.assertTrue(headers["Content-Type"].startswith(mime))
            self.assertEqual(len(body),int(headers["Content-Length"]))
            self.assertIn("frame-ancestors 'none'",headers["Content-Security-Policy"])
            self.assertNotIn("Service-Worker-Allowed",headers)
            self.assertNotIn(b"notreflected",body)
            self.assertNotIn(b"__ASSET_VERSION__",body)
        self.request("GET","/helper/../merch.py",status=404)
        self.request("GET","/helper/teams",status=404)
        self.request("GET","/me",status=401)

    def test_owner_shell_is_scoped_and_versioned_separately(self):
        for name, mime in merch.OWNER_ASSETS.items():
            reply=[]
            env={"REQUEST_METHOD":"GET","PATH_INFO":merch.BASE+"/app/"+name}
            body=b"".join(self.app(env,lambda status,h:reply.append((status,dict(h)))))
            status,headers=reply[0]
            self.assertEqual(status,"200 OK")
            self.assertTrue(headers["Content-Type"].startswith(mime))
            self.assertIn("frame-ancestors 'none'",headers["Content-Security-Policy"])
            self.assertNotIn("Service-Worker-Allowed",headers)
            self.assertNotIn(b"__ASSET_VERSION__",body)
            self.assertNotIn(b"__CHECKSUMS__",body)
            if name=="manifest.webmanifest":
                self.assertEqual(json.loads(body)["scope"],"./")
            if name=="sw.js":
                self.assertIn(b"merch-hub-owner-",body)
                self.assertNotIn(b"self.skipWaiting(",body)
                self.assertNotIn(b"merch-hub-helper-",body)
        self.request("GET","/app/../merch.py",status=404)
        self.request("GET","/app/me",status=404)
        self.request("GET","/helper/book.js",status=404)

    def test_payment_page_is_public_static_and_restricted(self):
        for route,mime in (("/pay","text/html"),("/pay.js","text/javascript")):
            response=[]
            env={"REQUEST_METHOD":"GET","PATH_INFO":merch.BASE+route,"QUERY_STRING":"secret=notreflected"}
            body=b"".join(self.app(env,lambda s,h:response.append((s,dict(h)))))
            status,headers=response[0]
            self.assertEqual("200 OK",status)
            self.assertTrue(headers["Content-Type"].startswith(mime))
            self.assertEqual("no-store",headers["Cache-Control"])
            self.assertEqual("no-referrer",headers["Referrer-Policy"])
            self.assertIn("default-src 'none'",headers["Content-Security-Policy"])
            self.assertNotIn(b"notreflected",body)
            self.assertNotIn(b"fetch(",body)
        self.request("GET","/pay/merch.py",status=401)

    def test_device_lifecycle_and_replay(self):
        primary = self.signin(self.first)
        first = primary["token"]
        self.signin(self.first, 401)
        self.request("GET", "/me", status=401)
        code = self.request("POST", "/code", token=first)
        code["login"] = "alex"
        second = self.signin(code)
        self.signin(code, 401)
        self.assertEqual(2, len(self.request("GET", "/me", token=first)["devices"]))
        self.request("DELETE", "/devices/" + second["device"], token=first)
        self.request("GET", "/me", token=second["token"], status=401)
        self.request("GET", "/me", token=first)

    def test_ttl_and_attempts(self):
        for i in range(5):
            self.signin({"login":"alex", "code":"WRONG"}, 401)
        self.signin(self.first, 401)
        x = provision(self.db, "ann", "Other")
        with patch("merch.time.time", return_value=x["expires"]):
            self.signin(x, 401)

    def test_new_code_invalidates_old_and_can_be_cancelled(self):
        token = self.signin(self.first)["token"]
        old = self.request("POST", "/code", token=token)
        new = self.request("POST", "/code", token=token)
        self.signin({**old, "login":"alex"}, 401)
        self.request("DELETE", "/code", token=token)
        self.signin({**new, "login":"alex"}, 401)

    def test_automatic_snapshot_of_merged_revision(self):
        token = self.signin(self.first)["token"]
        peer = self.signin(provision(self.db, "vera", existing=self.shop))["token"]
        other = self.signin(provision(self.db, "bob", "Other"))["token"]
        path = self.path + "/auto"
        sync = "/shops/" + self.shop + "/sync"
        doc = {"name": "Кот", "store": {"products": [{"id": "p", "name": "Кот", "stock": 5}]}}
        request = {"replica": "a"*32, "seq": 1, "seen": 0, "doc": doc}
        rev = self.request("POST", sync, request, token)["revision"]
        self.request("POST", path, {"revision": rev}, status=401)
        self.request("POST", path, {"revision": rev}, other, 404)
        self.request("GET", path, token=token, status=405)
        self.request("POST", path, {"revision": True}, token, 400)
        for actor in (token, peer, token):
            self.assertEqual(1, self.request("POST", path, {"revision": rev}, actor)["revision"])
        doc["store"]["products"][0]["stock"] = 3
        new = self.request("POST", sync, dict(request, seq=2, seen=1), token)["revision"]
        self.request("POST", path, {"revision": rev}, token, 409)
        self.assertEqual(2, self.request("POST", path, {"revision": new}, peer)["revision"])
        for version, stock in (("1", 5), ("2", 3)):
            copy = self.request("GET", self.path+"/"+version, token=peer)["snapshot"]
            self.assertEqual(stock, copy["store"]["products"][0]["stock"])
            self.assertEqual(1, copy["format"])

    def test_automatic_local_copy_is_separate_from_sync(self):
        token = self.signin(self.first)["token"]
        path = self.path + "/auto"
        doc = {"name": "Кот", "store": {}}
        self.assertTrue(self.request("POST", path, {"doc": doc}, token)["empty"])
        doc["store"]["products"] = [{"id": "p", "name": "Кот", "stock": 5, "imageKey": "a"*64}]
        doc["store"]["markets"] = [{"id": "m", "date": "2026-10-11", "syncOwner": "device"}]
        for field in ("token", "recipient", "profile", "webTeam", "photoFile"):
            self.request("POST", path, {"doc": dict(doc, store={field: "secret"})}, token, 400)
        for _ in range(2):
            self.assertEqual(1, self.request("POST", path, {"doc": doc}, token)["revision"])
        copy = self.request("GET", self.path+"/1", token=token)["snapshot"]["store"]
        self.assertNotIn("imageKey", copy["products"][0])
        self.assertNotIn("syncOwner", copy["markets"][0])
        self.assertEqual(0, self.request("GET", "/shops/"+self.shop+"/sync", token=token)["revision"])

    def test_isolation_and_shared_access(self):
        token = self.signin(self.first)["token"]
        other = self.signin(provision(self.db, "bob", "Other"))["token"]
        peer = self.signin(provision(self.db, "vera", existing=self.shop))["token"]
        self.request("PUT", self.path, self.snapshot(), token)
        self.request("GET", self.path, token=other, status=404)
        self.request("GET", self.path + "/1", token=other, status=404)
        self.request("PUT", self.path, self.snapshot(1, "b"), other, 404)
        self.request("PUT", self.path, self.snapshot(1, "b"), peer)
        self.assertEqual(2, self.request("GET", self.path, token=token)["revision"])
        self.assertEqual(self.snapshot()["snapshot"], self.request("GET", self.path+"/1", token=peer)["snapshot"])

    def test_concurrent_updates_and_deduplication(self):
        token = self.signin(self.first)["token"]
        self.request("PUT", self.path, self.snapshot(), token)
        self.request("PUT", self.path, self.snapshot(), token)
        self.request("PUT", self.path, self.snapshot(0, "b"), token, 409)
        def save(key):
            try:
                with closing(merch.connect(self.db)) as db, db:
                    db.execute("BEGIN IMMEDIATE")
                    merch.snapshots(db, "test", self.shop, "PUT", None, self.snapshot(1, key), 1)
            except merch.Problem as error:
                return error.status
            return 200
        with closing(merch.connect(self.db)) as db, db:
            db.execute("INSERT INTO accounts VALUES('test','test',1)")
            db.execute("INSERT INTO members VALUES(?, 'test')", (self.shop,))
        with ThreadPoolExecutor(max_workers=2) as pool:
            self.assertEqual([200,409], sorted(pool.map(save, ["first","second"])))

    def test_retain_twenty_and_restore_without_secrets(self):
        token = self.signin(self.first)["token"]
        for n in range(22):
            self.request("PUT", self.path, self.snapshot(n,str(n)), token)
        self.request("POST", "/code", token=token)
        copy = self.db.with_name("backup.sqlite3")
        merch.backup(self.db, copy)
        with closing(merch.connect(copy)) as db:
            for table, count in (("codes",0),("devices",0),("accounts",1),("members",1),("snapshots",20)):
                self.assertEqual(count, db.execute("SELECT COUNT(*) FROM " + table).fetchone()[0])
        self.app = merch.create_app(copy)
        self.request("GET", "/me", token=token, status=401)
        other = self.signin(provision(copy, "test", existing=self.shop))["token"]
        self.assertEqual(22, self.request("GET", self.path, token=other)["revision"])
        self.assertEqual(self.snapshot()["snapshot"], self.request("GET", self.path+"/22", token=other)["snapshot"])

    def test_invalid_store_and_unauthenticated_write(self):
        obj = self.snapshot()
        self.request("PUT", self.path, obj, status=401)
        token = self.signin(self.first)["token"]
        obj["snapshot"]["store"]["token"] = "invalid"
        self.request("PUT", self.path, obj, token, 400)
        self.assertEqual(0, self.request("GET", self.path, token=token)["revision"])


if __name__ == "__main__":
    unittest.main()
