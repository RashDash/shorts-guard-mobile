package com.shortsguard.app;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

/**
 * Watches YouTube, Instagram and common browsers. When a Shorts or Reels
 * player is on screen, it presses Back.
 *
 * Detection relies on the apps' internal view ids. Those can change when the
 * apps update, so several signals are checked for each app.
 */
public class BlockerService extends AccessibilityService {

    private static final String YT = "com.google.android.youtube";
    private static final String IG = "com.instagram.android";

    /** View ids that exist only while the YouTube Shorts player is showing. */
    private static final String[] YT_SHORTS_IDS = {
            "reel_recycler",
            "reel_player_page_container",
            "reel_watch_player",
            "reel_player_overlay_container",
            "reel_progress_bar",
            "reel_time_bar",
    };

    /** View ids that exist only while the Instagram Reels viewer is showing. */
    private static final String[] IG_REELS_IDS = {
            "clips_viewer_view_pager",
            "clips_viewer_container",
            "clips_video_container",
            "clips_swipe_refresh_container",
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

    private static final long CHECK_INTERVAL_MS = 250;
    private static final long BACK_COOLDOWN_MS = 700;

    private long lastCheck;
    private long lastBack;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        if (!Prefs.on(this, Prefs.MASTER)) return;

        long now = SystemClock.uptimeMillis();
        // Window changes are always checked; content updates are throttled.
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && now - lastCheck < CHECK_INTERVAL_MS) return;
        lastCheck = now;
        if (now - lastBack < BACK_COOLDOWN_MS) return;

        String pkg = event.getPackageName().toString();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        try {
            String what = null;
            if (YT.equals(pkg)) {
                if (Prefs.on(this, Prefs.YOUTUBE) && isYouTubeShorts(root)) what = "Shorts";
            } else if (IG.equals(pkg)) {
                if (Prefs.on(this, Prefs.INSTAGRAM) && isInstagramReels(root)) what = "Reels";
            } else if (Prefs.on(this, Prefs.BROWSER)) {
                what = browserShortForm(root);
            }
            if (what != null) block(what);
        } finally {
            root.recycle();
        }
    }

    private boolean isYouTubeShorts(AccessibilityNodeInfo root) {
        for (String id : YT_SHORTS_IDS) {
            if (hasVisible(root, YT + ":id/" + id)) return true;
        }
        // Fallback: the "Shorts" tab in the bottom bar is the selected one.
        return isTabSelected(root, "Shorts");
    }

    private boolean isInstagramReels(AccessibilityNodeInfo root) {
        for (String id : IG_REELS_IDS) {
            if (hasVisible(root, IG + ":id/" + id)) return true;
        }
        return isTabSelected(root, "Reels");
    }

    /** Returns "Shorts"/"Reels" if a browser's address bar shows such a page. */
    private String browserShortForm(AccessibilityNodeInfo root) {
        for (String id : URL_BAR_IDS) {
            List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
            if (nodes == null) continue;
            for (AccessibilityNodeInfo n : nodes) {
                CharSequence t = n.getText();
                n.recycle();
                if (t == null) continue;
                String url = t.toString().toLowerCase(Locale.ROOT);
                if (url.contains("youtube.com/shorts")) return "Shorts";
                if (url.contains("instagram.com/reel")) return "Reels";
            }
        }
        return null;
    }

    private static boolean hasVisible(AccessibilityNodeInfo root, String fullId) {
        List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(fullId);
        if (nodes == null || nodes.isEmpty()) return false;
        boolean visible = false;
        for (AccessibilityNodeInfo n : nodes) {
            if (n.isVisibleToUser()) visible = true;
            n.recycle();
        }
        return visible;
    }

    /** True when a bottom-bar tab whose label/description is {@code label} is selected. */
    private static boolean isTabSelected(AccessibilityNodeInfo root, String label) {
        List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(label);
        if (nodes == null) return false;
        boolean selected = false;
        for (AccessibilityNodeInfo n : nodes) {
            if (!selected && matchesLabel(n, label) && (n.isSelected() || parentSelected(n))) {
                selected = true;
            }
            n.recycle();
        }
        return selected;
    }

    private static boolean matchesLabel(AccessibilityNodeInfo n, String label) {
        CharSequence d = n.getContentDescription();
        CharSequence t = n.getText();
        return (d != null && d.toString().trim().equalsIgnoreCase(label))
                || (t != null && t.toString().trim().equalsIgnoreCase(label));
    }

    private static boolean parentSelected(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo p = n.getParent();
        if (p == null) return false;
        boolean s = p.isSelected();
        p.recycle();
        return s;
    }

    private void block(String what) {
        lastBack = SystemClock.uptimeMillis();
        performGlobalAction(GLOBAL_ACTION_BACK);
        SharedPreferences p = Prefs.get(this);
        p.edit().putInt(Prefs.BLOCK_COUNT, p.getInt(Prefs.BLOCK_COUNT, 0) + 1).apply();
        Toast.makeText(this, what + " blocked by Shorts Guard", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onInterrupt() {}
}
