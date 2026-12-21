package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static ru.merchhub.prototype.MarketStock.ensure;

/** Shelf transfers share physical inventory with counter sales and markets.
 * Mutations run on a private store snapshot. Only acceptance moves stock. */
final class ShelfStock {
    static final String DRAFT="draft", RESERVED="reserved", SENT="transferred", CANCELLED="cancelled";

    private ShelfStock() {}

    static JSONArray array(JSONObject object,String key) {
        JSONArray value=object==null ? null : object.optJSONArray(key);
        return value==null ? new JSONArray() : value;
    }

    static boolean is(JSONObject shipment,String state) {
        return shipment!=null && state.equals(shipment.optString("state"));
    }

    static JSONObject require(JSONObject data,String shelfId) {
        JSONObject sh=SaleBook.find(data.optJSONArray("shelves"),shelfId);
        ensure(sh!=null,"Полка не найдена");
        return sh;
    }

    static JSONObject shipment(JSONObject data,String shelfId,String id) {
        JSONObject s=SaleBook.find(data.optJSONArray("supplies"),id);
        ensure(s!=null && shelfId.equals(s.optString("shelfId")),"Поставка не найдена");
        return s;
    }

    static JSONArray lines(JSONObject s) { return array(s,"lines"); }
    static int held(JSONObject s,String productId) {
        if (!is(s,RESERVED)) return 0;
        JSONObject line=SaleBook.find(lines(s),productId);
        return line==null ? 0 : line.optInt("quantity");
    }

    static int reserved(JSONArray supplies,String productId,String exceptSupply) {
        int n=0;
        if (supplies!=null) for (int i=0;i<supplies.length();i++) {
            JSONObject s=supplies.optJSONObject(i);
            if (s!=null && !s.optString("id").equals(exceptSupply)) n=Math.addExact(n,held(s,productId));
        }
        return n;
    }

    static long count(JSONArray items,boolean onlyPacked) {
        long count=0;
        for (int i=0;i<items.length();i++) {
            JSONObject item=items.optJSONObject(i);
            if (item!=null && (!onlyPacked || item.optBoolean("packed"))) count+=item.optInt("quantity");
        }
        return count;
    }

    static long sum(JSONArray items) {
        long sum=0;
        for (int i=0;i<items.length();i++) {
            JSONObject item=items.optJSONObject(i);
            sum=Math.addExact(sum,Math.multiplyExact(item.optLong("priceKop"),(long)item.optInt("quantity")));
        }
        return sum;
    }

    static int onShelf(JSONObject sh,String id) {
        JSONObject line=SaleBook.find(sh.optJSONArray("balances"),id);
        return line==null ? 0 : line.optInt("quantity");
    }

    static long price(JSONObject sh,JSONObject product) {
        JSONObject prices=sh.optJSONObject("prices");
        String id=product.optString("id");
        return prices!=null && prices.has(id) ? prices.optLong(id) : SaleBook.unitPrice(product);
    }

    static JSONObject line(JSONObject p,int n,long unit,boolean packed) throws JSONException {
        String name=p.optString("name"), label=p.optString("shelfName");
        return new JSONObject().put("id",p.getString("id")).put("name",name)
                .put("shelfName",label.isEmpty() ? name : label).put("photoFile",p.optString("photoFile"))
                .put("priceKop",unit).put("costKop",MarketReport.rubles(p.optDouble("cost",0)))
                .put("quantity",n).put("packed",packed);
    }

    // A draft can outlive the stock it referred to. Recheck every quantity when reserving.
    static void save(JSONObject data,String shelfId,String id,Map<String,Integer> quantities,
                     Map<String,Long> prices,boolean reserve,long now) throws JSONException {
        JSONObject sh=require(data,shelfId);
        JSONArray supplies=array(data,"supplies");
        JSONObject old=SaleBook.find(supplies,id);
        ensure(!id.isEmpty() && (old==null || shelfId.equals(old.optString("shelfId"))
                && (is(old,DRAFT) || reserve && is(old,RESERVED))),"Поставка уже изменена");
        ensure(!quantities.isEmpty(),"Добавьте товары в поставку");
        JSONArray items=new JSONArray(), usual=new JSONArray();
        JSONObject shelfPrices=new JSONObject();
        if (sh.has("prices")) shelfPrices=new JSONObject(sh.getJSONObject("prices").toString());
        for (Map.Entry<String,Integer> entry:quantities.entrySet()) {
            String key=entry.getKey();
            int n=entry.getValue();
            JSONObject p=SaleBook.find(data.getJSONArray("products"),key);
            ensure(p!=null && n>0,"Проверьте товары и количество");
            JSONObject before=SaleBook.find(lines(old),key);
            int free=MarketStock.free(data,p,null,id);
            if (reserve) {
                ensure(!"Снято".equals(p.optString("status")),p.optString("name")+" снято с продажи");
                ensure(n<=free,p.optString("name")+" · доступно "+free+" шт.");
            }
            long unit=prices.containsKey(key) ? prices.get(key) :
                    before==null ? price(sh,p) : before.getLong("priceKop");
            ensure(unit>=0,"Проверьте цену полки");
            boolean packed=is(old,RESERVED) && before!=null && before.optBoolean("packed")
                    && before.optInt("quantity")==n;
            items.put(line(p,n,unit,packed));
            if (unit!=SaleBook.unitPrice(p)) shelfPrices.put(key,unit);
            else shelfPrices.remove(key);
            usual.put(key);
        }
        long total=sum(items);
        JSONObject s=old==null ? new JSONObject().put("id",id).put("shelfId",shelfId)
                .put("number",Math.addExact(Math.max(data.optInt("supplyNumber"),supplies.length()),1)).put("createdAt",now) : old;
        s.put("state",reserve ? RESERVED : DRAFT).put("lines",items).put("totalKop",total).put("updatedAt",now);
        if (reserve) sh.put("prices",shelfPrices).put("usual",usual);
        if (old==null) {supplies.put(s);data.put("supplyNumber",s.getInt("number"));}
        data.put("supplies",supplies);
    }

