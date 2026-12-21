"""Temporary market access. A helper credential is never an account credential."""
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
    db.execute("UPDATE teams SET invitation=NULL, ended=1")


def integer(number, low, high):
    if type(number) is not int or not low <= number <= high:
        raise m.Problem(400, "invalid_number")
    return number


def create(db, room, actor, data, now):
    if set(data) != {"name", "items"} or not isinstance(data["items"], list) or not 1 <= len(data["items"]) <= 1000:
        raise m.Problem(400, "invalid_market")
    m.capacity(db)
    m.limit(db, "new_team:" + actor, 30, 3600, now)
    items = {}
    for p in data["items"]:
        if not isinstance(p, dict) or set(p) != {"id","name","priceKop","quantity"}:
            raise m.Problem(400, "invalid_item")
        key = m.text(p["id"], 100)
        if key in items:
            raise m.Problem(400, "duplicate_item")
        items[key] = {"id": key, "name": m.text(p["name"], 180),
                      "priceKop": integer(p["priceKop"], 0, 10**12),
                      "quantity": integer(p["quantity"], 0, 1000000)}
    if sum(p["priceKop"] * p["quantity"] for p in items.values()) > 10**15:
        raise m.Problem(400, "invalid_total")
    db.execute("""INSERT INTO teams(id,owner,name,ended,items,seq)
                  VALUES(?,?,?,0,?,0)""",
               (room, actor, m.text(data["name"], 180), m.encode(items)))


def join(db, data, now):
    code = m.text(data.get("code"), 12).upper()
    name = m.text(data.get("name"), 32)
    team = db.execute("""SELECT id FROM teams WHERE invitation=? AND until>? AND ended=0""",
                      (m.digest("team:" + code), now)).fetchone()
    if not team:
        raise m.Problem(401, "invalid_invite")
    room = team["id"]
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
    for item in result["items"]:
        item.pop("initial", None)
    result["messages"] = m.rows(db, """SELECT id, label AS name, body AS text, created AS time
                                        FROM messages WHERE room=? ORDER BY id""", room)
    if owner:
        result["helpers"] = m.rows(db, "SELECT id,name FROM helpers WHERE room=? ORDER BY rowid", room)
        result["last"] = team["seq"]
        result["sales"] = [json.loads(row[0]) for row in db.execute(
            "SELECT receipt FROM tickets WHERE room=? AND seq>? ORDER BY seq LIMIT 30", (room, after))]
    return result


def sale(db, team, sender, label, data, now):
    nonce = m.text(data.get("request"), 64)
    stamp = integer(data.get("time"), 1, 4102444800000)
    room = team["id"]
    previous = db.execute("SELECT sender,receipt FROM tickets WHERE room=? AND nonce=?", (room, nonce)).fetchone()
    if previous:
        ticket = json.loads(previous["receipt"])
        if ticket["cart"] != data.get("cart") or ticket["payment"] != data.get("payment") or ticket["time"] != stamp:
            raise m.Problem(409, "request_conflict")
        return {"ok": True}
    m.capacity(db)
    m.limit(db, "sales:" + room, 300, 60, now)
    cart, method = data.get("cart"), data.get("payment")
    if method not in ("Карта","Наличные","СБП") or not isinstance(cart, list) or not 1 <= len(cart) <= 200:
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
    seq = team["seq"] + 1
    receipt = {"seq":seq, "request":nonce, "time":stamp, "seller":label, "payment":method, "cart":cart}
    db.execute("INSERT INTO tickets VALUES(?,?,?,?,?)", (room, seq, nonce, sender, m.encode(receipt)))
    db.execute("UPDATE teams SET items=?,seq=? WHERE id=?", (m.encode(goods), seq, room))
    return {"ok": True}


def dispatch(db, method, path, auth, data, now):
    match = re.fullmatch(r"/teams/([a-f0-9]{32})/(open|state/[0-9]{1,10}|invite|kick|leave|sale|chat|end)", path)
    if not match:
        raise m.Problem(404, "not_found")
    room, action = match.groups()
    if method != ("GET" if action.startswith("state/") else "POST"):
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
        if action not in ("sale","chat","leave") and not action.startswith("state/"):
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
        return {"ok": True}
    if team["ended"]:
        if not owner or not action.startswith("state/"):
            raise m.Problem(410, "ended")
    if action.startswith("state/"):
        return state(db, team, owner, int(action.split("/")[1]), now)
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
