package com.liquidglass.kb;

import android.app.Activity;
import android.content.Intent;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/** "Is LiquidGboard your keyboard?" notice with a fix-it button. Shown only while it is not. */
final class KeyboardStatus {
    private final Activity act;
    private final LinearLayout card;
    private final TextView text, button;

    KeyboardStatus(SettingsRows r) {
        act = r.act;
        SettingsTheme t = r.t;
        card = new LinearLayout(act);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(t.surface());
        card.setPadding(t.dp(SettingsTheme.S3), t.dp(SettingsTheme.S2), t.dp(SettingsTheme.S2), t.dp(SettingsTheme.S2));
        card.setMinimumHeight(t.dp(SettingsTheme.ROW_MIN));
        text = t.text(act, "", SettingsTheme.BODY, t.text, false);
        card.addView(text, new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        button = t.text(act, "Switch", SettingsTheme.SMALL, t.onAccent, true);
        button.setBackground(t.fill(t.accent));
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(t.dp(40));
        button.setPadding(t.dp(SettingsTheme.S3), 0, t.dp(SettingsTheme.S3), 0);
        button.setOnClickListener(v -> fix());
        card.addView(button, new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = t.dp(SettingsTheme.S3);
        r.page.addView(card, lp);
        refresh();
    }

    private boolean enabled() {
        try {
            for (InputMethodInfo i : act.getSystemService(InputMethodManager.class).getEnabledInputMethodList())
                if (act.getPackageName().equals(i.getPackageName())) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private boolean active() {
        try {
            String cur = Settings.Secure.getString(act.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            return cur != null && cur.startsWith(act.getPackageName() + "/");
        } catch (Throwable t) {
            return false;
        }
    }

    /** Call from onResume: the user may be back from the keyboard picker. */
    void refresh() {
        boolean active = active(), on = active || enabled();
        card.setVisibility(active ? View.GONE : View.VISIBLE);
        text.setText(on ? "Another keyboard is in use" : "LiquidGboard isn't turned on yet");
        button.setText(on ? "Switch" : "Turn on");
    }

    private void fix() {
        try {
            if (enabled()) act.getSystemService(InputMethodManager.class).showInputMethodPicker();
            else act.startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
        } catch (Throwable ignored) {}
    }
}
