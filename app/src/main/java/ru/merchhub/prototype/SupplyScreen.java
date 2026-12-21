package ru.merchhub.prototype;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** One editor per open supply. Changes to an existing reservation are applied together. */
final class SupplyScreen extends StoreUi {
    private String shelfId="", id="", screen="pick";
    private final Map<String,Integer> picked=new LinkedHashMap<>();
    private final Map<String,Long> prices=new LinkedHashMap<>();
    private CatalogScreen picker;
    private Bundle filters;

    SupplyScreen(MainActivity a,Bundle state) {
        super(a);
        if (state==null) return;
        id=state.getString("supplyId","");
        shelfId=state.getString("supplyShelf","");
        screen=state.getString("supplyScreen","pick");
        filters=state.getBundle("supplyFilters");
        Bundle saved=state.getBundle("supplyDraft");
        if (saved!=null) for (String key:saved.keySet()) {
            long[] line=saved.getLongArray(key);
            if (line==null) continue;
            picked.put(key,(int)line[0]);
            if (line[1]>=0) prices.put(key,line[1]);
        }
    }

    private void saveFilters() {
        if (picker==null) return;
        filters=new Bundle();
        picker.save(filters);
    }

    void save(Bundle state) {
        saveFilters();
        state.putString("supplyId",id);
        state.putString("supplyShelf",shelfId);
        state.putString("supplyScreen",screen);
        state.putBundle("supplyFilters",filters);
        Bundle entries=new Bundle();
        for (String key:picked.keySet())
            entries.putLongArray(key,new long[]{picked.get(key),prices.getOrDefault(key,-1L)});
        state.putBundle("supplyDraft",entries);
    }

    JSONObject shelf() {return SaleBook.find(a.items("shelves"),shelfId);}
    private JSONObject supply() {return SaleBook.find(a.items("supplies"),id);}
    private boolean reserved() {return ShelfStock.is(supply(),ShelfStock.RESERVED);}

    private void load(JSONObject s) {
        picked.clear();
        prices.clear();
        JSONArray lines=ShelfStock.lines(s);
        for (int i=0;i<lines.length();i++) {
            JSONObject line=lines.optJSONObject(i);
            String key=line.optString("id");
            picked.put(key,line.optInt("quantity"));
            prices.put(key,line.optLong("priceKop"));
        }
    }

    void open(JSONObject sh,JSONObject s) {
        shelfId=sh.optString("id");
        id=s==null ? UUID.randomUUID().toString() : s.optString("id");
        load(s);
        picker=null;
        filters=null;
        go(s==null ? "pick" : reserved() ? "pack" : ShelfStock.is(s,ShelfStock.DRAFT) ? "review" : "history");
    }

    private void go(String next) {
        saveFilters();
        picker=null;
        screen=next;
        a.showPage("supply");
    }

    private void leave() {
        picker=null;
        filters=null;
        a.shelf(shelf());
    }

    void back() {
        if ("handoff".equals(screen)) {go("pack");return;}
        if ("review".equals(screen)) {go("pick");return;}
        if ("pick".equals(screen)) {
            if (reserved()) {
                if (editsPending()) discard(() -> {load(supply());go("pack");});
                else go("pack");
                return;
            }
            if (!picked.isEmpty() && editsPending()) {
                new AlertDialog.Builder(a).setTitle("Сохранить черновик?")
                        .setMessage("Сохранённый список можно продолжить в разделе «Поставки».")
                        .setNegativeButton("Не сохранять",(d,w) -> leave())
                        .setPositiveButton("Сохранить",(d,w) -> saveDraft()).show();
                return;
            }
        }
        leave();
    }

    private boolean editsPending() {
        JSONArray before=ShelfStock.lines(supply());
        if (before.length()!=picked.size()) return true;
        for (int i=0;i<before.length();i++) {
            JSONObject item=before.optJSONObject(i);
            String key=item.optString("id");
            if (picked.getOrDefault(key,0)!=item.optInt("quantity") ||
                    prices.getOrDefault(key,-1L)!=item.optLong("priceKop")) return true;
        }
        return false;
    }

