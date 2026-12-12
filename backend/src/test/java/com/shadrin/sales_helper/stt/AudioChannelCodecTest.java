package com.shadrin.sales_helper.stt;

import com.shadrin.sales_helper.coach.TranscriptSegment;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AudioChannelCodecTest {

    @Test
    void roundTripsChannelTags() {
        assertThat(AudioChannelCodec.speakerOf(AudioChannelCodec.MANAGER))
                .isEqualTo(TranscriptSegment.Speaker.MANAGER);
        assertThat(AudioChannelCodec.speakerOf(AudioChannelCodec.CLIENT))
                .isEqualTo(TranscriptSegment.Speaker.CLIENT);
        assertThat(AudioChannelCodec.tagOf(TranscriptSegment.Speaker.MANAGER))
                .isEqualTo(AudioChannelCodec.MANAGER);
    }

    @Test
    void rejectsUnknownTag() {
        assertThatThrownBy(() -> AudioChannelCodec.speakerOf((byte) 0x7f))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
