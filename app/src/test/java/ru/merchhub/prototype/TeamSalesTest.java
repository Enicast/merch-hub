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

    @Test public void liveStockProtectsOtherReservationsAndKeepsSoldUnits() throws Exception {
        JSONObject data=start(),m=MarketStock.require(data,"m");
        java.util.Map<String,Integer> extra=java.util.Collections.singletonMap("p",1);
        assertThrows(IllegalArgumentException.class,() -> MarketStock.add(data,"m",extra));
        JSONObject p=data.getJSONArray("products").getJSONObject(0);
        p.put("name","Значок").put("stock",4);
        data.getJSONArray("products").put(new JSONObject().put("id","new").put("name","Кот")
                .put("stock",3).put("price",42));
        m.remove("teamId");
        JSONObject line=MarketStock.goods(m).getJSONObject(0);
        line.put("sold",1);
        MarketStock.add(data,"m",extra);
        assertEquals(1,line.getInt("sold"));
        assertEquals(2,line.getInt("quantity"));
        assertEquals(2,MarketStock.free(data,p,null,null));
        MarketStock.add(data,"m",java.util.Collections.singletonMap("new",3));
        assertEquals(2,MarketStock.goods(m).length());
        assertTrue(MarketStock.goods(m).getJSONObject(1).getBoolean("packed"));
        assertEquals(3,MarketStock.sellable(data,data.getJSONArray("products").getJSONObject(1),"m"));
        assertThrows(IllegalArgumentException.class,() -> MarketStock.add(data,"other",extra));
        assertThrows(IllegalArgumentException.class,() -> MarketStock.add(data,"m",java.util.Collections.singletonMap("p",3)));
    }

    @Test public void ownerOfflineRestockSurvivesStaleServerAndRepeatedRefresh() throws Exception {
        JSONObject data=start(),m=MarketStock.require(data,"m");
        JSONArray products=data.getJSONArray("products");
        products.getJSONObject(0).put("stock",5).put("name","Луна");
        products.put(new JSONObject().put("id","x").put("name","Новинка").put("price",30).put("stock",2));
        MarketStock.add(data,"m",java.util.Collections.singletonMap("p",2));
        MarketStock.add(data,"m",java.util.Collections.singletonMap("x",1));
        JSONObject old=new JSONObject().put("items",new JSONArray().put(new JSONObject()
                .put("id","p").put("name","Луна").put("priceKop",1000).put("quantity",1)));
        JSONObject state=new JSONObject(old.toString());
        TeamStock.overlay(m,state);
        TeamStock.overlay(m,state);
        assertTrue(TeamStock.waiting(state));
        assertEquals(3,state.getJSONArray("items").getJSONObject(0).getInt("quantity"));
        assertEquals(2,TeamStock.upload(state,products,new JSONArray()).getJSONArray("items").length());
        JSONObject ack=new JSONObject().put("items",new JSONArray()
                .put(new JSONObject().put("id","p").put("quantity",2).put("added",2))
                .put(new JSONObject().put("id","x").put("quantity",0).put("added",1)));
        TeamStock.overlay(m,ack);
        assertFalse(TeamStock.waiting(ack));
        MarketStock.add(data,"m",java.util.Collections.singletonMap("x",1));
        TeamStock.overlay(m,ack);
        assertEquals(1,ack.getJSONArray("items").getJSONObject(1).getInt("quantity"));
        TeamStock.overlay(m,old);
        assertEquals(2,old.getJSONArray("items").getJSONObject(1).getInt("quantity"));
    }

    @Test public void replenishingAfterOfflineOversaleDoesNotFreePhantomStock() throws Exception {
        JSONObject data=start();
        data.getJSONArray("products").getJSONObject(0).put("stock",4).put("name","Луна");
        data=TeamSales.merge(data,"m","room",new JSONArray(),new JSONArray().put(check()).put(check()));
        MarketStock.add(data,"m",java.util.Collections.singletonMap("p",2));
        JSONObject p=data.getJSONArray("products").getJSONObject(0);
        assertEquals(2,p.getInt("stock"));
        assertEquals(1,MarketStock.sellable(data,p,"m"));
        assertEquals(0,MarketStock.free(data,p,null,null));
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

    @Test public void mixedOfflinePaymentReplayedOnceWithCashBreakdown() throws Exception {
        JSONObject ticket=check().put("payment",CashRegister.QR).put("cashKop",375);
        JSONArray batch=new JSONArray().put(ticket);
        JSONObject data=TeamSales.merge(start(),"m","room",new JSONArray(),batch);
        ticket.put("seq",1).put("seller","Автор");
        data=TeamSales.merge(data,"m","room",batch,batch);
        CashRegister totals=new CashRegister(MarketReport.read(MarketStock.require(data,"m"),data.getJSONArray("receipts"),0,null));
        assertEquals(375,totals.cash);
        assertEquals(625,totals.qr);
        assertEquals(1,data.getJSONArray("receipts").length());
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
    private JSONObject journal() throws Exception {
        JSONObject item=new JSONObject().put("id","p").put("quantity",3).put("priceKop",1000);
        JSONObject deal=new JSONObject().put("units",2).put("base",1000).put("amount",1500)
                .put("ids",new JSONArray().put("p"));
        JSONObject state=new JSONObject().put("items",new JSONArray().put(item)).put("deals",new JSONArray().put(deal));
        return new JSONObject().put("state",state).put("pending",new JSONArray());
    }

    @Test public void parkingSurvivesRefreshAndOnlyFinalTicketConsumesStock() throws Exception {
        JSONObject log=journal();
        JSONArray cart=check().getJSONArray("cart");
        String id=TeamSales.id();
        TeamSales.park(log,id,cart,0);
        cart.getJSONObject(0).put("quantity",2);
        assertEquals(1,MarketDrafts.list(log).getJSONObject(0).getJSONArray("cart").getJSONObject(0).getInt("quantity"));
        TeamSales.park(log,id,cart,1);
        log=new JSONObject(log.toString()).put("state",journal().getJSONObject("state"));
        assertEquals(1,MarketDrafts.list(log).length());
        JSONObject draft=MarketDrafts.list(log).getJSONObject(0);
        assertEquals(1,draft.getInt("method"));
        assertEquals(1500,draft.getLong("totalKop"));
        JSONObject item=log.getJSONObject("state").getJSONArray("items").getJSONObject(0);
        assertEquals(3,TeamSales.available(item,log.getJSONArray("pending")));
        JSONObject sale=TeamSales.ticket(id,draft.getJSONArray("cart"),CashRegister.CASH).put("saving",500);
        assertTrue(TeamSales.enqueue(log,sale,false));
        assertEquals(0,MarketDrafts.list(log).length());
        assertEquals(1,TeamSales.available(item,log.getJSONArray("pending")));
        assertEquals(1,log.getJSONArray("pending").length());
        assertFalse(log.getJSONObject("state").has("parked"));
    }

    @Test public void rejectedOrRepeatedPaymentCannotLoseOrDuplicateDraft() throws Exception {
        JSONObject log=journal(),sale=check();
        TeamSales.park(log,sale.getString("request"),sale.getJSONArray("cart"),0);
        assertFalse(TeamSales.enqueue(log,sale.put("saving",1),false));
        sale.put("saving",0);
        JSONObject line=sale.getJSONArray("cart").getJSONObject(0);
        line.put("priceKop",1);
        assertFalse(TeamSales.enqueue(log,sale,false));
        line.put("priceKop",1000);
        assertFalse(TeamSales.enqueue(log.put("closing",true),sale,false));
        assertEquals(1,MarketDrafts.list(log).length());
        assertEquals(0,log.getJSONArray("pending").length());
        assertTrue(TeamSales.enqueue(log.put("closing",false),sale,false));
        assertFalse(TeamSales.enqueue(log,sale,false));
        assertEquals(1,log.getJSONArray("pending").length());
    }

    @Test public void stockChangeAfterOpeningQrOnlyAllowsConfirmedTransfer() throws Exception {
        JSONObject log=journal(),sale=check();
        log.getJSONObject("state").getJSONArray("items").getJSONObject(0).put("quantity",0);
        assertFalse(TeamSales.enqueue(log,sale,false));
        assertFalse(TeamSales.enqueue(log,sale,true));
        sale.put("payment",CashRegister.TRANSFER);
        assertFalse(TeamSales.enqueue(log,sale,false));
        assertTrue(TeamSales.enqueue(log,sale,true));
        assertFalse(TeamSales.enqueue(log,sale,true));
        assertEquals(1,log.getJSONArray("pending").length());
    }
}
