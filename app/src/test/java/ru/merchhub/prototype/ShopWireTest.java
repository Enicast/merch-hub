package ru.merchhub.prototype;

import org.junit.Test;
import org.json.JSONObject;
import org.json.JSONArray;

import static org.junit.Assert.*;

public class ShopWireTest {
    private static final String KEY="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final ShopWire.Images PHOTOS=new ShopWire.Images() {
        public String send(String name) {assertEquals("local.png",name);return KEY;}
        public String receive(String hash) {assertEquals(KEY,hash);return "received.png";}
    };
    private static JSONObject shop() throws Exception {
        JSONObject p=new JSONObject().put("id","p").put("name","Значок").put("stock",7)
                .put("price",150).put("cost",50).put("photoFile","local.png").put("status","В наличии");
        JSONObject m=new JSONObject().put("id","m").put("marketState","live").put("teamId","private")
                .put("teamSeq",8).put("goods",new JSONArray().put(new JSONObject().put("id","p")
                .put("quantity",5).put("photoFile","local.png").put("sold",0)));
        return new JSONObject().put("products",new JSONArray().put(p)).put("markets",new JSONArray().put(m))
                .put("receipts",new JSONArray()).put("shelves",new JSONArray()).put("supplies",new JSONArray());
    }

    @Test public void backupWithoutSyncKeepsCartsAndTeamOnDevice() throws Exception {
        JSONObject source=shop().put("cart",new JSONObject().put("name","draft"));
        JSONObject market=source.getJSONArray("markets").getJSONObject(0);
        market.put("webTeam",new JSONObject().put("pending",new JSONArray())).put("syncOwner","other");
        market.put("cart",new JSONObject().put("name","draft"));
        JSONObject copy=ShopWire.backup(source,"Коты").getJSONObject("doc");
        assertEquals("Коты",copy.getString("name"));
        assertEquals(7,copy.getJSONObject("store").getJSONArray("products").getJSONObject(0).getInt("stock"));
        for(String key:new String[]{"local.png","private","syncOwner","cart","webTeam","teamSeq","teamId"})
            assertFalse(copy.toString().contains(key));
        assertTrue(market.has("webTeam"));
        assertTrue(source.has("cart"));
    }

    @Test public void teamQueueAndPathsStayOnThisPhone() throws Exception {
        JSONObject source=shop();
        JSONObject wire=ShopWire.send(source,"Коты","replica",PHOTOS);
        assertFalse(wire.toString().contains("local.png"));
        assertFalse(wire.toString().contains("private"));
        assertFalse(wire.toString().contains("teamSeq"));
        assertTrue(wire.toString().contains(KEY));
        JSONObject answer=new JSONObject().put("doc",wire);
        JSONObject other=ShopWire.receive(new JSONObject(),new JSONObject(answer.toString()),PHOTOS);
        assertFalse(other.getJSONArray("markets").getJSONObject(0).has("teamId"));
        JSONObject local=ShopWire.receive(source,answer,PHOTOS);
        JSONObject market=local.getJSONArray("markets").getJSONObject(0);
        assertEquals(8,market.getInt("teamSeq"));
        assertEquals("private",market.getString("teamId"));
        assertEquals("received.png",market.getJSONArray("goods").getJSONObject(0).getString("photoFile"));
        assertEquals("local.png",source.getJSONArray("products").getJSONObject(0).getString("photoFile"));
    }

    @Test public void webReceiptAndNativeReceiptShareTheSameReport() throws Exception {
        JSONObject nativeShop=shop();
        JSONObject m=nativeShop.getJSONArray("markets").getJSONObject(0);
        m.remove("teamId");m.remove("teamSeq");
        JSONObject wire=ShopWire.send(nativeShop,"Коты","replica",PHOTOS);
        JSONObject store=wire.getJSONObject("store");
        m=store.getJSONArray("markets").getJSONObject(0);
        m.put("receiptsKop",15000).put("lastNumber",1).put("receiptCount",1);
        m.getJSONArray("goods").getJSONObject(0).put("sold",1);
        store.getJSONArray("products").getJSONObject(0).put("stock",6);
        JSONObject item=new JSONObject().put("productId","p").put("quantity",1).put("name","Значок")
                .put("priceKop",15000).put("costKop",5000).put("discountKop",0);
        store.getJSONArray("receipts").put(new JSONObject().put("id","web").put("marketId","m").put("time",100)
                .put("totalKop",15000).put("payment","Наличные").put("lines",new JSONArray().put(item)));
        JSONObject next=ShopWire.receive(nativeShop,new JSONObject().put("doc",wire),PHOTOS);
        JSONArray lines=new JSONArray().put(new JSONObject().put("id","p").put("quantity",2).put("priceKop",15000));
        next=SaleBook.record(next,"native","2026-12-01",200,"m",lines,"Наличные","",false);
        assertEquals(4,next.getJSONArray("products").getJSONObject(0).getInt("stock"));
        MarketReport report=MarketReport.read(next.getJSONArray("markets").getJSONObject(0),next.getJSONArray("receipts"),0,null);
        assertEquals(45000,report.revenue);
        assertEquals(30000,report.profit);
    }
}
