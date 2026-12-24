package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class StoreStartTest {
    private JSONObject old() throws Exception {
        return new JSONObject().put("id","p1").put("name","Кот в листьях")
                .put("shelfName","Стикер «Кот в листьях»").put("price",99).put("stock",24)
                .put("cost",45).put("photoFile","demo:0").put("status","В наличии");
    }
    private JSONObject with(JSONObject p) throws Exception {
        return StoreStart.empty().put("products",new JSONArray().put(p));
    }
    @Test public void firstStartIsEmptyForEveryProfile() throws Exception {
        JSONObject data=StoreStart.empty();
        ProductTags.load(data);
        for (String section:new String[]{"products","tags","orders","markets","shelves","suppliers","production","supplies","receipts"})
            assertEquals(0,data.getJSONArray(section).length());
        assertFalse(StoreStart.retireSamples(data));
    }
    @Test public void untouchedTemplatesAndOnlyTheirPresetLinksAreRetiredOnce() throws Exception {
        JSONObject data=with(old());
        JSONObject custom=old().put("id","user").put("photoFile","own.png");
        data.getJSONArray("products").put(custom);
        JSONObject shelf=new JSONObject().put("id","s1").put("name","Кофе и мерч")
                .put("usual",new JSONArray().put("p1").put("p2"));
        data.getJSONArray("shelves").put(shelf);
        assertTrue(StoreStart.retireSamples(data));
        assertEquals(1,data.getJSONArray("products").length());
        assertSame(custom,data.getJSONArray("products").get(0));
        assertEquals("own.png",custom.getString("photoFile"));
        assertEquals(1,shelf.getJSONArray("usual").length());
        assertEquals("p2",shelf.getJSONArray("usual").get(0));
        assertFalse(StoreStart.retireSamples(data));
    }
    @Test public void allFiveOldRecordsAreRemovedWithoutChangingTheRealCatalog() throws Exception {
        JSONObject data=with(old());
        JSONArray products=data.getJSONArray("products");
        Object[][] defaults={
            {"p2","Веточка","Значок «Веточка»",120,299,2,"demo:1"},
            {"p3","Закат","Открытка «Закат»",35,150,12,"demo:4"},
            {"p4","Лес","Кружка «Лес»",350,799,3,"demo:2"},
            {"p5","Ветви","Шопер «Ветви»",340,1190,4,"demo:3"}};
        String[] keys={"id","name","shelfName","cost","price","stock","photoFile"};
        for (Object[] row:defaults) {
            JSONObject product=new JSONObject().put("status","В наличии");
            for (int i=0;i<keys.length;i++) product.put(keys[i],row[i]);
            products.put(product);
        }
        JSONObject custom=new JSONObject().put("id","real").put("name","Серия 3").put("stock",7);
        products.put(custom);
        assertTrue(StoreStart.retireSamples(data));
        assertEquals(1,products.length());
        assertSame(custom,products.get(0));
    }
    @Test public void editsCopiesPhotosAndExtraFieldsAreUserData() throws Exception {
        for (JSONObject p:new JSONObject[]{old().put("name","Автор"),old().put("stock",25),
                old().put("price",99.5),old().put("id","copy"),old().put("tagIds",new JSONArray().put("tag")),
                old().put("archived",true),old().put("photoFile","photo.png"),old().put("photoFile","sync-user.png")}) {
            String file=p.optString("photoFile");
            JSONObject data=with(p);
            StoreStart.retireSamples(data);
            assertSame(p,data.getJSONArray("products").get(0));
            if (!file.startsWith("demo:")) assertEquals(file,p.getString("photoFile"));
            else assertFalse(p.has("photoFile"));
        }
    }
    @Test public void salesStocksSuppliesAndCartsKeepTheirLinks() throws Exception {
        for (String key:new String[]{"receipts","shelves","markets","supplies","production","parked","cart","custom"}) {
            JSONObject data=with(old());
            JSONObject child=new JSONObject().put("productId","p1").put("quantity",3);
            data.put(key,new JSONArray().put(new JSONObject().put("lines",new JSONArray().put(child))));
            String history=data.getJSONArray(key).toString();
            StoreStart.retireSamples(data);
            assertEquals(1,data.getJSONArray("products").length());
            assertEquals(history,data.getJSONArray(key).toString());
        }
        JSONObject data=with(old()).put("prices",new JSONObject().put("p1",123));
        StoreStart.retireSamples(data);
        assertEquals(1,data.getJSONArray("products").length());
    }
}
