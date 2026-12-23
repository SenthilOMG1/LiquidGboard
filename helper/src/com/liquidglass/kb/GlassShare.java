package com.liquidglass.kb;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/**
 * Lets other Liquid Glass apps (Messages) wear the same glass as the keyboard. Only the look is
 * shared: the glass sliders and the keyboard's package name, nothing typed and nothing else from
 * the settings. An app asks with {@link #ASK} (ordered broadcast, answered in the result extras);
 * while the keyboard runs, every change is announced with {@link #CHANGED}.
 */
final class GlassShare {
    static final String ASK = "com.liquidglass.action.ASK_GLASS_STYLE";
    static final String CHANGED = "com.liquidglass.action.GLASS_STYLE_CHANGED";
    private static final String[] SLIDERS = {Prefs.REFRACTION, Prefs.THICKNESS, Prefs.DEPTH, Prefs.DISPERSION,
            Prefs.FROST, Prefs.TINT, Prefs.CLEAR, Prefs.EDGE, Prefs.JELLY};
    private static final String[] SWITCHES = {Prefs.GLASS_ON, Prefs.FOLLOW_SYSTEM};

    private GlassShare() {}

    private static boolean started;
    private static SharedPreferences.OnSharedPreferenceChangeListener listener;   // preferences hold it weakly

    static synchronized void start(Context c) {
        if (started || c == null) return;
        started = true;
        try {
            final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
            BroadcastReceiver ask = new BroadcastReceiver() {
                @Override public void onReceive(Context x, Intent i) {
                    try {
                        if (isOrderedBroadcast()) setResultExtras(style(app));
                    } catch (Throwable t) {
                        L.e("glass share", t);
                    }
                }
            };
            IntentFilter f = new IntentFilter(ASK);
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(ask, f, Context.RECEIVER_EXPORTED);
            else app.registerReceiver(ask, f);

            final Handler main = new Handler(Looper.getMainLooper());
            final Runnable tell = () -> {
                try {
                    app.sendBroadcast(new Intent(CHANGED).putExtras(style(app)));
                } catch (Throwable t) {
                    L.e("glass share", t);
                }
            };
            listener = (sp, key) -> {
                if (key != null && !shared(key)) return;
                main.removeCallbacks(tell);
                main.postDelayed(tell, 150);      // a slider being dragged: one message when it rests
            };
            Prefs.register(app, listener);
        } catch (Throwable t) {
            L.e("glass share", t);
        }
    }

    private static boolean shared(String key) {
        for (String k : SLIDERS) if (k.equals(key)) return true;
        for (String k : SWITCHES) if (k.equals(key)) return true;
        return false;
    }

    private static Bundle style(Context c) {
        SharedPreferences sp = Prefs.get(c);       // stored values: no "remove animations" adjustment
        Bundle b = new Bundle();
        b.putString("package", c.getPackageName());
        for (String k : SLIDERS) b.putInt(k, sp.getInt(k, Prefs.defInt(k)));
        for (String k : SWITCHES) b.putBoolean(k, sp.getBoolean(k, Prefs.defBool(k)));
        return b;
    }
}
