package com.commitcraft.core.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 内存 BM25 检索器（Okapi BM25，k1=1.5, b=0.75） */
public final class Bm25Retriever implements CommitRetriever {

    private static final double K1 = 1.5;
    private static final double B = 0.75;

    private final List<Doc> docs;
    private final Map<String, Integer> docFreq;
    private final double avgDocLength;

    public Bm25Retriever(List<String> messages) {
        List<Doc> built = new ArrayList<>();
        Map<String, Integer> df = new HashMap<>();
        double totalLength = 0;

        if (messages != null) {
            for (int i = 0; i < messages.size(); i++) {
                String message = messages.get(i);
                if (message == null || message.isBlank()) {
                    continue;
                }
                List<String> tokens = Tokenizer.tokenize(message);
                Map<String, Integer> tf = new HashMap<>();
                for (String t : tokens) {
                    tf.merge(t, 1, Integer::sum);
                }
                built.add(new Doc(message, tf, tokens.size()));
                totalLength += tokens.size();
                for (String term : tf.keySet()) {
                    df.merge(term, 1, Integer::sum);
                }
            }
        }

        this.docs = List.copyOf(built);
        this.docFreq = Map.copyOf(df);
        this.avgDocLength = built.isEmpty() ? 1.0 : Math.max(1.0, totalLength / built.size());
    }

    @Override
    public String name() {
        return "bm25";
    }

    @Override
    public int size() {
        return docs.size();
    }

    @Override
    public List<ScoredCommit> search(String query, int topK) {
        List<String> queryTokens = Tokenizer.tokenize(query);
        if (queryTokens.isEmpty() || docs.isEmpty() || topK <= 0) {
            return List.of();
        }

        int n = docs.size();
        List<ScoredCommit> scored = new ArrayList<>();
        for (Doc doc : docs) {
            double score = 0;
            for (String term : queryTokens) {
                Integer freq = doc.tf.get(term);
                if (freq == null) {
                    continue;
                }
                int df = docFreq.getOrDefault(term, 0);
                double idf = Math.log(1 + (n - df + 0.5) / (df + 0.5));
                double norm = freq + K1 * (1 - B + B * doc.length / avgDocLength);
                score += idf * (freq * (K1 + 1)) / norm;
            }
            if (score > 0) {
                scored.add(new ScoredCommit(doc.message, score, "bm25"));
            }
        }

        scored.sort(Comparator.comparingDouble(ScoredCommit::score).reversed());
        return scored.size() <= topK ? scored : new ArrayList<>(scored.subList(0, topK));
    }

    private record Doc(String message, Map<String, Integer> tf, int length) {
    }
}