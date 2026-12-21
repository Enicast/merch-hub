package ru.merchhub.prototype;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.widget.Switch;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.Consumer;

/** Shared, density-independent controls for the native screens. */
class StoreUi {
    static int PAPER = 0xfff4f5f9, CARD = Color.WHITE, INK = 0xff101319;
    static int BLUE = 0xff0666ed, TINT = 0xffe4efff, MUTED = 0xff606671;
    static int LINE = 0xffe4e6ed, ORANGE = 0xffb74708, OK = 0xff10734d;
    static int ON_ACCENT = Color.WHITE;
    static final int FULL = -1, FIT = -2;
    final MainActivity a;

    StoreUi(MainActivity activity) { a = activity; }
    int dp(int n) { return a.dp(n); }
    LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, FIT, 1); }
    LinearLayout.LayoutParams size(int w, int h) {
        return new LinearLayout.LayoutParams(w > 0 ? dp(w) : w, h > 0 ? dp(h) : h);
    }
    void pad(View v, int x, int y) { v.setPadding(dp(x), dp(y), dp(x), dp(y)); }
    void gap(LinearLayout parent, int n) { parent.addView(new View(a), size(n, n)); }
    void toast(String message) { Toast.makeText(a, message, Toast.LENGTH_SHORT).show(); }
    LinearLayout column() { return a.column(); }
    void splitDetails(LinearLayout panel,org.json.JSONObject receipt) {
        long cash=receipt.optLong("cashKop");
        if (cash<=0) return;
        metric(panel,"Наличные",a.money(cash/100d),INK);
        metric(panel,TransferUi.label(receipt.optString("payment")),
                a.money((receipt.optLong("totalKop")-cash)/100d),INK);
    }

    void copyText(String label,String value,boolean sensitive) {
        if (value.isEmpty()) return;
        android.content.ClipData clip=android.content.ClipData.newPlainText(label,value);
        if (sensitive) {
            android.os.PersistableBundle flags=new android.os.PersistableBundle();
            flags.putBoolean("android.content.extra.IS_SENSITIVE",true);
            clip.getDescription().setExtras(flags);
        }
        try {
            a.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
            if (android.os.Build.VERSION.SDK_INT<33) toast("Скопировано");
        } catch (RuntimeException failed) {toast("Не удалось скопировать");}
    }

    void copyCode(TextView value) {
        value.setOnLongClickListener(v -> {
            copyText("Код",RecoveryCode.clean(value.getText().toString()),true);
            return true;
        });
    }

    LinearLayout teamButton(String label,Runnable click) {
        LinearLayout chip=row();
        chip.setMinimumHeight(dp(46));
        chip.setGravity(Gravity.CENTER);
        chip.setBackground(a.shape(TINT,0,23));
        pad(chip,12,4);
        chip.addView(glyph("team",BLUE),size(24,24));
        gap(chip,6);
        chip.addView(text(label,14,BLUE,true));
        chip.setContentDescription(label);
        tap(chip,click);
        return chip;
    }

    LinearLayout row() {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }
    LinearLayout page() { return a.page(); }
    ScrollView scroll(View child) {
        ScrollView scroll = new ScrollView(a);
        scroll.addView(child);
        scroll.setVerticalScrollBarEnabled(false);
        return scroll;
    }
    TextView text(String value, int sp, int color, boolean bold) { return a.text(value, sp, color, bold); }
    TextView title(String value) { return text(value, 32, INK, true); }
    TextView limit(TextView t, int lines) {
        t.setMaxLines(lines);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    void section(LinearLayout parent, String label, String action, Runnable callback) {
        gap(parent, 12);
        LinearLayout line = row();
        line.setMinimumHeight(dp(44));
        line.addView(text(label, 20, INK, true), weight());
        if (callback != null) line.addView(link(action, callback));
        parent.addView(line);
    }
    LinearLayout group() {
        LinearLayout g = column();
        g.setBackground(a.shape(CARD, 0, 20));
        g.setClipToOutline(true);
        return g;
    }
    void divider(LinearLayout g, int inset) {
        View line = new View(a);
        line.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FULL, Math.max(1, dp(1)/2));
        lp.leftMargin = dp(inset);
        g.addView(line, lp);
    }
    View glyph(String key, int color) { return a.new AppIcon(key, color); }
    void tap(View v, Runnable click) {
        if (click == null) return;
        v.setFocusable(true);
        v.setOnClickListener(ignore -> click.run());
        v.setForeground(new RippleDrawable(ColorStateList.valueOf((BLUE & 0x00ffffff) | 0x19000000), null, a.shape(CARD,0,14)));
    }
    LinearLayout circle(String key, String label, boolean primary, Runnable click) {
        LinearLayout c = column();
        c.setGravity(Gravity.CENTER);
        c.setBackground(a.shape(primary ? BLUE : CARD, 0, 24));
        c.addView(glyph(key, primary ? ON_ACCENT : BLUE), size(24,24));
        c.setContentDescription(label);
        tap(c,click);
        c.setLayoutParams(size(46,46));
        return c;
    }
    Button button(String label, boolean primary, Runnable click) {
        Button b = a.btn(label, primary);
        if (!primary) {
            b.setBackground(a.shape(TINT, 0, 16));
            b.setTextColor(BLUE);
        }
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setTextSize(16);
        pad(b,10,9);
        tap(b,click);
        return b;
    }
    Button link(String label, Runnable click) {
        Button b = button(label, false, click);
        b.setBackground(null);
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setTextSize(14);
        pad(b,6,6);
        return b;
    }
    Button chip(String label, boolean selected, Runnable click) {
        Button b = button(label, selected, click);
        b.setBackground(a.shape(selected ? BLUE : CARD, 0, 24));
        b.setTextColor(selected ? ON_ACCENT : INK);
        b.setSelected(selected);
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setMaxWidth(dp(220));
        b.setTextSize(14);
        limit(b,1);
        pad(b,13,6);
        return b;
    }
    LinearLayout entry(LinearLayout parent, String icon, int color, String label,
                       String detail, Runnable click) {
        if (parent.getChildCount() != 0) divider(parent, 62);
        LinearLayout line = row();
        pad(line,14,12);
        line.setMinimumHeight(dp(62));
        LinearLayout badge = column();
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(a.shape(color,0,10));
        badge.addView(glyph(icon,ThemeSpec.on(color)),size(22,22));
        line.addView(badge,size(36,36));
        gap(line,12);
        LinearLayout captions = column();
        captions.addView(text(label,16,INK,true));
        if (detail != null && !detail.isEmpty()) {
            gap(captions,2);
            captions.addView(text(detail,14,MUTED,false));
        }
        line.addView(captions,weight());
        if (click != null) line.addView(glyph("right",MUTED),size(17,17));
        tap(line,click);
        parent.addView(line);
        return line;
    }
    LinearLayout option(LinearLayout parent,String icon,int tint,String name,String value,Runnable open) {
        if (parent.getChildCount()>0) divider(parent,56);
        LinearLayout row=row(), badge=column();
        pad(row,12,10);
        badge.setBackground(a.shape((tint & 0x00ffffff) | 0x18000000,0,10));
        badge.setGravity(Gravity.CENTER);
        badge.addView(glyph(icon,tint),size(22,22));
        row.addView(badge,size(34,34));
        gap(row,10);
        row.addView(text(name,15,INK,true),weight());
        if (value!=null && !value.isEmpty()) {
            TextView detail=limit(text(value,14,MUTED,false),2);
            detail.setMaxWidth(dp(104));
            row.addView(detail);
            gap(row,4);
        }
        if (open!=null) row.addView(glyph("right",MUTED),size(16,16));
        tap(row,open);
        parent.addView(row);
        return row;
    }

    void photoField(LinearLayout parent,String label,String[] file,Consumer<String> discardDraft) {
        LinearLayout panel=group();
        LinearLayout item=row(), copy=column(), preview=column();
        pad(item,12,12);
        item.addView(preview,size(86,86));
        gap(item,14);
        TextView action=text(label,16,BLUE,true);
        copy.addView(action);
        gap(copy,5);
        TextView help=text(ProductPhotos.HINT,13,MUTED,false);
        help.setLineSpacing(dp(2),1);
        copy.addView(help);
        item.addView(copy,weight());
        panel.addView(item);
        LinearLayout erase=column();
        divider(erase,14);
        panel.addView(erase);
        Runnable refresh=() -> {
            boolean empty=file[0].isEmpty();
            preview.removeAllViews();
            if (empty) {
                preview.setGravity(Gravity.CENTER);
                preview.setBackground(a.shape(TINT,0,17));
                preview.addView(glyph("photo",BLUE),size(32,32));
            } else preview.addView(a.photoView(file[0],86),size(86,86));
            action.setText(empty ? label : "Заменить фото");
            erase.setVisibility(empty ? View.GONE : View.VISIBLE);
        };
        Consumer<String> select=value -> {
            if (!file[0].isEmpty() && !value.equals(file[0])) discardDraft.accept(file[0]);
            file[0]=value;
            refresh.run();
        };
        tap(item,() -> a.choosePhoto(select));
        erase.addView(link("Убрать фото",() -> select.accept("")),size(FULL,FIT));
        refresh.run();
        parent.addView(panel);
    }

    EditText inputBox() {
        EditText value=new EditText(a);
        StateListDrawable surface=new StateListDrawable();
        surface.addState(new int[]{android.R.attr.state_focused},a.shape(CARD,BLUE,15));
        surface.addState(new int[0],a.shape(CARD,LINE,15));
        value.setBackground(surface);
        value.setTextColor(INK);
        value.setHintTextColor(MUTED);
        value.setTextSize(16);
        value.setMinimumHeight(dp(50));
        pad(value,14,10);
        return value;
    }

    Switch toggle(String label,boolean checked) {
        Switch toggle=new Switch(a);
        toggle.setText(label);
        toggle.setTextSize(16);
        toggle.setTextColor(INK);
        toggle.setShowText(false);
        toggle.setSwitchMinWidth(dp(54));
        toggle.setSwitchPadding(dp(12));
        toggle.setMinimumHeight(dp(52));
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable track=a.shape(Color.WHITE,0,16);
        track.setSize(dp(54),dp(28));
        track.setColor(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},
                new int[]{BLUE,ThemeSpec.mix(CARD,INK,23)}));
        // InsetDrawable would also shrink the track through its optical insets.
        ShapeDrawable thumb=new ShapeDrawable(new OvalShape() {
            @Override public void draw(Canvas canvas,Paint paint) {
                canvas.drawCircle(getWidth()/2,getHeight()/2,dp(11),paint);
            }
        });
        thumb.getPaint().setColor(Color.WHITE);
        thumb.setIntrinsicWidth(dp(27));
        thumb.setIntrinsicHeight(dp(28));
        toggle.setThumbDrawable(thumb);
        toggle.setTrackDrawable(track);
        toggle.setSplitTrack(false);
        toggle.setChecked(checked);
        pad(toggle,16,5);
        return toggle;
    }

    final class Choice {
        final LinearLayout view=row();
        private int index;
        private final String[] values;
        Runnable onChange;

        Choice(String label,String[] values,int initial) {
            this.values=values;
            this.index=initial;
            view.setMinimumHeight(dp(50));
            pad(view,14,10);
            view.setBackground(a.shape(CARD,LINE,15));
            TextView current=text(values[index],16,INK,false);
            view.addView(current,weight());
            view.addView(glyph("right",MUTED),size(17,17));
            tap(view,() -> new MerchDialog.Builder(a).setTitle(label)
                    .setSingleChoiceItems(values,index,(dialog,i) -> {
                        index=i;
                        current.setText(values[i]);
                        if (onChange!=null) onChange.run();
                    }).show());
        }

        int index() { return index; }
        String value() { return values[index]; }
    }

    Choice choiceField(LinearLayout form,String label,String[] values,String selected) {
        caption(form,label);
        int index=0;
        for (int i=0;i<values.length;i++) if (values[i].equals(selected)) index=i;
        Choice choice=new Choice(label,values,index);
        form.addView(choice.view,size(FULL,FIT));
        return choice;
    }

    void caption(LinearLayout parent,String label) {
        TextView title=text(label,14,MUTED,true);
        title.setPadding(dp(3),dp(12),0,dp(6));
        parent.addView(title);
    }

    EditText labeledField(LinearLayout parent,String label,String initial,boolean numeric) {
        caption(parent,label);
        EditText value=inputBox();
        value.setSingleLine(true);
        value.setContentDescription(label);
        if (numeric) value.setInputType(android.text.InputType.TYPE_CLASS_NUMBER |
                android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        value.setText(initial);
        value.setSelectAllOnFocus(true);
        parent.addView(value);
        return value;
    }

    LinearLayout figures(String[] labels,String[] values) {
        LinearLayout panel=group(), cells=row();
        pad(panel,8,12);
        for (int i=0;i<values.length;i++) {
            if (i>0) {
                View line=new View(a);
                line.setBackgroundColor(LINE);
                cells.addView(line,size(1,36));
            }
            LinearLayout cell=column();
            cell.setGravity(Gravity.CENTER);
            int size=values[i].length()<=4 ? 25 : values[i].length()<=7 ? 19 : 14;
            TextView value=text(values[i],size,i==values.length-1 ? BLUE : INK,true);
            value.setGravity(Gravity.CENTER);
            cell.addView(value);
            cell.addView(text(labels[i],13,MUTED,false));
            cells.addView(cell,weight());
        }
        panel.addView(cells);
        return panel;
    }

    void metric(LinearLayout group, String label, String value, int color) {
        if (group.getChildCount() > 0) divider(group,15);
        LinearLayout line = row();
        pad(line,15,13);
        line.addView(text(label,15,INK,false),weight());
        TextView amount = text(value,16,color,true);
        amount.setMaxWidth(dp(165));
        line.addView(amount);
        group.addView(line);
    }
    EditText search(LinearLayout parent, String hint, String value, Consumer<String> changed) {
        LinearLayout r = row();
        r.setBackground(a.shape(LINE,0,15));
        pad(r,12,0);
        r.addView(glyph("search",MUTED),size(21,21));
        EditText field = new EditText(a);
        field.setSingleLine(true);
        field.setHint(hint);
        field.setText(value);
        field.setTextSize(16);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setBackground(null);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        pad(field,8,7);
        field.setMinimumHeight(dp(48));
        r.addView(field,weight());
        Button clear = link("×", () -> field.setText(""));
        clear.setContentDescription("Очистить поиск");
        clear.setTextSize(22);
        clear.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
        r.addView(clear,size(44,44));
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence t,int i,int count,int after) {}
            public void onTextChanged(CharSequence t,int i,int before,int count) {
                clear.setVisibility(t.length() == 0 ? View.GONE : View.VISIBLE);
                changed.accept(t.toString());
            }
            public void afterTextChanged(Editable e) {}
        });
        parent.addView(r);
        return field;
    }
    // Keep tab titles on the same baseline with or without the add button.
    LinearLayout tabHeading(String label, View action) {
        LinearLayout title=heading(label,null,action);
        title.setMinimumHeight(dp(46));
        return title;
    }

    LinearLayout heading(String label, Runnable back, View trailing) {
        LinearLayout bar = row();
        if (back != null) {
            bar.addView(circle("back","Назад",false,back));
            gap(bar,10);
        }
        bar.addView(text(label,back != null ? 21 : 32,INK,true),weight());
        if (trailing != null) bar.addView(trailing);
        return bar;
    }
    Dialog sheet(LinearLayout body) {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        GradientDrawable bg = a.shape(PAPER,0,0);
        float r = dp(26);
        bg.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        Window w = d.getWindow();
        w.setBackgroundDrawable(bg);
        w.setGravity(Gravity.BOTTOM);
        w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        d.setContentView(body);
        w.setLayout(Math.min(a.getResources().getDisplayMetrics().widthPixels, dp(600)), FIT);
        return d;
    }
}
