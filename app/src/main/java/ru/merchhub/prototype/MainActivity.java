package ru.merchhub.prototype;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.Switch;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.OutputStream;
import java.io.InputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Native Android Views prototype; all records stay in this app's private storage. */
public class MainActivity extends Activity {
    private static final String STORE = "merch_hub_native_v1";
    private static final int EXPORT_REQUEST = 201, PHOTO_REQUEST = 202;
    private static final int PAPER=Color.rgb(248,243,234), CARD=Color.rgb(255,250,244), INK=Color.rgb(48,37,31), GREEN=Color.rgb(40,86,65), MUTED=Color.rgb(109,98,90), ACCENT=Color.rgb(187,105,69), LINE=Color.rgb(228,216,202);
    private JSONObject data;
    private ProductTags tags;
    private UpdateChecker updates;
    private LinearLayout root, body, navigation;
    private String current = "home", pendingExport;
    private java.util.function.Consumer<String> photoResult;

    @Override public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        getWindow().setStatusBarColor(PAPER);
        getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if (bundle != null) { pendingExport=bundle.getString("pendingExport"); current=bundle.getString("current", "home"); }
        try {
            String saved=getSharedPreferences(STORE, MODE_PRIVATE).getString("data", null);
            data=saved == null ? demo() : new JSONObject(saved);
        } catch (Exception e) { data=demo(); Toast.makeText(this,"Не удалось прочитать данные, показаны примеры",Toast.LENGTH_LONG).show(); }
        try {
            tags = ProductTags.load(data);
        } catch (JSONException e) {
            throw new IllegalStateException("Не удалось подготовить теги каталога", e);
        }
        root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(PAPER);
        // Android 15+ draws edge-to-edge for apps targeting API 35. Keep touch
        // targets and content clear of the transparent system bars.
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                return insets;
            });
        }
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(20),dp(12),dp(20),dp(12));
        header.addView(new AppIcon("brand",ACCENT),new LinearLayout.LayoutParams(dp(36),dp(36)));
        TextView brand=text("Мерч-хаб",23,INK,true);LinearLayout.LayoutParams brandParams=new LinearLayout.LayoutParams(0,-2,1);brandParams.setMargins(dp(10),0,0,0);header.addView(brand,brandParams);
        LinearLayout searchAction=column();searchAction.setGravity(Gravity.CENTER);searchAction.addView(new AppIcon("search",INK),new LinearLayout.LayoutParams(dp(24),dp(24)));searchAction.setContentDescription("Открыть каталог и поиск");searchAction.setOnClickListener(v->showPage("products"));header.addView(searchAction,new LinearLayout.LayoutParams(dp(48),dp(48)));
        updates = new UpdateChecker(this);
        LinearLayout updateAction = column();
        updateAction.setGravity(Gravity.CENTER);
        updateAction.addView(new AppIcon("updates", INK), new LinearLayout.LayoutParams(dp(24), dp(24)));
        updateAction.setContentDescription("Проверить обновления");
        updateAction.setOnClickListener(v -> updates.check(true));
        header.addView(updateAction, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        navigation=new LinearLayout(this);navigation.setOrientation(LinearLayout.HORIZONTAL);navigation.setBackgroundColor(CARD);navigation.setPadding(dp(3),dp(6),dp(3),dp(6));navigation.setElevation(dp(4));root.addView(navigation);
        setContentView(root);showPage(current);
    }
    @Override protected void onStart() {
        super.onStart();
        updates.check(false);
    }

    private int dp(float v){return (int)(getResources().getDisplayMetrics().density*v+0.5f);}
    /** Small line icons drawn at a real, accessible size independently of font glyphs. */
    private final class AppIcon extends View {
        private final String kind; private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        AppIcon(String kind,int color){super(MainActivity.this);this.kind=kind;stroke.setColor(color);stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(1.8f);stroke.setStrokeCap(Paint.Cap.ROUND);stroke.setStrokeJoin(Paint.Join.ROUND);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        private void line(Canvas c,float x1,float y1,float x2,float y2){c.drawLine(x1,y1,x2,y2,stroke);}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);canvas.save();canvas.scale(getWidth()/24f,getHeight()/24f);
            switch(kind){
                case "home": {Path p=new Path();p.moveTo(3,10.5f);p.lineTo(12,3);p.lineTo(21,10.5f);p.moveTo(5.5f,9);p.lineTo(5.5f,20);p.lineTo(18.5f,20);p.lineTo(18.5f,9);p.moveTo(10,20);p.lineTo(10,14);p.lineTo(14,14);p.lineTo(14,20);canvas.drawPath(p,stroke);break;}
                case "products": canvas.drawRoundRect(new RectF(3,3,10,10),1,1,stroke);canvas.drawRoundRect(new RectF(14,3,21,10),1,1,stroke);canvas.drawRoundRect(new RectF(3,14,10,21),1,1,stroke);canvas.drawRoundRect(new RectF(14,14,21,21),1,1,stroke);break;
                case "shelves": canvas.drawRoundRect(new RectF(3,9,21,20),1.5f,1.5f,stroke);line(canvas,5,9,7,4);line(canvas,7,4,17,4);line(canvas,17,4,19,9);line(canvas,3,14,21,14);break;
                case "markets": canvas.drawRoundRect(new RectF(3,5,21,21),1.5f,1.5f,stroke);line(canvas,3,10,21,10);line(canvas,8,2,8,7);line(canvas,16,2,16,7);line(canvas,8,14,9,14);line(canvas,13,14,14,14);line(canvas,8,18,9,18);break;
                case "updates":
                    canvas.drawArc(3,3,21,21, -36, 302, false, stroke);
                    line(canvas,19.5f,1,19.5f,7);
                    line(canvas,13.5f,7,19.5f,7);
                    line(canvas,12,8,12,16);
                    line(canvas,8,12,12,16);
                    line(canvas,16,12,12,16);
                    break;
                case "search": canvas.drawCircle(10,10,6,stroke);line(canvas,14.5f,14.5f,20.5f,20.5f);break;
                case "production": {Path p=new Path();for(int i=0;i<24;i++){double angle=i*Math.PI/12;float r=(i%3==0||i%3==1)?10f:8f;float x=12+(float)Math.cos(angle)*r,y=12+(float)Math.sin(angle)*r;if(i==0)p.moveTo(x,y);else p.lineTo(x,y);}p.close();canvas.drawPath(p,stroke);canvas.drawCircle(12,12,3.3f,stroke);break;}
                case "brand": canvas.drawRoundRect(new RectF(4,8,20,21),2,2,stroke);canvas.drawArc(new RectF(8,2,16,13),180,180,false,stroke);line(canvas,9,16,15,12);line(canvas,10,13,12,15);line(canvas,13,13,14,16);break;
                default: canvas.drawRoundRect(new RectF(4,5,20,20),2,2,stroke);line(canvas,8,9,16,9);line(canvas,8,13,16,13);break;
            }canvas.restore();}
    }
    private File productPhotoFile(String filename){
        if(filename==null||!filename.matches("[a-zA-Z0-9_-]+\\.png"))return null;
        return new File(new File(getFilesDir(),"product-photos"),filename);
    }
    private Bitmap loadPhoto(String filename, int target){
        File f=productPhotoFile(filename);if(f==null||!f.isFile())return null;
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(f.getAbsolutePath(),options);if(options.outWidth<=0||options.outHeight<=0)return null;
        int sample=1;while(options.outWidth/(sample*2)>=target && options.outHeight/(sample*2)>=target)sample*=2;
        options.inJustDecodeBounds=false;options.inSampleSize=sample;
        return BitmapFactory.decodeFile(f.getAbsolutePath(),options);
    }
    private String saveProductPhoto(Uri uri){
        try{
            BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
            try(InputStream in=getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,options);}
            if(options.outWidth<=0||options.outHeight<=0)throw new java.io.IOException("Unsupported image");
            int sample=1;while(Math.max(options.outWidth,options.outHeight)/sample>1600)sample*=2;
            options.inJustDecodeBounds=false;options.inSampleSize=sample;
            Bitmap bitmap;try(InputStream in=getContentResolver().openInputStream(uri)){bitmap=BitmapFactory.decodeStream(in,null,options);}
            if(bitmap==null)throw new java.io.IOException("Unsupported image");
            try(InputStream in=getContentResolver().openInputStream(uri)){
                int orient=new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);
                Matrix matrix=new Matrix();
                switch(orient){case ExifInterface.ORIENTATION_ROTATE_90:matrix.postRotate(90);break;case ExifInterface.ORIENTATION_ROTATE_180:matrix.postRotate(180);break;case ExifInterface.ORIENTATION_ROTATE_270:matrix.postRotate(270);break;case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:matrix.postScale(-1,1);break;case ExifInterface.ORIENTATION_FLIP_VERTICAL:matrix.postScale(1,-1);break;default:break;}
                if(!matrix.isIdentity()){Bitmap rotated=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,true);if(rotated!=bitmap)bitmap.recycle();bitmap=rotated;}
            }catch(Exception ignored){}
            File dir=new File(getFilesDir(),"product-photos");if(!dir.exists()&&!dir.mkdirs())throw new java.io.IOException("Cannot create photo directory");
            String name=UUID.randomUUID().toString()+".png";File out=new File(dir,name);
            try(OutputStream stream=new FileOutputStream(out)){if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,stream))throw new java.io.IOException("Cannot save photo");}
            bitmap.recycle();return name;
        }catch(Exception e){Toast.makeText(this,"Не удалось открыть фотографию",Toast.LENGTH_LONG).show();return null;}
    }
    View photoView(String filename, int size){
        Bitmap b=loadPhoto(filename,dp(size));
        if(b!=null){ImageView image=new ImageView(this);image.setImageBitmap(b);image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setBackground(shape(0xffece9d9,0,14));image.setClipToOutline(true);image.setContentDescription("Фото товара");return image;}
        LinearLayout placeholder=column();placeholder.setGravity(Gravity.CENTER);placeholder.setBackground(shape(0xffece9d9,0,14));
        placeholder.addView(new AppIcon("products",GREEN),new LinearLayout.LayoutParams(dp(Math.min(28,size/2)),dp(Math.min(28,size/2))));
        placeholder.setContentDescription("Фото не добавлено");return placeholder;
    }
    private TextView text(String value,int sp,int color,boolean bold){TextView v=new TextView(this);v.setText(value);v.setTextSize(sp);v.setTextColor(color);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    private GradientDrawable shape(int color,int border,int radius){GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(radius));if(border!=0)b.setStroke(dp(1),border);return b;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout card(){LinearLayout l=column();l.setBackground(shape(CARD,LINE,18));l.setPadding(dp(16),dp(15),dp(16),dp(15));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(10),0,0);l.setLayoutParams(lp);return l;}
    private Button btn(String label, boolean primary){Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setTextSize(14);b.setTextColor(primary?Color.WHITE:INK);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);b.setBackground(shape(primary?GREEN:CARD,primary?0:LINE,13));b.setStateListAnimator(null);b.setElevation(0);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setPadding(dp(14),dp(6),dp(14),dp(6));return b;}
    private void space(LinearLayout l,int h){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}
    private String s(JSONObject o,String k){return o.optString(k,"");}
    private String money(double value){java.text.NumberFormat f=java.text.NumberFormat.getNumberInstance(new Locale("ru","RU"));f.setMinimumFractionDigits(0);f.setMaximumFractionDigits(2);return f.format(value)+" ₽";}
    private String id(){return UUID.randomUUID().toString();}
    private String dateAfter(int days){Calendar c=Calendar.getInstance();c.add(Calendar.DAY_OF_YEAR,days);return new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(c.getTime());}
    private String day(String iso){try{return new SimpleDateFormat("d MMM yyyy",new Locale("ru")).format(new SimpleDateFormat("yyyy-MM-dd",Locale.US).parse(iso));}catch(Exception e){return iso==null||iso.isEmpty()?"не указана":iso;}}
    private JSONObject obj(Object... values){JSONObject o=new JSONObject();try{for(int i=0;i<values.length;i+=2)o.put((String)values[i],values[i+1]);}catch(JSONException ignored){}return o;}
    private JSONArray arr(Object... values){JSONArray a=new JSONArray();for(Object o:values)a.put(o);return a;}
    private JSONObject demo(){
        JSONObject d=obj();
        try {
            d.put("products",arr(
                obj("id","p1","name","Стикер «Котик в листьях»","shelfName","Стикер «Котик»","cost",45,"price",99,"stock",24,"status","В наличии","producer","Самостоятельно"),
                obj("id","p2","name","Значок «Веточка»","shelfName","Значок «Веточка»","cost",120,"price",299,"stock",5,"status","В наличии","producer","Типография"),
                obj("id","p3","name","Открытка «Лес»","shelfName","Открытка «Лес»","cost",35,"price",150,"stock",12,"status","В наличии","producer","Коллект")));
            d.put("shelves",arr(obj("id","s1","name","Кофе и мерч","city","Москва","contact","","commission",15,"columns","Название,Количество,Цена","mapping",arr("shelfName","quantity","price"),"usual",arr("p1","p2"),"payments",arr()),obj("id","s2","name","Арт-лавка","city","Санкт-Петербург","contact","","commission",20,"columns","Товар,Штук,Цена","mapping",arr("shelfName","quantity","price"),"usual",arr("p3"),"payments",arr())));
            d.put("markets",arr(obj("id","m1","name","Городской маркет","city","Москва","date",dateAfter(25),"deadline",dateAfter(14),"reminder",7,"submitted",false,"accepted",false,"paid",false,"revenue",0,"salesDone",false)));
            d.put("suppliers",arr(obj("id","t1","name","ПринтЛес","what","Открытки, стикеры","contact","","vk","")));
            d.put("orders",arr(obj("id","o1","name","Весенний коллект","status","Идёт набор","participants",12,"deadline",dateAfter(20),"layouts","","supplier","ПринтЛес")));
            d.put("production",arr()); d.put("supplies",arr()); d.put("lowThreshold",5);
        }catch(JSONException ignored){}return d;
    }
    public JSONArray items(String key){JSONArray a=data.optJSONArray(key);if(a==null){a=new JSONArray();try{data.put(key,a);}catch(JSONException ignored){}}return a;}
    public void persist() {
        try {
            tags.store(data);
            if (getSharedPreferences(STORE, MODE_PRIVATE).edit().putString("data", data.toString()).commit()) return;
        } catch (JSONException e) {
            android.util.Log.e("MerchHub", "Cannot serialize tags", e);
        }
        Toast.makeText(this, "Не удалось сохранить данные", Toast.LENGTH_LONG).show();
    }
    public void showPage(String key){
        current=key;body.removeAllViews();navigation.removeAllViews();
        View page;
        switch(key){case "products":page=catalog();break;case "shelves":page=ShelvesScreen.create(this);break;case "markets":page=MarketsScreen.create(this);break;case "production":page=ProductionScreen.create(this);break;default:current="home";page=home();}
        body.addView(page,new LinearLayout.LayoutParams(-1,-1));
        String[] keys={"home","products","shelves","markets","production"}, labels={"Главная","Каталог","Полки","Маркеты","Производство"};
        for(int i=0;i<keys.length;i++){
            final String dest=keys[i];boolean selected=current.equals(dest);int color=selected?ACCENT:INK;
            LinearLayout n=column();n.setGravity(Gravity.CENTER);n.setPadding(dp(1),dp(4),dp(1),dp(4));
            if(selected)n.setBackground(shape(0xfff5dfd1,0,18));
            n.addView(new AppIcon(dest,color),new LinearLayout.LayoutParams(dp(28),dp(28)));
            TextView label=text(labels[i],10,color,selected);label.setGravity(Gravity.CENTER);label.setSingleLine(true);label.setIncludeFontPadding(false);
            LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(-1,-2);labelParams.topMargin=dp(4);n.addView(label,labelParams);
            n.setContentDescription(labels[i]);n.setOnClickListener(v->showPage(dest));navigation.addView(n,new LinearLayout.LayoutParams(0,dp(64),1));
        }
    }
    private ScrollView scroll(LinearLayout c){ScrollView s=new ScrollView(this);s.setFillViewport(false);s.addView(c);return s;}
    private LinearLayout page(){LinearLayout c=column();c.setPadding(dp(18),dp(12),dp(18),dp(28));return c;}
    private void heading(LinearLayout c,String title,String desc){c.addView(text(title,27,INK,true));if(desc!=null){TextView sub=text(desc,14,MUTED,false);sub.setPadding(0,dp(4),0,dp(4));c.addView(sub);}}
    private void simpleCard(LinearLayout page,String title,String content,String button,String dest){
        LinearLayout c=card();if("Заканчивается".equals(title))c.setBackground(shape(0xfff8e7dc,0,18));
        LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER_VERTICAL);
        AppIcon icon=new AppIcon(dest,"Заканчивается".equals(title)?ACCENT:GREEN);head.addView(icon,new LinearLayout.LayoutParams(dp(26),dp(26)));
        TextView t=text(title,18,INK,true);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);tp.leftMargin=dp(12);head.addView(t,tp);
        TextView arrow=text("›",28,INK,false);head.addView(arrow);c.addView(head);space(c,10);
        TextView details=text(content,14,MUTED,false);details.setLineSpacing(dp(3),1f);c.addView(details);
        c.setContentDescription(title+". "+content+". "+button);c.setOnClickListener(v->showPage(dest));page.addView(c);
    }
    private View home(){
        LinearLayout p=page();
        LinearLayout todayHead=new LinearLayout(this);todayHead.setGravity(Gravity.CENTER_VERTICAL);TextView title=text("На сегодня",27,INK,true);todayHead.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView nowLabel=text(new SimpleDateFormat("d MMM",new Locale("ru")).format(new Date()),13,MUTED,false);todayHead.addView(nowLabel);p.addView(todayHead);
        JSONArray products=items("products"),markets=items("markets"),shelves=items("shelves"),orders=items("orders");
        LinearLayout tasks=card();TextView taskHeader=text("Задачи по маркетам",16,INK,true);tasks.addView(taskHeader);int taskCount=0;
        for(int i=0;i<markets.length()&&taskCount<3;i++){JSONObject m=markets.optJSONObject(i);JSONArray notes=m==null?null:m.optJSONArray("notes");if(notes==null)continue;for(int j=0;j<notes.length()&&taskCount<3;j++){JSONObject note=notes.optJSONObject(j);if(note==null||note.optBoolean("done"))continue;CheckBox check=new CheckBox(this);check.setText(note.optString("text")+" · "+m.optString("name"));check.setTextColor(INK);check.setTextSize(14);check.setButtonTintList(android.content.res.ColorStateList.valueOf(GREEN));check.setMinHeight(dp(44));check.setOnCheckedChangeListener((button,checked)->{try{note.put("done",checked);persist();}catch(JSONException ignored){}});tasks.addView(check);taskCount++;}}
        if(taskCount==0){TextView empty=text("Нет незавершённых пометок. Добавить их можно в карточке маркета.",13,MUTED,false);empty.setPadding(0,dp(8),0,0);tasks.addView(empty);}p.addView(tasks);
        LinearLayout low=card();low.setBackground(shape(0xfff8e7dc,0,18));LinearLayout lowHead=new LinearLayout(this);lowHead.setGravity(Gravity.CENTER_VERTICAL);lowHead.addView(new AppIcon("products",ACCENT),new LinearLayout.LayoutParams(dp(26),dp(26)));LinearLayout lowTitles=column();LinearLayout.LayoutParams lowTitleParams=new LinearLayout.LayoutParams(0,-2,1);lowTitleParams.leftMargin=dp(12);lowHead.addView(lowTitles,lowTitleParams);lowTitles.addView(text("Низкий остаток товаров",18,INK,true));int lowCount=0;for(int i=0;i<products.length();i++){JSONObject x=products.optJSONObject(i);if(x!=null&&x.optInt("stock")<=5&&!"Снято".equals(s(x,"status")))lowCount++;}lowTitles.addView(text(lowCount==0?"Всё в наличии":lowCount+" позиций — пора пополнить",13,MUTED,false));lowHead.addView(text("›",28,INK,false));low.addView(lowHead);
        if(lowCount>0){HorizontalScrollView strip=new HorizontalScrollView(this);strip.setHorizontalScrollBarEnabled(false);LinearLayout tiles=new LinearLayout(this);tiles.setPadding(0,dp(10),0,0);int added=0;for(int i=0;i<products.length()&&added<6;i++){JSONObject x=products.optJSONObject(i);if(x==null||x.optInt("stock")>5||"Снято".equals(s(x,"status")))continue;LinearLayout tile=column();tile.setPadding(dp(7),dp(7),dp(7),dp(7));tile.setBackground(shape(CARD,LINE,12));LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(dp(116),-2);if(added>0)tp.leftMargin=dp(7);tile.addView(photoView(x.optString("photoFile",""),64),new LinearLayout.LayoutParams(-1,dp(64)));TextView nm=text(s(x,"name"),13,INK,true);nm.setMaxLines(2);nm.setEllipsize(android.text.TextUtils.TruncateAt.END);nm.setPadding(0,dp(5),0,0);tile.addView(nm);tile.addView(text("Осталось "+x.optInt("stock")+" шт.",12,ACCENT,true));tiles.addView(tile,tp);added++;}strip.addView(tiles);low.addView(strip);}low.setOnClickListener(v->showPage("products"));low.setContentDescription("Низкий остаток товаров. Открыть каталог");p.addView(low);
        LinearLayout upcoming=card();LinearLayout upcomingHead=new LinearLayout(this);upcomingHead.setGravity(Gravity.CENTER_VERTICAL);upcomingHead.addView(new AppIcon("markets",GREEN),new LinearLayout.LayoutParams(dp(24),dp(24)));TextView upTitle=text("Ближайшие маркеты",18,INK,true);LinearLayout.LayoutParams upLp=new LinearLayout.LayoutParams(0,-2,1);upLp.leftMargin=dp(10);upcomingHead.addView(upTitle,upLp);upcomingHead.addView(text("›",28,INK,false));upcoming.addView(upcomingHead);
        int shown=0;String now=dateAfter(0);java.util.ArrayList<JSONObject> sortedMarkets=new java.util.ArrayList<>();for(int i=0;i<markets.length();i++){JSONObject m=markets.optJSONObject(i);if(m!=null&&!s(m,"date").isEmpty()&&s(m,"date").compareTo(now)>=0)sortedMarkets.add(m);}java.util.Collections.sort(sortedMarkets,(a,b)->s(a,"date").compareTo(s(b,"date")));
        for(JSONObject m:sortedMarkets){if(shown++==3)break;LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,dp(10),0,0);TextView dateChip=text(day(s(m,"date")),12,GREEN,true);dateChip.setGravity(Gravity.CENTER);dateChip.setPadding(dp(7),dp(8),dp(7),dp(8));dateChip.setBackground(shape(0xffe6eadc,0,10));row.addView(dateChip,new LinearLayout.LayoutParams(dp(80),-2));LinearLayout info=column();LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.leftMargin=dp(12);row.addView(info,lp);info.addView(text(s(m,"name"),15,INK,true));info.addView(text(s(m,"city"),13,MUTED,false));upcoming.addView(row);}if(shown==0){TextView empty=text("Нет предстоящих маркетов.",13,MUTED,false);empty.setPadding(0,dp(9),0,0);upcoming.addView(empty);}upcoming.setOnClickListener(v->showPage("markets"));p.addView(upcoming);
        StringBuilder due=new StringBuilder();for(int i=0;i<markets.length();i++){JSONObject m=markets.optJSONObject(i);if(m==null)continue;String deadline=s(m,"deadline");if(!m.optBoolean("submitted")&&!deadline.isEmpty()&&deadline.compareTo(now)>=0&&deadline.compareTo(dateAfter(m.optInt("reminder",7)))<=0)due.append(s(m,"name")).append(" · до ").append(day(deadline)).append("\n");}
        simpleCard(p,"Заявки на маркеты",due.length()>0?due.toString().trim():"Скорых дедлайнов нет. Напоминания видны при открытии приложения.","Открыть маркеты","markets");
        int unpaid=0;for(int i=0;i<shelves.length();i++){JSONObject sh=shelves.optJSONObject(i);JSONArray payments=sh==null?null:sh.optJSONArray("payments");if(payments!=null)for(int j=0;j<payments.length();j++){JSONObject payment=payments.optJSONObject(j);if(payment!=null&&!payment.optBoolean("paid"))unpaid++;}}
        simpleCard(p,"Оплаты полок",unpaid==0?"Нет неоплаченных записей.":"Ожидают оплаты: "+unpaid,"Открыть полки","shelves");int active=0;for(int i=0;i<orders.length();i++){JSONObject o=orders.optJSONObject(i);if(o!=null&&!"Завершён".equals(s(o,"status")))active++;}simpleCard(p,"Производство и коллект","Активных коллектов: "+active,"Открыть производство","production");
        space(p, 14);
        Button updateButton = btn("Проверить обновления · v" + BuildConfig.VERSION_NAME, false);
        updateButton.setOnClickListener(v -> updates.check(true));
        p.addView(updateButton);
        return scroll(p);
    }
    private Button tagButton(String label, boolean selected) {
        Button b = btn(label, selected);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setTextSize(14);
        b.setPadding(dp(13), dp(6), dp(13), dp(6));
        b.setBackground(shape(selected ? GREEN : CARD, selected ? 0 : LINE, 22));
        b.setSelected(selected);
        return b;
    }

    private void tagNameDialog(ProductTags source, String id, Consumer<String> onSave) {
        boolean create = id == null;
        LinearLayout form = page();
        EditText field = input(form, "Название тега", create ? "" : source.name(id), false, false);
        field.setHint("Например, летняя коллекция");
        field.setSelection(field.length());
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(create ? "Новый тег" : "Переименовать тег")
                .setView(form).setNegativeButton("Отмена", null)
                .setPositiveButton(create ? "Создать" : "Сохранить", null).create();
        dialog.setOnShowListener(d -> {
            Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            save.setOnClickListener(v -> {
                String name = field.getText().toString();
                String savedId;
                try {
                    if (create) savedId = source.create(name);
                    else {
                        source.rename(id, name);
                        savedId = id;
                    }
                } catch (IllegalArgumentException ex) {
                    field.setError(ex.getMessage());
                    return;
                }
                dialog.dismiss();
                onSave.accept(savedId);
            });
            field.setOnEditorActionListener((v, action, event) -> {
                if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
                save.performClick();
                return true;
            });
            field.requestFocus();
        });
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
    }

    private void manageTags(Runnable onChange) {
        LinearLayout body = page();
        Button add = btn("+ Создать тег", true);
        body.addView(add);
        LinearLayout rows = column();
        body.addView(rows);
        class TagList implements Runnable {
            void changed() {
                persist();
                onChange.run();
                run();
            }

            @Override public void run() {
                rows.removeAllViews();
                if (tags.ids().isEmpty()) {
                    space(rows, 12);
                    rows.addView(text("Теги можно присвоить любым товарам в каталоге.", 14, MUTED, false));
                }
                for (String id : tags.ids()) {
                    LinearLayout row = new LinearLayout(MainActivity.this);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    String name = tags.name(id);
                    Button rename = btn(name, false);
                    rename.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                    rename.setContentDescription("Переименовать тег «" + name + "»");
                    rename.setOnClickListener(v -> tagNameDialog(tags, id, result -> changed()));
                    row.addView(rename, new LinearLayout.LayoutParams(0, -2, 1));
                    Button delete = btn("Удалить", false);
                    delete.setTextColor(ACCENT);
                    delete.setContentDescription("Удалить тег «" + name + "»");
                    delete.setOnClickListener(v -> new AlertDialog.Builder(MainActivity.this)
                            .setTitle("Удалить тег «" + name + "»?")
                            .setMessage("Тег исчезнет из всех карточек. Товары и остатки сохранятся.")
                            .setNegativeButton("Отмена", null)
                            .setPositiveButton("Удалить", (dialog, which) -> {
                                try {
                                    tags.delete(id, items("products"));
                                    changed();
                                } catch (JSONException ex) {
                                    Toast.makeText(MainActivity.this, "Не удалось удалить тег", Toast.LENGTH_LONG).show();
                                }
                            }).show());
                    LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(-2, -2);
                    right.leftMargin = dp(8);
                    row.addView(delete, right);
                    space(rows, 8);
                    rows.addView(row);
                }
            }
        }
        TagList refresh = new TagList();
        add.setOnClickListener(v -> tagNameDialog(tags, null, result -> refresh.changed()));
        refresh.run();
        new AlertDialog.Builder(this).setTitle("Теги каталога").setView(scroll(body))
                .setMessage("Нажмите на название, чтобы изменить его.")
                .setPositiveButton("Готово", null).show();
    }

    private void productTagPicker(LinearLayout form, ProductTags draft, Set<String> selected) {
        space(form, 14);
        form.addView(text("Теги", 14, INK, true));
        form.addView(text("Можно выбрать несколько или оставить без тегов.", 13, MUTED, false));
        space(form, 8);
        TagFlow choices = new TagFlow(this);
        form.addView(choices, new LinearLayout.LayoutParams(-1, -2));
        Runnable refresh = new Runnable() {
            @Override public void run() {
                choices.removeAllViews();
                for (String id : draft.ids()) {
                    boolean checked = selected.contains(id);
                    Button chip = tagButton((checked ? "✓ " : "") + draft.name(id), checked);
                    chip.setOnClickListener(v -> {
                        if (!selected.add(id)) selected.remove(id);
                        run();
                    });
                    choices.addView(chip);
                }
                Button add = tagButton("+ Новый тег", false);
                add.setTextColor(GREEN);
                add.setOnClickListener(v -> tagNameDialog(draft, null, id -> {
                    selected.add(id);
                    run();
                }));
                choices.addView(add);
            }
        };
        refresh.run();
    }

    private void renderTagFilters(LinearLayout filters, Set<String> selected, Runnable onChange) {
        filters.removeAllViews();
        if (tags.ids().isEmpty()) return;
        Button all = tagButton("Все", selected.isEmpty());
        all.setOnClickListener(v -> {
            selected.clear();
            onChange.run();
        });
        filters.addView(all);
        for (String id : tags.ids()) {
            boolean checked = selected.contains(id);
            Button chip = tagButton((checked ? "✓ " : "") + tags.name(id), checked);
            chip.setMaxWidth(dp(220));
            chip.setOnClickListener(v -> {
                if (!selected.add(id)) selected.remove(id);
                onChange.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = dp(6);
            filters.addView(chip, lp);
        }
    }

    private void showProductTags(LinearLayout card, JSONObject product) {
        Set<String> assigned = tags.selection(product);
        if (assigned.isEmpty()) return;
        space(card, 10);
        TagFlow group = new TagFlow(this);
        for (String id : assigned) {
            TextView label = text(tags.name(id), 13, GREEN, true);
            label.setPadding(dp(10), dp(5), dp(10), dp(5));
            label.setBackground(shape(0xffe6eadc, 0, 12));
            group.addView(label);
        }
        card.addView(group, new LinearLayout.LayoutParams(-1, -2));
    }

    private View catalog(){
        LinearLayout p=page();heading(p,"Каталог мерча",null);
        EditText search=new EditText(this);search.setSingleLine(true);search.setHint("⌕   Поиск по названию или тегу");search.setTextSize(15);search.setTextColor(INK);search.setHintTextColor(MUTED);search.setPadding(dp(15),0,dp(15),0);search.setBackground(shape(CARD,LINE,14));LinearLayout.LayoutParams searchParams=new LinearLayout.LayoutParams(-1,dp(50));searchParams.topMargin=dp(10);p.addView(search,searchParams);
        Set<String> selected = new LinkedHashSet<>();
        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(0, dp(9), 0, dp(9));
        Button manage = tagButton("Теги", false);
        manage.setTextColor(GREEN);
        tools.addView(manage);
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout filters = new LinearLayout(this);
        filters.setGravity(Gravity.CENTER_VERTICAL);
        filters.setPadding(dp(8), 0, 0, 0);
        scroller.addView(filters);
        tools.addView(scroller, new LinearLayout.LayoutParams(0, -2, 1));
        p.addView(tools);
        TextView filterHint = text("Показаны товары со всеми выбранными тегами.", 13, MUTED, false);
        filterHint.setPadding(0, 0, 0, dp(8));
        p.addView(filterHint);
        LinearLayout lowRow=new LinearLayout(this);lowRow.setGravity(Gravity.CENTER_VERTICAL);lowRow.setPadding(dp(12),0,dp(10),0);lowRow.setBackground(shape(0xfff8eadf,LINE,13));lowRow.addView(new AppIcon("products",ACCENT),new LinearLayout.LayoutParams(dp(25),dp(25)));TextView lowText=text("Заканчивается",15,INK,true);LinearLayout.LayoutParams lowLp=new LinearLayout.LayoutParams(0,-2,1);lowLp.leftMargin=dp(10);lowRow.addView(lowText,lowLp);Switch low=new Switch(this);low.setContentDescription("Показать только заканчивающиеся товары");lowRow.addView(low);p.addView(lowRow,new LinearLayout.LayoutParams(-1,dp(52)));
        space(p,10);
        Button add = btn("+  Добавить товар", true);
        p.addView(add, new LinearLayout.LayoutParams(-1, dp(48)));
        LinearLayout list = column();
        p.addView(list);
        Runnable update = new Runnable() {
            @Override public void run() {
                selected.retainAll(tags.ids());
                manage.setText(tags.ids().isEmpty() ? "+ Создать тег" : "Теги");
                renderTagFilters(filters, selected, this);
                filterHint.setVisibility(selected.size() > 1 ? View.VISIBLE : View.GONE);
                renderProducts(list, search.getText().toString(), selected, low.isChecked(), this);
            }
        };
        manage.setOnClickListener(v -> {
            if (tags.ids().isEmpty()) {
                tagNameDialog(tags, null, id -> {
                    persist();
                    update.run();
                });
            } else manageTags(update);
        });
        add.setOnClickListener(v -> productDialog(null, update));
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){update.run();}public void afterTextChanged(Editable e){}});low.setOnCheckedChangeListener((button,checked)->update.run());update.run();return scroll(p);
    }
    private void renderProducts(LinearLayout list, String query, Set<String> selected,
                                boolean onlyLow, Runnable refresh) {
        list.removeAllViews();
        JSONArray a = items("products");
        int count = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x == null || (onlyLow && x.optInt("stock") > 5) || !tags.matches(x, query, selected)) continue;
            String name = s(x, "name");
            count++;
        LinearLayout c=card();LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(photoView(x.optString("photoFile", ""),64),new LinearLayout.LayoutParams(dp(64),dp(64)));
        LinearLayout info=column();LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(0,-2,1);ip.leftMargin=dp(12);row.addView(info,ip);
        info.addView(text(name,16,INK,true));space(info,4);info.addView(text(money(x.optDouble("price",0)),14,MUTED,false));space(info,4);TextView stockStatus=text("",13,GREEN,true);info.addView(stockStatus);c.addView(row);
        showProductTags(c, x);
        space(c,12);
        LinearLayout stockRow=new LinearLayout(this);stockRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView stockLabel=text("Остаток",14,INK,true);stockRow.addView(stockLabel,new LinearLayout.LayoutParams(0,-2,1));
        Button minus=btn("−",false);minus.setPadding(0,0,0,0);minus.setMinWidth(0);minus.setMinimumWidth(0);minus.setTextSize(23);minus.setContentDescription("Уменьшить остаток: "+name);stockRow.addView(minus,new LinearLayout.LayoutParams(dp(48),dp(48)));
        TextView quantity=text("",16,INK,true);quantity.setGravity(Gravity.CENTER);stockRow.addView(quantity,new LinearLayout.LayoutParams(dp(72),dp(48)));
        Button plus=btn("+",false);plus.setPadding(0,0,0,0);plus.setMinWidth(0);plus.setMinimumWidth(0);plus.setTextSize(23);plus.setContentDescription("Увеличить остаток: "+name);stockRow.addView(plus,new LinearLayout.LayoutParams(dp(48),dp(48)));c.addView(stockRow);
        Runnable refreshStock=()->{int value=x.optInt("stock",0);quantity.setText(value+" шт.");quantity.setContentDescription("Остаток: "+value+" штук");stockStatus.setText(value<=5?"Заканчивается · "+s(x,"status"):s(x,"status"));stockStatus.setTextColor(value<=5?ACCENT:GREEN);minus.setEnabled(value>0);minus.setAlpha(value>0?1f:0.4f);plus.setEnabled(value<Integer.MAX_VALUE);plus.setAlpha(value<Integer.MAX_VALUE?1f:0.4f);};
        minus.setOnClickListener(v->{if(changeStock(x,-1)){refreshStock.run();}});
        plus.setOnClickListener(v->{if(changeStock(x,1)){if(onlyLow&&x.optInt("stock")>5)refresh.run();else refreshStock.run();}});refreshStock.run();
        space(c,10);Button edit=btn("Изменить",false);edit.setOnClickListener(v->productDialog(x, refresh));c.addView(edit);list.addView(c);}
        if(count==0){TextView empty=text("Товаров не найдено. Добавьте позицию или измените фильтр.",14,MUTED,false);empty.setPadding(0,dp(20),0,0);list.addView(empty);}}
    private boolean changeStock(JSONObject product,int delta){int value=product.optInt("stock",0);if((delta<0&&value<=0)||(delta>0&&value==Integer.MAX_VALUE))return false;try{product.put("stock",value+delta);persist();return true;}catch(JSONException e){Toast.makeText(this,"Не удалось изменить остаток",Toast.LENGTH_LONG).show();return false;}}
    private EditText input(LinearLayout form,String label,String value,boolean numeric,boolean integer){TextView t=text(label,14,INK,true);t.setPadding(0,dp(12),0,dp(2));form.addView(t);EditText e=new EditText(this);e.setSingleLine(true);e.setText(value);e.setTextColor(INK);e.setTextSize(16);if(numeric)e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|(integer?0:android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL));form.addView(e);return e;}
    private Spinner pick(LinearLayout form,String label,String[] options,String value){TextView t=text(label,14,INK,true);t.setPadding(0,dp(12),0,dp(2));form.addView(t);Spinner e=new Spinner(this);e.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options));for(int i=0;i<options.length;i++)if(options[i].equals(value))e.setSelection(i);form.addView(e);return e;}
    private void productDialog(JSONObject existing, Runnable onSave){
        JSONObject x=existing==null?obj("id",id(),"status","В наличии","producer","Самостоятельно","cost",0,"price",0,"stock",0):existing;
        LinearLayout form=page(); final String initialPhoto=x.optString("photoFile","");final String[] chosenPhoto={initialPhoto};final boolean[] saved={false};
        LinearLayout photoArea=column();photoArea.setGravity(Gravity.CENTER);photoArea.setBackground(shape(0xffefe7da,0,16));photoArea.setPadding(dp(10),dp(10),dp(10),dp(10));form.addView(photoArea);
        Runnable refreshPhoto=()->{photoArea.removeAllViews();photoArea.addView(photoView(chosenPhoto[0],140),new LinearLayout.LayoutParams(dp(140),dp(140)));};refreshPhoto.run();
        LinearLayout actions=new LinearLayout(this);actions.setGravity(Gravity.CENTER);Button choose=btn("Выбрать фото",false),remove=btn("Убрать",false);
        actions.addView(choose,new LinearLayout.LayoutParams(0,dp(48),1));LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(0,dp(48),1);rp.leftMargin=dp(8);actions.addView(remove,rp);space(form,8);form.addView(actions);
        choose.setOnClickListener(v->{photoResult=filename->{if(!chosenPhoto[0].equals(initialPhoto)){File old=productPhotoFile(chosenPhoto[0]);if(old!=null)old.delete();}chosenPhoto[0]=filename;refreshPhoto.run();};try{Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("image/*");startActivityForResult(intent,PHOTO_REQUEST);}catch(Exception e){photoResult=null;Toast.makeText(this,"Не удалось открыть выбор фотографии",Toast.LENGTH_LONG).show();}});
        remove.setOnClickListener(v->{if(!chosenPhoto[0].equals(initialPhoto)){File old=productPhotoFile(chosenPhoto[0]);if(old!=null)old.delete();}chosenPhoto[0]="";refreshPhoto.run();});
        EditText name=input(form,"Внутреннее название",s(x,"name"),false,false), shelfName=input(form,"Название для полок и маркетов",s(x,"shelfName"),false,false);
        ProductTags draft = tags.copy();
        Set<String> selected = draft.selection(x);
        productTagPicker(form, draft, selected);
        EditText cost=input(form,"Себестоимость, ₽",x.optString("cost","0"),true,false),price=input(form,"Цена продажи, ₽",x.optString("price","0"),true,false),stock=input(form,"Остаток, шт.",x.optString("stock","0"),true,true);
        Spinner status=pick(form,"Статус",new String[]{"В производстве","В наличии","Закончилось","Снято"},s(x,"status")),producer=pick(form,"Где производится",new String[]{"Типография","Коллект","Самостоятельно"},s(x,"producer"));
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(existing==null?"Новый товар":"Редактирование товара").setView(scroll(form)).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        dlg.setOnDismissListener(d->{photoResult=null;if(!saved[0]&&!chosenPhoto[0].equals(initialPhoto)){File f=productPhotoFile(chosenPhoto[0]);if(f!=null)f.delete();}});
        dlg.setOnShowListener(v->dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(vv->{try{
            String nm=name.getText().toString().trim();if(nm.isEmpty()){name.setError("Введите название");return;}double c=Double.parseDouble(cost.getText().toString().replace(',','.')), pr=Double.parseDouble(price.getText().toString().replace(',','.'));int st=Integer.parseInt(stock.getText().toString());if(!Double.isFinite(c)||!Double.isFinite(pr)||c<0||pr<0||st<0)throw new NumberFormatException();
            x.put("name",nm);String sn=shelfName.getText().toString().trim();x.put("shelfName",sn.isEmpty()?nm:sn);draft.assign(x, selected);x.put("cost",c);x.put("price",pr);x.put("stock",st);x.put("status",status.getSelectedItem());x.put("producer",producer.getSelectedItem());if(chosenPhoto[0].isEmpty())x.remove("photoFile");else x.put("photoFile",chosenPhoto[0]);if(existing==null)items("products").put(x);
            tags = draft;
            persist();
            saved[0] = true;
            dlg.dismiss();
            onSave.run();
        }catch(Exception err){Toast.makeText(this,"Проверьте цену, себестоимость и остаток",Toast.LENGTH_LONG).show();}}));dlg.show();
    }
    public void exportCsv(String filename,String csv){pendingExport=csv;Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("text/csv");intent.putExtra(Intent.EXTRA_TITLE,filename);try{startActivityForResult(intent,EXPORT_REQUEST);}catch(Exception e){pendingExport=null;Toast.makeText(this,"Не удалось открыть сохранение файла",Toast.LENGTH_LONG).show();}}
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putString("current",current);out.putString("pendingExport",pendingExport);}
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){super.onActivityResult(requestCode,resultCode,data);if(requestCode==PHOTO_REQUEST){java.util.function.Consumer<String> callback=photoResult;photoResult=null;if(callback!=null&&resultCode==RESULT_OK&&data!=null&&data.getData()!=null){String filename=saveProductPhoto(data.getData());if(filename!=null)callback.accept(filename);}return;}if(requestCode!=EXPORT_REQUEST)return;String csv=pendingExport;pendingExport=null;if(resultCode!=RESULT_OK||data==null||data.getData()==null||csv==null)return;try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new Exception();out.write(csv.getBytes(StandardCharsets.UTF_8));Toast.makeText(this,"Файл сохранён",Toast.LENGTH_SHORT).show();}catch(Exception e){Toast.makeText(this,"Не удалось сохранить файл",Toast.LENGTH_LONG).show();}}
    @Override public void onBackPressed(){if("markets".equals(current)&&MarketsScreen.goBack(this))return;if(!"home".equals(current))showPage("home");else super.onBackPressed();}
}
