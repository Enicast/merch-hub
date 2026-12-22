package ru.merchhub.prototype;

import android.app.Dialog;
import android.widget.NumberPicker;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;

/** Market-specific navigation. Ordinary sales and each market have independent open checks. */
final class MarketMode extends StoreUi {
    private String id="", screen="pack";
    private final Bundle sessions;
    private SaleScreen sale;
    private CatalogScreen grid;
    private Button review;
    private boolean byProduct;
    boolean byMoney;

    MarketMode(MainActivity a,Bundle state) {
        super(a);
        Bundle restored=state==null ? null : state.getBundle("sessions");
        sessions=restored==null ? new Bundle() : restored;
        if (state!=null) {
            screen=state.getString("marketScreen","pack");
            byProduct=state.getBoolean("byProduct");
            byMoney=state.getBoolean("byMoney");
            select(state.getString("sessionId",""));
        }
    }

    private void remember() {
        if (sale==null || id.isEmpty()) return;
        Bundle bundle=new Bundle();
        sale.save(bundle);
        grid.save(bundle);
        sessions.putBundle(id,bundle);
    }

    boolean openCarts() {
        remember();
        for(String key:sessions.keySet()) {
            Bundle b=sessions.getBundle(key);
            if(b!=null && (b.getBoolean("replacing") || !"[]".equals(b.getString("cart","[]"))))return true;
        }
        return false;
    }

    void save(Bundle state) {
        remember();
        state.putString("sessionId",id);
        state.putString("marketScreen",screen);
        state.putBoolean("byProduct",byProduct);
        state.putBoolean("byMoney",byMoney);
        state.putBundle("sessions",sessions);
    }

    private void select(String key) {
        if (id.equals(key) && sale!=null) return;
        remember();
        id=key;
        Bundle state=sessions.getBundle(id);
        sale=new SaleScreen(a,state,id);
        grid=new CatalogScreen(a,state);
    }

    JSONObject current() { return SaleBook.find(a.items("markets"),id); }

    static boolean managed(JSONObject m) {
        return m!=null && (m.has("marketState") || (!m.optBoolean("salesDone") && m.optInt("receiptCount")==0));
    }

    void shortcut(LinearLayout panel,JSONObject m) {
        if (!managed(m)) return;
        JSONArray lines=MarketStock.goods(m);
        boolean closed=m.has("finalReport");
        gap(panel,10);
        if (lines.length()>0) {
            LinearLayout strip=row();
            long count=0,sold=0;
            for (int i=0;i<lines.length();i++) {
                JSONObject line=lines.optJSONObject(i);
                count+=line.optInt("quantity");
                sold+=line.optInt("sold");
                if (i<4) {
                    int side=Math.max(42,Math.min(76,(a.getResources().getConfiguration().screenWidthDp-100)/4));
                    if (i>0) gap(strip,5);
                    strip.addView(a.photo(line,side),size(side,side));
                }
            }
            String status=closed ? "Завершён" : MarketStock.live(m) ? "Идёт маркет"
                    : MarketStock.held(m) ? "В резерве" : "Черновик";
            panel.addView(strip);
            gap(panel,9);
            String units=closed || MarketStock.live(m) ? sold+" шт. · "+a.money(m.optDouble("revenue",0))
                    : lines.length()+" поз. · "+count+" шт.";
            panel.addView(text(status+"  ·  "+units,14,MarketStock.held(m) ? OK : MUTED,true));
            gap(panel,10);
        }
        String action=closed ? "Итоговый отчёт" : MarketStock.live(m) ? "Открыть кассу маркета"
                : MarketStock.held(m) ? "Продолжить сборку" : "Собрать мерч";
        panel.addView(button(action,!closed,() -> enter(m)),size(FULL,FIT));
        if (MarketStock.live(m) && (!m.has("syncOwner")||m.has("teamId"))) {
            gap(panel,8);
            panel.addView(teamButton("Код маркета",() -> invite(m)),size(FULL,FIT));
        }
    }

