package com.commitcraft.api;

import com.commitcraft.api.dto.GenerateRequest;
import com.commitcraft.api.dto.GenerateResponse;
import com.commitcraft.core.llm.LlmException;
import com.commitcraft.service.EvalService;
import com.commitcraft.service.Generated;
import com.commitcraft.service.GenerationResult;
import com.commitcraft.service.GenerationService;
import com.commitcraft.service.PreparedDiff;
import com.commitcraft.service.StreamContext;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/** 对外接口 */
@RestController
@RequestMapping("/api")
public class CommitController {

    private static final Logger log = LoggerFactory.getLogger(CommitController.class);
    private static final long SSE_TIMEOUT_MS = 300_000L;

    private final GenerationService generation;
    private final EvalService eval;
    private final ExecutorService modelExecutor;

    public CommitController(GenerationService generation, EvalService eval,
                            @Qualifier("modelExecutor") ExecutorService modelExecutor) {
        this.generation = generation;
        this.eval = eval;
        this.modelExecutor = modelExecutor;
    }

    @PostMapping("/commit")
    public GenerateResponse generate(@RequestBody @Valid GenerateRequest request) {
        Generated generated = generation.generate(request.diff(), request.note());
        return GenerateResponse.of(generated.result(), generated.prepared());
    }

    /** 流式生成（Server-Sent Events） */
    @PostMapping(value = "/commit/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestBody @Valid GenerateRequest request) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        emitter.onTimeout(emitter::complete);
        emitter.onError(e -> log.warn("SSE 连接异常：{}", e.getMessage()));

        modelExecutor.execute(() -> {
            try {
                GenerationResult result = generation.generateStream(request.diff(), request.note(),
                        ctx -> sendMeta(emitter, ctx),
                        delta -> send(emitter, "delta", Map.of("text", delta)));
                send(emitter, "done", result);
                emitter.complete();
            } catch (IllegalArgumentException e) {
                send(emitter, "error", Map.of("code", "BAD_REQUEST", "message", e.getMessage()));
                emitter.complete();
            } catch (LlmException e) {
                log.warn("流式生成失败：{}", e.getMessage());
                send(emitter, "error", Map.of("code", "MODEL_UNAVAILABLE", "message", e.getMessage()));
                emitter.complete();
            } catch (RuntimeException e) {
                log.error("流式生成异常", e);
                send(emitter, "error", Map.of("code", "INTERNAL", "message", String.valueOf(e.getMessage())));
                emitter.complete();
            }
        });
        return emitter;
    }

    @PostMapping("/eval")
    public EvalService.EvalSummary runEval() {
        return eval.run();
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return generation.stats();
    }

    @PostMapping("/cache/clear")
    public Map<String, Object> clearCache() {
        generation.clearCache();
        return Map.of("cleared", true);
    }

    private void sendMeta(SseEmitter emitter, StreamContext ctx) {
        PreparedDiff p = ctx.prepared();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fileCount", p.fileCount());
        payload.put("addedLines", p.addedLines());
        payload.put("removedLines", p.removedLines());
        payload.put("skippedFiles", p.skippedFiles());
        payload.put("skippedSample", p.skippedSample());
        payload.put("maskedSecrets", p.maskedSecrets());
        payload.put("estimatedTokens", p.estimatedTokens());
        payload.put("compressionRatio", Math.round(p.compressionRatio() * 1000) / 1000.0);
        payload.put("retrieved", ctx.retrieved());
        send(emitter, "meta", payload);
    }

    private void send(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // 客户端断开是常态（用户切标签页），不需要当成故障
            throw new IllegalStateException("SSE 推送失败：" + e.getMessage(), e);
        }
    }
}