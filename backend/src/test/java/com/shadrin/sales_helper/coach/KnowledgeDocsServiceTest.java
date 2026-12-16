package com.shadrin.sales_helper.coach;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class KnowledgeDocsServiceTest {

    @Test
    void splitsLongTextIntoBoundedOverlappingChunks() {
        String paragraph = "Журнал выходит тиражом 10 000 экземпляров. Распространяется по подписке и на выставках. ";
        String text = paragraph.repeat(40) + "\n\nОтдельный абзац про цены: размещение модуля на полосе стоит от 50 000 рублей.";

        List<String> chunks = KnowledgeDocsService.split(text);

        assertThat(chunks).hasSizeGreaterThan(3);
        assertThat(chunks).allSatisfy(c -> assertThat(c.length()).isLessThanOrEqualTo(KnowledgeDocsService.CHUNK_CHARS + 130));
        assertThat(String.join(" ", chunks)).contains("от 50 000 рублей");
    }

    @Test
    void shortParagraphsAreMergedIntoOneChunk() {
        List<String> chunks = KnowledgeDocsService.split("Первый короткий абзац про журнал.\nВторой короткий абзац про портал.");
        assertThat(chunks).hasSize(1);
    }
}
