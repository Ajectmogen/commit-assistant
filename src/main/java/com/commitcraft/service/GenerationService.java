package com.commitcraft.service;

import com.commitcraft.config.AssistantProperties;
import com.commitcraft.core.llm.LlmClient;
import com.commitcraft.core.llm.LlmException;
import com.commitcraft.core.prompt.PromptBuilder;
import com.commitcraft.core.retrieval.Tokenizer;
import com.commitcraft.core.validate.ConventionalCommitValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 生成编排：预处理 → 检索 → 组装提示词 → 调用模型 → 校验 → 自修复 → 缓存 */
@Service
public class GenerationService {

    private static final Logger log = LoggerFactory.getLogger(GenerationService.class);

    private final DiffIntake intake;
    private final CommitHistoryStore history;
    private final PromptBuilder prompts;
    private final LlmClient llm;
    private final AssistantProperties props;

    private final Map<String, GenerationResult> cache;

    public GenerationService(DiffIntake intake, CommitHistoryStore history,
                             PromptBuilder prompts, LlmClient llm, AssistantProperties props) {
        this.intake = intake;
        this.history = history;
        this.prompts = prompts;
        this.llm = llm;
        this.props = props;
        int capacity = Math.max(16, props.getGeneration().getCacheSize());
        this.cache = Collections.synchronizedMap(new LinkedHashMap<>(capacity, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, GenerationResult> eldest) {
                return size() > capacity;
            }
        });
    }


    public Generated generate(String rawDiff, String userNote) {
        long start = System.currentTimeMillis();
        PreparedDiff prepared = intake.prepare(rawDiff);
        if (prepared.isEmpty()) {
            throw new IllegalArgumentException("diff 中没有可分析的代码变更（可能全部是 lock/构建产物，或文本格式不正确）");
        }

        String cacheKey = cacheKey(rawDiff, userNote);
        if (props.getGeneration().isCacheEnabled()) {
            GenerationResult hit = cache.get(cacheKey);
            if (hit != null) {
                log.debug("命中缓存: {}", cacheKey.substring(0, 12));
                return new Generated(new GenerationResult(hit.message(), hit.valid(), hit.errors(), hit.model(),
                        hit.retrieved(), System.currentTimeMillis() - start, true, 0), prepared);
            }
        }

        List<String> retrieved = retrieve(prepared);
        String system = prompts.systemPrompt();
        String user = prompts.userPrompt(prepared.rendered(), retrieved, userNote);

        String raw = llm.chat(system, user);
        GenerationResult result = validateAndRepair(raw, prepared, retrieved, system, start);

        if (props.getGeneration().isCacheEnabled()) {
            cache.put(cacheKey, result);
        }
        return new Generated(result, prepared);
    }

    /** 流式生成：模型每吐一个字就回调一次，结束后再做规范化与校验 */
    public GenerationResult generateStream(String rawDiff, String userNote,
                                           java.util.function.Consumer<StreamContext> onStart,
                                           java.util.function.Consumer<String> onDelta) {
        long start = System.currentTimeMillis();
        PreparedDiff prepared = intake.prepare(rawDiff);
        if (prepared.isEmpty()) {
            throw new IllegalArgumentException("diff 中没有可分析的代码变更（可能全部是 lock/构建产物，或文本格式不正确）");
        }

        List<String> retrieved = retrieve(prepared);
        if (onStart != null) {
            onStart.accept(new StreamContext(prepared, retrieved));
        }

        StringBuilder accumulator = new StringBuilder(256);
        llm.chatStream(prompts.systemPrompt(),
                prompts.userPrompt(prepared.rendered(), retrieved, userNote),
                delta -> {
                    accumulator.append(delta);
                    if (onDelta != null) {
                        onDelta.accept(delta);
                    }
                });

        return validateAndRepair(accumulator.toString(), prepared, retrieved, prompts.systemPrompt(), start);
    }


    public PreparedDiff prepare(String rawDiff) {
        return intake.prepare(rawDiff);
    }

    public List<String> retrieve(PreparedDiff prepared) {
        int topK = props.getRetrieval().getTopK();
        return history.search(prepared.query(), topK);
    }

    public String systemPrompt() {
        return prompts.systemPrompt();
    }

    public String userPrompt(PreparedDiff prepared, List<String> retrieved, String userNote) {
        return prompts.userPrompt(prepared.rendered(), retrieved, userNote);
    }

    /** 流式结束后统一收口：规范化 + 校验 + 必要时自修复。 */
    public GenerationResult complete(String raw, PreparedDiff prepared, List<String> retrieved, long startedAt) {
        return validateAndRepair(raw, prepared, retrieved, prompts.systemPrompt(), startedAt);
    }


    private GenerationResult validateAndRepair(String raw, PreparedDiff prepared,
                                               List<String> retrieved, String system, long startedAt) {
        String current = ConventionalCommitValidator.normalize(raw);
        ConventionalCommitValidator.Result check = guardAgainstCopy(current, retrieved,
                ConventionalCommitValidator.validate(current, props.getGeneration().getMaxSubjectLength()));
        int attempts = 1;

        int remaining = Math.max(0, props.getGeneration().getRepairAttempts());

        // 照抄时先做一次无检索重试，让模型在去掉参考样本的前提下重新生成。
        if (!check.valid() && hasCopyError(check) && remaining-- > 0) {
            log.info("检测到照抄检索样本，回退到无检索模式重试");
            try {
                String retryUser = prompts.userPrompt(prepared.rendered(), List.of(), null)
                        + "\n注意：subject 用一句话描述变更意图，不要输出代码片段、文件路径或括号内的长字符串。";
                current = ConventionalCommitValidator.normalize(llm.chat(system, retryUser));
                attempts++;
            } catch (LlmException e) {
                log.warn("无检索重试失败，保留首次结果：{}", e.getMessage());
            }
            check = guardAgainstCopy(current, retrieved,
                    ConventionalCommitValidator.validate(current, props.getGeneration().getMaxSubjectLength()));
        }

        while (!check.valid() && remaining-- > 0) {
            log.info("提交信息校验未通过，触发自修复：{}", check.errors());
            String repairUser = prompts.repairPrompt(current, check.errors(), prepared.rendered());
            try {
                current = ConventionalCommitValidator.normalize(llm.chat(system, repairUser));
                attempts++;
            } catch (LlmException e) {
                log.warn("自修复调用失败，直接返回首次结果：{}", e.getMessage());
                break;
            }
            check = guardAgainstCopy(current, retrieved,
                    ConventionalCommitValidator.validate(current, props.getGeneration().getMaxSubjectLength()));
        }

        String refined = forceDocsIfCommentOnly(current, prepared);
        refined = dropDuplicateScope(refined);
        if (!refined.equals(current)) {
            log.info("按规则修正提交信息：{}", refined);
            current = refined;
            check = ConventionalCommitValidator.validate(current, props.getGeneration().getMaxSubjectLength());
        }

        return new GenerationResult(current, check.valid(), check.errors(), llm.name(), retrieved,
                System.currentTimeMillis() - startedAt, false, attempts);
    }

    /** 只改注释的变更按规则判为 docs，不依赖模型判断。 */
    private String forceDocsIfCommentOnly(String message, PreparedDiff prepared) {
        if (message == null || message.isBlank() || prepared == null
                || !PromptBuilder.isCommentOnly(prepared.rendered())) {
            return message;
        }
        if ("docs".equals(ConventionalCommitValidator.extractType(message))) {
            return message;
        }
        String fixed = message.replaceFirst("^[a-z]+(?=\\()", "docs");
        if (fixed.equals(message)) {
            fixed = message.replaceFirst("^[a-z]+(?=:)", "docs");
        }
        return fixed;
    }

    private static final Pattern DUPLICATE_SCOPE =
            Pattern.compile("^([a-z]+)\\(\\1\\)(!)?(:.*)$", Pattern.DOTALL);

    /** `docs(docs): xxx` 这种 scope 与 type 重复的，把括号去掉 */
    private static String dropDuplicateScope(String message) {
        if (message == null || message.isEmpty()) {
            return message;
        }
        return DUPLICATE_SCOPE.matcher(message).replaceFirst("$1$2$3");
    }

    private static final double COPY_SIMILARITY = 0.8;

    private static final String COPY_ERROR = "输出与检索到的历史提交完全相同（疑似照抄），请结合本次变更重新生成";

    private ConventionalCommitValidator.Result guardAgainstCopy(
            String message, List<String> retrieved, ConventionalCommitValidator.Result check) {
        if (retrieved == null || retrieved.isEmpty() || message == null) {
            return check;
        }
        String firstLine = message.strip().split("\n", 2)[0].strip();
        for (String sample : retrieved) {
            if (sample != null && looksCopied(firstLine, sample.strip())) {
                List<String> errors = new ArrayList<>(check.errors());
                errors.add(COPY_ERROR);
                return ConventionalCommitValidator.Result.fail(errors, check.normalized());
            }
        }
        return check;
    }

    /** 是否在复读检索样本：完全相同算照抄，词集合 Jaccard 相似度超过阈值也算 */
    private boolean looksCopied(String candidate, String sample) {
        if (candidate.equalsIgnoreCase(sample)) {
            return true;
        }
        Set<String> a = new HashSet<>(Tokenizer.tokenize(candidate));
        Set<String> b = new HashSet<>(Tokenizer.tokenize(sample));
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        Set<String> inter = new HashSet<>(a);
        inter.retainAll(b);
        double jaccard = inter.size() / (double) (a.size() + b.size() - inter.size());
        return jaccard >= COPY_SIMILARITY;
    }

    private boolean hasCopyError(ConventionalCommitValidator.Result check) {
        return check.errors().stream().anyMatch(COPY_ERROR::equals);
    }

    private String cacheKey(String rawDiff, String userNote) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(llm.name().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update((rawDiff == null ? "" : rawDiff).getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update((userNote == null ? "" : userNote).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest.digest()) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            return Integer.toHexString((rawDiff == null ? "" : rawDiff).hashCode());
        }
    }

    public Map<String, Object> stats() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("provider", llm.name());
        map.put("retrievalMode", history.mode());
        map.put("historySize", history.size());
        map.put("cacheSize", cache.size());
        map.put("cacheEnabled", props.getGeneration().isCacheEnabled());
        return map;
    }

    public void clearCache() {
        cache.clear();
    }
}