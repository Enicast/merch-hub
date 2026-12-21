package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Stock includes goods physically taken to markets. Holds are derived, never deducted twice. */
final class MarketStock {
    static final String DRAFT="draft", RESERVED="reserved", LIVE="live", CLOSED="closed";

    private MarketStock() {}

    static String phase(JSONObject market) {
        if (market == null) return "";
        return market.optBoolean("salesDone") ? CLOSED : market.optString("marketState","");
    }

    static boolean live(JSONObject m) { return LIVE.equals(phase(m)); }
    static boolean held(JSONObject m) { return live(m) || RESERVED.equals(phase(m)); }

    static JSONArray goods(JSONObject m) {
        JSONArray array = m==null ? null : m.optJSONArray("goods");
        return array==null ? new JSONArray() : array;
    }

    static int remaining(JSONObject line) {
        return line==null ? 0 : Math.max(0,line.optInt("quantity")-line.optInt("sold"));
    }

    static int reserved(JSONArray markets, String productId, String exceptMarketId) {
        if (markets==null) return 0;
        int count=0;
        for (int i=0;i<markets.length();i++) {
            JSONObject market = markets.optJSONObject(i);
            if (!held(market) || market.optString("id").equals(exceptMarketId)) continue;
            count = Math.addExact(count,remaining(SaleBook.find(goods(market),productId)));
        }
        return count;
    }

    static int allReserved(JSONObject data,String key,String exceptMarketId,String exceptSupplyId) {
        return Math.addExact(reserved(data.optJSONArray("markets"),key,exceptMarketId),
                ShelfStock.reserved(data.optJSONArray("supplies"),key,exceptSupplyId));
    }

    static int free(JSONObject data, JSONObject p, String exceptMarketId,String exceptSupplyId) {
        if (p==null) return 0;
        return Math.max(0,p.optInt("stock")-allReserved(data,p.optString("id"),exceptMarketId,exceptSupplyId));
    }

    static int sellable(JSONObject data, JSONObject product, String marketId) {
        if (product==null) return 0;
        if (marketId==null || marketId.isEmpty()) return SaleBook.available(product) ? free(data,product,null,null) : 0;
        JSONObject market = SaleBook.find(data.optJSONArray("markets"),marketId);
        if (!live(market)) return 0;
        int left = remaining(SaleBook.find(goods(market),product.optString("id")));
        return Math.min(left,free(data,product,marketId,null));
    }

    static JSONObject require(JSONObject data, String id) {
        JSONObject market = SaleBook.find(data.optJSONArray("markets"),id);
        if (market==null) throw new IllegalArgumentException("Маркет не найден");
        return market;
    }

    static void ensure(boolean test, String problem) {
        if (!test) throw new IllegalArgumentException(problem);
    }

    // Mutators run on the private copy passed by MainActivity.editMarket.
    static void select(JSONObject data, String id, Map<String,Integer> quantities, boolean reserve) throws JSONException {
        JSONObject m=require(data,id);
        ensure(!live(m) && !CLOSED.equals(phase(m)) && m.optInt("receiptCount")==0,
                "Нельзя менять комплект после начала продаж");
        JSONArray next = new JSONArray();
        for (Map.Entry<String,Integer> e:quantities.entrySet()) {
            int n=e.getValue();
            JSONObject p=SaleBook.find(data.getJSONArray("products"),e.getKey());
            ensure(n>0 && p!=null && !"Снято".equals(p.optString("status")),"Проверьте состав списка");
            int free=free(data,p,id,null);
            ensure(!reserve || n<=free,p.optString("name")+": доступно "+free+" шт.");
            JSONObject previous=SaleBook.find(goods(m),e.getKey());
            boolean packed=reserve && held(m) && previous!=null && previous.optInt("quantity")==n
                    && previous.optBoolean("packed");
            next.put(new JSONObject().put("id",e.getKey()).put("quantity",n).put("packed",packed)
                    .put("name",p.optString("name")).put("photoFile",p.optString("photoFile")).put("sold",0));
        }
        ensure(next.length()>0 || !reserve,"Выберите хотя бы один товар");
        m.put("goods",next).put("marketState",reserve ? RESERVED : DRAFT);
    }

    /** Add only free units. Never reconstruct a live list or reset its sales. */
    static void add(JSONObject data,String id,Map<String,Integer> extra) throws JSONException {
        JSONObject market=require(data,id);
        ensure(live(market) && !extra.isEmpty(),"Выберите товары для действующего маркета");
        JSONArray lines=market.getJSONArray("goods");
        for (Map.Entry<String,Integer> entry:extra.entrySet()) {
            String key=entry.getKey();
            int n=entry.getValue();
            JSONObject p=SaleBook.find(data.getJSONArray("products"),key);
            ensure(SaleBook.available(p) && n>0,"Товар недоступен");
            int left=free(data,p,null,null);
            ensure(n<=left,p.optString("name")+" · свободно "+left+" шт.");
            JSONObject line=SaleBook.find(lines,key);
            if (line==null) {
                line=new JSONObject().put("id",key).put("name",p.optString("name"))
                        .put("photoFile",p.optString("photoFile")).put("sold",0).put("packed",true);
                lines.put(line);
            }
            int previous=line.optInt("quantity");
            int next=Math.addExact(previous,n);
            if (market.has("teamId")) {
                ensure(lines.length()<=1000 && next<=1000000,"Превышен лимит совместной кассы");
                TeamStock.record(market,line,p,n);
            }
            // Concurrent offline receipts above the allocation were counted but not deducted.
            int deficit=Math.max(0,line.optInt("sold")-previous);
            if (deficit>0) SaleBook.stock(p,p.getInt("stock")-Math.min(n,deficit));
            line.put("quantity",next);
        }
        if (market.has("teamId")) {
            long total=0;
            for (int i=0;i<lines.length();i++) {
                JSONObject line=lines.getJSONObject(i);
                JSONObject product=SaleBook.find(data.getJSONArray("products"),line.getString("id"));
                total=Math.addExact(total,Math.multiplyExact(SaleBook.unitPrice(product),(long)remaining(line)));
            }
            ensure(total<=1000000000000000L,"Сумма превышает лимит совместной кассы");
        }
        MarketOffers.validate(market,data.getJSONArray("products"));
    }

