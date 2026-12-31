package com.liquidglass.kb;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * LiquidGboard settings host: the "Mods" home and its sub-pages. This class only provides the window,
 * the header and the scrolling column; every page is built by its own file (ModsHome, GlassPage, FeelPage,
 * AiPage, HiddenPage, LongEditPage, AboutPage) from the rows in {@link SettingsRows}.
 *
 * Pages are chosen by the "section" extra (Gboard's settings list uses "ai"): none = the Mods home.
 */
public class SettingsActivity extends Activity {
    static final String VERSION = "1.11";

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private PageRoot root;
    private KeyboardStatus status;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        HonorGlass.forceUniversal = Prefs.b(this, Prefs.UNIVERSAL);     // no keyboard may have opened in this process yet: the wrong look's options showed
        L.init(this);
        final SettingsTheme t = new SettingsTheme(this);

        String page = getIntent() != null ? getIntent().getStringExtra("section") : null;
        String title, subtitle;
        switch (page == null ? "" : page) {
            case "glass": title = "Glass options"; subtitle = "How the keyboard looks and how much it bends light."; break;
            case "feel": title = "Haptic options"; subtitle = "How each key feels under your finger."; break;
            case "ai": title = "Rambler and AI"; subtitle = "Voice typing and Google's AI Writing Tools, unlocked in Gboard."; break;
            case "hidden": title = "Hidden Gboard settings"; subtitle = "Switch on what is already inside Gboard."; break;
            case "longedit": title = "Editing shortcuts"; subtitle = "Long-press a letter to select, copy, cut, paste or undo."; break;
            case "support": title = "About"; subtitle = "LiquidGboard " + VERSION; break;
            default: title = "Mods"; subtitle = "LiquidGboard: glass, haptics, Rambler and more"; page = null;
        }

        final PageRoot root = this.root = new PageRoot(this, t.bg);

        // the scrolling column, no wider than MAX_WIDTH on big screens
        final ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                Math.min(getResources().getDisplayMetrics().widthPixels, t.dp(SettingsTheme.MAX_WIDTH)), WRAP);
        clp.gravity = Gravity.CENTER_HORIZONTAL;
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(t.dp(SettingsTheme.S3), 0, t.dp(SettingsTheme.S3), 0);
        scroll.addView(col, clp);
        root.addView(scroll, new FrameLayout.LayoutParams(MATCH, MATCH));

        // header
        if (page != null) {
            ImageView back = new ImageView(this);
            back.setImageDrawable(new SettingsIcons(SettingsIcons.BACK, t.text));
            back.setPadding(t.dp(SettingsTheme.S2), t.dp(SettingsTheme.S2), t.dp(SettingsTheme.S2), t.dp(SettingsTheme.S2));
            back.setForeground(t.rowRipple());
            back.setContentDescription("Back");
            back.setOnClickListener(v -> finish());
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(t.dp(48), t.dp(48));
            blp.topMargin = t.dp(SettingsTheme.S2);
            blp.leftMargin = -t.dp(SettingsTheme.S2);
            col.addView(back, blp);
        }
        TextView h = t.text(this, title, SettingsTheme.TITLE, t.text, true);
        h.setPadding(t.dp(SettingsTheme.S3), t.dp(page == null ? SettingsTheme.S5 : SettingsTheme.S1), t.dp(SettingsTheme.S3), 0);
        col.addView(h);
        TextView sub = t.text(this, subtitle, SettingsTheme.SMALL, t.sub, false);
        sub.setPadding(t.dp(SettingsTheme.S3), t.dp(SettingsTheme.S1), t.dp(SettingsTheme.S3), 0);
        col.addView(sub);

        // the page itself
        SettingsRows rows = new SettingsRows(this, t, col);
        if (page == null) status = ModsHome.build(rows);
        else switch (page) {
            case "glass": GlassPage.build(rows); break;
            case "feel": FeelPage.build(rows); break;
            case "ai": AiPage.build(rows); break;
            case "hidden": HiddenPage.build(rows); break;
            case "longedit": LongEditPage.build(rows); break;
            default: AboutPage.build(rows);
        }
        View end = new View(this);
        col.addView(end, new LinearLayout.LayoutParams(MATCH, t.dp(SettingsTheme.S5)));

        // edge to edge: content starts below the status bar and ends above the navigation bar / keyboard
        root.setOnApplyWindowInsetsListener((v, in) -> {
            int l, tp, r, bt;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                l = i.left; tp = i.top; r = i.right; bt = i.bottom;
            } else {
                l = in.getSystemWindowInsetLeft(); tp = in.getSystemWindowInsetTop();
                r = in.getSystemWindowInsetRight(); bt = in.getSystemWindowInsetBottom();
            }
            scroll.setPadding(l, tp, r, bt);
            return in;
        });
        setContentView(root);

        Window w = getWindow();
        w.setStatusBarColor(0x00000000);
        w.setNavigationBarColor(0x00000000);
        w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            w.getInsetsController().setSystemBarsAppearance(t.dark ? 0 : light, light);   // dark icons on light backgrounds
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        OwnPage.open(root);
        if (status != null) status.refresh();   // back from the keyboard picker / settings
    }

    @Override protected void onPause() {
        OwnPage.closed(root);
        super.onPause();
    }
}
