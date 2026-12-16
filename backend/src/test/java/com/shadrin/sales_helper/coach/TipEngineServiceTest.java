package com.shadrin.sales_helper.coach;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.admin.AdminProperties;
import com.shadrin.sales_helper.admin.MarketFactsAdminService;
import com.shadrin.sales_helper.llm.EmbeddingClient;
import com.shadrin.sales_helper.llm.LlmClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static com.shadrin.sales_helper.coach.TranscriptSegment.Speaker.CLIENT;
import static com.shadrin.sales_helper.coach.TranscriptSegment.Speaker.MANAGER;
import static org.assertj.core.api.Assertions.assertThat;

class TipEngineServiceTest {

    @TempDir
    Path tempDir;

    private TipEngineService engine;
    private AdminProperties adminProperties;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        adminProperties = new AdminProperties("test-token", tempDir.toString());
        SalesKnowledgeBase knowledgeBase = new SalesKnowledgeBase(objectMapper, adminProperties);
        knowledgeBase.load();
        assertThat(knowledgeBase.size()).isPositive();

        MarketFactsAdminService factsAdmin = new MarketFactsAdminService(objectMapper, adminProperties, null);
        MarketFactsKnowledge factsKnowledge = new MarketFactsKnowledge(factsAdmin);
        factsKnowledge.load();

        EmbeddingClient embeddings = new EmbeddingClient("", "http://localhost", "test", 100);
        LlmClient disabledLlm = new LlmClient("", "http://localhost", "test", 0.2, 1000, 100, 90000, 2500);
        engine = new TipEngineService(
                disabledLlm,
                new CoachPromptLoader("", adminProperties),
                knowledgeBase,
                factsKnowledge,
                objectMapper,
                new KnowledgeDocsService(adminProperties, objectMapper, embeddings),
                embeddings,
                4,
                3,
                3
        );
    }

    @Test
    void withoutLlmFallsBackToPlaybook() {
        TipResult result = engine.suggest(List.of(
                new TranscriptSegment(MANAGER, "Стоимость внедрения 300 тысяч", true),
                new TranscriptSegment(CLIENT, "Ну это дороговато для нас", true)
        ));

        assertThat(result.source()).isEqualTo("knowledge");
        assertThat(result.tips()).first().extracting(CoachTip::sourceId).isEqualTo("obj-price");
    }

    @Test
    void whoIsCallingMatchesIntroAndCarriesReadyReply() {
        TipResult result = engine.suggest(List.of(
                new TranscriptSegment(MANAGER, "Скажите, мне бы услышать Данила", true),
                new TranscriptSegment(CLIENT, "А кто это, по какому вопросу?", true)
        ));

        assertThat(result.tips()).first().extracting(CoachTip::sourceId).isEqualTo("intro-who");
        assertThat(result.tips().get(0).reply()).isNotBlank();
    }

    @Test
    void greetingDoesNotTriggerNextStepTip() {
        TipResult result = engine.suggest(List.of(
                new TranscriptSegment(MANAGER, "Здравствуйте", true),
                new TranscriptSegment(CLIENT, "Добрый день, хорошо", true)
        ));

        assertThat(result.tips()).extracting(CoachTip::sourceId).doesNotContain("step-close");
    }

    @Test
    void fallbackIgnoresFuzzyOnlyMatches() {
        TipResult result = engine.suggest(List.of(
                new TranscriptSegment(CLIENT, "выберите один из пунктов меню отдел продаж металлопроката тендерный отдел", true)
        ));

        assertThat(result.tips()).isEmpty();
    }

    @Test
    void noTipsWithoutFinalClientUtterance() {
        TipResult result = engine.suggest(List.of(
                new TranscriptSegment(MANAGER, "Добрый день", true),
                new TranscriptSegment(CLIENT, "дорого", false)
        ));

        assertThat(result.tips()).isEmpty();
        assertThat(result.source()).isEqualTo("none");
    }

    @Test
    void promptContainsTranscriptAndPlaybook() {
        String prompt = CoachPromptBuilder.build(
                List.of(new TranscriptSegment(CLIENT, "Пришлите КП на почту", true)),
                List.of()
        );
        assertThat(prompt).contains("Клиент: Пришлите КП на почту").contains("Подходящих записей нет");
        assertThat(prompt).contains("Факты о нас и конкурентах");
        assertThat(new CoachPromptLoader("", adminProperties).systemPrompt())
                .contains("Live Tip")
                .contains("\"tips\"");
    }

    @Test
    void regionObjectionSurfacesOurProjectsWithGeo() {
        MarketFactsAdminService factsAdmin = new MarketFactsAdminService(new ObjectMapper(), adminProperties, null);
        MarketFactsKnowledge facts = new MarketFactsKnowledge(factsAdmin);
        facts.load();

        List<MarketFactsKnowledge.Hit> hits = facts.search(
                "У вас регионы не те, мы в центральной части, а вы только в Сибири",
                3
        );

        assertThat(hits).isNotEmpty();
        assertThat(hits.get(0).card().side()).isEqualTo("ours");
        assertThat(hits.stream().anyMatch(h ->
                h.card().facts().containsKey("regions") || h.card().facts().containsKey("geoAudience")
        )).isTrue();
    }
}
