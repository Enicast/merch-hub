package ru.merchhub.prototype;

import android.content.Intent;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Two-step reconciliation. The stock adjustment and financial snapshot share one commit. */
final class MarketClosing extends StoreUi {
    private final JSONObject m;
    private final String id;
    private final JSONArray goods;
    private final Map<String,Integer> counts=new LinkedHashMap<>();
    private final JSONObject draft;
    private final JSONArray expenses;
    private final String reason;
    private long table;

    MarketClosing(MainActivity a,JSONObject m) {
        super(a);
        this.m=m;
        id=m.optString("id");
        goods=MarketStock.goods(m);
        JSONObject count=m.optJSONObject("countDraft");
        JSONObject previous=count==null ? null : count.optJSONObject("counts");
        reason=count==null ? "" : count.optString("reason");
        for (int i=0;i<goods.length();i++) {
            JSONObject item=goods.optJSONObject(i);
            String key=item.optString("id");
            int left=MarketStock.remaining(item);
            counts.put(key,previous==null ? left : previous.optInt(key,left));
        }
        draft=m.has("finalReport") ? m : m.optJSONObject("closingDraft");
        JSONArray extras=draft==null ? null : draft.optJSONArray("expenses");
        expenses=extras==null ? new JSONArray() : extras;
    }

    private String money(long value) { return a.money(value/100d); }
    private void next(String page) { a.market.go(page); }

    View create(String screen) throws JSONException {
        boolean count="count".equals(screen);
        LinearLayout root=column(), page=page(), footer=column();
        root.addView(scroll(page),new LinearLayout.LayoutParams(FULL,0,1));
        pad(footer,16,10);
        root.addView(footer);
        page.addView(heading(count ? "Сверка остатков" : "Расходы",a.market::back,
                text(count ? "1 из 2" : "2 из 2",14,MUTED,true)));
        gap(page,14);
        page.addView(text(m.optString("name"),18,INK,true));
        gap(page,10);
        if (count) reconcile(page,footer);
        else costs(page,footer);
        return root;
    }

    private void reconcile(LinearLayout page,LinearLayout footer) {
        long taken=0, sold=0, left=0;
        for (int i=0;i<goods.length();i++) {
            left+=MarketStock.remaining(goods.optJSONObject(i));
            taken+=goods.optJSONObject(i).optInt("quantity");
            sold+=goods.optJSONObject(i).optInt("sold");
        }
        page.addView(figures(new String[]{"Взяли","Продали","Осталось"},
                new String[]{""+taken,""+sold,""+left}));
        section(page,"Вернуть на склад",null,null);
        page.addView(text("Исправьте количество, если оно отличается от учёта.",15,MUTED,false));
        gap(page,12);
        LinearLayout list=group();
        page.addView(list);
        TextView summary=text("",16,INK,true);
        pad(summary,12,14);
        gap(page,8);
        page.addView(summary);
        EditText note=input(page,"Причина расхождения",reason,false);
        note.setHint("Например, один значок потерян");
        Runnable update=() -> {
            int differences=0;
            long total=0;
            for (int i=0;i<goods.length();i++) {
                JSONObject line=goods.optJSONObject(i);
                int n=counts.get(line.optString("id"));
                if (MarketStock.remaining(line)!=n || line.optInt("sold")>line.optInt("quantity")) differences++;
                total+=n;
            }
            summary.setText("К возврату "+total+" шт. · "+(differences==0 ? "всё сходится" : "расхождений "+differences));
            summary.setTextColor(differences==0 ? OK : ORANGE);
            summary.setBackground(a.shape(TINT,0,14));
            note.setVisibility(differences==0 ? View.GONE : View.VISIBLE);
        };
        for (int i=0;i<goods.length();i++) {
            JSONObject line=goods.optJSONObject(i);
            String key=line.optString("id"), name=line.optString("name");
            int expected=MarketStock.remaining(line);
            if (i>0) divider(list,12);
            LinearLayout row=row(), caption=column();
            pad(row,10,9);
            row.addView(a.photo(line,46),size(46,46));
            gap(row,8);
            caption.addView(text(name,15,INK,true));
            int over=line.optInt("sold")-line.optInt("quantity");
            if (over>0) caption.addView(text("Продано сверх резерва · "+over+" шт.",13,ORANGE,true));
            TextView detail=text("",13,MUTED,false);
            caption.addView(detail);
            row.addView(caption,weight());
            Button minus=link("−",null), value=link("",null), plus=link("+",null);
            plus.setTextSize(21);
            minus.setTextSize(21);
            minus.setContentDescription("Уменьшить · "+name);
            plus.setContentDescription("Увеличить · "+name);
            value.setTextSize(16);
            value.setMinWidth(dp(34));
            java.util.function.IntConsumer set=n -> {
                if (n<0) return;
                counts.put(key,n);
                value.setText(String.valueOf(n));
                value.setContentDescription(name+" · по факту "+n+" шт.");
                minus.setEnabled(n>0);
                plus.setEnabled(n<Integer.MAX_VALUE);
                detail.setText("Учёт "+expected+(n==expected ? "" : " · "+(n>expected ? "+" : "")+(n-expected)));
                detail.setTextColor(n==expected ? MUTED : ORANGE);
                update.run();
            };
            RepeatPress.bind(minus,() -> set.accept(counts.get(key)-1));
            RepeatPress.bind(plus,() -> set.accept(counts.get(key)+1));
            tap(value,() -> {
                LinearLayout form=column();
                pad(form,20,10);
                EditText amount=input(form,"Фактически осталось",value.getText().toString(),true);
                amount.setInputType(InputType.TYPE_CLASS_NUMBER);
                amount.selectAll();
                MerchDialog dialog=new MerchDialog.Builder(a).setTitle(name).setView(form)
                        .setNegativeButton("Отмена",null).setPositiveButton("Готово",null).create();
                dialog.setOnShowListener(d -> dialog.getButton(-1).setOnClickListener(v -> {
                    try {
                        int n=Integer.parseInt(amount.getText().toString());
                        if (n<0) throw new NumberFormatException();
                        set.accept(n);
                        dialog.dismiss();
                    } catch (NumberFormatException e) {amount.setError("Укажите количество");}
                }));
                dialog.show();
            });
            row.addView(minus,size(42,46));
            row.addView(value);
            row.addView(plus,size(42,46));
            list.addView(row);
            set.accept(counts.get(key));
        }
        footer.addView(button("Далее · расходы",true,() -> {
            boolean different=note.getVisibility()==View.VISIBLE;
            String why=different ? note.getText().toString().trim() : "";
            if (different && why.isEmpty()) {note.setError("Укажите причину");note.requestFocus();return;}
            if (a.editMarket(id,(data,market) -> market.put("countDraft",
                    new JSONObject().put("counts",new JSONObject(counts)).put("reason",why)))) next("costs");
        }),size(FULL,FIT));
    }

