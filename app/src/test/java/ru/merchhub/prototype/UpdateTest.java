package ru.merchhub.prototype;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

public class UpdateTest {
    private static final String ABC="sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    private byte[] copy(String input,long size,String hash) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        DownloadApk.copy(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),out,size,hash);
        return out.toByteArray();
    }
    @Test public void requiresExactFileAndDigest() throws Exception {
        assertArrayEquals("abc".getBytes(StandardCharsets.UTF_8),copy("abc",3,ABC));
        assertThrows(IOException.class,() -> copy("abd",3,ABC));
        assertThrows(IOException.class,() -> copy("abcd",3,ABC));
        assertThrows(IOException.class,() -> copy("ab",3,ABC));
        assertThrows(IOException.class,() -> copy("abc",3,""));
        assertThrows(IOException.class,() -> copy("abc",Long.MAX_VALUE,ABC));
    }
    @Test public void redirectsStayOnHttpsAssetHosts() throws Exception {
        assertTrue(DownloadApk.allowed(new URL("https://release-assets.githubusercontent.com/path")));
        for (String url:new String[]{"http://github.com/x","https://github.com.example.com/x",
                "https://example.com@github.com","https://github.com:8080/a","https://example.com/x"})
            assertFalse(DownloadApk.allowed(new URL(url)));
    }
}
