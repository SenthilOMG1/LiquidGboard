package com.liquidglass.kb;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.widget.LinearLayout;
import android.widget.Toast;

/** Version, updates, help, project links, credits and licences. */
final class AboutPage {
    private AboutPage() {}

    static final String REPO = "https://github.com/SenthilOMG1/LiquidGboard";
    private static final String KOFI = "https://ko-fi.com/senthil27";
    private static final String TIKTOK = "https://www.tiktok.com/@sen_t_hil";

    static void build(final SettingsRows r) {
        String gboard = "?";
        try { gboard = r.act.getPackageManager().getPackageInfo(r.act.getPackageName(), 0).versionName; } catch (Throwable ignored) {}

        LinearLayout v = r.section(-1, "Version", null);
        r.valueRow(v, "LiquidGboard", null, SettingsActivity.VERSION, null);
        r.valueRow(v, "Built from Gboard", null, gboard, null);
        r.action(v, "Check for updates", "Opens the latest release on GitHub", x -> r.open(REPO + "/releases/latest"));

        LinearLayout h = r.section(-1, "Help", "Found a bug or have an idea? We read everything.");
        r.action(h, "Report a bug", "Opens GitHub issues. Add the device info and a screenshot", x -> r.open(REPO + "/issues/new"));
        r.action(h, "Copy device info", "Version, phone model and Android build. Nothing personal", x -> {
            ClipboardManager cm = (ClipboardManager) r.act.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("LiquidGboard device info", LogShare.deviceInfo(r.act)));
            Toast.makeText(r.act, "Device info copied", Toast.LENGTH_SHORT).show();
        });
        r.action(h, "Export log", "The glass and haptics log, never what you type. You pick where it goes", x -> LogShare.share(r.act));

        LinearLayout p = r.section(-1, "Project", null);
        r.action(p, "GitHub", "Source, releases and how to patch your own Gboard", x -> r.open(REPO));
        r.action(p, "Licences", "Open-source licences and credits", x -> r.open(REPO + "/tree/main/licenses"));
        r.action(p, "Follow on TikTok", "@sen_t_hil: new features first", x -> r.open(TIKTOK));
        r.action(p, "Support on Ko-fi", "Free and open source. If it made your phone nicer, say thanks", x -> r.open(KOFI));

        LinearLayout n = r.section(-1, "Credits", null);
        r.note(n, "Made by Senthil and Miya. Unofficial project, not affiliated with Google or Honor. "
                + "Gboard is a trademark of Google LLC; MagicOS and Liquid Glass are Honor's.");
    }
}
