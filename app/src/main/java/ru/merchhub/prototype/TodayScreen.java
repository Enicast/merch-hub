package ru.merchhub.prototype;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;

final class TodayScreen extends StoreUi {
    static final String[] MODES = {"В дни маркетов","Всегда","Не показывать"};
    private final SharedPreferences preferences;

    TodayScreen(MainActivity activity) {
        super(activity);
        preferences = a.getSharedPreferences("appearance",0);
    }

    int mode() { return Math.max(0,Math.min(2,preferences.getInt("chart",0))); }

    void chooseChart(String page) {
        new MerchDialog.Builder(a).setTitle("График на главной")
                .setSingleChoiceItems(MODES,mode(),(dialog,index) -> {
                    preferences.edit().putInt("chart",index).apply();
                    dialog.dismiss();
                    a.showPage(page);
                }).setNegativeButton("Отмена",null).show();
    }

    void rename(String page) {
        EditText name = inputBox();
        name.setSingleLine(true);
        name.setText(a.shopName());
        name.selectAll();
        LinearLayout form = column();
        pad(form,22,12);
        form.addView(name);
        new MerchDialog.Builder(a).setTitle("Название").setView(form)
                .setPositiveButton("Сохранить",(d,i) -> {
                    String value = name.getText().toString().trim();
                    if (value.isEmpty()) {toast("Название осталось прежним");return;}
                    a.nameShop(value);
                    a.showPage(page);
                }).setNegativeButton("Отмена",null).show();
    }

    View home() {
        LinearLayout page = page();
        page.addView(tabHeading("Сегодня",null));
        gap(page,3);
        String date = new SimpleDateFormat("EEEE, d MMMM",new Locale("ru")).format(new Date());
        page.addView(text(Character.toUpperCase(date.charAt(0))+date.substring(1),15,MUTED,false));
        String today = a.dateAfter(0);
        SaleBook.Summary summary = SaleBook.summary(a.items("receipts"),a.items("markets"),today);
        if (mode()==1 || (mode()==0 && summary.market)) revenue(page,summary);
        gap(page,16);
        JSONArray sessions=a.visible("markets");
        if (a.readable() && !a.sales().hasItems() && sessions.length()==0
                && a.visible("products").length()==0 && a.visible("shelves").length()==0
                && a.items("receipts").length()==0 && a.visible("orders").length()==0) {
            LinearLayout welcome=group();
            pad(welcome,18,18);
            welcome.addView(text("С чего начнём?",22,INK,true));
            gap(welcome,6);
            welcome.addView(text("Добавьте первый товар или подключите магазин с другого устройства.",15,MUTED,false));
            gap(welcome,16);
            welcome.addView(button("Добавить первый товар",true,
                    () -> a.productDialog(null,() -> a.selectTab("products"))));
            gap(welcome,8);
            welcome.addView(button(new CloudSession(a).present() ? "Устройства и копии" : "Войти в аккаунт",
                    false,() -> a.showPage("cloud")));
            page.addView(welcome);
            return scroll(page);
        }
        boolean trading=false;
        for (int i=0;i<sessions.length();i++) {
            JSONObject m=sessions.optJSONObject(i);
            if (!MarketMode.managed(m) || m.optBoolean("salesDone") || !SaleBook.marketDay(m,today)) continue;
            trading|=MarketStock.live(m);
            LinearLayout panel=group();
            pad(panel,14,12);
            panel.addView(text(m.optString("name"),19,INK,true));
            a.market.shortcut(panel,m);
            page.addView(panel);
            gap(page,12);
        }
        LinearLayout actions = row();
        actions.addView(button(a.sales().hasItems() ? "Открыть чек" : trading ? "Вне маркета" : "＋ Продажа",!trading,
                () -> a.sales().start(null)),weight());
        gap(actions,10);
        LinearLayout supply = row();
        supply.setMinimumHeight(dp(50));
        supply.setGravity(Gravity.CENTER);
        supply.setBackground(a.shape(TINT,0,16));
        supply.addView(glyph("box",BLUE),size(22,22));
        gap(supply,7);
        supply.addView(text("Поставка",16,BLUE,true));
        tap(supply,() -> ShelvesScreen.choose(a));
        actions.addView(supply,weight());
        page.addView(actions);

        ArrayList<Task> tasks = tasks(today);
        section(page,"Ближайшие дела",tasks.size()>3 ? "Все · "+tasks.size() : "",
                tasks.size()>3 ? () -> allTasks(tasks) : null);
        LinearLayout group = group();
        if (tasks.isEmpty()) entry(group,"calendar",OK,"Всё сделано","Нет открытых задач",null);
        for (int i=0;i<Math.min(3,tasks.size());i++) tasks.get(i).add(group);
        page.addView(group);
        lowStock(page);
        section(page,"Ближайшие маркеты","Все",() -> a.selectTab("markets"));
        ArrayList<JSONObject> upcoming = new ArrayList<>();
        JSONArray markets = a.visible("markets");
        for (int i=0;i<markets.length();i++) {
            JSONObject m = markets.optJSONObject(i);
            if (m!=null && m.optString("date").compareTo(today)>=0) upcoming.add(m);
        }
        upcoming.sort(Comparator.comparing(m -> m.optString("date")));
        LinearLayout events = group();
        for (int i=0;i<Math.min(3,upcoming.size());i++) {
            JSONObject m = upcoming.get(i);
            entry(events,"markets",BLUE,m.optString("name"),a.day(m.optString("date"))
                    +"  "+m.optString("city"),() -> a.openMarket(m));
        }
        if (upcoming.isEmpty()) entry(events,"markets",BLUE,"Добавить маркет","Список пока пуст",() -> MarketsScreen.add(a));
        page.addView(events);
        return scroll(page);
    }

