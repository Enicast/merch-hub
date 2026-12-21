package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONObject;

final class MarketDays {
    private MarketDays() {}

    static int[] counts(JSONArray events,String month) {
        int[] counts=new int[32];
        for (int i=0;i<events.length();i++) {
            JSONObject m=events.optJSONObject(i);
            if (m==null || Archive.hidden(m)) continue;
            String date=m.optString("date");
            if (date.length()!=10 || !date.startsWith(month+"-")) continue;
            try {
                int day=Integer.parseInt(date.substring(8));
                if (day>=1 && day<=31) counts[day]++;
            } catch (NumberFormatException ignored) {}
        }
        return counts;
    }
}
