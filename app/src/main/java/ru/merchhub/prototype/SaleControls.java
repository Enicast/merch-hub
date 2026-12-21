package ru.merchhub.prototype;

import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Receipt controls. Numeric edits are committed only when the editor accepts the value. */
final class SaleControls extends StoreUi {
    final boolean compact;
    private final int well=ThemeSpec.mix(CARD,INK,5);

    SaleControls(MainActivity a) {
        super(a);
        android.content.res.Configuration config=a.getResources().getConfiguration();
        compact=config.screenWidthDp<360 || config.fontScale>1.15f;
    }

    private String money(long value) {return a.money(value/100d);}

    private String decimal(long value) {
        return java.math.BigDecimal.valueOf(value,2).stripTrailingZeros().toPlainString();
    }

    LinearLayout action(String icon,String label,int color,Runnable click) {
        LinearLayout row=row();
        row.setMinimumHeight(dp(44));
        row.setGravity(Gravity.CENTER);
        row.setContentDescription(label);
        row.addView(glyph(icon,color),size(19,19));
        gap(row,6);
        row.addView(limit(text(label,14,color,true),1));
        tap(row,click);
        return row;
    }

    LinearLayout iconButton(String icon,String label,Runnable click) {
        LinearLayout item=column();
        item.setGravity(Gravity.CENTER);
        item.addView(glyph(icon,MUTED),size(20,20));
        item.setContentDescription(label);
        tap(item,click);
        return item;
    }

    void methods(LinearLayout bar,boolean qr,int selected,java.util.function.IntConsumer onSelect) {
        String[] icons={"","cash","transfer","qr"};
        int[] options=CashRegister.choices(qr);
        bar.removeAllViews();
        for (int i=0;i<options.length;i++) {
            int index=options[i];
            boolean chosen=index==selected;
            String label=TransferUi.label(CashRegister.METHODS[index]);
            int color=chosen ? BLUE : MUTED;
            LinearLayout tile=column();
            tile.setGravity(Gravity.CENTER);
            tile.setMinimumHeight(dp(70));
            pad(tile,2,9);
            tile.setSelected(chosen);
            tile.setContentDescription(label);
            tile.setBackground(a.shape(chosen ? TINT : CARD,chosen ? BLUE : 0,17));
            tile.addView(glyph(icons[index],color),size(24,24));
            gap(tile,5);
            TextView caption=text(label,compact ? 12 : 14,color,true);
            caption.setGravity(Gravity.CENTER);
            tile.addView(caption,size(FULL,FIT));
            tap(tile,() -> onSelect.accept(index));
            if (i>0) gap(bar,8);
            bar.addView(tile,weight());
        }
    }

    void drafts(JSONArray carts,JSONArray goods,String hint,java.util.function.Predicate<JSONObject> open,
                java.util.function.Predicate<String> remove) {
        LinearLayout rows=column();
        pad(rows,18,8);
        MerchDialog dialog=new MerchDialog.Builder(a).setTitle("Отложенные чеки")
                .setView(scroll(rows)).setNegativeButton("Готово",null).create();
        rows.addView(text(hint,14,MUTED,false));
        for (int i=0;i<carts.length();i++) {
            JSONObject draft=carts.optJSONObject(i);
            JSONArray cart=draft.optJSONArray("cart");
            StringBuilder title=new StringBuilder();
            for (int j=0;j<cart.length();j++) {
                JSONObject line=cart.optJSONObject(j);
                JSONObject item=SaleBook.find(goods,line.optString("id"));
                if (j>0) title.append(", ");
                title.append(item==null ? "Товар" : item.optString("name")).append(" × ").append(line.optInt("quantity"));
            }
            gap(rows,10);
            LinearLayout card=group();
            entry(card,"receipt",BLUE,a.money(draft.optLong("totalKop")/100d),title.toString(),() -> {
                if (open.test(draft)) dialog.dismiss();
            });
            card.addView(link("Удалить",() -> new MerchDialog.Builder(a).setTitle("Удалить отложенный чек?")
                    .setMessage(title).setNegativeButton("Нет",null).setPositiveButton("Удалить",(d,w) -> {
                        if (remove.test(draft.optString("id"))) dialog.dismiss();
                    }).show()),size(FULL,FIT));
            rows.addView(card);
        }
        dialog.show();
    }

