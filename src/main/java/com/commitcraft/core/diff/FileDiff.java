package com.commitcraft.core.diff;

import java.util.List;

/** 单个文件的变更信息 —— diff 解析后的结构化结果 */
public record FileDiff(
        String path,
        ChangeType changeType,
        int addedLines,
        int removedLines,
        List<String> addedContent,
        List<String> removedContent,
        List<String> symbols,
        boolean binary
) {

    public enum ChangeType { ADDED, MODIFIED, DELETED, RENAMED }

    public int changedLines() {
        return addedLines + removedLines;
    }

    public boolean isDeleted() {
        return changeType == ChangeType.DELETED;
    }
}