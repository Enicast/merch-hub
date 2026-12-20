package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class StoreTest {
    private static final String DAY = "2026-06-12";

    private JSONObject catalog() throws Exception {
        JSONObject p = new JSONObject().put("id","p").put("stock",2).put("price",299)
                .put("status","В наличии").put("name","Веточка");
        JSONObject m = new JSONObject().put("id","m").put("date",DAY).put("accepted",true);
        return new JSONObject().put("products",new JSONArray().put(p)).put("markets",new JSONArray().put(m));
    }

    private JSONObject line(int n) throws Exception {
        return new JSONObject().put("id","p").put("quantity",n).put("priceKop",25000L);
    }

    @Test public void anyTagOrAllWithSearch() throws Exception {
        ProductTags tags = ProductTags.load(new JSONObject());
        String leaf = tags.create("Листья"), pin = tags.create("Значки");
        Set<String> both = new LinkedHashSet<>(Arrays.asList(leaf,pin));
        JSONObject p = catalog().getJSONArray("products").getJSONObject(0);
        tags.assign(p,Collections.singleton(pin));
        assertTrue(tags.matches(p,"Вет",both,false));
        assertFalse(tags.matches(p,"не подходит",both,false));
        assertFalse(tags.matches(p,"",both,true));
        assertTrue(tags.matches(p,"",Collections.emptySet(),false));
        tags.assign(p,both);
        assertTrue(tags.matches(p,"листья",both,true));
    }

    @Test public void actualPriceIsLockedAndCheckoutIsIdempotent() throws Exception {
        JSONObject original = catalog();
        MarketStock.select(original,"m",Collections.singletonMap("p",2),true);
        MarketStock.pack(MarketStock.require(original,"m"),"p",true);
        MarketStock.start(original,"m",1L);
        JSONArray cart = new JSONArray().put(line(1));
        JSONObject next = SaleBook.record(original,"r",DAY,1L,"m",cart);
        assertEquals(2,SaleBook.find(original.getJSONArray("products"),"p").getInt("stock"));
        JSONObject item = SaleBook.find(next.getJSONArray("products"),"p");
        assertEquals(1,item.getInt("stock"));
        assertEquals(299,item.getInt("price"));
        item.put("price",320);
        assertEquals(250,SaleBook.find(next.getJSONArray("markets"),"m").getDouble("revenue"),0);
        assertThrows(IllegalArgumentException.class,() -> SaleBook.record(next,"r",DAY,2L,"m",cart));
        assertEquals(1,item.getInt("stock"));
        JSONObject last = SaleBook.record(next,"r2",DAY,3L,"m",cart);
        SaleBook.find(last.getJSONArray("markets"),"m").put("salesDone",true);
        SaleBook.Summary summary = SaleBook.summary(last.getJSONArray("receipts"),last.getJSONArray("markets"),DAY);
        assertTrue(summary.market);
        assertEquals(2,summary.receipts);
        assertEquals(500,summary.revenue,0);
        assertEquals("Закончилось",last.getJSONArray("products").getJSONObject(0).getString("status"));
    }

    @Test public void invalidBasketCannotPartiallyDeduct() throws Exception {
        JSONObject original = catalog();
        JSONArray bad = new JSONArray().put(line(1)).put(line(1).put("id","missing"));
        assertThrows(IllegalArgumentException.class,() -> SaleBook.record(original,"r",DAY,1L,"",bad));
        assertThrows(IllegalArgumentException.class,() -> SaleBook.record(original,"r",DAY,1L,"",new JSONArray().put(line(3))));
        assertFalse(original.has("receipts"));
        assertEquals(2,original.getJSONArray("products").getJSONObject(0).getInt("stock"));
        assertEquals(9950,SaleBook.kopecks("99,50"));
        assertThrows(IllegalArgumentException.class,() -> SaleBook.kopecks("-1"));
        assertThrows(IllegalArgumentException.class,() -> SaleBook.kopecks("12.345"));
    }

    @Test public void legacyTotalIsNotAnotherReceipt() throws Exception {
        JSONObject data = catalog();
        data.getJSONArray("markets").getJSONObject(0).put("revenue",1200).put("salesDone",true);
        SaleBook.Summary summary = SaleBook.summary(new JSONArray(),data.getJSONArray("markets"),DAY);
        assertEquals(1200,summary.revenue,0);
        assertEquals(0,summary.receipts);
        assertThrows(IllegalArgumentException.class,() -> SaleBook.record(data,"r",DAY,1L,"m",new JSONArray().put(line(1))));
    }
}
