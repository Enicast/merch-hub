package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashSet;
import java.util.Set;

final class BoothPlan {
    static String zone(JSONObject m,String key) {
        JSONObject zones=m.optJSONObject("zones");
        return zones==null ? "" : zones.optString(key);
    }
    static Set<String> zones(JSONObject m) {
        Set<String> result=new LinkedHashSet<>();
        JSONArray goods=MarketStock.goods(m);
        for (int i=0;i<goods.length();i++) {
            String name=zone(m,goods.optJSONObject(i).optString("id"));
            if (!name.isEmpty()) result.add(name);
        }
        return result;
    }
    static void assign(JSONObject m,String old,String label,Set<String> ids) throws JSONException {
        MarketStock.ensure(!MarketStock.live(m) && !m.has("finalReport"),"Состав уже зафиксирован");
        MarketStock.ensure(label.length()<=32 && (ids.isEmpty() || !label.isEmpty()),"Укажите название до 32 символов");
        JSONObject zones=new JSONObject();
        JSONArray goods=MarketStock.goods(m);
        for (int i=0;i<goods.length();i++) {
            String key=goods.getJSONObject(i).getString("id"), name=zone(m,key);
            if (ids.contains(key)) zones.put(key,label);
            else if (!name.isEmpty() && !old.equals(name)) zones.put(key,name);
        }
        m.put("zones",zones);
    }
    static JSONObject event(String product,String undo) throws JSONException {
        JSONObject e=new JSONObject().put("request",TeamSales.id()).put("time",System.currentTimeMillis())
                .put("kind",undo.isEmpty() ? "ask" : "undo").put("product",product);
        if (!undo.isEmpty()) e.put("target",undo);
        return e;
    }
    static void apply(JSONObject m,JSONObject event) throws JSONException {
        String key=event.getString("product");
        MarketStock.ensure(SaleBook.find(MarketStock.goods(m),key)!=null,"Товар не входит в маркет");
        JSONObject demand=m.optJSONObject("demand");
        if (demand==null) m.put("demand",demand=new JSONObject());
        JSONObject requests=demand.optJSONObject(key);
        if (requests==null) demand.put(key,requests=new JSONObject());
        if ("undo".equals(event.getString("kind"))) requests.put(event.getString("target"),false);
        else if (!requests.has(event.getString("request"))) requests.put(event.getString("request"),true);
    }
    static int requests(JSONObject m,String key) {
        JSONObject demand=m.optJSONObject("demand");
        JSONObject requests=demand==null ? null : demand.optJSONObject(key);
        int n=0;
        if (requests!=null) {
            java.util.Iterator<String> names=requests.keys();
            while (names.hasNext()) if (requests.optBoolean(names.next())) n++;
        }
        return n;
    }
    static String summary(JSONObject m) {
        StringBuilder text=new StringBuilder();
        JSONArray items=MarketStock.goods(m);
        for (int i=0;i<items.length();i++) {
            JSONObject p=items.optJSONObject(i);
            int n=requests(m,p.optString("id"));
            if (n>0) text.append(p.optString("name")).append(" · продано ").append(p.optInt("sold"))
                    .append(" из ").append(p.optInt("quantity")).append(" · спросили ").append(n).append(" раз\n");
        }
        return text.toString().trim();
    }
}