    private EditText input(LinearLayout form,String hint,String initial,boolean numeric) {
        EditText field=inputBox();
        field.setTextColor(INK);
        field.setTextSize(16);
        field.setSingleLine(true);
        field.setHint(hint);
        field.setContentDescription(hint);
        if (numeric) field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setText(initial);
        field.setSelectAllOnFocus(true);
        form.addView(field);
        return field;
    }

    private void costs(LinearLayout page,LinearLayout footer) throws JSONException {
        boolean known=draft!=null && draft.has("tableKop") || m.has("tableCost") && !m.isNull("tableCost");
        table=draft!=null && draft.has("tableKop") ? draft.getLong("tableKop")
                : MarketReport.rubles(m.optDouble("tableCost",0));
        MarketReport r=MarketReport.read(m,a.items("receipts"),table,expenses);
        LinearLayout rows=group();
        entry(rows,"box",BLUE,"Себестоимость проданного",money(r.cost),() -> {
            LinearLayout lines=group();
            for (MarketReport.Product p:r.ranked(false))
                metric(lines,p.name+" · "+p.quantity+" шт.",money(p.cost),INK);
            metric(lines,"Итого",money(r.cost),BLUE);
            new MerchDialog.Builder(a).setTitle("Себестоимость").setView(scroll(lines))
                    .setPositiveButton("Готово",null).show();
        });
        entry(rows,"markets",BLUE,"Аренда стола",known ? money(table) : "Укажите сумму или 0 ₽",() -> expense(-2));
        for (int i=0;i<expenses.length();i++) {
            JSONObject extra=expenses.getJSONObject(i);
            int index=i;
            entry(rows,"more",MUTED,extra.optString("name"),money(extra.optLong("amountKop")),() -> expense(index));
        }
        page.addView(rows);
        page.addView(link("+ Добавить расход",() -> expense(-1)),size(FULL,FIT));
        page.addView(text("Транспорт, упаковка, комиссия и другие расходы. Стол учитывается один раз.",14,MUTED,false));
        new CashScreen(a,m,r).render(page,() -> next("costs"),false);
        section(page,"Предварительный итог",null,null);
        LinearLayout totals=group();
        metric(totals,"Выручка",money(r.revenue),INK);
        metric(totals,"Расходы",money(r.spent),INK);
        metric(totals,"Прибыль",money(r.profit),r.profit<0 ? ORANGE : OK);
        page.addView(totals);
        footer.addView(button(known ? "Завершить маркет" : "Указать аренду стола",true,() -> {
            if (!known) {expense(-2);return;}
            StringBuilder question=new StringBuilder("Прибыль ").append(money(r.profit)).append(". ");
            if (!reason.isEmpty()) {
                question.append("Изменения запаса по итогам сверки\n");
                for (int i=0;i<goods.length();i++) {
                    JSONObject item=goods.optJSONObject(i);
                    int delta=counts.get(item.optString("id"))-MarketStock.remaining(item);
                    int extra=item.optInt("sold")-item.optInt("quantity");
                    if (extra>0) question.append(item.optString("name")).append(" · сверх резерва ").append(extra).append(" шт.\n");
                    if (delta!=0) question.append(item.optString("name")).append("  ")
                            .append(delta>0 ? "+" : "").append(delta).append(" шт.\n");
                }
            }
            JSONArray jobs=SketchBook.orders(m);
            int open=0;
            long due=0;
            for (int j=0;j<jobs.length();j++) {
                JSONObject job=jobs.optJSONObject(j);
                if (!job.optBoolean("delivered")) open++;
                due+=job.optLong("price")-job.optLong("paid");
            }
            if (open>0) question.append("\nНе выдано скетчей · ").append(open)
                    .append(". Не получено ").append(money(due)).append(". Очередь закроется.\n");
            question.append("Остаток выйдет из резерва. Изменить чеки и расходы после завершения нельзя.");
            new MerchDialog.Builder(a).setTitle("Завершить маркет?").setMessage(question)
                    .setNegativeButton("Назад",null).setPositiveButton("Завершить",(d,w) -> {
                        if (a.editMarket(id,(data,market) -> MarketStock.close(data,id,counts,reason,table,
                                expenses,System.currentTimeMillis()))) next("report");
                    }).show();
        }),size(FULL,FIT));
    }

