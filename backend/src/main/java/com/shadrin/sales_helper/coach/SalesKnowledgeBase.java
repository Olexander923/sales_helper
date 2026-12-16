package com.shadrin.sales_helper.coach;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.admin.AdminProperties;
import com.shadrin.sales_helper.llm.EmbeddingClient;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;

/**
 * Playbook retrieval: keyword hits + lightweight local text similarity (char 3-gram cosine).
 * Acts as the RAG retrieval layer until pgvector/embeddings are wired.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SalesKnowledgeBase {

    /** Without a keyword hit, a playbook entry needs at least this 3-gram cosine to be considered relevant. */
    static final double MIN_SEMANTIC_ONLY = 0.22;
    static final double MIN_EMBEDDING_ONLY = 0.5;

    static final String RESOURCE = "sales-coach/knowledge/playbook.json";

    public record Entry(
            String id,
            String type,
            List<String> keywords,
            String title,
            String tip,
            String response
    ) {}

    /** @param score combined retrieval score (keyword + semantic), higher is better */
    public record Hit(Entry entry, int score, int keywordScore) {
        /** True when at least one playbook keyword literally occurs in the client's phrase. */
        public boolean keywordMatch() {
            return keywordScore > 0;
        }
    }

    private final ObjectMapper objectMapper;
    private final AdminProperties adminProperties;
    private final PlaybookTextIndex textIndex = new PlaybookTextIndex();
    private volatile List<Entry> entries = List.of();
    private volatile Map<String, float[]> entryVectors = Map.of();
    private EmbeddingClient embeddingClient;

    @Autowired(required = false)
    void setEmbeddingClient(EmbeddingClient embeddingClient) {
        this.embeddingClient = embeddingClient;
    }

    /** Embed playbook entries in the background; until then (or without a key) 3-gram similarity is used. */
    private void indexEmbeddingsAsync() {
        EmbeddingClient client = embeddingClient;
        List<Entry> snapshot = entries;
        if (client == null || !client.isEnabled() || snapshot.isEmpty()) {
            return;
        }
        Thread indexer = new Thread(() -> {
            List<String> docs = snapshot.stream()
                    .map(e -> e.title() + ". " + String.join(", ", e.keywords()) + ". " + e.tip() + ". " + e.response())
                    .toList();
            for (int attempt = 1; attempt <= 5 && snapshot == entries; attempt++) {
                try {
                    List<float[]> vectors = client.embedAll(docs);
                    Map<String, float[]> next = new HashMap<>();
                    for (int i = 0; i < snapshot.size(); i++) {
                        next.put(snapshot.get(i).id(), vectors.get(i));
                    }
                    if (snapshot == entries) {
                        entryVectors = Map.copyOf(next);
                        log.info("Playbook embeddings ready: {} entries", next.size());
                    }
                    return;
                } catch (Exception ex) {
                    log.warn("Playbook embeddings attempt {}/5 failed ({}), using 3-gram similarity meanwhile",
                            attempt, ex.getMessage());
                    try {
                        Thread.sleep(10_000);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }, "playbook-embeddings");
        indexer.setDaemon(true);
        indexer.start();
    }

    @PostConstruct
    void load() {
        try {
            Path override = Path.of(adminProperties.dataDir()).resolve("playbook.json");
            if (Files.isRegularFile(override)) {
                try (InputStream input = Files.newInputStream(override)) {
                    entries = parse(objectMapper.readTree(input));
                    textIndex.rebuild(entries);
                    log.info("Sales knowledge base loaded from {}: {} entries", override, entries.size());
                    indexEmbeddingsAsync();
                    return;
                }
            }
            try (InputStream input = new ClassPathResource(RESOURCE).getInputStream()) {
                entries = parse(objectMapper.readTree(input));
                textIndex.rebuild(entries);
                log.info("Sales knowledge base loaded: {} entries", entries.size());
            }
            indexEmbeddingsAsync();
        } catch (Exception ex) {
            log.error("Failed to load playbook: {}", ex.getMessage());
            entries = List.of();
        }
    }

    public synchronized void reloadFrom(JsonNode root) {
        entries = parse(root);
        textIndex.rebuild(entries);
        entryVectors = Map.of();
        indexEmbeddingsAsync();
        log.info("Sales knowledge base reloaded: {} entries", entries.size());
    }

    static List<Entry> parse(JsonNode root) {
        List<Entry> loaded = new ArrayList<>();
        for (JsonNode node : root.path("entries")) {
            List<String> keywords = new ArrayList<>();
            node.path("keywords").forEach(k -> keywords.add(k.asText().toLowerCase(Locale.ROOT)));
            loaded.add(new Entry(
                    node.path("id").asText(),
                    node.path("type").asText("objection"),
                    List.copyOf(keywords),
                    node.path("title").asText(),
                    node.path("tip").asText(),
                    node.path("response").asText()
            ));
        }
        return List.copyOf(loaded);
    }

    public List<Hit> search(String text, int limit) {
        return search(text, limit, null);
    }

    /** @param queryVector embedding of {@code text}; when present and entries are embedded it replaces 3-gram similarity */
    public List<Hit> search(String text, int limit, float[] queryVector) {
        String normalized = text == null ? "" : text.toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (normalized.isBlank()) {
            return List.of();
        }
        List<Hit> hits = new ArrayList<>();
        for (Entry entry : entries) {
            int keyword = keywordScore(entry, normalized);
            float[] entryVector = queryVector == null ? null : entryVectors.get(entry.id());
            int semanticPoints;
            if (entryVector != null) {
                // bge-m3 cosine: ~0.5+ is a real topical match; scale to a few points.
                double cos = EmbeddingClient.dot(queryVector, entryVector);
                if (keyword == 0 && cos < MIN_EMBEDDING_ONLY) {
                    continue;
                }
                semanticPoints = (int) Math.round(Math.max(0, cos - 0.4) * 20);
            } else {
                double semantic = textIndex.similarity(normalized, entry.id());
                if (keyword == 0 && semantic < MIN_SEMANTIC_ONLY) {
                    continue;
                }
                // Scale cosine [0..1] into integer points; require some signal.
                semanticPoints = (int) Math.round(semantic * 10);
            }
            int score = keyword + semanticPoints;
            if (score <= 0) {
                continue;
            }
            hits.add(new Hit(entry, score, keyword));
        }
        hits.sort(Comparator.comparingInt(Hit::score).reversed());
        return hits.size() <= limit ? List.copyOf(hits) : List.copyOf(hits.subList(0, limit));
    }

    private static int keywordScore(Entry entry, String normalized) {
        int score = 0;
        for (String keyword : entry.keywords()) {
            if (keyword != null && !keyword.isBlank() && normalized.contains(keyword)) {
                score += keyword.contains(" ") ? 3 : 2;
            }
        }
        return score;
    }

    int size() {
        return entries.size();
    }
}
