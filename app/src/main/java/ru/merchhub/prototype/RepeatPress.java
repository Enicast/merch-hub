package ru.merchhub.prototype;

import android.view.View;

/** Native clicks (including accessibility clicks) change one unit. A held press repeats. */
final class RepeatPress implements Runnable,View.OnAttachStateChangeListener {
    private final View button;
    private final Runnable change;
    private int steps;

    static void bind(View button,Runnable change) {
        new RepeatPress(button,change);
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // Observe cancellation only. Native click events remain intact.
    private RepeatPress(View button,Runnable change) {
        this.button=button;
        this.change=change;
        button.setOnTouchListener((v,event) -> {
            int action=event.getActionMasked();
            if (action!=android.view.MotionEvent.ACTION_MOVE) v.removeCallbacks(this);
            return false;
        });
        button.setOnClickListener(v -> change.run());
        button.setOnLongClickListener(v -> {
            button.removeCallbacks(this);
            steps=0;
            if (v.isPressed()) run(); else change.run();
            return true;
        });
        button.addOnAttachStateChangeListener(this);
    }

    @Override public void run() {
        if (!button.isPressed() || !button.isEnabled() || !button.isShown()
                || !button.isAttachedToWindow() || !button.hasWindowFocus()) return;
        change.run();
        if (button.isEnabled()) button.postDelayed(this,++steps<6 ? 155 : 85);
    }

    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) {v.removeCallbacks(this);}
}
