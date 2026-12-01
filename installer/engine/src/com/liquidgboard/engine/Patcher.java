package com.liquidgboard.engine;

import com.reandroid.apk.ApkModule;
import com.reandroid.apk.ResFile;
import com.reandroid.archive.ByteInputSource;
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock;
import com.reandroid.arsc.chunk.xml.ResXmlAttribute;
import com.reandroid.arsc.chunk.xml.ResXmlDocument;
import com.reandroid.arsc.chunk.xml.ResXmlElement;
import com.reandroid.arsc.value.Entry;
import com.reandroid.arsc.value.ValueType;
import com.reandroid.dex.key.TypeKey;
import com.reandroid.dex.model.DexClass;
import com.reandroid.dex.model.DexDirectory;
import com.reandroid.dex.model.DexFile;
import com.reandroid.dex.model.DexLayout;
import com.reandroid.dex.smali.SmaliReader;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LiquidGboard patches, applied on the device to the user's own Gboard 18.4.1.985164140
 * (merged from its installed split APKs). Same steps as patcher/liquidgboard_patch.py, done on
 * the binary APK with ARSCLib instead of an apktool decode/rebuild.
 */
public final class Patcher {
    public interface Log { void line(String s); }

    public static final String GBOARD = "com.google.android.inputmethod.latin";
    public static final String TESTED_VERSION = "18.4.1.985164140";

    private static final String H = "Lcom/liquidglass/kb/Haptics;";
    private static final String G = "Lcom/liquidglass/kb/Glass;";

    // android:* attribute ids
    private static final int A_NAME = 0x01010003, A_LABEL = 0x01010001, A_ICON = 0x01010002, A_THEME = 0x01010000,
            A_EXPORTED = 0x01010010, A_ENABLED = 0x0101000e, A_TASK_AFFINITY = 0x01010012, A_ALLOW_BACKUP = 0x01010280,
            A_AUTHORITIES = 0x01010018, A_TITLE = 0x010101e1, A_SUMMARY = 0x010101e9, A_KEY = 0x010101e8,
            A_PERSISTENT = 0x0101000d, A_SELECTABLE = 0x010101e6, A_FRAGMENT = 0x010102e3, A_TARGET_PACKAGE = 0x01010021,
            A_TARGET_CLASS = 0x0101002f, A_ACTION = 0x0101002d, A_VALUE = 0x01010024;
    private static final int THEME_DAYNIGHT = 0x010302e3;

    private static final String[] OFF = {"WebDebugBridgeContentProvider", "AppDoctorReceiver", "DecoderStateReportActivity",
            "QualityBugReportActivity", "FeatureSplitDebugActivity", "ColdStartupTraceContentProvider", "LifeboatReceiver",
            "FeatureSplitMultiprocessMetricsService", "AccountRemovedBroadcastReceiver", "AccountsCapabilitiesChangedReceiver",
            "LinkReceivingLauncherActivity", "SharingLinkReceiveActivity", "CrossProfileConnector_Service",
            "CanInteractAcrossProfilesBroadcastReceiver", "ExampleStoreServiceMultiplexer",
            "SpeechPrecomputedFeatureExampleStoreService", "NwpSanityCheckEvalExampleStoreService",
            "LocalComputationResultHandlingService", "FederatedResultHandlingService"};

    private final String newPkg;
    private final Log log;
    private DexDirectory dex;

    public Patcher(String newPkg, Log log) {
        this.newPkg = newPkg;
        this.log = log;
    }

    public static final class PatchException extends Exception {
        PatchException(String m) { super(m); }
    }

    private static void die(String m) throws PatchException {
        throw new PatchException("patch failed: " + m + " (is this Gboard " + TESTED_VERSION + "?)");
    }

    // ------------------------------------------------------------------ entry

    /** Patches the merged module in place and adds the LiquidGboard helper dex. */
    public void patch(ApkModule m, byte[] helperDex) throws Exception {
        AndroidManifestBlock mf = m.getAndroidManifest();
        String old = mf.getPackageName();
        if (!GBOARD.equals(old)) die("not Gboard: " + old);

        dex = DexDirectory.fromZip(m.getZipEntryMap());
        code();
        log.line("writing code…");
        dex.refreshFull();          // recompute sizes, offsets and checksums before writing
        dex.save();
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        patched.refreshFull();   // sorts the string / type / method tables: ART rejects an unsorted dex
        patched.write(bo);
        addDex(m, bo.toByteArray(), "patched Gboard classes");
        addDex(m, helperDex, "LiquidGboard helper");

        manifest(mf, old);
        m.keepManifestChanges();
        settings(m, old);
        log.line("patches applied");
    }

