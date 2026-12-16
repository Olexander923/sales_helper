package com.shadrin.sales_helper.coach;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.llm.EmbeddingClient;
import com.shadrin.sales_helper.llm.LlmClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * One LLM call per client utterance, no tool loop: the AUMI agent loop (up to 8 steps, 120 s)
 * fits chat, not a live call. Everything the model needs goes into a single prompt.
 */
@Slf4j
@Service
public class TipEngineService {

    private static final int DOC_HITS = 3;
    private static final double MIN_DOC_SCORE = 0.45;

    private final LlmClient llmClient;
    private final CoachPromptLoader promptLoader;
    private final SalesKnowledgeBase knowledgeBase;
    private final MarketFactsKnowledge marketFactsKnowledge;
    private final ObjectMapper objectMapper;
    private final KnowledgeDocsService knowledgeDocs;
    private final EmbeddingClient embeddings;
    private final int knowledgeHits;
    private final int factHits;
    private final int maxTips;

    public TipEngineService(
            LlmClient llmClient,
            CoachPromptLoader promptLoader,
            SalesKnowledgeBase knowledgeBase,
            MarketFactsKnowledge marketFactsKnowledge,
            ObjectMapper objectMapper,
            KnowledgeDocsService knowledgeDocs,
            EmbeddingClient embeddings,
            @Value("${sales-helper.coach.knowledge-hits:4}") int knowledgeHits,
            @Value("${sales-helper.coach.fact-hits:3}") int factHits,
            @Value("${sales-helper.coach.max-tips:3}") int maxTips
    ) {
        this.llmClient = llmClient;
        this.promptLoader = promptLoader;
        this.knowledgeBase = knowledgeBase;
        this.marketFactsKnowledge = marketFactsKnowledge;
        this.objectMapper = objectMapper;
        this.knowledgeDocs = knowledgeDocs;
        this.embeddings = embeddings;
        this.knowledgeHits = knowledgeHits;
        this.factHits = factHits;
        this.maxTips = maxTips;
    }

    public TipResult suggest(List<TranscriptSegment> transcript) {
        return suggest(transcript, null);
    }

    public TipResult suggest(List<TranscriptSegment> transcript, String projectId) {
        return suggest(transcript, projectId, null, null);
    }

    /**
     * @param stage          call stage detected on the previous turn (may be null)
     * @param partialTips    receives the tips parsed so far while the model is still generating (may be null)
     */
    public TipResult suggest(
            List<TranscriptSegment> transcript,
            String projectId,
            String stage,
            Consumer<List<CoachTip>> partialTips
    ) {
        return suggest(transcript, projectId, stage, null, partialTips);
    }

    public TipResult suggest(
            List<TranscriptSegment> transcript,
            String projectId,
            String stage,
            com.shadrin.sales_helper.crm.ClientContext client,
            Consumer<List<CoachTip>> partialTips
    ) {
        long started = System.nanoTime();
        Optional<TranscriptSegment> lastClient = lastClientSegment(transcript);
        if (lastClient.isEmpty()) {
            return TipResult.empty(elapsedMs(started));
        }

        String clientText = lastClient.get().text();
        float[] queryVector = llmClient.isEnabled() ? embeddings.embedQuery(clientText).orElse(null) : null;
        List<SalesKnowledgeBase.Hit> hits = knowledgeBase.search(clientText, knowledgeHits, queryVector);
        List<KnowledgeDocsService.DocHit> docHits = knowledgeDocs.search(queryVector, DOC_HITS, MIN_DOC_SCORE);
        List<MarketFactsKnowledge.Hit> facts = marketFactsKnowledge.search(clientText, factHits);
        MarketFactsKnowledge.CardSnapshot selected =
                projectId == null || projectId.isBlank() ? null : marketFactsKnowledge.findOurs(projectId);

        log.info("Tip context: playbook={} facts={} docs={} embedding={}",
                hits.size(), facts.size(), docHits.size(), queryVector != null);
        if (llmClient.isEnabled()) {
            String userPrompt = CoachPromptBuilder.build(transcript, hits, facts, selected, docHits, stage, client);
            List<CoachTip>[] lastPartial = new List[]{List.of()};
            Optional<LlmClient.StreamResult> streamed = llmClient.stream(promptLoader.systemPrompt(), userPrompt, raw -> {
                if (partialTips == null) {
                    return;
                }
                List<CoachTip> now = StreamingTipExtractor.extract(raw, maxTips, false);
                if (!now.isEmpty() && !now.equals(lastPartial[0])) {
                    lastPartial[0] = now;
                    partialTips.accept(now);
                }
            });
            if (streamed.isPresent()) {
                LlmClient.StreamResult result = streamed.get();
                if (result.complete()) {
                    Optional<CoachTipParser.Parsed> parsed = CoachTipParser.parseResult(objectMapper, result.content(), maxTips);
                    if (parsed.isPresent()) {
                        return new TipResult(parsed.get().tips(), "llm", elapsedMs(started), parsed.get().stage());
                    }
                } else {
                    // Timed out mid-answer: keep whatever tips were fully received instead of dropping to the playbook.
                    List<CoachTip> salvaged = StreamingTipExtractor.extract(result.content(), maxTips, true);
                    if (!salvaged.isEmpty()) {
                        log.info("Using {} tip(s) salvaged from a timed-out LLM stream", salvaged.size());
                        return new TipResult(salvaged, "llm-partial", elapsedMs(started),
                                StreamingTipExtractor.stage(result.content()));
                    }
                }
            }
            log.warn("LLM gave no usable tips, falling back to knowledge base");
        }

        // No LLM to judge relevance: only literal keyword matches are trusted, never fuzzy similarity.
        List<CoachTip> fallback = hits.stream()
                .filter(SalesKnowledgeBase.Hit::keywordMatch)
                .limit(maxTips)
                .map(hit -> new CoachTip(tipType(hit.entry().type()), hit.entry().tip(), hit.entry().id(),
                        hit.entry().response() == null || hit.entry().response().isBlank() ? null : hit.entry().response()))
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