    private void discard(Runnable action) {
        new AlertDialog.Builder(a).setTitle("Оставить прежний резерв?")
                .setMessage("Новые количества и цены ещё не применены.")
                .setNegativeButton("Продолжить правку",null).setPositiveButton("Оставить прежний",(d,w) -> action.run()).show();
    }

    private boolean store(boolean reserve) {
        return a.editStore(data -> ShelfStock.save(data,shelfId,id,picked,prices,reserve,System.currentTimeMillis()));
    }

    private void saveDraft() {
        if (store(false)) {toast("Черновик сохранён");leave();}
    }

    private void check() {
        if (picked.isEmpty()) {toast("Добавьте хотя бы один товар");return;}
        if (reserved()) go("review");
        else if (store(false)) {load(supply());go("review");}
    }

    View create() {
        if ("pick".equals(screen)) {
            picker=new CatalogScreen(a,filters);
            return picker.supply(shelf(),id,picked,this::saveDraft,this::check,reserved());
        }
        LinearLayout root=column(), page=page(), footer=column();
        root.addView(scroll(page),new LinearLayout.LayoutParams(FULL,0,1));
        pad(footer,16,10);
        root.addView(footer);
        JSONObject sh=shelf(), s=supply();
        if (s==null || !shelfId.equals(s.optString("shelfId"))) {
            page.addView(heading("Поставка не найдена",this::leave,null));
            return root;
        }
        boolean history="history".equals(screen), handoff="handoff".equals(screen);
        String label=history || handoff ? "Поставка № "+s.optInt("number") : sh.optString("name");
        page.addView(heading(label,this::back,history ? null :
                circle("more","Действия с поставкой",false,this::menu)));
        gap(page,12);
        try {
            switch (screen) {
                case "review": review(page,footer,sh,s);break;
                case "pack": packing(page,footer,s);break;
                case "handoff": handoff(page,footer,sh,s);break;
                default: history(page,footer,sh,s);
            }
            page.addView(a.archive.remove("supplies",s,this::leave),size(FULL,FIT));
        } catch (JSONException | IllegalArgumentException | ArithmeticException e) {
            page.addView(text("Проверьте товары и цены поставки",16,ORANGE,true));
            footer.addView(button("К полке",true,this::leave),size(FULL,FIT));
        }
        return root;
    }

    private void menu() {
        String[] options=reserved() ? new String[]{"Изменить состав","Продолжить позже","Снять резерв","Отменить поставку"} :
                new String[]{"Изменить состав","Продолжить позже","Отменить поставку"};
        new AlertDialog.Builder(a).setTitle("Поставка № "+supply().optInt("number"))
                .setItems(options,(dialog,index) -> {
                    if (index==0) go("pick");
                    else if (index==1 && reserved() && editsPending()) discard(this::leave);
                    else if (index==1) leave();
                    else release(index==options.length-1);
                }).setNegativeButton("Назад",null).show();
    }

    private void release(boolean cancel) {
        new AlertDialog.Builder(a).setTitle(cancel ? "Отменить поставку?" : "Снять резерв?")
                .setMessage(cancel ? "Список останется в истории. Товары освободятся." :
                        "Состав сохранится в черновике, отметки упаковки сбросятся.")
                .setNegativeButton("Назад",null).setPositiveButton("Подтвердить",(d,w) -> {
                    if (a.editStore(data -> ShelfStock.release(ShelfStock.shipment(data,shelfId,id),cancel))) leave();
                }).show();
    }

    private String quantities(JSONArray lines) {
        return lines.length()+" поз.  ·  "+ShelfStock.count(lines,false)+" шт.";
    }

