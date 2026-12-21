package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class BoothTest {
    private JSONObject row(String id,int quantity) throws Exception {
        return new JSONObject().put("id",id).put("priceKop",10000).put("quantity",quantity);
    }
    private JSONObject store() throws Exception {
        JSONArray products=new JSONArray(),goods=new JSONArray();
        for (String id:new String[]{"a","b"}) {
            products.put(new JSONObject().put("id",id).put("stock",10).put("price",100).put("cost",10));
            goods.put(row(id,10).put("sold",0).put("name",id));
        }
        JSONObject offer=new JSONObject().put("ids",new JSONArray().put("a").put("b"))
                .put("units",3).put("base",10000).put("amount",25000);
        JSONObject market=new JSONObject().put("id","m").put("marketState",MarketStock.LIVE)
                .put("goods",goods).put("deals",new JSONArray().put(offer));
        return new JSONObject().put("products",products).put("markets",new JSONArray().put(market));
    }

    @Test public void mixedSetAndRemainderUseExactKopecksAndRefund() throws Exception {
        JSONObject data=store();
        JSONArray cart=new JSONArray().put(row("a",2)).put(row("b",2));
        data=SaleBook.record(data,"c","2026-01-01",50,"m",cart);
        JSONObject m=MarketStock.require(data,"m");
        MarketReport report=MarketReport.read(m,data.getJSONArray("receipts"),0,null);
        assertEquals(35000,report.revenue);
        assertEquals(31000,report.profit);
        assertEquals(35000,report.products.get("a").revenue+report.products.get("b").revenue);
        cart.getJSONObject(0).put("quantity",4);
        assertEquals(50000,MarketOffers.quote(cart,m).total);
        cart.getJSONObject(0).put("priceKop",8000);
        assertEquals(52000,MarketOffers.quote(cart,m).total);
        cart.remove(0);
        data=SaleBook.record(data,"c","2026-01-01",70,"m",cart,"Карта","",true);
        m=MarketStock.require(data,"m");
        assertEquals(20000,m.optLong("receiptsKop"));
        SaleBook.reverse(data,m,data.getJSONArray("receipts").getJSONObject(0),100);
        assertEquals(0,m.optLong("receiptsKop"));
        assertEquals(10,data.getJSONArray("products").getJSONObject(1).getInt("stock"));
    }

    @Test public void sketchIncomeIsSeparateAndOnlyPaidReadyWorkCanBeGiven() throws Exception {
        JSONObject data=store(), m=MarketStock.require(data,"m");
        SketchBook.add(data,m,"j","secret","19:00",70000,10000,"Наличные",1);
        assertThrows(IllegalArgumentException.class,() -> SketchBook.deliver(m,"j"));
        SketchBook.require(m,"j").put("ready",true);
        assertThrows(IllegalArgumentException.class,() -> SketchBook.deliver(m,"j"));
        assertThrows(IllegalArgumentException.class,() -> SketchBook.pay(data,m,"j",60001,"Карта",2));
        MarketReport r=MarketReport.read(m,data.getJSONArray("receipts"),0,null);
        assertEquals(10000,r.sketchKop);
        SketchBook.pay(data,m,"j",60000,"Карта",3);
        JSONArray board=SketchBook.publicQueue(m);
        assertFalse(board.toString().contains("secret"));
        assertEquals(3,board.getJSONObject(0).length());
        board.getJSONObject(0).put("status","delivered");
        SketchBook.receive(m,board);
        SketchBook.receive(m,board);
        assertThrows(IllegalArgumentException.class,() -> SketchBook.deliver(m,"j"));
        r=MarketReport.read(m,data.getJSONArray("receipts"),5000,null);
        assertEquals(70000,r.revenue);
        assertEquals(65000,r.profit);
        assertEquals(10000,new CashRegister(r).cash);
        assertEquals(60000,new CashRegister(r).card);
        assertEquals(0,r.checks.size());
        assertTrue(r.products.isEmpty());
        assertEquals(0,r.quantity);
        java.util.Map<String,Integer> counts=new java.util.HashMap<>();
        counts.put("a",10);
        counts.put("b",10);
        MarketStock.close(data,"m",counts,"",5000,new JSONArray(),20);
        assertEquals(70000,m.getJSONObject("finalReport").getLong("sketchKop"));
    }

    @Test public void independentOfflineRequestsReplayAndUndoWithoutCharging() throws Exception {
        JSONObject data=store();
        MarketStock.require(data,"m").put("teamId","room");
        JSONObject mine=BoothPlan.event("a",""),other=BoothPlan.event("a","");
        JSONObject undo=BoothPlan.event("a",mine.getString("request"));
        data=TeamSales.merge(data,"m","room",new JSONArray(),new JSONArray().put(mine).put(undo));
        JSONArray remote=new JSONArray().put(other.put("seq",1)).put(mine.put("seq",2)).put(undo.put("seq",3));
        data=TeamSales.merge(data,"m","room",remote,new JSONArray());
        data=TeamSales.merge(data,"m","room",remote,new JSONArray());
        JSONObject m=MarketStock.require(data,"m");
        assertEquals(1,BoothPlan.requests(m,"a"));
        assertEquals(3,m.getLong("teamSeq"));
        assertEquals(0,m.optLong("receiptsKop"));
        assertEquals(10,data.getJSONArray("products").getJSONObject(0).getInt("stock"));
    }

    @Test public void parkedTransferIsRepricedUntilPaidAndCannotBeRecordedTwice() throws Exception {
        JSONObject data=store(), m=MarketStock.require(data,"m");
        JSONArray cart=new JSONArray().put(row("a",2));
        MarketDrafts.park(m,"sale",cart,2,"");
        JSONObject draft=MarketDrafts.list(m).getJSONObject(0);
        assertEquals(20000,draft.getLong("totalKop"));
        JSONArray picked=draft.getJSONArray("cart");
        picked.put(row("b",1));
        long due=MarketOffers.quote(picked,m).total;
        assertEquals(25000,due);
        assertEquals(10,data.getJSONArray("products").getJSONObject(0).getInt("stock"));
        JSONObject paid=SaleBook.record(data,"sale","2026-01-01",50,"m",picked,CashRegister.TRANSFER,"",false);
        assertEquals(0,MarketDrafts.list(MarketStock.require(paid,"m")).length());
        assertEquals(due,paid.getJSONArray("receipts").getJSONObject(0).getLong("totalKop"));
        assertThrows(IllegalArgumentException.class,() ->
                SaleBook.record(paid,"sale","2026-01-01",51,"m",picked,CashRegister.TRANSFER,"",false));
        assertEquals(8,paid.getJSONArray("products").getJSONObject(0).getInt("stock"));
    }

    @Test public void zonesAreOptionalAndCanBeRenamedPerMarket() throws Exception {
        JSONObject m=MarketStock.require(store(),"m");
        m.put("marketState",MarketStock.RESERVED);
        BoothPlan.assign(m,"","Стенд",new java.util.HashSet<>(java.util.Arrays.asList("a","b")));
        BoothPlan.assign(m,"Стенд","Левый стенд",java.util.Collections.singleton("b"));
        assertEquals("",BoothPlan.zone(m,"a"));
        assertEquals("Левый стенд",BoothPlan.zone(m,"b"));
        assertEquals(1,BoothPlan.zones(m).size());
    }
}
