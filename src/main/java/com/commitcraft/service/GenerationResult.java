package com.commitcraft.service;

import java.util.List;

/** 一次生成任务的最终产物。 */
public record GenerationResult(String message,
                               boolean valid,
                               List<String> errors,
                               String model,
                               List<String> retrieved,
                               long elapsedMs,
                               boolean fromCache,
                               int attempts) {
}