"""Store API. Caddy is the only public ingress."""
import team
import shop_sync
import argparse
import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import time
import uuid
from contextlib import closing
from http import HTTPStatus
from pathlib import Path

BASE = "/merch-hub/v1"
LIMIT = 8 * 1024 * 1024
TTL = 300
DB = Path(os.environ.get("MERCH_DB", "/data/merch.sqlite3"))
SCHEMA = """
CREATE TABLE IF NOT EXISTS accounts (
    id TEXT PRIMARY KEY, login TEXT UNIQUE NOT NULL, created INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS devices (
    id TEXT PRIMARY KEY, account TEXT NOT NULL REFERENCES accounts, name TEXT NOT NULL,
    secret TEXT UNIQUE NOT NULL, seen INTEGER NOT NULL, expires INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS shops (id TEXT PRIMARY KEY, name TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS members (
    shop TEXT NOT NULL REFERENCES shops, account TEXT NOT NULL REFERENCES accounts,
    PRIMARY KEY (shop,account)
);
CREATE TABLE IF NOT EXISTS codes (
    account TEXT PRIMARY KEY REFERENCES accounts, digest TEXT NOT NULL, issuer TEXT,
    expires INTEGER NOT NULL, attempts INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS recovery (
    account TEXT PRIMARY KEY REFERENCES accounts ON DELETE CASCADE, digest TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS suspensions (
    account TEXT PRIMARY KEY REFERENCES accounts, created INTEGER NOT NULL, reason TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS access_keys (
    account TEXT PRIMARY KEY REFERENCES accounts, handle TEXT NOT NULL UNIQUE
);
CREATE TABLE IF NOT EXISTS rescue (
    account TEXT PRIMARY KEY REFERENCES accounts, digest TEXT NOT NULL, expires INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS support_log (
    id INTEGER PRIMARY KEY, created INTEGER NOT NULL, actor TEXT NOT NULL,
    action TEXT NOT NULL, account TEXT REFERENCES accounts, reason TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS support_target ON support_log(account, id);
CREATE TABLE IF NOT EXISTS throttle (
    bucket TEXT PRIMARY KEY, expires INTEGER NOT NULL, count INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS throttle_expiry ON throttle(expires);
CREATE TABLE IF NOT EXISTS snapshots (
    shop TEXT NOT NULL REFERENCES shops, revision INTEGER NOT NULL,
    actor TEXT NOT NULL REFERENCES accounts, created INTEGER NOT NULL,
    request TEXT NOT NULL, payload BLOB NOT NULL,
    PRIMARY KEY(shop,revision), UNIQUE(shop,request)
);
"""


class Problem(Exception):
    def __init__(self, status, message, **info):
        self.status = status
        self.body = {"error": message, **info}


def connect(path):
    db = sqlite3.connect(path, timeout=5)
    db.row_factory = sqlite3.Row
    db.execute("PRAGMA foreign_keys=ON")
    return db


def initialize(path):
    with closing(connect(path)) as db:
        db.execute("PRAGMA journal_mode=WAL")
        db.executescript(SCHEMA + team.SCHEMA + shop_sync.SCHEMA)


def text(value, limit=64):
    if not isinstance(value, str) or not 1 <= len(value.strip()) <= limit or not value.isprintable():
        raise Problem(400, "invalid_field")
    return value.strip()


def login(value):
    name = text(value, 40).casefold()
    if not re.fullmatch(r"[a-zа-яё0-9._-]{3,40}", name):
        raise Problem(400, "invalid_login")
    return name


def digest(value):
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def issue(db, account, issuer, now):
    code = "".join(secrets.choice("23456789ABCDEFGHJKLMNPQRSTUVWXYZ") for _ in range(10))
    db.execute("INSERT OR REPLACE INTO codes VALUES(?,?,?,?,?)",
               (account, digest(account + ":" + code), issuer, now + TTL, 5))
    return {"code": code, "expires": now + TTL}


def limit(db, key, total, seconds, now):
    row = db.execute("SELECT count,expires FROM throttle WHERE bucket=?", (key,)).fetchone()
    if row and row["expires"] > now:
        if row["count"] >= total:
            raise Problem(429, "slow_down")
        db.execute("UPDATE throttle SET count=count+1 WHERE bucket=?", (key,))
    else:
        db.execute("DELETE FROM throttle WHERE expires<=?", (now,))
        db.execute("INSERT OR REPLACE INTO throttle VALUES(?,?,1)", (key, now + seconds))


