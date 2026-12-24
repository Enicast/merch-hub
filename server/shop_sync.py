"""Per-shop synchronization. A replica's basis never expires with the backup rotation."""
import base64
import hashlib
import json
import re
import zlib
from collections import Counter
from copy import deepcopy

SCHEMA = """
CREATE TABLE IF NOT EXISTS shop_heads(
    shop TEXT PRIMARY KEY REFERENCES shops, revision INTEGER NOT NULL, state BLOB NOT NULL
);
CREATE TABLE IF NOT EXISTS shop_replicas(
    shop TEXT REFERENCES shops, account TEXT REFERENCES accounts, replica TEXT,
    seq INTEGER NOT NULL, seen INTEGER NOT NULL, sent BLOB NOT NULL, offered BLOB NOT NULL,
    PRIMARY KEY(shop,account,replica)
);
CREATE TABLE IF NOT EXISTS shop_photos(
    shop TEXT REFERENCES shops, digest TEXT, jpeg BLOB NOT NULL, PRIMARY KEY(shop,digest)
);
"""
SECTIONS = ("products","markets","shelves","supplies","tags","receipts","production","orders","suppliers")
PRIVATE = {"__proto__","prototype","constructor","token","sessions","devices","accounts","codes",
           "members","profile","recipient","transfer","webImages","webTeam","teamId","teamSeq","photoFile","cartLocal"}
MISSING = object()


def valid_id(x):
    return isinstance(x,str) and re.fullmatch(r"[a-zA-Z0-9_:.-]{1,160}",x) and x not in PRIVATE


def verify(value, depth=0):
    if depth>32:
        raise ValueError()
    if isinstance(value,dict):
        for k,v in value.items():
            if k in PRIVATE or len(k)>180:
                raise ValueError()
            verify(v,depth+1)
    if isinstance(value,list):
        for v in value:
            verify(v,depth+1)


def index(rows):
    result={}
    for row in rows:
        key=row["id"]
        if not valid_id(key) or key in result:
            raise ValueError()
        result[key]=row
    return result


def validate(doc):
    from merch import text
    if set(doc)!={"name","store"}:
        raise ValueError()
    text(doc["name"])
    verify(doc)
    s=doc["store"]
    for k in SECTIONS:
        index(s.setdefault(k,[]))
    if "cart" in s:
        raise ValueError()
    for m in s["markets"]:
        if "cart" in m or not isinstance(m["date"],str):
            raise ValueError()
        index(m.get("goods",[]))
    for p in s["products"]:
        if not isinstance(p["name"],str) or type(p["stock"]) is not int or not 0<=p["stock"]<=2147483647:
            raise ValueError()
        if "imageKey" in p and not re.fullmatch("[a-f0-9]{64}",p["imageKey"]):
            raise ValueError()
    for r in s["receipts"]:
        for line in r["lines"]:
            if not valid_id(line["productId"]) or not isinstance(line["quantity"],int) or line["quantity"]<1:
                raise ValueError()
        if type(r["totalKop"]) is not int or not isinstance(r["lines"],list):
            raise ValueError()


def effects(doc):
    """Remove event effects before merging manual adjustments. Replay each unique event once."""
    stock,balances,sold,limits=Counter(),Counter(),Counter(),{}
    s=doc.get("store",{})
    for p in s.get("production",[]):
        stock[p["productId"]]+=p["quantity"]
    for t in s.get("supplies",[]):
        if t.get("state")=="transferred":
            for r in t["lines"]:
                stock[r["id"]]-=r["quantity"]
                balances[t["shelfId"],r["id"]]+=r["quantity"]
    for h in s.get("shelves",[]):
        for r in h.get("movements",[]):
            balances[h["id"],r["productId"]]-=r["quantity"]
            if r.get("returned"):
                stock[r["productId"]]+=r["quantity"]
    for m in s.get("markets",[]):
        for g in m.get("goods",[]):
            limits[m["id"],g["id"]]=g["quantity"]
            if "returned" in g and m.get("marketState")=="closed":
                stock[g["id"]]+=g.get("closingDelta",g["returned"]-max(0,g["quantity"]-g.get("sold",0)))
    for r in s.get("receipts",[]):
        if r.get("void"):
            continue
        for line in r["lines"]:
            sold[r.get("marketId",""),line["productId"]]+=line["quantity"]
    for (m,k),units in sold.items():
        stock[k]-=min(units,limits.get((m,k),units))
    return stock,balances,sold


