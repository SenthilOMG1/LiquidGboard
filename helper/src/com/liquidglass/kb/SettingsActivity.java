package com.liquidglass.kb;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** LiquidGboard settings: glass material and Honor haptics. Changes apply to the keyboard live. */
public class SettingsActivity extends Activity {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int FRAME_MS = 33;   // background animation capped at ~30fps

    private SharedPreferences sp;
    private boolean dark;
    private float dp;
    private int fg, sub, cardFill, fill, accent, bg;
    private LinearLayout list;
    private BlobView blobs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        L.init(this);
        sp = Prefs.get(this);
        dark = Glass.dark(this);
        dp = getResources().getDisplayMetrics().density;
        fg = dark ? 0xfff2f3f7 : 0xff15171c;
        sub = dark ? 0xb3f2f3f7 : 0xb315171c;
        cardFill = dark ? 0x551d2027 : 0x80ffffff;   // translucent; used only when Honor glass is missing
        fill = dark ? 0x33ffffff : 0x14000000;       // unselected pill buttons
        accent = 0xff3f7cff;
        bg = dark ? 0xff0b0d12 : 0xfff1f3f7;

        // Root: animated colour blobs underneath, scrolling settings list on top
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bg);
        blobs = new BlobView(this, dark, bg);
        root.addView(blobs, new FrameLayout.LayoutParams(MATCH, MATCH));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(MATCH, WRAP));
        root.addView(scroll, new FrameLayout.LayoutParams(MATCH, MATCH));

        // Edge-to-edge: pad the list so content starts below the status bar and ends above the nav bar
        final int pad = (int) (16 * dp);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            list.setPadding(pad + in.getSystemWindowInsetLeft(), pad + in.getSystemWindowInsetTop(),
                    pad + in.getSystemWindowInsetRight(), (int) (40 * dp) + in.getSystemWindowInsetBottom());
            return in;
        });
        setContentView(root);

        Window w = getWindow();
        w.setStatusBarColor(0x00000000);
        w.setNavigationBarColor(0x00000000);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            // dark text icons on light backgrounds, light icons on dark
            w.getInsetsController().setSystemBarsAppearance(dark ? 0 : light, light);
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }

        // dedicated "Rambler & AI" page when opened from that entry (or the link below)
        String page = getIntent() != null ? getIntent().getStringExtra("section") : null;
        boolean aiPage = "ai".equals(page), supportPage = "support".equals(page);
        TextView title = label(aiPage ? "Rambler & AI" : supportPage ? "Support" : "LiquidGboard", 34, fg, true);
        title.setPadding(0, (int) (20 * dp), 0, 0);
        list.addView(title);
        TextView subtitle = label(aiPage ? "Gboard's next-gen voice typing and Google AI Writing Tools."
                : supportPage ? "Found a bug or have an idea? We read everything."
                : "MagicOS liquid glass and Honor haptics for your keyboard. Changes apply live.", 15, sub, false);
        subtitle.setPadding(0, (int) (6 * dp), 0, (int) (4 * dp));
        list.addView(subtitle);
        if (aiPage) {
            buildAi();
            credits();
            return;
        }
        if (supportPage) {
            buildSupport();
            credits();
            return;
        }

        section("Glass");
        LinearLayout g = glassCard();
        if (HonorGlass.available()) toggle(g, Prefs.FOLLOW_SYSTEM, "Follow system transparency",
                "Uses Settings > Display > Transparency: the same slider and liquid/frosted choice as the rest of MagicOS. Now: "
                        + SystemGlass.describe(this));
        toggle(g, Prefs.GLASS_ON, "Liquid glass keyboard", null);
        if (HonorGlass.available()) toggle(g, Prefs.ADAPT_COLOR, "Adaptive key labels", "Letters turn black over bright apps and white over dark ones; the glass stays clear");
        if (HonorGlass.available()) toggle(g, Prefs.WINDOW_BLUR, "Window blur", "A real blur behind the whole keyboard, shaped to the glass");
        toggle(g, Prefs.SWIPE_DISMISS, "Swipe down to hide", "Swipe down on the suggestion bar to put the keyboard away");
        toggle(g, Prefs.EDIT_SHORTCUTS, "Editing shortcuts", "Press the globe key and slide to A (select all), Z (undo), X (cut), C (copy) or V (paste)");
        toggle(g, Prefs.HIDE_SPACE_LABEL, "Clean space bar", "Hide the language name (\"English\") on the space bar");
        if (HonorGlass.available() || Prefs.b(this, Prefs.UNIVERSAL)) {
            toggle(g, Prefs.UNIVERSAL, "Preview universal glass", "See LiquidGboard the way phones without MagicOS 11 do (vivo, OPPO, Samsung, Pixel). Restart the keyboard after switching");
        }
        toggle(g, Prefs.SMART_CLIP, "Smart clipboard chips", "Copied codes, numbers and links float up as a glass chip to paste");
        toggle(g, Prefs.KEY_GLASS, "Glass keys", "Every key is its own lens");
        toggle(g, Prefs.POPUP_GLASS, "Glass popups", "Key previews and accent pickers");
        slider(g, Prefs.REFRACTION, "Refraction", "How strongly the keys bend what's behind them");
        slider(g, Prefs.THICKNESS, "Thickness", null);
        slider(g, Prefs.DEPTH, "Depth", null);
        slider(g, Prefs.DISPERSION, "Dispersion", "Rainbow fringe at the edges");
        slider(g, Prefs.FROST, "Frost", "Blur of the app behind");
        slider(g, Prefs.TINT, "Tint", "Darkens or whitens the glass so letters stay readable");
        slider(g, Prefs.EDGE, "Edge light", null);
        slider(g, Prefs.JELLY, "Press squish", "How much a key gives when you press it");
        addCard(g);

        section("Gboard features");
        LinearLayout hf = glassCard();
        toggle(hf, Prefs.GRAMMAR, "Grammar check", "Underlines grammar mistakes as you type, with suggestions");
        toggle(hf, Prefs.SMART_COMPOSE, "Smart Compose", "Inline word and phrase predictions; swipe or tap space to accept");
        toggle(hf, Prefs.AUTOFILL, "Inline autofill", "Passwords, addresses and cards from your autofill service as suggestion chips");
        toggle(hf, Prefs.BT_MIC, "Bluetooth microphone", "Adds Voice typing → Use Bluetooth microphone");
        toggle(hf, Prefs.CLOSE_PROACTIVE, "Close proactive suggestions", "A close button on the proactive suggestions bar");
        toggle(hf, Prefs.SPLIT, "Split keyboard", "Gboard's split layout (large screens / landscape)");
        toggle(hf, Prefs.CLIP_HISTORY, "Longer clipboard history",
                "Unlocks Gboard's \"Keep clipboard history for\" setting (Gboard settings > Clipboard): keep clips longer than 1 hour");
        hf.addView(label("Restart the keyboard after changing these (Rambler & AI → Restart keyboard).", 13, sub, false));
        addCard(hf);

        section("Rambler & AI");
        LinearLayout ai = glassCard();
        action(ai, "Rambler & AI  →", "Voice typing, AI Writing Tools, engine and languages", v ->
                startActivity(new android.content.Intent(this, SettingsActivity.class).putExtra("section", "ai")));
        addCard(ai);

        section("Haptics");
        LinearLayout h = glassCard();
        toggle(h, Prefs.HAPTICS_ON, "Honor haptics", "Plays through MagicOS's haptic engine. Gboard's own vibration setting must be on. \"Honor\" feel = the exact clicks Honor's keyboards use, strength follows system Settings > Sounds & vibration.");
        slider(h, Prefs.STRENGTH, "Strength", null);
        styles(h);
        toggle(h, Prefs.HAPTIC_RELEASE, "Release click", "A lighter click when your finger lifts, so each key goes in and out");
        toggle(h, Prefs.HAPTIC_SPACE, "Space bar", null);
        toggle(h, Prefs.HAPTIC_DELETE, "Delete", null);
        toggle(h, Prefs.HAPTIC_ENTER, "Enter", null);
        tests(h);
        addCard(h);

        section("Try it");
        LinearLayout t = glassCard();
        EditText e = new EditText(this);
        e.setHint("Type here to feel it");
        e.setTextColor(fg);
        e.setHintTextColor(sub);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setMinLines(3);
        GradientDrawable field = new GradientDrawable();
        field.setCornerRadius(18 * dp);
        field.setColor(fill);
        e.setBackground(field);
        int ip = (int) (14 * dp);
        e.setPadding(ip, ip, ip, ip);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(MATCH, WRAP);
        elp.setMargins(0, (int) (10 * dp), 0, (int) (10 * dp));
        t.addView(e, elp);
        addCard(t);

        section("Support");
        LinearLayout sp = glassCard();
        action(sp, "Support & about  →", "Report a bug, share a log, version and credits", v ->
                startActivity(new android.content.Intent(this, SettingsActivity.class).putExtra("section", "support")));
        action(sp, "Buy me a coffee  ☕", "Free and open source. Support it on Ko-fi", v -> open(KOFI));
        addCard(sp);
        credits();
    }

    static final String VERSION = "0.87";
    private static final String REPO = "https://github.com/SenthilOMG1/LiquidGboard";
    private static final String KOFI = "https://ko-fi.com/senthil27";

    /** Footer on every page. */
    private void credits() {
        TextView c = label("LiquidGboard " + VERSION + "\nMade with 💜 by Senthil & Miya", 13, sub, false);
        c.setGravity(android.view.Gravity.CENTER);
        c.setPadding(0, (int) (28 * dp), 0, (int) (36 * dp));
        list.addView(c);
    }

    private void buildSupport() {
        section("Get help");
        LinearLayout h = glassCard();
        action(h, "Report a bug", "Opens GitHub issues. Add the device info below and a screenshot.", v -> open(REPO + "/issues/new"));
        action(h, "Copy device info", "Version, phone model and Android build. Nothing personal.", v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("LiquidGboard device info", deviceInfo()));
            android.widget.Toast.makeText(this, "Device info copied", android.widget.Toast.LENGTH_SHORT).show();
        });
        action(h, "Share glass log", "The keyboard's glass/haptics log (never contains what you type). You pick where it goes.", v -> shareLog());
        action(h, "Project page", "Source, releases and how to patch your own Gboard", v -> open(REPO));
        action(h, "Buy me a coffee  ☕", "LiquidGboard is free. If it made your phone feel nicer, support it on Ko-fi", v -> open(KOFI));
        addCard(h);

        section("About");
        LinearLayout a = glassCard();
        a.addView(label("LiquidGboard " + VERSION, 16, fg, true));
        a.addView(label("Honor MagicOS liquid glass, Honor haptics, Rambler and AI Writing Tools for Gboard.\n\n"
                + "Unofficial project. Not affiliated with Google or Honor. Gboard is a trademark of Google LLC; "
                + "MagicOS and Liquid Glass are Honor's.\n\n"
                + "Made by Senthil & Miya.", 13, sub, false));
        addCard(a);
    }

    private void open(String url) {
        try {
            startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) {}
    }

    private String deviceInfo() {
        String gboard = "?";
        try { gboard = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable ignored) {}
        return "LiquidGboard " + VERSION + "\n"
                + "Built from Gboard " + gboard + "\n"
                + "Device " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + "\n"
                + "Android " + android.os.Build.VERSION.RELEASE + " (SDK " + android.os.Build.VERSION.SDK_INT + ")\n"
                + "Build " + android.os.Build.DISPLAY + "\n"
                + "Honor glass " + HonorGlass.available();
    }

    private void shareLog() {
        String text = deviceInfo() + "\n\n";
        try {
            java.io.File f = new java.io.File(getExternalFilesDir(null), "lkb.log");
            if (f.exists()) {
                long len = f.length(), skip = Math.max(0, len - 200 * 1024);   // last 200 KB fits a share intent
                try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
                    r.seek(skip);
                    byte[] b = new byte[(int) (len - skip)];
                    r.readFully(b);
                    text += new String(b, java.nio.charset.StandardCharsets.UTF_8);
                }
            } else {
                text += "(no log yet: use the keyboard first)";
            }
        } catch (Throwable t) {
            text += "(log unreadable: " + t.getClass().getSimpleName() + ")";
        }
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_SUBJECT, "LiquidGboard log")
                .putExtra(android.content.Intent.EXTRA_TEXT, text);
        startActivity(android.content.Intent.createChooser(i, "Share LiquidGboard log"));
    }

    @Override protected void onResume() {
        super.onResume();
        blobs.setRunning(true);
    }

    @Override protected void onPause() {
        blobs.setRunning(false);   // no redraws while the settings screen is in the background
        super.onPause();
    }

    private TextView label(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    /** Rambler voice + AI Writing Tools: LiquidGboard's own advanced settings (no PixelBoard needed). */
    private void buildAi() {
        section("Voice typing");
        LinearLayout r = glassCard();
        toggle(r, Prefs.RAMBLER, "Rambler voice typing",
                "Gboard's next-gen voice typing: automatic punctuation and spoken edits (\"make this more formal\", \"delete the last sentence\").");
        toggle(r, Prefs.RAMBLER_PRO, "Rambler Pro",
                "Gboard's hidden Rambler extras: custom instructions, Rambler dictionary, saved-word biasing, stop on silence, floating Rambler toolbar at the cursor and the gradient listening animation. Find them in Gboard settings → Voice typing → Rambler.");
        action(r, "Offline speech languages", "Download voice-typing languages so dictation also works without internet", v -> openSpeechLanguages());
        action(r, "Open Gboard voice settings", "Rambler custom instructions and dictionary live here", v -> openGboardSettings());
        addCard(r);

        section("AI Writing Tools");
        LinearLayout a = glassCard();
        toggle(a, Prefs.AI_TOOLS, "AI Writing Tools",
                "Proofread, rewrite and change tone from the toolbar (✨). Selected text is processed by Google's AI.");
        toggle(a, Prefs.AI_ALL_LANGS, "Writing Tools in every language", "Don't limit AI Writing Tools to Google's supported languages");
        a.addView(label("AI engine", 16, fg, false));
        choice(a, Prefs.AI_BACKEND, new String[]{"On-device (AICore)", "Google cloud"});
        a.addView(label(aiStatus(), 13, sub, false));
        action(a, "Restart keyboard", "Apply Rambler / AI changes now", v -> {
            android.widget.Toast.makeText(this, "Restarting keyboard…", android.widget.Toast.LENGTH_SHORT).show();
            v.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 400); // IME restarts by itself
        });
        addCard(a);
    }

    private void openGboardSettings() {
        try {
            startActivity(new android.content.Intent().setClassName(getPackageName(),
                    "com.google.android.apps.inputmethod.latin.preference.SettingsActivity").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) {}
    }

    private String aiStatus() {
        try {
            getPackageManager().getPackageInfo("com.google.android.aicore", 0);
            return "Google AICore is installed: on-device AI available (first use may download the model).";
        } catch (Throwable t) {
            return "Google AICore is not installed: on-device AI is unavailable, use Google cloud.";
        }
    }

    private void openSpeechLanguages() {
        android.content.Intent[] tries = {
                new android.content.Intent().setClassName("com.google.android.tts",
                        "com.google.android.apps.speech.tts.googletts.settings.asr.voiceime.ui.VoiceImeSettingsActivity"),
                new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:com.google.android.tts")),
                new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.tts"))};
        for (android.content.Intent i : tries) {
            try { startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); return; } catch (Throwable ignored) {}
        }
    }

    /** A tappable row: title + summary. */
    private void action(LinearLayout parent, String title, String summary, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, (int) (12 * dp), 0, (int) (12 * dp));
        row.addView(label(title, 16, accent, false));
        if (summary != null) row.addView(label(summary, 13, sub, false));
        row.setOnClickListener(l);
        android.util.TypedValue tv = new android.util.TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) row.setBackgroundResource(tv.resourceId);
        parent.addView(row);
    }

    /** Segmented choice stored as an int pref. */
    private void choice(LinearLayout parent, final String key, String[] options) {
        final LinearLayout row = new LinearLayout(this);
        row.setPadding(0, (int) (6 * dp), 0, (int) (10 * dp));
        final TextView[] bs = new TextView[options.length];
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            TextView b = label(options[i], 14, fg, false);
            b.setGravity(android.view.Gravity.CENTER);
            b.setOnClickListener(v -> {
                Prefs.get(this).edit().putInt(key, idx).apply();
                paintChoice(bs, idx);
            });
            bs[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (44 * dp), 1f);
            lp.setMargins((int) (3 * dp), 0, (int) (3 * dp), 0);
            row.addView(b, lp);
        }
        paintChoice(bs, Prefs.i(this, key));
        parent.addView(row);
    }

    private void paintChoice(TextView[] bs, int sel) {
        for (int i = 0; i < bs.length; i++) {
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(22 * dp);
            d.setColor(i == sel ? accent : (dark ? 0x33ffffff : 0x22000000));
            bs[i].setBackground(d);
            bs[i].setTextColor(i == sel ? 0xffffffff : fg);
        }
    }

    private void section(String s) {
        TextView t = label(s.toUpperCase(), 13, accent, true);
        t.setLetterSpacing(0.08f);
        t.setPadding((int) (8 * dp), (int) (22 * dp), 0, (int) (8 * dp));
        list.addView(t);
    }

    /** Empty card container; its glass is applied by {@link #addCard} once it has a size. */
    private LinearLayout glassCard() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * dp);
        c.setPadding(p, (int) (6 * dp), p, (int) (6 * dp));
        return c;
    }

    private void addCard(LinearLayout c) {
        final float radius = 28 * dp;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = (int) (14 * dp);
        list.addView(c, lp);
        c.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l == or - ol && b - t == ob - ot) return;   // only when the size really changed
            // real MagicOS glass; if the material is missing or refuses, fall back to a flat tint
            boolean ok = HonorGlass.available()
                    && HonorGlass.apply(v, HonorGlass.Kind.PANEL, null, radius, dark, 0, 0, -1);
            if (!ok) {
                GradientDrawable d = new GradientDrawable();
                d.setCornerRadius(radius);
                d.setColor(cardFill);
                d.setStroke((int) dp, dark ? 0x33ffffff : 0x66ffffff);
                v.setBackground(d);
            }
        });
    }

    private void toggle(LinearLayout parent, final String key, String title, String summary) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (12 * dp), 0, (int) (12 * dp));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(label(title, 16, fg, false));
        if (summary != null) labels.addView(label(summary, 13, sub, false));
        row.addView(labels, new LinearLayout.LayoutParams(0, WRAP, 1f));
        final Switch sw = new Switch(this);
        sw.setChecked(sp.getBoolean(key, Prefs.defBool(key)));
        sw.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{0xffffffff, dark ? 0xffcfd3dc : 0xffffffff}));
        sw.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{accent, dark ? 0x59ffffff : 0x59000000}));
        sw.setOnCheckedChangeListener((b, on) -> {
            if (Prefs.UNIVERSAL.equals(key)) {
                // every key is rebuilt on the other glass path: restart the keyboard (same process)
                sp.edit().putBoolean(key, on).commit();
                b.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 400);
            } else {
                sp.edit().putBoolean(key, on).apply();
            }
        });
        row.setOnClickListener(v -> sw.toggle());
        row.addView(sw);
        parent.addView(row);
    }

    private void slider(LinearLayout parent, final String key, String title, String summary) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, (int) (10 * dp), 0, (int) (6 * dp));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.addView(label(title, 16, fg, false), new LinearLayout.LayoutParams(0, WRAP, 1f));
        final TextView val = label("", 14, sub, false);
        top.addView(val);
        box.addView(top);
        if (summary != null) box.addView(label(summary, 13, sub, false));
        SeekBar s = new SeekBar(this);
        s.setMax(100);
        int v0 = sp.getInt(key, Prefs.defInt(key));
        s.setProgress(v0);
        val.setText(String.valueOf(v0));
        s.setProgressTintList(ColorStateList.valueOf(accent));
        s.setThumbTintList(ColorStateList.valueOf(accent));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                val.setText(String.valueOf(p));
                if (user && key.equals(Prefs.STRENGTH) && p % 10 == 0) {
                    sp.edit().putInt(key, p).apply();
                    Haptics.preview(SettingsActivity.this, "key");
                }
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {
                sp.edit().putInt(key, b.getProgress()).apply();
                if (key.equals(Prefs.STRENGTH)) Haptics.preview(SettingsActivity.this, "key");
            }
        });
        box.addView(s);
        parent.addView(box);
    }

    /** The five Honor haptic "Feel" presets; each writes Prefs.STYLE 0..4. */
    private void styles(LinearLayout parent) {
        parent.addView(padded(label("Feel", 16, fg, false)));
        final String[] names = {"Honor", "Crisp", "Soft", "Deep", "Light"};
        final LinearLayout row = new LinearLayout(this);
        row.setPadding(0, (int) (4 * dp), 0, (int) (10 * dp));
        final Button[] bs = new Button[names.length];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            Button b = pillButton(names[i]);
            b.setOnClickListener(v -> {
                sp.edit().putInt(Prefs.STYLE, idx).apply();
                paintStyles(bs, idx);
                Haptics.preview(this, "key");
                v.postDelayed(() -> Haptics.preview(this, "out"), 110);
            });
            bs[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (44 * dp), 1f);
            lp.setMargins((int) (3 * dp), 0, (int) (3 * dp), 0);
            row.addView(b, lp);
        }
        paintStyles(bs, sp.getInt(Prefs.STYLE, 0));
        parent.addView(row);
    }

    private void paintStyles(Button[] bs, int sel) {
        for (int i = 0; i < bs.length; i++) {
            bs[i].setBackground(pill(i == sel ? accent : fill));
            bs[i].setTextColor(i == sel ? Color.WHITE : fg);
        }
    }

    /** Test pads: "press" on touch down, "out" on lift when the release click is enabled. */
    private void tests(LinearLayout parent) {
        parent.addView(padded(label("Test", 16, fg, false)));
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, (int) (4 * dp), 0, (int) (12 * dp));
        String[][] t = {{"Key", "key"}, {"Space", "space"}, {"Delete", "delete"}, {"Enter", "enter"}};
        for (String[] x : t) {
            Button b = pillButton(x[0]);
            b.setBackground(pill(fill));
            b.setTextColor(fg);
            final String which = x[1];
            // in on touch down, out on lift: the same two-stage click as the keyboard
            b.setOnTouchListener((v, ev) -> {
                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) Haptics.preview(this, which);
                else if (ev.getActionMasked() == MotionEvent.ACTION_UP && Prefs.b(this, Prefs.HAPTIC_RELEASE))
                    Haptics.preview(this, "out");
                return false;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (44 * dp), 1f);
            lp.setMargins((int) (3 * dp), 0, (int) (3 * dp), 0);
            row.addView(b, lp);
        }
        parent.addView(row);
    }

    private Button pillButton(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding((int) (4 * dp), 0, (int) (4 * dp), 0);
        b.setStateListAnimator(null);   // no Material elevation shadow on the glass
        return b;
    }

    /** Rounded pill (radius = half of the 44dp height) with a ripple on touch. */
    private Drawable pill(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(22 * dp);
        d.setColor(color);
        return new RippleDrawable(ColorStateList.valueOf(0x40ffffff), d, null);
    }

    private View padded(View v) {
        v.setPadding(0, (int) (12 * dp), 0, 0);
        return v;
    }

    /**
     * Slow, blurred colour blobs behind the settings so the glass has something to refract.
     * Each blob is a radial gradient fading to transparent, drawn at most ~30 times a second
     * and only while the activity is resumed.
     */
    static final class BlobView extends View {
        private static final int[] DARK_COLS = {0xff3f7cff, 0xffa35cff, 0xff20c7b0, 0xffff5f8f, 0xffffa23f};
        private static final int[] LIGHT_COLS = {0xff6fa0ff, 0xffc39bff, 0xff7fe3d2, 0xffff9fbf, 0xffffd08a};
        private static final float[] SPEED = {0.11f, 0.08f, 0.13f, 0.09f, 0.07f};
        private static final float[] PHASE = {0f, 1.7f, 3.1f, 4.4f, 5.2f};

        private final int base;
        private final Shader[] shaders = new Shader[DARK_COLS.length];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix m = new Matrix();
        private final long t0 = SystemClock.uptimeMillis();

        BlobView(Context c, boolean dark, int base) {
            super(c);
            this.base = base;
            int[] cols = dark ? DARK_COLS : LIGHT_COLS;
            int a = dark ? 150 : 190;
            for (int i = 0; i < cols.length; i++) {
                int rgb = cols[i] & 0xffffff;
                // unit-radius gradient; each frame scales it via setLocalMatrix (no allocations per frame)
                shaders[i] = new RadialGradient(0, 0, 1f,
                        new int[]{(a << 24) | rgb, ((a / 2) << 24) | rgb, rgb},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            }
        }

        private final Runnable tick = new Runnable() {
            @Override public void run() {
                invalidate();
                postDelayed(this, FRAME_MS);
            }
        };

        void setRunning(boolean on) {
            removeCallbacks(tick);
            if (on) post(tick);
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(tick);
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawColor(base);
            float t = (SystemClock.uptimeMillis() - t0) / 1000f;
            float w = getWidth(), h = getHeight();
            float big = Math.max(w, h);
            for (int i = 0; i < shaders.length; i++) {
                double p = t * SPEED[i] * 2 * Math.PI + PHASE[i];
                float x = w * (0.5f + 0.38f * (float) Math.sin(p));
                float y = h * (0.5f + 0.30f * (float) Math.cos(p * 0.7 + i));
                float r = big * (0.30f + 0.08f * (float) Math.sin(p * 0.5 + i));
                m.reset();
                m.postScale(r, r);
                m.postTranslate(x, y);
                shaders[i].setLocalMatrix(m);
                paint.setShader(shaders[i]);
                canvas.drawCircle(x, y, r, paint);
            }
        }
    }
}