def capacity(db):
    pages = db.execute("PRAGMA page_count").fetchone()[0] - db.execute("PRAGMA freelist_count").fetchone()[0]
    if pages * db.execute("PRAGMA page_size").fetchone()[0] >= 2 * 1024**3:
        raise Problem(507, "storage_full")


def allowed(db, account):
    if db.execute("SELECT 1 FROM suspensions WHERE account=?", (account,)).fetchone():
        raise Problem(423, "account_suspended")


def access_key(db, account):
    row = db.execute("SELECT handle FROM access_keys WHERE account=?", (account,)).fetchone()
    if row:
        return row[0]
    key = secrets.token_hex(24)
    db.execute("INSERT INTO access_keys VALUES(?,?)", (account, key))
    return key


def access_status(db, auth, data):
    # A handle can only check the lock on this installation, including after logout.
    # It never grants access to the user's data or sessions.
    handle = data.get("key")
    if handle:
        if not isinstance(handle, str) or not re.fullmatch(r"[a-f0-9]{48}", handle):
            raise Problem(400, "invalid_field")
        row = db.execute("SELECT account FROM access_keys WHERE handle=?", (handle,)).fetchone()
    elif auth.startswith("Bearer ") and len(auth) <= 160:
        row = db.execute("SELECT account FROM devices WHERE secret=?", (digest(auth[7:]),)).fetchone()
    else:
        row = None
    if not row:
        raise Problem(401, "login_required")
    account = row[0]
    blocked = db.execute("SELECT 1 FROM suspensions WHERE account=?", (account,)).fetchone()
    return {"key": access_key(db, account), "blocked": bool(blocked)}


def credential(db, account, user, name, now):
    allowed(db, account)
    token, key = secrets.token_urlsafe(32), uuid.uuid4().hex
    db.execute("DELETE FROM devices WHERE account=? AND expires<=?", (account, now))
    db.execute("INSERT INTO devices VALUES(?,?,?,?,?,?)",
               (key, account, name, digest(token), now, now + 90 * 86400))
    return {"token": token, "device": key, "login": user, "accessKey": access_key(db, account)}


def recovery_digest(account, code):
    if not isinstance(code, str) or not re.fullmatch(r"[2-9A-HJ-NP-Z]{20}", code):
        raise Problem(400, "invalid_recovery")
    return digest("recovery:" + account + ":" + code)


def revoke_all(db, account):
    db.execute("DELETE FROM rescue WHERE account=?", (account,))
    db.execute("DELETE FROM codes WHERE account=?", (account,))
    db.execute("DELETE FROM devices WHERE account=?", (account,))
    team.disconnect_all(db, account)


def register(db, data, now):
    if set(data) != {"login", "device", "shop", "recovery"}:
        raise Problem(400, "invalid_registration")
    name = login(data["login"])
    shop_name, model = text(data["shop"]), text(data["device"])
    if db.execute("SELECT 1 FROM accounts WHERE login=?", (name,)).fetchone():
        raise Problem(409, "login_taken")
    capacity(db)
    limit(db, "registrations", 120, 3600, now)
    user, shop = uuid.uuid4().hex, uuid.uuid4().hex
    secret = recovery_digest(user, data["recovery"])
    db.execute("INSERT INTO accounts VALUES(?,?,?)", (user, name, now))
    db.execute("INSERT INTO recovery VALUES(?,?)", (user, secret))
    db.execute("INSERT INTO shops VALUES(?,?)", (shop, shop_name))
    db.execute("INSERT INTO members VALUES(?,?)", (shop, user))
    return credential(db, user, name, model, now)


