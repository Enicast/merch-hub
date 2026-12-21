package ru.merchhub.prototype;

import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.UUID;

/** All edits, including date and notice choices, remain local until Save. */
final class MarketEditor extends StoreUi {
    private static final int[] NOTICES={0,1,3,7,14,30};
    private final JSONObject original;
    private final boolean creating;
    private int days;
    private String date, deadline;
    private EditText name, city, cost;
    private Switch submitted, accepted, paid;
    private TextView marketDate, dueDate, reminder, hint;

    MarketEditor(MainActivity a,JSONObject old) {
        super(a);
        creating=old==null;
        original=creating ? new JSONObject() : old;
        days=original.optInt("reminder",7);
        date=original.optString("date","");
        deadline=original.optString("deadline","");
    }

    void show() {
        LinearLayout form=column();
        pad(form,16,2);
        LinearLayout place=group();
        name=field(place,"markets","Название",original.optString("name",""),"Название маркета",false);
        divider(place,56);
        city=field(place,"pin","Город",original.optString("city",""),"Указать",false);
        form.addView(place);

        LinearLayout dates=section(form,"Сроки");
        marketDate=choice(dates,"calendar","Дата маркета",() ->
                MarketCalendar.pick(a,"Дата маркета",date,false,iso -> {
                    date=iso;
                    renderDates();
                }));
        divider(dates,56);
        dueDate=choice(dates,"clock","Заявка до",() ->
                MarketCalendar.pick(a,"Дедлайн заявки",deadline,true,iso -> {
                    deadline=iso;
                    renderDates();
                }));
        divider(dates,56);
        reminder=choice(dates,"bell","Напомнить",this::chooseNotice);
        hint=text("",13,MUTED,false);
        hint.setPadding(dp(6),dp(9),dp(6),0);
        form.addView(hint);

        LinearLayout participation=section(form,"Участие");
        String table=original.isNull("tableCost") ? "" : original.optString("tableCost","");
        cost=field(participation,"pay","Стоимость стола",table,"—",true);
        cost.setEnabled(!original.has("finalReport"));
        submitted=status(participation,"Заявка подана","submitted");
        accepted=status(participation,"Заявка принята","accepted");
        paid=status(participation,"Стол оплачен","paid");
        submitted.setOnCheckedChangeListener((button,checked) -> renderDates());
        renderDates();
        MerchDialog dialog=new MerchDialog.Builder(a).setTitle(creating ? "Новый маркет" : "Изменить маркет")
                .setView(form).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        dialog.getButton(MerchDialog.BUTTON_POSITIVE).setOnClickListener(v -> save(dialog));
        dialog.show();
    }

    private LinearLayout section(LinearLayout form,String title) {
        TextView label=text(title,17,INK,true);
        label.setPadding(dp(5),dp(18),0,dp(9));
        form.addView(label);
        LinearLayout card=group();
        form.addView(card);
        return card;
    }

    private LinearLayout line(LinearLayout card,String icon,String title) {
        LinearLayout line=row();
        pad(line,14,4);
        line.setMinimumHeight(dp(52));
        LinearLayout tile=column();
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(a.shape(TINT,0,10));
        tile.addView(glyph(icon,BLUE),size(20,20));
        line.addView(tile,size(30,30));
        gap(line,12);
        TextView label=text(title,16,INK,false);
        label.setMaxWidth((Math.min(a.getResources().getDisplayMetrics().widthPixels,dp(580))-dp(116))/2);
        line.addView(label);
        gap(line,6);
        card.addView(line);
        return line;
    }

