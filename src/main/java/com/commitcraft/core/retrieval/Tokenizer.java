package com.commitcraft.core.retrieval;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 检索用分词器 */
public final class Tokenizer {

    private static final Pattern ASCII_WORD = Pattern.compile("[a-z0-9]+");
    private static final Pattern CAMEL_LOWER = Pattern.compile("([a-z0-9])([A-Z])");
    private static final Pattern CAMEL_UPPER = Pattern.compile("([A-Z]+)([A-Z][a-z])");

    private Tokenizer() {
    }

    public static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return tokens;
        }

        String prepped = CAMEL_LOWER.matcher(text).replaceAll("$1 $2");
        prepped = CAMEL_UPPER.matcher(prepped).replaceAll("$1 $2");
        prepped = prepped.toLowerCase(Locale.ROOT);

        Matcher m = ASCII_WORD.matcher(prepped);
        while (m.find()) {
            String word = m.group();
            if (word.length() > 1) {
                tokens.add(word);
            }
        }

        StringBuilder cjkRun = new StringBuilder();
        for (int i = 0; i < prepped.length(); i++) {
            char c = prepped.charAt(i);
            if (isCjk(c)) {
                cjkRun.append(c);
            } else if (!cjkRun.isEmpty()) {
                flushCjk(cjkRun, tokens);
                cjkRun.setLength(0);
            }
        }
        if (!cjkRun.isEmpty()) {
            flushCjk(cjkRun, tokens);
        }
        return tokens;
    }

    private static void flushCjk(StringBuilder run, List<String> tokens) {
        String s = run.toString();
        for (int i = 0; i < s.length(); i++) {
            tokens.add(String.valueOf(s.charAt(i)));
        }
        for (int i = 0; i + 1 < s.length(); i++) {
            tokens.add(s.substring(i, i + 2));
        }
    }

    private static boolean isCjk(char ch) {
        return Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN;
    }
}