def recover(db, data, now):
    name = login(data.get("login"))
    model = text(data.get("device"))
    row = db.execute("""SELECT a.id,r.digest,t.digest AS temporary,t.expires FROM accounts a
                        LEFT JOIN recovery r ON a.id=r.account LEFT JOIN rescue t ON a.id=t.account
                        WHERE a.login=?""", (name,)).fetchone()
    if not row:
        raise Problem(401, "invalid_recovery")
    user = row["id"]
    candidate = recovery_digest(user, data.get("code"))
    ordinary = hmac.compare_digest(row["digest"] or "", candidate)
    temporary = hmac.compare_digest(row["temporary"] or "", candidate) and row["expires"] > now
    if not ordinary and not temporary:
        raise Problem(401, "invalid_recovery")
    allowed(db, user)
    new = recovery_digest(user, data.get("recovery"))
    if new in (row["digest"], row["temporary"]):
        raise Problem(400, "replace_code")
    db.execute("INSERT OR REPLACE INTO recovery VALUES(?,?)", (user, new))
    if temporary:
        db.execute("INSERT INTO support_log(created,actor,action,account,reason) VALUES(?,?,?,?,?)",
                   (now, "account", "redeemed", user, ""))
    revoke_all(db, user)
    return credential(db, user, name, model, now)


def redeem(db, data, now):
    user = login(data.get("login"))
    name = text(data.get("device"))
    code = text(data.get("code"), 32).upper()
    row = db.execute("""SELECT c.* FROM codes c JOIN accounts a ON c.account=a.id
                        WHERE a.login=? AND expires>? AND attempts>0""", (user, now)).fetchone()
    if row is None:
        raise Problem(401, "invalid_code")
    account = row["account"]
    if not hmac.compare_digest(row["digest"], digest(account + ":" + code)):
        db.execute("UPDATE codes SET attempts=attempts-1 WHERE account=?", (account,))
        db.commit()  # A failed attempt must survive the rejected request.
        raise Problem(401, "invalid_code")
    db.execute("DELETE FROM codes WHERE account=?", (account,))
    return credential(db, account, user, name, now)


def authenticate(db, header, now):
    if not header.startswith("Bearer ") or len(header) > 160:
        raise Problem(401, "login_required")
    row = db.execute("""SELECT d.id,d.account,a.login FROM devices d JOIN accounts a ON d.account=a.id
                        WHERE d.secret=? AND d.expires>?""", (digest(header[7:]), now)).fetchone()
    if row is None:
        raise Problem(401, "login_required")
    allowed(db, row["account"])
    db.execute("UPDATE devices SET seen=? WHERE id=?", (now, row["id"]))
    return row


def encode(obj):
    return json.dumps(obj, ensure_ascii=False, allow_nan=False, sort_keys=True,
                      separators=(",", ":")).encode("utf-8")


def rows(db, sql, *args):
    return [dict(row) for row in db.execute(sql, args)]


def automatic_snapshot(db, shop, data):
    # A synced client only names the committed revision. Never trust a stale
    # replica's copy of the merged shop or update the sync cursor here.
    if set(data) == {"revision"} and type(data["revision"]) is int and data["revision"] > 0:
        row = db.execute("SELECT state FROM shop_heads WHERE shop=? AND revision=?",
                         (shop, data["revision"])).fetchone()
        if row is None:
            raise Problem(409, "stale_revision")
        doc = shop_sync.unpack(row[0])["doc"]
    elif set(data) == {"doc"}:
        doc = data["doc"]
        try:
            shop_sync.validate(doc)
        except (ValueError, TypeError, KeyError, IndexError, AttributeError) as e:
            raise Problem(400, "invalid_store") from e
    else:
        raise Problem(400, "invalid_snapshot")
    store = doc["store"]
    for product in store["products"]:
        product.pop("imageKey", None)
    for market in store["markets"]:
        market.pop("syncOwner", None)
    return {"format": 1, **doc}


