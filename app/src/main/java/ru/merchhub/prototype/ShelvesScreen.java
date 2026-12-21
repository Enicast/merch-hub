package ru.merchhub.prototype;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

final class ShelvesScreen extends StoreUi {
    private static final int PURPLE=0xff6349c5;
    private String query="";
    private int tab;
    String section="detail";

    ShelvesScreen(MainActivity a,Bundle state) {
        super(a);
        if (state!=null) {
            query=state.getString("shelfQuery","");
            tab=state.getInt("shelfTab");
            section=state.getString("shelfSection","detail");
        }
    }

    void save(Bundle state) {
        state.putString("shelfQuery",query);
        state.putInt("shelfTab",tab);
        state.putString("shelfSection",section);
    }

    void back() {
        if ("detail".equals(section)) a.showPage("shelves");
        else show("detail");
    }

    private void show(String name) {section=name;a.showPage("shelf");}

    static void choose(MainActivity a) {
        JSONArray shelves=a.visible("shelves");
        if (shelves.length()==0) {a.shelves.form(null);return;}
        String[] names=new String[shelves.length()];
        for (int i=0;i<names.length;i++) {
            JSONObject sh=shelves.optJSONObject(i);
            names[i]=sh.optString("name")+" · "+sh.optString("city");
        }
        new AlertDialog.Builder(a).setTitle("Поставка на полку").setItems(names,(d,i) ->
                a.supply.open(shelves.optJSONObject(i),null)).setNegativeButton("Отмена",null).show();
    }

    static View photo(MainActivity a,JSONObject sh,int side) {
        if (!sh.optString("photoFile").isEmpty()) return a.photo(sh,side);
        LinearLayout tile=a.column();
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(a.shape(TINT,0,16));
        int edge=a.dp(side*.55f);
        tile.addView(a.new AppIcon("store",BLUE),edge,edge);
        return tile;
    }

    private double unpaid(JSONObject sh) {
        double amount=0;
        JSONArray payments=Archive.visible(ShelfStock.array(sh,"payments"));
        for (int i=0;i<payments.length();i++) {
            JSONObject p=payments.optJSONObject(i);
            if (p!=null && !p.optBoolean("paid")) amount+=p.optDouble("amount",0);
        }
        return amount;
    }

    private String deadline(JSONObject due) {
        String date=due.optString("date");
        return (date.compareTo(a.dateAfter(0))<0 ? "Просрочено · " : "до ")+a.day(date);
    }

