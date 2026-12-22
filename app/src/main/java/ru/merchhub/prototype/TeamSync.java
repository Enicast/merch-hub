package ru.merchhub.prototype;

import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** All journal writes and acknowledgments run on the main thread. Network work never holds the journal. */
final class TeamSync {
    private final MainActivity a;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Set<String> sending=new HashSet<>();
    private final Map<String,String> errors=new HashMap<>();
    private final android.content.SharedPreferences dismissed;
    private boolean running;
    final CloudSession guest;
    static final String OFFLINE="Нет связи · продажи сохраняются на телефоне";

    TeamSync(MainActivity a) {
        this.a=a;
        guest=new CloudSession(a,true);
        dismissed=a.getSharedPreferences("dismissed-alerts",0);
    }

    String helper() {return a.getSharedPreferences("team",0).getString("room","");}
    String helperName() {return a.getSharedPreferences("team",0).getString("name","Помощник");}
    boolean setHelper(String room,String name) {
        return a.getSharedPreferences("team",0).edit().putString("room",room).putString("name",name).commit();
    }
    void leave() {guest.clear();setHelper("",null);}
    String error(String room) {return errors.get(room);}
    void hide(String room) {dismissed.edit().putString(room,error(room)).apply();}
    boolean muted(String room) {
        String problem=error(room);
        return problem!=null && problem.equals(dismissed.getString(room,null));
    }
    private void resetAlert(String room) {
        if (dismissed.contains(room)) dismissed.edit().remove(room).apply();
    }
    String token(boolean helper) throws Exception {return (helper ? guest : new CloudSession(a)).read();}

    private AtomicFile file(String room) {
        if (!room.matches("[a-f0-9]{32}")) throw new IllegalArgumentException();
        return new AtomicFile(new File(a.profileDir(a.getNoBackupFilesDir()),"team-"+room+".json"));
    }

    JSONObject read(String room) {
        try {
            JSONObject log=new JSONObject(new String(file(room).readFully(),StandardCharsets.UTF_8));
            log.getJSONArray("pending");
            JSONObject state=log.getJSONObject("state");
            JSONArray markets=a.items("markets");
            for (int i=0;i<markets.length();i++) {
                JSONObject market=markets.optJSONObject(i);
                if (market!=null && room.equals(market.optString("teamId"))) {
                    TeamStock.overlay(market,state);
                    break;
                }
            }
            return log;
        } catch (Exception ex) {return null;}
    }

    boolean write(String room,JSONObject log) {
        AtomicFile file=file(room);
        FileOutputStream out=null;
        try {
            byte[] data=log.toString().getBytes(StandardCharsets.UTF_8);
            out=file.startWrite();
            out.write(data);
            out.getFD().sync();
            file.finishWrite(out);
            return true;
        } catch (Exception ex) {
            if (out!=null) file.failWrite(out);
            return false;
        }
    }

    void clear(String room) {file(room).delete();TeamPhotos.clear(a,room);errors.remove(room);resetAlert(room);}

    void init(String room,JSONObject state) throws Exception {
        if (read(room)!=null) {errors.remove(room); resetAlert(room);return;}
        if (file(room).getBaseFile().exists() ||
                !write(room,new JSONObject().put("state",state).put("pending",new JSONArray()))) throw new IOException();
    }

    boolean sell(String room,String market,JSONObject ticket) {
        return sell(room,market,ticket,false);
    }

    boolean park(String room,String id,JSONArray cart,int method,CashRegister.Tender paid) {
        try {
            JSONObject log=read(room);
            if (log==null) return false;
            TeamSales.park(log,id,cart,method);
            paid.save(SaleBook.find(MarketDrafts.list(log),id));
            return write(room,log);
        } catch (Exception ex) {return false;}
    }

    boolean discard(String room,String id) {
        JSONObject log=read(room);
        if (log==null) return false;
        MarketDrafts.remove(log,id);
        return write(room,log);
    }