def snapshots(db, user, shop, method, version, data, now):
    if not db.execute("SELECT 1 FROM members WHERE shop=? AND account=?", (shop, user)).fetchone():
        raise Problem(404, "shop_not_found")
    known = rows(db, """SELECT revision,created,actor,length(payload) AS bytes
                         FROM snapshots WHERE shop=? ORDER BY revision DESC""", shop)
    latest = known[0]["revision"] if known else 0
    automatic = version == "auto"
    if automatic:
        if method != "POST":
            raise Problem(405, "invalid_method")
        snapshot = automatic_snapshot(db, shop, data)
        store = snapshot["store"]
        if not any(store[k] for k in shop_sync.SECTIONS) and not store.get("parked"):
            return {"empty": True}
        base, request = latest, uuid.uuid4().hex
    elif method == "GET" and not version:
        return {"revision": latest, "versions": known}
    elif method == "GET":
        record = db.execute("SELECT payload FROM snapshots WHERE shop=? AND revision=?",
                            (shop, int(version))).fetchone()
        if record is None:
            raise Problem(404, "version_not_found")
        return {"revision": int(version), "snapshot": json.loads(record[0])}
    elif method == "PUT" and not version:
        base, snapshot = data.get("base"), data.get("snapshot")
        request = text(data.get("requestId"))
    else:
        raise Problem(405, "invalid_method")
    if type(base) is not int or base < 0 or not isinstance(snapshot, dict):
        raise Problem(400, "invalid_snapshot")
    if set(snapshot) != {"format", "name", "store"} or snapshot["format"] != 1:
        raise Problem(400, "invalid_format")
    text(snapshot["name"])
    store = snapshot["store"]
    if not isinstance(store, dict) or not all(isinstance(store.get(k), list) for k in ("products","markets","shelves")):
        raise Problem(400, "invalid_store")
    if set(store) & {"devices", "accounts", "sessions", "token", "members", "codes", "profile"}:
        raise Problem(400, "private_fields")
    payload = encode(snapshot)
    # This runs inside BEGIN IMMEDIATE. Racing devices and lost responses
    # must not rotate identical snapshots out of the 20-version history.
    if automatic and latest and db.execute(
            "SELECT 1 FROM snapshots WHERE shop=? AND revision=? AND payload=?",
            (shop, latest, payload)).fetchone():
        return {"revision": latest}
    previous = db.execute("SELECT actor,revision,payload FROM snapshots WHERE shop=? AND request=?",
                          (shop, request)).fetchone()
    if previous is not None:
        if previous[0] != user or previous[1] != base + 1 or previous[2] != payload:
            raise Problem(409, "duplicate_request")
        return {"revision": previous[1]}
    if latest != base:
        raise Problem(409, "stale_revision", revision=latest)
    capacity(db)
    limit(db, "snapshots:" + user, 90, 3600, now)
    db.execute("INSERT INTO snapshots VALUES(?,?,?,?,?,?)",
               (shop, latest + 1, user, now, request, payload))
    db.execute("DELETE FROM snapshots WHERE shop=? AND revision<=?", (shop, latest + 1 - 20))
    return {"revision": latest + 1}


def dispatch(db, method, path, auth, data, now):
    if method == "GET" and path == "/health":
        db.execute("SELECT 1 FROM accounts LIMIT 1")
        return {"status": "ok"}
    if method == "POST" and path == "/access":
        return access_status(db, auth, data)
    if method == "POST" and path == "/register":
        return register(db, data, now)
    if method == "POST" and path == "/recover":
        return recover(db, data, now)
    if method == "POST" and path == "/assist":
        return team.join(db, data, now)
    if path.startswith("/teams/"):
        return team.dispatch(db, method, path, auth, data, now)
    if method == "POST" and path == "/login":
        return redeem(db, data, now)
    actor = authenticate(db, auth, now)
    user = actor["account"]
    if path == "/me" and method == "GET":
        return {"login": actor["login"], "device": actor["id"],
                "shops": rows(db, """SELECT s.id,s.name FROM shops s JOIN members m ON m.shop=s.id
                                     WHERE m.account=? ORDER BY s.name""", user),
                "devices": rows(db, """SELECT id,name,seen,expires FROM devices WHERE account=? AND expires>?
                                       ORDER BY seen DESC""", user, now)}
    if path == "/recovery" and method == "POST":
        db.execute("DELETE FROM rescue WHERE account=?", (user,))
        db.execute("INSERT OR REPLACE INTO recovery VALUES(?,?)", (user, recovery_digest(user, data.get("recovery"))))
        return {"changed": True}
    if path == "/code" and method == "POST":
        return issue(db, user, actor["id"], now)
    if path == "/code" and method == "DELETE":
        db.execute("DELETE FROM codes WHERE account=?", (user,))
        return {"cancelled": True}
    device = re.fullmatch(r"/devices/([a-f0-9]{32})", path)
    if device and method == "DELETE":
        target = device.group(1)
        if not db.execute("DELETE FROM devices WHERE id=? AND account=?", (target, user)).rowcount:
            raise Problem(404, "device_not_found")
        db.execute("DELETE FROM codes WHERE account=? AND issuer=?", (user, target))
        return {"revoked": True}
    sync = re.fullmatch(r"/shops/([a-f0-9]{32})/sync(?:/photos/([a-f0-9]{64}))?", path)
    if sync:
        return shop_sync.serve(db,actor,sync[1],method,sync[2],data,now)
    match = re.fullmatch(r"/shops/([a-f0-9]{32})/snapshots(?:/(auto|[1-9][0-9]{0,16}))?", path)
    if match:
        return snapshots(db, user, match[1], method, match[2], data, now)
    raise Problem(404, "not_found")


