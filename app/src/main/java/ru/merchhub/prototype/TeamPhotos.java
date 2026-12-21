package ru.merchhub.prototype;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.AtomicFile;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;

/** Only small, re-encoded copies of the current selection are shared. */
final class TeamPhotos {
    static JSONObject upload(MainActivity a,JSONObject payload,JSONArray files) throws Exception {
        JSONObject photos=new JSONObject();
        JSONArray items=payload.getJSONArray("items");
        int budget=Math.min(17000,4200000/Math.max(1,items.length()));
        ProductPhotos loader=new ProductPhotos(a);
        try {
            for (int i=0;i<items.length();i++) {
                String file=files.optString(i);
                if (file.isEmpty()) continue;
                Bitmap source=loader.read(file,128);
                if (source==null) continue;
                for (int side=224;side>=56;side/=2) {
                    float scale=Math.min(1f,(float)side/Math.max(source.getHeight(),source.getWidth()));
                    Bitmap small=Bitmap.createScaledBitmap(source,Math.max(1,Math.round(source.getWidth()*scale)),
                            Math.max(1,Math.round(source.getHeight()*scale)),true);
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    boolean ok=small.compress(Bitmap.CompressFormat.JPEG,78,bytes);
                    if (small!=source) small.recycle();
                    if (ok && bytes.size()<=budget) {
                        JSONObject p=items.getJSONObject(i);
                        p.put("photo",true);
                        photos.put(p.getString("id"),Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP));
                        break;
                    }
                }
            }
        } finally {loader.close();}
        return new JSONObject(payload.toString()).put("photos",photos);
    }

    static String file(String room,int index) {return "preview-"+room+"-"+index+".jpg";}
    private static File path(MainActivity a,String room,int i) {return new File(a.getNoBackupFilesDir(),file(room,i));}

    static int expected(JSONArray items) {
        int n=0;
        for (int i=0;i<items.length();i++) if (items.optJSONObject(i).optBoolean("photo")) n++;
        return n;
    }

    static int cache(MainActivity a,String room,JSONArray items,JSONObject photos) throws Exception {
        int count=0;
        for (int i=0;i<items.length();i++) {
            JSONObject item=items.getJSONObject(i);
            if (!item.optBoolean("photo")) continue;
            AtomicFile f=new AtomicFile(path(a,room,i));
            if (f.getBaseFile().length()>0) { count++;continue; }
            if (photos==null) continue;
            byte[] data=Base64.decode(photos.optString(item.getString("id")),Base64.DEFAULT);
            BitmapFactory.Options opts=new BitmapFactory.Options();
            opts.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,opts);
            if (opts.outHeight<1 || opts.outWidth<1 || opts.outWidth>224 || opts.outHeight>224 ||
                    BitmapFactory.decodeByteArray(data,0,data.length)==null) continue;
            FileOutputStream out=f.startWrite();
            try {out.write(data);f.finishWrite(out);count++;}
            catch (Exception ex) {f.failWrite(out);throw ex;}
        }
        return count;
    }

    static void clear(MainActivity a,String room) {
        File[] files=a.getNoBackupFilesDir().listFiles((dir,name) -> name.startsWith("preview-"+room+"-"));
        if (files!=null) for (File file:files) file.delete();
    }
}