    boolean available(String room,JSONArray cart) {
        try {
            JSONObject log=read(room);
            JSONObject state=log.getJSONObject("state");
            if (log.optBoolean("closing") || state.optBoolean("ended") || cart.length()==0 || cart.length()>200) return false;
            JSONArray items=state.getJSONArray("items");
            for (int i=0;i<cart.length();i++) {
                JSONObject line=cart.getJSONObject(i);
                JSONObject item=SaleBook.find(items,line.getString("id"));
                if (item==null || item.getLong("priceKop")!=line.getLong("priceKop") ||
                        TeamSales.available(item,log.getJSONArray("pending"))<line.getInt("quantity")) return false;
            }
            return true;
        } catch (Exception ex) {return false;}
    }

    // Stock was checked immediately before showing the payment instructions. A sale on
    // another device in the meantime must not erase a transfer already received here.
    boolean sell(String room,String market,JSONObject ticket,boolean confirmedTransfer) {
        try {
            JSONObject log=read(room);
            if (log==null || (market==null && errors.getOrDefault(room,"").startsWith("Доступ закрыт"))) return false;
            if (!TeamSales.enqueue(log,ticket,confirmedTransfer)) return false;
            if (!write(room,log)) return false;
            // A crash between journal and owner ledger is repaired by replay on next sync.
            try {
                if (market!=null) a.mergeSales(market,room,new JSONArray(),new JSONArray().put(ticket));
                refresh(room,market);
            } catch (RuntimeException e) {failure(room,"Чек записан. Ожидается сверка.");}
            return true;
        } catch (Exception ex) {return false;}
    }

    void start() {running=true;timer.removeCallbacks(tick);timer.post(tick);}
    void pause() {running=false;timer.removeCallbacks(tick);}
    private final Runnable tick=new Runnable() {
        public void run() {
            if (!running) return;
            String room=helper();
            if (!room.isEmpty() && guest.present()) refresh(room,null);
            JSONArray markets=a.items("markets");
            for (int i=0;i<markets.length();i++) {
                JSONObject market=markets.optJSONObject(i);
                if (market!=null && market.has("teamId") && MarketStock.live(market))
                    refresh(market.optString("teamId"),market.optString("id"));
            }
            timer.postDelayed(this,4500);
        }
    };

    void refresh(String room,String market) {
        if (!running || sending.contains(room)) return;
        JSONObject log=read(room);
        if (log==null) {failure(room,"Не удалось открыть журнал. Данные не изменены.");return;}
        boolean helper=market==null;
        JSONArray queue=log.optJSONArray("pending");
        JSONObject m=helper ? null : SaleBook.find(a.items("markets"),market);
        if (!helper && (m==null || !room.equals(m.optString("teamId")))) return;
        long cursor=helper ? 0 : m.optLong("teamSeq");
        JSONArray board,files=new JSONArray();
        JSONObject addition,recipient;
        try {
            board=helper ? null : SketchBook.publicQueue(m);
            JSONObject state=log.getJSONObject("state");
            addition=!helper && TeamStock.waiting(state) ? TeamStock.upload(state,a.items("products"),files) : null;
            recipient=null;
            if (!helper && state.optInt("version")==2 && !log.optBoolean("closing")) {
                Transfer setting=new TransferUi(a).active();
                if (!Transfer.same(setting,Transfer.read(state.optJSONObject("transfer")))) {
                    recipient=new JSONObject();
                    if (setting!=null) recipient.put("transfer",setting.data());
                }
            }
        }
        catch (Exception ex) {failure(room,"Проверьте товары и очередь скетчей");return;}
        final JSONObject changeRecipient=recipient;
        String url="/teams/"+room+"/";
        sending.add(room);
        new Thread(() -> {
            JSONArray sent=new JSONArray();
            try {
                String token=token(helper);
                if (changeRecipient!=null)
                    HubApi.call(token,"POST",url+"recipient",changeRecipient);
                if (addition!=null)
                    HubApi.call(token,"POST",url+"restock",TeamPhotos.upload(a,addition,files));
                for (int i=0;i<Math.min(30,queue.length());i++) {
                    JSONObject ticket=queue.getJSONObject(i);
                    HubApi.call(token,"POST",url+(ticket.has("kind") ? "demand" : "sale"),ticket);
                    sent.put(ticket);
                }
                JSONObject last=log.getJSONObject("state");
                if (!helper && last.optInt("version")==2 && !log.optBoolean("closing")
                        && !board.toString().equals(last.optString("board","[]")))
                    HubApi.call(token,"POST",url+"board",new JSONObject().put("board",board));
                JSONObject state=HubApi.call(token,"GET",url+"state/"+cursor,null);
                if (state.optInt("version")==2 && helper) {
                    JSONArray items=state.getJSONArray("items");
                    for (int i=0;i<items.length();i++) items.getJSONObject(i).put("photoIndex",i);
                    int expected=TeamPhotos.expected(items);
                    int count=last.optInt("images");
                    try {
                        if (count!=expected || last.optInt("version")!=2) {
                            count=TeamPhotos.cache(a,room,items,null);
                            if (count<expected) count=TeamPhotos.cache(a,room,items,
                                    HubApi.call(token,"GET",url+"photos",null).getJSONObject("photos"));
                        }
                        HubApi.call(token,"POST",url+"ready",new JSONObject().put("seen",items.length())
                                .put("images",count).put("deals",MarketOffers.list(state).length())
                                .put("pending",queue.length()-sent.length()));
                    } catch (Exception ignored) { /* Receipt acknowledgements take priority over previews. */ }
                    state.put("images",count);
                }
                a.runOnUiThread(() -> apply(room,market,state,sent));
            } catch (Exception ex) {
                String reason=describe(ex);
                a.runOnUiThread(() -> failure(room,reason));
            }
        },"market-exchange").start();
    }

