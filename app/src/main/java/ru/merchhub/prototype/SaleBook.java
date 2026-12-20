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
        return product != null && product.optInt("stock")>0 &&
                !"Снято".equals(product.optString("status"));
    }

    static boolean marketDay(JSONObject market, String day) {
        return market != null && day.equals(market.optString("date"))
                && (market.optBoolean("accepted") || market.optBoolean("paid")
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
        if (cart.length()==0) throw new IllegalArgumentException("Выберите товары");
        JSONObject next = new JSONObject(source.toString());
        JSONArray receipts = next.optJSONArray("receipts");
        if (receipts == null) next.put("receipts",receipts=new JSONArray());
        if (receiptId.isEmpty() || find(receipts,receiptId)!=null)
            throw new IllegalArgumentException("Этот чек уже записан");
        JSONObject market = find(next.optJSONArray("markets"),marketId);
        if (!marketId.isEmpty() && (!marketDay(market,day) || market.optBoolean("salesDone")))
            throw new IllegalArgumentException("Для этого маркета продажи недоступны");
        Set<String> seen = new HashSet<>();
        long total = 0;
        JSONArray lines = new JSONArray();
        for (int i=0;i<cart.length();i++) {
            JSONObject line = cart.getJSONObject(i);
            String id = line.getString("id");
            JSONObject p = find(next.getJSONArray("products"),id);
            int n = line.getInt("quantity");
            long price = line.getLong("priceKop");
            if (!available(p) || n<1 || n>p.optInt("stock") || !seen.add(id))
                throw new IllegalArgumentException("Проверьте доступные остатки");
            if (price<0) throw new IllegalArgumentException("Проверьте цену");
            total = Math.addExact(total,Math.multiplyExact(price,(long)n));
            lines.put(new JSONObject().put("productId",id).put("name",p.optString("name"))
                    .put("quantity",n).put("priceKop",price).put("cost",p.optDouble("cost",0)));
            stock(p,p.optInt("stock")-n);
        }
        if (market != null) {
            long revenue = Math.addExact(market.optLong("receiptsKop"),total);
            market.put("receiptsKop",revenue).put("revenue",revenue/100.0)
                    .put("receiptCount",market.optInt("receiptCount")+1);
        }
        receipts.put(new JSONObject().put("id",receiptId).put("date",day).put("time",timestamp)
                .put("marketId",marketId).put("lines",lines).put("totalKop",total));
        return next;
    }

    static final class Summary {
        final ArrayList<Double> points = new ArrayList<>();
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
            if (m.optBoolean("salesDone") && m.optInt("receiptCount")==0)
                result.revenue += m.optDouble("revenue",0);
        }
        result.points.add(result.revenue);
        for (int i=0;i<receipts.length();i++) {
            JSONObject receipt = receipts.optJSONObject(i);
            if (receipt==null || !day.equals(receipt.optString("date"))) continue;
            result.revenue += receipt.optLong("totalKop")/100.0;
            result.receipts++;
            result.points.add(result.revenue);
        }
        return result;
    }
}
