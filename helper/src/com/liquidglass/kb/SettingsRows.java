package com.liquidglass.kb;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Builders for the settings UI: sections, cards, and the few kinds of rows (switch, navigation, action,
 * slider, segmented choice, note). Every size, colour and spacing comes from {@link SettingsTheme}.
 * Pages call these and hold no styling of their own.
 */
final class SettingsRows {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    final Activity act;
    final SettingsTheme t;
    final SharedPreferences sp;
    /** The vertical column all sections of the current page are added to. */
    final LinearLayout page;

    SettingsRows(Activity act, SettingsTheme t, LinearLayout page) {
        this.act = act;
        this.t = t;
        this.sp = Prefs.get(act);
        this.page = page;
    }

    // ------------------------------------------------------------------ structure

    /** Section header (small line icon or -1, title, optional one-line description) and its card; returns the card. */
    LinearLayout section(int icon, String title, String description) {
        LinearLayout h = new LinearLayout(act);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(t.dp(SettingsTheme.S3), t.dp(SettingsTheme.S4), t.dp(SettingsTheme.S3),
                t.dp(description == null ? SettingsTheme.S2 : SettingsTheme.S1));
        if (icon >= 0) {
            ImageView iv = new ImageView(act);
            iv.setImageDrawable(new SettingsIcons(icon, t.accent));
            iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(t.dp(20), t.dp(20));
            ilp.rightMargin = t.dp(SettingsTheme.S2);
            h.addView(iv, ilp);
        }
        h.addView(t.text(act, title, SettingsTheme.SMALL, t.accent, true));
        page.addView(h);
        if (description != null) {
            TextView d = t.text(act, description, SettingsTheme.SMALL, t.sub, false);
            d.setPadding(t.dp(SettingsTheme.S3), 0, t.dp(SettingsTheme.S3), t.dp(SettingsTheme.S2));
            page.addView(d);
        }
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(t.surface());
        card.setClipToOutline(true);
        page.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));
        return card;
    }

    private void divider(LinearLayout card) {
        if (card.getChildCount() == 0) return;
        View d = new View(act);
        d.setBackgroundColor(t.divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, Math.max(1, t.dp(1) / 2));
        lp.leftMargin = t.dp(SettingsTheme.S3);
        card.addView(d, lp);
    }

    /** A bare row container with the standard minimum height and padding. */
    private LinearLayout row(LinearLayout card, boolean clickable) {
        divider(card);
        LinearLayout r = new LinearLayout(act);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(t.dp(SettingsTheme.ROW_MIN));
        r.setPadding(t.dp(SettingsTheme.S3), t.dp(12), t.dp(SettingsTheme.S3), t.dp(12));
        if (clickable) r.setForeground(t.rowRipple());
        card.addView(r, new LinearLayout.LayoutParams(MATCH, WRAP));
        return r;
    }

    /** Title with an optional one-line summary, taking the free width of a row. */
    private LinearLayout labels(LinearLayout row, String title, String summary) {
        LinearLayout l = new LinearLayout(act);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(t.text(act, title, SettingsTheme.BODY, t.text, false));
        if (summary != null) l.addView(t.text(act, summary, SettingsTheme.SMALL, t.sub, false));
        row.addView(l, new LinearLayout.LayoutParams(0, WRAP, 1f));
        return l;
    }

    // ------------------------------------------------------------------ rows

    /** Tappable row with a chevron. */
    void nav(LinearLayout card, String title, String summary, View.OnClickListener l) {
        LinearLayout r = row(card, true);
        labels(r, title, summary);
        ImageView chev = new ImageView(act);
        chev.setImageDrawable(new SettingsIcons(SettingsIcons.CHEVRON, t.sub));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(t.dp(SettingsTheme.S4), t.dp(SettingsTheme.S4));
        lp.leftMargin = t.dp(SettingsTheme.S2);
        r.addView(chev, lp);
        chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.setOnClickListener(l);
    }

    /** Tappable row without a chevron (does something right away). */
    void action(LinearLayout card, String title, String summary, View.OnClickListener l) {
        LinearLayout r = row(card, true);
        labels(r, title, summary);
        r.setOnClickListener(l);
    }

    /** Row with a trailing value in accent colour; returns the value view. */
    TextView valueRow(LinearLayout card, String title, String summary, String value, View.OnClickListener l) {
        LinearLayout r = row(card, l != null);
        labels(r, title, summary);
        TextView v = t.text(act, value, SettingsTheme.BODY, l != null ? t.accent : t.sub, l == null ? false : true);
        v.setPadding(t.dp(SettingsTheme.S2), 0, 0, 0);
        r.addView(v);
        if (l != null) r.setOnClickListener(l);
        return v;
    }

    /** Switch bound to a boolean pref. Some keys restart the keyboard process, exactly as before. */
    void toggle(LinearLayout card, final String key, String title, String summary) {
        LinearLayout r = row(card, true);
        labels(r, title, summary).setPadding(0, 0, t.dp(SettingsTheme.S3), 0);
        final Switch sw = new Switch(act);
        sw.setChecked(sp.getBoolean(key, Prefs.defBool(key)));
        sw.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{t.accent, t.dark ? 0xff8d929c : 0xffffffff}));
        sw.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{t.accent, t.track}));
        sw.setOnCheckedChangeListener((b, on) -> {
            if (Prefs.UNIVERSAL.equals(key) || Prefs.GLASS_ON.equals(key) || Prefs.PURE.equals(key)
                    || (Prefs.WINDOW_BLUR.equals(key) && !HonorGlass.available())) {   // universal: its blur is built once per keyboard
                // every key is rebuilt on the other glass path / with Gboard's own skin back (a live
                // undo left drawn caps, pills and listeners behind): restart the keyboard (same process)
                sp.edit().putBoolean(key, on).commit();
                b.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 400);
            } else {
                sp.edit().putBoolean(key, on).apply();
                if (Prefs.LIVE.equals(key)) LiveLink.turn(act, on);
            }
        });
        r.setOnClickListener(v -> sw.toggle());
        r.addView(sw);
    }

    /** A note whose text can change while the page is open. */
    TextView live(LinearLayout card, String s) {
        note(card, s);
        return (TextView) card.getChildAt(card.getChildCount() - 1);
    }

    /** Small explanatory text inside a card. */
    void note(LinearLayout card, String s) {
        divider(card);
        TextView n = t.text(act, s, SettingsTheme.SMALL, t.sub, false);
        n.setPadding(t.dp(SettingsTheme.S3), t.dp(12), t.dp(SettingsTheme.S3), t.dp(12));
        card.addView(n);
    }

    /** Slider 0..100 bound to an int pref, with a live value label. Returns the SeekBar (for resets). */
    SeekBar slider(LinearLayout card, final String key, String title, String summary) {
        divider(card);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(t.dp(SettingsTheme.S3), t.dp(12), t.dp(SettingsTheme.S3), t.dp(SettingsTheme.S2));
        LinearLayout top = new LinearLayout(act);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(t.text(act, title, SettingsTheme.BODY, t.text, false), new LinearLayout.LayoutParams(0, WRAP, 1f));
        final TextView val = t.text(act, "", SettingsTheme.SMALL, t.text, true);
        val.setBackground(t.fill(t.control));
        val.setMinWidth(t.dp(40));
        val.setGravity(Gravity.CENTER);
        val.setPadding(t.dp(SettingsTheme.S2), t.dp(SettingsTheme.S1), t.dp(SettingsTheme.S2), t.dp(SettingsTheme.S1));
        top.addView(val);
        box.addView(top);
        if (summary != null) box.addView(t.text(act, summary, SettingsTheme.SMALL, t.sub, false));
        SeekBar s = new SeekBar(act);
        s.setTag(key);
        s.setMax(100);
        int v0 = sp.getInt(key, Prefs.defInt(key));
        s.setProgress(v0);
        val.setText(String.valueOf(v0));
        s.setProgressTintList(ColorStateList.valueOf(t.accent));
        s.setThumbTintList(ColorStateList.valueOf(t.accent));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean dragging;

            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                val.setText(String.valueOf(p));
                if (!user) return;
                boolean preview = key.equals(Prefs.STRENGTH) && p % 10 == 0;
                if (!dragging || preview) sp.edit().putInt(key, p).apply();
                if (preview) Haptics.preview(act, "key");
            }
            @Override public void onStartTrackingTouch(SeekBar b) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar b) {
                dragging = false;
                sp.edit().putInt(key, b.getProgress()).apply();
                if (key.equals(Prefs.STRENGTH)) Haptics.preview(act, "key");
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH, WRAP);
        slp.topMargin = t.dp(SettingsTheme.S1);
        box.addView(s, slp);
        card.addView(box);
        return s;
    }

    /** Called when a segment is picked. */
    interface OnPick { void picked(int index); }

    /** Segmented choice stored as an int pref (0..n-1). */
    void segmented(LinearLayout card, final String key, String title, String[] options, final OnPick cb) {
        divider(card);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(t.dp(SettingsTheme.S3), t.dp(12), t.dp(SettingsTheme.S3), t.dp(12));
        box.addView(t.text(act, title, SettingsTheme.BODY, t.text, false));
        LinearLayout seg = new LinearLayout(act);
        final TextView[] bs = new TextView[options.length];
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            TextView b = t.text(act, options[i], SettingsTheme.SMALL, t.text, true);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.setMinHeight(t.dp(40));
            b.setPadding(t.dp(SettingsTheme.S1), 0, t.dp(SettingsTheme.S1), 0);
            b.setOnClickListener(v -> {
                sp.edit().putInt(key, idx).apply();
                paintSegments(bs, idx);
                if (cb != null) cb.picked(idx);
            });
            bs[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1f);
            lp.leftMargin = i == 0 ? 0 : t.dp(SettingsTheme.S1);
            seg.addView(b, lp);
        }
        paintSegments(bs, Math.max(0, Math.min(options.length - 1, sp.getInt(key, Prefs.defInt(key)))));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH, WRAP);
        slp.topMargin = t.dp(SettingsTheme.S2);
        box.addView(seg, slp);
        card.addView(box);
    }

    private void paintSegments(TextView[] bs, int sel) {
        for (int i = 0; i < bs.length; i++) {
            bs[i].setBackground(t.fill(i == sel ? t.accent : t.control));
            bs[i].setTextColor(i == sel ? t.onAccent : t.text);
        }
    }

    /** Row of equal-width buttons (the haptic test pads). Touch listeners are set by the caller. */
    TextView[] buttonRow(LinearLayout card, String title, String[] labels) {
        divider(card);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(t.dp(SettingsTheme.S3), t.dp(12), t.dp(SettingsTheme.S3), t.dp(12));
        box.addView(t.text(act, title, SettingsTheme.BODY, t.text, false));
        LinearLayout seg = new LinearLayout(act);
        TextView[] bs = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            TextView b = t.text(act, labels[i], SettingsTheme.SMALL, t.text, true);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setMinHeight(t.dp(40));
            b.setBackground(t.fill(t.control));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1f);
            lp.leftMargin = i == 0 ? 0 : t.dp(SettingsTheme.S1);
            seg.addView(b, lp);
            bs[i] = b;
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH, WRAP);
        slp.topMargin = t.dp(SettingsTheme.S2);
        box.addView(seg, slp);
        card.addView(box);
        return bs;
    }

    /** The "Try it" text field, inside a card. */
    void tryIt(LinearLayout card) {
        divider(card);
        EditText e = new EditText(act);
        e.setHint("Type here to try the keyboard");
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, SettingsTheme.BODY);
        e.setTextColor(t.text);
        e.setHintTextColor(t.sub);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setMinLines(2);
        e.setBackground(t.fill(t.control));
        e.setPadding(t.dp(SettingsTheme.S3), t.dp(12), t.dp(SettingsTheme.S3), t.dp(12));
        if (android.os.Build.VERSION.SDK_INT >= 31) {        // says yes to pictures, so the GIF and sticker panels can be tried too
            e.setOnReceiveContentListener(new String[]{"image/*"}, (v, sent) -> {
                android.content.ClipData clip = sent.getClip();
                if (clip.getItemCount() == 0 || clip.getItemAt(0).getUri() == null) return sent;   // text goes in as usual
                android.widget.Toast.makeText(act, "Picture received", android.widget.Toast.LENGTH_SHORT).show();
                return null;
            });
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.setMargins(t.dp(SettingsTheme.S3), t.dp(12), t.dp(SettingsTheme.S3), t.dp(12));
        card.addView(e, lp);
    }

    /** Applies Gboard-side changes now: the keyboard process restarts and comes back by itself. */
    void restartRow(LinearLayout card, String summary) {
        action(card, "Restart keyboard", summary, v -> {
            android.widget.Toast.makeText(act, "Restarting keyboard…", android.widget.Toast.LENGTH_SHORT).show();
            v.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 400);
        });
    }

    void open(String url) {
        try {
            act.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) {}
    }

    /** Opens another settings page (same activity, "section" extra). */
    View.OnClickListener goTo(final String section) {
        return v -> act.startActivity(new android.content.Intent(act, SettingsActivity.class).putExtra("section", section));
    }
}
