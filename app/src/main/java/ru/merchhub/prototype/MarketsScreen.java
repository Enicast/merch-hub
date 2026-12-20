package ru.merchhub.prototype;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CalendarView;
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
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/** Native market screen. Dates are stored as ISO dates for existing data compatibility. */
public final class MarketsScreen {
    private static final int INK=StoreUi.INK, GREEN=StoreUi.BLUE, PALE=StoreUi.CARD;
    private static final int MUTED=StoreUi.MUTED, LINE=StoreUi.LINE, ACCENT=StoreUi.BLUE, SOFT_GREEN=StoreUi.TINT;
    private static final Locale RU=new Locale("ru", "RU");
    private static String selectedMarketId=null, calendarDate="";
    private static boolean calendarMode=false;
    private static int listFilter=0;
    private static int dp(MainActivity a,int n){return (int)(n*a.getResources().getDisplayMetrics().density+.5f);}
    private static LinearLayout col(MainActivity a){LinearLayout l=new LinearLayout(a);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private static TextView text(MainActivity a,String s,int size,boolean bold){TextView t=new TextView(a);t.setText(s);t.setTextSize(size);t.setTextColor(INK);if(bold)t.setTypeface(null,Typeface.BOLD);return t;}
    private static GradientDrawable shape(MainActivity a,int color,int line,int radius){GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(a,radius));if(line!=0)b.setStroke(dp(a,1),line);return b;}
    private static void space(MainActivity a,LinearLayout l,int height){View v=new View(a);l.addView(v,new LinearLayout.LayoutParams(1,dp(a,height)));}
    private static Button button(MainActivity a,String s,boolean primary,View.OnClickListener cb){Button b=new Button(a);b.setText(s);b.setAllCaps(false);b.setTextSize(14);b.setTextColor(primary?Color.WHITE:INK);b.setBackground(shape(a,primary?GREEN:PALE,primary?0:LINE,12));b.setMinHeight(dp(a,48));b.setPadding(dp(a,12),dp(a,6),dp(a,12),dp(a,6));b.setOnClickListener(cb);return b;}
    private static LinearLayout card(MainActivity a){LinearLayout l=col(a);int p=dp(a,16);l.setPadding(p,p,p,p);l.setBackground(shape(a,PALE,LINE,18));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,0,0,dp(a,14));l.setLayoutParams(lp);return l;}
    private static EditText field(MainActivity a,LinearLayout l,String label,String value,int type){TextView title=text(a,label,14,true);title.setPadding(0,dp(a,10),0,dp(a,3));l.addView(title);EditText e=new EditText(a);e.setSingleLine(true);e.setInputType(type);e.setText(value);e.setTextColor(INK);e.setTextSize(16);l.addView(e);return e;}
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
    /** A button holds a canonical yyyy-MM-dd date in its tag. No keyboard entry. */
    private static Button dateField(MainActivity a,LinearLayout form,String label,String iso,boolean optional){
        TextView title=text(a,label,14,true);title.setPadding(0,dp(a,10),0,dp(a,3));form.addView(title);
        LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);
        Button pick=button(a,"",false,null);pick.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);pick.setTag(iso==null?"":iso);
        pick.setText("📅  "+displayDate(String.valueOf(pick.getTag())));pick.setContentDescription(label+": "+displayDate(String.valueOf(pick.getTag())));
        pick.setOnClickListener(v->{Calendar initial=Calendar.getInstance();String old=String.valueOf(pick.getTag());try{SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd",Locale.US);f.setLenient(false);initial.setTime(f.parse(old));}catch(Exception ignored){}
            DatePickerDialog d=new DatePickerDialog(a,(view,year,month,day)->{String value=String.format(Locale.US,"%04d-%02d-%02d",year,month+1,day);pick.setTag(value);pick.setText("📅  "+displayDate(value));pick.setContentDescription(label+": "+displayDate(value));},initial.get(Calendar.YEAR),initial.get(Calendar.MONTH),initial.get(Calendar.DAY_OF_MONTH));d.show();});
        row.addView(pick,new LinearLayout.LayoutParams(0,-2,1));
        if(optional){Button clear=button(a,"Очистить",false,v->{pick.setTag("");pick.setText("📅  Не выбрана");pick.setContentDescription(label+": Не выбрана");});LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.setMargins(dp(a,8),0,0,0);row.addView(clear,lp);}
        form.addView(row);return pick;
    }
    private static TextView status(MainActivity a,String value,boolean yes){TextView badge=text(a,(yes?"✓ ":"○ ")+value,12,true);badge.setTextColor(yes?GREEN:MUTED);badge.setPadding(dp(a,9),dp(a,6),dp(a,9),dp(a,6));badge.setBackground(shape(a,yes?SOFT_GREEN:StoreUi.PAPER,0,10));return badge;}

    static void select(JSONObject market) {
        selectedMarketId = market==null ? null : market.optString("id");
    }
    static void add(MainActivity a) {
        select(null);
        edit(a,null);
    }
    public static View create(MainActivity a){
        LinearLayout root=col(a);int p=dp(a,18);root.setPadding(p,dp(a,15),p,dp(a,24));
        JSONObject selected=findMarket(a,selectedMarketId);
        if(selected!=null) renderDetail(a,root,selected); else {selectedMarketId=null;renderList(a,root);}
        return scroll(a,root);
    }

    /** Return from market details to the list when Android Back is pressed. */
    public static boolean goBack(MainActivity a){
        if(selectedMarketId==null)return false;
        selectedMarketId=null;a.showPage("markets");return true;
    }

    private static JSONObject findMarket(MainActivity a,String id){
        if(id==null)return null;JSONArray arr=a.items("markets");
        for(int i=0;i<arr.length();i++){JSONObject m=arr.optJSONObject(i);if(m!=null&&id.equals(m.optString("id")))return m;}return null;
    }
    private static String today(){return new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date());}
    private static void setSegment(MainActivity a,Button b,boolean selected){b.setTextSize(14);b.setTextColor(selected?Color.WHITE:INK);b.setBackground(shape(a,selected?GREEN:StoreUi.CARD,selected?0:LINE,18));}
    private static void renderList(MainActivity a,LinearLayout root){
        TodayScreen ui = new TodayScreen(a);
        root.addView(ui.storeHeader("markets"));
        ui.gap(root,10);
        root.addView(ui.heading("Маркеты",null,ui.circle("plus","Добавить маркет",true,() -> add(a))));
        ui.gap(root,14);
        LinearLayout modes=new LinearLayout(a);modes.setPadding(dp(a,3),dp(a,3),dp(a,3),dp(a,3));modes.setBackground(shape(a,StoreUi.CARD,LINE,21));
        Button list=button(a,"☰  Список",!calendarMode,v->{calendarMode=false;calendarDate="";a.showPage("markets");});
        Button cal=button(a,"▦  Календарь",calendarMode,v->{calendarMode=true;calendarDate="";a.showPage("markets");});setSegment(a,list,!calendarMode);setSegment(a,cal,calendarMode);
        modes.addView(list,new LinearLayout.LayoutParams(0,dp(a,48),1));modes.addView(cal,new LinearLayout.LayoutParams(0,dp(a,48),1));root.addView(modes);space(a,root,12);
        if(calendarMode){
            CalendarView calendar=new CalendarView(a);calendar.setShowWeekNumber(false);
            if(!calendarDate.isEmpty())try{SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd",Locale.US);calendar.setDate(f.parse(calendarDate).getTime(),false,true);}catch(Exception ignored){}
            calendar.setOnDateChangeListener((v,year,month,day)->{calendarDate=String.format(Locale.US,"%04d-%02d-%02d",year,month+1,day);a.showPage("markets");});
            root.addView(calendar,new LinearLayout.LayoutParams(-1,dp(a,300)));space(a,root,8);
            TextView subtitle=text(a,calendarDate.isEmpty()?"Выберите день в календаре":"Маркеты на " + displayDate(calendarDate),14,true);subtitle.setTextColor(MUTED);root.addView(subtitle);space(a,root,8);
        }else{
            LinearLayout filters=new LinearLayout(a);String[] labels={"Все","Впереди","Заявки","Прошли"};
            for(int i=0;i<labels.length;i++){final int index=i;boolean active=listFilter==i;TextView f=text(a,labels[i],13,active);f.setGravity(Gravity.CENTER);f.setTextColor(active?ACCENT:INK);f.setBackground(shape(a,active?StoreUi.TINT:StoreUi.CARD,active?0:LINE,20));f.setOnClickListener(v->{listFilter=index;a.showPage("markets");});LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(0,dp(a,42),1);if(i>0)fp.leftMargin=dp(a,6);filters.addView(f,fp);}
            root.addView(filters);space(a,root,14);
        }
        JSONArray arr=a.items("markets");ArrayList<JSONObject> visible=new ArrayList<>();String now=today();
        for(int i=0;i<arr.length();i++){JSONObject m=arr.optJSONObject(i);if(m==null)continue;String date=m.optString("date","");
            if(calendarMode&&!calendarDate.isEmpty()&&!calendarDate.equals(date))continue;
            boolean past=m.optBoolean("salesDone") || date.compareTo(now)<0 && !MarketStock.live(m);
            if(!calendarMode&&listFilter==1&&past)continue;
            if(!calendarMode&&listFilter==3&&!past)continue;
            if(!calendarMode&&listFilter==2&&!m.optBoolean("submitted")&&!m.optBoolean("accepted"))continue;
            visible.add(m);
        }
        visible.sort((x,y)->x.optString("date","9999").compareTo(y.optString("date","9999")));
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
        TextView v=text(a,day+"\n"+month,15,true);v.setGravity(Gravity.CENTER);v.setTextColor(GREEN);v.setBackground(shape(a,SOFT_GREEN,0,12));v.setMinHeight(dp(a,52));return v;
    }
    private static void renderDetail(MainActivity a,LinearLayout root,JSONObject m){
        LinearLayout heading=new LinearLayout(a);heading.setGravity(Gravity.CENTER_VERTICAL);Button back=button(a,"‹",false,v->{selectedMarketId=null;a.showPage("markets");});back.setTextSize(28);back.setContentDescription("Назад к списку маркетов");heading.addView(back,new LinearLayout.LayoutParams(dp(a,48),dp(a,48)));spaceHorizontal(a,heading,10);heading.addView(text(a,m.optString("name"),22,true),new LinearLayout.LayoutParams(0,-2,1));root.addView(heading);space(a,root,14);
        LinearLayout hero=card(a);LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);row.addView(a.new AppIcon("markets",GREEN),new LinearLayout.LayoutParams(dp(a,46),dp(a,46)));spaceHorizontal(a,row,14);LinearLayout info=col(a);info.addView(text(a,m.optString("name"),18,true));space(a,info,5);TextView subtitle=text(a,(m.optString("city","").isEmpty()?"Город не указан":m.optString("city"))+"\n"+displayDate(m.optString("date","")),14,false);subtitle.setTextColor(MUTED);subtitle.setLineSpacing(dp(a,3),1);info.addView(subtitle);row.addView(info,new LinearLayout.LayoutParams(0,-2,1));hero.addView(row);root.addView(hero);
        if (MarketMode.managed(m)) {
            LinearLayout actions=card(a);
            a.market.shortcut(actions,m);
            root.addView(actions);
        }
        LinearLayout steps=card(a);steps.addView(text(a,"Участие",17,true));space(a,steps,8);
        step(a,steps,"Заявка подана",m.optBoolean("submitted"),m.optString("deadline","").isEmpty()?"":"Заявка до " + displayDate(m.optString("deadline")));
        step(a,steps,"Заявка принята",m.optBoolean("accepted"),"");
        step(a,steps,"Стол оплачен",m.optBoolean("paid"),m.has("tableCost")&&!m.isNull("tableCost")?"Стоимость: " + money(m.optDouble("tableCost",0)):"Стоимость не указана");
        space(a,steps,6);steps.addView(button(a,"Изменить данные и статусы",false,v->edit(a,m)));root.addView(steps);
        LinearLayout reminderCard=card(a);reminderCard.setBackground(shape(a,StoreUi.TINT,0,18));reminderCard.addView(text(a,"Напоминание: за " + m.optInt("reminder",7) + " дн.",16,true));space(a,reminderCard,4);TextView reminderText=text(a,"О дедлайне заявки — при открытии приложения",13,false);reminderText.setTextColor(MUTED);reminderCard.addView(reminderText);root.addView(reminderCard);
        root.addView(text(a,"Пометки",20,true));space(a,root,8);LinearLayout notesCard=card(a);JSONArray notes=m.optJSONArray("notes");
        if(notes==null||notes.length()==0){TextView empty=text(a,"Добавьте список дел для этого маркета",13,false);empty.setTextColor(MUTED);notesCard.addView(empty);space(a,notesCard,8);}else{
            for(int n=0;n<notes.length();n++){JSONObject item=notes.optJSONObject(n);if(item==null)continue;LinearLayout nr=new LinearLayout(a);nr.setGravity(Gravity.CENTER_VERTICAL);
                CheckBox check=new CheckBox(a);check.setButtonTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{GREEN,MUTED}));check.setText(item.optString("text",""));check.setTextColor(INK);check.setTextSize(14);check.setChecked(item.optBoolean("done"));
                check.setOnCheckedChangeListener((b,checked)->{try{item.put("done",checked);a.persist();}catch(Exception e){warn(a,"Не удалось сохранить пометку");}});nr.addView(check,new LinearLayout.LayoutParams(0,-2,1));
                Button remove=button(a,"×",false,v->confirmRemoveNote(a,m,item));remove.setTextSize(20);remove.setContentDescription("Удалить пометку " + item.optString("text",""));nr.addView(remove,new LinearLayout.LayoutParams(dp(a,48),dp(a,48)));notesCard.addView(nr);}
        }
        notesCard.addView(button(a,"+ Добавить пометку",false,v->addNote(a,m)));root.addView(notesCard);
        if (m.has("marketState")) return;
        root.addView(text(a,"После маркета",20,true));space(a,root,8);LinearLayout results=card(a);
        if (m.optInt("receiptCount")>0) {
            results.addView(text(a,"Выручка по чекам · "+money(m.optDouble("revenue",0)),16,true));
            space(a,results,8);
            results.addView(button(a,"Посмотреть чеки",false,v -> a.sales().history(null,m)));
            if (!m.optBoolean("salesDone")) {
                results.addView(button(a,"Завершить продажи",true,v ->
                        new AlertDialog.Builder(a).setTitle("Завершить продажи?")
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
        TextView dot=text(a,done?"✓":"○",17,true);dot.setGravity(Gravity.CENTER);dot.setTextColor(done?Color.WHITE:ACCENT);dot.setBackground(shape(a,done?GREEN:0xfff7efe5,done?0:0xffd5c6b7,20));row.addView(dot,new LinearLayout.LayoutParams(dp(a,34),dp(a,34)));spaceHorizontal(a,row,12);
        LinearLayout labels=col(a);labels.addView(text(a,title,15,true));if(!detail.isEmpty()){TextView sub=text(a,detail,12,false);sub.setTextColor(MUTED);labels.addView(sub);}row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));parent.addView(row);
    }
    private static void spaceHorizontal(MainActivity a,LinearLayout l,int width){l.addView(new View(a),new LinearLayout.LayoutParams(dp(a,width),1));}
    private static void addNote(MainActivity a,JSONObject m){
        LinearLayout form=col(a);int p=dp(a,20);form.setPadding(p,0,p,0);EditText value=field(a,form,"Текст пометки","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Новая пометка").setView(form).setNegativeButton("Отмена",null).setPositiveButton("Добавить",null).create();
        d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String s=value.getText().toString().trim();if(s.isEmpty()){value.setError("Введите текст пометки");return;}try{JSONArray notes=m.optJSONArray("notes");if(notes==null){notes=new JSONArray();m.put("notes",notes);}JSONObject n=new JSONObject();n.put("id",UUID.randomUUID().toString());n.put("text",s);n.put("done",false);notes.put(n);a.persist();d.dismiss();a.showPage("markets");}catch(Exception e){warn(a,"Не удалось сохранить пометку");}}));d.show();
    }
    private static void confirmRemoveNote(MainActivity a,JSONObject m,JSONObject note){
        new AlertDialog.Builder(a).setTitle("Удалить пометку?").setMessage(note.optString("text","")).setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{JSONArray notes=m.optJSONArray("notes");if(notes==null)return;for(int i=0;i<notes.length();i++)if(notes.optJSONObject(i)==note){notes.remove(i);a.persist();a.showPage("markets");break;}}).show();
    }
    private static void edit(MainActivity a,JSONObject old){
        JSONObject m=old==null?new JSONObject():old;LinearLayout l=col(a);int p=dp(a,20);l.setPadding(p,0,p,dp(a,12));
        int t=InputType.TYPE_CLASS_TEXT,n=InputType.TYPE_CLASS_NUMBER;
        EditText name=field(a,l,"Название",m.optString("name",""),t),city=field(a,l,"Город",m.optString("city",""),t);
        Button date=dateField(a,l,"Дата маркета",m.optString("date",""),false),deadline=dateField(a,l,"Дедлайн заявки",m.optString("deadline",""),true);
        EditText rem=field(a,l,"Напомнить за дней",m.optString("reminder","7"),n);
        EditText table=field(a,l,"Стоимость стола, ₽ (необязательно)",m.has("tableCost")&&!m.isNull("tableCost")?m.optString("tableCost",""):"",n|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if (m.has("finalReport")) table.setEnabled(false);
        CheckBox submitted=new CheckBox(a),accepted=new CheckBox(a),paid=new CheckBox(a);submitted.setText("Заявка подана");accepted.setText("Заявка принята");paid.setText("Стол оплачен");submitted.setChecked(m.optBoolean("submitted"));accepted.setChecked(m.optBoolean("accepted"));paid.setChecked(m.optBoolean("paid"));l.addView(submitted);l.addView(accepted);l.addView(paid);TextView info=text(a,"Напоминание отображается при открытии приложения.",13,false);info.setTextColor(MUTED);l.addView(info);
        AlertDialog d=new AlertDialog.Builder(a).setTitle(old==null?"Новый маркет":"Изменить маркет").setView(scroll(a,l)).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String nm=name.getText().toString().trim(),dt=String.valueOf(date.getTag()),dd=String.valueOf(deadline.getTag());int days;double cost=0;String raw=table.getText().toString().trim().replace(',','.');
            try{days=Integer.parseInt(rem.getText().toString());if(!raw.isEmpty()){cost=Double.parseDouble(raw);if(!Double.isFinite(cost)||cost<0)throw new NumberFormatException();}}catch(Exception e){warn(a,"Проверьте число дней и стоимость стола");return;}
            if(nm.isEmpty()||dt.isEmpty()||days<0||days>3650){warn(a,"Укажите название, дату маркета и число дней");return;}
            try{if(old==null)m.put("id",UUID.randomUUID().toString());m.put("name",nm);m.put("city",city.getText().toString().trim());m.put("date",dt);m.put("deadline",dd);m.put("reminder",days);m.put("submitted",submitted.isChecked());m.put("accepted",accepted.isChecked());m.put("paid",paid.isChecked());if(raw.isEmpty())m.remove("tableCost");else m.put("tableCost",cost);if(old==null){m.put("salesDone",false);a.items("markets").put(m);}a.persist();d.dismiss();a.showPage("markets");}catch(Exception e){warn(a,"Не удалось сохранить маркет");}
        }));d.show();
    }
    private static void sales(MainActivity a,JSONObject m){
        if(m.has("marketState") || m.optBoolean("salesDone") || m.optInt("receiptCount")>0){warn(a,"Продажи уже списаны");return;}
        LinearLayout l=col(a);int pad=dp(a,20);l.setPadding(pad,0,pad,0);EditText rev=field(a,l,"Выручка, ₽","",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        l.addView(text(a,"Продано со склада (повторное списание недоступно)",14,false));JSONArray products=a.items("products");ArrayList<JSONObject> ps=new ArrayList<>();ArrayList<EditText> quantities=new ArrayList<>();
        for(int i=0;i<products.length();i++){JSONObject p=products.optJSONObject(i);if(p==null)continue;ps.add(p);quantities.add(field(a,l,p.optString("name")+" · доступно "+a.free(p),"0",InputType.TYPE_CLASS_NUMBER));}
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Результаты: "+m.optString("name")).setView(scroll(a,l)).setNegativeButton("Отмена",null).setPositiveButton("Сохранить и списать",null).create();
        d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(m.optBoolean("salesDone")){warn(a,"Продажи уже списаны");d.dismiss();return;}double revenue;int[] q=new int[ps.size()];try{revenue=Double.parseDouble(rev.getText().toString().replace(',','.'));if(!Double.isFinite(revenue)||revenue<0)throw new NumberFormatException();for(int i=0;i<q.length;i++){q[i]=Integer.parseInt(quantities.get(i).getText().toString());if(q[i]<0||q[i]>a.free(ps.get(i)))throw new NumberFormatException();}}catch(Exception e){warn(a,"Проверьте выручку и количества: они не должны превышать остатки");return;}try{JSONArray lines=new JSONArray();for(int i=0;i<q.length;i++)if(q[i]>0){JSONObject p=ps.get(i);JSONObject line=new JSONObject();line.put("productId",p.optString("id"));line.put("name",p.optString("name"));line.put("quantity",q[i]);lines.put(line);}for(int i=0;i<q.length;i++)SaleBook.stock(ps.get(i),ps.get(i).optInt("stock")-q[i]);m.put("revenue",revenue);m.put("sales",lines);m.put("salesDone",true);a.persist();d.dismiss();a.showPage("markets");}catch(Exception e){warn(a,"Не удалось сохранить продажи");}}));d.show();
    }
}
