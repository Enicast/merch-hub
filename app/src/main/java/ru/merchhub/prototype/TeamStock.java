package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/** Cumulative per-room additions. The owner saves them atomically with the reservation.
 * A lost response or a stale poll cannot apply the same stock twice. */
final class TeamStock {
    private TeamStock() {}

    static void record(JSONObject market,JSONObject line,JSONObject product,int units) throws JSONException {
        String room=market.getString("teamId");
        JSONObject extra=line.optJSONObject("restock");
        if (extra==null || !room.equals(extra.optString("room"))) {
            long price=SaleBook.unitPrice(product);
            String name=product.optString("name").trim();
            MarketStock.ensure(price>=0 && price<=1000000000000L && !name.isEmpty() && name.length()<=180 &&
                    !name.matches("(?s).*\\p{C}.*"),
                    "Проверьте название и цену товара");
            extra=new JSONObject().put("room",room).put("name",name).put("priceKop",price);
            line.put("restock",extra);
        }
        extra.put("units",Math.addExact(extra.optInt("units"),units));
    }

    static void overlay(JSONObject market,JSONObject state) throws JSONException {
        JSONArray goods=MarketStock.goods(market),items=state.getJSONArray("items");
        Map<String,JSONObject> byId=new HashMap<>();
        for (int i=0;i<items.length();i++) {
            JSONObject item=items.getJSONObject(i);
            byId.put(item.getString("id"),item);
        }
        for (int i=0;i<goods.length();i++) {
            JSONObject line=goods.getJSONObject(i),extra=line.optJSONObject("restock");
            if (extra==null || !market.optString("teamId").equals(extra.optString("room"))) continue;
            String id=line.getString("id");
            JSONObject item=byId.get(id);
            if (item==null) {
                item=new JSONObject().put("id",id).put("name",extra.getString("name"))
                        .put("priceKop",extra.getLong("priceKop")).put("quantity",0);
                items.put(item);
            }
            int shown=item.optInt("shownAdded",item.optInt("added"));
            int total=extra.getInt("units");
            if (total>shown) item.put("quantity",Math.addExact(item.getInt("quantity"),total-shown))
                    .put("shownAdded",total);
        }
    }

    static boolean pending(JSONObject item) {return item.optInt("shownAdded")>item.optInt("added");}

    static boolean waiting(JSONObject state) {
        JSONArray items=state.optJSONArray("items");
        for (int i=0;items!=null && i<items.length();i++) if (pending(items.optJSONObject(i))) return true;
        return false;
    }

    static JSONObject upload(JSONObject state,JSONArray products,JSONArray files) throws JSONException {
        JSONArray items=state.getJSONArray("items"),send=new JSONArray();
        for (int i=0;i<items.length();i++) {
            JSONObject item=items.getJSONObject(i);
            if (!pending(item)) continue;
            String id=item.getString("id");
            JSONObject product=SaleBook.find(products,id);
            send.put(new JSONObject().put("id",id).put("priceKop",item.getLong("priceKop"))
                    .put("name",item.getString("name")).put("quantity",item.getInt("shownAdded")));
            files.put(product==null || item.optBoolean("photo") ? "" : product.optString("photoFile"));
        }
        return new JSONObject().put("items",send);
    }
}