def label(path):
    names={"products":"Товар","markets":"Маркет","shelves":"Полка","tags":"Тег","name":"Название",
           "price":"Цена","cost":"Себестоимость","stock":"Остаток","receipts":"Чек","imageKey":"Фото",
           "expenses":"Расходы","goods":"Мерч","quantity":"Количество","balances":"На полке","sold":"Продано",
           "production":"Тираж","orders":"Коллект","suppliers":"Типография","supplies":"Поставка",
           "payments":"Платежи","sketches":"Скетчи","notes":"Дела","date":"Дата","status":"Статус"}
    return " · ".join(names.get(x,x[:12]) for x in path if x!="store")


def locate(doc,path):
    for part in path:
        doc=index(doc)[part] if isinstance(doc,list) else doc[part]
    return doc


def merge(base,remote,local,conflicts):
    def conflict(path,a,b,reason="",pick=False):
        if a==b and not reason:
            return
        title=label(path)
        if len(path)>=3:
            try:
                title=title.replace(path[2][:12],str(locate(remote,path[:3]).get("name",path[2][:12])),1)
            except (KeyError,TypeError):
                pass
        def display(v):
            if v is MISSING:
                return "Удалено"
            return v
        entry={"title":title,"path":path,"current":display(a),"other":display(b),"reason":reason,
               "pick":pick and a is not MISSING and b is not MISSING}
        key=hashlib.sha256(json.dumps(entry,sort_keys=True).encode()).hexdigest()[:32]
        conflicts.setdefault(key,entry)

    def combine(b,r,l,path):
        field=path[-1] if path else ""
        if l==b or l==r:
            return r
        if r==b:
            return l
        if r is MISSING or l is MISSING:
            # Concurrent edits win over removal. The intent to remove remains visible.
            kept=l if r is MISSING else r
            conflict(path,kept,MISSING,"Удаление совпало с правкой. Запись сохранена")
            return kept
        if len(path)==3 and path[1]=="receipts":
            # Never synthesize a receipt by combining two different totals/line sets.
            conflict(path,r,l,"Две версии одного чека. Проверьте сумму")
            return r
        if isinstance(r,dict) and isinstance(l,dict) and (b is MISSING or isinstance(b,dict)):
            old={} if b is MISSING else b
            out={}
            for key in sorted(old.keys()|r.keys()|l.keys()):
                val=combine(old.get(key,MISSING),r.get(key,MISSING),l.get(key,MISSING),path+[key])
                if val is not MISSING:
                    out[key]=val
            return out
        if isinstance(r,list) and isinstance(l,list) and (b is MISSING or isinstance(b,list)):
            old=[] if b is MISSING else b
            if field in {"tagIds","pins","usual"} and all(isinstance(v,str) for v in old+r+l):
                return [k for k in dict.fromkeys(r+l) if k not in old or k in r and k in l]
            if field not in {"columns","mapping","ids"} and all(isinstance(v,dict) and v.get("id") for v in old+r+l):
                before,head,added=index(old),index(r),index(l)
                rows=[]
                for k in dict.fromkeys([*head,*added]):
                    val=combine(before.get(k,MISSING),head.get(k,MISSING),added.get(k,MISSING),path+[k])
                    if val is not MISSING:
                        rows.append(val)
                return rows
            if r[:len(old)]==old and l[:len(old)]==old and field in {"expenses","notes","movements"}:
                # Restored copies can share a history even without a replica cursor.
                # Preserve repeated operations within each branch, skip the shared prefix.
                common=len(old)
                if not base and b is MISSING:
                    while common<min(len(r),len(l)) and r[common]==l[common]:
                        common+=1
                return r+l[common:]
        if field in ("closingDelta","receiptsKop","receiptCount","lastNumber","revenue","sketchKop","sold","finalReport") or (
                field=="paid" and "sketches" in path) or (field=="stock" and "products" in path) or (
                field=="quantity" and "balances" in path):
            return r
        if field=="quantity" and "goods" in path and b is not MISSING and r>=b and l>=b:
            return r+l-b
        conflict(path,r,l,pick=type(l) is type(r) and isinstance(l,(str,int,float,bool))
                 and field not in {"id","marketState","state","salesDone","totalKop","quantity","syncOwner"})
        return r

    merged=deepcopy(combine(base,remote,local,[]))
    s=merged["store"]
    # A product must remain addressable from an active reservation even on delete vs. sale.
    available=index(s["products"])
    bh,rh,lh=[index(v.get("store",{}).get("products",[])) for v in (base,remote,local)]
    referenced={g["id"] for m in s["markets"] if m.get("marketState")!="closed" for g in m.get("goods",[])}
    referenced.update(r["id"] for h in s["shelves"] for r in h.get("balances",[]) if r.get("quantity"))
    referenced.update(r["id"] for t in s["supplies"] if t.get("state") in ("draft","reserved") for r in t["lines"])
    for key in referenced-available.keys():
        p=lh.get(key) or rh.get(key) or bh.get(key)
        if p:
            s["products"].append(deepcopy(p))
            conflict(["store","products",key],p,MISSING,"Товар нужен для незавершённых операций")
    # If closing and the last sale crossed in flight, the closing count was based
    # on the branch that actually closed, even if its response arrives second.
    branches=[index(x.get("store",{}).get("markets",[])) for x in (remote,local)]
    for m in s["markets"]:
        if m.get("marketState")!="closed":
            continue
        closing=next((v[m["id"]] for v in branches if v.get(m["id"],{}).get("marketState")=="closed"),m)
        goods=index(closing.get("goods",[]))
        for g in m.get("goods",[]):
            original=goods.get(g["id"],{})
            if "returned" in original:
                prior=original.get("sold",0)
                g.setdefault("closingDelta",original["returned"]-max(0,original["quantity"]-prior))
                g.setdefault("lastCountSold",prior)
    before,server,client,result=[effects(x) for x in (base,remote,local,merged)]
    def counter(path,idx,key,b,r,l):
        if r is None or l is None:
            return r if r is not None else l
        delta=result[idx][key]-server[idx][key]
        if b is None and (idx==0 or not base):
            # Same pre-existing ID on two unlinked devices. Count only distinct events.
            value=r+delta
            if value!=l and l-client[idx][key]!=r-server[idx][key]:
                conflict(path,value,l,"Разные начальные остатки. Сверьте фактическое количество")
        else:
            local_adjust=l-(b or 0)-client[idx][key]+before[idx][key]
            remote_adjust=r-(b or 0)-server[idx][key]+before[idx][key]
            value=r+delta+local_adjust
            if local_adjust and remote_adjust:
                conflict(path,value,[r,l],"Две корректировки сложены. Сверьте количество")
        if value<0:
            conflict(path,0,value,"Продано больше остатка. Все операции сохранены")
        return max(0,value)

    for p in s["products"]:
        key=p["id"]
        p["stock"]=counter(["store","products",key,"stock"],0,key,
                           *(v.get(key,{}).get("stock") for v in (bh,rh,lh)))
        if p.get("status") in ("В наличии","Закончилось"):
            p["status"]="В наличии" if p["stock"] else "Закончилось"
    def shelf_rows(doc):
        return {(h["id"],b["id"]):b["quantity"] for h in doc.get("store",{}).get("shelves",[])
                for b in h.get("balances",[])}
    maps=[shelf_rows(x) for x in (base,remote,local)]
    for h in s["shelves"]:
        for row in h.get("balances",[]):
            key=h["id"],row["id"]
            row["quantity"]=counter(["store","shelves",h["id"],"balances",row["id"],"quantity"],
                                    1,key,*(v.get(key) for v in maps))
    normalize(s,result[2],conflict)
    return merged


