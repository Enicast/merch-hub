package ru.merchhub.prototype;

import android.app.Dialog;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.text.InputType;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/** A cart lives independently of the catalog query. Only explicit confirmation changes stock. */
final class SaleScreen extends StoreUi {
    private JSONArray cart = new JSONArray();
    private final String marketId;
    private static final String[] PAYMENTS={CashRegister.CARD,CashRegister.CASH,CashRegister.TRANSFER};
    private String seller;
    private int paymentIndex;
    private boolean replacing;
    private String receiptId = UUID.randomUUID().toString();

    SaleScreen(MainActivity a, Bundle state) {
        this(a,state,"");
    }

    SaleScreen(MainActivity a, Bundle state, String id) {
        super(a);
        marketId=id;
        JSONObject market=SaleBook.find(a.items("markets"),id);
        seller=market==null ? "" : market.optString("seller");
        if (state == null) return;
        try {
            cart = new JSONArray(state.getString("cart","[]"));
            receiptId = state.getString("receiptId",receiptId);
            replacing=state.getBoolean("replacing");
            seller=state.getString("seller",seller);
            paymentIndex=state.getInt("payment");
        } catch (JSONException ignored) { cart = new JSONArray(); }
    }

    void save(Bundle state) {
        state.putString("cart",cart.toString());
        state.putString("receiptId",receiptId);
        state.putBoolean("replacing",replacing);
        state.putString("seller",seller);
        state.putInt("payment",paymentIndex);
    }

    boolean hasItems() { return cart.length()!=0 || replacing; }

    private void clear() {
        cart=new JSONArray();
        replacing=false;
        receiptId=UUID.randomUUID().toString();
    }

    int available(JSONObject p) {
        int n=a.sellable(p,marketId);
        if (!replacing) return n;
        JSONObject original=SaleBook.find(a.items("receipts"),receiptId);
        JSONObject line=original==null ? null : SaleBook.lineFor(original,p.optString("id"));
        return n+(line==null ? 0 : line.optInt("quantity"));
    }

    void correct(JSONObject check) {
        if (hasItems()) {toast("Сначала завершите открытый чек");return;}
        try {
            JSONArray lines=check.getJSONArray("lines");
            for (int i=0;i<lines.length();i++) {
                JSONObject line=lines.getJSONObject(i);
                cart.put(new JSONObject().put("id",line.getString("productId"))
                        .put("quantity",line.getInt("quantity")).put("priceKop",line.getLong("priceKop")));
            }
            receiptId=check.getString("id");
            replacing=true;
            paymentIndex=Math.max(0,java.util.Arrays.asList(PAYMENTS).indexOf(check.optString("payment")));
            seller=check.optString("seller");
            review();
        } catch (JSONException e) {clear();toast("Не удалось прочитать чек");}
    }

    void resumeCart(JSONObject draft) {
        if (hasItems()) {toast("Сначала отложите или завершите текущий чек");return;}
        try {
            cart=new JSONArray(draft.getJSONArray("cart").toString());
            receiptId=draft.getString("id");
            seller=draft.optString("seller");
            paymentIndex=Math.min(PAYMENTS.length-1,Math.max(0,draft.optInt("method")));
            review();
        } catch (JSONException e) {clear();toast("Не удалось открыть чек");}
    }

    void start(JSONObject p) {
        if (p!=null) {
            if (available(p)<=0) {toast("Товар недоступен для продажи");return;}
            try {
                String id = p.getString("id");
                JSONObject line = SaleBook.find(cart,id);
                if (line==null) cart.put(new JSONObject().put("id",id).put("quantity",1)
                        .put("priceKop",SaleBook.unitPrice(p)));
                else if (line.getInt("quantity")<available(p))
                    line.put("quantity",line.getInt("quantity")+1);
                else toast("Весь остаток уже в чеке");
            } catch (JSONException | ArithmeticException e) {toast("Проверьте цену товара");return;}
        }
        if (!hasItems()) {
            if (a.visible("products").length()==0) toast("Сначала добавьте товары");
            else toast("Нажмите + у товара, чтобы добавить его в чек");
            if (marketId.isEmpty()) a.selectTab("products");
            return;
        }
        review();
    }

    private void review() { new Checkout().show(); }

