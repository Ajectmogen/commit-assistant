package com.commitcraft.core.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class HybridRetriever implements CommitRetriever {

    private static final int RRF_K = 60;

    private final CommitRetriever bm25;
    private final CommitRetriever vector;
    private final int candidateMultiplier = 5;

    public HybridRetriever(CommitRetriever bm25, CommitRetriever vector) {
        this.bm25 = bm25;
        this.vector = vector;
    }

    @Override
    public String name() {
        return "hybrid";
    }

    @Override
    public int size() {
        return Math.max(bm25 == null ? 0 : bm25.size(), vector == null ? 0 : vector.size());
    }

    @Override
    public List<ScoredCommit> search(String query, int topK) {
        if (query == null || query.isBlank() || topK <= 0) {
            return List.of();
        }
        int candidates = Math.max(topK, topK * candidateMultiplier);
        Map<String, Double> fused = new LinkedHashMap<>();

        mergeRanked(fused, safeSearch(bm25, query, candidates));
        mergeRanked(fused, safeSearch(vector, query, candidates));

        List<ScoredCommit> merged = new ArrayList<>(fused.size());
        for (Map.Entry<String, Double> e : fused.entrySet()) {
            merged.add(new ScoredCommit(e.getKey(), e.getValue(), "hybrid"));
        }
        merged.sort(Comparator.comparingDouble(ScoredCommit::score).reversed());
        return merged.size() <= topK ? merged : new ArrayList<>(merged.subList(0, topK));
    }

    private void mergeRanked(Map<String, Double> fused, List<ScoredCommit> ranked) {
        for (int rank = 0; rank < ranked.size(); rank++) {
            double contribution = 1.0 / (RRF_K + rank + 1);
            fused.merge(ranked.get(rank).message(), contribution, Double::sum);
        }
    }

    private List<ScoredCommit> safeSearch(CommitRetriever retriever, String query, int topK) {
        if (retriever == null) {
            return List.of();
        }
        try {
            return retriever.search(query, topK);
        } catch (RuntimeException e) {
            // 单通道异常时退化为单路检索，保证整体可用
            return List.of();
        }
    }
}