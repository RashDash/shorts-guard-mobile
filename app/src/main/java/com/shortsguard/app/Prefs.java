package com.shortsguard.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Small wrapper around the app's settings. */
final class Prefs {
    static final String MASTER = "master";
    static final String YOUTUBE = "youtube";
    static final String INSTAGRAM = "instagram";
    static final String BROWSER = "browser";
    static final String HIDE_SHELF = "hide_shelf";
    static final String BLOCK_COUNT = "block_count";
    static final String LAST_ERROR = "last_error";
    static final String COVER_NAME = "cover_name";
    static final String LAST_STATUS = "last_status";
    /** Name shown on the cards that cover Shorts. */
    static final String DEFAULT_COVER_NAME = "Lucky";

    private Prefs() {}

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences("shorts_guard", Context.MODE_PRIVATE);
    }

    static boolean on(Context c, String key) {
        return get(c).getBoolean(key, true);
    }

    static String coverName(Context c) {
        String name = get(c).getString(COVER_NAME, DEFAULT_COVER_NAME);
        return name == null || name.trim().isEmpty() ? DEFAULT_COVER_NAME : name.trim();
    }
}
