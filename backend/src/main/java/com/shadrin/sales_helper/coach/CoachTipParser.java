package com.shadrin.sales_helper.coach;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Slf4j
public final class CoachTipParser {

    private static final Set<String> TYPES = Set.of("objection", "question", "next_step", "warning");
    private static final int MAX_TIP_LENGTH = 120;

    private CoachTipParser() {
    }

    /**
     * @return empty if the model output is not the expected JSON; an empty list is a valid "nothing to suggest"
     */
    public static Optional<List<CoachTip>> parse(ObjectMapper objectMapper, String rawText, int maxTips) {
        if (rawText == null || rawText.isBlank()) {
            return Optional.empty();
        }
        String json = extractJson(rawText.trim());
        try {
            JsonNode tipsNode = objectMapper.readTree(json).path("tips");
            if (!tipsNode.isArray()) {
                return Optional.empty();
            }
            List<CoachTip> tips = new ArrayList<>();
            for (JsonNode node : tipsNode) {
                String text = node.path("text").asText("").trim();
                if (text.isEmpty()) {
                    continue;
                }
                String type = node.path("type").asText("question");
                String sourceId = node.path("sourceId").isTextual() ? node.path("sourceId").asText() : null;
                tips.add(new CoachTip(
                        TYPES.contains(type) ? type : "question",
                        text.length() <= MAX_TIP_LENGTH ? text : text.substring(0, MAX_TIP_LENGTH) + "…",
                        sourceId
                ));
                if (tips.size() >= maxTips) {
                    break;
                }
            }
            return Optional.of(List.copyOf(tips));
        } catch (Exception ex) {
            log.debug("Coach response is not JSON: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private static String extractJson(String text) {
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        return start >= 0 && end > start ? text.substring(start, end + 1) : text;
    }
}
