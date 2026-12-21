package ru.merchhub.prototype;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.net.URI;
import java.net.URLDecoder;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class TransferTest {
    @Test public void nationalPhonePasteTypeAndEdit() {
        String expected="(900) 000-00-00";
        for (String input:new String[]{"9000000000","+7 "+expected,"89000000000","79000000000"}) {
            MobileNumber result=MobileNumber.edit("",input,0,0,input.length(),0);
            assertEquals(expected,result.text);
            assertEquals(expected.length(),result.cursor);
            assertEquals("79000000000",new Transfer(result.text,Transfer.T,"Тест").phone);
        }
        String v="";
        for (char digit:"89000000000".toCharArray())
            v=MobileNumber.edit(v,v+digit,v.length(),0,1,v.length()).text;
        assertEquals(expected,v);
        assertEquals(v,MobileNumber.edit(v,v+"1",v.length(),0,1,v.length()).text);
        MobileNumber mid=MobileNumber.edit(v,"(910) 000-00-00",2,1,1,2);
        assertEquals(3,mid.cursor);
        assertEquals("(910) 000-00-00",mid.text);
        assertEquals(8,MobileNumber.edit(v,"(900) 00000-00",9,1,0,10).cursor);
        assertEquals(9,MobileNumber.edit(v,"(900) 00000-00",9,1,0,9).cursor);
        while (!v.isEmpty()) {
            int n=v.length();
            v=MobileNumber.edit(v,v.substring(0,n-1),n-1,1,0,n).text;
            assertTrue(v.length()<n);
        }
    }

    private static String phone() {return "79"+"000000000";}

    @Test public void actualQrRoundTripsOnlyFragmentWithExactAmount() throws Exception {
        Transfer t=new Transfer("+7 (900) "+"000-00-00",Transfer.SBER,"Анна & Ян");
        BitMatrix qr=t.qr(10001);
        int size=qr.getWidth();
        int[] pixels=new int[size*size];
        for (int y=0;y<size;y++) for (int x=0;x<size;x++) pixels[y*size+x]=qr.get(x,y) ? 0xff000000 : 0xffffffff;
        BinaryBitmap scan=new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(size,size,pixels)));
        String result=new QRCodeReader().decode(scan).getText();
        assertEquals(t.url(10001),result);
        URI url=URI.create(result);
        assertEquals(HubApi.BASE+"/pay",result.split("#")[0]);
        assertNull(url.getQuery());
        assertEquals("p="+phone()+"&k=10001&b=Сбер&n=Анна & Ян",URLDecoder.decode(url.getRawFragment(),"UTF-8"));
        assertNotEquals(t.url(10002),result);
    }

    @Test public void manualFallbackAndValidation() throws Exception {
        assertNull(Transfer.read(null));
        assertNull(Transfer.read(new JSONObject()));
        Transfer t=new Transfer("8"+phone().substring(1),"Т-Банк"," Тест ");
        assertEquals(phone(),t.phone);
        assertEquals("Тест",Transfer.read(t.data()).name);
        assertEquals(t.phone,new Transfer(t.number(),t.bank,t.name).phone);
        assertEquals(t.phone,new Transfer(phone().substring(1),t.bank,t.name).phone);
        assertThrows(IllegalArgumentException.class,() -> new Transfer("7",t.bank,t.name));
        assertThrows(IllegalArgumentException.class,() -> new Transfer(t.phone,"",t.name));
        assertThrows(IllegalArgumentException.class,() -> new Transfer(t.phone,t.bank,"<script>"));
        assertThrows(IllegalArgumentException.class,() -> t.url(0));
    }
}
