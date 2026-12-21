package ru.merchhub.prototype;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/** A theme is a small data-only palette. Never load code, fonts, URLs or resources from a file. */
final class ThemeSpec {
    final String name;
    final boolean dark;
    final int accent, paper, card, ink, muted, line, tint;

    private ThemeSpec(String name,boolean dark,int accent,int paper,int card) {
        this.name=name;
        this.dark=dark;
        this.accent=accent;
        this.paper=paper;
        this.card=card;
        ink=dark ? 0xfff3f5fa : 0xff101319;
        muted=dark ? 0xffb7bfce : 0xff606671;
        line=mix(card,ink,dark ? 16 : 10);
        tint=mix(card,accent,dark ? 14 : 9);
        if (name.isEmpty() || name.length()>36 || name.matches("(?s).*\\p{Cntrl}.*"))
            throw new IllegalArgumentException("Проверьте название темы");
        for (int surface : new int[]{paper,card}) {
            if (contrast(ink,surface)<8 || contrast(muted,surface)<4.5 || contrast(accent,surface)<3.5)
                throw new IllegalArgumentException("Недостаточная контрастность цветов");
        }
    }

    static ThemeSpec preset(boolean dark,int palette) {
        int accent=palette==1 ? (dark ? 0xffc2a3ff : 0xff7142ca)
                : palette==2 ? (dark ? 0xff63dec6 : 0xff007768)
                : dark ? 0xff86b7ff : 0xff0666ed;
        return new ThemeSpec("Моя тема",dark,accent,dark ? 0xff101216 : 0xfff4f5f9,
                dark ? 0xff1e2128 : 0xffffffff);
    }

    static ThemeSpec parse(String json) throws JSONException {
        JSONObject data=new JSONObject(json);
        if (!(data.get("dark") instanceof Boolean) || !(data.get("name") instanceof String))
            throw new IllegalArgumentException("Укажите название и режим темы");
        return new ThemeSpec(data.getString("name").trim(),data.getBoolean("dark"),
                color(data,"accent"),color(data,"background"),color(data,"card"));
    }

    String json() throws JSONException {
        return new JSONObject().put("name",name).put("dark",dark)
                .put("accent",hex(accent)).put("background",hex(paper)).put("card",hex(card)).toString(2);
    }

    private static String hex(int color) {
        return String.format(Locale.US,"#%06X",color & 0x00ffffff);
    }
    private static int color(JSONObject data,String key) throws JSONException {
        String value=data.getString(key);
        if (!value.matches("#[A-Fa-f0-9]{6}")) throw new IllegalArgumentException("Цвет должен быть в формате #RRGGBB");
        return 0xff000000 | Integer.parseInt(value.substring(1),16);
    }
    private static int mix(int a,int b,int percent) {
        int color=0xff000000;
        for (int shift=0;shift<=16;shift+=8) {
            int channel=((a>>shift & 255)*(100-percent)+(b>>shift & 255)*percent)/100;
            color|=channel<<shift;
        }
        return color;
    }
    static int on(int color) {
        return luminance(color)>.179 ? 0xff000000 : 0xffffffff;
    }
    private static double channel(int value) {
        double n=(value & 255)/255.0;
        return n<=.04045 ? n/12.92 : Math.pow((n+.055)/1.055,2.4);
    }
    private static double luminance(int c) {
        return .2126*channel(c>>16)+.7152*channel(c>>8)+.0722*channel(c);
    }
    static double contrast(int a,int b) {
        double x=luminance(a), y=luminance(b);
        return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);
    }
}
