package ru.merchhub.prototype;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

final class CatalogScreen extends StoreUi {
    private final Set<String> selected = new LinkedHashSet<>();
    private boolean lowOnly, requireAll;
    private String query = "";
    private GridView grid;
    private Button review;

    void refreshCart() {
        if (review != null) review.setVisibility(a.sales().hasItems() ? View.VISIBLE : View.GONE);
    }
    private int restore;
    private JSONObject shelf, event;
    private String supplyId;
    private SaleScreen marketSale;
    private String zone="", lastAsk="", lastProduct="";
    private Button pickedFilter;
    private boolean pickedOnly;
    private TextView selectedTotal;

    private boolean preparing() { return event!=null && marketSale==null; }

    private boolean picking() { return shelf!=null || (event!=null && marketSale==null); }

    private int available(JSONObject p) {
        if (marketSale!=null) return marketSale.available(p);
        if (picking() && "Снято".equals(p.optString("status"))) return 0;
        if (replenishing) return a.free(p);
        return a.free(p,event==null ? null : event.optString("id"),supplyId);
    }

    View selling(JSONObject market, SaleScreen sale) {
        if (grid!=null) restore=position();
        if (event==null || !event.optString("id").equals(market.optString("id"))) {
            zone="";lastAsk="";lastProduct="";
        }
        event=market;
        marketSale=sale;
        return create();
    }

    private boolean replenishing;
    private Runnable onAdded;

    void replenish(JSONObject m,Runnable done) {
        if (m==null || !MarketStock.live(m)) {toast("Маркет недоступен");return;}
        if (m.has("teamId")) {
            JSONObject log=a.team.read(m.optString("teamId"));
            if (log==null || log.optBoolean("closing") || log.optJSONObject("state").optInt("version")!=2) {
                toast("Проверьте состояние совместной кассы");return;
            }
        }
        replenishing=true;
        onAdded=done;
        prepare(m);
    }

    void prepare(JSONObject m) {
        event=m;
        JSONArray list=MarketStock.goods(m);
        for (int i=0;!replenishing && i<list.length();i++) {
            JSONObject item=list.optJSONObject(i);
            quantities.put(item.optString("id"),item.optInt("quantity"));
        }
        LinearLayout content=column();
        Dialog modal=sheet(content);
        boolean held=MarketStock.held(m);
        String id=m.optString("id");
        java.util.function.Consumer<Boolean> save=reserve -> {
            if (replenishing) {
                if (a.editMarket(id,(data,market) -> {
                    MarketStock.ensure(m.optString("teamId").equals(market.optString("teamId")),"Состав команды изменился");
                    MarketStock.add(data,id,quantities);
                })) {
                    modal.dismiss();
                    onAdded.run();
                    toast(m.has("teamId") ? "Добавлено. Помощники увидят товары после синхронизации" : "Товары добавлены на маркет");
                }
            } else if (a.editMarket(id,(data,market) -> MarketStock.select(data,id,quantities,reserve))) {
                modal.dismiss();
                a.market.open(id,"pack");
            }
        };
        selectedTotal=text("",16,INK,true);
        pad(selectedTotal,18,8);
        preview=button("",true,() -> save.accept(true));
        updateTotal();
        content.addView(create(),new LinearLayout.LayoutParams(FULL,0,1));
        LinearLayout bar=row();
        pad(bar,14,8);
        content.addView(selectedTotal);
        bar.addView(link(held ? "Отмена" : "В черновик",() -> {
            if (held) modal.dismiss(); else save.accept(false);
        }));
        gap(bar,10);
        bar.addView(preview,weight());
        content.addView(bar);
        modal.getWindow().setLayout(Math.min(a.getResources().getDisplayMetrics().widthPixels,dp(600)),
                (int)(a.getResources().getDisplayMetrics().heightPixels*.91f));
        modal.show();
    }
    private boolean usualOnly;
    private final Set<String> usual = new LinkedHashSet<>();
    private Map<String,Integer> quantities = new LinkedHashMap<>();
    private Button preview;

