package com.commitcraft.service;

import java.util.List;

/** diff 预处理结果：把"原始 git diff 文本"变成"能直接塞进提示词的上下文" */
public record PreparedDiff(String rendered,
                           int fileCount,
                           int addedLines,
                           int removedLines,
                           int skippedFiles,
                           List<String> skippedSample,
                           List<String> maskedSecrets,
                           int estimatedTokens,
                           String query,
                           int rawChars) {

    public double compressionRatio() {
        return rawChars == 0 ? 1.0 : (double) rendered.length() / rawChars;
    }

    public boolean isEmpty() {
        return fileCount == 0;
    }
}