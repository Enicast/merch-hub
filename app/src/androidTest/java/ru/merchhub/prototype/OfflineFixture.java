package ru.merchhub.prototype;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Test APK only. Start from the last successful connection of a disposable emulator. */
public final class OfflineFixture extends Instrumentation {
    private boolean checkout,owner,shop;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        shop=args!=null && "shop".equals(args.getString("scenario"));
        checkout=args!=null && "checkout".equals(args.getString("scenario"));
        owner=args!=null && "owner".equals(args.getString("scenario"));
        start();
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            Context c=getTargetContext();
            if (!"ru.merchhub.app.debug".equals(c.getPackageName())) throw new IllegalStateException();
            if (shop) {
                setupShop(c);
                result.putString("result","shop-ready");
                finish(-1,result);
                return;
            }
            if (owner) {
                verifyOwner(c);
                result.putString("result","owner-ready");
                finish(-1,result);
                return;
            }
            if (checkout) {
                // Use the isolated store edited by the UI checks, with the same reserve as a real market.
                android.content.SharedPreferences prefs=c.getSharedPreferences("merch_hub_native_v1",0);
                JSONObject data=new JSONObject(prefs.getString("data","{}"));
                JSONObject m=MarketStock.require(data,"m1");
                java.util.Map<String,Integer> goods=new java.util.LinkedHashMap<>();
                goods.put("p1",23);
                goods.put("p2",2);
                MarketStock.select(data,"m1",goods,true);
                for (String id:goods.keySet()) MarketStock.pack(m,id,true);
                MarketStock.start(data,"m1",System.currentTimeMillis());
                if (!prefs.edit().putString("data",data.toString()).commit()) throw new IllegalStateException();
                result.putString("result","checkout-ready");
                finish(-1,result);
                return;
            }
            verifyExchangeDefaults(c);
            LauncherIconCheck.verify(c);
            String room=TeamSales.id();
            JSONObject product=new JSONObject().put("name","Значок").put("id","p").put("priceKop",25000).put("quantity",3);
            JSONObject second=new JSONObject().put("name","Бета").put("id","q").put("priceKop",25000).put("quantity",2);
            JSONArray items=new JSONArray().put(product.put("zone","Стенд")).put(second.put("zone","Стол"));
            for (int i=0;i<2;i++) {
                items.getJSONObject(i).put("photo",true).put("photoIndex",i);
                try (FileOutputStream stream=new FileOutputStream(new File(c.getNoBackupFilesDir(),TeamPhotos.file(room,i)))) {
                    swatch(i).compress(android.graphics.Bitmap.CompressFormat.JPEG,80,stream);
                }
            }
            JSONObject rule=new JSONObject().put("units",2).put("base",25000).put("amount",40000)
                    .put("ids",new JSONArray().put("p").put("q"));
            JSONObject state=new JSONObject().put("name","Тест без сети").put("items",items)
                    .put("images",2).put("version",2).put("deals",new JSONArray().put(rule))
                    .put("board",new JSONArray().put(new JSONObject().put("id",TeamSales.id()).put("number",1).put("status","pickup")));
            state.put("transfer",new Transfer("79"+"000000000",Transfer.SBER,"Тест").data());
            JSONObject log=new JSONObject().put("state",state).put("pending",new JSONArray());
            try (FileOutputStream stream=new FileOutputStream(new File(c.getNoBackupFilesDir(),"team-"+room+".json"))) {
                stream.write(log.toString().getBytes(StandardCharsets.UTF_8));
            }
            new CloudSession(c,true).save(TeamSales.id());
            if (!c.getSharedPreferences("team",0).edit().putString("room",room).commit()) throw new IllegalStateException();
            result.putString("result","fixture-ready");
            finish(-1,result);
        } catch (Exception problem) {
            result.putString("result",problem.getClass().getName());
            finish(0,result);
        }
    }
    private static android.graphics.Bitmap swatch(int i) {
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(168,168,android.graphics.Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(i==0?0xff609679:0xffffcd81);
        return bitmap;
    }

    private static void verifyExchangeDefaults(Context c) {
        android.content.SharedPreferences prefs=c.getSharedPreferences("test-exchange-options",0);
        prefs.edit().clear().commit();
        if(!ShopExchange.syncEnabled(prefs)||!ShopExchange.backupEnabled(prefs))throw new AssertionError("New profile");
        prefs.edit().putString("bound","legacy").commit();
        if(!ShopExchange.syncEnabled(prefs)||!ShopExchange.backupEnabled(prefs))throw new AssertionError("Old account");
        prefs.edit().putBoolean("sync",false).commit();
        if(ShopExchange.syncEnabled(prefs)||ShopExchange.backupEnabled(prefs))throw new AssertionError("Legacy opt-out");
        prefs.edit().putBoolean("autoBackup",true).commit();
        if(ShopExchange.syncEnabled(prefs)||!ShopExchange.backupEnabled(prefs))throw new AssertionError("Backup only");
        prefs.edit().putBoolean("sync",true).putBoolean("autoBackup",false).commit();
        if(!ShopExchange.syncEnabled(prefs)||ShopExchange.backupEnabled(prefs))throw new AssertionError("Sync only");
    }

    private static void setupShop(Context c) throws Exception {
        android.content.SharedPreferences prefs=c.getSharedPreferences("merch_hub_native_v1",0);
        if (prefs.contains("data")) throw new IllegalStateException("Expected a fresh emulator");
        JSONObject data=StoreStart.empty();
        File dir=new File(c.getFilesDir(),"product-photos");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("Photo directory");
        String[] names={"Альфа","Бета","Гамма","Дельта"};
        int[] price={99,299,150,799},stock={24,2,12,3};
        for (int i=0;i<names.length;i++) {
            String filename="color-"+i+".png";
            try (FileOutputStream out=new FileOutputStream(new File(dir,filename))) {
                swatch(i).compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
            }
            data.getJSONArray("products").put(new JSONObject().put("id","p"+(i+1)).put("name",names[i])
                    .put("status","В наличии").put("stock",stock[i]).put("price",price[i]).put("cost",45)
                    .put("shelfName",names[i]).put("photoFile",filename));
        }
        java.util.Calendar day=java.util.Calendar.getInstance();
        java.text.SimpleDateFormat iso=new java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.US);
        day.add(java.util.Calendar.DATE,14);
        String deadline=iso.format(day.getTime());
        day.add(java.util.Calendar.DATE,11);
        data.getJSONArray("markets").put(new JSONObject().put("id","m1").put("name","Городской маркет")
                .put("city","Москва").put("date",iso.format(day.getTime())).put("deadline",deadline)
                .put("reminder",7).put("submitted",false).put("accepted",false).put("paid",false)
                .put("revenue",0).put("salesDone",false));
        if (!prefs.edit().putString("data",data.toString()).commit()) throw new IllegalStateException();
    }

    /** Check real Android photo encoding and copy gestures with disposable data only. */
    private void verifyOwner(Context c) throws Exception {
        android.content.Intent intent=new android.content.Intent(c,MainActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
        MainActivity a=(MainActivity)startActivitySync(intent);
        waitForIdleSync();
        for (int i=0;i<50 && !a.hasWindowFocus();i++) android.os.SystemClock.sleep(100);
        String id=TeamSales.id();
        JSONObject market=SaleBook.find(a.items("markets"),"m1");
        JSONArray files=new JSONArray();
        JSONObject payload=TeamSales.open(a,market,files);
        JSONObject request=TeamPhotos.upload(a,payload,files);
        if (!request.getJSONObject("photos").has("p1") ||
                request.getJSONArray("items").getJSONObject(0).has("photo")) throw new IllegalStateException("photo");
        new CloudSession(c).save(TeamSales.id());
        a.team.init(id,payload);
        boolean[] passed={false};
        runOnMainSync(() -> {
            StoreUi ui=new StoreUi(a);
            android.widget.TextView test=ui.text("ABCD EFGH 2345",16,StoreUi.BLUE,true);
            ui.copyCode(test);
            if (!test.performLongClick()) return;
            android.content.ClipboardManager clipboard=a.getSystemService(android.content.ClipboardManager.class);
            android.content.ClipData clip=clipboard.getPrimaryClip();
            if (clip==null || clip.getDescription().getExtras()==null || !"ABCDEFGH2345".contentEquals(clip.getItemAt(0).getText())
                    || !clip.getDescription().getExtras().getBoolean("android.content.extra.IS_SENSITIVE")) return;
            passed[0]=a.editMarket("m1",(data,m) -> m.put("teamId",id).put("teamSeq",0));
            a.finish();
        });
        if (!passed[0]) throw new IllegalStateException("Owner fixture");
    }
}
