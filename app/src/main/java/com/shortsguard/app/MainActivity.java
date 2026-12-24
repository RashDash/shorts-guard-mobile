package com.shortsguard.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;

public class MainActivity extends Activity {

    private TextView status;
    private TextView counter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        status = findViewById(R.id.status);
        counter = findViewById(R.id.counter);

        findViewById(R.id.open_settings).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        bind(R.id.switch_master, Prefs.MASTER);
        bind(R.id.switch_youtube, Prefs.YOUTUBE);
        bind(R.id.switch_hide_shelf, Prefs.HIDE_SHELF);
        bind(R.id.switch_instagram, Prefs.INSTAGRAM);
        bind(R.id.switch_browser, Prefs.BROWSER);

        EditText name = findViewById(R.id.cover_name);
        name.setText(Prefs.coverName(this));
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                Prefs.get(MainActivity.this).edit()
                        .putString(Prefs.COVER_NAME, s.toString()).apply();
            }
        });
    }

    private void bind(int viewId, String key) {
        Switch s = findViewById(viewId);
        s.setChecked(Prefs.on(this, key));
        s.setOnCheckedChangeListener((b, checked) ->
                Prefs.get(this).edit().putBoolean(key, checked).apply());
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean enabled = isServiceEnabled();
        if (enabled) {
            status.setText("Accessibility service is ON. Shorts Guard is active.");
            status.setBackgroundColor(Color.parseColor("#E8F5E9"));
        } else {
            status.setText("Accessibility service is OFF. Tap the button below, open "
                    + "\"Shorts Guard blocker\" (it may be under Installed apps / Downloaded apps) "
                    + "and switch it on.");
            status.setBackgroundColor(Color.parseColor("#FFEBEE"));
        }
        findViewById(R.id.open_settings).setVisibility(enabled ? android.view.View.GONE
                : android.view.View.VISIBLE);
        String text = "Blocked so far: " + Prefs.get(this).getInt(Prefs.BLOCK_COUNT, 0);
        String error = Prefs.get(this).getString(Prefs.LAST_ERROR, null);
        if (error != null) text += "\n\nLast problem the blocker hit (it kept running): " + error;
        String status = Prefs.get(this).getString(Prefs.LAST_STATUS, null);
        text += "\n\n" + (status != null ? status
                : "No YouTube check yet. Open YouTube with the blocker on, then come back here.");
        counter.setText(text);
    }

    private boolean isServiceEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName me = new ComponentName(this, BlockerService.class);
        TextUtils.SimpleStringSplitter split = new TextUtils.SimpleStringSplitter(':');
        split.setString(enabled);
        for (String s : split) {
            ComponentName c = ComponentName.unflattenFromString(s);
            if (me.equals(c)) return true;
        }
        return false;
    }
}
