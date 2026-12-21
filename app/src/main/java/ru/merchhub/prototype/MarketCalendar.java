package ru.merchhub.prototype;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.function.Consumer;

/** Monday-first month grid. Event markers and day selection use the same local ISO dates. */
final class MarketCalendar extends StoreUi {
    private static final String[] DAYS={"Пн","Вт","Ср","Чт","Пт","Сб","Вс"};
    private final Calendar month=Calendar.getInstance();
    private final String selected;
    private final Consumer<String> choose;
    private final LinearLayout panel;
    private final boolean picking;

    static void pick(MainActivity a,String title,String initial,boolean optional,Consumer<String> save) {
        String current=initial==null ? "" : initial;
        String month=current.length()==10 ? current.substring(0,7) : "";
        LinearLayout form=a.column();
        int inset=a.dp(16);
        form.setPadding(inset,0,inset,0);
        MerchDialog.Builder builder=new MerchDialog.Builder(a).setTitle(title).setView(form)
                .setNegativeButton("Отмена",null);
        if (optional && !current.isEmpty())
            builder.setNeutralButton("Очистить дату",(d,w) -> save.accept(""));
        MerchDialog dialog=builder.create();
        MarketCalendar calendar=new MarketCalendar(a,month,current,iso -> {
            save.accept(iso);
            dialog.dismiss();
        },true);
        form.addView(calendar.view());
        dialog.show();
    }

    MarketCalendar(MainActivity a,String shown,String selected,Consumer<String> choose) {
        this(a,shown,selected,choose,false);
    }

    private MarketCalendar(MainActivity a,String shown,String selected,Consumer<String> choose,boolean picking) {
        super(a);
        this.picking=picking;
        this.selected=selected;
        this.choose=choose;
        panel=group();
        month.set(Calendar.DAY_OF_MONTH,1);
        if (shown.matches("[0-9]{4}-[0-9]{2}"))
            month.set(Integer.parseInt(shown.substring(0,4)),Integer.parseInt(shown.substring(5))-1,1);
        draw();
    }

    View view() { return panel; }

    private void draw() {
        panel.removeAllViews();
        pad(panel,7,9);
        String prefix=new SimpleDateFormat("yyyy-MM",Locale.US).format(month.getTime());
        if (!picking) MarketsScreen.shownMonth=prefix;
        int n=month.getActualMaximum(Calendar.DAY_OF_MONTH);
        int[] counts=MarketDays.counts(a.items("markets"),prefix);
        LinearLayout row=row();
        row.addView(circle("back","Предыдущий месяц",false,() -> {shift(-1);}));
        String title=new SimpleDateFormat("LLLL yyyy",new Locale("ru")).format(month.getTime());
        TextView header=text(Character.toUpperCase(title.charAt(0))+title.substring(1),18,INK,true);
        header.setGravity(Gravity.CENTER);
        row.addView(header,weight());
        row.addView(circle("right","Следующий месяц",false,() -> {shift(1);}));
        panel.addView(row);
        LinearLayout week=row();
        for (String day:DAYS) {
            TextView label=text(day,13,MUTED,true);
            label.setGravity(Gravity.CENTER);
            week.addView(label,weight());
        }
        panel.addView(week);
        gap(panel,5);
        int offset=(month.get(Calendar.DAY_OF_WEEK)+5)%7;
        String today=a.dateAfter(0);
        for (int first=1-offset;first<=n;first+=7) {
            LinearLayout days=row();
            for (int j=0;j<7;j++) {
                int day=first+j;
                LinearLayout cell=column();
                cell.setGravity(Gravity.CENTER);
                cell.setMinimumHeight(dp(44));
                days.addView(cell,weight());
                if (day<1 || day>n) continue;
                String iso=prefix+String.format(Locale.US,"-%02d",day);
                boolean on=iso.equals(selected), now=iso.equals(today);
                int color=on ? ON_ACCENT : counts[day]>0 ? BLUE : INK;
                cell.setBackground(a.shape(on ? BLUE : counts[day]>0 ? TINT : CARD,now ? BLUE : 0,14));
                cell.addView(text(String.valueOf(day),15,color,now || on || counts[day]>0),size(FIT,FIT));
                TextView dots=text(counts[day]==0 ? "" : counts[day]==1 ? "●" : counts[day]==2 ? "● ●" : "● ● ●",7,color,true);
                cell.addView(dots,size(FIT,FIT));
                cell.setContentDescription(a.day(iso)+(now ? ", сегодня" : "")+", маркетов "+counts[day]);
                cell.setSelected(on);
                tap(cell,() -> choose.accept(on && !picking ? "" : iso));
            }
            panel.addView(days);
        }
        LinearLayout actions=row();
        gap(actions,7);
        actions.addView(text("●  Есть маркет",13,BLUE,true),weight());
        actions.addView(link("Сегодня",() -> choose.accept(today)));
        if (!picking && !selected.isEmpty()) actions.addView(link("Весь месяц",() -> choose.accept("")));
        panel.addView(actions);
    }

    private void shift(int delta) {
        month.add(Calendar.MONTH,delta);
        if (picking) {
            draw();
            return;
        }
        MarketsScreen.shownMonth=new SimpleDateFormat("yyyy-MM",Locale.US).format(month.getTime());
        choose.accept("");
    }
}
