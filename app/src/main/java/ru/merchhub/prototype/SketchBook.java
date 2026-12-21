package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class SketchBook {
    static JSONArray orders(JSONObject m) {
        JSONArray orders=m.optJSONArray("sketches");
        return orders==null ? new JSONArray() : orders;
    }
    static String status(JSONObject job) {
        if (job.optBoolean("delivered")) return "delivered";
        if (!job.optBoolean("ready")) return "drawing";
        return job.optLong("price")==job.optLong("paid") ? "pickup" : "ready";
    }
    static JSONArray publicQueue(JSONObject m) throws JSONException {
        JSONArray board=new JSONArray(), jobs=orders(m);
        for (int i=0;i<jobs.length();i++) {
            JSONObject job=jobs.getJSONObject(i);
            board.put(new JSONObject().put("id",job.getString("id")).put("number",job.getInt("number"))
                    .put("status",status(job)));
        }
        return board;
    }
    static JSONObject require(JSONObject m,String key) {
        JSONObject job=SaleBook.find(orders(m),key);
        MarketStock.ensure(MarketStock.live(m) && job!=null && !job.optBoolean("delivered"),"Проверьте статус скетча");
        return job;
    }
    static void add(JSONObject data,JSONObject m,String id,String name,String due,long price,long paid,String method,long now)
            throws JSONException {
        JSONArray jobs=orders(m);
        MarketStock.ensure(MarketStock.live(m) && jobs.length()<500 && SaleBook.find(jobs,id)==null,"Проверьте очередь");
        MarketStock.ensure(!name.isEmpty() && price>=0 && paid>=0 && paid<=price,"Проверьте описание и суммы");
        jobs.put(new JSONObject().put("id",id).put("number",jobs.length()+1).put("brief",name)
                .put("due",due).put("price",price).put("paid",0));
        m.put("sketches",jobs);
        if (paid>0) pay(data,m,id,paid,method,now);
    }
    static void pay(JSONObject data,JSONObject m,String id,long amount,String method,long now) throws JSONException {
        JSONObject job=require(m,id);
        long paid=Math.addExact(job.getLong("paid"),amount);
        MarketStock.ensure(amount>0 && paid<=job.getLong("price"),"Проверьте остаток к оплате");
        JSONArray receipts=data.optJSONArray("receipts");
        if (receipts==null) data.put("receipts",receipts=new JSONArray());
        String date=new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date(now));
        receipts.put(new JSONObject().put("id",TeamSales.id()).put("marketId",m.getString("id"))
                .put("sketchId",id).put("sketchNumber",job.getInt("number")).put("date",date)
                .put("time",now).put("payment",method).put("lines",new JSONArray()).put("totalKop",amount));
        job.put("paid",paid);
        long gross=Math.addExact(m.optLong("receiptsKop"),amount);
        m.put("receiptsKop",gross).put("revenue",gross/100d)
                .put("sketchKop",Math.addExact(m.optLong("sketchKop"),amount));
        m.remove("countedKop");
    }
    static void deliver(JSONObject m,String id) throws JSONException {
        JSONObject job=require(m,id);
        MarketStock.ensure("pickup".equals(status(job)),"Сначала отметьте готовность и полную оплату");
        job.put("delivered",true);
    }
    static boolean hasDeliveries(JSONObject m,JSONArray board) {
        for (int i=0;board!=null && i<board.length();i++) {
            JSONObject row=board.optJSONObject(i);
            JSONObject job=SaleBook.find(orders(m),row.optString("id"));
            if ("delivered".equals(row.optString("status")) && job!=null && "pickup".equals(status(job))) return true;
        }
        return false;
    }
    static void receive(JSONObject m,JSONArray board) throws JSONException {
        for (int i=0;i<board.length();i++) {
            JSONObject row=board.getJSONObject(i);
            JSONObject job=SaleBook.find(orders(m),row.getString("id"));
            if ("delivered".equals(row.optString("status")) && job!=null && "pickup".equals(status(job)))
                deliver(m,job.getString("id"));
        }
    }
}
