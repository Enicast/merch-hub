package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Iterator;

/** Android-only filenames, open baskets and team transport state never cross shop replicas. */
final class ShopWire {
    interface Images {
        String send(String file) throws Exception;
        String receive(String hash) throws Exception;
    }
    private static final String[] LOCAL={"teamId","teamSeq","webTeam","cart","unmatched"};
    private static void strip(Object value) throws JSONException {
        if(value instanceof JSONObject) {
            JSONObject obj=(JSONObject)value;
            obj.remove("photoFile");
            Iterator<String> keys=obj.keys();
            while(keys.hasNext()) strip(obj.get(keys.next()));
        } else if(value instanceof JSONArray) {
            JSONArray rows=(JSONArray)value;
            for(int i=0;i<rows.length();i++) strip(rows.get(i));
        }
    }
    static JSONObject backup(JSONObject source,String name) throws Exception {
        return new JSONObject().put("doc",send(source,name,null,null));
    }
    static JSONObject send(JSONObject source,String name,String replica,Images images) throws Exception {
        JSONObject store=new JSONObject(source.toString());
        store.remove("cart");
        JSONArray products=store.optJSONArray("products");
        for (int i=0;products!=null && i<products.length();i++) {
            JSONObject p=products.getJSONObject(i);
            String file=p.optString("photoFile");
            p.remove("imageKey");
            if (images!=null&&!file.isEmpty())p.put("imageKey",images.send(file));
        }
        strip(store);
        JSONArray markets=store.optJSONArray("markets");
        for (int i=0;markets!=null && i<markets.length();i++) {
            JSONObject m=markets.getJSONObject(i);
            if(replica==null)m.remove("syncOwner");
            else if(m.has("teamId"))m.put("syncOwner",replica);
            else if(replica.equals(m.optString("syncOwner")))m.remove("syncOwner");
            for(String key:LOCAL)m.remove(key);
        }
        return new JSONObject().put("name",name).put("store",store);
    }
    static JSONObject receive(JSONObject source,JSONObject result,Images images) throws Exception {
        JSONObject next=result.getJSONObject("doc").getJSONObject("store");
        strip(next);
        JSONArray products=next.getJSONArray("products");
        for(int i=0;i<products.length();i++){
            JSONObject p=products.getJSONObject(i);
            if (p.has("imageKey")) {
                String hash=p.getString("imageKey");
                if (!hash.matches("[a-f0-9]{64}"))throw new JSONException("Invalid image reference");
                p.put("photoFile",images.receive(hash));
                p.remove("imageKey");
            }
        }
        JSONArray markets=next.getJSONArray("markets"),prev=source.optJSONArray("markets");
        for(int i=0;prev!=null && i<prev.length();i++) {
            JSONObject old=prev.getJSONObject(i);
            JSONObject m=SaleBook.find(markets,old.getString("id"));
            if(old.has("teamId") && !MarketStock.live(m))throw new JSONException("Active team");
            if (m!=null)for(String key:LOCAL)if(old.has(key))m.put(key,old.get(key));
        }
        for(int i=0;i<markets.length();i++)references(products,markets.getJSONObject(i).optJSONArray("goods"));
        JSONArray receipts=next.getJSONArray("receipts");
        for(int i=0;i<receipts.length();i++)references(products,receipts.getJSONObject(i).getJSONArray("lines"));
        JSONArray supplies=next.getJSONArray("supplies");
        for(int i=0;i<supplies.length();i++)references(products,supplies.getJSONObject(i).getJSONArray("lines"));
        next.getJSONArray("shelves");
        return next;
    }
    private static void references(JSONArray products,JSONArray rows) throws JSONException {
        for(int i=0;rows!=null && i<rows.length();i++) {
            JSONObject r=rows.getJSONObject(i);
            JSONObject p=SaleBook.find(products,r.optString("productId",r.optString("id")));
            if(p!=null && p.has("photoFile"))r.put("photoFile",p.getString("photoFile"));
        }
    }
}