    private JSONObject proposed(JSONObject s,JSONObject sh) throws JSONException {
        if (!reserved()) return s;
        // Build a detached preview, retaining the current reservation until confirmation.
        JSONObject preview=new JSONObject();
        JSONArray lines=new JSONArray();
        for (String key:picked.keySet()) {
            JSONObject p=SaleBook.find(a.items("products"),key);
            MarketStock.ensure(p!=null,"Позиция не найдена");
            long price=prices.containsKey(key) ? prices.get(key) : ShelfStock.price(sh,p);
            lines.put(ShelfStock.line(p,picked.get(key),price,false));
        }
        return preview.put("lines",lines);
    }

    private void review(LinearLayout page,LinearLayout footer,JSONObject sh,JSONObject s) throws JSONException {
        JSONObject preview=proposed(s,sh);
        JSONArray lines=ShelfStock.lines(preview);
        page.addView(text("Проверка поставки",27,INK,true));
        page.addView(text(quantities(lines),16,MUTED,false));
        gap(page,12);
        items(page,lines,true);
        page.addView(link("Изменить состав",() -> go("pick")),size(FULL,FIT));
        section(page,"Таблица для полки",null,null);
        LinearLayout options=group();
        entry(options,"sheet",OK,sh.optString("name"),"Шаблон XLSX и CSV",() ->
                a.shelves.template(sh,() -> go("review")));
        option(options,"search",BLUE,"Предпросмотр","",() -> preview(sh,preview));
        page.addView(options);
        gap(page,10);
        page.addView(text("Нажмите товар, чтобы изменить цену для полки. Резерв закрепит товары за этой поставкой.",
                14,MUTED,false));
        footer.addView(button(reserved() ? "Обновить резерв" : "Зарезервировать",true,() -> {
            if (store(true)) {load(supply());go("pack");}
        }),size(FULL,FIT));
    }

    private void items(LinearLayout page,JSONArray lines,boolean editable) {
        LinearLayout list=group();
        for (int i=0;i<lines.length();i++) {
            JSONObject line=lines.optJSONObject(i);
            if (i>0) divider(list,14);
            LinearLayout row=row(), caption=column();
            pad(row,12,9);
            row.addView(a.photo(line,58),size(58,58));
            gap(row,10);
            int n=line.optInt("quantity");
            long unit=line.optLong("priceKop");
            caption.addView(text(line.optString("shelfName"),16,INK,true));
            caption.addView(text(n+" × "+a.money(unit/100d),14,editable ? BLUE : MUTED,false));
            if (editable) {
                JSONObject p=SaleBook.find(a.items("products"),line.optString("id"));
                int free=a.free(p,null,id);
                if (n>free) caption.addView(text("Доступно "+free+" шт.",13,ORANGE,true));
                tap(row,() -> price(line));
            }
            row.addView(caption,weight());
            row.addView(text(a.money(Math.multiplyExact(unit,(long)n)/100d),16,INK,true));
            list.addView(row);
        }
        metric(list,"По ценам полки",a.money(ShelfStock.sum(lines)/100d),INK);
        page.addView(list);
    }

    private void price(JSONObject line) {
        String key=line.optString("id");
        LinearLayout form=page();
        EditText amount=labeledField(form,"Цена полки за штуку, ₽",SupplyTable.decimal(line.optLong("priceKop")),true);
        form.addView(text("После резервирования эта цена будет предложена для следующих поставок на эту полку.",14,MUTED,false));
        AlertDialog d=new AlertDialog.Builder(a).setTitle(line.optString("shelfName")).setView(scroll(form))
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        d.setOnShowListener(dialog -> d.getButton(-1).setOnClickListener(v -> {
            try {
                long n=SaleBook.kopecks(amount.getText().toString());
                long total=0;
                for (String product:picked.keySet()) {
                    long unit=key.equals(product) ? n : prices.containsKey(product) ? prices.get(product) :
                            ShelfStock.price(shelf(),SaleBook.find(a.items("products"),product));
                    total=Math.addExact(total,Math.multiplyExact(unit,(long)picked.get(product)));
                }
                Long old=prices.put(key,n);
                if (!reserved() && !store(false)) {
                    if (old==null) prices.remove(key);else prices.put(key,old);
                    return;
                }
                d.dismiss();
                go("review");
            } catch (IllegalArgumentException | ArithmeticException e) {amount.setError("Проверьте цену и сумму");}
        }));
        d.show();
    }