    /** Native libs stored and 16 KB aligned (16 KB page devices), everything else 4 bytes. */
    public static void align(java.io.File in, java.io.File out) throws java.io.IOException {
        com.reandroid.archive.writer.ZipAligner za = com.reandroid.archive.writer.ZipAligner.apkAligner();
        za.setFileAlignment(com.reandroid.archive.writer.ZipAligner.PREDICATE_NATIVE_LIBS, 16384);
        com.reandroid.archive.ZipAlign.align(in, out, za);
    }

    // ------------------------------------------------------------------ code (smali)

    /**
     * Every class we change moves into one new dex of its own: Gboard's dex files sit at the 64K
     * method-reference limit, so adding our hook calls to them overflows (the Python patcher had a
     * rebalancing step for this). Classes in different dex files see each other normally.
     */
    private DexFile patched;

    private DexClass find(String type) {
        TypeKey k = TypeKey.create(type);
        DexClass c = patched != null ? patched.getDexClass(k) : null;
        return c != null ? c : dex.getDexClass(k);
    }

    private String get(String type) throws Exception {
        DexClass c = find(type);
        if (c == null) die("class " + type + " not found");
        return c.toSmali();
    }

    private void put(String type, String smali) throws Exception {
        if (patched == null) patched = DexFile.createDefault();
        DexClass c = find(type);
        c.removeSelf();
        patched.getOrCreateFirst().fromSmali(SmaliReader.of(smali));
    }

    private boolean has(String type) {
        return find(type) != null;
    }

    private static String insertAfter(String s, String anchor, String add, String what) throws PatchException {
        int i = s.indexOf(anchor);
        if (i < 0) die(what);
        return s.substring(0, i + anchor.length()) + add + s.substring(i + anchor.length());
    }

    private static String attachMethod(String superclass, String call) {
        return "\n.method protected onAttachedToWindow()V\n    .locals 0\n\n"
                + "    invoke-super {p0}, " + superclass + "->onAttachedToWindow()V\n\n"
                + "    invoke-static {p0}, " + G + "->" + call + "(Landroid/view/View;)V\n\n"
                + "    return-void\n.end method\n";
    }

    private void addAttach(String type, String superclass, String call) throws Exception {
        String s = get(type);
        if (s.contains("onAttachedToWindow()V")) die(type + " already has onAttachedToWindow");
        put(type, s + attachMethod(superclass, call));
    }

