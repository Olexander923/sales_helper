package com.shadrin.sales_helper.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.shadrin.sales_helper.coach.SalesKnowledgeBase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class PlaybookAdminService {

    private static final String CLASSPATH = "sales-coach/knowledge/playbook.json";
    private static final String FILE_NAME = "playbook.json";

    private final ObjectMapper objectMapper;
    private final AdminProperties properties;
    private final SalesKnowledgeBase knowledgeBase;

    public PlaybookDocument get() throws IOException {
        JsonNode root = readTree();
        List<PlaybookDocument.PlaybookEntryDto> entries = new ArrayList<>();
        for (JsonNode node : root.path("entries")) {
            List<String> keywords = new ArrayList<>();
            node.path("keywords").forEach(k -> keywords.add(k.asText()));
            entries.add(new PlaybookDocument.PlaybookEntryDto(
                    node.path("id").asText(),
                    node.path("type").asText("objection"),
                    keywords,
                    node.path("title").asText(),
                    node.path("tip").asText(),
                    node.path("response").asText()
            ));
        }
        return new PlaybookDocument(
                root.path("version").asInt(1),
                root.path("_comment").asText(""),
                entries
        );
    }

    /**
     * Merge draft entries from call analysis into the live playbook (replace same id).
     */
    public PlaybookDocument appendEntries(List<PlaybookDocument.PlaybookEntryDto> incoming) throws IOException {
        if (incoming == null || incoming.isEmpty()) {
            throw new IllegalArgumentException("нет записей для добавления");
        }
        PlaybookDocument current = get();
        List<PlaybookDocument.PlaybookEntryDto> merged = new ArrayList<>(current.entries());
        for (PlaybookDocument.PlaybookEntryDto entry : incoming) {
            if (entry == null || entry.id() == null || entry.id().isBlank()) {
                continue;
            }
            merged.removeIf(e -> e.id().equals(entry.id()));
            merged.add(entry);
        }
        return save(new PlaybookDocument(current.version(), current.comment(), merged));
    }

    public PlaybookDocument save(PlaybookDocument document) throws IOException {
        validate(document);
        ObjectNode root = objectMapper.createObjectNode();
        root.put("version", document.version() <= 0 ? 1 : document.version());
        if (document.comment() != null && !document.comment().isBlank()) {
            root.put("_comment", document.comment());
        }
        ArrayNode entries = root.putArray("entries");
        for (PlaybookDocument.PlaybookEntryDto entry : document.entries()) {
            ObjectNode node = entries.addObject();
            node.put("id", entry.id().trim());
            node.put("type", entry.type().trim());
            ArrayNode keywords = node.putArray("keywords");
            for (String keyword : entry.keywords()) {
                if (keyword != null && !keyword.isBlank()) {
                    keywords.add(keyword.trim().toLowerCase(Locale.ROOT).replace('ё', 'е'));
                }
            }
            node.put("title", entry.title() == null ? "" : entry.title().trim());
            node.put("tip", entry.tip() == null ? "" : entry.tip().trim());
            node.put("response", entry.response() == null ? "" : entry.response().trim());
        }

        Path target = dataFile();
        Files.createDirectories(target.getParent());
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(target.toFile(), root);
        knowledgeBase.reloadFrom(root);
        log.info("Playbook saved ({} entries) → {}", document.entries().size(), target);
        return get();
    }

    private void validate(PlaybookDocument document) {
        if (document == null || document.entries() == null) {
            throw new IllegalArgumentException("entries required");
        }
        for (PlaybookDocument.PlaybookEntryDto entry : document.entries()) {
            if (entry.id() == null || entry.id().isBlank()) {
                throw new IllegalArgumentException("entry id required");
            }
            if (entry.keywords() == null || entry.keywords().isEmpty()) {
                throw new IllegalArgumentException("keywords required for " + entry.id());
            }
            if (entry.tip() == null || entry.tip().isBlank()) {
                throw new IllegalArgumentException("tip required for " + entry.id());
            }
        }
    }

    private JsonNode readTree() throws IOException {
        Path override = dataFile();
        if (Files.isRegularFile(override)) {
            try (InputStream in = Files.newInputStream(override)) {
                return objectMapper.readTree(in);
            }
        }
        try (InputStream in = new ClassPathResource(CLASSPATH).getInputStream()) {
            return objectMapper.readTree(in);
        }
    }

    private Path dataFile() {
        return Path.of(properties.dataDir()).resolve(FILE_NAME);
    }
}
