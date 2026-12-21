package ru.merchhub.prototype;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import com.google.zxing.common.BitMatrix;
import org.json.JSONObject;

/** Settings are local to the seller. A team takes a snapshot from its author at opening. */
final class TransferUi extends StoreUi {
    private final SharedPreferences prefs;
    private final String key;

    TransferUi(MainActivity a) {
        super(a);
        key="pay:"+a.getSharedPreferences("profile",0).getString("login","");
        prefs=a.getSharedPreferences("experimental-payments",0);
    }

    private Transfer saved() {
        try {return Transfer.read(new JSONObject(prefs.getString(key,"{}")));}
        catch (Exception ex) {return null;}
    }

    Transfer active() {return prefs.getBoolean(key+":enabled",false) ? saved() : null;}

    void settings(LinearLayout page) {
        section(page,"Экспериментальные функции",null,null);
        LinearLayout box=group();
        Transfer t=active();
        entry(box,"edit",BLUE,"Оплата по QR",t==null ? "Выкл. · Настроить перевод" :
                t.bank+"  ·  •••• "+t.phone.substring(7),this::configure);
        page.addView(box);
    }

    private EditText phoneField(LinearLayout form,Transfer saved) {
        String title="Телефон для переводов";
        caption(form,title);
        LinearLayout row=row();
        pad(row,14,0);
        row.setBackground(a.shape(CARD,LINE,15));
        TextView prefix=text("+7",17,INK,true);
        row.addView(prefix);
        gap(row,7);
        String mask="(9••) •••-••-••";
        EditText field=new EditText(a) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                int n=length();
                if (n==0 || n>=mask.length() || getLayout()==null) return;
                android.text.TextPaint paint=getPaint();
                int original=paint.getColor();
                paint.setColor(MUTED);
                canvas.drawText(mask,n,mask.length(),getCompoundPaddingLeft()+getLayout().getPrimaryHorizontal(n),
                        getBaseline(),paint);
                paint.setColor(original);
            }
        };
        field.setMinimumHeight(dp(50));
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.setBackground(null);
        pad(field,0,10);
        field.setSingleLine(true);
        field.setTextSize(17);
        field.setRawInputType(InputType.TYPE_CLASS_PHONE);
        field.setHint(mask);
        field.setContentDescription(title);
        field.setOnFocusChangeListener((v,focus) -> row.setBackground(a.shape(CARD,focus ? BLUE : LINE,15)));
        prefix.setOnClickListener(v -> {
            field.requestFocus();
            a.getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(field,0);
        });
        field.addTextChangedListener(new android.text.TextWatcher() {
            boolean formatting;
            String previous;
            int at,deleted,inserted,selection;
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {
                if (formatting) return;
                previous=s.toString();
                selection=field.getSelectionStart();
            }
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {
                if (formatting) return;
                at=start; deleted=before; inserted=count;
            }
            @Override public void afterTextChanged(android.text.Editable s) {
                if (formatting) return;
                MobileNumber result=MobileNumber.edit(previous,s.toString(),at,deleted,inserted,selection);
                formatting=true;
                try {
                    if (!result.text.contentEquals(s)) s.replace(0,s.length(),result.text);
                    field.setSelection(result.cursor);
                } finally {formatting=false;}
            }
        });
        row.addView(field,weight());
        form.addView(row);
        if (saved!=null) field.setText(saved.number());
        return field;
    }

    private void configure() {
        Transfer t=saved();
        LinearLayout form=page();
        Switch enabled=toggle("Оплата по QR",active()!=null);
        enabled.setBackground(a.shape(CARD,LINE,16));
        form.addView(enabled);
        gap(form,10);
        form.addView(text("Покупатель сканирует код камерой и выбирает свой банк. Вы сами проверяете поступление.",15,MUTED,false));
        EditText phone=phoneField(form,t);
        boolean other=t!=null && !Transfer.T.equals(t.bank) && !Transfer.SBER.equals(t.bank);
        String custom="Другой банк";
        Choice bank=choiceField(form,"Банк получения",new String[]{"Выберите банк",Transfer.SBER,Transfer.T,custom},
                t==null ? "" : other ? custom : t.bank);
        EditText label=inputBox();
        label.setSingleLine(true);
        label.setContentDescription("Название банка");
        label.setHint("Название банка");
        if (other) label.setText(t.bank);
        form.addView(label);
        label.setVisibility(other ? View.VISIBLE : View.GONE);
        bank.onChange=() -> label.setVisibility(bank.index()==3 ? View.VISIBLE : View.GONE);
        EditText name=labeledField(form,"Имя получателя для сверки",t==null ? "" : t.name,false);
        name.setHint("Как в банке, например Анна К.");
        gap(form,12);
        form.addView(text("Проверьте привязку номера в банке. Реквизиты видны каждому, кто сканирует код. При включении QR реквизиты передаются помощникам в ваших открытых сменах. Изменения, включая отключение, вступают в силу у помощников после синхронизации.",14,MUTED,false));
        MerchDialog.Builder builder=new MerchDialog.Builder(a).setTitle("Переводы по QR").setView(form)
                .setPositiveButton("Сохранить",null).setNegativeButton("Отмена",null);
        if (t!=null) builder.setNeutralButton("Удалить реквизиты",(d,w) ->
                new MerchDialog.Builder(a).setTitle("Удалить реквизиты с телефона?")
                        .setMessage("У помощников QR исчезнет после синхронизации.")
                        .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(x,y) -> {
                            prefs.edit().remove(key).remove(key+":enabled").apply();
                            a.showPage("settings");
                        }).show());
        MerchDialog dialog=builder.create();
        dialog.setOnShowListener(d -> dialog.getButton(-1).setOnClickListener(v -> {
            try {
                SharedPreferences.Editor edit=prefs.edit();
                if (enabled.isChecked()) {
                    String value=bank.index()==3 ? label.getText().toString() : bank.index()==0 ? "" : bank.value();
                    Transfer recipient=new Transfer(phone.getText().toString(),value,name.getText().toString());
                    edit.putString(key,recipient.data().toString());
                }
                edit.putBoolean(key+":enabled",enabled.isChecked()).apply();
                dialog.dismiss();
                a.showPage("settings");
                toast(enabled.isChecked() ? "Оплата по QR включена" : "Оплата по QR выключена");
            } catch (IllegalArgumentException ex) {toast(ex.getMessage());}
            catch (Exception ex) {toast("Проверьте реквизиты");}
        }));
        dialog.show();
    }

    static String label(String method) {
        return CashRegister.TRANSFER.equals(method) ? "Перевод" : method;
    }

    private ImageView image(Transfer recipient,long kop) throws Exception {
        BitMatrix matrix=recipient.qr(kop);
        int size=matrix.getWidth();
        Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.RGB_565);
        int[] row=new int[size];
        for (int y=0;y<size;y++) {
            for (int x=0;x<size;x++) row[x]=matrix.get(x,y) ? Color.BLACK : Color.WHITE;
            bitmap.setPixels(row,0,size,0,y,size,1);
        }
        ImageView view=new ImageView(a);
        view.setContentDescription("QR для перевода");
        view.setImageBitmap(bitmap);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return view;
    }

    MerchDialog collect(Transfer recipient,long kop,Runnable received,Runnable closed) {
        return collect(recipient,kop,0,received,closed);
    }

    MerchDialog collect(Transfer recipient,long kop,long cashKop,Runnable received,Runnable closed) {
        LinearLayout form=column();
        form.setGravity(Gravity.CENTER_HORIZONTAL);
        pad(form,16,6);
        if (cashKop>0) {
            form.addView(text(a.getString(R.string.sale_parts,a.money(cashKop/100d),
                    "Перевод",a.money(kop/100d)),15,INK,true));
            gap(form,8);
        }
        form.addView(text("Сначала проверьте поступление в своём банке",15,ORANGE,true));
        gap(form,10);
        if (recipient!=null && kop>0) {
            try {
                form.addView(image(recipient,kop),size(FULL,244));
                gap(form,8);
                form.addView(text("Откройте камеру телефона",14,MUTED,false));
            } catch (Exception ex) {
                form.addView(text("Код недоступен. Переведите вручную по номеру.",15,MUTED,false));
            }
            gap(form,12);
            TextView phone=text(recipient.number(),22,INK,true);
            phone.setTextIsSelectable(true);
            form.addView(phone);
            form.addView(text(recipient.bank+"  ·  "+recipient.name,16,BLUE,true));
        } else form.addView(text("Обычный перевод по реквизитам продавца",16,INK,false));
        gap(form,10);
        if (recipient!=null) form.addView(text("Сканирование кода не подтверждает оплату.",14,MUTED,false));
        MerchDialog dialog=new MerchDialog.Builder(a).setTitle("Перевод · "+a.money(kop/100d)).setView(form)
                .setPositiveButton("Деньги получены",null).setNegativeButton("Назад",null).create();
        dialog.setOnDismissListener(d -> closed.run());
        dialog.setOnShowListener(d -> dialog.getButton(-1).setOnClickListener(v -> {
            if (!dialog.isShowing() || !v.isEnabled()) return;
            v.setEnabled(false);
            dialog.dismiss();
            received.run();
        }));
        dialog.show();
        return dialog;
    }
}
