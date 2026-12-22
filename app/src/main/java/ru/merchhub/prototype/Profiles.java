package ru.merchhub.prototype;

import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.LinearLayout;
import java.util.UUID;

/** A device-local directory. No shop data or credentials in the directory. */
final class Profiles extends StoreUi {
    private static SharedPreferences directory(MainActivity a) {
        return a.getSharedPreferences("account-directory",0);
    }
    static String current(MainActivity a) {
        String key=directory(a).getString("active","");
        return key.matches("[0-9a-f]{32}") ? key : "";
    }
    static boolean accepts(MainActivity a,String login) {
        String bound=a.ledger().getString("bound","");
        if (!bound.isEmpty() && !bound.equals(login))return false;
        for (String key:directory(a).getAll().keySet()) if(key.startsWith("user:")
                && !key.equals("user:"+a.slot()) && login.equals(directory(a).getString(key,"")))return false;
        return true;
    }
    static void bind(MainActivity a,String login) {
        a.ledger().edit().putString("bound",login).apply();
        directory(a).edit().putString("user:"+a.slot(),login).apply();
    }
    Profiles(MainActivity a){super(a);}
    void choose() {
        LinearLayout box=column();pad(box,18,14);
        if (!directory(a).contains("user:")) directory(a).edit().putString("user:","").apply();
        for (String key:directory(a).getAll().keySet()) {
            if(!key.startsWith("user:"))continue;
            String id=key.substring(5),name=directory(a).getString(key,"");
            if(!id.isEmpty()&&!id.matches("[0-9a-f]{32}"))continue;
            boolean selected=a.slot().equals(id);
            entry(box,"person",selected?OK:BLUE,name.isEmpty()?"Локальный магазин":name,
                selected?"Текущий":"Переключиться",selected?null:()->activate(id,false));
        }
        gap(box,12);
        box.addView(button("Добавить аккаунт",true,()->activate(UUID.randomUUID().toString().replace("-",""),true)),size(FULL,FIT));
        gap(box,12);
        box.addView(text("Откроется отдельный магазин. Все сохранённые аккаунты доступны тому, кто может разблокировать телефон.",14,MUTED,false));
        new MerchDialog.Builder(a).setTitle("Мои аккаунты").setView(scroll(box)).setNegativeButton("Закрыть",null).show();
    }
    private void activate(String key,boolean create) {
        if (a.occupied()) {toast("Сначала отложите или завершите текущий чек");return;}
        SharedPreferences.Editor change=directory(a).edit().putString("active",key);
        if(create)change.putString("user:"+key,"");
        if(!change.commit()){toast("Не удалось переключить аккаунт");return;}
        a.startActivity(new Intent(a,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("addProfile",create));
    }
}
