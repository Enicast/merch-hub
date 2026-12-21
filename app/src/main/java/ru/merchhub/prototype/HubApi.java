package ru.merchhub.prototype;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.HttpsURLConnection;

/** Always use one HTTPS origin. Never send the device credential across redirects. */
final class HubApi {
    private static final String BASE="https://enicaster.ru/merch-hub/v1";
    private static final int LIMIT=8*1024*1024;

    static final class Error extends IOException {
        final int status;
        Error(int status) { this.status=status; }
    }

    static JSONObject call(String token,String method,String path,JSONObject body) throws Exception {
        HttpsURLConnection http=(HttpsURLConnection)new URL(BASE+path).openConnection();
        try {
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setConnectTimeout(path.startsWith("/teams/") ? 4000 : 10000);
            http.setReadTimeout(path.startsWith("/teams/") ? 6000 : 20000);
            http.setRequestMethod(method);
            http.setRequestProperty("Accept","application/json");
            if (token!=null) http.setRequestProperty("Authorization","Bearer "+token);
            if (body!=null) {
                byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
                if (bytes.length>LIMIT) throw new Error(413);
                http.setRequestProperty("Content-Type","application/json");
                http.setDoOutput(true);
                http.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out=http.getOutputStream()) { out.write(bytes); }
            }
            int status=http.getResponseCode();
            if (status!=200) throw new Error(status);
            try (InputStream in=http.getInputStream()) {
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                byte[] block=new byte[16384];
                for (int n;(n=in.read(block))!=-1;) {
                    if (bytes.size()+n>LIMIT+65536) throw new Error(413);
                    bytes.write(block,0,n);
                }
                return new JSONObject(bytes.toString("UTF-8"));
            }
        } finally { http.disconnect(); }
    }
}
