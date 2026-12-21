"""Exercise the actual Android views and persistent queue in an offline CI emulator."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "ru.merchhub.app.debug"
serials = re.findall(r"^(emulator-\d+)\s+device$",subprocess.check_output(["adb","devices"],text=True),re.M)
assert len(serials)==1
adb = ["adb","-s",serials[0]]


def shell(*args):
    return subprocess.check_output(adb+["shell",*args])


def screen():
    time.sleep(0.6)
    shell("uiautomator","dump","/sdcard/offline.xml")
    return ET.fromstring(shell("cat","/sdcard/offline.xml"))


def find(page,label):
    return next((n for n in page.iter("node") if any(label.casefold() in n.get(k,"").casefold()
                 for k in ("text","content-desc"))),None)


def locate(label,scroll=True):
    page=screen()
    n=find(page,label)
    if n is None and scroll and any(x.get("scrollable")=="true" for x in page.iter("node")):
        w,h=map(int,re.findall(r'\d+',page.find("node").get("bounds"))[-2:])
        shell("input","swipe",str(w//2),str(3*h//4),str(w//2),str(h//3),"450")
        page=screen()
        n=find(page,label)
    assert n is not None, (label, [x.get("text") for x in page.iter("node") if x.get("text")])
    return n


def tap(label):
    x,y,x2,y2=map(int,re.findall(r'\d+',locate(label).get("bounds")))
    shell("input","tap",str((x+x2)//2),str((y+y2)//2))


def start():
    shell("am","start","-W","-n",PACKAGE+"/ru.merchhub.prototype.MainActivity")
    tap("Ещё")
    tap("Я помощник")
    locate("Тест без сети")


def shot(name):
    with open(name+".png","wb") as f:
        subprocess.run(adb+["exec-out","screencap","-p"],stdout=f,check=True)


shell("logcat","-c")
shell("svc","wifi","disable")
shell("svc","data","disable")
time.sleep(3)
out=shell("am","instrument","-w",PACKAGE+".test/ru.merchhub.prototype.OfflineFixture")
assert b"fixture-ready" in out,out
start()
for attempt in range(5):
    if find(screen(),"Скрыть предупреждение") is not None:
        break
shot("connection")
tap("Скрыть предупреждение")
tap("Значок")
tap("Чек ·")
tap("Записать продажу")
locate("К отправке · 1")
locate("Осталось 2")
tap("Чат")
tap("Продажа")
tap("Чат")
tap("Продажа")
assert find(screen(),"Скрыть предупреждение") is None
shot("dismissed")
print("Confirmed offline sale, alert dismissed, repeated chat navigation OK")
shell("am","force-stop",PACKAGE)
start()
locate("К отправке · 1")
assert find(screen(),"Скрыть предупреждение") is None
locate("Осталось 2")
tap("Значок")
tap("Чек ·")
tap("Записать продажу")
locate("К отправке · 2")
locate("Осталось 1")
assert find(screen(),"Скрыть предупреждение") is None
shot("restarted")
assert PACKAGE.encode() not in shell("logcat","-b","crash","-d")
print("After process death: first sale retained, second sale queued, one item left")
