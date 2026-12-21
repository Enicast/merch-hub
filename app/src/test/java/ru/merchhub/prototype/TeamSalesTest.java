package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class TeamSalesTest {
    private JSONObject start() throws Exception {
        JSONObject p=new JSONObject().put("id","p").put("stock",2).put("price",10).put("cost",3);
        JSONObject line=new JSONObject().put("id","p").put("quantity",1).put("sold",0);
        JSONObject m=new JSONObject().put("id","m").put("marketState",MarketStock.LIVE)
                .put("goods",new JSONArray().put(line)).put("teamId","room");
        JSONObject another=new JSONObject().put("id","other").put("marketState",MarketStock.RESERVED)
                .put("goods",new JSONArray().put(new JSONObject(line.toString())));
        return new JSONObject().put("markets",new JSONArray().put(m).put(another))
                .put("products",new JSONArray().put(p));
    }

    private JSONObject check() throws Exception {
        return TeamSales.ticket(new JSONArray().put(new JSONObject().put("id","p").put("priceKop",1000)
                .put("quantity",1)),CashRegister.CARD);
    }

    @Test public void concurrentOfflineSalesBothCountAndDoNotStealAnotherReservation() throws Exception {
        JSONObject data=start(), mine=check(), other=check();
        data=TeamSales.merge(data,"m","room",new JSONArray(),new JSONArray().put(mine));
        JSONArray server=new JSONArray().put(other.put("seq",1).put("seller","Катя"))
                .put(mine.put("seq",2).put("seller","Автор"));
        data=TeamSales.merge(data,"m","room",server,new JSONArray().put(mine));
        data=TeamSales.merge(data,"m","room",server,new JSONArray());
        JSONObject m=MarketStock.require(data,"m");
        assertEquals(2,m.getLong("teamSeq"));
        assertEquals(2000,m.getLong("receiptsKop"));
        assertEquals(2,m.getInt("receiptCount"));
        assertEquals(2,MarketStock.goods(m).getJSONObject(0).getInt("sold"));
        assertEquals(1,data.getJSONArray("products").getJSONObject(0).getInt("stock"));
        assertEquals(0,MarketStock.remaining(MarketStock.goods(m).getJSONObject(0)));
        assertEquals(other.getLong("time"),data.getJSONArray("receipts").getJSONObject(1).getLong("time"));
        m.remove("teamId");
        SaleBook.reverse(data,m,data.getJSONArray("receipts").getJSONObject(0),100L);
        assertEquals(1,data.getJSONArray("products").getJSONObject(0).getInt("stock"));
        SaleBook.reverse(data,m,data.getJSONArray("receipts").getJSONObject(1),200L);
        assertEquals(2,data.getJSONArray("products").getJSONObject(0).getInt("stock"));
    }

    @Test public void closingRequiresTheTeamToFinishAndOverageToBeExplained() throws Exception {
        JSONObject data=TeamSales.merge(start(),"m","room",new JSONArray(),new JSONArray().put(check()).put(check()));
        java.util.Map<String,Integer> counts=java.util.Collections.singletonMap("p",0);
        assertThrows(IllegalArgumentException.class,() -> MarketStock.close(data,"m",counts,"Проверили",0,null,1L));
        MarketStock.require(data,"m").remove("teamId");
        assertThrows(IllegalArgumentException.class,() -> MarketStock.close(data,"m",counts,"",0,null,1L));
        MarketStock.close(data,"m",counts,"Два чека на одну единицу",0,null,1L);
        assertTrue(MarketStock.require(data,"m").has("finalReport"));
        assertEquals(1,data.getJSONArray("products").getJSONObject(0).getInt("stock"));
    }

    @Test public void cursorCannotSkipAnUnreceivedSale() throws Exception {
        JSONObject data=start();
        JSONArray future=new JSONArray().put(check().put("seq",2).put("seller","Катя"));
        assertThrows(IllegalArgumentException.class,() -> TeamSales.merge(data,"m","room",future,new JSONArray()));
        assertFalse(data.has("receipts"));
    }

    @Test public void acknowledgementDoesNotEraseSalesAddedWhileSending() throws Exception {
        JSONObject a=check(),b=check();
        JSONArray pending=new JSONArray().put(a).put(b);
        JSONArray disk=new JSONArray(pending.toString());
        JSONArray remaining=TeamSales.remaining(disk,new JSONArray().put(a));
        assertEquals(1,remaining.length());
        assertEquals(b.getString("request"),remaining.getJSONObject(0).getString("request"));
        assertEquals(0,TeamSales.available(new JSONObject().put("id","p").put("quantity",1),remaining));
    }
}
