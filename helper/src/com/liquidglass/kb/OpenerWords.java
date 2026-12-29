package com.liquidglass.kb;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The rules behind {@link PureOpeners}, without Android: what counts as a first word, and which ones lead. */
final class OpenerWords {
    private OpenerWords() {}

    private static final int LONGEST = 20, KEPT = 40, FULL = 200, SEEN = 2, SHOWN = 3;

    /** Where the first word ends; the text's length while it is still being typed. */
    private static int end(String s, int from) {
        int i = from;
        while (i < s.length()) {
            int c = s.codePointAt(i);
            boolean inner = (c == '\'' || c == '\u2019' || c == '-') && i > from && i + 1 < s.length() && Character.isLetter(s.codePointAt(i + 1));
            int t = Character.getType(c);
            boolean mark = t == Character.NON_SPACING_MARK || t == Character.COMBINING_SPACING_MARK || c == 0x200c || c == 0x200d;
            if (!Character.isLetterOrDigit(c) && !inner && !mark) break;
            i += Character.charCount(c);
        }
        return i;
    }

    private static int start(String s) {
        int i = 0;
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }

    /** The first word is finished: something follows it. A trailing ' or - may still belong to it. */
    static boolean complete(String s) {
        int a = start(s), b = end(s, a);
        return b < s.length() && !(b == s.length() - 1 && b > a && "'\u2019-".indexOf(s.charAt(b)) >= 0);
    }

    /** The message's first word in small letters, or null when it isn't one worth keeping: numbers, codes, links, addresses. */
    static String first(String s, String lang) {
        int a = start(s), b = end(s, a);
        if (b == a || b - a > LONGEST) return null;
        if (b < s.length() && "@/:_#\\".indexOf(s.charAt(b)) >= 0) return null;
        if (b + 1 < s.length() && s.charAt(b) == '.' && Character.isLetterOrDigit(s.charAt(b + 1))) return null;     // example.com
        String w = s.substring(a, b);
        for (int i = 0; i < w.length(); i += Character.charCount(w.codePointAt(i))) {
            int c = w.codePointAt(i);
            if (Character.isDigit(c) || unspaced(c)) return null;
        }
        return w.toLowerCase(Locale.forLanguageTag(lang));
    }

    /** Scripts written without spaces: the "first word" would be the whole sentence. */
    private static boolean unspaced(int c) {
        Character.UnicodeScript u = Character.UnicodeScript.of(c);
        return u == Character.UnicodeScript.HAN || u == Character.UnicodeScript.HIRAGANA || u == Character.UnicodeScript.KATAKANA
                || u == Character.UnicodeScript.THAI || u == Character.UnicodeScript.LAO || u == Character.UnicodeScript.KHMER
                || u == Character.UnicodeScript.MYANMAR;
    }

    /** "hey=5 yo=3", the word used last first. */
    static String add(String saved, String word) {
        Map<String, Integer> old = parse(saved), m = new LinkedHashMap<>();
        Integer n = old.remove(word);
        m.put(word, (n == null ? 0 : n) + 1);
        m.putAll(old);
        int sum = 0;
        for (int v : m.values()) sum += v;
        StringBuilder sb = new StringBuilder();
        int kept = 0;
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            int v = sum > FULL ? e.getValue() / 2 : e.getValue();      // old habits fade
            if (v == 0 || kept++ >= KEPT) continue;
            sb.append(sb.length() > 0 ? " " : "").append(e.getKey()).append('=').append(v);
        }
        return sb.toString();
    }

    /** The user's three most used first words, none before there are three; one that was used only once doesn't count. */
    static String[] top(String saved, String lang, boolean capital) {
        List<Map.Entry<String, Integer>> l = new ArrayList<>(parse(saved).entrySet());
        l.removeIf(e -> e.getValue() < SEEN);
        l.sort((x, y) -> y.getValue() - x.getValue());                  // stable: the more recent of two equals leads
        String[] r = new String[l.size() < SHOWN ? 0 : SHOWN];
        for (int i = 0; i < r.length; i++) r[i] = shown(l.get(i).getKey(), lang, capital);
        return r;
    }

    private static String shown(String w, String lang, boolean capital) {
        boolean me = "en".equals(lang) && (w.equals("i") || w.startsWith("i'") || w.startsWith("i\u2019"));
        if (!capital && !me) return w;
        int n = Character.charCount(w.codePointAt(0));
        return w.substring(0, n).toUpperCase(Locale.forLanguageTag(lang)) + w.substring(n);
    }

    private static Map<String, Integer> parse(String saved) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (String p : saved.split(" ")) {
            int eq = p.lastIndexOf('=');
            if (eq <= 0) continue;
            try { m.put(p.substring(0, eq), Integer.parseInt(p.substring(eq + 1))); } catch (NumberFormatException ignored) {}
        }
        return m;
    }
}
