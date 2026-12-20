package ru.merchhub.prototype;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Native shelves, payments and packing flow. No stock is deducted by a supply. */
public final class ShelvesScreen {
    private static final int INK = Color.rgb(59, 46, 37);
    private static final int GREEN = Color.rgb(47, 93, 75);
    private static final int PAPER = Color.rgb(255, 250, 243);
    private static final int BORDER = Color.rgb(225, 214, 202);
    private static final int MUTED = Color.rgb(112, 101, 91);
    private static final int TERRACOTTA = Color.rgb(185, 96, 59);
    private static final int SAGE = Color.rgb(231, 234, 218);
    private static final String[] KEYS = {"shelfName", "name", "quantity", "price", "cost"};
    private static final String[] LABELS = {"Название для полки", "Внутреннее название", "Количество", "Цена продажи", "Себестоимость"};
    private ShelvesScreen() {}

    public static View create(MainActivity a) {
        LinearLayout root = column(a);
        root.addView(heading(a, "Полки"));
        root.addView(muted(a, "Ваши мерч-полки на партнёрских площадках и текущие поставки.", 14));
        root.addView(button(a, "+ Добавить полку", true, () -> shelfForm(a, null)));
        JSONArray shelves = a.items("shelves");
        if (shelves.length() == 0) root.addView(text(a, "Пока нет полок. Добавьте первую.", 15));
        for (int i = 0; i < shelves.length(); i++) {
            JSONObject shelf = shelves.optJSONObject(i);
            if (shelf == null) continue;
            LinearLayout card = card(a);
            LinearLayout header = row(a);
            View shelfImage = shelfPhoto(a, shelf, 66);
            header.addView(shelfImage, new LinearLayout.LayoutParams(dp(a, 66), dp(a, 66)));
            LinearLayout details = bareColumn(a);
            LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(0, -2, 1);
            detailsParams.leftMargin = dp(a, 12);
            header.addView(details, detailsParams);
            details.addView(subheading(a, shelf.optString("name", "Полка")));
            details.addView(muted(a, shelf.optString("city", "") + " · комиссия " + shelf.optString("commission", "0") + "%", 13));
            JSONObject due = shelf.optJSONObject("paymentDue");
            if (due != null && !due.optBoolean("paid")) details.addView(chip(a, "К оплате: " + due.optString("amount", "0") + " ₽", SAGE, GREEN));
            header.setOnClickListener(v -> shelfDetail(a, shelf));
            header.setContentDescription("Открыть полку " + shelf.optString("name", ""));
            card.addView(header);
            LinearLayout actions = row(a);
            Button settings = button(a, "Оплаты и шаблон", false, () -> shelfDetail(a, shelf));
            Button supply = button(a, "+ Поставка", true, () -> supplyForm(a, shelf));
            settings.setTextSize(13); supply.setTextSize(13);
            actions.addView(settings, weighted(a, 1, 0));
            actions.addView(supply, weighted(a, 1, 8));
            card.addView(actions);
            root.addView(card);
        }
        return scrolled(a, root);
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
                a.persist(); dialog.dismiss(); a.showPage("shelves");
            } catch (JSONException e) { toast(a, "Не удалось сохранить полку"); }
        }));
        dialog.show();
    }

    private static void shelfDetail(MainActivity a, JSONObject shelf) {
        LinearLayout body = column(a);
        AlertDialog dialog = new AlertDialog.Builder(a).setTitle(shelf.optString("name")).create();
        body.addView(text(a, shelf.optString("city") + " · комиссия " + shelf.optString("commission", "0") + "%\nКонтакт: " + shelf.optString("contact", "—"), 15));
        body.addView(button(a, "Редактировать полку и шаблон", false, () -> { dialog.dismiss(); shelfForm(a, shelf); }));
        body.addView(button(a, "Новая поставка", true, () -> { dialog.dismiss(); supplyForm(a, shelf); }));
        body.addView(subheading(a, "История оплат"));
        JSONArray payments = shelf.optJSONArray("payments");
        if (payments == null || payments.length() == 0) body.addView(text(a, "Записей пока нет", 14));
        else for (int i = payments.length() - 1; i >= 0; i--) {
            JSONObject payment = payments.optJSONObject(i); if (payment == null) continue;
            LinearLayout row = card(a);
            row.addView(text(a, payment.optString("amount", "0") + " ₽ · " + payment.optString("date", "") + "\n" + (payment.optBoolean("paid") ? "Оплачено" : "Ожидает оплаты"), 15));
            if (!payment.optBoolean("paid")) row.addView(button(a, "Отметить оплаченной", false, () -> {
                try { payment.put("paid", true); JSONObject due = shelf.optJSONObject("paymentDue");
                    if (due != null && payment.optString("id").equals(due.optString("id"))) shelf.put("paymentDue", JSONObject.NULL);
                    a.persist(); dialog.dismiss(); a.showPage("shelves"); toast(a, "Отмечено оплаченной");
                } catch (JSONException e) { toast(a, "Не удалось обновить оплату"); }
            }));
            body.addView(row);
        }
        body.addView(button(a, "+ Записать оплату", true, () -> { dialog.dismiss(); paymentForm(a, shelf); }));
        dialog.setView(scrolled(a, body));
        dialog.setButton(AlertDialog.BUTTON_POSITIVE, "Закрыть", (d, which) -> d.dismiss());
        dialog.show();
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
                a.persist(); dialog.dismiss(); a.showPage("shelves");
            } catch (JSONException e) { toast(a, "Не удалось сохранить оплату"); }
        }));
        dialog.show();
    }

    private static void supplyForm(MainActivity a, JSONObject shelf) {
        JSONArray products = a.items("products");
        if (products.length() == 0) { toast(a, "Сначала добавьте товары в каталог"); return; }
        LinearLayout body = column(a);
        LinearLayout shelfCard = card(a);
        LinearLayout shelfHeader = row(a);
        shelfHeader.addView(new Tile(a, "shelf", 56));
        LinearLayout shelfInfo = bareColumn(a); LinearLayout.LayoutParams shelfInfoParams = new LinearLayout.LayoutParams(0, -2, 1); shelfInfoParams.leftMargin = dp(a, 12);
        shelfHeader.addView(shelfInfo, shelfInfoParams);
        shelfInfo.addView(muted(a, "Полка", 12));
        shelfInfo.addView(subheading(a, shelf.optString("name", "Полка")));
        shelfInfo.addView(muted(a, shelf.optString("city", ""), 13));
        shelfCard.addView(shelfHeader); body.addView(shelfCard);
        body.addView(subheading(a, "Товары для поставки"));
        body.addView(muted(a, "Часто поставляемые товары показаны первыми.", 13));
        JSONArray usual = shelf.optJSONArray("usual"); Set<String> usualIds = new HashSet<>();
        if (usual != null) for (int i = 0; i < usual.length(); i++) usualIds.add(usual.optString(i));
        List<JSONObject> ordered = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < products.length(); i++) {
            JSONObject p = products.optJSONObject(i); if (p != null && usualIds.contains(p.optString("id")) == (pass == 0)) ordered.add(p);
        }
        List<EditText> quantities = new ArrayList<>();
        LinearLayout productsCard = card(a);
        for (JSONObject p : ordered) {
            String name = p.optString("shelfName", p.optString("name"));
            LinearLayout item = bareColumn(a);
            item.setPadding(0, dp(a, 8), 0, dp(a, 8));
            LinearLayout itemHeader = row(a);
            itemHeader.addView(a.photoView(p.optString("photoFile", ""), p.optString("type", ""), 48), new LinearLayout.LayoutParams(dp(a, 48), dp(a, 48)));
            LinearLayout itemInfo = bareColumn(a); LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, -2, 1); ip.leftMargin = dp(a, 10); itemHeader.addView(itemInfo, ip);
            itemInfo.addView(subheading(a, name));
            itemInfo.addView(muted(a, "На складе: " + p.optInt("stock", 0) + " шт.", 13));
            item.addView(itemHeader);
            LinearLayout count = row(a);
            Button minus = counter(a, "−", "Уменьшить количество: " + name);
            Button plus = counter(a, "+", "Увеличить количество: " + name);
            EditText qty = new EditText(a); qty.setSingleLine(true); qty.setInputType(InputType.TYPE_CLASS_NUMBER); qty.setSelectAllOnFocus(true); qty.setText("0"); qty.setTextColor(INK); qty.setTextSize(15); qty.setGravity(Gravity.CENTER); qty.setPadding(0,0,0,0); qty.setBackgroundColor(Color.TRANSPARENT); qty.setContentDescription("К поставке: " + name);
            count.addView(minus, new LinearLayout.LayoutParams(dp(a, 48), dp(a, 48)));
            count.addView(qty, new LinearLayout.LayoutParams(dp(a, 34), dp(a, 48)));
            count.addView(plus, new LinearLayout.LayoutParams(dp(a, 48), dp(a, 48)));
            minus.setOnClickListener(v -> { int n = intValue(qty); qty.setText(Integer.toString(Math.max(0, n - 1))); });
            plus.setOnClickListener(v -> { int n = intValue(qty); if (n < p.optInt("stock", 0)) qty.setText(Integer.toString(n + 1)); else toast(a, "Больше складского остатка выбрать нельзя"); });
            LinearLayout countRow = row(a); countRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL); countRow.addView(count);
            item.addView(countRow); productsCard.addView(item); quantities.add(qty);
        }
        body.addView(productsCard);
        body.addView(muted(a, "Подготовка поставки не изменяет остаток на складе.", 13));
        AlertDialog dialog = new AlertDialog.Builder(a).setTitle("Новая поставка: " + shelf.optString("name"))
                .setView(scrolled(a, body)).setNegativeButton("Отмена", null).setPositiveButton("Проверить", null).create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<Line> lines = new ArrayList<>();
            for (int i = 0; i < ordered.size(); i++) {
                JSONObject p = ordered.get(i); EditText input = quantities.get(i); int qty;
                try { qty = Integer.parseInt(value(input)); } catch (Exception e) { input.setError("Укажите целое число"); return; }
                if (qty < 0 || qty > p.optInt("stock", 0)) { input.setError("Количество превышает остаток"); return; }
                if (qty > 0) lines.add(new Line(p, qty));
            }
            if (lines.isEmpty()) { toast(a, "Выберите хотя бы один товар"); return; }
            JSONArray selected = new JSONArray(); for (Line line : lines) selected.put(line.product.optString("id"));
            try { shelf.put("usual", selected); a.persist(); } catch (JSONException e) { toast(a, "Не удалось сохранить выбор"); return; }
            dialog.dismiss(); supplyPreview(a, shelf, lines);
        }));
        dialog.show();
    }

    private static void supplyPreview(MainActivity a, JSONObject shelf, List<Line> lines) {
        LinearLayout body = column(a); long total = 0;
        for (Line line : lines) total += line.quantity;
        LinearLayout summary = card(a); summary.setBackground(shape(a, SAGE, SAGE, 14));
        summary.addView(subheading(a, "Готово к поставке"));
        summary.addView(muted(a, shelf.optString("name") + " · " + lines.size() + " поз. · " + total + " шт.", 14));
        body.addView(summary); body.addView(subheading(a, "Состав поставки"));
        LinearLayout selectedCard = card(a);
        for (Line line : lines) {
            LinearLayout item = row(a); item.setPadding(0, dp(a, 6), 0, dp(a, 6));
            item.addView(a.photoView(line.product.optString("photoFile", ""), line.product.optString("type", ""), 44), new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)));
            TextView title = text(a, line.product.optString("shelfName", line.product.optString("name")), 14); title.setTypeface(null, Typeface.BOLD);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1); lp.leftMargin = dp(a, 10); item.addView(title, lp);
            TextView number = text(a, line.quantity + " шт.", 14); item.addView(number); selectedCard.addView(item);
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
    private static Button counter(MainActivity a, String caption, String description) { Button b = new Button(a); b.setText(caption); b.setTextSize(21); b.setAllCaps(false); b.setTextColor(INK); b.setPadding(0, 0, 0, 0); b.setMinWidth(0); b.setMinimumWidth(0); b.setContentDescription(description); b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x224c594b), shape(a, PAPER, BORDER, 9), null)); return b; }
    private static int intValue(EditText e) { try { return Integer.parseInt(value(e)); } catch (Exception ignored) { return 0; } }
    private static View shelfPhoto(MainActivity a, JSONObject shelf, int size) {
        JSONArray usual = shelf.optJSONArray("usual"), products = a.items("products");
        if (usual != null) for (int i = 0; i < usual.length(); i++) for (int j = 0; j < products.length(); j++) {
            JSONObject product = products.optJSONObject(j);
            if (product != null && usual.optString(i).equals(product.optString("id")) && !product.optString("photoFile", "").isEmpty())
                return a.photoView(product.optString("photoFile", ""), product.optString("type", ""), size);
        }
        return new Tile(a, "shelf", size);
    }
    /** Illustrative category icon, used until a user adds real merchandise photography. */
    private static final class Tile extends View {
        private final String kind; private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Tile(MainActivity a, String kind, int size) { super(a); this.kind = kind == null ? "" : kind.toLowerCase(Locale.ROOT); setLayoutParams(new LinearLayout.LayoutParams(dp(a, size), dp(a, size))); setBackground(shape(a, 0xfff0e5d7, 0, 12)); setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); }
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
