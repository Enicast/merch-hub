package ru.merchhub.prototype;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

final class ReleaseClient {
    private ReleaseClient() {}

    static ReleaseInfo fetch() throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(ReleaseInfo.LATEST).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("User-Agent", "Merch-Hub-Android");
            if (connection.getResponseCode() != 200) throw new IOException("Release unavailable");
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = input.read(buffer)) != -1) {
                    if (bytes.size() + n > 1024 * 1024) throw new IOException("Release too large");
                    bytes.write(buffer, 0, n);
                }
                return ReleaseInfo.parse(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }

}
