package com.shadrin.sales_helper.coach;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.llm.LlmClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * One LLM call per client utterance, no tool loop: the AUMI agent loop (up to 8 steps, 120 s)
 * fits chat, not a live call. Everything the model needs goes into a single prompt.
 */
@Slf4j
@Service
public class TipEngineService {

    private final LlmClient llmClient;
    private final CoachPromptLoader promptLoader;
    private final SalesKnowledgeBase knowledgeBase;
    private final MarketFactsKnowledge marketFactsKnowledge;
    private final ObjectMapper objectMapper;
    private final int knowledgeHits;
    private final int factHits;
    private final int maxTips;

    public TipEngineService(
            LlmClient llmClient,
            CoachPromptLoader promptLoader,
            SalesKnowledgeBase knowledgeBase,
            MarketFactsKnowledge marketFactsKnowledge,
            ObjectMapper objectMapper,
            @Value("${sales-helper.coach.knowledge-hits:4}") int knowledgeHits,
            @Value("${sales-helper.coach.fact-hits:3}") int factHits,
            @Value("${sales-helper.coach.max-tips:3}") int maxTips
    ) {
        this.llmClient = llmClient;
        this.promptLoader = promptLoader;
        this.knowledgeBase = knowledgeBase;
        this.marketFactsKnowledge = marketFactsKnowledge;
        this.objectMapper = objectMapper;
        this.knowledgeHits = knowledgeHits;
        this.factHits = factHits;
        this.maxTips = maxTips;
    }

    public TipResult suggest(List<TranscriptSegment> transcript) {
        return suggest(transcript, null);
    }

    public TipResult suggest(List<TranscriptSegment> transcript, String projectId) {
        long started = System.nanoTime();
        Optional<TranscriptSegment> lastClient = lastClientSegment(transcript);
        if (lastClient.isEmpty()) {
            return TipResult.empty(elapsedMs(started));
        }

        String clientText = lastClient.get().text();
        List<SalesKnowledgeBase.Hit> hits = knowledgeBase.search(clientText, knowledgeHits);
        List<MarketFactsKnowledge.Hit> facts = marketFactsKnowledge.search(clientText, factHits);
        MarketFactsKnowledge.CardSnapshot selected =
                projectId == null || projectId.isBlank() ? null : marketFactsKnowledge.findOurs(projectId);

        if (llmClient.isEnabled()) {
            String userPrompt = CoachPromptBuilder.build(transcript, hits, facts, selected);
            Optional<List<CoachTip>> tips = llmClient.complete(promptLoader.systemPrompt(), userPrompt)
                    .flatMap(raw -> CoachTipParser.parse(objectMapper, raw, maxTips));
            if (tips.isPresent()) {
                return new TipResult(tips.get(), "llm", elapsedMs(started));
            }
            log.warn("LLM gave no usable tips, falling back to knowledge base");
        }

        List<CoachTip> fallback = hits.stream()
                .limit(maxTips)
                .map(hit -> new CoachTip(tipType(hit.entry().type()), hit.entry().tip(), hit.entry().id()))
                .toList();
        return new TipResult(fallback, fallback.isEmpty() ? "none" : "knowledge", elapsedMs(started));
    }

    private static Optional<TranscriptSegment> lastClientSegment(List<TranscriptSegment> transcript) {
        for (int i = transcript.size() - 1; i >= 0; i--) {
            TranscriptSegment segment = transcript.get(i);
            if (segment.speaker() == TranscriptSegment.Speaker.CLIENT && segment.isFinal()) {
                return Optional.of(segment);
            }
        }
        return Optional.empty();
    }

    private static String tipType(String entryType) {
        return switch (entryType) {
            case "objection", "next_step" -> entryType;
            default -> "question";
        };
    }

    private static long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
