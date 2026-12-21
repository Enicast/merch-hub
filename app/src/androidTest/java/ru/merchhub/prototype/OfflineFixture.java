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
    private boolean checkout,owner;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        checkout=args!=null && "checkout".equals(args.getString("scenario"));
        owner=args!=null && "owner".equals(args.getString("scenario"));
        start();
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            Context c=getTargetContext();
            if (!"ru.merchhub.app.debug".equals(c.getPackageName())) throw new IllegalStateException();
            if (owner) {
                verifyOwner(c);
                result.putString("result","owner-ready");
                finish(-1,result);
                return;
            }
            if (checkout) {
                // Use the disposable demo created by the editor checks, with the same reserve as a real market.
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
            LauncherIconCheck.verify(c);
            String room=TeamSales.id();
            JSONObject product=new JSONObject().put("name","Значок").put("id","p").put("priceKop",25000).put("quantity",3);
            JSONObject second=new JSONObject().put("name","Веточка").put("id","q").put("priceKop",25000).put("quantity",2);
            JSONArray items=new JSONArray().put(product.put("zone","Стенд")).put(second.put("zone","Стол"));
            android.graphics.Bitmap sheet=android.graphics.BitmapFactory.decodeResource(c.getResources(),R.drawable.demo_products);
            for (int i=0;i<2;i++) {
                items.getJSONObject(i).put("photo",true).put("photoIndex",i);
                android.graphics.Bitmap crop=android.graphics.Bitmap.createBitmap(sheet,i*sheet.getWidth()/3,0,
                        sheet.getWidth()/3,sheet.getHeight()/3);
                try (FileOutputStream stream=new FileOutputStream(new File(c.getNoBackupFilesDir(),TeamPhotos.file(room,i)))) {
                    android.graphics.Bitmap.createScaledBitmap(crop,168,168,true)
                            .compress(android.graphics.Bitmap.CompressFormat.JPEG,80,stream);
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
