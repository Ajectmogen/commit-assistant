package com.commitcraft.core.llm;

import com.fasterxml.jackson.databind.JsonNode;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

public final class OllamaClient implements LlmClient {

    private final String baseUrl;
    private final String model;
    private final double temperature;
    private final int maxTokens;
    private final Duration readTimeout;
    private final java.net.http.HttpClient http;

    public OllamaClient(String baseUrl, String model, double temperature, int maxTokens, Duration readTimeout) {
        this.baseUrl = trimTrailingSlash(baseUrl);
        this.model = model;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.readTimeout = readTimeout;
        this.http = JsonHttp.newClient();
    }

    @Override
    public String name() {
        return "ollama:" + model;
    }

    @Override
    public String chat(String system, String user) {
        String body = JsonHttp.toJson(payload(system, user, false));
        HttpRequest request = JsonHttp.post(baseUrl + "/api/chat")
                .timeout(readTimeout)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = send(request);
        JsonNode node = JsonHttp.readTree(response.body());
        String content = node.path("message").path("content").asText("");
        if (content.isBlank()) {
            throw new LlmException("模型返回空内容，原始响应: " + JsonHttp.truncate(response.body(), 200),
                    response.statusCode(), null);
        }
        return content;
    }

    @Override
    public void chatStream(String system, String user, Consumer<String> onDelta) {
        String body = JsonHttp.toJson(payload(system, user, true));
        HttpRequest request = JsonHttp.post(baseUrl + "/api/chat")
                .timeout(readTimeout)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<Stream<String>> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofLines());
        } catch (java.net.http.HttpTimeoutException e) {
            throw new LlmException("调用 Ollama 超时（" + readTimeout.toSeconds() + "s）", e);
        } catch (java.io.IOException e) {
            throw connectionFailure(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("模型调用被中断", e);
        }

        if (response.statusCode() / 100 != 2) {
            throw new LlmException("Ollama 流式接口返回 HTTP " + response.statusCode(),
                    response.statusCode(), null);
        }

        // NDJSON：一行一个 JSON 对象，done=true 表示结束
        try (Stream<String> lines = response.body()) {
            Iterator<String> it = lines.iterator();
            while (it.hasNext()) {
                String line = it.next().trim();
                if (line.isEmpty()) {
                    continue;
                }
                JsonNode node;
                try {
                    node = JsonHttp.MAPPER.readTree(line);
                } catch (Exception ignore) {
                    continue;
                }
                if (node.hasNonNull("error")) {
                    throw new LlmException("Ollama 返回错误: " + node.path("error").asText(), 200, null);
                }
                String delta = node.path("message").path("content").asText("");
                if (!delta.isEmpty()) {
                    onDelta.accept(delta);
                }
                if (node.path("done").asBoolean(false)) {
                    break;
                }
            }
        }
    }

    private HttpResponse<String> send(HttpRequest request) {
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (java.net.http.HttpTimeoutException e) {
            throw new LlmException("调用 Ollama 超时（" + readTimeout.toSeconds() + "s）", e);
        } catch (java.io.IOException e) {
            throw connectionFailure(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("模型调用被中断", e);
        }
        if (response.statusCode() / 100 != 2) {
            throw new LlmException("Ollama 返回 HTTP " + response.statusCode() + ": " + JsonHttp.errorBody(response),
                    response.statusCode(), null);
        }
        return response;
    }

    private LlmException connectionFailure(Throwable cause) {
        return new LlmException("无法连接 Ollama（" + baseUrl + "）。请先执行 `ollama serve`，"
                + "并确认已 `ollama pull " + model + "`", cause);
    }

    private Map<String, Object> payload(String system, String user, boolean stream) {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("temperature", temperature);
        options.put("num_predict", maxTokens);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(
                Map.of("role", "system", "content", system),
                Map.of("role", "user", "content", user)));
        body.put("stream", stream);
        body.put("options", options);
        return body;
    }

    private static String trimTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return "http://localhost:11434";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}