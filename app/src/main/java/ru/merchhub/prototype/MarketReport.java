package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/** One market only. Financial results are computed in kopecks from paid receipt lines. */
final class MarketReport {
    static final class Product {
        final String id, name, photo;
        final LinkedHashMap<Long,Integer> prices=new LinkedHashMap<>();
        int quantity;
        long revenue, cost;
        Product(JSONObject line) {
            id=line.optString("productId");
            name=line.optString("name");
            photo=line.optString("photoFile");
        }
    }

    final LinkedHashMap<String,Product> products=new LinkedHashMap<>();
    final SaleBook.Summary chart=new SaleBook.Summary();
    final ArrayList<JSONObject> checks=new ArrayList<>();
    final ArrayList<JSONObject> payments=new ArrayList<>();
    long revenue, quantity, cost, table, extra, spent, profit, average, sketchKop;

    static long rubles(double value) {
        return BigDecimal.valueOf(value).setScale(2,RoundingMode.HALF_UP).movePointRight(2).longValueExact();
    }

    static MarketReport read(JSONObject market, JSONArray receipts, long tableKop, JSONArray expenses)
            throws JSONException {
        MarketReport r=new MarketReport();
        r.chart.points.add(0d);
        r.chart.start=market.optLong("startedAt");
        r.chart.end=market.optLong("closedAt",System.currentTimeMillis());
        String id=market.getString("id");
        MarketStock.ensure(!id.isEmpty() && tableKop>=0,"Проверьте данные маркета");
        r.table=tableKop;
        for (int i=0;receipts!=null && i<receipts.length();i++) {
            JSONObject check=receipts.getJSONObject(i);
            if (!id.equals(check.optString("marketId")) || check.optBoolean("void")) continue;
            r.payments.add(check);
            if (!check.has("sketchId")) r.checks.add(check);
            r.chart.paidAt.add(check.optLong("time"));
            JSONArray lines=check.getJSONArray("lines");
            long total=0;
            if (check.has("sketchId")) {
                total=check.getLong("totalKop");
                MarketStock.ensure(total>0 && lines.length()==0,"Проверьте оплату скетча");
                r.sketchKop=Math.addExact(r.sketchKop,total);
            }
            for (int j=0;j<lines.length();j++) {
                JSONObject line=lines.getJSONObject(j);
                String key=line.getString("productId");
                Product product=r.products.get(key);
                if (product==null) r.products.put(key,product=new Product(line));
                int n=line.getInt("quantity");
                long price=line.getLong("priceKop");
                long cost=line.has("costKop") ? line.getLong("costKop") : rubles(line.getDouble("cost"));
                MarketStock.ensure(price>=0 && cost>=0 && n>0,"Проверьте позиции в чеке");
                long sum=MarketOffers.paid(line);
                MarketStock.ensure(sum>=0 && line.optLong("discountKop")>=0,"Проверьте скидку");
                long costs=Math.multiplyExact(cost,(long)n);
                product.quantity=Math.addExact(product.quantity,n);
                product.revenue=Math.addExact(product.revenue,sum);
                long effective=sum/n;
                int extraPennies=(int)(sum%n);
                product.prices.put(effective,product.prices.getOrDefault(effective,0)+n-extraPennies);
                if (extraPennies>0) product.prices.put(effective+1,
                        product.prices.getOrDefault(effective+1,0)+extraPennies);
                product.cost=Math.addExact(product.cost,costs);
                total=Math.addExact(total,sum);
                r.cost=Math.addExact(r.cost,costs);
                r.quantity=Math.addExact(r.quantity,(long)n);
            }
            MarketStock.ensure(total==check.getLong("totalKop"),"Сумма чека не совпадает с позициями");
            r.revenue=Math.addExact(r.revenue,total);
            r.chart.points.add(r.revenue/100d);
        }
        r.chart.receipts=r.payments.size();
        r.chart.revenue=r.revenue/100d;
        if (!r.checks.isEmpty()) r.average=BigDecimal.valueOf(r.revenue-r.sketchKop)
                .divide(BigDecimal.valueOf(r.checks.size()),0,RoundingMode.HALF_UP).longValueExact();
        for (int i=0;expenses!=null && i<expenses.length();i++) {
            JSONObject item=expenses.getJSONObject(i);
            long amount=item.getLong("amountKop");
            MarketStock.ensure(amount>0 && !item.optString("name").trim().isEmpty(),"Проверьте расходы");
            r.extra=Math.addExact(r.extra,amount);
        }
        r.spent=Math.addExact(Math.addExact(r.cost,r.table),r.extra);
        r.profit=Math.subtractExact(r.revenue,r.spent);
        return r;
    }

    ArrayList<Product> ranked(boolean byMoney) {
        ArrayList<Product> items=new ArrayList<>(products.values());
        items.sort((x,y) -> {
            int amount=Long.compare(y.revenue,x.revenue), units=Integer.compare(y.quantity,x.quantity);
            int order=byMoney ? amount : units;
            if (order==0) order=byMoney ? units : amount;
            return order!=0 ? order : x.name.compareToIgnoreCase(y.name);
        });
        return items;
    }

    JSONObject snapshot() throws JSONException {
        return new JSONObject().put("revenueKop",revenue).put("sketchKop",sketchKop).put("costKop",cost).put("tableKop",table)
                .put("extraKop",extra).put("spentKop",spent).put("profitKop",profit)
                .put("quantity",quantity).put("checks",checks.size()).put("averageKop",average);
    }
}