    static String describe(Exception ex) {
        if (ex instanceof HubApi.Error) {
            switch (((HubApi.Error)ex).status) {
                case 401: case 403: case 404: case 410: return "Доступ закрыт. Проверьте вход или запросите новый код.";
                case 409: return "Проверьте состав команды и чеки";
                case 426: return "Обновите приложение для входа в этот маркет";
                case 429: return "Слишком много запросов. Повторим позже.";
                case 400: case 413: return "Проверьте товары и данные чека";
                case 507: return "Сервер заполнен. Обратитесь в поддержку.";
                default: return OFFLINE;
            }
        }
        return ex instanceof IOException ? OFFLINE : "Проверьте доступ и данные";
    }

    private void failure(String room,String message) {
        sending.remove(room);
        if (a.isDestroyed() || a.isFinishing()) return;
        errors.put(room,message);
        if (a.shared!=null && a.shared.room.equals(room)) a.shared.render();
    }

    private void apply(String room,String market,JSONObject state,JSONArray sent) {
        sending.remove(room);
        if (a.isFinishing() || a.isDestroyed()) return;
        if (market==null && !room.equals(helper())) return;
        JSONObject log=read(room);
        if (log==null) return;
        try {
            JSONArray pending=TeamSales.remaining(log.getJSONArray("pending"),sent);
            boolean more=false;
            if (market!=null) {
                JSONArray remote=state.getJSONArray("sales");
                if ((remote.length()>0 || pending.length()>0) && !a.mergeSales(market,room,remote,pending))
                    throw new IllegalStateException();
                state.remove("sales");
                more=SaleBook.find(a.items("markets"),market).optLong("teamSeq")<state.getLong("last");
            }
            if (market!=null && SketchBook.hasDeliveries(SaleBook.find(a.items("markets"),market),state.optJSONArray("board"))
                    && !a.editMarket(market,(data,x) -> SketchBook.receive(x,state.getJSONArray("board"))))
                throw new IllegalStateException();
            log.put("pending",pending).put("state",state).put("updatedAt",System.currentTimeMillis());
            if (!write(room,log)) throw new IllegalStateException();
            errors.remove(room);
            resetAlert(room);
            if (market!=null && state.optBoolean("ended") && !more && pending.length()==0) {
                if (a.editMarket(market,(data,m) -> {
                    MarketStock.ensure(room.equals(m.optString("teamId")),"Проверьте маркет");
                    JSONArray lines=MarketStock.goods(m);
                    for (int i=0;i<lines.length();i++) lines.getJSONObject(i).remove("restock");
                    m.remove("teamId");
                    m.remove("teamSeq");
                })) {
                    clear(room);
                    if (a.shared!=null && a.shared.room.equals(room)) a.market.go("sell");
                    return;
                }
            }
            if (a.shared!=null && a.shared.room.equals(room)) a.shared.render();
            if (more || pending.length()>0) timer.post(() -> refresh(room,market));
        } catch (Exception ex) {failure(room,"Сверьте чеки. Журнал на телефоне сохранён.");}
    }
}
