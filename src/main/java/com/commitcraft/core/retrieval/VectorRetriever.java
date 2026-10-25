package com.commitcraft.core.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

public final class VectorRetriever implements CommitRetriever {

    private final String model;
    private final List<String> docs;
    private final float[][] matrix;
    private final int dimension;
    private final EmbeddingFunction embedding;

    public VectorRetriever(String model, List<String> docs, float[][] matrix, EmbeddingFunction embedding) {
        this.model = model;
        this.docs = List.copyOf(docs);
        this.matrix = matrix;
        this.dimension = matrix.length == 0 ? 0 : matrix[0].length;
        this.embedding = embedding;
    }

    /** 批量构建：对语料逐条求向量并归一化。 */
    public static VectorRetriever build(String model,
                                        List<String> docs,
                                        EmbeddingFunction fn,
                                        Consumer<Integer> progress) throws Exception {
        List<String> valid = new ArrayList<>();
        List<float[]> vectors = new ArrayList<>();
        for (int i = 0; i < docs.size(); i++) {
            String doc = docs.get(i);
            if (doc == null || doc.isBlank()) {
                continue;
            }
            valid.add(doc);
            vectors.add(normalize(fn.embed(doc)));
            if (progress != null && (i % 25 == 0 || i == docs.size() - 1)) {
                progress.accept(i + 1);
            }
        }
        return new VectorRetriever(model, valid, vectors.toArray(new float[0][]), fn);
    }

    @Override
    public String name() {
        return "vector";
    }

    @Override
    public int size() {
        return docs.size();
    }

    public int dimension() {
        return dimension;
    }

    @Override
    public List<ScoredCommit> search(String query, int topK) {
        if (embedding == null || docs.isEmpty() || topK <= 0) {
            return List.of();
        }
        try {
            return searchByVector(embedding.embed(query), topK);
        } catch (Exception e) {
            // 向量通道失败不应拖垮整个请求：上层会降级到 BM25
            return List.of();
        }
    }

    public List<ScoredCommit> searchByVector(float[] queryVector, int topK) {
        if (queryVector == null || queryVector.length == 0 || docs.isEmpty() || topK <= 0) {
            return List.of();
        }
        float[] q = normalize(queryVector);
        List<ScoredCommit> scored = new ArrayList<>(docs.size());
        for (int i = 0; i < matrix.length; i++) {
            float[] vec = matrix[i];
            double dot = 0;
            int len = Math.min(q.length, vec.length);
            for (int j = 0; j < len; j++) {
                dot += q[j] * vec[j];
            }
            scored.add(new ScoredCommit(docs.get(i), dot, "vector"));
        }
        scored.sort(Comparator.comparingDouble(ScoredCommit::score).reversed());
        return scored.size() <= topK ? scored : new ArrayList<>(scored.subList(0, topK));
    }

    static float[] normalize(float[] vec) {
        if (vec == null || vec.length == 0) {
            return new float[0];
        }
        double sum = 0;
        for (float v : vec) {
            sum += (double) v * v;
        }
        double norm = Math.sqrt(sum);
        if (norm < 1e-9) {
            return vec.clone();
        }
        float[] out = new float[vec.length];
        for (int i = 0; i < vec.length; i++) {
            out[i] = (float) (vec[i] / norm);
        }
        return out;
    }
}