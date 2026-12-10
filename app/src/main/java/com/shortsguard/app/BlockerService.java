package com.shortsguard.app;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

/**
 * Watches YouTube, Instagram and common browsers. When the full-screen Shorts
 * or Reels player is on screen, it presses Back once to close it.
 *
 * Detection relies on the apps' internal view ids, which can change when the
 * apps update. A wrong Back press is costly (in YouTube it scrolls the home
 * feed to the top, and a second one closes YouTube), so:
 * - a match only counts when the player view fills most of the screen, which
 *   rules out the small Shorts shelf in the home feed;
 * - Back is pressed once per Shorts screen. If the same screen is still
 *   detected after that, the service pauses instead of pressing again.
 */
public class BlockerService extends AccessibilityService {

    private static final String TAG = "ShortsGuard";
    private static final String YT = "com.google.android.youtube";
    private static final String IG = "com.instagram.android";

    /** View ids of the full-screen YouTube Shorts player. */
    private static final String[] YT_SHORTS_IDS = {
            "reel_player_page_container",
            "reel_recycler",
            "reel_watch_player",
    };

    /** View ids of the full-screen Instagram Reels viewer. */
    private static final String[] IG_REELS_IDS = {
            "clips_viewer_view_pager",
            "clips_viewer_container",
    };

    /** Address-bar view ids of common browsers. */
    private static final String[] URL_BAR_IDS = {
            "com.android.chrome:id/url_bar",
            "com.brave.browser:id/url_bar",
            "com.microsoft.emmx:id/url_bar",
            "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
            "com.sec.android.app.sbrowser:id/location_bar_edit_text",
            "com.opera.browser:id/url_field",
    };

    /** A player view must cover at least this share of the screen's width and height. */
    private static final float MIN_WIDTH_SHARE = 0.9f;
    private static final float MIN_HEIGHT_SHARE = 0.6f;

    private static final long CHECK_INTERVAL_MS = 250;
    /** Give the app this long to react to Back before checking again. */
    private static final long BACK_COOLDOWN_MS = 1500;
    /** If one Back did not close the player, leave the screen alone this long. */
    private static final long PAUSE_AFTER_FAILED_BACK_MS = 10000;

    private long lastCheck;
    private long lastBack;
    /** True after Back was pressed and the player has not gone away since. */
    private boolean awaitingClose;
    private long pausedUntil;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            handle(event);
        } catch (RuntimeException e) {
            // Never let a surprise in another app's screen crash the service:
            // Android turns a crashed accessibility service off.
            Log.w(TAG, "check failed", e);
            Prefs.get(this).edit().putString(Prefs.LAST_ERROR,
                    e.getClass().getSimpleName() + ": " + e.getMessage()).apply();
        }
    }

    private void handle(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        if (!Prefs.on(this, Prefs.MASTER)) return;

        long now = SystemClock.uptimeMillis();
        if (now < pausedUntil) return;
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && now - lastCheck < CHECK_INTERVAL_MS) return;
        lastCheck = now;
        if (now - lastBack < BACK_COOLDOWN_MS) return;

        String pkg = event.getPackageName().toString();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        try {
            // The event may come from a window that is no longer in front.
            if (root.getPackageName() == null || !pkg.contentEquals(root.getPackageName())) return;
            String what = null;
            if (YT.equals(pkg)) {
                if (Prefs.on(this, Prefs.YOUTUBE) && hasFullScreen(root, YT, YT_SHORTS_IDS)) {
                    what = "Shorts";
                }
            } else if (IG.equals(pkg)) {
                if (Prefs.on(this, Prefs.INSTAGRAM) && hasFullScreen(root, IG, IG_REELS_IDS)) {
                    what = "Reels";
                }
            } else if (Prefs.on(this, Prefs.BROWSER)) {
                what = browserShortForm(root);
            }

            if (what == null) {
                awaitingClose = false;
            } else if (awaitingClose) {
                // Back did not close it. Pressing again would leave the app.
                awaitingClose = false;
                pausedUntil = now + PAUSE_AFTER_FAILED_BACK_MS;
            } else {
                block(what, now);
            }
        } finally {
            root.recycle();
        }
    }

    /** True when one of the given views is visible and fills most of the screen. */
    private boolean hasFullScreen(AccessibilityNodeInfo root, String pkg, String[] ids) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int minW = (int) (dm.widthPixels * MIN_WIDTH_SHARE);
        int minH = (int) (dm.heightPixels * MIN_HEIGHT_SHARE);
        Rect r = new Rect();
        for (String id : ids) {
            List<AccessibilityNodeInfo> nodes =
                    root.findAccessibilityNodeInfosByViewId(pkg + ":id/" + id);
            if (nodes == null) continue;
            boolean found = false;
            for (AccessibilityNodeInfo n : nodes) {
                if (!found && n.isVisibleToUser()) {
                    n.getBoundsInScreen(r);
                    if (r.width() >= minW && r.height() >= minH) found = true;
                }
                n.recycle();
            }
            if (found) return true;
        }
        return false;
    }

    /** Returns "Shorts"/"Reels" if a browser's address bar shows such a page. */
    private String browserShortForm(AccessibilityNodeInfo root) {
        for (String id : URL_BAR_IDS) {
            List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
            if (nodes == null) continue;
            String found = null;
            for (AccessibilityNodeInfo n : nodes) {
                CharSequence t = n.getText();
                if (found == null && t != null) {
                    String url = t.toString().toLowerCase(Locale.ROOT);
                    if (url.contains("youtube.com/shorts")) found = "Shorts";
                    else if (url.contains("instagram.com/reel")) found = "Reels";
                }
                n.recycle();
            }
            if (found != null) return found;
        }
        return null;
    }

    private void block(String what, long now) {
        lastBack = now;
        awaitingClose = true;
        performGlobalAction(GLOBAL_ACTION_BACK);
        SharedPreferences p = Prefs.get(this);
        p.edit().putInt(Prefs.BLOCK_COUNT, p.getInt(Prefs.BLOCK_COUNT, 0) + 1).apply();
        Toast.makeText(this, what + " blocked by Shorts Guard", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onInterrupt() {}
}
