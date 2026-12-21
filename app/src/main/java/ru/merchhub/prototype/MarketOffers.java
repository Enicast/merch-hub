package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/** Each product belongs to at most one fixed-price offer. Money is always in kopecks. */
final class MarketOffers {
    static JSONArray list(JSONObject market) {
        JSONArray rules=market==null ? null : market.optJSONArray("deals");
        return rules==null ? new JSONArray() : rules;
    }

    static final class Quote {
        final long[] discounts;
        long total, saving;
        Quote(int count) { discounts=new long[count]; }
    }

    static Quote quote(JSONArray cart,JSONObject market) throws JSONException {
        Quote result=new Quote(cart.length());
        result.total=CashRegister.total(cart);
        JSONArray deals=list(market);
        Set<String> seen=new HashSet<>();
        for (int i=0;i<deals.length();i++) {
            JSONObject rule=deals.getJSONObject(i);
            JSONArray ids=rule.getJSONArray("ids");
            Set<String> eligible=new HashSet<>();
            for (int j=0;j<ids.length();j++) {
                String id=ids.getString(j);
                MarketStock.ensure(seen.add(id),"Товар уже участвует в другой акции");
                eligible.add(id);
            }
            int units=rule.getInt("units");
            long base=rule.getLong("base"), bundle=rule.getLong("amount");
            MarketStock.ensure(units>=2 && units<=100 && base>0 && bundle>=0 &&
                    bundle<Math.multiplyExact(base,(long)units),"Проверьте цену и размер набора");
            long count=0;
            for (int j=0;j<cart.length();j++) {
                JSONObject line=cart.getJSONObject(j);
                if (eligible.contains(line.getString("id")) && line.getLong("priceKop")==base)
                    count=Math.addExact(count,line.getInt("quantity"));
            }
            long groups=count/units, remaining=groups*units;
            // Allocate any uneven kopecks in cart order. Leftover units keep the regular price.
            long extra=groups*(bundle%units);
            for (int j=0;j<cart.length() && remaining>0;j++) {
                JSONObject line=cart.getJSONObject(j);
                if (!eligible.contains(line.getString("id")) || line.getLong("priceKop")!=base) continue;
                long n=Math.min(remaining,line.getInt("quantity"));
                long pennies=Math.min(n,extra);
                long discount=Math.multiplyExact(n,base-bundle/units)-pennies;
                result.discounts[j]=discount;
                result.saving=Math.addExact(result.saving,discount);
                remaining-=n;
                extra-=pennies;
            }
        }
        result.total=Math.subtractExact(result.total,result.saving);
        return result;
    }

    static long paid(JSONObject line) {
        return Math.subtractExact(Math.multiplyExact(line.optLong("priceKop"),(long)line.optInt("quantity")),
                line.optLong("discountKop"));
    }

    static void validate(JSONObject market,JSONArray products) throws JSONException {
        quote(new JSONArray(),market);
        JSONArray deals=list(market);
        for (int i=0;i<deals.length();i++) {
            JSONObject rule=deals.getJSONObject(i);
            JSONArray ids=rule.getJSONArray("ids");
            for (int j=0;j<ids.length();j++) {
                JSONObject product=SaleBook.find(products,ids.getString(j));
                if (SaleBook.find(MarketStock.goods(market),ids.getString(j))!=null)
                    MarketStock.ensure(product!=null && SaleBook.unitPrice(product)==rule.getLong("base"),
                            "Цена изменилась. Пересоздайте акцию «"+rule.optString("title")+"»");
            }
        }
    }
}
