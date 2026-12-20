package ru.merchhub.prototype;

import android.app.Dialog;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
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
    private String marketId;
    private String receiptId = UUID.randomUUID().toString();

    SaleScreen(MainActivity a, Bundle state) {
        super(a);
        if (state == null) return;
        try {
            cart = new JSONArray(state.getString("cart","[]"));
            receiptId = state.getString("receiptId",receiptId);
            marketId = state.getString("saleMarket");
        } catch (JSONException ignored) { cart = new JSONArray(); }
    }

    void save(Bundle state) {
        state.putString("cart",cart.toString());
        state.putString("receiptId",receiptId);
        state.putString("saleMarket",marketId);
    }

    boolean hasItems() { return cart.length()!=0; }

    void start(JSONObject p) {
        if (p!=null) {
            if (!SaleBook.available(p)) {toast("Товар недоступен для продажи");return;}
            try {
                String id = p.getString("id");
                JSONObject line = SaleBook.find(cart,id);
                if (line==null) cart.put(new JSONObject().put("id",id).put("quantity",1)
                        .put("priceKop",SaleBook.unitPrice(p)));
                else if (line.getInt("quantity")<p.optInt("stock"))
                    line.put("quantity",line.getInt("quantity")+1);
                else toast("Весь остаток уже в чеке");
            } catch (JSONException | ArithmeticException e) {toast("Проверьте цену товара");return;}
        }
        if (!hasItems()) {
            if (a.items("products").length()==0) toast("Сначала добавьте товары");
            else toast("Нажмите + у товара, чтобы добавить его в чек");
            a.selectTab("products");
            return;
        }
        review();
    }

    private void review() {
        LinearLayout content = column();
        pad(content,16,14);
        Dialog dialog = sheet(content);
        LinearLayout top = row();
        top.addView(text("Новая продажа",24,INK,true),weight());
        top.addView(link("Закрыть",dialog::dismiss));
        content.addView(top);
        gap(content,8);
        LinearLayout list = column();
        content.addView(scroll(list),new LinearLayout.LayoutParams(FULL,FIT,1));
        ArrayList<String> ids = new ArrayList<>(), labels = new ArrayList<>();
        JSONArray markets = a.items("markets");
        ids.add(""); labels.add("Вне маркета");
        String today = a.dateAfter(0);
        for (int i=0;i<markets.length();i++) {
            JSONObject m = markets.optJSONObject(i);
            if (!SaleBook.marketDay(m,today) || m.optBoolean("salesDone")) continue;
            ids.add(m.optString("id"));
            labels.add(m.optString("name"));
        }
        Spinner market = new Spinner(a);
        market.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,labels));
        int index = marketId==null && ids.size()==2 ? 1 : Math.max(0,ids.indexOf(marketId));
        market.setSelection(index);
        if (ids.size()>1) {
            market.setContentDescription("Где продано");
            content.addView(market,size(FULL,48));
        }
        TextView total = text("",20,INK,true);
        pad(total,4,12);
        content.addView(total);
        Button confirm = button("Записать продажу",true,null);
        content.addView(confirm,size(FULL,FIT));
        Runnable calculate = () -> {
            try {
                long sum=0;
                for (int i=0;i<cart.length();i++) {
                    JSONObject line = cart.getJSONObject(i);
                    sum = Math.addExact(sum,Math.multiplyExact(line.getLong("priceKop"),(long)line.getInt("quantity")));
                }
                total.setText("Итого   "+a.money(sum/100.0));
                confirm.setEnabled(hasItems());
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
                    caption.addView(text("На складе "+p.optInt("stock")+" шт.",13,MUTED,false));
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
                    int n = line.optInt("quantity");
                    Button minus = link("−",() -> change(line,-1,this));
                    Button plus = link("+",() -> change(line,1,this));
                    minus.setEnabled(n>1);
                    plus.setEnabled(n<p.optInt("stock"));
                    minus.setContentDescription("Уменьшить количество · "+p.optString("name"));
                    plus.setContentDescription("Увеличить количество · "+p.optString("name"));
                    minus.setTextSize(22); plus.setTextSize(22);
                    control.addView(minus,size(44,44));
                    control.addView(text(String.valueOf(n),16,INK,true));
                    control.addView(plus,size(44,44));
                    block.addView(control);
                    lines.addView(block);
                }
                list.addView(link("+ Добавить товар",() -> {
                    dialog.dismiss();
                    a.showPage("products");
                }),size(FULL,FIT));
                calculate.run();
            }
        };
        draw.run();
        content.setFocusableInTouchMode(true);
        content.requestFocus();
        dialog.setOnDismissListener(d -> {
            marketId = hasItems() ? ids.get(Math.max(0,market.getSelectedItemPosition())) : null;
            a.refreshCart();
        });
        tap(confirm,() -> {
            confirm.setEnabled(false);
            String chosen = ids.get(Math.max(0,market.getSelectedItemPosition()));
            if (!a.checkout(receiptId,chosen,cart)) {
                confirm.setEnabled(true);
                return;
            }
            cart = new JSONArray();
            receiptId = UUID.randomUUID().toString();
            dialog.dismiss();
            a.showPage("home");
            toast("Продажа записана");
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
            if (receipt==null || (market!=null && !market.optString("id").equals(receipt.optString("marketId")))) continue;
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
            metric(panel,date.format(new Date(receipt.optLong("time"))),a.money(sum),BLUE);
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
