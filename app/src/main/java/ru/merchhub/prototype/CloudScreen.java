package ru.merchhub.prototype;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.CountDownTimer;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/** The local shop is authoritative. Only an explicit confirmation uploads a snapshot. */
final class CloudScreen extends StoreUi {
    static final int EXPORT=315;
    private final CloudSession session;
    private final LinearLayout page;
    private final TextView message;
    private boolean busy;

    CloudScreen(MainActivity a) {
        super(a);
        session=new CloudSession(a);
        page=page();
        message=text("",15,MUTED,false);
    }

    View create() {
        page.addView(heading("Устройства и копии",a::onBackPressed,null));
        gap(page,14);
        page.addView(message);
        if (!session.present()) login();
        else {
            page.addView(link("Обновить",this::reload));
            page.post(this::reload);
        }
        return scroll(page);
    }

    private void reload() { request("GET","/me",null,this::account); }

    private interface Result { void accept(JSONObject response); }

    private void request(String method,String path,JSONObject body,Result done) {
        send(method,path,() -> body,done);
    }

    private interface Body { JSONObject get() throws Exception; }

    private void send(String method,String path,Body payload,Result done) {
        if (busy) return;
        busy=true;
        message.setTextColor(MUTED);
        message.setText("Подключаемся…");
        boolean login="/login".equals(path);
        new Thread(() -> {
            try {
                String token=login ? null : session.read();
                JSONObject result=HubApi.call(token,method,path,payload.get());
                if (login) {
                    try {
                        session.save(result.getString("token"));
                    } catch (Exception problem) {
                        session.clear();
                        try {
                            HubApi.call(result.getString("token"),"DELETE","/devices/"+result.getString("device"),null);
                        } catch (Exception ignored) { }
                        throw new java.security.GeneralSecurityException();
                    }
                }
                a.runOnUiThread(() -> {
                    if (!active()) return;
                    busy=false;
                    message.setText("");
                    done.accept(result);
                });
            } catch (Exception problem) {
                int status=problem instanceof HubApi.Error ? ((HubApi.Error)problem).status : 0;
                a.runOnUiThread(() -> {
                    if (!active()) return;
                    busy=false;
                    if (status==401 && !login) {
                        session.clear();
                        toast("Войдите заново по одноразовому коду");
                        a.showPage("cloud");
                        return;
                    }
                    String why;
                    if (status==401) why="Код недействителен. Проверьте логин или запросите новый код.";
                    else if (status==409) why="На сервере уже есть более свежая копия. Обновите список и проверьте её перед отправкой.";
                    else if (status==413) why="Размер копии превышает 8 МБ.";
                    else if (status==400) why=login ? "Проверьте логин и код." : "Проверьте название и данные магазина.";
                    else if (status==404) why="Запись больше недоступна. Обновите список.";
                    else if (problem instanceof java.security.GeneralSecurityException) {
                        session.clear();
                        why="Не удалось открыть хранилище ключей. Повторите вход с новым кодом.";
                    } else why="Не удалось получить ответ сервера. Проверьте подключение и обновите список.";
                    message.setTextColor(ORANGE);
                    message.setText(why);
                    toast(why);
                    if (!login && !session.present()) a.showPage("cloud");
                });
            }
        },"merch-server").start();
    }

    private boolean active() {
        return !a.isFinishing() && !a.isDestroyed() && page.isAttachedToWindow();
    }

