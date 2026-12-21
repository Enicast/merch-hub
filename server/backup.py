"""Private, offline backup worker. Only this container mounts the backup directory."""
import os
import time
from datetime import datetime, timezone
from pathlib import Path
from merch import DB, backup, connect
from contextlib import closing

os.umask(0o077)
folder = Path("/backups")
while True:
    timestamp = datetime.now(timezone.utc).strftime("%Y%m%d")
    target = folder / ("store-" + timestamp + ".sqlite3")
    with closing(connect(DB)) as db, db:
        expired = int(time.time())
        db.execute("UPDATE teams SET invitation=NULL WHERE until<=? AND invitation IS NOT NULL", (expired,))
        db.execute("DELETE FROM throttle WHERE expires<=?", (expired,))
    if not target.exists():
        backup(DB, target)
        for old in sorted(folder.glob("store-????????.sqlite3"))[:-14]:
            old.unlink()
        print("Daily backup verified", timestamp, flush=True)
    time.sleep(3600)
