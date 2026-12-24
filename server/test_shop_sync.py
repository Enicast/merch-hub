import base64
import hashlib
import unittest
from copy import deepcopy
import test_merch


class Exchange(unittest.TestCase):
    setUp=test_merch.ApiTest.setUp
    request=test_merch.ApiTest.request
    signin=test_merch.ApiTest.signin

    def init(self):
        self.route="/shops/"+self.shop+"/sync"
        self.token=self.signin(self.first)["token"]
        self.initial={"name":"Коты","store":{"products":[{"id":"p","name":"Кот","stock":10,"price":90}],
            "markets":[{"id":"m","name":"Встреча","date":"2026-12-01","marketState":"live",
                        "goods":[{"id":"p","quantity":10,"sold":0}]}],"shelves":[],"receipts":[]}}
        self.a=self.push("a",1,0,self.initial)["doc"]
        self.b=self.push("b",1,0,{"name":"Новый","store":{}})["doc"]
        self.assertEqual(self.a,self.b)

    def push(self,slot,n,seen,doc,status=200,**extra):
        return self.request("POST",self.route,dict(replica=slot*32,seq=n,seen=seen,doc=doc,**extra),self.token,status)

    def sale(self,doc,key,n):
        s=doc["store"]
        s["receipts"].append({"id":key,"marketId":"m","totalKop":n*9000,"number":1,
                              "lines":[{"productId":"p","quantity":n}]})
        s["products"][0]["stock"]-=n
        s["markets"][0]["goods"][0]["sold"]+=n

    def test_lost_reply_offline_two_sales_and_out_of_order(self):
        self.init()
        self.sale(self.a,"A",3)
        self.push("a",2,1,self.a)
        self.sale(self.b,"B",3)
        self.push("b",2,1,self.b)
        self.sale(self.a,"A2",1)
        result=self.push("a",3,1,self.a)
        self.push("a",2,1,self.a,409)
        self.assertEqual(result["conflicts"],{})
        s=result["doc"]["store"]
        self.assertEqual([s["products"][0]["stock"],len(s["receipts"]),s["markets"][0]["receiptsKop"]],[3,3,63000])
        self.assertEqual(s["markets"][0]["goods"][0]["sold"],7)
        self.assertEqual(self.push("b",3,2,self.push("a",4,3,result["doc"])["doc"])["doc"]["store"]["products"][0]["stock"],3)

    def test_disjoint_changes_same_price_resolution_and_delete_edit(self):
        self.init()
        self.a["store"]["products"][0].update(price=100,name="Лист")
        self.b["store"]["products"][0].update(price=120,cost=17)
        self.push("a",2,1,self.a)
        second=self.push("b",2,1,self.b)
        p=second["doc"]["store"]["products"][0]
        self.assertEqual((p["name"],p["cost"],p["price"]),("Лист",17,100))
        k,=second["conflicts"]
        accepted=self.push("b",3,2,second["doc"],resolve=[{"id":k,"other":True}])
        self.assertEqual(accepted["doc"]["store"]["products"][0]["price"],120)
        self.assertFalse(accepted["conflicts"])
        self.a["store"]["products"].clear()
        check=self.push("a",3,2,self.a)
        self.assertTrue(check["conflicts"])
        self.assertEqual(check["doc"]["store"]["products"][0]["cost"],17)

    def test_receipt_replay_and_concurrent_return(self):
        self.init()
        for d in [self.a,self.b]:
            self.sale(d,"same",3)
        first=self.push("a",2,1,self.a)["doc"]
        again=self.push("b",2,1,self.b)["doc"]
        self.assertEqual(again["store"]["products"][0]["stock"],7)
        for doc in (first,again):
            doc["store"]["receipts"][0]["void"]=True
            doc["store"]["products"][0]["stock"]+=3
        self.push("a",3,2,first)
        self.assertEqual(self.push("b",3,2,again)["doc"]["store"]["products"][0]["stock"],10)

    def test_overlapping_sales_keep_both(self):
        self.init()
        self.sale(self.a,"one",8)
        self.sale(self.b,"two",7)
        self.push("a",2,1,self.a)
        result=self.push("b",2,1,self.b)
        self.assertTrue(result["conflicts"])
        self.assertEqual(result["doc"]["store"]["products"][0]["stock"],0)
        self.assertEqual(len(result["doc"]["store"]["receipts"]),2)

    def test_reconnect_copy_does_not_repeat_balances_or_history(self):
        self.init()
        self.a["store"]["shelves"]=[{"id":"h","balances":[{"id":"p","quantity":6}],
                                    "movements":[{"productId":"p","quantity":1}]}]
        copy=self.push("a",2,1,self.a)["doc"]
        newer=deepcopy(copy)
        self.sale(newer,"recent",2)
        newer["store"]["shelves"][0]["movements"].append({"productId":"p","quantity":2})
        newer["store"]["shelves"][0]["balances"][0]["quantity"]=4
        self.push("a",3,2,newer)
        self.sale(copy,"offline",1)
        for replica in ("c","d"):
            result=self.push(replica,1,0,copy)["doc"]["store"]
            self.assertEqual(len(result["receipts"]),2)
            self.assertEqual(result["products"][0]["stock"],7)
            shelf=result["shelves"][0]
            self.assertEqual(shelf["balances"][0]["quantity"],4)
            self.assertEqual([x["quantity"] for x in shelf["movements"]],[1,2])

    def test_shelf_and_production_with_two_disconnected_devices(self):
        self.init()
        for i,d in enumerate((self.a,self.b)):
            s=d["store"]
            s["shelves"]=[{"id":"h","balances":[{"id":"p","quantity":2}]}]
            s["supplies"]=[{"id":"t","shelfId":"h","state":"transferred","lines":[{"id":"p","quantity":2}]}]
            s["products"][0]["stock"]=8+3
            s["production"]=[{"id":str(i),"productId":"p","quantity":3}]
        self.push("a",2,1,self.a)
        s=self.push("b",2,1,self.b)["doc"]["store"]
        self.assertEqual(s["products"][0]["stock"],14)
        self.assertEqual(s["shelves"][0]["balances"][0]["quantity"],2)
        self.assertEqual(len(s["production"]),2)

    def test_membership_and_photos_and_no_session(self):
        self.init()
        other=self.signin(test_merch.provision(self.db,"another","Other"))["token"]
        raw=bytes.fromhex("ffd8ff11ffd9")
        key=hashlib.sha256(raw).hexdigest()
        url=self.route+"/photos/"+key
        body={"jpeg":base64.b64encode(raw).decode()}
        self.request("PUT",url,body,other,404)
        self.request("PUT",url,{"jpeg":"bad"},self.token,400)
        self.request("PUT",url,body,self.token)
        self.request("GET",url,token=other,status=404)
        self.assertEqual(self.request("GET",url,token=self.token),body)
        self.request("GET",self.route,token=other,status=404)
        self.a["store"]["products"][0]["imageKey"]=key
        self.a["store"]["token"]="bad"
        self.push("a",2,1,self.a,400)
        del self.a["store"]["token"]
        self.push("a",3,1,self.a)
        self.assertEqual(self.push("b",2,1,self.b)["doc"]["store"]["products"][0]["imageKey"],key)

    def test_mobile_changes_during_request_and_no_replay_after_long_offline(self):
        self.init()
        self.a["store"]["products"][0]["stock"]+=2
        self.push("a",2,1,self.a)
        latest=self.b
        for seq in range(2,27):
            latest["store"]["products"][0]["price"]+=1
            latest=self.push("b",seq,seq-1,latest)["doc"]
        self.a["store"]["products"][0]["stock"]+=3
        again=self.push("a",3,1,self.a)
        self.assertEqual(again["doc"]["store"]["products"][0]["stock"],15)
        self.assertEqual(again["doc"]["store"]["products"][0]["price"],115)

    def test_concurrent_close_and_sale_keep_inventory_and_report(self):
        self.init()
        m=self.a["store"]["markets"][0]
        m.update(marketState="closed",salesDone=True,finalReport={"checks":0},tableCost=10)
        m["goods"][0]["returned"]=10
        self.push("a",2,1,self.a)
        self.sale(self.b,"late",2)
        result=self.push("b",2,1,self.b)
        self.assertTrue(result["conflicts"])
        self.assertEqual(result["doc"]["store"]["products"][0]["stock"],8)
        self.assertEqual(result["doc"]["store"]["markets"][0]["finalReport"]["profitKop"],17000)

    def test_offline_resolution_does_not_replace_later_change(self):
        self.init()
        self.a["store"]["products"][0]["price"]=100
        self.b["store"]["products"][0]["price"]=110
        first=self.push("a",2,1,self.a)["doc"]
        second=self.push("b",2,1,self.b)
        key,=second["conflicts"]
        first["store"]["products"][0]["price"]=120
        self.push("a",3,2,first)
        result=self.push("b",3,2,second["doc"],resolve=[{"id":key,"other":True}])
        self.assertEqual(result["doc"]["store"]["products"][0]["price"],120)
        self.assertEqual(result["conflicts"][key]["other"],110)
