"""Temporary market access. A helper credential is never an account credential."""
import base64
import json
import re
import secrets
import uuid

import merch as m

SCHEMA = """
CREATE TABLE IF NOT EXISTS teams (
    id TEXT PRIMARY KEY, owner TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
    name TEXT NOT NULL, ended INTEGER NOT NULL,
    invitation TEXT UNIQUE, until INTEGER, items BLOB NOT NULL, seq INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS by_owner ON teams(owner);
CREATE TABLE IF NOT EXISTS helpers (
    id TEXT PRIMARY KEY, room TEXT NOT NULL REFERENCES teams ON DELETE CASCADE,
    name TEXT NOT NULL, secret TEXT UNIQUE NOT NULL
);
CREATE TABLE IF NOT EXISTS tickets (
    room TEXT NOT NULL REFERENCES teams ON DELETE CASCADE, seq INTEGER NOT NULL,
    nonce TEXT NOT NULL, sender TEXT NOT NULL, receipt BLOB NOT NULL,
    PRIMARY KEY(room,seq), UNIQUE(room,nonce)
);
CREATE TABLE IF NOT EXISTS booth (
    room TEXT PRIMARY KEY REFERENCES teams ON DELETE CASCADE,
    deals BLOB NOT NULL, photos BLOB NOT NULL, board BLOB NOT NULL
);
CREATE TABLE IF NOT EXISTS recipients (
    room TEXT PRIMARY KEY REFERENCES teams ON DELETE CASCADE,
    value BLOB NOT NULL
);
CREATE TABLE IF NOT EXISTS readiness (
    helper TEXT PRIMARY KEY REFERENCES helpers ON DELETE CASCADE,
    stamp INTEGER NOT NULL, seen INTEGER NOT NULL, images INTEGER NOT NULL,
    deals INTEGER NOT NULL, pending INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS messages (
    id INTEGER PRIMARY KEY, room TEXT NOT NULL REFERENCES teams ON DELETE CASCADE,
    nonce TEXT NOT NULL, sender TEXT NOT NULL, label TEXT NOT NULL,
    body TEXT NOT NULL, created INTEGER NOT NULL, UNIQUE(room,nonce)
);
"""


def disconnect_all(db, owner):
    db.execute("DELETE FROM helpers WHERE room IN (SELECT id FROM teams WHERE owner=?)", (owner,))
    db.execute("UPDATE teams SET invitation=NULL WHERE owner=?", (owner,))


def clean_backup(db):
    db.execute("DELETE FROM helpers")
    db.execute("DELETE FROM messages")
    db.execute("DELETE FROM recipients")
    db.execute("UPDATE booth SET photos='{}',board='[]'")
    db.execute("UPDATE teams SET invitation=NULL, ended=1")


def integer(number, low, high):
    if type(number) is not int or not low <= number <= high:
        raise m.Problem(400, "invalid_number")
    return number


def visual_plan(data, items):
    deals, photos = data.get("deals", []), data.get("photos", {})
    if not isinstance(deals, list) or not isinstance(photos, dict) or len(deals)>1000:
        raise m.Problem(400, "invalid_plan")
    seen = set()
    for rule in deals:
        if not isinstance(rule, dict) or set(rule)!={"id","ids","title","units","base","amount"}:
            raise m.Problem(400, "invalid_offer")
        m.text(rule["id"], 64)
        m.text(rule["title"], 180)
        count = integer(rule["units"], 2, 100)
        base = integer(rule["base"], 1, 10**12)
        integer(rule["amount"], 0, count*base-1)
        if not isinstance(rule["ids"], list) or not rule["ids"]:
            raise m.Problem(400, "empty_offer")
        for key in rule["ids"]:
            if not isinstance(key,str) or key in seen or key not in items or items[key]["priceKop"]!=base:
                raise m.Problem(400, "overlap_or_price")
            seen.add(key)
    for key, image in photos.items():
        if key not in items or not isinstance(image,str) or len(image)>24000:
            raise m.Problem(400,"invalid_image")
        try:
            jpeg=base64.b64decode(image,validate=True)
        except ValueError:
            raise m.Problem(400,"invalid_image")
        if not jpeg.startswith(b"\xff\xd8") or not jpeg.endswith(b"\xff\xd9"):
            raise m.Problem(400,"invalid_image")
        items[key]["photo"]=True
    return deals, photos


