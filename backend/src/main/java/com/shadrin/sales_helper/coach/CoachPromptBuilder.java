package com.shadrin.sales_helper.coach;

import java.util.List;

final class CoachPromptBuilder {

    private CoachPromptBuilder() {
    }

    static String build(List<TranscriptSegment> transcript, List<SalesKnowledgeBase.Hit> hits) {
        StringBuilder prompt = new StringBuilder("## Транскрипт (последние реплики)\n");
        for (TranscriptSegment segment : transcript) {
            prompt.append(segment.label()).append(": ").append(segment.text()).append('\n');
        }

        prompt.append("\n## Плейбук\n");
        if (hits.isEmpty()) {
            prompt.append("Подходящих записей нет.\n");
        }
        for (SalesKnowledgeBase.Hit hit : hits) {
            SalesKnowledgeBase.Entry entry = hit.entry();
            prompt.append("- id=").append(entry.id())
                    .append(" score=").append(hit.score())
                    .append(" [").append(entry.type()).append("] ").append(entry.title())
                    .append("\n  подсказка: ").append(entry.tip())
                    .append("\n  пример ответа: ").append(entry.response())
                    .append('\n');
        }

        prompt.append("\nВерни JSON с подсказками на последнюю реплику клиента.");
        return prompt.toString();
    }
}
