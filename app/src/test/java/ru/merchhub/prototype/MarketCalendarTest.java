package ru.merchhub.prototype;

import org.junit.Test;
import org.json.JSONObject;
import org.json.JSONArray;

import static org.junit.Assert.*;

public class MarketCalendarTest {
    @Test public void countsSharedDatesOnlyInRequestedMonth() throws Exception {
        JSONArray events=new JSONArray();
        for (String date:new String[]{"2028-02-29","2028-02-29","2028-03-29","2028-02-01","bad","2028-02-99"})
            events.put(new JSONObject().put("date",date));
        events.put(new JSONObject().put("date","2028-02-13").put("archived",true));
        int[] counts=MarketDays.counts(events,"2028-02");
        assertEquals(2,counts[29]);
        assertEquals(1,counts[1]);
        assertEquals(0,counts[13]);
        assertEquals(1,MarketDays.counts(events,"2028-03")[29]);
    }
}
