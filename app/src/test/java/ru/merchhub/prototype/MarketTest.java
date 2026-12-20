package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class MarketTest {
    private JSONObject data() throws Exception {
        JSONArray products=new JSONArray();
        for (String id:new String[]{"a","b"}) products.put(new JSONObject()
                .put("name",id).put("id",id).put("stock",10).put("price",150).put("cost",40.25)
                .put("status","В наличии"));
        JSONArray markets=new JSONArray().put(new JSONObject().put("id","one").put("accepted",true))
                .put(new JSONObject().put("id","two"));
        return new JSONObject().put("products",products).put("markets",markets);
    }

    private JSONObject product(JSONObject data) throws Exception {
        return data.getJSONArray("products").getJSONObject(0);
    }

    private int free(JSONObject data) throws Exception {
        return MarketStock.free(data.getJSONArray("markets"),product(data),null);
    }

    private JSONObject line(String id,int n,long price) throws Exception {
        return new JSONObject().put("id",id).put("quantity",n).put("priceKop",price);
    }

    private void start(JSONObject data,String id,int quantity) throws Exception {
        MarketStock.select(data,id,Collections.singletonMap("a",quantity),true);
        MarketStock.pack(MarketStock.require(data,id),"a",true);
        MarketStock.start(data,id,100L);
    }

    private JSONObject record(JSONObject data,String market,int n) throws Exception {
        return SaleBook.record(data,"r"+market,"2026-10-12",200L,market,
                new JSONArray().put(line("a",n,12550)),"СБП","Ира",false);
    }

    @Test public void draftDoesNotHoldAndEditingExcludesOnlyOwnHold() throws Exception {
        JSONObject data=data();
        JSONObject first=MarketStock.require(data,"one");
        MarketStock.select(data,"one",Collections.singletonMap("a",8),false);
        assertEquals(10,free(data));
        MarketStock.select(data,"one",Collections.singletonMap("a",8),true);
        assertEquals(2,free(data));
        assertThrows(IllegalArgumentException.class,() -> MarketStock.start(data,"one",100));
        assertThrows(IllegalArgumentException.class,() -> record(data,"one",1));
        assertThrows(IllegalArgumentException.class,() ->
                MarketStock.select(data,"two",Collections.singletonMap("a",3),true));
        MarketStock.pack(first,"a",true);
        MarketStock.select(data,"one",Collections.singletonMap("a",8),true);
        assertTrue(MarketStock.goods(first).getJSONObject(0).getBoolean("packed"));
        MarketStock.select(data,"one",Collections.singletonMap("a",7),true);
        assertFalse(MarketStock.goods(first).getJSONObject(0).getBoolean("packed"));
        MarketStock.release(first);
        assertEquals(10,free(data));
        assertEquals(7,MarketStock.goods(first).getJSONObject(0).getInt("quantity"));
    }

    @Test public void marketsAndCounterCannotConsumeEachOthersStock() throws Exception {
        JSONObject data=data();
        start(data,"one",6);
        start(data,"two",3);
        assertEquals(1,free(data));
        assertThrows(IllegalArgumentException.class,() -> record(data,"",2));
        assertThrows(IllegalArgumentException.class,() -> record(data,"one",7));
        assertThrows(IllegalArgumentException.class,() -> SaleBook.record(data,"x","",1,"one",
                new JSONArray().put(line("b",1,100))));
        JSONObject paid=record(record(record(data,"",1),"one",4),"two",2);
        assertEquals(0,free(paid));
        assertEquals(3,product(paid).getInt("stock"));
        assertEquals(2,MarketStock.sellable(paid.getJSONArray("markets"),product(paid),"one"));
        assertEquals(1,MarketStock.sellable(paid.getJSONArray("markets"),product(paid),"two"));
        MarketStock.close(paid,"one",Collections.singletonMap("a",2),"",0,new JSONArray(),300);
        assertEquals(3,product(paid).getInt("stock"));
        assertEquals(2,free(paid));
        assertEquals(50200,MarketStock.require(paid,"one").getJSONObject("finalReport").getLong("revenueKop"));
        assertThrows(IllegalArgumentException.class,() ->
                MarketStock.close(paid,"one",Collections.singletonMap("a",2),"",0,new JSONArray(),400));
        assertThrows(IllegalArgumentException.class,() -> record(paid,"one",1));
    }

    @Test public void priceCorrectionRestoresOldQuantitiesAndReturnCannotBeRepeated() throws Exception {
        JSONObject data=data();
        start(data,"one",5);
        JSONObject paid=record(data,"one",5);
        product(paid).put("cost",999);
        assertThrows(IllegalArgumentException.class,() -> SaleBook.record(paid,"rone","",300,"one",
                new JSONArray().put(line("a",6,12500)),"Карта","",true));
        assertEquals(5,product(paid).getInt("stock"));
        JSONObject edited=SaleBook.record(paid,"rone","",300,"one",
                new JSONArray().put(line("a",2,10000)),"Карта","Ира",true);
        JSONObject m=MarketStock.require(edited,"one");
        JSONObject check=edited.getJSONArray("receipts").getJSONObject(0);
        assertEquals(200,check.getLong("time"));
        assertEquals(1,check.getJSONArray("versions").length());
        assertEquals(20000,m.getLong("receiptsKop"));
        assertEquals(8050,MarketReport.read(m,edited.getJSONArray("receipts"),0,null).cost);
        assertEquals(8,product(edited).getInt("stock"));
        assertEquals(5,free(edited));
        SaleBook.reverse(edited,m,check,400);
        assertEquals(10,product(edited).getInt("stock"));
        assertEquals(0,m.getInt("receiptCount"));
        assertEquals(5,free(edited));
        assertEquals(0,SaleBook.summary(edited.getJSONArray("receipts"),edited.getJSONArray("markets"),
                "2026-10-12").receipts);
        assertThrows(IllegalArgumentException.class,() -> SaleBook.reverse(edited,m,check,500));
    }

    @Test public void discrepancyRequiresReasonAndChangesOnlyTheDifference() throws Exception {
        JSONObject data=data();
        start(data,"one",6);
        start(data,"two",4);
        JSONObject paid=record(data,"one",2);
        Map<String,Integer> actual=Collections.singletonMap("a",3);
        assertThrows(IllegalArgumentException.class,() ->
                MarketStock.close(paid,"one",actual," ",0,new JSONArray(),300));
        assertEquals(8,product(paid).getInt("stock"));
        MarketStock.close(paid,"one",actual,"Утеря",0,new JSONArray(),300);
        assertEquals(7,product(paid).getInt("stock"));
        assertEquals(3,free(paid));
        assertEquals(3,MarketStock.goods(MarketStock.require(paid,"one")).getJSONObject(0).getInt("returned"));
    }

    @Test public void reportUsesSoldCostActualPricesAndSingleRental() throws Exception {
        JSONObject data=data();
        Map<String,Integer> taken=new LinkedHashMap<>();
        taken.put("a",5);
        taken.put("b",3);
        MarketStock.select(data,"one",taken,true);
        for (String key:taken.keySet()) MarketStock.pack(MarketStock.require(data,"one"),key,true);
        MarketStock.start(data,"one",100);
        JSONObject first=record(data,"one",2);
        JSONObject paid=SaleBook.record(first,"second","2026-10-12",220,"one",
                new JSONArray().put(line("a",1,10000)).put(line("b",1,40000)));
        JSONObject m=MarketStock.require(paid,"one");
        m.put("tableCost",500).put("paid",true);
        product(paid).put("cost",999).put("price",1).put("name","renamed");
        JSONArray extras=new JSONArray().put(new JSONObject().put("name","Такси").put("amountKop",12025));
        MarketReport report=MarketReport.read(m,paid.getJSONArray("receipts"),50000,extras);
        assertEquals("a",report.ranked(false).get(0).name);
        assertEquals("b",report.ranked(true).get(0).id);
        assertEquals(75100,report.revenue);
        assertEquals(16100,report.cost);
        assertEquals(37550,report.average);
        assertEquals(4,report.quantity);
        assertEquals(-3025,report.profit);
        assertEquals(3,report.chart.points.size());
        Map<String,Integer> counted=new LinkedHashMap<>();
        counted.put("a",2);
        counted.put("b",2);
        MarketStock.close(paid,"one",counted,"",50000,extras,300);
        JSONObject restored=MarketStock.require(new JSONObject(paid.toString()),"one");
        assertEquals(-3025,restored.getJSONObject("finalReport").getLong("profitKop"));
        assertEquals(7,free(paid));
    }

    @Test public void overnightTimerAndNoSales() throws Exception {
        Calendar clock=Calendar.getInstance();
        clock.set(2026,Calendar.JUNE,12,22,0,0);
        clock.set(Calendar.MILLISECOND,0);
        long now=clock.getTimeInMillis();
        clock.add(Calendar.DAY_OF_YEAR,1);
        clock.set(Calendar.HOUR_OF_DAY,2);
        assertEquals(clock.getTimeInMillis(),MarketStock.endTime(now,20*60,2*60));
        JSONObject data=data();
        start(data,"one",2);
        MarketStock.close(data,"one",Collections.singletonMap("a",2),"",500, new JSONArray(),300);
        assertEquals(-500,MarketStock.require(data,"one").getJSONObject("finalReport").getLong("profitKop"));
        assertEquals(10,free(data));
    }

    @Test public void sampleMarketTotalsMatchTheReport() throws Exception {
        JSONObject data=data();
        String[] ids={"a","b","mug","bag"};
        int[] costs={45,90,350,340}, amounts={12,2,3,3};
        JSONArray products=data.getJSONArray("products");
        Map<String,Integer> taken=new LinkedHashMap<>();
        for (int i=0;i<ids.length;i++) {
            products.put(i,new JSONObject().put("id",ids[i]).put("name",ids[i]).put("stock",amounts[i])
                    .put("cost",costs[i]).put("price",i==1 ? 299 : 99));
            taken.put(ids[i],amounts[i]);
        }
        MarketStock.select(data,"one",taken,true);
        for (String id:ids) MarketStock.pack(MarketStock.require(data,"one"),id,true);
        MarketStock.start(data,"one",100);
        data=SaleBook.record(data,"1","2026-06-12",110,"one",new JSONArray().put(line("a",2,9900)));
        data=SaleBook.record(data,"2","2026-06-12",120,"one",new JSONArray().put(line("bag",2,119000)));
        data=SaleBook.record(data,"3","2026-06-12",130,"one",new JSONArray().put(line("mug",1,79900)));
        data=SaleBook.record(data,"4","2026-06-12",140,"one",
                new JSONArray().put(line("a",2,9900)).put(line("b",1,25000)));
        JSONArray extras=new JSONArray();
        for (int n:new int[]{300,75,50}) extras.put(new JSONObject().put("name","Расход").put("amountKop",n*100));
        MarketReport report=MarketReport.read(MarketStock.require(data,"one"),data.getJSONArray("receipts"),100000,extras);
        assertEquals(4,report.checks.size());
        assertEquals(8,report.quantity);
        assertEquals(382500,report.revenue);
        assertEquals(130000,report.cost);
        assertEquals(272500,report.spent);
        assertEquals(110000,report.profit);
        assertEquals("a",report.ranked(false).get(0).id);
        assertEquals("bag",report.ranked(true).get(0).id);
    }
}
