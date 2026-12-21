package ru.merchhub.prototype;

import android.app.Dialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;

/** One receipt layout for the local register and both roles in a team. */
abstract class SaleSheet extends StoreUi {
    static final String[] PAYMENTS=CashRegister.METHODS;
    enum Mode { DIRECT, MARKET, CORRECTION, TEAM }
    private final SaleControls ui;
    private final boolean event,replacing,shared;
    private final JSONArray lines;
    private Transfer recipient;
    private MerchDialog transferDialog;
    private String cashier;
    private int method;
    private boolean collecting;

    SaleSheet(MainActivity a,JSONArray lines,Mode mode,int method,CashRegister.Tender tender,String cashier,Transfer recipient) {
        super(a);
        this.lines=lines;
        this.method=CashRegister.restored(method,recipient!=null,mode==Mode.CORRECTION);
        amounts=tender;
        if (this.method!=1) amounts.clear();
        if (amounts.rest==3 && recipient==null && mode!=Mode.CORRECTION) amounts.rest=2;
        this.cashier=cashier;
        this.recipient=recipient;
        event=mode!=Mode.DIRECT;
        replacing=mode==Mode.CORRECTION;
        shared=mode==Mode.TEAM;
        ui=new SaleControls(a);
        confirm=button(replacing ? "Сохранить исправление" : "Записать продажу",true,this::submit);
    }

    abstract JSONObject market();
    abstract JSONObject product(String id);
    abstract int stock(String id);
    abstract boolean current();
    abstract boolean parked();
    abstract void discard();
    abstract void park();
    abstract void finish(MarketOffers.Quote offer) throws JSONException;
    abstract void closed();
    abstract void paymentChanged(int method,String seller);
    String photo(JSONObject p) {return p.optString("photoFile");}
    boolean ready() {return true;}
    boolean canTransfer() {return true;}
    void addProduct() {}
    final String paymentMethod() {return event ? PAYMENTS[amounts.rest==0 ? method : amounts.rest] : "";}

    private final LinearLayout content=column(), list=column(), methods=row(), cash=column();
    private final ArrayList<Button> bills=new ArrayList<>();
    final Dialog dialog=sheet(content);
    private final ArrayList<SaleControls.Item> items=new ArrayList<>();
    private final Button confirm;
    private final TextView count=text("",14,MUTED,false), total=text("",26,INK,true);
    private final TextView saving=text("",14,OK,true), change=text("",15,OK,true);
    private final TextView author=text("",14,BLUE,true), paid=text("",15,INK,true);
    private final TextView problem=text("",14,ORANGE,true);
    private final Button park=link("Отложить",() -> {if (current() && dialog.isShowing()) park();});
    private final CashRegister.Tender amounts;
    private final LinearLayout balance=row();
    private final Button manual=link("Остаток переводом",() -> split(2));
    private final Button code=link("QR",() -> split(3));

    void show() {
        pad(content,ui.compact ? 12 : 16,14);
        LinearLayout top=row();
        top.addView(text(replacing ? "Исправить чек" : "Новая продажа",ui.compact ? 20 : 22,INK,true),weight());
        if (event && !replacing) {
            park.setBackground(a.shape(TINT,0,22));
            pad(park,ui.compact ? 9 : 13,6);
            top.addView(park);
            gap(top,8);
        }
        LinearLayout close=ui.iconButton("close","Закрыть чек",dialog::dismiss);
        close.setBackground(a.shape(CARD,0,24));
        top.addView(close,size(44,44));
        content.addView(top);
        gap(content,14);

        LinearLayout body=column();
        body.addView(list);
        LinearLayout actions=row();
        LinearLayout add=ui.action("plus","Добавить товар",BLUE,() -> {
            dialog.dismiss();
            addProduct();
        });
        actions.addView(add);
        actions.addView(new View(a),weight());
        if (event) {
            Button reset=link(replacing ? "Отменить правку" : "Очистить",this::askClear);
            reset.setContentDescription(replacing ? "Отменить исправление" : "Очистить чек");
            reset.setTextColor(MUTED);
            actions.addView(reset);
        }
        body.addView(actions);
        content.addView(scroll(body),new LinearLayout.LayoutParams(FULL,FIT,1));

        // Keep payment in reach with long carts. Short windows and large text need more scroll room.
        android.content.res.Configuration c=a.getResources().getConfiguration();
        LinearLayout controls=c.screenHeightDp>=710 && c.fontScale<=1.2f ? content : body;
        if (event) payment(controls);
        else controls.addView(text("Продажа вне маркета",14,MUTED,false));
        gap(content,12);
        divider(content,0);
        gap(content,10);
        content.addView(problem);
        content.addView(saving);
        LinearLayout summary=row();
        summary.setMinimumHeight(dp(42));
        summary.addView(text("Итого",18,INK,true));
        gap(summary,8);
        summary.addView(count,weight());
        total.setGravity(Gravity.END);
        total.setMaxWidth(dp(ui.compact ? 166 : 210));
        summary.addView(total);
        content.addView(summary);
        gap(content,8);
        confirm.setMinimumHeight(dp(54));
        confirm.setTextSize(17);
        content.addView(confirm,size(FULL,FIT));
        draw();
        content.setFocusableInTouchMode(true);
        content.requestFocus();
        dialog.setOnDismissListener(d -> closed());
        dialog.show();
    }

