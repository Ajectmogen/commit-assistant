package com.commitcraft.service;

import com.commitcraft.config.AssistantProperties;
import com.commitcraft.core.retrieval.Bm25Retriever;
import com.commitcraft.core.retrieval.CommitRetriever;
import com.commitcraft.core.retrieval.EmbeddingFunction;
import com.commitcraft.core.retrieval.HybridRetriever;
import com.commitcraft.core.retrieval.ScoredCommit;
import com.commitcraft.core.retrieval.VectorRetriever;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** 历史提交语料库 + 检索器装配 */
@Service
public class CommitHistoryStore {

    private static final Logger log = LoggerFactory.getLogger(CommitHistoryStore.class);
    private static final String DEFAULT_RESOURCE = "samples/commit-history.txt";

    private final AssistantProperties props;
    private final EmbeddingFunction embedding;

    private volatile CommitRetriever retriever;
    private volatile List<String> messages = List.of();
    private volatile String actualMode = "none";
    private volatile boolean initialized;

    public CommitHistoryStore(AssistantProperties props, EmbeddingFunction embedding) {
        this.props = props;
        this.embedding = embedding;
    }

    public CommitRetriever retriever() {
        if (!initialized) {
            synchronized (this) {
                if (!initialized) {
                    initialize();
                    initialized = true;
                }
            }
        }
        return retriever;
    }

    private void initialize() {
        String mode = props.getRetrieval().getMode();
        if (mode == null || mode.isBlank() || "none".equalsIgnoreCase(mode)) {
            actualMode = "none";
            log.info("检索未启用（commitcraft.retrieval.mode=none），模型将只依据 diff 生成");
            return;
        }

        messages = loadMessages();
        if (messages.isEmpty()) {
            actualMode = "none";
            log.warn("历史提交语料为空，检索自动关闭");
            return;
        }

        Bm25Retriever bm25 = new Bm25Retriever(messages);
        if ("hybrid".equalsIgnoreCase(mode)) {
            try {
                VectorRetriever vector = VectorRetriever.build(
                        embedding.model(), messages, embedding,
                        n -> log.info("向量化进度 {}/{}", n, messages.size()));
                retriever = new HybridRetriever(bm25, vector);
                actualMode = "hybrid";
                log.info("混合检索就绪：{} 条历史提交，向量维度 {}", messages.size(), vector.dimension());
                return;
            } catch (Exception e) {
                log.warn("向量检索构建失败，已降级为 BM25（原因：{}）。"
                        + "如需混合检索请先执行 `ollama pull {}`", e.getMessage(), embedding.model());
            }
        }
        retriever = bm25;
        actualMode = "bm25";
        log.info("BM25 检索就绪：{} 条历史提交", messages.size());
    }

    private List<String> loadMessages() {
        List<String> lines = new ArrayList<>();
        String custom = props.getRetrieval().getHistoryPath();
        try {
            List<String> raw;
            if (custom != null && !custom.isBlank()) {
                raw = Files.readAllLines(Path.of(custom), StandardCharsets.UTF_8);
            } else {
                raw = new ClassPathResource(DEFAULT_RESOURCE).getContentAsString(StandardCharsets.UTF_8)
                        .lines().toList();
            }
            for (String line : raw) {
                String trimmed = line.strip();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                lines.add(trimmed);
                if (lines.size() >= props.getRetrieval().getMaxHistory()) {
                    break;
                }
            }
        } catch (IOException e) {
            log.warn("读取历史提交语料失败：{}", e.getMessage());
        }
        return List.copyOf(lines);
    }

    public List<String> search(String query, int topK) {
        CommitRetriever r = retriever();
        if (r == null || query == null || query.isBlank() || topK <= 0) {
            return List.of();
        }
        List<ScoredCommit> hits = r.search(query, topK);
        List<String> out = new ArrayList<>(hits.size());
        for (ScoredCommit hit : hits) {
            out.add(hit.message());
        }
        return out;
    }

    public String mode() {
        // 触发一次初始化，保证第一次读状态就是最终状态
        retriever();
        return actualMode;
    }

    public int size() {
        retriever();
        return messages.size();
    }
}