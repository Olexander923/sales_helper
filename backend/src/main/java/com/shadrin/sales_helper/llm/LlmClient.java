package com.shadrin.sales_helper.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * OpenAI-compatible Chat Completions client (Cloud.ru Foundation Models / DashScope / Ollama).
 */
@Slf4j
@Component
public class LlmClient {

    private final String apiKey;
    private final String model;
    private final double temperature;
    private final int maxTokens;
    private final long timeoutMs;
    private final int analyzeMaxTokens;
    private final long analyzeTimeoutMs;
    private final String baseUrl;

    public LlmClient(
            @Value("${sales-helper.llm.api-key:}") String apiKey,
            @Value("${sales-helper.llm.base-url}") String baseUrl,
            @Value("${sales-helper.llm.model}") String model,
            @Value("${sales-helper.llm.temperature:0.2}") double temperature,
            @Value("${sales-helper.llm.timeout-ms:4000}") long timeoutMs,
            @Value("${sales-helper.llm.max-tokens:300}") int maxTokens,
            @Value("${sales-helper.llm.analyze-timeout-ms:90000}") long analyzeTimeoutMs,
            @Value("${sales-helper.llm.analyze-max-tokens:2500}") int analyzeMaxTokens
    ) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.model = model;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.timeoutMs = timeoutMs;
        this.analyzeTimeoutMs = analyzeTimeoutMs;
        this.analyzeMaxTokens = analyzeMaxTokens;
    }

    public boolean isEnabled() {
        return apiKey != null && !apiKey.isBlank();
    }

    public String modelName() {
        return model;
    }

    public Optional<String> complete(String systemPrompt, String userPrompt) {
        return complete(systemPrompt, userPrompt, maxTokens, timeoutMs);
    }

    public Optional<String> completeForAnalysis(String systemPrompt, String userPrompt) {
        return complete(systemPrompt, userPrompt, analyzeMaxTokens, analyzeTimeoutMs);
    }

    public Optional<String> complete(String systemPrompt, String userPrompt, int tokens, long timeout) {
        if (!isEnabled()) {
            return Optional.empty();
        }
        RestClient client = buildClient(timeout);
        ChatRequest request = new ChatRequest(
                model,
                List.of(new ChatMessage("system", systemPrompt), new ChatMessage("user", userPrompt)),
                false,
                temperature,
                tokens
        );
        try {
            ChatResponse response = client.post()
                    .uri("/chat/completions")
                    .body(request)
                    .retrieve()
                    .body(ChatResponse.class);
            if (response == null || response.choices == null || response.choices.isEmpty()
                    || response.choices.get(0).message == null) {
                return Optional.empty();
            }
            return Optional.ofNullable(response.choices.get(0).message.content);
        } catch (RestClientResponseException ex) {
            log.error("LLM API error {}: {}", ex.getStatusCode(), ex.getResponseBodyAsString());
            return Optional.empty();
        } catch (Exception ex) {
            log.warn("LLM call failed: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private RestClient buildClient(long timeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.min(timeout, 15_000)))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(timeout));
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record ChatRequest(
            String model,
            List<ChatMessage> messages,
            boolean stream,
            double temperature,
            @JsonProperty("max_tokens") int maxTokens
    ) {
    }

    private record ChatMessage(String role, String content) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class ChatResponse {
        public List<Choice> choices;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class Choice {
        public Message message;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class Message {
        public String content;
    }
}
