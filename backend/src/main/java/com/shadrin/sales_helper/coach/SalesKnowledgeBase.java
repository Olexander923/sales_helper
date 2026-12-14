package com.shadrin.sales_helper.coach;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.admin.AdminProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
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
    public record Hit(Entry entry, int score) {}

    private final ObjectMapper objectMapper;
    private final AdminProperties adminProperties;
    private final PlaybookTextIndex textIndex = new PlaybookTextIndex();
    private volatile List<Entry> entries = List.of();

    @PostConstruct
    void load() {
        try {
            Path override = Path.of(adminProperties.dataDir()).resolve("playbook.json");
            if (Files.isRegularFile(override)) {
                try (InputStream input = Files.newInputStream(override)) {
                    entries = parse(objectMapper.readTree(input));
                    textIndex.rebuild(entries);
                    log.info("Sales knowledge base loaded from {}: {} entries", override, entries.size());
                    return;
                }
            }
            try (InputStream input = new ClassPathResource(RESOURCE).getInputStream()) {
                entries = parse(objectMapper.readTree(input));
                textIndex.rebuild(entries);
                log.info("Sales knowledge base loaded: {} entries", entries.size());
            }
        } catch (Exception ex) {
            log.error("Failed to load playbook: {}", ex.getMessage());
            entries = List.of();
        }
    }

    public synchronized void reloadFrom(JsonNode root) {
        entries = parse(root);
        textIndex.rebuild(entries);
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
        String normalized = text == null ? "" : text.toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (normalized.isBlank()) {
            return List.of();
        }
        List<Hit> hits = new ArrayList<>();
        for (Entry entry : entries) {
            int keyword = keywordScore(entry, normalized);
            double semantic = textIndex.similarity(normalized, entry.id());
            // Scale cosine [0..1] into integer points; require some signal.
            int semanticPoints = (int) Math.round(semantic * 10);
            int score = keyword + semanticPoints;
            if (keyword == 0 && semantic < 0.12) {
                continue;
            }
            if (score <= 0) {
                continue;
            }
            hits.add(new Hit(entry, score));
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