    static JSONObject firstDue(JSONObject sh) {
        JSONArray rows=Archive.visible(ShelfStock.array(sh,"payments"));
        JSONObject first=null;
        for (int i=0;i<rows.length();i++) {
            JSONObject p=rows.optJSONObject(i);
            if (p==null || p.optBoolean("paid")) continue;
            if (first==null || p.optString("date").compareTo(first.optString("date"))<0) first=p;
        }
        return first;
    }

    static void pack(JSONObject s,String productId,boolean checked) throws JSONException {
        ensure(is(s,RESERVED),"Сначала зарезервируйте товары");
        JSONObject line=SaleBook.find(lines(s),productId);
        ensure(line!=null,"Позиция не найдена");
        line.put("packed",checked);
    }

    static void release(JSONObject s,boolean cancel) throws JSONException {
        ensure(is(s,RESERVED) || cancel && is(s,DRAFT),"Поставка уже закрыта");
        JSONArray lines=lines(s);
        for (int i=0;i<lines.length();i++) lines.getJSONObject(i).put("packed",false);
        s.put("state",cancel ? CANCELLED : DRAFT);
    }

    static void transfer(JSONObject data,String shelfId,String id,long now) throws JSONException {
        JSONObject sh=require(data,shelfId), s=shipment(data,shelfId,id);
        JSONArray items=lines(s), balances=array(sh,"balances");
        ensure(is(s,RESERVED) && items.length()>0,"Передача уже выполнена или нет резерва");
        Set<String> seen=new HashSet<>();
        long before=count(balances,false);
        for (int i=0;i<items.length();i++) {
            JSONObject line=items.getJSONObject(i);
            String key=line.getString("id");
            int n=line.getInt("quantity");
            JSONObject p=SaleBook.find(data.getJSONArray("products"),key);
            ensure(seen.add(key) && n>0 && line.optBoolean("packed"),"Упакуйте все позиции");
            ensure(p!=null && n<=MarketStock.free(data,p,null,id),"Проверьте свободные остатки");
            Math.addExact(onShelf(sh,key),n);
        }
        for (int i=0;i<items.length();i++) {
            JSONObject line=items.getJSONObject(i);
            String key=line.getString("id");
            int n=line.getInt("quantity");
            JSONObject p=SaleBook.find(data.getJSONArray("products"),key);
            SaleBook.stock(p,p.getInt("stock")-n);
            JSONObject balance=SaleBook.find(balances,key);
            if (balance==null) balances.put(balance=new JSONObject().put("id",key));
            balance.put("quantity",balance.optInt("quantity")+n).put("priceKop",line.getLong("priceKop"));
        }
        sh.put("balances",balances);
        s.put("state",SENT).put("transferredAt",now).put("before",before).put("after",count(balances,false))
                .put("template",SupplyTable.template(sh)).put("shelfName",sh.optString("name"));
    }

    static void movement(JSONObject data,String shelfId,String id,String key,int n,boolean returned,
                         long unit,long now) throws JSONException {
        JSONObject sh=require(data,shelfId);
        JSONArray history=array(sh,"movements");
        ensure(!id.isEmpty() && SaleBook.find(history,id)==null,"Операция уже записана");
        JSONObject balance=SaleBook.find(sh.optJSONArray("balances"),key);
        JSONObject p=SaleBook.find(data.getJSONArray("products"),key);
        int before=onShelf(sh,key);
        ensure(balance!=null && p!=null && n>0 && n<=before && unit>=0,"Проверьте количество и цену");
        long amount=returned ? 0 : Math.multiplyExact((long)n,unit);
        JSONObject move=new JSONObject().put("id",id).put("productId",key).put("name",p.optString("name"))
                .put("time",now).put("quantity",n).put("returned",returned).put("priceKop",unit)
                .put("amountKop",amount).put("before",before).put("after",before-n)
                .put("commission",sh.optDouble("commission",0));
        if (returned) SaleBook.stock(p,Math.addExact(p.getInt("stock"),n));
        balance.put("quantity",before-n);
        sh.put("movements",history.put(move));
    }
}