    /** The receipt stays open under its editors. Only the final action writes a sale. */
    private final class Checkout {
        private final SaleControls ui=new SaleControls(a);
        private final boolean event=!marketId.isEmpty();
        private final String current=receiptId;
        private final TransferUi transfer=new TransferUi(a);
        private final Transfer recipient=event && !replacing ? transfer.active() : null;
        private final LinearLayout content=column(), list=column(), methods=row(), cash=column();
        private final LinearLayout bills=row();
        private final Dialog dialog=sheet(content);
        private final ArrayList<SaleControls.Item> items=new ArrayList<>();
        private final Button confirm=button(replacing ? "Сохранить исправление" : "Записать продажу",true,this::submit);
        private final TextView count=text("",14,MUTED,false), total=text("",26,INK,true);
        private final TextView saving=text("",14,OK,true), change=text("",15,OK,true);
        private final TextView author=text("",14,BLUE,true), paid=text("",15,INK,true);
        private final TextView problem=text("",14,ORANGE,true);
        private final Button park=link("Отложить",this::park);
        private String received="";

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
                if (event) a.market.go("sell"); else a.showPage("products");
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
            LinearLayout controls=c.screenHeightDp>=650 && c.fontScale<=1.2f ? content : body;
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
            dialog.setOnDismissListener(d -> {
                if (current.equals(receiptId) && !hasItems()) clear();
                if (event) a.market.refreshCart();
                else a.refreshCart();
            });
            dialog.show();
        }

        private void payment(LinearLayout panel) {
            LinearLayout heading=row();
            heading.addView(text("Оплата",17,INK,true),weight());
            LinearLayout edit=row();
            edit.setMinimumHeight(dp(44));
            edit.addView(glyph("person",BLUE),size(18,18));
            gap(edit,5);
            author.setMaxWidth(dp(ui.compact ? 105 : 155));
            edit.addView(limit(author,1));
            gap(edit,4);
            edit.addView(glyph("right",BLUE),size(14,14));
            Runnable display=() -> {
                author.setText(seller.isEmpty() ? "Продавец" : seller);
                edit.setContentDescription(seller.isEmpty() ? "Указать продавца" : "Продавец · "+seller);
            };
            display.run();
            tap(edit,() -> ui.edit("Продавец","Имя, необязательно",seller,InputType.TYPE_CLASS_TEXT |
                    InputType.TYPE_TEXT_FLAG_CAP_WORDS,seller.isEmpty() ? null : "Убрать имя","",value -> {
                        seller=value;
                        display.run();
                    }));
            heading.addView(edit);
            panel.addView(heading);
            gap(panel,3);
            panel.addView(methods);
            ui.methods(methods,PAYMENTS,paymentIndex,this::select);
            panel.addView(cash);
            gap(cash,10);
            LinearLayout receivedRow=row();
            receivedRow.setMinimumHeight(dp(46));
            receivedRow.setBackground(a.shape(CARD,0,14));
            pad(receivedRow,12,6);
            receivedRow.addView(paid,weight());
            gap(receivedRow,6);
            receivedRow.addView(glyph("edit",BLUE),size(17,17));
            tap(receivedRow,() -> ui.edit("Наличные","Получено от покупателя, ₽",received,
                    InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                    "Без сдачи","",value -> {
                        if (!value.isEmpty()) SaleBook.kopecks(value);
                        received=value;
                        calculate();
                    }));
            cash.addView(receivedRow);
            gap(cash,6);
            for (String value:new String[]{"500","1000","2000","5000"}) {
                if (bills.getChildCount()>0) gap(bills,6);
                Button bill=link(value,() -> {received=value;calculate();});
                bill.setTag(SaleBook.kopecks(value));
                bill.setContentDescription("Получено "+value+" ₽");
                bills.addView(bill,weight());
            }
            cash.addView(bills);
            gap(cash,6);
            cash.addView(change);
        }

        private boolean isTransfer() {
            return event && !replacing && CashRegister.TRANSFER.equals(PAYMENTS[paymentIndex]);
        }

        private void select(int chosen) {
            if (paymentIndex!=chosen) {
                paymentIndex=chosen;
                received="";
                ui.methods(methods,PAYMENTS,paymentIndex,this::select);
                calculate();
                if (cash.getVisibility()==View.VISIBLE) cash.post(() ->
                        cash.requestRectangleOnScreen(new android.graphics.Rect(0,0,cash.getWidth(),cash.getHeight()),false));
            }
            if (recipient!=null && isTransfer() && confirm.isEnabled()) confirm.performClick();
        }

