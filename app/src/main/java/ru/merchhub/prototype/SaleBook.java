package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

final class SaleBook {
    private SaleBook() {}

    static JSONObject find(JSONArray items, String id) {
        if (id == null || id.isEmpty() || items == null) return null;
        for (int i=0;i<items.length();i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null && id.equals(item.optString("id"))) return item;
        }
        return null;
    }

    static boolean available(JSONObject product) {
        return product != null && !Archive.hidden(product) && product.optInt("stock")>0 &&
                !"Снято".equals(product.optString("status"));
    }

    static boolean marketDay(JSONObject market, String day) {
        return MarketStock.live(market) || market != null && day.equals(market.optString("date"))
                && (MarketStock.held(market) || market.optBoolean("accepted") || market.optBoolean("paid")
                    || market.optBoolean("salesDone") || market.optInt("receiptCount")>0);
    }

    static long kopecks(String price) {
        String normalized = price.trim().replace(',','.');
        if (!normalized.matches("[0-9]{1,14}(\\.[0-9]{1,2})?"))
            throw new IllegalArgumentException("Проверьте цену, укажите не более двух знаков после запятой");
        return new BigDecimal(normalized).movePointRight(2).longValueExact();
    }

    static long unitPrice(JSONObject product) {
        return BigDecimal.valueOf(product.optDouble("price",0)).setScale(2,RoundingMode.HALF_UP)
                .movePointRight(2).longValueExact();
    }

    static void stock(JSONObject p, int n) throws JSONException {
        if (n<0) throw new IllegalArgumentException("Недостаточно товара");
        p.put("stock",n);
        if (n==0 && "В наличии".equals(p.optString("status"))) p.put("status","Закончилось");
        if (n>0 && "Закончилось".equals(p.optString("status"))) p.put("status","В наличии");
    }

    // Work on a snapshot. All quantities, identifiers and prices must validate before publication.
    static JSONObject record(JSONObject source, String receiptId, String day, long timestamp,
                             String marketId, JSONArray cart) throws JSONException {
        return record(source,receiptId,day,timestamp,marketId,cart,"","",false);
    }

    static JSONObject record(JSONObject source, String receiptId, String day, long timestamp,
                             String marketId, JSONArray cart, String payment, String seller,
                             boolean replace) throws JSONException {
        return record(source,receiptId,day,timestamp,marketId,cart,payment,seller,replace,false);
    }

    static JSONObject record(JSONObject source,String receiptId,String day,long timestamp,String marketId,
                             JSONArray cart,String payment,String seller,boolean replace,boolean team) throws JSONException {
        return record(source,receiptId,day,timestamp,marketId,cart,payment,seller,replace,team,0);
    }

    static JSONObject record(JSONObject source,String receiptId,String day,long timestamp,String marketId,
                             JSONArray cart,String payment,String seller,boolean replace,boolean team,long cashKop) throws JSONException {
        if (cart.length()==0) throw new IllegalArgumentException("Выберите товары");
        JSONObject next = new JSONObject(source.toString());
        JSONArray receipts = next.optJSONArray("receipts");
        if (receipts == null) next.put("receipts",receipts=new JSONArray());
        JSONObject original=find(receipts,receiptId);
        if (receiptId.isEmpty() || (!replace && original!=null))
            throw new IllegalArgumentException("Этот чек уже записан");
        JSONObject market = find(next.optJSONArray("markets"),marketId);
        if (!marketId.isEmpty() && !MarketStock.live(market))
            throw new IllegalArgumentException("Для этого маркета продажи недоступны");
        if (market!=null && market.has("teamId")!=team)
            throw new IllegalArgumentException("Проверьте режим совместных продаж");
        if (replace) {
            reverse(next,market,original,timestamp);
            day=original.getString("date");
            timestamp=original.getLong("time");
        }
        MarketOffers.Quote quote=MarketOffers.quote(cart,market);
        Set<String> seen = new HashSet<>();
        long total = 0;
        JSONArray lines = new JSONArray();
        for (int i=0;i<cart.length();i++) {
            JSONObject line = cart.getJSONObject(i);
            String id = line.getString("id");
            JSONObject p = find(next.getJSONArray("products"),id);
            int n = line.getInt("quantity");
            long price = line.getLong("priceKop");
            if (p==null || n<1 || (!team && n>MarketStock.sellable(next,p,marketId)) || !seen.add(id))
                throw new IllegalArgumentException("Проверьте доступные остатки");
            if (price<0) throw new IllegalArgumentException("Проверьте цену");
            total=Math.addExact(total,Math.multiplyExact(price,(long)n)-quote.discounts[i]);
            JSONObject previous=original==null ? null : lineFor(original,id);
            JSONObject paid=new JSONObject().put("productId",id).put("name",p.optString("name"))
                    .put("quantity",n).put("priceKop",price).put("photoFile",p.optString("photoFile"));
            if (previous==null) {
                paid.put("costKop",MarketReport.rubles(p.optDouble("cost",0))).put("listPriceKop",unitPrice(p));
            } else {
                paid.put("costKop",previous.getLong("costKop"))
                        .put("listPriceKop",previous.getLong("listPriceKop"))
                        .put("name",previous.optString("name")).put("photoFile",previous.optString("photoFile"));
            }
            if (quote.discounts[i]>0) paid.put("discountKop",quote.discounts[i]);
            lines.put(paid);
            int deduct=n;
            if (market!=null) {
                JSONObject item=find(MarketStock.goods(market),id);
                MarketStock.ensure(item!=null,"Позиция не входит в маркет");
                // Count every paid unit. Never consume a different reservation on an offline overlap.
                if (team) deduct=Math.min(n,MarketStock.remaining(item));
                item.put("sold",Math.addExact(item.optInt("sold"),n));
            }
            stock(p,p.optInt("stock")-deduct);
        }
        if (market != null) {
            long revenue = Math.addExact(market.optLong("receiptsKop"),total);
            if (original==null) {
                int serial=Math.addExact(market.optInt("lastNumber"),1);
                market.put("lastNumber",serial);
            }
            market.put("receiptsKop",revenue).put("revenue",revenue/100.0)
                    .put("receiptCount",market.optInt("receiptCount")+1);
        }
        CashRegister.validatePart(payment,cashKop,total);
        JSONObject receipt=original==null ? new JSONObject() : original;
        if (cashKop>0) receipt.put("cashKop",cashKop); else receipt.remove("cashKop");
        receipt.put("id",receiptId).put("date",day).put("time",timestamp)
                .put("payment",payment).put("seller",seller.trim()).put("marketId",marketId)
                .put("lines",lines).put("totalKop",total).put("discountKop",quote.saving);
        if (market!=null && original==null) receipt.put("number",market.getInt("lastNumber"));
        if (original==null) receipts.put(receipt);
        else receipt.remove("void");
        if (market!=null) {
            market.put("seller",seller.trim());
            market.remove("countDraft");
            market.remove("countedKop");
            MarketDrafts.remove(market,receiptId);
            // Refuse the sale if the combined cost cannot be represented in the report.
            MarketReport report=MarketReport.read(market,receipts,0,null);
            if (market.has("openingKop"))
                new CashRegister(report).expected(market.getLong("openingKop"));
        }
        return next;
    }

    static JSONObject lineFor(JSONObject check,String productId) {
        JSONArray lines=check.optJSONArray("lines");
        for (int i=0;lines!=null && i<lines.length();i++) {
            JSONObject line=lines.optJSONObject(i);
            if (line!=null && productId.equals(line.optString("productId"))) return line;
        }
        return null;
    }

    // Only on a private copy. Corrections reverse and replace the old check in one write.
    static void reverse(JSONObject data, JSONObject m, JSONObject receipt, long now) throws JSONException {
        MarketStock.ensure(MarketStock.live(m) && !m.has("teamId") && receipt!=null && !receipt.has("sketchId") && !receipt.optBoolean("void")
                && m.getString("id").equals(receipt.getString("marketId")),"Чек уже возвращён или маркет закрыт");
        JSONArray lines=receipt.getJSONArray("lines");
        for (int i=0;i<lines.length();i++) {
            JSONObject line=lines.getJSONObject(i);
            String key=line.getString("productId");
            int n=line.getInt("quantity");
            JSONObject item=find(MarketStock.goods(m),key);
            JSONObject p=find(data.getJSONArray("products"),key);
            MarketStock.ensure(n>0 && item!=null && p!=null && item.optInt("sold")>=n,"Нельзя вернуть эту позицию");
            int restore=Math.max(0,n-Math.max(0,item.getInt("sold")-item.getInt("quantity")));
            stock(p,Math.addExact(p.getInt("stock"),restore));
            item.put("sold",item.getInt("sold")-n);
        }
        long net=Math.subtractExact(m.getLong("receiptsKop"),receipt.getLong("totalKop"));
        MarketStock.ensure(net>=0 && m.getInt("receiptCount")>0,"Проверьте чеки маркета");
        m.put("receiptsKop",net).put("receiptCount",m.getInt("receiptCount")-1).put("revenue",net/100d);
        m.remove("countDraft");
        m.remove("countedKop");
        JSONArray versions=receipt.optJSONArray("versions");
        if (versions==null) receipt.put("versions",versions=new JSONArray());
        versions.put(new JSONObject().put("at",now).put("lines",lines).put("totalKop",receipt.getLong("totalKop"))
                .put("payment",receipt.optString("payment")).put("cashKop",receipt.optLong("cashKop"))
                .put("seller",receipt.optString("seller")));
        receipt.put("void",true);
    }

    static final class Summary {
        final ArrayList<Double> points = new ArrayList<>();
        final ArrayList<Long> paidAt = new ArrayList<>();
        long start, end;
        double revenue;
        int receipts;
        boolean market, openMarket;
    }

    static Summary summary(JSONArray receipts, JSONArray markets, String day) {
        Summary result = new Summary();
        for (int i=0;i<markets.length();i++) {
            JSONObject m = markets.optJSONObject(i);
            if (!marketDay(m,day)) continue;
            result.market = true;
            if (!m.optBoolean("salesDone")) result.openMarket = true;
            if (m.optBoolean("salesDone") && m.optInt("receiptCount")==0 && m.optLong("sketchKop")==0)
                result.revenue += m.optDouble("revenue",0);
        }
        result.points.add(result.revenue);
        for (int i=0;i<receipts.length();i++) {
            JSONObject receipt = receipts.optJSONObject(i);
            if (receipt==null || receipt.optBoolean("void") || !day.equals(receipt.optString("date"))) continue;
            result.revenue += receipt.optLong("totalKop")/100.0;
            result.receipts++;
            result.points.add(result.revenue);
        }
        return result;
    }
}
