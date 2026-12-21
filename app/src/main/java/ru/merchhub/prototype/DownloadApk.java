package ru.merchhub.prototype;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.security.MessageDigest;
import javax.net.ssl.HttpsURLConnection;

final class DownloadApk {
    private static final long MAX_SIZE=128L*1024*1024;
    private DownloadApk() {}

    static boolean allowed(URL url) {
        String host=url.getHost();
        return "https".equals(url.getProtocol()) && url.getUserInfo()==null
                && (url.getPort()==-1 || url.getPort()==443)
                && ("github.com".equals(host) || "release-assets.githubusercontent.com".equals(host)
                || "objects.githubusercontent.com".equals(host));
    }

    static File fetch(ReleaseInfo release,File cache) throws Exception {
        URL url=new URL(release.url);
        for (int hop=0;hop<=4;hop++) {
            if (!allowed(url)) throw new IOException("Unexpected asset host");
            HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
            try {
                c.setInstanceFollowRedirects(false);
                c.setUseCaches(false);
                c.setConnectTimeout(12000);
                c.setReadTimeout(20000);
                c.setRequestProperty("User-Agent","Merch-Hub-Android");
                c.setRequestProperty("Accept-Encoding","identity");
                int status=c.getResponseCode();
                if (status==301 || status==302 || status==303 || status==307 || status==308) {
                    String location=c.getHeaderField("Location");
                    if (location==null) throw new IOException("Missing asset");
                    url=new URL(url,location);
                    continue;
                }
                if (status!=200) throw new IOException("Download failed: "+status);
                File file=File.createTempFile("update-",".apk",cache);
                try (InputStream in=c.getInputStream(); OutputStream out=new FileOutputStream(file)) {
                    copy(in,out,release.size,release.digest);
                    return file;
                } catch (Exception e) {
                    file.delete();
                    throw e;
                }
            } finally { c.disconnect(); }
        }
        throw new IOException("Too many redirects");
    }

    static void copy(InputStream in,OutputStream out,long size,String digest) throws Exception {
        if (size<=0 || size>MAX_SIZE || !digest.matches("sha256:[0-9a-f]{64}"))
            throw new IOException("Missing or invalid asset metadata");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        long count=0;
        byte[] buffer=new byte[32768];
        int n;
        while ((n=in.read(buffer))!=-1) {
            count+=n;
            if (count>size) throw new IOException("Unexpected size");
            sha.update(buffer,0,n);
            out.write(buffer,0,n);
        }
        StringBuilder actual=new StringBuilder("sha256:");
        for (byte b : sha.digest()) actual.append(Integer.toHexString(256+(b & 255)),1,3);
        if (count!=size || !actual.toString().equals(digest))
            throw new IOException("APK verification failed");
    }
}
