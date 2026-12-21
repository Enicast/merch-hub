package ru.merchhub.prototype;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;

/** Inspect the icon Android actually loads from the installed debug APK. */
final class LauncherIconCheck {
    static void verify(Context context) throws Exception {
        if (Build.VERSION.SDK_INT<26) return;
        Drawable icon=context.getApplicationInfo().loadIcon(context.getPackageManager());
        if (!(icon instanceof AdaptiveIconDrawable)) throw new AssertionError("Expected adaptive launcher icon");
        Bitmap bitmap=Bitmap.createBitmap(432,432,Bitmap.Config.ARGB_8888);
        icon.setBounds(0,0,432,432);
        icon.draw(new Canvas(bitmap));
        for (int i=0;i<8;i++) {
            double angle=i*Math.PI/4;
            int x=216+(int)(196*Math.cos(angle)), y=216+(int)(196*Math.sin(angle));
            if (bitmap.getPixel(x,y)!=0xff285641) throw new AssertionError("Icon border at "+x+","+y);
        }
        if (bitmap.getPixel(216,180)!=0xfffff5e7 || bitmap.getPixel(243,225)!=0xffbc623f)
            throw new AssertionError("Missing bag or leaf");
        if (Build.VERSION.SDK_INT>=33 && ((AdaptiveIconDrawable)icon).getMonochrome()==null)
            throw new AssertionError("Missing themed launcher icon");
        try (FileOutputStream stream=new FileOutputStream(new File(context.getCacheDir(),"launcher-icon.png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG,100,stream);
        }
    }
}
