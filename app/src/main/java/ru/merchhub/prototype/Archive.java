package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import static ru.merchhub.prototype.MarketStock.ensure;

/** Archive changes visibility only. Removing a document never repeats its stock movement. */
final class Archive {
    static final String[] KINDS={"products","markets","shelves","supplies","suppliers","orders",
            "production","payments","movements","receipts"};

    private Archive() {}

    static boolean hidden(JSONObject item) { return item!=null && item.optBoolean("archived"); }

    static JSONArray visible(JSONArray all) {
        JSONArray result=new JSONArray();
        for (int i=0;all!=null && i<all.length();i++) {
            JSONObject item=all.optJSONObject(i);
            if (item!=null && !hidden(item)) result.put(item);
        }
        return result;
    }

    static String noun(String kind) {
        switch (kind) {
            case "products": return "товар";
            case "markets": return "маркет";
            case "shelves": return "полку";
            case "supplies": return "поставку";
            case "suppliers": return "типографию";
            case "orders": return "коллект";
            case "production": return "запись о тираже";
            case "payments": return "платёж";
            case "movements": return "операцию";
            case "receipts": return "чек";
            default: throw new IllegalArgumentException("Тип записи не найден");
        }
    }

    static String warning(String kind,JSONObject item) {
        switch (kind) {
            case "products": return "Карточка и складской остаток ("+item.optInt("stock")+
                    " шт.) будут удалены. Проведённые продажи и поставки останутся в истории.";
            case "markets": return "Список, пометки и отчёт исчезнут. Резерв освободится. Чеки останутся в истории, проданные товары на склад не вернутся.";
            case "shelves":
                long n=ShelfStock.count(item.optJSONArray("balances")==null ? new JSONArray() : item.optJSONArray("balances"),false);
                return "История полки, платежи и поставки будут удалены. Резервы освободятся."+
                        (n>0 ? " На склад вернётся "+n+" шт. Подтвердите только после возврата товара." : "");
            case "supplies": return ShelfStock.is(item,ShelfStock.RESERVED) ?
                    "Резерв освободится, список и отметки упаковки исчезнут." :
                    "Состав и таблица поставки исчезнут. Остатки не изменятся.";
            case "payments": return "Платёж исчезнет из истории и суммы к оплате.";
            case "receipts": return "Чек исчезнет из истории и выручки за день. Товары не вернутся на склад.";
            case "movements": case "production": return "Исчезнет запись в истории. Остатки и себестоимость не изменятся.";
            default: return "Действие нельзя отменить.";
        }
    }

    private static JSONArray records(JSONObject data,String kind,String parent) throws JSONException {
        if ("payments".equals(kind) || "movements".equals(kind))
            return ShelfStock.require(data,parent).getJSONArray(kind);
        return data.getJSONArray(kind);
    }

    static void change(JSONObject data,String kind,String parent,String id,boolean remove,boolean hidden) throws JSONException {
        noun(kind);
        JSONArray list=records(data,kind,parent);
        JSONObject item=SaleBook.find(list,id);
        ensure(item!=null,"Запись уже удалена");
        if (!remove) {
            if (hidden) item.put("archived",true); else item.remove("archived");
        } else {
            if ("products".equals(kind)) removeProduct(data,id);
            if ("shelves".equals(kind)) removeShelf(data,item);
            if ("markets".equals(kind)) {
                JSONArray receipts=ShelfStock.array(data,"receipts");
                for (int i=0;i<receipts.length();i++) {
                    JSONObject check=receipts.getJSONObject(i);
                    if (id.equals(check.optString("marketId"))) check.put("marketId","").put("venue",item.optString("name"));
                }
            }
            if ("receipts".equals(kind)) ensure(item.optString("marketId").isEmpty(),
                    "Чек входит в отчёт маркета. Откройте маркет для исправления или возврата.");
            if ("supplies".equals(kind)) data.put("supplyNumber",Math.max(data.optInt("supplyNumber"),list.length()));
            for (int i=0;i<list.length();i++) if (list.optJSONObject(i)==item) {list.remove(i);break;}
        }
        if ("payments".equals(kind)) {
            JSONObject shelf=ShelfStock.require(data,parent);
            shelf.put("paymentDue",ShelfStock.firstDue(shelf));
        }
    }

    private static void removeProduct(JSONObject data,String id) throws JSONException {
        JSONArray shelves=ShelfStock.array(data,"shelves");
        ensure(MarketStock.allReserved(data,id,null,null)==0,"Сначала освободите товар в резервах маркетов и поставок.");
        for (int i=0;i<shelves.length();i++) {
            JSONObject sh=shelves.getJSONObject(i);
            ensure(ShelfStock.onShelf(sh,id)==0,"Сначала оформите продажу или возврат с полки «"+sh.optString("name")+"».");
        }
        JSONArray events=ShelfStock.array(data,"markets");
        for (int i=0;i<events.length();i++) {
            JSONObject m=events.getJSONObject(i);
            ensure(!MarketStock.live(m) || SaleBook.find(MarketStock.goods(m),id)==null,
                    "Завершите маркет «"+m.optString("name")+"». Товар ещё может понадобиться для возврата.");
        }
        for (int i=0;i<events.length();i++) {
            JSONObject m=events.getJSONObject(i);
            if (MarketStock.DRAFT.equals(MarketStock.phase(m))) removeLine(MarketStock.goods(m),id);
        }
        JSONArray supplies=ShelfStock.array(data,"supplies");
        for (int i=0;i<supplies.length();i++) {
            JSONObject s=supplies.getJSONObject(i);
            if (ShelfStock.is(s,ShelfStock.DRAFT) && removeLine(ShelfStock.lines(s),id)) {
                s.put("totalKop",ShelfStock.sum(ShelfStock.lines(s)));
                if (ShelfStock.lines(s).length()==0) s.put("state",ShelfStock.CANCELLED);
            }
        }
        for (int i=0;i<shelves.length();i++) {
            JSONObject sh=shelves.getJSONObject(i);
            JSONArray usual=ShelfStock.array(sh,"usual");
            for (int j=usual.length()-1;j>=0;j--) if (id.equals(usual.optString(j))) usual.remove(j);
            if (sh.optJSONObject("prices")!=null) sh.getJSONObject("prices").remove(id);
            removeLine(ShelfStock.array(sh,"balances"),id);
        }
    }

    private static boolean removeLine(JSONArray lines,String id) {
        for (int i=0;i<lines.length();i++) if (id.equals(lines.optJSONObject(i).optString("id"))) {
            lines.remove(i);
            return true;
        }
        return false;
    }

    private static void removeShelf(JSONObject data,JSONObject sh) throws JSONException {
        JSONArray balances=ShelfStock.array(sh,"balances"), supplies=ShelfStock.array(data,"supplies");
        for (int i=0;i<balances.length();i++) {
            JSONObject line=balances.getJSONObject(i);
            int n=line.getInt("quantity");
            if (n==0) continue;
            JSONObject p=SaleBook.find(data.getJSONArray("products"),line.getString("id"));
            ensure(p!=null && n>0,"Не удалось вернуть остаток на склад");
            SaleBook.stock(p,Math.addExact(p.getInt("stock"),n));
        }
        data.put("supplyNumber",Math.max(data.optInt("supplyNumber"),supplies.length()));
        for (int i=supplies.length()-1;i>=0;i--)
            if (sh.getString("id").equals(supplies.getJSONObject(i).getString("shelfId"))) supplies.remove(i);
    }
}
