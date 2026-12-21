package ru.merchhub.prototype;

import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

/** Private order details and payments never enter the helper board. */
final class SketchScreen extends StoreUi {
    private final String market;
    private final Runnable changed;

    SketchScreen(MainActivity a,String market,Runnable changed) {super(a);this.market=market;this.changed=changed;}
    private String money(long value) {return a.money(value/100d);}
    private JSONObject current() {return SaleBook.find(a.items("markets"),market);}

    static String label(String state) {
        switch(state) {
            case "pickup": return "Можно выдать";
            case "delivered": return "Выдан";
            case "ready": return "Ожидает оплаты";
            default: return "В работе";
        }
    }

    private void refresh(MerchDialog dialog) {
        dialog.dismiss();
        changed.run();
        show();
    }

    void show() {
        JSONObject m=current();
        boolean live=MarketStock.live(m);
        LinearLayout form=page();
        JSONArray jobs=SketchBook.orders(m);
        MerchDialog.Builder builder=new MerchDialog.Builder(a).setTitle("Скетчи · "+jobs.length()).setView(form);
        if (live) builder.setPositiveButton("Новый скетч",(d,w) -> edit(null));
        MerchDialog dialog=builder.create();
        long due=0;
        int waiting=0;
        for (int i=0;i<jobs.length();i++) {
            JSONObject job=jobs.optJSONObject(i);
            due+=job.optLong("price")-job.optLong("paid");
            if (!job.optBoolean("delivered")) waiting++;
        }
        form.addView(figures(new String[]{"В очереди","Получено","Доплатить"},
                new String[]{""+waiting,money(m.optLong("sketchKop")),money(due)}));
        if (jobs.length()==0) {
            gap(form,14);
            form.addView(text("Запишите пожелания, время выдачи и предоплату. Помощник увидит только номер и статус.",15,MUTED,false));
        }
        for (int pass=0;pass<2;pass++) {
            for (int i=0;i<jobs.length();i++) {
                JSONObject job=jobs.optJSONObject(i);
                boolean done=job.optBoolean("delivered");
                if (done!=(pass==1)) continue;
                String key=job.optString("id"), status=SketchBook.status(job);
                long rest=job.optLong("price")-job.optLong("paid");
                gap(form,10);
                LinearLayout card=group(), title=row();
                pad(card,14,12);
                String at=job.optString("due");
                title.addView(text("№ "+job.optInt("number")+(at.isEmpty() ? "" : " · "+at),17,INK,true),weight());
                title.addView(text(label(status),14,done ? MUTED : "pickup".equals(status) ? OK : BLUE,true));
                card.addView(title);
                gap(card,6);
                card.addView(text(job.optString("brief"),16,INK,false));
                gap(card,6);
                card.addView(text("Получено "+money(job.optLong("paid"))+" из "+money(job.optLong("price")),14,MUTED,false));
                if (live && !done) {
                    if (rest>0) card.addView(link("Принять оплату · "+money(rest),() -> {dialog.dismiss();edit(job);}));
                    if (!job.optBoolean("ready")) card.addView(button("Готов к выдаче",false,() -> {
                        if (a.editMarket(market,(data,x) -> SketchBook.require(x,key).put("ready",true))) refresh(dialog);
                    }));
                    else if (rest==0) card.addView(button("Выдать скетч",true,() ->
                            new MerchDialog.Builder(a).setTitle("Выдать № "+job.optInt("number")+"?")
                                    .setNegativeButton("Отмена",null).setPositiveButton("Выдать",(d,w) -> {
                                        Runnable deliver=() -> {
                                            if (a.editMarket(market,(data,x) -> SketchBook.deliver(x,key))) refresh(dialog);
                                        };
                                        if (m.has("teamId") && a.shared!=null && a.shared.sharedPickup(key,deliver)) return;
                                        deliver.run();
                                    }).show()));
                }
                form.addView(card);
            }
        }
        dialog.show();
    }

    private void edit(JSONObject job) {
        boolean add=job==null;
        String id=add ? TeamSales.id() : job.optString("id");
        LinearLayout form=page();
        EditText brief=add ? labeledField(form,"Что нарисовать","",false) : null;
        EditText due=add ? labeledField(form,"К какому времени","",false) : null;
        if (add) due.setHint("Например, к 16:30");
        EditText price=add ? labeledField(form,"Цена работы, ₽","",true) : null;
        String rest=add ? "" : java.math.BigDecimal.valueOf(job.optLong("price")-job.optLong("paid"),2).toPlainString();
        EditText paid=labeledField(form,add ? "Уже получено, ₽" : "Получено сейчас, ₽",rest,true);
        paid.setHint("Без предоплаты");
        Transfer recipient=new TransferUi(a).active();
        String[] options=recipient==null ? new String[]{"Перевод",CashRegister.CASH} :
                new String[]{"Перевод",CashRegister.QR,CashRegister.CASH};
        Choice method=choiceField(form,"Способ оплаты",options,options[0]);
        gap(form,14);
        form.addView(text("В выручку войдут только полученные деньги. Перед записью проверьте поступление.",14,MUTED,false));
        MerchDialog dialog=new MerchDialog.Builder(a).setTitle(add ? "Новый скетч" : "Оплата № "+job.optInt("number"))
                .setView(form).setPositiveButton(add ? "Добавить в очередь" : "Деньги получены",null).create();
        String saveLabel=add ? "Добавить в очередь" : "Деньги получены";
        method.onChange=() -> dialog.getButton(-1).setText(CashRegister.QR.equals(method.value()) ? "Показать QR" : saveLabel);
        dialog.getButton(-1).setOnClickListener(v -> {
            String amount=paid.getText().toString().trim();
            try {
                long n=amount.isEmpty() ? 0 : SaleBook.kopecks(amount);
                long total=add ? SaleBook.kopecks(price.getText().toString()) : job.optLong("price");
                String task=add ? brief.getText().toString().trim() : "";
                String time=add ? due.getText().toString().trim() : "";
                String payment=method.index()==0 ? CashRegister.TRANSFER : method.value();
                MarketStock.ensure(!add || !task.isEmpty(),"Опишите скетч");
                MarketStock.ensure(n<=total-(add ? 0 : job.optLong("paid")),"Проверьте сумму");
                Runnable save=() -> {
                    if (dialog.isShowing() && a.editMarket(market,(data,m) -> {
                        if (add) SketchBook.add(data,m,id,task,time,total,n,payment,System.currentTimeMillis());
                        else SketchBook.pay(data,m,id,n,payment,System.currentTimeMillis());
                    })) refresh(dialog);
                };
                if (CashRegister.QR.equals(payment)) {
                    MarketStock.ensure(recipient!=null && n>0,"Укажите сумму для QR");
                    new TransferUi(a).collect(recipient,n,save,() -> {});
                } else save.run();
            } catch (IllegalArgumentException | ArithmeticException problem) {toast(problem.getMessage());}
        });
        dialog.show();
    }
}
