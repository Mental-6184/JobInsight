package com.jobinsight.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobinsight.entity.AiModelConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 大语言模型 OpenAI 兼容客户端（支持数据库动态模型配置 + 环境变量兜底 + 异常降级）
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiModelClient {

    private final ObjectMapper objectMapper;

    @Value("${jobinsight.ai.enabled:false}")
    private boolean enabled;

    @Value("${jobinsight.ai.base-url:https://api.openai.com/v1}")
    private String baseUrl;

    @Value("${jobinsight.ai.api-key:}")
    private String apiKey;

    @Value("${jobinsight.ai.model:gpt-4o-mini}")
    private String model;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public boolean isAvailable() {
        return enabled && StringUtils.hasText(apiKey);
    }

    public boolean isModelConfigAvailable(AiModelConfig cfg) {
        if (cfg == null || !Integer.valueOf(1).equals(cfg.getEnabled())) {
            return false;
        }
        if ("LOCAL_RULE".equalsIgnoreCase(cfg.getProvider())) {
            return false;
        }
        return StringUtils.hasText(cfg.getApiKey()) && StringUtils.hasText(cfg.getBaseUrl());
    }

    public boolean streamChat(String systemPrompt, String userPrompt, SseEmitter emitter) {
        if (!isAvailable()) {
            return false;
        }
        return executeStream(baseUrl, apiKey, model, 0.3, 2048, systemPrompt, userPrompt, emitter);
    }

    public boolean streamChatWithConfig(AiModelConfig cfg, String systemPrompt, String userPrompt, SseEmitter emitter) {
        if (!isModelConfigAvailable(cfg)) {
            return streamChat(systemPrompt, userPrompt, emitter);
        }
        double temp = cfg.getTemperature() != null ? cfg.getTemperature().doubleValue() : 0.3;
        int tokens = cfg.getMaxTokens() != null ? cfg.getMaxTokens() : 2048;
        return executeStream(cfg.getBaseUrl(), cfg.getApiKey(), cfg.getModelId(), temp, tokens, systemPrompt, userPrompt, emitter);
    }

    private boolean executeStream(String targetBaseUrl, String targetApiKey, String targetModel,
                                  double temperature, int maxTokens,
                                  String systemPrompt, String userPrompt, SseEmitter emitter) {
        try {
            String endpoint = targetBaseUrl.endsWith("/")
                    ? targetBaseUrl + "chat/completions"
                    : targetBaseUrl + "/chat/completions";
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", targetModel);
            payload.put("stream", true);
            payload.put("temperature", temperature);
            payload.put("max_tokens", maxTokens);
            payload.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt),
                    Map.of("role", "user", "content", userPrompt)
            ));
            String json = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(45))
                    .header("Authorization", "Bearer " + targetApiKey)
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<java.io.InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                log.warn("LLM API [{}] returned non-200 status: {}", targetModel, response.statusCode());
                return false;
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if ("[DONE]".equals(data)) break;
                    JsonNode node = objectMapper.readTree(data);
                    String delta = node.path("choices").path(0).path("delta").path("content").asText("");
                    if (StringUtils.hasText(delta)) {
                        emitter.send(SseEmitter.event().name("chunk").data(delta));
                    }
                }
            }
            return true;
        } catch (Exception ex) {
            log.warn("LLM stream [{}] failed, falling back to rule engine: {}", targetModel, ex.getMessage());
            return false;
        }
    }
}
