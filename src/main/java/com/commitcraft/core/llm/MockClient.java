package com.commitcraft.core.llm;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MockClient implements LlmClient {

    private static final Pattern FILE_LINE =
            Pattern.compile("(?m)^(\\S+)\\s+\\[(ADDED|MODIFIED|DELETED|RENAMED)]");

    private static final String HISTORY_MARKER = "下面是这个仓库历史上的几条提交信息";
    private static final String DIFF_MARKER = "以下是本次要写的代码变更";

    private static final String[][] TYPE_HINTS = {
            {"fix", "bug", "修复", "错误", "异常", "空指针", "crash"},
            {"refactor", "重构", "rename", "重命名", "extract", "抽"},
            {"perf", "性能", "optimiz", "优化", "slow", "缓存"},
            {"test", "测试", "junit", "spec"},
            {"docs", "文档", "readme", "注释", "comment"},
            {"ci", "workflow", "pipeline", "github action"},
            {"build", "pom.xml", "package.json", "gradle", "依赖", "dependency"},
            {"style", "格式", "缩进", "空白", "whitespace"},
            {"feat", "新增", "支持", "feature"},
    };

    /** 弱信号词，主表全部未命中时才参与判断，避免把 refactor、feat 误判成 fix。 */
    private static final String[][] WEAK_HINTS = {
            {"fix", "为空", "无法", "判空", "空判断", "guard", "校验"},
    };

    /** 从 DiffRender 输出的 symbols 行取第一个符号作为 subject 线索。 */
    private static final Pattern SYMBOLS_LINE = Pattern.compile("symbols:\\s*([^\\n]+)");

    @Override
    public String name() {
        return "mock";
    }

    @Override
    public String chat(String system, String user) {
        return compose(user);
    }

    @Override
    public void chatStream(String system, String user, Consumer<String> onDelta) {
        String text = compose(user);
        // 按行分块，模拟真实流式节奏，便于前端验证 SSE 增量渲染
        for (String piece : chunks(text)) {
            try {
                Thread.sleep(30);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new LlmException("流式输出被中断", e);
            }
            onDelta.accept(piece);
        }
    }

    public String compose(String prompt) {
        String signal = signalText(prompt);
        List<String> paths = new ArrayList<>();
        Set<String> kinds = new LinkedHashSet<>();
        Matcher m = FILE_LINE.matcher(signal);
        while (m.find()) {
            paths.add(m.group(1));
            kinds.add(m.group(2));
        }

        String type = detectType(signal, kinds);
        String scope = detectScope(paths);
        String subject = subject(paths, kinds, signal);

        StringBuilder sb = new StringBuilder();
        sb.append(type);
        if (!scope.isEmpty()) {
            sb.append('(').append(scope).append(')');
        }
        sb.append(": ").append(subject);

        if (!paths.isEmpty()) {
            sb.append("\n\n");
            int limit = Math.min(paths.size(), 5);
            for (int i = 0; i < limit; i++) {
                sb.append("- ").append(paths.get(i)).append('\n');
            }
            if (paths.size() > limit) {
                sb.append("- ... 以及另外 ").append(paths.size() - limit).append(" 个文件\n");
            }
        }
        return sb.toString().trim();
    }

    /** 截取提示词中的 diff 章节，排除历史样本对关键词判断的干扰。 */
    private String signalText(String prompt) {
        if (prompt == null) {
            return "";
        }
        // 参考样本排在 diff 之前，从 diff 章节起截取即可排除样本内容。
        int diffStart = prompt.indexOf(DIFF_MARKER);
        if (diffStart >= 0) {
            return prompt.substring(diffStart);
        }
        int refStart = prompt.indexOf(HISTORY_MARKER);
        if (refStart < 0) {
            return prompt;
        }
        int refEnd = prompt.indexOf("\n提交者补充说明", refStart);
        if (refEnd < 0) {
            refEnd = prompt.indexOf("\n请只根据", refStart);
        }
        if (refEnd < 0) {
            refEnd = prompt.length();
        }
        return prompt.substring(0, refStart) + prompt.substring(refEnd);
    }

    private String detectType(String prompt, Set<String> kinds) {
        String lower = prompt == null ? "" : prompt.toLowerCase(Locale.ROOT);
        String strong = matchGroup(lower, TYPE_HINTS);
        if (strong != null) {
            return strong;
        }
        String weak = matchGroup(lower, WEAK_HINTS);
        if (weak != null) {
            return weak;
        }
        return kinds.contains("ADDED") ? "feat" : "chore";
    }

    private static String matchGroup(String lower, String[][] groups) {
        for (String[] group : groups) {
            for (int i = 1; i < group.length; i++) {
                if (hits(lower, group[i])) {
                    return group[0];
                }
            }
        }
        return null;
    }

    /** 关键词命中判断 */
    private static boolean hits(String lower, String hint) {
        if (hint.chars().anyMatch(c -> c > 127)) {
            return lower.contains(hint);
        }
        return Pattern.compile("(?<![a-z])" + Pattern.quote(hint)).matcher(lower).find();
    }

    private String detectScope(List<String> paths) {
        if (paths.isEmpty()) {
            return "";
        }
        String path = paths.get(0);
        int slash = path.lastIndexOf('/');
        if (slash <= 0) {
            return "";
        }
        String dir = path.substring(0, slash);
        int prev = dir.lastIndexOf('/');
        String leaf = prev < 0 ? dir : dir.substring(prev + 1);
        // 通用目录名做 scope 没有区分度，宁可省略
        if (leaf.isEmpty() || leaf.equals("main") || leaf.equals("java") || leaf.equals("src")
                || leaf.equals("com") || leaf.equals("test")) {
            return "";
        }
        return leaf.length() > 24 ? leaf.substring(0, 24) : leaf.toLowerCase(Locale.ROOT);
    }

    private String subject(List<String> paths, Set<String> kinds, String signal) {
        if (paths.isEmpty()) {
            return "update project files";
        }
        if (paths.size() == 1 && kinds.size() == 1 && kinds.contains("DELETED")) {
            return "remove " + simpleName(paths.get(0));
        }
        if (paths.size() == 1 && kinds.size() == 1 && kinds.contains("ADDED")) {
            return "add " + simpleName(paths.get(0));
        }
        // 多文件改动通常是主文件加配套文件，用主文件的方法名做 subject 比罗列文件数更具体
        String symbol = firstSymbol(signal);
        if (!symbol.isEmpty()) {
            return "guard " + symbol;
        }
        if (paths.size() == 1) {
            return "update " + simpleName(paths.get(0));
        }
        return "update " + paths.size() + " files";
    }

    /** 取 symbols 行的第一个符号。 */
    private String firstSymbol(String signal) {
        Matcher m = SYMBOLS_LINE.matcher(signal);
        if (!m.find()) {
            return "";
        }
        for (String token : m.group(1).split(",")) {
            String s = token.trim();
            if (!s.isEmpty() && !s.equals(",") && s.length() <= 32) {
                return s;
            }
        }
        return "";
    }

    private String simpleName(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    private List<String> chunks(String text) {
        List<String> out = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            out.add(line + "\n");
        }
        return out;
    }
}