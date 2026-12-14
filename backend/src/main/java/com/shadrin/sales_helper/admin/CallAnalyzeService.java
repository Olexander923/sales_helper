package com.shadrin.sales_helper.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.llm.LlmClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CallAnalyzeService {

    /** Keep transcript shorter so the model has room for a complete JSON reply. */
    private static final int MAX_TRANSCRIPT_CHARS = 12_000;

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;

    public CallUploadRecord.Analysis analyze(String uploadId, String transcript) {
        if (!llmClient.isEnabled()) {
            throw new IllegalStateException(
                    "LLM не настроен (SALES_LLM_API_KEY пустой). Без модели разбор звонка невозможен.");
        }
        if (transcript == null || transcript.isBlank()) {
            throw new IllegalArgumentException("Пустой транскрипт");
        }
        String clipped = transcript.length() > MAX_TRANSCRIPT_CHARS
                ? transcript.substring(0, MAX_TRANSCRIPT_CHARS) + "\n…[транскрипт обрезан]"
                : transcript;

        String system = """
                Ты — тренер B2B-продаж (реклама в отраслевых СМИ / порталах).
                Дан монофонический транскрипт звонка (спикеры не размечены).
                Верни ТОЛЬКО компактный JSON без markdown и без лишнего текста.
                Лимит ответа жёсткий — пиши кратко, иначе JSON обрежется.

                Схема:
                {
                  "summary": "1 предложение",
                  "mistakes": ["до 3 коротких пунктов"],
                  "wins": ["до 3 коротких пунктов"],
                  "recommendations": ["до 3 коротких пунктов"],
                  "playbookDraft": [
                    {
                      "id": "from-call-1",
                      "type": "objection",
                      "keywords": ["слово1","слово2"],
                      "title": "заголовок",
                      "tip": "до 12 слов",
                      "response": "до 28 слов"
                    }
                  ]
                }

                Правила:
                - mistakes/wins/recommendations: максимум по 3 строки, каждая до 12 слов;
                - playbookDraft: ОБЯЗАТЕЛЬНО 2–3 записи (не оставляй массив пустым);
                - вытащи реальные возражения/отговорки клиента ИЛИ сильные next_step из звонка
                  (бюджет, «уже работаем», аудитория/регион, «пришлите КП», «подумаем», сроки);
                - keywords: 2–5 коротких фраз так, как говорит клиент;
                - tip: что сказать менеджеру (повелительное, до 12 слов);
                - response: пример фразы менеджеру (до 35 слов), без выдуманных цифр;
                - type: objection | question | next_step;
                - не выдумывай цены/регионы/цифры вне транскрипта;
                - обязательно закрой все скобки JSON.
                """;

        String user = "uploadId=" + uploadId + "\n\n## Транскрипт\n" + clipped;
        Optional<String> raw = llmClient.completeForAnalysis(system, user);
        if (raw.isEmpty()) {
            throw new IllegalStateException("Модель не вернула разбор звонка");
        }
        CallUploadRecord.Analysis analysis = parse(uploadId, raw.get());
        if (analysis.playbookDraft() == null || analysis.playbookDraft().isEmpty()) {
            List<PlaybookDocument.PlaybookEntryDto> draft = extractPlaybookDraft(uploadId, clipped);
            if (!draft.isEmpty()) {
                log.info("Call {}: filled empty playbookDraft via second pass ({} entries)", uploadId, draft.size());
                return new CallUploadRecord.Analysis(
                        analysis.summary(),
                        analysis.mistakes(),
                        analysis.wins(),
                        analysis.recommendations(),
                        draft
                );
            }
        }
        return analysis;
    }

    /**
     * Narrow second prompt: many models fill summary but leave playbookDraft empty.
     */
    private List<PlaybookDocument.PlaybookEntryDto> extractPlaybookDraft(String uploadId, String transcript) {
        String system = """
                Извлеки из транскрипта B2B-звонка 2–3 записи для плейбука менеджера.
                Верни ТОЛЬКО JSON: {"playbookDraft":[...]} без markdown.
                Каждая запись: id, type (objection|question|next_step), keywords[2-5],
                title, tip (до 12 слов, повелительное), response (до 35 слов).
                Бери только то, что реально звучит в разговоре (бюджет, уже работаем,
                аудитория/регион, пришлите КП, подумаем, перенос сроков).
                """;
        Optional<String> raw = llmClient.completeForAnalysis(system, "## Транскрипт\n" + transcript);
        if (raw.isEmpty()) {
            return List.of();
        }
        try {
            return parse(uploadId, raw.get()).playbookDraft();
        } catch (Exception ex) {
            log.warn("Second-pass playbookDraft failed for {}: {}", uploadId, ex.getMessage());
            return List.of();
        }
    }

    private CallUploadRecord.Analysis parse(String uploadId, String raw) {
        String json = stripFence(raw);
        Exception last = null;
        for (String candidate : List.of(json, repairTruncatedJson(json))) {
            try {
                JsonNode root = objectMapper.readTree(candidate);
                return toAnalysis(uploadId, root);
            } catch (Exception ex) {
                last = ex;
            }
        }
        log.warn("Failed to parse call analysis JSON (len={}): {}", json.length(),
                last == null ? "?" : last.getMessage());
        throw new IllegalStateException(
                "Не удалось разобрать ответ модели (часто обрезан из‑за лимита токенов). "
                        + "Нажмите «Ещё раз». "
                        + (last == null ? "" : last.getMessage()));
    }

    private CallUploadRecord.Analysis toAnalysis(String uploadId, JsonNode root) {
        List<String> mistakes = stringList(root.path("mistakes"), 5);
        List<String> wins = stringList(root.path("wins"), 5);
        List<String> recommendations = stringList(root.path("recommendations"), 5);
        List<PlaybookDocument.PlaybookEntryDto> draft = new ArrayList<>();
        int i = 0;
        for (JsonNode node : root.path("playbookDraft")) {
            if (!node.isObject()) {
                continue;
            }
            i++;
            if (i > 5) {
                break;
            }
            String id = node.path("id").asText("").trim();
            if (id.isBlank()) {
                id = "from-call-" + shortId(uploadId) + "-" + i;
            } else {
                id = sanitizeId(id);
            }
            String type = normalizeType(node.path("type").asText("objection"));
            List<String> keywords = stringList(node.path("keywords"), 8).stream()
                    .map(k -> k.toLowerCase(Locale.ROOT).replace('ё', 'е').trim())
                    .filter(k -> !k.isBlank())
                    .distinct()
                    .limit(8)
                    .toList();
            String title = node.path("title").asText("").trim();
            String tip = node.path("tip").asText("").trim();
            String response = node.path("response").asText("").trim();
            if (keywords.isEmpty() || tip.isBlank()) {
                continue;
            }
            if (title.isBlank()) {
                title = tip.length() > 40 ? tip.substring(0, 40) : tip;
            }
            draft.add(new PlaybookDocument.PlaybookEntryDto(id, type, keywords, title, tip, response));
        }
        return new CallUploadRecord.Analysis(
                root.path("summary").asText("").trim(),
                mistakes,
                wins,
                recommendations,
                List.copyOf(draft)
        );
    }

    /**
     * Best-effort close of truncated JSON (common when max_tokens cuts mid-array).
     */
    static String repairTruncatedJson(String json) {
        if (json == null || json.isBlank()) {
            return "{}";
        }
        String t = json.trim();
        // Drop trailing incomplete string fragment after last safe comma/bracket.
        t = t.replaceAll(",\\s*\"[^\"]*$", "");
        t = t.replaceAll(",\\s*$", "");

        StringBuilder out = new StringBuilder(t);
        // Close open strings
        int quotes = 0;
        boolean escape = false;
        for (int i = 0; i < out.length(); i++) {
            char c = out.charAt(i);
            if (escape) {
                escape = false;
                continue;
            }
            if (c == '\\') {
                escape = true;
                continue;
            }
            if (c == '"') {
                quotes++;
            }
        }
        if (quotes % 2 != 0) {
            out.append('"');
        }

        int braces = 0;
        int brackets = 0;
        escape = false;
        boolean inString = false;
        for (int i = 0; i < out.length(); i++) {
            char c = out.charAt(i);
            if (escape) {
                escape = false;
                continue;
            }
            if (c == '\\' && inString) {
                escape = true;
                continue;
            }
            if (c == '"') {
                inString = !inString;
                continue;
            }
            if (inString) {
                continue;
            }
            if (c == '{') braces++;
            else if (c == '}') braces--;
            else if (c == '[') brackets++;
            else if (c == ']') brackets--;
        }
        while (brackets > 0) {
            out.append(']');
            brackets--;
        }
        while (braces > 0) {
            out.append('}');
            braces--;
        }
        return out.toString();
    }

    private static List<String> stringList(JsonNode node, int limit) {
        List<String> out = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return out;
        }
        for (JsonNode n : node) {
            if (out.size() >= limit) {
                break;
            }
            if (n == null || n.isNull() || n.isObject() || n.isArray()) {
                continue;
            }
            String t = n.asText("").trim();
            if (!t.isBlank()) {
                out.add(t);
            }
        }
        return out;
    }

    private static String normalizeType(String type) {
        String t = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
        return switch (t) {
            case "question", "next_step", "objection" -> t;
            default -> "objection";
        };
    }

    private static String sanitizeId(String id) {
        String cleaned = id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]+", "-");
        cleaned = cleaned.replaceAll("^-+|-+$", "");
        cleaned = cleaned.replaceAll("-{2,}", "-");
        if (cleaned.isBlank() || cleaned.matches("[_\\-]+") || cleaned.matches("\\d+")) {
            return "from-call-" + UUID.randomUUID().toString().substring(0, 8);
        }
        return cleaned.length() > 64 ? cleaned.substring(0, 64) : cleaned;
    }

    private static String shortId(String uploadId) {
        if (uploadId == null || uploadId.isBlank()) {
            return UUID.randomUUID().toString().substring(0, 8);
        }
        String s = uploadId.replaceAll("[^a-zA-Z0-9]", "");
        return s.length() <= 8 ? s : s.substring(Math.max(0, s.length() - 8));
    }

    private static String stripFence(String raw) {
        String t = raw.trim();
        if (t.startsWith("```")) {
            int nl = t.indexOf('\n');
            if (nl > 0) {
                t = t.substring(nl + 1);
            }
            int end = t.lastIndexOf("```");
            if (end >= 0) {
                t = t.substring(0, end);
            }
        }
        return t.trim();
    }
}
