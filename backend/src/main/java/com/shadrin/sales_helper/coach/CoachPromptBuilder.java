package com.shadrin.sales_helper.coach;

import java.util.List;
import java.util.Map;

final class CoachPromptBuilder {

    private CoachPromptBuilder() {
    }

    static String build(
            List<TranscriptSegment> transcript,
            List<SalesKnowledgeBase.Hit> hits,
            List<MarketFactsKnowledge.Hit> factHits
    ) {
        return build(transcript, hits, factHits, null);
    }

    static String build(
            List<TranscriptSegment> transcript,
            List<SalesKnowledgeBase.Hit> hits,
            List<MarketFactsKnowledge.Hit> factHits,
            MarketFactsKnowledge.CardSnapshot selectedProject
    ) {
        StringBuilder prompt = new StringBuilder("## Транскрипт (последние реплики)\n");
        for (TranscriptSegment segment : transcript) {
            prompt.append(segment.label()).append(": ").append(segment.text()).append('\n');
        }

        if (selectedProject != null) {
            prompt.append("\n## Выбранный проект (шаблон звонка)\n");
            prompt.append("Менеджер продаёт размещение / продукт именно этого носителя. ")
                    .append("Подсказки и факты опирайся на него в первую очередь.\n");
            prompt.append("- id=").append(selectedProject.id())
                    .append(" side=").append(selectedProject.side())
                    .append(" [").append(selectedProject.mediaType()).append("] ")
                    .append(selectedProject.name()).append('\n');
            if (selectedProject.summary() != null && !selectedProject.summary().isBlank()) {
                prompt.append("  summary: ").append(selectedProject.summary()).append('\n');
            }
            appendFact(prompt, selectedProject, "regions");
            appendFact(prompt, selectedProject, "geoAudience");
            for (Map.Entry<String, String> fact : selectedProject.facts().entrySet()) {
                String key = fact.getKey();
                if ("regions".equals(key) || "geoAudience".equals(key)) {
                    continue;
                }
                prompt.append("  ").append(key).append(": ")
                        .append(trim(fact.getValue(), 280)).append('\n');
            }
        }

        prompt.append("\n## Плейбук\n");
        if (hits.isEmpty()) {
            prompt.append("Подходящих записей нет.\n");
        }
        for (SalesKnowledgeBase.Hit hit : hits) {
            SalesKnowledgeBase.Entry entry = hit.entry();
            prompt.append("- id=").append(entry.id())
                    .append(" score=").append(hit.score())
                    .append(" [").append(entry.type()).append("] ").append(entry.title())
                    .append("\n  подсказка: ").append(entry.tip())
                    .append("\n  пример ответа: ").append(entry.response())
                    .append('\n');
        }

        prompt.append("\n## Факты о нас и конкурентах\n");
        if (factHits == null || factHits.isEmpty()) {
            prompt.append("Подходящих карточек нет.\n");
        } else {
            boolean hasGeo = factHits.stream().anyMatch(h ->
                    hasFactKey(h.card(), "regions") || hasFactKey(h.card(), "geoAudience"));
            if (hasGeo) {
                prompt.append("Для возражения про регионы/охват используй заполненные regions/geoAudience ")
                        .append("из side=ours — первая подсказка должна быть фактовой репликой, не «уточни».\n");
            }
            for (MarketFactsKnowledge.Hit hit : factHits) {
                MarketFactsKnowledge.CardSnapshot card = hit.card();
                prompt.append("- id=").append(card.id())
                        .append(" score=").append(hit.score())
                        .append(" side=").append(card.side())
                        .append(" [").append(card.mediaType()).append("] ")
                        .append(card.name()).append('\n');
                if (card.summary() != null && !card.summary().isBlank()) {
                    prompt.append("  summary: ").append(card.summary()).append('\n');
                }
                // Prefer geo fields first so the model sees them before long metrics.
                appendFact(prompt, card, "regions");
                appendFact(prompt, card, "geoAudience");
                for (Map.Entry<String, String> fact : card.facts().entrySet()) {
                    String key = fact.getKey();
                    if ("regions".equals(key) || "geoAudience".equals(key)) {
                        continue;
                    }
                    prompt.append("  ").append(key).append(": ")
                            .append(trim(fact.getValue(), 280)).append('\n');
                }
            }
        }

        prompt.append("\nВерни JSON с подсказками на последнюю реплику клиента.");
        return prompt.toString();
    }

    /** Back-compat for older tests. */
    static String build(List<TranscriptSegment> transcript, List<SalesKnowledgeBase.Hit> hits) {
        return build(transcript, hits, List.of());
    }

    private static void appendFact(StringBuilder prompt, MarketFactsKnowledge.CardSnapshot card, String key) {
        String value = card.facts().get(key);
        if (value == null || value.isBlank()) {
            return;
        }
        prompt.append("  ").append(key).append(": ").append(trim(value, 280)).append('\n');
    }

    private static boolean hasFactKey(MarketFactsKnowledge.CardSnapshot card, String key) {
        String value = card.facts().get(key);
        return value != null && !value.isBlank();
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return "";
        }
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "…";
    }
}
