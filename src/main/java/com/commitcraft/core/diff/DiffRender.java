package com.commitcraft.core.diff;

import java.util.List;

/** 把结构化 diff 渲染成"给模型看的上下文" */
public final class DiffRender {

    private static final int DEFAULT_MAX_LINES_PER_FILE = 60;
    private static final int MIN_FILE_BUDGET = 400;

    private DiffRender() {
    }

    public static String render(List<FileDiff> files, int maxChars) {
        return render(files, maxChars, DEFAULT_MAX_LINES_PER_FILE);
    }

    public static String render(List<FileDiff> files, int maxChars, int maxLinesPerFile) {
        if (files == null || files.isEmpty()) {
            return "(no effective change)";
        }

        StringBuilder head = new StringBuilder();
        int totalAdded = 0;
        int totalRemoved = 0;
        for (FileDiff f : files) {
            totalAdded += f.addedLines();
            totalRemoved += f.removedLines();
        }
        head.append("Files changed: ").append(files.size())
                .append(" (+").append(totalAdded).append(" / -").append(totalRemoved).append(")\n");

        int remaining = Math.max(MIN_FILE_BUDGET, maxChars - head.length());
        int perFileBudget = Math.max(MIN_FILE_BUDGET, remaining / files.size());

        StringBuilder out = new StringBuilder(head);
        for (FileDiff f : files) {
            String block = renderFile(f, perFileBudget, maxLinesPerFile);
            if (out.length() + block.length() > maxChars) {
                out.append("\n[... ").append(files.size()).append(" files total, remaining content truncated by budget]");
                break;
            }
            out.append(block);
        }
        return out.toString();
    }

    private static String renderFile(FileDiff f, int fileBudget, int maxLinesPerFile) {
        StringBuilder sb = new StringBuilder();
        sb.append('\n');
        sb.append(f.path())
                .append(" [").append(f.changeType().name()).append("] ")
                .append('+').append(f.addedLines())
                .append("/-").append(f.removedLines());

        if (!f.symbols().isEmpty()) {
            sb.append(" symbols: ");
            int i = 0;
            for (String s : f.symbols()) {
                if (i++ > 0) {
                    sb.append(',');
                }
                sb.append(s);
                if (i >= 5) {
                    break;
                }
            }
        }
        sb.append('\n');

        int emitted = 0;
        int omitted = 0;
        int fileStart = sb.length();

        // 先删后增：让模型看到"改之前"到"改之后"的因果关系
        for (String line : f.removedContent()) {
            if (emitted >= maxLinesPerFile || sb.length() - fileStart > fileBudget) {
                omitted++;
                continue;
            }
            sb.append("- ").append(truncate(line, 200)).append('\n');
            emitted++;
        }
        for (String line : f.addedContent()) {
            if (emitted >= maxLinesPerFile || sb.length() - fileStart > fileBudget) {
                omitted++;
                continue;
            }
            sb.append("+ ").append(truncate(line, 200)).append('\n');
            emitted++;
        }
        if (omitted > 0) {
            sb.append("... (").append(omitted).append(" lines omitted)\n");
        }
        return sb.toString();
    }

    private static String truncate(String line, int max) {
        if (line == null) {
            return "";
        }
        String trimmed = line.stripTrailing();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max) + " ...";
    }
}