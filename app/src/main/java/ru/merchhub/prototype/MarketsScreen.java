package ru.merchhub.prototype;

import static ru.merchhub.prototype.StoreUi.*;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/** Native market screen. Dates are stored as ISO dates for existing data compatibility. */
public final class MarketsScreen {
    private static final Locale RU=new Locale("ru", "RU");
    private static String selectedMarketId=null, calendarDate="";
    static String shownMonth="";
    private static boolean calendarMode=false;
    private static int listFilter=0;
    private static int dp(MainActivity a,int n){return (int)(n*a.getResources().getDisplayMetrics().density+.5f);}
    private static LinearLayout col(MainActivity a){LinearLayout l=new LinearLayout(a);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private static TextView text(MainActivity a,String s,int size,boolean bold){TextView t=new TextView(a);t.setText(s);t.setTextSize(size);t.setTextColor(INK);if(bold)t.setTypeface(null,Typeface.BOLD);return t;}
    private static GradientDrawable shape(MainActivity a,int color,int line,int radius){GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(a,radius));if(line!=0)b.setStroke(dp(a,1),line);return b;}
    private static void space(MainActivity a,LinearLayout l,int height){View v=new View(a);l.addView(v,new LinearLayout.LayoutParams(1,dp(a,height)));}
    private static Button button(MainActivity a,String s,boolean primary,View.OnClickListener cb){Button b=new Button(a);b.setText(s);b.setAllCaps(false);b.setTextSize(14);b.setTextColor(primary?ON_ACCENT:INK);b.setBackground(shape(a,primary?BLUE:CARD,primary?0:LINE,12));b.setMinHeight(dp(a,48));b.setPadding(dp(a,12),dp(a,6),dp(a,12),dp(a,6));b.setOnClickListener(cb);return b;}
    private static LinearLayout card(MainActivity a){LinearLayout l=col(a);int p=dp(a,16);l.setPadding(p,p,p,p);l.setBackground(shape(a,CARD,LINE,18));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,0,0,dp(a,14));l.setLayoutParams(lp);return l;}
    private static EditText field(MainActivity a,LinearLayout form,String label,String value,int type) {
        EditText field=new StoreUi(a).labeledField(form,label,value,false);
        field.setInputType(type);
        return field;
    }
    private static ScrollView scroll(MainActivity a,LinearLayout body){ScrollView s=new ScrollView(a);s.setFillViewport(false);s.addView(body);return s;}
    private static void warn(MainActivity a,String s){Toast.makeText(a,s,Toast.LENGTH_LONG).show();}
    private static String displayDate(String iso){
        if(iso==null||iso.isEmpty())return "Не выбрана";
        try{SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd",Locale.US);f.setLenient(false);Date d=f.parse(iso);return new SimpleDateFormat("d MMMM yyyy",RU).format(d);}catch(Exception e){return iso;}
    }
    private static String money(double n){return NumberFormat.getNumberInstance(RU).format(n)+" ₽";}
    private static String reminder(JSONObject m){
        String due=m.optString("deadline","");if(due.isEmpty()||m.optBoolean("submitted"))return "";
        try{SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd",Locale.US);f.setLenient(false);Date d=f.parse(due);Date now=f.parse(f.format(new Date()));long days=(d.getTime()-now.getTime())/86400000L;if(days<0)return "Дедлайн подачи прошёл";if(days<=m.optInt("reminder",7))return "Напоминание: заявка до "+displayDate(due);return "";}catch(Exception e){return "";}
    }
    private static TextView status(MainActivity a,String value,boolean yes){TextView badge=text(a,(yes?"✓ ":"○ ")+value,12,true);badge.setTextColor(yes?BLUE:MUTED);badge.setPadding(dp(a,9),dp(a,6),dp(a,9),dp(a,6));badge.setBackground(shape(a,yes?TINT:StoreUi.PAPER,0,10));return badge;}

    static void select(JSONObject market) {
        selectedMarketId = market==null ? null : market.optString("id");
    }
    static void add(MainActivity a) {
        select(null);
        edit(a,null);
    }
    public static View create(MainActivity a){
        LinearLayout root=a.page();
        JSONObject selected=findMarket(a,selectedMarketId);
        if (selected!=null) {
            int p=dp(a,18);
            root.setPadding(p,dp(a,15),p,dp(a,24));
            renderDetail(a,root,selected);
        } else {
            selectedMarketId=null;
            renderList(a,root);
        }
        return scroll(a,root);
    }

    /** Return from market details to the list when Android Back is pressed. */
    public static boolean goBack(MainActivity a){
        if(selectedMarketId==null)return false;
        selectedMarketId=null;a.showPage("markets");return true;
    }

    private static JSONObject findMarket(MainActivity a,String id){
        if(id==null)return null;JSONArray arr=a.visible("markets");
        for(int i=0;i<arr.length();i++){JSONObject m=arr.optJSONObject(i);if(m!=null&&id.equals(m.optString("id")))return m;}return null;
    }
    private static String today(){return new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date());}
    private static void setSegment(MainActivity a,Button b,boolean selected){b.setTextSize(14);b.setTextColor(selected?ON_ACCENT:INK);b.setBackground(shape(a,selected?BLUE:StoreUi.CARD,selected?0:LINE,18));}
    private static void renderList(MainActivity a,LinearLayout root){
        StoreUi ui = new StoreUi(a);
        root.addView(ui.tabHeading("Маркеты",ui.circle("plus","Добавить маркет",true,() -> add(a))));
        ui.gap(root,12);
        root.addView(ui.teamButton(a.team.helper().isEmpty() ? "Я помощник · Войти по коду" : "Вернуться к смене помощника",
                () -> a.showPage("helper")),ui.size(StoreUi.FULL,StoreUi.FIT));
        ui.gap(root,12);
        LinearLayout modes=new LinearLayout(a);modes.setPadding(dp(a,3),dp(a,3),dp(a,3),dp(a,3));modes.setBackground(shape(a,StoreUi.CARD,LINE,21));
        Button list=button(a,"Список",!calendarMode,v->{calendarMode=false;calendarDate="";a.showPage("markets");});
        Button cal=button(a,"Календарь",calendarMode,v->{calendarMode=true;calendarDate="";a.showPage("markets");});setSegment(a,list,!calendarMode);setSegment(a,cal,calendarMode);
        modes.addView(list,new LinearLayout.LayoutParams(0,dp(a,48),1));modes.addView(cal,new LinearLayout.LayoutParams(0,dp(a,48),1));root.addView(modes);space(a,root,12);
        if(calendarMode){
            MarketCalendar calendar=new MarketCalendar(a,shownMonth,calendarDate,date -> {
                calendarDate=date;
                if (!date.isEmpty()) shownMonth=date.substring(0,7);
                a.showPage("markets");
            });
            root.addView(calendar.view());
            space(a,root,10);
            root.addView(text(a,calendarDate.isEmpty() ? "Маркеты за месяц" : "Маркеты на "+displayDate(calendarDate),17,true));
            space(a,root,10);
        }else{
            LinearLayout filters=new LinearLayout(a);String[] labels={"Все","Впереди","Заявки","Прошли"};
            for(int i=0;i<labels.length;i++){final int index=i;boolean active=listFilter==i;TextView f=text(a,labels[i],13,active);f.setGravity(Gravity.CENTER);f.setTextColor(active?BLUE:INK);f.setBackground(shape(a,active?StoreUi.TINT:StoreUi.CARD,active?0:LINE,20));f.setOnClickListener(v->{listFilter=index;a.showPage("markets");});LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(0,dp(a,42),1);if(i>0)fp.leftMargin=dp(a,6);filters.addView(f,fp);}
            root.addView(filters);space(a,root,14);
        }
        JSONArray arr=a.visible("markets");ArrayList<JSONObject> visible=new ArrayList<>();String now=today();
        for(int i=0;i<arr.length();i++){JSONObject m=arr.optJSONObject(i);if(m==null)continue;String date=m.optString("date","");
            if(calendarMode && (calendarDate.isEmpty() ? !date.startsWith(shownMonth+"-") : !calendarDate.equals(date))) continue;
            boolean past=m.optBoolean("salesDone") || date.compareTo(now)<0 && !MarketStock.live(m);
            if(!calendarMode&&listFilter==1&&past)continue;
            if(!calendarMode&&listFilter==3&&!past)continue;
            if(!calendarMode&&listFilter==2&&!m.optBoolean("submitted")&&!m.optBoolean("accepted"))continue;
            visible.add(m);
        }
        visible.sort((x,y)->MarketStock.live(x)!=MarketStock.live(y) ? (MarketStock.live(x) ? -1 : 1)
                : x.optString("date","9999").compareTo(y.optString("date","9999")));
        if (!calendarMode && listFilter==3) java.util.Collections.reverse(visible);
        if(visible.isEmpty()){TextView empty=text(a,arr.length()==0?"Добавьте первый маркет.":"Нет подходящих маркетов.",15,false);empty.setTextColor(MUTED);root.addView(empty);}
        for(JSONObject m:visible)root.addView(marketCard(a,m));
    }
    private static LinearLayout marketCard(MainActivity a,JSONObject m){
        LinearLayout c=card(a);String dt=m.optString("date","");
        LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(dateBadge(a,dt),new LinearLayout.LayoutParams(dp(a,54),-2));
        LinearLayout info=col(a);LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(0,-2,1);ip.leftMargin=dp(a,12);row.addView(info,ip);
        info.addView(text(a,m.optString("name"),17,true));space(a,info,5);
        TextView city=text(a,m.optString("city","").isEmpty()?"Город не указан":m.optString("city"),13,false);city.setTextColor(MUTED);info.addView(city);
        String hours=m.has("marketState") ? "  ·  "+MarketMode.clock(m.optInt("opens",600))+"–"+
                MarketMode.clock(m.optInt("closes",1140)) : "";
        TextView date=text(a,displayDate(dt)+hours,13,false);date.setTextColor(MUTED);info.addView(date);
        if(!m.optString("deadline","").isEmpty()){TextView due=text(a,"Заявка до " + displayDate(m.optString("deadline")),12,false);due.setTextColor(MUTED);info.addView(due);}
        TextView arrow=text(a,"›",28,false);arrow.setPadding(dp(a,5),0,0,0);row.addView(arrow);c.addView(row);space(a,c,8);
        String label=m.optBoolean("paid")?"Стол оплачен":m.optBoolean("accepted")?"Принята":m.optBoolean("submitted")?"Подана":"Открыта заявка";
        LinearLayout badgeRow=new LinearLayout(a);badgeRow.setGravity(Gravity.END);badgeRow.addView(status(a,label,m.optBoolean("paid")||m.optBoolean("accepted")||m.optBoolean("submitted")));c.addView(badgeRow);
        a.market.shortcut(c,m);
        c.setClickable(true);c.setFocusable(true);c.setContentDescription("Открыть маркет " + m.optString("name"));c.setOnClickListener(v->{selectedMarketId=m.optString("id");a.showPage("markets");});return c;
    }
    private static TextView dateBadge(MainActivity a,String iso){
        String day="—",month="";try{SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd",Locale.US);f.setLenient(false);Date d=f.parse(iso);day=new SimpleDateFormat("d",RU).format(d);month=new SimpleDateFormat("MMM",RU).format(d).replace(".","");}catch(Exception ignored){}
        TextView v=text(a,day+"\n"+month,15,true);v.setGravity(Gravity.CENTER);v.setTextColor(BLUE);v.setBackground(shape(a,TINT,0,12));v.setMinHeight(dp(a,52));return v;
    }
    private static void renderDetail(MainActivity a,LinearLayout root,JSONObject m){
        StoreUi ui=new StoreUi(a);
        LinearLayout heading=ui.row();
        heading.addView(ui.circle("back","Назад к списку маркетов",false,() -> {
            selectedMarketId=null;
            a.showPage("markets");
        }));
        ui.gap(heading,12);
        heading.addView(ui.text(m.optString("name"),22,INK,true),ui.weight());
        heading.addView(ui.circle("edit","Изменить маркет",false,() -> edit(a,m)));
        root.addView(heading);
        ui.gap(root,16);
        LinearLayout hero=card(a), row=ui.row();
        row.addView(dateBadge(a,m.optString("date")),ui.size(56,FIT));
        ui.gap(row,14);
        LinearLayout info=ui.column();
        info.addView(ui.text(displayDate(m.optString("date")),17,INK,true));
        ui.gap(info,4);
        String city=m.optString("city","");
        info.addView(ui.text(city.isEmpty() ? "Город не указан" : city,15,MUTED,false));
        row.addView(info,ui.weight());
        hero.addView(row);
        root.addView(hero);
        if (MarketMode.managed(m)) {
            LinearLayout actions=card(a);
            a.market.shortcut(actions,m);
            root.addView(actions);
        }
        LinearLayout steps=card(a);steps.addView(text(a,"Участие",17,true));space(a,steps,8);
        step(a,steps,"Заявка подана",m.optBoolean("submitted"),m.optString("deadline","").isEmpty()?"":"Заявка до " + displayDate(m.optString("deadline")));
        step(a,steps,"Заявка принята",m.optBoolean("accepted"),"");
        step(a,steps,"Стол оплачен",m.optBoolean("paid"),m.has("tableCost")&&!m.isNull("tableCost")?"Стоимость: " + money(m.optDouble("tableCost",0)):"Стоимость не указана");
        space(a,steps,6);steps.addView(ui.button("Изменить данные и статусы",false,() -> edit(a,m)));root.addView(steps);
        if (!m.optString("deadline","").isEmpty() && !m.optBoolean("submitted")) {
            LinearLayout reminderCard=card(a);
            reminderCard.setBackground(shape(a,TINT,0,18));
            reminderCard.addView(ui.text(MarketEditor.notice(m.optInt("reminder",7)),16,BLUE,true));
            ui.gap(reminderCard,4);
            reminderCard.addView(ui.text("Напомним о сроке подачи заявки при открытии приложения",14,INK,false));
            root.addView(reminderCard);
        }
        root.addView(text(a,"Пометки",20,true));space(a,root,8);LinearLayout notesCard=card(a);JSONArray notes=m.optJSONArray("notes");
        if(notes==null||notes.length()==0){TextView empty=text(a,"Добавьте список дел для этого маркета",13,false);empty.setTextColor(MUTED);notesCard.addView(empty);space(a,notesCard,8);}else{
            for(int n=0;n<notes.length();n++){JSONObject item=notes.optJSONObject(n);if(item==null)continue;LinearLayout nr=new LinearLayout(a);nr.setGravity(Gravity.CENTER_VERTICAL);
                CheckBox check=new CheckBox(a);check.setButtonTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{BLUE,MUTED}));check.setText(item.optString("text",""));check.setTextColor(INK);check.setTextSize(14);check.setChecked(item.optBoolean("done"));
                check.setOnCheckedChangeListener((b,checked)->{try{item.put("done",checked);a.persist();}catch(Exception e){warn(a,"Не удалось сохранить пометку");}});nr.addView(check,new LinearLayout.LayoutParams(0,-2,1));
                Button remove=button(a,"×",false,v->confirmRemoveNote(a,m,item));remove.setTextSize(20);remove.setContentDescription("Удалить пометку " + item.optString("text",""));nr.addView(remove,new LinearLayout.LayoutParams(dp(a,48),dp(a,48)));notesCard.addView(nr);}
        }
        notesCard.addView(button(a,"+ Добавить пометку",false,v->addNote(a,m)));root.addView(notesCard);
        root.addView(a.archive.remove("markets",m,() -> a.selectTab("markets")),new LinearLayout.LayoutParams(-1,-2));
        if (m.has("marketState")) return;
        root.addView(text(a,"После маркета",20,true));space(a,root,8);LinearLayout results=card(a);
        if (m.optInt("receiptCount")>0) {
            results.addView(text(a,"Выручка по чекам · "+money(m.optDouble("revenue",0)),16,true));
            space(a,results,8);
            results.addView(button(a,"Посмотреть чеки",false,v -> a.sales().history(null,m)));
            if (!m.optBoolean("salesDone")) {
                results.addView(button(a,"Завершить продажи",true,v ->
                        new MerchDialog.Builder(a).setTitle("Завершить продажи?")
                                .setMessage("Проданные товары уже списаны по чекам. Добавить новые чеки после закрытия нельзя.")
                                .setNegativeButton("Отмена",null)
                                .setPositiveButton("Завершить",(d,w) -> {
                                    try {m.put("salesDone",true);a.persist();a.showPage("markets");}
                                    catch (org.json.JSONException e) {warn(a,"Не удалось завершить продажи");}
                                }).show()));
            }
        }
        else if(m.optBoolean("salesDone")){results.addView(text(a,"Выручка: "+money(m.optDouble("revenue",0))+" · продажи списаны",15,true));}
        else{TextView msg=text(a,"Для прошедшего маркета без чеков и резерва",14,false);msg.setTextColor(MUTED);results.addView(msg);space(a,results,10);results.addView(button(a,"Внести продажи вручную",false,v->sales(a,m)));}root.addView(results);
    }
    private static void step(MainActivity a,LinearLayout parent,String title,boolean done,String detail){
        LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,dp(a,5),0,dp(a,5));
        TextView dot=text(a,done?"✓":"○",17,true);dot.setGravity(Gravity.CENTER);dot.setTextColor(done?ON_ACCENT:BLUE);dot.setBackground(shape(a,done?BLUE:TINT,done?0:LINE,20));row.addView(dot,new LinearLayout.LayoutParams(dp(a,34),dp(a,34)));spaceHorizontal(a,row,12);
        LinearLayout labels=col(a);labels.addView(text(a,title,15,true));if(!detail.isEmpty()){TextView sub=text(a,detail,12,false);sub.setTextColor(MUTED);labels.addView(sub);}row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));parent.addView(row);
    }
    private static void spaceHorizontal(MainActivity a,LinearLayout l,int width){l.addView(new View(a),new LinearLayout.LayoutParams(dp(a,width),1));}
    private static void addNote(MainActivity a,JSONObject m){
        LinearLayout form=col(a);int p=dp(a,20);form.setPadding(p,0,p,0);EditText value=field(a,form,"Текст пометки","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        MerchDialog d=new MerchDialog.Builder(a).setTitle("Новая пометка").setView(form).setNegativeButton("Отмена",null).setPositiveButton("Добавить",null).create();
        d.setOnShowListener(x->d.getButton(MerchDialog.BUTTON_POSITIVE).setOnClickListener(v->{String s=value.getText().toString().trim();if(s.isEmpty()){value.setError("Введите текст пометки");return;}try{JSONArray notes=m.optJSONArray("notes");if(notes==null){notes=new JSONArray();m.put("notes",notes);}JSONObject n=new JSONObject();n.put("id",UUID.randomUUID().toString());n.put("text",s);n.put("done",false);notes.put(n);a.persist();d.dismiss();a.showPage("markets");}catch(Exception e){warn(a,"Не удалось сохранить пометку");}}));d.show();
    }
    private static void confirmRemoveNote(MainActivity a,JSONObject m,JSONObject note){
        new MerchDialog.Builder(a).setTitle("Удалить пометку?").setMessage(note.optString("text","")).setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{JSONArray notes=m.optJSONArray("notes");if(notes==null)return;for(int i=0;i<notes.length();i++)if(notes.optJSONObject(i)==note){notes.remove(i);a.persist();a.showPage("markets");break;}}).show();
    }
    private static void edit(MainActivity a,JSONObject old) {
        new MarketEditor(a,old).show();
    }

    private static void sales(MainActivity a,JSONObject m){
        if(m.has("marketState") || m.optBoolean("salesDone") || m.optInt("receiptCount")>0){warn(a,"Продажи уже списаны");return;}
        LinearLayout l=col(a);int pad=dp(a,20);l.setPadding(pad,0,pad,0);EditText rev=field(a,l,"Выручка, ₽","",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        l.addView(text(a,"Продано со склада (повторное списание недоступно)",14,false));JSONArray products=a.visible("products");ArrayList<JSONObject> ps=new ArrayList<>();ArrayList<EditText> quantities=new ArrayList<>();
        for(int i=0;i<products.length();i++){JSONObject p=products.optJSONObject(i);if(p==null)continue;ps.add(p);quantities.add(field(a,l,p.optString("name")+" · доступно "+a.free(p),"0",InputType.TYPE_CLASS_NUMBER));}
        MerchDialog d=new MerchDialog.Builder(a).setTitle("Результаты: "+m.optString("name")).setView(scroll(a,l)).setNegativeButton("Отмена",null).setPositiveButton("Сохранить и списать",null).create();
        d.setOnShowListener(x->d.getButton(MerchDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(m.optBoolean("salesDone")){warn(a,"Продажи уже списаны");d.dismiss();return;}double revenue;int[] q=new int[ps.size()];try{revenue=Double.parseDouble(rev.getText().toString().replace(',','.'));if(!Double.isFinite(revenue)||revenue<0)throw new NumberFormatException();for(int i=0;i<q.length;i++){q[i]=Integer.parseInt(quantities.get(i).getText().toString());if(q[i]<0||q[i]>a.free(ps.get(i)))throw new NumberFormatException();}}catch(Exception e){warn(a,"Проверьте выручку и количества: они не должны превышать остатки");return;}try{JSONArray lines=new JSONArray();for(int i=0;i<q.length;i++)if(q[i]>0){JSONObject p=ps.get(i);JSONObject line=new JSONObject();line.put("productId",p.optString("id"));line.put("name",p.optString("name"));line.put("quantity",q[i]);lines.put(line);}for(int i=0;i<q.length;i++)SaleBook.stock(ps.get(i),ps.get(i).optInt("stock")-q[i]);m.put("revenue",revenue);m.put("sales",lines);m.put("salesDone",true);a.persist();d.dismiss();a.showPage("markets");}catch(Exception e){warn(a,"Не удалось сохранить продажи");}}));d.show();
    }
}
