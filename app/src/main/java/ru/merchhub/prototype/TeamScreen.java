package ru.merchhub.prototype;

import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.ArrayList;
import java.util.function.Consumer;

/** Shared sales desk. Helpers have no access to the owner's local dashboard. */
final class TeamScreen extends StoreUi {
    final String room;
    private final String market;
    private final boolean owner;
    private final LinearLayout root,warning,content,footer;
    private final ScrollView scroller;
    private final TextView label,indicator;
    private final Button sell,chat,people;
    private final EditText message;
    private JSONArray cart=new JSONArray();
    private int tab, seen;
    private boolean busy;
    private String previous="",zone="",undo="",undoProduct="";
    private final android.widget.GridView grid;
    private final LinearLayout zoneBar;
    private final ArrayList<JSONObject> visible=new ArrayList<>();
    private JSONArray backlog;
    private boolean modern;
    private final android.widget.BaseAdapter tiles=new android.widget.BaseAdapter() {
        public int getCount() {return visible.size();}
        public JSONObject getItem(int i) {return visible.get(i);}
        public long getItemId(int i) {return i;}
        public View getView(int i,View unused,android.view.ViewGroup parent) {return product(getItem(i));}
    };

    TeamScreen(MainActivity a,String room,String market) {
        super(a);
        this.room=room;
        this.market=market;
        owner=market!=null;
        root=column();
        root.setKeepScreenOn(a.getSharedPreferences("appearance",0).getBoolean("marketAwake",false));
        pad(root,14,8);
        LinearLayout head=row(),name=column();
        head.addView(circle("back","Назад",false,a::onBackPressed),size(44,44));
        gap(head,8);
        label=limit(text("",19,INK,true),1);
        indicator=text("",13,MUTED,false);
        name.addView(label);
        name.addView(indicator);
        tap(name,() -> a.team.refresh(room,market));
        head.addView(name,weight());
        root.addView(head);
        warning=row();
        warning.setBackground(a.shape(CARD,0,12));
        pad(warning,10,0);
        root.addView(warning);
        LinearLayout tabs=row();
        sell=link("Продажа",() -> select(0));
        chat=link("Чат",() -> select(1));
        people=link(owner ? "Команда" : "Смена",() -> select(2));
        for (Button b:new Button[]{sell,chat,people}) {
            pad(b,2,6);
            tabs.addView(b,weight());
        }
        root.addView(tabs);
        gap(root,6);
        zoneBar=column();
        root.addView(zoneBar);
        grid=new android.widget.GridView(a);
        grid.setNumColumns(Math.max(2,a.getResources().getConfiguration().screenWidthDp/185));
        grid.setHorizontalSpacing(dp(10));
        grid.setVerticalSpacing(dp(10));
        grid.setSelector(android.R.color.transparent);
        grid.setAdapter(tiles);
        root.addView(grid,new LinearLayout.LayoutParams(FULL,0,1));
        content=column();
        scroller=scroll(content);
        root.addView(scroller,new LinearLayout.LayoutParams(FULL,0,1));
        footer=column();
        root.addView(footer);
        message=inputBox();
        message.setSingleLine(true);
        message.setTextColor(INK);
        message.setHint("Сообщение");
        message.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(400)});
    }

    View create() {
        select(0);
        root.post(() -> a.team.refresh(room,market));
        return root;
    }

    private void select(int selected) {
        tab=selected;
        previous="";
        int i=0;
        for (Button b:new Button[]{sell,chat,people}) {
            boolean on=i++==tab;
            b.setSelected(on);
            b.setTextColor(on ? BLUE : MUTED);
            b.setBackground(on ? a.shape(TINT,0,16) : null);
        }
        footer.removeAllViews();
        if (tab==1) {
            LinearLayout input=row();
            if (message.getParent() instanceof LinearLayout) ((LinearLayout)message.getParent()).removeView(message);
            input.addView(message,weight());
            input.addView(link("Отправить",this::post));
            footer.addView(input);
        }
        scroller.scrollTo(0,0);
        render();
    }

    boolean back() {
        if (tab!=0) {select(0);return true;}
        if (busy) {toast("Дождитесь ответа сервера");return true;}
        if (cart.length()==0) return false;
        confirm("Сбросить открытый чек?","Записанные продажи сохранятся.","Сбросить",() -> {
            cart=new JSONArray();
            a.onBackPressed();
        });
        return true;
    }

    private void confirm(String title,String detail,String ok,Runnable action) {
        new MerchDialog.Builder(a).setTitle(title).setMessage(detail).setPositiveButton(ok,(d,w) -> action.run())
                .setNegativeButton("Отмена",null).show();
    }

    private String money(long value) {return a.money(value/100d);}

    void render() {
        JSONObject log=a.team.read(room);
        if (log==null) {label.setText("Ошибка журнала");return;}
        JSONObject state=log.optJSONObject("state");
        JSONArray pending=log.optJSONArray("pending");
        String error=a.team.error(room);
        label.setText(state.optString("name"));
        int n=pending.length();
        String hint=(owner ? "Автор" : "Помощник")+"  ·  "+(n==0 ? "Очередь пуста" : "К отправке · "+n);
        indicator.setText(hint);
        indicator.setTextColor(n==0 ? MUTED : ORANGE);
        warning.removeAllViews();
        warning.setVisibility(error==null || a.team.muted(room) ? View.GONE : View.VISIBLE);
        if (error!=null) {
            warning.addView(text(error,13,ORANGE,false),weight());
            Button dismiss=link("×",() -> {a.team.hide(room);warning.setVisibility(View.GONE);});
            dismiss.setContentDescription("Скрыть предупреждение");
            dismiss.setTextSize(21);
            warning.addView(dismiss,size(42,44));
        }
        JSONArray messages=state.optJSONArray("messages");
        int last=messages==null || messages.length()==0 ? 0 : messages.optJSONObject(messages.length()-1).optInt("id");
        if (tab==1) seen=last;
        chat.setText(last>seen ? "Чат •" : "Чат");
        String signature=tab==1 ? "chat"+last : state.toString()+pending.toString()+cart.toString()+tab+error;
        if (previous.equals(signature) && tab!=2) return;
        previous=signature;
        grid.setVisibility(View.GONE);
        zoneBar.removeAllViews();
        scroller.setVisibility(View.VISIBLE);
        content.removeAllViews();
        if (tab==1) {messages(messages);return;}
        footer.removeAllViews();
        if (tab==0) products(state,pending,log.optBoolean("closing"));
        else team(state,pending,log.optBoolean("closing"));
    }

    private void products(JSONObject state,JSONArray pending,boolean closing) {
        if (!owner && a.team.error(room)!=null && a.team.error(room).startsWith("Доступ закрыт")) {
            content.addView(text("Помощник отключён. Откройте «Смена» для повторного входа.",15,ORANGE,false));
            return;
        }
        if (closing || state.optBoolean("ended")) {
            content.addView(text("Завершаем обмен чеками. Откройте «Команда», чтобы проверить соединение.",15,MUTED,false));
            return;
        }
        JSONArray items=state.optJSONArray("items");
        if (items==null || items.length()==0) {
            content.addView(text("Загружаем список товаров…",15,MUTED,false));return;
        }
        modern=state.optInt("version")==2;
        java.util.Set<String> zones=new java.util.LinkedHashSet<>();
        visible.clear();
        backlog=pending;
        for (int i=0;i<items.length();i++) {
            JSONObject item=items.optJSONObject(i);
            String location=item.optString("zone");
            if (!location.isEmpty()) zones.add(location);
            if (zone.isEmpty() || zone.equals(location)) visible.add(item);
        }
        if (!zones.isEmpty()) {
            android.widget.HorizontalScrollView rail=new android.widget.HorizontalScrollView(a);
            rail.setHorizontalScrollBarEnabled(false);
            LinearLayout chips=row();
            chips.addView(chip("Все",zone.isEmpty(),() -> filter("")));
            for (String z:zones) {
                gap(chips,6);
                chips.addView(chip(z,z.equals(zone),() -> filter(z)));
            }
            rail.addView(chips);
            zoneBar.addView(rail);
            gap(zoneBar,7);
        }
        scroller.setVisibility(View.GONE);
        grid.setVisibility(View.VISIBLE);
        tiles.notifyDataSetChanged();
        if (cart.length()>0) {
            try {
                MarketOffers.Quote offer=MarketOffers.quote(cart,state);
                footer.addView(button("Чек · "+money(offer.total)+(offer.saving>0 ? "  −"+money(offer.saving) : ""),
                        true,this::review),size(FULL,FIT));
            } catch (Exception ex) {toast("Проверьте сумму");}
        }
    }

    private void filter(String name) {
        zone=name;
        previous="";
        render();
        grid.setSelection(0);
    }

    private View product(JSONObject item) {
        String key=item.optString("id");
        int left=TeamSales.available(item,backlog);
        JSONObject line=SaleBook.find(cart,key);
        int count=line==null ? 0 : line.optInt("quantity");
        LinearLayout tile=group();
        if (count>0) tile.setBackground(a.shape(TINT,BLUE,18));
        JSONObject p=owner ? SaleBook.find(a.items("products"),key) : null;
        String file=p!=null ? p.optString("photoFile") :
                item.optBoolean("photo") ? TeamPhotos.file(room,item.optInt("photoIndex")) : "";
        View photo=a.photoView(file,158);
        tile.addView(photo,size(FULL,118));
        LinearLayout copy=column();
        pad(copy,10,5);
        TextView title=limit(text(item.optString("name"),16,INK,true),2);
        title.setMinLines(2);
        copy.addView(title);
        copy.addView(text(money(item.optLong("priceKop")),16,BLUE,true));
        copy.addView(text(left<0 ? "Сверх резерва "+(-left) : "Осталось "+left,13,left<=2 ? ORANGE : MUTED,false));
        tile.addView(copy);
        Runnable add=() -> quantity(item,count+1);
        if (left>count) {tap(copy,add);tap(photo,add);}
        if (count>0) {
            LinearLayout controls=row();
            controls.addView(link("−",() -> quantity(item,count-1)),weight());
            controls.addView(text(""+count,16,INK,true));
            Button plus=link("+",add);
            plus.setEnabled(left>count);
            controls.addView(plus,weight());
            tile.addView(controls);
        } else if (left>0) tile.addView(link("+ В чек",add));
        else if (modern) {
            tile.addView(link("Спросили +1",() -> ask(key,"")));
            if (key.equals(undoProduct)) tile.addView(link("Отменить +1",() -> ask(key,undo)));
        }
        return tile;
    }

    private void ask(String product,String target) {
        try {
            JSONObject action=BoothPlan.event(product,target);
            if (a.team.sell(room,market,action)) {
                undoProduct=target.isEmpty() ? product : "";
                undo=target.isEmpty() ? action.optString("request") : "";
                toast(target.isEmpty() ? "Спрос записан" : "Отметка отменена");
                previous="";render();
            } else toast("Не удалось сохранить отметку");
        } catch (Exception ex) {toast("Проверьте товар");}
    }

    private void quantity(JSONObject p,int n) {
        try {
            String id=p.getString("id");
            JSONObject line=SaleBook.find(cart,id);
            if (n==0) {
                for (int i=cart.length()-1;i>=0;i--) if (cart.getJSONObject(i)==line) cart.remove(i);
            } else {
                if (line==null) {
                    line=new JSONObject().put("id",id).put("priceKop",p.getLong("priceKop"));
                    cart.put(line);
                }
                line.put("quantity",n);
            }
            render();
        } catch (Exception ex) {toast("Проверьте позицию");}
    }

    private void review() {
        if (busy) {toast("Дождитесь ответа сервера");return;}
        try {
            JSONObject state=a.team.read(room).getJSONObject("state");
            JSONArray items=state.getJSONArray("items");
            MarketOffers.Quote offer=MarketOffers.quote(cart,state);
            StringBuilder description=new StringBuilder();
            for (int i=0;i<cart.length();i++) {
                JSONObject line=cart.getJSONObject(i);
                JSONObject p=SaleBook.find(items,line.getString("id"));
                description.append(p.getString("name")).append(" × ").append(line.getInt("quantity"))
                        .append(" · ").append(money(line.getLong("priceKop")*line.getInt("quantity")-offer.discounts[i])).append("\n");
            }
            LinearLayout panel=column();
            pad(panel,20,12);
            panel.addView(text(description.toString(),16,INK,false));
            String[] options={CashRegister.CARD,CashRegister.CASH,CashRegister.TRANSFER};
            final String[] method={options[0]};
            Transfer recipient=Transfer.read(state.optJSONObject("transfer"));
            Button[] accept={null};
            LinearLayout methods=row();
            long amount=offer.total;
            if (offer.saving>0) panel.addView(text("Экономия по акции "+money(offer.saving),15,OK,true));
            panel.addView(methods);
            LinearLayout cash=column();
            EditText given=labeledField(cash,"Получено, ₽","",true);
            given.setHint("Без сдачи");
            TextView delta=text("",15,OK,true);
            cash.addView(delta);
            panel.addView(cash);
            Runnable update=() -> {
                if (accept[0]!=null) accept[0].setText(CashRegister.TRANSFER.equals(method[0])
                        ? (recipient==null ? "Подтвердить перевод" : "Показать QR") : "Записать продажу");
                cash.setVisibility(CashRegister.CASH.equals(method[0]) ? View.VISIBLE : View.GONE);
                for (int i=0;i<3;i++) methods.getChildAt(i).setBackground(options[i].equals(method[0]) ? a.shape(TINT,0,12) : null);
                try {
                    long change=CashRegister.change(amount,given.getText().toString());
                    delta.setTextColor(change>=0 ? OK : ORANGE);
                    String amountLabel=(change>=0 ? "Сдача " : "Не хватает ")+money(Math.abs(change));
                    delta.setText(amountLabel);
                } catch (Exception e) {delta.setText("Проверьте сумму");}
            };
            for (String option:options) {
                Button b=link(TransferUi.label(option),() -> {
                    method[0]=option;
                    update.run();
                    if (recipient!=null && CashRegister.TRANSFER.equals(option) && accept[0].isEnabled())
                        accept[0].performClick();
                });
                pad(b,0,5);
                methods.addView(b,weight());
            }
            given.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
                public void onTextChanged(CharSequence s,int start,int before,int count) {}
                public void afterTextChanged(android.text.Editable s) {update.run();}
            });
            update.run();
            MerchDialog dialog=new MerchDialog.Builder(a).setTitle("К оплате "+money(amount)).setView(scroll(panel))
                    .setPositiveButton("Записать продажу",null).setNegativeButton("Назад",null).create();
            JSONObject ticket=TeamSales.ticket(cart,method[0]).put("saving",offer.saving);
            Runnable finish=() -> {
                if (!dialog.isShowing()) return;
                try {
                    ticket.put("payment",method[0]);
                    if (!a.team.sell(room,market,ticket,CashRegister.TRANSFER.equals(method[0]))) {
                        toast("Чек не записан. Проверьте остатки и место на телефоне.");return;
                    }
                    cart=new JSONArray();
                    dialog.dismiss();
                    render();
                    toast("Продажа записана");
                } catch (Exception e) {toast("Проверьте сумму и позиции");}
            };
            dialog.setOnShowListener(d -> {
                accept[0]=dialog.getButton(-1);
                accept[0].setOnClickListener(v -> {
                    if (!dialog.isShowing() || !v.isEnabled()) return;
                    try {
                        if (CashRegister.CASH.equals(method[0]) && CashRegister.change(amount,given.getText().toString())<0) {
                            toast("Недостаточно наличных");return;
                        }
                        if (CashRegister.TRANSFER.equals(method[0])) {
                            if (!a.team.available(room,cart)) {toast("Проверьте остатки");return;}
                            v.setEnabled(false);
                            new TransferUi(a).collect(recipient,amount,finish,() -> v.setEnabled(true));
                        } else finish.run();
                    } catch (Exception e) {v.setEnabled(true);toast("Проверьте сумму и позиции");}
                });
            });
            dialog.show();
        } catch (Exception ex) {toast("Проверьте чек");}
    }

    private void messages(JSONArray list) {
        if (list==null || list.length()==0) {
            content.addView(text("Здесь видны последние 50 сообщений команды. Для отправки нужен интернет.",15,MUTED,false));
            return;
        }
        SimpleDateFormat time=new SimpleDateFormat("HH:mm",Locale.ROOT);
        for (int i=0;i<list.length();i++) {
            JSONObject msg=list.optJSONObject(i);
            LinearLayout bubble=group();
            pad(bubble,14,10);
            bubble.addView(text(msg.optString("name")+" · "+time.format(new Date(msg.optLong("time")*1000)),13,BLUE,true));
            bubble.addView(text(msg.optString("text"),16,INK,false));
            content.addView(bubble);
            gap(content,7);
        }
        scroller.post(() -> scroller.fullScroll(View.FOCUS_DOWN));
    }

    private void post() {
        String body=message.getText().toString().trim();
        if (body.isEmpty()) return;
        try {
            action("chat",new JSONObject().put("text",body).put("request",TeamSales.id()),r -> {
                if (body.equals(message.getText().toString().trim())) message.setText("");
            });
        } catch (Exception ex) {toast("Проверьте текст");}
    }

    private void team(JSONObject state,JSONArray pending,boolean closing) {
        content.addView(button("Обновить сейчас",false,() -> a.team.refresh(room,market)),size(FULL,FIT));
        gap(content,12);
        content.addView(text("Продажи записываются на телефоне. Держите приложение открытым для обмена чеками. Перед выходом проверьте очередь.",14,MUTED,false));
        new Readiness(a).team(content,a.team.read(room),owner);
        if (owner) {
            section(content,"Скетчи","Открыть",() -> new SketchScreen(a,market,() -> {
                a.team.refresh(room,market);render();
            }).show());
            new BoothScreen(a,market,null).demand(content);
        } else {
            JSONArray board=state.optJSONArray("board");
            if (board!=null && board.length()>0) {
                section(content,"Скетчи",null,null);
                LinearLayout list=group();
                for (int i=0;i<board.length();i++) {
                    JSONObject job=board.optJSONObject(i);
                    String status=job.optString("status"),title="№ "+job.optInt("number");
                    entry(list,"edit",BLUE,title,SketchScreen.label(status),"pickup".equals(status) ?
                            () -> confirm("Выдать скетч "+title+"?","Дождитесь подтверждения выдачи от сервера.","Выдать",() -> {
                                try {action("give",new JSONObject().put("id",job.getString("id")),r -> toast("Выдача подтверждена"));}
                                catch (Exception ex) {toast("Обновите очередь");}
                            }) : null);
                }
                content.addView(list);
            }
            gap(content,14);
            content.addView(button("Завершить смену",true,() -> {
                if (!ready()) return;
                confirm("Завершить смену?","Для нового подключения понадобится код автора.","Выйти",() ->
                    action("leave",new JSONObject(),r -> leave()));
            }),size(FULL,FIT));
            if (a.team.error(room)!=null && a.team.error(room).startsWith("Доступ закрыт")) content.addView(link("Ввести новый код",() -> confirm("Повторное подключение",
                    "Если автор отключил вас, запросите новый код этого же маркета. Неотправленные чеки сохранятся до повторного входа.",
                    "Продолжить",() -> {
                        if (a.team.read(room).optJSONArray("pending").length()>0) a.team.guest.clear();
                        else {a.team.clear(room);a.team.leave();}
                        a.showPage("helper");
                    })),size(FULL,FIT));
            return;
        }
        section(content,"Помощники",null,null);
        JSONArray team=state.optJSONArray("helpers");
        LinearLayout people=group();
        for (int i=0;team!=null && i<team.length();i++) {
            JSONObject p=team.optJSONObject(i);
            entry(people,"person",BLUE,p.optString("name"),"Отключить",() ->
                    confirm("Отключить помощника?","Сначала убедитесь, что все его чеки отправлены. После отключения для отправки понадобится новый код этого маркета.","Отключить",() -> {
                        try {action("kick",new JSONObject().put("id",p.optString("id")),ignored -> {});}
                        catch (Exception ex) {toast("Не удалось отключить");}
                    }));
        }
        content.addView(people);
        gap(content,10);
        if (!closing) content.addView(button("Пригласить помощника",true,() ->
                action("invite",new JSONObject(),this::invite)),size(FULL,FIT));
        gap(content,8);
        content.addView(button(closing ? "Повторить завершение" : "Завершить совместную работу",false,() -> {
            if (!ready()) return;
            if (team!=null && team.length()>0) {toast("Попросите помощников отправить чеки и завершить смены");return;}
            confirm("Вернуться к обычной кассе?","Новые подключения прекратятся. После получения всех чеков можно будет сверить остатки, оформить возвраты и закрыть маркет.","Завершить",this::finish);
        }),size(FULL,FIT));
        try {
            JSONObject m=SaleBook.find(a.items("markets"),market);
            new CashScreen(a,m,MarketReport.read(m,a.items("receipts"),0,null)).render(content,null,true);
        } catch (Exception problem) {content.addView(text("Проверьте чеки",14,ORANGE,false));}
    }

    private void finish() {
        try {
            JSONObject log=a.team.read(room);
            if (!ready() || !a.team.write(room,log.put("closing",true))) return;
            render();
            action("end",new JSONObject(),r -> toast("Получаем последние чеки"));
        } catch (Exception ex) {toast("Проверьте соединение");}
    }

    private boolean ready() {
        if (busy) return false;
        if (cart.length()!=0) {toast("Сначала завершите открытый чек");return false;}
        if (a.team.read(room).optJSONArray("pending").length()>0) {
            toast("Дождитесь отправки всех чеков");return false;
        }
        return true;
    }

    private void leave() {
        a.team.clear(room);
        a.team.leave();
        a.showPage("more");
    }

    private void invite(JSONObject info) {
        String value=info.optString("code");
        if (value.length()!=12) return;
        LinearLayout body=column();
        pad(body,20,14);
        body.addView(text("На телефоне помощника откройте «Ещё» → «Я помощник». Один код на одного человека, действует 5 минут.",16,INK,false));
        TextView pin=text(value.substring(0,4)+" "+value.substring(4,8)+" "+value.substring(8),23,BLUE,true);
        pin.setGravity(Gravity.CENTER);
        pad(pin,0,14);
        body.addView(pin);
        MerchDialog dialog=new MerchDialog.Builder(a).setTitle("Код маркета").setView(body)
                .setPositiveButton("Готово",null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    boolean sharedPickup(String key,Runnable confirmed) {
        if (!owner || !modern) return false;
        try {
            action("give",new JSONObject().put("id",key),r -> confirmed.run());
        } catch (Exception ex) { toast("Обновите очередь"); }
        return true;
    }

    private void action(String endpoint,JSONObject body,Consumer<JSONObject> done) {
        if (busy) return;
        busy=true;
        new Thread(() -> {
            try {
                JSONObject response=HubApi.call(a.team.token(!owner),"POST","/teams/"+room+"/"+endpoint,body);
                a.runOnUiThread(() -> {
                    busy=false;
                    if (a.shared!=this || a.isDestroyed()) return;
                    done.accept(response);
                    if (a.shared==this) a.team.refresh(room,market);
                });
            } catch (Exception problem) {
                a.runOnUiThread(() -> {
                    busy=false;
                    if (a.shared!=this || a.isDestroyed()) return;
                    if ("end".equals(endpoint) && problem instanceof HubApi.Error && ((HubApi.Error)problem).status==409) {
                        JSONObject log=a.team.read(room);
                        log.remove("closing");
                        a.team.write(room,log);
                        toast("Ещё есть подключённые помощники");
                    } else toast(problem instanceof HubApi.Error ? TeamSync.describe(problem) : "Не удалось связаться с сервером");
                    a.team.refresh(room,market);
                });
            }
        },"market-"+endpoint).start();
    }
}
