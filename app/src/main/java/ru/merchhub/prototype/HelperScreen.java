package ru.merchhub.prototype;

import android.os.Build;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

final class HelperScreen extends StoreUi {
    HelperScreen(MainActivity a) {super(a);}

    static View create(MainActivity a) {
        String room=a.team.helper();
        if (!room.isEmpty() && a.team.guest.present()) {
            a.shared=new TeamScreen(a,room,null);
            return a.shared.create();
        }
        return new HelperScreen(a).join();
    }

    private View join() {
        LinearLayout page=page();
        page.addView(heading("Я помощник",a::onBackPressed,null));
        gap(page,14);
        page.addView(text("Попросите автора открыть иконку команды на маркете и показать код. Регистрация не нужна.",15,MUTED,false));
        gap(page,12);
        LinearLayout panel=group();
        pad(panel,14,12);
        EditText name=labeledField(panel,"Имя для чата и чеков","",false);
        EditText code=labeledField(panel,"Код маркета","",false);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        code.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT>=26) code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        page.addView(panel);
        gap(page,14);
        TextView hint=text("Вам доступны товары, чат и выдача оплаченных скетчей одного маркета. При обрыве связи чеки останутся на этом телефоне до отправки.",14,MUTED,false);
        page.addView(button("Подключиться",true,() -> {
            String who=name.getText().toString().trim(), value=RecoveryCode.clean(code.getText().toString());
            if (who.isEmpty() || who.length()>32 || !value.matches("[2-9A-HJ-NP-Z]{12}")) {
                toast("Укажите имя до 32 знаков и код из 12 знаков");return;
            }
            code.setText("");
            waitFor(() -> HubApi.call(null,"POST","/assist",new JSONObject().put("name",who).put("code",value).put("version",2)),
                    response -> {
                        String id=response.getString("room");
                        if (!a.team.helper().isEmpty() && !id.equals(a.team.helper())) {
                            release(response);
                            toast("Остались чеки другого маркета. Введите код именно того маркета.");
                            return;
                        }
                        JSONArray markets=a.items("markets");
                        for (int i=0;i<markets.length();i++) {
                            if (id.equals(markets.optJSONObject(i).optString("teamId"))) {
                                release(response);
                                toast("Вы уже автор этого маркета. Откройте его в «Маркетах».");
                                return;
                            }
                        }
                        a.team.init(id,new JSONObject().put("name","Загрузка маркета").put("items",new JSONArray()));
                        a.team.guest.save(response.getString("token"));
                        if (!a.team.setHelper(id,who)) throw new java.io.IOException();
                        a.showPage("helper");
                    },"Код недействителен или уже использован");
        }),size(FULL,FIT));
        gap(page,10);
        page.addView(hint);
        return scroll(page);
    }

    private void release(JSONObject response) {
        new Thread(() -> {
            try {HubApi.call(response.getString("token"),"POST","/teams/"+response.getString("room")+"/leave",new JSONObject());}
            catch (Exception ignored) { }
        },"leave-market").start();
    }

    void start(JSONObject market) {
        if (!new CloudSession(a).present()) {
            new MerchDialog.Builder(a).setTitle("Войдите как автор")
                    .setMessage("Для приглашения помощника нужен аккаунт. После входа вернитесь к этому маркету.")
                    .setPositiveButton("Открыть вход",(d,w) -> a.showPage("cloud"))
                    .setNegativeButton("Назад",null).show();
            return;
        }
        Transfer recipient=new TransferUi(a).active();
        String pay=recipient==null ? "" : " Участники получат ваши реквизиты для QR до конца смены · "+
                recipient.bank+", "+recipient.number()+", "+recipient.name+".";
        new MerchDialog.Builder(a).setTitle("Совместные продажи")
                .setMessage("Помощник получит фото, названия, цены, зоны, акции и остатки этого маркета. На сервер также отправятся номера и статусы скетчей для выдачи."+pay+" Для начала нужна сеть.\n\nДальше оба телефона смогут продавать офлайн. Перед завершением дождитесь отправки всех чеков. Отложенные чеки хранятся на том телефоне, где их создали. Изменение цен и возвраты доступны в обычном режиме.")
                .setNegativeButton("Отмена",null).setPositiveButton("Начать",(d,w) -> {
                    String id=TeamSales.id(), key=market.optString("id");
                    try {
                        org.json.JSONArray files=new org.json.JSONArray();
                        JSONObject payload=TeamSales.open(a,market,files);
                        waitFor(() -> HubApi.call(a.team.token(false),"POST","/teams/"+id+"/open",TeamPhotos.upload(a,payload,files)),response -> {
                            if (a.market.current()!=market) {toast("Откройте маркет ещё раз");return;}
                            a.team.init(id,payload);
                            if (a.editMarket(key,(data,m) -> {
                                MarketStock.ensure(MarketStock.live(m) && !m.has("teamId"),"Маркет недоступен");
                                m.put("teamId",id).put("teamSeq",0);
                            })) a.market.go("sell");
                        },"Войдите заново в свой аккаунт");
                    } catch (Exception problem) {toast("Проверьте товары и цены маркета");}
                }).show();
    }

    private interface Call { JSONObject run() throws Exception; }
    private interface Action { void run(JSONObject result) throws Exception; }

    private void waitFor(Call call,Action ready,String unauthorized) {
        MerchDialog loading=new MerchDialog.Builder(a).setMessage("Подключаемся…").setCancelable(false).show();
        new Thread(() -> {
            try {
                JSONObject result=call.run();
                a.runOnUiThread(() -> {
                    if (a.isDestroyed() || a.isFinishing()) return;
                    loading.dismiss();
                    try {ready.run(result);} catch (Exception problem) {toast("Не удалось сохранить доступ на телефоне");}
                });
            } catch (Exception ex) {
                a.runOnUiThread(() -> {
                    if (a.isDestroyed() || a.isFinishing()) return;
                    loading.dismiss();
                    toast(ex instanceof HubApi.Error && ((HubApi.Error)ex).status==401 ? unauthorized :
                            ex instanceof java.io.IOException ? "Для подключения проверьте сеть и код" : "Проверьте вход и данные маркета");
                });
            }
        },"connect-market").start();
    }
}
