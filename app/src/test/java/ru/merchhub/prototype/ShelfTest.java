package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.*;

public class ShelfTest {
    private JSONObject data() throws Exception {
        JSONArray ps=new JSONArray(), shelves=new JSONArray();
        for (String id:new String[]{"a","b"}) {
            ps.put(new JSONObject().put("id",id).put("name","Значок "+id)
                    .put("shelfName","=Текст <&> \"кавычки\"").put("stock",10)
                    .put("price",99).put("cost",50).put("status","В наличии"));
            shelves.put(new JSONObject().put("id",id).put("columns","Название,Штук,Цена")
                    .put("mapping",new JSONArray().put("shelfName").put("quantity").put("price")));
        }
        return new JSONObject().put("products",ps).put("shelves",shelves)
                .put("markets",new JSONArray().put(new JSONObject().put("id","m")));
    }

    private JSONObject p(JSONObject d) throws Exception {return d.getJSONArray("products").getJSONObject(0);}
    private JSONObject sh(JSONObject d) {return ShelfStock.require(d,"a");}
    private JSONObject s(JSONObject d) {return ShelfStock.shipment(d,"a","first");}
    private int free(JSONObject d) throws Exception {return MarketStock.free(d,p(d),null,null);}

    private void save(JSONObject d,int n,boolean reserve) throws Exception {
        ShelfStock.save(d,"a","first",Collections.singletonMap("a",n),
                Collections.singletonMap("a",12550L),reserve,10);
    }

    @Test public void draftAndRepeatedExportsDoNotMoveStock() throws Exception {
        JSONObject d=data();
        save(d,7,false);
        assertEquals(10,free(d));
        assertEquals(0,ShelfStock.onShelf(sh(d),"a"));
        SupplyTable table=new SupplyTable(sh(d),s(d));
        assertEquals(table.csv(),new SupplyTable(sh(d),s(d)).csv());
        assertTrue(table.csv().contains("125,5"));
        assertTrue(table.csv().contains("'=Текст"));
        assertEquals(99,p(d).getInt("price"));
        assertEquals(10,p(d).getInt("stock"));
        assertThrows(IllegalArgumentException.class,() -> ShelfStock.transfer(d,"a","first",20));
    }

    @Test public void shelfReservationsBlockAllOtherConsumersAndAllowOwnEdit() throws Exception {
        JSONObject d=data();
        save(d,7,true);
        assertEquals(3,free(d));
        assertThrows(IllegalArgumentException.class,() -> ShelfStock.save(d,"b","second",
                Collections.singletonMap("a",6),Collections.emptyMap(),true,20));
        assertThrows(IllegalArgumentException.class,() -> MarketStock.select(d,"m",Collections.singletonMap("a",4),true));
        JSONArray cart=new JSONArray().put(new JSONObject().put("id","a").put("quantity",4).put("priceKop",9900));
        assertThrows(IllegalArgumentException.class,() -> SaleBook.record(d,"r","2026-12-01",22,"",cart));
        MarketStock.select(d,"m",Collections.singletonMap("a",3),true);
        assertEquals(0,free(d));
        assertThrows(IllegalArgumentException.class,() -> save(d,8,true));
        assertEquals(7,ShelfStock.held(s(d),"a"));
        save(d,6,true);
        assertEquals(1,free(d));
        ShelfStock.release(s(d),false);
        assertEquals(7,free(d));
        MarketStock.release(MarketStock.require(d,"m"));
        assertEquals(10,free(d));
        ShelfStock.release(s(d),true);
        assertThrows(IllegalArgumentException.class,() -> save(d,4,true));
    }

    @Test public void partialPackingSurvivesRestartAndOnlyChangedLineResets() throws Exception {
        JSONObject d=data();
        Map<String,Integer> picked=new LinkedHashMap<>();
        picked.put("a",4);
        picked.put("b",2);
        ShelfStock.save(d,"a","first",picked,Collections.emptyMap(),true,1);
        ShelfStock.pack(s(d),"a",true);
        JSONObject restored=new JSONObject(d.toString());
        assertEquals(4,ShelfStock.count(ShelfStock.lines(s(restored)),true));
        assertThrows(IllegalArgumentException.class,() -> ShelfStock.transfer(restored,"a","first",2));
        assertEquals(10,p(restored).getInt("stock"));
        assertEquals(0,ShelfStock.onShelf(sh(restored),"a"));
        ShelfStock.pack(s(restored),"b",true);
        picked.put("b",3);
        ShelfStock.save(restored,"a","first",picked,Collections.emptyMap(),true,3);
        assertEquals(4,ShelfStock.count(ShelfStock.lines(s(restored)),true));
        assertEquals(7,ShelfStock.count(ShelfStock.lines(s(restored)),false));
    }

