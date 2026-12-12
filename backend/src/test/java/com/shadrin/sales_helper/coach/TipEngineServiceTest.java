package com.shadrin.sales_helper.coach;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.admin.AdminProperties;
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

        LlmClient disabledLlm = new LlmClient("", "http://localhost", "test", 0.2, 1000, 100, 90000, 2500);
        engine = new TipEngineService(
                disabledLlm,
                new CoachPromptLoader("", adminProperties),
                knowledgeBase,
                objectMapper,
                4,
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
        assertThat(new CoachPromptLoader("", adminProperties).systemPrompt())
                .contains("Live Tip")
                .contains("\"tips\"");
    }
}
