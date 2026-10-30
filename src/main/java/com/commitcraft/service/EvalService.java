package com.commitcraft.service;

import com.commitcraft.core.validate.ConventionalCommitValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@Service
public class EvalService {

    private static final Logger log = LoggerFactory.getLogger(EvalService.class);
    private static final String DEFAULT_SET = "samples/eval-set.txt";

    private final GenerationService generation;

    public EvalService(GenerationService generation) {
        this.generation = generation;
    }

    public record CaseResult(int index, String expectedType, String actualType,
                             boolean valid, long elapsedMs, String message) {
    }

    public record EvalSummary(int total, int validCount, int typeMatched,
                              double validRate, double typeAccuracy, long avgLatencyMs,
                              List<CaseResult> cases) {
    }

    public EvalSummary run() {
        List<Case> cases = load();
        List<CaseResult> results = new ArrayList<>(cases.size());
        int validCount = 0;
        int typeMatched = 0;
        long totalMs = 0;

        for (int i = 0; i < cases.size(); i++) {
            Case c = cases.get(i);
            long start = System.currentTimeMillis();
            String message;
            boolean valid = false;
            String actualType = "?";
            try {
                Generated generated = generation.generate(c.diff(), c.note());
                message = generated.result().message();
                valid = generated.result().valid();
                actualType = ConventionalCommitValidator.extractType(message);
            } catch (RuntimeException e) {
                message = "[生成失败] " + e.getMessage();
            }
            long elapsed = System.currentTimeMillis() - start;
            totalMs += elapsed;
            if (valid) {
                validCount++;
            }
            if (c.expectedType().equals(actualType)) {
                typeMatched++;
            }
            results.add(new CaseResult(i + 1, c.expectedType(), actualType, valid, elapsed, message));
        }

        int total = cases.size();
        double validRate = total == 0 ? 0 : (double) validCount / total;
        double typeAccuracy = total == 0 ? 0 : (double) typeMatched / total;
        long avg = total == 0 ? 0 : totalMs / total;
        log.info("评测完成：{}/{} 格式合规，{}/{} type 命中，平均 {} ms", validCount, total, typeMatched, total, avg);
        return new EvalSummary(total, validCount, typeMatched, validRate, typeAccuracy, avg, results);
    }

    private record Case(String expectedType, String note, String diff) {
    }

    private List<Case> load() {
        List<Case> cases = new ArrayList<>();
        String content;
        try {
            content = new ClassPathResource(DEFAULT_SET).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("评测集读取失败：{}", e.getMessage());
            return cases;
        }

        // 以 "### expected: <type>" 为分隔符切块，剩余部分即 diff
        String[] blocks = content.split("(?m)^### expected:");
        for (int i = 1; i < blocks.length; i++) {
            String block = blocks[i];
            int firstLineEnd = block.indexOf('\n');
            if (firstLineEnd < 0) {
                continue;
            }
            String expected = block.substring(0, firstLineEnd).strip().toLowerCase();
            String body = block.substring(firstLineEnd + 1);
            String note = "";
            if (body.startsWith("### note:")) {
                int end = body.indexOf('\n');
                note = end < 0 ? body.substring(9).strip() : body.substring(9, end).strip();
                body = end < 0 ? "" : body.substring(end + 1);
            }
            if (!body.isBlank()) {
                cases.add(new Case(expected, note, body));
            }
        }
        return cases;
    }
}