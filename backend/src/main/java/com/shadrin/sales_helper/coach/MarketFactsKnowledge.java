package com.shadrin.sales_helper.coach;

import com.shadrin.sales_helper.admin.MarketFactsAdminService;
import com.shadrin.sales_helper.admin.MarketFactsDocument;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * In-memory index of our projects + competitors for live tips.
 * Reloaded when admin saves market-facts.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketFactsKnowledge {

    public record CardSnapshot(
            String id,
            String side,
            String name,
            String mediaType,
            String summary,
            List<String> keywords,
            Map<String, String> facts
    ) {
    }

    public record Hit(CardSnapshot card, int score) {
    }

    private final MarketFactsAdminService marketFactsAdminService;
    private volatile List<CardSnapshot> cards = List.of();

    @PostConstruct
    public void load() {
        reload();
    }

    public synchronized void reload() {
        try {
            MarketFactsDocument doc = marketFactsAdminService.get();
            List<CardSnapshot> loaded = new ArrayList<>();
            for (MarketFactsDocument.FactCardDto card : safe(doc.ourProjects())) {
                loaded.add(toSnapshot(card, "ours"));
            }
            for (MarketFactsDocument.FactCardDto card : safe(doc.competitors())) {
                loaded.add(toSnapshot(card, "competitor"));
            }
            cards = List.copyOf(loaded);
            log.info("Market facts knowledge loaded: {} cards", cards.size());
        } catch (Exception ex) {
            log.error("Failed to load market facts knowledge: {}", ex.getMessage());
            cards = List.of();
        }
    }

    public CardSnapshot findOurs(String projectId) {
        if (projectId == null || projectId.isBlank()) {
            return null;
        }
        for (CardSnapshot card : cards) {
            if ("ours".equals(card.side()) && projectId.equals(card.id())) {
                return card;
            }
        }
        return null;
    }

    public List<Hit> search(String text, int limit) {
        String normalized = normalize(text);
        if (normalized.isBlank() || limit <= 0) {
            return List.of();
        }
        boolean regionish = containsAny(normalized,
                "регион", "географ", "распростра", "сибирь", "сибир", "центральн",
                "москв", "област", "округ", "федеральн", "охват", "город");

        List<Hit> hits = new ArrayList<>();
        for (CardSnapshot card : cards) {
            int score = score(card, normalized);
            if (regionish && "ours".equals(card.side())) {
                score += 2;
                if (hasFact(card, "geoAudience") || hasFact(card, "regions")) {
                    score += 4;
                }
            }
            if (score > 0) {
                hits.add(new Hit(card, score));
            }
        }

        // Always surface our projects for region objections even with weak keyword match.
        if (regionish) {
            for (CardSnapshot card : cards) {
                if (!"ours".equals(card.side())) {
                    continue;
                }
                boolean already = hits.stream().anyMatch(h -> h.card().id().equals(card.id()));
                if (!already) {
                    hits.add(new Hit(card, 3));
                }
            }
        }

        return hits.stream()
                .sorted(Comparator.comparingInt(Hit::score).reversed())
                .limit(limit)
                .toList();
    }

    private static int score(CardSnapshot card, String normalized) {
        int score = 0;
        String name = normalize(card.name());
        if (!name.isBlank() && normalized.contains(name)) {
            score += 6;
        }
        for (String keyword : card.keywords()) {
            String key = normalize(keyword);
            if (!key.isBlank() && normalized.contains(key)) {
                score += key.contains(" ") ? 3 : 2;
            }
        }
        for (Map.Entry<String, String> entry : card.facts().entrySet()) {
            String value = normalize(entry.getValue());
            if (value.isBlank() || isPlaceholder(value)) {
                continue;
            }
            // light overlap on fact tokens for geo/topics
            if (("geoAudience".equals(entry.getKey()) || "regions".equals(entry.getKey())
                    || "industryTopics".equals(entry.getKey()) || "usp".equals(entry.getKey()))
                    && tokenOverlap(normalized, value) >= 1) {
                score += 2;
            }
        }
        if (containsAny(normalized, "конкурент", "у вас", "у них", "сравни") && "competitor".equals(card.side())) {
            score += 2;
        }
        return score;
    }

    private static boolean hasFact(CardSnapshot card, String key) {
        String value = card.facts().getOrDefault(key, "");
        return value != null && !value.isBlank() && !isPlaceholder(normalize(value));
    }

    private static boolean isPlaceholder(String normalized) {
        return normalized.equals("не указано")
                || normalized.equals("нет данных")
                || normalized.equals("н/д")
                || normalized.equals("-");
    }

    private static int tokenOverlap(String query, String value) {
        int hits = 0;
        for (String token : value.split("[^a-zA-Zа-яА-Я0-9]+")) {
            if (token.length() < 4) {
                continue;
            }
            if (query.contains(token)) {
                hits++;
            }
        }
        return hits;
    }

    private static boolean containsAny(String text, String... needles) {
        for (String needle : needles) {
            if (text.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static CardSnapshot toSnapshot(MarketFactsDocument.FactCardDto card, String side) {
        Map<String, String> facts = new LinkedHashMap<>();
        if (card.facts() != null) {
            card.facts().forEach((k, v) -> {
                if (k != null && v != null && !v.isBlank() && !isPlaceholder(normalize(v))) {
                    facts.put(k, v.trim());
                }
            });
        }
        List<String> keywords = card.keywords() == null ? List.of() : List.copyOf(card.keywords());
        return new CardSnapshot(
                card.id(),
                side,
                card.name() == null ? "" : card.name(),
                card.mediaType() == null ? "portal" : card.mediaType(),
                card.summary() == null ? "" : card.summary(),
                keywords,
                Map.copyOf(facts)
        );
    }

    private static List<MarketFactsDocument.FactCardDto> safe(List<MarketFactsDocument.FactCardDto> list) {
        return list == null ? List.of() : list;
    }

    private static String normalize(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replace('ё', 'е').trim();
    }

    int size() {
        return cards.size();
    }
}
