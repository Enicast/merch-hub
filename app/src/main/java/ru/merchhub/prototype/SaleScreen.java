package ru.merchhub.prototype;

import android.app.Dialog;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/** A cart lives independently of the catalog query. Only explicit confirmation changes stock. */
final class SaleScreen extends StoreUi {
    private JSONArray cart = new JSONArray();
    private final String marketId;
    private static final String[] PAYMENTS={"Карта","Наличные","СБП"};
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

    private void review() {
        LinearLayout content = column();
        pad(content,16,14);
        Dialog dialog = sheet(content);
        LinearLayout top = row();
        boolean event=!marketId.isEmpty();
        top.addView(text(replacing ? "Исправить чек" : "Новая продажа",22,INK,true),weight());
        top.addView(link("Закрыть",dialog::dismiss));
        content.addView(top);
        gap(content,8);
        LinearLayout list = column();
        content.addView(scroll(list),new LinearLayout.LayoutParams(FULL,FIT,1));
        EditText author=new EditText(a);
        if (event) {
            LinearLayout payment=group(), methods=row();
            pad(methods,4,4);
            for (int i=0;i<PAYMENTS.length;i++) {
                int chosen=i;
                boolean on=i==paymentIndex;
                Button method=on ? button(PAYMENTS[i],false,null) : link(PAYMENTS[i],null);
                method.setSelected(on);
                method.setTextSize(14);
                method.setTextColor(on ? BLUE : MUTED);
                pad(method,2,6);
                tap(method,() -> {
                    paymentIndex=chosen;
                    for (int j=0;j<methods.getChildCount();j++) {
                        Button b=(Button)methods.getChildAt(j);
                        b.setSelected(j==chosen);
                        b.setTextColor(j==chosen ? BLUE : MUTED);
                        b.setBackground(a.shape(j==chosen ? TINT : CARD,0,14));
                    }
                });
                methods.addView(method,weight());
            }
            payment.addView(methods);
            content.addView(payment);
            author.setSingleLine(true);
            author.setHint("Продавец");
            author.setContentDescription("Имя продавца, необязательно");
            author.setText(seller);
            author.setTextColor(INK);
            author.setTextSize(15);
            content.addView(author);
        } else {
            content.addView(text("Продажа вне маркета",14,MUTED,false));
        }
        TextView total = text("",20,INK,true);
        pad(total,4,12);
        content.addView(total);
        Button confirm = button(replacing ? "Сохранить исправление" : "Записать продажу",true,null);
        content.addView(confirm,size(FULL,FIT));
        Runnable calculate = () -> {
            try {
                long sum=0, items=0;
                for (int i=0;i<cart.length();i++) {
                    JSONObject line = cart.getJSONObject(i);
                    items+=line.getInt("quantity");
                    sum = Math.addExact(sum,Math.multiplyExact(line.getLong("priceKop"),(long)line.getInt("quantity")));
                }
                total.setText(items+" шт.   ·   "+a.money(sum/100.0));
                confirm.setEnabled(cart.length()>0);
            } catch (ArithmeticException | JSONException error) {
                confirm.setEnabled(false);
                total.setText("Проверьте сумму");
            }
        };
        Runnable draw = new Runnable() {
            @Override public void run() {
                list.removeAllViews();
                LinearLayout lines = group();
                list.addView(lines);
                for (int i=0;i<cart.length();i++) {
                    int pos = i;
                    JSONObject line = cart.optJSONObject(i);
                    JSONObject p = SaleBook.find(a.items("products"),line.optString("id"));
                    if (p==null) { cart.remove(i--); continue; }
                    if (i>0) divider(lines,14);
                    LinearLayout block = column();
                    pad(block,12,10);
                    LinearLayout name = row();
                    name.addView(a.photo(p,48),size(48,48));
                    gap(name,10);
                    LinearLayout caption = column();
                    caption.addView(text(p.optString("name"),16,INK,true));
                    caption.addView(text("Доступно "+available(p)+" шт. · "+a.money(p.optDouble("price",0)),13,MUTED,false));
                    name.addView(caption,weight());
                    Button remove = link("×",() -> {cart.remove(pos);run();});
                    remove.setTextSize(22);
                    remove.setContentDescription("Убрать из чека · "+p.optString("name"));
                    name.addView(remove,size(44,44));
                    block.addView(name);
                    LinearLayout control = row();
                    EditText price = new EditText(a);
                    price.setTextSize(16);
                    price.setTextColor(BLUE);
                    price.setSingleLine(true);
                    price.setContentDescription("Цена за штуку · "+p.optString("name"));
                    price.setInputType(android.text.InputType.TYPE_CLASS_NUMBER |
                            android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
                    price.setText(line.has("priceKop") ? java.math.BigDecimal.valueOf(line.optLong("priceKop"),2)
                            .stripTrailingZeros().toPlainString() : "");
                    price.setHint("Цена");
                    price.setSelectAllOnFocus(true);
                    price.addTextChangedListener(new android.text.TextWatcher() {
                        public void beforeTextChanged(CharSequence t,int i,int count,int after) {}
                        public void onTextChanged(CharSequence t,int i,int before,int count) {}
                        public void afterTextChanged(android.text.Editable t) {
                            try {
                                line.put("priceKop",SaleBook.kopecks(t.toString()));
                                price.setError(null);
                            } catch (IllegalArgumentException | JSONException ex) {
                                line.remove("priceKop");
                                price.setError("Проверьте цену");
                            }
                            calculate.run();
                        }
                    });
                    control.addView(price,weight());
                    control.addView(text("₽ / шт.",13,MUTED,false));
                    gap(control,8);
                    Button minus=link("−",null), plus=link("+",null);
                    TextView quantity=text("",16,INK,true);
                    int left=available(p);
                    Runnable refresh=() -> {
                        int n=line.optInt("quantity");
                        quantity.setText(String.valueOf(n));
                        minus.setEnabled(n>1);
                        plus.setEnabled(n<left);
                        calculate.run();
                    };
                    RepeatPress.bind(minus,() -> change(line,-1,refresh));
                    RepeatPress.bind(plus,() -> change(line,1,refresh));
                    refresh.run();
                    if (line.optInt("quantity")>left) caption.addView(text("Проверьте остаток",13,ORANGE,true));
                    minus.setContentDescription("Уменьшить количество · "+p.optString("name"));
                    plus.setContentDescription("Увеличить количество · "+p.optString("name"));
                    minus.setTextSize(22); plus.setTextSize(22);
                    control.addView(minus,size(44,44));
                    control.addView(quantity);
                    control.addView(plus,size(44,44));
                    block.addView(control);
                    lines.addView(block);
                }
                list.addView(link("+ Добавить товар",() -> {
                    dialog.dismiss();
                    if (event) a.market.go("sell"); else a.showPage("products");
                }),size(FULL,FIT));
                if (event) list.addView(link(replacing ? "Отменить исправление" : "Очистить чек",() -> {
                    boolean correction=replacing;
                    clear();
                    dialog.dismiss();
                    if (correction) a.market.go("receipts");
                }),size(FULL,FIT));
                calculate.run();
            }
        };
        draw.run();
        content.setFocusableInTouchMode(true);
        content.requestFocus();
        Runnable readOptions=() -> {
            if (event) {
                seller=author.getText().toString().trim();
            }
        };
        dialog.setOnDismissListener(d -> {
            readOptions.run();
            if (!hasItems()) clear();
            if (event) a.market.refreshCart();
            else a.refreshCart();
        });
        tap(confirm,() -> {
            confirm.setEnabled(false);
            readOptions.run();
            if (!a.checkout(receiptId,marketId,cart,event ? PAYMENTS[paymentIndex] : "",seller,replacing)) {
                confirm.setEnabled(true);
                return;
            }
            boolean corrected=replacing;
            clear();
            dialog.dismiss();
            if (event) a.market.go(corrected ? "receipts" : "sell"); else a.showPage("home");
            toast(corrected ? "Чек исправлен" : "Продажа записана");
        });
        dialog.show();
    }

    private void change(JSONObject line,int delta,Runnable redraw) {
        try {
            if (!line.has("priceKop")) {toast("Укажите цену");return;}
            line.put("quantity",line.optInt("quantity")+delta);
            redraw.run();
        } catch (JSONException error) {toast("Проверьте количество");}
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
                sum += n*price;
                metric(panel,line.optString("name"),n+" × "+a.money(price),INK);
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
