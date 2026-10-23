package com.commitcraft.core.diff;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** git diff 解析器：把纯文本 diff 拆成文件级 / hunk 级 / 符号级三级结构 */
public final class DiffParser {

    private static final Pattern TYPE_DECL =
            Pattern.compile("(?:class|interface|enum|record)\\s+([A-Za-z_$][\\w$]*)");

    private static final Pattern FUNC_CALL =
            Pattern.compile("([A-Za-z_$][\\w$]*)\\s*\\(");

    private static final int MAX_SECTION_CHARS = 120;
    private static final String DIFF_GIT = "diff --git ";

    private DiffParser() {
    }

    /** 解析一段 unified diff。 */
    public static List<FileDiff> parse(String rawDiff) {
        List<FileDiff> result = new ArrayList<>();
        if (rawDiff == null || rawDiff.isBlank()) {
            return result;
        }

        String normalized = rawDiff.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);

        State st = new State();
        for (String line : lines) {
            if (line.startsWith(DIFF_GIT)) {
                emit(st, result);
                st.reset(extractPathFromDiffGit(line));
            } else if (line.startsWith("new file mode")) {
                st.type = FileDiff.ChangeType.ADDED;
            } else if (line.startsWith("deleted file mode")) {
                st.type = FileDiff.ChangeType.DELETED;
            } else if (line.startsWith("rename from ") || line.startsWith("rename to ")) {
                st.type = FileDiff.ChangeType.RENAMED;
            } else if (line.startsWith("Binary files ") || line.startsWith("GIT binary patch")) {
                st.binary = true;
            } else if (line.startsWith("+++ ") || line.startsWith("--- ")) {
                // 必须先于 '+' / '-' 分支处理，否则会把文件头当成增删行
                if (line.startsWith("+++ ")) {
                    String p = line.substring(4).trim();
                    if (!"/dev/null".equals(p)) {
                        st.path = stripPrefix(stripQuotes(p));
                    }
                }
            } else if (line.startsWith("@@")) {
                collectSymbols(line, st.symbols);
            } else if (line.startsWith("+")) {
                st.added.add(line.substring(1));
            } else if (line.startsWith("-")) {
                st.removed.add(line.substring(1));
            }
            // 其余为 index xxx、old mode、上下文行等，直接忽略
        }
        emit(st, result);
        return result;
    }

    private static String extractPathFromDiffGit(String line) {
        String rest = line.substring(DIFF_GIT.length()).trim();
        int idx = rest.lastIndexOf(" b/");
        if (idx >= 0) {
            return stripQuotes(rest.substring(idx + 3));
        }
        int space = rest.indexOf(' ');
        return stripQuotes(space > 0 ? rest.substring(0, space) : rest);
    }

    private static String stripPrefix(String path) {
        if (path.startsWith("a/") || path.startsWith("b/")) {
            return path.substring(2);
        }
        return path;
    }

    private static String stripQuotes(String path) {
        if (path.length() >= 2 && path.startsWith("\"") && path.endsWith("\"")) {
            return path.substring(1, path.length() - 1);
        }
        return path;
    }

    /** 从 hunk 头 @@ -1,7 +1,8 @@ public void submit(Order o) { 里抠出类名 / 方法名，作为"这段改的是什么"的语义线索。 */
    private static void collectSymbols(String hunkLine, Set<String> out) {
        int first = hunkLine.indexOf("@@");
        int second = hunkLine.indexOf("@@", first + 2);
        if (second < 0) {
            return;
        }
        String section = hunkLine.substring(second + 2).trim();
        if (section.isEmpty()) {
            return;
        }
        if (section.length() > MAX_SECTION_CHARS) {
            section = section.substring(0, MAX_SECTION_CHARS);
        }

        Matcher typeMatcher = TYPE_DECL.matcher(section);
        while (typeMatcher.find()) {
            out.add(typeMatcher.group(1));
        }

        Matcher funcMatcher = FUNC_CALL.matcher(section);
        while (funcMatcher.find()) {
            String name = funcMatcher.group(1);
            // 过滤 if/for/while 这类关键字，只保留有辨识度的标识符
            if (name.length() > 2 && !isKeyword(name)) {
                out.add(name);
            }
        }
    }

    private static boolean isKeyword(String word) {
        return switch (word) {
            case "if", "for", "while", "switch", "catch", "return", "new", "super", "this" -> true;
            default -> false;
        };
    }

    private static void emit(State st, List<FileDiff> out) {
        if (st.path == null && st.added.isEmpty() && st.removed.isEmpty()) {
            return;
        }
        String path = st.path == null ? "(unknown)" : st.path;
        out.add(new FileDiff(
                path,
                st.type,
                st.added.size(),
                st.removed.size(),
                List.copyOf(st.added),
                List.copyOf(st.removed),
                List.copyOf(st.symbols),
                st.binary));
    }

    private static final class State {
        private String path;
        private FileDiff.ChangeType type = FileDiff.ChangeType.MODIFIED;
        private boolean binary;
        private final List<String> added = new ArrayList<>();
        private final List<String> removed = new ArrayList<>();
        private final Set<String> symbols = new LinkedHashSet<>();

        private void reset(String initialPath) {
            this.path = initialPath;
            this.type = FileDiff.ChangeType.MODIFIED;
            this.binary = false;
            this.added.clear();
            this.removed.clear();
            this.symbols.clear();
        }
    }
}