    private void code() throws Exception {
        log.line("[1] haptics: Gboard's press effects -> Honor haptic engine");
        String s = get("Lpny;");
        Matcher mo = Pattern.compile("invoke-virtual \\{(\\w+), (\\w+)\\}, Landroid/view/View;->performHapticFeedback\\(I\\)Z").matcher(s);
        int n = 0;
        StringBuffer sb = new StringBuffer();
        while (mo.find()) {
            n++;
            mo.appendReplacement(sb, Matcher.quoteReplacement("invoke-static {" + mo.group(1) + ", " + mo.group(2) + "}, " + H + "->perform(Landroid/view/View;I)Z"));
        }
        mo.appendTail(sb);
        s = sb.toString();
        s = insertAfter(s, ".method public final d(Landroid/view/View;I)V\n    .locals 2\n",
                "\n    invoke-static {p1}, " + H + "->note(Landroid/view/View;)V\n", "haptics d()");
        s = insertAfter(s, ".method public final f(I)V\n    .locals 2\n",
                "\n    invoke-static {p1}, " + H + "->vibrate(I)Z\n\n    move-result v0\n\n    if-eqz v0, :lkb_0\n\n    return-void\n\n    :lkb_0\n", "haptics f()");
        if (n == 0) die("haptic hooks");
        put("Lpny;", s);

        log.line("[2] glass + touch hooks on the keyboard view");
        String iv = "Lcom/google/android/libraries/inputmethod/inputview/InputView;";
        s = get(iv);
        Matcher dt = Pattern.compile("(\\.method public final dispatchTouchEvent\\(Landroid/view/MotionEvent;\\)Z\\n    \\.locals \\d+\\n)").matcher(s);
        if (!dt.find()) die("InputView.dispatchTouchEvent");
        s = s.substring(0, dt.end()) + "\n    invoke-static {p0, p1}, " + H + "->touch(Landroid/view/View;Landroid/view/MotionEvent;)V\n" + s.substring(dt.end());
        if (s.contains("onAttachedToWindow()V")) die("InputView already has onAttachedToWindow");
        put(iv, s + attachMethod("Landroid/widget/FrameLayout;", "attach"));

        log.line("[3] popups, keys, drag tile");
        addAttach("Lqlf;", "Landroid/widget/LinearLayout;", "popup");
        addAttach("Lcom/google/android/libraries/inputmethod/popup/MaterialRectangularPopupView;", "Landroid/widget/FrameLayout;", "popup");
        addAttach("Lcom/google/android/libraries/inputmethod/popup/SilkRectangularPopupView;", "Landroid/widget/FrameLayout;", "popup");
        addAttach("Lcom/google/android/libraries/inputmethod/accesspoint/impl/AccessPointDragPopupView;", "Landroid/widget/FrameLayout;", "popup");
        String key = "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;";
        addAttach(key, "Landroid/widget/FrameLayout;", "key");

        log.line("[4] key background gate");
        s = get(key);
        if (s.contains("setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V\n")) die("SoftKeyView already overrides setBackgroundDrawable");
        put(key, s + "\n.method public setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V\n    .locals 1\n\n"
                + "    invoke-static {p0, p1}, " + G + "->keyBackground(Landroid/view/View;Landroid/graphics/drawable/Drawable;)Z\n\n"
                + "    move-result v0\n\n    if-eqz v0, :lkb_set\n\n    return-void\n\n    :lkb_set\n"
                + "    invoke-super {p0, p1}, Landroid/widget/FrameLayout;->setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V\n\n"
                + "    return-void\n.end method\n");

        log.line("[5] held-delete ticks");
        s = get("Lpbb;");
        put("Lpbb;", insertAfter(s, ".method public final onUpdateSelection(IIIIII)V\n    .locals 1\n",
                "\n    invoke-static {p1, p3}, " + H + "->selection(II)V\n", "onUpdateSelection"));

        log.line("[6] Rambler voice + AI Writing Tools flags, download guard");
        s = get("Lodx;");
        Matcher fg = Pattern.compile("(\\.method public final g\\(\\)Ljava/lang/Object;\\n    \\.locals 2\\n.*?iget-object v0, p0, Lodx;->f:Loeg;.*?if-eqz v0, :\\w+.*?)iget-object p0, v0, Loeg;->a:Ljava/lang/Object;(.*?)return-object p0", Pattern.DOTALL).matcher(s);
        if (!fg.find()) die("flag getter odx.g");
        s = s.substring(0, fg.start()) + fg.group(1)
                + "iget-object v1, v0, Loeg;->a:Ljava/lang/Object;\n\n    iget-object v0, p0, Lodx;->a:Ljava/lang/String;\n\n"
                + "    invoke-static {v0, v1}, Lcom/liquidglass/kb/Flags;->value(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;\n\n"
                + "    move-result-object p0\n" + fg.group(2) + "return-object p0" + s.substring(fg.end());
        put("Lodx;", s);
        s = get("Lsqk;");
        put("Lsqk;", insertAfter(s, ".method public final c(Ljava/lang/String;Lsrc;Ljava/util/function/Consumer;)V\n    .locals 8\n",
                "\n    invoke-static {p1, p2}, Lcom/liquidglass/kb/Flags;->skipDownload(Ljava/lang/String;Ljava/lang/Object;)Z\n\n"
                        + "    move-result v0\n\n    if-eqz v0, :lkb_dl\n\n    return-void\n\n    :lkb_dl\n", "download guard sqk.c"));

        log.line("[7] signature check (Gboard refuses to run when not signed by Google)");
        s = get("Lryi;");
        String hdr = ".method public static a(Landroid/content/Context;Ljava/lang/String;)Z\n    .locals 6\n";
        if (!s.contains(hdr + "\n    const/4 v0, 0x1\n\n    return v0")) {
            put("Lryi;", insertAfter(s, hdr, "\n    const/4 v0, 0x1\n\n    return v0\n", "signature verifier ryi.a"));
        }

        String rw = "Lcom/google/android/libraries/inputmethod/companionwidget/widget/RamblerAlWidgetSoftKeyboardView;";
        if (has(rw)) {
            log.line("[8] Rambler widget hooks");
            s = get(rw);
            String hook = "\n    invoke-static {p0}, " + G + "->ramblerWidget(Landroid/view/View;)V\n";
            if (!s.contains("Glass;->ramblerWidget")) {
                String w = "Lcom/google/android/libraries/inputmethod/companionwidget/widget/WidgetSoftKeyboardView;";
                s = insertAfter(s, "invoke-super {p0}, " + w + "->onDetachedFromWindow()V\n", hook, "rambler widget detach");
                s = insertAfter(s, "invoke-super {p0, p1, p2}, " + w + "->onVisibilityChanged(Landroid/view/View;I)V\n", hook, "rambler widget visibility");
                put(rw, s);
            }
        }
    }

