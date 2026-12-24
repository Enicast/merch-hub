"""Operations available only on the separate support listener."""
import base64
import json
import secrets
from contextlib import closing

import merch as m
import shop_sync
import team

ACTIONS = {"ban", "unban", "rescue", "cancel", "revoke"}
RESCUE_TTL = 600


def page(data):
    n = data.get("page", 0)
    if type(n) is not int or not 0 <= n < 1000000:
        raise m.Problem(400, "invalid_field")
    return n


def audit(db, actor, action, account, now, reason=""):
    db.execute("INSERT INTO support_log(created,actor,action,account,reason) VALUES(?,?,?,?,?)",
               (now, actor, action, account, reason))


def list_users(db, data, now):
    query = data.get("query", "")
    if not isinstance(query, str) or len(query) > 80:
        raise m.Problem(400, "invalid_field")
    key = query.strip().casefold()
    db.create_function("fold", 1, str.casefold)
    filters = {"all":"1", "active":"b.account IS NULL", "blocked":"b.account IS NOT NULL"}
    where = filters.get(data.get("filter","all"))
    if not where:
        raise m.Problem(400, "invalid_field")
    sql = """ FROM accounts a LEFT JOIN suspensions b ON a.id=b.account
        WHERE (instr(a.login,?) OR instr(a.id,?) OR EXISTS(
        SELECT 1 FROM members m JOIN shops s ON m.shop=s.id
        WHERE m.account=a.id AND instr(fold(s.name),?))) AND """+where
    args = (key,key,key)
    count = db.execute("SELECT COUNT(*)"+sql,args).fetchone()[0]
    users = m.rows(db, """SELECT a.id,a.login,a.created,b.created AS blocked,
              (SELECT max(seen) FROM devices d WHERE d.account=a.id) AS seen,
              (SELECT count(*) FROM devices d WHERE d.account=a.id AND expires>?) AS devices,
              (SELECT group_concat(s.name,', ') FROM shops s JOIN members m ON m.shop=s.id WHERE m.account=a.id) AS shops
              """+sql+" ORDER BY a.created DESC,a.id LIMIT 40 OFFSET ?",now,*args,page(data)*40)
    totals = db.execute("""SELECT count(*) AS users,(SELECT count(*) FROM suspensions) AS blocked,
                  (SELECT count(*) FROM shops) AS shops,(SELECT count(*) FROM teams WHERE ended=0) AS live
                  FROM accounts""").fetchone()
    return {"users":users,"count":count,"totals":dict(totals)}


def lookup(db, sql, *args):
    row = db.execute(sql,args).fetchone()
    if row is None:
        raise m.Problem(404,"not_found")
    return row


def profile(db, user, now):
    account = user["id"]
    return {"user":dict(user),
            "devices":m.rows(db,"SELECT id,name,seen,expires FROM devices WHERE account=? ORDER BY seen DESC",account),
            "shops":m.rows(db,"""SELECT s.id,s.name,h.revision,
                        (SELECT count(*) FROM snapshots b WHERE b.shop=s.id) AS copies
                        FROM shops s JOIN members j ON s.id=j.shop LEFT JOIN shop_heads h ON h.shop=s.id
                        WHERE j.account=? ORDER BY s.name""",account),
            "teams":m.rows(db,"SELECT id,name,ended,seq FROM teams WHERE owner=? ORDER BY rowid DESC",account),
            "recovery":bool(db.execute("SELECT 1 FROM recovery WHERE account=?",(account,)).fetchone()),
            "rescue":db.execute("SELECT max(expires) FROM rescue WHERE account=? AND expires>?",(account,now)).fetchone()[0],
            "log":m.rows(db,"""SELECT created,actor,action,reason FROM support_log
                     WHERE account=? ORDER BY id DESC LIMIT 100""",account)}


def shop_data(db, user, action, data):
    shop = m.text(data.get("shop"))
    lookup(db,"SELECT 1 FROM members WHERE account=? AND shop=?",user,shop)
    if action=="snapshot":
        n=data.get("revision")
        if type(n) is not int or not 0<n<2**53:
            raise m.Problem(400,"invalid_field")
        snap=lookup(db,"SELECT payload FROM snapshots WHERE shop=? AND revision=?",shop,n)
        return {"snapshot":json.loads(snap[0])}
    if action=="photo":
        key=m.text(data.get("key"))
        blob=lookup(db,"SELECT jpeg FROM shop_photos WHERE shop=? AND digest=?",shop,key)[0]
        return {"jpeg":base64.b64encode(blob).decode("ascii")}
    head=db.execute("SELECT revision,state FROM shop_heads WHERE shop=?",(shop,)).fetchone()
    return {"state":shop_sync.unpack(head["state"]) if head else None,
            "revision":head["revision"] if head else 0,
            "members":m.rows(db,"SELECT a.login FROM accounts a JOIN members m ON a.id=m.account WHERE m.shop=?",shop),
            "photos":m.rows(db,"SELECT digest,length(jpeg) AS bytes FROM shop_photos WHERE shop=?",shop),
            "replicas":m.rows(db,"""SELECT a.login,r.replica,r.seq,r.seen FROM shop_replicas r
                       JOIN accounts a ON a.id=r.account WHERE r.shop=?""",shop),
            "copies":m.rows(db,"""SELECT b.revision,b.created,a.login,length(b.payload) AS bytes
                     FROM snapshots b JOIN accounts a ON a.id=b.actor WHERE b.shop=? ORDER BY b.revision DESC""",shop)}


