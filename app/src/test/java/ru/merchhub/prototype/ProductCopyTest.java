package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.LinkedHashSet;

import static org.junit.Assert.*;

public class ProductCopyTest {
    private JSONObject pin() throws Exception {
        return new JSONObject().put("id","original").put("name","Веточка")
                .put("shelfName","Значок «Веточка»").put("price",299.50).put("cost",110.25)
                .put("stock",8).put("status","В наличии").put("photoFile","example.png");
    }

    @Test public void changingOrDiscardingDraftDoesNotAffectOriginal() throws Exception {
        JSONObject source=pin().put("archived",true).put("sold",5);
        JSONObject data=new JSONObject().put("products",new JSONArray().put(source));
        ProductTags tags=ProductTags.load(data);
        tags.assign(source,new LinkedHashSet<>(Arrays.asList(tags.create("Значок"), tags.create("Лес"))));
        String before=data.toString();
        JSONObject draft=ProductCopy.draft(source,tags);
        assertEquals("Веточка (копия)",draft.getString("name"));
        assertFalse(draft.has("shelfName"));
        assertEquals("В наличии",draft.getString("status"));
        assertEquals(299.50,draft.getDouble("price"),0);
        assertEquals(110.25,draft.getDouble("cost"),0);
        assertEquals("example.png",draft.getString("photoFile"));
        assertEquals(tags.selection(source),tags.selection(draft));
        assertEquals(2,tags.selection(draft).size());
        assertFalse(draft.has("sold"));
        assertFalse(draft.has("archived"));
        draft.getJSONArray("tagIds").remove(0);
        draft.put("name","Лист").put("stock",25).remove("photoFile");
        assertEquals(before,data.toString());
    }

    @Test public void multipleCopiesHaveIndependentStockEvenWhenOriginalIsReserved() throws Exception {
        JSONObject source=pin();
        source.remove("photoFile");
        JSONArray products=new JSONArray().put(source);
        JSONObject market=new JSONObject().put("id","m").put("marketState",MarketStock.RESERVED)
                .put("goods",new JSONArray().put(new JSONObject().put("id","original").put("quantity",6)));
        JSONObject data=new JSONObject().put("products",products).put("markets",new JSONArray().put(market));
        ProductTags tags=ProductTags.load(data);
        JSONObject first=ProductCopy.draft(source,tags);
        JSONObject second=ProductCopy.draft(source,tags);
        products.put(first).put(second);
        assertNotEquals(first.getString("id"),second.getString("id"));
        assertFalse(first.has("photoFile"));
        assertEquals(2,MarketStock.free(data,source,null,null));
        assertEquals(8,MarketStock.free(data,first,null,null));
        SaleBook.stock(first,3);
        assertEquals(8,MarketStock.free(data,second,null,null));
        assertEquals(2,MarketStock.free(data,source,null,null));
    }
}
