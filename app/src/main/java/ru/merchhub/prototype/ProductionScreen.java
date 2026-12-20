package ru.merchhub.prototype;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.view.View;
import android.view.Gravity;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

public final class ProductionScreen {
    private static final int INK=StoreUi.INK, GREEN=StoreUi.BLUE, PALE=StoreUi.CARD,
            MUTED=StoreUi.MUTED, BORDER=StoreUi.LINE, TERRACOTTA=StoreUi.BLUE;
    private static int dp(MainActivity a,int n){return (int)(n*a.getResources().getDisplayMetrics().density+.5f);}
    private static LinearLayout col(MainActivity a){LinearLayout l=new LinearLayout(a);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private static TextView text(MainActivity a,String s,int size,boolean bold){TextView t=new TextView(a);t.setText(s);t.setTextSize(size);t.setTextColor(INK);t.setLineSpacing(dp(a,2),1f);if(bold)t.setTypeface(null,Typeface.BOLD);return t;}
    private static GradientDrawable background(MainActivity a,int color,int stroke,int radius){GradientDrawable bg=new GradientDrawable();bg.setColor(color);if(stroke!=0)bg.setStroke(dp(a,1),stroke);bg.setCornerRadius(dp(a,radius));return bg;}
    private static Button button(MainActivity a,String s,View.OnClickListener cb){Button b=new Button(a);b.setText(s);b.setTextSize(15);b.setAllCaps(false);b.setTypeface(null,Typeface.BOLD);b.setTextColor(Color.WHITE);b.setBackground(background(a,GREEN,0,14));b.setMinHeight(dp(a,48));b.setPadding(dp(a,16),0,dp(a,16),0);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(a,50));lp.setMargins(0,dp(a,7),0,dp(a,5));b.setLayoutParams(lp);b.setOnClickListener(cb);return b;}
    private static Button secondary(MainActivity a,String s,View.OnClickListener cb){Button b=button(a,s,cb);b.setBackground(background(a,PALE,BORDER,12));b.setTextColor(INK);return b;}
    private static class TileIcon extends View {
        private final String kind; private final Paint p=new Paint(3);
        TileIcon(MainActivity a,String kind){super(a);this.kind=kind;setBackground(background(a,StoreUi.TINT,0,12));}
        protected void onDraw(Canvas c){super.onDraw(c);c.save();c.scale(getWidth()/48f,getHeight()/48f);p.setColor("box".equals(kind)?TERRACOTTA:GREEN);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.2f);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);
            if("box".equals(kind)){android.graphics.Path path=new android.graphics.Path();path.moveTo(11,18);path.lineTo(24,11);path.lineTo(37,18);path.lineTo(37,31);path.lineTo(24,38);path.lineTo(11,31);path.close();c.drawPath(path,p);c.drawLine(11,18,24,25,p);c.drawLine(37,18,24,25,p);c.drawLine(24,25,24,38,p);}
            else {c.drawRoundRect(10,17,38,31,3,3,p);c.drawRect(15,9,33,18,p);c.drawRect(15,26,33,37,p);c.drawLine(30,22,33,22,p);}c.restore();}
    }
    private static LinearLayout iconRow(MainActivity a,String kind,String title,String subtitle){LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setOrientation(LinearLayout.HORIZONTAL);row.addView(new TileIcon(a,kind),new LinearLayout.LayoutParams(dp(a,52),dp(a,52)));LinearLayout stack=col(a);LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(0,-2,1);sp.leftMargin=dp(a,12);row.addView(stack,sp);stack.addView(text(a,title,17,true));TextView sub=text(a,subtitle,14,false);sub.setTextColor(MUTED);stack.addView(sub);return row;}
    private static LinearLayout card(MainActivity a){LinearLayout l=col(a);int p=dp(a,16);l.setPadding(p,p,p,p);l.setBackground(background(a,PALE,BORDER,18));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,0,0,dp(a,12));l.setLayoutParams(lp);return l;}
    private static void heading(MainActivity a,LinearLayout parent,String title){TextView h=text(a,title,20,true);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(a,19),0,dp(a,10));parent.addView(h,lp);}
    private static EditText field(MainActivity a,LinearLayout l,String label,String value,int type){TextView caption=text(a,label,14,true);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.setMargins(0,dp(a,12),0,dp(a,4));l.addView(caption,cp);EditText e=new EditText(a);e.setSingleLine(true);e.setInputType(type);e.setText(value);e.setTextColor(INK);e.setTextSize(16);e.setPadding(dp(a,12),0,dp(a,12),0);e.setBackground(background(a,Color.WHITE,BORDER,12));l.addView(e,new LinearLayout.LayoutParams(-1,dp(a,48)));return e;}
    private static TextView dateField(MainActivity a,LinearLayout parent,String label,String initial,boolean optional){
        TextView caption=text(a,label,14,true);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.setMargins(0,dp(a,12),0,dp(a,4));parent.addView(caption,cp);
        TextView value=text(a,"",16,false);value.setGravity(android.view.Gravity.CENTER_VERTICAL);value.setPadding(dp(a,12),0,dp(a,12),0);value.setBackground(background(a,Color.WHITE,BORDER,12));value.setMinHeight(dp(a,48));value.setTag(initial==null?"":initial);showDate(value);value.setOnClickListener(v->{Calendar cal=Calendar.getInstance();String old=String.valueOf(value.getTag());if(!old.isEmpty()&&validDate(old))try{cal.setTime(new SimpleDateFormat("yyyy-MM-dd",Locale.US).parse(old));}catch(Exception ignored){}new DatePickerDialog(a,(picker,y,m,d)->{value.setTag(String.format(Locale.US,"%04d-%02d-%02d",y,m+1,d));showDate(value);},cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show();});parent.addView(value,new LinearLayout.LayoutParams(-1,dp(a,48)));
        if(optional){TextView clear=text(a,"Очистить дату",13,true);clear.setTextColor(TERRACOTTA);clear.setPadding(0,dp(a,8),0,dp(a,5));clear.setOnClickListener(v->{value.setTag("");showDate(value);});parent.addView(clear);}
        return value;
    }
    private static String readableDate(String raw){if(raw==null||raw.isEmpty())return "Не указана";if(validDate(raw))try{return new SimpleDateFormat("dd.MM.yyyy",Locale.US).format(new SimpleDateFormat("yyyy-MM-dd",Locale.US).parse(raw));}catch(Exception ignored){}return raw;}
    private static void showDate(TextView value){String raw=String.valueOf(value.getTag());String shown=raw.isEmpty()?"Выбрать дату":readableDate(raw);value.setText(shown+"  ▾");value.setContentDescription("Выбрать дату: "+shown);}
    private static ScrollView scroll(MainActivity a,LinearLayout body){ScrollView s=new ScrollView(a);s.addView(body);return s;}
    private static void warn(MainActivity a,String s){Toast.makeText(a,s,Toast.LENGTH_LONG).show();}
    private static boolean validDate(String s){if(s.isEmpty())return true;try{SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd",Locale.US);f.setLenient(false);return s.matches("\\d{4}-\\d{2}-\\d{2}")&&f.format(f.parse(s)).equals(s);}catch(Exception e){return false;}}
    private static Spinner spinner(MainActivity a,LinearLayout parent,String label,String[] options,String chosen){TextView caption=text(a,label,14,true);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.setMargins(0,dp(a,12),0,dp(a,4));parent.addView(caption,cp);Spinner s=new Spinner(a);ArrayAdapter<String> adapter=new ArrayAdapter<>(a,android.R.layout.simple_spinner_item,options);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(adapter);for(int i=0;i<options.length;i++)if(options[i].equals(chosen))s.setSelection(i);s.setPadding(dp(a,12),0,dp(a,12),0);s.setBackground(background(a,Color.WHITE,BORDER,12));parent.addView(s,new LinearLayout.LayoutParams(-1,dp(a,48)));return s;}
    public static View create(MainActivity a){
        LinearLayout root=col(a);int p=dp(a,18);root.setPadding(p,p,p,dp(a,24));root.addView(new StoreUi(a).heading("Производство",() -> a.showPage("more"),null));
        heading(a,root,"Типографии и коллект");
        LinearLayout collect=card(a);collect.addView(iconRow(a,"box","+ Коллект","Добавить совместный тираж"));collect.setClickable(true);collect.setContentDescription("Добавить коллект");collect.setOnClickListener(v->order(a,null));root.addView(collect);
        LinearLayout printer=card(a);printer.addView(iconRow(a,"printer","+ Типография","Добавить поставщика"));printer.setClickable(true);printer.setContentDescription("Добавить типографию");printer.setOnClickListener(v->supplier(a,null));root.addView(printer);
        heading(a,root,"Типографии");JSONArray suppliers=a.items("suppliers");if(suppliers.length()==0)root.addView(text(a,"Типографии пока не добавлены.",15,false));
        for(int i=0;i<suppliers.length();i++){JSONObject s=suppliers.optJSONObject(i);if(s==null)continue;LinearLayout c=card(a);c.addView(iconRow(a,"printer",s.optString("name"),s.optString("what","")));String contact=s.optString("contact","");if(!contact.isEmpty()){TextView line=text(a,contact,14,false);line.setTextColor(MUTED);line.setPadding(0,dp(a,10),0,0);c.addView(line);}String link=s.optString("vk","");if(link.startsWith("https://"))c.addView(secondary(a,"Беседа ВК",v->{try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(link)));}catch(Exception e){warn(a,"Не удалось открыть ссылку");}}));c.addView(secondary(a,"Изменить",v->supplier(a,s)));root.addView(c);}
        heading(a,root,"Коллекты");JSONArray orders=a.items("orders");if(orders.length()==0)root.addView(text(a,"Коллекты пока не добавлены.",15,false));
        for(int i=0;i<orders.length();i++){JSONObject o=orders.optJSONObject(i);if(o==null)continue;LinearLayout c=card(a);c.addView(iconRow(a,"box",o.optString("name"),o.optString("status")));TextView detail=text(a,"Участников: "+o.optInt("participants")+"  ·  Дедлайн: "+readableDate(o.optString("deadline","")),14,false);detail.setTextColor(MUTED);detail.setPadding(0,dp(a,10),0,0);c.addView(detail);if(!o.optString("supplier","").isEmpty()||!o.optString("layouts","").isEmpty()){TextView extra=text(a,"Организатор: "+o.optString("supplier","")+"\nМакеты: "+o.optString("layouts",""),14,false);extra.setTextColor(MUTED);c.addView(extra);}c.addView(secondary(a,"Изменить",v->order(a,o)));root.addView(c);}
        heading(a,root,"Результат производства");TextView note=text(a,"Готовый тираж добавится на склад.",14,false);note.setTextColor(MUTED);root.addView(note);root.addView(button(a,"+ Записать производство",v->production(a)));
        JSONArray runs=a.items("production");for(int i=runs.length()-1;i>=Math.max(0,runs.length()-5);i--){JSONObject x=runs.optJSONObject(i);if(x==null)continue;LinearLayout c=card(a);c.addView(text(a,x.optString("name")+" · +"+x.optInt("quantity")+" шт. · "+x.optString("cost")+" ₽/шт.\n"+readableDate(x.optString("date"))+"  "+x.optString("materials"),14,false));root.addView(c);}
        return scroll(a,root);
    }
    private static LinearLayout form(MainActivity a){LinearLayout l=col(a);int p=dp(a,20);l.setPadding(p,0,p,0);return l;}
    private static void supplier(MainActivity a,JSONObject old){JSONObject s=old==null?new JSONObject():old;LinearLayout l=form(a);int t=InputType.TYPE_CLASS_TEXT;EditText name=field(a,l,"Название",s.optString("name",""),t),what=field(a,l,"Что печатается",s.optString("what",""),t),contact=field(a,l,"Контакт",s.optString("contact",""),t),vk=field(a,l,"Ссылка на беседу ВК (https://)",s.optString("vk",""),t|InputType.TYPE_TEXT_VARIATION_URI);
        AlertDialog d=new AlertDialog.Builder(a).setTitle(old==null?"Новая типография":"Изменить типографию").setView(scroll(a,l)).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{String nm=name.getText().toString().trim(),link=vk.getText().toString().trim();if(nm.isEmpty()||(!link.isEmpty()&&!link.startsWith("https://"))){warn(a,"Укажите название и корректную https-ссылку");return;}try{if(old==null)s.put("id",UUID.randomUUID().toString());s.put("name",nm);s.put("what",what.getText().toString().trim());s.put("contact",contact.getText().toString().trim());s.put("vk",link);if(old==null)a.items("suppliers").put(s);a.persist();d.dismiss();a.showPage("production");}catch(Exception e){warn(a,"Не удалось сохранить типографию");}}));d.show();}
    private static void order(MainActivity a,JSONObject old){JSONObject o=old==null?new JSONObject():old;LinearLayout l=form(a);int t=InputType.TYPE_CLASS_TEXT;EditText name=field(a,l,"Название",o.optString("name",""),t),supplier=field(a,l,"Типография или организатор",o.optString("supplier",""),t);Spinner status=spinner(a,l,"Статус",new String[]{"Идёт набор","В производстве","Завершён"},o.optString("status","Идёт набор"));EditText participants=field(a,l,"Количество участников",o.optString("participants","0"),InputType.TYPE_CLASS_NUMBER);TextView deadline=dateField(a,l,"Дедлайн",o.optString("deadline",""),true);EditText layouts=field(a,l,"Свои макеты — названия или ссылки",o.optString("layouts",""),t);l.addView(text(a,"В этой версии хранятся названия или ссылки на макеты.",13,false));
        AlertDialog d=new AlertDialog.Builder(a).setTitle(old==null?"Новый коллект":"Изменить коллект").setView(scroll(a,l)).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{String nm=name.getText().toString().trim(),date=String.valueOf(deadline.getTag());int count;try{count=Integer.parseInt(participants.getText().toString());if(count<0)throw new NumberFormatException();}catch(Exception e){warn(a,"Проверьте количество участников");return;}if(nm.isEmpty()||!validDate(date)){warn(a,"Проверьте название и дату");return;}try{if(old==null)o.put("id",UUID.randomUUID().toString());o.put("name",nm);o.put("supplier",supplier.getText().toString().trim());o.put("status",status.getSelectedItem().toString());o.put("participants",count);o.put("deadline",date);o.put("layouts",layouts.getText().toString().trim());if(old==null)a.items("orders").put(o);a.persist();d.dismiss();a.showPage("production");}catch(Exception e){warn(a,"Не удалось сохранить коллект");}}));d.show();}
    private static void production(MainActivity a){JSONArray products=a.items("products");ArrayList<JSONObject> ps=new ArrayList<>();ArrayList<String> names=new ArrayList<>();for(int i=0;i<products.length();i++){JSONObject p=products.optJSONObject(i);if(p!=null){ps.add(p);names.add(p.optString("name"));}}if(ps.isEmpty()){warn(a,"Сначала добавьте товар в каталог");return;}LinearLayout l=form(a);Spinner selected=spinner(a,l,"Позиция",names.toArray(new String[0]),names.get(0));EditText quantity=field(a,l,"Количество изготовленных единиц","",InputType.TYPE_CLASS_NUMBER),cost=field(a,l,"Себестоимость за единицу, ₽","",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL),materials=field(a,l,"Расход материалов (текст)","",InputType.TYPE_CLASS_TEXT);TextView date=dateField(a,l,"Дата производства",new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date()),false);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Результат производства").setView(scroll(a,l)).setNegativeButton("Отмена",null).setPositiveButton("Сохранить и добавить",null).create();d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{int q;double price;String dt=String.valueOf(date.getTag());try{q=Integer.parseInt(quantity.getText().toString());price=Double.parseDouble(cost.getText().toString().replace(',','.'));if(q<1||!Double.isFinite(price)||price<0||dt.isEmpty()||!validDate(dt))throw new NumberFormatException();}catch(Exception e){warn(a,"Проверьте количество, себестоимость и дату");return;}JSONObject p=ps.get(selected.getSelectedItemPosition());if((long)p.optInt("stock")+q>Integer.MAX_VALUE){warn(a,"Слишком большое количество");return;}try{JSONObject run=new JSONObject();run.put("id",UUID.randomUUID().toString());run.put("productId",p.optString("id"));run.put("name",p.optString("name"));run.put("quantity",q);run.put("cost",price);run.put("materials",materials.getText().toString().trim());run.put("date",dt);p.put("stock",p.optInt("stock")+q);p.put("cost",price);a.items("production").put(run);a.persist();d.dismiss();a.showPage("production");}catch(Exception e){warn(a,"Не удалось сохранить производство");}}));d.show();}
}
