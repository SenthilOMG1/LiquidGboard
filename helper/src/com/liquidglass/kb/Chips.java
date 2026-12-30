package com.liquidglass.kb;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.util.Patterns;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Smart clipboard chips: copy something and a liquid-glass chip floats over the toolbar row.
 * OTP codes (paste only the digits), phone numbers (hold to call), links (hold to open), emails.
 * Detection is local regex, instant, nothing leaves the phone.
 */
final class Chips {
    private static final Pattern OTP_HINT = Pattern.compile(
            "(?iu)(\\b(code|otp|verif\\w*|passcode|pin|one[- ]time|security|login|2fa|token|kod|código|passwort|senha|mot de passe|usage unique)\\b|\\w*code\\b|验证码|驗證碼|認証コード|인증번호)");
    // a 4-8 digit code; a sentence full stop / comma right after it is fine ("Your code is 482913.")
    private static final Pattern DIGITS = Pattern.compile("(?<![\\d.,])(\\d{4,8})(?!\\d)(?![.,]\\d)");
    // a code written in two groups: "123-456", "482 913"
    private static final Pattern GROUPED = Pattern.compile("(?<![\\d+])(\\d{3})[- ](\\d{3})(?![\\d]|[- ]\\d)");
    private static final float KEY_GAP = 8f;                 // dp from the toolbar row's end to the glass of the first keys
    private static final long FRESH_MS = 120_000, SHOW_MS = 10_000;

    private static ClipboardManager cm;
    private static ViewGroup host;
    private static TextView chip;
    private static long lastShown;    // the offered copy's timestamp: neither its text nor a hash of it is kept
    private static long attachedAt;
    private static final Runnable HIDE = new Runnable() {
        @Override public void run() { hide(true); }
    };

    private Chips() {}

    enum Kind { OTP, PHONE, LINK, EMAIL }

    static final class Found {
        final Kind kind;
        final String value, label;
        Found(Kind k, String v, String l) { kind = k; value = v; label = l; }
    }

    /** Keyboard view detached: drop the chip, give the toolbar back, release the old view. */
    static void detach(View root) {
        try {
            if (host != root) return;
            hide(false);
            host = null;
        } catch (Throwable t) {
            L.e("chips detach", t);
        }
    }

    /** Called from Glass on every keyboard show (InputView). */
    static void attach(final View root) {
        try {
            if (chip == null && covered != null) uncover(false);   // never leave the toolbar hidden without a chip
            if (!(root instanceof ViewGroup) || !Prefs.b(root.getContext(), Prefs.SMART_CLIP)) return;
            long now = android.os.SystemClock.uptimeMillis();
            if (host == root && now - attachedAt < 1000) return;   // clipboard changes come via the listener
            attachedAt = now;
            host = (ViewGroup) root;
            if (cm == null) {
                cm = (ClipboardManager) root.getContext().getApplicationContext().getSystemService(Context.CLIPBOARD_SERVICE);
                cm.addPrimaryClipChangedListener(new ClipboardManager.OnPrimaryClipChangedListener() {
                    @Override public void onPrimaryClipChanged() {
                        if (host != null) host.post(new Runnable() { @Override public void run() { check(true); } });
                    }
                });
            }
            check(false);
        } catch (Throwable t) {
            L.e("chips attach", t);
        }
    }

    /** A finger went down on the keyboard: anywhere but on the chip means "carry on typing", so it makes way. */
    static void touched(View root, float x, float y) {
        if (chip == null || host != root) return;
        Rect r = new Rect();
        chip.getHitRect(r);
        if (!r.contains((int) x, (int) y)) hide(true);
    }

    static boolean showing(View root) { return chip != null && host == root; }

    /**
     * Before every frame: the chip stays in the toolbar row when the keyboard changes its height. Pure mode opens a
     * folded bar only after the chip is there, which left the chip a whole row too low, over the letters.
     */
    static void follow(View root) {
        if (!showing(root) || !(root.getTag(Glass.TAG_SIG + 1) instanceof Rect)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) chip.getLayoutParams();
        float off = rowTop(root, lp.height, root.getResources().getDisplayMetrics().density) - lp.topMargin;
        if (chip.getTranslationY() != off) chip.setTranslationY(off);
    }