    private void revenue(LinearLayout page, SaleBook.Summary summary) {
        gap(page,12);
        LinearLayout panel = group();
        pad(panel,14,9);
        LinearLayout top = row();
        top.addView(text("Выручка за день",15,MUTED,true),weight());
        top.addView(circle("more","График на главной",false,() -> chooseChart("home")));
        panel.addView(top);
        LinearLayout values = row();
        LinearLayout numbers = column();
        numbers.addView(text(a.money(summary.revenue),25,INK,true));
        gap(numbers,3);
        numbers.addView(text("Чеков за сегодня · "+summary.receipts,14,MUTED,false));
        values.addView(numbers,weight());
        values.addView(new RevenueChart(a,summary),size(102,61));
        tap(values,() -> a.sales().todayHistory());
        panel.addView(values);
        gap(panel,6);
        page.addView(panel);
    }

    private void lowStock(LinearLayout page) {
        JSONArray items = a.visible("products");
        ArrayList<JSONObject> low = new ArrayList<>();
        for (int i=0;i<items.length();i++) {
            JSONObject item = items.optJSONObject(i);
            if (item!=null && a.low(item)) low.add(item);
        }
        low.sort(Comparator.comparingInt(a::free));
        if (low.isEmpty()) {
            if (items.length()==0) {
                gap(page,16);
                page.addView(button("Добавить первый товар",false,
                        () -> a.productDialog(null,() -> a.selectTab("products"))));
            }
            return;
        }
        section(page,"Заканчиваются","Все · "+low.size(),a::lowStock);
        HorizontalScrollView strip = new HorizontalScrollView(a);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout tiles = row();
        tiles.setGravity(Gravity.TOP);
        int width = Math.max(92,Math.min(134,(a.getResources().getConfiguration().screenWidthDp-52)/3));
        for (int i=0;i<Math.min(8,low.size());i++) {
            JSONObject item = low.get(i);
            if (i>0) gap(tiles,10);
            LinearLayout tile = column();
            tile.addView(a.photo(item,width),size(width,width));
            gap(tile,5);
            tile.addView(limit(text(item.optString("name"),15,INK,true),1));
            tile.addView(text(a.free(item)+" свободно",14,ORANGE,true));
            tap(tile,() -> a.product(item));
            tiles.addView(tile,size(width,FIT));
        }
        strip.addView(tiles);
        page.addView(strip);
    }

    private final class Task {
        final String icon,title,hint,due;
        final int color;
        final Runnable action;
        Task(String icon,int color,String title,String hint,String due,Runnable action) {
            this.icon=icon;this.color=color;this.title=title;this.hint=hint;this.due=due;this.action=action;
        }
        void add(LinearLayout group) {
            entry(group,icon,color,title,hint+(due.isEmpty()?"":" · "+a.day(due)),action);
        }
    }

    private ArrayList<Task> tasks(String now) {
        ArrayList<Task> tasks = new ArrayList<>();
        JSONArray markets = a.visible("markets");
        for (int i=0;i<markets.length();i++) {
            JSONObject m = markets.optJSONObject(i);
            if (m==null) continue;
            String name = m.optString("name"), due = m.optString("deadline");
            if (!m.optBoolean("submitted") && !m.optBoolean("accepted") && !due.isEmpty()
                    && due.compareTo(now)>=0)
                tasks.add(new Task("calendar",0xffde4452,"Подать заявку",name,due,() -> a.openMarket(m)));
            if (m.optBoolean("accepted") && !m.optBoolean("paid") && m.optString("date").compareTo(now)>=0)
                tasks.add(new Task("pay",ORANGE,"Оплатить стол",name
                        +(m.isNull("tableCost") ? "" : " · "+a.money(m.optDouble("tableCost",0))),
                        "",() -> a.openMarket(m)));
            JSONArray notes = m.optJSONArray("notes");
            if (notes==null) continue;
            for (int j=0;j<notes.length();j++) {
                JSONObject note = notes.optJSONObject(j);
                if (note==null || note.optBoolean("done")) continue;
                tasks.add(new Task("calendar",BLUE,note.optString("text"),name,"",() ->
                        new MerchDialog.Builder(a).setTitle(note.optString("text"))
                            .setPositiveButton("Выполнено",(d,b) -> {
                                try {note.put("done",true);a.persist();a.showPage("home");}
                                catch (JSONException ex) {toast("Не удалось сохранить пометку");}
                            }).setNeutralButton("К маркету",(d,b) -> a.openMarket(m))
                            .setNegativeButton("Отмена",null).show()));
            }
        }
        JSONArray shelves = a.visible("shelves");
        for (int i=0;i<shelves.length();i++) {
            JSONObject sh = shelves.optJSONObject(i);
            if (sh==null) continue;
            JSONArray payments = sh.optJSONArray("payments");
            if (payments==null) continue;
            for (int j=0;j<payments.length();j++) {
                JSONObject p = payments.optJSONObject(j);
                if (p==null || Archive.hidden(p) || p.optBoolean("paid")) continue;
                tasks.add(new Task("pay",0xffdb6409,"Оплатить полку",sh.optString("name")
                        +" · "+a.money(p.optDouble("amount",0)),p.optString("date"),() -> a.shelf(sh)));
            }
        }
        JSONArray orders = a.visible("orders");
        for (int i=0;i<orders.length();i++) {
            JSONObject o = orders.optJSONObject(i);
            if (o!=null && !"Завершён".equals(o.optString("status")))
                tasks.add(new Task("box",0xff8151d0,o.optString("name"),o.optString("status"),
                        o.optString("deadline"),() -> a.showPage("production")));
        }
        tasks.sort(Comparator.comparing(t -> t.due.isEmpty()?"9999":t.due));
        return tasks;
    }