HELPER_ASSETS = {"":"text/html", "style.css":"text/css", "app.js":"text/javascript",
                 "sw.js":"text/javascript", "desk.js":"text/javascript", "store.js":"text/javascript", "qr.js":"text/javascript",
                 "manifest.webmanifest":"application/manifest+json", "icon.png":"image/png"}


OWNER_ASSETS = {k:v for k,v in HELPER_ASSETS.items() if k != "store.js"}
OWNER_ASSETS.update({k+".js":"text/javascript" for k in ("book","vault","network","ui","sheet","shop","market","profile","exchange")})


def web_bundle(owner=False):
    # Fixed allowlist. Tokens, market data and photographs only pass through the normal API.
    helper = Path(__file__).with_name("helper")
    root = helper.with_name("owner") if owner else helper
    assets = {}
    for name in (OWNER_ASSETS if owner else HELPER_ASSETS):
        folder = helper if name in {"desk.js","icon.png","qr.js"} else root
        assets[name] = (folder / (name or "index.html")).read_bytes()
    revision = hashlib.sha256(b"\x00".join(assets.values())).hexdigest()[:20]
    assets["sw.js"] = assets["sw.js"].replace(b"__ASSET_VERSION__", revision.encode())
    if owner:
        checksums = {name:hashlib.sha256(body).hexdigest() for name, body in assets.items() if name != "sw.js"}
        assets["sw.js"] = assets["sw.js"].replace(b"__CHECKSUMS__", encode(checksums))
    return assets


def serve_bundle(route, method, assets, start, prefix):
    if route == prefix:
        start("308 Permanent Redirect", [("Location", BASE+prefix+"/"), ("Content-Length", "0")])
        return [b""]
    name = route[len(prefix)+1:]
    if name not in assets:
        raise Problem(404, "not_found")
    body = assets[name]
    images = "img-src 'self' data: blob:;" if prefix == "/app" else "img-src 'self' data:;"
    start("200 OK", [
        ("Content-Type", (OWNER_ASSETS if prefix=="/app" else HELPER_ASSETS)[name] + ("" if name == "icon.png" else "; charset=utf-8")),
        ("Content-Length", str(len(body))), ("Cache-Control", "no-cache"),
        ("Referrer-Policy", "no-referrer"), ("X-Content-Type-Options", "nosniff"),
        ("X-Frame-Options", "DENY"), ("Cross-Origin-Resource-Policy", "same-origin"),
        ("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; "
         f"connect-src 'self'; {images} worker-src 'self'; manifest-src 'self'; "
         "frame-ancestors 'none'; base-uri 'none'; form-action 'none'")])
    return [b"" if method == "HEAD" else body]


