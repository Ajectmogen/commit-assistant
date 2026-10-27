package com.commitcraft.core.llm;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** HTTP / JSON 公共支撑（包内可见） */
final class JsonHttp {

    static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    private JsonHttp() {
    }

    static HttpClient newClient() {
        return HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new LlmException("请求体序列化失败", e);
        }
    }

    static JsonNode readTree(String json) throws LlmException {
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            throw new LlmException("响应不是合法 JSON: " + truncate(json, 200), e);
        }
    }

    static String errorBody(HttpResponse<String> response) {
        return truncate(response.body(), 300);
    }

    static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    static HttpRequest.Builder post(String url) {
        return HttpRequest.newBuilder()
                .uri(java.net.URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("", StandardCharsets.UTF_8));
    }
}