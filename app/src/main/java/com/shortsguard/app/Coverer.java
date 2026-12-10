package com.shortsguard.app;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws plain boxes on top of parts of another app's screen.
 *
 * Uses TYPE_ACCESSIBILITY_OVERLAY windows, which an enabled accessibility
 * service may add without the "display over other apps" permission.
 * The boxes only hide what is underneath; they cannot remove it.
 */
final class Coverer {

    /** One area to cover. */
    static final class Area {
        final Rect bounds;
        /** True to swallow taps (for a tab button); false lets touches and scrolls through. */
        final boolean blockTouches;

        Area(Rect bounds, boolean blockTouches) {
            this.bounds = bounds;
            this.blockTouches = blockTouches;
        }
    }

    private final Context context;
    private final WindowManager wm;
    private final List<View> views = new ArrayList<>();
    private final List<Area> shown = new ArrayList<>();

    Coverer(Context serviceContext) {
        this.context = serviceContext;
        this.wm = (WindowManager) serviceContext.getSystemService(Context.WINDOW_SERVICE);
    }

    /** Shows exactly these areas, reusing boxes where possible. */
    void show(List<Area> areas) {
        if (sameAsShown(areas)) return;
        while (views.size() > areas.size()) {
            removeView(views.remove(views.size() - 1));
        }
        for (int i = 0; i < areas.size(); i++) {
            Area a = areas.get(i);
            WindowManager.LayoutParams lp = params(a);
            if (i < views.size()) {
                View v = views.get(i);
                setLabel((TextView) v, a.bounds.height());
                wm.updateViewLayout(v, lp);
            } else {
                View v = makeBox(a.bounds.height());
                wm.addView(v, lp);
                views.add(v);
            }
        }
        shown.clear();
        shown.addAll(areas);
    }

    /** Removes every box. */
    void clear() {
        for (View v : views) removeView(v);
        views.clear();
        shown.clear();
    }

    boolean isShowing() {
        return !views.isEmpty();
    }

    private boolean sameAsShown(List<Area> areas) {
        if (areas.size() != shown.size()) return false;
        for (int i = 0; i < areas.size(); i++) {
            Area a = areas.get(i), b = shown.get(i);
            if (!a.bounds.equals(b.bounds) || a.blockTouches != b.blockTouches) return false;
        }
        return true;
    }

    private WindowManager.LayoutParams params(Area a) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (!a.blockTouches) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                a.bounds.width(), a.bounds.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags, PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = a.bounds.left;
        lp.y = a.bounds.top;
        return lp;
    }

    private View makeBox(int heightPx) {
        boolean dark = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        TextView v = new TextView(context);
        // YouTube's own background colours, so the box blends in.
        v.setBackgroundColor(dark ? Color.parseColor("#0F0F0F") : Color.WHITE);
        v.setTextColor(dark ? Color.parseColor("#555555") : Color.parseColor("#AAAAAA"));
        v.setGravity(Gravity.CENTER);
        v.setTextSize(12);
        setLabel(v, heightPx);
        return v;
    }

    /** Small boxes (a tab button) stay blank; a shelf-sized box says what it hides. */
    private void setLabel(TextView v, int heightPx) {
        float density = context.getResources().getDisplayMetrics().density;
        v.setText(heightPx > 80 * density ? "Shorts hidden" : "");
    }

    private void removeView(View v) {
        try {
            wm.removeView(v);
        } catch (RuntimeException ignored) {
            // Already gone.
        }
    }
}