def normalize(s,sold,conflict):
    paid=Counter()
    receipts={}
    for r in s["receipts"]:
        if not r.get("void"):
            receipts.setdefault(r.get("marketId",""),[]).append(r)
            if r.get("sketchId"):
                paid[r["marketId"],r["sketchId"]]+=r["totalKop"]
    booked=Counter()
    for t in s["supplies"]:
        if t.get("state")=="reserved":
            for g in t["lines"]:
                booked[g["id"]]+=g["quantity"]
    for m in s["markets"]:
        key=m["id"]
        path=["store","markets",key]
        checks=receipts.get(key,[])
        for g in m.get("goods",[]):
            n=sold[key,g["id"]]
            if "returned" in g and m.get("marketState")=="closed":
                g.setdefault("closingDelta",g["returned"]-max(0,g["quantity"]-g.get("sold",0)))
                previous=g.get("lastCountSold",g.get("sold",0))
                if n!=previous:
                    conflict(path+["goods",g["id"],"sold"],n,previous,"Изменились продажи закрытого маркета. Сверьте возврат")
                g["lastCountSold"]=n
            if checks or "sold" in g:
                g["sold"]=n
            if n>g["quantity"]:
                conflict(path+["goods",g["id"],"sold"],g["quantity"],n,"Продано сверх резерва. Проверьте остаток")
            if m.get("marketState") in ("live","reserved"):
                booked[g["id"]]+=max(0,g["quantity"]-n)
        for job in m.get("sketches",[]):
            total=paid[key,job["id"]]
            if total:
                job["paid"]=total
                if total>job["price"]:
                    conflict(path+["sketches",job["id"]],job["price"],total,"Оплаты превысили цену")
        if checks or m.get("marketState") in ("live","closed"):
            goods=[r for r in checks if not r.get("sketchId")]
            revenue=sum(r["totalKop"] for r in checks)
            sketch=revenue-sum(r["totalKop"] for r in goods)
            serial=m.get("lastNumber",0)
            used=set()
            for r in goods:
                if not r.get("number") or r["number"] in used:
                    serial+=1
                    r["number"]=serial
                serial=max(serial,r["number"])
                used.add(r["number"])
            m.update(receiptsKop=revenue,receiptCount=len(goods),revenue=revenue/100,sketchKop=sketch,lastNumber=serial)
            if m.get("finalReport"):
                report=m["finalReport"]
                count=sum(li["quantity"] for r in goods for li in r["lines"])
                cost=sum(li.get("costKop",0)*li["quantity"] for r in goods for li in r["lines"])
                extra=sum(e["amountKop"] for e in m.get("expenses",[]))
                rent=m.get("tableKop",round(m.get("tableCost",0)*100))
                m["tableKop"]=rent
                report.update(spentKop=cost+rent+extra,revenueKop=revenue,sketchKop=sketch,quantity=count,checks=len(goods),
                              averageKop=(revenue-sketch)//len(goods) if goods else 0,costKop=cost,
                              tableKop=rent,extraKop=extra,profitKop=revenue-cost-rent-extra)
    for p in s["products"]:
        if booked[p["id"]]>p["stock"]:
            conflict(["store","products",p["id"],"stock"],p["stock"],booked[p["id"]],"Резерв превышает остаток")


