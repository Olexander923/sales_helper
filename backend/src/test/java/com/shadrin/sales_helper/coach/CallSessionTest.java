package com.shadrin.sales_helper.coach;

import org.junit.jupiter.api.Test;

import static com.shadrin.sales_helper.coach.TranscriptSegment.Speaker.CLIENT;
import static org.assertj.core.api.Assertions.assertThat;

class CallSessionTest {

    @Test
    void keepsOnlyLastFinalSegments() {
        CallSession session = new CallSession(2);
        session.add(new TranscriptSegment(CLIENT, "раз", true));
        session.add(new TranscriptSegment(CLIENT, "черновик", false));
        session.add(new TranscriptSegment(CLIENT, "два", true));
        session.add(new TranscriptSegment(CLIENT, "три", true));

        assertThat(session.window()).extracting(TranscriptSegment::text).containsExactly("два", "три");
    }

    @Test
    void utteranceDuringRequestTriggersExactlyOneRerun() {
        CallSession session = new CallSession(5);
        assertThat(session.tryStartTip()).isTrue();
        assertThat(session.tryStartTip()).isFalse();
        assertThat(session.tryStartTip()).isFalse();

        assertThat(session.finishTip()).isTrue();
        assertThat(session.finishTip()).isFalse();
        assertThat(session.tryStartTip()).isTrue();
    }
}
