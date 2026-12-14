package com.shadrin.sales_helper.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.shadrin.sales_helper.coach.MarketFactsKnowledge;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class MarketFactsAdminService {

    private static final String CLASSPATH = "sales-coach/knowledge/market-facts.json";
    private static final String FILE_NAME = "market-facts.json";
    private static final String FILES_DIR = "market-facts-files";
    private static final long MAX_UPLOAD_BYTES = 25L * 1024 * 1024;

    private final ObjectMapper objectMapper;
    private final AdminProperties properties;
    private final MarketFactsKnowledge marketFactsKnowledge;

    public MarketFactsAdminService(
            ObjectMapper objectMapper,
            AdminProperties properties,
            @Lazy MarketFactsKnowledge marketFactsKnowledge
    ) {
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.marketFactsKnowledge = marketFactsKnowledge;
    }

    public MarketFactsDocument get() throws IOException {
        return toDocument(readTree());
    }

    /**
     * Ensures desktop template projects exist in «Наши проекты».
     * Runs after the context is up to avoid circular init with MarketFactsKnowledge.
     */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    void seedProjectTemplates() {
        try {
            MarketFactsDocument doc = toDocument(readTree());
            List<MarketFactsDocument.FactCardDto> existing = safeList(doc.ourProjects());
            Map<String, MarketFactsDocument.FactCardDto> byId = new LinkedHashMap<>();
            for (MarketFactsDocument.FactCardDto card : existing) {
                if (card.id() != null && !card.id().isBlank()) {
                    byId.put(card.id(), card);
                }
            }
            byId.remove("ours-federal-magazine");

            boolean changed = existing.size() != byId.size();
            for (MarketFactsDocument.FactCardDto seed : ProjectTemplates.defaults()) {
                if (!byId.containsKey(seed.id())) {
                    byId.put(seed.id(), seed);
                    changed = true;
                }
            }
            if (!changed) {
                return;
            }
            MarketFactsDocument merged = new MarketFactsDocument(
                    Math.max(doc.version(), 2),
                    doc.comment(),
                    doc.criteria(),
                    doc.criteriaByType(),
                    List.copyOf(byId.values()),
                    doc.competitors()
            );
            save(merged);
            log.info("Seeded project templates → {} ourProjects", byId.size());
        } catch (Exception ex) {
            log.warn("Could not seed project templates: {}", ex.getMessage());
        }
    }

    public MarketFactsDocument save(MarketFactsDocument document) throws IOException {
        validate(document);
        ObjectNode root = objectMapper.createObjectNode();
        root.put("version", Math.max(document.version(), 2));
        if (document.comment() != null && !document.comment().isBlank()) {
            root.put("_comment", document.comment());
        }

        Map<String, List<MarketFactsDocument.CriterionDto>> byType =
                document.criteriaByType() == null || document.criteriaByType().isEmpty()
                        ? MarketFactsDefaults.criteriaByType()
                        : document.criteriaByType();

        ArrayNode criteria = root.putArray("criteria");
        for (String item : flattenKeys(byType, document.criteria())) {
            criteria.add(item);
        }

        ObjectNode criteriaByType = root.putObject("criteriaByType");
        writeCriteriaGroup(criteriaByType, MarketFactsDefaults.TYPE_MAGAZINE, byType);
        writeCriteriaGroup(criteriaByType, MarketFactsDefaults.TYPE_PORTAL, byType);

        root.set("ourProjects", writeCards(document.ourProjects()));
        root.set("competitors", writeCards(document.competitors()));

        Path target = dataFile();
        Files.createDirectories(target.getParent());
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(target.toFile(), root);
        log.info(
                "Market facts saved (projects={}, competitors={}) → {}",
                size(document.ourProjects()),
                size(document.competitors()),
                target
        );
        if (marketFactsKnowledge != null) {
            marketFactsKnowledge.reload();
        }
        return get();
    }

    public MarketFactsDocument.AttachmentDto storeAttachment(String cardId, MultipartFile file)
            throws IOException {
        if (cardId == null || cardId.isBlank()) {
            throw new IllegalArgumentException("cardId required");
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("file required");
        }
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            throw new IllegalArgumentException("file too large (max 25 MB)");
        }
        String original = safeFileName(file.getOriginalFilename());
        String stored = UUID.randomUUID() + "-" + original;
        Path dir = filesDir().resolve(sanitizeId(cardId));
        Files.createDirectories(dir);
        Path target = dir.resolve(stored);
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, target);
        }
        String contentType = file.getContentType() == null ? "application/octet-stream" : file.getContentType();
        log.info("Stored market-facts attachment {} for card {}", stored, cardId);
        return new MarketFactsDocument.AttachmentDto(
                UUID.randomUUID().toString(),
                original,
                stored,
                contentType,
                file.getSize()
        );
    }

    public Path resolveAttachment(String cardId, String storedName) {
        Path path = filesDir().resolve(sanitizeId(cardId)).resolve(safeFileName(storedName));
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("attachment not found");
        }
        return path;
    }

    private void writeCriteriaGroup(
            ObjectNode parent,
            String type,
            Map<String, List<MarketFactsDocument.CriterionDto>> byType
    ) {
        List<MarketFactsDocument.CriterionDto> list = byType.getOrDefault(
                type,
                type.equals(MarketFactsDefaults.TYPE_PORTAL)
                        ? MarketFactsDefaults.portal()
                        : MarketFactsDefaults.magazine()
        );
        ArrayNode array = parent.putArray(type);
        for (MarketFactsDocument.CriterionDto item : list) {
            ObjectNode node = array.addObject();
            node.put("key", item.key());
            node.put("label", item.label());
        }
    }

    private ArrayNode writeCards(List<MarketFactsDocument.FactCardDto> cards) {
        ArrayNode array = objectMapper.createArrayNode();
        for (MarketFactsDocument.FactCardDto card : safeList(cards)) {
            ObjectNode node = array.addObject();
            node.put("id", card.id().trim());
            node.put("name", nullToEmpty(card.name()).trim());
            node.put("mediaType", normalizeMediaType(card.mediaType()));
            ArrayNode keywords = node.putArray("keywords");
            for (String keyword : safeList(card.keywords())) {
                if (keyword != null && !keyword.isBlank()) {
                    keywords.add(keyword.trim().toLowerCase(Locale.ROOT).replace('ё', 'е'));
                }
            }
            node.put("summary", nullToEmpty(card.summary()).trim());
            node.set("links", writeLinks(card.links()));
            ArrayNode attachments = node.putArray("attachments");
            for (MarketFactsDocument.AttachmentDto attachment : safeList(card.attachments())) {
                ObjectNode a = attachments.addObject();
                a.put("id", nullToEmpty(attachment.id()));
                a.put("name", nullToEmpty(attachment.name()));
                a.put("storedName", nullToEmpty(attachment.storedName()));
                a.put("contentType", nullToEmpty(attachment.contentType()));
                a.put("sizeBytes", attachment.sizeBytes());
            }
            ObjectNode facts = node.putObject("facts");
            if (card.facts() != null) {
                for (Map.Entry<String, String> entry : card.facts().entrySet()) {
                    if (entry.getKey() == null || entry.getKey().isBlank()) {
                        continue;
                    }
                    facts.put(entry.getKey().trim(), nullToEmpty(entry.getValue()).trim());
                }
            }
            node.put("rawText", nullToEmpty(card.rawText()).trim());
        }
        return array;
    }

    private ObjectNode writeLinks(MarketFactsDocument.LinkSetDto links) {
        ObjectNode node = objectMapper.createObjectNode();
        MarketFactsDocument.LinkSetDto safe = links == null
                ? new MarketFactsDocument.LinkSetDto("", "", "", List.of())
                : links;
        node.put("website", nullToEmpty(safe.website()).trim());
        node.put("mediakit", nullToEmpty(safe.mediakit()).trim());
        node.put("pdf", nullToEmpty(safe.pdf()).trim());
        ArrayNode other = node.putArray("other");
        for (MarketFactsDocument.NamedLinkDto item : safeList(safe.other())) {
            if (item == null || item.url() == null || item.url().isBlank()) {
                continue;
            }
            ObjectNode link = other.addObject();
            link.put("label", nullToEmpty(item.label()).trim());
            link.put("url", item.url().trim());
        }
        return node;
    }

    private MarketFactsDocument toDocument(JsonNode root) {
        Map<String, List<MarketFactsDocument.CriterionDto>> byType = readCriteriaByType(root);
        List<String> criteria = new ArrayList<>();
        root.path("criteria").forEach(node -> criteria.add(node.asText()));
        if (criteria.isEmpty()) {
            criteria.addAll(flattenKeys(byType, List.of()));
        }
        return new MarketFactsDocument(
                root.path("version").asInt(2),
                root.path("_comment").asText(""),
                criteria,
                byType,
                readCards(root.path("ourProjects")),
                readCards(root.path("competitors"))
        );
    }

    private Map<String, List<MarketFactsDocument.CriterionDto>> readCriteriaByType(JsonNode root) {
        JsonNode node = root.path("criteriaByType");
        if (!node.isObject() || node.isEmpty()) {
            return MarketFactsDefaults.criteriaByType();
        }
        Map<String, List<MarketFactsDocument.CriterionDto>> map = new LinkedHashMap<>();
        map.put(MarketFactsDefaults.TYPE_MAGAZINE, readCriterionList(node.path(MarketFactsDefaults.TYPE_MAGAZINE), MarketFactsDefaults.magazine()));
        map.put(MarketFactsDefaults.TYPE_PORTAL, readCriterionList(node.path(MarketFactsDefaults.TYPE_PORTAL), MarketFactsDefaults.portal()));
        return map;
    }

    private List<MarketFactsDocument.CriterionDto> readCriterionList(
            JsonNode array,
            List<MarketFactsDocument.CriterionDto> fallback
    ) {
        if (!array.isArray() || array.isEmpty()) {
            return fallback;
        }
        List<MarketFactsDocument.CriterionDto> list = new ArrayList<>();
        for (JsonNode item : array) {
            String key = item.path("key").asText("");
            if (key.isBlank()) {
                continue;
            }
            String label = item.path("label").asText(key);
            list.add(new MarketFactsDocument.CriterionDto(key, label));
        }
        return list.isEmpty() ? fallback : list;
    }

    private List<MarketFactsDocument.FactCardDto> readCards(JsonNode array) {
        List<MarketFactsDocument.FactCardDto> cards = new ArrayList<>();
        for (JsonNode node : array) {
            List<String> keywords = new ArrayList<>();
            node.path("keywords").forEach(k -> keywords.add(k.asText()));
            Map<String, String> facts = new LinkedHashMap<>();
            node.path("facts").fields().forEachRemaining(entry ->
                    facts.put(entry.getKey(), entry.getValue().asText("")));
            cards.add(new MarketFactsDocument.FactCardDto(
                    node.path("id").asText(),
                    node.path("name").asText(""),
                    normalizeMediaType(node.path("mediaType").asText("")),
                    keywords,
                    node.path("summary").asText(""),
                    readLinks(node.path("links")),
                    readAttachments(node.path("attachments")),
                    facts,
                    node.path("rawText").asText("")
            ));
        }
        return cards;
    }

    private MarketFactsDocument.LinkSetDto readLinks(JsonNode node) {
        List<MarketFactsDocument.NamedLinkDto> other = new ArrayList<>();
        node.path("other").forEach(item -> other.add(new MarketFactsDocument.NamedLinkDto(
                item.path("label").asText(""),
                item.path("url").asText("")
        )));
        return new MarketFactsDocument.LinkSetDto(
                node.path("website").asText(""),
                node.path("mediakit").asText(""),
                node.path("pdf").asText(""),
                other
        );
    }

    private List<MarketFactsDocument.AttachmentDto> readAttachments(JsonNode array) {
        List<MarketFactsDocument.AttachmentDto> list = new ArrayList<>();
        for (JsonNode node : array) {
            list.add(new MarketFactsDocument.AttachmentDto(
                    node.path("id").asText(""),
                    node.path("name").asText(""),
                    node.path("storedName").asText(""),
                    node.path("contentType").asText(""),
                    node.path("sizeBytes").asLong(0)
            ));
        }
        return list;
    }

    private void validate(MarketFactsDocument document) {
        if (document == null) {
            throw new IllegalArgumentException("body required");
        }
        validateCards("ourProjects", document.ourProjects());
        validateCards("competitors", document.competitors());
    }

    private void validateCards(String label, List<MarketFactsDocument.FactCardDto> cards) {
        if (cards == null) {
            throw new IllegalArgumentException(label + " required");
        }
        for (MarketFactsDocument.FactCardDto card : cards) {
            if (card.id() == null || card.id().isBlank()) {
                throw new IllegalArgumentException(label + ": id required");
            }
            if (card.name() == null || card.name().isBlank()) {
                throw new IllegalArgumentException(label + ": name required for " + card.id());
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

    private Path filesDir() {
        return Path.of(properties.dataDir()).resolve(FILES_DIR);
    }

    private static List<String> flattenKeys(
            Map<String, List<MarketFactsDocument.CriterionDto>> byType,
            List<String> fallback
    ) {
        List<String> keys = new ArrayList<>();
        for (List<MarketFactsDocument.CriterionDto> group : byType.values()) {
            for (MarketFactsDocument.CriterionDto item : group) {
                if (!keys.contains(item.key())) {
                    keys.add(item.key());
                }
            }
        }
        if (keys.isEmpty()) {
            return safeList(fallback).isEmpty() ? MarketFactsDefaults.flatKeys() : safeList(fallback);
        }
        return keys;
    }

    private static String normalizeMediaType(String raw) {
        if (raw != null && raw.trim().equalsIgnoreCase(MarketFactsDefaults.TYPE_PORTAL)) {
            return MarketFactsDefaults.TYPE_PORTAL;
        }
        return MarketFactsDefaults.TYPE_MAGAZINE;
    }

    private static String sanitizeId(String id) {
        return id.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static String safeFileName(String name) {
        String base = name == null || name.isBlank() ? "file.bin" : Path.of(name).getFileName().toString();
        return base.replace('\\', '_').replace('/', '_').replace('\0', '_');
    }

    private static int size(List<?> list) {
        return list == null ? 0 : list.size();
    }

    private static <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
