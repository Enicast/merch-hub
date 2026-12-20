package ru.merchhub.prototype;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.Toast;

import java.util.concurrent.TimeUnit;

/** Foreground check. Opening the APK and installing it always require user action. */
final class UpdateChecker {
    private static final long DAY = TimeUnit.DAYS.toMillis(1);
    private final Activity activity;
    private final SharedPreferences settings;
    private boolean running;
    private boolean manualRequest;

    UpdateChecker(Activity activity) {
        this.activity = activity;
        settings = activity.getSharedPreferences("github_updates", Activity.MODE_PRIVATE);
    }

    void check(boolean manual) {
        if (BuildConfig.DEBUG) {
            if (manual) message("Обновления доступны в основной версии приложения.");
            return;
        }
        long now = System.currentTimeMillis();
        long elapsed = now - settings.getLong("last_check", 0);
        if (!manual && elapsed >= 0 && elapsed < DAY) return;
        long sinceAttempt = now - settings.getLong("last_attempt", 0);
        if (!manual && sinceAttempt >= 0 && sinceAttempt < TimeUnit.MINUTES.toMillis(30)) return;
        if (manual) {
            manualRequest = true;
            message("Проверяем обновления на GitHub…");
        }
        if (running) return;
        running = true;
        settings.edit().putLong("last_attempt", now).apply();
        new Thread(() -> {
            try {
                ReleaseInfo release = ReleaseClient.fetch();
                activity.runOnUiThread(() -> finish(release));
            } catch (Exception unavailable) {
                activity.runOnUiThread(() -> finish(null));
            }
        }, "merch-hub-updates").start();
    }

    private void finish(ReleaseInfo release) {
        running = false;
        boolean manual = manualRequest;
        manualRequest = false;
        if (activity.isFinishing() || activity.isDestroyed()) return;
        if (release == null) {
            if (manual) message("Не удалось проверить обновления. Проверьте интернет или повторите позже.");
            return;
        }
        settings.edit().putLong("last_check", System.currentTimeMillis()).apply();
        if (!release.newerThan(BuildConfig.VERSION_CODE)) {
            if (manual) message("Установлена актуальная версия " + BuildConfig.VERSION_NAME);
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle("Доступна версия " + release.version)
                .setMessage("Сейчас установлена " + BuildConfig.VERSION_NAME
                        + ". Скачайте APK с GitHub и откройте его, чтобы подтвердить обновление в Android.")
                .setPositiveButton("Скачать APK", (d, w) -> open(release.url))
                .setNeutralButton("Что нового", (d, w) -> open(ReleaseInfo.RELEASES + "/tag/v" + release.version))
                .setNegativeButton("Позже", null)
                .show();
    }

    private void open(String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException | SecurityException e) {
            message("Не удалось открыть ссылку. Проверьте браузер.");
        }
    }

    private void message(String text) {
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
    }
}
