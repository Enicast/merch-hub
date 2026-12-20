package ru.merchhub.prototype;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Native shelves, payments and packing flow. No stock is deducted by a supply. */
public final class ShelvesScreen {
    private static final int INK = StoreUi.INK, GREEN = StoreUi.BLUE, PAPER = StoreUi.CARD;
    private static final int BORDER = StoreUi.LINE, MUTED = StoreUi.MUTED;
    private static final int TERRACOTTA = StoreUi.BLUE, SAGE = StoreUi.TINT;
    private static final String[] KEYS = {"shelfName", "name", "quantity", "price", "cost"};
    private static final String[] LABELS = {"Название для полки", "Внутреннее название", "Количество", "Цена продажи", "Себестоимость"};
    private ShelvesScreen() {}

    static double unpaid(JSONObject shelf) {
        double total = 0;
        JSONArray payments = shelf.optJSONArray("payments");
        if (payments == null) return 0;
        for (int i=0;i<payments.length();i++) {
            JSONObject p = payments.optJSONObject(i);
            if (p!=null && !p.optBoolean("paid")) total += p.optDouble("amount",0);
        }
        return total;
    }

    private static String paymentLabel(MainActivity a,JSONObject shelf) {
        JSONArray payments = shelf.optJSONArray("payments");
        if (payments==null || payments.length()==0) return "Нет счетов";
        String deadline = "";
        for (int i=0;i<payments.length();i++) {
            JSONObject p = payments.optJSONObject(i);
            if (p==null || p.optBoolean("paid")) continue;
            String date = p.optString("date");
            if (deadline.isEmpty() || (!date.isEmpty() && date.compareTo(deadline)<0)) deadline=date;
        }
        double debt = unpaid(shelf);
        return debt>0 ? a.money(debt)+(deadline.isEmpty()?"":" · до "+a.day(deadline)) : "Оплачено";
    }

    static void choose(MainActivity a) {
        JSONArray shelves = a.items("shelves");
        if (shelves.length()==0) { shelfForm(a,null); return; }
        String[] names = new String[shelves.length()];
        for (int i=0;i<names.length;i++) {
            JSONObject sh = shelves.optJSONObject(i);
            names[i] = sh==null ? "—" : sh.optString("name")+" · "+sh.optString("city");
        }
        new AlertDialog.Builder(a).setTitle("Поставка на полку").setItems(names,(d,i) -> {
            JSONObject sh = shelves.optJSONObject(i);
            if (sh!=null) supplyForm(a,sh);
        }).setNegativeButton("Отмена",null).show();
    }

