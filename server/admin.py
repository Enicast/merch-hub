"""Private support console. Separate WSGI listener, secret volume and origin."""
import base64
import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import struct
import sys
import time
from contextlib import closing
from http import HTTPStatus
from http.cookies import SimpleCookie
from pathlib import Path

import merch as m
import support

ORIGIN = "https://www.enicaster.ru"
PREFIX = "/merch-admin/"
AUTH = Path(os.environ.get("MERCH_ADMIN_DB", "/control/auth.sqlite3"))
COOKIE = "__Host-mh-support"
IDLE = 900
LIFETIME = 8*3600
SETUP = 600
STATIC = {"":"text/html","admin.js":"text/javascript","admin.css":"text/css","qr.js":"text/javascript"}
SCHEMA = """
CREATE TABLE IF NOT EXISTS operator (
    singleton INTEGER PRIMARY KEY CHECK(singleton=1), salt BLOB NOT NULL,
    password BLOB NOT NULL, factor BLOB NOT NULL, last INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS setup (
    singleton INTEGER PRIMARY KEY CHECK(singleton=1), ticket TEXT NOT NULL, factor BLOB NOT NULL, expires INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS sessions (
    secret TEXT PRIMARY KEY, created INTEGER NOT NULL, touched INTEGER NOT NULL, expires INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS attempts (
    source TEXT PRIMARY KEY, expires INTEGER NOT NULL, n INTEGER NOT NULL
);
"""


def initialize(path):
    with closing(m.connect(path)) as db:
        db.execute("PRAGMA secure_delete=ON")
        db.executescript(SCHEMA)


def enroll(path,now,reset=False):
    # Only the private CLI can start enrollment. Existing credentials remain
    # active until the replacement password and authenticator are verified.
    initialize(path)
    token=secrets.token_urlsafe(32)
    with closing(m.connect(path)) as db,db:
        db.execute("BEGIN IMMEDIATE")
        if not reset and db.execute("SELECT 1 FROM operator").fetchone():
            raise m.Problem(409,"already_enrolled")
        db.execute("INSERT OR REPLACE INTO setup VALUES(1,?,?,?)",
                   (m.digest(token),secrets.token_bytes(20),now+SETUP))
    return token


def totp(secret,counter):
    mac=hmac.digest(secret,struct.pack(">Q",counter),"sha1")
    offset=mac[-1]&15
    value=struct.unpack_from(">I",mac,offset)[0]&0x7fffffff
    return f"{value%1000000:06d}"