    void enter(JSONObject m) {
        if (m.has("syncOwner") && !m.has("teamId") && MarketStock.live(m)) {
            toast("Общая смена открыта на другом устройстве. Войдите помощником по коду маркета");return;
        }
        if (!managed(m)) {a.openMarket(m);return;}
        if (MarketStock.goods(m).length()==0) {
            new CatalogScreen(a,null).prepare(m);
            return;
        }
        open(m.optString("id"),m.has("finalReport") ? "report" : MarketStock.live(m) ? "sell" : "pack");
    }

    void open(String key,String page) {
        select(key);
        byProduct=false;
        byMoney=false;
        go(page);
    }

    void go(String page) {
        screen=page;
        a.showPage("session");
    }

    void back() {
        switch (screen) {
            case "costs": go("count");break;
            case "count": go("stock");break;
            case "receipts": case "cash": case "stock": go("sell");break;
            case "ranking": case "archive": go("report");break;
            default: a.openMarket(current());
        }
    }

    void refreshCart() {
        if (review!=null) {
            review.setText(sale.hasItems() ? "Открыть чек" : "＋ Новая продажа");
            review.setVisibility(sale.hasItems() || "receipts".equals(screen) ? View.VISIBLE : View.GONE);
        }
    }

    View create() {
        JSONObject m=current();
        review=null;
        if (m.has("syncOwner") && !m.has("teamId") && MarketStock.live(m)) {
            LinearLayout panel=page();
            panel.addView(heading(m.optString("name"),()->a.showPage("markets"),null));
            panel.addView(text("Общая смена открыта на другом устройстве. Для работы в кассе используйте код помощника.",16,INK,false));
            panel.addView(button("Войти помощником",true,()->a.showPage("helper")));
            return scroll(panel);
        }
        if (m.has("finalReport") && !"ranking".equals(screen) && !"archive".equals(screen)) screen="report";
        if (m.has("teamId") && MarketStock.live(m)) {
            screen="sell";
            a.shared=new TeamScreen(a,m.optString("teamId"),id);
            return a.shared.create();
        }
        if ("pack".equals(screen)) return packing(m);
        try {
            if ("count".equals(screen) || "costs".equals(screen))
                return new MarketClosing(a,m).create(screen);
            boolean closed=m.has("finalReport");
            MarketReport report=MarketReport.read(m,a.items("receipts"),
                    closed ? m.getLong("tableKop") : 0,closed ? m.optJSONArray("expenses") : null);
            if ("report".equals(screen) || "ranking".equals(screen))
                return new MarketClosing(a,m).report(report,"ranking".equals(screen));
            if ("archive".equals(screen)) {
                LinearLayout page=page();
                page.addView(heading("Чеки маркета",this::back,null));
                checks(page,report);
                return scroll(page);
            }
            return trading(m,report);
        } catch (JSONException | IllegalArgumentException | ArithmeticException problem) {
            LinearLayout page=page();
            page.addView(heading("Маркет",() -> a.openMarket(m),null));
            page.addView(text("Проверьте чеки и суммы расходов. Данные не изменены.",16,ORANGE,false));
            return page;
        }
    }

    static String clock(int minutes) {
        return String.format(Locale.ROOT,"%02d:%02d",minutes/60,minutes%60);
    }

    private NumberPicker wheel(String title,int max,int value) {
        NumberPicker picker=new NumberPicker(a);
        picker.setMinValue(0);
        picker.setMaxValue(max);
        picker.setFormatter(n -> String.format(Locale.ROOT,"%02d",n));
        picker.setWrapSelectorWheel(true);
        picker.setValue(value);
        picker.setContentDescription(title);
        if (android.os.Build.VERSION.SDK_INT>=29) {
            picker.setTextColor(INK);
            picker.setSelectionDividerHeight(dp(1));
        }
        return picker;
    }