    /** Top of a chip of this height in the middle of the room between the glass's upper edge and the first keys. */
    private static int rowTop(View root, int h, float dp) {
        Object slab = root.getTag(Glass.TAG_SIG + 1);
        int top = slab instanceof Rect && !((Rect) slab).isEmpty() ? ((Rect) slab).top : Math.max(0, root.getHeight() - (int) (310 * dp));
        View row = GlassHeader.header(root);
        // folded away, the row lies under the keys: its own place says nothing, its height still does
        float middle = row != null && row.getHeight() > 0 ? row.getHeight() / 2f : 24 * dp;
        if (row != null && row.getHeight() > 0 && !PureStrip.folded()) {
            int[] r = new int[2], p = new int[2];
            root.getLocationInWindow(r);
            row.getLocationInWindow(p);
            if (Math.abs(p[1] - r[1] - top) < row.getHeight() / 2) top = p[1] - r[1];
        }
        return Math.round(top + middle + KEY_GAP * dp / 2f - h / 2f);
    }

    static void recolor(View root, boolean dark) {
        if (host == root && chip != null)
            GlassLabels.paintUniversal(chip, GlassLabels.universalColor(dark));
    }

    private static void check(boolean justCopied) {
        // keyboard hidden or smart chips turned off: the clipboard is not read at all
        if (host == null || !host.isShown() || cm == null || !Prefs.b(host.getContext(), Prefs.SMART_CLIP)) return;
        try {
            // the description first: it says whether the clip is sensitive without handing over its content
            ClipDescription d = cm.getPrimaryClipDescription();
            long id = d != null ? d.getTimestamp() : 0;     // one copy = one timestamp
            // a new or cleared clip retires the old chip at once: a tap must never paste what is no longer copied
            if (justCopied && chip != null && (d == null || id != lastShown)) hide(true);
            if (d == null) return;
            // password managers mark clips sensitive: never read them. The flag is honoured by Android 13+,
            // but apps set it on 12 as well, so it is checked on every version
            android.os.PersistableBundle ex = d.getExtras();
            if (ex != null && ex.getBoolean("android.content.extra.IS_SENSITIVE", false)) return;
            if (!justCopied && (id == lastShown || System.currentTimeMillis() - id > FRESH_MS)) return;
            if (justCopied && id == lastShown && chip != null) return;   // the same copy reported twice: already showing
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            // plain text only: coerceToText() would read a content URI through its provider on this thread
            CharSequence cs = clip.getItemAt(0).getText();
            if (cs == null || cs.length() > 2000) return;
            String text = cs.toString().trim();
            if (text.isEmpty() || text.length() > 600) return;
            Found f = detect(text);
            if (f == null) return;
            // password fields: Gboard's own clipboard suggestion pastes the whole clip; our chip would
            // cover it (it hides the toolbar). Only a code may still offer itself there (numeric PIN / OTP boxes)
            if (passwordField() && f.kind != Kind.OTP) return;
            lastShown = id;
            show(f);
        } catch (Throwable t) {
            L.d("chips check failed: " + t.getClass().getSimpleName());   // never the message: it can carry the clip's URI
        }
    }

