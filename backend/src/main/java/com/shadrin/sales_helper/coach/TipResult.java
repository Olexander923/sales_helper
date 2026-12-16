package com.shadrin.sales_helper.coach;

import java.util.List;

/**
 * @param source llm | knowledge | none
 * @param stage  call stage detected by the model (opening|needs|presentation|objections|closing), may be null
 */
public record TipResult(List<CoachTip> tips, String source, long latencyMs, String stage) {

    public TipResult(List<CoachTip> tips, String source, long latencyMs) {
        this(tips, source, latencyMs, null);
    }

    public static TipResult empty(long latencyMs) {
        return new TipResult(List.of(), "none", latencyMs, null);
    }
}