def team_data(db,user,data):
    room=m.text(data.get("room"))
    t=lookup(db,"SELECT name,ended,seq,items FROM teams WHERE id=? AND owner=?",room,user)
    if data.get("action")=="teamPhoto":
        photos=lookup(db,"SELECT photos FROM booth WHERE room=?",room)
        key=m.text(data.get("key"))
        jpeg=json.loads(photos[0]).get(key)
        if not jpeg:
            raise m.Problem(404,"not_found")
        return {"jpeg":jpeg}
    plan=db.execute("SELECT deals,board FROM booth WHERE room=?",(room,)).fetchone()
    recipient=db.execute("SELECT value FROM recipients WHERE room=?",(room,)).fetchone()
    start=page(data)*100
    return {"id":room,"name":t["name"],"seq":t["seq"],"ended":t["ended"],"items":list(json.loads(t["items"]).values()),
            "deals":json.loads(plan[0]) if plan else [],"board":json.loads(plan[1]) if plan else [],
            "recipient":json.loads(recipient[0]) if recipient else None,
            "helpers":m.rows(db,"""SELECT h.id,h.name,r.stamp,r.seen,r.images,r.deals,r.pending FROM helpers h
                       LEFT JOIN readiness r ON h.id=r.helper WHERE h.room=?""",room),
            "messages":m.rows(db,"""SELECT id,sender,label,body,created FROM messages WHERE room=?
                        ORDER BY id DESC LIMIT 100 OFFSET ?""",room,start),
            "tickets":[json.loads(r[0]) for r in db.execute(
                       "SELECT receipt FROM tickets WHERE room=? ORDER BY seq DESC LIMIT 100 OFFSET ?",(room,start))]}


def change(db, user, action, data, actor, now):
    account=user["id"]
    if data.get("confirm")!=user["login"]:
        raise m.Problem(400,"confirm_login")
    reason=m.text(data.get("reason"),240)
    blocked=user["blocked"] is not None
    if blocked!=(action=="unban") and action in ("ban","unban"):
        raise m.Problem(409,"state_changed")
    if action=="rescue" and (blocked or data.get("verified") is not True):
        raise m.Problem(403,"verify_owner")
    result={"ok":True}
    if action=="ban":
        db.execute("INSERT INTO suspensions VALUES(?,?,?)",(account,now,reason))
        # The device can still check its status, but all account APIs reject it.
        db.execute("DELETE FROM codes WHERE account=?",(account,))
        db.execute("DELETE FROM rescue WHERE account=?",(account,))
        team.disconnect_all(db,account)
    elif action=="unban":
        db.execute("DELETE FROM suspensions WHERE account=?",(account,))
    elif action=="revoke":
        m.revoke_all(db,account)
    elif action=="rescue":
        m.limit(db,"rescue:"+account,5,3600,now)
        code="".join(secrets.choice("23456789ABCDEFGHJKLMNPQRSTUVWXYZ") for _ in range(20))
        expires=now+RESCUE_TTL
        db.execute("INSERT OR REPLACE INTO rescue VALUES(?,?,?)",(account,m.recovery_digest(account,code),expires))
        result={"code":code,"expires":expires}
    elif action=="cancel":
        db.execute("DELETE FROM rescue WHERE account=?",(account,))
    audit(db,actor,action,account,now,reason)
    return result


def perform(path, actor, action, data, now):
    with closing(m.connect(path)) as db,db:
        db.execute("BEGIN IMMEDIATE")
        if action=="users":
            return list_users(db,data,now)
        if action=="history":
            return {"log":m.rows(db,"""SELECT l.created,l.actor,l.action,l.reason,a.login FROM support_log l
                    LEFT JOIN accounts a ON a.id=l.account ORDER BY l.id DESC LIMIT 100 OFFSET ?""",page(data)*100)}
        user=lookup(db,"""SELECT a.id,a.login,a.created,b.created AS blocked,b.reason FROM accounts a
                    LEFT JOIN suspensions b ON a.id=b.account WHERE a.id=?""",m.text(data.get("id")))
        account=user["id"]
        if action in ACTIONS:
            return change(db,user,action,data,actor,now)
        if action=="profile":
            result=profile(db,user,now)
        elif action in {"shop","snapshot","photo"}:
            result=shop_data(db,account,action,data)
        elif action in {"team","teamPhoto"}:
            result=team_data(db,account,data)
        else:
            raise m.Problem(404,"not_found")
        audit(db,actor,action,account,now)
        return result
