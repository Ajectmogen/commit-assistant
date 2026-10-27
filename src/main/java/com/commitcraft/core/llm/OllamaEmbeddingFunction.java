package com.commitcraft.core.llm;

import com.commitcraft.core.retrieval.EmbeddingFunction;
import com.fasterxml.jackson.databind.JsonNode;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Ollama 向量化实现（/api/embed） */
public final class OllamaEmbeddingFunction implements EmbeddingFunction {

    private final String baseUrl;
    private final String model;
    private final Duration timeout;
    private final java.net.http.HttpClient http;

    public OllamaEmbeddingFunction(String baseUrl, String model, Duration timeout) {
        this.baseUrl = baseUrl != null && baseUrl.endsWith("/")
                ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.timeout = timeout;
        this.http = JsonHttp.newClient();
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public float[] embed(String text) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("input", text == null ? "" : text);

        HttpRequest request = JsonHttp.post(baseUrl + "/api/embed")
                .timeout(timeout)
                .POST(HttpRequest.BodyPublishers.ofString(JsonHttp.toJson(body), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() == 404) {
            throw new IllegalStateException("当前 Ollama 不支持 /api/embed，请升级到 0.1.30+，"
                    + "或把 commitcraft.retrieval.mode 改为 bm25");
        }
        if (response.statusCode() / 100 != 2) {
            throw new IllegalStateException("向量化失败 HTTP " + response.statusCode()
                    + ": " + JsonHttp.truncate(response.body(), 200));
        }

        JsonNode root = JsonHttp.MAPPER.readTree(response.body());
        JsonNode first = root.path("embeddings").path(0);
        if (!first.isArray() || first.isEmpty()) {
            throw new IllegalStateException("向量化响应缺少 embeddings 字段: "
                    + JsonHttp.truncate(response.body(), 200));
        }
        float[] vec = new float[first.size()];
        for (int i = 0; i < first.size(); i++) {
            vec[i] = (float) first.get(i).asDouble();
        }
        return vec;
    }
}