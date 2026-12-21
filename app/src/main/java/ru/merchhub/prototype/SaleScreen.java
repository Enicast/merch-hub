package ru.merchhub.prototype;

import android.app.Dialog;
import android.os.Bundle;
import android.widget.LinearLayout;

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
    private String seller;
    private int paymentIndex=2;
    private final CashRegister.Tender tender=new CashRegister.Tender();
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
            tender.received=state.getString("cashReceived","");
            tender.rest=state.getInt("restMethod");
        } catch (JSONException ignored) { cart = new JSONArray(); }
    }

    void save(Bundle state) {
        state.putString("cart",cart.toString());
        state.putString("receiptId",receiptId);
        state.putBoolean("replacing",replacing);
        state.putString("seller",seller);
        state.putInt("payment",paymentIndex);
        state.putString("cashReceived",tender.received);
        state.putInt("restMethod",tender.rest);
    }

    boolean hasItems() { return cart.length()!=0 || replacing; }

    private void clear() {
        cart=new JSONArray();
        replacing=false;
        paymentIndex=2;
        tender.clear();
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
            paymentIndex=Math.max(0,java.util.Arrays.asList(SaleSheet.PAYMENTS).indexOf(check.optString("payment")));
            tender.clear();
            if (check.optLong("cashKop")>0) {
                tender.received=java.math.BigDecimal.valueOf(check.getLong("cashKop"),2).toPlainString();
                tender.rest=paymentIndex;
                paymentIndex=1;
            }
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
            tender.restore(draft);
            paymentIndex=CashRegister.restored(draft.optInt("method"),new TransferUi(a).active()!=null,false);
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

    private final class Checkout extends SaleSheet {
        private final String currentId=receiptId;

        Checkout() {
            super(SaleScreen.this.a,cart,marketId.isEmpty() ? Mode.DIRECT :
                            SaleScreen.this.replacing ? Mode.CORRECTION : Mode.MARKET,
                    paymentIndex,SaleScreen.this.tender,seller,marketId.isEmpty() ? null :
                            new TransferUi(SaleScreen.this.a).active());
        }

        @Override JSONObject market() {return SaleBook.find(a.items("markets"),marketId);}
        @Override JSONObject product(String id) {return SaleBook.find(a.items("products"),id);}
        @Override int stock(String id) {
            JSONObject p=product(id);
            return p==null ? 0 : available(p);
        }
        @Override boolean current() {return currentId.equals(receiptId);}
        @Override boolean parked() {
            return !marketId.isEmpty() && SaleBook.find(MarketDrafts.list(market()),receiptId)!=null;
        }
        @Override void paymentChanged(int method,String name) {
            paymentIndex=method;
            seller=name;
        }
        @Override void closed() {
            if (current() && !hasItems()) clear();
            if (!marketId.isEmpty()) a.market.refreshCart();
            else a.refreshCart();
        }
        @Override void addProduct() {
            if (!marketId.isEmpty()) a.market.go("sell");
            else a.showPage("products");
        }
        @Override void discard() {
            if (parked() && !a.editMarket(marketId,(data,m) -> MarketDrafts.remove(m,currentId))) return;
            boolean correction=SaleScreen.this.replacing;
            clear();
            dialog.dismiss();
            a.market.go(correction ? "receipts" : "sell");
        }
        @Override void park() {
            if (a.editMarket(marketId,(data,m) -> {
                MarketDrafts.park(m,currentId,cart,paymentIndex,seller);
                tender.save(SaleBook.find(MarketDrafts.list(m),currentId));
            })) {
                clear();
                dialog.dismiss();
                a.market.go("sell");
                toast("Чек отложен. Товар спишется при оплате.");
            }
        }
        @Override void finish(MarketOffers.Quote offer) {
            boolean corrected=SaleScreen.this.replacing;
            if (!a.checkout(receiptId,marketId,cart,paymentMethod(),seller,corrected,tender.part())) return;
            clear();
            dialog.dismiss();
            if (!marketId.isEmpty()) a.market.go(corrected ? "receipts" : "sell");
            else a.showPage("home");
            toast(corrected ? "Чек исправлен" : "Продажа записана");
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
            if (product==null) splitDetails(panel,receipt);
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
