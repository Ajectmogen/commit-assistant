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

/** OpenAI 兼容接口客户端 */
public final class OpenAiCompatClient implements LlmClient {

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final double temperature;
    private final int maxTokens;
    private final Duration readTimeout;
    private final java.net.http.HttpClient http;

    public OpenAiCompatClient(String baseUrl, String apiKey, String model,
                              double temperature, int maxTokens, Duration readTimeout) {
        this.baseUrl = trimTrailingSlash(baseUrl);
        this.apiKey = apiKey;
        this.model = model;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.readTimeout = readTimeout;
        this.http = JsonHttp.newClient();
    }

    @Override
    public String name() {
        return "openai-compatible:" + model;
    }

    @Override
    public String chat(String system, String user) {
        String body = JsonHttp.toJson(payload(system, user, false));
        HttpRequest request = newRequest(body);
        HttpResponse<String> response = send(request);

        JsonNode node = JsonHttp.readTree(response.body());
        String content = node.path("choices").path(0).path("message").path("content").asText("");
        if (content.isBlank()) {
            throw new LlmException("模型返回空内容，原始响应: " + JsonHttp.truncate(response.body(), 200),
                    response.statusCode(), null);
        }
        return content;
    }

    @Override
    public void chatStream(String system, String user, Consumer<String> onDelta) {
        String body = JsonHttp.toJson(payload(system, user, true));
        HttpRequest request = newRequest(body);

        HttpResponse<Stream<String>> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofLines());
        } catch (java.net.http.HttpTimeoutException e) {
            throw new LlmException("调用模型超时（" + readTimeout.toSeconds() + "s）", e);
        } catch (java.io.IOException e) {
            throw new LlmException("无法连接模型服务（" + baseUrl + "）", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("模型调用被中断", e);
        }

        if (response.statusCode() / 100 != 2) {
            throw new LlmException("模型服务返回 HTTP " + response.statusCode(), response.statusCode(), null);
        }

        try (Stream<String> lines = response.body()) {
            Iterator<String> it = lines.iterator();
            while (it.hasNext()) {
                String line = it.next().trim();
                if (!line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).trim();
                if (data.isEmpty()) {
                    continue;
                }
                if ("[DONE]".equals(data)) {
                    break;
                }
                JsonNode node;
                try {
                    node = JsonHttp.MAPPER.readTree(data);
                } catch (Exception ignore) {
                    continue;
                }
                String delta = node.path("choices").path(0).path("delta").path("content").asText("");
                if (!delta.isEmpty()) {
                    onDelta.accept(delta);
                }
            }
        }
    }

    private HttpRequest newRequest(String body) {
        HttpRequest.Builder builder = JsonHttp.post(baseUrl + "/chat/completions")
                .timeout(readTimeout)
                .header("Authorization", "Bearer " + (apiKey == null ? "" : apiKey));
        return builder.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
    }

    private HttpResponse<String> send(HttpRequest request) {
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (java.net.http.HttpTimeoutException e) {
            throw new LlmException("调用模型超时（" + readTimeout.toSeconds() + "s）", e);
        } catch (java.io.IOException e) {
            throw new LlmException("无法连接模型服务（" + baseUrl + "）", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("模型调用被中断", e);
        }
        if (response.statusCode() / 100 != 2) {
            throw new LlmException("模型服务返回 HTTP " + response.statusCode() + ": " + JsonHttp.errorBody(response),
                    response.statusCode(), null);
        }
        return response;
    }

    private Map<String, Object> payload(String system, String user, boolean stream) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(
                Map.of("role", "system", "content", system),
                Map.of("role", "user", "content", user)));
        body.put("temperature", temperature);
        body.put("max_tokens", maxTokens);
        body.put("stream", stream);
        return body;
    }

    private static String trimTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return "https://api.openai.com/v1";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}