    public static View create(MainActivity a) {
        TodayScreen ui = new TodayScreen(a);
        LinearLayout root = ui.page();
        root.addView(ui.storeHeader("shelves"));
        ui.gap(root,10);
        root.addView(ui.heading("Полки",null,ui.circle("plus","Добавить полку",true,() -> shelfForm(a,null))));
        ui.gap(root,12);
        JSONArray shelves = a.items("shelves");
        LinearLayout filters = ui.row(), rows = ui.group();
        double total = 0;
        int overdue = 0;
        for (int i=0;i<shelves.length();i++) {
            JSONObject sh = shelves.optJSONObject(i);
            if (sh==null) continue;
            double n = unpaid(sh);
            total += n;
            if (n>0) overdue++;
        }
        String payLabel = "К оплате "+overdue;
        class ListView implements Runnable {
            boolean onlyDue;
            String query="";
            @Override public void run() {
                rows.removeAllViews();
                filters.removeAllViews();
                filters.addView(ui.chip("Все "+shelves.length(),!onlyDue,() -> {onlyDue=false;run();}));
                ui.gap(filters,6);
                filters.addView(ui.chip(payLabel,onlyDue,() -> {onlyDue=true;run();}));
                ui.gap(filters,6);
                filters.addView(ui.link("Поставка",() -> choose(a)),ui.weight());
                for (int i=0;i<shelves.length();i++) {
                    JSONObject sh = shelves.optJSONObject(i);
                    if (sh==null || onlyDue && unpaid(sh)==0) continue;
                    String name = sh.optString("name"), city = sh.optString("city");
                    if (!(name+" "+city).toLowerCase(Locale.ROOT).contains(query)) continue;
                    if (rows.getChildCount()>0) ui.divider(rows,90);
                    LinearLayout row = ui.row();
                    ui.pad(row,12,13);
                    row.addView(shelfPhoto(a,sh,66),ui.size(66,66));
                    ui.gap(row,12);
                    LinearLayout info = ui.column();
                    info.addView(ui.text(name,17,INK,true));
                    if (!city.isEmpty()) info.addView(ui.text(city,14,MUTED,false));
                    ui.gap(info,4);
                    info.addView(ui.text(paymentLabel(a,sh),14,unpaid(sh)>0 ? StoreUi.ORANGE : StoreUi.OK,true));
                    row.addView(info,ui.weight());
                    row.addView(ui.glyph("right",MUTED),ui.size(18,18));
                    ui.tap(row,() -> a.shelf(sh));
                    rows.addView(row);
                }
                if (rows.getChildCount()==0) {
                    if (shelves.length()==0) ui.entry(rows,"store",GREEN,"Добавить полку","Список пока пуст",() -> shelfForm(a,null));
                    else ui.entry(rows,"search",MUTED,onlyDue && query.isEmpty() ? "Нет долгов" : "Полок не найдено","",null);
                }
            }
        }
        ListView list = new ListView();
        ui.search(root,"Название или город","",value -> {list.query=value.trim().toLowerCase(Locale.ROOT);list.run();});
        ui.gap(root,10);
        root.addView(filters);
        ui.gap(root,14);
        LinearLayout sum = ui.group();
        ui.metric(sum,"Всего к оплате",a.money(total),total>0 ? StoreUi.ORANGE : INK);
        ui.tap(sum,() -> {list.onlyDue=true;list.run();});
        root.addView(sum);
        ui.gap(root,12);
        root.addView(rows);
        list.run();
        return ui.scroll(root);
    }

