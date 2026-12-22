package ru.merchhub.prototype;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import static ru.merchhub.prototype.StoreUi.*;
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
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.OutputStream;
import java.io.InputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Native Android Views with profile-scoped local storage. */
public class MainActivity extends Activity {
    private static final String STORE = "merch_hub_native_v1";
    private static final int EXPORT_REQUEST = 201, PHOTO_REQUEST = 202;
    private StoreUi ui;
    private CatalogScreen catalog;
    private ProductPhotos photos;
    private SaleScreen sale;
    MarketMode market;
    TeamSync team;
    TeamScreen shared;
    ArchiveScreen archive;
    ShelvesScreen shelves;
    SupplyScreen supply;
    private boolean exportExcel;
    private String detailId, detailOrigin = "products";
    private int returnPosition;
    private String selectedShelf;
    private boolean dataReadable = true;
    private JSONObject data;
    private ProductTags tags;
    private LinearLayout root, body, navigation;
    String pendingCloud;
    private String current = "home", pendingExport;
    private java.util.function.Consumer<String> photoResult;

    private String slot="";
    ShopExchange exchange;

    // Pin the activity (including late network callbacks) to its original account.
    // Empty suffix keeps existing installations and credentials in place.
    @Override public SharedPreferences getSharedPreferences(String name,int mode) {
        if (slot!=null && !slot.isEmpty() && (STORE.equals(name) || "profile".equals(name)
                || "cloud".equals(name) || "team".equals(name) || "helper-session".equals(name)
                || "dismissed-alerts".equals(name) || "experimental-payments".equals(name)
                || "appearance".equals(name))) name+="-"+slot;
        return super.getSharedPreferences(name,mode);
    }
    SharedPreferences ledger() {return getSharedPreferences(STORE,0);}
    String slot() {return slot;}
    File profileDir(File root) {
        if (slot.isEmpty()) return root;
        File dir=new File(root,slot);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }
    private File photoDir() {return new File(profileDir(getFilesDir()),"product-photos");}
    boolean occupied() {return sale.hasItems() || market.openCarts();}
    boolean canApply() {
        return !isFinishing() && !isDestroyed() && hasWindowFocus() && photoResult==null &&
                !occupied() && !"supply".equals(current) && !"helper".equals(current)
                && !(getCurrentFocus() instanceof EditText);
    }
    boolean applyExchange(JSONObject next,String name,SharedPreferences.Editor editor,boolean changed) throws Exception {
        ProductTags updated=ProductTags.load(next);
        if (!editor.putString("data",next.toString()).putString("shop",name).commit()) return false;
        data=next; tags=updated;
        if ("cloud".equals(current) || "account".equals(current) || changed) {
            if ("product".equals(current) && SaleBook.find(items("products"),detailId)==null) current="products";
            if ("shelf".equals(current) && SaleBook.find(items("shelves"),selectedShelf)==null) current="shelves";
            if ("session".equals(current) && market.current()==null) current="markets";
            showPage(current);
        }
        return true;
    }
    @Override public void onCreate(Bundle bundle) {
        slot=Profiles.current(this);
        if (bundle!=null && !slot.equals(bundle.getString("profileSlot",""))) bundle=null;
        if (bundle==null && getIntent().getBooleanExtra("addProfile",false)) {
            current="cloud";
            getIntent().removeExtra("addProfile");
        }
        boolean dark = Themes.apply(this);
        super.onCreate(bundle);
        getWindow().setStatusBarColor(PAPER);
        getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | (android.os.Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));
        if (bundle != null) { pendingExport=bundle.getString("pendingExport"); current=bundle.getString("current", "home"); }
        try {
            String saved=getSharedPreferences(STORE, MODE_PRIVATE).getString("data", null);
            data=saved==null ? (slot.isEmpty()?demo():new JSONObject()) : new JSONObject(saved);
        } catch (Exception e) { dataReadable=false; data=demo(); Toast.makeText(this,"Не удалось прочитать данные, показаны примеры",Toast.LENGTH_LONG).show(); }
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
        ui = new StoreUi(this);
        photos = new ProductPhotos(this);
        catalog = new CatalogScreen(this, bundle);
        sale = new SaleScreen(this, bundle);
        archive=new ArchiveScreen(this);
        market = new MarketMode(this,bundle);
        team = new TeamSync(this);
        exchange = new ShopExchange(this);
        shelves = new ShelvesScreen(this,bundle);
        supply = new SupplyScreen(this,bundle);
        if (bundle!=null) {
            exportExcel=bundle.getBoolean("exportExcel");
            pendingCloud=bundle.getString("pendingCloud");
        }
        if ("supply".equals(current) && supply.shelf()==null) current="shelves";
        if ("session".equals(current) && market.current()==null) current="markets";
        if (bundle != null) {
            detailId = bundle.getString("detailId");
            detailOrigin = bundle.getString("detailOrigin", "products");
            selectedShelf = bundle.getString("selectedShelf");
            returnPosition = bundle.getInt("returnPosition");
        }
        body = column();
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        navigation = new LinearLayout(this);
        navigation.setBackground(shape(CARD, 0, 34));
        navigation.setPadding(dp(4),dp(4),dp(4),dp(4));
        navigation.setElevation(dp(4));
        LinearLayout.LayoutParams navParams = new LinearLayout.LayoutParams(-1,-2);
        navParams.setMargins(dp(10),dp(4),dp(10),dp(9));
        root.addView(navigation,navParams);
        setContentView(root);showPage(current);
    }
    @Override protected void onResume() {
        super.onResume();
        UpdateChecker.resume(this);
        team.start();
        exchange.start();
    }
    @Override protected void onPause() {
        exchange.pause();
        team.pause();
        UpdateChecker.pause(this);
        super.onPause();
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) UpdateChecker.proceed();
    }
    boolean canInstallNow() {
        return !isFinishing() && !isDestroyed() && hasWindowFocus()
                && ("home".equals(current) || "settings".equals(current));
    }

    int dp(float v){return (int)(getResources().getDisplayMetrics().density*v+0.5f);}
    /** Small line icons drawn at a real, accessible size independently of font glyphs. */
    final class AppIcon extends View {
        private final String kind; private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        AppIcon(String kind,int color){super(MainActivity.this);this.kind=kind;stroke.setColor(color);stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(1.8f);stroke.setStrokeCap(Paint.Cap.ROUND);stroke.setStrokeJoin(Paint.Join.ROUND);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        private void line(Canvas c,float x1,float y1,float x2,float y2){c.drawLine(x1,y1,x2,y2,stroke);}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);canvas.save();
            float side=Math.min(getWidth(),getHeight());
            canvas.translate((getWidth()-side)/2f,(getHeight()-side)/2f);
            canvas.scale(side/24f,side/24f);
            switch(kind){
                case "home": {Path p=new Path();p.moveTo(3,10.5f);p.lineTo(12,3);p.lineTo(21,10.5f);p.moveTo(5.5f,9);p.lineTo(5.5f,20);p.lineTo(18.5f,20);p.lineTo(18.5f,9);p.moveTo(10,20);p.lineTo(10,14);p.lineTo(14,14);p.lineTo(14,20);canvas.drawPath(p,stroke);break;}
                case "products": canvas.drawRoundRect(new RectF(3,3,10,10),1,1,stroke);canvas.drawRoundRect(new RectF(14,3,21,10),1,1,stroke);canvas.drawRoundRect(new RectF(3,14,10,21),1,1,stroke);canvas.drawRoundRect(new RectF(14,14,21,21),1,1,stroke);break;
                case "shelves": case "store":
                    line(canvas,4,11,4,21);line(canvas,4,21,20,21);line(canvas,20,21,20,11);
                    line(canvas,5,4,19,4);line(canvas,5,4,2,10);line(canvas,19,4,22,10);
                    for(int i=0;i<3;i++)canvas.drawArc(2+i*6.66f,7,8.66f+i*6.66f,13,0,180,false,stroke);
                    canvas.drawRect(10,15,14,21,stroke);break;
                case "markets":
                    line(canvas,2,11,12,3);line(canvas,12,3,22,11);line(canvas,2,11,22,11);
                    line(canvas,5,11,5,21);line(canvas,19,11,19,21);line(canvas,3,21,21,21);
                    line(canvas,12,4,9,11);line(canvas,12,4,15,11);break;
                case "more":
                    for (int i=0;i<3;i++)canvas.drawCircle(5+i*7,12,1,stroke);
                    break;
                case "photo":
                    canvas.drawRoundRect(2,3,22,21,4,4,stroke);
                    canvas.drawCircle(8,9,2,stroke);line(canvas,3,18,8,13);
                    line(canvas,8,13,11,16);line(canvas,11,16,17,10);line(canvas,17,10,22,15);break;
                case "close":line(canvas,5,5,19,19);line(canvas,19,5,5,19);break;
                case "check":line(canvas,4,12,10,18);line(canvas,10,18,21,6);break;
                case "pin": {
                    Path p=new Path();p.moveTo(12,22);p.cubicTo(10,20,4,14,4,10);
                    p.arcTo(4,2,20,18,180,180,false);p.cubicTo(20,14,14,20,12,22);
                    canvas.drawPath(p,stroke);canvas.drawCircle(12,10,2.7f,stroke);break;
                }
                case "bell": {
                    Path p=new Path();p.moveTo(3,17);p.quadTo(5.5f,14,5.5f,10);
                    p.cubicTo(5.5f,1,18.5f,1,18.5f,10);p.quadTo(18.5f,14,21,17);
                    p.close();canvas.drawPath(p,stroke);line(canvas,12,2,12,3);
                    canvas.drawArc(9,16,15,22,25,130,false,stroke);break;
                }
                case "clock":
                    canvas.drawCircle(12,12,9,stroke);line(canvas,12,7,12,12);line(canvas,12,12,16,14);break;
                case "plus": line(canvas,5,12,19,12);line(canvas,12,5,12,19);break;
                case "right":line(canvas,9,5,16,12);line(canvas,16,12,9,19);break;
                case "back":line(canvas,15,5,8,12);line(canvas,8,12,15,19);break;
                case "edit":
                    line(canvas,4,16,17,3);line(canvas,17,3,21,7);line(canvas,21,7,8,20);
                    line(canvas,8,20,3,21);line(canvas,3,21,4,16);line(canvas,14,6,18,10);break;
                case "truck":
                    canvas.drawRect(2,5,14,16,stroke);line(canvas,14,8,19,8);line(canvas,19,8,22,12);
                    line(canvas,22,12,22,16);line(canvas,22,16,14,16);
                    canvas.drawCircle(6,18,2,stroke);canvas.drawCircle(18,18,2,stroke);break;
                case "chart":
                    line(canvas,5,20,5,13);line(canvas,12,20,12,5);line(canvas,19,20,19,9);break;
                case "team":
                    canvas.drawCircle(8.5f,7,3.5f,stroke);
                    canvas.drawArc(1.5f,13,15.5f,27,180,180,false,stroke);
                    line(canvas,1.5f,20,15.5f,20);
                    canvas.drawCircle(17,8,2.7f,stroke);
                    canvas.drawArc(11,13,22.5f,25,270,90,false,stroke);
                    line(canvas,19,19,22.5f,19);break;
                case "person":
                    canvas.drawCircle(12,7,4,stroke);
                    canvas.drawArc(4,13,20,27,180,180,false,stroke);line(canvas,4,20,20,20);break;
                case "sheet":
                    canvas.drawRoundRect(3,3,21,21,3,3,stroke);
                    line(canvas,3,10,21,10);line(canvas,10,3,10,21);break;
                case "receipt":
                    line(canvas,5,21,5,3);line(canvas,5,3,19,3);line(canvas,19,3,19,21);
                    for(int i=0;i<2;i++){
                        line(canvas,5+7*i,21,8.5f+7*i,18);line(canvas,8.5f+7*i,18,12+7*i,21);
                    }
                    line(canvas,8,8,16,8);line(canvas,8,12,14,12);break;
                case "cash":
                    canvas.drawRoundRect(2,5,22,19,3,3,stroke);
                    canvas.drawCircle(12,12,3,stroke);
                    line(canvas,5.5f,12,5.5f,12.1f);line(canvas,18.5f,12,18.5f,12.1f);break;
                case "qr":
                    canvas.drawRect(3,3,9,9,stroke);canvas.drawRect(15,3,21,9,stroke);
                    canvas.drawRect(3,15,9,21,stroke);line(canvas,14,14,17,14);
                    line(canvas,14,14,14,17);line(canvas,17,17,21,17);
                    line(canvas,21,14,21,15);line(canvas,17,20,17,21);line(canvas,21,21,21,21.1f);break;
                case "transfer":
                    line(canvas,3,8,21,8);line(canvas,16,3,21,8);
                    line(canvas,21,16,3,16);line(canvas,3,16,8,21);break;
                case "trash":
                    line(canvas,3,6,21,6);
                    canvas.drawRoundRect(9,3,15,6,1,1,stroke);
                    canvas.drawRoundRect(6,6,18,21,2,2,stroke);
                    line(canvas,10,10,10,17);line(canvas,14,10,14,17);break;
                case "pay":
                    canvas.drawRoundRect(2,5,22,19,3,3,stroke);
                    line(canvas,2,10,22,10);line(canvas,6,15,11,15);break;
                case "history":
                    canvas.drawArc(3,3,21,21,190,325,false,stroke);line(canvas,2,5,3,11);
                    line(canvas,3,11,8,10);line(canvas,12,7,12,12);line(canvas,12,12,16,14);break;
                case "calendar":
                    canvas.drawRoundRect(3,5,21,21,2,2,stroke);line(canvas,3,10,21,10);
                    line(canvas,8,2,8,7);line(canvas,16,2,16,7);line(canvas,8,15,13,15);break;
                case "box":
                    line(canvas,3,7,12,2);line(canvas,12,2,21,7);line(canvas,21,7,12,12);
                    line(canvas,12,12,3,7);line(canvas,3,7,3,17);line(canvas,21,7,21,17);
                    line(canvas,3,17,12,22);line(canvas,21,17,12,22);line(canvas,12,12,12,22);
                    line(canvas,7.5f,4.5f,16.5f,9.5f);break;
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
    File productPhotoFile(String filename){
        if(filename==null||!filename.matches("[a-zA-Z0-9_-]+\\.png"))return null;
        return new File(photoDir(),filename);
    }
    boolean hasPhoto(String file) {
        if (file.matches("demo:[0-8]")) return true;
        File image=productPhotoFile(file);
        return image!=null && image.isFile() && image.length()>0;
    }
    Bitmap loadPhoto(String filename, int target){
        File f=productPhotoFile(filename);if(f==null||!f.isFile())return null;
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(f.getAbsolutePath(),options);if(options.outWidth<=0||options.outHeight<=0)return null;
        int sample=1;while(Math.max(options.outWidth,options.outHeight)/(sample*2)>=target)sample*=2;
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
            File dir=photoDir();if(!dir.exists()&&!dir.mkdirs())throw new java.io.IOException("Cannot create photo directory");
            String name=UUID.randomUUID().toString()+".png";File out=new File(dir,name);
            try(OutputStream stream=new FileOutputStream(out)){if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,stream))throw new java.io.IOException("Cannot save photo");}
            bitmap.recycle();return name;
        }catch(Exception e){Toast.makeText(this,"Не удалось открыть фотографию",Toast.LENGTH_LONG).show();return null;}
    }
    View photoView(String filename, int size) { return photos.view(filename, size); }
    View photo(JSONObject item, int size) { return photoView(item.optString("photoFile", ""), size); }
    @Override protected void onDestroy() {
        photos.close();
        super.onDestroy();
    }
    TextView text(String value,int sp,int color,boolean bold){TextView v=new TextView(this);v.setText(value);v.setTextSize(sp);v.setTextColor(color);v.setIncludeFontPadding(false);
        if (bold) {
            v.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            v.setLetterSpacing(sp >= 20 ? -.03f : -.012f);
        }
        return v;}
    GradientDrawable shape(int color,int border,int radius){GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(radius));if(border!=0)b.setStroke(dp(1),border);return b;}
    LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    Button btn(String label, boolean primary){Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setTextSize(14);b.setTextColor(primary?ON_ACCENT:INK);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);b.setBackground(shape(primary?BLUE:CARD,primary?0:LINE,16));b.setStateListAnimator(null);b.setElevation(0);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setPadding(dp(14),dp(6),dp(14),dp(6));return b;}
    private void space(LinearLayout l,int h){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}
    private String s(JSONObject o,String k){return o.optString(k,"");}
    String money(double value){java.text.NumberFormat f=java.text.NumberFormat.getNumberInstance(new Locale("ru","RU"));f.setMinimumFractionDigits(0);f.setMaximumFractionDigits(2);return f.format(value)+" ₽";}
    private String id(){return UUID.randomUUID().toString();}
    String dateAfter(int days){Calendar c=Calendar.getInstance();c.add(Calendar.DAY_OF_YEAR,days);return new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(c.getTime());}
    String day(String iso){try{return new SimpleDateFormat("d MMM yyyy",new Locale("ru")).format(new SimpleDateFormat("yyyy-MM-dd",Locale.US).parse(iso));}catch(Exception e){return iso==null||iso.isEmpty()?"не указана":iso;}}
    private JSONObject obj(Object... values){JSONObject o=new JSONObject();try{for(int i=0;i<values.length;i+=2)o.put((String)values[i],values[i+1]);}catch(JSONException ignored){}return o;}
    private JSONArray arr(Object... values){JSONArray a=new JSONArray();for(Object o:values)a.put(o);return a;}
    private JSONObject demo(){
        JSONObject d=obj();
        try {
            d.put("products",arr(
                obj("id","p1","name","Кот в листьях","shelfName","Стикер «Кот в листьях»","cost",45,"price",99,"stock",24,"status","В наличии","photoFile","demo:0"),
                obj("id","p2","name","Веточка","shelfName","Значок «Веточка»","cost",120,"price",299,"stock",2,"status","В наличии","photoFile","demo:1"),
                obj("id","p3","name","Закат","shelfName","Открытка «Закат»","cost",35,"price",150,"stock",12,"status","В наличии","photoFile","demo:4"),
                obj("id","p4","name","Лес","shelfName","Кружка «Лес»","cost",350,"price",799,"stock",3,"status","В наличии","photoFile","demo:2"),
                obj("id","p5","name","Ветви","shelfName","Шопер «Ветви»","cost",340,"price",1190,"stock",4,"status","В наличии","photoFile","demo:3")));
            d.put("shelves",arr(obj("id","s1","name","Кофе и мерч","city","Москва","contact","","commission",15,"columns","Название,Количество,Цена","mapping",arr("shelfName","quantity","price"),"usual",arr("p1","p2"),"payments",arr()),obj("id","s2","name","Арт-лавка","city","Санкт-Петербург","contact","","commission",20,"columns","Товар,Штук,Цена","mapping",arr("shelfName","quantity","price"),"usual",arr("p3"),"payments",arr())));
            d.put("markets",arr(obj("id","m1","name","Городской маркет","city","Москва","date",dateAfter(25),"deadline",dateAfter(14),"reminder",7,"submitted",false,"accepted",false,"paid",false,"revenue",0,"salesDone",false)));
            d.put("suppliers",arr(obj("id","t1","name","ПринтЛес","what","Открытки, стикеры","contact","","vk","")));
            d.put("orders",arr(obj("id","o1","name","Весенний коллект","status","Идёт набор","participants",12,"deadline",dateAfter(20),"layouts","","supplier","ПринтЛес")));
            d.put("production",arr()); d.put("supplies",arr()); d.put("lowThreshold",5);
        }catch(JSONException ignored){}return d;
    }
    public JSONArray items(String key){JSONArray a=data.optJSONArray(key);if(a==null){a=new JSONArray();try{data.put(key,a);}catch(JSONException ignored){}}return a;}
    JSONArray visible(String key) {return Archive.visible(items(key));}

    private boolean writable() {
        if (dataReadable) return true;
        Toast.makeText(this,"Сохранение отключено из-за ошибки чтения данных",Toast.LENGTH_LONG).show();
        return false;
    }
    void refreshCart() { catalog.refreshCart(); }
    int free(JSONObject p) { return free(p,null,null); }
    int free(JSONObject p,String exceptMarket,String exceptSupply) {
        return MarketStock.free(data,p,exceptMarket,exceptSupply);
    }
    int sellable(JSONObject p,String marketId) { return MarketStock.sellable(data,p,marketId); }

    interface StoreChange { void apply(JSONObject data) throws JSONException; }

    boolean editStore(StoreChange change) {
        return updateStore(() -> {
            JSONObject next=new JSONObject(data.toString());
            change.apply(next);
            return next;
        });
    }

    interface MarketChange {
        void apply(JSONObject data, JSONObject m) throws JSONException;
    }

    boolean editMarket(String id, MarketChange change) {
        return editStore(next -> change.apply(next,MarketStock.require(next,id)));
    }

    boolean checkout(String receiptId,String marketId,JSONArray cart,String payment,String seller,boolean replace,long cashKop) {
        return updateStore(() -> SaleBook.record(data,receiptId,dateAfter(0),System.currentTimeMillis(),
                marketId,cart,payment,seller,replace,false,cashKop));
    }

    boolean mergeSales(String marketId,String room,JSONArray remote,JSONArray local) {
        return updateStore(() -> TeamSales.merge(data,marketId,room,remote,local));
    }

    private interface Snapshot { JSONObject create() throws JSONException; }

    private boolean updateStore(Snapshot snapshot) {
        if (!writable()) return false;
        try {
            JSONObject next=snapshot.create();
            tags.store(next);
            if (!getSharedPreferences(STORE,MODE_PRIVATE).edit().putString("data",next.toString()).commit()) {
                ui.toast("Не удалось сохранить изменения");
                return false;
            }
            data = next;
            return true;
        } catch (IllegalArgumentException ex) {
            ui.toast(ex.getMessage());
        } catch (ArithmeticException | JSONException ex) {
            ui.toast("Проверьте цену и количество");
        }
        return false;
    }
    public void persist() {
        if (!writable()) return;
        try {
            tags.store(data);
            if (getSharedPreferences(STORE, MODE_PRIVATE).edit().putString("data", data.toString()).commit()) return;
        } catch (JSONException e) {
            android.util.Log.e("MerchHub", "Cannot serialize tags", e);
        }
        Toast.makeText(this, "Не удалось сохранить данные", Toast.LENGTH_LONG).show();
    }
    ProductTags tags() { return tags; }
    SaleScreen sales() { return sale; }
    boolean readable() {return dataReadable;}
    String savedStore() {
        return dataReadable ? getSharedPreferences(STORE,MODE_PRIVATE).getString("data",null) : null;
    }
    String shopName() { return getSharedPreferences(STORE, MODE_PRIVATE).getString("shop", "Мерч-хаб"); }
    void nameShop(String name) { getSharedPreferences(STORE, MODE_PRIVATE).edit().putString("shop", name).apply(); }
    void checkUpdates() { UpdateChecker.check(this,true); }
    boolean low(JSONObject p) {
        return !"Снято".equals(p.optString("status")) && free(p) <= data.optInt("lowThreshold",5);
    }
    void lowStock() {
        catalog.showLow();
        showPage("products");
    }
    void product(JSONObject item) {
        detailOrigin = current;
        detailId = item.optString("id");
        returnPosition = catalog.position();
        showPage("product");
    }
    void shelf(JSONObject item) {
        shelves.section="detail";
        selectedShelf = item.optString("id");
        showPage("shelf");
    }
    void returnFromProduct() {
        showPage(detailOrigin);
        if ("products".equals(current)) catalog.restorePosition(returnPosition);
    }
    void selectTab(String tab) {
        if ("products".equals(tab)) catalog.reset();
        if ("markets".equals(tab)) MarketsScreen.select(null);
        showPage(tab);
    }
    void openMarket(JSONObject m) {
        MarketsScreen.select(m);
        showPage("markets");
    }
    private String helperOrigin="more";
    public void showPage(String key) {
        if ("helper".equals(key) && !"helper".equals(current))
            helperOrigin="markets".equals(current) ? "markets" : "more";
        current = key;
        shared=null;
        body.removeAllViews();
        navigation.removeAllViews();
        View page;
        switch(key) {
            case "products": page = catalog.create(); break;
            case "product": page = catalog.detail(detailId); break;
            case "shelves": page = shelves.create(); break;
            case "supply": page = supply.create(); break;
            case "shelf": page = shelves.detail(selectedShelf); break;
            case "helper": page=HelperScreen.create(this); break;
            case "session": page = market.create(); break;
            case "markets": page = MarketsScreen.create(this); break;
            case "archive": page=archive.create(); break;
            case "cloud": page=new CloudScreen(this).create(); break;
            case "account": page=new AccountScreen(this).create(); break;
            case "settings": page=new SettingsScreen(this).create(); break;
            case "more": page = new TodayScreen(this).more(); break;
            case "production": page = ProductionScreen.create(this); break;
            default: current="home"; page = new TodayScreen(this).home();
        }
        body.addView(page,new LinearLayout.LayoutParams(-1,-1));
        boolean detail = current.equals("helper") || current.equals("cloud") || current.equals("account") || current.equals("archive") || current.equals("settings") || current.equals("supply") || current.equals("session") || current.equals("product") || current.equals("shelf");
        if ("home".equals(current) || "settings".equals(current)) body.post(UpdateChecker::proceed);
        navigation.setVisibility(detail ? View.GONE : View.VISIBLE);
        if (detail) return;
        String[] keys = {"home","products","shelves","markets","more"};
        String[] labels = {"Главная","Каталог","Полки","Маркеты","Ещё"};
        for (int i=0; i<keys.length; i++) {
            String dest = keys[i];
            boolean selected = current.equals(dest) || (current.equals("production") && dest.equals("more"));
            int color = selected ? BLUE : MUTED;
            LinearLayout n = column();
            n.setGravity(Gravity.CENTER);
            n.setMinimumHeight(dp(56));
            ui.pad(n,0,5);
            if (selected) n.setBackground(shape(TINT,0,28));
            n.addView(new AppIcon(dest,color),ui.size(24,24));
            TextView label = text(labels[i],11,color,selected);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0,dp(3),0,0);
            n.addView(label,ui.size(-1,-2));
            n.setSelected(selected);
            n.setContentDescription(labels[i]);
            ui.tap(n, () -> selectTab(dest));
            navigation.addView(n,ui.weight());
        }
    }
    private ScrollView scroll(LinearLayout c){return ui.scroll(c);}
    LinearLayout page(){LinearLayout c=column();c.setPadding(dp(16),dp(12),dp(16),dp(20));return c;}
    private Button tagButton(String label, boolean selected) {
        Button b = btn(label, selected);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setTextSize(14);
        b.setPadding(dp(13), dp(6), dp(13), dp(6));
        b.setBackground(shape(selected ? BLUE : CARD, selected ? 0 : LINE, 22));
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
        MerchDialog dialog = new MerchDialog.Builder(this)
                .setTitle(create ? "Новый тег" : "Переименовать тег")
                .setView(form).setNegativeButton("Отмена", null)
                .setPositiveButton(create ? "Создать" : "Сохранить", null).create();
        dialog.setOnShowListener(d -> {
            Button save = dialog.getButton(MerchDialog.BUTTON_POSITIVE);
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
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
    }

    void manageTags(Runnable onChange) {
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
                    delete.setTextColor(ORANGE);
                    delete.setContentDescription("Удалить тег «" + name + "»");
                    delete.setOnClickListener(v -> new MerchDialog.Builder(MainActivity.this)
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
        new MerchDialog.Builder(this).setTitle("Теги каталога").setView(scroll(body))
                .setMessage("Нажмите на название, чтобы изменить его.")
                .setPositiveButton("Готово", null).show();
    }

    private void productTagPicker(LinearLayout form, ProductTags draft, Set<String> selected) {
        space(form, 14);
        TextView tagCount=text("",15,INK,true);
        form.addView(tagCount);
        space(form,4);
        form.addView(text("Можно выбрать несколько тегов.",13,MUTED,false));
        space(form, 8);
        TagFlow choices = new TagFlow(this);
        form.addView(choices, new LinearLayout.LayoutParams(-1, -2));
        Runnable refresh = new Runnable() {
            @Override public void run() {
                tagCount.setText(selected.isEmpty() ? "Теги товара" : "Теги товара · выбрано "+selected.size());
                choices.removeAllViews();
                for (String id : draft.ids()) {
                    boolean checked = selected.contains(id);
                    Button chip = tagButton((checked ? "✓ " : "") + draft.name(id), checked);
                    chip.setSelected(checked);
                    chip.setOnClickListener(v -> {
                        if (!selected.add(id)) selected.remove(id);
                        run();
                    });
                    choices.addView(chip);
                }
                Button add = tagButton("＋ Создать тег", false);
                add.setTextColor(BLUE);
                add.setOnClickListener(v -> tagNameDialog(draft, null, id -> {
                    selected.add(id);
                    run();
                }));
                choices.addView(add);
            }
        };
        refresh.run();
    }

    void editProductTags(JSONObject p) {
        ProductTags draft=tags.copy();
        Set<String> selected=draft.selection(p);
        LinearLayout form=page();
        productTagPicker(form,draft,selected);
        MerchDialog dialog=new MerchDialog.Builder(this).setTitle(p.optString("name"))
                .setView(scroll(form)).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        dialog.setOnShowListener(d -> dialog.getButton(-1).setOnClickListener(v -> {
            ProductTags previous=tags;
            tags=draft;
            if (editStore(next -> draft.assign(SaleBook.find(next.getJSONArray("products"),p.getString("id")),selected))) {
                dialog.dismiss();
                showPage("product");
            } else tags=previous;
        }));
        dialog.show();
    }

    void showProductTags(LinearLayout card, JSONObject product) {
        Set<String> assigned = tags.selection(product);
        if (assigned.isEmpty()) return;
        space(card, 10);
        TagFlow group = new TagFlow(this);
        for (String id : assigned) {
            TextView label = text(tags.name(id), 13, BLUE, true);
            label.setPadding(dp(10), dp(5), dp(10), dp(5));
            label.setBackground(shape(TINT, 0, 12));
            group.addView(label);
        }
        card.addView(group, new LinearLayout.LayoutParams(-1, -2));
    }

    boolean changeStock(JSONObject product,int delta){int value=product.optInt("stock",0);if((delta<0&&free(product)<=0)||(delta>0&&value==Integer.MAX_VALUE))return false;try{SaleBook.stock(product,value+delta);persist();return true;}catch(JSONException e){Toast.makeText(this,"Не удалось изменить остаток",Toast.LENGTH_LONG).show();return false;}}
    private EditText input(LinearLayout form,String label,String value,boolean numeric,boolean integer) {
        EditText field=ui.labeledField(form,label,value,numeric);
        if (numeric && integer) field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        return field;
    }
    void productDialog(JSONObject existing, Runnable onSave) {
        productDialog(existing, null, product -> onSave.run());
    }

    void copyProduct(JSONObject source) {
        try {
            productDialog(null, ProductCopy.draft(source, tags), copy -> {
                detailId = copy.optString("id");
                showPage("product");
            });
        } catch (JSONException ex) {
            ui.toast("Не удалось скопировать товар");
        }
    }

    private void productDialog(JSONObject existing, JSONObject copy, Consumer<JSONObject> onSave) {
        JSONObject x = existing != null ? existing : copy != null ? copy :
                obj("id",id(),"status","В наличии","cost",0,"price",0,"stock",0);
        LinearLayout form=page(); final String initialPhoto=x.optString("photoFile","");final String[] chosenPhoto={initialPhoto};final boolean[] saved={false};
        ui.photoField(form,"Выбрать фото",chosenPhoto,file -> {
            if (!file.equals(initialPhoto)) {
                File draftPhoto=productPhotoFile(file);
                if (draftPhoto!=null) draftPhoto.delete();
            }
        });
        EditText name=input(form,"Внутреннее название",s(x,"name"),false,false), shelfName=input(form,"Название для полок и маркетов",s(x,"shelfName"),false,false);
        if (copy != null) shelfName.setHint("Как внутреннее название");
        ProductTags draft = tags.copy();
        Set<String> selected = draft.selection(x);
        productTagPicker(form, draft, selected);
        LinearLayout prices=ui.row(), left=column(), right=column();
        prices.addView(left,ui.weight());
        ui.gap(prices,10);
        prices.addView(right,ui.weight());
        form.addView(prices);
        EditText cost=input(left,"Себестоимость, ₽",x.optString("cost","0"),true,false);
        EditText price=input(right,"Цена продажи, ₽",x.optString("price","0"),true,false);
        EditText stock=input(form,copy == null ? "Остаток, шт." : "Остаток нового товара, шт.",x.optString("stock","0"),true,true);
        StoreUi.Choice status=ui.choiceField(form,"Статус",new String[]{"В производстве","В наличии","Закончилось","Снято"},s(x,"status"));
        String title = existing != null ? "Редактирование товара" : copy != null ? "Копия товара" : "Новый товар";
        MerchDialog dlg=new MerchDialog.Builder(this).setTitle(title).setView(scroll(form))
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        dlg.setOnDismissListener(d->{photoResult=null;if(!saved[0]&&!chosenPhoto[0].equals(initialPhoto)){File f=productPhotoFile(chosenPhoto[0]);if(f!=null)f.delete();}});
        dlg.setOnShowListener(v->dlg.getButton(MerchDialog.BUTTON_POSITIVE).setOnClickListener(vv->{try{
            String nm=name.getText().toString().trim();if(nm.isEmpty()){name.setError("Введите название");return;}double c=Double.parseDouble(cost.getText().toString().replace(',','.')), pr=Double.parseDouble(price.getText().toString().replace(',','.'));int st=Integer.parseInt(stock.getText().toString());if(!Double.isFinite(c)||!Double.isFinite(pr)||c<0||pr<0||st<0)throw new NumberFormatException();
            int held=MarketStock.allReserved(data,x.optString("id"),null,null);
            if(st<held || (held>0 && "Снято".equals(status.value()))) {
                stock.setError("В резерве "+held+" шт. Сначала измените поставку или список маркета");
                return;
            }
            if (saved[0]) return;
            String sn=shelfName.getText().toString().trim();
            ProductTags previous=tags;
            tags=draft;
            boolean ok=editStore(next -> {
                if (!next.has("products")) next.put("products",new JSONArray());
                JSONArray products=next.getJSONArray("products");
                JSONObject target=existing==null ? new JSONObject().put("id",x.getString("id")) :
                        SaleBook.find(products,x.getString("id"));
                if (target==null) throw new IllegalArgumentException("Товар не найден");
                target.put("name",nm).put("shelfName",sn.isEmpty()?nm:sn);
                draft.assign(target,selected);
                target.put("cost",c).put("price",pr).put("stock",st).put("status",status.value());
                if (chosenPhoto[0].isEmpty()) target.remove("photoFile");
                else target.put("photoFile",chosenPhoto[0]);
                if (existing==null) products.put(target);
            });
            if (!ok) { tags=previous; return; }
            saved[0] = true;
            dlg.dismiss();
            onSave.accept(SaleBook.find(items("products"),x.getString("id")));
        }catch(Exception err){Toast.makeText(this,"Проверьте цену, себестоимость и остаток",Toast.LENGTH_LONG).show();}}));dlg.show();
    }
    void choosePhoto(Consumer<String> callback) {
        photoResult=callback;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {startActivityForResult(intent,PHOTO_REQUEST);}
        catch (Exception e) {photoResult=null;ui.toast("Не удалось открыть выбор фотографии");}
    }

    void exportSupply(JSONObject shipment,JSONObject shelf,boolean excel) {
        pendingExport=shipment.optString("id");
        exportExcel=excel;
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(excel ? SupplyTable.XLSX : "text/csv");
        String title="Поставка "+shipment.optInt("number")+" — "+shelf.optString("name").replace('/','-');
        intent.putExtra(Intent.EXTRA_TITLE,title+(excel ? ".xlsx" : ".csv"));
        try {startActivityForResult(intent,EXPORT_REQUEST);}
        catch (Exception e) {pendingExport=null;ui.toast("Не удалось открыть сохранение файла");}
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("profileSlot",slot);
        out.putString("current",current);
        out.putString("pendingExport",pendingExport);
        out.putString("pendingCloud",pendingCloud);
        out.putString("detailId",detailId);
        out.putString("detailOrigin",detailOrigin);
        out.putString("selectedShelf",selectedShelf);
        out.putInt("returnPosition",returnPosition);
        catalog.save(out);
        sale.save(out);
        market.save(out);
        shelves.save(out);
        supply.save(out);
        out.putBoolean("exportExcel",exportExcel);
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if (requestCode==CloudScreen.EXPORT) {
            String path=pendingCloud;
            pendingCloud=null;
            if (resultCode==RESULT_OK && data!=null && data.getData()!=null)
                CloudScreen.download(this,path,data.getData());
            return;
        }
        if (requestCode==Themes.IMPORT || requestCode==Themes.EXPORT) {
            if (resultCode==RESULT_OK && data!=null && data.getData()!=null)
                Themes.file(this, requestCode, data.getData());
            return;
        }
        if (requestCode==PHOTO_REQUEST) {
            Consumer<String> callback=photoResult;
            photoResult=null;
            if (callback==null && "account".equals(current)) callback=new AccountScreen(this)::savePhoto;
            if (callback!=null && resultCode==RESULT_OK && data!=null && data.getData()!=null) {
                String filename=saveProductPhoto(data.getData());
                if (filename!=null) callback.accept(filename);
            }
            return;
        }
        if (requestCode!=EXPORT_REQUEST) return;
        String id=pendingExport;
        pendingExport=null;
        if (resultCode!=RESULT_OK || data==null || data.getData()==null || id==null) return;
        try {
            JSONObject shipment=SaleBook.find(items("supplies"),id);
            if (shipment==null) throw new IllegalArgumentException();
            JSONObject shelf=ShelfStock.require(this.data,shipment.getString("shelfId"));
            SupplyTable table=new SupplyTable(shelf,shipment);
            boolean excel=exportExcel;
            Uri uri=data.getData();
            new Thread(() -> {
                try (OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
                    if (out==null) throw new java.io.IOException();
                    table.write(out,excel);
                } catch (Exception e) {
                    runOnUiThread(() -> ui.toast("Не удалось сохранить файл"));
                    return;
                }
                runOnUiThread(() -> ui.toast("Таблица сохранена"));
            },"supply-export").start();
        } catch (Exception e) {ui.toast("Не удалось подготовить таблицу");}
    }
    @Override public void onBackPressed() {
        if (shared!=null && shared.back()) return;
        if ("helper".equals(current)) {showPage(helperOrigin);return;}
        if ("cloud".equals(current)) {showPage("account");return;}
        if ("supply".equals(current)) {supply.back();return;}
        if ("session".equals(current)) {market.back();return;}
        if ("markets".equals(current) && MarketsScreen.goBack(this)) return;
        if ("product".equals(current)) returnFromProduct();
        else if ("shelf".equals(current)) shelves.back();
        else if ("production".equals(current) || "archive".equals(current)
                || "settings".equals(current) || "account".equals(current)) showPage("more");
        else if (!"home".equals(current)) showPage("home");
        else super.onBackPressed();
    }
}
