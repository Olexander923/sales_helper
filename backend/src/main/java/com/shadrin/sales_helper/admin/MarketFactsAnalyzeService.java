package com.shadrin.sales_helper.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.llm.LlmClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class MarketFactsAnalyzeService {

    private static final int MAX_CORPUS_CHARS = 70_000;

    private final LlmClient llmClient;
    private final MarketFactsSourceFetcher sourceFetcher;
    private final MarketFactsAdminService marketFactsAdminService;
    private final ObjectMapper objectMapper;

    public record AnalyzeRequest(
            String name,
            String mediaType,
            String cardId,
            MarketFactsDocument.LinkSetDto links,
            List<MarketFactsDocument.AttachmentDto> attachments,
            String rawText
    ) {
    }

    public record AnalyzeResponse(
            Map<String, String> facts,
            String summary,
            List<String> keywords,
            List<String> sourcesUsed,
            List<String> warnings
    ) {
    }

    public AnalyzeResponse analyze(AnalyzeRequest request) {
        if (!llmClient.isEnabled()) {
            throw new IllegalStateException(
                    "LLM не настроен (SALES_LLM_API_KEY пустой). Без модели автозаполнение критериев невозможно.");
        }
        if (request == null) {
            throw new IllegalArgumentException("body required");
        }
        String mediaType = "portal".equalsIgnoreCase(request.mediaType())
                ? MarketFactsDefaults.TYPE_PORTAL
                : MarketFactsDefaults.TYPE_MAGAZINE;
        List<MarketFactsDocument.CriterionDto> criteria = mediaType.equals(MarketFactsDefaults.TYPE_PORTAL)
                ? MarketFactsDefaults.portal()
                : MarketFactsDefaults.magazine();

        List<MarketFactsSourceFetcher.FetchedSource> sources = sourceFetcher.collect(
                request.links(),
                request.attachments(),
                request.cardId(),
                request.rawText(),
                marketFactsAdminService::resolveAttachment
        );

        List<String> warnings = new ArrayList<>();
        List<String> used = new ArrayList<>();
        StringBuilder corpus = new StringBuilder();
        for (MarketFactsSourceFetcher.FetchedSource source : sources) {
            if (source.warning() != null && !source.warning().isBlank()) {
                warnings.add(source.warning());
            }
            if (source.text() == null || source.text().isBlank()) {
                continue;
            }
            used.add(source.label());
            if (corpus.length() > 0) {
                corpus.append("\n\n===== ").append(source.label()).append(" =====\n");
            } else {
                corpus.append("===== ").append(source.label()).append(" =====\n");
            }
            corpus.append(source.text());
            if (corpus.length() >= MAX_CORPUS_CHARS) {
                corpus.setLength(MAX_CORPUS_CHARS);
                corpus.append("\n…[корпус обрезан]");
                warnings.add("текст источников обрезан до лимита для модели");
                break;
            }
        }

        if (used.isEmpty()) {
            throw new IllegalArgumentException(
                    "Нет текста для анализа. Добавьте ссылки (сайт/медиакит/PDF), файлы или dump и повторите.");
        }

        String system = """
                Ты аналитик медиакитов и отраслевых площадок для рекламодателей.
                По источникам заполни карточку фактов.
                Правила:
                - Не выдумывай точные цифры, которых нет в тексте.
                - Если есть формулировки вроде «7 млн просмотров», «300 тысяч покупателей» — переноси их в нужные поля.
                - Качественные поля (тематики, форматы рекламы, УТП, гео, должности/ЛПР) заполняй по смыслу страницы, даже без медиакита.
                - Если данных реально нет — пустая строка "".
                Верни ТОЛЬКО JSON без markdown:
                {
                  "summary": "1-2 предложения",
                  "keywords": ["слово1", "слово2"],
                  "facts": { "<ключ>": "<значение на русском>" }
                }
                """;

        StringBuilder user = new StringBuilder();
        user.append("Название: ").append(nullToEmpty(request.name())).append('\n');
        user.append("Тип носителя: ").append(mediaType).append('\n');
        user.append("Нужные ключи facts:\n");
        for (MarketFactsDocument.CriterionDto criterion : criteria) {
            user.append("- ").append(criterion.key()).append(" — ").append(criterion.label()).append('\n');
        }
        user.append("\nИсточники:\n").append(corpus);

        Optional<String> raw = llmClient.completeForAnalysis(system, user.toString());
        if (raw.isEmpty()) {
            throw new IllegalStateException("Модель не ответила. Проверьте LLM ключ/лимиты и повторите.");
        }

        Parsed parsed = parseModelJson(raw.get(), criteria);
        if (parsed.facts().isEmpty() && (parsed.summary() == null || parsed.summary().isBlank())) {
            warnings.add("модель вернула пустой разбор; сырой ответ сохранён в логах");
            log.warn("Empty analyze parse. Raw: {}", truncateLog(raw.get()));
        }
        return new AnalyzeResponse(parsed.facts(), parsed.summary(), parsed.keywords(), used, warnings);
    }

    private Parsed parseModelJson(String raw, List<MarketFactsDocument.CriterionDto> criteria) {
        String json = unwrapJson(raw);
        try {
            JsonNode root = objectMapper.readTree(json);
            Map<String, String> facts = new LinkedHashMap<>();
            JsonNode factsNode = root.path("facts");
            for (MarketFactsDocument.CriterionDto criterion : criteria) {
                String value = "";
                if (factsNode.has(criterion.key())) {
                    value = factsNode.path(criterion.key()).asText("");
                }
                facts.put(criterion.key(), value == null ? "" : value.trim());
            }
            // keep unexpected keys if useful
            if (factsNode.isObject()) {
                factsNode.fields().forEachRemaining(entry -> {
                    if (!facts.containsKey(entry.getKey())) {
                        facts.put(entry.getKey(), entry.getValue().asText(""));
                    }
                });
            }
            List<String> keywords = new ArrayList<>();
            root.path("keywords").forEach(node -> {
                String value = node.asText("").trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
                if (!value.isBlank()) {
                    keywords.add(value);
                }
            });
            return new Parsed(facts, root.path("summary").asText("").trim(), keywords);
        } catch (Exception ex) {
            log.warn("Failed to parse analyze JSON: {}", ex.getMessage());
            Map<String, String> empty = new LinkedHashMap<>();
            for (MarketFactsDocument.CriterionDto criterion : criteria) {
                empty.put(criterion.key(), "");
            }
            return new Parsed(empty, "", List.of());
        }
    }

    private static String unwrapJson(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.startsWith("```")) {
            int firstNl = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstNl > 0 && lastFence > firstNl) {
                text = text.substring(firstNl + 1, lastFence).trim();
            }
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1);
        }
        return text;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String truncateLog(String value) {
        if (value.length() <= 800) {
            return value;
        }
        return value.substring(0, 800) + "…";
    }

    private record Parsed(Map<String, String> facts, String summary, List<String> keywords) {
    }
}
