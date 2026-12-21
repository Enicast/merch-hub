package ru.merchhub.prototype;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

public final class InstallResult extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent result) {
        if (!(context.getPackageName()+".INSTALL").equals(result.getAction())) return;
        int status=result.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
        Intent confirm=status==PackageInstaller.STATUS_PENDING_USER_ACTION
                ? result.getParcelableExtra(Intent.EXTRA_INTENT) : null;
        UpdateChecker.result(context,status,confirm);
    }
}
