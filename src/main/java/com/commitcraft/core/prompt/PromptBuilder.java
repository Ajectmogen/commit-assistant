package com.commitcraft.core.prompt;

import java.util.List;

public final class PromptBuilder {

    private static final int MAX_HISTORY_ITEM_CHARS = 120;
    private static final int MAX_SNIPPET_ITEMS = 3;

    private final int maxSubjectLength;
    private final String language;

    public PromptBuilder(int maxSubjectLength, String language) {
        this.maxSubjectLength = maxSubjectLength;
        this.language = language == null || language.isBlank() ? "en" : language.toLowerCase();
    }

    public String systemPrompt() {
        String subjectLanguage = "zh".equals(language) ? "简体中文" : "英文";
        return """
                你是一名严谨的资深软件工程师，负责根据代码变更（diff）生成规范的 Git 提交信息。

                【输出格式】严格遵循 Conventional Commits：
                <type>(<scope>): <subject>
                可选的空行 + 正文（用 - 作为列表符号）。

                【硬性约束】
                1. type 只能是以下之一：feat, fix, docs, style, refactor, perf, test, build, ci, chore, revert
                2. subject 使用%s祈使句，首字母小写，结尾不加句号，不超过 %d 个字符
                3. scope 只能是一个简短的模块名：纯小写，只含 a-z 0-9 . _ -，不超过 20 个字符；
                   禁止出现文件路径、带斜杠的包名、驼峰命名；拿不准就整个省略括号
                4. 正文说明"为什么这样改"，而不是逐行复述 diff；每行不超过 100 字符
                5. 只输出提交信息本身：不要解释、不要道歉、不要用 Markdown 代码块包裹
                6. 一个变更里混有多种 type 时，取影响面最大的那个
                7. 先问"这次改动让什么变了"：只动了测试文件→test；只动了构建脚本/依赖版本→build；
                   只加注释或文档→docs；换实现但行为不变→refactor；行为不变但更快更省→perf

                【type 判断优先级】
                - 新增对外能力 → feat；修复错误行为 → fix
                - 只改格式/缩进/空白 → style
                - 结构变化但行为不变 → refactor；行为不变但更快、更省内存、更少 IO → perf
                - 只改测试 → test；只改构建脚本或依赖 → build
                - 只改 CI 配置 → ci；只改文档或代码注释 → docs；杂项维护 → chore
                - 注意：新增测试文件属于 test（不是 feat）；改 pom.xml/package.json 的依赖或版本属于 build（不是 chore）
                """.formatted(subjectLanguage, maxSubjectLength);
    }

    /** 组装用户提示词。 */
    public String userPrompt(String renderedDiff, List<String> similarCommits, String userNote) {
        StringBuilder sb = new StringBuilder(512);
        // 小模型更关注末尾内容，把 diff 放在参考样本之后，避免照抄样本里的模块名和动作。
        if (similarCommits != null && !similarCommits.isEmpty()) {
            sb.append("下面是这个仓库历史上的几条提交信息，只用来对齐风格（措辞、大小写、scope 习惯），"
                    + "不要复用其中的内容：\n");
            int limit = Math.min(similarCommits.size(), MAX_SNIPPET_ITEMS);
            for (int i = 0; i < limit; i++) {
                sb.append(i + 1).append(". ").append(oneLine(similarCommits.get(i))).append('\n');
            }
            sb.append('\n');
        }
        sb.append("以下是本次要写的代码变更（已过滤 lock/构建产物等噪声文件，敏感信息已脱敏）：\n\n");
        sb.append("```diff\n").append(renderedDiff == null ? "" : renderedDiff.strip()).append("\n```\n");

        // 只改注释的变更补充一条事实说明，避免小模型判成 feat。
        if (isCommentOnly(renderedDiff)) {
            sb.append("\n补充事实：本次改动只涉及注释与说明文字，没有改变代码行为。\n");
        }

        if (userNote != null && !userNote.isBlank()) {
            sb.append("\n提交者补充说明（优先采纳）：\n").append(userNote.strip()).append('\n');
        }

        sb.append("\n请只根据上面这段 diff 输出一条提交信息，不要照搬历史里的模块名或动作。");
        return sb.toString();
    }

    /** 自修复提示词：把校验失败的原文与错误清单回传，要求模型只做最小修改 */
    public String repairPrompt(String invalidMessage, List<String> errors, String renderedDiff) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("你上一次生成的提交信息不符合规范，请修正后重新输出。\n\n");
        sb.append("【上一次的输出】\n").append(invalidMessage == null ? "" : invalidMessage.strip()).append("\n\n");
        sb.append("【校验失败原因】\n");
        if (errors != null) {
            for (String error : errors) {
                sb.append("- ").append(error).append('\n');
            }
        }
        if (renderedDiff != null && !renderedDiff.isBlank()) {
            sb.append("\n【原始变更（供参考，不要复述）】\n```diff\n")
                    .append(renderedDiff.strip()).append("\n```\n");
        }
        sb.append("\n只输出修正后的提交信息，不要解释改动原因。");
        return sb.toString();
    }

    public int maxSubjectLength() {
        return maxSubjectLength;
    }

    /** 判断渲染后的 diff 是否只包含注释增删，跳过渲染头、文件名行和空行。 */
    public static boolean isCommentOnly(String rendered) {
        if (rendered == null || rendered.isBlank()) {
            return false;
        }
        boolean sawChange = false;
        for (String line : rendered.split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            char first = line.charAt(0);
            if (first != '+' && first != '-') {
                continue;
            }
            if (line.startsWith("+++") || line.startsWith("---")) {
                continue;
            }
            String body = line.substring(1).strip();
            if (body.isEmpty()) {
                continue;
            }
            sawChange = true;
            if (!(body.startsWith("//") || body.startsWith("/*") || body.startsWith("*")
                    || body.startsWith("#") || body.startsWith("<!--"))) {
                return false;
            }
        }
        return sawChange;
    }

    private String oneLine(String commit) {
        if (commit == null) {
            return "";
        }
        String first = commit.strip();
        int newline = first.indexOf('\n');
        if (newline >= 0) {
            first = first.substring(0, newline);
        }
        first = first.strip();
        return first.length() <= MAX_HISTORY_ITEM_CHARS ? first : first.substring(0, MAX_HISTORY_ITEM_CHARS) + "...";
    }
}