        private void draw() {
            list.removeAllViews();
            items.clear();
            for (int i=0;i<cart.length();i++) {
                JSONObject line=cart.optJSONObject(i);
                JSONObject p=SaleBook.find(a.items("products"),line.optString("id"));
                if (p==null) {cart.remove(i--);continue;}
                int index=i;
                SaleControls.Item item=ui.new Item(p,line,available(p),this::calculate,() -> {
                    if (cart.length()==1 && (replacing || parked())) {askClear();return;}
                    cart.remove(index);
                    if (cart.length()==0) dialog.dismiss();
                    else draw();
                });
                if (i>0) gap(list,10);
                items.add(item);
                list.addView(item.card);
            }
            if (cart.length()==0) list.addView(text("В чеке пока нет товаров",16,MUTED,false));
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
            if (!replacing) confirm.setText(isTransfer() ?
                    (recipient==null ? "Подтвердить перевод" : "Показать QR") : "Записать продажу");
            boolean isCash=event && CashRegister.CASH.equals(PAYMENTS[paymentIndex]);
            cash.setVisibility(isCash ? View.VISIBLE : View.GONE);
            saving.setVisibility(View.GONE);
            problem.setVisibility(View.GONE);
            change.setText("");

            boolean canPay=false, canPark=false;
            try {
                MarketOffers.Quote offer=MarketOffers.quote(cart,SaleBook.find(a.items("markets"),marketId));
                for (int i=0;i<items.size();i++) items.get(i).amount(offer.discounts[i]);
                total.setText(a.money(offer.total/100d));
                if (offer.saving>0) {
                    saving.setText(a.getString(R.string.sale_total_discount,a.money(offer.saving/100d)));
                    saving.setVisibility(View.VISIBLE);
                }
                long delta=isCash ? CashRegister.change(offer.total,received) : 0;
                if (isCash) {
                    long tendered=offer.total+delta;
                    paid.setText(received.isEmpty() ? "Указать полученную сумму" :
                            a.getString(R.string.sale_received,a.money(tendered/100d)));
                    for (int i=0;i<bills.getChildCount();i++) {
                        View v=bills.getChildAt(i);
                        if (!(v instanceof Button)) continue;
                        Button b=(Button)v;
                        boolean selected=!received.isEmpty() && (Long)b.getTag()==tendered;
                        b.setSelected(selected);
                        b.setTextColor(selected ? ON_ACCENT : BLUE);
                        b.setBackground(a.shape(selected ? BLUE : TINT,0,13));
                    }
                    change.setTextColor(delta<0 ? ORANGE : OK);
                    change.setText(delta==0 ? "Без сдачи" :
                            a.getString(delta>0 ? R.string.sale_change : R.string.sale_shortfall,a.money(Math.abs(delta)/100d)));
                }
                canPark=!items.isEmpty();
                canPay=canPark && valid && delta>=0;
                if (!valid) {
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

        private boolean parked() {
            return event && SaleBook.find(MarketDrafts.list(a.market.current()),receiptId)!=null;
        }

        private void askClear() {
            new MerchDialog.Builder(a).setTitle(replacing ? "Отменить исправление?" : "Очистить чек?")
                    .setMessage(replacing ? "Записанная продажа останется без изменений." :
                            parked() ? "Отложенный чек будет удалён." : "Все товары будут убраны из чека.")
                    .setNegativeButton("Назад",null)
                    .setPositiveButton(replacing ? "Отменить правку" : "Очистить",(d,w) -> {
                        if (!current.equals(receiptId)) return;
                        if (parked() && !a.editMarket(marketId,(data,m) -> MarketDrafts.remove(m,current))) return;
                        boolean correction=replacing;
                        clear();
                        dialog.dismiss();
                        a.market.go(correction ? "receipts" : "sell");
                    }).show();
        }

        private void park() {
            if (!dialog.isShowing() || !current.equals(receiptId)) return;
            if (a.editMarket(marketId,(data,m) -> MarketDrafts.park(m,current,cart,paymentIndex,seller))) {
                clear();
                dialog.dismiss();
                a.market.go("sell");
                toast("Чек отложен. Товар спишется при оплате.");
            }
        }

        private void finish() {
            if (!dialog.isShowing() || !current.equals(receiptId)) return;
            confirm.setEnabled(false);
            if (!a.checkout(receiptId,marketId,cart,event ? PAYMENTS[paymentIndex] : "",seller,replacing)) {
                calculate();
                return;
            }
            boolean corrected=replacing;
            clear();
            dialog.dismiss();
            if (event) a.market.go(corrected ? "receipts" : "sell"); else a.showPage("home");
            toast(corrected ? "Чек исправлен" : "Продажа записана");
        }

        private void submit() {
            if (!confirm.isEnabled() || !dialog.isShowing() || !current.equals(receiptId)) return;
            if (!isTransfer()) {finish();return;}
            confirm.setEnabled(false);
            try {
                long due=MarketOffers.quote(cart,a.market.current()).total;
                String lines=cart.toString();
                transfer.collect(recipient,due,() -> {
                    try {
                        if (lines.equals(cart.toString()) && due==MarketOffers.quote(cart,a.market.current()).total) {
                            finish();
                            return;
                        }
                    } catch (Exception ignored) { /* Check changes before committing. */ }
                    toast("Чек изменился. Проверьте сумму");
                },this::calculate);
            } catch (Exception ex) {calculate();toast("Проверьте чек");}
        }
    }

    void history(JSONObject product) { history(product,null); }
    void history(JSONObject product, JSONObject market) { history(product,market,null); }
    void todayHistory() { history(null,null,a.dateAfter(0)); }
    private void history(JSONObject product, JSONObject market, String day) {
        LinearLayout body = column();
        pad(body,16,14);
        Dialog dialog = sheet(body);
        body.addView(heading(day==null ? "История продаж" : "Продажи сегодня",null,link("Готово",dialog::dismiss)));
        gap(body,10);
        LinearLayout list = column();
        JSONArray receipts = a.items("receipts");
        SimpleDateFormat date = new SimpleDateFormat("d MMM yyyy · HH:mm",new Locale("ru"));
        for (int i=receipts.length()-1;i>=0;i--) {
            JSONObject receipt = receipts.optJSONObject(i);
            if (receipt==null || Archive.hidden(receipt) || receipt.optBoolean("void") || (market!=null && !market.optString("id").equals(receipt.optString("marketId")))) continue;
            if (day!=null && !day.equals(receipt.optString("date"))) continue;
            JSONArray lines = receipt.optJSONArray("lines");
            if (lines==null) continue;
            LinearLayout panel = group();
            double sum=0;
            for (int j=0;j<lines.length();j++) {
                JSONObject line = lines.optJSONObject(j);
                if (line==null || (product!=null && !product.optString("id").equals(line.optString("productId")))) continue;
                int n = line.optInt("quantity");
                double price = line.optLong("priceKop")/100.0;
                sum+=MarketOffers.paid(line)/100d;
                metric(panel,line.optString("name"),line.optLong("discountKop")>0 ?
                        n+" шт. · "+a.money(MarketOffers.paid(line)/100d) : n+" × "+a.money(price),INK);
            }
            if (product==null && receipt.has("sketchId")) {
                sum=receipt.optLong("totalKop")/100d;
                metric(panel,"Скетч № "+receipt.optInt("sketchNumber"),receipt.optString("payment"),INK);
            }
            if (panel.getChildCount()==0) continue;
            JSONObject venue = SaleBook.find(a.items("markets"),receipt.optString("marketId"));
            if (venue!=null) metric(panel,"Маркет",venue.optString("name"),INK);
            else if (receipt.has("venue")) metric(panel,"Маркет",receipt.optString("venue"),INK);
            metric(panel,date.format(new Date(receipt.optLong("time"))),a.money(sum),BLUE);
            if (venue==null) panel.addView(a.archive.remove("receipts",receipt,() -> {
                dialog.dismiss();
                a.showPage("more");
            }),size(FULL,FIT));
            list.addView(panel);
            gap(list,10);
        }
        if (day!=null) {
            JSONArray venues = a.items("markets");
            for (int i=0;i<venues.length();i++) {
                JSONObject m = venues.optJSONObject(i);
                if (m!=null && day.equals(m.optString("date")) && m.optBoolean("salesDone")
                        && m.optInt("receiptCount")==0) {
                    LinearLayout summary = group();
                    metric(summary,m.optString("name")+" · общий итог",a.money(m.optDouble("revenue",0)),BLUE);
                    list.addView(summary);
                }
            }
        }
        if (list.getChildCount()==0) list.addView(text("Записанных чеков пока нет",16,MUTED,false));
        body.addView(scroll(list),new LinearLayout.LayoutParams(FULL,FIT,1));
        dialog.show();
    }
}
