package com.liquidgboard.engine;

import com.reandroid.dex.key.MethodKey;
import com.reandroid.dex.model.DexClass;
import com.reandroid.dex.model.DexMethod;

import java.util.Iterator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure mode's hook: Gboard reads every on/off setting through one method (String key, boolean, boolean). */
final class PrefHook {
    private PrefHook() {}

    private static final String HOOK = "Lcom/liquidglass/kb/PurePrefs;->off(Ljava/lang/String;)Z";
    private static final Pattern READER = Pattern.compile(
            "\\.method (?![^\\n]*\\b(?:static|abstract)\\b)[^\\n]*?\\w+\\(Ljava/lang/String;ZZ\\)Z\\n    \\.locals (\\d+)\\n");

    /** The class declares exactly that method shape. */
    static boolean readsSettings(DexClass c) {
        Iterator<DexMethod> ms = c.getDeclaredMethods();
        while (ms.hasNext()) {
            MethodKey k = ms.next().getKey();
            if (k.getParametersCount() == 3 && "Z".equals(k.getReturnType().getTypeName())
                    && "Ljava/lang/String;".equals(k.getParameter(0).getTypeName())
                    && "Z".equals(k.getParameter(1).getTypeName()) && "Z".equals(k.getParameter(2).getTypeName())) return true;
        }
        return false;
    }

    /** The class with the hook at the top of its reader; null when there is not exactly one reader to hook. */
    static String patch(String smali) {
        if (smali.contains(HOOK)) return smali;
        Matcher m = READER.matcher(smali);
        if (!m.find() || Integer.parseInt(m.group(1)) < 1) return null;
        int at = m.end();
        if (m.find()) return null;
        return smali.substring(0, at)
                + "\n    invoke-static/range {p1 .. p1}, " + HOOK + "\n\n    move-result v0\n\n"
                + "    if-eqz v0, :lkb_pref\n\n    const/4 v0, 0x0\n\n    return v0\n\n    :lkb_pref\n"
                + smali.substring(at);
    }
}
