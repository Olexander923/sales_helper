package com.shadrin.sales_helper.coach;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StreamingTipExtractorTest {

    private static final String FULL = "{\"stage\":\"opening\",\"tips\":["
            + "{\"type\":\"question\",\"text\":\"Представься\",\"sourceId\":\"intro-who\",\"reply\":\"Меня зовут Иван, звоню по рекламе.\"},"
            + "{\"type\":\"next_step\",\"text\":\"Спроси про время\",\"sourceId\":null,\"reply\":\"Удобно сейчас?\"}]}";

    @Test
    void emptyUntilFirstTextArrives() {
        assertThat(StreamingTipExtractor.extract("{\"stage\":\"opening\",\"tips\":[{\"type\":\"que", 3, false)).isEmpty();
    }

    @Test
    void showsPartialTextWhileStreaming() {
        String cut = FULL.substring(0, FULL.indexOf("Представься") + 5); // "Предс"
        List<CoachTip> tips = StreamingTipExtractor.extract(cut, 3, false);
        assertThat(tips).hasSize(1);
        assertThat(tips.get(0).text()).isEqualTo("Предс");
        assertThat(tips.get(0).type()).isEqualTo("question");
    }

    @Test
    void closedOnlyDropsUnfinishedText() {
        String cut = FULL.substring(0, FULL.indexOf("Представься") + 5);
        assertThat(StreamingTipExtractor.extract(cut, 3, true)).isEmpty();
    }

    @Test
    void closedOnlyKeepsTipButDropsCutReply() {
        String cut = FULL.substring(0, FULL.indexOf("Меня зовут") + 6);
        List<CoachTip> tips = StreamingTipExtractor.extract(cut, 3, true);
        assertThat(tips).hasSize(1);
        assertThat(tips.get(0).text()).isEqualTo("Представься");
        assertThat(tips.get(0).sourceId()).isEqualTo("intro-who");
        assertThat(tips.get(0).reply()).isNull();
    }

    @Test
    void completeAnswerGivesAllTipsAndStage() {
        List<CoachTip> tips = StreamingTipExtractor.extract(FULL, 3, false);
        assertThat(tips).hasSize(2);
        assertThat(tips.get(0).reply()).isEqualTo("Меня зовут Иван, звоню по рекламе.");
        assertThat(tips.get(1).sourceId()).isNull();
        assertThat(StreamingTipExtractor.stage(FULL)).isEqualTo("opening");
    }
}