    private void login() {
        message.setText("Вход по приглашению. Первый код выдаёт администратор. Для нового телефона нажмите «Добавить устройство» на уже подключённом.");
        LinearLayout form=group();
        gap(page,12);
        pad(form,16,12);
        EditText login=labeledField(form,"Логин",a.getSharedPreferences("profile",0).getString("login",""),false);
        EditText code=labeledField(form,"Одноразовый код","",false);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        code.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT>=26) code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        page.addView(form);
        gap(page,14);
        page.addView(button("Войти",true,() -> {
            if (busy) return;
            String name=login.getText().toString().trim().toLowerCase(Locale.ROOT);
            String otp=code.getText().toString().trim().replace(" ","").toUpperCase(Locale.ROOT);
            if (!name.matches("[a-zа-яё0-9._-]{3,40}") || !otp.matches("[2-9A-HJ-NP-Z]{10}")) {
                toast("Проверьте логин и код из 10 знаков");
                return;
            }
            code.setText("");
            try {
                JSONObject body=new JSONObject().put("login",name).put("code",otp).put("device",Build.MODEL);
                request("POST","/login",body,result -> a.showPage("cloud"));
            } catch (org.json.JSONException invalid) {toast("Проверьте данные для входа");}
        }),size(FULL,FIT));
        gap(page,12);
        page.addView(text("При входе передаются логин, код и модель устройства. Магазин остаётся на телефоне. Копии отправляются вручную.",14,MUTED,false));
    }

    private static String date(long seconds) {
        return DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(seconds*1000));
    }

    private void account(JSONObject me) {
        while (page.getChildCount()>3) page.removeViewAt(3);
        String login=me.optString("login"), current=me.optString("device");
        message.setText(String.format(Locale.ROOT,"Выполнен вход · %s",login));
        section(page,"Резервные копии",null,null);
        LinearLayout shops=group();
        JSONArray list=me.optJSONArray("shops");
        for (int i=0;list!=null && i<list.length();i++) {
            JSONObject shop=list.optJSONObject(i);
            String name=shop.optString("name"), id=shop.optString("id");
            entry(shops,"store",BLUE,name,"Сохранить или скачать копию",() -> versions(name,"/shops/"+id+"/snapshots"));
        }
        page.addView(shops);
        gap(page,8);
        page.addView(text("Обмена в реальном времени пока нет. Фото остаются на телефоне.",14,MUTED,false));
        section(page,"Устройства","Обновить",this::reload);
        LinearLayout devices=group();
        JSONArray all=me.optJSONArray("devices");
        for (int i=0;all!=null && i<all.length();i++) {
            JSONObject d=all.optJSONObject(i);
            String id=d.optString("id"), name=d.optString("name");
            boolean own=id.equals(current);
            entry(devices,"person",own ? OK : BLUE,name+(own ? " · это устройство" : ""),
                    own ? "Вход до "+date(d.optLong("expires")) : "Активность "+date(d.optLong("seen")),
                    own ? null : () -> disconnect(id,name,false));
        }
        page.addView(devices);
        gap(page,12);
        page.addView(button("Добавить устройство",true,() ->
                request("POST","/code",new JSONObject(),info -> showCode(login,info))),size(FULL,FIT));
        page.addView(link("Выйти на этом устройстве",() -> disconnect(current,"",true)),size(FULL,FIT));
    }

    private void disconnect(String id,String name,boolean own) {
        new AlertDialog.Builder(a).setTitle(own ? "Выйти из аккаунта?" : "Отключить "+name+"?")
                .setMessage("Для повторного входа потребуется новый код. Локальные данные останутся на устройстве.")
                .setNegativeButton("Отмена",null).setPositiveButton(own ? "Выйти" : "Отключить",(d,w) ->
                    request("DELETE","/devices/"+id,null,result -> {
                        if (own) session.clear();
                        a.showPage("cloud");
                    })).show();
    }

    private void showCode(String login,JSONObject info) {
        LinearLayout body=column();
        pad(body,20,16);
        body.addView(text("На своём втором телефоне введите логин "+login+" и этот код. Не сообщайте его другим людям.",16,INK,false));
        TextView pin=text(info.optString("code"),28,BLUE,true);
        pin.setGravity(Gravity.CENTER);
        pad(pin,0,16);
        body.addView(pin);
        TextView time=text("",14,MUTED,false);
        body.addView(time);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Добавить устройство").setView(body)
                .setNegativeButton("Отозвать код",(d,w) -> request("DELETE","/code",null,result -> {
                    toast("Код отозван"); reload();
                })).setPositiveButton("Готово",(d,w) -> reload()).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        CountDownTimer timer=new CountDownTimer(300000,1000) {
            @Override public void onTick(long left) {
                long seconds=Math.min((left+999)/1000,info.optLong("expires")-System.currentTimeMillis()/1000);
                if (seconds<=0) {onFinish();return;}
                time.setText(String.format(Locale.ROOT,"Код одноразовый. Осталось %d:%02d",seconds/60,seconds%60));
            }
            @Override public void onFinish() {pin.setText("");time.setText("Срок действия кода истёк");}
        };
        dialog.setOnDismissListener(d -> timer.cancel());
        timer.start();
    }

    private void versions(String name,String url) {
        request("GET",url,null,history -> {
            LinearLayout body=column();
            pad(body,18,14);
            long base=history.optLong("revision");
            JSONArray list=history.optJSONArray("versions");
            body.addView(text(base==0 ? "Здесь ещё нет копий." :
                    "Выберите версию для скачивания. Хранятся до 20 последних копий.",15,MUTED,false));
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle(name).setView(scroll(body))
                    .setNegativeButton("Закрыть",null)
                    .setPositiveButton("Создать копию",(d,w) -> confirmUpload(name,url,base)).create();
            LinearLayout rows=group();
            for (int i=0;list!=null && i<list.length();i++) {
                JSONObject v=list.optJSONObject(i);
                long revision=v.optLong("revision");
                entry(rows,"history",BLUE,"№ "+revision+" · "+date(v.optLong("created")),
                        ((v.optLong("bytes")+1023)/1024)+" КБ  ·  Скачать JSON",() -> {
                            dialog.dismiss();
                            export(url,revision);
                        });
            }
            gap(body,10);
            body.addView(rows);
            dialog.show();
        });
    }

    private void confirmUpload(String shop,String url,long base) {
        String data=a.savedStore();
        if (data==null) {toast("Сначала сохраните данные магазина на телефоне");return;}
        String name=a.shopName();
        if (name.trim().isEmpty() || name.trim().length()>64) {
            toast("Укажите в настройках название до 64 символов");return;
        }
        new AlertDialog.Builder(a).setTitle("Сохранить копию № "+(base+1)+"?")
                .setMessage("Магазин на телефоне «"+name+"» → «"+shop+"» на сервере.\n\nВсе участники этого магазина смогут скачать записи, включая чеки, расходы и контакты. Фото и профиль не передаются. Копия не объединяет изменения с других телефонов.")
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w) -> {
                    send("PUT",url,() -> {
                        JSONObject snapshot=new JSONObject().put("format",1).put("name",name).put("store",new JSONObject(data));
                        return new JSONObject().put("snapshot",snapshot).put("base",base)
                                .put("requestId",UUID.randomUUID().toString());
                    },result -> {
                        toast("Сохранена копия № "+result.optLong("revision"));
                        versions(shop,url);
                    });
                }).show();
    }

    private void export(String url,long revision) {
        new AlertDialog.Builder(a).setTitle("Скачать копию № "+revision+"?")
                .setMessage("Файл JSON содержит данные магазина в открытом виде. Выберите приватную папку. Телефонные записи не изменятся. Автоматического восстановления пока нет.")
                .setNegativeButton("Отмена",null).setPositiveButton("Скачать",(d,w) -> {
                    Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/json").putExtra(Intent.EXTRA_TITLE,"merch-hub-"+revision+".json");
                    a.pendingCloud=url+"/"+revision;
                    try { a.startActivityForResult(intent,EXPORT); }
                    catch (Exception error) {a.pendingCloud=null; toast("Не удалось выбрать папку");}
                }).show();
    }

    static void download(MainActivity a,String path,Uri destination) {
        if (path==null || !path.matches("/shops/[a-f0-9]{32}/snapshots/[1-9][0-9]{0,16}")) return;
        new Thread(() -> {
            try {
                String token=new CloudSession(a).read();
                JSONObject result=HubApi.call(token,"GET",path,null);
                byte[] bytes=result.getJSONObject("snapshot").toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream out=a.getContentResolver().openOutputStream(destination,"wt")) {
                    if (out==null) throw new java.io.IOException();
                    out.write(bytes);
                }
                a.runOnUiThread(() -> new StoreUi(a).toast("Копия сохранена в файл"));
            } catch (Exception ex) {
                a.runOnUiThread(() -> new StoreUi(a).toast("Не удалось сохранить копию. Проверьте соединение и папку."));
            }
        },"merch-export").start();
    }
}