    private void allTasks(ArrayList<Task> tasks) {
        LinearLayout content = page();
        android.app.Dialog dialog = sheet(content);
        content.addView(heading("Все дела",null,link("Готово",dialog::dismiss)));
        LinearLayout list = group();
        for (Task task:tasks) entry(list,task.icon,task.color,task.title,task.hint+
                (task.due.isEmpty()?"":" · "+a.day(task.due)),() -> { dialog.dismiss();task.action.run(); });
        content.addView(scroll(list),new LinearLayout.LayoutParams(FULL,FIT,1));
        dialog.show();
    }

    View more() {
        LinearLayout page = page();
        page.addView(tabHeading("Ещё",null));
        gap(page,12);
        page.addView(new AccountScreen(a).menuItem());
        gap(page,16);
        LinearLayout features = group();
        entry(features,"team",BLUE,"Я помощник","Продажи и чат на маркете",() -> a.showPage("helper"));
        entry(features,"box",0xff8151d0,"Производство","Типографии, коллективные заказы, тиражи",
                () -> a.showPage("production"));
        entry(features,"history",BLUE,"История продаж","Все записанные чеки",() -> a.sales().history(null));
        entry(features,"products",OK,"Теги каталога","Создать, изменить или удалить",() -> a.manageTags(() -> {}));
        entry(features,"box",MUTED,"Архив","Восстановить или удалить записи",() -> a.showPage("archive"));
        page.addView(features);
        gap(page,14);
        LinearLayout settings=group();
        entry(settings,"production",BLUE,"Настройки","Оформление, название и обновления",() -> a.showPage("settings"));
        page.addView(settings);
        return scroll(page);
    }

    static final class RevenueChart extends View {
        private final SaleBook.Summary summary;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path line = new Path(), fill = new Path();
        private LinearGradient fade;
        RevenueChart(MainActivity a,SaleBook.Summary summary) {
            super(a);
            this.summary = summary;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
            if (h<=0) return;
            fade = new LinearGradient(0,0,0,h,(BLUE & 0x00ffffff) | 0x51000000,BLUE & 0x00ffffff,Shader.TileMode.CLAMP);
            line.reset();
            float y=h-8;
            line.moveTo(6,y);
            float lastX=6;
            for (int i=1;i<=summary.receipts;i++) {
                float portion=(float)i/summary.receipts;
                if (summary.end>summary.start && summary.paidAt.size()==summary.receipts)
                    portion=(float)(summary.paidAt.get(i-1)-summary.start)/(summary.end-summary.start);
                float x=Math.max(lastX,6+(w-14f)*Math.min(1,portion));
                lastX=x;
                line.lineTo(x,y);
                y=(float)(h-8-(h-16)*(summary.points.get(i)-summary.points.get(0))/
                        Math.max(.01,summary.revenue-summary.points.get(0)));
                line.lineTo(x,y);
            }
            line.lineTo(w-6,y);
            fill.set(line);
            fill.lineTo(w-6,h);
            fill.lineTo(6,h);
            fill.close();
        }
        @Override protected void onDraw(Canvas c) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setColor(LINE);
            stroke.setStrokeWidth(1);
            for (int i=0;i<=3;i++) {
                float y=8+(getHeight()-16)*i/3f;
                c.drawLine(6,y,getWidth()-6,y,stroke);
            }
            stroke.setStyle(Paint.Style.FILL);
            stroke.setShader(fade);
            c.drawPath(fill,stroke);
            stroke.setShader(null);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2*getResources().getDisplayMetrics().density);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setColor(BLUE);
            c.drawPath(line,stroke);
        }
    }
}