    @Test public void acceptanceIsSingleAndReturnsAndSalesAreBoundToOneShelf() throws Exception {
        JSONObject d=data();
        save(d,7,true);
        ShelfStock.pack(s(d),"a",true);
        assertThrows(IllegalArgumentException.class,() -> ShelfStock.transfer(d,"b","first",10));
        ShelfStock.transfer(d,"a","first",11);
        assertEquals(3,p(d).getInt("stock"));
        assertEquals(3,free(d));
        assertEquals(7,ShelfStock.onShelf(sh(d),"a"));
        assertEquals(0,ShelfStock.onShelf(ShelfStock.require(d,"b"),"a"));
        assertThrows(IllegalArgumentException.class,() -> ShelfStock.transfer(d,"a","first",12));
        assertThrows(IllegalArgumentException.class,() -> ShelfStock.release(s(d),true));
        ShelfStock.movement(d,"a","sale","a",2,false,12550,13);
        assertEquals(3,free(d));
        assertThrows(IllegalArgumentException.class,() -> ShelfStock.movement(d,"a","sale","a",2,false,12550,14));
        assertThrows(IllegalArgumentException.class,() -> ShelfStock.movement(d,"a","x","a",6,true,0,15));
        ShelfStock.movement(d,"a","return","a",1,true,0,16);
        assertEquals(4,ShelfStock.onShelf(sh(d),"a"));
        assertEquals(4,free(d));
        assertEquals(2,sh(d).getJSONArray("movements").length());
    }

    @Test public void acceptedSnapshotPreservesColumnsAndXlsxNumbers() throws Exception {
        JSONObject d=data();
        save(d,7,true);
        ShelfStock.pack(s(d),"a",true);
        ShelfStock.transfer(d,"a","first",11);
        sh(d).put("columns","Изменено").put("mapping",new JSONArray().put("cost"));
        p(d).put("price",1000).put("shelfName","Другое");
        SupplyTable table=new SupplyTable(sh(d),s(d));
        assertEquals(3,table.width());
        assertEquals("Название",table.cell(0,0));
        assertEquals("125.5",table.cell(1,2));
        ByteArrayOutputStream file=new ByteArrayOutputStream();
        table.write(file,true);
        int parts=0;
        try (ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(file.toByteArray()))) {
            for (ZipEntry entry;(entry=zip.getNextEntry())!=null;) {
                parts++;
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                byte[] buffer=new byte[512];
                for (int n;(n=zip.read(buffer))!=-1;) bytes.write(buffer,0,n);
                DocumentBuilderFactory.newInstance().newDocumentBuilder()
                        .parse(new ByteArrayInputStream(bytes.toByteArray()));
                if (entry.getName().endsWith("sheet1.xml")) {
                    String xml=bytes.toString("UTF-8");
                    assertTrue(xml.contains("&lt;&amp;&gt;"));
                    assertTrue(xml.contains("<v>125.5</v>"));
                    assertFalse(xml.contains("<f>"));
                }
            }
        }
        assertEquals(5,parts);
    }

    @Test public void twoSuppliesIncreaseOneShelfFrom18To33AndRespectMarket() throws Exception {
        JSONObject d=data();
        String[] ids={"sticker","pin","mug","bag"};
        int[] prices={99,299,799,1190}, counts={10,1,2,2};
        Map<String,Integer> goods=new LinkedHashMap<>();
        for (int i=0;i<ids.length;i++) {
            d.getJSONArray("products").put(new JSONObject().put("id",ids[i]).put("name",ids[i])
                    .put("stock",30).put("price",prices[i]));
            goods.put(ids[i],counts[i]);
        }
        ShelfStock.save(d,"a","first",Collections.singletonMap("sticker",18),Collections.emptyMap(),true,1);
        ShelfStock.pack(s(d),"sticker",true);
        ShelfStock.transfer(d,"a","first",2);
        MarketStock.select(d,"m",Collections.singletonMap("sticker",2),true);
        ShelfStock.save(d,"a","next",goods,Collections.emptyMap(),true,3);
        JSONObject next=ShelfStock.shipment(d,"a","next");
        assertEquals(526700,next.getLong("totalKop"));
        assertEquals(15,ShelfStock.count(ShelfStock.lines(next),false));
        for (String id:ids) if (!"bag".equals(id)) ShelfStock.pack(next,id,true);
        assertEquals(13,ShelfStock.count(ShelfStock.lines(next),true));
        ShelfStock.pack(next,"bag",true);
        ShelfStock.transfer(d,"a","next",4);
        assertEquals(18,next.getLong("before"));
        assertEquals(33,next.getLong("after"));
        JSONObject sticker=SaleBook.find(d.getJSONArray("products"),"sticker");
        assertEquals(2,sticker.getInt("stock"));
        assertEquals(0,MarketStock.free(d,sticker,null,null));
    }
}
