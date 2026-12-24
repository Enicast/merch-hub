package ru.merchhub.prototype;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.DateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.Objects;
import java.util.UUID;

/** An outstanding sequence is itself durable. Rebase against the last submitted input
 * if a reply was lost, or against the offered document once its cursor is committed. */
final class ShopExchange extends StoreUi {
    private final SharedPreferences db;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private boolean running,busy;
    private String error="";
    private TextView label,backupLabel;
    private boolean copying;
    private String backupError="";

    ShopExchange(MainActivity a) {super(a);db=a.ledger();}
    static boolean syncEnabled(SharedPreferences prefs){return prefs.getBoolean("sync",true);}
    static boolean backupEnabled(SharedPreferences prefs){
        // Before backups had their own switch, the sync opt-out meant local-only.
        return prefs.getBoolean("autoBackup",syncEnabled(prefs));
    }
    boolean enabled(){return syncEnabled(db);}
    boolean autoEnabled(){return backupEnabled(db);}
    void signedIn(){if(running)start();}
    private String backupStatus(){
        if(!autoEnabled())return "Автокопирование выключено";
        if(copying)return "Сохраняем копию…";
        if(!backupError.isEmpty())return backupError;
        long at=db.getLong("backupAt",0);
        if(at==0)return "Первая копия появится после добавления данных и подключения к сети";
        return "Сохранено · "+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(at));
    }
    void backupControls(LinearLayout page){
        section(page,"Резервные копии",null,null);
        android.widget.CheckBox box=new android.widget.CheckBox(a);
        box.setText("Автоматически сохранять на сервере");
        box.setTextColor(INK);
        box.setChecked(autoEnabled());
        box.setOnCheckedChangeListener((v,on)->{
            db.edit().putBoolean("autoBackup",on).apply();
            backupError="";update();
            if(on)start();
        });
        page.addView(box);
        backupLabel=text(backupStatus(),14,INK,true);
        page.addView(backupLabel);
        page.addView(text("При открытом приложении и наличии сети изменения сохраняются примерно раз в минуту. Копии без фото доступны участникам магазина. При остановке обмена копируется магазин с этого телефона.",14,MUTED,false));
        gap(page,10);
    }
    private JSONObject conflicts(){
        try{return new JSONObject(db.getString("conflicts","{}"));}
        catch(Exception invalid){return new JSONObject();}
    }
    String status(){
        if(!enabled())return "Выключена";
        if(!new CloudSession(a).present())return "Войдите для синхронизации";
        if(!error.isEmpty())return error;
        if(conflicts().length()>0)return "Нужна сверка · "+conflicts().length();
        long last=db.getLong("syncTime",0);
        if(busy)return "Синхронизация…";
        if(last==0 || db.getLong("seq",0)!=db.getLong("seen",0))return "Ожидаем подключения";
        return "Последний обмен · "+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(last));
    }
    void controls(LinearLayout page,JSONObject me) {
        section(page,"Синхронизация",null,null);
        LinearLayout box=group();
        label=text(status(),15,INK,true);box.addView(label);
        JSONArray shops=me.optJSONArray("shops");
        for(int i=0;shops!=null&&i<shops.length();i++) {
            JSONObject row=shops.optJSONObject(i);
            String key=row.optString("id"),name=row.optString("name");
            String bound=db.getString("syncShop","");
            if (!bound.isEmpty()&&!key.equals(bound))continue;
            if(enabled()&&bound.isEmpty()&&shops.length()==1)db.edit().putString("syncShop",key).apply();
            boolean on=enabled()&&key.equals(db.getString("syncShop",""));
            entry(box,"updates",BLUE,on?"Приостановить":"Включить обмен",name,()->{
                if(on){
                    boolean copy=autoEnabled();
                    db.edit().putBoolean("autoBackup",copy).putBoolean("sync",false).apply();
                    if(copy)toast("Автокопирование на сервер продолжится");
                    a.showPage("cloud");return;
                }
                new MerchDialog.Builder(a).setTitle("Синхронизировать магазин?")
                    .setMessage("Товары, фото, чеки, расходы и контакты будут доступны участникам магазина «"+name+"». Изменения объединятся. Открытый чек и реквизиты останутся на этом устройстве.")
                    .setPositiveButton("Включить",(d,w)->{
                        db.edit().putBoolean("autoBackup",autoEnabled()).putBoolean("sync",true).putString("syncShop",key).apply();
                        error="";a.showPage("cloud");start();
                    }).setNegativeButton("Отмена",null).show();
            });
        }
        if(enabled()){
            box.addView(link("Синхронизировать сейчас",this::start));
            JSONObject list=conflicts();
            for(Iterator<String> it=list.keys();it.hasNext();){
                String key=it.next();
                JSONObject c=list.optJSONObject(key);
                entry(box,"history",ORANGE,c.optString("title"),c.optString("reason").isEmpty()?"Выберите вариант":c.optString("reason"),()->choice(key,c));
            }
        }
        page.addView(box);
        page.addView(text("При открытом приложении изменения отправляются автоматически. Без связи они остаются здесь. Не удаляйте приложение до окончания обмена.",14,MUTED,false));
    }
    private void choice(String key,JSONObject c){
        LinearLayout box=column();pad(box,18,14);
        box.addView(text("В магазине\n"+c.optString("current")+"\n\nВторой вариант\n"+c.optString("other"),16,INK,false));
        MerchDialog dialog=new MerchDialog.Builder(a).setTitle(c.optString("title")).setView(scroll(box)).setNegativeButton("Отмена",null).create();
        gap(box,12);
        box.addView(button(c.optBoolean("pick")?"Оставить текущее":"Сверено",true,()->decide(key,false,dialog)));
        if(c.optBoolean("pick"))box.addView(button("Применить второй вариант",false,()->decide(key,true,dialog)));
        dialog.show();
    }
    private void decide(String key,boolean other,MerchDialog dialog){
        try{
            JSONObject pending=new JSONObject(db.getString("choices","{}")).put(key,other);
            if(!db.edit().putString("choices",pending.toString()).commit())throw new IOException();
            dialog.dismiss();toast("Решение сохранено");start();
        }catch(Exception e){toast("Не удалось сохранить выбор");}
    }

    private void update(){
        if(label!=null&&label.isAttachedToWindow())label.setText(status());
        if(backupLabel!=null&&backupLabel.isAttachedToWindow())backupLabel.setText(backupStatus());
    }
    void start(){running=true;timer.removeCallbacks(poll);timer.postDelayed(poll,300);}
    void pause(){running=false;timer.removeCallbacks(poll);}
    private final Runnable poll=new Runnable(){
        @Override public void run(){
            if(!running)return;
            timer.postDelayed(this,10000);
            // The token is published after the account's choices have been saved.
            if(busy||!a.readable()||!new CloudSession(a).present()||(!enabled()&&!autoEnabled()))return;
            final String source=a.savedStore(),name=a.shopName(),choices=db.getString("choices","{}");
            final boolean sync=enabled();
            if(!sync&&source==null)return;
            busy=true;update();
            new Thread(()->{
                try {exchange(source,name,choices,sync);}
                catch(Exception ex){
                    int code=ex instanceof HubApi.Error?((HubApi.Error)ex).status:0;
                    finish(code==401?"Войдите заново":code==413?"Магазин превышает лимит сервера":
                        code==409?"Конфликт версии. Проверьте сверку":code!=0?"Синхронизация отложена · "+code:
                        ex instanceof IOException?"Нет связи · изменения на телефоне":"Проверьте данные магазина и фото");
                }
            },"shop-sync").start();
        }
    };
    private void finish(String message){timer.post(()->{
        busy=false;error=message;
        if(!enabled()&&!message.isEmpty())backupError=message;
        update();
    });}
    private static String hash(byte[] bytes) throws Exception {
        StringBuilder out=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))
            out.append(Integer.toHexString((b&255)+256).substring(1));
        return out.toString();
    }
    private static String signature(String name,String source) throws Exception {
        return hash((name+"\n"+source).getBytes(StandardCharsets.UTF_8));
    }
    // Only the server builds a snapshot of a synced shop. A local-only copy has
    // its own fingerprint and never advances a sync cursor or replaces a store.
    private void backup(String token,String shop,long revision,String name,String source,String fingerprint){
        final String key=shop+":"+(revision>0?"sync:"+revision:"local:"+fingerprint);
        timer.post(()->{
            long elapsed=System.currentTimeMillis()-db.getLong("backupAt",0);
            if(!running||copying||!autoEnabled()||enabled()!=(revision>0)||!new CloudSession(a).present()
                    ||!shop.equals(db.getString("syncShop",""))||key.equals(db.getString("backupKey",""))
                    ||(elapsed>=0&&elapsed<65000))return;
            copying=true;update();
            new Thread(()->{
                String failure="";
                try{
                    JSONObject body=revision>0?new JSONObject().put("revision",revision):
                            ShopWire.backup(new JSONObject(source),name);
                    if(autoEnabled()&&enabled()==(revision>0)){
                        JSONObject reply=HubApi.call(token,"POST","/shops/"+shop+"/snapshots/auto",body);
                        SharedPreferences.Editor edit=db.edit().putString("backupKey",key);
                        if(!reply.optBoolean("empty")){
                            if(reply.getLong("revision")<=0)throw new IOException();
                            edit.putLong("backupAt",System.currentTimeMillis());
                        }
                        edit.apply();
                    }
                }catch(Exception e){
                    int code=e instanceof HubApi.Error?((HubApi.Error)e).status:0;
                    failure=code==401?"Войдите заново":code==413?"Копия больше 8 МБ":
                            "Автокопирование отложено · повторим автоматически";
                }
                final String message=failure;
                timer.post(()->{copying=false;backupError=message;update();});
            },"shop-backup").start();
        });
    }
    private void exchange(String source,String name,String choices,boolean sync) throws Exception {
        String token=new CloudSession(a).read();
        String shop=db.getString("syncShop","");
        if(shop.isEmpty()){
            JSONObject me=HubApi.call(token,"GET","/me",null);
            if(me.getJSONArray("shops").length()!=1){finish("Выберите магазин в аккаунте");return;}
            shop=me.getJSONArray("shops").getJSONObject(0).getString("id");
            if(!db.edit().putString("syncShop",shop).commit())throw new IOException();
        }
        if(!shop.matches("[a-f0-9]{32}"))throw new IOException();
        String url="/shops/"+shop+"/sync";
        long n,seen;
        String id;
        String local=signature(name,source);
        if(!sync){
            backup(token,shop,0,name,source,local);
            finish("");return;
        }
        long current=db.getLong("revision",-1);
        if(local.equals(db.getString("fingerprint","")) && choices.equals("{}")
                && db.getLong("seen",0)==db.getLong("seq",0)
                && HubApi.call(token,"GET",url,null).getLong("revision")==current){
            if(current>0)backup(token,shop,current,null,null,null);
            finish("");return;
        }
        synchronized(ShopExchange.class){
            n=db.getLong("seq",0)+1;seen=db.getLong("seen",0);
            id=db.getString("replica",UUID.randomUUID().toString().replace("-",""));
            if(!db.edit().putLong("seq",n).putString("replica",id).commit())throw new IOException();
        }
        JSONObject store=source==null?new JSONObject():new JSONObject(source);
        Photos photos=new Photos(token,url);
        JSONObject request=new JSONObject().put("replica",id).put("seq",n).put("seen",seen)
                .put("doc",ShopWire.send(store,name,id,photos));
        JSONObject decisions=new JSONObject(choices);
        JSONArray actions=new JSONArray();
        for(Iterator<String> it=decisions.keys();it.hasNext();){
            String key=it.next();
            actions.put(new JSONObject().put("id",key).put("other",decisions.getBoolean(key)));
        }
        request.put("resolve",actions);
        if(!enabled()||n!=db.getLong("seq",0)) {finish("");return;}
        JSONObject response=HubApi.call(token,"POST",url,request);
        if(response.getLong("seq")!=n)throw new IOException();
        JSONObject next=ShopWire.receive(store,response,photos);
        ProductTags.load(next);
        String nextName=response.getJSONObject("doc").getString("name");
        String fingerprint=signature(nextName,next.toString());
        String issues=response.getJSONObject("conflicts").toString();
        long revision=response.getLong("revision");
        backup(token,shop,revision,null,null,null);
        timer.post(()->{
            busy=false;error="";
            try{
                if(!running||!enabled()||!new CloudSession(a).present()||db.getLong("seq",0)!=n
                        || !Objects.equals(source,a.savedStore())||!name.equals(a.shopName())
                        || !choices.equals(db.getString("choices","{}"))|| !a.canApply()){
                    error="Получение изменений после завершения ввода";return;
                }
                boolean changed=!local.equals(fingerprint);
                SharedPreferences.Editor edit=db.edit().putLong("seen",n).putLong("revision",revision)
                        .putLong("syncTime",System.currentTimeMillis()).putString("fingerprint",fingerprint)
                        .putString("conflicts",issues).remove("choices").putString("photoKeys",photos.keys.toString());
                if(!a.applyExchange(next,nextName,edit,changed))error="Недостаточно места для сохранения";
            }catch(Exception ex){error="Не удалось обновить магазин";}
            finally{update();}
        });
    }

    private final class Photos implements ShopWire.Images {
        final String token,url;
        final JSONObject keys=new JSONObject(),old;
        Photos(String token,String url) throws Exception {
            this.token=token;this.url=url+"/photos/";
            old=new JSONObject(db.getString("photoKeys","{}"));
        }
        @Override public String send(String file) throws Exception {
            if(keys.has(file))return keys.getString(file);
            if(old.has(file)){keys.put(file,old.getString(file));return old.getString(file);}
            if(!a.hasPhoto(file))return null;
            Bitmap bitmap=new ProductPhotos(a).read(file,800);
            if(bitmap==null)return null;
            int edge=Math.max(bitmap.getWidth(),bitmap.getHeight());
            if(edge>900)bitmap=Bitmap.createScaledBitmap(bitmap,Math.max(1,bitmap.getWidth()*900/edge),
                    Math.max(1,bitmap.getHeight()*900/edge),true);
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            if(!bitmap.compress(Bitmap.CompressFormat.JPEG,82,out))throw new IOException();
            if(out.size()>550000){
                out.reset();
                if(!bitmap.compress(Bitmap.CompressFormat.JPEG,62,out))throw new IOException();
            }
            byte[] bytes=out.toByteArray();
            String key=hash(bytes);
            HubApi.call(token,"PUT",url+key,new JSONObject().put("jpeg",Base64.encodeToString(bytes,Base64.NO_WRAP)));
            keys.put(file,key);
            return key;
        }
        @Override public String receive(String key) throws Exception {
            for(Iterator<String> it=keys.keys();it.hasNext();){
                String file=it.next();
                if(key.equals(keys.optString(file))&&a.hasPhoto(file))return file;
            }
            byte[] bytes=Base64.decode(HubApi.call(token,"GET",url+key,null).getString("jpeg"),Base64.DEFAULT);
            if(!key.equals(hash(bytes)))throw new IOException();
            BitmapFactory.Options check=new BitmapFactory.Options();check.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(bytes,0,bytes.length,check);
            if(check.outWidth<1||check.outHeight<1||check.outWidth>1600||check.outHeight>1600)throw new IOException();
            String file="sync-"+key+".png";
            File target=a.productPhotoFile(file);
            if(!target.getParentFile().isDirectory()&&!target.getParentFile().mkdirs())throw new IOException();
            File tmp=File.createTempFile("photo",".part",target.getParentFile());
            try(FileOutputStream out=new FileOutputStream(tmp)){
                out.write(bytes);out.getFD().sync();
            }
            if(!tmp.renameTo(target))throw new IOException();
            keys.put(file,key);return file;
        }
    }
}