    private static void shelfForm(MainActivity a, JSONObject existing) {
        JSONObject shelf = existing == null ? new JSONObject() : existing;
        LinearLayout form = column(a);
        EditText name = field(a, form, "Название", shelf.optString("name"), false);
        EditText city = field(a, form, "Город", shelf.optString("city"), false);
        EditText contact = field(a, form, "Контакт", shelf.optString("contact"), false);
        EditText commission = field(a, form, "Комиссия, %", shelf.optString("commission", "0"), true);
        form.addView(subheading(a, "Шаблон CSV"));
        form.addView(text(a, "Назовите колонки и выберите источник данных.", 14));
        JSONArray cols = shelf.optJSONArray("columns");
        if (cols == null) {
            cols = new JSONArray();
            String[] raw = shelf.optString("columns", "Название,Количество,Цена").split(",", -1);
            for (String col : raw) cols.put(col);
        }
        JSONArray mapping = shelf.optJSONArray("mapping");
        if (mapping == null) mapping = new JSONArray().put("shelfName").put("quantity").put("price");
        EditText[] names = new EditText[3];
        Spinner[] sources = new Spinner[3];
        for (int i = 0; i < 3; i++) {
            names[i] = field(a, form, "Колонка " + (i + 1), cols.optString(i, ""), false);
            sources[i] = new Spinner(a);
            sources[i].setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, LABELS));
            sources[i].setSelection(indexOf(KEYS, mapping.optString(i, KEYS[0])));
            form.addView(sources[i]);
        }
        AlertDialog dialog = new AlertDialog.Builder(a).setTitle(existing == null ? "Новая полка" : "Настройки полки")
                .setView(scrolled(a, form)).setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null).create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = value(name);
            if (title.isEmpty()) { name.setError("Укажите название"); return; }
            double percent;
            try { percent = Double.parseDouble(value(commission).replace(',', '.')); }
            catch (Exception e) { commission.setError("Укажите число от 0 до 100"); return; }
            if (!Double.isFinite(percent) || percent < 0 || percent > 100) { commission.setError("От 0 до 100"); return; }
            for (EditText column : names) if (value(column).isEmpty()) { column.setError("Укажите название"); return; }
            try {
                shelf.put("id", shelf.optString("id", UUID.randomUUID().toString()));
                shelf.put("name", title); shelf.put("city", value(city)); shelf.put("contact", value(contact)); shelf.put("commission", percent);
                JSONArray headings = new JSONArray(), maps = new JSONArray();
                for (int i = 0; i < 3; i++) { headings.put(value(names[i])); maps.put(KEYS[sources[i].getSelectedItemPosition()]); }
                shelf.put("columns", headings); shelf.put("mapping", maps);
                if (!shelf.has("payments")) shelf.put("payments", new JSONArray());
                if (!shelf.has("usual")) shelf.put("usual", new JSONArray());
                if (existing == null) a.items("shelves").put(shelf);
                a.persist(); dialog.dismiss(); a.shelf(shelf);
            } catch (JSONException e) { toast(a, "Не удалось сохранить полку"); }
        }));
        dialog.show();
    }

    static View detail(MainActivity a, String id) {
        JSONObject sh = SaleBook.find(a.items("shelves"),id);
        if (sh==null) return create(a);
        StoreUi ui = new StoreUi(a);
        LinearLayout root = ui.column(), page = ui.page();
        page.addView(ui.heading("Полка",() -> a.showPage("shelves"),
                ui.circle("edit","Редактировать полку",false,() -> shelfForm(a,sh))));
        ui.gap(page,16);
        LinearLayout head = ui.row();
        head.addView(shelfPhoto(a,sh,82),ui.size(82,82));
        ui.gap(head,12);
        LinearLayout caption = ui.column();
        caption.addView(ui.text(sh.optString("name"),24,INK,true));
        ui.gap(caption,5);
        caption.addView(ui.text(sh.optString("city")+" · комиссия "+sh.optString("commission","0")+"%",14,MUTED,false));
        head.addView(caption,ui.weight());
        page.addView(head);
        ui.gap(page,16);
        LinearLayout summary = ui.group();
        ui.entry(summary,"pay",StoreUi.ORANGE,paymentLabel(a,sh),unpaid(sh)>0 ? "К оплате" : "Оплаты",null);
        summary.addView(ui.link("+ Записать оплату",() -> paymentForm(a,sh)),ui.size(-1,-2));
        page.addView(summary);
        ui.gap(page,16);
        LinearLayout options = ui.group();
        ui.entry(options,"store",GREEN,"Контакт",sh.optString("contact").isEmpty() ?
                "Добавить контакт" : sh.optString("contact"),() -> shelfForm(a,sh));
        JSONArray cols = getColumns(sh);
        ui.entry(options,"products",StoreUi.OK,"Шаблон таблицы CSV",
                cols.optString(0)+" · "+cols.optString(1)+" · "+cols.optString(2),() -> shelfForm(a,sh));
        page.addView(options);
        ui.section(page,"История оплат","",null);
        LinearLayout list = ui.group();
        JSONArray payments = sh.optJSONArray("payments");
        if (payments!=null) for (int i=payments.length()-1;i>=0;i--) {
            JSONObject p = payments.optJSONObject(i);
            if (p==null) continue;
            boolean paid = p.optBoolean("paid");
            ui.entry(list,"pay",paid ? StoreUi.OK : StoreUi.ORANGE,a.money(p.optDouble("amount",0)),
                    a.day(p.optString("date"))+" · "+(paid ? "Оплачено" : "Отметить оплату"),
                    paid ? null : () -> new AlertDialog.Builder(a)
                            .setTitle("Отметить оплату "+a.money(p.optDouble("amount",0))+"?")
                            .setMessage(sh.optString("name")+" · "+a.day(p.optString("date")))
                            .setNegativeButton("Отмена",null)
                            .setPositiveButton("Оплачено",(d,b) -> {
                                try {
                                    p.put("paid",true);
                                    JSONObject due = sh.optJSONObject("paymentDue");
                                    if (due!=null && due.optString("id").equals(p.optString("id"))) sh.remove("paymentDue");
                                    a.persist();
                                    a.shelf(sh);
                                } catch (JSONException ex) {toast(a,"Не удалось обновить оплату");}
                            }).show());
        }
        if (list.getChildCount()==0) ui.entry(list,"history",MUTED,"Записей пока нет","",null);
        page.addView(list);
        root.addView(ui.scroll(page),new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout footer = ui.column();
        ui.pad(footer,16,10);
        footer.addView(ui.button("＋ Новая поставка",true,() -> supplyForm(a,sh)));
        root.addView(footer);
        return root;
    }

    private static void paymentForm(MainActivity a, JSONObject shelf) {
        LinearLayout body = column(a);
        EditText amount = field(a, body, "Сумма, ₽", "", true);
        EditText date = dateField(a, body, "Дата или срок", new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()));
        CheckBox paid = new CheckBox(a); paid.setText("Оплачено"); paid.setTextColor(INK); body.addView(paid);
        AlertDialog dialog = new AlertDialog.Builder(a).setTitle("Оплата: " + shelf.optString("name")).setView(scrolled(a, body))
                .setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null).create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            double sum;
            try { sum = Double.parseDouble(value(amount).replace(',', '.')); }
            catch (Exception e) { amount.setError("Укажите сумму"); return; }
            if (!Double.isFinite(sum) || sum < 0) { amount.setError("Сумма не может быть отрицательной"); return; }
            if (!value(date).matches("\\d{4}-\\d{2}-\\d{2}")) { date.setError("Формат: ГГГГ-ММ-ДД"); return; }
            try {
                JSONObject payment = new JSONObject().put("id", UUID.randomUUID().toString()).put("amount", sum).put("date", value(date)).put("paid", paid.isChecked());
                JSONArray payments = shelf.optJSONArray("payments"); if (payments == null) { payments = new JSONArray(); shelf.put("payments", payments); }
                payments.put(payment); if (!paid.isChecked()) shelf.put("paymentDue", payment);
                a.persist(); dialog.dismiss(); a.shelf(shelf);
            } catch (JSONException e) { toast(a, "Не удалось сохранить оплату"); }
        }));
        dialog.show();
    }

    private static void supplyForm(MainActivity a, JSONObject shelf) {
        JSONArray products = a.items("products");
        if (products.length() == 0) { toast(a, "Сначала добавьте товары в каталог"); return; }
        new CatalogScreen(a,null).supply(shelf,quantities -> {
            List<Line> lines = new ArrayList<>();
            JSONArray selected = new JSONArray();
            for (int i=0;i<products.length();i++) {
                JSONObject p = products.optJSONObject(i);
                if (p==null) continue;
                String id = p.optString("id");
                int qty = quantities.getOrDefault(id,0);
                if (qty<=0) continue;
                if (qty>p.optInt("stock")) { toast(a,"Количество превышает остаток");return; }
                lines.add(new Line(p,qty));
                selected.put(id);
            }
            if (lines.isEmpty()) { toast(a,"Выберите хотя бы один товар");return; }
            try { shelf.put("usual",selected); a.persist(); }
            catch (JSONException ex) { toast(a,"Не удалось сохранить выбор");return; }
            supplyPreview(a,shelf,lines);
        });
    }

    private static void supplyPreview(MainActivity a, JSONObject shelf, List<Line> lines) {
        LinearLayout body = column(a); long total = 0;
        double amount = 0;
        for (Line line : lines) {
            total += line.quantity;
            amount += line.quantity*line.product.optDouble("price",0);
        }
        LinearLayout summary = card(a); summary.setBackground(shape(a, SAGE, SAGE, 14));
        summary.addView(subheading(a, "По ценам каталога · "+a.money(amount)));
        summary.addView(muted(a, shelf.optString("name") + " · " + lines.size() + " поз. · " + total + " шт.", 14));
        body.addView(summary); body.addView(subheading(a, "Состав поставки"));
        LinearLayout selectedCard = card(a);
        for (Line line : lines) {
            LinearLayout item = row(a); item.setPadding(0, dp(a, 6), 0, dp(a, 6));
            item.addView(a.photoView(line.product.optString("photoFile", ""), 44), new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)));
            TextView title = text(a, line.product.optString("shelfName", line.product.optString("name")), 14); title.setTypeface(null, Typeface.BOLD);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1); lp.leftMargin = dp(a, 10); item.addView(title, lp);
            double price = line.product.optDouble("price",0);
            TextView number = text(a,line.quantity+" × "+a.money(price)+"\n"+a.money(line.quantity*price),14);
            number.setGravity(Gravity.END);
            item.addView(number);
            selectedCard.addView(item);
        }
        body.addView(selectedCard);
        JSONArray cols = getColumns(shelf);
        LinearLayout template = card(a); template.addView(subheading(a, "Шаблон полки")); template.addView(muted(a, cols.optString(0) + ", " + cols.optString(1) + ", " + cols.optString(2), 13)); body.addView(template);
        body.addView(button(a, "Экспорт CSV (для Excel)", false, () -> a.exportCsv("Поставка - " + shelf.optString("name", "полка") + ".csv", csv(shelf, lines))));
        body.addView(button(a, "Чек-лист упаковки", false, () -> checklist(a, lines)));
        body.addView(muted(a, "Подготовка поставки не списывает товары со склада.", 13));
        new AlertDialog.Builder(a).setTitle("Проверка поставки").setView(scrolled(a, body)).setPositiveButton("Закрыть", null).show();
    }

    private static void checklist(MainActivity a, List<Line> lines) {
        LinearLayout body = column(a);
        for (Line line : lines) { CheckBox check = new CheckBox(a); check.setText(line.product.optString("shelfName", line.product.optString("name")) + " — " + line.quantity + " шт."); check.setTextColor(INK); body.addView(check); }
        body.addView(text(a, "Отметки действуют, пока открыт список.", 14));
        new AlertDialog.Builder(a).setTitle("Чек-лист упаковки").setView(scrolled(a, body)).setPositiveButton("Готово", null).show();
    }

    private static String csv(JSONObject shelf, List<Line> lines) {
        JSONArray cols = getColumns(shelf), mapping = shelf.optJSONArray("mapping");
        if (mapping == null) mapping = new JSONArray().put("shelfName").put("quantity").put("price");
        StringBuilder out = new StringBuilder("\uFEFF");
        for (int i = 0; i < 3; i++) { if (i > 0) out.append(';'); out.append(quote(cols.optString(i))); } out.append("\r\n");
        for (Line line : lines) {
            for (int i = 0; i < 3; i++) { if (i > 0) out.append(';'); String key = mapping.optString(i); String s = key.equals("quantity") ? Integer.toString(line.quantity) : line.product.optString(key, ""); out.append(quote(s)); }
            out.append("\r\n");
        }
        return out.toString();
    }
    private static String quote(String s) { if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s; return "\"" + s.replace("\"", "\"\"") + "\""; }
    private static JSONArray getColumns(JSONObject shelf) { JSONArray cols = shelf.optJSONArray("columns"); if (cols != null) return cols; cols = new JSONArray(); for (String s : shelf.optString("columns", "Название,Количество,Цена").split(",", -1)) cols.put(s); return cols; }
    private static final class Line { final JSONObject product; final int quantity; Line(JSONObject p, int q) { product = p; quantity = q; } }
    private static int indexOf(String[] values, String value) { for (int i = 0; i < values.length; i++) if (values[i].equals(value)) return i; return 0; }
    private static String value(EditText input) { return input.getText().toString().trim(); }
    private static void toast(MainActivity a, String message) { Toast.makeText(a, message, Toast.LENGTH_SHORT).show(); }
    private static int dp(MainActivity a, float n) { return (int)(n * a.getResources().getDisplayMetrics().density + .5f); }
    private static LinearLayout column(MainActivity a) { LinearLayout l = new LinearLayout(a); l.setOrientation(LinearLayout.VERTICAL); l.setPadding(dp(a, 16), dp(a, 12), dp(a, 16), dp(a, 12)); return l; }
    private static LinearLayout bareColumn(MainActivity a) { LinearLayout l = new LinearLayout(a); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private static LinearLayout row(MainActivity a) { LinearLayout l = new LinearLayout(a); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private static LinearLayout.LayoutParams weighted(MainActivity a, int weight, int left) { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(a, 48), weight); lp.leftMargin = dp(a, left); lp.topMargin = dp(a, 8); return lp; }
    private static GradientDrawable shape(MainActivity a, int color, int border, int radius) { GradientDrawable bg = new GradientDrawable(); bg.setColor(color); bg.setCornerRadius(dp(a, radius)); if (border != 0) bg.setStroke(dp(a, 1), border); return bg; }
    private static TextView muted(MainActivity a, String s, int sp) { TextView t = text(a, s, sp); t.setTextColor(MUTED); return t; }
    private static TextView chip(MainActivity a, String s, int background, int foreground) { TextView t = text(a, s, 12); t.setTextColor(foreground); t.setTypeface(null, Typeface.BOLD); t.setBackground(shape(a, background, 0, 8)); t.setPadding(dp(a, 8), dp(a, 4), dp(a, 8), dp(a, 4)); t.setLayoutParams(new LinearLayout.LayoutParams(-2, -2)); return t; }
    private static View shelfPhoto(MainActivity a, JSONObject shelf, int size) {
        JSONArray usual = shelf.optJSONArray("usual"), products = a.items("products");
        if (usual != null) for (int i = 0; i < usual.length(); i++) for (int j = 0; j < products.length(); j++) {
            JSONObject product = products.optJSONObject(j);
            if (product != null && usual.optString(i).equals(product.optString("id")) && !product.optString("photoFile", "").isEmpty())
                return a.photoView(product.optString("photoFile", ""), size);
        }
        return new Tile(a, "shelf", size);
    }
    /** Illustrative category icon, used until a user adds real merchandise photography. */
    private static final class Tile extends View {
        private final String kind; private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Tile(MainActivity a, String kind, int size) { super(a); this.kind = kind == null ? "" : kind.toLowerCase(Locale.ROOT); setLayoutParams(new LinearLayout.LayoutParams(dp(a, size), dp(a, size))); setBackground(shape(a, StoreUi.TINT, 0, 16)); setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c); c.save(); c.scale(getWidth()/48f, getHeight()/48f);
            p.setColor(kind.equals("shelf") ? TERRACOTTA : GREEN); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.2f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            if (kind.equals("shelf")) { c.drawRoundRect(9, 17, 39, 36, 3, 3, p); c.drawLine(13, 17, 16, 11, p); c.drawLine(35, 17, 32, 11, p); c.drawLine(16, 11, 32, 11, p); c.drawLine(9, 24, 39, 24, p); }
            else if (kind.contains("футбол") || kind.contains("шоп")) { android.graphics.Path path = new android.graphics.Path(); path.moveTo(15, 11); path.lineTo(9, 16); path.lineTo(13, 23); path.lineTo(16, 21); path.lineTo(16, 37); path.lineTo(32, 37); path.lineTo(32, 21); path.lineTo(35, 23); path.lineTo(39, 16); path.lineTo(33, 11); path.lineTo(28, 11); path.cubicTo(27, 16, 21, 16, 20, 11); path.close(); c.drawPath(path,p); }
            else if (kind.contains("открыт")) { c.drawRoundRect(9, 13, 39, 35, 3, 3, p); c.drawCircle(17, 19, 2, p); c.drawLine(12, 31, 21, 23, p); c.drawLine(21, 23, 26, 28, p); c.drawLine(26, 28, 31, 23, p); c.drawLine(31, 23, 36, 30, p); }
            else if (kind.contains("знач") || kind.contains("брел")) { c.drawCircle(24, 25, 11, p); c.drawCircle(24, 25, 4, p); if(kind.contains("брел"))c.drawCircle(24, 11, 3, p); }
            else { c.drawRoundRect(11, 11, 37, 37, 7, 7, p); c.drawLine(17, 21, 31, 21, p); c.drawLine(17, 27, 27, 27, p); }
            c.restore();
        }
    }
    private static TextView text(MainActivity a, String s, int sp) { TextView t = new TextView(a); t.setText(s); t.setTextColor(INK); t.setTextSize(sp); t.setPadding(0, dp(a, 5), 0, dp(a, 5)); return t; }
    private static TextView heading(MainActivity a, String s) { TextView t = text(a, s, 26); t.setTypeface(null, Typeface.BOLD); return t; }
    private static TextView subheading(MainActivity a, String s) { TextView t = text(a, s, 18); t.setTypeface(null, Typeface.BOLD); return t; }
    private static LinearLayout card(MainActivity a) { LinearLayout l = column(a); GradientDrawable bg = new GradientDrawable(); bg.setColor(PAPER); bg.setCornerRadius(dp(a, 16)); bg.setStroke(dp(a, 1), BORDER); l.setBackground(bg); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.setMargins(0, dp(a, 8), 0, dp(a, 4)); l.setLayoutParams(lp); return l; }
    private static Button button(MainActivity a, String label, boolean primary, Runnable click) { Button b = new Button(a); b.setText(label); b.setAllCaps(false); b.setTextColor(primary ? Color.WHITE : GREEN); GradientDrawable bg = new GradientDrawable(); bg.setColor(primary ? GREEN : PAPER); bg.setCornerRadius(dp(a, 12)); bg.setStroke(dp(a, 1), primary ? GREEN : BORDER); b.setBackground(bg); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(a, 48)); lp.setMargins(0, dp(a, 6), 0, 0); b.setLayoutParams(lp); b.setOnClickListener(v -> click.run()); return b; }
    private static EditText field(MainActivity a, LinearLayout parent, String label, String initial, boolean numeric) { TextView t = text(a, label, 14); parent.addView(t); EditText e = new EditText(a); e.setSingleLine(true); e.setText(initial); e.setTextColor(INK); e.setContentDescription(label); if (numeric) e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL); parent.addView(e); return e; }
    private static EditText dateField(MainActivity a, LinearLayout parent, String label, String initial) {
        EditText e = field(a, parent, label, initial, false);
        e.setFocusable(false);
        e.setOnClickListener(v -> {
            Calendar c = Calendar.getInstance();
            try { c.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(value(e))); } catch (Exception ignored) { }
            new DatePickerDialog(a, (picker, year, month, day) -> e.setText(String.format(Locale.ROOT, "%04d-%02d-%02d", year, month + 1, day)), c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
        });
        return e;
    }
    private static ScrollView scrolled(MainActivity a, View child) { ScrollView scroll = new ScrollView(a); scroll.setFillViewport(false); scroll.addView(child); return scroll; }
}
