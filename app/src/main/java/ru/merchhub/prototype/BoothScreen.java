package ru.merchhub.prototype;

import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

final class BoothScreen extends StoreUi {
    private final String market;
    private final Runnable changed;
    BoothScreen(MainActivity a,String id,Runnable changed) {super(a);market=id;this.changed=changed;}
    private JSONObject current() {return SaleBook.find(a.items("markets"),market);}

    private MerchDialog sheet(String title,LinearLayout form,boolean save) {
        MerchDialog.Builder builder=new MerchDialog.Builder(a).setTitle(title).setView(form);
        if (save) builder.setPositiveButton("Сохранить",null);
        return builder.create();
    }

    void setup() {
        JSONObject m=current();
        LinearLayout form=page();
        boolean editable=!MarketStock.live(m) && !m.has("finalReport");
        MerchDialog dialog=sheet("Зоны и акции",form,false);
        form.addView(text(editable ? "Настройки действуют только на этом маркете. После старта они закрепятся." :
                "Цены и раскладка закреплены до конца маркета.",14,MUTED,false));
        section(form,"Зоны",editable ? "Добавить" : null,() -> {dialog.dismiss();zone("");});
        LinearLayout zones=group();
        for (String name:BoothPlan.zones(m)) {
            int count=0;
            JSONArray items=MarketStock.goods(m);
            for (int i=0;i<items.length();i++) if (name.equals(BoothPlan.zone(m,items.optJSONObject(i).optString("id")))) count++;
            entry(zones,"products",BLUE,name,count+" поз.",editable ? () -> {dialog.dismiss();zone(name);} : null);
        }
        form.addView(zones);
        if (zones.getChildCount()==0) form.addView(text("Пока одна сетка. Для быстрой фильтрации можно добавить стол, стенд или папку.",15,MUTED,false));
        section(form,"Акции по тегу",editable ? "Добавить" : null,() -> {dialog.dismiss();offer();});
        JSONArray rules=MarketOffers.list(m);
        LinearLayout list=group();
        for (int i=0;i<rules.length();i++) {
            JSONObject rule=rules.optJSONObject(i);
            String key=rule.optString("id");
            entry(list,"pay",OK,rule.optString("title"),rule.optInt("units")+" за "+a.money(rule.optLong("amount")/100d),
                    editable ? () -> new MerchDialog.Builder(a).setTitle("Удалить акцию?")
                            .setMessage(rule.optString("title")).setNegativeButton("Отмена",null)
                            .setPositiveButton("Удалить",(d,w) -> {
                                if (a.editMarket(market,(data,x) -> {
                                    JSONArray r=MarketOffers.list(x);
                                    for (int n=0;n<r.length();n++) if (key.equals(r.getJSONObject(n).optString("id"))) r.remove(n);
                                })) {dialog.dismiss();changed.run();setup();}
                            }).show() : null);
        }
        form.addView(list);
        if (rules.length()==0) form.addView(text("Например, любые 3 стикера за 250 ₽. Неполный набор идёт по обычной цене.",15,MUTED,false));
        dialog.show();
    }

