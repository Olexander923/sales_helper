package com.shadrin.sales_helper.stt;

import com.shadrin.sales_helper.coach.TranscriptSegment;

/**
 * Binary WebSocket audio frame: 1 byte channel tag + LINEAR16 PCM mono.
 * <pre>
 * 0x01 — manager (microphone)
 * 0x02 — client  (Zoiper loopback)
 * </pre>
 */
public final class AudioChannelCodec {

    public static final byte MANAGER = 0x01;
    public static final byte CLIENT = 0x02;

    private AudioChannelCodec() {
    }

    public static TranscriptSegment.Speaker speakerOf(byte tag) {
        return switch (tag) {
            case MANAGER -> TranscriptSegment.Speaker.MANAGER;
            case CLIENT -> TranscriptSegment.Speaker.CLIENT;
            default -> throw new IllegalArgumentException("Unknown audio channel tag: " + tag);
        };
    }

    public static byte tagOf(TranscriptSegment.Speaker speaker) {
        return speaker == TranscriptSegment.Speaker.MANAGER ? MANAGER : CLIENT;
    }
}
