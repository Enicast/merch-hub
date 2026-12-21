package ru.merchhub.prototype;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.EnumMap;

/** Recipient details stay in the URL fragment. No QR service or payment callback. */
final class Transfer {
    static final String T="Т-Банк", SBER="Сбер";
    final String phone,bank,name;

    Transfer(String raw,String bank,String name) {
        String digits=raw.trim().replaceAll("[ ()\\-]","");
        if (digits.startsWith("+7")) digits=digits.substring(1);
        else if (digits.matches("8[0-9]{10}")) digits="7"+digits.substring(1);
        else if (digits.matches("[0-9]{10}")) digits="7"+digits;
        MarketStock.ensure(digits.matches("79[0-9]{9}"),"Укажите мобильный номер с +7");
        this.phone=digits;
        this.bank=bank.trim();
        this.name=name.trim();
        MarketStock.ensure(valid(this.bank),"Укажите банк получения");
        MarketStock.ensure(valid(this.name),"Укажите имя для сверки, до 40 знаков");
    }

    private static boolean valid(String text) {
        return text.length()<=40 && text.matches("[\\p{L}\\p{M}0-9 .’'&()«»\\-]+") && text.matches(".*\\p{L}.*");
    }

    JSONObject data() throws JSONException {
        return new JSONObject().put("phone",phone).put("bank",bank).put("name",name);
    }

    static Transfer read(JSONObject data) {
        if (data==null) return null;
        try {return new Transfer(data.getString("phone"),data.getString("bank"),data.getString("name"));}
        catch (JSONException | IllegalArgumentException bad) {return null;}
    }

    static boolean same(Transfer a,Transfer b) {
        return a==b || a!=null && b!=null && a.phone.equals(b.phone) && a.bank.equals(b.bank) && a.name.equals(b.name);
    }

    String number() {
        return "+7 "+phone.substring(1,4)+" "+phone.substring(4,7)+" "+phone.substring(7,9)+" "+phone.substring(9);
    }

    String url(long kop) throws Exception {
        MarketStock.ensure(kop>0 && kop<=1000000000000000L,"Проверьте сумму");
        return HubApi.BASE+"/pay#p="+phone+"&k="+kop+"&b="+URLEncoder.encode(bank,"UTF-8")+
                "&n="+URLEncoder.encode(name,"UTF-8");
    }

    BitMatrix qr(long kop) throws Exception {
        EnumMap<EncodeHintType,Object> hints=new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.MARGIN,4);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        return new QRCodeWriter().encode(url(kop), BarcodeFormat.QR_CODE,720,720,hints);
    }
}
