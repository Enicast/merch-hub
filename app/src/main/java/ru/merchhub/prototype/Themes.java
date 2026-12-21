package ru.merchhub.prototype;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.net.Uri;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import static ru.merchhub.prototype.StoreUi.*;

final class Themes {
    static final int IMPORT=211, EXPORT=212;
    static final String[] MODES={"Как в системе","Светлая","Тёмная"};
    static final String[] COLORS={"Синий","Фиолетовый","Мятный"};

    static SharedPreferences prefs(MainActivity a) { return a.getSharedPreferences("appearance",0); }

    static ThemeSpec custom(MainActivity a) {
        String saved=prefs(a).getString("custom","");
        if (!saved.isEmpty()) {
            try { return ThemeSpec.parse(saved); }
            catch (Exception ignored) { /* Fall back to the built-in palette. */ }
        }
        return null;
    }
    static ThemeSpec selected(MainActivity a) {
        SharedPreferences p=prefs(a);
        if (p.getBoolean("useCustom",false)) {
            ThemeSpec custom=custom(a);
            if (custom!=null) return custom;
        }
        int mode=p.getInt("mode",0);
        boolean night=(a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                ==Configuration.UI_MODE_NIGHT_YES;
        return ThemeSpec.preset(mode==2 || (mode==0 && night),p.getInt("palette",0));
    }
    static boolean apply(MainActivity a) {
        ThemeSpec theme=selected(a);
        if (theme.dark) a.setTheme(R.style.MerchDark);
        PAPER=theme.paper;
        CARD=theme.card;
        BLUE=theme.accent;
        ON_ACCENT=ThemeSpec.on(BLUE);
        INK=theme.ink;
        MUTED=theme.muted;
        LINE=theme.line;
        TINT=theme.tint;
        ORANGE=theme.dark ? 0xffffae80 : 0xffb74708;
        OK=theme.dark ? 0xff70deab : 0xff10734d;
        return theme.dark;
    }

    static void picker(MainActivity a,int code) {
        boolean save=code==EXPORT;
        Intent intent=new Intent(save ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(save ? "application/json" : "*/*");
        if (save) intent.putExtra(Intent.EXTRA_TITLE,"merch-theme.json");
        try { a.startActivityForResult(intent,code); }
        catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(a,"Не удалось открыть выбор файла",Toast.LENGTH_LONG).show();
        }
    }

    static void file(MainActivity a,int code,Uri uri) {
        ThemeSpec current=selected(a);
        new Thread(() -> {
            try {
                if (code==IMPORT) {
                    String normalized;
                    try (InputStream in=a.getContentResolver().openInputStream(uri)) {
                        if (in==null) throw new IOException();
                        ByteArrayOutputStream raw=new ByteArrayOutputStream();
                        byte[] buffer=new byte[2048];
                        int n;
                        while ((n=in.read(buffer))!=-1) {
                            if (raw.size()+n>16384) throw new IllegalArgumentException("Файл больше 16 КБ");
                            raw.write(buffer,0,n);
                        }
                        normalized=ThemeSpec.parse(raw.toString("UTF-8")).json();
                    }
                    a.runOnUiThread(() -> {
                        if (a.isDestroyed() || a.isFinishing()) return;
                        prefs(a).edit().putString("custom",normalized).putBoolean("useCustom",true).apply();
                        a.recreate();
                    });
                } else {
                    try (OutputStream out=a.getContentResolver().openOutputStream(uri,"wt")) {
                        if (out==null) throw new IOException();
                        out.write(current.json().getBytes(StandardCharsets.UTF_8));
                    }
                    notify(a,"Файл темы сохранён");
                }
            } catch (IllegalArgumentException e) { notify(a,e.getMessage()); }
            catch (Exception e) { notify(a,code==IMPORT ? "Не удалось прочитать тему. Проверьте формат JSON." : "Не удалось сохранить тему"); }
        },"merch-theme").start();
    }
    private static void notify(MainActivity a,String message) {
        a.runOnUiThread(() -> Toast.makeText(a,message,Toast.LENGTH_LONG).show());
    }
}