def create_app(path=DB):
    initialize(path)
    bundles = {"/helper":web_bundle(), "/app":web_bundle(True)}

    def app(env, start_response):
        status = 200
        try:
            url, method = env["PATH_INFO"], env["REQUEST_METHOD"]
            if not url.startswith(BASE + "/"):
                raise Problem(404, "not_found")
            length = int(env.get("CONTENT_LENGTH") or "0")
            route = url[len(BASE):]
            if method in ("GET","HEAD"):
                for prefix, assets in bundles.items():
                    if route == prefix or route.startswith(prefix+"/"):
                        return serve_bundle(route, method, assets, start_response, prefix)
            if method == "GET" and route in ("/pay", "/pay.js"):
                script = route == "/pay.js"
                body = Path(__file__).with_name("pay.js" if script else "pay.html").read_bytes()
                mime = "text/javascript" if script else "text/html"
                start_response("200 OK", [
                    ("Content-Type",mime+"; charset=utf-8"), ("Content-Length",str(len(body))),
                    ("Cache-Control","no-store"), ("X-Content-Type-Options","nosniff"),
                    ("Referrer-Policy","no-referrer"), ("X-Frame-Options","DENY"),
                    ("Content-Security-Policy","default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; "
                     "base-uri 'none'; frame-ancestors 'none'; form-action 'none'")])
                return [body]
            public = method == "POST" and route in ("/register","/recover","/login","/assist")
            if length < 0 or length > LIMIT or ((public or route == "/access") and length > 2048):
                raise Problem(413, "too_large")
            if method in ("POST", "PUT") and env.get("CONTENT_TYPE", "").split(";")[0] != "application/json":
                raise Problem(415, "expected_json")
            raw = env["wsgi.input"].read(length) if length else b"{}"
            data = json.loads(raw.decode("utf-8"))
            if not isinstance(data, dict):
                raise Problem(400, "expected_object")
            with closing(connect(path)) as db, db:
                db.execute("BEGIN IMMEDIATE")
                now = int(time.time())
                if public:
                    # Only our directly connected Caddy can reach this listener.
                    origin = env.get("HTTP_X_FORWARDED_FOR", env.get("REMOTE_ADDR","local")).split(",")[-1].strip()
                    source = digest(origin)
                    limit(db, "auth:" + source, 60, 300, now)
                    if route == "/register":
                        limit(db, "signup:" + source, 12, 3600, now)
                    if route == "/recover":
                        limit(db, "restore:" + source, 8, 300, now)
                    db.commit()  # Also count failed requests.
                    db.execute("BEGIN IMMEDIATE")
                result = dispatch(db, method, route, env.get("HTTP_AUTHORIZATION",""), data, now)
                body = encode(result)
        except Problem as error:
            status, body = error.status, encode(error.body)
        except (ValueError, RecursionError, OverflowError):
            status, body = 400, encode({"error":"invalid_json"})
        except sqlite3.Error:
            status, body = 503, encode({"error":"storage_unavailable"})
        start_response(f"{status} {HTTPStatus(status).phrase}", [
            ("Content-Type","application/json; charset=utf-8"), ("Cache-Control","no-store"),
            ("Content-Length",str(len(body))), ("X-Content-Type-Options","nosniff")])
        return [body]
    return app


def backup(path, target):
    """Consistent offline restore point. Omit all sessions and enrollment secrets."""
    if not path.is_file():
        raise FileNotFoundError(path)
    tmp = target.with_suffix(".partial-" + uuid.uuid4().hex)
    try:
        with closing(connect(path)) as source, closing(connect(tmp)) as clean:
            source.backup(clean)
            clean.execute("PRAGMA secure_delete=ON")
            clean.execute("DELETE FROM codes")
            clean.execute("DELETE FROM devices")
            clean.execute("DELETE FROM throttle")
            if clean.execute("SELECT 1 FROM sqlite_master WHERE type='table' AND name='rescue'").fetchone():
                clean.execute("DELETE FROM rescue")
            team.clean_backup(clean)
            clean.commit()
            clean.execute("PRAGMA journal_mode=DELETE")
            clean.execute("VACUUM")
        with closing(connect(tmp)) as copy:
            if copy.execute("PRAGMA integrity_check").fetchone()[0] != "ok" or copy.execute("PRAGMA foreign_key_check").fetchone():
                raise RuntimeError("Backup integrity failed")
        os.link(tmp, target)
    finally:
        tmp.unlink(missing_ok=True)


if __name__ == "__main__":
    os.umask(0o077)
    parser = argparse.ArgumentParser()
    actions = parser.add_subparsers(dest="action", required=True)
    actions.add_parser("status")
    actions.add_parser("revoke").add_argument("login")
    actions.add_parser("init")
    actions.add_parser("backup").add_argument("target", type=Path)
    args = parser.parse_args()
    if args.action == "backup":
        backup(DB, args.target)
    elif args.action == "init":
        initialize(DB)
    elif args.action == "status":
        with closing(connect(DB)) as db:
            print(json.dumps({table: db.execute("SELECT count(*) FROM " + table).fetchone()[0]
                              for table in ("accounts","shops","devices","snapshots","teams")}))
    else:
        with closing(connect(DB)) as db, db:
            db.execute("BEGIN IMMEDIATE")
            row = db.execute("SELECT id FROM accounts WHERE login=?", (login(args.login),)).fetchone()
            if row is None:
                raise SystemExit("Unknown login")
            revoke_all(db, row[0])
            print("Sessions revoked")