    private EditText field(LinearLayout card,String icon,String label,String initial,String hint,boolean currency) {
        LinearLayout line=line(card,icon,label);
        EditText edit=new EditText(a);
        edit.setSingleLine(true);
        edit.setTextSize(16);
        edit.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        edit.setBackground(null);
        edit.setMinimumHeight(dp(44));
        pad(edit,0,3);
        edit.setContentDescription(label);
        edit.setTextColor(INK);
        edit.setHintTextColor(MUTED);
        edit.setHint(hint);
        edit.setInputType(currency ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        edit.setText(initial);
        edit.setSelectAllOnFocus(currency);
        line.addView(edit,weight());
        if (currency) line.addView(text(" ₽",16,MUTED,false));
        line.setOnClickListener(v -> {
            if (edit.isEnabled() && edit.requestFocus())
                a.getSystemService(InputMethodManager.class).showSoftInput(edit,InputMethodManager.SHOW_IMPLICIT);
        });
        return edit;
    }

    private Switch status(LinearLayout card,String title,String key) {
        divider(card,16);
        Switch status=toggle(title,original.optBoolean(key));
        card.addView(status,size(FULL,FIT));
        return status;
    }

    private TextView choice(LinearLayout card,String icon,String label,Runnable open) {
        LinearLayout line=line(card,icon,label);
        TextView value=text("",16,BLUE,false);
        value.setGravity(Gravity.END);
        line.addView(value,weight());
        gap(line,5);
        line.addView(glyph("right",MUTED),size(15,15));
        tap(line,open);
        return value;
    }

    private void renderDates() {
        marketDate.setText(date.isEmpty() ? "Выбрать" : a.day(date));
        dueDate.setText(deadline.isEmpty() ? "Выбрать" : a.day(deadline));
        reminder.setText(notice(days));
        hint.setText(submitted.isChecked() ? "Заявка уже подана. Напоминание выключено."
                : deadline.isEmpty() ? "Укажите срок подачи заявки, чтобы включить напоминание."
                : "Напоминание появится при открытии приложения.");
    }

    static String notice(int days) {
        if (days==0) return "В день дедлайна";
        int units=days%10, last=days%100;
        String suffix=last>=11 && last<=14 ? "дней" : units==1 ? "день" : units>=2 && units<=4 ? "дня" : "дней";
        return "За "+days+" "+suffix;
    }

    private void chooseNotice() {
        String[] options=new String[NOTICES.length+1];
        int current=NOTICES.length;
        for (int i=0;i<NOTICES.length;i++) {
            options[i]=notice(NOTICES[i]);
            if (days==NOTICES[i]) current=i;
        }
        options[NOTICES.length]=current==NOTICES.length ? "Другой срок · "+days+" дн." : "Другой срок…";
        new MerchDialog.Builder(a).setTitle("Напомнить о заявке")
                .setSingleChoiceItems(options,current,(dialog,index) -> {
                    if (index==NOTICES.length) customNotice();
                    else {
                        days=NOTICES[index];
                        renderDates();
                    }
                }).show();
    }

    private void customNotice() {
        LinearLayout form=column();
        pad(form,18,0);
        EditText input=labeledField(form,"За сколько дней до дедлайна",String.valueOf(days),true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        MerchDialog dialog=new MerchDialog.Builder(a).setTitle("Свой срок")
                .setView(form).setPositiveButton("Готово",null).create();
        dialog.getButton(MerchDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                int n=Integer.parseInt(input.getText().toString());
                if (n<0 || n>3650) throw new NumberFormatException();
                days=n;
                renderDates();
                dialog.dismiss();
            } catch (NumberFormatException problem) {
                input.setError("Укажите от 0 до 3650 дней");
            }
        });
        dialog.show();
    }

    private void save(MerchDialog dialog) {
        String title=name.getText().toString().trim();
        if (title.isEmpty()) {
            name.requestFocus();
            name.setError("Введите название маркета");
            return;
        }
        if (days<0 || days>3650) {
            customNotice();
            return;
        }
        if (date.isEmpty()) {
            toast("Выберите дату маркета");
            ((android.view.View)marketDate.getParent()).performClick();
            return;
        }
        String raw=cost.getText().toString().trim().replace(',','.');
        double amount;
        try {
            amount=raw.isEmpty() ? 0 : Double.parseDouble(raw);
            if (!Double.isFinite(amount) || amount<0) throw new NumberFormatException();
        } catch (NumberFormatException problem) {
            cost.requestFocus();
            cost.setError("Проверьте стоимость стола");
            return;
        }
        if (a.editStore(data -> {
            JSONObject market;
            if (creating) {
                market=new JSONObject().put("id",UUID.randomUUID().toString()).put("salesDone",false);
                data.getJSONArray("markets").put(market);
            } else market=MarketStock.require(data,original.getString("id"));
            market.put("name",title).put("city",city.getText().toString().trim())
                    .put("date",date).put("deadline",deadline).put("reminder",days)
                    .put("submitted",submitted.isChecked()).put("accepted",accepted.isChecked())
                    .put("paid",paid.isChecked());
            if (!market.has("finalReport")) {
                if (raw.isEmpty()) market.remove("tableCost");
                else market.put("tableCost",amount);
            }
        })) {
            dialog.dismiss();
            a.showPage("markets");
        }
    }
}