    private void zone(String original) {
        LinearLayout form=page();
        EditText name=labeledField(form,"Название зоны",original,false);
        name.setHint("Например, левый стенд");
        gap(form,12);
        form.addView(text("Выбранные товары перейдут в эту зону. Чтобы убрать зону, снимите все отметки.",14,MUTED,false));
        gap(form,10);
        LinearLayout list=group();
        form.addView(list);
        Set<String> chosen=new LinkedHashSet<>();
        JSONObject m=current();
        JSONArray items=MarketStock.goods(m);
        for (int i=0;i<items.length();i++) {
            JSONObject p=items.optJSONObject(i);
            String key=p.optString("id"), before=BoothPlan.zone(m,key);
            if (!original.isEmpty() && original.equals(before)) chosen.add(key);
            LinearLayout row=row();
            pad(row,10,3);
            row.addView(a.photo(p,48),size(48,48));
            Switch toggle=toggle(p.optString("name")+(before.isEmpty() || before.equals(original) ? "" : " · "+before),chosen.contains(key));
            row.addView(toggle,weight());
            toggle.setOnCheckedChangeListener((b,on) -> {if (on) chosen.add(key);else chosen.remove(key);});
            if (i>0) divider(list,62);
            list.addView(row);
        }
        MerchDialog dialog=sheet("Товары в зоне",form,true);
        dialog.getButton(-1).setOnClickListener(v -> {
            if (original.isEmpty() && chosen.isEmpty()) {toast("Выберите товары");return;}
            if (a.editMarket(market,(data,x) -> BoothPlan.assign(x,original,name.getText().toString().trim(),chosen))) {
                dialog.dismiss();changed.run();setup();
            }
        });
        dialog.show();
    }

    private void offer() {
        ArrayList<String> tags=new ArrayList<>(),labels=new ArrayList<>();
        JSONArray goods=MarketStock.goods(current());
        for (String tag:a.tags().ids()) {
            for (int i=0;i<goods.length();i++) {
                JSONObject p=SaleBook.find(a.items("products"),goods.optJSONObject(i).optString("id"));
                if (p!=null && a.tags().selection(p).contains(tag)) {
                    tags.add(tag);labels.add(a.tags().name(tag));break;
                }
            }
        }
        if (tags.isEmpty()) {toast("Сначала назначьте тег товарам из списка маркета");return;}
        LinearLayout form=page();
        Choice tag=choiceField(form,"Тег товаров",labels.toArray(new String[0]),labels.get(0));
        EditText units=labeledField(form,"Штук в наборе","3",true);
        units.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        EditText amount=labeledField(form,"За весь набор, ₽","",true);
        gap(form,12);
        form.addView(text("В набор войдут товары маркета с этим тегом и одинаковой ценой. Один товар может быть только в одной акции. При ручной смене цены позиция идёт отдельно.",14,MUTED,false));
        MerchDialog dialog=sheet("Новая акция",form,true);
        dialog.getButton(-1).setOnClickListener(v -> {
            if (a.editMarket(market,(data,m) -> {
                MarketStock.ensure(!MarketStock.live(m),"Маркет уже начался");
                JSONArray ids=new JSONArray();
                long base=-1;
                for (int i=0;i<goods.length();i++) {
                    JSONObject p=SaleBook.find(data.getJSONArray("products"),goods.getJSONObject(i).getString("id"));
                    if (p==null || !a.tags().selection(p).contains(tags.get(tag.index()))) continue;
                    if (base<0) base=SaleBook.unitPrice(p);
                    MarketStock.ensure(base==SaleBook.unitPrice(p),"Выберите тег с одинаковой ценой товаров");
                    ids.put(p.getString("id"));
                }
                MarketStock.ensure(ids.length()>0,"Нет товаров с этим тегом");
                JSONArray rules=MarketOffers.list(m);
                rules.put(new JSONObject().put("id",TeamSales.id()).put("ids",ids).put("title",tag.value())
                        .put("base",base).put("units",Integer.parseInt(units.getText().toString()))
                        .put("amount",SaleBook.kopecks(amount.getText().toString())));
                m.put("deals",rules);
                MarketOffers.validate(m,data.getJSONArray("products"));
            })) {dialog.dismiss();changed.run();setup();}
        });
        dialog.show();
    }

    void demand(LinearLayout page) {
        String summary=BoothPlan.summary(current());
        if (summary.isEmpty()) return;
        section(page,"Спрашивали после распродажи",null,null);
        LinearLayout list=group();
        pad(list,14,12);
        list.addView(text(summary,15,INK,false));
        gap(list,6);
        list.addView(text("Запросы не меняют выручку и остаток.",13,MUTED,false));
        page.addView(list);
    }
}
