package ru.merchhub.prototype;

import android.os.CountDownTimer;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** One owner flow, both before and after the shared register has opened. */
final class MarketInvite extends StoreUi {
    private final String market;
    private final LinearLayout body;
    private final MerchDialog dialog;
    private CountDownTimer countdown;
    private String room;

    MarketInvite(MainActivity a,String market) {
        super(a);
        this.market=market;
        body=column();
        pad(body,20,10);
        dialog=new MerchDialog.Builder(a).setTitle("Код маркета").setView(body).create();
        dialog.setOnDismissListener(d -> {if (countdown!=null) countdown.cancel();});
    }

    private JSONObject current() {return SaleBook.find(a.items("markets"),market);}

    void show() {explain("",false);}

    private void explain(String problem,boolean login) {
        JSONObject m=current();
        if (m==null || !MarketStock.live(m)) {toast("Сначала начните маркет");return;}
        body.removeAllViews();
        body.addView(text(m.optString("name"),19,INK,true));
        gap(body,8);
        body.addView(text("Покажите код одному помощнику. На его телефоне откройте «Маркеты» → «Я помощник» или ссылку для браузера. Для подключения нужен интернет.",15,MUTED,false));
        gap(body,14);
        if (!problem.isEmpty()) {
            body.addView(text(problem,15,ORANGE,true));
            gap(body,12);
        }
        if (login || !new CloudSession(a).present()) {
            body.addView(text("Создать код может автор после входа в аккаунт. Помощнику аккаунт не нужен.",15,INK,false));
            gap(body,12);
            body.addView(button("Войти или создать аккаунт",true,() -> {
                dialog.dismiss();
                a.showPage("cloud");
            }),size(FULL,FIT));
        } else {
            if (m.has("teamId")) {
                room=m.optString("teamId");
                JSONObject log=a.team.read(room);
                if (log==null || log.optBoolean("closing")) {toast("Проверьте состояние смены");return;}
                body.addView(text("Код действует 5 минут. Новый код отменит предыдущий. Подключённые помощники останутся в смене.",15,INK,false));
            } else {
                Transfer recipient=new TransferUi(a).active();
                String pay=recipient==null ? "" : " Помощники также увидят реквизиты для QR · "+
                        recipient.bank+", "+recipient.number()+", "+recipient.name+".";
                body.addView(text("Включится совместная касса. На сервер отправятся фото, названия, цены, зоны, акции и остатки маркета, номера и статусы скетчей."+pay,15,INK,false));
                gap(body,10);
                body.addView(text("После подключения можно продавать без сети. Отложенные чеки остаются на своём телефоне. Изменение цен и возвраты доступны после совместной работы.",14,MUTED,false));
            }
            gap(body,16);
            body.addView(button("Создать код",true,this::start),size(FULL,FIT));
        }
        if (!dialog.isShowing()) dialog.show();
    }

    private void start() {
        JSONObject m=current();
        if (m==null || !MarketStock.live(m)) {dialog.dismiss();return;}
        boolean open=!m.has("teamId");
        JSONArray files=new JSONArray();
        JSONObject payload;
        try {
            payload=open ? TeamSales.open(a,m,files) : null;
        } catch (Exception ex) {explain("Проверьте товары, цены и акции маркета",false);return;}
        if (open) room=TeamSales.id();
        dialog.dismiss();
        MerchDialog loading=new MerchDialog.Builder(a).setMessage("Создаём код…").setCancelable(false).show();
        new Thread(() -> {
            boolean opened=false;
            JSONObject response=null;
            Exception error=null;
            try {
                String token=a.team.token(false), path="/teams/"+room+"/";
                if (open) {
                    HubApi.call(token,"POST",path+"open",TeamPhotos.upload(a,payload,files));
                    opened=true;
                }
                response=HubApi.call(token,"POST",path+"invite",new JSONObject());
            } catch (Exception ex) {error=ex;}
            boolean created=opened;
            JSONObject result=response;
            Exception problem=error;
            a.runOnUiThread(() -> {
                if (a.isDestroyed() || a.isFinishing()) return;
                loading.dismiss();
                if (created) {
                    try {a.team.init(room,payload);}
                    catch (Exception e) {explain("Не удалось сохранить смену на телефоне",false);return;}
                    if (!a.editMarket(market,(data,x) -> {
                        MarketStock.ensure(MarketStock.live(x) && !x.has("teamId"),"Маркет недоступен");
                        x.put("teamId",room).put("teamSeq",0);
                    })) return;
                    a.market.open(market,"sell");
                }
                if (problem!=null) {
                    int status=problem instanceof HubApi.Error ? ((HubApi.Error)problem).status : 0;
                    String why=status==401 ? "Войдите в аккаунт автора заново" :
                            status==400 ? "Сервер отклонил данные. Проверьте товары, цены и акции" :
                            status==413 ? "Список товаров с фото слишком большой" :
                            status==429 ? "Много попыток. Попробуйте позже" :
                            status!=0 ? "Не удалось создать код. Проверьте состояние смены" :
                            "Нет связи с сервером. Проверьте интернет и повторите попытку";
                    explain(why,status==401);
                } else display(result);
            });
        },"market-invite").start();
    }

    private void display(JSONObject info) {
        String value=info.optString("code");
        if (value.length()!=12) {explain("Не удалось получить код",false);return;}
        body.removeAllViews();
        TextView pin=text(value.substring(0,4)+" "+value.substring(4,8)+" "+value.substring(8),24,BLUE,true);
        pin.setTypeface(android.graphics.Typeface.MONOSPACE);
        pin.setGravity(Gravity.CENTER);
        pin.setBackground(a.shape(TINT,0,18));
        pad(pin,0,18);
        copyCode(pin);
        body.addView(pin,size(FULL,FIT));
        gap(body,12);
        TextView time=text("",15,INK,true);
        body.addView(time);
        gap(body,6);
        body.addView(text("Удерживайте код для копирования. Помощник вводит его в «Маркетах» → «Я помощник» или в браузере.",15,MUTED,false));
        gap(body,16);
        body.addView(button("Скопировать код",true,() ->
                copyText("Код маркета",RecoveryCode.clean(pin.getText().toString()),true)),size(FULL,FIT));
        body.addView(link("Скопировать ссылку для iPhone",() ->
                copyText("Касса помощника",HubApi.BASE+"/helper/",false)),size(FULL,FIT));
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        long millis=info.optLong("expires")*1000-System.currentTimeMillis();
        countdown=new CountDownTimer(millis>0 && millis<=300000 ? millis : 300000,1000) {
            @Override public void onTick(long left) {
                long seconds=(left+999)/1000;
                time.setText(String.format(Locale.ROOT,"Один вход · осталось %d:%02d",seconds/60,seconds%60));
            }
            @Override public void onFinish() {
                pin.setText("");
                explain("Срок действия кода истёк",false);
            }
        }.start();
    }
}
