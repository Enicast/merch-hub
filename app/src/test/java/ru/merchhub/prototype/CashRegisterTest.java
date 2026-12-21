package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.Collections;
import static org.junit.Assert.*;

public class CashRegisterTest {
    private JSONObject start() throws Exception {
        JSONObject p=new JSONObject().put("id","p").put("stock",8).put("price",10).put("cost",2);
        JSONObject m=new JSONObject().put("id","m").put("accepted",true);
        JSONObject data=new JSONObject().put("markets",new JSONArray().put(m))
                .put("products",new JSONArray().put(p));
        MarketStock.select(data,"m",Collections.singletonMap("p",6),true);
        MarketStock.pack(m,"p",true);
        MarketStock.start(data,"m",100L);
        return data;
    }

    private JSONArray cart() throws Exception {
        return new JSONArray().put(new JSONObject().put("id","p").put("quantity",2).put("priceKop",1255));
    }

    private JSONObject pay(JSONObject data,String id,String method,long time,boolean replace) throws Exception {
        return SaleBook.record(data,id,"2026-10-12",time,"m",cart(),method,"Аня",replace);
    }

    private CashRegister register(JSONObject data) throws Exception {
        return new CashRegister(MarketReport.read(MarketStock.require(data,"m"),data.optJSONArray("receipts"),0,null));
    }

    @Test public void changingPaymentCannotOverflowTheFloat() throws Exception {
        JSONObject data=pay(start(),"a",CashRegister.CARD,200L,false);
        MarketStock.require(data,"m").put("openingKop",Long.MAX_VALUE);
        assertThrows(ArithmeticException.class,() -> pay(data,"a",CashRegister.CASH,300L,true));
        assertEquals(2510,register(data).card);
    }

    @Test public void hiddenQrAndOldDraftsDefaultToManualTransfer() {
        assertArrayEquals(new int[]{2,1},CashRegister.choices(false));
        assertArrayEquals(new int[]{2,3,1},CashRegister.choices(true));
        assertEquals(2,CashRegister.restored(0,true,false));
        assertEquals(2,CashRegister.restored(3,false,false));
        assertEquals(3,CashRegister.restored(3,true,false));
        assertEquals(1,CashRegister.restored(1,false,false));
        assertEquals(0,CashRegister.restored(0,false,true));
        assertEquals(3,CashRegister.restored(3,false,true));
    }

    @Test public void separateTotalsWithCardHistory() throws Exception {
        JSONObject data=pay(start(),"a",CashRegister.QR,200L,false);
        data=pay(data,"b",CashRegister.TRANSFER,300L,false);
        data=pay(data,"c",CashRegister.CARD,400L,false);
        CashRegister totals=register(data);
        assertEquals(2510,totals.qr);
        assertEquals(2510,totals.transfer);
        assertEquals(2510,totals.card);
        assertEquals(0,totals.cash);
        assertEquals(0,totals.other);
    }

    @Test public void splitIsOneReceiptAndReconcilesOnlyItsCashPart() throws Exception {
        JSONObject data=SaleBook.record(start(),"mixed","2026-10-12",200L,"m",cart(),CashRegister.TRANSFER,"",false,false,1000);
        CashRegister totals=register(data);
        assertEquals(1000,totals.cash);
        assertEquals(1510,totals.transfer);
        assertEquals(1500,totals.expected(500));
        assertEquals(2510,totals.hours.values().iterator().next().amount);
        assertEquals(1,totals.hours.values().iterator().next().receipts);
        assertEquals(6,data.getJSONArray("products").getJSONObject(0).getInt("stock"));
        assertEquals(1,data.getJSONArray("receipts").length());
        data=SaleBook.record(data,"mixed","2026-10-12",300L,"m",cart(),CashRegister.QR,"",true,false,2000);
        assertEquals(2000,register(data).cash);
        assertEquals(510,register(data).qr);
        data=pay(data,"mixed",CashRegister.CASH,400L,true);
        assertEquals(2510,register(data).cash);
        assertEquals(0,register(data).qr);
        JSONObject check=data.getJSONArray("receipts").getJSONObject(0);
        assertFalse(check.has("cashKop"));
        assertEquals(2000,check.getJSONArray("versions").getJSONObject(1).getLong("cashKop"));
        SaleBook.reverse(data,MarketStock.require(data,"m"),check,500L);
        assertEquals(0,register(data).cash);
        assertEquals(8,data.getJSONArray("products").getJSONObject(0).getInt("stock"));
        for (long invalid:new long[]{-1,2510,3000}) {
            assertThrows(IllegalArgumentException.class,() -> SaleBook.record(start(),"mix","2026-10-12",
                    500L,"m",cart(),CashRegister.QR,"",false,false,invalid));
        }
    }