    private void addDex(ApkModule m, byte[] bytes, String what) {
        int n = 1;
        while (m.getZipEntryMap().contains(n == 1 ? "classes.dex" : "classes" + n + ".dex")) n++;
        String name = "classes" + n + ".dex";
        m.getZipEntryMap().add(new ByteInputSource(bytes, name));
        log.line(what + " -> " + name + " (" + bytes.length / 1024 + " KB)");
    }

    // ------------------------------------------------------------------ manifest

    private static ResXmlAttribute attr(ResXmlElement e, int id) {
        return e.searchAttributeByResourceId(id);
    }

    private static String str(ResXmlElement e, int id) {
        ResXmlAttribute a = attr(e, id);
        return a == null ? null : a.getValueAsString();
    }

    private static void setStr(ResXmlElement e, String name, int id, String v) {
        e.getOrCreateAndroidAttribute(name, id).setValueAsString(v);
    }

    private static void setBool(ResXmlElement e, String name, int id, boolean v) {
        e.getOrCreateAndroidAttribute(name, id).setValueAsBoolean(v);
    }

    private static void setRef(ResXmlElement e, String name, int id, int ref) {
        ResXmlAttribute a = e.getOrCreateAndroidAttribute(name, id);
        a.setValueType(ValueType.REFERENCE);
        a.setData(ref);
    }

    @SuppressWarnings("unchecked")
    private static List<ResXmlElement> children(ResXmlElement e) {
        List<ResXmlElement> out = new ArrayList<>();
        Iterator<ResXmlElement> it = e.getElements();
        while (it.hasNext()) out.add(it.next());
        return out;
    }

    private static void all(ResXmlElement e, List<ResXmlElement> out) {
        out.add(e);
        for (ResXmlElement c : children(e)) all(c, out);
    }

    private void manifest(AndroidManifestBlock mf, String old) {
        log.line("[9] package " + newPkg + ", settings screen, privacy");
        mf.setPackageName(newPkg);
        List<ResXmlElement> els = new ArrayList<>();
        all(mf.getDocumentElement(), els);
        for (ResXmlElement e : els) {
            String auth = str(e, A_AUTHORITIES);
            if (auth != null && auth.contains(old)) setStr(e, "authorities", A_AUTHORITIES, auth.replace(old, newPkg));
            String tag = e.getName();
            if ("permission".equals(tag) || "uses-permission".equals(tag)) {
                String nm = str(e, A_NAME);
                if (nm != null && nm.startsWith(old + ".")) setStr(e, "name", A_NAME, newPkg + nm.substring(old.length()));
            }
        }
        ResXmlElement app = mf.getApplicationElement();
        ResXmlElement act = app.newElement("activity");
        setStr(act, "name", A_NAME, "com.liquidglass.kb.SettingsActivity");
        setBool(act, "exported", A_EXPORTED, true);
        setStr(act, "label", A_LABEL, "LiquidGboard");
        setRef(act, "theme", A_THEME, THEME_DAYNIGHT);
        setStr(act, "taskAffinity", A_TASK_AFFINITY, "");
        setBool(app, "allowBackup", A_ALLOW_BACKUP, false);
        setStr(app, "label", A_LABEL, "LiquidGboard");

        int off = 0;
        for (ResXmlElement c : children(app)) {
            String nm = str(c, A_NAME);
            if (nm == null) continue;
            for (String o : OFF) {
                if (nm.endsWith("." + o)) { setBool(c, "enabled", A_ENABLED, false); off++; }
            }
        }
        ResXmlElement root = mf.getDocumentElement();
        root.removeElementsIf(x -> {
            ResXmlElement el = (ResXmlElement) x;
            if (!"uses-permission".equals(el.getName())) return false;
            String nm = str(el, A_NAME);
            return nm != null && (nm.equals("android.permission.INJECT_KEY_EVENTS") || nm.equals("android.permission.GET_PACKAGE_SIZE")
                    || nm.contains("READ_DEVICE_ORIGIN_FIRST_PARTY"));
        });
        // a fresh versionCode so Gboard rebuilds its cached keyboard layouts (minutes since 1970)
        mf.setVersionCode((int) (176027078L + System.currentTimeMillis() / 60000L));
        log.line("  " + off + " telemetry / debug components off");
    }

