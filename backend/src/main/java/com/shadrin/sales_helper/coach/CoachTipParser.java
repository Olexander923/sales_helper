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
    private static final int MAX_REPLY_LENGTH = 400;

    private CoachTipParser() {
    }

    /**
     * @return empty if the model output is not the expected JSON; an empty list is a valid "nothing to suggest"
     */
    public record Parsed(List<CoachTip> tips, String stage) {
    }

    private static final Set<String> STAGES = Set.of("opening", "needs", "presentation", "objections", "closing");

    public static Optional<List<CoachTip>> parse(ObjectMapper objectMapper, String rawText, int maxTips) {
        return parseResult(objectMapper, rawText, maxTips).map(Parsed::tips);
    }

    public static Optional<Parsed> parseResult(ObjectMapper objectMapper, String rawText, int maxTips) {
        if (rawText == null || rawText.isBlank()) {
            return Optional.empty();
        }
        String json = extractJson(rawText.trim());
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode tipsNode = root.path("tips");
            String stage = root.path("stage").asText("");
            stage = STAGES.contains(stage) ? stage : null;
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
                String reply = node.path("reply").isTextual() ? node.path("reply").asText("").trim() : "";
                tips.add(new CoachTip(
                        TYPES.contains(type) ? type : "question",
                        text.length() <= MAX_TIP_LENGTH ? text : text.substring(0, MAX_TIP_LENGTH) + "…",
                        sourceId,
                        reply.isEmpty() ? null
                                : reply.length() <= MAX_REPLY_LENGTH ? reply : reply.substring(0, MAX_REPLY_LENGTH) + "…"
                ));
                if (tips.size() >= maxTips) {
                    break;
                }
            }
            return Optional.of(new Parsed(List.copyOf(tips), stage));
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