    interface Edit { void apply(String value) throws JSONException; }

    void edit(String title,String label,String initial,int inputType,String shortcut,String shortcutValue,Edit save) {
        LinearLayout form=column();
        pad(form,16,8);
        EditText input=labeledField(form,label,initial,false);
        input.setInputType(inputType);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setSelectAllOnFocus(true);
        if (shortcut!=null) {
            gap(form,6);
            form.addView(link(shortcut,() -> {
                input.setText(shortcutValue);
                input.setSelection(input.length());
            }));
        }
        MerchDialog dialog=new MerchDialog.Builder(a).setTitle(title).setView(form)
                .setPositiveButton("Готово",null).create();
        Button done=dialog.getButton(-1);
        done.setOnClickListener(v -> {
            if (!dialog.isShowing()) return;
            try {
                save.apply(input.getText().toString().trim());
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {input.setError(ex.getMessage());}
            catch (JSONException ex) {input.setError("Проверьте значение");}
        });
        input.setOnEditorActionListener((v,action,event) -> action==EditorInfo.IME_ACTION_DONE && done.performClick());
        dialog.setOnShowListener(d -> {
            input.requestFocus();
            input.selectAll();
            input.post(() -> {
                if (dialog.isShowing()) a.getSystemService(InputMethodManager.class).showSoftInput(input,0);
            });
        });
        dialog.show();
    }

    /** Keep the stepper attached during a held press, even when a bundle changes other rows. */
    final class Item {
        final LinearLayout card=group();
        final JSONObject line;
        private final String name;
        private int available;
        private final TextView price=text("",compact ? 14 : 15,BLUE,true);
        private final TextView stock=text("",13,MUTED,false);
        private final TextView total=text("",compact ? 16 : 18,INK,true);
        private final TextView saving=text("",13,OK,true);
        private final Button minus=link("−",null), plus=link("+",null);
        private final TextView quantity=text("",17,INK,true);
        private final LinearLayout priceButton=row();
        private final Runnable changed;
        private final long catalogPrice;

        Item(JSONObject p,JSONObject line,String file,boolean editablePrice,Runnable changed,Runnable remove) {
            this.line=line;
            this.changed=changed;
            this.name=p.optString("name");
            this.catalogPrice=editablePrice ? SaleBook.unitPrice(p) : p.optLong("priceKop");
            pad(card,compact ? 10 : 12,12);
            LinearLayout header=row(), label=column(), amount=column();
            int photo=compact ? 48 : 56;
            header.addView(a.photoView(file,photo),size(photo,photo));
            gap(header,10);
            label.addView(limit(text(name,16,INK,true),2));
            gap(label,4);
            label.addView(stock);
            header.addView(label,weight());
            gap(header,6);
            amount.setGravity(Gravity.END);
            total.setMaxWidth(dp(compact ? 100 : 138));
            total.setGravity(Gravity.END);
            amount.addView(total);
            amount.addView(saving);
            header.addView(amount);
            card.addView(header);
            gap(card,10);
            LinearLayout controls=row();
            priceButton.setMinimumHeight(dp(46));
            priceButton.setGravity(Gravity.CENTER);
            priceButton.setBackground(a.shape(well,0,14));
            pad(priceButton,4,4);
            price.setGravity(Gravity.CENTER);
            priceButton.addView(price,weight());
            if (editablePrice) {
                priceButton.addView(glyph("edit",BLUE),size(16,16));
                if (!compact) gap(priceButton,6);
                tap(priceButton,this::editPrice);
            } else {
                price.setTextColor(INK);
                priceButton.setBackground(null);
            }
            controls.addView(priceButton,weight());
            gap(controls,compact ? 6 : 12);
            LinearLayout steps=row();
            steps.setBackground(a.shape(well,0,14));
            for (Button b:new Button[]{minus,plus}) {
                b.setTextSize(23);
                pad(b,0,0);
                b.setGravity(Gravity.CENTER);
            }
            minus.setContentDescription("Уменьшить количество · "+name);
            plus.setContentDescription("Увеличить количество · "+name);
            RepeatPress.bind(minus,() -> step(-1));
            RepeatPress.bind(plus,() -> step(1));
            quantity.setGravity(Gravity.CENTER);
            quantity.setMinimumHeight(dp(46));
            quantity.setMaxWidth(dp(76));
            tap(quantity,this::editQuantity);
            steps.addView(minus,size(44,46));
            steps.addView(quantity,size(compact ? 38 : 50,FIT));
            steps.addView(plus,size(44,46));
            controls.addView(steps);
            gap(controls,compact ? 2 : 6);
            controls.addView(iconButton("trash","Убрать из чека · "+name,remove),size(44,46));
            card.addView(controls);
        }

        private void step(int delta) {
            int n=line.optInt("quantity")+delta;
            if (n<1 || (delta>0 && n>available)) return;
            try {line.put("quantity",n);changed.run();}
            catch (JSONException ex) {toast("Проверьте количество");}
        }

        private void editQuantity() {
            if (available==0) {toast("Нет остатка. Уберите товар из чека");return;}
            edit("Количество",name+" · до "+available+" шт.",line.optString("quantity"),
                    InputType.TYPE_CLASS_NUMBER,"Весь остаток · "+available+" шт.",""+available,value -> {
                        int n;
                        try {n=Integer.parseInt(value);}
                        catch (NumberFormatException ex) {throw new IllegalArgumentException("Укажите целое число");}
                        MarketStock.ensure(n>0 && n<=available,"Укажите от 1 до "+available);
                        line.put("quantity",n);
                        changed.run();
                    });
        }

        private void editPrice() {
            edit("Цена за штуку",name+" · ₽",line.has("priceKop") ? decimal(line.optLong("priceKop")) : "",
                    InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                    "Цена из каталога · "+money(catalogPrice),decimal(catalogPrice),value -> {
                        line.put("priceKop",SaleBook.kopecks(value));
                        changed.run();
                    });
        }

        void setAvailable(int stock) {available=Math.max(0,stock);}

        boolean refresh() {
            int n=line.optInt("quantity");
            boolean valid=n>0 && n<=available;
            stock.setText(a.getString(R.string.sale_stock,available));
            stock.setTextColor(valid ? MUTED : ORANGE);
            quantity.setText(String.valueOf(n));
            quantity.setTextColor(valid ? INK : ORANGE);
            quantity.setContentDescription("Количество · "+name+" · "+n);
            minus.setEnabled(n>1);
            plus.setEnabled(n<available);
            minus.setAlpha(n>1 ? 1f : .32f);
            plus.setAlpha(n<available ? 1f : .32f);
            String unit=line.has("priceKop") ? money(line.optLong("priceKop")) : "Цена";
            price.setText(compact ? unit : a.getString(R.string.sale_unit_price,unit));
            priceButton.setContentDescription("Цена за штуку · "+name+" · "+unit);
            return valid;
        }

        void amount(long discount) {
            if (discount<0) total.setText("—");
            else total.setText(money(Math.multiplyExact(line.optLong("priceKop"),(long)line.optInt("quantity"))-discount));
            saving.setVisibility(discount>0 ? View.VISIBLE : View.GONE);
            if (discount>0) saving.setText(a.getString(R.string.sale_discount,money(discount)));
        }
    }
}