    View supply(JSONObject destination,String shipmentId,Map<String,Integer> picked,
                Runnable save,Runnable check,boolean reserved) {
        shelf=destination;
        supplyId=shipmentId;
        quantities=picked;
        JSONArray list=shelf.optJSONArray("usual");
        if (list!=null) for (int i=0;i<list.length();i++) {
            String id=list.optString(i);
            if (SaleBook.find(a.visible("products"),id)!=null) usual.add(id);
        }
        usualOnly=!usual.isEmpty() && picked.isEmpty();
        LinearLayout root=column(), head=column(), footer=column();
        pad(head,16,6);
        head.addView(heading(shelf.optString("name"),a.supply::back,
                link(reserved ? "Проверить" : "Сохранить",reserved ? check : save)));
        root.addView(head);
        preview=button("Проверить",true,check);
        updateTotal();
        root.addView(create(),new LinearLayout.LayoutParams(FULL,0,1));
        pad(footer,16,9);
        footer.addView(preview,size(FULL,FIT));
        root.addView(footer);
        return root;
    }

    private void updateTotal() {
        long count = 0;
        for (int n : quantities.values()) count += n;
        if (preparing()) {
            selectedTotal.setText("Выбрано "+quantities.size()+" поз.  ·  "+count+" шт.");
            if (pickedFilter!=null) pickedFilter.setText("Выбрано "+quantities.size());
            preview.setText(replenishing ? "Добавить на маркет" : MarketStock.held(event) ? "Обновить резерв" : "Зарезервировать");
        } else preview.setText("Проверить · "+count+" шт.");
        preview.setEnabled(count>0);
        preview.setAlpha(count>0?1f:.45f);
    }

    private View quantity(JSONObject p) {
        LinearLayout counter = row();
        counter.setBackground(a.shape(TINT,0,16));
        String id = p.optString("id");
        int stock = available(p);
        Button minus = link("−",null), plus = link("+",null), value = link("",null);
        minus.setTextSize(22); plus.setTextSize(22); value.setTextSize(16);
        minus.setContentDescription("Уменьшить количество · "+p.optString("name"));
        plus.setContentDescription("Увеличить количество · "+p.optString("name"));
        value.setTextColor(INK);
        counter.addView(minus,size(44,46));
        counter.addView(value,weight());
        counter.addView(plus,size(44,46));
        java.util.function.IntConsumer set = n -> {
            if (n<0 || n>Math.max(stock,quantities.getOrDefault(id,0))) return;
            value.setTextColor(n>stock ? ORANGE : INK);
            if (n==0 && pickedOnly && quantities.containsKey(id)) {
                grid.post(() -> { if (pickedOnly) ((Products)grid.getAdapter()).update(); });
            }
            if (n==0) quantities.remove(id);
            else quantities.put(id,n);
            value.setText(String.valueOf(n));
            value.setContentDescription(p.optString("name")+" · выбрано "+n+" шт.");
            minus.setEnabled(n>0);
            minus.setAlpha(n>0 ? 1f : .35f);
            plus.setEnabled(n<stock);
            plus.setAlpha(n<stock ? 1f : .35f);
            updateTotal();
        };
        RepeatPress.bind(minus,() -> set.accept(quantities.getOrDefault(id,0)-1));
        RepeatPress.bind(plus,() -> set.accept(quantities.getOrDefault(id,0)+1));
        tap(value,() -> {
            EditText input = inputBox();
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            input.setText(value.getText());
            input.selectAll();
            LinearLayout form = column();
            pad(form,22,12);
            form.addView(input);
            MerchDialog d = new MerchDialog.Builder(a)
                    .setTitle("Количество · доступно "+stock).setView(form)
                    .setPositiveButton("Готово",null).setNegativeButton("Отмена",null).create();
            d.setOnShowListener(x -> d.getButton(-1).setOnClickListener(v -> {
                try {
                    int n = Integer.parseInt(input.getText().toString());
                    if (n<0 || n>stock) throw new NumberFormatException();
                    set.accept(n);
                    d.dismiss();
                } catch (NumberFormatException err) {input.setError("От 0 до "+stock);}
            }));
            d.show();
        });
        set.accept(quantities.getOrDefault(id,0));
        return counter;
    }

    CatalogScreen(MainActivity a, Bundle state) {
        super(a);
        if (state == null) return;
        ArrayList<String> ids = state.getStringArrayList("filters");
        if (ids != null) selected.addAll(ids);
        query = state.getString("query","");
        lowOnly = state.getBoolean("low");
        requireAll = state.getBoolean("allTags");
        restore = state.getInt("gridPos");
    }
    void save(Bundle state) {
        state.putStringArrayList("filters",new ArrayList<>(selected));
        state.putString("query",query);
        state.putBoolean("low",lowOnly);
        state.putBoolean("allTags",requireAll);
        state.putInt("gridPos",position());
    }
    int position() { return grid == null ? 0 : grid.getFirstVisiblePosition(); }
    void restorePosition(int pos) { if (grid != null) grid.setSelection(Math.max(0,pos)); }
    void reset() { query = ""; selected.clear(); lowOnly = false; restore = 0; }
    void showLow() { reset(); lowOnly = true; }