    @Test public void money() throws Exception {
        long total=CashRegister.total(cart());
        assertEquals(2510,total);
        assertEquals(0,CashRegister.change(total,""));
        assertEquals(0,CashRegister.change(total,"25,10"));
        assertEquals(-1,CashRegister.change(total,"25.09"));
        assertEquals(7490,CashRegister.change(total,"100"));
        assertEquals(0,CashRegister.change(5000,"50"));
        assertEquals(-4900,CashRegister.change(9900,"50"));
        assertEquals(100,CashRegister.change(9900,"100"));
        assertThrows(IllegalArgumentException.class,() -> CashRegister.change(total,"1.003"));
        JSONArray bad=cart();
        bad.getJSONObject(0).put("priceKop",Long.MAX_VALUE);
        assertThrows(ArithmeticException.class,() -> CashRegister.total(bad));
    }

    @Test public void parkDoesNotSellOrAllowClosingAndPaymentConsumesOnlyOneDraft() throws Exception {
        JSONObject data=start(), m=MarketStock.require(data,"m");
        JSONArray lines=cart();
        MarketDrafts.park(m,"a",lines,1,"Аня");
        MarketDrafts.park(m,"b",cart(),0,"Катя");
        lines.getJSONObject(0).put("quantity",7);
        MarketDrafts.park(m,"b",cart(),2,"Катя");
        assertEquals(2,MarketDrafts.list(m).length());
        assertEquals(2,MarketDrafts.list(m).getJSONObject(0).getJSONArray("cart").getJSONObject(0).getInt("quantity"));
        assertEquals(6,MarketStock.sellable(data,data.getJSONArray("products").getJSONObject(0),"m"));
        assertTrue(register(data).hours.isEmpty());
        assertThrows(IllegalArgumentException.class,() -> MarketStock.close(data,"m",
                Collections.singletonMap("p",6),"",0,null,200L));
        JSONObject next=pay(data,"a",CashRegister.CASH,200L,false);
        JSONArray drafts=MarketDrafts.list(MarketStock.require(next,"m"));
        assertEquals(1,drafts.length());
        assertEquals("b",drafts.getJSONObject(0).getString("id"));
        assertThrows(IllegalArgumentException.class,() -> pay(next,"a",CashRegister.CASH,201L,false));
        assertEquals(2,MarketDrafts.list(m).length());
    }

    @Test public void correctionsKeepTimeAndReturnsInvalidateReconciliation() throws Exception {
        JSONObject data=pay(start(),"a",CashRegister.CARD,200L,false);
        data=pay(data,"b",CashRegister.CASH,201L,false);
        data=pay(data,"c",CashRegister.TRANSFER,86400200L,false);
        CashRegister till=register(data);
        assertEquals(2510,till.cash);
        assertEquals(2510,till.card);
        assertEquals(2510,till.transfer);
        assertEquals(3510,till.expected(1000));
        assertEquals(2,till.hours.size());
        MarketStock.require(data,"m").put("countedKop",3510);
        data=pay(data,"a",CashRegister.CASH,86400300L,true);
        JSONObject m=MarketStock.require(data,"m");
        assertFalse(m.has("countedKop"));
        assertEquals(5020,register(data).hours.values().iterator().next().amount);
        assertEquals(0,register(data).card);
        m.put("countedKop",5020);
        SaleBook.reverse(data,m,data.getJSONArray("receipts").getJSONObject(1),86400400L);
        assertFalse(m.has("countedKop"));
        assertEquals(2510,register(data).cash);
        assertEquals(5020,m.getLong("receiptsKop"));
    }
}