    // -2 is the single rental amount, -1 creates an expense. Others are indices.
    private void expense(int index) {
        boolean rent=index==-2;
        JSONObject previous=index>=0 ? expenses.optJSONObject(index) : null;
        LinearLayout form=column();
        pad(form,20,10);
        EditText name=rent ? null : input(form,"Например, транспорт",previous==null ? "" : previous.optString("name"),false);
        long value=rent ? table : previous==null ? 0 : previous.optLong("amountKop");
        EditText amount=input(form,"Сумма в рублях",value==0 && !rent ? "" :
                BigDecimal.valueOf(value,2).stripTrailingZeros().toPlainString(),true);
        MerchDialog.Builder builder=new MerchDialog.Builder(a).setTitle(rent ? "Аренда стола, ₽" : "Расход")
                .setView(form).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null);
        if (previous!=null) builder.setNeutralButton("Удалить",(d,w) -> saveExpense(index,null,null));
        MerchDialog dialog=builder.create();
        dialog.setOnShowListener(d -> dialog.getButton(-1).setOnClickListener(v -> {
            String title=rent ? "" : name.getText().toString().trim();
            if (!rent && title.isEmpty()) {name.setError("Укажите название");return;}
            try {
                long n=SaleBook.kopecks(amount.getText().toString());
                if (n==0 && !rent) {amount.setError("Сумма должна быть больше нуля");return;}
                if (saveExpense(index, title,n)) dialog.dismiss();
            } catch (IllegalArgumentException | ArithmeticException e) {amount.setError("Проверьте сумму");}
        }));
        dialog.show();
    }

    private boolean saveExpense(int index,String name,Long amount) {
        if (!a.editMarket(id,(data,market) -> {
            JSONArray copy=new JSONArray(expenses.toString());
            if (index>=0 && amount==null) copy.remove(index);
            else if (index!=-2) copy.put(index<0 ? copy.length() : index,
                    new JSONObject().put("name",name).put("amountKop",amount));
            JSONObject updated=new JSONObject().put("expenses",copy);
            if (index==-2) updated.put("tableKop",amount);
            else if (draft!=null && draft.has("tableKop")) updated.put("tableKop",table);
            MarketReport.read(market,data.optJSONArray("receipts"),index==-2 ? amount : table,copy);
            market.put("closingDraft",updated);
        })) return false;
        next("costs");
        return true;
    }

    View report(MarketReport r,boolean full) {
        LinearLayout page=page();
        page.addView(heading(full ? "Лидеры продаж" : "Итоги маркета",a.market::back,null));
        gap(page,14);
        page.addView(text(m.optString("name"),22,INK,true));
        String actual=new SimpleDateFormat("d MMMM yyyy",new Locale("ru")).format(new Date(m.optLong("startedAt")));
        SimpleDateFormat time=new SimpleDateFormat("HH:mm",Locale.ROOT);
        page.addView(text(actual+"  ·  "+time.format(new Date(r.chart.start))+"–"+
                time.format(new Date(r.chart.end)),15,MUTED,false));
        gap(page,14);
        if (full) {
            if (!r.products.isEmpty()) {
                LinearLayout winners=row();
                for (int i=0;i<2;i++) {
                    if (i>0) gap(winners,10);
                    boolean revenue=i==1;
                    MarketReport.Product first=r.ranked(revenue).get(0);
                    LinearLayout card=group();
                    card.setGravity(Gravity.CENTER_HORIZONTAL);
                    pad(card,9,10);
                    card.addView(text(revenue ? "По выручке" : "По количеству",14,MUTED,true));
                    gap(card,6);
                    int height=Math.max(94,Math.min(170,(a.getResources().getConfiguration().screenWidthDp-88)/2));
                    card.addView(a.photoView(first.photo,height),size(FULL,height));
                    gap(card,6);
                    card.addView(limit(text(first.name,16,INK,true),1));
                    card.addView(text(revenue ? money(first.revenue) : first.quantity+" шт.",20,BLUE,true));
                    winners.addView(card,weight());
                }
                page.addView(winners);
                section(page,"Все товары",null,null);
            }
            leaders(page,r,a.market.byMoney,this::toggle);
            gap(page,10);
            page.addView(figures(new String[]{"Чеки","Продано","Выручка"},
                    new String[]{""+r.checks.size(),r.quantity+" шт.",money(r.revenue)}));
            gap(page,16);
            page.addView(button("Поделиться отчётом",true,() -> share(actual,r)),size(FULL,FIT));
            return scroll(page);
        }
        LinearLayout hero=group(), money=column();
        pad(money,15,14);
        money.addView(text("Чистая прибыль",15,MUTED,true));
        money.addView(text(money(r.profit),32,r.profit<0 ? ORANGE : OK,true));
        hero.addView(money);
        metric(hero,"Выручка",money(r.revenue),INK);
        if (SketchBook.orders(m).length()>0) {
            metric(hero,"Товары",money(r.revenue-r.sketchKop),MUTED);
            metric(hero,"Скетчи · получено",money(r.sketchKop),OK);
            hero.addView(link("Список скетчей",() -> new SketchScreen(a,m.optString("id"),null).show()));
        }
        metric(hero,"Все расходы",money(r.spent),INK);
        page.addView(hero);
        new BoothScreen(a,m.optString("id"),null).demand(page);
        section(page,"Продажи","Все чеки",() -> next("archive"));
        LinearLayout chart=group(), plot=column();
        pad(plot,14,12);
        plot.addView(text("Выручка за маркет",15,MUTED,true));
        plot.addView(new TodayScreen.RevenueChart(a,r.chart),size(FULL,104));
        LinearLayout axis=row();
        axis.addView(text(time.format(new Date(m.optLong("startedAt"))),13,MUTED,false),weight());
        if (r.chart.end-r.chart.start>=3600000L) {
            for (int i=1;i<=2;i++) axis.addView(text(time.format(new Date(r.chart.start+
                    (r.chart.end-r.chart.start)*i/3)),13,MUTED,false),weight());
        }
        axis.addView(text(time.format(new Date(r.chart.end)),13,MUTED,false));
        plot.addView(axis);
        chart.addView(plot);
        chart.addView(figures(new String[]{"Чеки","Продано","Средний чек"},
                new String[]{""+r.checks.size(),r.quantity+" шт.",money(r.average)}));
        page.addView(chart);
        new CashScreen(a,m,r).render(page,null,true);
        gap(page,14);
        page.addView(button("Что продавалось →",true,() -> next("ranking")),size(FULL,FIT));
        section(page,"Расходы",null,null);
        LinearLayout breakdown=group();
        metric(breakdown,"Себестоимость проданного",money(r.cost),INK);
        metric(breakdown,"Аренда стола",money(r.table),INK);
        for (int i=0;i<expenses.length();i++) {
            JSONObject item=expenses.optJSONObject(i);
            metric(breakdown,item.optString("name"),money(item.optLong("amountKop")),INK);
        }
        metric(breakdown,"Итого",money(r.spent),INK);
        page.addView(breakdown);
        section(page,"Сверка остатков",null,null);
        LinearLayout returned=group();
        for (int i=0;i<goods.length();i++) {
            JSONObject line=goods.optJSONObject(i);
            int n=line.optInt("returned"), delta=n-MarketStock.remaining(line);
            int over=line.optInt("sold")-line.optInt("quantity");
            if (over>0) metric(returned,line.optString("name")+" · сверх резерва",over+" шт.",ORANGE);
            metric(returned,line.optString("name"),n+" шт."+(delta==0 ? "" : " ("+(delta>0 ? "+" : "")+delta+")"),
                    delta==0 ? INK : ORANGE);
        }
        page.addView(returned);
        if (!m.optString("adjustmentNote").isEmpty()) {
            gap(page,6);
            page.addView(text(m.optString("adjustmentNote"),15,MUTED,false));
        }
        gap(page,18);
        page.addView(button("Поделиться отчётом",true,() -> share(actual,r)),size(FULL,FIT));
        return scroll(page);
    }

    private void toggle() {
        a.market.byMoney=!a.market.byMoney;
        next("ranking");
    }

    private void leaders(LinearLayout page,MarketReport r,boolean byMoney,Runnable toggle) {
        if (r.products.isEmpty()) {
            page.addView(text("Продаж пока нет",16,MUTED,false));
            return;
        }
        LinearLayout switcher=row();
        switcher.addView(chip("По количеству",!byMoney,byMoney ? toggle : null),weight());
        gap(switcher,6);
        switcher.addView(chip("По выручке",byMoney,!byMoney ? toggle : null),weight());
        page.addView(switcher);
        gap(page,10);
        LinearLayout list=group();
        ArrayList<MarketReport.Product> top=r.ranked(byMoney);
        for (int i=0;i<top.size();i++) {
            MarketReport.Product p=top.get(i);
            if (i>0) divider(list,14);
            LinearLayout row=row(), caption=column();
            pad(row,10,10);
            row.addView(text(String.valueOf(i+1),14,i==0 ? BLUE : MUTED,true));
            gap(row,8);
            row.addView(a.photoView(p.photo,49),size(49,49));
            gap(row,9);
            caption.addView(text(p.name,15,INK,true));
            caption.addView(text(byMoney ? p.quantity+" шт." : money(p.revenue),14,MUTED,false));
            row.addView(caption,weight());
            TextView value=text(byMoney ? money(p.revenue) : p.quantity+" шт.",16,BLUE,true);
            value.setMaxWidth(dp(125));
            row.addView(value);
            list.addView(row);
        }
        page.addView(list);
    }

    private void share(String date,MarketReport r) {
        CashRegister till=new CashRegister(r);
        StringBuilder text=new StringBuilder(m.optString("name")).append(" · ").append(date)
                .append("\nПрибыль ").append(money(r.profit))
                .append("\nВыручка ").append(money(r.revenue))
                .append("\nТовары ").append(money(r.revenue-r.sketchKop))
                .append("\nСкетчи ").append(money(r.sketchKop))
                .append("\nНаличные ").append(money(till.cash))
                .append("\nПеревод ").append(money(till.transfer))
                .append(till.qr>0 ? "\nQR "+money(till.qr) : "")
                .append(till.card>0 ? "\nКарта "+money(till.card) : "")
                .append("\nРасходы ").append(money(r.spent))
                .append("\nСебестоимость проданного ").append(money(r.cost))
                .append("\nАренда стола ").append(money(r.table));
        for (int i=0;i<expenses.length();i++) {
            JSONObject item=expenses.optJSONObject(i);
            text.append("\n").append(item.optString("name")).append(" ").append(money(item.optLong("amountKop")));
        }
        text.append("\nЧеков ").append(r.checks.size()).append(" · средний ").append(money(r.average))
                .append("\nПродано ").append(r.quantity).append(" шт.\n");
        for (MarketReport.Product p:r.ranked(a.market.byMoney))
            text.append("\n").append(p.name).append(" · ").append(p.quantity).append(" шт. · ").append(money(p.revenue));
        Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text.toString());
        try {a.startActivity(Intent.createChooser(send,"Поделиться отчётом"));}
        catch (android.content.ActivityNotFoundException e) {toast("Нет приложения для отправки отчёта");}
    }
}
