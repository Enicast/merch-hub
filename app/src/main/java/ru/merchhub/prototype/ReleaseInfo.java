package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only accept the stable APK belonging to this release in this repository. */
final class ReleaseInfo {
    static final String REPOSITORY = "Enicast/merch-hub";
    static final String LATEST = "https://api.github.com/repos/" + REPOSITORY + "/releases/latest";
    static final String RELEASES = "https://github.com/" + REPOSITORY + "/releases";
    private static final Pattern TAG = Pattern.compile("v[0-9]+\\.[0-9]+\\.[0-9]+");
    private static final Pattern APK = Pattern.compile("merch-hub-([1-9][0-9]{0,9})\\.apk");

    final int code;
    final String version;
    final String url;
    final long size;
    final String digest;

    private ReleaseInfo(int code, String tag, String url, JSONObject asset) {
        this.code = code;
        this.version = tag.substring(1);
        this.url = url;
        size = asset.optLong("size");
        digest = asset.optString("digest","");
    }

    boolean newerThan(int installed) {
        return code > installed;
    }

    static ReleaseInfo parse(String json) throws JSONException, IOException {
        JSONObject release = new JSONObject(json);
        String tag = release.getString("tag_name");
        if (release.optBoolean("draft", true) || release.optBoolean("prerelease", true)
                || !TAG.matcher(tag).matches()) {
            throw new IOException("Not a stable release");
        }
        JSONArray assets = release.getJSONArray("assets");
        ReleaseInfo result = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String filename = asset.optString("name");
            Matcher file = APK.matcher(filename);
            if (!file.matches() || !"uploaded".equals(asset.optString("state"))
                    || asset.optLong("size", 0) <= 0) continue;
            String expected = RELEASES + "/download/" + tag + "/" + filename;
            long code = Long.parseLong(file.group(1));
            if (code > Integer.MAX_VALUE || !expected.equals(asset.optString("browser_download_url"))
                    || result != null) {
                throw new IOException("Invalid release asset");
            }
            result = new ReleaseInfo((int) code, tag, expected, asset);
        }
        if (result == null) throw new IOException("No APK uploaded");
        return result;
    }
}
