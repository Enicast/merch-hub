package ru.merchhub.prototype;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import org.json.JSONObject;

/** Per-profile access state is independent of the sync and backup switches. */
final class AccountAccess extends StoreUi {
    private final SharedPreferences db;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private boolean running,busy;

    AccountAccess(MainActivity activity) {super(activity);db=a.ledger();}
    boolean blocked(){return db.getBoolean("accessBlocked",false);}
    void start(){running=true;timer.removeCallbacks(poll);timer.post(poll);}
    void stop(){running=false;timer.removeCallbacks(poll);}

    private final Runnable poll=new Runnable(){
        @Override public void run(){
            if(!running)return;
            timer.postDelayed(this,15000);
            if(busy)return;
            String key=db.getString("accessKey","");
            CloudSession session=new CloudSession(a);
            if(key.isEmpty()&&!session.present())return;
            busy=true;
            new Thread(()->{
                try {
                    String token=key.isEmpty()?session.read():null;
                    JSONObject result=HubApi.call(token,"POST","/access",key.isEmpty()?new JSONObject():new JSONObject().put("key",key));
                    String handle=result.getString("key");
                    boolean locked=result.getBoolean("blocked");
                    if(!handle.matches("[a-f0-9]{48}")||(!key.isEmpty()&&!key.equals(handle)))return;
                    timer.post(()->{
                        if(!running||!key.equals(db.getString("accessKey","")))return;
                        boolean changed=blocked()!=locked;
                        if(!changed&&!key.isEmpty())return;
                        db.edit().putString("accessKey",handle).putBoolean("accessBlocked",locked).apply();
                        if(changed&&!a.isFinishing()&&!a.isDestroyed()){
                            if(locked){a.exchange.pause();a.team.pause();}
                            a.recreate();
                        }
                    });
                }catch(Exception unavailable){
                    // Neither a timeout nor a rejected session may change the last confirmed state.
                }finally{timer.post(()->busy=false);}
            },"account-state").start();
        }
    };
    View screen(){
        LinearLayout page=page();
        gap(page,36);
        page.addView(text("Доступ к аккаунту ограничен",25,INK,true));
        gap(page,14);
        page.addView(text("Магазин недоступен. Обратитесь в поддержку. Для повторной проверки подключитесь к интернету.",16,MUTED,false));
        gap(page,20);
        page.addView(button("Проверить доступ",true,()->{start();toast("Проверяем доступ…");}));
        gap(page,12);
        page.addView(button("Другой аккаунт",false,()->new Profiles(a).choose()));
        return scroll(page);
    }
}
