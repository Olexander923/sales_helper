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
 * Keyword-scored playbook (objections, script steps). Same approach as the AUMI
 * user-assistant knowledge topics; to be replaced by vector search once real scripts arrive.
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

    public record Hit(Entry entry, int score) {}

    private final ObjectMapper objectMapper;
    private final AdminProperties adminProperties;
    private volatile List<Entry> entries = List.of();

    @PostConstruct
    void load() {
        try {
            Path override = Path.of(adminProperties.dataDir()).resolve("playbook.json");
            if (Files.isRegularFile(override)) {
                try (InputStream input = Files.newInputStream(override)) {
                    entries = parse(objectMapper.readTree(input));
                    log.info("Sales knowledge base loaded from {}: {} entries", override, entries.size());
                    return;
                }
            }
            try (InputStream input = new ClassPathResource(RESOURCE).getInputStream()) {
                entries = parse(objectMapper.readTree(input));
                log.info("Sales knowledge base loaded: {} entries", entries.size());
            }
        } catch (Exception ex) {
            log.error("Failed to load playbook: {}", ex.getMessage());
            entries = List.of();
        }
    }

    public synchronized void reloadFrom(JsonNode root) {
        entries = parse(root);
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
        return entries.stream()
                .map(entry -> new Hit(entry, score(entry, normalized)))
                .filter(hit -> hit.score() > 0)
                .sorted(Comparator.comparingInt(Hit::score).reversed())
                .limit(limit)
                .toList();
    }

    private static int score(Entry entry, String normalized) {
        int score = 0;
        for (String keyword : entry.keywords()) {
            if (normalized.contains(keyword)) {
                score += keyword.contains(" ") ? 3 : 2;
            }
        }
        return score;
    }

    int size() {
        return entries.size();
    }
}
