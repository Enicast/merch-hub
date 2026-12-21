"""Small invitation-only store API. Mounted below /merch-hub/v1 by Caddy."""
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
        db.executescript(SCHEMA)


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


def provision(path, name, shop_name=None, existing=None):
    """Administrative enrollment only. No public sign-up or unauthenticated code generation."""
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
    token, key = secrets.token_urlsafe(32), uuid.uuid4().hex
    db.execute("INSERT INTO devices VALUES(?,?,?,?,?,?)",
               (key, account, name, digest(token), now, now + 90 * 86400))
    return {"token": token, "device": key, "login": user}


def authenticate(db, header, now):
    if not header.startswith("Bearer ") or len(header) > 160:
        raise Problem(401, "login_required")
    row = db.execute("""SELECT d.id,d.account,a.login FROM devices d JOIN accounts a ON d.account=a.id
                        WHERE d.secret=? AND d.expires>?""", (digest(header[7:]), now)).fetchone()
    if row is None:
        raise Problem(401, "login_required")
    db.execute("UPDATE devices SET seen=? WHERE id=?", (now, row["id"]))
    return row


def encode(obj):
    return json.dumps(obj, ensure_ascii=False, allow_nan=False, sort_keys=True,
                      separators=(",", ":")).encode("utf-8")


def rows(db, sql, *args):
    return [dict(row) for row in db.execute(sql, args)]


def snapshots(db, user, shop, method, version, data, now):
    if not db.execute("SELECT 1 FROM members WHERE shop=? AND account=?", (shop, user)).fetchone():
        raise Problem(404, "shop_not_found")
    known = rows(db, """SELECT revision,created,actor,length(payload) AS bytes
                         FROM snapshots WHERE shop=? ORDER BY revision DESC""", shop)
    latest = known[0]["revision"] if known else 0
    if method == "GET" and not version:
        return {"revision": latest, "versions": known}
    if method == "GET":
        record = db.execute("SELECT payload FROM snapshots WHERE shop=? AND revision=?",
                            (shop, int(version))).fetchone()
        if record is None:
            raise Problem(404, "version_not_found")
        return {"revision": int(version), "snapshot": json.loads(record[0])}
    if method != "PUT" or version:
        raise Problem(405, "invalid_method")
    base, snapshot = data.get("base"), data.get("snapshot")
    request = text(data.get("requestId"))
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
    previous = db.execute("SELECT actor,revision,payload FROM snapshots WHERE shop=? AND request=?",
                          (shop, request)).fetchone()
    if previous is not None:
        if previous[0] != user or previous[1] != base + 1 or previous[2] != payload:
            raise Problem(409, "duplicate_request")
        return {"revision": previous[1]}
    if latest != base:
        raise Problem(409, "stale_revision", revision=latest)
    db.execute("INSERT INTO snapshots VALUES(?,?,?,?,?,?)",
               (shop, latest + 1, user, now, request, payload))
    db.execute("DELETE FROM snapshots WHERE shop=? AND revision<=?", (shop, latest + 1 - 20))
    return {"revision": latest + 1}


def dispatch(db, method, path, auth, data, now):
    if method == "GET" and path == "/health":
        db.execute("SELECT 1 FROM accounts LIMIT 1")
        return {"status": "ok"}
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
    match = re.fullmatch(r"/shops/([a-f0-9]{32})/snapshots(?:/([1-9][0-9]{0,16}))?", path)
    if match:
        return snapshots(db, user, match[1], method, match[2], data, now)
    raise Problem(404, "not_found")


def create_app(path=DB):
    initialize(path)

    def app(env, start_response):
        status = 200
        try:
            url, method = env["PATH_INFO"], env["REQUEST_METHOD"]
            if not url.startswith(BASE + "/"):
                raise Problem(404, "not_found")
            length = int(env.get("CONTENT_LENGTH") or "0")
            if length < 0 or length > LIMIT:
                raise Problem(413, "too_large")
            if method in ("POST", "PUT") and env.get("CONTENT_TYPE", "").split(";")[0] != "application/json":
                raise Problem(415, "expected_json")
            raw = env["wsgi.input"].read(length) if length else b"{}"
            data = json.loads(raw.decode("utf-8"))
            if not isinstance(data, dict):
                raise Problem(400, "expected_object")
            with closing(connect(path)) as db, db:
                db.execute("BEGIN IMMEDIATE")
                result = dispatch(db, method, url[len(BASE):], env.get("HTTP_AUTHORIZATION",""),
                                  data, int(time.time()))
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
    enrollment = actions.add_parser("provision")
    enrollment.add_argument("login")
    enrollment.add_argument("--shop")
    enrollment.add_argument("--existing")
    reset = actions.add_parser("enroll")
    reset.add_argument("login")
    actions.add_parser("init")
    actions.add_parser("backup").add_argument("target", type=Path)
    args = parser.parse_args()
    if args.action == "backup":
        backup(DB, args.target)
    elif args.action == "init":
        initialize(DB)
    elif args.action == "provision":
        print(json.dumps(provision(DB, args.login, args.shop, args.existing)))
    else:
        with closing(connect(DB)) as db, db:
            db.execute("BEGIN IMMEDIATE")
            row = db.execute("SELECT id FROM accounts WHERE login=?", (login(args.login),)).fetchone()
            if row is None:
                raise SystemExit("Unknown login")
            print(json.dumps(issue(db, row[0], None, int(time.time()))))
