package ru.merchhub.prototype;

import static ru.merchhub.prototype.StoreUi.*;

import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Forms and choices open from the bottom. Short confirmations stay in the centre. */
final class MerchDialog extends Dialog {
    static final class Builder {
        private final MainActivity activity;
        private CharSequence title, message;
        private View view;
        private CharSequence[] items;
        private int checked=-1;
        private DialogInterface.OnClickListener pick;
        private DialogInterface.OnCancelListener onCancel;
        private boolean cancelable=true;
        private final CharSequence[] labels=new CharSequence[3];
        private final DialogInterface.OnClickListener[] actions=new DialogInterface.OnClickListener[3];

        Builder(MainActivity a) { activity=a; }
        Builder setTitle(CharSequence value) { title=value; return this; }
        Builder setMessage(CharSequence value) { message=value; return this; }
        Builder setView(View value) { view=value; return this; }
        Builder setCancelable(boolean value) { cancelable=value; return this; }
        Builder setOnCancelListener(DialogInterface.OnCancelListener value) { onCancel=value; return this; }
        Builder setItems(CharSequence[] values,DialogInterface.OnClickListener action) {
            items=values; pick=action; return this;
        }
        Builder setSingleChoiceItems(CharSequence[] values,int position,DialogInterface.OnClickListener action) {
            checked=position; return setItems(values,action);
        }
        Builder setPositiveButton(CharSequence label,DialogInterface.OnClickListener action) {
            return button(BUTTON_POSITIVE,label,action);
        }
        Builder setNegativeButton(CharSequence label,DialogInterface.OnClickListener action) {
            return button(BUTTON_NEGATIVE,label,action);
        }
        Builder setNeutralButton(CharSequence label,DialogInterface.OnClickListener action) {
            return button(BUTTON_NEUTRAL,label,action);
        }
        private Builder button(int which,CharSequence label,DialogInterface.OnClickListener action) {
            labels[-which-1]=label; actions[-which-1]=action;
            return this;
        }
        MerchDialog create() { return new MerchDialog(this); }
        MerchDialog show() {
            MerchDialog dialog=create();
            dialog.show();
            return dialog;
        }
    }

    private final StoreUi ui;
    private final Button[] buttons=new Button[3];

    Button getButton(int which) { return buttons[-which-1]; }

