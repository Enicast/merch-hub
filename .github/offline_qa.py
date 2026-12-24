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
    # A restarting activity can briefly have no accessibility root. Never read a previous dump.
    for _ in range(4):
        time.sleep(0.6)
        result=shell("uiautomator","dump","/sdcard/offline.xml")
        if b"offline.xml" in result:
            page=ET.fromstring(shell("cat","/sdcard/offline.xml"))
            # A cold CI image may show a launcher ANR over a healthy checkout.
            # Only handle Quickstep's system dialog, never an app failure.
            labels={n.get("text",""):n for n in page.iter("node") if n.get("package")=="android"}
            if "Quickstep isn't responding" in labels and "Wait" in labels:
                print("Waiting for the emulator launcher",flush=True)
                x,y,x2,y2=map(int,re.findall(r'\d+',labels["Wait"].get("bounds")))
                shell("input","tap",str((x+x2)//2),str((y+y2)//2))
                continue
            return page
    shot("form-missing-window")
    raise AssertionError("Android did not expose a window")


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
    if n is None:
        shot("form-lookup-failure")
    assert n is not None, (label, [x.get("text") for x in page.iter("node") if x.get("text")])
    return n


def tap(label):
    x,y,x2,y2=map(int,re.findall(r'\d+',locate(label).get("bounds")))
    shell("input","tap",str((x+x2)//2),str((y+y2)//2))


def tap_exact(label):
    nodes=[n for n in screen().iter("node") if label in (n.get("text"),n.get("content-desc"))]
    assert nodes,label
    x,y,x2,y2=map(int,re.findall(r'\d+',nodes[-1].get("bounds")))
    shell("input","tap",str((x+x2)//2),str((y+y2)//2))


def has_amount(page, value):
    assert any("".join(n.get("text","").split()) == value+"₽" for n in page.iter("node")),value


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
page=screen()
assert find(page,"Новая продажа") is not None
assert find(page,"Цена за штуку · Значок").get("clickable")=="false"
assert find(page,"Продавец · Помощник").get("clickable")=="false"
has_amount(page,"250")
shot("form-helper")
tap_exact("Количество · Значок · 1")
tap("Весь остаток")
tap("Готово")
page=screen()
has_amount(page,"650")
assert find(page,"Увеличить количество").get("enabled")=="false"
tap("Наличные")
tap("Получено 500 ₽")
assert locate("Записать продажу").get("enabled")=="true"
tap("Получено 1000 ₽")
page=screen()
assert "".join(find(page,"Сдача").get("text").split())=="Сдача350₽"
shot("form-helper-cash")
tap("Уменьшить количество")
has_amount(screen(),"400")
tap("Уменьшить количество")
assert find(screen(),"Карта") is None
tap("Перевод")
tap("Подтвердить перевод")
assert find(screen(),"QR для перевода") is None
tap("Деньги получены")
locate("К отправке · 1")
locate("Осталось 2")
tap("Чат")
tap("Продажа")
tap("Чат")
tap("Продажа")
assert find(screen(),"Скрыть предупреждение") is None
shot("dismissed")
print("Confirmed offline sale, alert dismissed, repeated chat navigation OK")
tap("Значок")
tap("Чек ·")
tap("Наличные")
tap("Отложить")
locate("Отложено · 1")
shell("am","force-stop",PACKAGE)
start()
locate("К отправке · 1")
assert find(screen(),"Скрыть предупреждение") is None
locate("Осталось 2")
tap("Отложено · 1")
tap("Значок × 1")
tap("Получено 500 ₽")
assert "".join(locate("Сдача").get("text").split())=="Сдача250₽"
tap("Записать продажу")
locate("К отправке · 2")
assert find(screen(),"Отложено ·") is None
locate("Осталось 1")
assert find(screen(),"Скрыть предупреждение") is None
shot("restarted")
tap("Стенд")
assert find(screen(),"Бета") is None
tap("Значок")
tap("Чек ·")
tap("Добавить товар")
tap("Стол")
tap("Бета")
tap("Все")
tap("Чек ·")
locate("Скидка по акции")
has_amount(screen(),"400")
shot("form-offer")
tap("Очистить чек")
tap("Назад")
tap("Убрать из чека · Бета")
has_amount(screen(),"250")
tap("Добавить товар")
tap("Бета")
tap("Чек ·")
tap("Наличные")
tap_exact("Получено 100 ₽")
tap("QR на остаток")
locate("QR для перевода")
locate("Перевод · 300")
locate("Наличные 100")
locate("Деньги получены")
shot("form-qr")
tap("Назад")
has_amount(screen(),"400")
tap("Показать QR")
tap("Деньги получены")
locate("К отправке · 3")
tap("Спросили +1")
locate("К отправке · 4")
tap("Смена")
locate("Готовность без сети")
shot("form-shift")
locate("Можно выдать")
print("Confirmed zones, bundle price, offline demand and sketch pickup status")
assert PACKAGE.encode() not in shell("logcat","-b","crash","-d")
print("After process death: first sale retained, second sale queued, one item left")


shell("am","force-stop",PACKAGE)
shell("am","start","-W","-n",PACKAGE+"/ru.merchhub.prototype.MainActivity")
tap("Добавить первый товар")
locate("Новый товар")
tap("Закрыть")
tap_exact("Каталог")
locate("Каталог пока пуст")
shot("form-empty-catalog")
shell("am","force-stop",PACKAGE)
out=shell("am","instrument","-w","-e","scenario","shop",PACKAGE+".test/ru.merchhub.prototype.OfflineFixture")
assert b"shop-ready" in out,out
shell("am","start","-W","-n",PACKAGE+"/ru.merchhub.prototype.MainActivity")
tap_exact("Маркеты")
tap("Открыть маркет Городской маркет")
tap("Изменить данные и статусы")
locate("Сохранить",False)
shot("form-market-light")
tap("Заявка до")
locate("Дедлайн заявки")
shot("form-calendar")
tap("Очистить дату")
tap("Напомнить")
locate("За 7 дней")
shot("form-notice")
tap("За 3 дня")
tap("Заявка подана")
tap("Сохранить")
tap("Изменить данные и статусы")
locate("За 3 дня")
assert locate("Заявка подана").get("checked")=="true"
locate("Выбрать")
tap("Заявка принята")
tap("Закрыть")
tap_exact("Ещё")
tap("Настройки")
tap("Тема")
tap("Тёмная")
locate("Тёмная")
tap("Оплата по QR")
assert locate("Оплата по QR").get("checked")=="false"
tap("Оплата по QR")
assert locate("Оплата по QR").get("checked")=="true"
locate("Телефон для переводов")
locate("Банк получения")
shot("form-qr-settings")
tap_exact("Телефон для переводов")
shell("input","text","900")
locate("(900",False)
shot("form-qr-typing")
shell("input","text","0"*7)
locate("+7",False)
locate("(900) 000-00-00",False)
shot("form-qr-phone")
shell("input","keyevent","KEYCODE_DEL")
locate("(900) 000-00-0",False)
tap("Закрыть")
tap("Назад")
tap_exact("Маркеты")
tap("Открыть маркет Городской маркет")
tap("Изменить данные и статусы")
assert locate("Заявка принята").get("checked")=="false"
shot("form-market-dark")
tap("Закрыть")
tap("Собрать мерч")
tap("В черновик")
tap("С 10:00")
locate("Начало маркета")
shot("form-clock")
tap("Готово")
locate("С 10:00")
tap("Назад")
tap_exact("Полки")
tap("Добавить полку")
locate("Новая полка")
shot("form-shelf")
tap("Закрыть")
tap_exact("Каталог")
tap("Добавить товар")
locate("Новый товар")
shot("form-product")
tap("В наличии")
locate("В производстве")
tap("Закончилось")
locate("Закончилось")
tap("Закрыть")
tap("Бета,")
locate("Создать копию")
shot("form-product-detail")
tap("Создать копию")
locate("Бета (копия)")
locate("Заменить фото")
shot("form-product-copy")
tap("Убрать фото")
tap("Закрыть")
tap("Создать копию")
locate("Заменить фото")
tap("Убрать фото")
tap("Сохранить")
locate("Бета (копия)")
has_amount(screen(),"299")
tap("Увеличить остаток")
locate("3 шт.")
shell("input","keyevent","KEYCODE_BACK")
tap("Бета,")
tap("Изменить товар")
locate("Заменить фото")
tap("Закрыть")
locate("2 шт.")
print("Confirmed product copy, separate photo, stock, price and navigation")
assert PACKAGE.encode() not in shell("logcat","-b","crash","-d")
print("Confirmed light/dark editor, dates, notice, status, save/cancel and shared forms")


# Author checkout on the same isolated emulator. No real shops, accounts or transactions.
shell("am","force-stop",PACKAGE)
out=shell("am","instrument","-w","-e","scenario","checkout",PACKAGE+".test/ru.merchhub.prototype.OfflineFixture")
assert b"checkout-ready" in out,out
shell("am","start","-W","-n",PACKAGE+"/ru.merchhub.prototype.MainActivity")
tap_exact("Маркеты")
tap("Открыть маркет Городской маркет")
tap("Открыть кассу маркета")
locate("Параметры маркета")
shot("form-market-live")
tap("Код маркета")
locate("Войти или создать аккаунт")
shot("form-market-invite")
tap("Закрыть")
tap("Параметры маркета")
tap("Сверить кассу")
locate("Сверка наличных")
locate("Ожидается")
shot("form-market-reconcile")
tap("Закрыть")
tap("Параметры маркета")
tap("Добавить товары")
tap("Увеличить количество · Гамма")
locate("Гамма · выбрано 1 шт.")
shot("form-market-add")
tap("Добавить на маркет")
locate("Остатки",False)
tap("Добавить в продажу · Альфа")
tap("Наличные")
tap_exact("Получено 50 ₽")
assert "Нехватает49₽" in "".join(locate("Не хватает").get("text").split())
assert find(screen(),"QR на остаток") is None
assert locate("Записать продажу").get("enabled")=="true"
shot("form-shortfall")
tap("Остаток переводом")
locate("Перевод · 49")
tap("Назад")
assert locate("Подтвердить перевод").get("enabled")=="true"
tap("Только наличные")
assert locate("Записать продажу").get("enabled")=="true"
tap_exact("Получено 100 ₽")
assert "".join(locate("Сдача").get("text").split())=="Сдача1₽"
assert locate("Записать продажу").get("enabled")=="true"
shot("form-small-bills")
tap("Перевод")
tap_exact("Количество · Альфа · 1")
locate("Весь остаток")
shot("form-quantity")
tap("Весь остаток")
tap("Готово")
page=screen()
has_amount(page,"2277")
assert find(page,"Увеличить количество").get("enabled")=="false"
shot("form-checkout")
tap("Уменьшить количество")
has_amount(screen(),"2178")
tap("Увеличить количество")
tap("Цена за штуку · Альфа")
locate("Цена из каталога")
tap("Закрыть")
tap("Наличные")
tap("Получено 2000 ₽")
assert locate("Записать продажу").get("enabled")=="true"
tap("Получено 5000 ₽")
page=screen()
assert "".join(find(page,"Сдача").get("text").split())=="Сдача2723₽"
assert find(page,"Получено 5000 ₽").get("selected")=="true"
assert find(page,"Записать продажу").get("enabled")=="true"
shot("form-cash")
tap("Перевод")
tap("Отложить")
locate("Отложено · 1")
shot("form-market-parked")
tap("Отложено · 1")
tap("Альфа × 23")
has_amount(screen(),"2277")
tap("Добавить товар")
tap("Добавить в продажу · Бета")
has_amount(screen(),"2576")
shot("form-multiple")
tap("Убрать из чека · Бета")
tap("Очистить чек")
tap("Назад")
has_amount(screen(),"2277")
tap("Перевод")
tap("Подтвердить перевод")
locate("Деньги получены")
tap("Назад")
assert find(screen(),"Карта") is None and find(screen(),"QR") is None
tap("Наличные")
tap("Записать продажу")
locate("Спросили +1")
locate("Добавить в продажу · Гамма")
assert PACKAGE.encode() not in shell("logcat","-b","crash","-d")
print("Confirmed owner checkout, stock bounds, change, parked cart, cancellation and sale")


# Real preview encoding and a shared register using only the disposable local fixture.
shell("am","force-stop",PACKAGE)
out=shell("am","instrument","-w","-e","scenario","owner",PACKAGE+".test/ru.merchhub.prototype.OfflineFixture")
assert b"owner-ready" in out,out
# The fixture starts the actual activity to exercise preview encoding and protected copying.
# Wait for the instrumentation process to exit before launching the app independently.
shell("am","force-stop",PACKAGE)
shell("am","start","-W","-n",PACKAGE+"/ru.merchhub.prototype.MainActivity")
for _ in range(5):
    if find(screen(),"Маркеты") is not None:
        break
else:
    shot("form-owner-start")
    raise AssertionError("Owner register did not start")
tap_exact("Маркеты")
tap("Открыть кассу маркета")
tap("Код маркета")
locate("Создать код")
shot("form-issue-code")
tap("Закрыть")
tap("Команда")
tap("Добавить товары")
tap("Увеличить количество · Дельта")
tap("Добавить на маркет")
tap("Продажа")
tap("Дельта")
tap("Чек ·")
has_amount(screen(),"799")
tap("Наличные")
tap_exact("Получено 500 ₽")
tap("Остаток переводом")
locate("Перевод · 299")
tap("Деньги получены")
locate("К отправке · 1 и товары")
assert PACKAGE.encode() not in shell("logcat","-b","crash","-d")
print("Confirmed code copy, photo upload shape and owner offline restock")
