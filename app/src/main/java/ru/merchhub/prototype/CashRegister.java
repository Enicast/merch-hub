package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Work from paid, non-refunded receipts. The opening float never counts as sales. */
final class CashRegister {
    static final String CASH="Наличные", CARD="Карта", TRANSFER="СБП";
    static final class Hour {
        long amount;
        int receipts;
    }
    final Map<String,Hour> hours=new TreeMap<>();
    long cash, card, transfer, other;

    CashRegister(MarketReport report) {
        SimpleDateFormat clock=new SimpleDateFormat("yyyy-MM-dd HH:00",Locale.US);
        for (JSONObject check:report.payments) {
            long value=check.optLong("totalKop");
            switch(check.optString("payment")) {
                case CASH: cash=Math.addExact(cash,value);break;
                case CARD: card=Math.addExact(card,value);break;
                case TRANSFER: transfer=Math.addExact(transfer,value);break;
                default: other=Math.addExact(other,value);
            }
            String key=clock.format(new Date(check.optLong("time")));
            Hour h=hours.computeIfAbsent(key,k -> new Hour());
            h.amount=Math.addExact(h.amount,value);
            h.receipts++;
        }
    }

    long expected(long opening) { return Math.addExact(opening,cash); }

    static long change(long total,String received) {
        return received.trim().isEmpty() ? 0 : Math.subtractExact(SaleBook.kopecks(received),total);
    }

    static long total(JSONArray items) throws JSONException {
        long amount=0;
        for (int i=0;i<items.length();i++) {
            JSONObject line=items.getJSONObject(i);
            long price=line.getLong("priceKop");
            int n=line.getInt("quantity");
            MarketStock.ensure(n>0 && price>=0,"Проверьте количество и цену");
            amount=Math.addExact(amount,Math.multiplyExact(price,(long)n));
        }
        return amount;
    }
}
