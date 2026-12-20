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
    private JSONObject shelf;
    private boolean usualOnly;
    private final Set<String> usual = new LinkedHashSet<>();
    private final Map<String,Integer> quantities = new LinkedHashMap<>();
    private Button preview;

    void supply(JSONObject destination, java.util.function.Consumer<Map<String,Integer>> check) {
        shelf = destination;
        JSONArray list = shelf.optJSONArray("usual");
        if (list!=null) for (int i=0;i<list.length();i++) {
            String id = list.optString(i);
            if (SaleBook.find(a.items("products"),id)!=null) usual.add(id);
        }
        usualOnly = !usual.isEmpty();
        LinearLayout content = column();
        Dialog modal = sheet(content);
        preview = button("Проверить",true,() -> check.accept(quantities));
        updateTotal();
        content.addView(create(),new LinearLayout.LayoutParams(FULL,0,1));
        LinearLayout bar = row();
        pad(bar,14,9);
        bar.addView(link("Закрыть",modal::dismiss));
        gap(bar,10);
        bar.addView(preview,weight());
        content.addView(bar);
        modal.getWindow().setLayout(Math.min(a.getResources().getDisplayMetrics().widthPixels,dp(600)),
                (int)(a.getResources().getDisplayMetrics().heightPixels*.89f));
        modal.show();
    }

    private void updateTotal() {
        long count = 0;
        for (int n : quantities.values()) count += n;
        preview.setText("Проверить · "+count+" шт.");
        preview.setEnabled(count>0);
        preview.setAlpha(count>0?1f:.45f);
    }

    private View quantity(JSONObject p) {
        LinearLayout counter = row();
        counter.setBackground(a.shape(TINT,0,16));
        String id = p.optString("id");
        int stock = Math.max(0,p.optInt("stock"));
        Button minus = link("−",null), plus = link("+",null), value = link("",null);
        minus.setTextSize(22); plus.setTextSize(22); value.setTextSize(16);
        minus.setContentDescription("Уменьшить количество · "+p.optString("name"));
        plus.setContentDescription("Увеличить количество · "+p.optString("name"));
        value.setTextColor(INK);
        counter.addView(minus,size(44,46));
        counter.addView(value,weight());
        counter.addView(plus,size(44,46));
        java.util.function.IntConsumer set = n -> {
            if (n<0 || n>stock) return;
            if (n==0) quantities.remove(id);
            else quantities.put(id,n);
            value.setText(String.valueOf(n));
            value.setContentDescription(p.optString("name")+" · к поставке "+n+" шт.");
            minus.setEnabled(n>0);
            minus.setAlpha(n>0 ? 1f : .35f);
            plus.setEnabled(n<stock);
            plus.setAlpha(n<stock ? 1f : .35f);
            updateTotal();
        };
        tap(minus,() -> set.accept(quantities.getOrDefault(id,0)-1));
        tap(plus,() -> set.accept(quantities.getOrDefault(id,0)+1));
        tap(value,() -> {
            EditText input = new EditText(a);
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            input.setText(value.getText());
            input.selectAll();
            LinearLayout form = column();
            pad(form,22,12);
            form.addView(input);
            android.app.AlertDialog d = new android.app.AlertDialog.Builder(a)
                    .setTitle("К поставке · доступно "+stock).setView(form)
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
        page.setPadding(dp(16),dp(10),dp(16),0);
        LinearLayout chips = row();
        Products products = new Products();
        Runnable refresh = () -> {
            selected.retainAll(a.tags().ids());
            renderChips(chips,products);
            products.update();
        };
        if (shelf==null) page.addView(heading("Каталог",null,circle("plus","Добавить товар",true,
                () -> a.productDialog(null,refresh))));
        else {
            page.addView(text("Новая поставка",25,INK,true));
            page.addView(limit(text(shelf.optString("name"),14,MUTED,false),1));
        }
        gap(page,12);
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
        grid.setNumColumns(width < 330 || a.getResources().getConfiguration().fontScale > 1.4f
                ? 1 : Math.max(2,width/190));
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(14));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(android.R.color.transparent);
        grid.setAdapter(products);
        grid.setVerticalScrollBarEnabled(false);
        page.addView(grid,new LinearLayout.LayoutParams(FULL,0,1));
        LinearLayout empty = column();
        empty.setGravity(Gravity.CENTER);
        empty.addView(glyph("products",MUTED),size(40,40));
        gap(empty,12);
        boolean noProducts = a.items("products").length()==0;
        empty.addView(text(noProducts ? "Каталог пока пуст" : "Товаров не найдено",18,INK,true));
        gap(empty,8);
        empty.addView(button(noProducts ? "Добавить товар" : "Сбросить фильтры",false,() -> {
            if (shelf!=null) {
                reset(); usualOnly = false;
                search.setText("");
                refresh.run();
            }
            else if (a.items("products").length()==0) a.productDialog(null,() -> a.showPage("products"));
            else a.selectTab("products");
        }));
        page.addView(empty,new LinearLayout.LayoutParams(FULL,0,1));
        grid.setEmptyView(empty);
        if (shelf==null) {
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
        rail.addView(chip("Теги"+(selected.isEmpty() ? "  ⌄" : " · "+selected.size()),!selected.isEmpty(),
                () -> tagSheet(refresh)));
        if (shelf!=null && !usual.isEmpty()) {
            gap(rail,6);
            rail.addView(chip("Для полки",usualOnly,() -> {usualOnly=!usualOnly;refresh.run();}));
        }
        if (selected.isEmpty() || shelf!=null) {
            gap(rail,6);
            rail.addView(chip("Все",!lowOnly && !usualOnly && selected.isEmpty(),() -> {lowOnly=false;usualOnly=false;selected.clear();refresh.run();}));
        }
        if (shelf==null) {
            gap(rail,6);
            rail.addView(chip("Мало",lowOnly,() -> {lowOnly=!lowOnly;refresh.run();}));
        }
        for (String id : selected.isEmpty() ? a.tags().ids() : selected) {
            gap(rail,6);
            boolean on = selected.contains(id);
            rail.addView(chip(a.tags().name(id)+(on ? "  ×" : ""),on,() -> {
                if (!selected.add(id)) selected.remove(id);
                refresh.run();
            }));
        }
    }

    private boolean matches(JSONObject p,Set<String> ids,boolean all) {
        return p != null && (!usualOnly || usual.contains(p.optString("id")))
                && (!lowOnly || a.low(p)) && a.tags().matches(p,query,ids,all);
    }

    private void tagSheet(Runnable refresh) {
        LinearLayout content = column();
        pad(content,16,14);
        Dialog dialog = sheet(content);
        Set<String> draft = new LinkedHashSet<>(selected);
        boolean[] all = {requireAll};
        LinearLayout header = row();
        header.addView(title("Теги"),weight());
        Button reset = link("Сбросить",null);
        header.addView(reset);
        content.addView(header);
        gap(content,10);
        LinearLayout list = column();
        LinearLayout modes = row();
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
        gap(content,8);
        content.addView(scroll(list),new LinearLayout.LayoutParams(FULL,FIT,1));
        if (shelf==null) content.addView(link("Управление тегами",() -> {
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
            FrameLayout square = new FrameLayout(a) {
                @Override protected void onMeasure(int width, int height) {
                    int side = MeasureSpec.getSize(width);
                    super.onMeasure(width,MeasureSpec.makeMeasureSpec(side,MeasureSpec.EXACTLY));
                }
            };
            square.addView(a.photo(product,205),new FrameLayout.LayoutParams(FULL,FULL));
            String stock = product.optInt("stock")+" шт.";
            if (shelf!=null) stock = "Доступно "+product.optInt("stock");
            else if ("Снято".equals(product.optString("status"))) stock = "Снято";
            TextView badge = text(stock,13,a.low(product) ? ORANGE : INK,true);
            badge.setBackground(a.shape(0xf5ffffff,0,15));
            pad(badge,9,4);
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(FIT,FIT,Gravity.BOTTOM|Gravity.END);
            badgeParams.setMargins(0,0,dp(8),dp(8));
            square.addView(badge,badgeParams);
            tile.addView(square,size(FULL,FIT));
            gap(tile,6);
            String name = product.optString("name");
            TextView label = limit(text(name,16,INK,true),2);
            label.setMinLines(2);
            if (shelf!=null) {
                label.setText(product.optString("shelfName",name));
                tile.addView(label);
                tile.addView(quantity(product));
                return tile;
            }
            LinearLayout meta = row();
            LinearLayout copy = column();
            copy.addView(label);
            copy.addView(text(a.money(product.optDouble("price",0)),15,MUTED,false));
            meta.addView(copy,weight());
            LinearLayout add = circle("plus","Добавить в продажу · "+name,true,
                    () -> a.sales().start(product));
            boolean allowed = SaleBook.available(product);
            add.setEnabled(allowed);
            add.setAlpha(allowed ? 1f : .32f);
            meta.addView(add,size(44,44));
            tile.addView(meta);
            tap(square,() -> a.product(product));
            square.setContentDescription(name+", "+stock+". Открыть карточку");
            tap(copy,() -> a.product(product));
            return tile;
        }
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
        content.addView(text(a.money(p.optDouble("price",0)),23,INK,true));
        a.showProductTags(content,p);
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
            minus.setEnabled(n>0);
            plus.setEnabled(n<Integer.MAX_VALUE);
            String state = p.optString("status","В наличии");
            if (n==0 && "В наличии".equals(state)) state = "Закончилось";
            status.setText(a.low(p) && n>0 ? "Заканчивается · "+state : state);
            status.setTextColor(a.low(p) ? ORANGE : OK);
            sell.setEnabled(SaleBook.available(p));
            sell.setAlpha(sell.isEnabled() ? 1 : .45f);
        };
        tap(minus,() -> {if (a.changeStock(p,-1)) refresh.run();});
        tap(plus,() -> {if (a.changeStock(p,1)) refresh.run();});
        refresh.run();
        metric(info,"Себестоимость",a.money(p.optDouble("cost",0)),INK);
        metric(info,"Производство",p.optString("producer","—"),INK);
        content.addView(info);
        gap(content,12);
        LinearLayout actions = group();
        entry(actions,"history",BLUE,"История продаж",null,() -> a.sales().history(p));
        content.addView(actions);
        body.addView(scroll(content),new LinearLayout.LayoutParams(FULL,0,1));
        LinearLayout footer = column();
        pad(footer,16,10);
        footer.addView(sell,size(FULL,FIT));
        body.addView(footer);
        return body;
    }
}
