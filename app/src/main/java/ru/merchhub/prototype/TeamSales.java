package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/** A local sale has one permanent ID. The server sequence is only a download cursor. */
final class TeamSales {
    static String id() {return UUID.randomUUID().toString().replace("-","");}

    static JSONObject ticket(JSONArray cart,String payment) throws JSONException {
        MarketStock.ensure(cart.length()>0 && cart.length()<=200,"Выберите от 1 до 200 позиций");
        CashRegister.total(cart);
        return new JSONObject().put("request",id()).put("time",System.currentTimeMillis())
                .put("payment",payment).put("cart",new JSONArray(cart.toString()));
    }

    static JSONObject merge(JSONObject source,String marketId,String room,JSONArray remote,JSONArray local) throws JSONException {
        JSONObject data=source;
        JSONObject market=MarketStock.require(data,marketId);
        MarketStock.ensure(room.equals(market.optString("teamId")),"Изменилась команда маркета");
        long cursor=market.optLong("teamSeq");
        SimpleDateFormat date=new SimpleDateFormat("yyyy-MM-dd",Locale.US);
        for (int i=0;i<remote.length()+local.length();i++) {
            boolean confirmed=i<remote.length();
            JSONObject event=confirmed ? remote.getJSONObject(i) : local.getJSONObject(i-remote.length());
            if (confirmed) {
                long seq=event.getLong("seq");
                if (seq<=cursor) continue;
                MarketStock.ensure(seq==cursor+1,"Загружаем недостающие чеки");
                cursor=seq;
            }
            String key="team:"+room+":"+event.getString("request");
            if (SaleBook.find(data.optJSONArray("receipts"),key)!=null) continue;
            long time=event.getLong("time");
            data=SaleBook.record(data,key,date.format(new Date(time)),time,marketId,
                    event.getJSONArray("cart"),event.getString("payment"),
                    confirmed ? event.getString("seller") : "Автор",false,true);
        }
        if (data==source) data=new JSONObject(source.toString());
        MarketStock.require(data,marketId).put("teamSeq",cursor);
        return data;
    }

    static int available(JSONObject item,JSONArray queue) {
        int n=item.optInt("quantity");
        for (int i=0;i<queue.length();i++) {
            JSONObject line=SaleBook.find(queue.optJSONObject(i).optJSONArray("cart"),item.optString("id"));
            if (line!=null) n-=line.optInt("quantity");
        }
        return n;
    }

    static JSONArray remaining(JSONArray pending,JSONArray sent) throws JSONException {
        JSONArray kept=new JSONArray();
        for (int i=0;i<pending.length();i++) {
            JSONObject ticket=pending.getJSONObject(i);
            boolean found=false;
            for (int j=0;j<sent.length();j++) {
                if (sent.getJSONObject(j).getString("request").equals(ticket.getString("request"))) {
                    found=true;
                    break;
                }
            }
            if (!found) kept.put(ticket);
        }
        return kept;
    }

    static JSONObject open(MainActivity a,JSONObject m) throws JSONException {
        JSONArray items=new JSONArray(), goods=MarketStock.goods(m);
        for (int i=0;i<goods.length();i++) {
            JSONObject line=goods.getJSONObject(i);
            JSONObject p=SaleBook.find(a.items("products"),line.getString("id"));
            MarketStock.ensure(p!=null,"Товар не найден");
            int remaining=MarketStock.remaining(line);
            if (remaining>0) items.put(new JSONObject().put("id",line.getString("id"))
                    .put("name",p.getString("name")).put("quantity",remaining).put("priceKop",SaleBook.unitPrice(p)));
        }
        MarketStock.ensure(items.length()>0,"На маркете нет доступных товаров");
        return new JSONObject().put("name",m.getString("name")).put("items",items);
    }
}
