package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.*;

public class ReleaseInfoTest {
    private JSONObject asset(String filename) throws JSONException {
        return new JSONObject().put("name", filename).put("state", "uploaded")
                .put("size", 123456).put("browser_download_url",
                        "https://github.com/Enicast/merch-hub/releases/download/v0.10.0/" + filename);
    }

    private JSONObject release(JSONObject apk) throws JSONException {
        return new JSONObject().put("tag_name", "v0.10.0")
                .put("draft", false).put("prerelease", false)
                .put("assets", new JSONArray().put(asset("checksums.txt")).put(apk));
    }

    private void invalid(JSONObject metadata) {
        assertThrows(IOException.class, () -> ReleaseInfo.parse(metadata.toString()));
    }

    @Test public void stableUsesNumericVersionCode() throws Exception {
        ReleaseInfo r = ReleaseInfo.parse(release(asset("merch-hub-10.apk")).toString());
        assertEquals("0.10.0", r.version);
        assertEquals(10, r.code);
        assertEquals("https://github.com/Enicast/merch-hub/releases/download/v0.10.0/merch-hub-10.apk", r.url);
        assertTrue(r.newerThan(9));
        assertFalse(r.newerThan(10));
        assertFalse(r.newerThan(11));
    }

    @Test public void noDraftOrPrerelease() throws JSONException {
        invalid(release(asset("merch-hub-10.apk")).put("prerelease", true));
        invalid(release(asset("merch-hub-10.apk")).put("draft", true));
        invalid(release(asset("merch-hub-10.apk")).put("tag_name", "v0.10.0-beta"));
    }

    @Test public void noInvalidOrMissingPackage() throws JSONException {
        invalid(release(asset("app-debug.apk")));
        invalid(release(asset("merch-hub-0.apk")));
        invalid(release(asset("merch-hub-9999999999.apk")));
        invalid(release(asset("merch-hub-10.apk").put("state", "open")));
        invalid(release(asset("merch-hub-10.apk").put("size", 0)));
        invalid(release(asset("merch-hub-10.apk")).put("assets", new JSONArray()));
    }

    @Test public void rejectMultiplePackages() throws JSONException {
        JSONObject data = release(asset("merch-hub-10.apk"));
        data.getJSONArray("assets").put(asset("merch-hub-11.apk"));
        invalid(data);
    }

    @Test public void noForeignOrMixedReleaseLink() throws JSONException {
        invalid(release(asset("merch-hub-10.apk").put("browser_download_url", "https://example.org/a.apk")));
        invalid(release(asset("merch-hub-10.apk")).put("tag_name", "v0.9.0"));
    }

    @Test public void noInvalidResponse() throws JSONException {
        assertThrows(JSONException.class, () -> ReleaseInfo.parse("offline"));
        assertThrows(JSONException.class, () -> ReleaseInfo.parse("{\"message\":\"rate limited\"}"));
    }
}
