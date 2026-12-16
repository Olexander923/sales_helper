package com.shadrin.sales_helper.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * OpenAI-compatible /embeddings client (Cloud.ru: BAAI/bge-m3). Vectors are returned L2-normalized,
 * so cosine similarity is a plain dot product.
 */
@Slf4j
@Component
public class EmbeddingClient {

    private static final int BATCH = 16;

    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final long liveTimeoutMs;

    public EmbeddingClient(
            @Value("${sales-helper.llm.api-key:}") String apiKey,
            @Value("${sales-helper.llm.base-url}") String baseUrl,
            @Value("${sales-helper.embeddings.model:BAAI/bge-m3}") String model,
            @Value("${sales-helper.embeddings.live-timeout-ms:2500}") long liveTimeoutMs
    ) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.model = model;
        this.liveTimeoutMs = liveTimeoutMs;
    }

    private ScheduledExecutorService keepWarm;

    /** The hosted model scales to zero (first call after idle can take ~15 s), so ping it periodically. */
    @PostConstruct
    void startKeepWarm() {
        if (!isEnabled()) {
            return;
        }
        keepWarm = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "embeddings-keepwarm");
            t.setDaemon(true);
            return t;
        });
        keepWarm.scheduleWithFixedDelay(() -> embed(List.of("прогрев"), 45_000), 0, 3, TimeUnit.MINUTES);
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

    /** Fast path for the live call; empty when the service is slow or unavailable. */
    public Optional<float[]> embedQuery(String text) {
        if (!isEnabled() || text == null || text.isBlank()) {
            return Optional.empty();
        }
        return embed(List.of(text), liveTimeoutMs).filter(v -> v.size() == 1).map(v -> v.get(0));
    }

    /** Bulk path for indexing; throws on failure so callers can report it. */
    public List<float[]> embedAll(List<String> texts) {
        List<float[]> out = new ArrayList<>();
        for (int i = 0; i < texts.size(); i += BATCH) {
            List<String> batch = texts.subList(i, Math.min(texts.size(), i + BATCH));
            out.addAll(embed(batch, 60_000).orElseThrow(() -> new IllegalStateException("Сервис эмбеддингов недоступен")));
        }
        return out;
    }

    private Optional<List<float[]>> embed(List<String> inputs, long timeoutMs) {
        if (!isEnabled()) {
            return Optional.empty();
        }
        try {
            HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
            factory.setReadTimeout(Duration.ofMillis(timeoutMs));
            Response response = RestClient.builder()
                    .baseUrl(baseUrl)
                    .requestFactory(factory)
                    .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .build()
                    .post()
                    .uri("/embeddings")
                    .body(Map.of("model", model, "input", inputs))
                    .retrieve()
                    .body(Response.class);
            if (response == null || response.data == null || response.data.size() != inputs.size()) {
                return Optional.empty();
            }
            List<float[]> vectors = new ArrayList<>();
            for (Item item : response.data) {
                vectors.add(normalize(item.embedding));
            }
            return Optional.of(vectors);
        } catch (Exception ex) {
            log.warn("Embeddings call failed: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    public static float[] normalize(List<Double> raw) {
        float[] v = new float[raw.size()];
        double norm = 0;
        for (int i = 0; i < v.length; i++) {
            v[i] = raw.get(i).floatValue();
            norm += (double) v[i] * v[i];
        }
        norm = Math.sqrt(norm);
        if (norm > 0) {
            for (int i = 0; i < v.length; i++) {
                v[i] /= (float) norm;
            }
        }
        return v;
    }

    public static double dot(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            return 0;
        }
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += (double) a[i] * b[i];
        }
        return sum;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class Response {
        public List<Item> data;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class Item {
        public List<Double> embedding;
    }
}