    // ------------------------------------------------------------------ settings screens

    private ResFile xml(ApkModule m, String name) {
        for (ResFile f : m.listResFiles()) {
            Entry e = f.pickOne();
            if (e != null && "xml".equals(e.getTypeName()) && name.equals(e.getName())) return f;
        }
        return null;
    }

    private void settings(ApkModule m, String old) throws Exception {
        log.line("[10] LiquidGboard entry in Gboard's settings, Theme entry removed");
        boolean main = true;
        for (String name : new String[]{"settings", "settings_legacy"}) {
            ResFile f = xml(m, name);
            if (f == null) { if (main) die("settings screen"); continue; }
            ResXmlDocument doc = f.readAsXmlDocument();
            ResXmlElement root = doc.getDocumentElement();
            List<ResXmlElement> els = new ArrayList<>();
            all(root, els);
            ResXmlAttribute themeIcon = null;
            ResXmlElement theme = null;
            for (ResXmlElement e : els) {
                String tp = str(e, A_TARGET_PACKAGE);
                if (old.equals(tp)) setStr(e, "targetPackage", A_TARGET_PACKAGE, newPkg);
                String frag = str(e, A_FRAGMENT);
                if (frag != null && frag.endsWith("ThemeListingFragment")) { theme = e; themeIcon = attr(e, A_ICON); }
            }
            boolean present = false;
            for (ResXmlElement e : els) if ("liquid_glass_entry".equals(str(e, A_KEY))) present = true;
            if (!present) {
                ResXmlElement cat = root.newElementAt(0, "androidx.preference.PreferenceCategory");
                header(cat, themeIcon, "LiquidGboard", "Liquid glass, haptics and smart features", "liquid_glass_entry", null);
                header(cat, themeIcon, "Rambler & AI", "Next-gen voice typing and AI Writing Tools", "liquid_ai_entry", "ai");
            }
            if (theme != null) theme.removeSelf();
            doc.refreshFull();
            m.getZipEntryMap().add(new ByteInputSource(doc.getBytes(), f.getFilePath()));
            main = false;
        }
    }

    private void header(ResXmlElement parent, ResXmlAttribute icon, String title, String summary, String key, String section) {
        ResXmlElement h = parent.newElement("com.google.android.libraries.inputmethod.settings.widget.HeaderPreference");
        if (icon != null) {
            ResXmlAttribute a = h.getOrCreateAndroidAttribute("icon", A_ICON);
            a.setValueType(icon.getValueType());
            a.setData(icon.getData());
        } else {
            setRef(h, "icon", A_ICON, 0x01080049); // @android:drawable/ic_menu_preferences
        }
        setBool(h, "persistent", A_PERSISTENT, false);
        setStr(h, "title", A_TITLE, title);
        setStr(h, "summary", A_SUMMARY, summary);
        setBool(h, "selectable", A_SELECTABLE, true);
        setStr(h, "key", A_KEY, key);
        ResXmlElement in = h.newElement("intent");
        setStr(in, "targetPackage", A_TARGET_PACKAGE, newPkg);
        setStr(in, "action", A_ACTION, "android.intent.action.MAIN");
        setStr(in, "targetClass", A_TARGET_CLASS, "com.liquidglass.kb.SettingsActivity");
        if (section != null) {
            ResXmlElement ex = in.newElement("extra");
            setStr(ex, "name", A_NAME, "section");
            setStr(ex, "value", A_VALUE, section);
        }
    }
}
