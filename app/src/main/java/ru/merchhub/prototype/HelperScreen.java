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
        page.addView(text("Введите одноразовый код с телефона автора. Для входа нужен интернет. Регистрация не нужна.",15,MUTED,false));
        page.addView(link("Где взять код маркета?",() -> new MerchDialog.Builder(a)
                .setTitle("Как получить код")
                .setMessage("1. Автор открывает «Маркеты» и начинает маркет после сборки.\n\n2. В кассе автор нажимает «Код маркета» → «Создать код».\n\n3. Введите полученные 12 знаков в течение 5 минут. Для каждого помощника нужен отдельный код.")
                .setPositiveButton("Понятно",null).show()));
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
            waitFor(() -> HubApi.call(null,"POST","/assist",new JSONObject().put("name",who).put("code",value).put("version",2)),
                    response -> {
                        code.setText("");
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
                    if (ex instanceof HubApi.Error) {
                        int status=((HubApi.Error)ex).status;
                        toast(status==401 || status==400 ? unauthorized : status==429 ?
                                "Много попыток. Попробуйте позже" : "Сервер не смог подключить вас к маркету");
                    } else toast("Нет связи с сервером. Проверьте интернет и повторите вход");
                });
            }
        },"connect-market").start();
    }
}