def pack(value):
    from merch import encode
    return zlib.compress(encode(value),3)


def unpack(blob):
    return json.loads(zlib.decompress(blob))


def serve(db,actor,shop,method,key,data,now):
    from merch import Problem,capacity,limit,encode,LIMIT
    account=actor["account"]
    if not db.execute("SELECT 1 FROM members WHERE shop=? AND account=?",(shop,account)).fetchone():
        raise Problem(404,"shop_not_found")
    if key:
        if method=="PUT":
            try:
                raw=base64.b64decode(data["jpeg"],validate=True)
                if (len(raw)>600000 or not raw.startswith(b"\xff\xd8\xff") or not raw.endswith(b"\xff\xd9")
                        or hashlib.sha256(raw).hexdigest()!=key):
                    raise ValueError()
            except (TypeError,KeyError,ValueError) as e:
                raise Problem(400,"invalid_image") from e
            capacity(db)
            limit(db,"images:"+account,3000,3600,now)
            db.execute("INSERT OR IGNORE INTO shop_photos VALUES(?,?,?)",(shop,key,raw))
            return {"saved":True}
        if method=="GET":
            row=db.execute("SELECT jpeg FROM shop_photos WHERE shop=? AND digest=?",(shop,key)).fetchone()
            if not row:
                raise Problem(404,"not_found")
            return {"jpeg":base64.b64encode(row[0]).decode()}
        raise Problem(405,"invalid_method")
    row=db.execute("SELECT revision,state FROM shop_heads WHERE shop=?",(shop,)).fetchone()
    rev=row[0] if row else 0
    if method=="GET":
        return {"revision":rev}
    if method!="POST":
        raise Problem(405,"invalid_method")
    capacity(db)
    limit(db,"exchange:"+actor["id"],120,60,now)
    state=unpack(row[1]) if row else {"doc":{},"conflicts":{}}
    conflicts=state["conflicts"]
    replica=data.get("replica")
    n,seen=data.get("seq"),data.get("seen")
    if (not isinstance(replica,str) or not re.fullmatch("[a-f0-9]{32}",replica)
            or type(n)!=int or type(seen)!=int or not 0<=seen<n<2**53):
        raise Problem(400,"invalid_sync")
    prior=db.execute("SELECT * FROM shop_replicas WHERE shop=? AND account=? AND replica=?",
                     (shop,account,replica)).fetchone()
    # 'seen' advances only in the same durable transaction as the local shop.
    # An unacknowledged reply must compare against the previous *input*. Otherwise
    # a timed-out sale or stock correction would be applied again on retry.
    if prior:
        if n<=prior["seq"] or seen not in (prior["seen"],prior["seq"]):
            raise Problem(409,"outdated_replica")
        base=unpack(prior["offered"] if seen==prior["seq"] else prior["sent"])
    elif seen:
        raise Problem(409,"outdated_replica")
    else:
        base={}
    try:
        local=data["doc"]
        validate(local)
        if not prior and row and not any(local["store"][k] for k in SECTIONS) and not local["store"].get("parked"):
            merged=deepcopy(state["doc"])
        else:
            merged=merge(base,state["doc"],local,conflicts)
        for action in data.get("resolve",[]):
            key=action["id"]
            c=conflicts.get(key)
            if c is None:
                continue
            if action.get("other"):
                # Never reuse a choice on a newer value. Keep the alternative for review.
                try:
                    current=locate(merged,c["path"])
                except KeyError:
                    current=None
                if not c["pick"] or current!=c["current"]:
                    c.update(current=current,reason="Значение снова изменилось. Сверьте ещё раз",pick=current is not None)
                    continue
                locate(merged,c["path"][:-1])[c["path"][-1]]=c["other"]
            del conflicts[key]
        validate(merged)
        refs={p["imageKey"] for p in merged["store"]["products"] if "imageKey" in p}
        if refs and refs-{r[0] for r in db.execute("SELECT digest FROM shop_photos WHERE shop=?",(shop,))}:
            raise Problem(409,"missing_photo")
        result={"doc":merged,"conflicts":conflicts}
        packed=pack(result)
        if len(encode(result))>LIMIT-65536:
            raise Problem(413,"too_large")
        if not row or packed!=row[1]:
            rev+=1
            db.execute("INSERT OR REPLACE INTO shop_heads VALUES(?,?,?)",(shop,rev,packed))
            db.execute("UPDATE shops SET name=? WHERE id=?",(merged["name"],shop))
        db.execute("INSERT OR REPLACE INTO shop_replicas VALUES(?,?,?,?,?,?,?)",
                   (shop,account,replica,n,seen,pack(local),pack(merged)))
        return {"revision":rev,"seq":n,**result}
    except (ValueError,TypeError,KeyError,IndexError,AttributeError) as e:
        raise Problem(400,"invalid_sync") from e
