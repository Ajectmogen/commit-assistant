package com.commitcraft.core.token;

/** 轻量 token 估算器 */
public final class TokenEstimator {

    private static final double CHARS_PER_TOKEN_LATIN = 3.5;

    private TokenEstimator() {
    }

    public static int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int cjk = 0;
        int latin = 0;
        for (int i = 0; i < text.length(); i++) {
            if (isCjk(text.charAt(i))) {
                cjk++;
            } else {
                latin++;
            }
        }
        return cjk + (int) Math.ceil(latin / CHARS_PER_TOKEN_LATIN);
    }

    private static boolean isCjk(char ch) {
        Character.UnicodeScript script = Character.UnicodeScript.of(ch);
        return script == Character.UnicodeScript.HAN
                || script == Character.UnicodeScript.HIRAGANA
                || script == Character.UnicodeScript.KATAKANA
                || script == Character.UnicodeScript.HANGUL;
    }
}