    private void packing(LinearLayout page,LinearLayout footer,JSONObject s) {
        JSONArray lines=ShelfStock.lines(s);
        long total=ShelfStock.count(lines,false), done=ShelfStock.count(lines,true);
        page.addView(text("Сборка поставки",28,INK,true));
        gap(page,14);
        LinearLayout progress=group(), heading=row();
        pad(progress,14,14);
        heading.addView(text("Упаковано",16,INK,true),weight());
        heading.addView(text(done+" из "+total+" шт.",17,INK,true));
        progress.addView(heading);
        gap(progress,8);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(done==total ? OK : BLUE));
        bar.setMax(1000);
        bar.setProgress(total==0 ? 0 : (int)(1000d*done/total));
        progress.addView(bar,size(FULL,12));
        page.addView(progress);
        for (boolean ready:new boolean[]{false,true}) {
            LinearLayout group=group();
            int rows=0;
            for (int i=0;i<lines.length();i++) {
                JSONObject line=lines.optJSONObject(i);
                if (line.optBoolean("packed")!=ready) continue;
                if (rows++>0) divider(group,14);
                LinearLayout item=row();
                pad(item,11,10);
                TextView check=text(ready ? "✓" : "",18,ThemeSpec.on(OK),true);
                check.setGravity(Gravity.CENTER);
                check.setBackground(a.shape(ready ? OK : CARD,ready ? OK : BLUE,16));
                item.addView(check,size(27,27));
                gap(item,9);
                int side=ready ? 48 : 65;
                item.addView(a.photo(line,side),size(side,side));
                gap(item,10);
                item.addView(text(line.optString("name"),16,INK,true),weight());
                item.addView(text(line.optInt("quantity")+" шт.",16,INK,true));
                item.setContentDescription((ready ? "Убрать отметку · " : "Упаковать · ")+line.optString("name")
                        +" · "+line.optInt("quantity")+" шт.");
                tap(item,() -> {
                    if (a.editStore(data -> ShelfStock.pack(ShelfStock.shipment(data,shelfId,id),
                            line.getString("id"),!ready))) go("pack");
                });
                group.addView(item);
            }
            if (rows>0) {
                section(page,ready ? "Готово  "+rows : "Осталось упаковать",null,null);
                page.addView(group);
            }
        }
        page.addView(link("Изменить состав",() -> go("pick")),size(FULL,FIT));
        page.addView(text("✓ Прогресс сохранён",14,MUTED,false));
        if (total==done && total>0) {
            footer.addView(button("Перейти к передаче",true,() -> go("handoff")),size(FULL,FIT));
        } else footer.addView(button("Продолжить позже",false,this::leave),size(FULL,FIT));
    }

    private void handoff(LinearLayout page,LinearLayout footer,JSONObject sh,JSONObject s) {
        JSONArray lines=ShelfStock.lines(s);
        long n=ShelfStock.count(lines,false), before=ShelfStock.count(ShelfStock.array(sh,"balances"),false);
        page.addView(text("Передача на полку",27,INK,true));
        gap(page,12);
        LinearLayout target=group(), row=row(), caption=column();
        pad(row,12,10);
        row.addView(ShelvesScreen.photo(a,sh,88),size(88,88));
        gap(row,12);
        caption.addView(text(sh.optString("name"),19,INK,true));
        caption.addView(text(sh.optString("city"),14,MUTED,false));
        gap(caption,7);
        TextView packed=text("✓ Упаковано "+ShelfStock.count(lines,true)+" из "+n+" шт.",14,OK,true);
        packed.setBackground(a.shape(TINT,0,12));
        pad(packed,7,5);
        caption.addView(packed);
        row.addView(caption,weight());
        target.addView(row);
        page.addView(target);
        gap(page,12);
        LinearLayout summary=group();
        metric(summary,"Количество",quantities(lines),INK);
        metric(summary,"По ценам полки",a.money(s.optLong("totalKop")/100d),INK);
        page.addView(summary);
        exports(page,sh,s);
        section(page,"Остаток на полке",null,null);
        page.addView(figures(new String[]{"Сейчас","После передачи"},
                new String[]{before+" шт.",(before+n)+" шт."}));
        gap(page,12);
        page.addView(text("Подтвердите, когда полка примет товар. Со склада будет списано "+n+" шт.",15,MUTED,false));
        footer.addView(button("Подтвердить передачу",true,() -> new AlertDialog.Builder(a)
                .setTitle("Полка приняла товар?")
                .setMessage(sh.optString("name")+" · "+quantities(lines)+"\nОстаток на полке "+before+" → "+(before+n)+" шт.")
                .setNegativeButton("Назад",null).setPositiveButton("Передано",(d,w) -> {
                    if (a.editStore(data -> ShelfStock.transfer(data,shelfId,id,System.currentTimeMillis()))) {
                        toast("Товар передан на полку");
                        go("history");
                    }
                }).show()),size(FULL,FIT));
    }

    private void history(LinearLayout page,LinearLayout footer,JSONObject sh,JSONObject s) {
        boolean sent=ShelfStock.is(s,ShelfStock.SENT);
        page.addView(text(sent ? "Передано на полку" : "Поставка отменена",24,sent ? OK : MUTED,true));
        page.addView(text(s.optString("shelfName",sh.optString("name"))+" · "+quantities(ShelfStock.lines(s)),15,MUTED,false));
        gap(page,12);
        items(page,ShelfStock.lines(s),false);
        if (sent) {
            gap(page,10);
            page.addView(figures(new String[]{"До передачи","После передачи"},
                    new String[]{s.optLong("before")+" шт.",s.optLong("after")+" шт."}));
            exports(page,sh,s);
        }
        footer.addView(button("К полке",true,this::leave),size(FULL,FIT));
    }

    private void exports(LinearLayout page,JSONObject sh,JSONObject s) {
        section(page,"Таблица для полки","Просмотр",() -> preview(sh,s));
        LinearLayout formats=row();
        formats.addView(button("Excel",false,() -> a.exportSupply(s,sh,true)),weight());
        gap(formats,10);
        formats.addView(button("CSV",false,() -> a.exportSupply(s,sh,false)),weight());
        page.addView(formats);
    }

    private void preview(JSONObject sh,JSONObject s) {
        SupplyTable table;
        try {table=new SupplyTable(sh,s);}
        catch (JSONException e) {toast("Не удалось открыть таблицу");return;}
        LinearLayout body=column(), grid=column();
        pad(body,14,14);
        Dialog dialog=sheet(body);
        body.addView(heading("Таблица",null,link("Готово",dialog::dismiss)));
        gap(body,10);
        for (int i=0;i<table.height();i++) {
            LinearLayout row=row();
            row.setBackgroundColor(i==0 ? TINT : i%2==1 ? CARD : PAPER);
            for (int j=0;j<table.width();j++) {
                TextView value=text(table.cell(i,j),14,i==0 ? BLUE : INK,i==0);
                pad(value,10,9);
                row.addView(value,size(140,FIT));
            }
            grid.addView(row);
        }
        HorizontalScrollView horizontal=new HorizontalScrollView(a);
        horizontal.addView(grid);
        body.addView(scroll(horizontal),new LinearLayout.LayoutParams(FULL,FIT,1));
        dialog.show();
    }
}