    private void payment(LinearLayout panel) {
        LinearLayout heading=row();
        heading.addView(text("Оплата",17,INK,true),weight());
        LinearLayout edit=row();
        edit.setMinimumHeight(dp(44));
        edit.addView(glyph("person",shared ? MUTED : BLUE),size(18,18));
        gap(edit,5);
        author.setMaxWidth(dp(ui.compact ? 105 : 155));
        edit.addView(limit(author,1));
        if (shared) {
            author.setTextColor(MUTED);
            author.setText(cashier);
            edit.setContentDescription("Продавец · "+cashier);
        } else {
            gap(edit,4);
            edit.addView(glyph("right",BLUE),size(14,14));
            Runnable display=() -> {
                author.setText(cashier.isEmpty() ? "Продавец" : cashier);
                edit.setContentDescription(cashier.isEmpty() ? "Указать продавца" : "Продавец · "+cashier);
            };
            display.run();
            tap(edit,() -> ui.edit("Продавец","Имя, необязательно",cashier,InputType.TYPE_CLASS_TEXT |
                    InputType.TYPE_TEXT_FLAG_CAP_WORDS,cashier.isEmpty() ? null : "Убрать имя","",value -> {
                        cashier=value;
                        paymentChanged(method,cashier);
                        display.run();
                    }));
        }
        heading.addView(edit);
        panel.addView(heading);
        gap(panel,3);
        if (replacing && (method==0 || method==3 && recipient==null))
            panel.addView(text("В исходном чеке · "+PAYMENTS[method]+". Оставьте без выбора, чтобы сохранить.",13,MUTED,false));
        panel.addView(methods);
        ui.methods(methods,recipient!=null,method,this::select);
        panel.addView(cash);
        gap(cash,10);
        LinearLayout receivedRow=row();
        receivedRow.setMinimumHeight(dp(46));
        receivedRow.setBackground(a.shape(CARD,0,14));
        pad(receivedRow,12,6);
        receivedRow.addView(paid,weight());
        gap(receivedRow,6);
        receivedRow.addView(glyph("edit",BLUE),size(17,17));
        tap(receivedRow,() -> ui.edit("Наличные","Получено от покупателя, ₽",amounts.received,
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                "Без сдачи","",value -> {
                    if (!value.isEmpty()) SaleBook.kopecks(value);
                    amounts.received=value;
                    calculate();
                }));
        cash.addView(receivedRow);
        gap(cash,6);
        for (String[] values:new String[][]{{"50","100","500"},{"1000","2000","5000"}}) {
            if (!bills.isEmpty()) gap(cash,6);
            LinearLayout group=row();
            for (String value:values) {
                if (group.getChildCount()>0) gap(group,6);
                Button bill=link(value,() -> {amounts.received=value;calculate();});
                bill.setTag(SaleBook.kopecks(value));
                bill.setContentDescription("Получено "+value+" ₽");
                bills.add(bill);
                group.addView(bill,weight());
            }
            cash.addView(group);
        }
        gap(cash,6);
        cash.addView(change);
        balance.addView(manual,weight());
        gap(balance,6);
        code.setContentDescription("QR на остаток");
        balance.addView(code,size(62,FIT));
        cash.addView(balance);
    }

