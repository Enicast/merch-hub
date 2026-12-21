package ru.merchhub.prototype;

import org.junit.Test;
import org.json.JSONObject;

import static org.junit.Assert.*;

public class ThemeSpecTest {
    @Test public void allPresetsRoundTripWithReadableButtons() throws Exception {
        for (boolean night : new boolean[]{true,false}) for (int p=0;p<3;p++) {
            ThemeSpec theme=ThemeSpec.preset(night,p);
            ThemeSpec imported=ThemeSpec.parse(theme.json());
            assertEquals(night,imported.dark);
            assertEquals(theme.accent,imported.accent);
            assertEquals(theme.card,imported.card);
            assertEquals(theme.paper,imported.paper);
            assertTrue(ThemeSpec.contrast(theme.accent,ThemeSpec.on(theme.accent))>=4.5);
        }
    }

    @Test public void rejectMissingInvalidAndInvisibleColors() throws Exception {
        JSONObject data=new JSONObject(ThemeSpec.preset(false,0).json());
        for (String invalid:new String[]{"#fff","#ffffff","transparent","#00000000","https://example.org"}) {
            data.put("accent",invalid);
            assertThrows(IllegalArgumentException.class,() -> ThemeSpec.parse(data.toString()));
        }
        assertThrows(org.json.JSONException.class,() -> ThemeSpec.parse("{}"));
    }
}
