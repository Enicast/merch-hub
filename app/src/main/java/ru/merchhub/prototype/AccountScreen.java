package ru.merchhub.prototype;

import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

final class AccountScreen extends StoreUi {
    private final SharedPreferences profile;

    AccountScreen(MainActivity activity) {
        super(activity);
        profile = a.getSharedPreferences("profile",0);
    }

    private View avatar(int size) {
        String file=profile.getString("photo","");
        String name=profile.getString("name","");
        View view;
        if (!file.isEmpty()) view=a.photoView(file,size);
        else if (!name.isEmpty()) {
            TextView initial=text(name.substring(0,name.offsetByCodePoints(0,1))
                    .toUpperCase(new Locale("ru")),size/3,BLUE,true);
            initial.setGravity(Gravity.CENTER);
            view=initial;
        } else {
            LinearLayout holder=column();
            holder.setGravity(Gravity.CENTER);
            holder.addView(glyph("person",BLUE),size(size/2,size/2));
            view=holder;
        }
        view.setBackground(a.shape(TINT,0,size/2));
        view.setClipToOutline(true);
        return view;
    }

    View menuItem() {
        LinearLayout card=row(), labels=column();
        card.setBackground(a.shape(CARD,0,20));
        pad(card,14,14);
        View photo=avatar(48);
        photo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(photo,size(48,48));
        gap(card,12);
        labels.addView(text("Мой аккаунт",18,INK,true));
        gap(labels,3);
        String detail=profile.getString("name","");
        if (detail.isEmpty()) detail=profile.getString("login","");
        if (detail.isEmpty()) detail="Фото, имя и логин";
        labels.addView(limit(text(detail,14,MUTED,false),1));
        card.addView(labels,weight());
        gap(card,8);
        card.addView(glyph("right",MUTED),size(18,18));
        tap(card,() -> a.showPage("account"));
        return card;
    }

    View create() {
        LinearLayout page=page(), head=row(), portrait=column();
        head.addView(circle("back","Назад",false,a::onBackPressed),size(46,46));
        gap(head,12);
        head.addView(text("Мой аккаунт",25,INK,true),weight());
        page.addView(head);
        gap(page,24);
        portrait.setGravity(Gravity.CENTER_HORIZONTAL);
        View photo=avatar(104);
        photo.setContentDescription("Изменить фото профиля");
        tap(photo,this::choosePhoto);
        portrait.addView(photo,size(104,104));
        portrait.addView(link("Выбрать фото",this::choosePhoto));
        if (profile.contains("photo")) portrait.addView(link("Убрать фото",() -> savePhoto(null)));
        TextView hint=text("Для аватара подойдёт квадрат 1200 × 1200 пикселей",13,MUTED,false);
        hint.setGravity(Gravity.CENTER);
        portrait.addView(hint);
        page.addView(portrait);
        gap(page,20);
        LinearLayout fields=group();
        entry(fields,"person",BLUE,"Имя",profile.getString("name","Указать имя"),() -> edit("name","Имя"));
        entry(fields,"edit",OK,"Логин",profile.getString("login","Указать логин"),() -> edit("login","Логин"));
        entry(fields,"team",BLUE,"Сменить или добавить аккаунт",a.ledger().getString("bound","Отдельные магазины"),()->new Profiles(a).choose());
        entry(fields,"updates",BLUE,"Синхронизация",a.exchange.status(),()->a.showPage("cloud"));
        entry(fields,"updates",BLUE,"Устройства и копии",new CloudSession(a).present()
                ? "Управление доступом и копиями" : "Создать аккаунт или войти",() -> a.showPage("cloud"));
        page.addView(fields);
        gap(page,12);
        page.addView(text("Профиль хранится на телефоне. Логин подставляется при входе. Изменение здесь не меняет логин на сервере.",14,MUTED,false));
        return scroll(page);
    }

    private void choosePhoto() { a.choosePhoto(this::savePhoto); }
    void savePhoto(String file) {
        profile.edit().putString("photo",file).apply();
        a.showPage("account");
    }

    private void edit(String key,String title) {
        LinearLayout form=column();
        pad(form,22,10);
        EditText field=inputBox();
        field.setSingleLine(true);
        field.setContentDescription(title);
        field.setText(profile.getString(key,""));
        form.addView(field);
        field.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(60) });
        new MerchDialog.Builder(a).setTitle(title).setView(form).setPositiveButton("Сохранить",(d,w) -> {
            String value=field.getText().toString().trim();
            profile.edit().putString(key,value.isEmpty() ? null : value).apply();
            a.showPage("account");
        }).setNegativeButton("Отмена",null).show();
    }
}
