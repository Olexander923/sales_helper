package com.shadrin.sales_helper.coach;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PlaybookTextIndexTest {

    @Test
    void ranksSemanticallyCloseEntryHigher() {
        SalesKnowledgeBase.Entry price = new SalesKnowledgeBase.Entry(
                "obj-price",
                "objection",
                List.of("дорого"),
                "Дорого",
                "Переведи на ценность",
                "С чем сравниваете цену?"
        );
        SalesKnowledgeBase.Entry think = new SalesKnowledgeBase.Entry(
                "obj-think",
                "objection",
                List.of("подумаю"),
                "Надо подумать",
                "Выясни сомнение",
                "Что именно хотите обдумать?"
        );
        PlaybookTextIndex index = new PlaybookTextIndex();
        index.rebuild(List.of(price, think));

        double toPrice = index.similarity("это слишком дорого по бюджету", "obj-price");
        double toThink = index.similarity("это слишком дорого по бюджету", "obj-think");
        assertThat(toPrice).isGreaterThan(toThink);
    }
}
