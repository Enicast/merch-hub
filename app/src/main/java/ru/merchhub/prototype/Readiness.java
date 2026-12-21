package ru.merchhub.prototype;

import android.widget.LinearLayout;
import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class Readiness extends StoreUi {
    Readiness(MainActivity a) {super(a);}

    void local(JSONObject m) {
        LinearLayout form=page();
        JSONArray goods=MarketStock.goods(m);
        int known=0,photos=0;
        for (int i=0;i<goods.length();i++) {
            JSONObject p=SaleBook.find(a.items("products"),goods.optJSONObject(i).optString("id"));
            if (p==null) continue;
            if (p.has("price") && p.optDouble("price",-1)>=0) known++;
            if (a.hasPhoto(p.optString("photoFile"))) photos++;
        }
        LinearLayout card=group();
        metric(card,"Цены на телефоне",known+" из "+goods.length(),known==goods.length() ? OK : ORANGE);
        metric(card,"Фото на телефоне",photos+" из "+goods.length(),photos==goods.length() ? OK : ORANGE);
        try {
            MarketOffers.validate(m,a.items("products"));
            metric(card,"Акции",""+MarketOffers.list(m).length(),OK);
        } catch (Exception ex) {metric(card,"Акции","Проверьте цены",ORANGE);}
        form.addView(card);
        gap(form,14);
        form.addView(text("Касса работает без интернета. Для первого входа помощника и обмена чеками нужна сеть. Состояние других телефонов появится в разделе «Команда».",15,MUTED,false));
        new MerchDialog.Builder(a).setTitle("Готовность без сети").setView(form).show();
    }

    void team(LinearLayout page,JSONObject log,boolean owner) {
        JSONObject state=log.optJSONObject("state");
        JSONArray items=state.optJSONArray("items");
        if (items==null) return;
        int n=items.length(),images=TeamPhotos.expected(items),rules=MarketOffers.list(state).length();
        long updated=log.optLong("updatedAt");
        section(page,"Готовность без сети",null,null);
        LinearLayout card=group();
        metric(card,"Позиции с ценой",n>0 ? ""+n : "Загрузка",n>0 ? OK : ORANGE);
        int cached=owner ? images : state.optInt("images");
        metric(card,owner ? "Фото для команды" : "Фото загружено",cached+" из "+n,cached==n ? OK : ORANGE);
        metric(card,"Акции",""+rules,INK);
        metric(card,"Последний обмен",updated==0 ? "Ожидаем" :
                new SimpleDateFormat("dd.MM · HH:mm",Locale.ROOT).format(new Date(updated)),MUTED);
        page.addView(card);
        if (n>images) page.addView(text("Часть товаров без фото. Их можно выбрать по названию.",14,MUTED,false));
        JSONArray helpers=state.optJSONArray("helpers");
        for (int i=0;owner && helpers!=null && i<helpers.length();i++) {
            JSONObject person=helpers.optJSONObject(i), ready=person.optJSONObject("ready");
            boolean recent=ready!=null && Math.abs(System.currentTimeMillis()/1000-ready.optLong("stamp"))<45;
            gap(page,8);
            LinearLayout tile=group();
            pad(tile,14,10);
            tile.addView(text(person.optString("name"),16,INK,true));
            if (!recent) tile.addView(text("Нет свежих данных с телефона",14,ORANGE,false));
            else {
                boolean complete=ready.optInt("seen")==n && ready.optInt("images")==images && ready.optInt("deals")==rules;
                tile.addView(text("Цены "+ready.optInt("seen")+"/"+n+" · фото "+ready.optInt("images")+"/"+images+
                        " · акции "+ready.optInt("deals")+"/"+rules,14,complete ? OK : ORANGE,false));
                tile.addView(text("К отправке при обмене · "+ready.optInt("pending"),13,MUTED,false));
            }
            page.addView(tile);
        }
    }
}
