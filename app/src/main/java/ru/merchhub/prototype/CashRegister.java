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
    static final String CASH="Наличные", CARD="Карта", TRANSFER="СБП", QR="QR";

    // Stored values 0..2 belong to existing drafts, bundles and historic receipts.
    static final String[] METHODS={CARD,CASH,TRANSFER,QR};

    static boolean bank(String value) {return TRANSFER.equals(value) || QR.equals(value);}

    static int restored(int index,boolean qr,boolean correcting) {
        if (index<0 || index>=METHODS.length) return 2;
        if (correcting) return index;
        return index==0 || (index==3 && !qr) ? 2 : index;
    }

    static int[] choices(boolean qr) {return qr ? new int[]{2,3,1} : new int[]{2,1};}

    // A mixed receipt keeps its bank method. Only the cash portion is stored separately.
    static void validatePart(String payment,long cashKop,long total) {
        MarketStock.ensure(cashKop==0 || bank(payment) && cashKop>0 && cashKop<total,
                "Проверьте части оплаты");
    }

    static final class Tender {
        String received="";
        int rest;

        void clear() {received="";rest=0;}

        void save(JSONObject draft) throws JSONException {
            if (!received.isEmpty()) draft.put("received",received).put("restMethod",rest);
        }

        void restore(JSONObject draft) {
            received=draft.optString("received");
            rest=draft.optInt("restMethod");
            if (rest!=2 && rest!=3) rest=0;
        }

        long part() {return rest==0 || received.isEmpty() ? 0 : SaleBook.kopecks(received);}
    }

    static final class Hour {
        long amount;
        int receipts;
    }
    final Map<String,Hour> hours=new TreeMap<>();
    long cash, card, transfer, qr, other;

    CashRegister(MarketReport report) {
        SimpleDateFormat clock=new SimpleDateFormat("yyyy-MM-dd HH:00",Locale.US);
        for (JSONObject check:report.payments) {
            long value=check.optLong("totalKop");
            long part=check.optLong("cashKop");
            validatePart(check.optString("payment"),part,value);
            cash=Math.addExact(cash,part);
            value-=part;
            switch(check.optString("payment")) {
                case CASH: cash=Math.addExact(cash,value);break;
                case CARD: card=Math.addExact(card,value);break;
                case QR: qr=Math.addExact(qr,value);break;
                case TRANSFER: transfer=Math.addExact(transfer,value);break;
                default: other=Math.addExact(other,value);
            }
            String key=clock.format(new Date(check.optLong("time")));
            Hour h=hours.computeIfAbsent(key,k -> new Hour());
            h.amount=Math.addExact(h.amount,check.optLong("totalKop"));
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
