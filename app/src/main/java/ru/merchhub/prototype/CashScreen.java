package ru.merchhub.prototype;

import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONObject;
import java.math.BigDecimal;
import java.util.Map;

final class CashScreen extends StoreUi {
    private final JSONObject market;
    private final MarketReport report;
    private final CashRegister till;

    CashScreen(MainActivity a,JSONObject market,MarketReport report) {
        super(a);
        this.market=market;
        this.report=report;
        till=new CashRegister(report);
    }

    private String money(long value) {return a.money(value/100d);}
    private String rubles(long value) {return BigDecimal.valueOf(value,2).stripTrailingZeros().toPlainString();}

    void render(LinearLayout page,Runnable refresh,boolean showHours) {
        section(page,"Касса",refresh==null ? null : "Сверить",refresh==null ? null : () -> reconcile(refresh));
        LinearLayout panel=group();
        metric(panel,"Наличные",money(till.cash),INK);
        metric(panel,"Перевод",money(till.transfer),INK);
        if (till.qr>0) metric(panel,"QR",money(till.qr),INK);
        if (till.card>0) metric(panel,"Карта",money(till.card),INK);
        if (till.other>0) metric(panel,"Без способа оплаты",money(till.other),ORANGE);
        metric(panel,"Выручка",money(report.revenue),BLUE);
        if (report.sketchKop>0) {
            metric(panel,"Товары",money(report.revenue-report.sketchKop),INK);
            metric(panel,"Скетчи",money(report.sketchKop),INK);
        }
        page.addView(panel);
        gap(page,10);
        long opening=market.optLong("openingKop");
        LinearLayout count=group();
        metric(count,"Размен в начале",money(opening),MUTED);
        long expected=till.expected(opening);
        metric(count,"Ожидается наличными",money(expected),INK);
        if (market.has("countedKop")) {
            long counted=market.optLong("countedKop"), difference=counted-expected;
            metric(count,"Пересчитано",money(counted),INK);
            metric(count,difference==0 ? "Касса сошлась" : difference>0 ? "Излишек" : "Недостача",
                    money(Math.abs(difference)),difference==0 ? OK : ORANGE);
        }
        page.addView(count);
        if (refresh!=null && !market.has("countedKop")) {
            gap(page,6);
            page.addView(text("При сверке укажите наличные вместе с разменом. Размен не входит в выручку.",13,MUTED,false));
        }
        if (!showHours || till.hours.isEmpty()) return;
        section(page,"Продажи по часам",null,null);
        LinearLayout plot=group();
        pad(plot,14,12);
        long peak=1;
        for (CashRegister.Hour h:till.hours.values()) peak=Math.max(peak,h.amount);
        String previous="";
        for (Map.Entry<String,CashRegister.Hour> slot:till.hours.entrySet()) {
            String date=slot.getKey().substring(0,10);
            if (!date.equals(previous)) {
                if (!previous.isEmpty()) gap(plot,12);
                plot.addView(text(a.day(date),14,MUTED,true));
                previous=date;
            }
            CashRegister.Hour h=slot.getValue();
            gap(plot,9);
            LinearLayout label=row();
            label.addView(text(slot.getKey().substring(11)+"  ·  "+h.receipts+" чек.",14,INK,false),weight());
            label.addView(text(money(h.amount),15,INK,true));
            plot.addView(label);
            ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            bar.setProgress((int)Math.round(1000d*h.amount/peak));
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(BLUE));
            plot.addView(bar,size(FULL,12));
        }
        page.addView(plot);
    }

    void reconcile(Runnable refresh) {
        LinearLayout form=column();
        pad(form,22,10);
        EditText opening=labeledField(form,"Размен в начале, ₽",rubles(market.optLong("openingKop")),true);
        EditText actual=labeledField(form,"Сейчас в кассе, ₽",
                market.has("countedKop") ? rubles(market.optLong("countedKop")) : "",true);
        actual.setHint("Можно пока не указывать");
        gap(form,14);
        LinearLayout panel=group();
        form.addView(panel);
        Runnable calculate=() -> {
            panel.removeAllViews();
            try {
                long expected=till.expected(SaleBook.kopecks(opening.getText().toString()));
                metric(panel,"Ожидается",money(expected),INK);
                String input=actual.getText().toString().trim();
                if (input.isEmpty()) return;
                long delta=SaleBook.kopecks(input)-expected;
                metric(panel,delta==0 ? "Касса сошлась" : delta>0 ? "Излишек" : "Недостача",
                        money(Math.abs(delta)),delta==0 ? OK : ORANGE);
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                metric(panel,"Проверьте суммы","",ORANGE);
            }
        };
        android.text.TextWatcher watcher=new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {calculate.run();}
        };
        opening.addTextChangedListener(watcher);
        actual.addTextChangedListener(watcher);
        calculate.run();
        gap(form,12);
        TextView hint=text("Сосчитайте наличные вместе с разменом. Сверка не меняет выручку и остатки.",14,MUTED,false);
        form.addView(hint);
        MerchDialog dialog=new MerchDialog.Builder(a).setTitle("Сверка наличных").setView(scroll(form))
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        dialog.setOnShowListener(d -> dialog.getButton(-1).setOnClickListener(v -> {
            try {
                long start=SaleBook.kopecks(opening.getText().toString());
                till.expected(start);
                String input=actual.getText().toString().trim();
                Long counted=input.isEmpty() ? null : SaleBook.kopecks(input);
                if (a.editMarket(market.optString("id"),(data,m) -> {
                    MarketStock.ensure(MarketStock.live(m),"Маркет завершён");
                    m.put("openingKop",start).put("countedKop",counted);
                })) { dialog.dismiss(); refresh.run(); }
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                hint.setTextColor(ORANGE);
                hint.setText("Проверьте суммы. Допустимо до двух знаков после запятой.");
            }
        }));
        dialog.show();
    }
}
