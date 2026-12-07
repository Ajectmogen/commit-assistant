package com.commitcraft.core.validate;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conventional Commits 规范校验器 */
public final class ConventionalCommitValidator {

    private static final Set<String> ALLOWED_TYPES = Set.of(
            "feat", "fix", "docs", "style", "refactor", "perf",
            "test", "build", "ci", "chore", "revert");

    private static final Pattern HEADER = Pattern.compile(
            "^([a-z]+)(?:\\(([a-z0-9][a-z0-9._/-]{0,31})\\))?(!)?: (\\S.*)$");

    /** 宽松版头部，用于提取 scope 并归一化，之后再交给 HEADER 严格校验。 */
    private static final Pattern HEADER_PARTS = Pattern.compile(
            "^([a-z]+)\\(([^)]*)\\)(!)?: (.*)$");

    private static final int MAX_SCOPE_LENGTH = 32;

    private static final int MAX_BODY_LINE = 100;

    private ConventionalCommitValidator() {
    }

    /** 校验结果。 */
    public record Result(boolean valid, List<String> errors, String normalized) {
        public static Result fail(List<String> errors, String normalized) {
            return new Result(false, List.copyOf(errors), normalized);
        }
    }

    /** 归一化：把模型的"输出腔调"剥掉，只留提交信息本身 */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\r\n", "\n").replace('\r', '\n').trim();

        // 1. 去掉首尾的 ``` / ```text / ```java 代码块
        text = text.replaceAll("(?s)^```[a-zA-Z]*\\s*", "").replaceAll("(?s)\\s*```$", "");

        // 2. 去掉模型附加的开场白
        text = text.replaceAll("(?i)^(here is|here's|this is|the commit message is)[^\\n]*:\\s*", "");
        text = text.replaceAll("^(提交信息|Commit Message|commit message)[:：]\\s*", "");

        // 3. 去掉整体包裹的引号
        if (text.length() >= 2
                && ((text.startsWith("\"") && text.endsWith("\""))
                    || (text.startsWith("'") && text.endsWith("'"))
                    || (text.startsWith("`") && text.endsWith("`")))) {
            text = text.substring(1, text.length() - 1);
        }

        // 4. 连续空行压缩为一行，去掉行尾空格
        //    注意：空行本身是有语义的 —— subject 与 body 之间必须保留一个空行，
        //    所以这里必须"保留一个空行"而不是"把空行删掉"。
        String[] lines = text.split("\n", -1);
        List<String> kept = new ArrayList<>();
        boolean lastBlank = true;
        for (String line : lines) {
            String l = line.strip();
            if (l.isEmpty()) {
                if (!lastBlank && !kept.isEmpty()) {
                    kept.add("");
                }
                lastBlank = true;
            } else {
                kept.add(l);
                lastBlank = false;
            }
        }
        return fixScope(String.join("\n", kept).trim());
    }

    /** 把模型写进 scope 的完整路径修剪成模块名，避免为格式问题重新生成。 */
    private static String fixScope(String text) {
        if (text.isEmpty()) {
            return text;
        }
        int newline = text.indexOf('\n');
        String header = newline < 0 ? text : text.substring(0, newline);
        String rest = newline < 0 ? "" : text.substring(newline);

        Matcher m = HEADER_PARTS.matcher(header);
        if (!m.matches()) {
            return text;
        }
        String scope = m.group(2) == null ? "" : m.group(2).trim();
        if (scope.isEmpty()) {
            return text;
        }
        // 有目录时取所在目录名，只有文件名时去掉扩展名
        scope = scope.replace('\\', '/');
        int lastSlash = scope.lastIndexOf('/');
        String last = lastSlash >= 0 ? scope.substring(lastSlash + 1) : scope;
        if (last.matches("(?i).+\\.[a-z0-9]{1,8}")) {
            scope = lastSlash > 0 ? scope.substring(0, lastSlash) : last.replaceAll("(?i)\\.[a-z0-9]{1,8}$", "");
            int parent = scope.lastIndexOf('/');
            if (parent >= 0) {
                scope = scope.substring(parent + 1);
            }
        } else if (lastSlash >= 0) {
            scope = last;
        }
        scope = scope.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "");
        if (scope.length() > MAX_SCOPE_LENGTH) {
            scope = scope.substring(0, MAX_SCOPE_LENGTH);
        }
        String bang = m.group(3) == null ? "" : m.group(3);
        // 中文句号是输入法噪声，英文句号仍交由校验器报错
        String subject = m.group(4).replaceAll("。\\s*$", "").trim();
        if (scope.isEmpty()) {
            return m.group(1) + bang + ": " + subject + rest;
        }
        return m.group(1) + "(" + scope + ")" + bang + ": " + subject + rest;
    }

    public static Result validate(String message, int maxSubjectLength) {
        String normalized = normalize(message);
        List<String> errors = new ArrayList<>();

        if (normalized.isEmpty()) {
            return Result.fail(List.of("输出为空"), normalized);
        }

        String[] lines = normalized.split("\n", -1);
        String header = lines[0];

        Matcher m = HEADER.matcher(header);
        if (!m.matches()) {
            errors.add("首行不符合 `<type>(<scope>): <subject>` 格式，实际为: " + truncate(header, 80));
        } else {
            String type = m.group(1);
            String subject = m.group(4);

            if (!ALLOWED_TYPES.contains(type)) {
                errors.add("type 不合法: `" + type + "`，必须是 " + new LinkedHashSet<>(ALLOWED_TYPES));
            }
            if (subject.length() > maxSubjectLength) {
                errors.add("subject 超长: " + subject.length() + " > " + maxSubjectLength);
            }
            if (subject.endsWith(".") || subject.endsWith("。")) {
                errors.add("subject 结尾不应带句号");
            }
            if (!subject.isEmpty() && Character.isUpperCase(subject.charAt(0)) && isAscii(subject.charAt(0))) {
                errors.add("subject 首字母应小写（英文时）");
            }
        }

        if (lines.length > 1 && !lines[1].isBlank()) {
            errors.add("body 与 subject 之间必须有一个空行");
        }

        for (int i = 1; i < lines.length; i++) {
            if (lines[i].length() > MAX_BODY_LINE) {
                errors.add("第 " + (i + 1) + " 行超过 " + MAX_BODY_LINE + " 字符");
                break;
            }
        }

        if (errors.isEmpty()) {
            return new Result(true, List.of(), normalized);
        }
        return Result.fail(errors, normalized);
    }

    public static String extractType(String message) {
        if (message == null || message.isEmpty()) {
            return "";
        }
        Matcher m = HEADER.matcher(message.split("\n", 2)[0]);
        return m.matches() ? m.group(1) : "";
    }

    public static Set<String> allowedTypes() {
        return ALLOWED_TYPES;
    }

    private static boolean isAscii(char c) {
        return c < 128;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}