    static Found detect(String t) {
        String flat = t.replace('\n', ' ').trim();
        // one token (no spaces): a password, a long word, a username... Only a WHOLE-clip match may make
        // a chip, so the chip always pastes exactly what was copied (it used to pull "12345678" out of
        // "Hello12345678" as a phone number, or treat "file.name" as a link)
        boolean oneToken = !flat.matches("(?s).*\\s.*");
        // OTP: the whole clip is a code (4-6 digits; 7-8 digit clips are usually phone numbers), or a
        // short message that talks about a code: the best candidate near a hint word wins
        if (flat.matches("\\d{4,6}") && !flat.matches("(19|20)\\d\\d")) return new Found(Kind.OTP, flat, "🔑  " + spaced(flat));   // a bare year is not a code
        if (!oneToken && flat.length() < 260 && OTP_HINT.matcher(flat).find()) {
            java.util.ArrayList<int[]> urls = new java.util.ArrayList<>();
            Matcher um = Patterns.WEB_URL.matcher(flat);
            while (um.find()) urls.add(new int[]{um.start(), um.end()});
            Matcher h = OTP_HINT.matcher(flat);
            java.util.ArrayList<Integer> hints = new java.util.ArrayList<>();
            while (h.find()) hints.add(h.start());
            String best = null;
            int bestScore = Integer.MAX_VALUE;
            java.util.ArrayList<String[]> cands = new java.util.ArrayList<>();   // {code, start}
            Matcher m = DIGITS.matcher(flat);
            while (m.find()) cands.add(new String[]{m.group(1), String.valueOf(m.start(1)), String.valueOf(m.end(1))});
            Matcher gm = GROUPED.matcher(flat);
            while (gm.find()) cands.add(new String[]{gm.group(1) + gm.group(2), String.valueOf(gm.start()), String.valueOf(gm.end())});
            for (String[] cd : cands) {
                String code = cd[0];
                int at = Integer.parseInt(cd[1]), end = Integer.parseInt(cd[2]);
                boolean inUrl = false;
                for (int[] u : urls) if (at >= u[0] && at < u[1]) { inUrl = true; break; }
                if (inUrl) continue;                                                  // digits of a link
                String before = flat.substring(Math.max(0, at - 2), at), after = flat.substring(end, Math.min(flat.length(), end + 2));
                if (before.matches(".*[+\\d][ \\-]?$") || after.matches("^[ \\-]?\\d.*")) continue;   // part of a longer number
                String tail = flat.substring(end, Math.min(flat.length(), end + 6)), head = flat.substring(Math.max(0, at - 14), at);
                if (tail.matches("(?is)^\\s?(mur|rs|usd|eur|inr|gbp|aed|\\$|€|£).*") || head.matches("(?is).*(rs\\.?|\\$|€|£|mur)\\s?$")) continue;   // an amount
                if (head.matches("(?is).*\\b(order|invoice|tracking|ref|reference)\\s*(no\\.?|number)?\\s*[:#]?\\s*$")) continue;   // a reference number
                int dist = Integer.MAX_VALUE;
                for (int p0 : hints) dist = Math.min(dist, Math.abs(p0 - at));
                if (dist > 40) continue;                                              // a number elsewhere in the message
                String pre = flat.substring(Math.max(0, at - 30), at);
                boolean codeWord = pre.matches("(?is).*\\b(code|otp|pin|passcode|kod|código)\\b.*");
                if (code.length() == 4 && code.matches("(19|20)\\d\\d") && !codeWord) continue;   // a year, not a code
                int score = dist + (code.length() == 6 ? 0 : 12) + (codeWord ? 0 : 8);
                if (score < bestScore) { bestScore = score; best = code; }
            }
            if (best != null) return new Found(Kind.OTP, best, "🔑  " + spaced(best));
        }
        // the rest only when the whole clip IS the address / link / number
        if (Patterns.EMAIL_ADDRESS.matcher(flat).matches()) return new Found(Kind.EMAIL, flat, "✉  " + flat);
        if (oneToken && Patterns.WEB_URL.matcher(flat).matches()
                && (flat.matches("(?i)^https?://.*") || flat.matches("(?i)^www\\..*") || flat.contains("/"))) {
            String host = Uri.parse(flat.matches("(?i)^https?://.*") ? flat : "https://" + flat).getHost();
            return new Found(Kind.LINK, flat, "🔗  " + (host != null ? host.replaceFirst("^www\\.", "") : flat));
        }
        if (flat.matches("[+()\\d\\s.\\-]{7,24}") && Patterns.PHONE.matcher(flat).matches()) {
            int digits = flat.replaceAll("\\D", "").length();
            if (digits >= 7 && digits <= 15) return new Found(Kind.PHONE, flat, "📞  " + flat);
        }
        return null;
    }

    private static String spaced(String code) {
        if (code.length() == 6) return code.substring(0, 3) + " " + code.substring(3);
        return code;
    }