def savings(cart, deals):
    counts = {line["id"]:line["quantity"] for line in cart}
    return sum((sum(counts.get(key,0) for key in rule["ids"])//rule["units"]) *
               (rule["units"]*rule["base"]-rule["amount"]) for rule in deals)


def booth_action(db, team, sender, action, data, now):
    room=team["id"]
    plan=db.execute("SELECT board FROM booth WHERE room=?",(room,)).fetchone()
    if not plan:
        raise m.Problem(404,"not_available")
    if action=="photos":
        return {"photos":json.loads(db.execute("SELECT photos FROM booth WHERE room=?",(room,)).fetchone()[0])}
    if action=="ready":
        values=[integer(data.get(k),0,1000000) for k in ("seen","images","deals","pending")]
        db.execute("INSERT OR REPLACE INTO readiness VALUES(?,?,?,?,?,?)",(sender,now,*values))
        return {"ok":True}
    if action=="demand":
        m.limit(db,"demand:"+room,300,60,now)
        request=m.text(data.get("request"),64)
        key=m.text(data.get("product"),100)
        kind=data.get("kind")
        if kind not in ("ask","undo") or key not in json.loads(team["items"]):
            raise m.Problem(400,"invalid_request")
        event={"request":request,"kind":kind,"product":key,"time":integer(data.get("time"),1,4102444800000)}
        if kind=="undo":
            target=event["target"]=m.text(data.get("target"),64)
            original=db.execute("SELECT receipt FROM tickets WHERE room=? AND nonce=?",(room,target)).fetchone()
            original=json.loads(original[0]) if original else {}
            if original.get("kind")!="ask" or original.get("product")!=key or original.get("sender")!=sender:
                raise m.Problem(409,"unknown_request")
        prev=db.execute("SELECT receipt FROM tickets WHERE room=? AND nonce=?",(room,request)).fetchone()
        if prev:
            saved=json.loads(prev[0])
            if any(saved.get(k)!=v for k,v in event.items()):
                raise m.Problem(409,"request_conflict")
            return {"ok":True}
        m.capacity(db)
        seq=team["seq"]+1
        event.update(seq=seq,sender=sender)
        db.execute("INSERT INTO tickets VALUES(?,?,?,?,?)",(room,seq,request,sender,m.encode(event)))
        db.execute("UPDATE teams SET seq=? WHERE id=?",(seq,room))
        return {"ok":True}
    board=json.loads(plan["board"])
    if action=="board":
        rows=data.get("board")
        if not isinstance(rows,list) or len(rows)>500:
            raise m.Problem(400,"invalid_board")
        old={r["id"]:r["status"] for r in board}
        keys=set()
        for i,row in enumerate(rows):
            if (not isinstance(row,dict) or set(row)!={"id","number","status"}
                    or not isinstance(row["id"],str) or not re.fullmatch("[a-f0-9]{32}",row["id"])
                    or row["id"] in keys or integer(row["number"],1,500)!=i+1
                    or row["status"] not in ("drawing","ready","pickup","delivered")):
                raise m.Problem(400,"invalid_sketch")
            keys.add(row["id"])
            if old.get(row["id"])=="delivered":
                row["status"]="delivered"
        if set(old)-keys:
            raise m.Problem(409,"stale_board")
        board=rows
    elif action=="give":
        row=next((x for x in board if x["id"]==data.get("id")),None)
        if row is None or row["status"]!="pickup":
            raise m.Problem(409,"check_delivery")
        row["status"]="delivered"
    db.execute("UPDATE booth SET board=? WHERE room=?",(m.encode(board),room))
    return {"ok":True}


def parse_items(data, extended):
    items = {}
    for p in data["items"]:
        # Old Android builds sent this redundant flag with a matching JPEG.
        if (extended and isinstance(p,dict) and p.get("photo") is True
                and isinstance(p.get("id"),str) and isinstance(data.get("photos"),dict)
                and p["id"] in data["photos"]):
            p={key:value for key,value in p.items() if key!="photo"}
        if not isinstance(p, dict) or set(p)-({"zone"} if extended else set()) != {"id","name","priceKop","quantity"}:
            raise m.Problem(400, "invalid_item")
        key = m.text(p["id"], 100)
        if key in items:
            raise m.Problem(400, "duplicate_item")
        items[key] = {"id": key, "name": m.text(p["name"], 180),
                      "priceKop": integer(p["priceKop"], 0, 10**12),
                      "quantity": integer(p["quantity"], 0, 1000000)}
        if "zone" in p:
            items[key]["zone"]=m.text(p["zone"],32)
    return items


def restock(db, team, data, now):
    """Only the author can raise a product's cumulative addition during this shift."""
    room=team["id"]
    row=db.execute("SELECT photos FROM booth WHERE room=?",(room,)).fetchone()
    if not row:
        raise m.Problem(409,"upgrade_required")
    if (set(data)-{"items","photos"} or not isinstance(data.get("items"),list)
            or not 1<=len(data["items"])<=1000):
        raise m.Problem(400,"invalid_restock")
    m.capacity(db)
    m.limit(db,"restock:"+room,120,60,now)
    additions=parse_items(data,False)
    _,photos=visual_plan(data,additions)
    images=json.loads(row[0])
    items=json.loads(team["items"])
    # Older helpers cache thumbnails by position. New ids must append even if
    # encoding a dictionary sorts its keys.
    for index,item in enumerate(items.values()):
        item.setdefault("position",index)
    for key,line in additions.items():
        total=integer(line["quantity"],1,1000000)
        if key not in items:
            items[key]={"id":key,"name":line["name"],"priceKop":line["priceKop"],
                        "quantity":0,"position":len(items)}
        item=items[key]
        if line["priceKop"]!=item["priceKop"]:
            raise m.Problem(409,"price_changed")
        delta=total-item.get("added",0)
        if delta<=0:
            continue
        initial=item.get("initial",item["quantity"])+delta
        item["initial"]=integer(initial,1,1000000)
        item["quantity"]+=delta
        item["added"]=total
        if key in photos and key not in images:
            images[key]=photos[key]
            item["photo"]=True
    if len(items)>1000 or sum(max(0,p["quantity"])*p["priceKop"] for p in items.values())>10**15:
        raise m.Problem(400,"invalid_total")
    # Keep sales usable even when the shared thumbnail budget is exhausted.
    if len(m.encode(images))>6000000:
        images=json.loads(row[0])
        for key in photos:
            if key not in images:
                items[key].pop("photo",None)
    db.execute("UPDATE teams SET items=? WHERE id=?",(m.encode(items),room))
    db.execute("UPDATE booth SET photos=? WHERE room=?",(m.encode(images),room))
    return {"ok":True}


def create(db, room, actor, data, now):
    extended = data.get("version")==2
    allowed = {"name","items","version","deals","photos","transfer"} if extended else {"name","items"}
    if set(data) - allowed or not isinstance(data.get("items"), list) or not 1 <= len(data["items"]) <= 1000:
        raise m.Problem(400, "invalid_market")
    m.capacity(db)
    m.limit(db, "new_team:" + actor, 30, 3600, now)
    items = parse_items(data,extended)
    if extended:
        deals, photos=visual_plan(data,items)
    if sum(p["priceKop"] * p["quantity"] for p in items.values()) > 10**15:
        raise m.Problem(400, "invalid_total")
    db.execute("""INSERT INTO teams(id,owner,name,ended,items,seq)
                  VALUES(?,?,?,0,?,0)""",
               (room, actor, m.text(data.get("name"), 180), m.encode(items)))
    if extended:
        db.execute("INSERT INTO booth VALUES(?,?,?,?)",(room,m.encode(deals),m.encode(photos),b"[]"))
        if "transfer" in data:
            set_recipient(db,room,data["transfer"])


def set_recipient(db,room,info):
    if (not isinstance(info,dict) or set(info)!={"phone","name","bank"}
            or not re.fullmatch(r"79[0-9]{9}",m.text(info["phone"],11))):
        raise m.Problem(400,"invalid_recipient")
    recipient={k:m.text(v,40) for k,v in info.items()}
    db.execute("INSERT OR REPLACE INTO recipients VALUES(?,?)",(room,m.encode(recipient)))


def join(db, data, now):
    code = m.text(data.get("code"), 12).upper()
    name = m.text(data.get("name"), 32)
    team = db.execute("""SELECT id FROM teams WHERE invitation=? AND until>? AND ended=0""",
                      (m.digest("team:" + code), now)).fetchone()
    if not team:
        raise m.Problem(401, "invalid_invite")
    room = team["id"]
    if "room" in data and data["room"] != room:
        raise m.Problem(409, "different_market")
    if data.get("version")!=2 and db.execute("SELECT 1 FROM booth WHERE room=?",(room,)).fetchone():
        raise m.Problem(426,"update_required")
    if db.execute("SELECT COUNT(*) FROM helpers WHERE room=?", (room,)).fetchone()[0] >= 12:
        raise m.Problem(409, "team_full")
    token = secrets.token_urlsafe(32)
    db.execute("INSERT INTO helpers VALUES(?,?,?,?)", (uuid.uuid4().hex, room, name, m.digest(token)))
    db.execute("UPDATE teams SET invitation=NULL WHERE id=?", (room,))
    return {"token": token, "room": room}


def state(db, team, owner, after, now):
    room = team["id"]
    result = {"name":team["name"], "items":list(json.loads(team["items"]).values()),
              "ended": bool(team["ended"])}
    result["items"].sort(key=lambda p:p.get("position",0))
    for item in result["items"]:
        item.pop("position",None)
        item.pop("initial", None)
        if not owner:
            item.pop("added",None)
    plan=db.execute("SELECT deals,board FROM booth WHERE room=?",(room,)).fetchone()
    if plan:
        result.update(version=2,deals=json.loads(plan["deals"]),board=json.loads(plan["board"]))
        recipient=db.execute("SELECT value FROM recipients WHERE room=?",(room,)).fetchone()
        if recipient:
            result["transfer"]=json.loads(recipient[0])
    result["messages"] = m.rows(db, """SELECT id, label AS name, body AS text, created AS time
                                        FROM messages WHERE room=? ORDER BY id""", room)
    if owner:
        result["helpers"] = m.rows(db, "SELECT id,name FROM helpers WHERE room=? ORDER BY rowid", room)
        if plan:
            for person in result["helpers"]:
                ready=db.execute("SELECT * FROM readiness WHERE helper=?",(person["id"],)).fetchone()
                if ready:
                    person["ready"]={k:ready[k] for k in ("stamp","seen","images","deals","pending")}
        result["last"] = team["seq"]
        result["sales"] = [json.loads(row[0]) for row in db.execute(
            "SELECT receipt FROM tickets WHERE room=? AND seq>? ORDER BY seq LIMIT 30", (room, after))]
    return result


def sale(db, team, sender, label, data, now):
    nonce = m.text(data.get("request"), 64)
    stamp = integer(data.get("time"), 1, 4102444800000)
    room = team["id"]
    cash=integer(data.get("cashKop",0),0,10**15)
    previous = db.execute("SELECT sender,receipt FROM tickets WHERE room=? AND nonce=?", (room, nonce)).fetchone()
    if previous:
        ticket = json.loads(previous["receipt"])
        if ("cart" not in ticket or ticket["cart"] != data.get("cart") or ticket["payment"] != data.get("payment")
                or ticket["time"] != stamp or ticket.get("cashKop",0)!=cash):
            raise m.Problem(409, "request_conflict")
        return {"ok": True}
    m.capacity(db)
    m.limit(db, "sales:" + room, 300, 60, now)
    cart, method = data.get("cart"), data.get("payment")
    if method not in ("Карта","Наличные","СБП","QR") or not isinstance(cart, list) or not 1 <= len(cart) <= 200:
        raise m.Problem(400, "invalid_sale")
    goods = json.loads(team["items"])
    seen = set()
    for line in cart:
        if not isinstance(line, dict) or set(line) != {"id","priceKop","quantity"}:
            raise m.Problem(400, "invalid_line")
        key = m.text(line["id"], 100)
        n = integer(line["quantity"], 1, 1000000)
        price = integer(line["priceKop"], 0, 10**12)
        p = goods.get(key)
        if p is None or key in seen or p["priceKop"] != price:
            raise m.Problem(409, "stock_or_price")
        seen.add(key)
        # A concurrent sale may already have used the last piece. Keep both receipts.
        if n > p.get("initial",p["quantity"]):
            raise m.Problem(400, "exceeds_allocation")
        p.setdefault("initial",p["quantity"])
        p["quantity"] -= n
    rules=db.execute("SELECT deals FROM booth WHERE room=?",(room,)).fetchone()
    saving=savings(cart,json.loads(rules[0])) if rules else 0
    if integer(data.get("saving",0),0,10**15)!=saving:
        raise m.Problem(409,"invalid_discount")
    if cash and (method not in ("СБП","QR") or cash>=sum(p["priceKop"]*p["quantity"] for p in cart)-saving):
        raise m.Problem(400,"invalid_split")
    seq = team["seq"] + 1
    receipt = {"seq":seq, "request":nonce, "time":stamp, "seller":label, "payment":method, "cart":cart}
    if cash:
        receipt["cashKop"]=cash
    db.execute("INSERT INTO tickets VALUES(?,?,?,?,?)", (room, seq, nonce, sender, m.encode(receipt)))
    db.execute("UPDATE teams SET items=?,seq=? WHERE id=?", (m.encode(goods), seq, room))
    return {"ok": True}


def dispatch(db, method, path, auth, data, now):
    match = re.fullmatch(r"/teams/([a-f0-9]{32})/(open|state/[0-9]{1,10}|invite|kick|leave|sale|chat|end|photos|ready|board|give|demand|restock|recipient)", path)
    if not match:
        raise m.Problem(404, "not_found")
    room, action = match.groups()
    if method != ("GET" if action=="photos" or action.startswith("state/") else "POST"):
        raise m.Problem(405, "invalid_method")
    helper = None
    if auth.startswith("Bearer ") and len(auth) < 160:
        helper = db.execute("SELECT id,name FROM helpers WHERE secret=? AND room=?",
                            (m.digest(auth[7:]), room)).fetchone()
    owner = helper is None
    if owner:
        sender = m.authenticate(db, auth, now)["account"]
        label = "Автор"
    else:
        sender, label = helper["id"], "Помощник · " + helper["name"]
        if action not in ("sale","chat","leave","ready","photos","give","demand") and not action.startswith("state/"):
            raise m.Problem(403, "owner_only")
    team = db.execute("SELECT * FROM teams WHERE id=?", (room,)).fetchone()
    if not team and owner and action == "open":
        create(db, room, sender, data, now)
        return {"ok": True}
    if not team or (owner and team["owner"] != sender):
        raise m.Problem(404, "not_found")
    if action == "open":
        return {"ok": True}
    if action == "end":
        if db.execute("SELECT 1 FROM helpers WHERE room=?", (room,)).fetchone():
            raise m.Problem(409, "helpers_active")
        db.execute("UPDATE teams SET ended=1,invitation=NULL WHERE id=?", (room,))
        db.execute("DELETE FROM helpers WHERE room=?", (room,))
        db.execute("DELETE FROM messages WHERE room=?", (room,))
        db.execute("DELETE FROM recipients WHERE room=?", (room,))
        db.execute("UPDATE booth SET photos='{}' WHERE room=?",(room,))
        return {"ok": True}
    if team["ended"]:
        if not owner or not action.startswith("state/"):
            raise m.Problem(410, "ended")
    if action.startswith("state/"):
        return state(db, team, owner, int(action.split("/")[1]), now)
    if action in ("ready","photos","board","give","demand"):
        if owner and action=="ready":
            raise m.Problem(403,"helper_only")
        return booth_action(db,team,sender,action,data,now)
    if action == "recipient":
        if set(data)-{"transfer"} or not db.execute("SELECT 1 FROM booth WHERE room=?",(room,)).fetchone():
            raise m.Problem(400,"invalid_recipient")
        if "transfer" in data:
            set_recipient(db,room,data["transfer"])
        else:
            db.execute("DELETE FROM recipients WHERE room=?",(room,))
        return {"ok":True}
    if action == "restock":
        return restock(db,team,data,now)
    if action == "invite":
        code = "".join(secrets.choice("23456789ABCDEFGHJKLMNPQRSTUVWXYZ") for _ in range(12))
        until = now + 300
        db.execute("UPDATE teams SET invitation=?,until=? WHERE id=?", (m.digest("team:" + code), until, room))
        return {"code":code, "expires":until}
    if action == "kick":
        target = m.text(data.get("id"), 32)
        db.execute("DELETE FROM helpers WHERE id=? AND room=?", (target, room))
        db.execute("UPDATE teams SET invitation=NULL WHERE id=?", (room,))
        return {"ok": True}
    if action == "leave" and helper:
        db.execute("DELETE FROM helpers WHERE id=?", (sender,))
        return {"ok": True}
    if action == "sale":
        return sale(db, team, sender, label, data, now)
    if action == "chat":
        body = m.text(data.get("text"), 400)
        nonce = m.text(data.get("request"), 64)
        m.limit(db, "messages:" + sender, 40, 60, now)
        db.execute("""INSERT OR IGNORE INTO messages(room,nonce,sender,label,body,created)
                       VALUES(?,?,?,?,?,?)""", (room, nonce, sender, label, body, now))
        db.execute("""DELETE FROM messages WHERE room=? AND id NOT IN
                      (SELECT id FROM messages WHERE room=? ORDER BY id DESC LIMIT 50)""", (room,room))
        return {"ok": True}
    raise m.Problem(404, "not_found")
