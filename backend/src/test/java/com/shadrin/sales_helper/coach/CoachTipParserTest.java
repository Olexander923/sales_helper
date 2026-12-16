package com.shadrin.sales_helper.coach;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class CoachTipParserTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void parsesFencedJsonAndCapsTipCount() {
        String raw = """
                ```json
                {"tips":[
                  {"type":"objection","text":"Уточни, с чем сравнивает","sourceId":"obj-price"},
                  {"type":"weird","text":"Спроси про сроки","sourceId":null},
                  {"type":"next_step","text":"Назначь звонок"}
                ],"rationale":"цена"}
                ```""";

        Optional<List<CoachTip>> tips = CoachTipParser.parse(objectMapper, raw, 2);

        assertThat(tips).isPresent();
        assertThat(tips.get()).containsExactly(
                new CoachTip("objection", "Уточни, с чем сравнивает", "obj-price"),
                new CoachTip("question", "Спроси про сроки", null)
        );
    }

    @Test
    void parsesReadyReply() {
        String raw = "{\"tips\":[{\"type\":\"question\",\"text\":\"Представься\",\"sourceId\":\"intro-who\",\"reply\":\"Меня зовут Иван, звоню по рекламе.\"}]}";

        Optional<List<CoachTip>> tips = CoachTipParser.parse(objectMapper, raw, 3);

        assertThat(tips).isPresent();
        assertThat(tips.get().get(0).reply()).isEqualTo("Меня зовут Иван, звоню по рекламе.");
    }

    @Test
    void parsesStageAndIgnoresUnknownStage() {
        var ok = CoachTipParser.parseResult(objectMapper, "{\"stage\":\"needs\",\"tips\":[]}", 3);
        var bad = CoachTipParser.parseResult(objectMapper, "{\"stage\":\"weird\",\"tips\":[]}", 3);
        assertThat(ok).isPresent();
        assertThat(ok.get().stage()).isEqualTo("needs");
        assertThat(bad.get().stage()).isNull();
    }

    @Test
    void emptyTipsListIsValid() {
        assertThat(CoachTipParser.parse(objectMapper, "{\"tips\":[]}", 3)).contains(List.of());
    }

    @Test
    void nonJsonIsRejected() {
        assertThat(CoachTipParser.parse(objectMapper, "Клиент говорит, что дорого", 3)).isEmpty();
    }
}
