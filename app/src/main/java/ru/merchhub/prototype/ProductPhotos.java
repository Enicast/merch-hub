package ru.merchhub.prototype;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Only visible grid positions request bitmaps. Files and demo images have separate namespaces. */
final class ProductPhotos {
    static final String HINT="Рекомендуем квадрат 1200 × 1200 пикселей. Другие пропорции покажем целиком.";
    private final MainActivity a;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final LruCache<String,Bitmap> cache = new LruCache<String,Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };
    private Bitmap samples;

    ProductPhotos(MainActivity a) { this.a = a; }

    View view(String file, int size) {
        FrameLayout tile = new FrameLayout(a);
        tile.setBackground(a.shape(StoreUi.TINT,0,Math.min(18, size/5)));
        tile.setClipToOutline(true);
        int px = a.dp(Math.min(42, size/2));
        tile.addView(a.new AppIcon("box",StoreUi.MUTED),new FrameLayout.LayoutParams(px,px,Gravity.CENTER));
        tile.setContentDescription("Фото не добавлено");
        if (file == null || file.isEmpty()) return tile;
        ImageView image = new ImageView(a);
        image.setScaleType(file.startsWith("demo:") ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(image,new FrameLayout.LayoutParams(-1,-1));
        String key = file + (file.startsWith("demo:") ? "" : "/" + size);
        Bitmap existing = cache.get(key);
        if (existing != null) display(tile,image,existing);
        else {
            tile.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {
                    if (worker.isShutdown() || image.getDrawable() != null) return;
                    worker.execute(() -> {
                        Bitmap bitmap = cache.get(key);
                        if (bitmap == null) {
                            bitmap = read(file, size);
                            if (bitmap != null) cache.put(key,bitmap);
                        }
                        Bitmap result = bitmap;
                        if (result != null && !worker.isShutdown())
                            a.runOnUiThread(() -> {
                                if (tile.isAttachedToWindow()) display(tile,image,result);
                            });
                    });
                }
                @Override public void onViewDetachedFromWindow(View v) {}
            });
        }
        return tile;
    }

    private void display(FrameLayout tile, ImageView image, Bitmap bitmap) {
        tile.getChildAt(0).setVisibility(View.INVISIBLE);
        if ("Фото не добавлено".contentEquals(tile.getContentDescription()))
            tile.setContentDescription("Фото товара");
        image.setImageBitmap(bitmap);
    }

    Bitmap read(String file, int size) {
        if (file.matches("preview-[a-f0-9]{32}-[0-9]{1,4}[.]jpg"))
            return BitmapFactory.decodeFile(new java.io.File(a.getNoBackupFilesDir(),file).getPath());
        if (!file.matches("demo:[0-8]")) return a.loadPhoto(file,Math.min(1000,a.dp(size)));
        if (samples == null) samples = BitmapFactory.decodeResource(a.getResources(),R.drawable.demo_products);
        if (samples == null) return null;
        int n = file.charAt(5) - '0';
        int w = samples.getWidth()/3, h = samples.getHeight()/3;
        return Bitmap.createBitmap(samples,(n%3)*w+1,(n/3)*h+1,w-2,h-2);
    }

    void close() {
        worker.shutdownNow();
        cache.evictAll();
    }
}