    private void split(int mode) {
        if (collecting || !current() || mode==3 && recipient==null) return;
        amounts.rest=amounts.rest==mode ? 0 : mode;
        calculate();
        if (amounts.rest!=0 && !replacing && confirm.isEnabled()) confirm.performClick();
    }

    private void showBalance(long totalKop,long tendered,long delta) {
        boolean partial=delta<0 && tendered>0;
        if (!partial) amounts.rest=0;
        balance.setVisibility(partial ? View.VISIBLE : View.GONE);
        code.setVisibility(recipient==null ? View.GONE : View.VISIBLE);
        manual.setSelected(amounts.rest==2);
        code.setSelected(amounts.rest==3);
        manual.setText(amounts.rest==2 ? "Только наличные" : "Остаток переводом");
        code.setBackground(a.shape(amounts.rest==3 ? BLUE : TINT,0,14));
        code.setTextColor(amounts.rest==3 ? ON_ACCENT : BLUE);
        change.setTextColor(delta<0 && amounts.rest==0 ? ORANGE : OK);
        if (amounts.rest!=0) {
            change.setText(a.getString(R.string.sale_parts,a.money(tendered/100d),
                    TransferUi.label(paymentMethod()),a.money(-delta/100d)));
        } else change.setText(delta==0 ? "Без сдачи" : delta>0 ?
                a.getString(R.string.sale_change,a.money(delta/100d)) :
                a.getString(R.string.sale_shortfall,a.money(-delta/100d),a.money(totalKop/100d)));
    }

    private boolean isTransfer() {
        return event && !replacing && CashRegister.bank(paymentMethod());
    }

    final void updateRecipient(Transfer next) {
        if (Transfer.same(recipient,next)) return;
        recipient=next;
        if (method==3 || amounts.rest==3) {
            if (transferDialog!=null && transferDialog.isShowing()) transferDialog.dismiss();
            if (method==3) method=2; else amounts.rest=2;
            paymentChanged(method,cashier);
            toast("Автор изменил настройки QR. Проверьте способ оплаты");
        }
        ui.methods(methods,next!=null,method,this::select);
        calculate();
    }

    private void select(int chosen) {
        if (chosen==1 && method==1 && amounts.rest!=0) {
            amounts.rest=0;
            calculate();
            return;
        }
        if (method!=chosen) {
            method=chosen;
            paymentChanged(method,cashier);
            amounts.clear();
            ui.methods(methods,recipient!=null,method,this::select);
            calculate();
            if (cash.getVisibility()==View.VISIBLE) cash.post(() ->
                    cash.requestRectangleOnScreen(new android.graphics.Rect(0,0,cash.getWidth(),cash.getHeight()),false));
        }
        if (method==3 && recipient!=null && isTransfer() && confirm.isEnabled()) confirm.performClick();
    }

    private void draw() {
        list.removeAllViews();
        items.clear();
        for (int i=0;i<lines.length();i++) {
            JSONObject line=lines.optJSONObject(i);
            JSONObject p=product(line.optString("id"));
            if (p==null) {lines.remove(i--);continue;}
            int index=i;
            SaleControls.Item item=ui.new Item(p,line,photo(p),!shared,this::calculate,() -> {
                if (lines.length()==1 && (replacing || parked())) {askClear();return;}
                lines.remove(index);
                if (lines.length()==0) dialog.dismiss();
                else draw();
            });
            if (i>0) gap(list,10);
            items.add(item);
            list.addView(item.card);
        }
        if (lines.length()==0) list.addView(text("В чеке пока нет товаров",16,MUTED,false));
        refreshStock();
    }

    final void refreshStock() {
        for (SaleControls.Item item:items) item.setAvailable(stock(item.line.optString("id")));
        calculate();
    }