    private static void show(final Found f) {
        hide(false);
        final Context c = host.getContext();
        float dp = c.getResources().getDisplayMetrics().density;
        boolean dark = Glass.dark(c);
        TextView v = new TextView(c);
        v.setText(f.label);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        v.setTextColor(dark ? 0xfff2f3f7 : 0xff15171c);
        v.setSingleLine(true);
        v.setGravity(Gravity.CENTER);
        int ph = (int) (18 * dp);
        v.setPadding(ph, 0, ph, 0);
        v.setMaxWidth((int) (host.getWidth() * 0.62f));
        v.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        int h = (int) (40 * dp);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = rowTop(host, h, dp);
        v.setLayoutParams(lp);
        v.setElevation(6 * dp);
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) { Haptics.pick(x.getContext()); paste(f); }
        });
        v.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View x) { return act(f); }
        });
        chip = v;
        host.addView(v);
        // the chip takes the toolbar row for itself: Gboard's icons and its own clipboard
        // suggestion fade out underneath (they used to show through / overlap the chip)
        View hdr = GlassHeader.header(host);
        if (hdr != null) {
            covered = new java.lang.ref.WeakReference<>(hdr);
            hdr.animate().cancel();
            final View h0 = hdr;
            hdr.animate().alpha(0f).setDuration(140).withEndAction(new Runnable() {
                @Override public void run() { if (chip != null && covered != null && covered.get() == h0) h0.setVisibility(View.INVISIBLE); }
            }).start();
        }
        v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View x, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l == or - ol && b - t == ob - ot) return;
                if (!HonorGlass.available()) {
                    float density = x.getResources().getDisplayMetrics().density;
                    x.setBackground(GlassCaps.KeyDrawable.pill(x, Glass.dark(x.getContext()), density,
                            new android.graphics.RectF(0, 0, r - l, b - t)));
                    return;
                }
                boolean ok = HonorGlass.available() && HonorGlass.apply(x, HonorGlass.Kind.POPUP, null, (b - t) / 2f,
                        Glass.dark(x.getContext()), 0, 0, -1);
                if (!ok) {
                    GradientDrawable gd = new GradientDrawable();
                    gd.setCornerRadius((b - t) / 2f);
                    gd.setColor(Glass.dark(x.getContext()) ? 0xcc23262e : 0xddf4f6fa);
                    x.setBackground(gd);
                }
            }
        });
        // liquid pop-in
        v.setAlpha(0f);
        v.setScaleX(0.6f);
        v.setScaleY(0.6f);
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(420)
                .setInterpolator(new PathInterpolator(0.34f, 1.56f, 0.64f, 1f)).start();
        Haptics.notice(c);
        host.postDelayed(HIDE, SHOW_MS);
        L.d("chip " + f.kind);
    }

    private static void paste(Found f) {
        try {
            InputMethodService ims = ims(host.getContext());
            InputConnection ic = ims != null ? ims.getCurrentInputConnection() : null;
            if (ic != null) {
                ic.commitText(f.value, 1);
                L.d("chip pasted " + f.kind);
            }
        } catch (Throwable t) {
            L.d("chip paste failed: " + t.getClass().getSimpleName());   // never the message: it could quote the text
        }
        hide(true);
    }

    private static boolean act(Found f) {
        try {
            Intent i = null;
            if (f.kind == Kind.PHONE) i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + f.value.replaceAll("[^+\\d]", "")));
            else if (f.kind == Kind.LINK) i = new Intent(Intent.ACTION_VIEW, Uri.parse(f.value.startsWith("http") ? f.value : "https://" + f.value));
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            host.getContext().startActivity(i);
            hide(true);
            return true;
        } catch (Throwable t) {
            L.d("chip action failed: " + t.getClass().getSimpleName()); // never log the link / number
            return false;
        }
    }

    private static java.lang.ref.WeakReference<View> covered;

    /** Give the toolbar row back (always, even if the chip was already gone). */
    private static void uncover(boolean animate) {
        View h = covered != null ? covered.get() : null;
        covered = null;
        if (h == null) return;
        h.animate().cancel();
        h.setVisibility(View.VISIBLE);
        if (animate) h.animate().alpha(1f).setDuration(200).start(); else h.setAlpha(1f);
    }

    private static void hide(boolean animate) {
        if (host != null) host.removeCallbacks(HIDE);
        uncover(animate);
        final TextView v = chip;
        chip = null;
        if (v == null || v.getParent() == null) return;
        if (!animate) {
            ((ViewGroup) v.getParent()).removeView(v);
            return;
        }
        v.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(180).withEndAction(new Runnable() {
            @Override public void run() {
                if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
            }
        }).start();
    }

    /** The focused field takes a password (any kind): text, web, visible or numeric. */
    private static boolean passwordField() {
        try {
            InputMethodService s = host != null ? ims(host.getContext()) : null;
            android.view.inputmethod.EditorInfo ei = s != null ? s.getCurrentInputEditorInfo() : null;
            if (ei == null) return false;
            int type = ei.inputType, cls = type & android.text.InputType.TYPE_MASK_CLASS;
            int var = type & android.text.InputType.TYPE_MASK_VARIATION;
            if (cls == android.text.InputType.TYPE_CLASS_TEXT)
                return var == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                        || var == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                        || var == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
            return cls == android.text.InputType.TYPE_CLASS_NUMBER && var == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        } catch (Throwable t) {
            return false;
        }
    }

    private static InputMethodService ims(Context c) {
        while (c != null) {
            if (c instanceof InputMethodService) return (InputMethodService) c;
            if (!(c instanceof ContextWrapper)) return null;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }
}
