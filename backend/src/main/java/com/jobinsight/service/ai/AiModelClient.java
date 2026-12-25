package com.jobinsight.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobinsight.dto.AiQaRequest;
import com.jobinsight.entity.AiModelConfig;
import com.jobinsight.security.SecretCryptoUtil;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 大语言模型 OpenAI / 智谱 GLM 兼容客户端
 * 支持：多轮对话历史、深度思考(thinking + reasoning_content 流式透传)、
 * 最高思考强度(reasoning_effort)、流式 Token 用量采集与异常降级
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiModelClient {

    public record StreamResult(
            boolean success,
            int promptTokens,
            int completionTokens,
            int totalTokens,
            int latencyMs,
            String errorMsg
    ) {}

    private final ObjectMapper objectMapper;
    private final SecretCryptoUtil secretCryptoUtil;

    @Value("${jobinsight.ai.enabled:false}")
    private boolean enabled;

    @Value("${jobinsight.ai.provider:ZHIPU_GLM}")
    private String provider;

    @Value("${jobinsight.ai.base-url:https://open.bigmodel.cn/api/paas/v4}")
    private String baseUrl;

    @Value("${jobinsight.ai.api-key:}")
    private String apiKey;

    @Value("${jobinsight.ai.model:GLM-4-Flash-250414}")
    private String model;

    @Value("${jobinsight.ai.thinking-enabled:true}")
    private boolean thinkingEnabled;

    @Value("${jobinsight.ai.reasoning-effort:high}")
    private String reasoningEffort;

    @Value("${jobinsight.ai.max-tokens:16384}")
    private int maxTokens;

    @Value("${jobinsight.ai.temperature:0.60}")
    private double temperature;

    @Value("${jobinsight.ai.top-p:0.95}")
    private double topP;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    public boolean isAvailable() {
        return enabled && StringUtils.hasText(apiKey);
    }

    public String getEnvModel() {
        return model;
    }

    public String getEnvProvider() {
        return provider;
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

    public StreamResult streamChat(String systemPrompt, String userPrompt, SseEmitter emitter) {
        return streamChat(systemPrompt, List.of(), userPrompt, emitter);
    }

    public StreamResult streamChat(String systemPrompt, List<AiQaRequest.ChatMessage> history,
                                   String userPrompt, SseEmitter emitter) {
        if (!isAvailable()) {
            return new StreamResult(false, 0, 0, 0, 0, "External AI disabled");
        }
        return executeStream(
                baseUrl, apiKey, model, provider,
                temperature, topP, maxTokens,
                thinkingEnabled, reasoningEffort,
                systemPrompt, history, userPrompt, emitter
        );
    }

    public StreamResult streamChatWithConfig(AiModelConfig cfg, String systemPrompt, String userPrompt, SseEmitter emitter) {
        return streamChatWithConfig(cfg, systemPrompt, List.of(), userPrompt, emitter);
    }

    public StreamResult streamChatWithConfig(AiModelConfig cfg, String systemPrompt,
                                             List<AiQaRequest.ChatMessage> history,
                                             String userPrompt, SseEmitter emitter) {
        if (!isModelConfigAvailable(cfg)) {
            return streamChat(systemPrompt, history, userPrompt, emitter);
        }
        double temp = cfg.getTemperature() != null ? cfg.getTemperature().doubleValue() : 0.60;
        double cfgTopP = cfg.getTopP() != null ? cfg.getTopP().doubleValue() : 0.95;
        int tokens = cfg.getMaxTokens() != null ? cfg.getMaxTokens() : 16384;
        boolean think = Integer.valueOf(1).equals(cfg.getThinkingEnabled());
        String effort = StringUtils.hasText(cfg.getReasoningEffort()) ? cfg.getReasoningEffort().trim() : "high";
        String plainKey = secretCryptoUtil.decrypt(cfg.getApiKey());
        return executeStream(
                cfg.getBaseUrl(), plainKey, cfg.getModelId(), cfg.getProvider(),
                temp, cfgTopP, tokens, think, effort,
                systemPrompt, history, userPrompt, emitter
        );
    }

    private StreamResult executeStream(String targetBaseUrl, String targetApiKey, String targetModel,
                                       String targetProvider, double temp, double targetTopP, int targetMaxTokens,
                                       boolean enableThinking, String effort,
                                       String systemPrompt, List<AiQaRequest.ChatMessage> history,
                                       String userPrompt, SseEmitter emitter) {
        long startNs = System.nanoTime();
        int promptTokens = 0;
        int completionTokens = 0;
        int totalTokens = 0;
        StringBuilder outputBuf = new StringBuilder();
        StringBuilder thinkingBuf = new StringBuilder();
        try {
            String normalizedBase = targetBaseUrl.endsWith("/")
                    ? targetBaseUrl.substring(0, targetBaseUrl.length() - 1)
                    : targetBaseUrl;
            String endpoint = normalizedBase + "/chat/completions";

            List<Map<String, String>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content", systemPrompt));
            if (history != null && !history.isEmpty()) {
                int start = Math.max(0, history.size() - 10);
                for (int i = start; i < history.size(); i++) {
                    AiQaRequest.ChatMessage hm = history.get(i);
                    if (hm == null || !StringUtils.hasText(hm.getContent())) continue;
                    String role = "assistant".equalsIgnoreCase(hm.getRole()) ? "assistant" : "user";
                    String content = hm.getContent().trim();
                    if (content.length() > 1600) {
                        content = content.substring(0, 1600) + "...";
                    }
                    messages.add(Map.of("role", role, "content", content));
                }
            }
            messages.add(Map.of("role", "user", "content", userPrompt));

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", targetModel);
            payload.put("stream", true);
            payload.put("stream_options", Map.of("include_usage", true));
            payload.put("temperature", temp);
            payload.put("top_p", targetTopP);
            payload.put("max_tokens", targetMaxTokens);

            if (enableThinking) {
                payload.put("thinking", Map.of("type", "enabled"));
                if (StringUtils.hasText(effort)) {
                    payload.put("reasoning_effort", effort);
                }
            } else if ("ZHIPU_GLM".equalsIgnoreCase(targetProvider) || targetModel.toLowerCase().contains("glm")) {
                payload.put("thinking", Map.of("type", "disabled"));
            }

            payload.put("messages", messages);

            String json = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(120))
                    .header("Authorization", "Bearer " + targetApiKey)
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<java.io.InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                int latency = (int) ((System.nanoTime() - startNs) / 1_000_000L);
                String err = "HTTP " + response.statusCode();
                log.warn("LLM API [{}] returned non-200 status: {}", targetModel, response.statusCode());
                return new StreamResult(false, 0, 0, 0, latency, err);
            }

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if ("[DONE]".equals(data)) break;
                    JsonNode node = objectMapper.readTree(data);

                    JsonNode usageNode = node.path("usage");
                    if (!usageNode.isMissingNode() && !usageNode.isNull()) {
                        if (usageNode.has("prompt_tokens")) promptTokens = usageNode.path("prompt_tokens").asInt(promptTokens);
                        if (usageNode.has("completion_tokens")) completionTokens = usageNode.path("completion_tokens").asInt(completionTokens);
                        if (usageNode.has("total_tokens")) totalTokens = usageNode.path("total_tokens").asInt(totalTokens);
                    }

                    JsonNode deltaNode = node.path("choices").path(0).path("delta");
                    if (!deltaNode.isMissingNode()) {
                        String reasoning = deltaNode.path("reasoning_content").asText("");
                        if (StringUtils.hasText(reasoning)) {
                            thinkingBuf.append(reasoning);
                            emitter.send(SseEmitter.event().name("thinking").data(reasoning));
                        }
                        String delta = deltaNode.path("content").asText("");
                        if (StringUtils.hasText(delta)) {
                            outputBuf.append(delta);
                            emitter.send(SseEmitter.event().name("chunk").data(delta));
                        }
                    }
                }
            }

            int latency = (int) ((System.nanoTime() - startNs) / 1_000_000L);
            if (totalTokens == 0 && (outputBuf.length() > 0 || thinkingBuf.length() > 0 || userPrompt.length() > 0)) {
                promptTokens = Math.max(1, (systemPrompt.length() + userPrompt.length()) / 2);
                completionTokens = Math.max(1, (outputBuf.length() + thinkingBuf.length()) / 2);
                totalTokens = promptTokens + completionTokens;
            }
            return new StreamResult(true, promptTokens, completionTokens, totalTokens, latency, null);
        } catch (Exception ex) {
            int latency = (int) ((System.nanoTime() - startNs) / 1_000_000L);
            String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            if (msg.length() > 240) msg = msg.substring(0, 240);
            log.warn("LLM stream [{}] failed, falling back to rule engine: {}", targetModel, msg);
            return new StreamResult(false, promptTokens, completionTokens, totalTokens, latency, msg);
        }
    }
}
