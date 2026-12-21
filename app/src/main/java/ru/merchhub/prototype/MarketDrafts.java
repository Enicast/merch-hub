package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Parked carts are drafts, not sales or additional reservations. */
final class MarketDrafts {
    private MarketDrafts() {}

    static JSONArray list(JSONObject market) {
        JSONArray carts=market.optJSONArray("parked");
        return carts==null ? new JSONArray() : carts;
    }

    static void park(JSONObject market,String id,JSONArray cart,int method,String seller) throws JSONException {
        MarketStock.ensure(MarketStock.live(market) && cart.length()>0,"Нужен открытый чек");
        store(market,id,cart,method,seller,MarketOffers.quote(cart,market).total);
    }

    static void store(JSONObject store,String id,JSONArray cart,int method,String seller,long amount) throws JSONException {
        JSONArray carts=list(store);
        remove(store,id);
        carts.put(new JSONObject().put("id",id).put("cart",new JSONArray(cart.toString()))
                .put("method",method).put("seller",seller).put("totalKop",amount));
        store.put("parked",carts);
    }

    static void remove(JSONObject market,String id) {
        JSONArray carts=list(market);
        for (int i=carts.length()-1;i>=0;i--)
            if (id.equals(carts.optJSONObject(i).optString("id"))) carts.remove(i);
    }

    static boolean favorite(JSONObject market,JSONObject p) {
        JSONObject line=SaleBook.find(MarketStock.goods(market),p.optString("id"));
        return line!=null && line.optBoolean("favorite");
    }
}
