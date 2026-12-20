package ru.merchhub.prototype;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Wrap tags to the available width of either a dialog or a catalog card. */
final class TagFlow extends ViewGroup {
    private final int gap;

    TagFlow(Context context) {
        super(context);
        gap = Math.round(6 * getResources().getDisplayMetrics().density);
    }

    @Override protected LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int maxWidth = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
                ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                : MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(maxWidth, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
        setMeasuredDimension(width, resolveSize(arrange(width, false), heightSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        arrange(r - l, true);
    }

    private int arrange(int width, boolean layout) {
        int x = 0, y = 0, row = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            int w = child.getMeasuredWidth(), h = child.getMeasuredHeight();
            if (x != 0 && x + w > width) {
                y += row + gap;
                x = 0;
                row = 0;
            }
            if (layout) child.layout(x, y, x + w, y + h);
            row = Math.max(row, h);
            x += w + gap;
        }
        return y + row;
    }
}
