package ru.merchhub.prototype;

import android.content.SharedPreferences;
import android.view.View;
import android.widget.LinearLayout;

final class SettingsScreen extends StoreUi {
    private final SharedPreferences prefs;
    SettingsScreen(MainActivity activity) {
        super(activity);
        prefs=Themes.prefs(activity);
    }

    View create() {
        LinearLayout page=page(), head=row();
        head.addView(circle("back","Назад",false,a::onBackPressed),size(46,46));
        gap(head,12);
        head.addView(text("Настройки",26,INK,true),weight());
        page.addView(head);
        gap(page,18);
        TodayScreen today=new TodayScreen(a);
        LinearLayout common=group();
        entry(common,"store",BLUE,"Название",a.shopName(),() -> today.rename("settings"));
        entry(common,"chart",OK,"График на главной",TodayScreen.MODES[today.mode()],() -> today.chooseChart("settings"));
        page.addView(common);

        section(page,"Оформление",null,null);
        LinearLayout appearance=group();
        ThemeSpec custom=Themes.custom(a);
        boolean active=custom!=null && prefs.getBoolean("useCustom",false);
        int mode=prefs.getInt("mode",0), palette=prefs.getInt("palette",0);
        entry(appearance,"products",BLUE,"Тема",active ? custom.name : Themes.MODES[mode],
                () -> select("Тема","mode",Themes.MODES,active ? -1 : mode));
        entry(appearance,"edit",BLUE,"Цвет акцента",active ? "Из файла" : Themes.COLORS[palette],
                () -> select("Цвет акцента","palette",Themes.COLORS,active ? -1 : palette));
        entry(appearance,"sheet",MUTED,"Своя тема","Загрузить или сохранить JSON",() -> files(custom));
        page.addView(appearance);

        new TransferUi(a).settings(page);
        section(page,"Обновления",null,null);
        LinearLayout updates=group();
        entry(updates,"updates",BLUE,"Проверить обновления","Версия "+BuildConfig.VERSION_NAME,a::checkUpdates)
                .setContentDescription("Проверить обновления");
        boolean auto=UpdateChecker.automatic(a);
        option(updates,"history",OK,"Автопроверка",auto ? "Вкл." : "Выкл.",() -> {
            UpdateChecker.automatic(a,!auto);
            a.showPage("settings");
        });
        page.addView(updates);
        gap(page,10);
        page.addView(text(auto ? "Раз в день при открытии проверяем версию на GitHub. Скачивание — только по нажатию «Скачать». Установку нужно подтвердить в Android."
                : "Автопроверка отключена. Нажмите «Проверить обновления», чтобы узнать о новой версии.",13,MUTED,false));
        return scroll(page);
    }

    private void select(String title,String key,String[] labels,int current) {
        new MerchDialog.Builder(a).setTitle(title).setSingleChoiceItems(labels,current,(d,i) -> {
            prefs.edit().putInt(key,i).putBoolean("useCustom",false).apply();
            d.dismiss();
            a.recreate();
        }).setNegativeButton("Отмена",null).show();
    }

    private void files(ThemeSpec custom) {
        String[] options=custom==null ? new String[]{"Загрузить из файла","Сохранить текущую тему"}
                : new String[]{"Загрузить из файла","Сохранить текущую тему","Применить «"+custom.name+"»"};
        new MerchDialog.Builder(a).setTitle("Своя тема").setItems(options,(dialog,i) -> {
            if (i<2) Themes.picker(a,i==0 ? Themes.IMPORT : Themes.EXPORT);
            else {
                prefs.edit().putBoolean("useCustom",true).apply();
                a.recreate();
            }
        }).setNegativeButton("Отмена",null).show();
    }
}
