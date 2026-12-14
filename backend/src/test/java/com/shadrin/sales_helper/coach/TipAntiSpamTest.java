package com.shadrin.sales_helper.coach;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TipAntiSpamTest {

    @Test
    void filtersFillersAndRecentTips() {
        TipAntiSpam spam = new TipAntiSpam(10_000, 4);
        assertThat(spam.isFiller("угу")).isTrue();
        assertThat(spam.isFiller("Это дороговато для нас")).isFalse();
        assertThat(spam.cooldownActive(1_000)).isFalse();

        List<CoachTip> first = List.of(new CoachTip("objection", "Уточни цену", "obj-price"));
        spam.remember(first, 5_000);
        assertThat(spam.cooldownActive(10_000)).isTrue();
        assertThat(spam.cooldownActive(20_000)).isFalse();

        List<CoachTip> filtered = spam.filter(List.of(
                new CoachTip("objection", "Уточни цену", "obj-price"),
                new CoachTip("next_step", "Зафиксируй дату", "step-close")
        ));
        assertThat(filtered).extracting(CoachTip::sourceId).containsExactly("step-close");
    }
}
