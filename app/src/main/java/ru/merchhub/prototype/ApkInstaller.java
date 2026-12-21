package ru.merchhub.prototype;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

final class ApkInstaller {
    private ApkInstaller() {}

    static boolean permitted(Context context) {
        return Build.VERSION.SDK_INT<26 || context.getPackageManager().canRequestPackageInstalls();
    }

    @SuppressWarnings("deprecation")
    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT>=28)
            return info.signingInfo==null ? null : info.signingInfo.getApkContentsSigners();
        return info.signatures;
    }

    @SuppressWarnings("deprecation")
    static void verify(Context context,File file,ReleaseInfo release) throws Exception {
        PackageManager pm=context.getPackageManager();
        int flags=Build.VERSION.SDK_INT>=28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo installed=pm.getPackageInfo(context.getPackageName(),flags);
        PackageInfo next=pm.getPackageArchiveInfo(file.getAbsolutePath(),flags);
        if (next==null || !installed.packageName.equals(next.packageName) ||
                !release.version.equals(next.versionName) || !release.newerThan(BuildConfig.VERSION_CODE)
                || release.code!=(Build.VERSION.SDK_INT>=28 ? next.getLongVersionCode() : next.versionCode))
            throw new IOException("Wrong application or version");
        Signature[] expected=signers(installed);
        if (expected==null || expected.length==0 || !Arrays.equals(expected,signers(next)))
            throw new IOException("Unexpected signing certificate");
    }

    static void install(Context context,File file) throws IOException {
        PackageInstaller installer=context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        params.setSize(file.length());
        if (Build.VERSION.SDK_INT>=31)
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id=installer.createSession(params);
        boolean committed=false;
        try (PackageInstaller.Session session=installer.openSession(id)) {
            try (InputStream in=new FileInputStream(file);
                 OutputStream out=session.openWrite("base.apk",0,file.length())) {
                byte[] buffer=new byte[32768];
                int n;
                while ((n=in.read(buffer))!=-1) out.write(buffer,0,n);
                session.fsync(out);
            }
            // PackageInstaller supplies status and the system confirmation intent at send time.
            int flags=PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT>=31) flags|=PendingIntent.FLAG_MUTABLE;
            Intent result=new Intent(context,InstallResult.class).setAction(context.getPackageName()+".INSTALL");
            PendingIntent callback=PendingIntent.getBroadcast(context,id,result,flags);
            session.commit(callback.getIntentSender());
            committed=true;
        } finally {
            if (!committed) installer.abandonSession(id);
        }
    }
}
