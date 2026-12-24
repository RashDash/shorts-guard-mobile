package com.shortsguard.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws cards on top of Shorts in another app's screen.
 *
 * Each card looks like a thumbnail with the user's name on it and swallows
 * taps, so the Short underneath cannot be opened. Cards use
 * TYPE_ACCESSIBILITY_OVERLAY windows, which an enabled accessibility service
 * may add without the "display over other apps" permission.
 *
 * Cards are kept and moved in place rather than removed and added again, so
 * they do not flicker while the feed scrolls.
 */
final class Coverer {

    /** One area to cover. */
    static final class Area {
        final Rect bounds;

        Area(Rect bounds) {
            this.bounds = bounds;
        }
    }

    private static final int[] CARD_COLORS = {
            Color.parseColor("#3A1C71"), Color.parseColor("#D76D77")};

    private final Context context;
    private final WindowManager wm;
    private final List<Card> cards = new ArrayList<>();
    private final List<Rect> shown = new ArrayList<>();
    private String shownName = "";

    Coverer(Context serviceContext) {
        this.context = serviceContext;
        this.wm = (WindowManager) serviceContext.getSystemService(Context.WINDOW_SERVICE);
    }

    /** Shows exactly these areas with the given name, reusing cards where possible. */
    void show(List<Area> areas, String name) {
        if (sameAsShown(areas, name)) return;
        while (cards.size() > areas.size()) {
            removeView(cards.remove(cards.size() - 1).root);
        }
        for (int i = 0; i < areas.size(); i++) {
            Rect b = areas.get(i).bounds;
            WindowManager.LayoutParams lp = params(b);
            Card card;
            if (i < cards.size()) {
                card = cards.get(i);
                card.fill(name, b);
                wm.updateViewLayout(card.root, lp);
            } else {
                card = new Card();
                card.fill(name, b);
                wm.addView(card.root, lp);
                cards.add(card);
            }
        }
        shown.clear();
        for (Area a : areas) shown.add(new Rect(a.bounds));
        shownName = name;
    }

    /** Removes every card. */
    void clear() {
        for (Card c : cards) removeView(c.root);
        cards.clear();
        shown.clear();
    }

    boolean isShowing() {
        return !cards.isEmpty();
    }

    private boolean sameAsShown(List<Area> areas, String name) {
        if (areas.size() != shown.size() || !name.equals(shownName)) return false;
        for (int i = 0; i < areas.size(); i++) {
            if (!areas.get(i).bounds.equals(shown.get(i))) return false;
        }
        return true;
    }

    private WindowManager.LayoutParams params(Rect b) {
        // Touchable (no FLAG_NOT_TOUCHABLE): taps on the card never reach the Short.
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                b.width(), b.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = b.left;
        lp.y = b.top;
        return lp;
    }

    private void removeView(View v) {
        try {
            wm.removeView(v);
        } catch (RuntimeException ignored) {
            // Already gone.
        }
    }

    /** A thumbnail-like card: rounded gradient with the name and a small caption. */
    private final class Card {
        final LinearLayout root;
        final TextView name;
        final TextView caption;

        Card() {
            float dp = context.getResources().getDisplayMetrics().density;
            root = new LinearLayout(context);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER);
            int pad = (int) (6 * dp);
            root.setPadding(pad, pad, pad, pad);
            GradientDrawable bg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR, CARD_COLORS);
            bg.setCornerRadius(10 * dp);
            root.setBackground(bg);
            // Swallow taps and long presses so the Short underneath stays closed.
            root.setClickable(true);
            root.setLongClickable(true);
            root.setOnClickListener(v -> { });
            root.setOnLongClickListener(v -> true);

            name = new TextView(context);
            name.setTextColor(Color.WHITE);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            root.addView(name);

            caption = new TextView(context);
            caption.setTextColor(Color.parseColor("#DDFFFFFF"));
            caption.setGravity(Gravity.CENTER);
            caption.setText("Shorts blocked");
            root.addView(caption);
        }

        void fill(String text, Rect b) {
            float dp = context.getResources().getDisplayMetrics().density;
            float widthDp = b.width() / dp;
            float heightDp = b.height() / dp;
            name.setText(text);
            // Scale the name to the card: big on a Short tile, small on a tab button.
            float size = Math.max(10f, Math.min(28f, Math.min(widthDp / 5f, heightDp / 4f)));
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
            boolean roomForCaption = heightDp >= 90 && widthDp >= 70;
            caption.setVisibility(roomForCaption ? View.VISIBLE : View.GONE);
            caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        }
    }
}
