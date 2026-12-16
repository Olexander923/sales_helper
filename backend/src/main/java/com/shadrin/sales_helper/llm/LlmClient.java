package com.shadrin.sales_helper.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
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

    private java.util.concurrent.ScheduledExecutorService keepWarm;

    /** Hosted models scale to zero; a cold first token can take longer than the live budget, so ping regularly. */
    @PostConstruct
    void startKeepWarm() {
        if (!isEnabled()) {
            return;
        }
        keepWarm = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "llm-keepwarm");
            t.setDaemon(true);
            return t;
        });
        keepWarm.scheduleWithFixedDelay(() -> {
            long t0 = System.currentTimeMillis();
            boolean ok = complete("Ответь одним словом.", "ping", 2, 45_000).isPresent();
            log.info("LLM keep-warm ping: {} in {} ms", ok ? "ok" : "failed", System.currentTimeMillis() - t0);
        }, 0, 3, java.util.concurrent.TimeUnit.MINUTES);
    }

    @PreDestroy
    void stopKeepWarm() {
        if (keepWarm != null) {
            keepWarm.shutdownNow();
        }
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

    /** @param content everything received so far; complete = the stream finished before the deadline */
    public record StreamResult(String content, boolean complete) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ExecutorService STREAM_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "llm-stream");
        t.setDaemon(true);
        return t;
    });

    /**
     * Streaming chat completion (SSE). {@code onContent} receives the accumulated text after every delta.
     * On timeout the text received so far is returned with complete=false.
     */
    public Optional<StreamResult> stream(String systemPrompt, String userPrompt, Consumer<String> onContent) {
        if (!isEnabled()) {
            return Optional.empty();
        }
        StringBuilder acc = new StringBuilder();
        AtomicBoolean cancelled = new AtomicBoolean(false);
        CompletableFuture<Boolean> task = CompletableFuture.supplyAsync(() -> {
            try {
                String body = JSON.writeValueAsString(new ChatRequest(
                        model,
                        List.of(new ChatMessage("system", systemPrompt), new ChatMessage("user", userPrompt)),
                        true,
                        temperature,
                        maxTokens));
                HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
                HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                        .timeout(Duration.ofMillis(timeoutMs))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .header(HttpHeaders.ACCEPT, "text/event-stream")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
                HttpResponse<java.util.stream.Stream<String>> response =
                        http.send(request, HttpResponse.BodyHandlers.ofLines());
                if (response.statusCode() / 100 != 2) {
                    log.error("LLM stream API error {}", response.statusCode());
                    return false;
                }
                try (java.util.stream.Stream<String> lines = response.body()) {
                    var iterator = lines.iterator();
                    while (iterator.hasNext() && !cancelled.get()) {
                        String line = iterator.next().strip();
                        if (!line.startsWith("data:")) {
                            continue;
                        }
                        String data = line.substring(5).strip();
                        if (data.equals("[DONE]")) {
                            return true;
                        }
                        JsonNode delta = JSON.readTree(data).path("choices").path(0).path("delta").path("content");
                        if (delta.isTextual() && !delta.asText().isEmpty()) {
                            synchronized (acc) {
                                acc.append(delta.asText());
                            }
                            onContent.accept(snapshot(acc));
                        }
                    }
                }
                return !cancelled.get();
            } catch (Exception ex) {
                log.warn("LLM stream failed: {}", ex.getMessage());
                return false;
            }
        }, STREAM_EXECUTOR);
        try {
            boolean complete = task.get(timeoutMs, TimeUnit.MILLISECONDS);
            String text = snapshot(acc);
            return text.isBlank() ? Optional.empty() : Optional.of(new StreamResult(text, complete));
        } catch (TimeoutException ex) {
            cancelled.set(true);
            task.cancel(true);
            log.warn("LLM stream timed out after {} ms ({} chars received)", timeoutMs, snapshot(acc).length());
            String text = snapshot(acc);
            return text.isBlank() ? Optional.empty() : Optional.of(new StreamResult(text, false));
        } catch (Exception ex) {
            log.warn("LLM stream error: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private static String snapshot(StringBuilder acc) {
        synchronized (acc) {
            return acc.toString();
        }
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