    static void release(JSONObject m) throws JSONException {
        ensure(RESERVED.equals(phase(m)),"Резерв уже изменён");
        m.put("marketState",DRAFT);
        JSONArray lines=goods(m);
        for (int i=0;i<lines.length();i++) lines.getJSONObject(i).put("packed",false);
    }

    static void pack(JSONObject m, String productId, boolean packed) throws JSONException {
        ensure(RESERVED.equals(phase(m)),"Для сборки нужен резерв");
        JSONObject line=SaleBook.find(goods(m),productId);
        ensure(line!=null,"Позиция не найдена");
        line.put("packed",packed);
    }

    static long endTime(long now, int startMinute, int endMinute) {
        ensure(startMinute>=0 && startMinute<1440 && endMinute>=0 && endMinute<1440
                && startMinute!=endMinute,"Проверьте время работы");
        Calendar end=Calendar.getInstance();
        end.setTimeInMillis(now);
        int current=end.get(Calendar.HOUR_OF_DAY)*60+end.get(Calendar.MINUTE);
        if (endMinute<startMinute && current>=endMinute) end.add(Calendar.DAY_OF_YEAR,1);
        end.set(Calendar.HOUR_OF_DAY,endMinute/60);
        end.set(Calendar.MINUTE,endMinute%60);
        end.set(Calendar.SECOND,0);
        end.set(Calendar.MILLISECOND,0);
        return end.getTimeInMillis();
    }

    static void start(JSONObject data, String id, long now) throws JSONException {
        JSONObject m=require(data,id);
        JSONArray lines=goods(m);
        ensure(RESERVED.equals(phase(m)) && lines.length()>0,"Сначала зарезервируйте товары");
        for (int i=0;i<lines.length();i++) {
            JSONObject line=lines.getJSONObject(i);
            JSONObject p=SaleBook.find(data.getJSONArray("products"),line.getString("id"));
            ensure(line.optBoolean("packed"),"Отметьте все упакованные товары");
            ensure(p!=null && line.getInt("quantity")>0 &&
                    free(data,p,id,null)>=line.getInt("quantity"),"Не хватает товара для маркета");
        }
        MarketOffers.validate(m,data.getJSONArray("products"));
        long end=endTime(now,m.optInt("opens",600),m.optInt("closes",1140));
        m.put("marketState",LIVE).put("startedAt",now).put("endsAt",end);
    }

    static void close(JSONObject data, String id, Map<String,Integer> counted, String reason,
                      long tableKop, JSONArray expenses, long now) throws JSONException {
        JSONObject m=require(data,id);
        ensure(live(m),"Маркет уже закрыт или ещё не начат");
        ensure(!m.has("teamId"),"Завершите совместную работу и получите чеки");
        ensure(MarketDrafts.list(m).length()==0,"Проверьте отложенные чеки");
        ensure(tableKop>=0,"Укажите стоимость стола");
        JSONArray lines=goods(m);
        ensure(counted.size()==lines.length(),"Пересчитайте все позиции");
        int[] adjusted=new int[lines.length()];
        Set<String> seen=new HashSet<>();
        for (int i=0;i<lines.length();i++) {
            JSONObject line=lines.getJSONObject(i);
            String key=line.getString("id");
            JSONObject p=SaleBook.find(data.getJSONArray("products"),key);
            Integer actual=counted.get(key);
            ensure(p!=null && seen.add(key) && actual!=null && actual>=0,"Проверьте количество");
            int delta=actual-remaining(line);
            ensure((delta==0 && line.optInt("sold")<=line.optInt("quantity")) || !reason.trim().isEmpty(),"Укажите причину расхождений");
            adjusted[i]=Math.addExact(p.getInt("stock"),delta);
            ensure(adjusted[i]>=allReserved(data,key,id,null),"Затронут другой резерв");
        }
        MarketReport report=MarketReport.read(m,data.optJSONArray("receipts"),tableKop,expenses);
        ensure(report.revenue==m.optLong("receiptsKop") && report.checks.size()==m.optInt("receiptCount"),
                "Проверьте суммы и количество чеков");
        for (int i=0;i<lines.length();i++) {
            JSONObject line=lines.getJSONObject(i);
            MarketReport.Product sold=report.products.get(line.getString("id"));
            ensure((sold==null ? 0 : sold.quantity)==line.optInt("sold"),"Количество не совпадает с чеками");
        }
        ensure(seen.containsAll(report.products.keySet()),"В чеке есть товар вне списка");
        for (int i=0;i<lines.length();i++) {
            JSONObject line=lines.getJSONObject(i);
            String key=line.getString("id");
            line.put("returned",counted.get(key));
            SaleBook.stock(SaleBook.find(data.getJSONArray("products"),key),adjusted[i]);
        }
        m.put("tableKop",tableKop).put("tableCost",tableKop/100d).put("expenses",expenses)
                .put("adjustmentNote",reason.trim()).put("marketState",CLOSED)
                .put("salesDone",true).put("closedAt",now).put("revenue",report.revenue/100d)
                .put("finalReport",report.snapshot());
        m.remove("countDraft");
        m.remove("closingDraft");
    }
}
