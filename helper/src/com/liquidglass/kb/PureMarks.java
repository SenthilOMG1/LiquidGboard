package com.liquidglass.kb;

/** Punctuation as each language writes it, for the bar in Pure mode while Gboard has no word to suggest. */
final class PureMarks {
    private PureMarks() {}

    /** , . ? ! as the language writes them. */
    static String[] of(String lang) {
        switch (lang) {
            case "ar": case "fa": case "ps": case "ckb": case "sd": return new String[]{"\u060c", ".", "\u061f", "!"};
            case "ur": return new String[]{"\u060c", "\u06d4", "\u061f", "!"};
            case "hi": case "mr": case "ne": case "bn": case "as": case "sa": return new String[]{",", "\u0964", "?", "!"};
            case "zh": case "yue": return new String[]{"\uff0c", "\u3002", "\uff1f", "\uff01"};
            case "ja": return new String[]{"\u3001", "\u3002", "\uff1f", "\uff01"};
            case "el": return new String[]{",", ".", ";", "!"};
            case "hy": return new String[]{",", "\u0589", "\u055e", "\u055c"};
            default: return new String[]{",", ".", "?", "!"};
        }
    }
}
