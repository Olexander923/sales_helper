package com.shadrin.sales_helper.coach;

import java.util.List;

/**
 * @param source llm | knowledge | none
 */
public record TipResult(List<CoachTip> tips, String source, long latencyMs) {

    public static TipResult empty(long latencyMs) {
        return new TipResult(List.of(), "none", latencyMs);
    }
}
