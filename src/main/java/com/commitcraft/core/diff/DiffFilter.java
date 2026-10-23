package com.commitcraft.core.diff;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** diff 噪声过滤器 */
public final class DiffFilter {

    private static final Set<String> NOISE_SUFFIX = Set.of(
            ".lock", ".min.js", ".min.css", ".map", ".svg", ".png", ".jpg", ".jpeg",
            ".gif", ".ico", ".bmp", ".webp", ".pdf", ".zip", ".tar", ".gz", ".jar",
            ".war", ".class", ".exe", ".dll", ".so", ".woff", ".woff2", ".ttf", ".eot");

    private static final Set<String> NOISE_FILENAME = Set.of(
            "package-lock.json", "yarn.lock", "pnpm-lock.yaml", "npm-shrinkwrap.json",
            "gradlew", "gradlew.bat", "mvnw", "mvnw.cmd", "go.sum");

    private static final List<String> NOISE_SEGMENT = List.of(
            "node_modules/", "/target/", "/build/", "/dist/", "/out/",
            "/.idea/", "/.gradle/", "/.mvn/", "/__pycache__/");

    private DiffFilter() {
    }

    public static Result filter(List<FileDiff> files) {
        List<FileDiff> kept = new ArrayList<>();
        List<String> skipped = new ArrayList<>();

        for (FileDiff f : files) {
            String path = f.path() == null ? "" : f.path();
            String lower = path.toLowerCase();

            if (f.binary()) {
                skipped.add(path + " (binary)");
                continue;
            }
            if (isNoisePath(lower)) {
                skipped.add(path + " (noise path)");
                continue;
            }
            if (isWhitespaceOnly(f)) {
                skipped.add(path + " (whitespace only)");
                continue;
            }
            if (f.changedLines() == 0) {
                skipped.add(path + " (no content change)");
                continue;
            }
            kept.add(f);
        }
        return new Result(kept, skipped);
    }

    private static boolean isNoisePath(String lowerPath) {
        String fileName = lowerPath.substring(lowerPath.lastIndexOf('/') + 1);
        if (NOISE_FILENAME.contains(fileName)) {
            return true;
        }
        for (String suffix : NOISE_SUFFIX) {
            if (lowerPath.endsWith(suffix)) {
                return true;
            }
        }
        String wrapped = "/" + lowerPath;
        for (String segment : NOISE_SEGMENT) {
            if (wrapped.contains(segment)) {
                return true;
            }
        }
        return false;
    }

    /** 判断是否只是空白/格式变化：把两侧所有空白去掉后内容完全相同 */
    private static boolean isWhitespaceOnly(FileDiff f) {
        if (f.addedContent().isEmpty() || f.removedContent().isEmpty()) {
            return false;
        }
        return squash(f.addedContent()).equals(squash(f.removedContent()));
    }

    private static String squash(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (!Character.isWhitespace(c)) {
                    sb.append(c);
                }
            }
        }
        return sb.toString();
    }

    public record Result(List<FileDiff> kept, List<String> skipped) {
        public int skippedCount() {
            return skipped.size();
        }
    }
}