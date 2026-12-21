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
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            Context c=getTargetContext();
            if (!"ru.merchhub.app.debug".equals(c.getPackageName())) throw new IllegalStateException();
            LauncherIconCheck.verify(c);
            String room=TeamSales.id();
            JSONObject product=new JSONObject().put("name","Значок").put("id","p").put("priceKop",25000).put("quantity",3);
            JSONObject state=new JSONObject().put("name","Тест без сети").put("items",new JSONArray().put(product));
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
}
