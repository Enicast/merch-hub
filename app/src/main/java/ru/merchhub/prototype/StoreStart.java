package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;

/** A missing store and an unreadable store are handled separately by the activity. */
final class StoreStart {
    private StoreStart() {}

    static JSONObject empty() {
        JSONObject data=new JSONObject();
        try {
            for (String section:new String[]{"products","shelves","markets","suppliers","orders","production",
                    "supplies","tags","receipts"}) data.put(section,new JSONArray());
            data.put("lowThreshold",5);
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        return data;
    }

    // Only the complete old record is eligible. A name, short id or stock alone
    // cannot identify an example. Additional fields (tags, notes, etc.) protect it.
    private static boolean unchanged(JSONObject p) {
        if (p.length()!=8 || !"В наличии".equals(p.opt("status"))) return false;
        switch (p.optString("id")) {
            case "p1": return matches(p,0,"Кот в листьях","Стикер «Кот в листьях»",45,99,24);
            case "p2": return matches(p,1,"Веточка","Значок «Веточка»",120,299,2);
            case "p3": return matches(p,4,"Закат","Открытка «Закат»",35,150,12);
            case "p4": return matches(p,2,"Лес","Кружка «Лес»",350,799,3);
            case "p5": return matches(p,3,"Ветви","Шопер «Ветви»",340,1190,4);
            default: return false;
        }
    }

    private static boolean matches(JSONObject p,int image,String name,String label,int cost,int price,int stock) {
        return ("demo:"+image).equals(p.opt("photoFile")) && name.equals(p.opt("name"))
                && label.equals(p.opt("shelfName")) && p.optDouble("cost")==cost
                && p.optDouble("price")==price && p.optDouble("stock")==stock;
    }

    private static boolean presetList(JSONObject shelf) {
        JSONArray list=shelf.optJSONArray("usual");
        if (list==null) return false;
        return ("s1".equals(shelf.optString("id")) && "Кофе и мерч".equals(shelf.optString("name"))
                && list.length()==2 && "p1".equals(list.opt(0)) && "p2".equals(list.opt(1)))
                || ("s2".equals(shelf.optString("id")) && "Арт-лавка".equals(shelf.optString("name"))
                && list.length()==1 && "p3".equals(list.opt(0)));
    }

    // Include keys as well as values: prices, zones and counters can use product
    // ids as keys. Keep unknown dependencies, including archived and parked sales.
    private static boolean referenced(Object value,String id,JSONObject candidate) {
        if (value==candidate) return false;
        if (value instanceof JSONArray) {
            JSONArray rows=(JSONArray)value;
            for (int i=0;i<rows.length();i++) if (referenced(rows.opt(i),id,candidate)) return true;
        } else if (value instanceof JSONObject) {
            JSONObject obj=(JSONObject)value;
            for (Iterator<String> it=obj.keys();it.hasNext();) {
                String key=it.next();
                if ("usual".equals(key) && presetList(obj)) continue;
                if (key.equals(id) || referenced(obj.opt(key),id,candidate)) return true;
            }
        }
        return id.equals(value);
    }

    static boolean retireSamples(JSONObject data) throws JSONException {
        JSONArray products=data.optJSONArray("products");
        if (products==null) return false;
        java.util.Set<String> retired=new java.util.HashSet<>();
        boolean changed=false;
        for (int i=products.length()-1;i>=0;i--) {
            JSONObject p=products.optJSONObject(i);
            if (p==null || !p.optString("photoFile").matches("demo:[0-8]")) continue;
            String id=p.optString("id");
            if (unchanged(p) && !referenced(data,id,p)) {
                products.remove(i);
                retired.add(id);
            } else {
                // A reference to a retired built-in picture is not a user file.
                p.remove("photoFile");
            }
            changed=true;
        }
        JSONArray shelves=data.optJSONArray("shelves");
        for (int i=0;shelves!=null && i<shelves.length();i++) {
            JSONObject shelf=shelves.optJSONObject(i);
            if (shelf==null || !presetList(shelf)) continue;
            JSONArray list=shelf.getJSONArray("usual");
            for (int n=list.length()-1;n>=0;n--) if (retired.contains(list.optString(n))) list.remove(n);
        }
        return changed;
    }
}
