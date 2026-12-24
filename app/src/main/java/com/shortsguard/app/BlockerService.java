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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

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
 *
 * It also puts a card with the user's name over each Short in YouTube feeds
 * and over the Shorts tab in the bottom bar (see {@link Coverer}). Cards
 * swallow taps, so those Shorts cannot be opened.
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

    /**
     * View ids of the Shorts shelf in YouTube feeds. Filled in from a real
     * screen dump; the "Shorts" label search below is the fallback.
     */
    private static final String[] YT_SHELF_IDS = {};

    /** Part of the accessibility label YouTube gives each Short tile. */
    private static final String SHORT_TILE_LABEL = "play Short";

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

    private static final Set<String> TARGET_PACKAGES = new HashSet<>(Arrays.asList(
            YT, IG,
            "com.android.chrome", "com.brave.browser", "com.microsoft.emmx",
            "org.mozilla.firefox", "com.sec.android.app.sbrowser", "com.opera.browser"));

    private static final long CHECK_INTERVAL_MS = 250;
    /** Cards follow scrolling, so they are refreshed on every event. */
    private static final long COVER_INTERVAL_MS = 0;
    /** Give the app this long to react to Back before checking again. */
    private static final long BACK_COOLDOWN_MS = 1500;
    /** If one Back did not close the player, leave the screen alone this long. */
    private static final long PAUSE_AFTER_FAILED_BACK_MS = 10000;

    private long lastCheck;
    private long lastBack;
    /** True after Back was pressed and the player has not gone away since. */
    private boolean awaitingClose;
    private long pausedUntil;
    private long lastCover;
    private long lastStatus;
    /** What the last YouTube scan found, for the status line in the app. */
    private int seenTileLabels, seenHeadings;
    private boolean seenTab;
    private Coverer coverer;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        coverer = new Coverer(this);
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        if (coverer != null) coverer.clear();
        return super.onUnbind(intent);
    }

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
        String pkg = event.getPackageName().toString();
        boolean windowChanged = event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;

        if (!Prefs.on(this, Prefs.MASTER)) {
            clearCovers();
            return;
        }
        if (!TARGET_PACKAGES.contains(pkg)) {
            // Adding or moving our own cards raises window events from this
            // app. Those must not take the cards off again.
            if (getPackageName().equals(pkg)) return;
            // Another window changed: take the cards off only if YouTube is
            // no longer the app in front (not for the keyboard, the
            // notification shade and the like).
            if (windowChanged && !youTubeInFront()) clearCovers();
            return;
        }

        long now = SystemClock.uptimeMillis();
        boolean wantCovers = YT.equals(pkg)
                && Prefs.on(this, Prefs.YOUTUBE) && Prefs.on(this, Prefs.HIDE_SHELF);
        boolean coverDue = wantCovers && (windowChanged || now - lastCover >= COVER_INTERVAL_MS);
        boolean checkDue = now >= pausedUntil
                && (windowChanged || now - lastCheck >= CHECK_INTERVAL_MS)
                && now - lastBack >= BACK_COOLDOWN_MS;
        if (!coverDue && !checkDue) return;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        try {
            // The event may come from a window that is no longer in front.
            if (root.getPackageName() == null || !pkg.contentEquals(root.getPackageName())) {
                if (windowChanged && !YT.contentEquals(String.valueOf(root.getPackageName()))) {
                    clearCovers();
                }
                return;
            }
            if (!wantCovers) {
                clearCovers();
            } else if (coverDue) {
                lastCover = now;
                List<Coverer.Area> areas = findYouTubeShortsAreas(root);
                if (coverer != null) coverer.show(areas, Prefs.coverName(this));
                saveStatus(now, areas.size());
            }
            if (!checkDue) return;
            lastCheck = now;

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

    /** At most once a second, saves what the scan found so the app can show it. */
    private void saveStatus(long now, int cards) {
        if (now - lastStatus < 1000) return;
        lastStatus = now;
        String time = new java.text.SimpleDateFormat("HH:mm:ss", Locale.ROOT)
                .format(new java.util.Date());
        String status = "Last YouTube check " + time + ": "
                + seenTileLabels + " Short tiles by label, "
                + seenHeadings + " \"Shorts\" headings, "
                + "Shorts tab " + (seenTab ? "found" : "not found") + ", "
                + cards + " cards shown"
                + (coverer == null ? " (overlay not ready)" : "") + ".";
        Prefs.get(this).edit().putString(Prefs.LAST_STATUS, status).apply();
    }

    private boolean youTubeInFront() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        CharSequence p = root.getPackageName();
        root.recycle();
        return p != null && YT.contentEquals(p);
    }

    private void clearCovers() {
        if (coverer != null && coverer.isShowing()) coverer.clear();
    }

    /**
     * Finds every Short in YouTube that should get a card:
     * - each Short tile, found by its accessibility label (YouTube usually labels
     *   them "..., N views - play Short"), which works even after the
     *   shelf's "Shorts" heading has scrolled off screen;
     * - the tiles inside a shelf found by its "Shorts" heading (or, when no
     *   tile can be told apart, the shelf below the heading);
     * - the Shorts tab in the bottom bar.
     * The heading itself stays visible and lets touches through, so the
     * feed can still be scrolled from there.
     */
    private List<Coverer.Area> findYouTubeShortsAreas(AccessibilityNodeInfo root) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenW = dm.widthPixels, screenH = dm.heightPixels;
        int minShelfH = (int) (120 * dm.density);
        int minTileW = (int) (60 * dm.density), minTileH = (int) (80 * dm.density);
        List<Rect> rects = new ArrayList<>();
        Rect r = new Rect();
        seenTileLabels = 0;
        seenHeadings = 0;
        seenTab = false;

        // 1. Short tiles by their label.
        List<AccessibilityNodeInfo> tiles = root.findAccessibilityNodeInfosByText(SHORT_TILE_LABEL);
        if (tiles != null) {
            for (AccessibilityNodeInfo n : tiles) {
                if (n.isVisibleToUser()) {
                    n.getBoundsInScreen(r);
                    if (r.width() >= minTileW && r.height() >= minTileH
                            && r.height() < screenH * 0.75f) {
                        seenTileLabels++;
                        addRect(rects, new Rect(r));
                    }
                }
                n.recycle();
            }
        }

        // 2. Shelves by known id, 3. shelves by heading, 4. the bottom tab.
        List<Rect> shelves = new ArrayList<>();
        for (String id : YT_SHELF_IDS) {
            List<AccessibilityNodeInfo> nodes =
                    root.findAccessibilityNodeInfosByViewId(YT + ":id/" + id);
            if (nodes == null) continue;
            for (AccessibilityNodeInfo n : nodes) {
                if (n.isVisibleToUser()) {
                    n.getBoundsInScreen(r);
                    if (!r.isEmpty()) shelfTiles(n, new Rect(r), r.top, rects, minTileW);
                }
                n.recycle();
            }
        }
        List<AccessibilityNodeInfo> labels = root.findAccessibilityNodeInfosByText("Shorts");
        if (labels != null) {
            for (AccessibilityNodeInfo n : labels) {
                if (n.isVisibleToUser() && isExactly(n, "Shorts")) {
                    n.getBoundsInScreen(r);
                    boolean inBottomBar = r.top > screenH * 0.8f && r.height() < screenH * 0.15f;
                    if (inBottomBar) {
                        seenTab = true;
                        Rect tab = clickableAncestorBounds(n);
                        if (tab != null) addRect(rects, tab);
                    } else {
                        seenHeadings++;
                        int headingBottom = r.bottom;
                        AccessibilityNodeInfo shelf = shelfNode(n, screenW, screenH, minShelfH);
                        if (shelf != null) {
                            Rect sb = new Rect();
                            shelf.getBoundsInScreen(sb);
                            shelfTiles(shelf, sb, headingBottom, rects, minTileW);
                            shelf.recycle();
                        }
                    }
                }
                n.recycle();
            }
        }

        // Stable order (top to bottom, left to right) so cards are reused in place.
        rects.sort((a, b) -> a.top != b.top ? Integer.compare(a.top, b.top)
                : Integer.compare(a.left, b.left));
        List<Coverer.Area> areas = new ArrayList<>();
        for (Rect x : rects) areas.add(new Coverer.Area(x));
        return areas;
    }

    /**
     * Adds the Short tiles inside a shelf: its clickable descendants below the
     * heading that are tall like a tile. If none can be found and nothing
     * already covers the shelf, covers the whole shelf below the heading.
     */
    private static void shelfTiles(AccessibilityNodeInfo shelf, Rect shelfBounds, int headingBottom,
                                   List<Rect> rects, int minTileW) {
        Rect below = new Rect(shelfBounds);
        below.top = Math.max(below.top, headingBottom);
        if (below.height() <= 0) return;
        int minTileH = (int) (below.height() * 0.6f);

        List<Rect> found = new ArrayList<>();
        List<AccessibilityNodeInfo> queue = new ArrayList<>();
        List<Integer> depth = new ArrayList<>();
        for (int i = 0; i < shelf.getChildCount(); i++) {
            AccessibilityNodeInfo c = shelf.getChild(i);
            if (c != null) { queue.add(c); depth.add(1); }
        }
        Rect r = new Rect();
        int visited = 0;
        while (!queue.isEmpty()) {
            AccessibilityNodeInfo n = queue.remove(0);
            int d = depth.remove(0);
            visited++;
            n.getBoundsInScreen(r);
            boolean tile = n.isClickable() && n.isVisibleToUser()
                    && r.top >= below.top - 1 && r.width() >= minTileW && r.height() >= minTileH
                    && r.width() < shelfBounds.width() * 0.8f;
            if (tile) {
                Rect t = new Rect(r);
                if (t.intersect(below)) found.add(t);
            } else if (d < 6 && visited < 200) {
                for (int i = 0; i < n.getChildCount(); i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) { queue.add(c); depth.add(d + 1); }
                }
            }
            n.recycle();
        }
        for (AccessibilityNodeInfo n : queue) n.recycle();

        if (!found.isEmpty()) {
            for (Rect t : found) addRect(rects, t);
            return;
        }
        for (Rect x : rects) {
            if (Rect.intersects(x, below)) return; // tiles already covered by label
        }
        addRect(rects, below);
    }

    private static boolean isExactly(AccessibilityNodeInfo n, String label) {
        CharSequence d = n.getContentDescription();
        CharSequence t = n.getText();
        return (d != null && d.toString().trim().equalsIgnoreCase(label))
                || (t != null && t.toString().trim().equalsIgnoreCase(label));
    }

    /** Bounds of the node itself or its nearest clickable ancestor (the tab button). */
    private static Rect clickableAncestorBounds(AccessibilityNodeInfo node) {
        Rect r = new Rect();
        if (node.isClickable()) {
            node.getBoundsInScreen(r);
            return r;
        }
        AccessibilityNodeInfo cur = node.getParent();
        for (int i = 0; i < 3 && cur != null; i++) {
            if (cur.isClickable()) {
                cur.getBoundsInScreen(r);
                cur.recycle();
                return r;
            }
            AccessibilityNodeInfo next = cur.getParent();
            cur.recycle();
            cur = next;
        }
        if (cur != null) cur.recycle();
        node.getBoundsInScreen(r);
        return r;
    }

    /** Nearest ancestor that spans the screen's width and looks like a shelf (caller recycles). */
    private static AccessibilityNodeInfo shelfNode(AccessibilityNodeInfo node, int screenW,
                                                   int screenH, int minShelfH) {
        Rect r = new Rect();
        AccessibilityNodeInfo cur = node.getParent();
        for (int i = 0; i < 10 && cur != null; i++) {
            cur.getBoundsInScreen(r);
            if (r.height() > screenH * 0.75f) break; // reached the whole feed: give up
            if (r.width() >= screenW * 0.9f && r.height() >= minShelfH) return cur;
            AccessibilityNodeInfo next = cur.getParent();
            cur.recycle();
            cur = next;
        }
        if (cur != null) cur.recycle();
        return null;
    }

    /** Adds a rectangle unless it is already inside one that is listed. */
    private static void addRect(List<Rect> rects, Rect r) {
        for (Rect x : rects) {
            if (x.contains(r)) return;
        }
        rects.add(r);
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