    private MerchDialog(Builder spec) {
        super(spec.activity);
        MainActivity a=spec.activity;
        ui=new StoreUi(a);
        boolean sheet=spec.view!=null || spec.items!=null;
        boolean close=sheet && spec.cancelable && spec.actions[1]==null
                && (spec.labels[1]==null || "Отмена".contentEquals(spec.labels[1]));
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCancelable(spec.cancelable);
        setCanceledOnTouchOutside(spec.cancelable);
        setOnCancelListener(spec.onCancel);
        Window window=getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(sheet ? Gravity.BOTTOM : Gravity.CENTER);
        window.setDimAmount(.54f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        int width=Math.min(a.getResources().getDisplayMetrics().widthPixels-ui.dp(sheet ? 0 : 36),
                ui.dp(sheet ? 580 : 390));
        int maxHeight=a.getResources().getDisplayMetrics().heightPixels-ui.dp(48);
        LinearLayout root=new LinearLayout(a) {
            @Override protected void onMeasure(int w,int h) {
                int limit=MeasureSpec.getMode(h)==MeasureSpec.UNSPECIFIED ? maxHeight
                        : Math.min(maxHeight,MeasureSpec.getSize(h));
                super.onMeasure(w,MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST));
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg=a.shape(PAPER,0,26);
        if (sheet) {
            float r=ui.dp(30);
            bg.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        }
        root.setBackground(bg);
        root.setPadding(0,ui.dp(sheet ? 12 : 22),0,ui.dp(sheet ? 14 : 16));

        LinearLayout body=ui.column();
        if (spec.title!=null) setTitle(spec.title);
        if (sheet) {
            LinearLayout top=ui.row();
            top.setPadding(ui.dp(21),0,ui.dp(14),ui.dp(9));
            top.setMinimumHeight(ui.dp(56));
            TextView title=ui.text(spec.title==null ? "" : spec.title.toString(),22,INK,true);
            top.addView(ui.limit(title,2),ui.weight());
            if (close) {
                LinearLayout x=ui.column();
                x.setGravity(Gravity.CENTER);
                x.setContentDescription("Закрыть");
                x.setBackground(a.shape(CARD,0,24));
                ui.tap(x,this::cancel);
                x.addView(ui.glyph("close",MUTED),ui.size(19,19));
                top.addView(x,ui.size(44,44));
            }
            root.addView(top);
        } else if (spec.title!=null) {
            TextView title=ui.text(spec.title.toString(),21,INK,true);
            ui.pad(title,22,0);
            body.addView(title);
            ui.gap(body,10);
        }
        if (spec.message!=null) {
            TextView message=ui.text("",16,spec.title==null ? INK : MUTED,false);
            message.setText(spec.message);
            message.setLineSpacing(ui.dp(3),1);
            ui.pad(message,22,0);
            body.addView(message);
            if (sheet) ui.gap(body,8);
        }
        if (spec.items!=null) body.addView(choices(spec));
        ScrollView scroll;
        if (spec.view instanceof ScrollView && body.getChildCount()==0) {
            scroll=(ScrollView)spec.view;
        } else {
            if (spec.view!=null) {
                View content=spec.view;
                if (content instanceof ScrollView) {
                    ScrollView old=(ScrollView)content;
                    content=old.getChildAt(0);
                    old.removeView(content);
                }
                body.addView(content,ui.size(FULL,FIT));
            }
            scroll=ui.scroll(body);
        }
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll,new LinearLayout.LayoutParams(FULL,FIT,1));
        LinearLayout actions=ui.column();
        actions.setPadding(ui.dp(16),ui.dp(12),ui.dp(16),0);
        for (int i=0;i<3;i++) {
            if (spec.labels[i]==null || (i==1 && close)) continue;
            buttons[i]=action(spec.labels[i].toString(),-i-1,spec.actions[i]);
        }
        if (buttons[2]!=null) add(actions,buttons[2]);
        if (buttons[0]!=null && buttons[1]!=null && fits(width)) {
            LinearLayout pair=ui.row();
            pair.addView(buttons[1],ui.weight());
            ui.gap(pair,10);
            pair.addView(buttons[0],ui.weight());
            add(actions,pair);
        } else {
            if (buttons[0]!=null) add(actions,buttons[0]);
            if (buttons[1]!=null) add(actions,buttons[1]);
        }
        if (actions.getChildCount()>0) root.addView(actions);
        setContentView(root);
        window.setLayout(width,FIT);
    }

    private void add(LinearLayout parent,View view) {
        if (parent.getChildCount()>0) ui.gap(parent,8);
        parent.addView(view,ui.size(FULL,FIT));
    }

    private boolean fits(int width) {
        for (int i=0;i<2;i++) {
            Button button=buttons[i];
            if (button.getPaint().measureText(button.getText().toString())>(width-ui.dp(90))/2f) return false;
        }
        return true;
    }

    private Button action(String label,int which,DialogInterface.OnClickListener run) {
        boolean primary=which==BUTTON_POSITIVE;
        boolean destructive=label.startsWith("Удалить") || label.equals("Отозвать код") || label.equals("Выйти");
        int danger=ThemeSpec.on(PAPER)==Color.WHITE ? 0xffff929a : 0xffb62038;
        int fill=destructive ? ThemeSpec.mix(PAPER,danger,12) : primary ? BLUE : CARD;
        Button button=ui.button(label,primary,() -> {
            if (run!=null) run.onClick(this,which);
            dismiss();
        });
        button.setMinimumHeight(ui.dp(52));
        button.setBackground(ui.a.shape(fill,0,18));
        button.setTextColor(destructive ? danger : primary ? ON_ACCENT : INK);
        return button;
    }

    private View choices(Builder spec) {
        LinearLayout group=ui.group();
        for (int i=0;i<spec.items.length;i++) {
            int index=i;
            boolean selected=i==spec.checked;
            if (i>0) ui.divider(group,16);
            LinearLayout line=ui.row();
            ui.pad(line,16,12);
            line.setMinimumHeight(ui.dp(54));
            line.addView(ui.text(spec.items[i].toString(),16,selected ? BLUE : INK,selected),ui.weight());
            line.setSelected(selected);
            if (selected) line.addView(ui.glyph("check",BLUE),ui.size(22,22));
            ui.tap(line,() -> { spec.pick.onClick(this,index); dismiss(); });
            group.addView(line);
        }
        LinearLayout inset=ui.column();
        ui.pad(inset,16,4);
        inset.addView(group);
        return inset;
    }
}