    private boolean matches(JSONObject sh) {
        String text=sh.optString("name")+" "+sh.optString("city");
        return text.toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT));
    }

    View create() {
        LinearLayout page=page(), rows=group(), tabs=row(), sum=group();
        page.addView(new TodayScreen(a).storeHeader("shelves"));
        gap(page,10);
        page.addView(heading("Полки",null,circle("plus","Добавить полку",true,() -> form(null))));
        gap(page,12);
        JSONArray shelves=a.visible("shelves");
        class Filter implements Runnable {
            public void run() {
                rows.removeAllViews();
                tabs.removeAllViews();
                sum.removeAllViews();
                int count=0,dueCount=0;
                double total=0;
                for (int i=0;i<shelves.length();i++) {
                    JSONObject sh=shelves.optJSONObject(i);
                    if (sh==null || !matches(sh)) continue;
                    count++;
                    JSONObject due=ShelfStock.firstDue(sh);
                    if (due!=null) {total+=unpaid(sh);dueCount++;}
                    if (tab==2 || tab==1 && due==null) continue;
                    if (rows.getChildCount()>0) divider(rows,94);
                    LinearLayout item=row(), label=column();
                    pad(item,10,9);
                    item.addView(photo(a,sh,74),size(74,74));
                    gap(item,12);
                    label.addView(text(sh.optString("name"),18,INK,true));
                    if (!sh.optString("city").isEmpty()) label.addView(text(sh.optString("city"),15,MUTED,false));
                    gap(label,4);
                    boolean empty=Archive.visible(ShelfStock.array(sh,"payments")).length()==0;
                    label.addView(text(due==null ? empty ? "Нет счетов" : "✓ Оплачено" :
                            a.money(unpaid(sh))+" · "+deadline(due),14,due==null ? empty ? MUTED : OK : ORANGE,true));
                    item.addView(label,weight());
                    item.addView(glyph("right",MUTED),size(18,18));
                    tap(item,() -> a.shelf(sh));
                    rows.addView(item);
                }
                String[] labels={"Все "+count,"К оплате "+dueCount,"Поставки"};
                for (int i=0;i<labels.length;i++) {
                    int choice=i;
                    Button b=chip(labels[i],false,() -> {tab=choice;run();});
                    b.setBackground(a.shape(tab==i ? CARD : 0x00000000,0,16));
                    b.setTextColor(tab==i ? INK : MUTED);
                    b.setSelected(tab==i);
                    pad(b,2,6);
                    tabs.addView(b,weight());
                }
                tap(sum,() -> {if (tab==2) choose(a);else {tab=1;run();}});
                if (tab==2) {
                    sum.addView(button("＋ Новая поставка",true,() -> choose(a)),size(FULL,FIT));
                    history(rows,null);
                } else {
                    LinearLayout line=row();
                    pad(line,14,13);
                    line.addView(glyph("pay",ORANGE),size(26,26));
                    gap(line,10);
                    line.addView(text("Всего к оплате",16,INK,true),weight());
                    line.addView(text(a.money(total),20,INK,true));
                    sum.addView(line);
                }
                if (rows.getChildCount()==0) {
                    if (shelves.length()==0) entry(rows,"store",BLUE,"Добавить полку","Список пока пуст",() -> form(null));
                    else entry(rows,"search",MUTED,tab==1 ? "Нет счетов к оплате" : "Полок не найдено","",null);
                }
            }
        }
        Filter filter=new Filter();
        search(page,"Название или город",query,value -> {query=value;filter.run();});
        gap(page,10);
        tabs.setBackground(a.shape(LINE,0,18));
        pad(tabs,3,3);
        page.addView(tabs);
        gap(page,14);
        page.addView(sum);
        gap(page,12);
        page.addView(rows);
        filter.run();
        return scroll(page);
    }

    private void history(LinearLayout list,JSONObject only) {
        JSONArray supplies=a.visible("supplies");
        for (int i=supplies.length()-1;i>=0;i--) {
            JSONObject s=supplies.optJSONObject(i);
            JSONObject sh=SaleBook.find(a.items("shelves"),s.optString("shelfId"));
            if (sh==null || Archive.hidden(sh) || (only==null ? !matches(sh) : !only.optString("id").equals(s.optString("shelfId")))) continue;
            boolean sent=ShelfStock.is(s,ShelfStock.SENT), reserved=ShelfStock.is(s,ShelfStock.RESERVED);
            String state=sent ? "Передано" : reserved ? "В сборке" : ShelfStock.is(s,ShelfStock.DRAFT) ? "Черновик" : "Отменено";
            String title=(only==null ? sh.optString("name") : "Поставка")+" № "+s.optInt("number");
            JSONArray lines=ShelfStock.lines(s);
            String count=(reserved ? ShelfStock.count(lines,true)+" из " : "")+ShelfStock.count(lines,false)+" шт.";
            long time=s.optLong("transferredAt",s.optLong("createdAt"));
            entry(list,"truck",sent ? OK : reserved ? BLUE : MUTED,title,
                    state+" · "+count+" · "+date(time),() -> a.supply.open(sh,s));
        }
        if (list.getChildCount()==0) entry(list,"truck",MUTED,"Поставок пока нет",null,null);
    }

    private String date(long time) {
        return new SimpleDateFormat("d MMM yyyy",new Locale("ru")).format(new Date(time));
    }

    View detail(String id) {
        JSONObject sh=SaleBook.find(a.items("shelves"),id);
        if (sh==null) return create();
        LinearLayout root=column(), page=page(), footer=column();
        root.addView(scroll(page),new LinearLayout.LayoutParams(FULL,0,1));
        pad(footer,16,10);
        root.addView(footer);
        if (!"detail".equals(section)) {
            page.addView(heading(sh.optString("name"),this::back,null));
            gap(page,14);
            LinearLayout panel=group();
            if ("payments".equals(section)) {
                page.addView(text("История оплат",25,INK,true));
                payments(panel,sh);
                footer.addView(button("＋ Добавить платёж",true,() -> paymentForm(sh)),size(FULL,FIT));
            } else if ("supplies".equals(section)) {
                page.addView(title("Поставки"));
                history(panel,sh);
                newSupply(footer,sh);
            } else {
                page.addView(text("stock".equals(section) ? "Остатки на полке" : "Продажи и возвраты",25,INK,true));
                stock(panel,sh);
                if ("moves".equals(section)) {
                    gap(page,12);
                    page.addView(panel);
                    section(page,"История операций",null,null);
                    panel=group();
                    movements(panel,sh);
                }
                newSupply(footer,sh);
            }
            gap(page,12);
            page.addView(panel);
            return root;
        }
        page.addView(heading("Полка",this::back,circle("edit","Изменить полку",false,() -> form(sh))));
        gap(page,14);
        LinearLayout header=row(), label=column();
        header.addView(photo(a,sh,96),size(96,96));
        gap(header,12);
        label.addView(text(sh.optString("name"),24,INK,true));
        gap(label,6);
        String city=sh.optString("city");
        label.addView(text((city.isEmpty() ? "" : city+" · ")+"Комиссия "+sh.optString("commission","0")+"%",15,MUTED,false));
        header.addView(label,weight());
        page.addView(header);
        gap(page,14);
        LinearLayout payment=group();
        pad(payment,12,10);
        JSONObject due=ShelfStock.firstDue(sh);
        LinearLayout amount=row(), copy=column();
        amount.addView(glyph("pay",ORANGE),size(34,34));
        gap(amount,12);
        copy.addView(text(due==null ? "Нет счетов к оплате" : a.money(unpaid(sh)),due==null ? 17 : 25,INK,true));
        if (due!=null) {
            double next=due.optDouble("amount",0);
            String when=next<unpaid(sh) ? "Ближайший счёт "+a.money(next)+" · " : "";
            copy.addView(text(when+deadline(due),14,MUTED,false));
        }
        amount.addView(copy,weight());
        payment.addView(amount);
        gap(payment,10);
        payment.addView(button(due==null ? "＋ Добавить платёж" : "✓ Отметить оплату",false,() -> {
            if (due==null) paymentForm(sh);else markPaid(sh,due);
        }),size(FULL,FIT));
        page.addView(payment);
        gap(page,12);
        LinearLayout goods=group(), options=group();
        option(goods,"box",BLUE,"Остатки на полке",ShelfStock.count(ShelfStock.array(sh,"balances"),false)+" шт.",() -> show("stock"));
        int active=0;
        JSONArray supplies=a.visible("supplies");
        for (int i=0;i<supplies.length();i++) {
            JSONObject s=supplies.optJSONObject(i);
            if (id.equals(s.optString("shelfId")) && (ShelfStock.is(s,ShelfStock.DRAFT) || ShelfStock.is(s,ShelfStock.RESERVED))) active++;
        }
        option(goods,"truck",OK,"Поставки",active==0 ? "История" : "В работе "+active,() -> show("supplies"));
        option(goods,"chart",PURPLE,"Продажи и возвраты","",() -> show("moves"));
        page.addView(goods);
        gap(page,12);
        option(options,"person",BLUE,"Контакт",sh.optString("contact").isEmpty() ? "Добавить" : sh.optString("contact"),() -> contact(sh));
        option(options,"receipt",PURPLE,"История оплат","",() -> show("payments"));
        option(options,"sheet",OK,"Шаблон таблицы","XLSX · CSV",() -> template(sh,() -> show("detail")));
        page.addView(options);
        page.addView(a.archive.remove("shelves",sh,() -> a.showPage("shelves")),size(FULL,FIT));
        newSupply(footer,sh);
        return root;
    }

    private void newSupply(LinearLayout footer,JSONObject sh) {
        footer.addView(button("＋ Новая поставка",true,() -> a.supply.open(sh,null)),size(FULL,FIT));
    }

    private void contact(JSONObject sh) {
        String person=sh.optString("contact"), phone=sh.optString("phone");
        if (person.isEmpty() && phone.isEmpty()) {form(sh);return;}
        AlertDialog.Builder d=new AlertDialog.Builder(a).setTitle("Контакт")
                .setMessage(person+"\n"+phone).setNegativeButton("Готово",null)
                .setNeutralButton("Изменить",(dialog,w) -> form(sh));
        if (!phone.isEmpty()) d.setPositiveButton("Набрать",(dialog,w) -> {
            try {a.startActivity(new Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",phone,null)));}
            catch (android.content.ActivityNotFoundException e) {toast("Звонилка недоступна");}
        });
        d.show();
    }

    private String value(EditText input) {return input.getText().toString().trim();}

    private void form(JSONObject original) {
        JSONObject sh=original==null ? new JSONObject() : original;
        String id=sh.optString("id",UUID.randomUUID().toString());
        LinearLayout form=page(), photo=column();
        String[] image={sh.optString("photoFile")};
        Runnable draw=() -> {
            photo.removeAllViews();
            if (!image[0].isEmpty()) photo.addView(a.photoView(image[0],110),size(110,110));
        };
        draw.run();
        form.addView(photo);
        form.addView(link("Выбрать фото полки",() -> a.choosePhoto(file -> {image[0]=file;draw.run();})));
        form.addView(text(ProductPhotos.HINT,13,MUTED,false));
        EditText name=labeledField(form,"Название",sh.optString("name"),false);
        EditText city=labeledField(form,"Город",sh.optString("city"),false);
        EditText contact=labeledField(form,"Контакт",sh.optString("contact"),false);
        EditText phone=labeledField(form,"Телефон",sh.optString("phone"),false);
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        EditText commission=labeledField(form,"Комиссия, %",sh.optString("commission","0"),true);
        AlertDialog d=new AlertDialog.Builder(a).setTitle(original==null ? "Новая полка" : "Изменить полку")
                .setView(scroll(form)).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        d.setOnShowListener(dialog -> d.getButton(-1).setOnClickListener(v -> {
            if (value(name).isEmpty()) {name.setError("Укажите название");return;}
            double percent;
            try {
                percent=Double.parseDouble(value(commission).replace(',','.'));
                if (!Double.isFinite(percent) || percent<0 || percent>100) throw new NumberFormatException();
            } catch (NumberFormatException e) {commission.setError("Укажите от 0 до 100");return;}
            if (a.editStore(data -> {
                JSONObject target;
                if (original==null) {
                    target=new JSONObject().put("id",id);
                    data.put("shelves",ShelfStock.array(data,"shelves").put(target));
                } else target=ShelfStock.require(data,id);
                target.put("name",value(name)).put("city",value(city)).put("contact",value(contact))
                        .put("phone",value(phone)).put("commission",percent).put("photoFile",image[0]);
            })) {
                d.dismiss();
                a.shelf(SaleBook.find(a.items("shelves"),id));
            }
        }));
        d.show();
    }

    void template(JSONObject sh,Runnable saved) {
        JSONObject schema;
        try {schema=SupplyTable.template(sh);}
        catch (JSONException e) {toast("Не удалось открыть шаблон");return;}
        LinearLayout form=page(), rows=column();
        form.addView(text("Название и порядок колонок одинаковы для Excel и CSV.",15,MUTED,false));
        form.addView(rows);
        ArrayList<EditText> names=new ArrayList<>();
        ArrayList<Spinner> fields=new ArrayList<>();
        class Column {
            void add(String title,String key) {
                LinearLayout item=column(), controls=row();
                EditText name=labeledField(item,"Заголовок",title,false);
                Spinner field=new Spinner(a);
                field.setContentDescription("Поле таблицы");
                field.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,SupplyTable.LABELS));
                field.setSelection(Math.max(0,SupplyTable.index(key)));
                names.add(name);
                fields.add(field);
                controls.addView(field,weight());
                Button remove=link("×",() -> {
                    if (names.size()==1) {toast("Оставьте хотя бы одну колонку");return;}
                    rows.removeView(item);
                    names.remove(name);
                    fields.remove(field);
                });
                remove.setContentDescription("Убрать колонку");
                controls.addView(remove,size(44,44));
                item.addView(controls);
                rows.addView(item);
            }
        }
        Column editor=new Column();
        JSONArray headings=schema.optJSONArray("columns"), mapping=schema.optJSONArray("mapping");
        for (int i=0;i<headings.length();i++) editor.add(headings.optString(i),mapping.optString(i));
        form.addView(link("＋ Добавить колонку",() -> editor.add("","shelfName")));
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Шаблон таблицы").setView(scroll(form))
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        d.setOnShowListener(dialog -> d.getButton(-1).setOnClickListener(v -> {
            JSONArray columns=new JSONArray(), keys=new JSONArray();
            for (int i=0;i<names.size();i++) {
                if (value(names.get(i)).isEmpty()) {names.get(i).setError("Укажите заголовок");return;}
                columns.put(value(names.get(i)));
                keys.put(SupplyTable.KEYS[fields.get(i).getSelectedItemPosition()]);
            }
            if (a.editStore(data -> ShelfStock.require(data,sh.getString("id"))
                    .put("columns",columns).put("mapping",keys))) {d.dismiss();saved.run();}
        }));
        d.show();
    }

    private void payments(LinearLayout list,JSONObject sh) {
        JSONArray payments=Archive.visible(ShelfStock.array(sh,"payments"));
        for (int i=payments.length()-1;i>=0;i--) {
            JSONObject p=payments.optJSONObject(i);
            boolean paid=p.optBoolean("paid");
            String description=paid ? "Оплачено · "+a.day(p.optString("paidDate",p.optString("date"))) :
                    deadline(p)+" · отметить оплату";
            entry(list,"pay",paid ? OK : ORANGE,a.money(p.optDouble("amount",0)),description,
                    paid ? null : () -> markPaid(sh,p));
            list.addView(a.archive.remove("payments",sh.optString("id"),p,() -> show("payments")),size(FULL,FIT));
        }
        if (payments.length()==0) entry(list,"history",MUTED,"Платежей пока нет",null,null);
    }

    private void markPaid(JSONObject sh,JSONObject charge) {
        new AlertDialog.Builder(a).setTitle("Отметить оплату "+a.money(charge.optDouble("amount",0))+"?")
                .setMessage(sh.optString("name")+" · "+a.day(charge.optString("date")))
                .setNegativeButton("Отмена",null).setPositiveButton("Оплачено",(d,w) -> {
                    if (a.editStore(data -> {
                        JSONObject shelf=ShelfStock.require(data,sh.getString("id"));
                        JSONObject p=SaleBook.find(shelf.getJSONArray("payments"),charge.getString("id"));
                        MarketStock.ensure(p!=null && !p.optBoolean("paid"),"Счёт уже изменён");
                        p.put("paid",true).put("paidDate",a.dateAfter(0));
                        shelf.put("paymentDue",ShelfStock.firstDue(shelf));
                    })) show(section);
                }).show();
    }

    private void paymentForm(JSONObject sh) {
        LinearLayout form=page();
        EditText amount=labeledField(form,"Сумма, ₽","",true);
        EditText date=labeledField(form,"Дата оплаты или крайний срок",a.dateAfter(0),false);
        date.setFocusable(false);
        Calendar c=Calendar.getInstance();
        tap(date,() -> new DatePickerDialog(a,(v,y,m,d) -> {
            c.set(y,m,d);
            date.setText(String.format(Locale.ROOT,"%04d-%02d-%02d",y,m+1,d));
        },c.get(Calendar.YEAR),c.get(Calendar.MONTH),c.get(Calendar.DAY_OF_MONTH)).show());
        CheckBox paid=new CheckBox(a);
        paid.setText("Уже оплачено");
        paid.setTextColor(INK);
        form.addView(paid);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Платёж за полку").setView(scroll(form))
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        dialog.setOnShowListener(d -> dialog.getButton(-1).setOnClickListener(v -> {
            long sum;
            try {
                sum=SaleBook.kopecks(value(amount));
                if (sum<=0) throw new IllegalArgumentException();
            } catch (IllegalArgumentException | ArithmeticException e) {amount.setError("Укажите сумму больше нуля");return;}
            if (a.editStore(data -> {
                JSONObject shelf=ShelfStock.require(data,sh.getString("id"));
                JSONObject p=new JSONObject().put("id",UUID.randomUUID().toString()).put("amount",sum/100d)
                        .put("date",value(date)).put("paid",paid.isChecked());
                shelf.put("payments",ShelfStock.array(shelf,"payments").put(p));
                shelf.put("paymentDue",ShelfStock.firstDue(shelf));
            })) {dialog.dismiss();show(section);}
        }));
        dialog.show();
    }

    private void stock(LinearLayout panel,JSONObject sh) {
        JSONArray items=ShelfStock.array(sh,"balances");
        for (int i=0;i<items.length();i++) {
            JSONObject balance=items.optJSONObject(i);
            int n=balance.optInt("quantity");
            if (n<=0) continue;
            JSONObject p=SaleBook.find(a.items("products"),balance.optString("id"));
            if (p==null) continue;
            if (panel.getChildCount()>0) divider(panel,12);
            LinearLayout row=row(), caption=column();
            pad(row,12,10);
            row.addView(a.photo(p,54),size(54,54));
            gap(row,10);
            caption.addView(text(p.optString("name"),16,INK,true));
            caption.addView(text("Продажа или возврат",13,BLUE,false));
            row.addView(caption,weight());
            row.addView(text(n+" шт.",16,INK,true));
            tap(row,() -> new AlertDialog.Builder(a).setTitle(p.optString("name"))
                    .setItems(new String[]{"Продано на полке","Вернуть на склад"},(d,j) -> move(sh,p,balance,j==1))
                    .setNegativeButton("Отмена",null).show());
            panel.addView(row);
        }
        if (panel.getChildCount()==0) entry(panel,"box",MUTED,"Полка пуста","Товары появятся после передачи",null);
    }

    private void move(JSONObject sh,JSONObject p,JSONObject balance,boolean returned) {
        LinearLayout form=page();
        int n=balance.optInt("quantity");
        form.addView(text(p.optString("name")+" · на полке "+n+" шт.",16,INK,true));
        EditText count=labeledField(form,"Количество","1",true);
        count.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText price=returned ? null : labeledField(form,"Цена за штуку, ₽",SupplyTable.decimal(balance.optLong("priceKop")),true);
        String operation=UUID.randomUUID().toString();
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(returned ? "Возврат на склад" : "Продажа на полке")
                .setView(scroll(form)).setNegativeButton("Отмена",null).setPositiveButton("Далее",null).create();
        dialog.setOnShowListener(d -> dialog.getButton(-1).setOnClickListener(v -> {
            int amount;
            try {
                amount=Integer.parseInt(value(count));
                if (amount<1 || amount>n) throw new NumberFormatException();
            } catch (NumberFormatException e) {count.setError("От 1 до "+n);return;}
            long unit;
            try {unit=returned ? 0 : SaleBook.kopecks(value(price));}
            catch (IllegalArgumentException | ArithmeticException e) {price.setError("Проверьте цену");return;}
            new AlertDialog.Builder(a).setTitle(returned ? "Вернуть на склад?" : "Записать продажу?")
                    .setMessage(p.optString("name")+" · "+amount+" шт.\nНа полке "+n+" → "+(n-amount)+
                            (returned ? "\nНа складе "+p.optInt("stock")+" → "+((long)p.optInt("stock")+amount) :
                                    "\nВыручка "+a.money(unit/100d*amount)))
                    .setNegativeButton("Назад",null).setPositiveButton("Подтвердить",(confirm,w) -> {
                        if (a.editStore(data -> ShelfStock.movement(data,sh.getString("id"),operation,
                                p.getString("id"),amount,returned,unit,System.currentTimeMillis()))) {
                            dialog.dismiss();show("moves");
                        }
                    }).show();
        }));
        dialog.show();
    }

    private void movements(LinearLayout list,JSONObject sh) {
        JSONArray moves=Archive.visible(ShelfStock.array(sh,"movements"));
        for (int i=moves.length()-1;i>=0;i--) {
            JSONObject m=moves.optJSONObject(i);
            boolean returned=m.optBoolean("returned");
            String result=returned ? "На склад" : "Продажа · "+a.money(m.optLong("amountKop")/100d);
            entry(list,returned ? "box" : "chart",returned ? BLUE : PURPLE,
                    m.optString("name")+" · "+m.optInt("quantity")+" шт.",date(m.optLong("time"))+
                            " · "+result+"\nОстаток "+m.optInt("before")+" → "+m.optInt("after"),null);
            list.addView(a.archive.remove("movements",sh.optString("id"),m,() -> show("moves")),size(FULL,FIT));
        }
        if (moves.length()==0) entry(list,"history",MUTED,"Операций пока нет",null,null);
    }
}
