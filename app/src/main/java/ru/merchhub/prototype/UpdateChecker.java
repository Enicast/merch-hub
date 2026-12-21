package ru.merchhub.prototype;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.concurrent.TimeUnit;

/** Automatic checks fetch metadata only. Each APK download needs a fresh foreground consent. */
final class UpdateChecker {
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static WeakReference<MainActivity> foreground=new WeakReference<>(null);
    private static boolean busy, manual, awaitingPermission, installing;
    private static ReleaseInfo offer;
    private static File ready;
    private static Intent confirmation;

    private UpdateChecker() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("github_updates",Context.MODE_PRIVATE);
    }
    static boolean automatic(Context c) { return prefs(c).getBoolean("automatic",true); }
    static void automatic(MainActivity a,boolean enabled) {
        prefs(a).edit().putBoolean("automatic",enabled).apply();
        if (enabled) check(a,false);
        else if (!manual) discard();
    }

    static void resume(MainActivity a) {
        foreground=new WeakReference<>(a);
        if (awaitingPermission) {
            awaitingPermission=false;
            if (!ApkInstaller.permitted(a)) {
                message(a,"Установка отложена. Повторить можно в настройках.");
                discard();
            }
        }
        check(a,false);
    }
    static void pause(MainActivity a) {
        if (foreground.get()==a) foreground.clear();
    }
    static void check(MainActivity a,boolean requested) {
        if (BuildConfig.DEBUG) {
            if (requested) message(a,"Обновления доступны в основной версии приложения.");
            return;
        }
        if (!requested && !automatic(a)) return;
        if (requested && busy && manual && offer==null) {
            message(a,"Обновление уже проверяется или загружается");
            return;
        }
        if (requested && installing) {
            message(a,"Ожидаем завершения установки");
            proceed();
            return;
        }
        if (ready!=null || offer!=null) {
            proceed();
            return;
        }
        if (requested) {
            manual=true;
            message(a,"Проверяем обновления на GitHub…");
        }
        if (busy || installing) {
            proceed();
            return;
        }
        Context context=a.getApplicationContext();
        SharedPreferences settings=prefs(context);
        long now=System.currentTimeMillis();
        long elapsed=now-settings.getLong("last_check",0);
        long attempt=now-settings.getLong("last_attempt",0);
        if (!requested && ((elapsed>=0 && elapsed<TimeUnit.DAYS.toMillis(1))
                || (attempt>=0 && attempt<TimeUnit.MINUTES.toMillis(30)))) return;
        busy=true;
        settings.edit().putLong("last_attempt",now).apply();
        new Thread(() -> {
            try {
                ReleaseInfo release=ReleaseClient.fetch();
                MAIN.post(() -> {
                    busy=false;
                    boolean requestedManually=manual;
                    manual=false;
                    if (!requestedManually && !automatic(context)) return;
                    settings.edit().putLong("last_check",System.currentTimeMillis()).apply();
                    if (!release.newerThan(BuildConfig.VERSION_CODE)) {
                        if (requestedManually) message(context,"Установлена актуальная версия "+BuildConfig.VERSION_NAME);
                        return;
                    }
                    offer=release;
                    proceed();
                });
            } catch (Exception e) {
                MAIN.post(() -> {
                    busy=false;
                    if (manual) message(context,"Не удалось проверить обновления. Повторите позже.");
                    manual=false;
                });
            }
        },"merch-check").start();
    }

    private static void askDownload(MainActivity a,ReleaseInfo release) {
        offer=null;
        String size=String.format(new java.util.Locale("ru"),"%.1f МБ",release.size/1000000.0);
        new AlertDialog.Builder(a).setTitle("Мерч-хаб "+release.version)
                .setMessage("Установлена версия "+BuildConfig.VERSION_NAME+". Скачать обновление с GitHub ("+size+")? "
                        +"После проверки подписи Android попросит подтвердить установку.")
                .setNegativeButton("Позже",null)
                .setPositiveButton("Скачать",(dialog,which) -> download(a.getApplicationContext(),release))
                .show();
    }

    private static void download(Context context,ReleaseInfo release) {
        if (busy || installing || ready!=null) return;
        busy=true;
        manual=true;
        message(context,"Загружаем версию "+release.version);
        new Thread(() -> {
            File apk=null;
            try {
                apk=DownloadApk.fetch(release,context.getCacheDir());
                ApkInstaller.verify(context,apk,release);
                File verified=apk;
                MAIN.post(() -> {
                    busy=false;
                    ready=verified;
                    proceed();
                });
            } catch (Exception e) {
                if (apk!=null) apk.delete();
                MAIN.post(() -> {
                    busy=false;
                    manual=false;
                    message(context,"Не удалось скачать или проверить APK. Установка отменена.");
                });
            }
        },"merch-download").start();
    }

    static void proceed() {
        MainActivity a=foreground.get();
        if (a==null || !a.canInstallNow() || busy || awaitingPermission) return;
        if (confirmation!=null) {
            Intent intent=confirmation;
            confirmation=null;
            try { a.startActivity(intent); }
            catch (RuntimeException e) { failed(a); }
            return;
        }
        if (offer!=null) {
            askDownload(a,offer);
            return;
        }
        if (ready==null || installing) return;
        if (!ApkInstaller.permitted(a)) {
            awaitingPermission=true;
            new AlertDialog.Builder(a).setTitle("Обновление загружено")
                    .setMessage("Чтобы передать проверенный APK системному установщику, «Мерч-хабу» нужно разрешение на установку приложений из этого источника. Android отдельно запросит подтверждение.")
                    .setPositiveButton("Разрешить",(d,w) -> {
                        try {
                            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:"+a.getPackageName())));
                        } catch (RuntimeException e) { failed(a); }
                    }).setNegativeButton("Позже",(d,w) -> discard())
                    .setOnCancelListener(d -> discard()).show();
            return;
        }
        installing=true;
        File file=ready;
        ready=null;
        manual=false;
        Context context=a.getApplicationContext();
        new Thread(() -> {
            try { ApkInstaller.install(context,file); }
            catch (Exception e) { MAIN.post(() -> failed(context)); }
            finally { file.delete(); }
        },"merch-install").start();
    }

    static void result(Context context,int status,Intent confirm) {
        if (status==PackageInstaller.STATUS_PENDING_USER_ACTION && confirm!=null) {
            confirmation=confirm;
            installing=true;
            proceed();
        } else if (status==PackageInstaller.STATUS_SUCCESS) {
            installing=false;
            message(context,"Мерч-хаб обновлён");
        } else if (status==PackageInstaller.STATUS_FAILURE_ABORTED) {
            installing=false;
            message(context,"Установка отменена");
        } else failed(context);
    }
    private static void discard() {
        offer=null;
        if (ready!=null) ready.delete();
        ready=null;
        manual=false;
        awaitingPermission=false;
    }
    private static void failed(Context context) {
        discard();
        installing=false;
        message(context,"Не удалось установить обновление. Повторите проверку в настройках.");
    }
    private static void message(Context context,String text) {
        Toast.makeText(context,text,Toast.LENGTH_LONG).show();
    }
}