    private void time(JSONObject m,String key,int minutes) {
        NumberPicker hours=wheel("Часы",23,minutes/60), mins=wheel("Минуты",59,minutes%60);
        LinearLayout form=column(), clock=row();
        pad(form,16,0);
        clock.setGravity(android.view.Gravity.CENTER);
        clock.setBackground(a.shape(CARD,0,20));
        clock.addView(hours,size(94,FIT));
        clock.addView(text(":",24,BLUE,true));
        clock.addView(mins,size(94,FIT));
        form.addView(clock);
        boolean start="opens".equals(key);
        new MerchDialog.Builder(a).setTitle(start ? "Начало маркета" : "Конец маркета")
                .setView(form).setPositiveButton("Готово",(d,w) -> {
            hours.clearFocus();
            mins.clearFocus();
            int value=hours.getValue()*60+mins.getValue();
            if (a.editMarket(id,(data,market) -> {
                market.put(key,value);
                if (MarketStock.live(market)) market.put("endsAt",MarketStock.endTime(
                        market.getLong("startedAt"),market.optInt("opens",600),market.optInt("closes",1140)));
            })) go(MarketStock.live(m) ? "sell" : "pack");
        }).show();
    }

    private LinearLayout packing(JSONObject m) {
        LinearLayout root=column(), page=page();
        root.addView(scroll(page),new LinearLayout.LayoutParams(FULL,0,1));
        boolean held=MarketStock.held(m);
        Runnable edit=() -> new CatalogScreen(a,null).prepare(m);
        page.addView(heading(held ? "Сборка" : "Список товаров",this::back,null));
        gap(page,14);
        page.addView(text(m.optString("name"),22,INK,true));
        page.addView(text(a.day(m.optString("date"))+"  "+m.optString("city"),14,MUTED,false));
        gap(page,12);
        LinearLayout times=row();
        int opens=m.optInt("opens",600), closes=m.optInt("closes",1140);
        times.addView(button("С "+clock(opens),false,() -> time(m,"opens",opens)),weight());
        gap(times,10);
        times.addView(button("До "+clock(closes),false,() -> time(m,"closes",closes)),weight());
        page.addView(times);
        if (closes<opens) page.addView(text("Завершение на следующий день",14,MUTED,false));
        JSONArray goods=MarketStock.goods(m);
        Map<String,Integer> amounts=new LinkedHashMap<>();
        long total=0;
        long packed=0;
        for (int i=0;i<goods.length();i++) {
            JSONObject line=goods.optJSONObject(i);
            amounts.put(line.optString("id"),line.optInt("quantity"));
            total+=line.optInt("quantity");
            if (line.optBoolean("packed")) packed+=line.optInt("quantity");
        }
        section(page,held ? "В резерве" : "Черновик",null,null);
        LinearLayout summary=group();
        pad(summary,15,14);
        TextView progress=text("",18,INK,true);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        final long units=total;
        final long[] done={packed};
        bar.setMax(1000);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(OK));
        if (held) {
            summary.addView(progress);
            gap(summary,6);
            summary.addView(bar,size(FULL,10));
            gap(summary,8);
            summary.addView(text("Отметьте упакованные товары и нажмите «Начать маркет» для перехода в кассу.",14,MUTED,false));
        } else summary.addView(text("Товары пока доступны для других продаж",15,ORANGE,false));
        gap(summary,6);
        summary.addView(text(goods.length()+" поз.  ·  "+total+" шт.",15,MUTED,false));
        page.addView(summary);
        if (goods.length()>0) {
            gap(page,10);
            LinearLayout extra=group();
            entry(extra,"products",BLUE,"Зоны и акции","Настроить",
                    () -> new BoothScreen(a,id,() -> go("pack")).setup());
            entry(extra,"history",OK,"Готовность без сети","Проверить",
                    () -> new Readiness(a).local(current()));
            page.addView(extra);
        }
        gap(page,14);
        LinearLayout items=group();
        page.addView(items);
        Button next=button(held ? "Начать маркет" : "Зарезервировать",true,() -> {
            if (held) {
                String when=a.dateAfter(0).equals(m.optString("date")) ? "" :
                        "Дата в карточке "+a.day(m.optString("date"))+". Продажи будут записаны сегодняшним числом. ";
                new MerchDialog.Builder(a).setTitle("Начать маркет?")
                        .setMessage(when+"Откроется касса. Добавить товары можно будет и во время продаж.")
                        .setNegativeButton("Отмена",null).setPositiveButton("Начать",(d,w) -> {
                            if (a.editMarket(id,(data,x) -> MarketStock.start(data,id,System.currentTimeMillis()))) go("sell");
                        }).show();
            } else if (a.editMarket(id,(data,x) -> MarketStock.select(data,id,amounts,true))) go("pack");
        });
        Runnable update=() -> {
            progress.setText("Упаковано "+done[0]+" из "+units+" шт.");
            bar.setProgress(units==0 ? 0 : (int)(1000d*done[0]/units));
            next.setEnabled(units>0 && (!held || done[0]==units));
            next.setAlpha(next.isEnabled() ? 1f : .45f);
        };
        update.run();
        for (int i=0;i<goods.length();i++) {
            JSONObject line=goods.optJSONObject(i);
            String key=line.optString("id");
            if (i>0) divider(items,14);
            LinearLayout item=row();
            pad(item,12,10);
            item.addView(a.photo(line,58),size(58,58));
            gap(item,10);
            LinearLayout caption=column();
            caption.addView(text(line.optString("name"),16,INK,true));
            caption.addView(text(line.optInt("quantity")+" шт.",15,BLUE,true));
            item.addView(caption,weight());
            if (held) {
                CheckBox check=new CheckBox(a);
                check.setChecked(line.optBoolean("packed"));
                check.setContentDescription("Упаковано · "+line.optString("name"));
                check.setOnClickListener(v -> {
                    boolean checked=check.isChecked();
                    if (a.editMarket(id,(data,x) -> MarketStock.pack(x,key,checked))) {
                        done[0]+=(checked ? 1 : -1)*line.optInt("quantity");
                        update.run();
                    } else check.setChecked(!checked);
                });
                item.addView(check,size(46,46));
                tap(item,check::performClick);
            } else {
                int free=a.free(SaleBook.find(a.items("products"),key));
                item.addView(text("Свободно "+free,13,free<line.optInt("quantity") ? ORANGE : MUTED,false));
            }
            items.addView(item);
        }
        page.addView(link("Изменить состав",edit),size(FULL,FIT));
        if (held) page.addView(link("Снять резерв",() -> new MerchDialog.Builder(a)
                .setTitle("Снять резерв?").setMessage("Товары станут доступны. Список останется в черновиках.")
                .setNegativeButton("Отмена",null).setPositiveButton("Снять",(d,w) -> {
                    if (a.editMarket(id,(data,x) -> MarketStock.release(x))) go("pack");
                }).show()),size(FULL,FIT));
        LinearLayout footer=column();
        pad(footer,16,10);
        footer.addView(next,size(FULL,FIT));
        root.addView(footer);
        return root;
    }

    private TextView countdown(JSONObject m) {
        TextView timer=text("",14,OK,true);
        long end=m.optLong("endsAt");
        String until=MarketDrafts.list(m).length()>0 ? "" : " · до "+clock(m.optInt("closes",1140));
        Runnable ticker=new Runnable() {
            @Override public void run() {
                long millis=end-System.currentTimeMillis();
                long n=Math.max(0,(millis+59999L)/60000);
                timer.setText(n==0 ? "Время вышло · изменить" :
                        "Осталось "+(n>=60 ? n/60+" ч " : "")+n%60+" мин"+until);
                timer.setTextColor(n<=15 ? ORANGE : BLUE);
                if (timer.isAttachedToWindow() && millis>0)
                    timer.postDelayed(this,(millis-1)%60000+100);
            }
        };
        timer.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View v) { ticker.run(); }
            public void onViewDetachedFromWindow(View v) { timer.removeCallbacks(ticker); }
        });
        timer.setBackground(a.shape(TINT,0,14));
        pad(timer,9,4);
        timer.setMinimumHeight(dp(34));
        timer.setGravity(Gravity.CENTER_VERTICAL);
        tap(timer,() -> time(m,"closes",m.optInt("closes",1140)));
        return timer;
    }

    private void parked(JSONObject m) {
        new SaleControls(a).drafts(MarketDrafts.list(m),MarketStock.goods(m),
                "Оплатите или удалите отложенные чеки перед закрытием маркета. Они не списывают товар.",draft -> {
                    if (sale.hasItems()) {toast("Сначала отложите или завершите открытый чек");return false;}
                    sale.resumeCart(draft);
                    return true;
                },key -> {
                    if (sale.hasItems()) {toast("Сначала закройте текущий чек");return false;}
                    if (!a.editMarket(id,(data,store) -> MarketDrafts.remove(store,key))) return false;
                    go(screen);
                    return true;
                });
    }

    private void options(JSONObject m,MarketReport report) {
        android.content.SharedPreferences prefs=a.getSharedPreferences("appearance",0);
        boolean awake=prefs.getBoolean("marketAwake",false);
        java.util.List<String> choices=new java.util.ArrayList<>();
        choices.add(awake ? "Разрешить гасить экран" : "Не гасить экран на маркете");
        choices.add("Сверить кассу");
        choices.add("Код маркета");
        choices.add("Скетчи · "+SketchBook.orders(m).length());
        choices.add("Зоны и акции");
        choices.add("Готовность без сети");
        choices.add("Добавить товары");
        JSONObject latest=report.checks.isEmpty() ? null : report.checks.get(report.checks.size()-1);
        if (latest!=null) choices.add("Отменить последний чек № "+latest.optInt("number")+" · "+a.money(latest.optLong("totalKop")/100d));
        new MerchDialog.Builder(a).setTitle(m.optString("name")).setItems(choices.toArray(new String[0]),(dialog,index) -> {
            if (index==0) {
                prefs.edit().putBoolean("marketAwake",!awake).apply();
                go(screen);
            } else if (index==1) new CashScreen(a,m,report).reconcile(() -> go(screen));
            else if (index==2) invite(m);
            else if (index==3) new SketchScreen(a,id,() -> go(screen)).show();
            else if (index==4) new BoothScreen(a,id,() -> go(screen)).setup();
            else if (index==5) new Readiness(a).local(current());
            else if (index==6) restock();
            else refund(latest,null);
        }).setNegativeButton("Назад",null).show();
    }

    private void restock() {
        new CatalogScreen(a,null).replenish(current(),() -> go(screen));
    }

    private void invite(JSONObject m) {
        select(m.optString("id"));
        if (!m.has("teamId") && sale.hasItems()) {
            new MerchDialog.Builder(a).setTitle("Код маркета")
                    .setMessage("Перед подключением помощника завершите текущую продажу или отложите чек. После этого нажмите «Код маркета» → «Создать код».")
                    .setPositiveButton("Открыть чек",(d,w) -> {go("sell");sale.start(null);})
                    .setNegativeButton("Назад",null).show();
            return;
        }
        new MarketInvite(a,id).show();
    }

    private View trading(JSONObject m,MarketReport report) {
        LinearLayout root=column(), head=column();
        pad(head,16,6);
        LinearLayout title=row();
        title.addView(circle("back","Выйти из режима маркета",false,this::back));
        gap(title,10);
        title.addView(limit(text(m.optString("name"),19,INK,true),1),weight());
        gap(title,6);
        title.addView(teamButton("Код маркета",() -> invite(current())));
        gap(title,8);
        title.addView(circle("more","Параметры маркета",false,() -> options(current(),report)));
        head.addView(title);
        gap(head,6);
        LinearLayout status=row();
        int held=MarketDrafts.list(m).length();
        status.addView(countdown(m),weight());
        if (held>0) {
            gap(status,8);
            status.addView(link("Отложено · "+held,() -> parked(current())));
        }
        head.addView(status);
        root.addView(head);
        root.setKeepScreenOn(a.getSharedPreferences("appearance",0).getBoolean("marketAwake",false));
        if ("sell".equals(screen)) {
            LinearLayout panel=summary(report);
            tap(panel,() -> go("receipts"));
            gap(head,5);
            head.addView(panel);
            root.addView(grid.selling(m,sale),new LinearLayout.LayoutParams(FULL,0,1));
        } else {
            LinearLayout page=page();
            if ("receipts".equals(screen)) checks(page,report);
            else if ("cash".equals(screen)) new CashScreen(a,m,report).render(page,() -> go("cash"),true);
            else stock(page,m);
            root.addView(scroll(page),new LinearLayout.LayoutParams(FULL,0,1));
        }
        LinearLayout footer=column();
        pad(footer,12,6);
        review=button("Открыть чек",true,() -> {
            if (sale.hasItems()) sale.start(null); else go("sell");
        });
        footer.addView(review,size(FULL,FIT));
        refreshCart();
        LinearLayout tabs=group(), choices=row();
        pad(choices,4,4);
        String[] pages={"sell","receipts","cash","stock"};
        String[] labels={"Продажа","Чеки","Касса","Остатки"};
        String[] icons={"brand","receipt","cash","box"};
        for (int i=0;i<pages.length;i++) {
            String dest=pages[i];
            boolean active=screen.equals(dest);
            int tint=active ? BLUE : MUTED;
            LinearLayout tab=column();
            tab.setGravity(Gravity.CENTER);
            tab.setBackground(a.shape(active ? TINT : CARD,0,17));
            tab.addView(glyph(icons[i],tint),size(23,23));
            gap(tab,3);
            TextView label=limit(text(labels[i],13,tint,active),1);
            label.setGravity(Gravity.CENTER);
            tab.addView(label,size(FULL,FIT));
            tab.setMinimumHeight(dp(56));
            tab.setContentDescription(labels[i]);
            tab.setSelected(active);
            pad(tab,2,5);
            tap(tab,() -> go(dest));
            choices.addView(tab,weight());
        }
        tabs.addView(choices);
        footer.addView(tabs);
        root.addView(footer);
        return root;
    }

    private void stock(LinearLayout page,JSONObject m) {
        page.addView(tabHeading("Остатки",link("＋ Добавить",this::restock)));
        JSONArray goods=MarketStock.goods(m);
        long taken=0, sold=0, remaining=0;
        LinearLayout list=group();
        for (int i=0;i<goods.length();i++) {
            JSONObject item=goods.optJSONObject(i);
            taken+=item.optInt("quantity");
            sold+=item.optInt("sold");
            if (i>0) divider(list,14);
            LinearLayout row=row(), label=column();
            pad(row,12,11);
            row.addView(a.photo(item,50),size(50,50));
            gap(row,10);
            label.addView(text(item.optString("name"),16,INK,true));
            label.addView(text("Взяли "+item.optInt("quantity")+" · продали "+item.optInt("sold"),13,MUTED,false));
            row.addView(label,weight());
            int left=MarketStock.remaining(item);
            remaining+=left;
            int extra=item.optInt("sold")-item.optInt("quantity");
            if (extra>0) label.addView(text("Сверх резерва · "+extra+" шт.",14,ORANGE,true));
            row.addView(text(left+" шт.",16,left<=2 ? ORANGE : OK,true));
            list.addView(row);
        }
        gap(page,12);
        LinearLayout totals=figures(new String[]{"Взяли","Продали","Осталось"},
                new String[]{""+taken,""+sold,""+remaining});
        gap(totals,8);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(taken==0 ? 0 : (int)(1000d*sold/taken));
        totals.addView(bar,size(FULL,12));
        page.addView(totals);
        new BoothScreen(a,id,null).demand(page);
        gap(page,12);
        page.addView(button("Завершить маркет",true,() -> {
            if (sale.hasItems()) {toast("Сначала завершите или очистите открытый чек");return;}
            if (MarketDrafts.list(current()).length()>0) {parked(current());return;}
            go("count");
        }),size(FULL,FIT));
        section(page,"Осталось по товарам",null,null);
        page.addView(list);
    }

    private LinearLayout summary(MarketReport report) {
        LinearLayout panel=group(), numbers=row(), stats=column();
        pad(numbers,14,9);
        stats.addView(text("Выручка",13,MUTED,false));
        stats.addView(text(a.money(report.revenue/100d),23,INK,true));
        stats.addView(text(report.checks.size()+" чек.  ·  "+report.quantity+" шт.",14,MUTED,false));
        numbers.addView(stats,weight());
        numbers.addView(new TodayScreen.RevenueChart(a,report.chart),size(106,58));
        panel.addView(numbers);
        return panel;
    }

    private void checks(LinearLayout page,MarketReport r) {
        if ("receipts".equals(screen)) page.addView(title("Продажи"));
        gap(page,12);
        LinearLayout switcher=row();
        switcher.addView(button("По чекам",!byProduct,() -> {byProduct=false;go(screen);}),weight());
        gap(switcher,8);
        switcher.addView(button("По товарам",byProduct,() -> {byProduct=true;go(screen);}),weight());
        page.addView(switcher);
        gap(page,12);
        page.addView(summary(r));
        if (SketchBook.orders(current()).length()>0)
            page.addView(link("Скетчи · получено "+a.money(r.sketchKop/100d),
                    () -> new SketchScreen(a,id,() -> go(screen)).show()));
        gap(page,12);
        if (r.checks.isEmpty()) {
            page.addView(text("Здесь появятся оплаченные чеки",16,MUTED,false));
            return;
        }
        if (byProduct) {
            LinearLayout products=group();
            for (MarketReport.Product p:r.ranked(byMoney)) {
                if (products.getChildCount()>0) divider(products,12);
                LinearLayout item=row(), label=column();
                pad(item,12,10);
                item.addView(a.photoView(p.photo,50),size(50,50));
                gap(item,10);
                label.addView(text(p.name,16,INK,true));
                for (Map.Entry<Long,Integer> price:p.prices.entrySet())
                    label.addView(text(price.getValue()+" × "+a.money(price.getKey()/100d),14,MUTED,false));
                item.addView(label,weight());
                item.addView(text(a.money(p.revenue/100d),16,INK,true));
                products.addView(item);
            }
            page.addView(products);
            return;
        }
        LinearLayout list=group();
        String day=null;
        for (int i=r.checks.size()-1;i>=0;i--) {
            JSONObject check=r.checks.get(i);
            if (!check.optString("date").equals(day)) {
                day=check.optString("date");
                section(page,day.equals(a.dateAfter(0)) ? "Сегодня" : a.day(day),null,null);
                list=group();
                page.addView(list);
            }
            if (list.getChildCount()>0) divider(list,14);
            LinearLayout item=row(), label=column();
            pad(item,12,9);
            JSONArray lines=check.optJSONArray("lines");
            long count=0;
            for (int j=0;j<lines.length();j++) {
                JSONObject line=lines.optJSONObject(j);
                count+=line.optInt("quantity");
                if (j<2) item.addView(a.photo(line,42),size(42,42));
            }
            gap(item,10);
            label.addView(text(new SimpleDateFormat("HH:mm",Locale.ROOT)
                    .format(new Date(check.optLong("time"))),16,INK,true));
            label.addView(text(count+" шт. · № "+check.optInt("number"),13,MUTED,false));
            item.addView(label,weight());
            item.addView(text(a.money(check.optLong("totalKop")/100d),16,INK,true));
            gap(item,5);
            item.addView(glyph("right",MUTED),size(16,16));
            tap(item,() -> details(check));
            list.addView(item);
        }
    }

    private void receipt(LinearLayout panel,JSONObject check) {
        String time=new SimpleDateFormat("HH:mm",Locale.ROOT).format(new Date(check.optLong("time")));
        String who=check.optString("seller");
        String changed=check.has("versions") ? " · исправлен" : "";
        String payment=TransferUi.label(check.optString("payment"));
        if (check.optLong("cashKop")>0) payment="Наличные + "+payment;
        metric(panel,time+" · "+payment+changed,a.money(check.optLong("totalKop")/100d),BLUE);
        splitDetails(panel,check);
        if (!who.isEmpty()) metric(panel,"Продавец",who,INK);
        JSONArray lines=check.optJSONArray("lines");
        for (int j=0;j<lines.length();j++) {
            JSONObject line=lines.optJSONObject(j);
            long price=line.optLong("priceKop"), discount=line.optLong("listPriceKop")-price;
            LinearLayout row=row(), label=column();
            pad(row,12,8);
            row.addView(a.photo(line,44),size(44,44));
            gap(row,10);
            label.addView(text(line.optString("name"),15,INK,true));
            label.addView(text(line.optInt("quantity")+" × "+a.money(price/100d),14,MUTED,false));
            if (line.optLong("discountKop")>0)
                label.addView(text("Акция −"+a.money(line.optLong("discountKop")/100d),13,OK,true));
            if (discount>0) label.addView(text("Скидка "+a.money(discount/100d)+" за шт.",13,OK,false));
            row.addView(label,weight());
            row.addView(text(a.money(MarketOffers.paid(line)/100d),15,INK,true));
            panel.addView(row);
        }
    }

    private void details(JSONObject check) {
        LinearLayout body=column(), panel=group();
        pad(body,16,14);
        Dialog dialog=sheet(body);
        body.addView(heading("Чек № "+check.optInt("number"),null,link("Готово",dialog::dismiss)));
        body.addView(text("✓ Оплачен",15,OK,true));
        gap(body,10);
        receipt(panel,check);
        body.addView(scroll(panel),new LinearLayout.LayoutParams(FULL,FIT,1));
        if (MarketStock.live(current())) {
            gap(body,12);
            body.addView(button("Исправить чек",true,() -> {
                dialog.dismiss();
                sale.correct(check);
            }),size(FULL,FIT));
            Button refund=link("Вернуть весь чек",() -> refund(check,dialog));
            refund.setTextColor(ORANGE);
            body.addView(refund,size(FULL,FIT));
        }
        dialog.show();
    }

    private void refund(JSONObject check,Dialog dialog) {
        if (sale.hasItems()) {toast("Сначала завершите открытый чек");return;}
        new MerchDialog.Builder(a).setTitle("Отменить чек № "+check.optInt("number")+"?")
                .setMessage("Товары вернутся в остаток маркета. Выручка уменьшится на "+
                        a.money(check.optLong("totalKop")/100d)+". Деньги покупателю верните отдельно.")
                .setNegativeButton("Отмена",null).setPositiveButton("Вернуть",(d,w) -> {
                    if (a.editMarket(id,(data,m) -> SaleBook.reverse(data,m,
                            SaleBook.find(data.getJSONArray("receipts"),check.getString("id")),
                            System.currentTimeMillis()))) {
                        if (dialog!=null) dialog.dismiss();
                        go("receipts");
                    }
                }).show();
    }
}
