package com.shadrin.sales_helper.stt;

import com.shadrin.sales_helper.coach.TranscriptSegment;

/**
 * One SpeechKit hypothesis for a call channel.
 *
 * @param latencyMs approx time from last audio chunk to this result; -1 if unknown
 */
public record SttHypothesis(
        TranscriptSegment.Speaker speaker,
        String text,
        boolean isFinal,
        long latencyMs
) {
}