    private void calculate() {
        boolean valid=true;
        long units=0;
        for (SaleControls.Item item:items) {
            valid &= item.refresh();
            units+=item.line.optInt("quantity");
        }
        count.setText(a.getString(R.string.sale_units,units));
        boolean isCash=event && CashRegister.CASH.equals(PAYMENTS[method]);
        cash.setVisibility(isCash ? View.VISIBLE : View.GONE);
        saving.setVisibility(View.GONE);
        problem.setVisibility(View.GONE);
        change.setText("");

        boolean canPay=false, canPark=false;
        try {
            MarketOffers.Quote offer=MarketOffers.quote(lines,market());
            for (int i=0;i<items.size();i++) items.get(i).amount(offer.discounts[i]);
            total.setText(a.money(offer.total/100d));
            if (offer.saving>0) {
                saving.setText(a.getString(R.string.sale_total_discount,a.money(offer.saving/100d)));
                saving.setVisibility(View.VISIBLE);
            }
            long delta=isCash ? CashRegister.change(offer.total,amounts.received) : 0;
            if (isCash) {
                long tendered=offer.total+delta;
                paid.setText(amounts.received.isEmpty() ? "Указать полученную сумму" :
                        a.getString(R.string.sale_received,a.money(tendered/100d)));
                for (Button b:bills) {
                    boolean selected=!amounts.received.isEmpty() && (Long)b.getTag()==tendered;
                    b.setSelected(selected);
                    b.setTextColor(selected ? ON_ACCENT : BLUE);
                    b.setBackground(a.shape(selected ? BLUE : TINT,0,13));
                }
                showBalance(offer.total,tendered,delta);
            }
            boolean open=ready();
            canPark=!items.isEmpty() && open && !collecting;
            canPay=canPark && valid;
            if (!replacing) confirm.setText(isTransfer() ?
                    (CashRegister.QR.equals(paymentMethod()) ? "Показать QR" : "Подтвердить перевод") : "Записать продажу");
            if (!open) {
                problem.setText("Продажи недоступны. Проверьте смену");
                problem.setVisibility(View.VISIBLE);
            } else if (!valid) {
                problem.setText("Количество превышает доступный остаток");
                problem.setVisibility(View.VISIBLE);
            }
        } catch (ArithmeticException | IllegalArgumentException | JSONException ex) {
            for (SaleControls.Item item:items) item.amount(-1);
            total.setText("—");
            problem.setText("Проверьте цены и количество");
            problem.setVisibility(View.VISIBLE);
        }
        park.setEnabled(canPark);
        park.setAlpha(canPark ? 1f : .45f);
        confirm.setEnabled(canPay);
        confirm.setAlpha(canPay ? 1f : .45f);
    }

    private void askClear() {
        new MerchDialog.Builder(a).setTitle(replacing ? "Отменить исправление?" : "Очистить чек?")
                .setMessage(replacing ? "Записанная продажа останется без изменений." :
                        parked() ? "Отложенный чек будет удалён." : "Все товары будут убраны из чека.")
                .setNegativeButton("Назад",null)
                .setPositiveButton(replacing ? "Отменить правку" : "Очистить",(d,w) -> {
                    if (current() && dialog.isShowing()) discard();
                }).show();
    }

    private void submit() {
        if (!confirm.isEnabled() || !dialog.isShowing() || !current() || collecting) return;
        confirm.setEnabled(false);
        try {
            MarketOffers.Quote offer=MarketOffers.quote(lines,market());
            if (!isTransfer()) {
                finish(offer);
                if (dialog.isShowing()) calculate();
                return;
            }
            if (!canTransfer()) {
                toast("Проверьте остатки и цены в чеке");
                calculate();
                return;
            }
            String snapshot=lines.toString();
            collecting=true;
            long cashKop=amounts.part();
            String methodSnapshot=paymentMethod();
            transferDialog=new TransferUi(a).collect(CashRegister.QR.equals(methodSnapshot) ? recipient : null,
                    offer.total-cashKop,cashKop,() -> {
                if (!current() || !dialog.isShowing()) return;
                try {
                    if (snapshot.equals(lines.toString()) && offer.total==MarketOffers.quote(lines,market()).total
                            && cashKop==amounts.part() && methodSnapshot.equals(paymentMethod())) {
                        finish(offer);
                        return;
                    }
                    toast("Чек изменился. Проверьте сумму");
                } catch (JSONException | IllegalArgumentException | ArithmeticException ex) {toast("Проверьте чек");}
            },() -> {
                collecting=false;
                if (dialog.isShowing()) calculate();
            });
        } catch (JSONException | IllegalArgumentException | ArithmeticException ex) {
            collecting=false;
            calculate();
            toast("Проверьте чек");
        }
    }
}