    View create() {
        LinearLayout page = page();
        page.setPadding(page.getPaddingLeft(),picking() ? dp(10) : page.getPaddingTop(),page.getPaddingRight(),0);
        LinearLayout chips = row();
        Products products = new Products();
        Runnable refresh = () -> {
            selected.retainAll(a.tags().ids());
            renderChips(chips,products);
            products.update();
        };
        if (marketSale!=null) page.setPadding(dp(16),0,dp(16),0);
        else if (shelf!=null) page.addView(text("Новая поставка",29,INK,true));
        else if (!picking()) page.addView(tabHeading("Каталог",circle("plus","Добавить товар",true,
                () -> a.productDialog(null,refresh))));
        else if (replenishing) {
            page.addView(tabHeading("Добавить товары",circle("plus","Создать товар",true,
                    () -> a.productDialog(null,refresh))));
            page.addView(text("Выберите, сколько добавить из свободного остатка.",14,MUTED,false));
        } else {
            page.addView(text("Что взять",25,INK,true));
            page.addView(limit(text(event.optString("name"),14,MUTED,false),1));
        }
        if (marketSale==null) gap(page,12);
        EditText search = search(page,"Название или тег",query, value -> {
            query = value;
            products.update();
        });
        gap(page,8);
        HorizontalScrollView rail = new HorizontalScrollView(a);
        rail.setHorizontalScrollBarEnabled(false);
        rail.addView(chips);
        page.addView(rail);
        gap(page,10);
        grid = new GridView(a);
        int width = a.getResources().getConfiguration().screenWidthDp;
        grid.setNumColumns(preparing() || width < 330 || a.getResources().getConfiguration().fontScale > 1.4f
                ? 1 : Math.max(2,width/190));
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(preparing() ? 3 : 14));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(android.R.color.transparent);
        grid.setAdapter(products);
        grid.setVerticalScrollBarEnabled(false);
        page.addView(grid,new LinearLayout.LayoutParams(FULL,0,1));
        LinearLayout empty = column();
        empty.setGravity(Gravity.CENTER);
        empty.addView(glyph("products",MUTED),size(40,40));
        gap(empty,12);
        boolean noProducts = a.visible("products").length()==0;
        empty.addView(text(noProducts ? "Каталог пока пуст" : "Товаров не найдено",18,INK,true));
        gap(empty,8);
        empty.addView(button(noProducts ? "Добавить товар" : "Сбросить фильтры",false,() -> {
            if (noProducts && picking()) {
                a.productDialog(null,refresh);
            } else if (shelf!=null || event!=null) {
                reset(); usualOnly = false; pickedOnly=false;
                search.setText("");
                refresh.run();
            }
            else if (a.visible("products").length()==0) a.productDialog(null,() -> a.showPage("products"));
            else a.selectTab("products");
        }));
        page.addView(empty,new LinearLayout.LayoutParams(FULL,0,1));
        grid.setEmptyView(empty);
        if (shelf==null && event==null) {
            review = button("Открыть чек",true,() -> a.sales().start(null));
            page.addView(review,size(FULL,FIT));
            refreshCart();
        }
        refresh.run();
        restorePosition(restore);
        restore = 0;
        return page;
    }

    private void renderChips(LinearLayout rail, Products products) {
        rail.removeAllViews();
        Runnable refresh = () -> {
            selected.retainAll(a.tags().ids());
            renderChips(rail,products);
            products.update();
        };
        if (preparing()) {
            rail.addView(chip("Все",!pickedOnly && selected.isEmpty(),
                    () -> {pickedOnly=false;selected.clear();refresh.run();}));
            gap(rail,6);
            pickedFilter=chip("Выбрано "+quantities.size(),pickedOnly,() -> {pickedOnly=!pickedOnly;refresh.run();});
            rail.addView(pickedFilter);
            gap(rail,6);
        }
        if (shelf!=null) {
            if (!usual.isEmpty()) {
                rail.addView(chip("Для полки",usualOnly,() -> {usualOnly=true;refresh.run();}));
                gap(rail,6);
            }
            rail.addView(chip("Все товары",!usualOnly,() -> {usualOnly=false;refresh.run();}));
            gap(rail,6);
        }
        if (marketSale!=null && !BoothPlan.zones(event).isEmpty()) {
            rail.addView(chip("Все зоны",zone.isEmpty(),() -> {zone="";refresh.run();}));
            for (String name:BoothPlan.zones(event)) {
                gap(rail,6);
                rail.addView(chip(name,name.equals(zone),() -> {zone=name;refresh.run();}));
            }
            gap(rail,6);
        }
        rail.addView(chip("Фильтр по тегам"+(selected.isEmpty() ? "  ⌄" : " · "+selected.size()),!selected.isEmpty(),
                () -> tagSheet(refresh)));
        if (shelf==null && !preparing() && (selected.isEmpty() || event!=null)) {
            gap(rail,6);
            rail.addView(chip("Все",!lowOnly && !usualOnly && selected.isEmpty(),() -> {lowOnly=false;usualOnly=false;selected.clear();refresh.run();}));
        }
        if (shelf==null && event==null) {
            gap(rail,6);
            rail.addView(chip("Мало",lowOnly,() -> {lowOnly=!lowOnly;refresh.run();}));
        }
        if (!selected.isEmpty()) {
            gap(rail,6);
            rail.addView(link("Сбросить",() -> {selected.clear();refresh.run();}));
        }
        for (String id : a.tags().ids()) {
            gap(rail,6);
            boolean on = selected.contains(id);
            rail.addView(chip((on ? "✓ " : "")+a.tags().name(id),on,() -> {
                if (!selected.add(id)) selected.remove(id);
                refresh.run();
            }));
        }
    }

    private boolean matches(JSONObject p,Set<String> ids,boolean all) {
        return p != null && (!Archive.hidden(p) || marketSale!=null || picking() && quantities.containsKey(p.optString("id"))) && (!pickedOnly || quantities.containsKey(p.optString("id")))
                && (marketSale==null || SaleBook.find(MarketStock.goods(event),p.optString("id"))!=null)
                && (marketSale==null || zone.isEmpty() || zone.equals(BoothPlan.zone(event,p.optString("id"))))
                && (!usualOnly || usual.contains(p.optString("id")))
                && (!lowOnly || a.low(p)) && a.tags().matches(p,query,ids,all);
    }

    private void tagSheet(Runnable refresh) {
        LinearLayout content = column();
        pad(content,16,14);
        Dialog dialog = sheet(content);
        Set<String> draft = new LinkedHashSet<>(selected);
        boolean[] all = {requireAll};
        LinearLayout header = row();
        header.addView(text("Фильтр по тегам",23,INK,true),weight());
        Button reset = link("Сбросить",null);
        header.addView(reset);
        content.addView(header);
        gap(content,10);
        LinearLayout list = column();
        LinearLayout modes = row();
        TextView explanation=text("",14,MUTED,false);
        Button apply = button("",true,() -> {
            selected.clear(); selected.addAll(draft);
            requireAll = all[0];
            dialog.dismiss();
            refresh.run();
        });
        Runnable count = () -> {
            int n=0;
            JSONArray items = a.items("products");
            for (int i=0;i<items.length();i++) if (matches(items.optJSONObject(i),draft,all[0])) n++;
            apply.setText("Показать товары · "+n);
        };
        class Filters implements Runnable {
            String needle = "";
            public void run() {
                modes.removeAllViews();
                explanation.setText(all[0] ? "У товара должны быть все отмеченные теги." :
                        "Достаточно хотя бы одного из отмеченных тегов.");
                for (String mode : new String[]{"Любой из тегов","Все сразу"}) {
                    boolean both = modes.getChildCount() != 0;
                    if (both) gap(modes,6);
                    Button option = chip(mode,all[0]==both,() -> {all[0]=both;run();});
                    option.setMaxLines(2);
                    modes.addView(option,weight());
                }
                list.removeAllViews();
                for (String id : a.tags().ids()) {
                    String name = a.tags().name(id);
                    if (!name.toLowerCase(Locale.ROOT).contains(needle)) continue;
                    CheckBox box = new CheckBox(a);
                    box.setText(name);
                    box.setTextColor(INK);
                    box.setTextSize(16);
                    box.setMinHeight(dp(50));
                    box.setChecked(draft.contains(id));
                    box.setButtonTintList(ColorStateList.valueOf(BLUE));
                    box.setOnCheckedChangeListener((btn,checked) -> {
                        if (checked) draft.add(id); else draft.remove(id);
                        count.run();
                    });
                    list.addView(box,size(FULL,FIT));
                }
                if (list.getChildCount()==0) list.addView(text(a.tags().ids().isEmpty()
                        ? "Создайте свои теги для товаров." : "Совпадений нет",15,MUTED,false));
                count.run();
            }
        }
        Filters filters = new Filters();
        EditText search = search(content,"Найти тег","",s -> {
            filters.needle = s.trim().toLowerCase(Locale.ROOT);
            filters.run();
        });
        tap(reset,() -> {draft.clear();search.setText("");filters.run();});
        gap(content,10);
        content.addView(modes);
        gap(content,6);
        content.addView(explanation);
        gap(content,8);
        content.addView(scroll(list),new LinearLayout.LayoutParams(FULL,FIT,1));
        if (shelf==null && event==null) content.addView(link("Создать или изменить теги",() -> {
            dialog.dismiss();
            a.manageTags(refresh);
        }),size(FULL,FIT));
        content.addView(apply,size(FULL,FIT));
        filters.run();
        content.setFocusableInTouchMode(true);
        content.requestFocus();
        dialog.show();
    }

    private final class Products extends BaseAdapter {
        final ArrayList<JSONObject> visible = new ArrayList<>();
        void update() {
            visible.clear();
            JSONArray items = a.items("products");
            for (int i=0;i<items.length();i++) {
                JSONObject p = items.optJSONObject(i);
                if (matches(p,selected,requireAll)) visible.add(p);
            }
            if (marketSale!=null) visible.sort((p,q) -> Boolean.compare(
                    MarketDrafts.favorite(event,q),MarketDrafts.favorite(event,p)));
            notifyDataSetChanged();
            restorePosition(0);
        }
        @Override public int getCount() {return visible.size();}
        @Override public JSONObject getItem(int position) {return visible.get(position);}
        @Override public long getItemId(int position) {return position;}
        @Override public View getView(int index, View recycled, ViewGroup parent) {
            JSONObject product = getItem(index);
            LinearLayout tile = recycled == null ? column() : (LinearLayout)recycled;
            tile.removeAllViews();
            if (preparing()) {
                LinearLayout item=row(), label=column();
                pad(item,9,8);
                item.setBackground(a.shape(CARD,0,16));
                item.addView(a.photo(product,58),size(58,58));
                gap(item,9);
                label.addView(limit(text(product.optString("name"),16,INK,true),2));
                int available=available(product);
                label.addView(text("Доступно "+available,13,available==0 ? ORANGE : MUTED,false));
                if (replenishing) {
                    int here=MarketStock.remaining(SaleBook.find(MarketStock.goods(event),product.optString("id")));
                    if (here>0) label.addView(text("На маркете "+here,13,BLUE,false));
                }
                item.addView(label,weight());
                gap(item,4);
                if (a.getResources().getConfiguration().screenWidthDp>=350) {
                    item.addView(quantity(product),size(130,46));
                    tile.addView(item);
                } else {
                    tile.addView(item);
                    tile.addView(quantity(product));
                }
                return tile;
            }
            FrameLayout square = new FrameLayout(a) {
                @Override protected void onMeasure(int width, int height) {
                    int side = MeasureSpec.getSize(width);
                    super.onMeasure(width,MeasureSpec.makeMeasureSpec(marketSale==null ? side : side*4/5,MeasureSpec.EXACTLY));
                }
            };
            square.addView(a.photo(product,205),new FrameLayout.LayoutParams(FULL,FULL));
            int count=available(product);
            String stock = count+" шт.";
            if (marketSale!=null) stock=count==0 ? "Продано" : "Осталось "+count;
            else if (picking()) stock = "Доступно "+count;
            else if ("Снято".equals(product.optString("status"))) stock = "Снято";
            TextView badge = text(stock,13,(event==null ? a.low(product) : count<=2) ? ORANGE : INK,true);
            badge.setBackground(a.shape(CARD,0,15));
            pad(badge,9,4);
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(FIT,FIT,Gravity.BOTTOM|Gravity.END);
            badgeParams.setMargins(0,0,dp(8),dp(8));
            square.addView(badge,badgeParams);
            if (marketSale!=null) {
                boolean favorite=MarketDrafts.favorite(event,product);
                Button pin=link(favorite ? "★" : "☆",() -> {
                    String key=product.optString("id");
                    if (a.editMarket(event.optString("id"),(data,m) -> {
                        JSONObject line=SaleBook.find(MarketStock.goods(m),key);
                        MarketStock.ensure(line!=null && MarketStock.live(m),"Товар недоступен");
                        line.put("favorite",!favorite);
                    })) {
                        event=a.market.current();
                        update();
                    }
                });
                pin.setBackground(a.shape(CARD,0,22));
                pin.setTextColor(favorite ? ORANGE : INK);
                pin.setTextSize(21);
                pad(pin,0,0);
                pin.setContentDescription((favorite ? "Открепить " : "Закрепить вверху ")+product.optString("name"));
                FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(42),dp(42),Gravity.TOP|Gravity.END);
                lp.setMargins(0,dp(6),dp(6),0);
                square.addView(pin,lp);
            }
            tile.addView(square,size(FULL,FIT));
            gap(tile,6);
            String name = product.optString("name");
            TextView label = limit(text(name,16,INK,true),2);
            label.setMinLines(marketSale==null ? 2 : 1);
            if (picking()) {
                if (shelf!=null) label.setText(name);
                tile.addView(label);
                tile.addView(quantity(product));
                return tile;
            }
            LinearLayout meta = row();
            LinearLayout copy = column();
            copy.addView(label);
            copy.addView(text(a.money(product.optDouble("price",0)),15,MUTED,false));
            meta.addView(copy,weight());
            Runnable sell=() -> (marketSale==null ? a.sales() : marketSale).start(product);
            LinearLayout add = circle("plus","Добавить в продажу · "+name,true,sell);
            boolean allowed = count>0 && (marketSale!=null || SaleBook.available(product));
            add.setEnabled(allowed);
            add.setAlpha(allowed ? 1f : .32f);
            meta.addView(add,size(44,44));
            tile.addView(meta);
            Runnable open=marketSale==null ? () -> a.product(product) : allowed ? sell : null;
            tap(square,open);
            square.setContentDescription(name+", "+stock+(marketSale==null ? ". Открыть карточку" : ". Добавить в чек"));
            tap(copy,open);
            if (marketSale!=null && count==0) {
                add.setVisibility(View.GONE);
                String id=product.optString("id");
                tile.addView(button("Спросили +1",false,() -> ask(id,"")),size(FULL,FIT));
                if (id.equals(lastProduct)) tile.addView(link("Отменить +1",() -> ask(id,lastAsk)));
            }
            return tile;
        }
    }

    private void ask(String product,String undo) {
        String market=event.optString("id");
        try {
            JSONObject action=BoothPlan.event(product,undo);
            if (a.editMarket(market,(data,m) -> BoothPlan.apply(m,action))) {
                lastAsk=undo.isEmpty() ? action.optString("request") : "";
                lastProduct=undo.isEmpty() ? product : "";
                event=SaleBook.find(a.items("markets"),market);
                toast("Спросили · "+BoothPlan.requests(event,product));
                a.market.go("sell");
            }
        } catch (Exception ex) {toast("Не удалось записать запрос");}
    }

    private void reservation(LinearLayout list,String icon,String name,String detail,boolean archived,Runnable open) {
        if (archived) entry(list,"box",MUTED,name,detail+" · В архиве",() -> a.showPage("archive"));
        else entry(list,icon,"store".equals(icon) ? OK : BLUE,name,detail,open);
    }

    View detail(String id) {
        JSONObject p = SaleBook.find(a.items("products"),id);
        if (p == null) return create();
        LinearLayout body = column();
        LinearLayout content = page();
        content.addView(heading("Товар",a::returnFromProduct,
                circle("edit","Изменить товар",false,() -> a.productDialog(p,() -> a.showPage("product")))));
        gap(content,12);
        int height = Math.min(300,Math.max(165,a.getResources().getConfiguration().screenHeightDp/3));
        content.addView(a.photo(p,360),size(FULL,height));
        gap(content,14);
        content.addView(title(p.optString("name")));
        String publicName = p.optString("shelfName");
        if (!publicName.isEmpty() && !publicName.equals(p.optString("name")))
            content.addView(text(publicName,15,MUTED,false));
        gap(content,5);
        LinearLayout price = row();
        price.addView(text(a.money(p.optDouble("price",0)),23,INK,true),weight());
        price.addView(button("Создать копию",false,() -> a.copyProduct(p)));
        content.addView(price);
        gap(content,12);
        LinearLayout tags=group();
        pad(tags,12,8);
        LinearLayout manage=row();
        manage.addView(text("Теги",16,INK,true),weight());
        manage.addView(link(a.tags().selection(p).isEmpty() ? "＋ Добавить теги" : "Изменить",
                () -> a.editProductTags(p)));
        tags.addView(manage);
        a.showProductTags(tags,p);
        tap(tags,() -> a.editProductTags(p));
        content.addView(tags);
        gap(content,15);
        LinearLayout info = group();
        LinearLayout counter = row();
        pad(counter,12,8);
        counter.addView(text("На складе",16,INK,true),weight());
        Button minus = link("−",null), plus = link("+",null);
        minus.setTextSize(24); plus.setTextSize(24);
        minus.setContentDescription("Уменьшить остаток");
        plus.setContentDescription("Увеличить остаток");
        TextView amount = text("",17,INK,true);
        amount.setGravity(Gravity.CENTER);
        counter.addView(minus,size(44,48));
        counter.addView(amount);
        counter.addView(plus,size(44,48));
        info.addView(counter);
        TextView status = text("",15,MUTED,true);
        pad(status,14,9);
        info.addView(status);
        Button sell = button("Оформить продажу",true,() -> a.sales().start(p));
        Runnable refresh = () -> {
            int n = p.optInt("stock");
            amount.setText(n+" шт.");
            minus.setEnabled(a.free(p)>0);
            plus.setEnabled(n<Integer.MAX_VALUE);
            String state = p.optString("status","В наличии");
            if (n==0 && "В наличии".equals(state)) state = "Закончилось";
            int free=a.free(p);
            status.setText(free<n ? "Свободно "+free+" · в резерве "+(n-free) : a.low(p) && n>0 ? "Заканчивается · "+state : state);
            status.setTextColor(a.low(p) ? ORANGE : OK);
            sell.setEnabled(free>0 && SaleBook.available(p));
            sell.setAlpha(sell.isEnabled() ? 1 : .45f);
        };
        RepeatPress.bind(minus,() -> {if (a.changeStock(p,-1)) refresh.run();});
        RepeatPress.bind(plus,() -> {if (a.changeStock(p,1)) refresh.run();});
        refresh.run();
        metric(info,"Себестоимость",a.money(p.optDouble("cost",0)),INK);
        content.addView(info);
        gap(content,12);
        LinearLayout actions = group();
        JSONArray events=a.items("markets");
        for (int i=0;i<events.length();i++) {
            JSONObject m=events.optJSONObject(i);
            if (!MarketStock.held(m)) continue;
            int held=MarketStock.remaining(SaleBook.find(MarketStock.goods(m),id));
            if (held>0) reservation(actions,"markets",m.optString("name"),"В резерве "+held+" шт.",
                    Archive.hidden(m),() -> a.market.enter(m));
        }
        JSONArray supplies=a.items("supplies"), shelves=a.items("shelves");
        for (int i=0;i<supplies.length();i++) {
            JSONObject shipment=supplies.optJSONObject(i);
            int held=ShelfStock.held(shipment,id);
            if (held==0) continue;
            JSONObject sh=SaleBook.find(shelves,shipment.optString("shelfId"));
            if (sh!=null) reservation(actions,"box",sh.optString("name")+" · № "+shipment.optInt("number"),
                    "В резерве "+held+" шт.",Archive.hidden(sh) || Archive.hidden(shipment),() -> a.supply.open(sh,shipment));
        }
        for (int i=0;i<shelves.length();i++) {
            JSONObject sh=shelves.optJSONObject(i);
            int n=ShelfStock.onShelf(sh,id);
            if (n>0) reservation(actions,"store",sh.optString("name"),"На полке "+n+" шт.",
                    Archive.hidden(sh),() -> a.shelf(sh));
        }
        entry(actions,"history",BLUE,"История продаж",null,() -> a.sales().history(p));
        content.addView(actions);
        content.addView(a.archive.remove("products",p,a::returnFromProduct),size(FULL,FIT));
        body.addView(scroll(content),new LinearLayout.LayoutParams(FULL,0,1));
        LinearLayout footer = column();
        pad(footer,16,10);
        footer.addView(sell,size(FULL,FIT));
        body.addView(footer);
        return body;
    }
}
