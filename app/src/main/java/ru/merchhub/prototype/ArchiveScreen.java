package ru.merchhub.prototype;

import android.app.AlertDialog;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

final class ArchiveScreen extends StoreUi {
    ArchiveScreen(MainActivity a) {super(a);}

    private String label(String kind,JSONObject item) {
        switch (kind) {
            case "supplies": return "Поставка № "+item.optInt("number");
            case "payments": return "Платёж · "+a.money(item.optDouble("amount",0))+" · "+a.day(item.optString("date"));
            case "receipts": return "Чек · "+a.money(item.optLong("totalKop")/100d)+" · "+a.day(item.optString("date"));
            case "movements": return item.optString("name")+" · "+item.optInt("quantity")+" шт.";
            default: return item.optString("name");
        }
    }

    Button remove(String kind,JSONObject item,Runnable done) {return remove(kind,"",item,done);}

    Button remove(String kind,String parent,JSONObject item,Runnable done) {
        Button b=link("Удалить",() -> ask(kind,parent,item,done));
        b.setTextColor(ORANGE);
        b.setContentDescription("Удалить "+Archive.noun(kind)+" · "+label(kind,item));
        return b;
    }

    void ask(String kind,String parent,JSONObject item,Runnable done) {
        boolean archived=Archive.hidden(item);
        String id=item.optString("id");
        String note=archived ? "Запись снова появится в списке." :
                "Запись можно будет восстановить через «Ещё» → «Архив». Остатки и действующие резервы сохранятся.";
        new AlertDialog.Builder(a).setTitle(label(kind,item)).setMessage(note)
                .setNegativeButton("Отмена",null)
                .setPositiveButton(archived ? "Восстановить" : "В архив",(d,w) -> {
                    if (a.editStore(data -> Archive.change(data,kind,parent,id,false,!archived))) {
                        toast(archived ? "Восстановлено" : "Перемещено в архив");
                        done.run();
                    }
                })
                .setNeutralButton("Удалить навсегда",(d,w) ->
                        new AlertDialog.Builder(a).setTitle("Удалить "+Archive.noun(kind)+" навсегда?")
                                .setMessage(label(kind,item)+"\n\n"+Archive.warning(kind,item))
                                .setNegativeButton("Отмена",null)
                                .setPositiveButton("Удалить",(confirm,which) -> {
                                    if (a.editStore(data -> Archive.change(data,kind,parent,id,true,false))) {
                                        toast("Удалено");
                                        done.run();
                                    }
                                }).show()).show();
    }

    private void rows(LinearLayout list,String kind,JSONObject parent,JSONArray records) {
        if (records==null) return;
        for (int i=records.length()-1;i>=0;i--) {
            JSONObject item=records.optJSONObject(i);
            if (!Archive.hidden(item)) continue;
            String owner=parent==null ? "" : parent.optString("id");
            String title=label(kind,item);
            if (parent!=null) title=parent.optString("name")+" · "+title;
            if ("supplies".equals(kind)) {
                JSONObject sh=SaleBook.find(a.items("shelves"),item.optString("shelfId"));
                if (sh!=null) title=sh.optString("name")+" · "+title;
            }
            entry(list,"box",MUTED,title,"Восстановить или удалить",
                    () -> ask(kind,owner,item,() -> a.showPage("archive")));
        }
    }

    View create() {
        LinearLayout page=page();
        page.addView(heading("Архив",() -> a.showPage("more"),null));
        gap(page,12);
        page.addView(text("Архив скрывает записи из рабочих списков. Резервы и история операций сохраняются.",15,MUTED,false));
        String[] labels={"Товары","Маркеты","Полки","Поставки","Типографии","Коллекты","Тиражи",
                "Платежи","Операции на полках","Чеки"};
        boolean empty=true;
        for (int i=0;i<Archive.KINDS.length;i++) {
            String kind=Archive.KINDS[i];
            LinearLayout panel=group();
            if ("payments".equals(kind) || "movements".equals(kind)) {
                JSONArray shelves=a.items("shelves");
                for (int j=0;j<shelves.length();j++) {
                    JSONObject sh=shelves.optJSONObject(j);
                    if (sh!=null) rows(panel,kind,sh,sh.optJSONArray(kind));
                }
            } else rows(panel,kind,null,a.items(kind));
            if (panel.getChildCount()==0) continue;
            empty=false;
            section(page,labels[i],null,null);
            page.addView(panel);
        }
        if (empty) {gap(page,24);page.addView(text("Архив пока пуст",18,INK,true));}
        return scroll(page);
    }
}
