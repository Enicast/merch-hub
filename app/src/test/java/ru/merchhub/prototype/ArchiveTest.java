package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.*;

public class ArchiveTest {
    private JSONObject row(String id) throws Exception {
        return new JSONObject().put("id",id).put("name",id);
    }
    private JSONObject data() throws Exception {
        return new JSONObject().put("products",new JSONArray().put(row("p").put("stock",10).put("price",80)))
                .put("markets",new JSONArray().put(row("m")))
                .put("shelves",new JSONArray().put(row("s")))
                .put("receipts",new JSONArray().put(row("r").put("marketId","m").put("totalKop",8000)));
    }
    private JSONObject product(JSONObject d) throws Exception {return d.getJSONArray("products").getJSONObject(0);}
    private void save(JSONObject d,String id,boolean reserve) throws Exception {
        ShelfStock.save(d,"s",id,Collections.singletonMap("p",4),Collections.emptyMap(),reserve,1);
    }
    @Test public void hideRestoreAndRemoveWithHistory() throws Exception {
        JSONObject d=data();
        MarketStock.select(d,"m",Collections.singletonMap("p",4),true);
        Archive.change(d,"markets","","m",false,true);
        assertEquals(0,Archive.visible(d.getJSONArray("markets")).length());
        assertEquals(6,MarketStock.free(d,product(d),null,null));
        assertThrows(IllegalArgumentException.class,() -> Archive.change(d,"products","","p",true,false));
        Archive.change(d,"markets","","m",false,false);
        assertEquals(1,Archive.visible(d.getJSONArray("markets")).length());
        Archive.change(d,"markets","","m",true,false);
        assertEquals(10,MarketStock.free(d,product(d),null,null));
        JSONObject receipt=d.getJSONArray("receipts").getJSONObject(0);
        assertEquals("m",receipt.getString("venue"));
        assertEquals("",receipt.getString("marketId"));
        assertEquals(8000,receipt.getInt("totalKop"));
    }

    @Test public void shelfStockReturnsOnceEvenAfterDeletingDocument() throws Exception {
        JSONObject d=data();
        save(d,"first",true);
        ShelfStock.pack(ShelfStock.shipment(d,"s","first"),"p",true);
        ShelfStock.transfer(d,"s","first",2);
        Archive.change(d,"supplies","","first",true,false);
        assertEquals(6,product(d).getInt("stock"));
        assertThrows(IllegalArgumentException.class,() -> Archive.change(d,"products","","p",true,false));
        save(d,"second",true);
        assertEquals(2,ShelfStock.shipment(d,"s","second").getInt("number"));
        Archive.change(d,"shelves","","s",true,false);
        assertEquals(10,product(d).getInt("stock"));
        assertEquals(0,d.getJSONArray("supplies").length());
        assertThrows(IllegalArgumentException.class,() -> Archive.change(d,"shelves","","s",true,false));
    }

    @Test public void productDeletionCleansUnreservedLists() throws Exception {
        JSONObject d=data();
        MarketStock.select(d,"m",Collections.singletonMap("p",3),false);
        save(d,"draft",false);
        Archive.change(d,"products","","p",false,true);
        assertFalse(SaleBook.available(product(d)));
        Archive.change(d,"products","","p",false,false);
        assertTrue(SaleBook.available(product(d)));
        Archive.change(d,"products","","p",true,false);
        assertEquals(0,d.getJSONArray("products").length());
        assertEquals(0,MarketStock.goods(MarketStock.require(d,"m")).length());
        assertTrue(ShelfStock.is(ShelfStock.shipment(d,"s","draft"),ShelfStock.CANCELLED));
    }
}