def verify_factor(secret,code,last,now):
    if not isinstance(code,str) or not re.fullmatch(r"[0-9]{6}",code):
        raise m.Problem(401,"invalid_credentials")
    for step in (now//30,now//30-1,now//30+1):
        if step>last and hmac.compare_digest(totp(secret,step),code):
            return step
    raise m.Problem(401,"invalid_credentials")


def password_hash(password,salt):
    return hashlib.scrypt(password.encode(),salt=salt,n=32768,r=8,p=3,maxmem=64*1024*1024,dklen=32)


def guard_attempts(db,source,now):
    db.execute("DELETE FROM attempts WHERE expires<=?",(now,))
    for key,cap in ((source,8),("global",80)):
        db.execute("""INSERT INTO attempts VALUES(?,?,1)
                   ON CONFLICT(source) DO UPDATE SET n=n+1""",(key,now+300))
        if db.execute("SELECT n FROM attempts WHERE source=?",(key,)).fetchone()[0]>cap:
            raise m.Problem(429,"too_many_attempts")
    db.commit()
    db.execute("BEGIN IMMEDIATE")


def auth(db,action,data,token,source,now):
    db.execute("DELETE FROM sessions WHERE expires<=? OR touched<=?",(now,now-IDLE))
    db.execute("DELETE FROM setup WHERE expires<=?",(now,))
    if action in ("login","setup","pair"):
        guard_attempts(db,source,now)
        if action in ("pair","setup"):
            ticket=data.get("ticket")
            setup=db.execute("SELECT * FROM setup WHERE expires>?",(now,)).fetchone()
            if not setup or not isinstance(ticket,str) or not hmac.compare_digest(setup["ticket"],m.digest(ticket)):
                raise m.Problem(401,"invalid_ticket")
            if action=="pair":
                return {"factor":base64.b32encode(setup["factor"]).decode(),"expires":setup["expires"]},None
        password=data.get("password")
        if not isinstance(password,str) or not 11<=len(password)<=256:
            raise m.Problem(401,"invalid_credentials")
        if action=="setup":
            step=verify_factor(setup["factor"],data.get("otp"),-1,now)
            salt=secrets.token_bytes(16)
            db.execute("INSERT OR REPLACE INTO operator VALUES(1,?,?,?,?)",
                       (salt,password_hash(password,salt),setup["factor"],step))
            db.execute("DELETE FROM sessions")
            db.execute("DELETE FROM setup")
        else:
            row=db.execute("SELECT * FROM operator").fetchone()
            if not row or not hmac.compare_digest(row["password"],password_hash(password,row["salt"])):
                raise m.Problem(401,"invalid_credentials")
            step=verify_factor(row["factor"],data.get("otp"),row["last"],now)
            db.execute("UPDATE operator SET last=?",(step,))
        db.execute("DELETE FROM attempts WHERE source=?",(source,))
        new=secrets.token_urlsafe(32)
        db.execute("INSERT INTO sessions VALUES(?,?,?,?)",(m.digest(new),now,now,now+LIFETIME))
        return {"ok":True,"idle":IDLE},new
    session=m.digest(token)
    if action=="logout":
        db.execute("DELETE FROM sessions WHERE secret=?",(session,))
        return {"ok":True},""
    if not token or not db.execute("SELECT 1 FROM sessions WHERE secret=?",(session,)).fetchone():
        raise m.Problem(401,"sign_in")
    db.execute("UPDATE sessions SET touched=? WHERE secret=?",(now,session))
    if action=="session":
        return {"ok":True,"idle":IDLE},None
    if action=="rescue":
        guard_attempts(db,source,now)
        if not db.execute("SELECT 1 FROM sessions WHERE secret=?",(session,)).fetchone():
            raise m.Problem(401,"sign_in")
        row=db.execute("SELECT factor,last FROM operator").fetchone()
        try:
            step=verify_factor(row["factor"],data.get("otp"),row["last"],now)
        except m.Problem:
            raise m.Problem(403,"new_otp")
        db.execute("UPDATE operator SET last=?",(step,))
    return None,None


def create_app(path=m.DB,auth_path=AUTH):
    initialize(auth_path)
    root=Path(__file__).parent
    def app(env,start):
        status,body,mime=200,b"","application/json"
        headers=[("Cache-Control","private, no-store"),("Referrer-Policy","no-referrer"),
                 ("X-Frame-Options","DENY"),("X-Content-Type-Options","nosniff"),
                 ("Cross-Origin-Opener-Policy","same-origin"),("Cross-Origin-Resource-Policy","same-origin"),
                 ("Content-Security-Policy","default-src 'none'; script-src 'self'; style-src 'self'; "
                  "img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; form-action 'none'; base-uri 'none'")]
        try:
            path_info=env.get("PATH_INFO","")
            if env.get("HTTP_HOST")!=ORIGIN.split("://",1)[1] or not path_info.startswith(PREFIX):
                raise m.Problem(404,"not_found")
            route=path_info[len(PREFIX):]
            if env["REQUEST_METHOD"]=="GET" and route in STATIC:
                mime=STATIC[route]
                file=root/("helper" if route=="qr.js" else "console")/(route or "index.html")
                body=file.read_bytes()
            elif route=="api" and env["REQUEST_METHOD"]=="POST":
                if (env.get("HTTP_ORIGIN")!=ORIGIN or env.get("HTTP_X_MERCH_ADMIN")!="1" or
                        env.get("CONTENT_TYPE","").split(";")[0]!="application/json" or
                        env.get("HTTP_SEC_FETCH_SITE","same-origin")!="same-origin"):
                    raise m.Problem(403,"forbidden")
                size=int(env.get("CONTENT_LENGTH") or "0")
                if not 0<size<=8192:
                    raise m.Problem(413,"too_large")
                data=json.loads(env["wsgi.input"].read(size))
                if not isinstance(data,dict) or not isinstance(data.get("action"),str):
                    raise m.Problem(400,"invalid_field")
                action=data["action"]
                source=m.digest(env.get("HTTP_X_FORWARDED_FOR",env.get("REMOTE_ADDR","")).split(",")[-1].strip())
                cookie=SimpleCookie()
                cookie.load(env.get("HTTP_COOKIE",""))
                token=cookie[COOKIE].value if COOKIE in cookie else ""
                now=int(time.time())
                with closing(m.connect(auth_path)) as db,db:
                    db.execute("BEGIN IMMEDIATE")
                    answer,issue=auth(db,action,data,token,source,now)
                if issue is not None:
                    headers.append(("Set-Cookie",f"{COOKIE}={issue}; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age={LIFETIME if issue else 0}"))
                if answer is None:
                    answer=support.perform(path,"admin",action,data,now)
                body=m.encode(answer)
            else:
                raise m.Problem(404,"not_found")
        except m.Problem as e:
            status,body=e.status,m.encode(e.body)
        except (ValueError,TypeError,RecursionError,OverflowError):
            status,body=400,b'{"error":"invalid_field"}'
        except (sqlite3.Error,OSError):
            status,body=503,b'{"error":"unavailable"}'
        start(f"{status} {HTTPStatus(status).phrase}",headers+[("Content-Type",mime+"; charset=utf-8"),("Content-Length",str(len(body)))])
        return [body]
    return app


if __name__=="__main__":
    os.umask(0o077)
    if sys.argv[1:] not in (["enroll"],["reset"]):
        raise SystemExit("Use enroll or reset")
    try:
        ticket=enroll(AUTH,int(time.time()),sys.argv[1]=="reset")
    except m.Problem:
        raise SystemExit("Already configured")
    print(ORIGIN+PREFIX+"#"+ticket)
