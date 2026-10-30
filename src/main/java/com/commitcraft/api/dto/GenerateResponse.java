package com.commitcraft.api.dto;

import com.commitcraft.service.GenerationResult;
import com.commitcraft.service.PreparedDiff;

import java.util.List;

public record GenerateResponse(String message,
                               boolean valid,
                               List<String> errors,
                               String model,
                               List<String> retrieved,
                               long elapsedMs,
                               boolean fromCache,
                               int attempts,
                               ContextSummary context) {

    public record ContextSummary(int fileCount,
                                 int addedLines,
                                 int removedLines,
                                 int skippedFiles,
                                 List<String> skippedSample,
                                 List<String> maskedSecrets,
                                 int estimatedTokens,
                                 double compressionRatio) {

        public static ContextSummary of(PreparedDiff p) {
            return new ContextSummary(p.fileCount(), p.addedLines(), p.removedLines(),
                    p.skippedFiles(), p.skippedSample(), p.maskedSecrets(),
                    p.estimatedTokens(),
                    Math.round(p.compressionRatio() * 1000) / 1000.0);
        }
    }

    public static GenerateResponse of(GenerationResult r, PreparedDiff p) {
        return new GenerateResponse(r.message(), r.valid(), r.errors(), r.model(), r.retrieved(),
                r.elapsedMs(), r.fromCache(), r.attempts(), ContextSummary.of(p));
    }
}